package dev.jdtech.jellyfin

import android.os.Process
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsScope
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelsTab
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.navigation.resumedAction
import dev.jdtech.jellyfin.presentation.components.pageSwipes
import dev.jdtech.jellyfin.presentation.components.rememberPageSwiper
import dev.jdtech.jellyfin.presentation.film.components.LocalMainBarActions
import dev.jdtech.jellyfin.presentation.film.components.MainBarActions
import dev.jdtech.jellyfin.presentation.film.components.MainBarHost
import dev.jdtech.jellyfin.presentation.film.components.MainBarOverlay
import dev.jdtech.jellyfin.presentation.film.components.MainBarPageBox
import dev.jdtech.jellyfin.presentation.jrwi.JrwiDownloadsScreen
import dev.jdtech.jellyfin.presentation.jrwi.JrwiHomeScreen
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowsScreen
import dev.jdtech.jellyfin.presentation.tube.LocalInMainPager
import dev.jdtech.jellyfin.presentation.tube.TaChannelsScreen
import dev.jdtech.jellyfin.presentation.tube.TaDownloadsScreen
import dev.jdtech.jellyfin.presentation.tube.TaHomeScreen
import dev.jdtech.jellyfin.presentation.tube.rememberSidePagerState
import dev.jdtech.jellyfin.presentation.tube.requestOwnSide
import dev.jdtech.jellyfin.presentation.tube.serverSideShown
import dev.jdtech.jellyfin.presentation.tube.showSide
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Lets the bottom bar turn the main pager straight away, also to the tab that's still open. */
class MainPagerTurns {
    var turnTo: ((NavKey) -> Unit)? = null

    /** Whether the open tab shows its server side, read when switching modes. */
    var serverSideShown: (() -> Boolean)? = null

    /** The tab the next mode's pager opens on its server side, as the last one was. */
    var startOnServer: NavKey? = null
}

/**
 * Which side the tabs with a server side show: Home and Downloads in both modes, whose sides are
 * pages of the main pager. A tab opens on its own side, and what turns it to its other side is up
 * to the bottom bar ([MainBar]).
 */
class TabSides {
    private val requests = MutableSharedFlow<SideRequest>(extraBufferCapacity = 4)

    /** Turns [route] to its server side, to its own side, or with null to the side it isn't on. */
    fun show(route: NavKey, server: Boolean?) {
        requests.tryEmit(SideRequest(route, server))
    }

    /** The sides asked of [route]. */
    fun requestsFor(route: NavKey): Flow<Boolean?> =
        requests.filter { it.route == route }.map { it.server }

    private data class SideRequest(val route: NavKey, val server: Boolean?)
}

/**
 * A mode's tabs side by side, to swipe between: TubeArchivist's Home, Channels and Downloads, or
 * JRWI's Home, Shows and Downloads. The two sides of Home, the Channels tabs and the two sides of
 * Downloads turn first, and the pager moves on once they're at their end, so swiping goes the
 * server's stats, Home, Subscribed, All channels, Playlists, the phone's downloads, then the
 * server's queue. The stats are left of Home, so they don't come between Home and Channels; JRWI's
 * archiver is left of its Home the same way. Offline there are no server sides. One [PageSwiper]
 * moves all of them, so every swipe feels the same.
 */
