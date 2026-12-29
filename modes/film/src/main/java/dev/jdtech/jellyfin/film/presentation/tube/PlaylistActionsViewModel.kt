package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.toQueueEntry
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * What a playlist's menu does where it's held among the others, without going to its page. Its
 * videos are looked up once they're needed, as the list of playlists doesn't have them.
 */
@HiltViewModel
class PlaylistActionsViewModel
@Inject
constructor(
    private val playlists: TaPlaylistRepository,
    private val playQueue: PlayQueueStore,
    private val appPreferences: AppPreferences,
) : ViewModel() {
    private val _messages = Channel<TaMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** What waits in the play queue. */
    val queue = playQueue.queue

    /** Whether TubeArchivist may be asked, which everything but the play queue needs. */
    val online: Boolean
        get() = !appPreferences.getValue(appPreferences.offlineMode)

    fun playNext(playlist: TaPlaylist) = change {
        playQueue.playNext(videosOf(playlist).map { it.toQueueEntry() })
        _messages.send(TaNotice.PLAYS_NEXT)
    }

    fun addToQueue(playlist: TaPlaylist) = change {
        playQueue.addLast(videosOf(playlist).map { it.toQueueEntry() })
        _messages.send(TaNotice.QUEUED)
    }

    /** Looks up the videos of [playlist] for [use], which opens the playlists to save them to. */
    fun withVideos(playlist: TaPlaylist, use: (List<TaVideo>) -> Unit) = change {
        use(videosOf(playlist))
    }

    /** Takes out every video that was watched to its end. */
    fun removeWatched(playlist: TaPlaylist) = change {
        val watched = videosOf(playlist).filter { it.player?.watched == true }
        if (watched.isEmpty()) {
            _messages.send(TaNotice.NONE_WATCHED)
        } else {
            playlists.remove(playlist.id, watched.map { it.youtubeId })
            _messages.send(TaMessage.WatchedRemoved(watched.size))
        }
    }

    fun rename(playlist: TaPlaylist, name: String) {
        if (name.isBlank() || name.trim() == playlist.name) return
        change {
            playlists.rename(playlist.id, name.trim())
            _messages.send(TaNotice.PLAYLIST_RENAMED)
        }
    }

    /** Makes a playlist of the user's own with the same videos, in the order they're listed. */
    fun copyTo(playlist: TaPlaylist, name: String) {
        if (name.isBlank()) return
        change {
            playlists.create(name.trim(), videosOf(playlist).map { it.youtubeId })
            _messages.send(TaNotice.PLAYLIST_COPIED)
        }
    }

    fun delete(playlist: TaPlaylist) = change {
        playlists.delete(playlist.id)
        _messages.send(TaNotice.PLAYLIST_DELETED)
    }

    /** Its videos in the order picked for it on this phone, as its page has them. */
    private suspend fun videosOf(playlist: TaPlaylist): List<TaVideo> =
        playlists.order(playlist.id).apply(playlists.content(playlist.id).last().videos)

    private fun change(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asMessage())
            }
        }
    }
}
