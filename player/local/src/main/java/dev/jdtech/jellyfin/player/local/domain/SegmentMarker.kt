package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import java.util.UUID
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A part of a video on its way to being marked, or just taken away, in the player's milliseconds.
 */
sealed interface Marking {
    val step: MarkingStep

    /** Its start is marked. Its end is where the video gets to. */
    data class Started(val startMs: Long) : Marking {
        override val step = MarkingStep.STARTED
    }

    /** Both ends are there, to look at before it's saved. */
    data class Draft(
        val id: String,
        val startMs: Long,
        val endMs: Long,
        /** One of [CoordinatorSegment.CATEGORIES]. */
        val category: String,
        /** Not saved before. */
        val isNew: Boolean,
    ) : Marking {
        override val step = MarkingStep.DRAFT
    }

    /** Taken away, for as long as that can be undone. */
    data class Deleted(val segment: CoordinatorSegment) : Marking {
        override val step = MarkingStep.DELETED
    }
}

/** How far a [Marking] is, for what needn't know where its ends are. */
enum class MarkingStep {
    STARTED,
    DRAFT,
    DELETED,
}

/**
 * Marks a part of the video by hand, to be skipped from then on: a press at its start, another at
 * its end, and a look at it before it's saved. A press within one that's marked already opens that.
 */
class SegmentMarker(private val scope: CoroutineScope, private val host: Host) {
    /** The player, and where the segments go. */
    interface Host {
        val positionMs: Long
        /** Null while it isn't known. */
        val durationMs: Long?

        /** Whether it plays, or would once it's loaded. */
        val plays: Boolean

        /** What was marked in the video before. */
        val marked: List<CoordinatorSegment>

        fun seekTo(positionMs: Long)

        /** Plays on from where it is, or goes on to what follows when that's the end. */
        fun play()

        fun pause()

        /** Whether many seeks follow each other now, which the picture is to keep up with. */
        fun keepUp(held: Boolean)

        fun save(segment: CoordinatorSegment)

        fun delete(segmentId: String)
    }

    private val _marking = MutableStateFlow<Marking?>(null)
    val marking: StateFlow<Marking?> = _marking.asStateFlow()

    /** The segment being changed, which isn't skipped meanwhile. */
    val editedId: String?
        get() = (_marking.value as? Marking.Draft)?.id

    /** How long the video is, for as far as its end can go. */
    val lengthMs: Long
        get() = host.durationMs ?: Long.MAX_VALUE

    /**
     * Whether the video stands still at an end that was moved. Nothing else is skipped meanwhile,
     * so that's what shows.
     */
    var placing = false
        private set

    /** Whether it played until then, so it goes on once this is over. */
    private var playsOn = false

    /**
     * Whether the video was taken to its end with a start marked, to have the segment end there.
     */
    private var waitsAtEnd = false

    private var trying: Job? = null
    private var leaving: Job? = null

    /**
     * The button: marks the start here, or the end once there's a start. False when that would make
     * it too short.
     */
    fun press(): Boolean {
        if (_marking.value is Marking.Started) return end()
        val at = host.positionMs
        val here = host.marked.firstOrNull { at in it.startMs..<it.endMs }
        show(here?.toDraft() ?: Marking.Started(at))
        return true
    }

    /** It ends here. When the video went back since the start, that's where it ends instead. */
    fun end(): Boolean {
        val startMs = (_marking.value as? Marking.Started)?.startMs ?: return true
        val at = host.positionMs
        val from = minOf(startMs, at)
        val to = maxOf(startMs, at)
        if (to - from < SHORTEST_MS) return false
        val id = UUID.randomUUID().toString()
        // It only goes on after the card, when it played until it was taken to the end
        val after = playsOn
        playsOn = false
        show(Marking.Draft(id, from, to, CoordinatorSegment.SPONSOR, isNew = true))
        playsOn = after
        return true
    }

    /** Opens one that was marked before. */
    fun edit(segmentId: String) {
        host.marked.firstOrNull { it.id == segmentId }?.let { show(it.toDraft()) }
    }

    /**
     * Moves the start, and shows what's there. Gives how far it moved, which is less than [byMs]
     * where it can't go further.
     */
    fun shiftStart(byMs: Long): Long {
        val draft = _marking.value as? Marking.Draft ?: return 0
        val to = (draft.startMs + byMs).coerceIn(0, maxOf(0, draft.endMs - SHORTEST_MS))
        place(draft.copy(startMs = to), to)
        return to - draft.startMs
    }

