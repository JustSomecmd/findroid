package dev.jdtech.jellyfin.presentation.player

import android.os.SystemClock
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.audio.AudioPlayer.Companion.MAX_SPEED
import dev.jdtech.jellyfin.audio.AudioPlayer.Companion.MIN_SPEED
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.presentation.jrwi.JrwiGhostBorder
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShape
import dev.jdtech.jellyfin.presentation.jrwi.jrwiGhostButtonColors
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The speed: a step down or up, a bar, and the usual speeds to pick, as storii has. */
@Composable
internal fun SpeedSheet(
    speed: Float,
    onSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
    fullScreen: Boolean = false,
) {
    val look = LocalPlayerLook.current
    PlayerBottomSheet(onDismiss = onDismiss, fullScreen = fullScreen) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(PlayerR.string.player_playback_speed),
                style = MaterialTheme.typography.titleMedium,
                color = look.text,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            ) {
                StepButton(
                    icon = CoreR.drawable.ic_minus_fat,
                    onClick = { onSpeed(roundSpeed(speed - SPEED_STEP)) },
                    enabled = speed > MIN_SPEED,
                )
                Text(
                    text = speedLabel(speed),
                    style = MaterialTheme.typography.headlineMedium,
                    color = look.text,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(110.dp),
                )
                StepButton(
                    icon = CoreR.drawable.ic_plus,
                    onClick = { onSpeed(roundSpeed(speed + SPEED_STEP)) },
                    enabled = speed < MAX_SPEED,
                )
            }
            // Moved with the finger, and set once it's let go
            var held by remember { mutableFloatStateOf(-1f) }
            Slider(
                value = if (held >= 0f) held else speed,
                onValueChange = { held = roundSpeed(it) },
                onValueChangeFinished = {
                    if (held >= 0f) onSpeed(held)
                    held = -1f
                },
                valueRange = MIN_SPEED..MAX_SPEED,
                steps = ((MAX_SPEED - MIN_SPEED) / SPEED_STEP).roundToInt() - 1,
                colors =
                    SliderDefaults.colors(
                        thumbColor = look.accent,
                        activeTrackColor = look.accent,
                        inactiveTrackColor = look.track,
                        activeTickColor = look.onAccent.copy(alpha = 0.3f),
                        inactiveTickColor = look.muted.copy(alpha = 0.3f),
                    ),
            )
            FlowRow(
                horizontalArrangement =
                    Arrangement.spacedBy(
                        MaterialTheme.spacings.small,
                        Alignment.CenterHorizontally,
                    ),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SPEED_PRESETS.forEach { preset ->
                    Choice(
                        text = speedLabel(preset),
                        selected = speed == preset,
                        onClick = { onSpeed(preset) },
                    )
                }
            }
        }
    }
}

/**
 * The sleep timer: a few lengths to pick or the end of the episode, or once it's set, the time left
 * on it, moving it by a few minutes, going back [rewindMinutes] in what played, for who dozed off
 * already, and turning it off. 0 minutes is without that button.
 */
@Composable
internal fun SleepSheet(
    timer: SleepTimer?,
    onMinutes: (Int) -> Unit,
    onAtEnd: () -> Unit,
    onAdd: (Int) -> Unit,
    rewindMinutes: Int,
    onRewind: () -> Unit,
    onOff: () -> Unit,
    onDismiss: () -> Unit,
    fullScreen: Boolean = false,
) {
    val look = LocalPlayerLook.current
    val now by rememberTicker(running = timer is SleepTimer.At)
    PlayerBottomSheet(onDismiss = onDismiss, fullScreen = fullScreen) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(PlayerR.string.player_sleep_timer),
                style = MaterialTheme.typography.titleMedium,
                color = look.text,
            )
            when (timer) {
                is SleepTimer.At -> {
                    Text(
                        text = formatDuration(timer.millisLeft(now) / 1000.0),
                        style = MaterialTheme.typography.displaySmall,
                        color = look.text,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)
                    ) {
                        SLEEP_STEPS.forEach { minutes ->
                            TextButton(onClick = { onAdd(minutes) }) {
                                Text(
                                    text =
                                        (if (minutes > 0) "+" else "−") +
                                            stringResource(
                                                CoreR.string.jrwi_player_minutes,
                                                abs(minutes),
                                            ),
                                    color = look.button,
                                )
                            }
                        }
                    }
                    SetButtons(rewindMinutes, onRewind, onOff)
                }
                SleepTimer.AtEnd -> {
                    Text(
                        text = stringResource(PlayerR.string.player_sleep_set_end),
                        color = look.text,
                    )
                    SetButtons(rewindMinutes, onRewind, onOff)
                }
                null -> {
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                MaterialTheme.spacings.small,
                                Alignment.CenterHorizontally,
                            ),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SLEEP_PRESETS.forEach { minutes ->
                            Choice(
                                text = stringResource(CoreR.string.jrwi_player_minutes, minutes),
                                selected = false,
                                onClick = { onMinutes(minutes) },
                            )
                        }
                        Choice(
                            text = stringResource(PlayerR.string.player_sleep_at_end),
                            selected = false,
                            onClick = onAtEnd,
                        )
                    }
                }
            }
        }
    }
}

