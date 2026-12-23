package dev.jdtech.jellyfin.playqueue

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The play queue: the videos waiting to be played after the one playing, in either player and
 * before whatever that came from. Only on this phone, where it's kept until it has played or is
 * cleared, also when the app is closed.
 */
@OptIn(FlowPreview::class)
class PlayQueueStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "play_queue.json"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _queue = MutableStateFlow(read())
    val queue: StateFlow<PlayQueue> = _queue.asStateFlow()

    init {
        // Once for a drag or several changes at once
        scope.launch { _queue.drop(1).debounce(SAVE_AFTER_MS).collect { write(it) } }
    }

    /** Before everything else that's waiting. */
    fun playNext(entries: List<PlayQueueEntry>) = _queue.update { it.playNext(entries) }

    /** After everything else that's waiting. */
    fun addLast(entries: List<PlayQueueEntry>) = _queue.update { it.addLast(entries) }

    fun remove(key: String) = _queue.update { it.remove(key) }

    fun reorder(keys: List<String>) = _queue.update { it.reordered(keys) }

    fun shuffle() = _queue.update { it.shuffled() }

    fun clear() = _queue.update { PlayQueue() }

    /** Puts back what was there before something was undone. */
    fun restore(queue: PlayQueue) = _queue.update { queue }

    /**
     * A video that's playing no longer waits: the Jellyfin item [itemId], and [videoId] when it's
     * one of TubeArchivist's.
     */
    fun started(itemId: UUID? = null, videoId: String? = null) = _queue.update { queue ->
        queue.entries
            .filter {
                (videoId != null && it.videoId == videoId) ||
                    (itemId != null && it.itemId == itemId.toString())
            }
            .fold(queue) { left, entry -> left.remove(entry.key) }
    }

    private fun read(): PlayQueue =
        try {
            PlayQueue.decode(file.readFully().decodeToString())
        } catch (_: IOException) {
            // Nothing was ever queued
            PlayQueue()
        }

    private fun write(queue: PlayQueue) {
        try {
            val out = file.startWrite()
            try {
                out.write(queue.encode().encodeToByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            Timber.w(e, "Could not save the play queue")
        }
    }

    private companion object {
        const val SAVE_AFTER_MS = 300L
    }
}
