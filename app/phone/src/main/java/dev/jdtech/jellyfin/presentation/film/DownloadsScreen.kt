package dev.jdtech.jellyfin.presentation.film

import android.content.res.Resources
import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import dev.jdtech.jellyfin.jrwi.JrwiKeptShow
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.presentation.film.components.ActiveDownloadRow
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.DownloadGroupCard
import dev.jdtech.jellyfin.presentation.film.components.DownloadGroupTile
import dev.jdtech.jellyfin.presentation.film.components.FOLD_MILLIS
import dev.jdtech.jellyfin.presentation.film.components.ItemPoster
import dev.jdtech.jellyfin.presentation.film.components.ReorderableDownloadQueue
import dev.jdtech.jellyfin.presentation.film.components.rememberBannerColor
import dev.jdtech.jellyfin.presentation.jrwi.JrwiDownloadTile
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiQueueRow
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowDownloads
import dev.jdtech.jellyfin.presentation.jrwi.jrwiDownloadsByShow
import dev.jdtech.jellyfin.presentation.jrwi.jrwiQueued
import dev.jdtech.jellyfin.presentation.jrwi.rememberJrwiShowColors
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatBytes
import dev.jdtech.jellyfin.presentation.tube.taUrl
import dev.jdtech.jellyfin.utils.DownloadStatus
import java.util.UUID

/**
 * What's on the phone, for the phone side of both modes' Downloads: the downloads still to come at
 * the top, then a card for each channel or show with its downloads, which folds to two rows so many
 * downloads don't make a long page.
 */
