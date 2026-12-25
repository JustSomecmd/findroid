package dev.jdtech.jellyfin.presentation.tube

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A main tab's title, in the bold type of Home's header (Channels, Shows, Downloads). */
@Composable
fun TabTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * A page title that switches between the side of something the app shows (such as a playlist's
 * videos) and its side on the TubeArchivist server. Tapping the title or the switch flips it.
 */
@Composable
fun TaSideTitle(
    title: String,
    onServer: Boolean,
    onToggle: () -> Unit,
    @DrawableRes localIcon: Int,
    localLabel: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.clip(MaterialTheme.shapes.small)
                .clickable(enabled = !LocalOfflineMode.current, onClick = onToggle)
                .padding(vertical = 4.dp, horizontal = 4.dp),
    ) {
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        TaSideSwitch(onServer = onServer, localIcon = localIcon, localLabel = localLabel)
    }
}

/**
 * The switch between a page's own side and its server side. Tapping it flips the side when
 * [onToggle] is set. Left out in offline mode, which has no server sides.
 */
@Composable
fun TaSideSwitch(
    onServer: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
    @DrawableRes localIcon: Int = CoreR.drawable.ic_smartphone,
    localLabel: String = stringResource(CoreR.string.ta_side_phone),
    /** Names the side shown next to its icon. Off where room is short. */
    showLabel: Boolean = true,
    /** Puts the server on the left, for pages whose server side is to the left. */
    serverFirst: Boolean = false,
) {
    if (LocalOfflineMode.current) return
    // Round, or square on the JRWI pages
    val shape = LocalPillShape.current
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier =
            if (onToggle != null) modifier.clip(shape).clickable(onClick = onToggle) else modifier,
    ) {
        Row(modifier = Modifier.padding(2.dp)) {
            val local =
                @Composable {
                    TaSideSegment(
                        icon = localIcon,
                        label = localLabel,
                        selected = !onServer,
                        showLabel = showLabel,
                    )
                }
            val server =
                @Composable {
                    TaSideSegment(
                        icon = CoreR.drawable.ic_server,
                        label = stringResource(CoreR.string.ta_side_server),
                        selected = onServer,
                        showLabel = showLabel,
                    )
                }
            if (serverFirst) {
                server()
                local()
            } else {
                local()
                server()
            }
        }
    }
}

@Composable
private fun TaSideSegment(
    @DrawableRes icon: Int,
    label: String,
    selected: Boolean,
    showLabel: Boolean,
) {
    val background by
        animateColorAsState(
            if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
            label = "side background",
        )
    val content by
        animateColorAsState(
            if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            label = "side content",
        )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.clip(LocalPillShape.current)
                .background(background)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .animateContentSize(),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = content,
            modifier = Modifier.size(16.dp),
        )
        // Only the side that is shown is named, so the switch stays small
        if (selected && showLabel) {
            Spacer(Modifier.width(4.dp))
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = content)
        }
    }
}

/**
 * True for the main pages shown side by side in the pager that swipes between Home, Channels and
 * Downloads.
 */
val LocalInMainPager = staticCompositionLocalOf { false }

/**
 * Pages of something shown on the phone side and the server side. The phone side is the first page,
 * or with [serverFirst] the second, with the server side to its left. It starts on the phone side,
 * or with [onServer] on the server side.
 */
@Composable
fun rememberSidePagerState(serverFirst: Boolean = false, onServer: Boolean = false): PagerState =
    rememberPagerState(initialPage = if (onServer != serverFirst) 1 else 0) { 2 }

/** Whether the server side is the page mostly in view. */
val PagerState.onServerSide: Boolean
    get() = currentPage == 1

/** Whether the server side is the page mostly in view, with the server side first when set. */
fun PagerState.serverSideShown(serverFirst: Boolean): Boolean =
    currentPage == if (serverFirst) 0 else 1

/** Slides a side pager over to its other side. */
fun PagerState.switchSide(scope: CoroutineScope) {
    scope.launch { animateScrollToPage(1 - currentPage) }
}

/**
 * Slides a side pager to its server side, to its own side, or with null to the side it isn't on,
 * with the server side first when [serverFirst] is set.
 */
fun PagerState.showSide(scope: CoroutineScope, server: Boolean?, serverFirst: Boolean = false) {
    val page = if (server == null) 1 - currentPage else if (server == serverFirst) 0 else 1
    scope.launch { animateScrollToPage(page) }
}

/** Puts a side pager on its own side at once, for a page that's out of sight. */
fun PagerState.requestOwnSide(serverFirst: Boolean = false) {
    val page = if (serverFirst) 1 else 0
    if (currentPage != page || currentPageOffsetFraction != 0f) requestScrollToPage(page)
}