@Composable
fun MainPager(
    navigationState: NavigationState,
    navigator: Navigator,
    mainPages: List<NavKey>,
    active: Boolean,
    swipeTarget: MutableState<NavKey?>,
    turns: MainPagerTurns,
    tabSides: TabSides,
    /** Tabs always open on their own side, the phone's, also when the app is started again. */
    openOnPhone: Boolean,
    /** JRWI has a mode of its own, whose Downloads has its downloads. */
    jrwiShown: Boolean,
) {
    val topLevelRoute = navigationState.topLevelRoute
    val serverSides = !LocalOfflineMode.current
    // Read in the effects below, which keep running as the pages change
    val currentPages by rememberUpdatedState(mainPages)
    val pages =
        rememberPagerState(initialPage = mainPages.indexOf(topLevelRoute).coerceAtLeast(0)) {
            mainPages.size
        }
    // The tab on the side the other mode's was on, when the pager comes in with a switch of modes
    val startOnServer = remember { turns.startOnServer.also { turns.startOnServer = null } }
    val channelTabs = rememberPagerState { TaChannelsTab.entries.size }
    val sides =
        listOf(
            TwoSides(
                TaHomeRoute,
                rememberSidePagerState(serverFirst = true, onServer = startOnServer == TaHomeRoute),
                serverFirst = true,
            ),
            TwoSides(
                DownloadsRoute,
                rememberSidePagerState(onServer = startOnServer == DownloadsRoute),
            ),
            TwoSides(
                JrwiRoute,
                rememberSidePagerState(serverFirst = true, onServer = startOnServer == JrwiRoute),
                serverFirst = true,
            ),
            TwoSides(
                JrwiDownloadsRoute,
                rememberSidePagerState(onServer = startOnServer == JrwiDownloadsRoute),
            ),
        )
    fun sidesOf(route: NavKey?): TwoSides? = sides.firstOrNull { it.route == route }
    // Android closes the app in the background when it needs the memory, and then has it open as it
    // was, with the sides it was left on. Turning the phone keeps the app going, and the sides
    var startedIn by rememberSaveable { mutableIntStateOf(Process.myPid()) }
    DisposableEffect(Unit) {
        if (startedIn != Process.myPid()) {
            startedIn = Process.myPid()
            if (openOnPhone) sides.forEach { it.pages.requestOwnSide(it.serverFirst) }
        }
        onDispose {}
    }
    val swiper = rememberPageSwiper(pages)
    swiper.innerPages = { page ->
        when (val route = currentPages.getOrNull(page)) {
            TaChannelsRoute -> channelTabs
            else -> if (serverSides) sidesOf(route)?.pages else null
        }
    }
    // A swipe opens the tab it comes to rest on
    swiper.onSettled = { page ->
        val route = currentPages.getOrNull(page)
        val current = navigationState.topLevelRoute
        if (route != null && current in currentPages && current != route) navigator.navigate(route)
    }

    // The bottom bar's taps turn Home and Downloads to a side
    val sideScope = rememberCoroutineScope()
    LaunchedEffect(tabSides, serverSides) {
        if (!serverSides) return@LaunchedEffect
        sides.forEach { tab ->
            launch {
                tabSides.requestsFor(tab.route).collect {
                    val inView = currentPages.getOrNull(pages.currentPage) == tab.route
                    if (it == false && !inView) {
                        // Out of sight, so at once: it's on its own side as it comes in
                        tab.pages.requestOwnSide(tab.serverFirst)
                    } else {
                        tab.pages.showSide(sideScope, server = it, serverFirst = tab.serverFirst)
                    }
                }
            }
        }
    }
    // A tab that's been left is on its own side when it's next opened, out of sight meanwhile.
    // Swipes already bring a tab in on its near side, which is its own side.
    LaunchedEffect(pages) {
        snapshotFlow { currentPages.getOrNull(pages.settledPage) }
            .collect { route ->
                sides
                    .filter { it.route != route }
                    .forEach { it.pages.requestOwnSide(it.serverFirst) }
            }
    }

    // The bottom bar turns the pager as it's tapped, and back once it's gone back
    DisposableEffect(turns, swiper) {
        val turnTo: (NavKey) -> Unit = { route ->
            val page = currentPages.indexOf(route)
            if (page >= 0) swiper.turnTo(page)
        }
        turns.turnTo = turnTo
        val serverSideShown = {
            sidesOf(currentPages.getOrNull(pages.currentPage))?.let {
                it.pages.serverSideShown(it.serverFirst)
            } == true
        }
        turns.serverSideShown = serverSideShown
        // Left to the next mode's pager when that one's already in
        onDispose {
            if (turns.turnTo === turnTo) turns.turnTo = null
            if (turns.serverSideShown === serverSideShown) turns.serverSideShown = null
        }
    }
    LaunchedEffect(topLevelRoute, mainPages) {
        val page = mainPages.indexOf(topLevelRoute)
        if (page >= 0) swiper.turnTo(page)
    }

    // The bottom bar lights up the page a swipe is heading to straight away: where it would come
    // to rest if let go, or where a flick will land. It goes back to the open tab once that's
    // caught up.
    LaunchedEffect(swiper) {
        snapshotFlow { swiper.target?.let { currentPages.getOrNull(it) } }
            .collect { swipeTarget.value = it }
    }
    // Leaves the bottom bar to the open tab when the pager goes, as with a switch of modes
    DisposableEffect(Unit) { onDispose { swipeTarget.value = null } }

    // The tabs' search fields and accounts, which stay put as the tabs are swiped
    val barHost = remember { MainBarHost() }
    CompositionLocalProvider(
        LocalLifecycleOwner provides rememberGatedLifecycleOwner(active),
        LocalInMainPager provides true,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pages,
                // Worked out once here, as the pages move while they slide
                modifier =
                    Modifier.fillMaxSize().recalculateWindowInsets().pageSwipes(swiper, active),
                // Swiped by the swiper alone, which also moves the pages' own pages
                userScrollEnabled = false,
            ) { page ->
                MainBarPageBox(index = page, host = barHost, pages = pages) {
                    val route = mainPages.getOrNull(page) ?: return@MainBarPageBox
                    MainPage(
                        route = route,
                        navigator = navigator,
                        sides = { tab -> sides.first { it.route == tab }.pages },
                        channelTabs = channelTabs,
                        onOpenTab = { tab -> turns.turnTo?.invoke(tab) },
                        jrwiShown = jrwiShown,
                    )
                }
            }
            MainBarOverlay(host = barHost, pages = pages, modifier = Modifier.matchParentSize())
        }
    }
}

