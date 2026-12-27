package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorEventType
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.coordinator.CoordinatorVpn
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaApiException
import dev.jdtech.jellyfin.tubearchivist.TaDownloadItem
import dev.jdtech.jellyfin.tubearchivist.TaNotification
import dev.jdtech.jellyfin.tubearchivist.TaPage
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** The video TubeArchivist is downloading right now. */
data class TaDownloading(
    val taskId: String,
    val title: String,
    /** Such as "45.3% of 120MiB at 5MiB/s - time left: 00:20". */
    val detail: String?,
    val progress: Double?,
    /** The video in the queue, when it could be matched by its title. */
    val item: TaDownloadItem?,
)

/**
 * TubeArchivist's VPN, through the coordinator (contract v0.16): shown while the coordinator lists
 * [CoordinatorFeature.VPN_SWITCH].
 */
data class TaVpnState(
    val offered: Boolean = false,
    /** What the coordinator last said; null before it answered */
    val vpn: CoordinatorVpn? = null,
    /** The ask for a new server is on its way */
    val asking: Boolean = false,
) {
    /** A new server is being picked, asked by this phone or another device or the coordinator */
    val busy: Boolean
        get() = asking || vpn?.switching == true
}

enum class TaQueueFilter(val apiValue: String) {
    PENDING("pending"),
    IGNORED("ignore"),
}

