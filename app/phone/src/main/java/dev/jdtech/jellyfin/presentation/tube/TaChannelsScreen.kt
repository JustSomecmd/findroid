package dev.jdtech.jellyfin.presentation.tube

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelActivity
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelSort
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelsTab
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelsViewModel
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TA_WATCH_LATER
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaChannelsScreen(
    onChannelClick: (channelId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
    viewModel: TaChannelsViewModel = hiltViewModel(),
    /** The tabs' pages, when the main pager needs to turn them, such as to the last one. */
    tabsPagerState: PagerState? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tab by viewModel.tab.collectAsStateWithLifecycle()

    var showSubscribeDialog by rememberSaveable { mutableStateOf(false) }
    // On Playlists: a new playlist of TubeArchivist's own, or one from YouTube
    var showPlaylistChoice by rememberSaveable { mutableStateOf(false) }
    var showNewPlaylistDialog by rememberSaveable { mutableStateOf(false) }

    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    // Swiping moves between the tabs, with each list sliding along with the finger
    val ownPagerState = rememberPagerState(initialPage = tab.ordinal) { TaChannelsTab.entries.size }
    val pagerState = tabsPagerState ?: ownPagerState
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .collect { page -> viewModel.selectTab(TaChannelsTab.entries[page]) }
    }
    val onPlaylists = TaChannelsTab.entries[pagerState.currentPage] == TaChannelsTab.PLAYLISTS

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier =
            Modifier.fillMaxSize()
                .recalculateWindowInsetsUnlessPaged()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                // One grey header, the same as on Home and Downloads, whether scrolled or not
                TopAppBar(
                    title = { Text(text = stringResource(CoreR.string.ta_channels)) },
                    windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
                    scrollBehavior = scrollBehavior,
                    colors = alwaysShownTopAppBarColors(),
                )
                // The bar's grey with a touch of the accent, to set the tabs apart from the bar
                // in a way that follows the chosen accent color
                PrimaryTabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor =
                        lerp(
                            MaterialTheme.colorScheme.surfaceContainer,
                            MaterialTheme.colorScheme.primary,
                            0.1f,
                        ),
                ) {
                    TaChannelsTab.entries.forEach { entry ->
                        Tab(
                            selected = pagerState.currentPage == entry.ordinal,
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(entry.ordinal) }
                            },
                            text = {
                                Text(
                                    stringResource(
                                        when (entry) {
                                            TaChannelsTab.SUBSCRIBED -> CoreR.string.ta_subscribed
                                            TaChannelsTab.ALL -> CoreR.string.ta_all_channels
                                            TaChannelsTab.PLAYLISTS -> CoreR.string.ta_playlists
                                        }
                                    )
                                )
                            },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (onPlaylists) showPlaylistChoice = true else showSubscribeDialog = true
                }
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_plus),
                    contentDescription =
                        stringResource(
                            if (onPlaylists) CoreR.string.ta_subscribe_to_playlist
                            else CoreR.string.ta_subscribe_to_channel
                        ),
                )
            }
        },
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.padding(innerPadding).fillMaxSize(),
            // With the main pager's tabs, its swiper moves them with the main pages
            userScrollEnabled = tabsPagerState == null,
            key = { page -> TaChannelsTab.entries[page].name },
        ) { page ->
            TaChannelsPage(
                tab = TaChannelsTab.entries[page],
                viewModel = viewModel,
                onChannelClick = onChannelClick,
                onPlaylistClick = onPlaylistClick,
            )
        }
    }

    if (showPlaylistChoice) {
        AlertDialog(
            onDismissRequest = { showPlaylistChoice = false },
            title = { Text(stringResource(CoreR.string.ta_add_playlist)) },
            text = {
                Column {
                    TaChoiceRow(
                        icon = CoreR.drawable.ic_list_plus,
                        text = stringResource(CoreR.string.ta_new_playlist),
                        onClick = {
                            showPlaylistChoice = false
                            showNewPlaylistDialog = true
                        },
                    )
                    TaChoiceRow(
                        icon = CoreR.drawable.ic_youtube,
                        text = stringResource(CoreR.string.ta_subscribe_youtube_playlist),
                        onClick = {
                            showPlaylistChoice = false
                            showSubscribeDialog = true
                        },
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPlaylistChoice = false }) {
                    Text(stringResource(CoreR.string.cancel))
                }
            },
        )
    }

    if (showNewPlaylistDialog) {
        TaUrlDialog(
            title = stringResource(CoreR.string.ta_new_playlist),
            hint = stringResource(CoreR.string.ta_playlist_name),
            confirmText = stringResource(CoreR.string.ta_create),
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showNewPlaylistDialog = false
            },
            onDismiss = { showNewPlaylistDialog = false },
        )
    }

    if (showSubscribeDialog) {
        TaUrlDialog(
            title =
                stringResource(
                    if (onPlaylists) CoreR.string.ta_subscribe_youtube_playlist
                    else CoreR.string.ta_subscribe_to_channel
                ),
            hint =
                stringResource(
                    if (onPlaylists) CoreR.string.ta_subscribe_playlist_hint
                    else CoreR.string.ta_subscribe_hint
                ),
            confirmText = stringResource(CoreR.string.ta_subscribe),
            onConfirm = { text ->
                viewModel.subscribe(text, playlists = onPlaylists)
                showSubscribeDialog = false
            },
            onDismiss = { showSubscribeDialog = false },
        )
    }
}

