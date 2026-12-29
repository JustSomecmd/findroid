package dev.jdtech.jellyfin.presentation.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.SleepRewind
import dev.jdtech.jellyfin.player.local.domain.SleepRewindLength
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlin.math.roundToInt

/**
 * What plays from start to end in the sleep timer's sheet, with [pins] to drag along it: where it
 * stops over the bar, and where it goes back to under it, so neither lies over the other. Nothing
 * here moves what plays. Under it are the times of both.
 */
@Composable
internal fun SleepBar(
    pins: SleepPins,
    places: SleepPlaces,
    playedTo: Float,
    rewind: SleepRewind<*>,
    modifier: Modifier = Modifier,
) {
    val look = LocalPlayerLook.current
    val stopsAt = places.stopsAt ?: 1f
    val landsAt = places.landsAt
    val stops =
        when {
            places.stopsAtMs == null -> stringResource(PlayerR.string.player_sleep_stops_later)
            places.timer == SleepTimer.AtEnd -> stringResource(PlayerR.string.player_sleep_at_end)
            else -> formatDuration(places.stopsAtMs / 1000.0)
        }
    val lands = places.landsAtMs?.let { formatDuration(it / 1000.0) }
    Column(modifier = modifier.fillMaxWidth()) {
        // From left to right in every language, as the video player's
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(modifier = Modifier.fillMaxWidth().height(ROOM).dragsSleepPins(pins)) {
                Box(
                    modifier =
                        Modifier.offset(y = BAR_TOP)
                            .padding(horizontal = INSET)
                            .fillMaxWidth()
                            .height(BAR)
                            .clip(look.buttonShape)
                            .background(look.track)
                ) {
                    Box(
                        Modifier.fillMaxWidth(playedTo.coerceIn(0f, 1f))
                            .height(BAR)
                            .background(look.muted)
                    )
                }
                if (landsAt != null) {
                    Stem(SleepPin.LAND, landsAt, top = BAR_TOP - STEM_PAST)
                    Head(
                        pin = SleepPin.LAND,
                        at = landsAt,
                        says = lands.orEmpty(),
                        pins = pins,
                        modifier = Modifier.offset(y = ROOM - HEAD),
                    )
                }
                Stem(SleepPin.STOP, stopsAt, top = HEAD)
                Head(pin = SleepPin.STOP, at = stopsAt, says = stops, pins = pins)
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = INSET)) {
            if (lands != null) {
                Place(stringResource(PlayerR.string.player_sleep_goes_back_to), lands)
            } else if (rewind.isOn) {
                // Into what played before, or once something else plays
                (rewind.length as? SleepRewindLength.Minutes)?.let {
                    Place(
                        stringResource(PlayerR.string.player_sleep_goes_back),
                        stringResource(CoreR.string.jrwi_player_minutes, it.minutes),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Place(stringResource(PlayerR.string.player_sleep_stops), stops, Alignment.End)
        }
    }
}

@Composable
private fun Place(
    name: String,
    place: String,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    val look = LocalPlayerLook.current
    Column(horizontalAlignment = alignment) {
        Text(text = name, style = MaterialTheme.typography.bodySmall, color = look.muted)
        Text(text = place, style = MaterialTheme.typography.titleMedium, color = look.text)
    }
}

/** From a pin's head to just past the bar. */
@Composable
private fun Stem(pin: SleepPin, at: Float, top: Dp) {
    val look = LocalPlayerLook.current
    Box(
        Modifier.offset(y = top)
            .along(at)
            .size(STEM, BAR_TOP - HEAD + BAR + STEM_PAST)
            .background(if (pin == SleepPin.STOP) look.accent else look.onTonal)
    )
}

@Composable
private fun Head(
    pin: SleepPin,
    at: Float,
    says: String,
    pins: SleepPins,
    modifier: Modifier = Modifier,
) {
    val name =
        stringResource(
            if (pin == SleepPin.STOP) PlayerR.string.player_sleep_pin_stop
            else PlayerR.string.player_sleep_pin_land
        )
    SleepPinHead(
        pin = pin,
        size = HEAD,
        modifier =
            modifier
                .along(at)
                .scale(if (pins.moving == pin) HELD_SCALE else 1f)
                // For a screen reader, which has no finger to drag it with
                .semantics {
                    contentDescription = name
                    stateDescription = says
                    progressBarRangeInfo = ProgressBarRangeInfo(at.coerceIn(0f, 1f), 0f..1f)
                    setProgress {
                        pins.take(pin, at)
                        pins.move(it)
                        pins.letGo()
                        true
                    }
                },
    )
}

/** With its middle [at] this far along the bar. */
private fun Modifier.along(at: Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val inset = INSET.toPx()
    val x = inset + (constraints.maxWidth - 2 * inset) * at - placeable.width / 2f
    layout(constraints.maxWidth, placeable.height) { placeable.place(x.roundToInt(), 0) }
}

/** A finger that comes down on one of [pins] moves it, without holding it first. */
private fun Modifier.dragsSleepPins(pins: SleepPins): Modifier =
    pointerInput(pins) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val inset = INSET.toPx()
            val length = (size.width - 2 * inset).coerceAtLeast(1f)
            val along = { x: Float -> (x - inset) / length }
            val at = along(down.position.x)
            val below = down.position.y > (BAR_TOP + BAR).toPx()
            val pin = pins.near(at, REACH.toPx() / length, below) ?: return@awaitEachGesture
            down.consume()
            pins.take(pin, at)
            try {
                val lifted =
                    drag(down.id) {
                        it.consume()
                        pins.move(along(it.position.x))
                    }
                if (lifted) pins.letGo()
            } finally {
                pins.drop()
            }
        }
    }

private val HEAD = 40.dp
private val BAR = 4.dp
private val STEM = 3.dp
// How far a stem goes past the bar, and where the bar is
private val STEM_PAST = 4.dp
private val BAR_TOP = 52.dp
private val ROOM = 108.dp
private val INSET = 8.dp
private val REACH = 28.dp
private const val HELD_SCALE = 1.2f
