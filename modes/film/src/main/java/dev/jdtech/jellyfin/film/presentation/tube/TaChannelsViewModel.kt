package dev.jdtech.jellyfin.film.presentation.tube

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorChannelSize
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistCache
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaSubscriberCounts
import dev.jdtech.jellyfin.tubearchivist.TaTopicNameTaken
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

enum class TaChannelsTab {
    /**
     * The channels that are followed: those the coordinator lists while it has topics, else those
     * subscribed to.
     */
    FOLLOWED,

    /** The rest: the topics their videos are sorted under, or without topics every channel. */
    REST,
    PLAYLISTS,
}

/**
 * How the channel tabs are ordered: by their newest download, by name, by how much their videos
 * take up on the server, largest first, or by their YouTube subscribers, most first.
 */
enum class TaChannelSort {
    NEWEST,
    NAME,
    SIZE,
    SUBSCRIBERS,
}

/**
 * How the Playlists tab is ordered: as TubeArchivist lists them, by name, or the playlists
 * subscribed to first.
 */
enum class TaPlaylistSort {
    SERVER,
    NAME,
    SUBSCRIBED,
}

/**
 * What a channel's row shows besides the channel: its videos that could be unseen (those downloaded
 * since [TaSeenVideos] was first used, newest first), when its newest video was downloaded, in
 * seconds since 1970, or null without any, and how much its videos take up on the server, in bytes,
 * or null when that couldn't be read.
 */
