package dev.jdtech.jellyfin.presentation.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.player.local.domain.SleepRewind
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import kotlin.math.abs
import kotlinx.coroutines.delay

/** What can be moved along a bar of what plays. */
internal enum class SleepPin {
    /** Where the sleep timer stops it. */
    STOP,
    /** Where it goes back to after that. */
    LAND,
}

/**
 * Where the [timer] stops what plays and where it lands after going back, and how far along that is
 * from 0 to 1. Null for what isn't in what plays now.
 */
internal data class SleepPlaces(
    val timer: SleepTimer,
    /** How long the timer still has, or null for one that stops at the end. */
    val leftMs: Long?,
    val stopsAtMs: Long?,
    val landsAtMs: Long?,
    private val durationMs: Long,
) {
    val stopsAt: Float?
        get() = stopsAtMs?.let { it.toFloat() / durationMs }

    val landsAt: Float?
        get() = landsAtMs?.let { it.toFloat() / durationMs }
}

/**
 * The sleep timer on a bar of what plays: where [sleep] stops it and where [rewind] lands, and a
 * finger that moves either. What it holds goes along on the bar, and counts once it's let go. Where
 * the timer stops can also be taken [off] the bar, which turns it off.
 */
@Stable
internal class SleepPins(
    private val sleep: SleepTimerControl,
    private val rewind: SleepRewind<*>,
    /** Whether a timer that stops after what plays waits at the end of the bar. */
    private val waitsAtEnd: Boolean = false,
    /** Told once the timer was turned off that way. */
    private val onTurnedOff: () -> Unit = {},
) {
    /**
     * [moved] once the finger went anywhere along the bar: a tap leaves things as they are. It's
     * [up] this many dp from where it took the pin, and far enough to be [off] the bar.
     */
    private data class Held(
        val pin: SleepPin,
        val at: Float,
        val moved: Boolean = false,
        val up: Float = 0f,
        val off: Boolean = false,
    )

    private var held by mutableStateOf<Held?>(null)

    val timer
        get() = sleep.timer

    /** The pin a finger has. */
    val moving: SleepPin?
        get() = held?.pin

    /** Whether the finger has the pin off the bar, so that letting go turns the timer off. */
    val off: Boolean
        get() = held?.off == true

    /** How many dp the finger is over where it took the pin, or under it when less than 0. */
    val up: Float
        get() = held?.up ?: 0f

    /** Changes with everything a finger does, unlike what the player does by itself. */
    val hold: Any?
        get() = held

    fun places(): SleepPlaces? {
        val held = held?.takeIf { it.moved }
        val durationMs = sleep.durationMs ?: return null
        val running = sleep.timer.value ?: return null
        val timer =
            if (held?.pin == SleepPin.STOP) sleep.timerFor(inMs(held.at, durationMs)) ?: running
            else running
        val stopsAtMs = sleep.stopsAtMs(timer)
        return SleepPlaces(
            timer = timer,
            leftMs = (timer as? SleepTimer.At)?.millisLeft(),
            stopsAtMs = stopsAtMs,
            landsAtMs =
                stopsAtMs?.let { stop ->
                    val backMs =
                        held
                            ?.takeIf { it.pin == SleepPin.LAND }
                            ?.let { rewind.backMsTo(inMs(it.at, durationMs), stop) }
                    rewind.landsAtMs(stop, backMs)
                },
            durationMs = durationMs,
        )
    }

    /** How far along the bar [pin] is now, if it's there. */
    private fun SleepPlaces.at(pin: SleepPin): Float? =
        when (pin) {
            SleepPin.STOP -> stopsAt ?: if (waitsAtEnd) 1f else null
            SleepPin.LAND -> landsAt
        }

    /**
     * The pin a finger takes at [at], within [reach] of it: where the timer stops goes first,
     * unless the finger is [below] the bar, for a bar that has the other one there.
     */
    fun near(at: Float, reach: Float, below: Boolean = false): SleepPin? {
        val places = places() ?: return null
        val order = if (below) SleepPin.entries.reversed() else SleepPin.entries
        return order.firstOrNull { pin -> places.at(pin)?.let { abs(it - at) <= reach } == true }
    }

    // How far beside the pin's middle the finger took it, so it doesn't jump
    private var beside = 0f

    /** The finger at [at] has [pin] from here on. */
    fun take(pin: SleepPin, at: Float) {
        val from = places()?.at(pin) ?: return
        beside = at - from
        held = Held(pin, from)
    }

    /** The finger is at [at] now, and [up] this many dp from where it took the pin. */
    fun move(at: Float, up: Float = 0f) {
        val held = held ?: return
        val to = (at - beside).coerceIn(0f, 1f)
        val moved = held.moved || abs(to - held.at) > STILL
        // Back on the bar a little nearer than where it went off, so it doesn't go to and fro
        val away = if (held.off) BACK_ON_DP else OFF_DP
        this.held =
            held.copy(
                at = if (moved) to else held.at,
                moved = moved,
                up = up,
                off = held.pin == SleepPin.STOP && abs(up) > away,
            )
    }

    /** The finger is off the screen: what it held stays there, or goes when it's off the bar. */
    fun letGo() {
        val held = held ?: return
        this.held = null
        if (held.off) {
            // It may have run out meanwhile
            if (sleep.timer.value == null) return
            sleep.cancel()
            onTurnedOff()
            return
        }
        if (!held.moved) return
        val durationMs = sleep.durationMs ?: return
        val toMs = inMs(held.at, durationMs)
        when (held.pin) {
            SleepPin.STOP -> sleep.moveTo(toMs)
            SleepPin.LAND -> {
                val stopsAtMs = sleep.stopsAtMs() ?: return
                rewind.backMsTo(toMs, stopsAtMs)?.let(rewind::goBackBy)
            }
        }
    }

    /** Something came between, so all is as before. */
    fun drop() {
        held = null
    }

    private fun inMs(at: Float, durationMs: Long) = (at.toDouble() * durationMs).toLong()

    private companion object {
        // How far along the bar a finger may go without meaning it
        const val STILL = 0.004f

        // How many dp up or down is off the bar: more than a thumb strays on its way along it
        const val OFF_DP = 72f
        const val BACK_ON_DP = 56f
    }
}

/** What [pins] have, looked at again as what plays moves on, is skipped along or is paused. */
@Composable
internal fun rememberSleepPlaces(pins: SleepPins): SleepPlaces? {
    val timer by pins.timer.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val look by
        produceState(0, timer, lifecycle) {
            if (timer == null) return@produceState
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value++
                    delay(REFRESH_MS)
                }
            }
        }
    return remember(pins, look, timer, pins.hold) { pins.places() }
}

private const val REFRESH_MS = 250L
