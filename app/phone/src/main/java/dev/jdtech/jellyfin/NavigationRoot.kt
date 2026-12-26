package dev.jdtech.jellyfin

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiNavViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaNavViewModel
import dev.jdtech.jellyfin.navigation.navigateOrReuse
import dev.jdtech.jellyfin.presentation.audio.AudioMiniPlayer
import dev.jdtech.jellyfin.presentation.audio.AudioViewModel
import dev.jdtech.jellyfin.presentation.components.PlayedDownloadPopup
import dev.jdtech.jellyfin.presentation.coordinator.AccountChoiceDialog
import dev.jdtech.jellyfin.presentation.jrwi.LocalJrwiBaseUrl
import dev.jdtech.jellyfin.presentation.setup.permission.PermissionScreen
import dev.jdtech.jellyfin.presentation.tube.LocalTaBaseUrl
import dev.jdtech.jellyfin.presentation.tube.VideoMenuHost
import dev.jdtech.jellyfin.presentation.utils.SystemBarIcons
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionAction
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val GLOBAL_TRANSITION_SPEC = fadeIn(tween(300)) togetherWith fadeOut(tween(300))

/**
 * The app: its setup until a Jellyfin server and account are picked, then TubeArchivist's main
 * tabs, JRWI's beside them once the archiver is set up, and the pages that open from them.
 */
@Composable
fun NavigationRoot(
    hasServers: Boolean,
    hasCurrentServer: Boolean,
    hasCurrentUser: Boolean,
) {
    val setupComplete = hasServers && hasCurrentServer && hasCurrentUser

    val taNavViewModel: TaNavViewModel = hiltViewModel()
    val taBaseUrl by taNavViewModel.baseUrl.collectAsStateWithLifecycle()

    val jrwiNavViewModel: JrwiNavViewModel = hiltViewModel()
    val jrwiBaseUrl by jrwiNavViewModel.baseUrl.collectAsStateWithLifecycle()
    val barGesturesSwapped by jrwiNavViewModel.barGesturesSwapped.collectAsStateWithLifecycle()
    val tabsOpenOnPhone by jrwiNavViewModel.tabsOpenOnPhone.collectAsStateWithLifecycle()

    val setupStartRoute: NavKey =
        when {
            hasServers && hasCurrentServer -> UsersRoute
            hasServers -> ServersRoute
            else -> WelcomeRoute
        }

    // Navigation state for both modes is hoisted so that it survives switching between them.
    val setupBackStack = rememberNavBackStack(setupStartRoute)
    val navigationState =
        rememberNavigationState(startRoute = TaHomeRoute, topLevelRoutes = MAIN_ROUTES)
    val navigator = remember(navigationState) { Navigator(navigationState) }
    // Back from JRWI mode's Shows or Downloads goes to its Home, and from there to TubeArchivist's
    navigator.backTo = { route ->
        if (route == JrwiShowsRoute || route == JrwiDownloadsRoute) JrwiRoute else null
    }
    // A JRWI episode's video opens on the episode's page, as on the downloads page while it's still
    // downloading; downloaded TubeArchivist videos open on their TubeArchivist page
    navigator.episodeRedirect = { itemId ->
        taNavViewModel.jrwiItemId(itemId)?.let { JrwiItemRoute(it) }
            ?: taNavViewModel.downloadedVideoId(itemId)?.let { TaVideoRoute(it) }
    }

    // The entry decorators hold the per-entry SavedState and ViewModel stores. They must be
    // hoisted as well, otherwise the retained state would be discarded when switching modes.
    val saveableStateHolderDecorator = rememberSaveableStateHolderNavEntryDecorator<NavKey>()
    val viewModelStoreDecorator = rememberViewModelStoreNavEntryDecorator<NavKey>()
    val entryDecorators =
        remember(saveableStateHolderDecorator, viewModelStoreDecorator) {
            listOf(saveableStateHolderDecorator, viewModelStoreDecorator, OpaquePageDecorator)
        }

    // Live setup condition: keep the back stacks in a consistent state across mode switches. The
    // stacks are reconciled during composition (rather than in a LaunchedEffect, which only runs
    // after the first frame has been composed) so the first frame of the new mode already shows
    // the right screen.
    val appliedSetupMode = remember { AppliedSetupMode(setupComplete) }
    if (appliedSetupMode.setupComplete != setupComplete) {
        if (setupComplete) {
            // Setup completed: discard the setup flow and land on Home.
            navigator.navigateHome()
        } else {
            // Setup became incomplete: restart the setup flow at the appropriate screen.
            setupBackStack.clear()
            setupBackStack.add(setupStartRoute)
        }
        appliedSetupMode.setupComplete = setupComplete
    }

    // The activity-scoped permission ViewModel is shared by the interstitial and the setup screen.
    val permissionViewModel: PermissionViewModel = hiltViewModel()
    val permissionState by permissionViewModel.state.collectAsStateWithLifecycle()

    if (setupComplete) {
        // Upgrader interstitial: shown before the home screen until the user decides or
        // dismisses it for this session.
        if (permissionState.showInterstitial) {
            PermissionScreen(
                viewModel = permissionViewModel,
                onDecided = {},
                onBackPressed = { permissionViewModel.onAction(PermissionAction.OnDismiss) },
            )
        } else {
            CompositionLocalProvider(
                LocalTaBaseUrl provides taBaseUrl,
                LocalJrwiBaseUrl provides jrwiBaseUrl,
            ) {
                // Every page's videos open the same menu, over the bars too
                VideoMenuHost(onOpenQueue = { navigator.navigateOrReuse(PlayQueueRoute) }) {
                    MainNavigation(
                        navigationState = navigationState,
                        navigator = navigator,
                        entryDecorators = entryDecorators,
                        jrwiShown = jrwiBaseUrl != null,
                        barGesturesSwapped = barGesturesSwapped,
                        tabsOpenOnPhone = tabsOpenOnPhone,
                        permissionViewModel = permissionViewModel,
                        permissionApplicable = permissionState.currentRequest != null,
                    )
                }
            }
        }
    } else {
        SetupNavigation(
            backStack = setupBackStack,
            entryDecorators = entryDecorators,
            permissionViewModel = permissionViewModel,
            permissionApplicable = permissionState.currentRequest != null,
        )
    }
}

