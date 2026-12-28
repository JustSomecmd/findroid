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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelActivity
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelSort
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelsTab
import dev.jdtech.jellyfin.film.presentation.tube.TaChannelsViewModel
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.film.presentation.tube.TaPlaylistSort
import dev.jdtech.jellyfin.presentation.film.components.TabTopBar
import dev.jdtech.jellyfin.presentation.theme.sideTopBarColor
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.tubearchivist.TA_WATCH_LATER
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaChannelsScreen(
    onChannelClick: (channelId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
    onTopicClick: (topicId: String) -> Unit,
    onTubeArchivistSettings: () -> Unit,
    /** The tabs' pages, which the main pager turns. */
    tabs: PagerState,
    viewModel: TaChannelsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val setUp = LocalTaBaseUrl.current != null

    var showSubscribeDialog by rememberSaveable { mutableStateOf(false) }
    // On Playlists: a new playlist of TubeArchivist's own, or one from YouTube
    var showPlaylistChoice by rememberSaveable { mutableStateOf(false) }
    var showNewPlaylistDialog by rememberSaveable { mutableStateOf(false) }
    var showNewTopicDialog by rememberSaveable { mutableStateOf(false) }
    val topics by viewModel.topics.collectAsStateWithLifecycle()

    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    val openTab = TaChannelsTab.entries[tabs.currentPage]
    val onPlaylists = openTab == TaChannelsTab.PLAYLISTS
    val onTopics = openTab == TaChannelsTab.REST && topics != null

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                // One grey header, the same as on Home and Downloads, whether scrolled or not
                Surface(color = sideTopBarColor()) {
                    TabTopBar(
                        title = stringResource(CoreR.string.ta_channels),
                        modifier =
                            Modifier.windowInsetsPadding(TopBarInsets)
                                .padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                    )
                }
                // The three lists as one segmented switch on the page, under the header
                SingleChoiceSegmentedButtonRow(
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(
                                start = MaterialTheme.spacings.medium,
                                end = MaterialTheme.spacings.medium,
                                top = MaterialTheme.spacings.medium,
                            )
                ) {
                    TaChannelsTab.entries.forEach { entry ->
                        SegmentedButton(
                            selected = tabs.currentPage == entry.ordinal,
                            onClick = { scope.launch { tabs.animateScrollToPage(entry.ordinal) } },
                            shape =
                                SegmentedButtonDefaults.itemShape(
                                    index = entry.ordinal,
                                    count = TaChannelsTab.entries.size,
                                ),
                            colors =
                                SegmentedButtonDefaults.colors(
                                    activeContainerColor = MaterialTheme.colorScheme.primary,
                                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            icon = {},
                            label = {
                                Text(
                                    stringResource(
                                        when (entry) {
                                            // With topics it has more than those subscribed to
                                            TaChannelsTab.FOLLOWED ->
                                                if (topics != null) CoreR.string.ta_channels
                                                else CoreR.string.ta_subscribed
                                            TaChannelsTab.REST ->
                                                if (topics != null) CoreR.string.ta_topics
                                                else CoreR.string.ta_all_channels
                                            TaChannelsTab.PLAYLISTS -> CoreR.string.ta_playlists
                                        }
                                    ),
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            // Both ask TubeArchivist for something
            if (setUp && !LocalOfflineMode.current) {
                FloatingActionButton(
                    onClick = {
                        when {
                            onPlaylists -> showPlaylistChoice = true
                            onTopics -> showNewTopicDialog = true
                            else -> showSubscribeDialog = true
                        }
                    }
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_plus),
                        contentDescription =
                            stringResource(
                                when {
                                    onPlaylists -> CoreR.string.ta_subscribe_to_playlist
                                    onTopics -> CoreR.string.ta_topic_new
                                    else -> CoreR.string.ta_subscribe_to_channel
                                }
                            ),
                    )
                }
            }
        },
        contentWindowInsets = TopBarInsets,
    ) { innerPadding ->
        if (!setUp) {
            TaSetUpPrompt(onTubeArchivistSettings, Modifier.padding(innerPadding))
            return@Scaffold
        }
        HorizontalPager(
            state = tabs,
            modifier = Modifier.padding(innerPadding).fillMaxSize(),
            // The main pager's swiper moves them with the main pages
            userScrollEnabled = false,
            key = { page -> TaChannelsTab.entries[page].name },
        ) { page ->
            val tab = TaChannelsTab.entries[page]
            val sorted = topics?.takeIf { tab == TaChannelsTab.REST }
            if (sorted != null) {
                TaTopicsPage(
                    topics = sorted,
                    gridState = viewModel.gridState(tab),
                    onRefresh = { viewModel.refresh(tab) },
                    onTopicClick = onTopicClick,
                )
            } else {
                TaChannelsPage(
                    tab = tab,
                    viewModel = viewModel,
                    onChannelClick = onChannelClick,
                    onPlaylistClick = onPlaylistClick,
                )
            }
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

    if (showNewTopicDialog) {
        TaNameDialog(
            title = stringResource(CoreR.string.ta_topic_new),
            confirm = stringResource(CoreR.string.ta_create),
            onConfirm = { name ->
                viewModel.makeTopic(name)
                showNewTopicDialog = false
            },
            onDismiss = { showNewTopicDialog = false },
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
    val seen by viewModel.seen.collectAsStateWithLifecycle()
    val unseenCounts by viewModel.unseenCounts.collectAsStateWithLifecycle()
    val markedUnseen by viewModel.markedUnseen.collectAsStateWithLifecycle()
    // While Channels shows, the unseen counts are asked again on coming back and every minute, so a
    // new download shows even when the coordinator's event was missed (the app was away)
    val countsScope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        val job = countsScope.launch {
            while (true) {
                viewModel.refreshUnseen()
                delay(UNSEEN_REFRESH_MS)
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    val playlistSort by viewModel.playlistSort.collectAsStateWithLifecycle()
    val customApart by viewModel.customApart.collectAsStateWithLifecycle()
    val metricSizes by viewModel.metricSizes.collectAsStateWithLifecycle()
    val channelSizes by viewModel.channelSizes.collectAsStateWithLifecycle()
    // By size, every channel's size comes from the coordinator in one request when it has them
    // By subscribers and newest download too: the same list has every channel's count, and (since
    // the coordinator's contract v0.14) its newest download
    // With topics it also says which channels are on this tab
    val topics by viewModel.topics.collectAsStateWithLifecycle()
    val byCoordinator = tab == TaChannelsTab.FOLLOWED && topics != null
    LaunchedEffect(sort, byCoordinator) {
        if (sort != TaChannelSort.NAME || byCoordinator) viewModel.loadChannelSizes()
    }
    val subscribers = LocalSubscriberCounts.current
    // Those the coordinator has on this tab, all of them at once, in the order picked
    val listed =
        remember(channelSizes, byCoordinator, sort, subscribers) {
            channelSizes
                ?.takeIf { sizes -> byCoordinator && sizes.any { it.listed != null } }
                ?.filter { it.listed == true }
                ?.map { size ->
                    // One that only its videos name has no page of its own in TubeArchivist's list
                    size to (size.channel ?: TaChannel(size.channelId, size.name.orEmpty()))
                }
                ?.sortedBy { (_, channel) -> channel.name.lowercase() }
                ?.let { sizes ->
                    when (sort) {
                        TaChannelSort.NAME -> sizes
                        TaChannelSort.NEWEST ->
                            sizes.sortedByDescending { (size) ->
                                size.newestDownload ?: Long.MIN_VALUE
                            }
                        TaChannelSort.SIZE -> sizes.sortedByDescending { (size) -> size.mediaSize }
                        TaChannelSort.SUBSCRIBERS ->
                            sizes.sortedByDescending { (_, channel) ->
                                channel.subscribers(subscribers) ?: -1L
                            }
                    }
                }
                ?.map { (_, channel) -> channel }
        }
    val sizedChannels =
        remember(channelSizes, tab, sort, subscribers) {
            channelSizes
                ?.let { list ->
                    when (sort) {
                        TaChannelSort.SIZE -> list
                        // Most first, those without a count last
                        TaChannelSort.SUBSCRIBERS ->
                            list.sortedByDescending { it.channel?.subscribers(subscribers) ?: -1L }
                        // Newest first, from a coordinator that says so; else looked up per row
                        TaChannelSort.NEWEST ->
                            list
                                .takeIf { sizes -> sizes.any { it.newestDownload != null } }
                                ?.sortedByDescending { it.newestDownload ?: Long.MIN_VALUE }
                        else -> null
                    }
                }
                ?.mapNotNull { it.channel }
                ?.filter { tab != TaChannelsTab.FOLLOWED || it.subscribed }
        }
    // Each channel's place among the topics, for its menu
    val sizeOf =
        remember(channelSizes) { channelSizes.orEmpty().associateBy { it.channelId } }
    val channels =
        when (tab) {
            // The coordinator's, else TubeArchivist's page by page
            TaChannelsTab.FOLLOWED ->
                listed?.let { TaListState(items = it, hasMore = false, total = it.size) }
                    ?: subscribed
            TaChannelsTab.REST -> all
            TaChannelsTab.PLAYLISTS -> null
        }
    val now = rememberNowMillis()

    // Also loads the first page when the tab is first shown
    // Kept by the view model, so it's where it was left after a channel's page
    val gridState = viewModel.gridState(tab)
    LoadMoreEffect(gridState) { viewModel.loadMore(tab) }

    if (channels != null) {
        // Each channel's unwatched count and newest download, as its row comes in
        LaunchedEffect(channels.items) { viewModel.loadActivity(channels.items.map { it.id }) }
        // The coordinator's list by size has every channel, whose rows want their details too
        LaunchedEffect(sizedChannels) {
            sizedChannels?.let { list -> viewModel.loadActivity(list.map { it.id }) }
        }
        // Ordered by their newest downloads or size, every channel is loaded, so none is left out,
        // unless the coordinator gave them all by size
        LaunchedEffect(sort, sizedChannels, channels.hasMore, channels.loading, channels.error) {
            if (
                sort != TaChannelSort.NAME &&
                    sizedChannels == null &&
                    channels.items.isNotEmpty() &&
                    channels.hasMore &&
                    !channels.loading &&
                    channels.error == null
            ) {
                viewModel.loadMore(tab)
            }
        }
    }

    if (tab == TaChannelsTab.PLAYLISTS) {
        // Ordered or grouped on the phone, every playlist is loaded, so none is left out
        LaunchedEffect(
            playlistSort,
            customApart,
            playlists.hasMore,
            playlists.loading,
            playlists.error,
        ) {
            if (
                (playlistSort != TaPlaylistSort.SERVER || customApart) &&
                    playlists.items.isNotEmpty() &&
                    playlists.hasMore &&
                    !playlists.loading &&
                    playlists.error == null
            ) {
                viewModel.loadMore(tab)
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = { viewModel.refresh(tab) },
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
                TaChannelsTab.FOLLOWED,
                TaChannelsTab.REST -> {
                    val list = channels ?: return@LazyVerticalGrid
                    val ordered =
                        listed
                            ?: when (sort) {
                                TaChannelSort.NAME -> list.items.sortedBy { it.name.lowercase() }
                                // Those not looked up yet after the rest, by name
                                TaChannelSort.NEWEST ->
                                    list.items.sortedWith(
                                        compareByDescending<TaChannel> {
                                                activity[it.id]?.newestDownloaded ?: Long.MIN_VALUE
                                            }
                                            .thenBy { it.name.lowercase() }
                                    )
                                // Largest first: the coordinator's order, else those not looked up
                                // yet after the rest, by name
                                TaChannelSort.SIZE ->
                                    sizedChannels
                                        ?: list.items.sortedWith(
                                            compareByDescending<TaChannel> {
                                                    activity[it.id]?.mediaSize ?: Long.MIN_VALUE
                                                }
                                                .thenBy { it.name.lowercase() }
                                        )
                                // Most first, those without a count last
                                TaChannelSort.SUBSCRIBERS ->
                                    sizedChannels
                                        ?: list.items.sortedWith(
                                            compareByDescending<TaChannel> {
                                                    it.subscribers(subscribers) ?: -1L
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
                        val unseen =
                            unseenCounts?.let { it[channel.id] ?: 0 }
                                ?: activity[channel.id]?.let { found ->
                                    found.recent.count { it !in seen } +
                                        markedUnseen.count { (id, ch) ->
                                            ch == channel.id && id !in seen
                                        }
                                }
                        TaChannelRow(
                            channel = channel,
                            activity = activity[channel.id],
                            unseenCount = unseen,
                            menu =
                                ChannelMenuRequest.of(channel, sizeOf[channel.id], unseen = unseen),
                            metricSizes = metricSizes,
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
                    val groups = taPlaylistGroups(playlists.items, playlistSort, customApart)
                    if (playlists.items.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "playlist_sort") {
                            TaPlaylistSortBar(
                                count = playlists.total,
                                sort = playlistSort,
                                customApart = customApart,
                                onSort = { viewModel.setPlaylistSort(it) },
                                onCustomApart = { viewModel.setCustomApart(it) },
                            )
                        }
                    }
                    groups.forEach { group ->
                        if (group.title != null) {
                            item(
                                span = { GridItemSpan(maxLineSpan) },
                                key = "playlist_group_" + group.title,
                            ) {
                                TaSectionTitle(text = stringResource(group.title))
                            }
                        }
                        items(group.playlists, key = { it.id }) { playlist ->
                            TaPlaylistRow(
                                playlist = playlist,
                                onClick = { onPlaylistClick(playlist.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        Box {
            TaSortChip(label = sortLabel(sort), onClick = { open = true })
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

/**
 * The small button that opens a list's order: the arrows and the order's name in a 32 dp pill,
 * which takes no more height than it shows.
 */
@Composable
internal fun TaSortChip(label: String, onClick: () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.height(32.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_arrow_down_up),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium)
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
            TaChannelSort.SIZE -> CoreR.string.ta_sort_size
            TaChannelSort.SUBSCRIBERS -> CoreR.string.ta_sort_subscribers
        }
    )

@Composable
private fun playlistSortLabel(sort: TaPlaylistSort): String =
    stringResource(
        when (sort) {
            TaPlaylistSort.SERVER -> CoreR.string.ta_sort_server
            TaPlaylistSort.NAME -> CoreR.string.ta_sort_name
            TaPlaylistSort.SUBSCRIBED -> CoreR.string.ta_sort_subscribed
        }
    )

/** A run of the Playlists tab, under [title] when custom playlists are listed apart. */
private data class TaPlaylistGroup(val title: Int?, val playlists: List<TaPlaylist>)

/**
 * The Playlists tab in [sort]'s order, Watch Later always first as in YouTube's library. With
 * [customApart], custom playlists and YouTube's each get a run of their own, ordered on their own.
 */
private fun taPlaylistGroups(
    playlists: List<TaPlaylist>,
    sort: TaPlaylistSort,
    customApart: Boolean,
): List<TaPlaylistGroup> {
    fun ordered(list: List<TaPlaylist>): List<TaPlaylist> {
        val sorted =
            when (sort) {
                TaPlaylistSort.SERVER -> list
                TaPlaylistSort.NAME -> list.sortedBy { it.name.lowercase() }
                // Stable, so each half keeps TubeArchivist's order
                TaPlaylistSort.SUBSCRIBED -> list.sortedByDescending { it.subscribed }
            }
        return sorted.sortedByDescending { it.isCustom && it.name == TA_WATCH_LATER }
    }
    if (!customApart) return listOf(TaPlaylistGroup(null, ordered(playlists)))
    val (custom, youtube) = playlists.partition { it.isCustom }
    return listOfNotNull(
        custom
            .takeIf { it.isNotEmpty() }
            ?.let { TaPlaylistGroup(CoreR.string.ta_playlists_custom, ordered(it)) },
        youtube
            .takeIf { it.isNotEmpty() }
            ?.let { TaPlaylistGroup(CoreR.string.ta_playlists_youtube, ordered(it)) },
    )
}

/**
 * How many playlists there are, and the button that picks the Playlists tab's order and whether
 * custom ones are listed apart.
 */
@Composable
private fun TaPlaylistSortBar(
    count: Int?,
    sort: TaPlaylistSort,
    customApart: Boolean,
    onSort: (TaPlaylistSort) -> Unit,
    onCustomApart: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        // How many playlists there are, as the channel tabs have
        if (count != null) {
            Text(
                text = pluralStringResource(CoreR.plurals.ta_playlist_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        Box {
            TaSortChip(label = playlistSortLabel(sort), onClick = { open = true })
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                TaPlaylistSort.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(playlistSortLabel(option)) },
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
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(CoreR.string.ta_playlists_custom_apart)) },
                    trailingIcon = { Checkbox(checked = customApart, onCheckedChange = null) },
                    onClick = {
                        open = false
                        onCustomApart(!customApart)
                    },
                )
            }
        }
    }
}

/**
 * A channel as a row: its avatar, its name, its subscribers, and under them how long ago its newest
 * video was downloaded and its size, and on the right how many of its videos aren't watched yet.
 */
@Composable
private fun TaChannelRow(
    channel: TaChannel,
    activity: TaChannelActivity?,
    // From the coordinator, else counted on the phone, or null before its videos are read
    unseenCount: Int?,
    menu: ChannelMenuRequest,
    metricSizes: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subscribers = subscribersText(channel)
    // On a line of its own under the subscribers, so it all fits
    val details =
        listOfNotNull(
                activity?.let { found ->
                    found.newestDownloaded?.let {
                        stringResource(CoreR.string.ta_channel_newest, timeAgo(it, nowMillis))
                    } ?: stringResource(CoreR.string.ta_channel_no_videos)
                },
                // How much its videos take up on the server
                activity?.mediaSize?.takeIf { it > 0 }?.let { formatSize(it, metricSizes) },
            )
            .joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(MaterialTheme.shapes.medium)
                .channelClickable(menu, onClick)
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
            subscribers?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
        // Its videos whose page hasn't been opened
        UnseenBadge(unseenCount ?: 0)
    }
}

/** How many videos of a channel or a topic weren't opened yet, or nothing for none. */
@Composable
internal fun UnseenBadge(count: Int) {
    if (count <= 0) return
    val description = stringResource(CoreR.string.ta_channel_new_videos, count)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier.padding(start = MaterialTheme.spacings.small).clearAndSetSemantics {
                contentDescription = description
            },
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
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
internal val TA_PLAYLIST_ROW_MIN_WIDTH = 360.dp

// How often Channels asks for the unseen counts again while it shows
private const val UNSEEN_REFRESH_MS = 60_000L
