package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiServerViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowsState
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiStatsViewModel
import dev.jdtech.jellyfin.jrwi.JrwiContinue
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.JrwiUpNext
import dev.jdtech.jellyfin.presentation.components.MediaHero
import dev.jdtech.jellyfin.presentation.components.NoConnectionLine
import dev.jdtech.jellyfin.presentation.components.NoConnectionPage
import dev.jdtech.jellyfin.presentation.components.NoConnectionServer
import dev.jdtech.jellyfin.presentation.components.PictureProgress
import dev.jdtech.jellyfin.presentation.components.Sides
import dev.jdtech.jellyfin.presentation.components.ToTopButton
import dev.jdtech.jellyfin.presentation.components.heroBleed
import dev.jdtech.jellyfin.presentation.components.heroTimeLeft
import dev.jdtech.jellyfin.presentation.film.components.HomeTitleHeader
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalVideoMenu
import dev.jdtech.jellyfin.presentation.tube.PlayQueueCard
import dev.jdtech.jellyfin.presentation.tube.TaSectionTitle
import dev.jdtech.jellyfin.presentation.tube.TaServerCard
import dev.jdtech.jellyfin.presentation.tube.TaSidePager
import dev.jdtech.jellyfin.presentation.tube.TaSideSwitch
import dev.jdtech.jellyfin.presentation.tube.VideoMenuAction
import dev.jdtech.jellyfin.presentation.tube.jrwiClickable
import dev.jdtech.jellyfin.presentation.tube.rememberSeparateRowScroll
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.openUrl
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlinx.coroutines.delay

