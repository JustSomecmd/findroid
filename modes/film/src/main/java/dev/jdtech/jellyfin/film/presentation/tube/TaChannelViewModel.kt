package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorChannelTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaChannelNav
import dev.jdtech.jellyfin.tubearchivist.TaChannelTotals
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.TaVideoRemover
import dev.jdtech.jellyfin.tubearchivist.TaWatchedMarks
import dev.jdtech.jellyfin.tubearchivist.markedAs
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import timber.log.Timber

/** How many of the videos picked on a channel's server side are marked watched, or not, by now. */
data class TaMarking(val done: Int, val total: Int)

enum class TaChannelTab(val videoType: String?) {
    VIDEOS("videos"),
    SHORTS("shorts"),
    STREAMS("streams"),
    PLAYLISTS(null),
}

data class TaChannelState(
    val channel: TaChannel? = null,
    val nav: TaChannelNav? = null,
    val tab: TaChannelTab = TaChannelTab.VIDEOS,
    val error: String? = null,
    /** Showing the channel's side on the server: its settings and details. */
    val serverSide: Boolean = false,
    /** How many videos the channel has on the server, their size and playback time. */
    val totals: TaChannelTotals? = null,
    /** Sizes in GB rather than GiB, as set in TubeArchivist. */
    val metricSizes: Boolean = false,
) {
    /** The tabs this channel has anything in. */
    val tabs: List<TaChannelTab>
        get() {
            val nav = nav ?: return listOf(TaChannelTab.VIDEOS)
            return buildList {
                if (nav.hasVideos || (!nav.hasShorts && !nav.hasStreams)) add(TaChannelTab.VIDEOS)
                if (nav.hasShorts) add(TaChannelTab.SHORTS)
                if (nav.hasStreams) add(TaChannelTab.STREAMS)
                if (nav.hasPlaylists) add(TaChannelTab.PLAYLISTS)
            }
        }
}

