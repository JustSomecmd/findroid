package dev.jdtech.jellyfin.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlinx.coroutines.launch

/**
 * Takes the list of [state] back to its top, once it's a few screens down. It has the lower bar's
 * [color], with its [arrow] in the accent.
 */
@Composable
fun BoxScope.ToTopButton(
    state: LazyListState,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    arrow: Color = MaterialTheme.colorScheme.primary,
) {
    ToTopButton(
        above = { state.firstVisibleItemIndex },
        shown = { state.layoutInfo.visibleItemsInfo.size },
        jumpTo = { state.scrollToItem(it) },
        glideToTop = { state.animateScrollToItem(0) },
        color = color,
        arrow = arrow,
    )
}

/** The same for the grid of [state]. */
@Composable
fun BoxScope.ToTopButton(
    state: LazyGridState,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    arrow: Color = MaterialTheme.colorScheme.primary,
) {
    ToTopButton(
        above = { state.firstVisibleItemIndex },
        shown = { state.layoutInfo.visibleItemsInfo.size },
        jumpTo = { state.scrollToItem(it) },
        glideToTop = { state.animateScrollToItem(0) },
        color = color,
        arrow = arrow,
    )
}

/**
 * An arrow at the bottom right that takes a long page back up. It comes in with about [SCREENS]
 * screens' worth [above] the first one [shown], and goes again within one of the top, so it doesn't
 * come and go on the edge of it. From far down the page jumps close to the top first and glides the
 * rest, so it takes as long from anywhere.
 */
@Composable
private fun BoxScope.ToTopButton(
    above: () -> Int,
    shown: () -> Int,
    jumpTo: suspend (Int) -> Unit,
    glideToTop: suspend () -> Unit,
    color: Color,
    arrow: Color,
) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snapshotFlow { above() to shown() }
            .collect { (passed, screen) ->
                if (screen > 0) visible = passed > screen * (if (visible) 1 else SCREENS)
            }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).padding(MaterialTheme.spacings.medium),
    ) {
        Surface(
            onClick = {
                scope.launch {
                    val near = shown() * SCREENS
                    if (above() > near) jumpTo(near)
                    glideToTop()
                }
            },
            shape = LocalPillShape.current,
            color = color,
            contentColor = arrow,
            shadowElevation = 4.dp,
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_arrow_up),
                    contentDescription = stringResource(CoreR.string.back_to_top),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

private const val SCREENS = 2