/**
 * Remembers the setup mode that the back stacks were last reconciled for. Deliberately not
 * observable state: it is written during composition, which must not schedule recompositions.
 */
private class AppliedSetupMode(var setupComplete: Boolean)

@Composable
private fun MainNavigation(
    navigationState: NavigationState,
    navigator: Navigator,
    entryDecorators: List<NavEntryDecorator<NavKey>>,
    jrwiShown: Boolean,
    barGesturesSwapped: Boolean,
    tabsOpenOnPhone: Boolean,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    val topLevelRoute = navigationState.topLevelRoute
    // JRWI mode while one of its tabs is open, TubeArchivist's otherwise, which the app starts in.
    // Offline mode keeps both as they are, with what's on the phone in them
    val jrwiMode = jrwiShown && topLevelRoute in JRWI_TABS.routes
    // Out of JRWI mode once the archiver is gone, as when it's removed in Settings
    LaunchedEffect(jrwiShown) {
        if (!jrwiShown && navigationState.topLevelRoute in JRWI_TABS.routes) {
            navigator.navigate(TaHomeRoute)
        }
    }

    val shownRoute = navigationState.currentBackStack().last()
    val atTabRoot = shownRoute == topLevelRoute
    SystemBarIcons(overDark = shownRoute.isJrwiPage)
    // The main page a swipe is heading to, which the bottom bar shows before it's reached
    val swipeTarget = remember { mutableStateOf<NavKey?>(null) }
    val mainPagerTurns = remember { MainPagerTurns() }
    val tabSides = remember { TabSides() }

    val audioViewModel: AudioViewModel = hiltViewModel()
    val audioPlayer = audioViewModel.player
    // The audio's notification opens the player
    val openPlayer by audioPlayer.openRequested.collectAsStateWithLifecycle()
    LaunchedEffect(openPlayer) {
        if (openPlayer) {
            audioPlayer.openHandled()
            if (shownRoute != AudioPlayerRoute) {
                navigator.navigate(AudioPlayerRoute)
            }
        }
    }
    val miniPlayerShown = shownRoute != AudioPlayerRoute

    // A page asked for from outside, such as the player's playlist, opens once the app shows
    val pendingRoute by PendingNavigation.route.collectAsStateWithLifecycle()
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) PendingNavigation.take()?.let { navigator.navigate(it) }
    }

    val entryProvider = entryProvider {
        mainEntries(
            navigator = navigator,
            permissionViewModel = permissionViewModel,
            permissionApplicable = permissionApplicable,
        )
    }

    // Flips between the modes, to the match there of the open tab (or [tapped], from the bar): Home
    // to Home, Channels to Shows, Downloads to Downloads. Home and Downloads stay on their server
    // side when they're on it, unless tabs always open on the phone's.
    val switchMode: (NavKey?) -> Unit = { tapped ->
        val from = if (jrwiMode) JRWI_TABS.routes else TA_TABS.routes
        val to = if (jrwiMode) TA_TABS.routes else JRWI_TABS.routes
        val route = to[from.indexOf(tapped ?: topLevelRoute).coerceAtLeast(0)]
        mainPagerTurns.startOnServer = route.takeIf {
            !tabsOpenOnPhone && mainPagerTurns.serverSideShown?.invoke() == true
        }
        navigator.navigate(route)
    }

    MainBar(
        tabs = if (jrwiMode) JRWI_TABS else TA_TABS,
        shown = atTabRoot,
        jrwiMode = jrwiMode,
        jrwiShown = jrwiShown,
        selected = swipeTarget.value ?: topLevelRoute,
        gesturesSwapped = barGesturesSwapped,
        openOnPhone = tabsOpenOnPhone,
        // A tap on the open tab, once it's at rest
        atRest = { route -> route == topLevelRoute && atTabRoot && swipeTarget.value == null },
        onOpen = { route ->
            // Straight away, over a swipe still going
            mainPagerTurns.turnTo?.invoke(route)
            navigator.navigate(route)
        },
        onOtherSide = { route -> tabSides.show(route, server = null) },
        onPhoneSide = { route -> tabSides.show(route, server = false) },
        onSwitchMode = switchMode,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // The mini player takes the bottom, so the pages leave no room for the phone's bar
            val audioShown by
                remember(audioPlayer) { audioPlayer.state.map { it.active }.distinctUntilChanged() }
                    .collectAsStateWithLifecycle(initialValue = audioPlayer.state.value.active)
            val pagesModifier =
                if (miniPlayerShown && audioShown) {
                    Modifier.consumeWindowInsets(
                        WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                    )
                } else {
                    Modifier
                }
            Box(modifier = Modifier.weight(1f).fillMaxWidth().then(pagesModifier)) {
                // The mode's tabs sit side by side in one pager under the other pages, and
                // their own entries in the navigation are empty so the pager shows through. A
                // new pager for each mode, on the tab it's switched to: one mode's fades out
                // and the other's in, rising a little into place, JRWI from below, as it's the
                // switch's far end, and TubeArchivist from above.
                AnimatedContent(
                    targetState = jrwiMode,
                    transitionSpec = { modeSwitchTransition(toJrwi = targetState) },
                    label = "mode switch",
                    modifier = Modifier.fillMaxSize(),
                ) { jrwi ->
                    val pages = if (jrwi) JRWI_TABS.routes else TA_TABS.routes
                    MainPager(
                        navigationState = navigationState,
                        navigator = navigator,
                        mainPages = pages,
                        active = atTabRoot && topLevelRoute in pages,
                        swipeTarget = swipeTarget,
                        turns = mainPagerTurns,
                        tabSides = tabSides,
                        openOnPhone = tabsOpenOnPhone,
                        jrwiShown = jrwiShown,
                    )
                }
                NavDisplay(
                    entries = navigationState.toDecoratedEntries(entryDecorators, entryProvider),
                    onBack = { navigator.goBack() },
                    transitionSpec = { GLOBAL_TRANSITION_SPEC },
                    popTransitionSpec = { GLOBAL_TRANSITION_SPEC },
                    predictivePopTransitionSpec = { _ -> GLOBAL_TRANSITION_SPEC },
                )
                // Asks whether to delete what has played, over every page and the audio player
                PlayedDownloadPopup(
                    playedDownloads = audioViewModel.playedDownloads,
                    onOpen = { PendingNavigation.request(it) },
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .windowInsetsPadding(
                                WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            // Once, when the coordinator holds another device's settings (phase 5)
            AccountChoiceDialog()
            AudioMiniPlayer(
                visible = miniPlayerShown,
                onOpen = { navigator.navigate(AudioPlayerRoute) },
                viewModel = audioViewModel,
            )
        }
    }
}

/**
 * The switch between the modes: the old mode's pages fade out while drifting the other way, and the
 * new mode's fade in as they rise (into JRWI) or drop (back to TubeArchivist) a little into place.
 */
private fun modeSwitchTransition(toJrwi: Boolean): ContentTransform {
    val way = if (toJrwi) 1 else -1
    val enter =
        fadeIn(tween(MODE_SWITCH_MILLIS, delayMillis = MODE_SWITCH_MILLIS / 4)) +
            slideInVertically(tween(MODE_SWITCH_MILLIS, easing = FastOutSlowInEasing)) { height ->
                way * height / MODE_SWITCH_DRIFT
            }
    val exit =
        fadeOut(tween(MODE_SWITCH_MILLIS / 2)) +
            slideOutVertically(tween(MODE_SWITCH_MILLIS, easing = FastOutSlowInEasing)) { height ->
                -way * height / MODE_SWITCH_DRIFT
            }
    return enter togetherWith exit
}

// How long switching modes takes, and how far the pages drift: a part of the screen's height
private const val MODE_SWITCH_MILLIS = 350
private const val MODE_SWITCH_DRIFT = 12

/** Marks the entries of the main pages, which stay see-through as the main pager shows them. */
private const val MAIN_PAGE_KEY = "mainPage"
internal val MAIN_PAGE_ENTRY = mapOf<String, Any>(MAIN_PAGE_KEY to true)

/**
 * Gives each page over the main pager a background of its own, so the main pages under it never
 * show through, also while a page is loading or has nothing to show.
 */
private val OpaquePageDecorator =
    NavEntryDecorator<NavKey> { entry ->
        Box(
            modifier =
                if (entry.metadata[MAIN_PAGE_KEY] != true) {
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                } else {
                    Modifier.fillMaxSize()
                }
        ) {
            entry.Content()
        }
    }

@Composable
private fun SetupNavigation(
    backStack: NavBackStack<NavKey>,
    entryDecorators: List<NavEntryDecorator<NavKey>>,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    val goBack: () -> Unit = { backStack.removeLastOrNull() }
    val entryProvider = entryProvider {
        setupEntries(
            navigate = backStack::add,
            goBack = goBack,
            navigateOrReuse = backStack::navigateOrReuse,
            showBack = backStack.size > 1,
            onSetupComplete = {},
            permissionViewModel = permissionViewModel,
            permissionApplicable = permissionApplicable,
        )
    }

    NavDisplay(
        backStack = backStack,
        onBack = goBack,
        entryDecorators = entryDecorators,
        entryProvider = entryProvider,
        transitionSpec = { GLOBAL_TRANSITION_SPEC },
        popTransitionSpec = { GLOBAL_TRANSITION_SPEC },
        predictivePopTransitionSpec = { _ -> GLOBAL_TRANSITION_SPEC },
    )
}
