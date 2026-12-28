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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

    /** How far those rows went up behind the ones before them, in pixels. */
    internal var lift by mutableFloatStateOf(0f)

    /** How high all of those rows are, in pixels, once they were laid out. */
    internal var height = 0

    internal var job: Job? = null

    internal companion object {
        const val ALL = Int.MAX_VALUE
    }
}

/** Where a group starts on the screen, and how high it is, in pixels. */
internal class GroupPlace(val top: Int, val height: Int)

/**
 * Opens and folds the groups of downloads in [list], by key. The rows, the line at the group's
 * foot, the card around them and what's under it move as one: only the rows' height is animated,
 * and the rest follows from it. When a group folds whose name is above the screen, the page goes
 * back up to it in the same movement, also while it's being scrolled.
 *
 * The list needs [scrolling] as its nested scroll.
 */
@Stable
class GroupFolds
internal constructor(
    private val list: ScrollableState,
    /** The place of the group with this key; null for one that isn't on the screen. */
    private val placeOf: (key: String) -> GroupPlace?,
    private val scope: CoroutineScope,
    opened: List<String>,
) {
    private val folds = opened.associateWith { GroupFold(open = true) }.toMutableMap()
    private var movingCount by mutableIntStateOf(0)

    // How far the page was scrolled by hand so far, down being more
    private var dragged = 0f

    /** Tells a finger's scrolling, and what it leaves the page rolling with, from a fold's own. */
    val scrolling =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                dragged += consumed.y
                return Offset.Zero
            }
        }

    /** A group is opening or folding, so what's under it moves with it, not after it. */
    val moving: Boolean
        get() = movingCount > 0

    /** The keys of the open groups, to have them open again after the page was away. */
    val opened: List<String>
        get() = folds.filterValues { it.open }.keys.toList()

    operator fun get(key: String): GroupFold = folds.getOrPut(key) { GroupFold(open = false) }

    /**
     * Opens or folds the group [key], which has [more] rows past its first ones; [fitting] of them
     * fill the screen.
     */
    fun toggle(key: String, more: Int, fitting: Int) {
        val fold = this[key]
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
        if (fold.share == 0f) fold.lift = 0f
        fold.rows = maxOf(fold.rows, fitting)
        // Made before they move, so making them doesn't take from the movement
        repeat(2) { withFrameNanos {} }
        val from = fold.share
        val lift = fold.lift
        animate(0f, 1f, animationSpec = foldSpec) { done, _ ->
            fold.share = lerp(from, 1f, done)
            fold.lift = lerp(lift, 0f, done)
        }
    }

    /**
     * The rows stay where they are on the screen, or under the finger, and the foot closes over
     * them from below. When the group's name is above the screen the page comes down to it: what's
     * over the rows then comes in over them, but once the last of that is in sight they go down
     * along with it, so none goes behind a row that shows.
     */
    private suspend fun close(fold: GroupFold, key: String) {
        withFrameNanos {}
        val from = fold.share
        val place = placeOf(key)
        val start = place?.top ?: 0
        val above = maxOf(0, -start)
        // The group without those rows
        val folded = place?.let { it.height - fold.height * from } ?: 0f
        val before = dragged
        var down = 0f
        animate(0f, 1f, animationSpec = foldSpec) { gone, _ ->
            fold.share = from * (1f - gone)
            val top = placeOf(key)?.top ?: return@animate
            // Where the finger alone would have it
            val held = start + dragged - before
            // The list can be ahead, as it follows its own end up when that's in sight
            val step = maxOf(top - held, above * gone, down) - down
            down += step
            fold.lift += (step - maxOf(0f, held + down + folded)).coerceIn(0f, step)
            // Not by the list's own scrolling, which a finger on the page would end
            val left = top - held - down
            if (above > 0 && left < 0f) list.dispatchRawDelta(left)
        }
        fold.rows = 0
    }

    private companion object {
        val foldSpec = tween<Float>(FOLD_MILLIS, easing = FastOutSlowInEasing)

        // How many more rows are made each frame once a group is open
        const val ROWS_A_FRAME = 4
    }
}

@Composable
fun rememberGroupFolds(list: LazyListState): GroupFolds =
    rememberGroupFolds(list) { key ->
        list.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == key }
            ?.let { GroupPlace(it.offset, it.size) }
    }

@Composable
fun rememberGroupFolds(grid: LazyGridState): GroupFolds =
    rememberGroupFolds(grid) { key ->
        grid.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == key }
            ?.let { GroupPlace(it.offset.y, it.size.height) }
    }

@Composable
private fun rememberGroupFolds(
    list: ScrollableState,
    placeOf: (key: String) -> GroupPlace?,
): GroupFolds {
    val scope = rememberCoroutineScope()
    return rememberSaveable(
        list,
        saver =
            listSaver(
                save = { it.opened },
                restore = { opened -> GroupFolds(list, placeOf, scope, opened) },
            ),
    ) {
        GroupFolds(list, placeOf, scope, opened = emptyList())
    }
}

/** The room of the rows past a group's first ones: as much of their height as [fold] shows. */
internal fun Modifier.foldedBy(fold: GroupFold): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val rows = measurable.measure(constraints)
        fold.height = rows.height
        val height = (rows.height * fold.share).roundToInt()
        layout(rows.width, height) {
            // Never past the last of them, so there's no gap over the foot
            rows.place(0, -fold.lift.roundToInt().coerceAtMost(rows.height - height))
        }
    }
