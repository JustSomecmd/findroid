package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistCache
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@HiltViewModel
class TaPlaylistViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val cache: TaPlaylistCache,
    private val taOfflineStore: TaOfflineStore,
    private val appPreferences: AppPreferences,
    private val playlistDownloader: TaPlaylistDownloader,
) : ViewModel() {
    private val _playlist = MutableStateFlow<TaPlaylist?>(null)
    val playlist = _playlist.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _videos = MutableStateFlow(TaListState<TaVideo>())
    val videos = _videos.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** True when showing the copy saved on the phone, as TubeArchivist couldn't be reached. */
    private val _offline = MutableStateFlow(false)
    val offline = _offline.asStateFlow()

    /** How far adding this playlist to the phone's downloads has come, while it's going on. */
    val downloadProgress =
        playlistDownloader.progress
            .map { progress -> playlistId?.let { progress[it] } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What adding the playlist to the phone's downloads came to. */
    val downloadResults = playlistDownloader.results.filter { it.playlistId == playlistId }

    private var playlistId: String? = null

    private val _phoneStatus = MutableStateFlow<TaPlaylistPhoneStatus?>(null)
    /** How much of the playlist is on the phone; null until checked. */
    val phoneStatus = _phoneStatus.asStateFlow()

    private var statusJob: Job? = null
    private var reloadJob: Job? = null

    init {
        // Watched in the player or on a video's page
        taApi.followWatchedVideos(
            viewModelScope,
            shows = { id -> _videos.value.items.any { it.youtubeId == id } },
        ) { id, player ->
            _videos.update { it.withPlayer(id, player) }
        }
        // Videos downloaded or deleted on their own pages count towards what's on the phone
        viewModelScope.launch {
            MediaChanges.changes.filterIsInstance<MediaChanges.Downloads>().collect {
                if (_phoneStatus.value != null) checkPhoneStatus()
            }
        }
    }

    /**
     * Checks how much of the playlist is on the phone, and keeps checking while its videos are
     * downloading, so the button changes once they're all in.
     */
    fun checkPhoneStatus() {
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            while (true) {
                val playlist = _playlist.value ?: return@launch
                val status = playlistDownloader.phoneStatus(playlist)
                _phoneStatus.value = status
                val adding = playlistId?.let { it in playlistDownloader.progress.value } == true
                if (status != TaPlaylistPhoneStatus.DOWNLOADING && !adding) return@launch
                delay(STATUS_CHECK_MS)
            }
        }
    }

    /** Adds all of the playlist's videos to the phone's download queue. */
    fun downloadAll() {
        val playlist = _playlist.value ?: return
        playlistDownloader.downloadAll(playlist)
        checkPhoneStatus()
    }

    fun setSubscribed(subscribed: Boolean) =
        update({ it.copy(subscribed = subscribed) }) { taApi.setPlaylistSubscribed(it, subscribed) }

    /** Reads the playlist from the bottom up, for playlists that add new videos at the end. */
    fun setReversed(reversed: Boolean) =
        update({ it.copy(sortOrder = if (reversed) "bottom" else "top") }) {
            taApi.setPlaylistSortOrder(it, if (reversed) "bottom" else "top")
        }

    fun refresh(withVideos: Boolean) {
        val playlistId = playlistId ?: return
        viewModelScope.launch {
            try {
                taApi.refresh("playlist", playlistId, withVideos)
                _messages.send(TaMessages.REFRESH_STARTED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }

    /** Shows a change right away, and puts it back if TubeArchivist refuses it. */
    private fun update(change: (TaPlaylist) -> TaPlaylist, action: suspend (String) -> Unit) {
        val playlistId = playlistId ?: return
        val before = _playlist.value ?: return
        _playlist.value = change(before)
        viewModelScope.launch {
            try {
                action(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _playlist.value = before
                _messages.send(e.errorText())
            }
        }
    }

    fun load(playlistId: String) {
        if (this.playlistId == playlistId) return
        this.playlistId = playlistId
        viewModelScope.launch {
            // In offline mode the saved copy is all there is
            if (appPreferences.getValue(appPreferences.offlineMode) && loadSaved(playlistId)) {
                return@launch
            }
            try {
                val playlist = taApi.getPlaylist(playlistId)
                _playlist.value = playlist
                cache.updatePlaylist(playlist)
                checkPhoneStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!loadSaved(playlistId)) _error.value = e.errorText()
                return@launch
            }
            loadMore()
        }
    }

    /** Shows the playlist as it was last seen. Returns false if it never was. */
    private suspend fun loadSaved(playlistId: String): Boolean {
        val saved = cache.loadPlaylist(playlistId) ?: return false
        _playlist.value = saved.playlist
        val videos =
            withContext(Dispatchers.IO) { saved.orderedVideos { taOfflineStore.savedVideo(it) } }
        _videos.value = TaListState(items = videos, page = 1, hasMore = false)
        _offline.value = true
        _error.value = null
        checkPhoneStatus()
        return true
    }

    /**
     * Reads the playlist and the videos shown so far again, on coming back to the page, so a video
     * taken out of it or added to it meanwhile, such as on the video's page, shows that. In place:
     * the list keeps where it was scrolled to. Not the first time, which [load] does, nor in
     * offline mode. A saved copy shown as TubeArchivist couldn't be reached is tried again.
     */
    fun reload() {
        val playlistId = playlistId ?: return
        if (_playlist.value == null || appPreferences.getValue(appPreferences.offlineMode)) return
        if (reloadJob?.isActive == true) return
        reloadJob = viewModelScope.launch {
            val playlist =
                try {
                    taApi.getPlaylist(playlistId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not read playlist $playlistId again")
                    return@launch
                }
            if (this@TaPlaylistViewModel.playlistId != playlistId) return@launch
            _playlist.value = playlist
            _error.value = null
            if (_offline.value) {
                // Back in touch: the list from TubeArchivist again, from the top
                _offline.value = false
                _videos.value = TaListState()
                loadMore()
                checkPhoneStatus()
                return@launch
            }
            _videos.reloadInPlace(
                key = { it.youtubeId },
                isCurrent = { this@TaPlaylistViewModel.playlistId == playlistId },
            ) { page ->
                taApi.getVideos(page = page, playlist = playlistId)
            }
            cache.savePlaylist(playlist, _videos.value.items)
            checkPhoneStatus()
        }
    }

    /**
     * Takes [video] out of the playlist, one of TubeArchivist's own, as a swipe did: off the list
     * at once, and back where it was if TubeArchivist refuses.
     */
    fun remove(video: TaVideo) {
        val playlistId = playlistId ?: return
        val before = _playlist.value ?: return
        if (!before.isCustom || _offline.value) return
        val index = _videos.value.items.indexOfFirst { it.youtubeId == video.youtubeId }
        if (index < 0) return
        _videos.update { state ->
            state.copy(
                items = state.items.filterNot { it.youtubeId == video.youtubeId },
                total = state.total?.minus(1),
            )
        }
        _playlist.value =
            before.copy(entries = before.entries.filterNot { it.youtubeId == video.youtubeId })
        viewModelScope.launch {
            try {
                val after = taApi.removeFromCustomPlaylist(playlistId, video.youtubeId)
                if (this@TaPlaylistViewModel.playlistId == playlistId) _playlist.value = after
                cache.savePlaylist(after, _videos.value.items)
                MediaChanges.playlistChanged(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (this@TaPlaylistViewModel.playlistId != playlistId) return@launch
                _videos.update { state ->
                    if (state.items.any { it.youtubeId == video.youtubeId }) {
                        state
                    } else {
                        state.copy(
                            items =
                                state.items.toMutableList().apply {
                                    add(index.coerceAtMost(size), video)
                                },
                            total = state.total?.plus(1),
                        )
                    }
                }
                _playlist.update { current ->
                    current
                        ?.takeIf { p -> p.entries.none { it.youtubeId == video.youtubeId } }
                        ?.let { before } ?: current
                }
                _messages.send(e.errorText())
            }
        }
    }

    fun loadMore() {
        val playlistId = playlistId ?: return
        if (_offline.value) return
        viewModelScope.launch {
            _videos.loadNextPage(key = { it.youtubeId }) { page ->
                taApi.getVideos(page = page, playlist = playlistId)
            }
            if (_offline.value) {
                // A page that failed after the saved copy came up doesn't count
                _videos.update { it.copy(error = null, loading = false, hasMore = false) }
                return@launch
            }
            // Kept for when TubeArchivist can't be reached
            if (_videos.value.error == null) {
                _playlist.value?.let { playlist ->
                    cache.savePlaylist(playlist, _videos.value.items)
                }
            }
        }
    }
}

// How often the phone's copy is checked while the playlist downloads
private const val STATUS_CHECK_MS = 3_000L