/**
 * JRWI mode's Home: what was started and not finished, then the archive's feed, as the web app's
 * Home has it. Its server side, to the left as with TubeArchivist's Home, is the archive's numbers
 * in purple, with a button in the bar to the archiver's admin page. A swipe, a tap on the switch,
 * or a double tap on the tab turns it. In offline mode it has what's on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiHomeScreen(
    onItemClick: (Long) -> Unit,
    /** Opens a post's page and plays it: the post ID, and whether it's the audio. */
    onPlayItem: (Pair<Long, Boolean>) -> Unit,
    onShowClick: (String) -> Unit,
    onSettings: () -> Unit,
    /** The archive's numbers and Home, in that order, which the main pager turns. */
    sides: Sides,
    viewModel: JrwiShowsViewModel = hiltViewModel(),
    // The server side's, loaded ahead from here (the same ones the server side uses)
    serverViewModel: JrwiServerViewModel = hiltViewModel(),
    statsViewModel: JrwiStatsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReadShowColors(state.shows)
    val context = LocalContext.current
    // A post's pictures full screen, after one is tapped in the feed
    var pictures by remember { mutableStateOf<JrwiPictures?>(null) }
    pictures?.let { shown ->
        JrwiPictureViewer(
            pictures = shown,
            onClose = { pictures = null },
            fileUrl = viewModel::fileUrl,
            pdfSource = viewModel::pdfSource,
        )
    }
    val trouble by viewModel.trouble.collectAsStateWithLifecycle()
    // Again once the phone is back on a network, or on another one
    val network by viewModel.network.collectAsStateWithLifecycle()
    LifecycleResumeEffect(network) {
        viewModel.load()
        onPauseOrDispose {}
    }
    val offline = state.offline
    // The server side's numbers and status a moment after Home, and again every so often while
    // it's open, so turning to it shows them straight away rather than loading them then
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(offline) {
        if (offline) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(SERVER_PRELOAD_DELAY_MS)
            while (true) {
                statsViewModel.preload(staleAfterMs = SERVER_PRELOAD_EVERY_MS)
                try {
                    serverViewModel.refresh()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
                delay(SERVER_PRELOAD_EVERY_MS)
            }
        }
    }
    val onServer = sides.onServer
    val adminUrl = jrwiUrl(JRWI_ADMIN_PATH)
    // The archiver, from the header's pill, as TubeArchivist's servers from its Home
    var serverSheet by rememberSaveable { mutableStateOf(false) }
    // One page with the glow behind its bar, as the other JRWI pages, so the bar is one colour
    JrwiTheme {
        if (serverSheet) {
            val baseUrl = LocalJrwiBaseUrl.current
            JrwiServerSheet(
                address = baseUrl,
                version = state.version,
                error = state.error,
                offline = offline,
                onSettings = {
                    serverSheet = false
                    onSettings()
                },
                onOpenWebApp = baseUrl?.let { url -> { openUrl(context, url) } },
                onDismiss = { serverSheet = false },
            )
        }
        JrwiScaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                // As TubeArchivist Home's header, in the side's colours: the archiver's yellow, or
                // the purple of its server side, blending between them along with a swipe
                val header =
                    @Composable {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                            // The archiver's name as the title, and the search field holding the
                            // side switch
                            HomeTitleHeader(
                                serverName = stringResource(CoreR.string.jrwi_tab),
                                // The page says what's the matter itself
                                isLoading =
                                    trouble == null &&
                                        state.loading &&
                                        state.shows.isEmpty() &&
                                        state.error == null,
                                isError = trouble == null && state.error != null,
                                onServerClick = { serverSheet = true },
                                onErrorClick = { serverSheet = true },
                                onRetryClick = { viewModel.load(force = true) },
                                barKey = onServer,
                                // On the archive's numbers, the archiver's admin page, as from
                                // JRWI's Downloads
                                endActions = {
                                    AnimatedVisibility(
                                        visible = onServer,
                                        enter = fadeIn(),
                                        exit = fadeOut(),
                                    ) {
                                        JrwiHeaderLinkButton(adminUrl)
                                    }
                                },
                                actions = {
                                    TaSideSwitch(
                                        sides = sides,
                                        localIcon = CoreR.drawable.ic_home,
                                        localLabel = stringResource(CoreR.string.ta_side_home),
                                        showLabel = false,
                                    )
                                },
                                modifier =
                                    Modifier.windowInsetsPadding(TopBarInsets)
                                        .padding(
                                            horizontal = MaterialTheme.spacings.medium,
                                            vertical = MaterialTheme.spacings.small,
                                        ),
                            )
                        }
                    }
                Column {
                    JrwiSideTheme(sides = sides, content = header)
                    NoConnectionLine(trouble)
                }
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            TaSidePager(
                sides = sides,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    val inTheWay = trouble?.takeIf { !it.loaded }
                    if (inTheWay != null) {
                        NoConnectionPage(
                            trouble = inTheWay,
                            server = NoConnectionServer.JRWI,
                            retrying = state.loading,
                            onRetry = { viewModel.load(force = true) },
                        )
                        return@TaSidePager
                    }
                    PullToRefreshBox(
                        isRefreshing = state.loading,
                        onRefresh = { viewModel.load(force = true) },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        JrwiHomeList(
                            state = state,
                            onItemClick = onItemClick,
                            onPlayItem = onPlayItem,
                            listState = viewModel.homeListState,
                            onPicture = { pictures = it },
                            onOpen = { openUrl(context, it) },
                            onLoadDetails = viewModel::loadFeedDetails,
                            onLoadMore = viewModel::loadMoreFeed,
                            onHideUpNext = viewModel::hideUpNext,
                        )
                        // Purple like the bars around the page
                        ToTopButton(
                            viewModel.homeListState,
                            color = JrwiPurple.Input,
                            arrow = JrwiPurple.Accent,
                        )
                    }
                },
                server = {
                    // Only while it's shown, so the archiver is asked only then
                    JrwiSheetTheme {
                        Box(
                            modifier =
                                Modifier.fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background)
                        ) {
                            JrwiServerContent(
                                onShowClick = onShowClick,
                                onItemClick = onItemClick,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                },
            )
        }
    }
}

// JRWI Home loads its server side this long after it shows, and again this often while open
private const val SERVER_PRELOAD_DELAY_MS = 2_000L
private const val SERVER_PRELOAD_EVERY_MS = 10 * 60_000L

