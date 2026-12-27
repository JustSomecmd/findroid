package dev.jdtech.jellyfin.presentation.components

import android.os.Process
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The sides of what the app shows of a server: its own, on the phone, and the server's. */
enum class Side {
    PHONE,
    SERVER,
}

/**
 * The two sides of a page, side by side in [pages]. It owns which of them is shown and turns
 * between them; the page's pager, switch, title and colours only follow it. The server's is to the
 * right, or with [serverFirst] to the left.
 */
@Stable
class Sides(
    val serverFirst: Boolean,
    private val scope: CoroutineScope,
    initial: Side = Side.PHONE,
) {
    val pages = PagerState(currentPage = pageOf(initial)) { Side.entries.size }

    /** The side mostly in view. */
    val shown: Side
        get() = sideOf(pages.currentPage)

    val onServer: Boolean
        get() = shown == Side.SERVER

    /** The side it came to rest on last. */
    val settled: Side
        get() = sideOf(pages.settledPage)

    /** How far it is to the server's side, from 0 on the phone's to 1, as a swipe moves it. */
    val serverFraction: Float
        get() {
            val position = (pages.currentPage + pages.currentPageOffsetFraction).coerceIn(0f, 1f)
            return if (serverFirst) 1f - position else position
        }

    /** The side that [page] of [pages] has. */
    fun sideOf(page: Int): Side = if ((page == 0) == serverFirst) Side.SERVER else Side.PHONE

    private fun pageOf(side: Side): Int = if ((side == Side.SERVER) == serverFirst) 0 else 1

    /** Slides over to [side]. */
    fun turnTo(side: Side) {
        scope.launch { pages.animateScrollToPage(pageOf(side)) }
    }

    /** Slides over to the side it isn't on. */
    fun flip() = turnTo(if (onServer) Side.PHONE else Side.SERVER)

    /** Is on [side] at once, for a page that's out of sight. */
    fun jumpTo(side: Side) {
        val page = pageOf(side)
        if (pages.currentPage != page || pages.currentPageOffsetFraction != 0f) {
            pages.requestScrollToPage(page)
        }
    }
}

/**
 * The [Sides] of a page, on the phone's to begin with. They're kept with the page, also when
 * Android closed the app in the background and opens it again as it was, unless [phoneAfterRestart]
 * has it start on the phone's side then.
 */
@Composable
fun rememberSides(serverFirst: Boolean = false, phoneAfterRestart: Boolean = false): Sides {
    val scope = rememberCoroutineScope()
    return rememberSaveable(
        saver =
            Saver(
                save = { listOf(it.shown.ordinal, Process.myPid()) },
                restore = { (side, process) ->
                    val restarted = process != Process.myPid()
                    Sides(
                        serverFirst,
                        scope,
                        if (restarted && phoneAfterRestart) Side.PHONE else Side.entries[side],
                    )
                },
            )
    ) {
        Sides(serverFirst, scope)
    }
}

/**
 * How far [sides] are to the server's, in [SIDE_COLOR_STEPS] steps, for the colours that move along
 * with a swipe. New colours redraw the whole page, which on a busy page such as Home takes longer
 * than a frame, so a swipe that changed them on every frame would stutter and stick.
 */
@Composable
fun rememberSideStep(sides: Sides): State<Int> =
    remember(sides) { derivedStateOf { (sides.serverFraction * SIDE_COLOR_STEPS).roundToInt() } }

const val SIDE_COLOR_STEPS = 10
