package dev.jdtech.jellyfin.presentation.film

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.downloads.ActiveDownload
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsScope
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsSection
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadEntry
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadsViewModel
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiKeptShow
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.presentation.components.SectionLine
import dev.jdtech.jellyfin.presentation.film.components.ActiveDownloadRow
import dev.jdtech.jellyfin.presentation.film.components.DeleteDownloadDialog
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.DownloadGroup
import dev.jdtech.jellyfin.presentation.film.components.DownloadRow
import dev.jdtech.jellyfin.presentation.film.components.FOLD_MILLIS
import dev.jdtech.jellyfin.presentation.film.components.GroupFold
import dev.jdtech.jellyfin.presentation.film.components.ItemPoster
import dev.jdtech.jellyfin.presentation.film.components.ReorderableDownloadQueue
import dev.jdtech.jellyfin.presentation.film.components.foldsWhole
import dev.jdtech.jellyfin.presentation.film.components.rememberBannerColor
import dev.jdtech.jellyfin.presentation.film.components.rememberGroupFolds
import dev.jdtech.jellyfin.presentation.jrwi.JrwiDownloadRow
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiQueueRow
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowDownloads
import dev.jdtech.jellyfin.presentation.jrwi.jrwiDownloadsByShow
import dev.jdtech.jellyfin.presentation.jrwi.jrwiQueued
import dev.jdtech.jellyfin.presentation.jrwi.rememberJrwiShowColors
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.LocalVideoMenu
import dev.jdtech.jellyfin.presentation.tube.VideoMenuAction
import dev.jdtech.jellyfin.presentation.tube.VideoMenuRequest
import dev.jdtech.jellyfin.presentation.tube.formatPlaytime
import dev.jdtech.jellyfin.presentation.tube.phoneSize
import dev.jdtech.jellyfin.presentation.tube.taUrl
import dev.jdtech.jellyfin.presentation.tube.toQueueEntry
import dev.jdtech.jellyfin.utils.DownloadStatus
import java.util.UUID

/**
 * What's on the phone, for the phone side of both modes' Downloads: the downloads still to come at
 * the top, then a card for each channel or show with its first downloads, which opens to the rest.
 */