@HiltViewModel
class TaChannelViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val library: TaLibrary,
    private val coordinatorApi: CoordinatorApi,
    private val videoRemover: TaVideoRemover,
    private val watchedMarks: TaWatchedMarks,
    private val seenVideos: TaSeenVideos,
    private val topics: TaTopics,
) : ViewModel() {
    private val _state = MutableStateFlow(TaChannelState())
    val state = _state.asStateFlow()

    private val _videos = MutableStateFlow(TaListState<TaVideo>())
    val videos = _videos.asStateFlow()

    private val _playlists = MutableStateFlow(TaListState<TaPlaylist>())
    val playlists = _playlists.asStateFlow()

    /** TubeArchivist's global settings, to show what a channel without its own setting uses. */
    private val _globalConfig = MutableStateFlow<JsonObject?>(null)
    val globalConfig = _globalConfig.asStateFlow()

    /** All the channel's videos on the server side, newest first, to pick some to act on. */
    private val _serverVideos = MutableStateFlow(TaListState<TaVideo>())
    val serverVideos = _serverVideos.asStateFlow()

    /** IDs of the videos picked on the server side. */
    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected = _selected.asStateFlow()

    /** True while every video of the channel is being looked up, to pick them all. */
    private val _selectingAll = MutableStateFlow(false)
    val selectingAll = _selectingAll.asStateFlow()
    private var selectAllJob: Job? = null

    /** True while an action on the picked videos is being sent. */
    private val _working = MutableStateFlow(false)
    val working = _working.asStateFlow()

    /** How many of the picked videos are marked by now, while they are being marked. */
    private val _marking = MutableStateFlow<TaMarking?>(null)
    val marking = _marking.asStateFlow()

    /**
     * Whether each video of [videos] and [serverVideos] was seen, by ID, for the dot on those that
     * weren't and for what the button offers. One that isn't in it hasn't been asked about yet.
     */
    val seen: StateFlow<Map<String, Boolean>> =
        seenVideos
            .seenOf(combine(_videos, _serverVideos) { page, server -> page.items + server.items })
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * Where the channel is among the topics and whether it's on the Channels tab; null while that's
     * not known, or without topics.
     */
    private val _place = MutableStateFlow<CoordinatorChannelTopic?>(null)
    val place = _place.asStateFlow()

    // The videos marked here, until TubeArchivist was asked about each again
    private val markedHere = ConcurrentHashMap<String, Boolean>()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var channelId: String? = null

    init {
        // Watched in the player or on a video's page
        library.followWatchedVideos(
            viewModelScope,
            shows = { id ->
                _videos.value.items.any { it.youtubeId == id } ||
                    _serverVideos.value.items.any { it.youtubeId == id }
            },
        ) { id, player ->
            // Asked before the mark got to TubeArchivist: what was picked here stands
            val marked = markedHere.remove(id)
            if (marked != null && marked != player.watched) return@followWatchedVideos
            _videos.update { it.withPlayer(id, player) }
            _serverVideos.update { it.withPlayer(id, player) }
        }
        viewModelScope.launch { topics.changes.collect { if (it.channels) loadPlace() } }
    }

    fun load(channelId: String) {
        if (this.channelId == channelId && _state.value.channel != null) return
        this.channelId = channelId
        viewModelScope.launch {
            try {
                val channel = async { library.channel(channelId) }
                val nav = async {
                    try {
                        library.channelNav(channelId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                _state.update {
                    it.copy(channel = channel.await(), nav = nav.await(), error = null)
                }
                val tabs = _state.value.tabs
                if (_state.value.tab !in tabs) {
                    _state.update { it.copy(tab = tabs.firstOrNull() ?: TaChannelTab.VIDEOS) }
                }
                loadMore()
                launch { loadPlace() }
                loadTotals(channelId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.errorText()) }
            }
        }
    }

    /** Where the channel is among the topics, which its menu goes by. */
    private suspend fun loadPlace() {
        val channelId = channelId ?: return
        _place.value =
            try {
                if (topics.all.value == null) null
                else topics.of(videoId = null, channelId = channelId).channels.firstOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not look up the topic of channel $channelId")
                null
            }
    }

    /** Has the channel on the Channels tab whatever else it is, or no longer. */
    fun pin(pinned: Boolean) {
        val channelId = channelId ?: return
        viewModelScope.launch {
            try {
                _place.value = topics.pin(channelId, pinned)
                _messages.send(
                    if (pinned) TaMessages.CHANNEL_PINNED else TaMessages.CHANNEL_UNPINNED
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.topicErrorText())
            }
        }
    }

    /** The channel's totals, left out when TubeArchivist can't count them. */
    private suspend fun loadTotals(channelId: String) {
        try {
            coroutineScope {
                val metric = async { library.usesMetricSizes() }
                val totals = library.channelTotals(channelId)
                _state.update { it.copy(totals = totals, metricSizes = metric.await()) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load the totals of channel $channelId")
        }
    }

    fun selectTab(tab: TaChannelTab) {
        if (tab == _state.value.tab) return
        _state.update { it.copy(tab = tab) }
        if (tab.videoType != null) _videos.value = TaListState()
        loadMore()
    }

    /**
     * Notes which side of the channel is shown, loading the global settings for the server side.
     */
    fun setServerSide(serverSide: Boolean) {
        if (_state.value.serverSide == serverSide) return
        _state.update { it.copy(serverSide = serverSide) }
        if (serverSide) loadGlobalConfig()
    }

    /** Asks TubeArchivist to look the channel up again, and its videos too with [withVideos]. */
    fun refresh(withVideos: Boolean) {
        val channelId = channelId ?: return
        viewModelScope.launch {
            try {
                taApi.refresh("channel", channelId, withVideos)
                _messages.send(TaMessages.REFRESH_STARTED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    private fun loadGlobalConfig() {
        if (_globalConfig.value != null) return
        viewModelScope.launch {
            try {
                _globalConfig.value = taApi.getConfig()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load TubeArchivist settings")
            }
        }
    }

    /** Changes one of the channel's own settings. JsonNull goes back to the global one. */
    fun setOverwrite(key: String, value: JsonElement) {
        val channel = _state.value.channel ?: return
        val before = channel.overwrites ?: JsonObject(emptyMap())
        val updated =
            if (value is JsonNull) JsonObject(before - key) else JsonObject(before + (key to value))
        _state.update { it.copy(channel = channel.copy(overwrites = updated)) }
        viewModelScope.launch {
            try {
                taApi.setChannelOverwrite(channel.id, key, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(channel = channel) }
                _messages.send(e.errorText())
            }
        }
    }

    fun loadMore() {
        val channelId = channelId ?: return
        val tab = _state.value.tab
        viewModelScope.launch {
            if (tab == TaChannelTab.PLAYLISTS) {
                _playlists.loadNextPage(key = { it.id }) { page ->
                    library.channelPlaylists(channelId, page)
                }
            } else {
                _videos.loadNextPage(key = { it.youtubeId }) { page ->
                    library.videos(
                        page = page,
                        channel = channelId,
                        type = tab.videoType,
                        sort = "published",
                        order = "desc",
                    )
                }
            }
        }
    }

    fun setSubscribed(subscribed: Boolean) {
        val channel = _state.value.channel ?: return
        _state.update { it.copy(channel = channel.copy(subscribed = subscribed)) }
        viewModelScope.launch {
            try {
                taApi.setChannelSubscribed(channel.id, subscribed)
                // Which puts it on the Channels tab, or its videos among the topics
                topics.subscriptionsChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(channel = channel) }
                _messages.send(e.errorText())
            }
        }
    }

    fun loadMoreServerVideos() {
        val channelId = channelId ?: return
        viewModelScope.launch {
            _serverVideos.loadNextPage(key = { it.youtubeId }) { page ->
                taApi.getVideos(
                    page = page,
                    channel = channelId,
                    sort = "published",
                    order = "desc",
                )
            }
        }
    }

    fun toggleSelected(videoId: String) {
        _selected.update { if (videoId in it) it - videoId else it + videoId }
    }

    /**
     * Picks every video the channel has on the server, those not loaded into the list yet too, or
     * none if they all are picked already. The coordinator lists them in one request (contract
     * v0.17); without it TubeArchivist does, a page at a time, so every page is asked for, a few at
     * once.
     */
    fun toggleSelectAll() {
        val channelId = channelId ?: return
        if (_selectingAll.value) return
        val list = _serverVideos.value
        val all = list.total ?: list.items.size
        val loaded = list.items.map { it.youtubeId }
        if (_selected.value.size >= all && _selected.value.containsAll(loaded)) {
            _selected.value = emptySet()
            return
        }
        _selectingAll.value = true
        selectAllJob = viewModelScope.launch {
            try {
                _selected.value =
                    (coordinatorVideoIds(channelId) ?: allVideoIds(channelId)) + loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not list the channel's videos")
                _messages.send(e.errorText())
            } finally {
                _selectingAll.value = false
            }
        }
    }

    // Every video of the channel from the coordinator, or null when it can't say: not set up,
    // without the feature, not read TubeArchivist whole yet, or not reached
    private suspend fun coordinatorVideoIds(channelId: String): Set<String>? =
        try {
            if (
                coordinatorApi.isConfigured && coordinatorApi.has(CoordinatorFeature.CHANNEL_VIDEOS)
            ) {
                coordinatorApi
                    .getChannelVideos(channelId)
                    .takeIf { it.indexed != null }
                    ?.youtubeIds
                    ?.toSet()
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask the coordinator for the channel's videos")
            null
        }

    // Every video of the channel, by asking for its first page and then the rest
    private suspend fun allVideoIds(channelId: String): Set<String> = coroutineScope {
        val pages = Semaphore(PAGES_AT_ONCE)
        suspend fun page(number: Int) = pages.withPermit {
            taApi.getVideos(
                page = number,
                channel = channelId,
                sort = "published",
                order = "desc",
            )
        }
        val first = page(1)
        val last = first.paginate?.lastPage ?: 1
        val rest = (2..last).map { number -> async { page(number) } }.awaitAll()
        (listOf(first) + rest).flatMap { it.data }.map { it.youtubeId }.toSet()
    }

    fun clearSelection() {
        selectAllJob?.cancel()
        _selected.value = emptySet()
    }

    /**
     * Reindexes, downloads again or deletes the picked videos. With [ignore], deleted videos are
     * not downloaded again.
     */
    fun runOnSelected(action: TaVideoAction, ignore: Boolean = false) {
        val ids = _selected.value
        if (ids.isEmpty() || _working.value) return
        _working.value = true
        viewModelScope.launch {
            try {
                _messages.send(taApi.runVideoAction(action, ids, videoRemover, ignore))
                _selected.value = emptySet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            } finally {
                _working.value = false
                if (action == TaVideoAction.DELETE) {
                    // What's gone leaves both lists, including any deleted before an error
                    _serverVideos.value = TaListState()
                    loadMoreServerVideos()
                    _videos.value = TaListState()
                    if (_state.value.tab != TaChannelTab.PLAYLISTS) loadMore()
                    channelId?.let { id -> viewModelScope.launch { loadTotals(id) } }
                }
            }
        }
    }

    /**
     * Marks the picked videos watched, or not. Each leaves the selection once it's marked, so after
     * an error those left are still picked.
     */
    fun markSelected(watched: Boolean) {
        val ids = _selected.value
        if (ids.isEmpty() || _working.value) return
        _working.value = true
        val known = (_videos.value.items + _serverVideos.value.items).associateBy { it.youtubeId }
        val videos = ids.map { known[it] ?: TaVideo(youtubeId = it) }
        // Those that are already need nothing
        val toMark = videos.filter { it.player?.watched != watched }
        _marking.value = TaMarking(done = 0, total = toMark.size)
        viewModelScope.launch {
            try {
                watchedMarks.setAll(toMark, _state.value.channel, watched) { video ->
                    val player = video.markedAs(watched).player ?: return@setAll
                    markedHere[video.youtubeId] = watched
                    _videos.update { it.withPlayer(video.youtubeId, player) }
                    _serverVideos.update { it.withPlayer(video.youtubeId, player) }
                    _selected.update { it - video.youtubeId }
                    _marking.update { it?.copy(done = it.done + 1) }
                }
                _selected.value = emptySet()
                _messages.send(
                    (if (watched) TaMessages.MARKED_WATCHED else TaMessages.MARKED_UNWATCHED) +
                        ids.size
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            } finally {
                _marking.value = null
                _working.value = false
            }
        }
    }

    /**
     * Marks the picked videos seen, as opening their page does, or unseen again, which only those
     * in the list can be. The mark is kept here at once, and sent to the coordinator when it can
     * be.
     */
    fun markSelectedSeen(seen: Boolean) {
        val ids = _selected.value
        if (ids.isEmpty() || _working.value) return
        _selected.value = emptySet()
        _seen.update { it + ids.associateWith { seen } }
        if (seen) {
            seenVideos.markSeen(ids)
        } else {
            seenVideos.markUnseen(_serverVideos.value.items.filter { it.youtubeId in ids })
        }
        viewModelScope.launch {
            _messages.send(
                when {
                    seen -> TaMessages.VIDEOS_SEEN + ids.size
                    seenVideos.unseenStaysHere() -> TaMessages.MARKED_UNSEEN_HERE
                    else -> TaMessages.VIDEOS_UNSEEN + ids.size
                }
            )
        }
    }

    /** Adds every video of the channel that isn't downloaded yet to the download queue. */
    fun queueChannel() {
        val channel = _state.value.channel ?: return
        viewModelScope.launch {
            try {
                taApi.addToQueue(listOf(channel.id), autostart = false)
                _messages.send(TaMessages.ADDED_TO_QUEUE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }
}

// How many of a channel's pages are asked for at once, to pick all its videos
private const val PAGES_AT_ONCE = 4
