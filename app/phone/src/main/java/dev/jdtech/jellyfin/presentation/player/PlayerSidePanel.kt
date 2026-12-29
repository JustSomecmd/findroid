package dev.jdtech.jellyfin.presentation.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings

/** What can be read beside the video, one at a time. */
enum class SidePanel {
    TRANSCRIPT,
    COMMENTS,
}

/**
 * What's read beside the video, a JRWI episode's transcript or the comments, in the player's look:
 * at the side when the screen is wider than tall, at the bottom otherwise, [size] wide or tall. It
 * takes up its own part of the screen rather than lying over the video, which the player keeps
 * whole in the rest. It slides in as long as [slideMillis], as the video makes room. While the
 * player's screen is [locked], it takes no taps or scrolls. The heading says how many comments
 * there are, once that's known ([commentCount]).
 */
@Composable
fun PlayerSidePanel(
    panel: SidePanel?,
    wide: Boolean,
    size: Dp,
    onClose: () -> Unit,
    slideMillis: Int,
    locked: Boolean = false,
    commentCount: Int? = null,
    content: @Composable (SidePanel) -> Unit,
) {
    BackHandler(enabled = panel != null, onBack = onClose)
    // Kept while it slides away
    var last by remember { mutableStateOf(SidePanel.TRANSCRIPT) }
    if (panel != null) last = panel
    val shown = panel ?: last
    val look = LocalPlayerLook.current
    val slide = tween<IntOffset>(durationMillis = slideMillis, easing = FastOutSlowInEasing)
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = panel != null,
            enter =
                if (wide) slideInHorizontally(slide) { it } else slideInVertically(slide) { it },
            exit =
                if (wide) slideOutHorizontally(slide) { it } else slideOutVertically(slide) { it },
            modifier = Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter),
        ) {
            Surface(
                color = look.panel,
                modifier =
                    if (wide) Modifier.fillMaxHeight().width(size)
                    else Modifier.fillMaxWidth().height(size),
            ) {
                // Clear of a notch, on the sides that reach the screen's edges
                val edges =
                    if (wide) WindowInsetsSides.End + WindowInsetsSides.Vertical
                    else WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                Column(
                    modifier = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(edges))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier.fillMaxWidth()
                                .background(look.panelBar)
                                .padding(
                                    start = MaterialTheme.spacings.medium,
                                    end = MaterialTheme.spacings.extraSmall,
                                ),
                    ) {
                        Text(
                            text =
                                when (shown) {
                                    SidePanel.TRANSCRIPT ->
                                        stringResource(CoreR.string.jrwi_transcript)
                                    SidePanel.COMMENTS -> commentsTitle(commentCount)
                                },
                            style = MaterialTheme.typography.titleMedium,
                            color = look.text,
                            modifier = Modifier.weight(1f),
                        )
                        PanelCloseButton(
                            label =
                                stringResource(
                                    when (shown) {
                                        SidePanel.TRANSCRIPT -> CoreR.string.jrwi_transcript_hide
                                        SidePanel.COMMENTS -> CoreR.string.comments_hide
                                    }
                                ),
                            onClick = onClose,
                        )
                    }
                    HorizontalDivider(color = look.line)
                    // One takes the other's place without the panel moving
                    Crossfade(targetState = shown, label = "panel") { content(it) }
                }
                // With the player's screen locked, taps and scrolls on the lines do nothing,
                // as on the rest of the player; the lines still follow what plays
                if (locked) {
                    Box(
                        modifier =
                            Modifier.fillMaxSize().pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(PointerEventPass.Initial)
                                            .changes
                                            .forEach { it.consume() }
                                    }
                                }
                            }
                    )
                }
            }
        }
    }
}

/** "Comments • 12", as on the video's page, and without the number when there are none to count. */
@Composable
private fun commentsTitle(count: Int?): String =
    if (count == null || count == 0) stringResource(CoreR.string.ta_comments)
    else stringResource(CoreR.string.ta_comments_count, count)

/** The cross at the end of a panel's heading in the video player. */
@Composable
internal fun PanelCloseButton(label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_x),
            contentDescription = label,
            tint = LocalPlayerLook.current.text,
            modifier = Modifier.size(20.dp),
        )
    }
}
