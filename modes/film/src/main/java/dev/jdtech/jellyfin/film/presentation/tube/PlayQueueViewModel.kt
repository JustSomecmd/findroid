package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.playqueue.PlayQueue
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.tubearchivist.TaEpisodeFinder
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** The play queue's page: what waits in it, in the order it will play. */
@HiltViewModel
class PlayQueueViewModel
@Inject
constructor(private val store: PlayQueueStore, private val taEpisodes: TaEpisodeFinder) :
    ViewModel() {
    val queue = store.queue

    private val _play = Channel<PlayQueuePlay>(Channel.BUFFERED)
    /** Asks the page to start the player with one of the videos. */
    val play = _play.receiveAsFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** Plays [entry], leaving the others in the queue, or the first that Jellyfin has for null. */
    fun play(entry: PlayQueueEntry? = null) {
        viewModelScope.launch {
            for (candidate in entry?.let { listOf(it) } ?: queue.value.entries) {
                val itemId =
                    candidate.itemId?.let(UUID::fromString)
                        ?: candidate.videoId?.let { taEpisodes.findOrNull(it, candidate.title) }
                if (itemId != null) {
                    // It leaves the queue as it starts in the player
                    _play.send(PlayQueuePlay(candidate, itemId))
                    return@launch
                }
            }
            _messages.send(
                if (entry != null) TaMessages.NOT_IN_JELLYFIN else TaMessages.NOTHING_PLAYABLE
            )
        }
    }

    fun remove(entry: PlayQueueEntry) = store.remove(entry.key)

    fun reorder(keys: List<String>) = store.reorder(keys)

    fun shuffle() = store.shuffle()

    fun clear() = store.clear()

    fun restore(queue: PlayQueue) = store.restore(queue)
}

/** Play [entry], which is the Jellyfin item [itemId]. */
data class PlayQueuePlay(val entry: PlayQueueEntry, val itemId: UUID)
