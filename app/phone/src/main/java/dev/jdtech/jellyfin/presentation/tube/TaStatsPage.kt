package dev.jdtech.jellyfin.presentation.tube

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaServerStats
import dev.jdtech.jellyfin.film.presentation.tube.TaUnavailableStats
import dev.jdtech.jellyfin.presentation.components.StatBar
import dev.jdtech.jellyfin.presentation.components.StatLine
import dev.jdtech.jellyfin.presentation.components.StatsHero
import dev.jdtech.jellyfin.presentation.components.formatPercent
import dev.jdtech.jellyfin.presentation.components.heroBleed
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaBiggestChannel
import dev.jdtech.jellyfin.tubearchivist.TaBiggestOrder
import dev.jdtech.jellyfin.tubearchivist.TaCountStats
import dev.jdtech.jellyfin.tubearchivist.TaDownloadDay
import dev.jdtech.jellyfin.tubearchivist.TaDownloadStats
import dev.jdtech.jellyfin.tubearchivist.TaVideoStats
import dev.jdtech.jellyfin.tubearchivist.TaVideoTotals
import dev.jdtech.jellyfin.tubearchivist.TaWatchStats
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Home's server side: TubeArchivist's numbers, as on its dashboard. It's laid out as Home itself:
 * the main ones across the top, then two buttons, with the rest in cards below.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaHomeStatsPage(
    stats: TaServerStats,
    version: String?,
    onRefresh: () -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    onRemovedClick: () -> Unit,
    onQueueClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = modifier) {
        when {
            stats.error != null ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier.align(Alignment.Center).padding(MaterialTheme.spacings.default),
                ) {
                    Text(
                        text = stats.error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = onRefresh) { Text(stringResource(CoreR.string.retry)) }
                }
            !stats.loaded -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            else ->
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                        TaStatsHero(
                            stats = stats,
                            version = version,
                            modifier =
                                Modifier.heroBleed(
                                    horizontal = MaterialTheme.spacings.medium,
                                    top = MaterialTheme.spacings.medium,
                                ),
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "shortcuts") {
                        TaStatsShortcuts(
                            stats = stats,
                            onQueueClick = onQueueClick,
                            onRemovedClick = onRemovedClick,
                        )
                    }
                    stats.watch
                        ?.takeIf { it.watched != null || it.unwatched != null }
                        ?.let { watch -> item(key = "watch") { TaWatchCard(watch) } }
                    stats.videos?.let { videos ->
                        item(key = "types") {
                            TaVideoTypesCard(
                                videos = videos,
                                unavailable = stats.unavailable,
                                metricSizes = stats.metricSizes,
                            )
                        }
                    }
                    if (stats.channels != null || stats.playlists != null) {
                        item(key = "library") { TaLibraryCard(stats.channels, stats.playlists) }
                    }
                    if (stats.downloads != null || stats.history != null) {
                        item(key = "downloads") {
                            TaDownloadsStatsCard(stats.downloads, stats.history, stats.metricSizes)
                        }
                    }
                    if (stats.biggest.isNotEmpty()) {
                        item(key = "biggest") {
                            TaBiggestChannelsCard(
                                biggest = stats.biggest,
                                metricSizes = stats.metricSizes,
                                onChannelClick = onChannelClick,
                            )
                        }
                    }
                }
        }
    }
}

/** The main numbers, at the top. */
@Composable
private fun TaStatsHero(stats: TaServerStats, version: String?, modifier: Modifier = Modifier) {
    val videos = stats.videos ?: TaVideoStats()
    StatsHero(
        icon = CoreR.drawable.ic_ta_logo_ring,
        overline = stringResource(CoreR.string.ta_stats_archive),
        headline = videoCount(videos.count),
        details =
            listOfNotNull(
                formatSize(videos.mediaSize, stats.metricSizes),
                formatPlaytime(videos.duration),
                version?.let { "TubeArchivist $it" },
            ),
        watchedShare = stats.watch?.watched?.progress,
        left = stats.watch?.unwatched?.let { formatPlaytime(it.duration) },
        modifier = modifier,
    )
}

/**
 * The buttons under the main numbers, as Watch Later and Playlists on Home: TubeArchivist's queue,
 * and the videos that can't be watched on YouTube any more, each with how many there are.
 */
@Composable
private fun TaStatsShortcuts(
    stats: TaServerStats,
    onQueueClick: () -> Unit,
    onRemovedClick: () -> Unit,
) {
    val checked = stats.unavailable != null
    TaShortcutRow { shared ->
        TaStatsShortcut(
            icon = CoreR.drawable.ic_download,
            label = stringResource(CoreR.string.ta_queue_short),
            name = stringResource(CoreR.string.ta_stats_queue),
            count = stats.downloads?.pending ?: 0,
            onClick = onQueueClick,
            modifier = shared,
        )
        TaStatsShortcut(
            icon = CoreR.drawable.ic_video_off,
            label =
                stringResource(
                    if (checked) CoreR.string.ta_unavailable_short
                    else CoreR.string.ta_unavailable_removed
                ),
            name =
                stringResource(
                    if (checked) CoreR.string.ta_unavailable else CoreR.string.ta_stats_removed
                ),
            count = stats.unavailable?.totals?.count ?: stats.videos?.inactive?.count ?: 0,
            onClick = onRemovedClick,
            modifier = shared,
        )
    }
}

