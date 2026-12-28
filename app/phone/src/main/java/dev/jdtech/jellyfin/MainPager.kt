package dev.jdtech.jellyfin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import java.util.UUID
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * A mode's tabs side by side, to swipe between: TubeArchivist's Home, Channels and Downloads, or
 * JRWI's Home, Shows and Downloads. The two sides of Home, the Channels tabs and the two sides of
 * Downloads turn first, and the pager moves on once they're at their end, so swiping goes the
 * server's stats, Home, Subscribed, All channels, Playlists, the phone's downloads, then the
 * server's queue. The stats are left of Home, so they don't come between Home and Channels; JRWI's
 * archiver is left of its Home the same way. Offline there are no server sides, and without a
 * connection no Channels or Shows. One [PageSwiper] moves all of them, so every swipe feels the
 * same.
 */
@Composable
fun MainPager(
    mode: AppMode,
    tabs: MainTabs,
    navigator: Navigator,
    /** JRWI has a mode of its own, whose Downloads has its downloads. */
    jrwiShown: Boolean,
) {
    val swiper = tabs.swiperOf(mode)
    val pages = swiper.pages
    swiper.innerPages = { page -> tabs.routesOf(mode).getOrNull(page)?.let(tabs::pagesInside) }
    // A swipe opens the tab it comes to rest on
    swiper.onSettled = { page ->
        val route = tabs.routesOf(mode).getOrNull(page)
        if (route != null && tabs.mode == mode && tabs.open != route) navigator.navigate(route)
    }
    // Goes to the tab that's opened, such as by going back
    LaunchedEffect(tabs.open) {
        val page = tabs.routesOf(mode).indexOf(tabs.open)
        if (page >= 0) swiper.turnTo(page)
    }
    // A tab that's been left is on the phone's side when it's next opened, out of sight meanwhile.
    // Swipes already bring a tab in on its near side, which is the phone's.
    LaunchedEffect(tabs, swiper) {
        snapshotFlow { tabs.open.takeIf { swiper.resting && tabs.mode == mode } }
            .filterNotNull()
            .collect { tabs.resetSides(mode, except = it) }
    }
    DisposableEffect(tabs) { onDispose { if (tabs.mode != mode) tabs.reset(mode) } }

    // The tabs' search fields and accounts, which stay put as the tabs are swiped
    val barHost = remember { MainBarHost() }
    CompositionLocalProvider(
        LocalLifecycleOwner provides
            rememberGatedLifecycleOwner(active = tabs.uncovered && tabs.mode == mode),
        LocalInMainPager provides true,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pages,
                // Worked out once here, as the pages move while they slide
                modifier =
                    Modifier.fillMaxSize()
                        .recalculateWindowInsets()
                        .pageSwipes(
                            swiper,
                            enabled = tabs.uncovered && tabs.mode == mode,
                        ),
                // Swiped by the swiper alone, which also moves the pages' own pages
                userScrollEnabled = false,
                // By its place among all of the mode's tabs, so the open one stays when Channels or
                // Shows goes from before it
                key = { page ->
                    tabs.routesOf(mode).getOrNull(page)?.let(mode.routes::indexOf) ?: -1 - page
                },
            ) { page ->
                MainBarPageBox(index = page, host = barHost, pages = pages) {
                    val route = tabs.routesOf(mode).getOrNull(page) ?: return@MainBarPageBox
                    MainPage(
                        route = route,
                        tabs = tabs,
                        navigator = navigator,
                        jrwiShown = jrwiShown,
                    )
                }
            }
            MainBarOverlay(host = barHost, pages = pages, modifier = Modifier.matchParentSize())
        }
    }
}

/** The page of the main tab [route]. */
@Composable
private fun MainPage(
    route: NavKey,
    tabs: MainTabs,
    navigator: Navigator,
    jrwiShown: Boolean,
) {
    val openVideo = resumedAction<String> { navigator.navigate(TaVideoRoute(it)) }
    val openChannel = resumedAction<String> { navigator.navigateOrReuse(TaChannelRoute(it)) }
    val openPlaylist = resumedAction<String> { navigator.navigate(TaPlaylistRoute(it)) }
    val openTopic = resumedAction<String> { navigator.navigate(TaTopicRoute(it)) }
    val openItem = resumedAction<FindroidItem> { navigator.navigateToItem(it) }
    val openPost = resumedAction<Long> { navigator.navigate(JrwiItemRoute(it)) }
    val openShow = resumedAction<String> { navigator.navigate(JrwiShowRoute(it)) }
    val openTaSettings = dropUnlessResumed { navigator.navigate(TaSettingsRoute) }
    val inJrwi = AppMode.of(route) == AppMode.JRWI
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
                        scope.launch {
                            tabs.channelTabs.scrollToPage(TaChannelsTab.PLAYLISTS.ordinal)
                        }
                        tabs.open(TaChannelsRoute)
                    },
                    onManageServers = dropUnlessResumed { navigator.navigate(ServersRoute) },
                    onTubeArchivistSettings = openTaSettings,
                    onRemovedVideosClick = dropUnlessResumed { navigator.navigate(TaRemovedRoute) },
                    onQueueClick = { tabs.openOnServer(DownloadsRoute) },
                    onPlayQueueClick = dropUnlessResumed { navigator.navigate(PlayQueueRoute) },
                    sides = tabs.sidesOf(route),
                )
            TaChannelsRoute ->
                TaChannelsScreen(
                    onChannelClick = openChannel,
                    onPlaylistClick = openPlaylist,
                    onTopicClick = openTopic,
                    onTubeArchivistSettings = openTaSettings,
                    tabs = tabs.channelTabs,
                )
            DownloadsRoute ->
                TaDownloadsScreen(
                    onItemClick = openItem,
                    onVideoClick = openVideo,
                    onChannelClick = openChannel,
                    onShowClick =
                        resumedAction<UUID> { navigator.navigate(ShowRoute(it.toString())) },
                    onJrwiShowClick = openShow,
                    onJrwiItemClick = openPost,
                    sides = tabs.sidesOf(route),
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
                    sides = tabs.sidesOf(route),
                )
            JrwiShowsRoute -> JrwiShowsScreen(onShowClick = openShow)
            JrwiDownloadsRoute ->
                JrwiDownloadsScreen(
                    onItemClick = openItem,
                    onJrwiItemClick = openPost,
                    onShowClick = openShow,
                    sides = tabs.sidesOf(route),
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
