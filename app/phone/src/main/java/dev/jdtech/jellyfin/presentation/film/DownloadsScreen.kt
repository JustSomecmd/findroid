package dev.jdtech.jellyfin.presentation.film

import android.content.res.Resources
import android.net.Uri
import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovies
import dev.jdtech.jellyfin.film.presentation.collection.CollectionAction
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.film.presentation.downloads.ActiveDownload
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsScope
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadEntry
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiTaVideo
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiKeptShow
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.film.components.ActiveDownloadRow
import dev.jdtech.jellyfin.presentation.film.components.CollectionGrid
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.DownloadGroupCard
import dev.jdtech.jellyfin.presentation.film.components.DownloadGroupTile
import dev.jdtech.jellyfin.presentation.film.components.ItemPoster
import dev.jdtech.jellyfin.presentation.film.components.ReorderableDownloadQueue
import dev.jdtech.jellyfin.presentation.film.components.downloadsRowSize
import dev.jdtech.jellyfin.presentation.film.components.foldingItem
import dev.jdtech.jellyfin.presentation.film.components.rememberBannerColor
import dev.jdtech.jellyfin.presentation.jrwi.JrwiDownloadCard
import dev.jdtech.jellyfin.presentation.jrwi.JrwiDownloadTile
import dev.jdtech.jellyfin.presentation.jrwi.JrwiDownloadsSection
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiQueueRow
import dev.jdtech.jellyfin.presentation.jrwi.LocalJrwiPattern
import dev.jdtech.jellyfin.presentation.jrwi.jrwiDownloadsByShow
import dev.jdtech.jellyfin.presentation.jrwi.jrwiQueued
import dev.jdtech.jellyfin.presentation.jrwi.rememberJrwiShowColors
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalTubeArchivistMode
import dev.jdtech.jellyfin.presentation.tube.TabTitle
import dev.jdtech.jellyfin.presentation.tube.alwaysShownTopAppBarColors
import dev.jdtech.jellyfin.presentation.tube.formatBytes
import dev.jdtech.jellyfin.presentation.tube.recalculateWindowInsetsUnlessPaged
import dev.jdtech.jellyfin.presentation.tube.taUrl
import dev.jdtech.jellyfin.utils.DownloadStatus
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onItemClick: (item: FindroidItem) -> Unit,
    /** Opens the page of a JRWI episode whose audio is on the phone. */
    onJrwiItemClick: (itemId: Long) -> Unit = {},
    viewModel: DownloadsViewModel = hiltViewModel(),
    jrwiViewModel: JrwiDownloadsViewModel = hiltViewModel(),
    /**
     * Shown inside a page that has the top bar, such as next to the TubeArchivist download queue,
     * so this leaves out its own bar and the space for the status bar.
     */
    embedded: Boolean = false,
    /**
     * Which downloads it lists, for the TubeArchivist and JRWI modes; JRWI's audio only in JRWI.
     */
    scope: DownloadsScope = DownloadsScope.ALL,
    /** The top bar's height, such as JRWI mode's, whose tabs share Home's taller header. */
    topBarHeight: Dp = TopAppBarDefaults.TopAppBarExpandedHeight,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val jrwiDownloads by jrwiViewModel.entries.collectAsStateWithLifecycle()
    val jrwiVideoWatch by jrwiViewModel.videoWatch.collectAsStateWithLifecycle()
    val jrwiFromTa by jrwiViewModel.tubeArchivist.collectAsStateWithLifecycle()
    val jrwiVideoItems by jrwiViewModel.videoItems.collectAsStateWithLifecycle()
    val jrwiKeptShows by jrwiViewModel.keptShows.collectAsStateWithLifecycle()
    val channelBanners by viewModel.channelBanners.collectAsStateWithLifecycle()

    LaunchedEffect(scope) {
        viewModel.setScope(scope)
        viewModel.loadItems()
    }
    // How far the JRWI episodes were played, as the archive has it, each time the page shows
    LifecycleResumeEffect(scope) {
        if (scope == DownloadsScope.JRWI) jrwiViewModel.loadWatch()
        onPauseOrDispose {}
    }

    DownloadsScreenLayout(
        state = state,
        activeDownloads = activeDownloads,
        jrwiDownloads = if (scope == DownloadsScope.NOT_JRWI) emptyList() else jrwiDownloads,
        jrwiVideoWatch = jrwiVideoWatch,
        jrwiFromTa = if (scope == DownloadsScope.JRWI) jrwiFromTa else emptyMap(),
        jrwiVideoItems = jrwiVideoItems,
        jrwiKeptShows = jrwiKeptShows,
        channelBanners = channelBanners,
        onJrwiItemClick = onJrwiItemClick,
        onJrwiRemove = jrwiViewModel::remove,
        onActiveDownloadClick = { item -> onItemClick(item) },
        onReorderQueue = { itemIds -> viewModel.reorderQueue(itemIds) },
        embedded = embedded,
        topBarHeight = topBarHeight,
        byShow = scope == DownloadsScope.JRWI,
        gridState = viewModel.gridState(scope.name),
        onAction = { action ->
            when (action) {
                is CollectionAction.OnItemClick -> onItemClick(action.item)
                is CollectionAction.OnBackClick -> Unit
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadsScreenLayout(
    state: CollectionState,
    onAction: (CollectionAction) -> Unit,
    activeDownloads: List<ActiveDownload> = emptyList(),
    onActiveDownloadClick: (FindroidItem) -> Unit = {},
    onReorderQueue: (List<UUID>) -> Unit = {},
    embedded: Boolean = false,
    topBarHeight: Dp = TopAppBarDefaults.TopAppBarExpandedHeight,
    /**
     * JRWI mode's downloads, by show as TubeArchivist's are by channel, each show's audio with its
     * videos.
     */
    byShow: Boolean = false,
    jrwiDownloads: List<JrwiDownloadEntry> = emptyList(),
    /** How far JRWI's downloaded videos were played, as the archive has it, by episode ID. */
    jrwiVideoWatch: Map<String, JrwiProgress> = emptyMap(),
    /**
     * TubeArchivist's downloads that are JRWI episodes, by episode ID, listed with JRWI's and
     * opening on the episode's page.
     */
    jrwiFromTa: Map<String, JrwiTaVideo> = emptyMap(),
    /** The item kept with each JRWI video, by episode ID, for the versions label on its card. */
    jrwiVideoItems: Map<String, JrwiItem> = emptyMap(),
    /** The shows kept with JRWI's downloads, by show ID, for their tiles' pictures. */
    jrwiKeptShows: Map<String, JrwiKeptShow> = emptyMap(),
    /** TubeArchivist's banner of each section's channel, by section ID. */
    channelBanners: Map<Int, String> = emptyMap(),
    onJrwiItemClick: (Long) -> Unit = {},
    onJrwiRemove: (Long) -> Unit = {},
    // Kept by the view model, so it's where it was left after an item's page
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        // Insets worked out from where this is on screen would change while it slides in a pager
        modifier =
            if (embedded) Modifier.fillMaxSize()
            else
                Modifier.fillMaxSize()
                    // Not in JRWI mode's pager, which works them out for its pages
                    .recalculateWindowInsetsUnlessPaged()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            if (!embedded) {
                TopAppBar(
                    title = { TabTitle(text = stringResource(CoreR.string.title_download)) },
                    expandedHeight = topBarHeight,
                    windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
                    scrollBehavior = scrollBehavior,
                    colors = alwaysShownTopAppBarColors(),
                )
            }
        },
        contentWindowInsets =
            if (embedded) WindowInsets(0, 0, 0, 0)
            else WindowInsets.statusBars.union(WindowInsets.displayCutout),
        // On JRWI's Downloads, the site's pattern under the page shows through
        containerColor =
            if (LocalJrwiPattern.current != null) Color.Transparent
            else MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.sections.isEmpty() && activeDownloads.isEmpty() && jrwiDownloads.isEmpty()) {
                Text(
                    text = stringResource(CoreR.string.no_downloads),
                    modifier = Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // JRWI audio still to come waits in the queue at the top, with the video downloads
        val jrwiQueue = remember(jrwiDownloads) { jrwiQueued(jrwiDownloads) }
        // With downloads under way the page opens at the top, on the queue, wherever it was left.
        // The queue showing up later, as it's read just after the page opens or as a download
        // starts, brings the page up to it only when the page was at the top already: the grid
        // otherwise keeps to the row it showed, leaving the queue just above.
        val queueShown = activeDownloads.isNotEmpty() || jrwiQueue.isNotEmpty()
        val openedAt = remember { SystemClock.elapsedRealtime() }
        LaunchedEffect(queueShown) {
            if (!queueShown) return@LaunchedEffect
            val opening = SystemClock.elapsedRealtime() - openedAt < OPENING_MS
            val atTop = gridState.firstVisibleItemIndex <= 1 && !gridState.isScrollInProgress
            if (opening || atTop) gridState.scrollToItem(0)
        }
        val other = stringResource(CoreR.string.jrwi_downloads_other)
        val shows =
            remember(
                byShow,
                state.sections,
                jrwiDownloads,
                jrwiVideoWatch,
                jrwiFromTa,
                jrwiVideoItems,
                jrwiKeptShows,
                other,
            ) {
                if (byShow) {
                    jrwiDownloadsByShow(
                        state.sections,
                        jrwiDownloads,
                        other,
                        jrwiVideoWatch,
                        jrwiFromTa,
                        jrwiVideoItems,
                        // The shows' names as the archiver gives them, by ID
                        jrwiKeptShows.mapValues { it.value.show.name },
                    )
                } else {
                    emptyList()
                }
            }
        // TubeArchivist's channels and JRWI's shows fold to a row each, so many downloads don't
        // make a long page; a tap on a heading opens it
        val folding = byShow || LocalTubeArchivistMode.current
        var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
        fun toggle(key: String) {
            opened = if (key in opened) opened - key else opened + key
        }
        val spacing = MaterialTheme.spacings.default
        val resources = LocalContext.current.resources
        // As wide as the grid, to know how many cards make a row
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val rowSize = downloadsRowSize(maxWidth, padding = spacing, spacing = spacing)
            CollectionGrid(
                sections = if (folding) emptyList() else state.sections,
                innerPadding = innerPadding,
                onAction = onAction,
                gridState = gridState,
                plainHeaders = true,
                header = {
                    if (activeDownloads.isNotEmpty() || jrwiQueue.isNotEmpty()) {
                        item(key = "active_downloads", span = { GridItemSpan(maxLineSpan) }) {
                            // Grows and shrinks smoothly as downloads start, finish or leave the
                            // list
                            Column(
                                modifier = Modifier.animateContentSize(),
                                verticalArrangement =
                                    Arrangement.spacedBy(MaterialTheme.spacings.small),
                            ) {
                                Card {
                                    Row(
                                        modifier =
                                            Modifier.padding(
                                                horizontal = MaterialTheme.spacings.medium,
                                                vertical = MaterialTheme.spacings.medium,
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text =
                                                stringResource(CoreR.string.downloads_in_progress),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                                        // How many downloads are running, waiting, paused or failed
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor =
                                                MaterialTheme.colorScheme.onPrimaryContainer,
                                        ) {
                                            Text(
                                                text =
                                                    (activeDownloads.size + jrwiQueue.size)
                                                        .toString(),
                                                modifier =
                                                    Modifier.padding(
                                                        horizontal = 8.dp,
                                                        vertical = 2.dp,
                                                    ),
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                        }
                                    }
                                }
                                // The running download and the queue can be reordered together
                                // (paused
                                // downloads keep their place). Putting a waiting download above the
                                // running one makes it start. The rest follows below.
                                val reorderable = activeDownloads.filter {
                                    it.inQueue ||
                                        it.info.status == DownloadStatus.RUNNING ||
                                        it.info.status == DownloadStatus.PENDING
                                }
                                if (reorderable.isNotEmpty()) {
                                    ReorderableDownloadQueue(
                                        downloads = reorderable,
                                        onReorder = onReorderQueue,
                                        onClick = { download ->
                                            onActiveDownloadClick(download.item)
                                        },
                                        scrollState = gridState,
                                    )
                                }
                                activeDownloads
                                    .filter {
                                        !it.inQueue &&
                                            (it.info.status == DownloadStatus.PAUSED ||
                                                it.info.status == DownloadStatus.FAILED)
                                    }
                                    .forEach { download ->
                                        ActiveDownloadRow(
                                            download = download,
                                            onClick = { onActiveDownloadClick(download.item) },
                                        )
                                    }
                                jrwiQueue.forEach { entry ->
                                    JrwiQueueRow(
                                        entry = entry,
                                        onClick = { onJrwiItemClick(entry.download.itemId) },
                                    )
                                }
                            }
                        }
                    }
                    if (byShow) {
                        shows.forEachIndexed { index, show ->
                            val key = "jrwi:" + show.name
                            val kept = show.showId?.let { jrwiKeptShows[it] }
                            item(
                                key = "group:$key",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = "download_group",
                            ) {
                                // The show's own colour, as picked in Settings or from its picture
                                val showColors = rememberJrwiShowColors()
                                DownloadGroupCard(
                                    modifier = foldingItem(),
                                    name = show.name,
                                    detail =
                                        downloadsDetail(
                                            resources,
                                            show.cards.size,
                                            show.cards.mapNotNull { it.bytes }.sum(),
                                        ),
                                    banner =
                                        kept?.picture?.let { Uri.fromFile(it) }
                                            ?: show.cards.firstNotNullOfOrNull { card ->
                                                (card as? JrwiDownloadCard.Video)
                                                    ?.item
                                                    ?.showBanner()
                                            },
                                    // The JRWI logo, for a show without a picture of its own
                                    bannerFit =
                                        kept != null &&
                                            kept.picture != null &&
                                            kept.show.poster == null &&
                                            kept.show.banner == null,
                                    color =
                                        show.showId?.let { showColors.main(it) } ?: JrwiPurple.Card,
                                    expanded = key in opened,
                                    count = show.cards.size,
                                    first = index == 0,
                                    onToggle = { toggle(key) },
                                    // Two rows of the grid while it's closed
                                    collapsed = rowSize * 2,
                                ) { shown ->
                                    show.cards.take(shown).chunked(rowSize).forEach { row ->
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            row.forEach { card ->
                                                JrwiDownloadTile(
                                                    card = card,
                                                    onVideoClick = { item ->
                                                        val fromTa = jrwiFromTa[item.id.toString()]
                                                        if (fromTa != null) {
                                                            onJrwiItemClick(fromTa.itemId)
                                                        } else {
                                                            onAction(
                                                                CollectionAction.OnItemClick(item)
                                                            )
                                                        }
                                                    },
                                                    onAudioClick = onJrwiItemClick,
                                                    onAudioRemove = onJrwiRemove,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            // The last row's tiles as wide as the others
                                            repeat(rowSize - row.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (jrwiDownloads.any { it.download.done }) {
                        item(key = "jrwi_downloads", span = { GridItemSpan(maxLineSpan) }) {
                            JrwiDownloadsSection(
                                entries = jrwiDownloads.filter { it.download.done },
                                onClick = onJrwiItemClick,
                                onRemove = onJrwiRemove,
                            )
                        }
                    }
                    if (folding && !byShow) {
                        state.sections.forEachIndexed { index, section ->
                            val key = "section:" + section.id
                            item(
                                key = "group:$key",
                                span = { GridItemSpan(maxLineSpan) },
                                contentType = "download_group",
                            ) {
                                // The channel's banner from TubeArchivist, else Jellyfin's backdrop
                                // of it, its colour the card's
                                val banner =
                                    channelBanners[section.id]?.let { taUrl(it) }
                                        ?: section.items.firstNotNullOfOrNull { it.showBanner() }
                                DownloadGroupCard(
                                    modifier = foldingItem(),
                                    name = section.name.asString(),
                                    detail =
                                        downloadsDetail(
                                            resources,
                                            section.items.size,
                                            section.items.sumOf { it.bytesOnPhone() },
                                        ),
                                    banner = banner,
                                    color = rememberBannerColor(banner),
                                    expanded = key in opened,
                                    count = section.items.size,
                                    first = index == 0,
                                    onToggle = { toggle(key) },
                                    // Two rows of the grid while it's closed
                                    collapsed = rowSize * 2,
                                ) { shown ->
                                    section.items.take(shown).chunked(rowSize).forEach { row ->
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            row.forEach { item ->
                                                DownloadItemTile(
                                                    item = item,
                                                    bytes = item.bytesOnPhone(),
                                                    onClick = {
                                                        onAction(CollectionAction.OnItemClick(item))
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            // The last row's tiles as wide as the others
                                            repeat(rowSize - row.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }
    }
}

@PreviewScreenSizes
@Composable
private fun DownloadsScreenLayoutPreview() {
    FindroidTheme {
        DownloadsScreenLayout(
            state =
                CollectionState(
                    sections =
                        listOf(
                            CollectionSection(
                                id = 0,
                                name = UiText.StringResource(CoreR.string.movies_label),
                                items = dummyMovies,
                            )
                        )
                ),
            onAction = {},
        )
    }
}

/** How many downloads, and their size on the phone when known: "12 downloads · 4.3 GB". */
private fun downloadsDetail(resources: Resources, count: Int, bytes: Long): String =
    listOfNotNull(
            resources.getQuantityString(CoreR.plurals.downloaded_count, count, count),
            bytes.takeIf { it > 0 }?.let { formatBytes(it) },
        )
        .joinToString(" · ")

/**
 * A downloaded video as a tile in its channel's card: its picture with its size and length in the
 * corner, and its title under it.
 */
@Composable
private fun DownloadItemTile(
    item: FindroidItem,
    bytes: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val length = item.runtimeTicks.takeIf { it > 0 }?.let { formatLength(it / 10_000) }
    val size = bytes.takeIf { it > 0 }?.let { formatBytes(it) }
    DownloadGroupTile(
        title = item.name,
        label = listOfNotNull(size, length).joinToString(" · ").ifEmpty { null },
        onClick = onClick,
        modifier = modifier,
        picture = { modifier -> ItemPoster(item, Direction.HORIZONTAL, modifier) },
        played =
            item.runtimeTicks
                .takeIf { it > 0 }
                ?.let { (item.playbackPositionTicks.toFloat() / it).coerceIn(0f, 1f) },
        watched = item.played,
    )
}

/** A length in milliseconds as "1h 48m" or "12m". */
internal fun formatLength(ms: Long): String {
    val minutes = (ms / 60_000).coerceAtLeast(1)
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}

/** How much of [this] is on the phone, in bytes. */
private fun FindroidItem.bytesOnPhone(): Long =
    sources.filter { it.type == FindroidSourceType.LOCAL }.sumOf { it.size }

/** The picture of the show or channel an episode is in, for its section's heading. */
private fun FindroidItem.showBanner(): Uri? = (this as? FindroidEpisode)?.images?.showBackdrop

// How long after the page opens the queue showing up still counts as the page opening on it
private const val OPENING_MS = 2_000L
