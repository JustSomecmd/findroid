package dev.jdtech.jellyfin.presentation.tube

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaContinueItem
import dev.jdtech.jellyfin.film.presentation.tube.TaHomeViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaServersInfo
import dev.jdtech.jellyfin.film.presentation.tube.TaStatsViewModel
import dev.jdtech.jellyfin.presentation.components.MediaHero
import dev.jdtech.jellyfin.presentation.components.heroBleed
import dev.jdtech.jellyfin.presentation.components.heroTimeLeft
import dev.jdtech.jellyfin.presentation.film.components.HomeTitleHeader
import dev.jdtech.jellyfin.presentation.film.components.ServerSelectionBottomSheet
import dev.jdtech.jellyfin.presentation.theme.ServerSideTheme
import dev.jdtech.jellyfin.presentation.theme.sideTopBarColor
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaHomeScreen(
    onVideoClick: (videoId: String) -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
    /** Opens the list of playlists, from the shortcut under the header. */
    onPlaylistsClick: () -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onManageServers: () -> Unit,
    onTubeArchivistSettings: () -> Unit,
    /** Opens every video gone from YouTube, from the stats' Video types. */
    onRemovedVideosClick: () -> Unit,
    onHistoryClick: () -> Unit = {},
    onPlayQueueClick: () -> Unit = {},
    /**
     * The server's stats and Home, in that order, when the main pager needs to turn them. The stats
     * are to the left, out of the way of a swipe to Channels.
     */
    sides: PagerState = rememberSidePagerState(serverFirst = true),
    viewModel: TaHomeViewModel = hiltViewModel(),
    statsViewModel: TaStatsViewModel = hiltViewModel(),
) {
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    var showServers by rememberSaveable { mutableStateOf(false) }
    var showJellyfinServers by rememberSaveable { mutableStateOf(false) }
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Carrying on with a playlist starts the player straight away
    ObserveAsEvents(viewModel.play) { request ->
        startTaPlayback(
            context = context,
            episodeId = request.episodeId,
            startFromBeginning = false,
            positionSeconds = request.positionSeconds,
            playlistId = request.playlistId,
            videoId = request.videoId,
            shuffle = request.shuffle,
        )
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    ObserveAsEvents(viewModel.openPlaylist) { playlistId -> onPlaylistClick(playlistId) }
    val watchLaterBusy by viewModel.watchLaterBusy.collectAsStateWithLifecycle()
    val watchLaterUnwatched by viewModel.watchLaterUnwatched.collectAsStateWithLifecycle()
    val offerWatchLater by viewModel.offerWatchLater.collectAsStateWithLifecycle()
    val latest by viewModel.latest.collectAsStateWithLifecycle()
    val unwatchedOnly by viewModel.unwatchedOnly.collectAsStateWithLifecycle()
    val playQueue by viewModel.playQueue.collectAsStateWithLifecycle()
    // Latest videos under the days they were downloaded
    val latestDays = remember(latest.items) { taLatestDays(latest.items) }
    // For how long ago each was downloaded
    val now = rememberNowMillis()

    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose {}
    }

    // Kept by the view model, so it's where it was left after a video's page
    val gridState = viewModel.gridState
    LoadMoreEffect(gridState) { viewModel.loadMore() }

    // The stats load a moment after Home, so they're there before a swipe rather than arriving
    // during one, and again once the stats are turned to and have settled, if they're old
    val scope = rememberCoroutineScope()
    val stats by statsViewModel.stats.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        delay(STATS_PRELOAD_DELAY_MS)
        statsViewModel.onShown()
    }
    LaunchedEffect(sides) {
        snapshotFlow { sides.settledPage == 0 }.collect { if (it) statsViewModel.onShown() }
    }

    ServerSideTheme(pagerState = sides, serverFirst = true) {
        Scaffold(
            modifier = Modifier.fillMaxSize().recalculateWindowInsetsUnlessPaged(),
            topBar = {
                // Findroid's own header with TubeArchivist's logo, its background always shown: the
                // bar's own color, or the page's on the server side, as JRWI Home's
                Surface(color = sideTopBarColor()) {
                    // The server's name as the title, and the search field holding the side switch
                    val onServer = sides.serverSideShown(serverFirst = true)
                    HomeTitleHeader(
                        serverName =
                            servers.jellyfinName ?: stringResource(CoreR.string.ta_tubearchivist),
                        isLoading = servers.taVersion == null && servers.taError == null,
                        isError = servers.taError != null,
                        onServerClick = { showServers = true },
                        onErrorClick = { showServers = true },
                        onRetryClick = {
                            viewModel.loadServers()
                            viewModel.refresh()
                        },
                        onSearchClick = onSearchClick,
                        onUserClick = onSettingsClick,
                        barKey = onServer,
                        actions = {
                            TaSideSwitch(
                                onServer = onServer,
                                onToggle = { sides.switchSide(scope) },
                                localIcon = CoreR.drawable.ic_home,
                                localLabel = stringResource(CoreR.string.ta_side_home),
                                showLabel = false,
                                serverFirst = true,
                            )
                        },
                        modifier =
                            Modifier.windowInsetsPadding(
                                    WindowInsets.statusBars.union(WindowInsets.displayCutout)
                                )
                                .padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                    )
                }
            },
            contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        ) { innerPadding ->
            TaSidePager(
                state = sides,
                serverFirst = true,
                keepBothSides = true,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    PullToRefreshBox(
                        isRefreshing = false,
                        onRefresh = { viewModel.refresh() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                            horizontalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.medium),
                            verticalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.small),
                        ) {
                            // Keeps the page at the top when continue watching loads after the rest
                            item(span = { GridItemSpan(maxLineSpan) }, key = "top") {
                                Spacer(Modifier)
                            }
                            // The hero: the first of Continue watching, else the newest video
                            val heroContinue = continueWatching.firstOrNull()
                            val heroVideo =
                                when (heroContinue) {
                                    is TaContinueItem.Video -> heroContinue.video
                                    is TaContinueItem.Playlist -> heroContinue.video
                                    null -> latest.items.firstOrNull()
                                }
                            if (heroVideo != null) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                                    TaHomeHero(
                                        video = heroVideo,
                                        playlist = heroContinue as? TaContinueItem.Playlist,
                                        fromContinue = heroContinue != null,
                                        onPlay = {
                                            when (heroContinue) {
                                                is TaContinueItem.Playlist ->
                                                    viewModel.resumePlaylist(heroContinue)
                                                else -> viewModel.playVideo(heroVideo)
                                            }
                                        },
                                        onOpen = {
                                            when (heroContinue) {
                                                is TaContinueItem.Playlist ->
                                                    onPlaylistClick(heroContinue.playlistId)
                                                else -> onVideoClick(heroVideo.youtubeId)
                                            }
                                        },
                                        modifier =
                                            Modifier.heroBleed(
                                                horizontal = MaterialTheme.spacings.medium,
                                                top =
                                                    MaterialTheme.spacings.medium +
                                                        MaterialTheme.spacings.small,
                                            ),
                                    )
                                }
                            }
                            // Continue watching's row goes on from the one after the hero's
                            val continueRest = continueWatching.drop(1)
                            item(span = { GridItemSpan(maxLineSpan) }, key = "shortcuts") {
                                TaHomeShortcuts(
                                    watchLaterBusy = watchLaterBusy,
                                    watchLaterUnwatched = watchLaterUnwatched,
                                    onWatchLater = { viewModel.openWatchLater() },
                                    onPlaylists = onPlaylistsClick,
                                    onHistory = onHistoryClick.takeIf { viewModel.historyShown },
                                    modifier =
                                        Modifier.padding(bottom = MaterialTheme.spacings.small),
                                )
                            }
                            if (!playQueue.isEmpty) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "play_queue") {
                                    PlayQueueCard(
                                        queue = playQueue,
                                        onClick = onPlayQueueClick,
                                        modifier =
                                            Modifier.animateItem()
                                                .padding(bottom = MaterialTheme.spacings.small),
                                    )
                                }
                            }
                            if (continueRest.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "continue") {
                                    Column {
                                        TaSectionTitle(
                                            text = stringResource(CoreR.string.ta_continue_watching)
                                        )
                                        val rowState = rememberLazyListState()
                                        // Runs to the screen's edges, so cards aren't cut off
                                        // short of them, but starts in line with the rest. It
                                        // scrolls apart from the pages, so swiping it never
                                        // turns them or gets in the way of the bottom bar.
                                        LazyRow(
                                            state = rowState,
                                            userScrollEnabled = false,
                                            modifier =
                                                Modifier.bleedSideways(
                                                        MaterialTheme.spacings.medium
                                                    )
                                                    .then(rememberSeparateRowScroll(rowState)),
                                            contentPadding =
                                                PaddingValues(
                                                    horizontal = MaterialTheme.spacings.medium
                                                ),
                                            horizontalArrangement =
                                                Arrangement.spacedBy(MaterialTheme.spacings.medium),
                                        ) {
                                            items(continueRest, key = { it.key }) { item ->
                                                when (item) {
                                                    is TaContinueItem.Video ->
                                                        TaVideoSmallCard(
                                                            video = item.video,
                                                            width = TA_CONTINUE_CARD_WIDTH,
                                                            onClick = {
                                                                onVideoClick(item.video.youtubeId)
                                                            },
                                                        )
                                                    is TaContinueItem.Playlist ->
                                                        TaPlaylistResumeCard(
                                                            item = item,
                                                            onClick = {
                                                                viewModel.resumePlaylist(item)
                                                            },
                                                            onLongClick = {
                                                                onPlaylistClick(item.playlistId)
                                                            },
                                                        )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "latest_title") {
                                TaSectionTitleRow(
                                    text = stringResource(CoreR.string.ta_latest_videos)
                                ) {
                                    Spacer(Modifier.weight(1f))
                                    FilterChip(
                                        selected = unwatchedOnly,
                                        onClick = { viewModel.setUnwatchedOnly(!unwatchedOnly) },
                                        label = {
                                            Text(stringResource(CoreR.string.ta_unwatched_only))
                                        },
                                        leadingIcon =
                                            if (unwatchedOnly) {
                                                {
                                                    Icon(
                                                        painter =
                                                            painterResource(
                                                                CoreR.drawable.ic_check
                                                            ),
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                    )
                                }
                            }
                            latestDays.forEach { day ->
                                item(
                                    span = { GridItemSpan(maxLineSpan) },
                                    key = "day_${day.key}",
                                ) {
                                    TaDayHeader(day = day, modifier = Modifier.animateItem())
                                }
                                items(day.videos, key = { it.youtubeId }) { video ->
                                    TaVideoRow(
                                        video = video,
                                        nowMillis = now,
                                        onClick = { onVideoClick(video.youtubeId) },
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                TaListFooter(
                                    state = latest,
                                    onRetry = { viewModel.loadMore() },
                                    emptyText = stringResource(CoreR.string.ta_no_videos),
                                )
                            }
                        }
                    }
                },
                server = {
                    TaHomeStatsPage(
                        stats = stats,
                        version = servers.taVersion,
                        onRefresh = { statsViewModel.refresh() },
                        onChannelClick = onChannelClick,
                        onRemovedClick = onRemovedVideosClick,
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )
        }
    }

    if (offerWatchLater) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissWatchLaterOffer() },
            icon = {
                Icon(painter = painterResource(CoreR.drawable.ic_clock), contentDescription = null)
            },
            title = { Text(stringResource(CoreR.string.ta_watch_later_missing_title)) },
            text = { Text(stringResource(CoreR.string.ta_watch_later_missing_text)) },
            confirmButton = {
                TextButton(onClick = { viewModel.createWatchLater() }) {
                    Text(stringResource(CoreR.string.ta_create))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissWatchLaterOffer() }) {
                    Text(stringResource(CoreR.string.cancel))
                }
            },
        )
    }

    if (showServers) {
        TaServersSheet(
            servers = servers,
            onChangeJellyfinServer = {
                showServers = false
                showJellyfinServers = true
            },
            onTubeArchivistSettings = {
                showServers = false
                onTubeArchivistSettings()
            },
            onDismiss = { showServers = false },
        )
    }

    if (showJellyfinServers) {
        ServerSelectionBottomSheet(
            currentServerId = servers.jellyfinServerId.orEmpty(),
            onUpdate = {
                showJellyfinServers = false
                viewModel.loadServers()
            },
            onManage = {
                showJellyfinServers = false
                onManageServers()
            },
            onDismissRequest = { showJellyfinServers = false },
        )
    }
}