    /** Moves the end, as [shiftStart] does the start. */
    fun shiftEnd(byMs: Long): Long {
        val draft = _marking.value as? Marking.Draft ?: return 0
        val from = draft.startMs + SHORTEST_MS
        val to = (draft.endMs + byMs).coerceIn(from, maxOf(from, lengthMs))
        place(draft.copy(endMs = to), to)
        return to - draft.endMs
    }

    private fun place(draft: Marking.Draft, atMs: Long) {
        trying?.cancel()
        placing = true
        if (host.plays) {
            playsOn = true
            host.pause()
        }
        if (host.positionMs != atMs) host.seekTo(atMs)
        _marking.value = draft
    }

    /**
     * The video got to its end, or was [takenThere] by hand. Whether what follows waits for the
     * segment, which would be lost with it: one that's being looked at, or one that has a start
     * when they took the video to its end to put the other there. It goes on after that, unless the
     * video stood still before.
     */
    fun holdsEnd(takenThere: Boolean = false): Boolean =
        when (_marking.value) {
            is Marking.Draft -> {
                if (!placing) playsOn = true
                true
            }
            is Marking.Started -> {
                if (takenThere) waitsAtEnd = true
                if (takenThere && host.plays) {
                    playsOn = true
                    host.pause()
                }
                waitsAtEnd
            }
            else -> false
        }

    /** The video isn't at its end any more, or plays on from there after all. */
    fun leavesEnd() {
        waitsAtEnd = false
    }

    /** Whether an end is being dragged, for the picture to keep up with it. */
    fun hold(held: Boolean) = host.keepUp(held)

    fun pick(category: String) {
        val draft = _marking.value as? Marking.Draft ?: return
        _marking.value = draft.copy(category = category)
    }

    /** Plays from a little before it and skips it, as it will be. */
    fun tryIt() {
        val draft = _marking.value as? Marking.Draft ?: return
        trying?.cancel()
        placing = false
        playsOn = false
        trying = scope.launch {
            host.seekTo((draft.startMs - LEAD_MS).coerceAtLeast(0))
            host.play()
            while (true) {
                val at = host.positionMs
                // They went on from there by hand
                if (at >= draft.endMs) break
                if (at >= draft.startMs) {
                    host.seekTo(draft.endMs)
                    break
                }
                delay((draft.startMs - at).coerceAtMost(LOOK_MS))
            }
        }
    }

    fun save() {
        val draft = _marking.value as? Marking.Draft ?: return
        host.save(
            CoordinatorSegment(
                id = draft.id,
                start = draft.startMs / 1000.0,
                end = draft.endMs / 1000.0,
                category = draft.category,
            )
        )
        show(null)
    }

    /** Takes one that was marked before away, which can be undone for a while. */
    fun delete() {
        val draft = _marking.value as? Marking.Draft ?: return
        val segment = host.marked.firstOrNull { it.id == draft.id }
        host.delete(draft.id)
        show(segment?.let(Marking::Deleted))
        if (segment == null) return
        leaving = scope.launch {
            delay(UNDO_MS)
            show(null)
        }
    }

    fun undoDelete() {
        val deleted = _marking.value as? Marking.Deleted ?: return
        host.save(deleted.segment)
        show(null)
    }

    /** Out of looking at it: a new one is back at its start, so that isn't lost by accident. */
    fun back() {
        val draft = _marking.value as? Marking.Draft ?: return
        show(if (draft.isNew) Marking.Started(draft.startMs) else null)
    }

    /** Nothing is marked after all, or another video plays. */
    fun close() = show(null)

    private fun show(marking: Marking?) {
        trying?.cancel()
        leaving?.cancel()
        _marking.value = marking
        placing = false
        waitsAtEnd = false
        if (playsOn) host.play()
        playsOn = false
    }

    private val CoordinatorSegment.startMs: Long
        get() = (start * 1000).roundToLong()

    private val CoordinatorSegment.endMs: Long
        get() = (end * 1000).roundToLong()

    private fun CoordinatorSegment.toDraft() =
        Marking.Draft(id, startMs, endMs, category, isNew = false)

    private companion object {
        const val SHORTEST_MS = 1_000L
        const val LEAD_MS = 2_000L
        const val LOOK_MS = 50L
        const val UNDO_MS = 5_000L
    }
}
