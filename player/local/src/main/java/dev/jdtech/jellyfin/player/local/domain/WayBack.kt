package dev.jdtech.jellyfin.player.local.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The way back after a jump to a time in the comments, for both players: where it played before is
 * offered for ten seconds, or until it's taken or turned down.
 */
class WayBack(
    private val scope: CoroutineScope,
    /** Where it plays now; null while nothing does. */
    private val position: () -> Long?,
    private val playFrom: (positionMs: Long) -> Unit,
) {
    private val _offered = MutableStateFlow<Long?>(null)
    /** Where it played before, in milliseconds, while that's offered. */
    val offered: StateFlow<Long?> = _offered.asStateFlow()

    private var ending: Job? = null

    /** Plays on from [positionMs]. After several jumps in a row it's back to before the first. */
    fun jumpTo(positionMs: Long) {
        val before = _offered.value ?: position() ?: return
        playFrom(positionMs)
        _offered.value = before
        ending?.cancel()
        ending = scope.launch {
            delay(STAYS_MS)
            _offered.value = null
        }
    }

    fun goBack() {
        val before = _offered.value ?: return
        close()
        playFrom(before)
    }

    /** It's turned down, or something else plays. */
    fun close() {
        ending?.cancel()
        ending = null
        _offered.value = null
    }

    private companion object {
        const val STAYS_MS = 10_000L
    }
}
