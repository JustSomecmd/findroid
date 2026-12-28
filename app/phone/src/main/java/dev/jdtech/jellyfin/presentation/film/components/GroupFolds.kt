package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Whether one [DownloadGroup] is open, and how far it is while it opens or folds. */
@Stable
class GroupFold(open: Boolean) {
    /** Open, or on its way there. */
    var open by mutableStateOf(open)
        internal set

    /**
     * How many of the rows past the first ones are made: all of them once it's open, and none once
     * it's folded.
     */
    var rows by mutableIntStateOf(if (open) ALL else 0)
        internal set

    /** How much of those rows' height shows, from 0 to 1. Read only where they're laid out. */
    internal var share by mutableFloatStateOf(if (open) 1f else 0f)

    /** The rows go up along with the foot rather than stay under the group's name. */
    internal var withFoot by mutableStateOf(false)

    internal var job: Job? = null

    internal companion object {
        const val ALL = Int.MAX_VALUE
    }
}

/**
 * Opens and folds the groups of downloads in [list], by key. The rows, the line at the group's
 * foot, the card around them and what's under it move as one: only the rows' height is animated,
 * and the rest follows from it. When a group folds whose name is above the screen, the page goes
 * back up to it in the same movement.
 */
@Stable
class GroupFolds(
    private val list: ScrollableState,
    /** Where the group with this key starts on the screen; null for one that isn't there. */
    private val offsetOf: (key: String) -> Int?,
    private val scope: CoroutineScope,
    changed: List<String>,
) {
    private val folds = changed.associateWith { GroupFold(open = !it.isWhole()) }.toMutableMap()
    private var movingCount by mutableIntStateOf(0)

    /** A group is opening or folding, so what's under it moves with it, not after it. */
    val moving: Boolean
        get() = movingCount > 0

    /** The groups that aren't as they start, to have them so again after the page was away. */
    val changed: List<String>
        get() = folds.filter { (key, fold) -> fold.open == !key.isWhole() }.keys.toList()

    /**
     * The group [key]. One that's folded [whole], down to its name, starts open; of others the rows
     * past the first ones are folded, and start so.
     */
    operator fun get(key: String, whole: Boolean = false): GroupFold =
        folds.getOrPut(if (whole) WHOLE + key else key) { GroupFold(open = whole) }

    /**
     * Opens or folds the group [key], which has [more] rows past its first ones, or [whole] all of
     * them; [fitting] of them fill the screen.
     */
    fun toggle(key: String, more: Int, fitting: Int, whole: Boolean = false) {
        val fold = this[key, whole]
        fold.job?.cancel()
        fold.open = !fold.open
        fold.job = scope.launch {
            movingCount++
            try {
                if (fold.open) open(fold, fitting) else close(fold, key)
            } finally {
                movingCount--
            }
            // The rows past the screen's foot, a few each frame, so a long list doesn't hold it up
            if (fold.open) {
                while (fold.rows < more) {
                    withFrameNanos {}
                    fold.rows += ROWS_A_FRAME
                }
                fold.rows = GroupFold.ALL
            }
        }
    }

    private suspend fun open(fold: GroupFold, fitting: Int) {
        if (fold.share == 0f) fold.withFoot = false
        fold.rows = maxOf(fold.rows, fitting)
        // Made before they move, so making them doesn't take from the movement
        repeat(2) { withFrameNanos {} }
        fold.moveTo(1f)
    }

    private suspend fun close(fold: GroupFold, key: String) {
        withFrameNanos {}
        val above = -(offsetOf(key) ?: 0)
        if (fold.share == 1f) fold.withFoot = above > 0
        if (above > 0) {
            val from = fold.share
            try {
                list.scroll {
                    animate(0f, 1f, animationSpec = foldSpec) { gone, _ ->
                        fold.share = from * (1f - gone)
                        // The list can be ahead, as it follows its own end up when that's in sight
                        val left = above * (1f - gone) + (offsetOf(key) ?: 0)
                        if (left < 0f) scrollBy(left)
                    }
                }
            } catch (e: CancellationException) {
                // A finger on the page takes the scrolling over, and the group folds on
                currentCoroutineContext().ensureActive()
            }
        }
        fold.moveTo(0f)
        fold.rows = 0
    }

    private suspend fun GroupFold.moveTo(target: Float) {
        if (share == target) return
        animate(share, target, animationSpec = foldSpec) { value, _ -> share = value }
    }

    private fun String.isWhole() = startsWith(WHOLE)

    private companion object {
        // Before the key of a group that's folded whole
        const val WHOLE = "whole:"

        val foldSpec = tween<Float>(FOLD_MILLIS, easing = FastOutSlowInEasing)

        // How many more rows are made each frame once a group is open
        const val ROWS_A_FRAME = 4
    }
}

@Composable
fun rememberGroupFolds(list: LazyListState): GroupFolds =
    rememberGroupFolds(list) { key ->
        list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset
    }

@Composable
fun rememberGroupFolds(grid: LazyGridState): GroupFolds =
    rememberGroupFolds(grid) { key ->
        grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset?.y
    }

@Composable
private fun rememberGroupFolds(
    list: ScrollableState,
    offsetOf: (key: String) -> Int?,
): GroupFolds {
    val scope = rememberCoroutineScope()
    return rememberSaveable(
        list,
        saver =
            listSaver(
                save = { it.changed },
                restore = { changed -> GroupFolds(list, offsetOf, scope, changed) },
            ),
    ) {
        GroupFolds(list, offsetOf, scope, changed = emptyList())
    }
}

/** The room of the rows past a group's first ones: as much of their height as [fold] shows. */
internal fun Modifier.foldedBy(fold: GroupFold): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val rows = measurable.measure(constraints)
        val height = (rows.height * fold.share).roundToInt()
        layout(rows.width, height) { rows.place(0, if (fold.withFoot) height - rows.height else 0) }
    }