/** The archiver JRWI mode is connected to, from its Home's pill: its address and version. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiServerSheet(
    address: String?,
    version: String?,
    error: String?,
    offline: Boolean,
    onSettings: () -> Unit,
    onOpenWebApp: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier.padding(
                    start = MaterialTheme.spacings.medium,
                    end = MaterialTheme.spacings.medium,
                    bottom = MaterialTheme.spacings.default,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            TaServerCard(
                logo = {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_dice),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                },
                kind = stringResource(CoreR.string.jrwi_archiver),
                name = address,
                lines = listOfNotNull(version?.let { "jrwi-archiver $it" }),
                status =
                    when {
                        offline -> stringResource(CoreR.string.offline_mode)
                        error != null -> error
                        else ->
                            stringResource(
                                if (version != null) CoreR.string.ta_connected
                                else CoreR.string.ta_checking
                            )
                    },
                isError = !offline && error != null,
                buttonText = stringResource(CoreR.string.title_settings),
                onButtonClick = onSettings,
            )
            onOpenWebApp?.let { open ->
                TextButton(onClick = open) { Text(stringResource(CoreR.string.jrwi_open_web_app)) }
            }
        }
    }
}

/**
 * Continue watching, then the archive's feed: every post on its own, newest first, loaded a page at
 * a time as it's scrolled, as the web app's Home. Offline, what's on the phone.
 */