/**
 * The phone side and the server side of something, side by side, so a swipe moves between them like
 * the tabs on the Channels page. In offline mode the phone side alone.
 */
@Composable
fun TaSidePager(
    state: PagerState,
    phone: @Composable () -> Unit,
    server: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** Puts the server side to the left of the phone side. */
    serverFirst: Boolean = false,
    /**
     * Keeps the side out of view built, for busy pages such as Home, so a swipe doesn't wait for
     * the other side to be built first. Its effects keep running too, so not for pages that check
     * the server while shown.
     */
    keepBothSides: Boolean = false,
) {
    if (LocalOfflineMode.current) {
        Box(modifier = modifier) { phone() }
        return
    }
    val defaultConnection = PagerDefaults.pageNestedScrollConnection(state, Orientation.Horizontal)
    val flickSpeed = with(LocalDensity.current) { SIDE_FLICK_SPEED.toPx() }
    val connection =
        remember(defaultConnection, state, flickSpeed) {
            SideSwipeConnection(state, defaultConnection, flickSpeed)
        }
    HorizontalPager(
        state = state,
        modifier = modifier,
        beyondViewportPageCount = if (keepBothSides) 1 else 0,
        // In the main pager, its swiper moves the sides with the main pages
        userScrollEnabled = !LocalInMainPager.current,
        pageNestedScrollConnection = connection,
        // Turns over after a shorter drag than the default of half the screen
        flingBehavior =
            PagerDefaults.flingBehavior(
                state = state,
                snapPositionalThreshold = SIDE_SWIPE_THRESHOLD,
            ),
        key = { page -> page },
    ) { page ->
        if ((page == 0) != serverFirst) phone() else server()
    }
}

// How far a slow drag has to go, as part of the screen's width, to turn to the other side
private const val SIDE_SWIPE_THRESHOLD = 0.3f

// How fast a flick has to be to turn to the other side, as for the main pages
private val SIDE_FLICK_SPEED = 400.dp

/**
 * Swipes that start on something on a side that scrolls sideways too, such as Home's carousel, move
 * the pager once that thing is at its end. When such a swipe let go, Compose's own handling stopped
 * the thing's fling, which also left the pager between its sides until the next swipe. Here the
 * pager turns to a side itself when let go between them, as it does for swipes on the pager.
 */
private class SideSwipeConnection(
    private val state: PagerState,
    private val default: NestedScrollConnection,
    private val flickSpeed: Float,
) : NestedScrollConnection by default {
    private val betweenSides: Boolean
        get() = abs(state.currentPageOffsetFraction) > 0.001f

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!betweenSides) return default.onPreFling(available)
        val from = state.settledPage
        val moved = state.currentPage + state.currentPageOffsetFraction - from
        val target =
            when {
                available.x < -flickSpeed -> from + 1
                available.x > flickSpeed -> from - 1
                moved > SIDE_SWIPE_THRESHOLD -> from + 1
                moved < -SIDE_SWIPE_THRESHOLD -> from - 1
                else -> from
            }.coerceIn(0, state.pageCount - 1)
        state.animateScrollToPage(target)
        // The swipe was the pager's, so what scrolls inside doesn't fling as well
        return Velocity(available.x, 0f)
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        // In case a fling inside still left it between the sides
        if (betweenSides) state.animateScrollToPage(state.currentPage)
        return default.onPostFling(consumed, available)
    }
}

/**
 * Lets a row scroll sideways by itself, apart from the pages around it that swipe sideways too. Set
 * on a row whose own scrolling is turned off, it takes the whole swipe, also at the row's ends, and
 * passes nothing on: the pages never move with the row, a fling in the row never stops or turns
 * them as the bottom bar turns them, and a page that's still sliding never takes over the row's
 * swipe. Compose's own scrolling always shares a swipe with the pages around it, so the row is
 * moved here directly instead.
 */
@Composable
fun rememberSeparateRowScroll(state: LazyListState): Modifier {
    val fling = ScrollableDefaults.flingBehavior()
    // Dragging right shows what's to the left, which is the other way round right to left
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    val drag = rememberDraggableState { delta -> state.dispatchRawDelta(delta * sign) }
    return Modifier.draggable(
        state = drag,
        orientation = Orientation.Horizontal,
        // Catches a row that's still moving, as touching any list does
        startDragImmediately = state.isScrollInProgress,
        onDragStarted = { state.stopScroll() },
        onDragStopped = { velocity ->
            state.scroll { with(fling) { performFling(velocity * sign) } }
        },
    )
}