@Composable
fun DownloadsScreen(
    onItemClick: (item: FindroidItem) -> Unit,
    /** Opens the page of a JRWI post. */
    onJrwiItemClick: (itemId: Long) -> Unit,
    /** Opens a TubeArchivist channel's page, one of Jellyfin's own shows', or a JRWI show's. */
    onChannelClick: (channelId: String) -> Unit,
    onShowClick: (showId: UUID) -> Unit,
    onJrwiShowClick: (showId: String) -> Unit,
    /** Which downloads it lists, for the TubeArchivist and JRWI modes. */
    scope: DownloadsScope,
    viewModel: DownloadsViewModel = hiltViewModel(),
    jrwiViewModel: JrwiDownloadsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val allJrwiDownloads by jrwiViewModel.entries.collectAsStateWithLifecycle()
    val jrwiVideoWatch by jrwiViewModel.videoWatch.collectAsStateWithLifecycle()
    val jrwiFromTa by jrwiViewModel.tubeArchivist.collectAsStateWithLifecycle()
    val jrwiVideoItems by jrwiViewModel.videoItems.collectAsStateWithLifecycle()
    val jrwiKeptShows by jrwiViewModel.keptShows.collectAsStateWithLifecycle()
    val jrwiShowOrder by jrwiViewModel.showOrder.collectAsStateWithLifecycle()

    LaunchedEffect(scope) {
        viewModel.setScope(scope)
        viewModel.loadItems()
    }
    // How far the JRWI episodes were played, as the archive has it, each time the page shows
    LifecycleResumeEffect(scope) {
        if (scope == DownloadsScope.JRWI) jrwiViewModel.loadWatch()
        onPauseOrDispose {}
    }

    // On JRWI's side TubeArchivist's copy of an episode opens on the episode's page too, whether
    // it's still in the queue or on the phone
    val onVideoClick: (FindroidItem) -> Unit = { item ->
        val jrwiItemId =
            if (scope == DownloadsScope.JRWI) jrwiFromTa[item.id.toString()]?.itemId else null
        if (jrwiItemId != null) onJrwiItemClick(jrwiItemId) else onItemClick(item)
    }

    val jrwiDownloads = if (scope == DownloadsScope.NOT_JRWI) emptyList() else allJrwiDownloads
    // JRWI's downloads still to come wait in the queue at the top, with the video downloads
    val jrwiQueue = remember(jrwiDownloads) { jrwiQueued(jrwiDownloads) }
    // In JRWI mode every video is a show's; without one, the shows only have what's kept from the
    // archiver
    val sections = if (scope == DownloadsScope.JRWI) emptyList() else state.sections
    val other = stringResource(CoreR.string.jrwi_downloads_other)
    val shows =
        remember(
            scope,
            state.sections,
            jrwiDownloads,
            jrwiVideoWatch,
            jrwiFromTa,
            jrwiVideoItems,
            jrwiKeptShows,
            jrwiShowOrder,
            other,
        ) {
            jrwiDownloadsByShow(
                videos =
                    if (scope == DownloadsScope.JRWI) state.sections.flatMap { it.items }
                    else emptyList(),
                kept = jrwiDownloads,
                other = other,
                videoWatch = jrwiVideoWatch,
                tubeArchivist = jrwiFromTa,
                videoItems = jrwiVideoItems,
                // The shows' names as the archiver gives them, by ID
                showNames = jrwiKeptShows.mapValues { it.value.show.name },
                showOrder = jrwiShowOrder,
            )
        }

    val listState = viewModel.listState
    val queueShown = activeDownloads.isNotEmpty() || jrwiQueue.isNotEmpty()
    OpenOnQueue(queueShown, listState)

    val folds = rememberGroupFolds(listState)
    var deleting by remember { mutableStateOf<FindroidItem?>(null) }
    val spacing = MaterialTheme.spacings.medium
    // As wide as the list, to know how many go side by side
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val rowSize = downloadsInARow(maxWidth)
        val atFirst = rowSize * ROWS_AT_FIRST
        val fitting = downloadsOnScreen(maxHeight, rowSize)
        if (state.loaded && !queueShown && sections.isEmpty() && shows.isEmpty()) {
            Text(
                text = stringResource(CoreR.string.no_downloads),
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (queueShown) {
                item(key = "active_downloads") {
                    DownloadsQueue(
                        downloads = activeDownloads,
                        jrwiDownloads = jrwiQueue,
                        onClick = onVideoClick,
                        onJrwiClick = onJrwiItemClick,
                        onReorder = { viewModel.reorderQueue(it) },
                        listState = listState,
                        jrwi = scope == DownloadsScope.JRWI,
                    )
                }
                if (sections.isNotEmpty() || shows.isNotEmpty()) {
                    item(key = "on_phone") {
                        SectionLine(
                            text = stringResource(CoreR.string.downloads_on_phone),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineColor = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp,
                            modifier = foldingItem(folds.moving),
                        )
                    }
                }
            }
            items(
                items = sections,
                key = { section -> "section:" + section.key },
                contentType = { "download_group" },
            ) { section ->
                val key = "section:" + section.key
                val count = section.items.size
                val whole = foldsWhole(count, atFirst)
                ChannelDownloads(
                    section = section,
                    fold = folds[key, whole],
                    onToggle = {
                        folds.toggle(key, if (whole) count else count - atFirst, fitting, whole)
                    },
                    onOpen =
                        section.channelId?.let { { onChannelClick(it) } }
                            ?: section.showId?.let { { onShowClick(it) } },
                    rowSize = rowSize,
                    onItemClick = onVideoClick,
                    onDelete = { deleting = it },
                    modifier = foldingItem(folds.moving),
                )
            }
            items(
                items = shows,
                key = { show -> "jrwi:" + show.name },
                contentType = { "download_group" },
            ) { show ->
                val key = "jrwi:" + show.name
                val count = show.cards.size
                val whole = foldsWhole(count, atFirst)
                ShowDownloads(
                    show = show,
                    kept = show.showId?.let { jrwiKeptShows[it] },
                    fold = folds[key, whole],
                    onToggle = {
                        folds.toggle(key, if (whole) count else count - atFirst, fitting, whole)
                    },
                    onOpen = show.showId?.let { { onJrwiShowClick(it) } },
                    rowSize = rowSize,
                    onVideoClick = onVideoClick,
                    onVideoDelete = { deleting = it },
                    onPostClick = onJrwiItemClick,
                    onRemove = jrwiViewModel::remove,
                    modifier = foldingItem(folds.moving),
                )
            }
        }
    }
    deleting?.let { item ->
        DeleteDownloadDialog(
            onDelete = {
                viewModel.delete(item)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

/**
 * With downloads under way the page opens at the top, on the queue, wherever it was left. The queue
 * showing up later, as it's read just after the page opens or as a download starts, brings the page
 * up to it only when the page was at the top already: the list otherwise keeps to the card it
 * showed, leaving the queue just above.
 */
@Composable
private fun OpenOnQueue(queueShown: Boolean, listState: LazyListState) {
    val openedAt = remember { SystemClock.elapsedRealtime() }
    LaunchedEffect(queueShown) {
        if (!queueShown) return@LaunchedEffect
        val opening = SystemClock.elapsedRealtime() - openedAt < OPENING_MS
        val atTop = listState.firstVisibleItemIndex <= 1 && !listState.isScrollInProgress
        if (opening || atTop) listState.scrollToItem(0)
    }
}

/** The downloads that are running, waiting, paused or failed: the app's and JRWI's. */
@Composable
private fun DownloadsQueue(
    downloads: List<ActiveDownload>,
    jrwiDownloads: List<JrwiDownloadEntry>,
    onClick: (FindroidItem) -> Unit,
    onJrwiClick: (itemId: Long) -> Unit,
    onReorder: (List<UUID>) -> Unit,
    listState: LazyListState,
    jrwi: Boolean,
    modifier: Modifier = Modifier,
) {
    // Grows and shrinks smoothly as downloads start, finish or leave the list
    Column(
        modifier = modifier.animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
    ) {
        SectionLine(
            text =
                stringResource(CoreR.string.downloads_in_progress) +
                    " · ${downloads.size + jrwiDownloads.size}",
            color = MaterialTheme.colorScheme.primary,
            thickness = 2.dp,
            jrwi = jrwi,
            modifier = Modifier.padding(bottom = MaterialTheme.spacings.small),
        )
        // The running download and the queue can be reordered together (paused downloads keep their
        // place). Putting a waiting download above the running one makes it start. The rest
        // follows below.
        val reorderable = downloads.filter {
            it.inQueue ||
                it.info.status == DownloadStatus.RUNNING ||
                it.info.status == DownloadStatus.PENDING
        }
        if (reorderable.isNotEmpty()) {
            ReorderableDownloadQueue(
                downloads = reorderable,
                onReorder = onReorder,
                onClick = { download -> onClick(download.item) },
                scrollState = listState,
            )
        }
        downloads
            .filter {
                !it.inQueue &&
                    (it.info.status == DownloadStatus.PAUSED ||
                        it.info.status == DownloadStatus.FAILED)
            }
            .forEach { download ->
                ActiveDownloadRow(download = download, onClick = { onClick(download.item) })
            }
        jrwiDownloads.forEach { entry ->
            JrwiQueueRow(entry = entry, onClick = { onJrwiClick(entry.download.itemId) })
        }
    }
}

/** A TubeArchivist channel's, or another show's, videos on the phone; or the movies there. */
@Composable
private fun ChannelDownloads(
    section: DownloadsSection,
    fold: GroupFold,
    onToggle: () -> Unit,
    onOpen: (() -> Unit)?,
    rowSize: Int,
    onItemClick: (FindroidItem) -> Unit,
    onDelete: (FindroidItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // The channel's banner from TubeArchivist, else Jellyfin's backdrop of it
    val banner: Any? =
        section.banner?.let { taUrl(it) }
            ?: section.items.firstNotNullOfOrNull { (it as? FindroidEpisode)?.images?.showBackdrop }
    DownloadGroup(
        modifier = modifier,
        name = section.name ?: stringResource(CoreR.string.movies_label),
        detail =
            downloadsDetail(
                context,
                section.items.size,
                section.items.sumOf { it.bytesOnPhone() },
            ),
        banner = banner,
        bannerColor = rememberBannerColor(banner),
        fold = fold,
        count = section.items.size,
        atFirst = rowSize * ROWS_AT_FIRST,
        onToggle = onToggle,
        onOpen = onOpen,
    ) { shown ->
        SideBySide(section.items.slice(shown), rowSize) { item, row ->
            VideoDownloadRow(
                item = item,
                title = item.name,
                size = item.bytesOnPhone().takeIf { it > 0 }?.let { context.phoneSize(it) },
                length =
                    item.runtimeTicks
                        .takeIf { it > 0 }
                        ?.let { formatPlaytime((it / TICKS_PER_SECOND).toLong()) },
                onClick = { onItemClick(item) },
                onDelete = { onDelete(item) },
                modifier = row,
            )
        }
    }
}

/** A JRWI show's videos, audio and posts on the phone, in the show's own colour. */
@Composable
private fun ShowDownloads(
    show: JrwiShowDownloads,
    kept: JrwiKeptShow?,
    fold: GroupFold,
    onToggle: () -> Unit,
    onOpen: (() -> Unit)?,
    rowSize: Int,
    onVideoClick: (FindroidItem) -> Unit,
    onVideoDelete: (FindroidItem) -> Unit,
    onPostClick: (postId: Long) -> Unit,
    onRemove: (itemId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val showColors = rememberJrwiShowColors()
    DownloadGroup(
        modifier = modifier,
        name = show.name,
        detail = downloadsDetail(context, show.cards.size, show.cards.sumOf { it.bytes ?: 0L }),
        banner = kept?.picture,
        // The JRWI logo, for a show without a picture of its own
        bannerFit = kept?.picture != null && kept.show.poster == null && kept.show.banner == null,
        bannerColor = null,
        cardColor = show.showId?.let { showColors.main(it) } ?: JrwiPurple.Card,
        fold = fold,
        count = show.cards.size,
        atFirst = rowSize * ROWS_AT_FIRST,
        onToggle = onToggle,
        onOpen = onOpen,
    ) { shown ->
        SideBySide(show.cards.slice(shown), rowSize) { card, row ->
            JrwiDownloadRow(
                card = card,
                showName = show.name,
                onVideoClick = onVideoClick,
                onVideoDelete = onVideoDelete,
                onPostClick = onPostClick,
                onRemove = onRemove,
                modifier = row,
            )
        }
    }
}

/** [items] in rows of [rowSize], the last row's as wide as the others'. */
@Composable
fun <T> SideBySide(items: List<T>, rowSize: Int, item: @Composable (T, Modifier) -> Unit) {
    items.chunked(rowSize).forEach { row ->
        Row(modifier = Modifier.fillMaxWidth()) {
            row.forEach { item(it, Modifier.weight(1f)) }
            repeat(rowSize - row.size) { Spacer(modifier = Modifier.weight(1f)) }
        }
    }
}

/**
 * A downloaded video as a row of its channel's or show's. Its menu has what every video's has, and
 * [onDelete]; a [jrwi] episode's is in JRWI's look, with its [showName].
 */
@Composable
fun VideoDownloadRow(
    item: FindroidItem,
    title: String,
    size: String?,
    length: String?,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = 12.dp,
    jrwi: JrwiItem? = null,
    showName: String? = null,
) {
    val menu = LocalVideoMenu.current
    val delete =
        VideoMenuAction(
            CoreR.drawable.ic_trash,
            stringResource(CoreR.string.delete_download),
            onDelete,
        )
    val openMenu: () -> Unit = {
        val entry = item.toQueueEntry()
        when {
            jrwi != null -> menu?.openJrwi(jrwi, showName, entry, listOf(delete))
            entry == null -> Unit
            // One of JRWI's whose episode isn't known has only what the queue can do
            showName != null -> menu?.open(VideoMenuRequest.of(entry, listOf(delete)))
            else -> menu?.openDownload(item, entry, listOf(delete))
        }
    }
    DownloadRow(
        title = title,
        detail = size,
        length = length,
        onClick = onClick,
        onLongClick = openMenu,
        modifier = modifier,
        inset = inset,
        picture = { modifier -> ItemPoster(item, Direction.HORIZONTAL, modifier) },
        played =
            item.runtimeTicks
                .takeIf { it > 0 }
                ?.let { (item.playbackPositionTicks.toFloat() / it).coerceIn(0f, 1f) },
        watched = item.played,
        menu = { DownloadMenuButton(onClick = openMenu) },
    )
}

/** The three dots of a download. */
@Composable
fun DownloadMenuButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_more_vertical),
            contentDescription = stringResource(CoreR.string.video_menu),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** How many downloads, and their size on the phone when known: "12 downloads · 4.3 GB". */
private fun downloadsDetail(context: Context, count: Int, bytes: Long): String =
    listOfNotNull(
            context.resources.getQuantityString(CoreR.plurals.downloaded_count, count, count),
            bytes.takeIf { it > 0 }?.let { context.phoneSize(it) },
        )
        .joinToString(" · ")

/** How much of [this] is on the phone, in bytes. */
internal fun FindroidItem.bytesOnPhone(): Long =
    sources.filter { it.type == FindroidSourceType.LOCAL }.sumOf { it.size }

/**
 * How a group fades in and out, and makes room for one that comes or goes. While one opens or folds
 * ([moving]) the rest goes along with it, rather than after it.
 */
private fun LazyItemScope.foldingItem(moving: Boolean): Modifier =
    Modifier.animateItem(
        fadeInSpec = tween(FOLD_MILLIS, delayMillis = FOLD_MILLIS / 4),
        placementSpec = if (moving) null else tween(FOLD_MILLIS, easing = FastOutSlowInEasing),
        fadeOutSpec = tween(FOLD_MILLIS / 2),
    )

/** How many rows of downloads a channel or show has before it's opened. */
private const val ROWS_AT_FIRST = 2

/** How many downloads go side by side in a list of this [width]. */
fun downloadsInARow(width: Dp): Int = (width / MIN_ROW_WIDTH).toInt().coerceAtLeast(1)

/** The most that fit on a screen of this [height], with [rowSize] side by side. */
fun downloadsOnScreen(height: Dp, rowSize: Int): Int =
    ((height / MIN_ROW_HEIGHT).toInt() + 1) * rowSize

// The narrowest a download's row gets before two go side by side, and the lowest one is
private val MIN_ROW_WIDTH = 340.dp
private val MIN_ROW_HEIGHT = 80.dp

// How long after the page opens the queue showing up still counts as the page opening on it
private const val OPENING_MS = 2_000L
