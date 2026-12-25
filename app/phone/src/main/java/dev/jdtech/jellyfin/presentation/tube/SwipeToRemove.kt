package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlinx.coroutines.launch

/**
 * Something a swipe from left to right takes off the screen, then [onRemove]. Under it as it goes,
 * in the error colour, a bin and [label]. A swipe the other way isn't taken, so it still goes to
 * what's around it, such as a page's server side; nor is one up or down, which scrolls the list.
 * Let go short of 40% of the way across, without a fling, it slides back.
 */
@Composable
fun SwipeToRemove(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier = modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    val removeNow by rememberUpdatedState(onRemove)
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    val flingPx = with(LocalDensity.current) { SWIPE_FLING_DP.dp.toPx() }
    val shape = MaterialTheme.shapes.medium
    // Fades in as the swipe starts, and out once it's back in place
    val swiped = offset > 0f
    val behind by
        animateFloatAsState(
            targetValue = if (swiped) 1f else 0f,
            animationSpec = tween(SWIPE_FADE_MS),
            label = "swipe background",
        )
    Box(
        modifier =
            modifier
                .onSizeChanged { width = it.width }
                // What's swiped goes behind the background's right edge, as a tab's title goes
                // behind the search field, rather than over what's beside it
                .then(if (swiped) Modifier.clip(shape) else Modifier)
    ) {
        if (swiped || behind > 0f) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.matchParentSize()
                        .graphicsLayer { alpha = behind }
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 24.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_trash),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        Box(
            modifier =
                Modifier.graphicsLayer {
                        translationX = offset
                        alpha = 1f - 0.4f * (offset / width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                    .pointerInput(Unit) {
                        val tracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            tracker.resetTracking()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var rightwards = false
                            // Only rightwards: the change is left alone otherwise, for others
                            val start =
                                awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                    if (over > 0f) {
                                        rightwards = true
                                        change.consume()
                                    }
                                }
                            if (start == null || !rightwards) return@awaitEachGesture
                            offset = (offset + start.positionChange().x).coerceAtLeast(0f)
                            tracker.addPosition(start.uptimeMillis, start.position)
                            val lifted =
                                horizontalDrag(start.id) { change ->
                                    offset = (offset + change.positionChange().x).coerceAtLeast(0f)
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    change.consume()
                                }
                            val velocity = tracker.calculateVelocity().x
                            val gone = lifted && (offset > width * 0.4f || velocity > flingPx)
                            scope.launch {
                                if (gone) {
                                    animate(offset, width.toFloat(), animationSpec = tween(180)) {
                                        value,
                                        _ ->
                                        offset = value
                                    }
                                    removeNow()
                                } else {
                                    animate(offset, 0f, animationSpec = spring()) { value, _ ->
                                        offset = value
                                    }
                                }
                            }
                        }
                    }
        ) {
            content()
        }
    }
}

// A fling at least this fast takes it off, however far it went
private const val SWIPE_FLING_DP = 800

// How long the red under a swipe takes to come and go
private const val SWIPE_FADE_MS = 200
