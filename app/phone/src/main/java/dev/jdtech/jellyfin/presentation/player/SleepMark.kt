package dev.jdtech.jellyfin.presentation.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.SleepRewind
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Where [sleep] will stop what plays, on the bar to seek along of either player: a tick across it
 * with a small moon over it, in the accent. While [rewind] goes back after that, an arrow runs from
 * the moon to where it lands. Nothing without a timer, or when what plays ends before that, and no
 * arrow when it lands in what played before. Laid over the bar, which runs along its middle and
 * starts and ends [inset] from its sides.
 */
@Composable
internal fun SleepMark(
    sleep: SleepTimerControl,
    rewind: SleepRewind<*>,
    inset: Dp,
    modifier: Modifier = Modifier,
) {
    val timer by sleep.timer.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Asked for again and again, as it moves along with a skip, the speed, and time spent paused
    val places by
        produceState(sleepPlaces(sleep, rewind), timer, lifecycle) {
            value = sleepPlaces(sleep, rewind)
            if (timer == null) return@produceState
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = sleepPlaces(sleep, rewind)
                    delay(REFRESH_MS)
                }
            }
        }
    val (stopsAt, landsAt) = places ?: return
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
            Box(modifier = Modifier.size(TICK_WIDTH, TICK_HEIGHT).background(accent, CircleShape))
        }
    }
}

/** How far along what plays the sleep timer stops it, and lands after going back if it does. */
private data class SleepPlaces(val stopsAt: Float, val landsAt: Float?)

private fun sleepPlaces(sleep: SleepTimerControl, rewind: SleepRewind<*>): SleepPlaces? =
    sleep.stopsAtFraction()?.let { SleepPlaces(it, rewind.landsAtFraction()) }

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
private const val REFRESH_MS = 250L
