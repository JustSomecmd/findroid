package dev.jdtech.jellyfin

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelsTab
import dev.jdtech.jellyfin.presentation.components.PageSwiper
import dev.jdtech.jellyfin.presentation.components.Side
import dev.jdtech.jellyfin.presentation.components.Sides
import dev.jdtech.jellyfin.presentation.components.rememberPageSwiper
import dev.jdtech.jellyfin.presentation.components.rememberSides
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.rememberKept
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** One of a mode's main tabs, each a page of the mode's pager. */
data class MainTab(
    val route: NavKey,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    /** It has nothing to show while its mode's Home can't be loaded, unlike Downloads. */
    val needsServer: Boolean = false,
)

/**
 * The app's two modes, each with its own [tabs], left to right. They match by place: Channels is
 * JRWI's Shows, and Home and Downloads are each other's.
 */
enum class AppMode(val tabs: List<MainTab>) {
    TUBEARCHIVIST(
        listOf(
            MainTab(TaHomeRoute, CoreR.string.title_home, CoreR.drawable.ic_home),
            MainTab(
                TaChannelsRoute,
                CoreR.string.ta_channels,
                CoreR.drawable.ic_users,
                needsServer = true,
            ),
            MainTab(DownloadsRoute, CoreR.string.title_download, CoreR.drawable.ic_download),
        )
    ),
    JRWI(
        listOf(
            MainTab(JrwiRoute, CoreR.string.title_home, CoreR.drawable.ic_home),
            MainTab(
                JrwiShowsRoute,
                CoreR.string.jrwi_shows,
                CoreR.drawable.ic_dice,
                needsServer = true,
            ),
            MainTab(JrwiDownloadsRoute, CoreR.string.title_download, CoreR.drawable.ic_download),
        )
    );

    val routes: List<NavKey> = tabs.map { it.route }

    val home: NavKey
        get() = routes.first()

    val other: AppMode
        get() = if (this == JRWI) TUBEARCHIVIST else JRWI

    companion object {
        /** The mode that has the main tab [route]. */
        fun of(route: NavKey): AppMode = entries.first { route in it.routes }
    }
}

/** Every main tab's page, each with a back stack of its own. */
val MAIN_ROUTES: Set<NavKey> = AppMode.entries.flatMap { it.routes }.toSet()

/**
 * The main tabs of both modes: which is open, which of its two sides each shows, and what turns
 * them. Which tab is open is the [navigation]'s, and so which mode is. The bottom bar, the pager
 * and the pages go by this alone.
 *
 * Without a connection, and offline mode off, Channels and Shows can't be opened: they're greyed
 * out in the bar and the pager goes from Home to Downloads. One that's open already stays until
 * it's left.
 */
@Stable
class MainTabs(
    private val navigation: NavigationState,
    private val navigator: Navigator,
    private val swipers: Map<AppMode, PageSwiper>,
    /** The sides of the tabs that have a server's: Home and Downloads in both modes. */
    private val sides: Map<NavKey, Sides>,
    /** The tabs of TubeArchivist's Channels. */
    val channelTabs: PagerState,
    /** Whether there are server's sides to turn to, which offline mode doesn't have. */
    private val hasServerSides: Boolean,
    /** The tabs each mode's pager has now, left to right. */
    private val inPager: MutableMap<AppMode, List<NavKey>>,
    /** Whether the server that a tab needs can't be reached now. */
    private val cutOff: (MainTab) -> Boolean,
) {
    val mode: AppMode
        get() = AppMode.of(navigation.topLevelRoute)

    /** The open tab. */
    val open: NavKey
        get() = navigation.topLevelRoute

    /** The tab the bottom bar lights up: the open one, or the one a swipe is heading to. */
    val lit: NavKey
        get() = swipers.getValue(mode).target?.let(routesOf(mode)::getOrNull) ?: open

    /** The tabs of [mode] there are to swipe between, left to right, each a page of its pager. */
    fun routesOf(mode: AppMode): List<NavKey> = inPager.getValue(mode)

    /** Whether [tab] can be opened, or is. */
    fun canOpen(tab: MainTab): Boolean = tab.route == open || !tab.needsServer || !cutOff(tab)

    /** Has each pager take tabs out and put them back, while nothing moves it. */
    suspend fun followConnection() = coroutineScope {
        AppMode.entries.forEach { mode ->
            launch {
                snapshotFlow {
                    if (swiperOf(mode).resting) mode.tabs.filter(::canOpen).map { it.route }
                    else null
                }
                    .filterNotNull()
                    .collect { inPager[mode] = it }
            }
        }
    }

    /** Whether nothing is open over the tabs. */
    val uncovered: Boolean
        get() = navigation.currentBackStack().last() == open

    /** Whether [tab] is the open one, with nothing over it and not being swiped. */
    fun atRest(tab: NavKey): Boolean =
        tab == open && uncovered && swipers.getValue(mode).target == null

    fun swiperOf(mode: AppMode): PageSwiper = swipers.getValue(mode)

    /** The two sides of [tab], for one that has them. */
    fun sidesOf(tab: NavKey): Sides = sides.getValue(tab)

    /** The pages inside [tab]: its two sides, or the tabs of Channels; null for none. */
    fun pagesInside(tab: NavKey): PagerState? =
        if (tab == TaChannelsRoute) channelTabs else sides[tab]?.pages.takeIf { hasServerSides }

    /**
     * Opens [tab] of the open mode, straight away, over a swipe that's still going. Not one that
     * can't be opened now.
     */
    fun open(tab: NavKey) {
        if (mode.tabs.any { it.route == tab && !canOpen(it) }) return
        val page = routesOf(mode).indexOf(tab)
        if (page >= 0) swiperOf(mode).turnTo(page)
        navigator.navigate(tab)
    }

    /** Opens [tab] of the open mode on the server's side. */
    fun openOnServer(tab: NavKey) {
        if (hasServerSides) sides[tab]?.jumpTo(Side.SERVER)
        open(tab)
    }

    /** Turns [tab] to its other side. */
    fun flip(tab: NavKey) {
        if (hasServerSides) sides[tab]?.flip()
    }

    /** Turns [tab] to the phone's side, at once when it's out of sight. */
    fun showPhone(tab: NavKey) {
        val sides = sides[tab] ?: return
        val mode = AppMode.of(tab)
        if (routesOf(mode).getOrNull(swiperOf(mode).pages.currentPage) == tab) {
            sides.turnTo(Side.PHONE)
        } else {
            sides.jumpTo(Side.PHONE)
        }
    }

    /** Has every tab of [mode] but [except] on the phone's side, as they're out of sight. */
    fun resetSides(mode: AppMode, except: NavKey? = null) {
        mode.routes.filter { it != except }.forEach { sides[it]?.jumpTo(Side.PHONE) }
    }

    /** Has [mode], which is out of sight, on its Home, where going back to it goes. */
    fun reset(mode: AppMode) {
        resetSides(mode)
        swiperOf(mode).pages.requestScrollToPage(0)
    }

    /**
     * Goes to the other mode, to the match there of [tab], the open one unless the bar gives
     * another, or to its Home when that match can't be opened now. With [keepSide] it opens on the
     * server's side when the open one is on it.
     */
    fun switchMode(keepSide: Boolean, tab: NavKey = open) {
        val to = mode.other
        val match = to.tabs[mode.routes.indexOf(tab).coerceAtLeast(0)]
        val route = if (canOpen(match)) match.route else to.home
        val page = routesOf(to).indexOf(route).coerceAtLeast(0)
        val onServer = keepSide && sides[open]?.onServer == true
        resetSides(to)
        if (onServer) sides[route]?.jumpTo(Side.SERVER)
        swiperOf(to).pages.requestScrollToPage(page)
        navigator.navigate(route)
    }
}