@Composable
fun TaSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(vertical = MaterialTheme.spacings.small),
    )
}

/**
 * A section title with something right after it, such as the Watch Later button. Both line up at
 * the top, so space under the button keeps it off what's below without moving the title.
 */
@Composable
private fun TaSectionTitleRow(text: String, trailing: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = Modifier.fillMaxWidth(),
    ) {
        TaSectionTitle(text = text)
        trailing()
    }
}

/**
 * The shortcuts under the header, side by side: Watch Later, with how many of its videos are left
 * to watch in the accent, and the playlists. A spinner takes the clock's place while Watch Later is
 * being looked up or made.
 */
@Composable
private fun TaHomeShortcuts(
    watchLaterBusy: Boolean,
    watchLaterUnwatched: Int?,
    onWatchLater: () -> Unit,
    onPlaylists: () -> Unit,
    onHistory: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val count = watchLaterUnwatched?.takeIf { it > 0 }
    val watchLaterLabel =
        if (count != null) {
            pluralStringResource(CoreR.plurals.ta_watch_later_unwatched, count, count)
        } else {
            stringResource(CoreR.string.ta_watch_later)
        }
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier.fillMaxWidth(),
    ) {
        // A share of the row, up to the widest a shortcut gets
        val shared = Modifier.weight(1f, fill = false).widthIn(max = SHORTCUT_MAX_WIDTH)
        TaShortcut(
            label = stringResource(CoreR.string.ta_watch_later),
            description = watchLaterLabel,
            onClick = onWatchLater,
            icon = {
                if (watchLaterBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_clock),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            badge = count?.let { if (it > 99) "99+" else it.toString() },
            modifier = shared,
        )
        TaShortcut(
            label = stringResource(CoreR.string.ta_playlists),
            description = stringResource(CoreR.string.ta_playlists),
            onClick = onPlaylists,
            icon = {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_list_video),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            },
            // With History beside it, as wide as its name, so Watch Later keeps room for its
            // name and count
            modifier = if (onHistory == null) shared else Modifier,
            stretch = onHistory == null,
        )
        // What was watched each day, with a coordinator: a square with only its icon, so the two
        // beside it keep room for their names
        if (onHistory != null) {
            val history = stringResource(CoreR.string.watch_history)
            Surface(
                onClick = onHistory,
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier =
                    Modifier.size(48.dp).clearAndSetSemantics { contentDescription = history },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_history),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

// As wide as a shortcut gets: held sideways or on a tablet, the rest of the row is left empty.
// Shortcuts that weigh without filling take this or the room they get, whichever is less, as their
// names stretch to fill them.
private val SHORTCUT_MAX_WIDTH = 280.dp

@Composable
private fun TaShortcut(
    label: String,
    description: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    // False for a shortcut only as wide as its name: a name that stretches would make it take the
    // whole row from the ones beside it
    stretch: Boolean = true,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier =
            modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                contentDescription = description
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            icon()
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (stretch) Modifier.weight(1f) else Modifier,
            )
            if (badge != null) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = badge,
                        style =
                            MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * The heading over a day's videos, or an older stretch's, with how many of them aren't watched yet
 * on the right.
 */
@Composable
private fun TaDayHeader(day: TaLatestDay, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(top = MaterialTheme.spacings.small),
    ) {
        Text(
            text = day.label(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f).padding(horizontal = MaterialTheme.spacings.small)
        )
        val unwatched = day.videos.count { it.player?.watched != true }
        if (unwatched > 0) {
            Text(
                text = pluralStringResource(CoreR.plurals.ta_day_unwatched, unwatched, unwatched),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A video as a row: its thumbnail on the left, and beside it its title, its channel and how long
 * ago it was downloaded.
 */
@Composable
private fun TaVideoRow(
    video: TaVideo,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menu = VideoMenuRequest.of(video)
    Row(
        verticalAlignment = Alignment.Top,
        modifier =
            modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).videoClickable(menu, onClick),
    ) {
        TaVideoThumbnail(video = video, modifier = Modifier.width(TA_ROW_THUMBNAIL_WIDTH))
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Column(modifier = Modifier.weight(1f).padding(vertical = 2.dp)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = video.channel?.name.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            video.dateDownloaded?.let {
                Text(
                    text = stringResource(CoreR.string.ta_downloaded_ago, timeAgo(it, nowMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        VideoMenuButton(menu)
    }
}

/** The days, or older stretches, that Latest videos falls into, by when each was downloaded. */
private enum class TaDayKind {
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    LAST_WEEK,
    THIS_MONTH,
    MONTH,
}

/** Latest videos downloaded on one day, or in one older stretch: a month for the oldest. */
private class TaLatestDay(
    val kind: TaDayKind,
    val month: YearMonth?,
    val videos: List<TaVideo>,
) {
    val key: String
        get() = month?.toString() ?: kind.name

    @Composable
    fun label(): String =
        when (kind) {
            TaDayKind.TODAY -> stringResource(CoreR.string.ta_day_today)
            TaDayKind.YESTERDAY -> stringResource(CoreR.string.ta_day_yesterday)
            TaDayKind.THIS_WEEK -> stringResource(CoreR.string.ta_day_this_week)
            TaDayKind.LAST_WEEK -> stringResource(CoreR.string.ta_day_last_week)
            TaDayKind.THIS_MONTH -> stringResource(CoreR.string.ta_day_this_month)
            TaDayKind.MONTH ->
                month
                    ?.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))
                    .orEmpty()
        }
}

/**
 * Puts the videos, newest first, under the day they were downloaded on: today, yesterday, earlier
 * this week, last week, earlier this month, and then each month. Kept in the order they came.
 */
private fun taLatestDays(videos: List<TaVideo>): List<TaLatestDay> {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val groups = LinkedHashMap<String, Triple<TaDayKind, YearMonth?, MutableList<TaVideo>>>()
    for (video in videos) {
        val date =
            video.dateDownloaded?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() }
                ?: today
        val daysAgo = ChronoUnit.DAYS.between(date, today)
        val kind =
            when {
                daysAgo <= 0 -> TaDayKind.TODAY
                daysAgo == 1L -> TaDayKind.YESTERDAY
                daysAgo < 7 -> TaDayKind.THIS_WEEK
                daysAgo < 14 -> TaDayKind.LAST_WEEK
                YearMonth.from(date) == YearMonth.from(today) -> TaDayKind.THIS_MONTH
                else -> TaDayKind.MONTH
            }
        val month = if (kind == TaDayKind.MONTH) YearMonth.from(date) else null
        val key = month?.toString() ?: kind.name
        groups.getOrPut(key) { Triple(kind, month, mutableListOf()) }.third += video
    }
    return groups.values.map { (kind, month, list) -> TaLatestDay(kind, month, list) }
}

/**
 * Reaches past the list's [padding] on both sides, so a row that scrolls sideways runs to the
 * screen's edges.
 */
private fun Modifier.bleedSideways(padding: Dp): Modifier = layout { measurable, constraints ->
    val sides = padding.roundToPx()
    val width = constraints.maxWidth + sides * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-sides, 0) }
}

/** Cards are at least this wide, so a phone shows one per row and a tablet several. */
val TA_CARD_MIN_WIDTH = 300.dp

/** The Jellyfin and TubeArchivist servers the app is connected to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaServersSheet(
    servers: TaServersInfo,
    onChangeJellyfinServer: () -> Unit,
    onTubeArchivistSettings: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            TaServerCard(
                logo = {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_jellyfin_logo),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(36.dp),
                    )
                },
                kind = stringResource(CoreR.string.ta_jellyfin),
                name = servers.jellyfinName,
                lines =
                    listOfNotNull(
                        servers.jellyfinAddress,
                        servers.jellyfinUser?.let {
                            stringResource(CoreR.string.ta_signed_in_as, it)
                        },
                    ),
                status = null,
                buttonText = stringResource(CoreR.string.ta_change_server),
                onButtonClick = onChangeJellyfinServer,
            )
            TaServerCard(
                logo = { TaLogo(modifier = Modifier.size(36.dp)) },
                kind = stringResource(CoreR.string.ta_tubearchivist),
                name = servers.taAddress,
                lines = listOfNotNull(servers.taVersion?.let { "TubeArchivist $it" }),
                status =
                    servers.taError
                        ?: stringResource(
                            if (servers.taVersion != null) CoreR.string.ta_connected
                            else CoreR.string.ta_checking
                        ),
                isError = servers.taError != null,
                buttonText = stringResource(CoreR.string.title_settings),
                onButtonClick = onTubeArchivistSettings,
            )
        }
    }
}

@Composable
internal fun TaServerCard(
    logo: @Composable () -> Unit,
    kind: String,
    name: String?,
    lines: List<String>,
    status: String?,
    buttonText: String,
    onButtonClick: () -> Unit,
    isError: Boolean = false,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(MaterialTheme.spacings.medium),
        ) {
            logo()
            Spacer(Modifier.width(MaterialTheme.spacings.medium))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = kind,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = name ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                lines.forEach {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                status?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            if (isError) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                    )
                }
            }
            TextButton(onClick = onButtonClick) { Text(buttonText) }
        }
    }
}

/**
 * A playlist being watched through, on Continue watching: the video it's at, with the playlist's
 * name and how far into it that is. Tapping it carries on playing the playlist from there, and
 * holding it opens the playlist's page.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaPlaylistResumeCard(
    item: TaContinueItem.Playlist,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier =
            Modifier.width(TA_CONTINUE_CARD_WIDTH)
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                )
    ) {
        Box {
            TaVideoThumbnail(video = item.video, modifier = Modifier.fillMaxWidth())
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.align(Alignment.TopStart)
                        .padding(MaterialTheme.spacings.small)
                        .clip(MaterialTheme.shapes.small)
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_list_video),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text =
                        stringResource(CoreR.string.ta_playlist_position, item.number, item.count),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
        // As tall as the video cards beside it: the playlist and the video where their title's two
        // lines are, and the channel under them, as on a video card
        Column(modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 10.dp)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.video.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.channelName.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Home's hero for a TubeArchivist video: the first of Continue watching ("3 of 8 in <playlist>" for
 * a playlist), or the newest video when there's nothing to carry on with.
 */
@Composable
private fun TaHomeHero(
    video: TaVideo,
    playlist: TaContinueItem.Playlist?,
    fromContinue: Boolean,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = video.player
    val position = player?.position?.takeIf { it > 0 }
    val duration = player?.duration?.takeIf { it > 0 }
    val started = fromContinue && position != null && player?.watched != true
    MediaHero(
        picture = { pictureModifier -> TaImage(path = video.thumbUrl, modifier = pictureModifier) },
        kicker =
            when {
                playlist != null ->
                    stringResource(
                        CoreR.string.hero_playlist,
                        playlist.number,
                        playlist.count,
                        playlist.name,
                    )
                fromContinue -> stringResource(CoreR.string.ta_continue_watching)
                else -> stringResource(CoreR.string.hero_newest)
            },
        title = video.title,
        subtitle = video.channel?.name ?: playlist?.channelName,
        progress = if (started && duration != null) (position!! / duration).toFloat() else null,
        timeLeft = if (started && duration != null) heroTimeLeft(duration - position!!) else null,
        started = started,
        onPlay = onPlay,
        onOpen = onOpen,
        modifier = modifier,
    )
}

// The Continue watching cards' width, and the thumbnails' in Latest videos' rows
private val TA_CONTINUE_CARD_WIDTH = 180.dp
private val TA_ROW_THUMBNAIL_WIDTH = 140.dp

// How long after Home shows the stats start loading, so Home itself comes first
private const val STATS_PRELOAD_DELAY_MS = 1_500L