/** The own side and the server side of the tab [route], as [pages], the server's first or last. */
private class TwoSides(
    val route: NavKey,
    val pages: PagerState,
    val serverFirst: Boolean = false,
)

/** The page of the main tab [route]. */
@Composable
private fun MainPage(
    route: NavKey,
    navigator: Navigator,
    /** The own side and the server side of a tab that has them. */
    sides: (NavKey) -> PagerState,
    channelTabs: PagerState,
    /** Turns the pager to another tab. */
    onOpenTab: (NavKey) -> Unit,
    jrwiShown: Boolean,
) {
    val openVideo = resumedAction<String> { navigator.navigate(TaVideoRoute(it)) }
    val openChannel = resumedAction<String> { navigator.navigateOrReuse(TaChannelRoute(it)) }
    val openPlaylist = resumedAction<String> { navigator.navigate(TaPlaylistRoute(it)) }
    val openItem = resumedAction<FindroidItem> { navigator.navigateToItem(it) }
    val openPost = resumedAction<Long> { navigator.navigate(JrwiItemRoute(it)) }
    val openShow = resumedAction<String> { navigator.navigate(JrwiShowRoute(it)) }
    val openTaSettings = dropUnlessResumed { navigator.navigate(TaSettingsRoute) }
    val inJrwi = route in JRWI_TABS.routes
    val bar =
        MainBarActions(
            onSearch =
                dropUnlessResumed {
                    navigator.navigate(if (inJrwi) JrwiSearchRoute else TaSearchRoute)
                },
            onAccount =
                dropUnlessResumed {
                    navigator.navigate(SettingsRoute(indexes = listOf(CoreR.string.title_settings)))
                },
        )
    val scope = rememberCoroutineScope()
    CompositionLocalProvider(LocalMainBarActions provides bar) {
        when (route) {
            TaHomeRoute ->
                TaHomeScreen(
                    onVideoClick = openVideo,
                    onChannelClick = openChannel,
                    onPlaylistClick = openPlaylist,
                    onPlaylistsClick = {
                        // Channels, turned to its Playlists tab
                        scope.launch { channelTabs.scrollToPage(TaChannelsTab.PLAYLISTS.ordinal) }
                        onOpenTab(TaChannelsRoute)
                        navigator.navigate(TaChannelsRoute)
                    },
                    onManageServers = dropUnlessResumed { navigator.navigate(ServersRoute) },
                    onTubeArchivistSettings = openTaSettings,
                    onRemovedVideosClick = dropUnlessResumed { navigator.navigate(TaRemovedRoute) },
                    onHistoryClick = dropUnlessResumed { navigator.navigate(WatchHistoryRoute) },
                    onPlayQueueClick = dropUnlessResumed { navigator.navigate(PlayQueueRoute) },
                    sides = sides(route),
                )
            TaChannelsRoute ->
                TaChannelsScreen(
                    onChannelClick = openChannel,
                    onPlaylistClick = openPlaylist,
                    onTubeArchivistSettings = openTaSettings,
                    tabs = channelTabs,
                )
            DownloadsRoute ->
                TaDownloadsScreen(
                    onItemClick = openItem,
                    onChannelClick = openChannel,
                    onJrwiItemClick = openPost,
                    sides = sides(route),
                    // JRWI's are in its own mode's Downloads, while it has one
                    downloadsScope = if (jrwiShown) DownloadsScope.NOT_JRWI else DownloadsScope.ALL,
                )
            JrwiRoute ->
                JrwiHomeScreen(
                    onItemClick = openPost,
                    onPlayItem =
                        resumedAction<Pair<Long, Boolean>> { (postId, audio) ->
                            navigator.navigate(
                                JrwiItemRoute(postId, playVideo = !audio, playAudio = audio)
                            )
                        },
                    onShowClick = openShow,
                    onSettings = dropUnlessResumed { navigator.navigate(JrwiSettingsRoute) },
                    sides = sides(route),
                )
            JrwiShowsRoute -> JrwiShowsScreen(onShowClick = openShow)
            JrwiDownloadsRoute ->
                JrwiDownloadsScreen(
                    onItemClick = openItem,
                    onJrwiItemClick = openPost,
                    sides = sides(route),
                )
            else -> Unit
        }
    }
}

