package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaEpisodeFinder
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistContent
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistOrder
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A playlist's page. */
data class TaPlaylistState(
    val playlist: TaPlaylist? = null,
    /** Its videos in [order]. */
    val videos: List<TaVideo> = emptyList(),
    val order: TaPlaylistOrder = TaPlaylistOrder.PLAYLIST,
    /** From the copy saved on the phone, in offline mode or as TubeArchivist can't be reached. */
    val offline: Boolean = false,
    /** Some videos may still have only a title. */
    val loading: Boolean = true,
    /** A change that takes a while is being made, such as another name. */
    val busy: Boolean = false,
    val error: String? = null,
) {
    /** One of TubeArchivist's own, which can be changed now. */
    val editable: Boolean
        get() = playlist?.isCustom == true && !offline && !busy
}

@HiltViewModel
class TaPlaylistViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val library: TaLibrary,
    private val playlists: TaPlaylistRepository,
    private val taEpisodes: TaEpisodeFinder,
    private val playlistDownloader: TaPlaylistDownloader,
) : ViewModel() {
    private val _state = MutableStateFlow(TaPlaylistState())
    val state = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _play = Channel<TaPlayRequest>(Channel.BUFFERED)
    /** Asks the page to start the player. */
    val play = _play.receiveAsFlow()

    private val _removed = Channel<TaVideoRemoved>(Channel.BUFFERED)
    /** A video was taken out, to offer putting it back. */
    val removed = _removed.receiveAsFlow()

    private val _moved = Channel<String?>(Channel.BUFFERED)
    /** Asks for another playlist's page in this one's place, or none for null once it's deleted. */
    val moved = _moved.receiveAsFlow()

    /** How far adding this playlist to the phone's downloads has come, while it's going on. */
    val downloadProgress =
        playlistDownloader.progress
            .map { progress -> playlistId?.let { progress[it] } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _downloadResults = Channel<TaPlaylistDownloadResult>(Channel.BUFFERED)
    /** What adding the playlist to the phone's downloads came to, kept while the screen is off. */
    val downloadResults = _downloadResults.receiveAsFlow()

    private var playlistId: String? = null

    // The videos in the playlist's own order, which the page's order is made from
    private var ownOrder: List<TaVideo> = emptyList()

    // Changes on their way to TubeArchivist: until the last is in, its answers are behind the page
    private var changesUnderway = 0

    private val _phoneStatus = MutableStateFlow<TaPlaylistPhoneStatus?>(null)
    /** How much of the playlist is on the phone; null until checked. */
    val phoneStatus = _phoneStatus.asStateFlow()

    // Whether the page was asked to make way, which it's only told once
    private var left = false

    private fun leave(newId: String?) {
        if (left) return
        left = true
        _moved.trySend(newId)
    }

    private var statusJob: Job? = null
    private var loadJob: Job? = null

    init {
        // Watched in the player or on a video's page
        library.followWatchedVideos(
            viewModelScope,
            shows = { id -> ownOrder.any { it.youtubeId == id } },
        ) { id, player ->
            show(ownOrder.map { if (it.youtubeId == id) it.copy(player = player) else it })
        }
        viewModelScope.launch {
            playlistDownloader.results.collect {
                if (it.playlistId == playlistId) _downloadResults.send(it)
            }
        }
        // Videos put in it or taken out of it elsewhere, as from a video's menu
        viewModelScope.launch { MediaChanges.playlists.collect { if (it == playlistId) reload() } }
        // Renamed or deleted on another device
        viewModelScope.launch {
            MediaChanges.playlistsGone.collect {
                if (it.playlistId == playlistId && changesUnderway == 0) leave(it.newId)
            }
        }
        // Videos downloaded or deleted on their own pages count towards what's on the phone
        viewModelScope.launch {
            MediaChanges.changes.filterIsInstance<MediaChanges.Downloads>().collect {
                if (_phoneStatus.value != null) checkPhoneStatus()
            }
        }
    }

    // Loading

    /** Shows the playlist, or brings it up to date on coming back to its page. */
    fun load(playlistId: String) {
        if (this.playlistId != playlistId) {
            this.playlistId = playlistId
            _state.value = TaPlaylistState(order = playlists.order(playlistId))
        }
        reload()
    }

    /**
     * Reads the playlist again in place: the list keeps where it was scrolled to. Not while a
     * change is on its way, which reads it again after.
     */
    private fun reload() {
        val playlistId = playlistId ?: return
        if (changesUnderway > 0 || left) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                val first = _state.value.playlist == null
                playlists.content(playlistId, keptFirst = first).collect { show(it) }
                checkPhoneStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    if (it.playlist == null) it.copy(error = e.errorText(), loading = false)
                    else it.copy(loading = false)
                }
            }
        }
    }

    private fun show(content: TaPlaylistContent) {
        ownOrder = content.videos
        _state.update {
            it.copy(
                playlist = content.playlist,
                videos = it.order.apply(content.videos),
                offline = content.saved,
                loading = !content.complete,
                error = null,
            )
        }
    }

    private fun show(videos: List<TaVideo>) {
        ownOrder = videos
        _state.update { it.copy(videos = it.order.apply(videos)) }
    }

    /** Lists and plays the playlist in another order, on this phone only. */
    fun setOrder(order: TaPlaylistOrder) {
        val playlistId = playlistId ?: return
        playlists.setOrder(playlistId, order)
        _state.update { it.copy(order = order, videos = order.apply(ownOrder)) }
    }

    // Playing

    /** Plays the playlist from its first video that Jellyfin has. */
    fun playAll() {
        val playlistId = playlistId ?: return
        val videos = _state.value.videos
        viewModelScope.launch {
            for (video in videos) {
                val episodeId = taEpisodes.findOrNull(video.youtubeId, video.title) ?: continue
                _play.send(
                    TaPlayRequest(
                        episodeId = episodeId,
                        positionSeconds =
                            video.player?.takeIf { !it.watched && !_state.value.offline }?.position,
                        playlistId = playlistId,
                        videoId = video.youtubeId,
                    )
                )
                return@launch
            }
            _messages.send(TaMessages.NOTHING_PLAYABLE)
        }
    }

    // Changing the playlist, one of TubeArchivist's own

    /** Takes [video] out, off the list at once. */
    fun remove(video: TaVideo) {
        val index = ownOrder.indexOfFirst { it.youtubeId == video.youtubeId }
        if (index < 0) return
        val after = ownOrder.getOrNull(index - 1)?.youtubeId
        edit(ownOrder - video) { id ->
            playlists.remove(id, listOf(video.youtubeId))
            _removed.send(TaVideoRemoved(video, after))
        }
    }

    /** Puts a video that was taken out back where it was. */
    fun putBack(removed: TaVideoRemoved) {
        val video = removed.video
        val index = ownOrder.indexOfFirst { it.youtubeId == removed.after } + 1
        edit(ownOrder.toMutableList().apply { add(index, video) }) { id ->
            playlists.putBack(id, video.youtubeId, removed.after)
        }
    }

    /** Moves [videoId] to right after [after], or to the top for null. */
    fun move(videoId: String, after: String?) {
        val video = ownOrder.firstOrNull { it.youtubeId == videoId } ?: return
        val rest = ownOrder - video
        val moved = rest.toMutableList()
        moved.add(rest.indexOfFirst { it.youtubeId == after } + 1, video)
        if (moved == ownOrder) return
        edit(moved) { playlists.move(it, videoId, after) }
    }

    fun moveToTop(videoId: String) = move(videoId, null)

    fun moveToBottom(videoId: String) =
        move(videoId, ownOrder.lastOrNull { it.youtubeId != videoId }?.youtubeId)

    /** Takes out every video that was watched to its end. */
    fun removeWatched() {
        val watched = ownOrder.filter { it.player?.watched == true }
        if (watched.isEmpty()) {
            _messages.trySend(TaMessages.NONE_WATCHED)
            return
        }
        edit(ownOrder - watched.toSet()) { id ->
            playlists.remove(id, watched.map { it.youtubeId })
            _messages.send(TaMessages.WATCHED_REMOVED + watched.size)
        }
    }

    /** Shows [videos] at once, and what TubeArchivist has once [change] is done or refused. */
    private fun edit(videos: List<TaVideo>, change: suspend (playlistId: String) -> Unit) {
        val playlistId = playlistId ?: return
        if (!_state.value.editable) return
        loadJob?.cancel()
        show(videos)
        changesUnderway++
        viewModelScope.launch {
            try {
                change(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            } finally {
                changesUnderway--
                reload()
            }
        }
    }

    fun rename(name: String) {
        if (name.isBlank() || name.trim() == _state.value.playlist?.name) return
        busy { id ->
            leave(playlists.rename(id, name.trim()).id)
            _messages.send(TaMessages.PLAYLIST_RENAMED)
        }
    }

    fun delete() = busy { id ->
        playlists.delete(id)
        _messages.send(TaMessages.PLAYLIST_DELETED)
        leave(null)
    }

    /** Makes a playlist of the user's own with the same videos, in the order they're listed. */
    fun copyTo(name: String) {
        if (name.isBlank()) return
        val videoIds = _state.value.videos.map { it.youtubeId }
        busy {
            playlists.create(name.trim(), videoIds)
            _messages.send(TaMessages.PLAYLIST_COPIED)
        }
    }

    private fun busy(change: suspend (playlistId: String) -> Unit) {
        val playlistId = playlistId ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        // The page is let go of before the playlist changes under it
        changesUnderway++
        viewModelScope.launch {
            try {
                change(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            } finally {
                changesUnderway--
                _state.update { it.copy(busy = false) }
            }
        }
    }

    // On the phone

    /**
     * Checks how much of the playlist is on the phone, and keeps checking while its videos are
     * downloading, so the button changes once they're all in.
     */
    fun checkPhoneStatus() {
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            while (true) {
                val playlist = _state.value.playlist ?: return@launch
                val status = playlistDownloader.phoneStatus(playlist)
                _phoneStatus.value = status
                val adding = playlist.id in playlistDownloader.progress.value
                if (status != TaPlaylistPhoneStatus.DOWNLOADING && !adding) return@launch
                delay(STATUS_CHECK_MS)
            }
        }
    }

    /** Adds all of the playlist's videos to the phone's download queue. */
    fun downloadAll() {
        val playlist = _state.value.playlist ?: return
        playlistDownloader.downloadAll(playlist)
        checkPhoneStatus()
    }

    // The server side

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
        val before = _state.value.playlist ?: return
        _state.update { it.copy(playlist = change(before)) }
        viewModelScope.launch {
            try {
                action(before.id)
                playlists.tellOthers(before.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(playlist = before) }
                _messages.send(e.errorText())
            }
        }
    }
}

/** A video taken out of a playlist, and the one it came after. */
data class TaVideoRemoved(val video: TaVideo, val after: String?)

// How often the phone's copy is checked while the playlist downloads
private const val STATUS_CHECK_MS = 3_000L