data class TaChannelActivity(
    val recent: List<String>,
    val newestDownloaded: Long?,
    val mediaSize: Long? = null,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class TaChannelsViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val library: TaLibrary,
    private val playlistCache: TaPlaylistCache,
    private val taPlaylists: TaPlaylistRepository,
    private val appPreferences: AppPreferences,
    private val coordinatorApi: CoordinatorApi,
    private val seenVideos: TaSeenVideos,
    private val subscriberCounts: TaSubscriberCounts,
    private val taTopics: TaTopics,
) : ViewModel() {
    /**
     * The topics, which take the place of the list of every channel; null without a coordinator
     * that has them, and offline, when what's on the phone is listed.
     */
    val topics =
        combine(taTopics.all, appPreferences.observe(appPreferences.offlineMode)) { all, offline ->
                all.takeUnless { offline }
            }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                taTopics.all.value.takeUnless { library.offline },
            )

    private val _subscribed = MutableStateFlow(TaListState<TaChannel>())
    val subscribed = _subscribed.asStateFlow()

    private val _all = MutableStateFlow(TaListState<TaChannel>())
    val all = _all.asStateFlow()

    private val _playlists = MutableStateFlow(TaListState<TaPlaylist>())
    val playlists = _playlists.asStateFlow()

    /** The channel tabs' order, as picked on the page and remembered. */
    val sort = sortOf(appPreferences.taChannelSort, TaChannelSort.NEWEST)

    /** The Playlists tab's order, as picked on the page and remembered. */
    val playlistSort = sortOf(appPreferences.taPlaylistSort, TaPlaylistSort.SERVER)

    /** Whether custom playlists are listed apart from YouTube's, each ordered on its own. */
    val customApart = appPreferences.stateOf(appPreferences.taPlaylistsCustomApart, viewModelScope)

    // Whether sizes are in GB rather than GiB, as TubeArchivist's user settings have it
    private val _metricSizes = MutableStateFlow(false)
    val metricSizes = _metricSizes.asStateFlow()
    private var metricSizesRead = false

    private val _activity = MutableStateFlow<Map<String, TaChannelActivity>>(emptyMap())
    /** Each channel's recent videos and newest download, by ID, as they come in. */
    val activity = _activity.asStateFlow()

    /** The videos whose page was opened, for which of a channel's recent videos are unseen. */
    val seen = seenVideos.seen

    /**
     * Each channel's unseen count from the coordinator, or null without it, when [seen] counts each
     * channel's [TaChannelActivity.recent] instead.
     */
    val unseenCounts = seenVideos.unseenCounts

    /** Older videos marked unseen by hand on this phone, by ID, with their channel's ID. */
    val markedUnseen = seenVideos.markedUnseenVideos

    // Whether the coordinator gives the unseen counts, asked once (and again on a refresh)
    private var countsJob: Deferred<Boolean>? = null

    private fun countsAsync(): Deferred<Boolean> =
        countsJob ?: viewModelScope.async { seenVideos.refreshCounts() }.also { countsJob = it }

    /** Asks the coordinator for the unseen counts again, for a new download or another device. */
    suspend fun refreshUnseen() {
        seenVideos.refreshCounts()
    }

    init {
        // Other devices' opened videos and new downloads, while Channels is open
        viewModelScope.launch { seenVideos.changes.collect {} }
        // A channel that's listed now, or isn't any more
        viewModelScope.launch {
            taTopics.changes.collect { change ->
                if (change.channels && _channelSizes.value != null) rereadSizes()
            }
        }
        // Subscribed to or left from a channel's page or menu
        viewModelScope.launch { MediaChanges.subscriptions.collect(::subscriptionChanged) }
        // Playlists made, renamed, deleted or changed elsewhere, once the tab was opened
        viewModelScope.launch {
            MediaChanges.playlists.debounce(PLAYLISTS_SETTLE_MS).collect {
                if (_playlists.value.page > 0) {
                    _playlists.reloadInPlace(key = { it.id }) { page -> taPlaylists.page(page) }
                }
            }
        }
    }

    private fun subscriptionChanged(channel: TaChannel) {
        fun List<TaChannel>.with() = map { if (it.id == channel.id) channel else it }
        _all.update { it.copy(items = it.items.with()) }
        _subscribed.update { list ->
            val others = list.items.filter { it.id != channel.id }
            // Not before the first page, which has it
            val items = if (channel.subscribed && list.page > 0) others + channel else others
            val total = list.total?.let { it + items.size - list.items.size }
            list.copy(items = items, total = total)
        }
        _channelSizes.update { sizes ->
            sizes?.map { if (it.channelId == channel.id) it.copy(channel = channel) else it }
        }
    }

    // Those being looked up, and a limit on how many at once, as each takes two requests
    private val activityLoading = mutableSetOf<String>()
    private val activityLimit = Semaphore(ACTIVITY_AT_ONCE)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /**
     * Loads the next page of playlists, and keeps the list for when TubeArchivist can't be reached:
     * it shows instead then, and offline those with a video on the phone do.
     */
    private suspend fun loadMorePlaylists() {
        _playlists.loadNextPage(key = { it.id }) { page -> taPlaylists.page(page) }
        if (library.offline) return
        val state = _playlists.value
        if (state.error == null) {
            // Not a part of it over the whole list, which the background keeps too
            if (!state.hasMore) playlistCache.savePlaylists(state.items)
        } else if (state.items.isEmpty()) {
            val saved = playlistCache.loadPlaylists()
            if (saved.isNotEmpty()) {
                _playlists.value =
                    TaListState(items = saved, page = 0, hasMore = false, total = saved.size)
            }
        }
    }

    /** Makes a new playlist in TubeArchivist, to add videos to from their pages. */
    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                taPlaylists.create(name)
                _messages.send(TaMessages.PLAYLIST_CREATED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    /** Loads the next page of a tab's list, as it scrolls. */
    fun loadMore(tab: TaChannelsTab) {
        viewModelScope.launch {
            when (tab) {
                TaChannelsTab.FOLLOWED -> {
                    // All of them in one request, where the coordinator says which they are
                    if (topics.value != null) {
                        _subscribed.update { it.copy(loading = true) }
                        val sizes = sizesAsync().await()
                        _subscribed.update { it.copy(loading = false) }
                        if (sizes.listsChannels()) return@launch
                    }
                    _subscribed.loadNextPage(key = { it.id }) { page ->
                        library.channels(page = page, subscribedOnly = true)
                    }
                }
                TaChannelsTab.REST ->
                    if (topics.value == null) {
                        _all.loadNextPage(key = { it.id }) { page -> library.channels(page = page) }
                    } else {
                        taTopics.refresh()
                    }
                TaChannelsTab.PLAYLISTS -> loadMorePlaylists()
            }
        }
    }

    // The order remembered by name in [preference], or [default] without one
    private inline fun <reified T : Enum<T>> sortOf(
        preference: Preference<String>,
        default: T,
    ): StateFlow<T> {
        val named = { name: String -> enumValues<T>().firstOrNull { it.name == name } ?: default }
        return appPreferences
            .observe(preference)
            .map { named(it) }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                named(appPreferences.getValue(preference)),
            )
    }

    /** Orders the channel tabs by [sort], remembered for next time. */
    fun setSort(sort: TaChannelSort) {
        appPreferences.setValue(appPreferences.taChannelSort, sort.name)
    }

    private val gridStates = mutableMapOf<TaChannelsTab, LazyGridState>()

    /**
     * Where [tab]'s list is scrolled to, kept here so coming back from a channel's or playlist's
     * page finds it where it was left.
     */
    fun gridState(tab: TaChannelsTab): LazyGridState = gridStates.getOrPut(tab) { LazyGridState() }

    /** Orders the Playlists tab by [sort], remembered for next time. */
    fun setPlaylistSort(sort: TaPlaylistSort) {
        appPreferences.setValue(appPreferences.taPlaylistSort, sort.name)
    }

    /** Lists custom playlists apart from YouTube's, or all together, remembered for next time. */
    fun setCustomApart(apart: Boolean) {
        appPreferences.setValue(appPreferences.taPlaylistsCustomApart, apart)
    }

    /**
     * Looks up the recent videos and newest download of each of [channelIds] not looked up yet. One
     * that fails is tried again the next time it's asked for.
     */
    private val _channelSizes = MutableStateFlow<List<CoordinatorChannelSize>?>(null)
    /**
     * Every channel with its size on the server, largest first, from the media coordinator in one
     * request (`channel_sizes`), or null without it, when each channel's size is asked of
     * TubeArchivist on its own.
     */
    val channelSizes = _channelSizes.asStateFlow()
    private var sizesJob: Deferred<Map<String, CoordinatorChannelSize>?>? = null

    // The coordinator's list by channel, asked once (and again after a refresh), or null without
    private fun sizesAsync(): Deferred<Map<String, CoordinatorChannelSize>?> =
        sizesJob
            ?: viewModelScope
                .async {
                    try {
                        if (
                            !coordinatorApi.isConfigured ||
                                !coordinatorApi.has(CoordinatorFeature.CHANNEL_SIZES)
                        ) {
                            return@async null
                        }
                        val sizes = coordinatorApi.getChannelSizes(sort = "size", order = "desc")
                        subscriberCounts.take(sizes.channels)
                        // Not read whole yet: each channel is asked of TubeArchivist instead
                        if (sizes.indexed == null) return@async null
                        _channelSizes.value = sizes.channels
                        sizes.channels.associateBy { it.channelId }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.d(e, "Could not read the channels' sizes from the coordinator")
                        null
                    }
                }
                .also { sizesJob = it }

    // Reads the list again while the one from before still shows
    private fun rereadSizes() {
        sizesJob = null
        sizesAsync()
    }

    /** Asks the coordinator for every channel's size, for ordering by size or subscribers. */
    fun loadChannelSizes() {
        sizesAsync()
    }

    fun loadActivity(channelIds: List<String>) {
        if (!metricSizesRead) {
            metricSizesRead = true
            viewModelScope.launch { _metricSizes.value = library.usesMetricSizes() }
        }
        for (id in channelIds) {
            if (id in _activity.value || !activityLoading.add(id)) continue
            viewModelScope.launch {
                try {
                    val activity = activityLimit.withPermit {
                        coroutineScope {
                            // Its videos downloaded since seen videos were first kept, newest
                            // first, a page at a time, and the newest one's date
                            val recent = async {
                                // The coordinator counts them itself: only the newest is read
                                val counted = countsAsync().await()
                                // And its list of every channel has each one's newest download
                                // (v0.14): then nothing is asked of TubeArchivist at all
                                val sizes = sizesAsync().await()
                                if (counted && sizes != null && sizes.newestKnown()) {
                                    return@async emptyList<String>() to sizes[id]?.newestDownload
                                }
                                val ids = mutableListOf<String>()
                                var newest: Long? = null
                                var page = 1
                                while (page <= RECENT_PAGES) {
                                    val videos =
                                        library.videos(
                                            channel = id,
                                            sort = "downloaded",
                                            order = "desc",
                                            page = page,
                                        )
                                    if (page == 1) {
                                        newest = videos.data.firstOrNull()?.dateDownloaded
                                    }
                                    val fresh =
                                        videos.data.takeWhile {
                                            (it.dateDownloaded ?: 0L) > seenVideos.since
                                        }
                                    if (!counted) ids += fresh.map { it.youtubeId }
                                    if (
                                        counted || fresh.size < videos.data.size || !videos.hasMore
                                    ) {
                                        break
                                    }
                                    page++
                                }
                                ids to newest
                            }
                            // How much its videos take up on the server: from the coordinator's
                            // list of every channel, else asked of TubeArchivist
                            val size = async {
                                try {
                                    sizesAsync().await()?.let { sizes ->
                                        sizes[id]?.mediaSize ?: 0L
                                    } ?: library.channelTotals(id).mediaSize
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Timber.d(e, "Could not read channel $id's size")
                                    null
                                }
                            }
                            recent.await().let { (ids, newest) ->
                                TaChannelActivity(ids, newest, size.await())
                            }
                        }
                    }
                    _activity.update { it + (id to activity) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not look up channel $id's videos")
                } finally {
                    activityLoading.remove(id)
                }
            }
        }
    }

    /** Starts every tab's list again: [tab]'s now, and the others as they're turned to. */
    fun refresh(tab: TaChannelsTab) {
        _activity.value = emptyMap()
        sizesJob = null
        countsJob = null
        _channelSizes.value = null
        _subscribed.value = TaListState()
        _all.value = TaListState()
        _playlists.value = TaListState()
        loadMore(tab)
    }

    /**
     * Subscribes to one or more channels, given as URLs, handles or IDs, or to playlists, given as
     * URLs or IDs.
     */
    fun subscribe(input: String, playlists: Boolean = false) {
        val urls = input.split(Regex("""[\s,]+""")).map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) return
        viewModelScope.launch {
            try {
                if (playlists) {
                    taApi.subscribeToPlaylists(urls)
                    _messages.send(TaMessages.PLAYLIST_SUBSCRIBE_STARTED)
                } else {
                    taApi.subscribeToChannels(urls)
                    _messages.send(TaMessages.SUBSCRIBE_STARTED)
                    taTopics.subscriptionsChanged(byLink = true)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _messages.send(e.errorText())
            }
        }
    }

    /** Makes a topic, empty until something is put in it. */
    fun makeTopic(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                taTopics.make(name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.topicErrorText())
            }
        }
    }
}

