package dev.jdtech.jellyfin

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.window.core.layout.WindowSizeClass
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One of a mode's main tabs, each a page of the main pager. */
data class MainTab(
    val route: NavKey,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
)

// The two modes' tabs, left to right. They match by place: Channels is JRWI's Shows, and Home and
// Downloads are each other's
val TA_TABS =
    listOf(
        MainTab(TaHomeRoute, CoreR.string.title_home, CoreR.drawable.ic_home),
        MainTab(TaChannelsRoute, CoreR.string.ta_channels, CoreR.drawable.ic_users),
        MainTab(DownloadsRoute, CoreR.string.title_download, CoreR.drawable.ic_download),
    )
val JRWI_TABS =
    listOf(
        MainTab(JrwiRoute, CoreR.string.title_home, CoreR.drawable.ic_home),
        MainTab(JrwiShowsRoute, CoreR.string.jrwi_shows, CoreR.drawable.ic_dice),
        MainTab(JrwiDownloadsRoute, CoreR.string.title_download, CoreR.drawable.ic_download),
    )

val List<MainTab>.routes: List<NavKey>
    get() = map { it.route }

/** Every main tab's page, each with a back stack of its own. */
val MAIN_ROUTES: Set<NavKey> = (TA_TABS + JRWI_TABS).map { it.route }.toSet()

/**
 * The open mode's tabs at the bottom, or at the side of a wide window, around [content]; hidden
 * while a page is open over the tabs. With JRWI set up the switch between the modes comes first. In
 * JRWI mode the bar is in the archiver's colours, and lights up in its purple.
 *
 * A tap opens a tab, and on the open one turns it to its other side ([onOtherSide]). Holding a tab
 * does that too, and a double tap goes to its match in the other mode; with [gesturesSwapped] these
 * two are the other way round. With [openOnPhone] a tap always shows a tab's own side, the phone's,
 * and never turns it to the server's.
 */
@Composable
fun MainBar(
    tabs: List<MainTab>,
    shown: Boolean,
    jrwiMode: Boolean,
    jrwiShown: Boolean,
    /** The tab that lights up: the open one, or the one a swipe is heading to. */
    selected: NavKey,
    gesturesSwapped: Boolean,
    openOnPhone: Boolean,
    /** Whether the tab is the open one with nothing over it, and not being swiped. */
    atRest: (NavKey) -> Boolean,
    onOpen: (NavKey) -> Unit,
    onOtherSide: (NavKey) -> Unit,
    /** Turns a tab to its own side, if it isn't on it. */
    onPhoneSide: (NavKey) -> Unit,
    /** Goes to the other mode, to the match there of a tab, or of the open one for null. */
    onSwitchMode: (NavKey?) -> Unit,
    content: @Composable () -> Unit,
) {
    val scaffoldState = rememberNavigationSuiteScaffoldState()
    LaunchedEffect(shown) { if (shown) scaffoldState.show() else scaffoldState.hide() }

    val windowAdaptiveInfo = currentWindowAdaptiveInfo()
    val layoutType =
        with(windowAdaptiveInfo) {
            if (
                windowSizeClass.isWidthAtLeastBreakpoint(
                    WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND
                )
            ) {
                NavigationSuiteType.NavigationRail
            } else {
                NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(this)
            }
        }

    val doubleTapMillis = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val lastTap = remember { LastTap() }
    // A tap on the open tab turns it to its other side, but only once it's clear the tap isn't the
    // first of a double tap, which does something else
    val scope = rememberCoroutineScope()
    val pendingSide = remember { mutableStateOf<Job?>(null) }
    val otherMode: (NavKey) -> Unit = { route -> if (jrwiShown) onSwitchMode(route) }
    val otherSide: (NavKey) -> Unit = { route ->
        onOpen(route)
        onOtherSide(route)
    }
    val onDoubleTap = if (gesturesSwapped) otherSide else otherMode
    val onHold = if (gesturesSwapped) otherMode else otherSide

    val jrwiColors = jrwiItemColors()
    NavigationSuiteScaffold(
        navigationSuiteItems = {
            // The switch between the modes comes first, at the far left (or the top of the rail)
            if (jrwiShown) {
                item(
                    selected = false,
                    onClick = { onSwitchMode(null) },
                    // Without a label, so the switch has the item's height to itself
                    icon = {
                        ModeSwitch(
                            jrwi = jrwiMode,
                            onSwitch = { toJrwi -> if (toJrwi != jrwiMode) onSwitchMode(null) },
                        )
                    },
                    colors = if (jrwiMode) jrwiColors else null,
                )
            }
            tabs.forEach { tab ->
                item(
                    selected = selected == tab.route,
                    onClick = {
                        val doubleTap = lastTap.isSecond(tab.route, doubleTapMillis)
                        pendingSide.value?.cancel()
                        pendingSide.value = null
                        if (doubleTap) {
                            onDoubleTap(tab.route)
                        } else {
                            if (openOnPhone) {
                                // The open tab once it's clear this isn't a double tap, which may
                                // go by the side it's on
                                if (atRest(tab.route)) {
                                    pendingSide.value = scope.launch {
                                        delay(doubleTapMillis)
                                        onPhoneSide(tab.route)
                                    }
                                } else {
                                    onPhoneSide(tab.route)
                                }
                            } else if (!gesturesSwapped && atRest(tab.route)) {
                                // Not with the gestures swapped, as a double tap does that then
                                pendingSide.value = scope.launch {
                                    delay(doubleTapMillis)
                                    onOtherSide(tab.route)
                                }
                            }
                            onOpen(tab.route)
                        }
                    },
                    icon = {
                        val icon =
                            @Composable {
                                Icon(
                                    painter = painterResource(tab.icon),
                                    contentDescription = stringResource(tab.title),
                                    modifier =
                                        Modifier.onHold {
                                            pendingSide.value?.cancel()
                                            onHold(tab.route)
                                        },
                                )
                            }
                        // JRWI mode's highlight has small corners, as its pages
                        if (jrwiMode) {
                            JrwiNavHighlight(
                                selected = selected == tab.route,
                                rail = layoutType == NavigationSuiteType.NavigationRail,
                                content = icon,
                            )
                        } else {
                            icon()
                        }
                    },
                    label = { Text(text = stringResource(tab.title)) },
                    colors = if (jrwiMode) jrwiColors else null,
                )
            }
        },
        layoutType = layoutType,
        navigationSuiteColors =
            if (jrwiMode) {
                NavigationSuiteDefaults.colors(
                    navigationBarContainerColor = JrwiColors.Header,
                    navigationBarContentColor = JrwiColors.Text,
                    navigationRailContainerColor = JrwiColors.Header,
                    navigationRailContentColor = JrwiColors.Text,
                    navigationDrawerContainerColor = JrwiColors.Header,
                    navigationDrawerContentColor = JrwiColors.Text,
                )
            } else {
                NavigationSuiteDefaults.colors()
            },
        state = scaffoldState,
        content = content,
    )
}

