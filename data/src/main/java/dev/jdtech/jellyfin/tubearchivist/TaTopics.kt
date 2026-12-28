package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApiException
import dev.jdtech.jellyfin.coordinator.CoordinatorChannelTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaced
import dev.jdtech.jellyfin.coordinator.CoordinatorPlacedChannel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicVideos
import dev.jdtech.jellyfin.coordinator.CoordinatorTopics
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicsEvent
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicsOf
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.streams.ServerStreams
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * The topics that videos of channels that aren't followed are sorted under, which the media
 * coordinator keeps (contract v0.22). It works out what's in each and which channels are on the
 * Channels tab; the phone only asks for what a page shows and sends what's changed.
 *
 * [all] is kept on the phone, so Channels has its tabs at once when the app opens.
 */
class TaTopics(
    context: Context,
    private val coordinatorApi: CoordinatorApi,
    private val streams: ServerStreams,
    private val appPreferences: AppPreferences,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reading = Mutex()

    private val _all = MutableStateFlow(read())

    /**
     * Every topic in the user's order, with Unsorted. Null without a coordinator that has them:
     * then every channel is listed, as TubeArchivist has them.
     */
    val all: StateFlow<CoordinatorTopics?> = _all.asStateFlow()

    private val _changes =
        MutableSharedFlow<TaTopicsChange>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /** What changed, on this phone or elsewhere, once [all] has it, for a page to read again. */
    val changes: SharedFlow<TaTopicsChange> = _changes.asSharedFlow()

    // What the coordinator told of and [all] doesn't have yet
    private val told = Channel<Unit>(Channel.CONFLATED)
    private var waiting = TaTopicsChange()

    /** Keeps [all] up to date for as long as this runs. */
    suspend fun follow() = coroutineScope {
        launch {
            streams.coordinator.collect { update ->
                when (update) {
                    is CoordinatorUpdate.Event ->
                        update.event.topicsChange?.let { note(it.change()) }
                    // What was missed meanwhile isn't known
                    is CoordinatorUpdate.Ready -> if (update.gap) note(TaTopicsChange.EVERYTHING)
                    else -> Unit
                }
            }
        }
        launch {
            for (ignored in told) {
                // Events of a while away come all at once, and are read once
                delay(TOGETHER_MS)
                val change =
                    synchronized(this@TaTopics) { waiting.also { waiting = TaTopicsChange() } }
                refresh()
                _changes.emit(change)
            }
        }
        // With another coordinator set up, or back online, what it has
        combine(
                appPreferences.observe(appPreferences.coordinatorUrl),
                appPreferences.observe(appPreferences.coordinatorToken),
                appPreferences.observe(appPreferences.offlineMode),
            ) { url, token, offline ->
                Triple(url, token, offline)
            }
            .distinctUntilChanged()
            .collectLatest { refresh() }
    }

    private fun note(change: TaTopicsChange) {
        synchronized(this) { waiting += change }
        told.trySend(Unit)
    }

    /** Reads the topics again. What's kept stays when the coordinator can't be reached. */
    suspend fun refresh() = reading.withLock {
        try {
            when {
                !coordinatorApi.isConfigured -> keep(null)
                !coordinatorApi.isOnline -> Unit
                else -> {
                    val features = coordinatorApi.features()
                    when {
                        CoordinatorFeature.TOPICS in features -> keep(coordinatorApi.getTopics())
                        // None at all is one that can't be reached
                        features.isNotEmpty() -> keep(null)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not read the topics")
        }
    }

    /** A page of the videos of [topicId], or of [CoordinatorTopic.UNSORTED]. */
    suspend fun videos(topicId: String, page: Int, order: TaTopicOrder): CoordinatorTopicVideos =
        coordinatorApi.getTopicVideos(
            topicId,
            page = page,
            size = PAGE_SIZE,
            published = order.published,
            oldestFirst = order.oldestFirst,
        )

    /** Which topics a video and a channel are in. */
    suspend fun of(videoId: String?, channelId: String?): CoordinatorTopicsOf =
        coordinatorApi.getTopicsOf(listOfNotNull(videoId), listOfNotNull(channelId))

    /** The channels put in [topicId] whole, by name. */
    suspend fun channelsIn(topicId: String): List<CoordinatorPlacedChannel> =
        coordinatorApi.getTopic(topicId).placed

    // Changing. Each has [all] up to date once it's done, and tells [changes]

    /** Makes a topic. Throws [TaTopicNameTaken] when there's one of that name. */
    suspend fun make(name: String): CoordinatorTopic {
        val topic = named { coordinatorApi.makeTopic(name.trim()) }
        changed(setOf(topic.id))
        return topic
    }

    suspend fun rename(topicId: String, name: String) {
        named { coordinatorApi.renameTopic(topicId, name.trim()) }
        changed(setOf(topicId))
    }

    /** Moves the topic to [index] among the others, counted from 0. */
    suspend fun move(topicId: String, index: Int) {
        val others = _all.value?.topics.orEmpty().map { it.id }.filter { it != topicId }
        coordinatorApi.moveTopic(topicId, after = others.getOrNull(index - 1))
        changed(setOf(topicId))
    }

    suspend fun delete(topicId: String) {
        coordinatorApi.deleteTopic(topicId)
        changed(null)
    }

    /**
     * Puts videos and whole channels in the topic [topicId], or for null takes away the place they
     * were given themselves.
     */
    suspend fun place(
        topicId: String?,
        videoIds: List<String> = emptyList(),
        channelIds: List<String> = emptyList(),
    ): CoordinatorPlaced {
        val placed = coordinatorApi.place(topicId, videoIds, channelIds)
        changed(null)
        return placed
    }

    /** Pins a channel to the Channels tab, or takes the pin away. */
    suspend fun pin(channelId: String, pinned: Boolean): CoordinatorChannelTopic {
        val place = coordinatorApi.pinChannel(channelId, pinned)
        changed(null)
        return place
    }

    /** From how many videos a channel is on the Channels tab by itself; null for never. */
    suspend fun setRule(channelVideos: Int?) {
        coordinatorApi.setTopicRule(channelVideos)
        changed(null)
    }

    // [topicIds] is null when what else moved along isn't known
    private suspend fun changed(topicIds: Set<String>?) {
        refresh()
        _changes.emit(if (topicIds == null) TaTopicsChange.EVERYTHING else TaTopicsChange(topicIds))
    }

    private suspend fun <T> named(change: suspend () -> T): T =
        try {
            change()
        } catch (e: CoordinatorApiException) {
            throw if (e.errorCode == CoordinatorApi.NAME_TAKEN) TaTopicNameTaken(e) else e
        }

    /**
     * Has the coordinator read TubeArchivist's channels now, as the app subscribed to one or left
     * it: it does so by itself only every 15 minutes. One subscribed to by its link ([byLink]) is
     * only there once TubeArchivist looked it up, so it's told a few times over the next minutes.
     */
    fun subscriptionsChanged(byLink: Boolean = false) {
        scope.launch {
            for (wait in if (byLink) BY_LINK_WAITS_MS else listOf(0L)) {
                delay(wait)
                try {
                    if (!coordinatorApi.isConfigured) return@launch
                    if (!coordinatorApi.has(CoordinatorFeature.CHANNELS_CHANGED)) return@launch
                    coordinatorApi.channelsChanged()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.d(e, "Could not tell the coordinator of the subscription")
                }
            }
        }
    }

    // Kept with the coordinator's address, as another one has others
    private fun keep(topics: CoordinatorTopics?) {
        if (topics == _all.value) return
        _all.value = topics
        val edit = prefs.edit().clear()
        if (topics != null) {
            edit.putString(KEY_FROM, coordinatorApi.baseUrl)
            edit.putString(
                KEY_TOPICS,
                coordinatorApi.json.encodeToString(CoordinatorTopics.serializer(), topics),
            )
        }
        edit.apply()
    }

    private fun read(): CoordinatorTopics? {
        val kept = prefs.getString(KEY_TOPICS, null) ?: return null
        if (prefs.getString(KEY_FROM, null) != coordinatorApi.baseUrl) return null
        return try {
            coordinatorApi.json.decodeFromString(CoordinatorTopics.serializer(), kept)
        } catch (e: Exception) {
            Timber.w(e, "Could not read the kept topics")
            null
        }
    }

    private fun CoordinatorTopicsEvent.change() =
        TaTopicsChange(
            topicIds = topicIds.toSet(),
            channels = channelIds.isNotEmpty() || what == CoordinatorTopicsEvent.RULE,
        )

    private companion object {
        const val PREFS_NAME = "ta_topics"
        const val KEY_FROM = "from"
        const val KEY_TOPICS = "topics"
        const val PAGE_SIZE = 50
        const val TOGETHER_MS = 400L
        val BY_LINK_WAITS_MS = listOf(10_000L, 30_000L, 90_000L)
    }
}

/** What changed in the topics, for a page to know whether to read itself again. */
class TaTopicsChange(
    /** The topics whose name, videos or counts changed. */
    private val topicIds: Set<String> = emptySet(),
    /** Whether the Channels tab may list others now. */
    val channels: Boolean = false,
    private val everything: Boolean = false,
) {
    fun touches(topicId: String): Boolean = everything || topicId in topicIds

    operator fun plus(other: TaTopicsChange) =
        TaTopicsChange(
            topicIds + other.topicIds,
            channels || other.channels,
            everything || other.everything,
        )

    companion object {
        val EVERYTHING = TaTopicsChange(channels = true, everything = true)
    }
}

/** What a topic's videos are ordered by. */
enum class TaTopicOrder(val published: Boolean, val oldestFirst: Boolean) {
    NEWEST_DOWNLOADED(published = false, oldestFirst = false),
    OLDEST_DOWNLOADED(published = false, oldestFirst = true),
    NEWEST_PUBLISHED(published = true, oldestFirst = false),
    OLDEST_PUBLISHED(published = true, oldestFirst = true),
}

/** Another topic has that name already. */
class TaTopicNameTaken(cause: Throwable) : Exception(cause.message, cause)