/** What to say when a change to the topics failed. */
internal fun Exception.topicErrorText(): String =
    if (this is TaTopicNameTaken) TaMessages.TOPIC_NAME_TAKEN else errorText()

/** Fixed messages the screens turn into text. Anything else is shown as it is. */
object TaMessages {
    const val MARKED_UNSEEN = "ta:marked_unseen"
    const val MARKED_UNSEEN_HERE = "ta:marked_unseen_here"
    const val SUBSCRIBE_STARTED = "ta:subscribe_started"
    const val PLAYLIST_SUBSCRIBE_STARTED = "ta:playlist_subscribe_started"
    const val ADDED_TO_QUEUE = "ta:added_to_queue"
    const val TASK_STARTED = "ta:task_started"
    const val SAVED = "ta:saved"
    const val REFRESH_STARTED = "ta:refresh_started"
    const val REDOWNLOAD_STARTED = "ta:redownload_started"
    const val DELETED = "ta:deleted"
    const val IGNORED = "ta:ignored"
    const val NOT_IGNORED = "ta:not_ignored"
    const val NOT_IN_JELLYFIN = "ta:not_in_jellyfin"
    const val PLAYLIST_CREATED = "ta:playlist_created"
    const val PLAYLIST_RENAMED = "ta:playlist_renamed"
    const val PLAYLIST_DELETED = "ta:playlist_deleted"
    const val PLAYLIST_COPIED = "ta:playlist_copied"
    const val NONE_WATCHED = "ta:none_watched"
    /** Followed by how many */
    const val WATCHED_REMOVED = "ta:watched_removed:"
    /** Followed by how many */
    const val MARKED_WATCHED = "ta:marked_watched:"
    /** Followed by how many */
    const val MARKED_UNWATCHED = "ta:marked_unwatched:"
    /** Followed by how many */
    const val VIDEOS_SEEN = "ta:videos_seen:"
    /** Followed by how many */
    const val VIDEOS_UNSEEN = "ta:videos_unseen:"
    /** Many are being marked, which takes a while; followed by how many */
    const val MARKING_WATCHED = "ta:marking_watched:"
    const val ALL_WATCHED = "ta:all_watched"
    const val ALL_SEEN = "ta:all_seen"
    const val SUBSCRIBED = "ta:subscribed"
    const val UNSUBSCRIBED = "ta:unsubscribed"
    const val NOT_DOWNLOADED = "ta:not_downloaded"
    const val NOT_DOWNLOADED_IGNORED = "ta:not_downloaded_ignored"
    /** Followed by the playlist's name */
    const val SAVED_TO_PLAYLIST = "ta:saved_playlist:"
    const val SAVED_FOR_LATER = "ta:saved_for_later"
    const val PLAYS_NEXT = "ta:plays_next"
    const val QUEUED = "ta:queued"
    const val UNQUEUED = "ta:unqueued"
    const val NOTHING_PLAYABLE = "ta:nothing_playable"
    const val ERRORS_CLEARED = "ta:errors_cleared"
    const val TOPIC_NAME_TAKEN = "ta:topic_name_taken"
    /** Followed by the topic's name */
    const val MOVED_TO_TOPIC = "ta:moved_to_topic:"
    /** Followed by the topic's name */
    const val TAKEN_OUT_OF_TOPIC = "ta:taken_out_of_topic:"
    const val CHANNEL_PINNED = "ta:channel_pinned"
    const val CHANNEL_UNPINNED = "ta:channel_unpinned"
    /** Links were added, but which of the topic's they'd be couldn't be told */
    const val ADDED_WITHOUT_TOPIC = "ta:added_without_topic"
    const val VPN_SWITCHING = "ta:vpn_switching"
    const val VPN_BUSY = "ta:vpn_busy"
    const val VPN_SAME = "ta:vpn_same"
    /** Followed by the new address */
    const val VPN_NOW = "ta:vpn_now:"
}

// How long the Playlists tab waits for more changes, as a playlist gets its videos one by one
private const val PLAYLISTS_SETTLE_MS = 1_000L

// How many channels' videos are looked up at once
private const val ACTIVITY_AT_ONCE = 4

// Whether the coordinator's list says when each channel's newest video was downloaded (contract
// v0.14); an older coordinator's has none at all
private fun Map<String, CoordinatorChannelSize>.newestKnown(): Boolean = values.any {
    it.newestDownload != null
}

// Whether the coordinator says which channels are on the Channels tab (contract v0.22)
private fun Map<String, CoordinatorChannelSize>?.listsChannels(): Boolean =
    this?.values?.any { it.listed != null } == true

// How many pages of a channel's newest videos are read for its unseen ones, at most
private const val RECENT_PAGES = 5