/** One tab's list, with its own scroll position. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaChannelsPage(
    tab: TaChannelsTab,
    viewModel: TaChannelsViewModel,
    onChannelClick: (channelId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
) {
    val subscribed by viewModel.subscribed.collectAsStateWithLifecycle()
    val all by viewModel.all.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val activity by viewModel.activity.collectAsStateWithLifecycle()
    val channels =
        when (tab) {
            TaChannelsTab.SUBSCRIBED -> subscribed
            TaChannelsTab.ALL -> all
            TaChannelsTab.PLAYLISTS -> null
        }
    val now = rememberNowMillis()

    // Also loads the first page when the tab is first shown
    val gridState = rememberLazyGridState()
    LoadMoreEffect(gridState) { viewModel.loadMore(tab) }

    if (channels != null) {
        // Each channel's unwatched count and newest download, as its row comes in
        LaunchedEffect(channels.items) { viewModel.loadActivity(channels.items.map { it.id }) }
        // Ordered by their newest downloads, every channel is loaded, so none is left out
        LaunchedEffect(sort, channels.hasMore, channels.loading, channels.error) {
            if (
                sort == TaChannelSort.NEWEST &&
                    channels.items.isNotEmpty() &&
                    channels.hasMore &&
                    !channels.loading &&
                    channels.error == null
            ) {
                viewModel.loadMore(tab)
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = { viewModel.refresh() },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = TA_PLAYLIST_ROW_MIN_WIDTH),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(MaterialTheme.spacings.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            // Keeps the list at the top while pages load below, instead of following the
            // loading indicator to the bottom
            item(span = { GridItemSpan(maxLineSpan) }, key = "top") { Spacer(Modifier) }
            when (tab) {
                TaChannelsTab.SUBSCRIBED,
                TaChannelsTab.ALL -> {
                    val list = channels ?: return@LazyVerticalGrid
                    val ordered =
                        when (sort) {
                            TaChannelSort.NAME -> list.items.sortedBy { it.name.lowercase() }
                            // Those not looked up yet after the rest, by name
                            TaChannelSort.NEWEST ->
                                list.items.sortedWith(
                                    compareByDescending<TaChannel> {
                                            activity[it.id]?.newestDownloaded ?: Long.MIN_VALUE
                                        }
                                        .thenBy { it.name.lowercase() }
                                )
                        }
                    if (list.items.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "sort") {
                            TaChannelSortBar(
                                count = list.total,
                                sort = sort,
                                onSort = { viewModel.setSort(it) },
                            )
                        }
                    }
                    items(ordered, key = { it.id }) { channel ->
                        TaChannelRow(
                            channel = channel,
                            activity = activity[channel.id],
                            nowMillis = now,
                            onClick = { onChannelClick(channel.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                        TaListFooter(
                            state = list,
                            onRetry = { viewModel.loadMore(tab) },
                            emptyText = stringResource(CoreR.string.ta_no_channels),
                        )
                    }
                }
                TaChannelsTab.PLAYLISTS -> {
                    // Watch Later first, as in YouTube's library
                    val ordered =
                        playlists.items.sortedByDescending {
                            it.isCustom && it.name == TA_WATCH_LATER
                        }
                    items(ordered, key = { it.id }) { playlist ->
                        TaPlaylistRow(
                            playlist = playlist,
                            onClick = { onPlaylistClick(playlist.id) },
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                        TaListFooter(
                            state = playlists,
                            onRetry = { viewModel.loadMore(tab) },
                            emptyText = stringResource(CoreR.string.ta_no_playlists),
                        )
                    }
                }
            }
        }
    }
}

/** How many channels there are, and the button that picks their order. */
@Composable
private fun TaChannelSortBar(count: Int?, sort: TaChannelSort, onSort: (TaChannelSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (count != null) {
            Text(
                text = pluralStringResource(CoreR.plurals.ta_channel_count, count, count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        Box {
            OutlinedButton(
                onClick = { open = true },
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_arrow_down_up),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(sortLabel(sort))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                TaChannelSort.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(sortLabel(option)) },
                        leadingIcon = {
                            if (option == sort) {
                                Icon(
                                    painter = painterResource(CoreR.drawable.ic_check),
                                    contentDescription = null,
                                )
                            }
                        },
                        onClick = {
                            open = false
                            onSort(option)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun sortLabel(sort: TaChannelSort): String =
    stringResource(
        when (sort) {
            TaChannelSort.NEWEST -> CoreR.string.ta_sort_newest
            TaChannelSort.NAME -> CoreR.string.ta_sort_name
        }
    )

/**
 * A channel as a row: its avatar, its name, its subscribers and how long ago its newest video was
 * downloaded, and on the right how many of its videos aren't watched yet.
 */
@Composable
private fun TaChannelRow(
    channel: TaChannel,
    activity: TaChannelActivity?,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val details =
        listOfNotNull(
                channel.subs?.let { stringResource(CoreR.string.ta_subscribers, formatCount(it)) },
                activity?.let { found ->
                    found.newestDownloaded?.let {
                        stringResource(CoreR.string.ta_channel_newest, timeAgo(it, nowMillis))
                    } ?: stringResource(CoreR.string.ta_channel_no_videos)
                },
            )
            .joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        TaAvatar(path = channel.thumbUrl, size = 48.dp)
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (details.isNotEmpty()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val unwatched = activity?.unwatched ?: 0
        if (unwatched > 0) {
            val description = stringResource(CoreR.string.ta_channel_new_videos, unwatched)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier.padding(start = MaterialTheme.spacings.small).clearAndSetSemantics {
                        contentDescription = description
                    },
            ) {
                Text(
                    text = if (unwatched > 99) "99+" else unwatched.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** Asks for one or more YouTube links, separated by spaces or new lines. */
@Composable
fun TaUrlDialog(
    title: String,
    hint: String,
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    extraContent: @Composable () -> Unit = {},
) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(hint) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                extraContent()
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.cancel)) }
        },
    )
}

/** One of the choices in a dialog: an icon and a line of text. */
@Composable
private fun TaChoiceRow(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(onClick = onClick)
                .padding(vertical = MaterialTheme.spacings.medium),
    ) {
        Icon(painter = painterResource(icon), contentDescription = null)
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Playlist rows fill the width on a phone, and go two across on a wider screen. */
private val TA_PLAYLIST_ROW_MIN_WIDTH = 360.dp