@Composable
private fun JrwiHomeList(
    state: JrwiShowsState,
    onItemClick: (Long) -> Unit,
    onPlayItem: (Pair<Long, Boolean>) -> Unit,
    listState: LazyListState,
    onPicture: (JrwiPictures) -> Unit,
    onOpen: (String?) -> Unit,
    onLoadDetails: (Long) -> Unit,
    onLoadMore: () -> Unit,
    onHideUpNext: (show: String) -> Unit,
) {
    val showNames = remember(state.shows) { state.shows.associate { it.id to it.name } }
    val menu = LocalVideoMenu.current
    val queue = menu?.queue?.collectAsStateWithLifecycle()?.value
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(MaterialTheme.spacings.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = Modifier.fillMaxSize(),
    ) {
        // The hero: the first of Continue watching, else of Up next, else the newest post with
        // something to play
        val heroContinue = state.continueWatching.firstOrNull()
        val heroUpNext = if (heroContinue == null) state.upNext.firstOrNull() else null
        val heroItem =
            heroContinue?.item
                ?: heroUpNext?.item
                ?: state.latest.firstOrNull { it.video != null || it.audio != null }
        // There before it has anything: when the feed is in first, the list would stay at that,
        // with
        // the hero scrolled away over it
        item(key = "hero") {
            if (heroItem != null) {
                val postId = heroContinue?.progress?.postId ?: heroUpNext?.postId ?: heroItem.id
                JrwiHomeHero(
                    item = heroItem,
                    postId = postId,
                    progress = heroContinue?.progress,
                    kicker =
                        stringResource(
                            when {
                                heroContinue != null -> CoreR.string.jrwi_continue_watching
                                heroUpNext != null -> CoreR.string.jrwi_up_next
                                else -> CoreR.string.hero_newest
                            }
                        ),
                    showName = showNames[heroItem.show],
                    onPlay = { audio -> onPlayItem(postId to audio) },
                    onOpen = { onItemClick(postId) },
                    modifier =
                        Modifier.heroBleed(
                            horizontal = MaterialTheme.spacings.medium,
                            top = MaterialTheme.spacings.medium,
                        ),
                )
            }
        }
        // What waits in the play queue, as TubeArchivist's Home has it
        if (menu != null && queue != null && !queue.isEmpty) {
            item(key = "play_queue") {
                PlayQueueCard(
                    queue = queue,
                    onClick = menu.openQueue,
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (state.offline && state.feed.isEmpty()) {
            item(key = "offline") {
                Text(
                    text = stringResource(CoreR.string.no_downloads),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.error?.let { error ->
            item { Text(text = error, color = MaterialTheme.colorScheme.error) }
        }
        val continueRest = state.continueWatching.drop(1)
        val upNextRest = if (heroUpNext != null) state.upNext.drop(1) else state.upNext
        if (continueRest.isNotEmpty()) {
            item(key = "continue") {
                JrwiHomeRow(title = stringResource(CoreR.string.jrwi_continue_watching)) {
                    items(continueRest, key = { "continue:" + it.item.id }) { entry ->
                        JrwiContinueCard(
                            entry = entry,
                            showName = showNames[entry.item.show],
                            // On the version it was played in
                            onClick = { onItemClick(entry.progress.postId ?: entry.item.id) },
                            modifier = Modifier.width(240.dp),
                        )
                    }
                }
            }
        }
        // Per show, what follows the last episode finished, as the archiver works it out
        if (upNextRest.isNotEmpty()) {
            item(key = "up_next") {
                JrwiHomeRow(title = stringResource(CoreR.string.jrwi_up_next)) {
                    items(upNextRest, key = { "up_next:" + it.show }) { entry ->
                        JrwiUpNextCard(
                            entry = entry,
                            showName = showNames[entry.show],
                            // On the version played last in the show
                            onClick = { onItemClick(entry.postId ?: entry.item.id) },
                            onHide = { onHideUpNext(entry.show) },
                            modifier = Modifier.width(240.dp).animateItem(),
                        )
                    }
                }
            }
        }
        if (state.feed.isNotEmpty()) {
            item(key = "feed_title") { TaSectionTitle(stringResource(CoreR.string.jrwi_latest)) }
        }
        // Cards of one kind, so scrolling reuses them rather than building each anew
        itemsIndexed(
            state.feed,
            key = { _, entry -> "feed:" + entry.post.id },
            contentType = { _, _ -> "feed_post" },
        ) { index, entry ->
            val post = entry.post
            LaunchedEffect(post.id) { onLoadDetails(post.id) }
            // The next page, a few posts before the end
            if (index >= state.feed.size - FEED_PREFETCH) {
                LaunchedEffect(state.feed.size) { onLoadMore() }
            }
            JrwiFeedCard(
                entry = entry,
                showName = showNames[post.show],
                onClick = { onItemClick(post.id) },
                onPicture = onPicture,
                onOpen = onOpen,
            )
        }
        if (state.feedLoading) {
            item(key = "feed_loading") {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}

/**
 * JRWI Home's hero: [item] on [postId]'s version (the one played last), with how far it got when
 * it's from Continue watching. Resume plays that version: the video through its page, the audio in
 * the audio player.
 */
@Composable
private fun JrwiHomeHero(
    item: JrwiItem,
    postId: Long,
    progress: JrwiProgress?,
    kicker: String,
    showName: String?,
    onPlay: (audio: Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val audio = item.video == null || (item.audio != null && postId == item.audio?.postId)
    val length =
        progress?.duration
            ?: (if (audio) item.audio?.duration else item.video?.duration)
            ?: item.duration
    val position = progress?.position?.takeIf { it > 0 }
    val started = position != null && length != null && length > position
    MediaHero(
        picture = { pictureModifier ->
            JrwiItemPicture(
                item = item,
                contentScale = ContentScale.Crop,
                modifier = pictureModifier,
            )
        },
        kicker = kicker,
        title = item.title,
        subtitle = listOfNotNull(showName, itemDetails(item)).joinToString(" · "),
        progress = if (started) (position / length).toFloat() else null,
        timeLeft = if (started) heroTimeLeft(length - position) else null,
        started = started,
        fadeColor = MaterialTheme.colorScheme.background,
        onPlay = { onPlay(audio) },
        onOpen = onOpen,
        accent = JrwiColors.Accent,
        onAccent = JrwiColors.AccentInk,
        // The site's square corners, as the JRWI pages' other buttons
        buttonShape = JrwiShape,
        modifier = modifier,
    )
}

/** A titled row of cards, which scrolls apart from the main pages, as Continue watching does. */
@Composable
private fun JrwiHomeRow(title: String, content: LazyListScope.() -> Unit) {
    Column {
        TaSectionTitle(title)
        val rowState = rememberLazyListState()
        LazyRow(
            state = rowState,
            userScrollEnabled = false,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = rememberSeparateRowScroll(rowState),
            content = content,
        )
    }
}

/**
 * A show's card in Up next: what comes next in it, with the version it opens on (the one played
 * last in the show) or a lock when it's above the user's tier, and under its title whether it's the
 * show's Just Rolled With It or its next episode. Its menu, on a long press, also offers to hide
 * the show until one of its episodes is played again.
 */
@Composable
private fun JrwiUpNextCard(
    entry: JrwiUpNext,
    showName: String?,
    onClick: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier,
) {
    val item = entry.item
    val hide =
        VideoMenuAction(
            CoreR.drawable.ic_eye_off,
            stringResource(CoreR.string.jrwi_up_next_hide),
            onClick = onHide,
        )
    Column(
        modifier =
            modifier
                .clip(JrwiShape)
                .jrwiClickable(item, showName, extra = listOf(hide), onClick = onClick)
    ) {
        JrwiThumbnail(item = item, modifier = Modifier.fillMaxWidth()) {
            val icon =
                when {
                    item.locked -> CoreR.drawable.ic_lock
                    entry.version == "audio" -> CoreR.drawable.ic_headphones
                    entry.version == "video" -> CoreR.drawable.ic_film
                    else -> null
                }
            if (icon != null) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription =
                        stringResource(
                            when {
                                item.locked -> CoreR.string.jrwi_locked
                                entry.version == "audio" -> CoreR.string.jrwi_audio
                                else -> CoreR.string.jrwi_video
                            }
                        ),
                    tint = JrwiColors.AccentInk,
                    modifier =
                        Modifier.align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(JrwiShape)
                            .background(JrwiColors.Accent)
                            .padding(4.dp)
                            .size(14.dp),
                )
            }
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        Text(
            text =
                listOfNotNull(
                        if (entry.rolled) {
                            stringResource(CoreR.string.jrwi_up_next_rolled)
                        } else showName,
                        itemDetails(item),
                    )
                    .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * An episode in Continue watching: its picture with how far it got and the version it was played
 * in, as the web app shows it, then its title and the minutes left.
 */
@Composable
private fun JrwiContinueCard(
    entry: JrwiContinue,
    showName: String?,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val item = entry.item
    val progress = entry.progress
    val audio = progress.postId != null && progress.postId == item.audio?.postId
    val length =
        progress.duration
            ?: (if (audio) item.audio?.duration else item.video?.duration)
            ?: item.duration
    Column(modifier = modifier.clip(JrwiShape).jrwiClickable(item, showName, onClick = onClick)) {
        JrwiThumbnail(item = item, marks = false, modifier = Modifier.fillMaxWidth()) {
            Icon(
                painter =
                    painterResource(
                        if (audio) CoreR.drawable.ic_headphones else CoreR.drawable.ic_film
                    ),
                contentDescription =
                    stringResource(if (audio) CoreR.string.jrwi_audio else CoreR.string.jrwi_video),
                tint = JrwiColors.AccentInk,
                modifier =
                    Modifier.align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(JrwiShape)
                        .background(JrwiColors.Accent)
                        .padding(4.dp)
                        .size(14.dp),
            )
            if (length != null && length > 0) {
                PictureProgress(
                    (progress.position / length).toFloat(),
                    Modifier.align(Alignment.BottomStart),
                )
            }
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        val left =
            length
                ?.takeIf { it > progress.position }
                ?.let { ceil((it - progress.position) / 60).toInt() }
        Text(
            text =
                listOfNotNull(
                        left?.let { stringResource(CoreR.string.runtime_minutes_left, it) },
                        itemDetails(item),
                    )
                    .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
