package dev.jdtech.jellyfin.presentation.components

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Rows of a lazy list that a drag by their handle puts in another order, for lists too long for
 * [ReorderableColumn], which has all of its rows at once. The rows are the lazy list's own items
 * among any others: those of [order], by the same keys. The row dragged follows the finger, the
 * others move out of its way, and near the list's edge the list scrolls.
 */
class LazyReorderState
internal constructor(private val list: LazyListState, private val haptic: HapticFeedback) {
    /** The rows' keys as they're shown now, which during a drag is ahead of what's saved. */
    var order by mutableStateOf<List<String>>(emptyList())
        private set

    var dragged by mutableStateOf<String?>(null)
        private set

    internal var onMoved: (key: String, order: List<String>) -> Unit = { _, _ -> }

    // The top of the row under the finger, from the top of the list as it's seen
    private var top by mutableFloatStateOf(0f)

    private fun item(key: String): LazyListItemInfo? =
        list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** How far the row [key] is drawn from its place in the list. */
    internal fun offsetOf(key: String): Float =
        if (key != dragged) 0f else item(key)?.let { top - it.offset } ?: 0f

    internal fun start(key: String) {
        top = item(key)?.offset?.toFloat() ?: return
        dragged = key
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    internal fun drag(amount: Float) {
        if (dragged == null) return
        top += amount
        swap()
    }

    /** Puts the row dragged in the place of the furthest one whose middle its own has passed. */
    private fun swap() {
        val key = dragged ?: return
        val row = item(key) ?: return
        val middle = top + row.size / 2f
        val keys = order.toSet()
        val rows = list.layoutInfo.visibleItemsInfo.filter { it.key in keys }
        val target =
            rows.firstOrNull { it.offset < row.offset && middle < it.offset + it.size / 2f }
                ?: rows.lastOrNull { it.offset > row.offset && middle > it.offset + it.size / 2f }
                ?: return
        // The list holds on to its first row by its key, and would go along with it
        if (list.firstVisibleItemIndex == row.index || list.firstVisibleItemIndex == target.index) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        order =
            order.toMutableList().apply {
                val to = indexOf(target.key as String)
                remove(key)
                add(to, key)
            }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    // What was last saved, so a drop isn't undone before it's saved
    private var saved: List<String> = emptyList()

    internal fun follow(keys: List<String>) {
        if (keys == saved) return
        saved = keys
        order = keys
    }

    internal fun end() {
        val key = dragged ?: return
        dragged = null
        onMoved(key, order)
    }

    /** Scrolls while the row is held near an edge of the list, and moves it along. */
    internal suspend fun scrollAtEdges(edge: Float, step: Float) {
        while (dragged != null) {
            withFrameNanos {}
            val row = dragged?.let(::item) ?: continue
            val info = list.layoutInfo
            val above = info.viewportStartOffset + edge - top
            val below = top + row.size - (info.viewportEndOffset - edge)
            val scroll =
                when {
                    above > 0 -> -step * (above / edge).coerceAtMost(1f)
                    below > 0 -> step * (below / edge).coerceAtMost(1f)
                    else -> 0f
                }
            if (scroll != 0f && list.scrollBy(scroll) != 0f) swap()
        }
    }
}

/**
 * The state for reordering the rows [keys] of the lazy list [list]. A drop calls [onMoved] with the
 * row's key and the new order.
 */
@Composable
fun rememberLazyReorderState(
    list: LazyListState,
    keys: List<String>,
    onMoved: (key: String, order: List<String>) -> Unit,
): LazyReorderState {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val moved by rememberUpdatedState(onMoved)
    val state =
        remember(list) {
            LazyReorderState(list, haptic).apply {
                follow(keys)
                this.onMoved = { key, order -> moved(key, order) }
            }
        }
    // Follows what's saved, except in the middle of a drag
    LaunchedEffect(keys, state.dragged) { if (state.dragged == null) state.follow(keys) }
    LaunchedEffect(state.dragged != null) {
        if (state.dragged != null) {
            with(density) { state.scrollAtEdges(edge = 72.dp.toPx(), step = 14.dp.toPx()) }
        }
    }
    return state
}

/** A row of the list that can be moved, by a handle with [reorderHandle]. */
@Composable
fun LazyItemScope.ReorderableItem(
    state: LazyReorderState,
    key: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val dragged = state.dragged == key
    Box(
        modifier =
            modifier
                .then(if (dragged) Modifier.zIndex(1f) else Modifier.animateItem())
                .graphicsLayer { translationY = state.offsetOf(key) }
    ) {
        content()
    }
}

/** Drags the row [key] while the finger moves up or down on what this is on. */
fun Modifier.reorderHandle(state: LazyReorderState, key: String): Modifier =
    pointerInput(state, key) {
        detectVerticalDragGestures(
            onDragStart = { state.start(key) },
            onDragEnd = { state.end() },
            onDragCancel = { state.end() },
        ) { change, amount ->
            change.consume()
            state.drag(amount)
        }
    }
