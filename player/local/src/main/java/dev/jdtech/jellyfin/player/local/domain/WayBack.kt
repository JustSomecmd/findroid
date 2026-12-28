package dev.jdtech.jellyfin.player.local.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The way back after a jump to a time in the comments, or after going back for who fell asleep, for
 * both players: where it played before is offered for ten seconds, or until it's taken or turned
 * down.
 */
class WayBack(
    private val scope: CoroutineScope,
    /** Where it plays now; null while nothing does. */
    private val position: () -> Long?,
    private val playFrom: (positionMs: Long) -> Unit,
    private val isPlaying: () -> Boolean,
) {
    private val _offered = MutableStateFlow<Long?>(null)
    /** Where it played before, in milliseconds, while that's offered. */
    val offered: StateFlow<Long?> = _offered.asStateFlow()

    private var ending: Job? = null

    /** What takes it back there. */
    private var way: (() -> Unit)? = null

    /** Plays on from [positionMs]. After several jumps in a row it's back to before the first. */
    fun jumpTo(positionMs: Long) {
        val before = _offered.value ?: position() ?: return
        if (_offered.value == null) way = { playFrom(before) }
        playFrom(positionMs)
        _offered.value = before
        ending?.cancel()
        ending = scope.launch {
            delay(STAYS_MS)
            _offered.value = null
        }
    }

    /**
     * Offers the way back to [positionMs], which [goBack] takes. The ten seconds count only while
     * it plays, so it's still there for who comes back to a player that waits.
     */
    fun offer(positionMs: Long, goBack: () -> Unit) {
        way = goBack
        _offered.value = positionMs
        ending?.cancel()
        ending = scope.launch {
            var left = STAYS_MS
            while (left > 0) {
                delay(STEP_MS)
                if (isPlaying()) left -= STEP_MS
            }
            _offered.value = null
        }
    }

    fun goBack() {
        if (_offered.value == null) return
        val taken = way
        close()
        taken?.invoke()
    }

    /** It's turned down, or something else plays. */
    fun close() {
        ending?.cancel()
        ending = null
        way = null
        _offered.value = null
    }

    private companion object {
        const val STAYS_MS = 10_000L
        const val STEP_MS = 1_000L
    }
}