@Composable
fun DownloadsScreen(
    onItemClick: (item: FindroidItem) -> Unit,
    /** Opens the page of a JRWI post. */
    onJrwiItemClick: (itemId: Long) -> Unit,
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
            )
        }

    val listState = viewModel.listState
    val queueShown = activeDownloads.isNotEmpty() || jrwiQueue.isNotEmpty()
    OpenOnQueue(queueShown, listState)

    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val toggle: (String) -> Unit = { key ->
        opened = if (key in opened) opened - key else opened + key
    }
    val spacing = MaterialTheme.spacings.default
    // As wide as the list, to know how many tiles make a row
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val rowSize = downloadsRowSize(maxWidth, padding = spacing, spacing = spacing)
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
                            modifier = foldingItem(),
                        )
                    }
                }
            }
            itemsIndexed(
                items = sections,
                key = { _, section -> "section:" + section.key },
                contentType = { _, _ -> "download_group" },
            ) { index, section ->
                ChannelDownloadsCard(
                    section = section,
                    expanded = section.key in opened,
                    first = index == 0,
                    onToggle = { toggle(section.key) },
                    rowSize = rowSize,
                    onItemClick = onVideoClick,
                    modifier = foldingItem(),
                )
            }
            itemsIndexed(
                items = shows,
                key = { _, show -> "jrwi:" + show.name },
                contentType = { _, _ -> "download_group" },
            ) { index, show ->
                val key = "jrwi:" + show.name
                ShowDownloadsCard(
                    show = show,
                    kept = show.showId?.let { jrwiKeptShows[it] },
                    expanded = key in opened,
                    first = index == 0 && sections.isEmpty(),
                    onToggle = { toggle(key) },
                    rowSize = rowSize,
                    onVideoClick = onVideoClick,
                    onPostClick = onJrwiItemClick,
                    onRemove = jrwiViewModel::remove,
                    modifier = foldingItem(),
                )
            }
        }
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
) {
    // Grows and shrinks smoothly as downloads start, finish or leave the list
    Column(
        modifier = Modifier.animateContentSize(),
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

/**
 * What the part of the page under it holds, [text] centred between two lines. With [jrwi] in
 * capitals between the diamonds of JRWI's look.
 */
@Composable
private fun SectionLine(
    text: String,
    color: Color,
    thickness: Dp,
    modifier: Modifier = Modifier,
    lineColor: Color = color,
    jrwi: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (jrwi) 10.dp else 14.dp),
    ) {
        val line = Modifier.weight(1f).height(thickness).background(lineColor, CircleShape)
        val diamond = Modifier.size(8.dp).rotate(45f).background(lineColor)
        Box(line)
        if (jrwi) Box(diamond)
        Text(
            text = if (jrwi) text.uppercase() else text,
            color = color,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        if (jrwi) Box(diamond)
        Box(line)
    }
}

/** A TubeArchivist channel's, or another show's, videos on the phone; or the movies there. */
@Composable
private fun ChannelDownloadsCard(
    section: DownloadsSection,
    expanded: Boolean,
    first: Boolean,
    onToggle: () -> Unit,
    rowSize: Int,
    onItemClick: (FindroidItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalContext.current.resources
    // The channel's banner from TubeArchivist, else Jellyfin's backdrop of it
    val banner: Any? =
        section.banner?.let { taUrl(it) }
            ?: section.items.firstNotNullOfOrNull { (it as? FindroidEpisode)?.images?.showBackdrop }
    DownloadGroupCard(
        modifier = modifier,
        name = section.name ?: stringResource(CoreR.string.movies_label),
        detail =
            downloadsDetail(
                resources,
                section.items.size,
                section.items.sumOf { it.bytesOnPhone() },
            ),
        banner = banner,
        color = rememberBannerColor(banner),
        expanded = expanded,
        count = section.items.size,
        first = first,
        onToggle = onToggle,
        collapsed = rowSize * FOLDED_ROWS,
    ) { shown ->
        TileRows(section.items.take(shown), rowSize) { item, tile ->
            DownloadItemTile(
                item = item,
                bytes = item.bytesOnPhone(),
                onClick = { onItemClick(item) },
                modifier = tile,
            )
        }
    }
}

/** A JRWI show's videos, audio and posts on the phone, in the show's own colour. */
@Composable
private fun ShowDownloadsCard(
    show: JrwiShowDownloads,
    kept: JrwiKeptShow?,
    expanded: Boolean,
    first: Boolean,
    onToggle: () -> Unit,
    rowSize: Int,
    onVideoClick: (FindroidItem) -> Unit,
    onPostClick: (postId: Long) -> Unit,
    onRemove: (itemId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalContext.current.resources
    val showColors = rememberJrwiShowColors()
    DownloadGroupCard(
        modifier = modifier,
        name = show.name,
        detail = downloadsDetail(resources, show.cards.size, show.cards.sumOf { it.bytes ?: 0L }),
        banner = kept?.picture,
        // The JRWI logo, for a show without a picture of its own
        bannerFit = kept?.picture != null && kept.show.poster == null && kept.show.banner == null,
        color = show.showId?.let { showColors.main(it) } ?: JrwiPurple.Card,
        expanded = expanded,
        count = show.cards.size,
        first = first,
        onToggle = onToggle,
        collapsed = rowSize * FOLDED_ROWS,
    ) { shown ->
        TileRows(show.cards.take(shown), rowSize) { card, tile ->
            JrwiDownloadTile(
                card = card,
                onVideoClick = onVideoClick,
                onPostClick = onPostClick,
                onRemove = onRemove,
                modifier = tile,
            )
        }
    }
}

/** [tiles] in rows of [rowSize], the last row's as wide as the others'. */
@Composable
private fun <T> TileRows(tiles: List<T>, rowSize: Int, tile: @Composable (T, Modifier) -> Unit) {
    tiles.chunked(rowSize).forEach { row ->
        Row(modifier = Modifier.fillMaxWidth()) {
            row.forEach { tile(it, Modifier.weight(1f)) }
            repeat(rowSize - row.size) { Spacer(modifier = Modifier.weight(1f)) }
        }
    }
}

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

/** How many downloads, and their size on the phone when known: "12 downloads · 4.3 GB". */
private fun downloadsDetail(resources: Resources, count: Int, bytes: Long): String =
    listOfNotNull(
            resources.getQuantityString(CoreR.plurals.downloaded_count, count, count),
            bytes.takeIf { it > 0 }?.let { formatBytes(it) },
        )
        .joinToString(" · ")

/** A length in milliseconds as "1h 48m" or "12m". */
internal fun formatLength(ms: Long): String {
    val minutes = (ms / 60_000).coerceAtLeast(1)
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}

/** How much of [this] is on the phone, in bytes. */
internal fun FindroidItem.bytesOnPhone(): Long =
    sources.filter { it.type == FindroidSourceType.LOCAL }.sumOf { it.size }

/**
 * How many tiles fit in a row at [width]: at least 160 dp each and at least two, with [padding] on
 * each side and [spacing] between.
 */
private fun downloadsRowSize(width: Dp, padding: Dp, spacing: Dp): Int {
    val available = width - padding * 2
    return maxOf(((available + spacing) / (160.dp + spacing)).toInt(), 2)
}

/** How a card fades in and out and moves as another opens or closes. */
private fun LazyItemScope.foldingItem(): Modifier =
    Modifier.animateItem(
        fadeInSpec = tween(FOLD_MILLIS, delayMillis = FOLD_MILLIS / 4),
        placementSpec = tween(FOLD_MILLIS, easing = FastOutSlowInEasing),
        fadeOutSpec = tween(FOLD_MILLIS / 2),
    )

/** How many rows of tiles a card shows while it's closed. */
private const val FOLDED_ROWS = 2

// How long after the page opens the queue showing up still counts as the page opening on it
private const val OPENING_MS = 2_000L
