package dev.jdtech.jellyfin.presentation.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlin.math.roundToInt

/**
 * Where the sleep timer will stop what plays, on the bar to seek along of either player: a tick
 * across it with a small moon over it, in the accent. While it goes back after that, an arrow runs
 * from the moon to where it lands. Nothing without a timer, or when what plays ends before that,
 * and no arrow when it lands in what played before. The one a finger holds is lifted over it, with
 * the time it's at, and off the bar the moon says that letting go turns it off. Laid over the bar,
 * which runs along its middle and starts and ends [inset] from its sides. What's lifted stays
 * [under] what's drawn over it at the top of the page.
 */
@Composable
internal fun SleepMark(
    pins: SleepPins,
    inset: Dp,
    modifier: Modifier = Modifier,
    under: Dp = 0.dp,
) {
    val places = rememberSleepPlaces(pins) ?: return
    val stopsAt = places.stopsAt ?: return
    // Nowhere to go back from while the moon is off the bar
    val landsAt = places.landsAt.takeUnless { pins.off }
    val accent = LocalPlayerLook.current.accent
    Box(modifier = modifier) {
        if (landsAt != null) {
            Canvas(Modifier.matchParentSize()) {
                val along = size.width - 2 * inset.toPx()
                val from = inset.toPx() + along * stopsAt
                val to = inset.toPx() + along * landsAt
                // The other way round where the language reads that way, as the bar is
                val way = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                scale(scaleX = way, scaleY = 1f) {
                    drawPath(
                        arrow(from, to),
                        accent,
                        style =
                            Stroke(
                                width = ARROW_WIDTH.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                    )
                }
            }
        }
        if (pins.moving != SleepPin.STOP) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(GAP),
                modifier =
                    Modifier.layout { measurable, constraints ->
                        val mark = measurable.measure(Constraints())
                        val along = constraints.maxWidth - 2 * inset.toPx()
                        val x = inset.toPx() + along * stopsAt - mark.width / 2f
                        // The tick's middle on the bar's
                        val y = constraints.maxHeight / 2f + TICK_HEIGHT.toPx() / 2f - mark.height
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            mark.placeRelative(x.roundToInt(), y.roundToInt())
                        }
                    },
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_moon_filled),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(MOON),
                )
                Box(Modifier.size(TICK_WIDTH, TICK_HEIGHT).background(accent, CircleShape))
            }
        }
        when (pins.moving) {
            SleepPin.STOP ->
                LiftedPin(
                    pin = SleepPin.STOP,
                    at = stopsAt,
                    note =
                        if (pins.off) stringResource(PlayerR.string.player_sleep_let_go)
                        else stopsText(places),
                    inset = inset,
                    up = pins.up.dp,
                    off = pins.off,
                    under = under,
                )
            SleepPin.LAND ->
                if (landsAt != null) {
                    val place = formatDuration((places.landsAtMs ?: 0) / 1000.0)
                    LiftedPin(
                        SleepPin.LAND,
                        landsAt,
                        stringResource(PlayerR.string.player_sleep_lands_at, place),
                        inset,
                    )
                }
            null -> Unit
        }
    }
}

@Composable
private fun stopsText(places: SleepPlaces): String {
    val leftMs = places.leftMs ?: return stringResource(PlayerR.string.player_sleep_set_end)
    return stringResource(
        PlayerR.string.player_sleep_stops_at,
        formatDuration((places.stopsAtMs ?: 0) / 1000.0),
        formatDuration(leftMs / 1000.0),
    )
}

/**
 * [pin], held [at] this far along the bar: on a stem over the finger, under a [note]. It goes [up]
 * along with the finger, as far as the window goes, and comes loose from its stem once it's [off]
 * the bar.
 */
