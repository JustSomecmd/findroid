package dev.jdtech.jellyfin.presentation.player

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.Marking
import dev.jdtech.jellyfin.player.local.domain.SegmentMarker
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlin.math.abs
import kotlin.math.roundToLong

/** Either end of a segment, with what a screen reader calls moving it by a second. */
internal enum class SegmentEnd(
    @param:StringRes val title: Int,
    @param:StringRes val earlier: Int,
    @param:StringRes val later: Int,
) {
    START(
        PlayerR.string.player_segment_start,
        PlayerR.string.player_segment_start_earlier,
        PlayerR.string.player_segment_start_later,
    ),
    END(
        PlayerR.string.player_segment_end,
        PlayerR.string.player_segment_end_earlier,
        PlayerR.string.player_segment_end_later,
    ),
}

/**
 * An end of the segment [draft], on a ruler to drag under the needle in its middle, with its time
 * to the hundredth over it. A flick carries it on for a while; let go of at rest it stays put. The
 * video keeps up with it. A screen reader moves it by a tenth of a second, or a whole one.
 */
@Composable
internal fun EndOfSegment(
    end: SegmentEnd,
    draft: Marking.Draft,
    marker: SegmentMarker,
    modifier: Modifier = Modifier,
) {
    val look = LocalPlayerLook.current
    val density = LocalDensity.current
    val name = stringResource(end.title)
    val earlier = stringResource(end.earlier)
    val later = stringResource(end.later)
    val atMs = if (end == SegmentEnd.START) draft.startMs else draft.endMs
    val time = toTheHundredth(atMs)
    val shift: (Long) -> Long =
        if (end == SegmentEnd.START) marker::shiftStart else marker::shiftEnd

    val msPerPx = with(density) { SECOND_MS / SECOND.toPx() }
    // What the finger moved it by besides whole milliseconds, which goes with the next movement
    var rest by remember { mutableFloatStateOf(0f) }
    val ruler = rememberScrollableState { moved ->
        rest -= moved * msPerPx
        val byMs = rest.toLong()
        rest -= byMs
        if (byMs == 0L || shift(byMs) == byMs) moved else 0f
    }
    if (ruler.isScrollInProgress) {
        DisposableEffect(marker) {
            marker.hold(true)
            onDispose { marker.hold(false) }
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                // Dragged from near the screen's edge it's this too, not the way back
                .systemGestureExclusion()
                .scrollable(ruler, Orientation.Horizontal, flingBehavior = onlyWhenFlicked())
                .semantics(mergeDescendants = true) {
                    contentDescription = name
                    stateDescription = time
                    // Always in its middle: one of its 20 steps either way is a tenth of a second
                    progressBarRangeInfo = ProgressBarRangeInfo(0f, -1f..1f, steps = 19)
                    setProgress { by -> shift((by * SECOND_MS).roundToLong()) != 0L }
                    customActions =
                        listOf(
                            CustomAccessibilityAction(earlier) { shift(-SECOND_MS) != 0L },
                            CustomAccessibilityAction(later) { shift(SECOND_MS) != 0L },
                        )
                },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = look.muted,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = time,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        val measurer = rememberTextMeasurer(cacheSize = 16)
        val labels =
            MaterialTheme.typography.labelSmall.copy(
                color = look.muted,
                fontFeatureSettings = "tnum",
            )
        val labelHeight =
            with(density) {
                measurer.measure(formatDuration(0.0), labels, maxLines = 1).size.height.toDp()
            }
        val lengthMs = marker.lengthMs
        Canvas(
            Modifier.fillMaxWidth()
                .height(maxOf(RULER, LABEL_TOP + labelHeight + 4.dp))
                .clip(look.pictureShape)
                .background(look.track)
        ) {
            val reachMs = (center.x * msPerPx).toLong() + SECOND_MS
            val first = (atMs - reachMs).coerceAtLeast(0) / TENTH_MS
            val last = minOf(lengthMs, atMs + reachMs) / TENTH_MS
            for (tenth in first..last) {
                val x = center.x + (tenth * TENTH_MS - atMs) / msPerPx
                val second = tenth % 10 == 0L
                val height = if (second) 18.dp else if (tenth % 5 == 0L) 13.dp else 8.dp
                drawRect(
                    color = if (second) look.text else look.muted,
                    topLeft = Offset(x - MARK.toPx() / 2, MARK_TOP.toPx()),
                    size = Size(MARK.toPx(), height.toPx()),
                )
                if (second) {
                    val label = measurer.measure(formatDuration(tenth / 10.0), labels, maxLines = 1)
                    drawText(label, topLeft = Offset(x - label.size.width / 2f, LABEL_TOP.toPx()))
                }
            }
            drawRoundRect(
                color = look.accent,
                topLeft = Offset(center.x - NEEDLE_WIDTH.toPx() / 2, 0f),
                size = Size(NEEDLE_WIDTH.toPx(), NEEDLE.toPx()),
                cornerRadius = CornerRadius(NEEDLE_WIDTH.toPx() / 2),
            )
        }
    }
}

/**
 * Carries on after a flick, but not after letting go in a slow movement, which would take it away
 * from where it was put.
 */
@Composable
private fun onlyWhenFlicked(): FlingBehavior {
    val carriesOn = ScrollableDefaults.flingBehavior()
    val flickPx = with(LocalDensity.current) { FLICK.toPx() }
    return remember(carriesOn, flickPx) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                if (abs(initialVelocity) < flickPx) return 0f
                return with(carriesOn) { this@performFling.performFling(initialVelocity) }
            }
        }
    }
}

/** A place in a video as the player says it, with hundredths of a second: 4:12.34. */
internal fun toTheHundredth(ms: Long): String =
    "%s.%02d".format(formatDuration(ms / 1000.0), ms % 1000 / 10)

private const val SECOND_MS = 1_000L
private const val TENTH_MS = 100L

// How wide a second is on the ruler: a hundredth is about two pixels
private val SECOND = 60.dp
private val RULER = 48.dp
private val MARK = 1.5.dp
private val MARK_TOP = 6.dp
private val LABEL_TOP = 26.dp
private val NEEDLE = 25.dp
private val NEEDLE_WIDTH = 3.dp

// As fast as this a second, letting go is a flick
private val FLICK = 300.dp
