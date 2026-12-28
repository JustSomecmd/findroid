package dev.jdtech.jellyfin.player.local.domain

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** When a player's sleep timer stops it. */
sealed interface SleepTimer {
    /** Pauses at this moment, in [SystemClock.elapsedRealtime] milliseconds. */
    data class At(val endsAt: Long) : SleepTimer {
        fun millisLeft(now: Long = SystemClock.elapsedRealtime()): Long =
            (endsAt - now).coerceAtLeast(0)
    }

    /** Stops when what plays ends, without the next one playing. */
    data object AtEnd : SleepTimer
}

/**
 * A [timer] on its way from one player to the other, which goes on with what plays: set at
 * [setAtMs], and whether it [goesBack] this time, where that's asked.
 */
class RunningSleep(val timer: SleepTimer, val setAtMs: Long, val goesBack: Boolean) {
    /** When it left the player it was in. */
    val leftAtMs = SystemClock.elapsedRealtime()
}

/**
 * A player's sleep timer, the same in both players: set for a number of minutes or the end of what
 * plays, moved, and turned off. It turns the sound down over the last seconds before it pauses, and
 * then back to how loud it was, for when playing goes on.
 */
class SleepTimerControl(
    private val scope: CoroutineScope,
    /** The player to pause, or null while there's none. */
    private val player: () -> Player?,
    /** How long the sound takes to go quiet before it pauses, asked as the timer is set. */
    private val fadeMs: () -> Long,
    /** Whether whoever set it has paused the player or left it since, so there's nothing to do. */
    private val pausedByHand: () -> Boolean,
    /** Called once the time ran out and the player was paused. */
    private val onPaused: () -> Unit = {},
) {
    private val _timer = MutableStateFlow<SleepTimer?>(null)
    val timer: StateFlow<SleepTimer?> = _timer.asStateFlow()

    private val _asleep = MutableStateFlow(false)

    /**
     * Whether whoever set it may be asleep: while it's on, and once it has stopped what played,
     * until that plays again or somebody is back ([wake]).
     */
    val asleep: StateFlow<Boolean> = _asleep.asStateFlow()

    /** Whether to stop at the end of what plays. */
    val stopsAtEnd: Boolean
        get() = _timer.value == SleepTimer.AtEnd

    /**
     * Where in what plays it will stop, in milliseconds, when it plays on as it does now. Null
     * without a timer, and when what plays ends before that.
     */
    fun stopsAtMs(): Long? {
        val player = player() ?: return null
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
        return when (val timer = _timer.value) {
            null -> null
            SleepTimer.AtEnd -> duration
            is SleepTimer.At -> {
                val left = timer.millisLeft() * player.playbackParameters.speed
                (player.currentPosition + left.toLong()).takeIf { it <= duration }
            }
        }
    }

    /** How far along that is, from 0 to 1. */
    fun stopsAtFraction(): Float? {
        val stopsAtMs = stopsAtMs() ?: return null
        return player()?.let { stopsAtMs.toFloat() / it.duration }
    }

    private var job: Job? = null

    /** When it was set, by [SystemClock.elapsedRealtime]. Stays once it's done. */
    var setAtMs = 0L
        private set

    /** Pauses in [minutes]. */
    fun setMinutes(minutes: Int) {
        setAtMs = SystemClock.elapsedRealtime()
        countDownTo(setAtMs + minutes * MILLIS_PER_MINUTE)
    }

    /** Moves the time it pauses at by [minutes], to a minute from now at the earliest. */
    fun addMinutes(minutes: Int) {
        val timer = _timer.value as? SleepTimer.At ?: return
        val soonest = SystemClock.elapsedRealtime() + MILLIS_PER_MINUTE
        countDownTo(maxOf(soonest, timer.endsAt + minutes * MILLIS_PER_MINUTE))
    }

    /** Stops at the end of what plays. */
    fun setAtEnd() {
        setAtMs = SystemClock.elapsedRealtime()
        stopAtEnd()
    }

    /** Goes on with the other player's timer, as what played there goes on here. */
    fun takeOver(running: RunningSleep) {
        setAtMs = running.setAtMs
        when (val timer = running.timer) {
            // Not while it's still loading here, or it would play on after that
            is SleepTimer.At ->
                countDownTo(maxOf(timer.endsAt, SystemClock.elapsedRealtime() + LOADING_MS))
            SleepTimer.AtEnd -> stopAtEnd()
        }
    }

    private fun stopAtEnd() {
        job?.cancel()
        _timer.value = SleepTimer.AtEnd
        _asleep.value = true
    }

    /** Turned off. */
    fun cancel() {
        job?.cancel()
        _timer.value = null
        _asleep.value = false
    }

    /**
     * The player closes by itself, with nothing left to stop. Whoever set it may still be [asleep].
     */
    fun closed() {
        job?.cancel()
        _timer.value = null
    }

    /** What played ended, and it was set to stop there. */
    fun endReached() {
        _timer.value = null
    }

    /** It plays again, or the player is back on screen. */
    fun wake() {
        if (_timer.value == null) _asleep.value = false
    }

    private fun countDownTo(endsAt: Long) {
        job?.cancel()
        _timer.value = SleepTimer.At(endsAt)
        _asleep.value = true
        // From as loud as it is, also when it stops sooner than the sound would take to go
        val fade = fadeMs().coerceAtMost(endsAt - SystemClock.elapsedRealtime())
        job = scope.launch {
            delay(endsAt - fade - SystemClock.elapsedRealtime())
            val player = player()
            // Only a player that lets its volume be set fades out
            val fading = player?.takeIf {
                fade > 0 && it.isCommandAvailable(Player.COMMAND_SET_VOLUME)
            }
            val volume = player?.volume ?: 1f
            try {
                while (true) {
                    val left = endsAt - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    fading?.volume = volume * (left.toFloat() / fade).coerceAtMost(1f)
                    delay(FADE_STEP_MS)
                }
                val awake = pausedByHand()
                player?.pause()
                _timer.value = null
                if (awake) wake() else onPaused()
            } finally {
                fading?.volume = volume
            }
        }
    }

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000L
        const val FADE_STEP_MS = 200L
        const val LOADING_MS = 15_000L
    }
}