/** A button with how many there are of something, whose [name] in full is for screen readers. */
@Composable
private fun TaStatsShortcut(
    @DrawableRes icon: Int,
    label: String,
    name: String,
    count: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The accent itself: on the server side the main colors take its place
    val accent = MaterialTheme.colorScheme.inversePrimary
    TaShortcut(
        label = label,
        description = listOf(name, formatNumber(count)).joinToString(", "),
        onClick = onClick,
        icon = {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        },
        // Any longer and the name wouldn't fit beside it. The cards have the number itself
        badge = if (count > 999) "999+" else count.toString().takeIf { count > 0 },
        highlight = accent,
        onHighlight = MaterialTheme.colorScheme.background,
        modifier = modifier,
    )
}

/** How much of the archive was watched, by playing time. */
@Composable
private fun TaWatchCard(watch: TaWatchStats) {
    TaStatsCard(title = stringResource(CoreR.string.ta_stats_watch_progress)) {
        val progress = watch.watched?.progress ?: 0.0
        Text(
            text = stringResource(CoreR.string.ta_stats_watched_share, formatPercent(progress)),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = stringResource(CoreR.string.ta_stats_watch_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StatBar(
            fraction = progress.toFloat(),
            color = MaterialTheme.colorScheme.inversePrimary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.padding(vertical = MaterialTheme.spacings.small),
        )
        watch.watched?.let {
            StatLine(
                label = stringResource(CoreR.string.ta_stats_watched),
                detail = videoCount(it.items),
                value = formatPlaytime(it.duration),
            )
        }
        watch.unwatched?.let {
            StatLine(
                label = stringResource(CoreR.string.ta_stats_unwatched),
                detail = videoCount(it.items),
                value = formatPlaytime(it.duration),
            )
        }
    }
}

/**
 * Regular videos, shorts and streams, and what can't be watched on YouTube any more: counted by the
 * media coordinator, which asked YouTube itself, or else what TubeArchivist marks removed.
 */
@Composable
private fun TaVideoTypesCard(
    videos: TaVideoStats,
    unavailable: TaUnavailableStats?,
    metricSizes: Boolean,
) {
    TaStatsCard(title = stringResource(CoreR.string.ta_stats_video_types)) {
        val types =
            listOf(
                CoreR.string.ta_stats_regular to videos.regular,
                CoreR.string.ta_shorts to videos.shorts,
                CoreR.string.ta_streams to videos.streams,
            )
        types.forEach { (label, totals) ->
            TaTotalsLine(stringResource(label), totals ?: TaVideoTotals(), metricSizes)
        }
        val checking = unavailable?.checking ?: 0
        (unavailable?.totals ?: videos.inactive)
            ?.takeIf { it.count > 0 || checking > 0 }
            ?.let { totals ->
                if (checking > 0) {
                    StatLine(
                        label = stringResource(CoreR.string.ta_unavailable),
                        detail =
                            stringResource(
                                CoreR.string.ta_unavailable_checking,
                                formatNumber(checking.toLong()),
                            ),
                        value = formatNumber(totals.count),
                    )
                } else {
                    TaTotalsLine(
                        stringResource(
                            if (unavailable != null) CoreR.string.ta_unavailable
                            else CoreR.string.ta_stats_removed
                        ),
                        totals,
                        metricSizes,
                    )
                }
            }
    }
}

@Composable
private fun TaTotalsLine(label: String, totals: TaVideoTotals, metricSizes: Boolean) {
    StatLine(
        label = label,
        detail =
            if (totals.count > 0) {
                formatSize(totals.mediaSize, metricSizes) + " · " + formatPlaytime(totals.duration)
            } else {
                null
            },
        value = formatNumber(totals.count),
    )
}

@Composable
private fun TaLibraryCard(channels: TaCountStats?, playlists: TaCountStats?) {
    TaStatsCard(title = stringResource(CoreR.string.ta_stats_library)) {
        channels?.let {
            StatLine(
                label = stringResource(CoreR.string.ta_stats_channels),
                detail =
                    stringResource(CoreR.string.ta_stats_subscribed, formatNumber(it.subscribed)),
                value = formatNumber(it.total),
            )
        }
        playlists?.let {
            StatLine(
                label = stringResource(CoreR.string.ta_playlists),
                detail =
                    stringResource(CoreR.string.ta_stats_subscribed, formatNumber(it.subscribed)),
                value = formatNumber(it.total),
            )
        }
    }
}

/** The download queue, and how many videos came in on each of the last days. */
@Composable
private fun TaDownloadsStatsCard(
    downloads: TaDownloadStats?,
    history: List<TaDownloadDay>?,
    metricSizes: Boolean,
) {
    TaStatsCard(title = stringResource(CoreR.string.ta_stats_downloads)) {
        downloads?.let {
            StatLine(
                label = stringResource(CoreR.string.ta_stats_queue),
                detail =
                    if (it.pending > 0) {
                        stringResource(
                            CoreR.string.ta_stats_queue_detail,
                            formatNumber(it.pendingVideos),
                            formatNumber(it.pendingShorts),
                            formatNumber(it.pendingStreams),
                        )
                    } else {
                        null
                    },
                value = formatNumber(it.pending),
            )
            if (it.ignore > 0) {
                StatLine(
                    label = stringResource(CoreR.string.ta_stats_ignored),
                    value = formatNumber(it.ignore),
                )
            }
        }
        // The server has no history when nothing came in lately
        val days = history.orEmpty()
        StatLine(
            label = stringResource(CoreR.string.ta_stats_history),
            detail =
                if (days.isNotEmpty()) formatSize(days.sumOf { it.mediaSize }, metricSizes)
                else null,
            value = formatNumber(days.sumOf { it.count }),
        )
        TaDownloadChart(days)
    }
}

/** A bar for each of the last eight days, today on the right. */
@Composable
private fun TaDownloadChart(history: List<TaDownloadDay>) {
    val today = LocalDate.now()
    val days = (7 downTo 0).map { today.minusDays(it.toLong()) }
    val counts = history.associate { it.date to it.count }
    val values = days.map { counts[it.toString()] ?: 0L }
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val barHeight = 64.dp

    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.fillMaxWidth().padding(top = MaterialTheme.spacings.small),
    ) {
        days.forEachIndexed { index, day ->
            val value = values[index]
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = if (value > 0) formatNumber(value) else "",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
                Box(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(if (value > 0) barHeight * (value.toFloat() / max) else 2.dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                if (value > 0) MaterialTheme.colorScheme.inversePrimary
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                )
                Text(
                    text =
                        if (day == today) stringResource(CoreR.string.ta_stats_today)
                        else day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** The ten biggest channels by videos, playing time or storage. Tapping one opens it. */
@Composable
private fun TaBiggestChannelsCard(
    biggest: Map<TaBiggestOrder, List<TaBiggestChannel>>,
    metricSizes: Boolean,
    onChannelClick: (channelId: String) -> Unit,
) {
    var order by rememberSaveable {
        mutableStateOf(biggest.keys.firstOrNull() ?: TaBiggestOrder.VIDEOS)
    }
    TaStatsCard(title = stringResource(CoreR.string.ta_stats_biggest)) {
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            TaBiggestOrder.entries
                .filter { it in biggest }
                .forEach { entry ->
                    FilterChip(
                        selected = order == entry,
                        onClick = { order = entry },
                        label = { Text(stringResource(entry.label())) },
                    )
                }
        }
        val channels = biggest[order].orEmpty()
        if (channels.isEmpty()) {
            Text(
                text = stringResource(CoreR.string.ta_stats_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = MaterialTheme.spacings.small),
            )
        }
        val max = (channels.maxOfOrNull { it.value(order) } ?: 0L).coerceAtLeast(1L)
        channels.forEachIndexed { index, channel ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onChannelClick(channel.id) }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(28.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                        Text(
                            text = channel.valueText(order, metricSizes),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    StatBar(
                        fraction = channel.value(order).toFloat() / max,
                        color = MaterialTheme.colorScheme.inversePrimary,
                        trackColor = Color.Transparent,
                        height = 4.dp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

private fun TaBiggestOrder.label(): Int =
    when (this) {
        TaBiggestOrder.VIDEOS -> CoreR.string.ta_stats_by_videos
        TaBiggestOrder.DURATION -> CoreR.string.ta_stats_by_playtime
        TaBiggestOrder.SIZE -> CoreR.string.ta_stats_by_storage
    }

private fun TaBiggestChannel.value(order: TaBiggestOrder): Long =
    when (order) {
        TaBiggestOrder.VIDEOS -> count
        TaBiggestOrder.DURATION -> duration
        TaBiggestOrder.SIZE -> mediaSize
    }

private fun TaBiggestChannel.valueText(order: TaBiggestOrder, metricSizes: Boolean): String =
    when (order) {
        TaBiggestOrder.VIDEOS -> formatNumber(count)
        TaBiggestOrder.DURATION -> formatPlaytime(duration)
        TaBiggestOrder.SIZE -> formatSize(mediaSize, metricSizes)
    }

/** A card of stats with a title. */
@Composable
private fun TaStatsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = MaterialTheme.spacings.small),
            )
            content()
        }
    }
}

@Composable
internal fun videoCount(count: Long): String =
    pluralStringResource(
        CoreR.plurals.ta_video_count,
        count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        formatNumber(count),
    )