@Composable
private fun LiftedPin(
    pin: SleepPin,
    at: Float,
    note: String,
    inset: Dp,
    up: Dp = 0.dp,
    off: Boolean = false,
    under: Dp = 0.dp,
) {
    val look = LocalPlayerLook.current
    val lift = LIFT + up.coerceAtLeast(0.dp)
    val view = LocalView.current
    Layout(
        content = {
            Box(
                Modifier.size(TICK_WIDTH, lift + TICK_HEIGHT / 2)
                    .background(
                        when {
                            off -> Color.Transparent
                            pin == SleepPin.STOP -> look.accent
                            else -> look.onTonal
                        }
                    )
            )
            SleepPinHead(pin, PIN_HELD, off = off)
            Surface(
                shape = look.buttonShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            ) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    ) { measurables, constraints ->
        val (stem, head, text) = measurables.map { it.measure(Constraints()) }
        val width = constraints.maxWidth
        val x = inset.toPx() + (width - 2 * inset.toPx()) * at
        val bar = constraints.maxHeight / 2f
        val overHead = NOTE_GAP.toPx() + text.height
        layout(width, constraints.maxHeight) {
            // Under the camera, the status bar and the page's own with its note, wherever the
            // finger is
            val taken =
                ViewCompat.getRootWindowInsets(view)
                    ?.getInsets(Type.systemBars() or Type.displayCutout())
                    ?.top ?: 0
            val top = coordinates?.positionInWindow()?.y
            val highest =
                top?.let { taken + under.toPx() + overHead + EDGE.toPx() - it }
                    ?: Float.NEGATIVE_INFINITY
            val headTop =
                (bar - lift.toPx()).coerceAtLeast(minOf(highest + head.height, bar - LIFT.toPx())) -
                    head.height
            // Up from the bar, and behind the head where that's lower
            stem.placeRelative(
                (x - stem.width / 2f).roundToInt(),
                (bar + TICK_HEIGHT.toPx() / 2f - stem.height).roundToInt(),
            )
            head.placeRelative((x - head.width / 2f).roundToInt(), headTop.roundToInt())
            // Kept beside the edges, where the pin itself goes on
            val textX = (x - text.width / 2f).roundToInt()
            text.placeRelative(
                textX.coerceIn(0, maxOf(0, width - text.width)),
                (headTop - overHead).roundToInt(),
            )
        }
    }
}

/**
 * What a finger holds to move [pin]: round, or square on the archive's side. Quiet, with an empty
 * moon, while that's [off] the bar.
 */
@Composable
internal fun SleepPinHead(
    pin: SleepPin,
    size: Dp,
    modifier: Modifier = Modifier,
    off: Boolean = false,
) {
    val look = LocalPlayerLook.current
    val lit = pin == SleepPin.STOP && !off
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier.size(size).background(if (lit) look.accent else look.tonal, look.buttonShape),
    ) {
        Icon(
            painter =
                painterResource(
                    when {
                        lit -> CoreR.drawable.ic_moon_filled
                        off -> CoreR.drawable.ic_moon
                        else -> CoreR.drawable.ic_history
                    }
                ),
            contentDescription = null,
            tint = if (lit) look.onAccent else look.onTonal,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Lets a finger that holds one of the sleep timer's marks on the audio player's bar move it, as
 * [SleepBarLayout] does in the video player. The bar starts and ends [inset] from the sides.
 */
@Composable
internal fun Modifier.holdsSleepPins(pins: SleepPins, inset: Dp): Modifier {
    val haptics = LocalHapticFeedback.current
    val toLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    return pointerInput(pins, inset, toLeft) {
        val length = { (size.width - 2 * inset.toPx()).coerceAtLeast(1f) }
        val along = { x: Float ->
            val at = (x - inset.toPx()) / length()
            if (toLeft) 1f - at else at
        }
        awaitEachGesture {
            // Before the bar sees any of it
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val reach = SleepBarLayout.REACH_DP.dp.toPx() / length()
            val pin = pins.near(along(down.position.x), reach) ?: return@awaitEachGesture
            if (!staysDown(down)) return@awaitEachGesture
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            pins.take(pin, along(down.position.x))
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                    event.changes.forEach { it.consume() }
                    if (!finger.pressed) {
                        pins.letGo()
                        break
                    }
                    val up = (down.position.y - finger.position.y).toDp().value
                    pins.move(along(finger.position.x), up)
                }
            } finally {
                pins.drop()
            }
        }
    }
}

/** Whether the finger that came [down] is held where it is, alone. */
private suspend fun AwaitPointerEventScope.staysDown(down: PointerInputChange): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val finger = event.changes.singleOrNull()?.takeIf { it.id == down.id && it.pressed }
            val moved = finger?.let { (it.position - down.position).getDistance() }
            if (moved == null || moved > viewConfiguration.touchSlop) break
        }
    } == null

/**
 * From beside the moon at [from], along its middle, round a corner and down to just over the bar at
 * [to]. Where the two are too close for that, only the way down.
 */
private fun DrawScope.arrow(from: Float, to: Float): Path =
    Path().apply {
        // The moon's middle over the bar's
        val top = center.y - (TICK_HEIGHT / 2 + GAP + MOON / 2).toPx()
        val point = center.y - ARROW_OVER_BAR.toPx()
        val head = ARROW_HEAD.toPx()
        val corner = ARROW_CORNER.toPx()
        if (from - to >= ARROW_ROOM.toPx()) {
            moveTo(from - (MOON / 2 + ARROW_GAP).toPx(), top)
            lineTo(to + corner, top)
            arcTo(Rect(to, top, to + 2 * corner, top + 2 * corner), 270f, -90f, false)
        } else {
            moveTo(to, top + ARROW_GAP.toPx())
        }
        lineTo(to, point)
        moveTo(to - head, point - head)
        lineTo(to, point)
        lineTo(to + head, point - head)
    }

private val MOON = 12.dp
private val GAP = 1.dp
private val TICK_WIDTH = 3.dp
private val TICK_HEIGHT = 12.dp
private val ARROW_WIDTH = 1.5.dp
private val ARROW_CORNER = 4.dp
private val ARROW_HEAD = 3.dp
private val ARROW_GAP = 2.dp
// How far over the bar's middle it ends, and how much room it takes to be more than its point
private val ARROW_OVER_BAR = 4.dp
private val ARROW_ROOM = 14.dp
// The one a finger holds: how large, how far over the bar, and how far under its note
private val PIN_HELD = 36.dp
private val LIFT = 42.dp
private val NOTE_GAP = 10.dp
// Between its note and the window's top
private val EDGE = 8.dp
