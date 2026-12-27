package dev.jdtech.jellyfin.player.local.presentation

import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The TubeArchivist playlist the video player plays from, when it's from one: its videos as the
 * player shows them, whether it loops, and where it is, for carrying on with it from Home. The
 * order its videos play in, and which one plays, are the [playlistManager]'s.
 */
internal class VideoPlaylist(
    private val scope: CoroutineScope,
    private val playlistManager: PlaylistManager,
    private val playlists: TaPlaylistRepository,
    private val sessions: TaPlaylistSessions,
) {
    private val _playing = MutableStateFlow<PlayingPlaylist?>(null)

    /** The playlist being played, or null when what plays was started without one. */
    val playing: StateFlow<PlayingPlaylist?> = _playing.asStateFlow()

    // Its videos as loaded, by their YouTube IDs
    private var videos: Map<String, TaVideo> = emptyMap()
    private var videosJob: Job? = null

    /**
     * Gets the playlist [playlistId] ready to play from, or none for null. When it can't be loaded,
     * the video plays without it.
     */
    suspend fun load(playlistId: String?) {
        videosJob?.cancel()
        videos = emptyMap()
        _playing.value = null
        val loaded =
            try {
                playlistId?.let { playlists.playable(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load playlist $playlistId, playing the video alone")
                null
            }
        playlistManager.setTubeArchivistPlaylist(loaded)
        if (playlistId == null || loaded == null) return
        _playing.value = PlayingPlaylist(id = playlistId, name = loaded.playlist.name)
        refresh()
    }

    /**
     * Loads its videos again, with how far each was watched, as the playlist opens: what the phone
     * knows of them first, until TubeArchivist answers with them in full.
     */
    fun refresh() {
        val playlistId = _playing.value?.id ?: return
        videosJob?.cancel()
        videosJob = scope.launch {
            try {
                val first = videos.isEmpty()
                playlists.content(playlistId, keptFirst = first).collect { content ->
                    videos = content.videos.associateBy { it.youtubeId }
                    show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the videos of playlist $playlistId")
            }
        }
    }

    /** Whether a video of the play queue plays, which isn't in the playlist. */
    var playsQueued: Boolean = false
        set(value) {
            field = value
            show()
        }

    /** Shows it as it's played: its order, and where it is. */
    fun show() {
        _playing.update { playlist ->
            playlist?.copy(
                videos = playlistManager.taVideoIds.mapNotNull(videos::get),
                currentVideoId = playlistManager.currentTaVideoId.takeIf { !playsQueued },
                shuffle = playlistManager.shuffled,
            )
        }
    }

    /** Whether it starts over after its last video. */
    fun setLoop(enabled: Boolean) {
        _playing.update { it?.copy(loop = enabled) }
    }

    /** Notes where it is, so Home can carry on from there. */
    fun rememberPlace() {
        playlistManager.currentTaVideoId?.let(::remember)
    }

    /** Its video ended without another one following: it carries on from the next one next time. */
    fun rememberNext() {
        val next = playlistManager.nextTaVideoId
        if (next != null) remember(next) else forget()
    }

    /** Watched to the end of the playlist: there's nothing to carry on with. */
    fun forgetAtEnd() {
        if (playlistManager.nextTaVideoId == null) forget()
    }

    private fun remember(videoId: String) {
        _playing.value?.let { sessions.update(it.id, it.name, videoId) }
    }

    private fun forget() {
        _playing.value?.let { sessions.remove(it.id) }
    }
}