/**
 * The [MainTabs] of [navigation]. With [openOnPhone] tabs always open on the phone's side, also
 * when Android closed the app in the background and opens it again as it was.
 */
@Composable
fun rememberMainTabs(
    navigation: NavigationState,
    navigator: Navigator,
    openOnPhone: Boolean,
): MainTabs {
    val cutOff = rememberCutOff()
    val inPager = remember {
        mutableStateMapOf<AppMode, List<NavKey>>().apply {
            AppMode.entries.forEach { mode ->
                val open = navigation.topLevelRoute
                val tabs = mode.tabs.filter { it.route == open || !it.needsServer || !cutOff(it) }
                put(mode, tabs.map { it.route })
            }
        }
    }
    val swipers =
        AppMode.entries.associateWith { mode ->
            val first =
                inPager.getValue(mode).indexOf(navigation.topLevelRoute).coerceAtLeast(0)
            rememberPageSwiper(
                rememberPagerState(initialPage = first) { inPager.getValue(mode).size }
            )
        }
    // The stats are left of Home, so they don't come between Home and Channels; JRWI's archive is
    // left of its Home the same way
    val sides =
        mapOf(
            TaHomeRoute to rememberSides(serverFirst = true, phoneAfterRestart = openOnPhone),
            DownloadsRoute to rememberSides(phoneAfterRestart = openOnPhone),
            JrwiRoute to rememberSides(serverFirst = true, phoneAfterRestart = openOnPhone),
            JrwiDownloadsRoute to rememberSides(phoneAfterRestart = openOnPhone),
        )
    val channelTabs = rememberPagerState { TaChannelsTab.entries.size }
    val hasServerSides = !LocalOfflineMode.current
    val tabs =
        remember(navigation, navigator, swipers, sides, channelTabs, hasServerSides) {
            MainTabs(
                navigation = navigation,
                navigator = navigator,
                swipers = swipers,
                sides = sides,
                channelTabs = channelTabs,
                hasServerSides = hasServerSides,
                inPager = inPager,
                cutOff = cutOff,
            )
        }
    LaunchedEffect(tabs) { tabs.followConnection() }
    return tabs
}

/**
 * Whether the server that a tab needs can't be reached now: the phone is on no network, or the Home
 * of its mode found that the server doesn't answer. Never in offline mode, which asks no server.
 */
@Composable
private fun rememberCutOff(): (MainTab) -> Boolean {
    val connection = rememberKept { connection() }
    val connected by
        connection.connected.collectAsStateWithLifecycle(initialValue = connection.isConnected)
    val troubles = rememberKept { homeTroubles() }
    val taTrouble by troubles.tubeArchivist.collectAsStateWithLifecycle()
    val jrwiTrouble by troubles.jrwi.collectAsStateWithLifecycle()
    val offline by rememberUpdatedState(LocalOfflineMode.current)
    return remember {
        { tab: MainTab ->
            val trouble =
                when (AppMode.of(tab.route)) {
                    AppMode.TUBEARCHIVIST -> taTrouble
                    AppMode.JRWI -> jrwiTrouble
                }
            !offline && (!connected || trouble != null)
        }
    }
}
