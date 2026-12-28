package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.toQueueEntry
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.TaVideoRemover
import dev.jdtech.jellyfin.tubearchivist.TaWatchedMarks
import dev.jdtech.jellyfin.tubearchivist.playedAs
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Whether a video a menu is open for was watched and seen. */
data class VideoMarks(val videoId: String, val watched: Boolean, val seen: Boolean)

/**
 * What a video's menu does, wherever in the app the video is shown: putting it in the play queue,
 * Watch Later and playlists, and marking it watched and seen.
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
    private val watchedMarks: TaWatchedMarks,
    private val seenVideos: TaSeenVideos,
    private val offlineStore: TaOfflineStore,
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

    /** The TubeArchivist video a download is, with the phone's mark; null for anything else. */
    suspend fun videoOf(item: FindroidItem): TaVideo? =
        withContext(Dispatchers.IO) {
            (item as? FindroidEpisode)?.let { episode ->
                offlineStore
                    .videoIdForItem(episode.id)
                    ?.let { offlineStore.savedVideo(it) }
                    ?.playedAs(episode)
            }
        }

    private val _marks = MutableStateFlow<VideoMarks?>(null)

    /** How the video the menu is open for is marked, which says what the menu offers. */
    val marks = _marks.asStateFlow()
    private var looking: Job? = null

    /** Looks up how [video] is marked: at once as far as the phone knows, then as it is. */
    fun lookUp(video: TaVideo) {
        looking?.cancel()
        _marks.value =
            VideoMarks(
                videoId = video.youtubeId,
                watched = video.player?.watched == true,
                seen = video.youtubeId in seenVideos.seen.value,
            )
        looking = viewModelScope.launch {
            val seen = video.youtubeId in seenVideos.seenAmong(listOf(video))
            _marks.update { it?.copy(seen = seen) }
        }
    }

    fun setWatched(video: TaVideo, watched: Boolean) = change {
        watchedMarks.set(video, watched)
        _messages.send(
            (if (watched) TaMessages.MARKED_WATCHED else TaMessages.MARKED_UNWATCHED) + 1
        )
    }

    fun setSeen(video: TaVideo, seen: Boolean) = change {
        if (seen) seenVideos.markSeen(listOf(video.youtubeId))
        else seenVideos.markUnseen(listOf(video))
        _messages.send(
            when {
                seen -> TaMessages.VIDEOS_SEEN + 1
                seenVideos.unseenStaysHere() -> TaMessages.MARKED_UNSEEN_HERE
                else -> TaMessages.VIDEOS_UNSEEN + 1
            }
        )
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