/** TubeArchivist's download queue: what it will download next, and what was set aside. */
@HiltViewModel
class TaQueueViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val streams: ServerStreams,
    private val coordinatorApi: CoordinatorApi,
    private val topics: TaTopics,
) : ViewModel() {
    /** The topics what's added can be put in; null without any. */
    val allTopics = topics.all

    private val _filter = MutableStateFlow(TaQueueFilter.PENDING)
    val filter = _filter.asStateFlow()

    private val _items = MutableStateFlow(TaListState<TaDownloadItem>())
    val items = _items.asStateFlow()

    /** Tasks running on the server, such as a rescan or downloads, with their progress. */
    private val _tasks = MutableStateFlow<List<TaNotification>>(emptyList())
    val tasks = _tasks.asStateFlow()

    private val _downloading = MutableStateFlow<TaDownloading?>(null)
    val downloading = _downloading.asStateFlow()

    // Everything the server reported last time, the downloads included
    private var lastNotifications: List<TaNotification> = emptyList()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _opened = Channel<String>(Channel.CONFLATED)

    /** A video of the queue that was tapped and is on the server, to open its page. */
    val opened = _opened.receiveAsFlow()
    private var openJob: Job? = null

    private var pollJob: Job? = null
    private var streamJob: Job? = null

    private val _vpn = MutableStateFlow(TaVpnState())
    val vpn = _vpn.asStateFlow()
    private var vpnJob: Job? = null
    private var vpnWatchJob: Job? = null

    // Wakes the tasks' check when the coordinator says a video moved on
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var refreshJob: Job? = null
    private var refreshAgain = false
    private var listJob: Job? = null

    /**
     * [item] was tapped: opens its page when the server has the video, as one that just finished or
     * is downloaded again, and says it isn't downloaded otherwise.
     */
    fun open(item: TaDownloadItem) {
        if (openJob?.isActive == true) return
        val ignored = _filter.value == TaQueueFilter.IGNORED
        openJob = viewModelScope.launch {
            try {
                taApi.getVideo(item.youtubeId)
                _opened.send(item.youtubeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(
                    when {
                        (e as? TaApiException)?.code != NOT_FOUND -> e.errorText()
                        ignored -> TaMessages.NOT_DOWNLOADED_IGNORED
                        else -> TaMessages.NOT_DOWNLOADED
                    }
                )
            }
        }
    }

    fun selectFilter(filter: TaQueueFilter) {
        if (filter == _filter.value) return
        _filter.value = filter
        reset()
    }

    /** Switches between the queue and the videos that were set aside. */
    fun toggleIgnored() =
        selectFilter(
            if (_filter.value == TaQueueFilter.IGNORED) TaQueueFilter.PENDING
            else TaQueueFilter.IGNORED
        )

    fun loadMore() {
        val filter = _filter.value
        viewModelScope.launch {
            _items.loadNextPage(key = { it.youtubeId }) { page ->
                taApi.getDownloads(page = page, filter = filter.apiValue)
            }
        }
    }

    /** Starts the list over, for a different list. */
    private fun reset() {
        _items.value = TaListState()
        loadMore()
    }

    /**
     * Brings the list up to date in place, so videos that finished or were added slide out or in
     * instead of the whole list loading again. One at a time; asked for while one is on its way,
     * the list is read once more after it, as that one may have missed what changed.
     */
    fun refresh() {
        if (refreshJob?.isActive == true) {
            refreshAgain = true
            return
        }
        refreshJob = viewModelScope.launch {
            do {
                refreshAgain = false
                val read = readList()
            } while (refreshAgain && read)
        }
    }

    /**
     * Reads the list, all of it that's shown, or its first page while there's none. False when it
     * couldn't be. With [quick] it's given up on after a few seconds without an answer.
     */
    private suspend fun readList(quick: Boolean = false): Boolean {
        val filter = _filter.value
        val fetch: suspend (Int) -> TaPage<TaDownloadItem> = { page ->
            taApi.getDownloads(page = page, filter = filter.apiValue)
        }
        if (_items.value.page == 0) {
            _items.loadNextPage(key = { it.youtubeId }, fetch = fetch)
            return _items.value.page > 0
        }
        return _items.reloadInPlace(
            key = { it.youtubeId },
            isCurrent = { _filter.value == filter },
        ) { page ->
            if (quick) viewModelScope.within(QUICK_READ_MS) { fetch(page) } else fetch(page)
        }
    }

    /**
     * Keeps the list up to date while the queue shows: read at once, again within seconds until
     * that worked, as the phone's network can take a moment when the app is opened again, and once
     * a minute after, for what neither the tasks nor the coordinator told of.
     */
    private suspend fun keepListRead() {
        // One still waiting from before the app was left may never be answered
        refreshJob?.cancel()
        var quick = true
        while (true) {
            var read = false
            refreshAgain = false
            val job = viewModelScope.launch { read = readList(quick) }
            refreshJob = job
            job.join()
            if (read && refreshAgain) refresh()
            quick = false
            delay(if (read) LIST_WATCH_MS else LIST_RETRY_MS)
            refreshJob?.join()
        }
    }

    /**
     * Follows the server's tasks while the queue is on screen, and brings the list up to date
     * whenever one moves on, as well as each time the queue is opened.
     */
    fun startWatchingTasks() {
        if (pollJob?.isActive == true) return
        listJob = viewModelScope.launch { keepListRead() }
        // The VPN's address and place, read again now and then while the queue shows: gluetun can
        // move to another server by itself, which the coordinator has no event for
        vpnWatchJob = viewModelScope.launch {
            while (isActive) {
                if (vpnJob?.isActive != true) readVpn()
                delay(VPN_WATCH_MS)
            }
        }
        // The coordinator's video events, while it has them: a video found, downloaded or given
        // up on changes the queue, so it's read again at once, and the server's tasks too
        streamJob = viewModelScope.launch {
            streams.coordinator.collect { update ->
                val type = (update as? CoordinatorUpdate.Event)?.event?.type ?: return@collect
                // A video removed from YouTube isn't a download
                if (type.startsWith("video_") && type != CoordinatorEventType.VIDEO_REMOVED) {
                    refresh()
                    wake.trySend(Unit)
                }
                // A new server, picked by the coordinator itself or asked for on any device
                if (type == CoordinatorEventType.VPN_SERVER_CHANGED) readVpn()
            }
        }
        pollJob = viewModelScope.launch {
            while (isActive) {
                val before = lastNotifications
                val now =
                    try {
                        taApi.getNotifications()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Could not load TubeArchivist tasks")
                        before
                    }
                lastNotifications = now
                val downloadBefore = _downloading.value
                val download = now.firstOrNull { it.group == DOWNLOAD_GROUP }?.toDownloading()
                // The video before is done once another starts, or once the downloads end
                // without being stopped. It leaves the list as the card moves on, rather than at
                // the next refresh.
                val finished =
                    downloadBefore?.item?.takeIf {
                        download?.title != downloadBefore.title &&
                            downloadBefore.taskId != stoppedTaskId
                    }
                if (finished != null) {
                    _items.update { state ->
                        state.copy(
                            items = state.items.filter { it.youtubeId != finished.youtubeId },
                            total = state.total?.let { (it - 1).coerceAtLeast(0) },
                        )
                    }
                }
                _downloading.value = download
                // The downloads are shown on their own, not with the other tasks
                _tasks.value = now.filter { it.group != DOWNLOAD_GROUP }
                // A task moved on, finished or started, such as the next video downloading, so the
                // queue may have changed too
                if (now != before && refreshJob?.isActive != true) refresh()
                // While nothing runs and the coordinator's stream is held, its events say when
                // something changes, so the server is asked less often
                val wait =
                    when {
                        now.isNotEmpty() -> ACTIVE_POLL_MS
                        streams.coordinatorLive.value -> STREAM_IDLE_POLL_MS
                        else -> IDLE_POLL_MS
                    }
                withTimeoutOrNull(wait) { wake.receive() }
            }
        }
    }

    fun stopWatchingTasks() {
        pollJob?.cancel()
        pollJob = null
        listJob?.cancel()
        listJob = null
        vpnWatchJob?.cancel()
        vpnWatchJob = null
        streamJob?.cancel()
        streamJob = null
    }

    /**
     * Adds videos, playlists or whole channels, given as links or IDs. [fastAdd] skips looking up
     * their details, [redownload] gets videos again that are already downloaded.
     */
    fun add(
        input: String,
        downloadNow: Boolean,
        fastAdd: Boolean,
        redownload: Boolean,
        topicId: String?,
    ) {
        val urls = input.split(Regex("""[\s,]+""")).map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) return
        runAction(TaMessages.ADDED_TO_QUEUE) {
            taApi.addToQueue(urls, autostart = downloadNow, flat = fastAdd, force = redownload)
            if (topicId != null) placeLinks(urls, topicId)
        }
    }

    // What the links are of has its place in the topic before it's downloaded. They're in the queue
    // by now, so a failure here is only told
    private suspend fun placeLinks(urls: List<String>, topicId: String) {
        val places = urls.map(::linkPlace)
        val videoIds = places.mapNotNull { (it as? TaLinkPlace.Video)?.id }.distinct()
        val channelIds = places.mapNotNull { (it as? TaLinkPlace.Channel)?.id }.distinct()
        try {
            if (videoIds.isNotEmpty() || channelIds.isNotEmpty()) {
                topics.place(topicId, videoIds, channelIds)
            }
            if (null in places) _messages.send(TaMessages.ADDED_WITHOUT_TOPIC)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.send(e.topicErrorText())
        }
    }

    // The downloads stopped from here, whose video stays in the queue
    private var stoppedTaskId: String? = null

    /** Stops downloading after the current step. */
    fun stopDownloading() {
        val taskId = _downloading.value?.taskId ?: return
        stoppedTaskId = taskId
        viewModelScope.launch {
            try {
                taApi.stopTask(taskId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    private fun TaNotification.toDownloading(): TaDownloading? {
        val first = messages.firstOrNull() ?: return null
        // Named by the video's title, and "Processing Video: title" once it is downloaded
        val title = first.replace(Regex("""^Processing \w+: """), "")
        return TaDownloading(
            taskId = id,
            title = title,
            detail = messages.getOrNull(1),
            progress = progress?.takeIf { it > 0 },
            item = _items.value.items.firstOrNull { it.title == title },
        )
    }

    fun startDownloading() =
        runAction(TaMessages.TASK_STARTED) { taApi.startTask("download_pending") }

    fun rescanSubscriptions() =
        runAction(TaMessages.TASK_STARTED) { taApi.startTask("update_subscribed") }

    /** Downloads this one before everything else. */
    fun downloadNow(item: TaDownloadItem) =
        updateItem(item) { taApi.setDownloadStatus(item.youtubeId, "priority") }

    fun ignore(item: TaDownloadItem) =
        updateItem(item, removeFromList = true) {
            taApi.setDownloadStatus(item.youtubeId, "ignore")
        }

    /** Puts an ignored video back in the queue. */
    fun unignore(item: TaDownloadItem) =
        updateItem(item, removeFromList = true) {
            taApi.setDownloadStatus(item.youtubeId, "pending")
        }

    fun remove(item: TaDownloadItem) =
        updateItem(item, removeFromList = true) { taApi.deleteDownload(item.youtubeId) }

    /** Clears the errors of the videos that failed, so the next run tries them again. */
    fun clearErrors() {
        val previous = _items.value
        _items.update { state ->
            state.copy(
                items = state.items.map { if (it.message != null) it.copy(message = null) else it }
            )
        }
        viewModelScope.launch {
            try {
                taApi.clearQueueErrors(_filter.value.apiValue)
                _messages.send(TaMessages.ERRORS_CLEARED)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _items.value = previous
                _messages.send(e.errorText())
            }
        }
    }

    /** Removes everything in the current list from the queue. */
    fun clearAll() {
        val filter = _filter.value
        viewModelScope.launch {
            try {
                taApi.clearQueue(filter.apiValue)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    private fun updateItem(
        item: TaDownloadItem,
        removeFromList: Boolean = false,
        action: suspend () -> Unit,
    ) {
        val previous = _items.value
        if (removeFromList) {
            _items.update { state -> state.copy(items = state.items.filter { it != item }) }
        }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _items.value = previous
                _messages.send(e.errorText())
            }
        }
    }

    /**
     * Has TubeArchivist's VPN pick a new server, through the coordinator, and follows it until it's
     * on one: a minute and a half at most.
     */
    fun switchVpn() {
        if (_vpn.value.busy) return
        viewModelScope.launch {
            _vpn.update { it.copy(asking = true) }
            try {
                val started = coordinatorApi.switchVpn()
                _vpn.update { state ->
                    state.copy(asking = false, vpn = state.vpn?.copy(switching = true))
                }
                _messages.send(if (started) TaMessages.VPN_SWITCHING else TaMessages.VPN_BUSY)
                followSwitch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _vpn.update { it.copy(asking = false) }
                _messages.send(e.errorText())
            }
        }
    }

    // Asks every few seconds while a new server is being picked, then says where it landed
    private fun followSwitch() {
        vpnJob?.cancel()
        vpnJob = viewModelScope.launch {
            val before = _vpn.value.vpn?.last?.at
            val until = System.currentTimeMillis() + VPN_FOLLOW_MS
            while (System.currentTimeMillis() < until) {
                delay(VPN_POLL_MS)
                readVpn()
                if (_vpn.value.vpn?.switching == false) break
            }
            val last = _vpn.value.vpn?.last ?: return@launch
            if (last.at == before) return@launch
            val to = last.to?.publicIp
            _messages.send(
                when {
                    last.sameAddress || to == null -> TaMessages.VPN_SAME
                    else -> TaMessages.VPN_NOW + to
                }
            )
        }
    }

    private suspend fun readVpn() {
        val offered =
            try {
                coordinatorApi.isConfigured && coordinatorApi.has(CoordinatorFeature.VPN_SWITCH)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        if (!offered) {
            _vpn.value = TaVpnState()
            return
        }
        val vpn =
            try {
                coordinatorApi.getVpn()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not ask the coordinator about TubeArchivist's VPN")
                null
            }
        _vpn.update { it.copy(offered = true, vpn = vpn ?: it.vpn) }
    }

    private fun runAction(successMessage: String, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
                _messages.send(successMessage)
                // Show the task right away instead of at the next check
                stopWatchingTasks()
                startWatchingTasks()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    companion object {
        private const val DOWNLOAD_GROUP = "download:run"
        private const val ACTIVE_POLL_MS = 1_000L
        private const val IDLE_POLL_MS = 4_000L
        // Idle with the coordinator's stream held, which tells of videos found and downloaded
        private const val STREAM_IDLE_POLL_MS = 30_000L
        private const val QUICK_READ_MS = 8_000L
        private const val LIST_RETRY_MS = 3_000L
        private const val LIST_WATCH_MS = 60_000L
        private const val VPN_POLL_MS = 3_000L
        private const val VPN_WATCH_MS = 60_000L
        // The coordinator waits up to 90 seconds for each of its tries
        private const val VPN_FOLLOW_MS = 120_000L
    }
}

// TubeArchivist's answer for a video it doesn't have
private const val NOT_FOUND = 404