/** What can be done once the sleep timer is set, one under the other when they don't fit. */
@Composable
private fun SetButtons(rewindMinutes: Int, onRewind: () -> Unit, onOff: () -> Unit) {
    val look = LocalPlayerLook.current
    FlowRow(
        horizontalArrangement =
            Arrangement.spacedBy(MaterialTheme.spacings.small, Alignment.CenterHorizontally)
    ) {
        if (rewindMinutes > 0) {
            Button(
                onClick = onRewind,
                shape = look.buttonShape,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = look.tonal,
                        contentColor = look.onTonal,
                    ),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_history),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(
                    stringResource(
                        PlayerR.string.player_sleep_rewind,
                        stringResource(CoreR.string.jrwi_player_minutes, rewindMinutes),
                    )
                )
            }
        }
        OffButton(onOff)
    }
}

/** Turns the sleep timer off: the archiver's outlined button, or the app's. */
@Composable
private fun OffButton(onClick: () -> Unit) {
    if (LocalPlayerLook.current.jrwi) {
        OutlinedButton(
            onClick = onClick,
            shape = JrwiShape,
            border = JrwiGhostBorder,
            colors = jrwiGhostButtonColors(),
        ) {
            Text(stringResource(PlayerR.string.player_sleep_turn_off))
        }
    } else {
        OutlinedButton(onClick = onClick) {
            Text(stringResource(PlayerR.string.player_sleep_turn_off))
        }
    }
}

/** One of a few choices, as pills: in the accent when it's the one picked. */
@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        shape = look.buttonShape,
        color = if (selected) look.button else look.tonal,
        contentColor = if (selected) look.onButton else look.onTonal,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** One of the speed sheet's quieter buttons, square for a JRWI episode and round otherwise. */
@Composable
private fun StepButton(icon: Int, onClick: () -> Unit, enabled: Boolean) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = look.buttonShape,
        color = look.tonal,
        contentColor = look.onTonal,
        modifier = Modifier.size(STEP_BUTTON).alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null)
        }
    }
}

/** The phone's clock for counting down, read every second while [running]. */
@Composable
internal fun rememberTicker(running: Boolean) =
    produceState(SystemClock.elapsedRealtime(), running) {
        value = SystemClock.elapsedRealtime()
        while (running) {
            delay(TICK_MILLIS)
            value = SystemClock.elapsedRealtime()
        }
    }

/** Such as 1.25×. */
internal fun speedLabel(speed: Float): String =
    "%.2f".format(java.util.Locale.ROOT, speed).trimEnd('0').trimEnd('.') + "×"

private fun roundSpeed(speed: Float): Float =
    ((speed / SPEED_STEP).roundToInt() * SPEED_STEP).coerceIn(MIN_SPEED, MAX_SPEED).let {
        (it * 100).roundToInt() / 100f
    }

private const val SPEED_STEP = 0.05f
private val SPEED_PRESETS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private val SLEEP_PRESETS = listOf(5, 10, 15, 30, 45, 60, 90)
private val SLEEP_STEPS = listOf(-5, 5, 15)
private val STEP_BUTTON = 48.dp
private const val DISABLED_ALPHA = 0.38f
private const val TICK_MILLIS = 1000L