/**
 * A lifecycle that follows the app's, but stops short of resumed while [active] is false. The main
 * pages then act as when their screen is covered by another, and update when it's uncovered.
 */
@Composable
private fun rememberGatedLifecycleOwner(active: Boolean): LifecycleOwner {
    val parent = LocalLifecycleOwner.current
    val owner = remember { GatedLifecycleOwner() }
    val currentActive by rememberUpdatedState(active)
    DisposableEffect(parent) {
        val observer = LifecycleEventObserver { _, _ ->
            owner.follow(parent.lifecycle.currentState, currentActive)
        }
        parent.lifecycle.addObserver(observer)
        onDispose {
            parent.lifecycle.removeObserver(observer)
            owner.follow(Lifecycle.State.DESTROYED, false)
        }
    }
    LaunchedEffect(active) { owner.follow(parent.lifecycle.currentState, active) }
    return owner
}

private class GatedLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)

    override val lifecycle: Lifecycle
        get() = registry

    fun follow(parentState: Lifecycle.State, active: Boolean) {
        val target =
            if (active || parentState < Lifecycle.State.STARTED) parentState
            else Lifecycle.State.STARTED
        // A lifecycle that never started can't be ended, and one that ended can't come back
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        if (
            target == Lifecycle.State.DESTROYED &&
                registry.currentState == Lifecycle.State.INITIALIZED
        ) {
            return
        }
        registry.currentState = target
    }
}
