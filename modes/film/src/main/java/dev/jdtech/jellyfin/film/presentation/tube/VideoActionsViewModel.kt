package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.toQueueEntry
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaVideoRemover
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * What a video's menu does, wherever in the app the video is shown: putting it in the play queue,
 * Watch Later and playlists.
 */
@HiltViewModel
class VideoActionsViewModel
@Inject
constructor(
    private val playQueue: PlayQueueStore,
    private val playlists: TaPlaylistRepository,
    private val repository: JellyfinRepository,
    private val jrwiShowNext: JrwiShowNext,
    private val appPreferences: AppPreferences,
    videoRemover: TaVideoRemover,
) : ViewModel() {
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        // Known a while after a video was deleted, by when its page is closed
        viewModelScope.launch {
            videoRemover.ignored.collect {
                _messages.send(if (it.missing > 0) TaMessages.NOT_IGNORED else TaMessages.IGNORED)
            }
        }
    }

    private val _own = MutableStateFlow<List<TaPlaylist>?>(null)
    /** TubeArchivist's own playlists, which videos can be saved to. Null while loading. */
    val own = _own.asStateFlow()

    /** Whether TubeArchivist may be asked, which everything but the play queue needs. */
    val online: Boolean
        get() = !appPreferences.getValue(appPreferences.offlineMode)

    /** What waits in the play queue. */
    val queue = playQueue.queue

    fun playNext(entries: List<PlayQueueEntry>) {
        playQueue.playNext(entries)
        _messages.trySend(TaMessages.PLAYS_NEXT)
    }

    fun addToQueue(entries: List<PlayQueueEntry>) {
        playQueue.addLast(entries)
        _messages.trySend(TaMessages.QUEUED)
    }

    fun removeFromQueue(entries: List<PlayQueueEntry>) {
        entries.forEach { playQueue.remove(it.key) }
        _messages.trySend(TaMessages.UNQUEUED)
    }

    /**
     * What waits in the queue for the JRWI episode [item], from its show [showName], with
     * Jellyfin's copy of its video looked up. Null when it has none.
     */
    suspend fun jrwiEntry(item: JrwiItem, showName: String?): PlayQueueEntry? {
        val episode =
            try {
                jrwiShowNext.videoEpisodeId(item)?.let { repository.getEpisode(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load the video of ${item.id}")
                null
            }
        return item.toQueueEntry(episode, showName)
    }

    fun saveForLater(videoIds: List<String>) = change {
        playlists.saveForLater(videoIds)
        _messages.send(TaMessages.SAVED_FOR_LATER)
    }

    fun loadOwn() {
        _own.value = null
        viewModelScope.launch {
            _own.value =
                try {
                    playlists.own()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _messages.send(e.errorText())
                    emptyList()
                }
        }
    }

    /** Adds the videos to one of TubeArchivist's own playlists, or takes them out. */
    fun setInPlaylist(playlist: TaPlaylist, videoIds: List<String>, inPlaylist: Boolean) = change {
        val changed =
            if (inPlaylist) playlists.add(playlist.id, videoIds)
            else playlists.remove(playlist.id, videoIds)
        _own.update { all -> all?.map { if (it.id == changed?.id) changed else it } }
    }

    /** Makes a playlist in TubeArchivist with the videos in it. */
    fun create(name: String, videoIds: List<String>) {
        if (name.isBlank()) return
        change {
            val made = playlists.create(name.trim(), videoIds)
            _own.update { listOf(made) + it.orEmpty() }
            _messages.send(TaMessages.SAVED_TO_PLAYLIST + made.name)
        }
    }

    private fun change(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.errorText())
            }
        }
    }
}