/**
 * Calls [onHold] when the pointer is held down on this element for the long-press time. Until then
 * nothing is consumed, so a tap still reaches the bar's item; after a hold, the rest of the press
 * is consumed, so the item doesn't take it as a tap too.
 */
@Composable
private fun Modifier.onHold(onHold: () -> Unit): Modifier {
    // As it is now, without starting over while the pointer is still down
    val current by rememberUpdatedState(onHold)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val released =
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    waitForUpOrCancellation()
                }
            if (released == null) {
                current()
                do {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
}

/** The bottom bar's last tap, to tell a double tap on one tab from two single taps. */
private class LastTap {
    private var route: NavKey? = null
    private var at = 0L

    /** Whether a tap on [tapped] now is the second of a double tap, which then starts over. */
    fun isSecond(tapped: NavKey, timeoutMillis: Long): Boolean {
        val now = SystemClock.uptimeMillis()
        val second = route == tapped && now - at <= timeoutMillis
        route = if (second) null else tapped
        at = now
        return second
    }
}

/**
 * JRWI mode's tabs in the bottom bar, rail or drawer: on the archiver's dark purple, lighting up in
 * the purple of its server side when open. The bar's and rail's own highlight is always fully
 * round, so it's left out and [JrwiNavHighlight] draws a square-cornered one.
 */
@Composable
private fun jrwiItemColors() =
    NavigationSuiteDefaults.itemColors(
        navigationBarItemColors =
            NavigationBarItemDefaults.colors(
                selectedIconColor = JrwiPurple.Ink,
                selectedTextColor = JrwiPurple.Accent,
                indicatorColor = Color.Transparent,
                unselectedIconColor = JrwiPurple.Muted,
                unselectedTextColor = JrwiPurple.Muted,
            ),
        navigationRailItemColors =
            NavigationRailItemDefaults.colors(
                selectedIconColor = JrwiPurple.Ink,
                selectedTextColor = JrwiPurple.Accent,
                indicatorColor = Color.Transparent,
                unselectedIconColor = JrwiPurple.Muted,
                unselectedTextColor = JrwiPurple.Muted,
            ),
        navigationDrawerItemColors =
            NavigationDrawerItemDefaults.colors(
                selectedContainerColor = JrwiPurple.Accent,
                selectedIconColor = JrwiPurple.Ink,
                selectedTextColor = JrwiPurple.Ink,
                unselectedIconColor = JrwiPurple.Muted,
                unselectedTextColor = JrwiPurple.Muted,
            ),
    )

/**
 * The open tab's highlight in JRWI mode: the bar's or rail's own size (64 or 56 by 32), with small
 * corners, growing from the middle as the bar's own does. Drawn behind the icon, past its edges.
 */
@Composable
private fun JrwiNavHighlight(selected: Boolean, rail: Boolean, content: @Composable () -> Unit) {
    val shown by animateFloatAsState(if (selected) 1f else 0f, label = "highlight")
    val width = if (rail) RAIL_HIGHLIGHT_WIDTH else BAR_HIGHLIGHT_WIDTH
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.drawBehind {
                if (shown <= 0f) return@drawBehind
                val w = width.toPx() * shown
                val h = HIGHLIGHT_HEIGHT.toPx()
                drawRoundRect(
                    color = JrwiPurple.Accent.copy(alpha = shown),
                    topLeft = Offset((size.width - w) / 2, (size.height - h) / 2),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(HIGHLIGHT_CORNER.toPx()),
                )
            },
    ) {
        content()
    }
}

private val BAR_HIGHLIGHT_WIDTH = 64.dp
private val RAIL_HIGHLIGHT_WIDTH = 56.dp
private val HIGHLIGHT_HEIGHT = 32.dp
private val HIGHLIGHT_CORNER = 6.dp
