package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.WatchHistoryEntry
import dev.jdtech.jellyfin.film.presentation.tube.WatchHistoryViewModel
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.ItemPoster
import dev.jdtech.jellyfin.presentation.jrwi.JrwiImage
import dev.jdtech.jellyfin.presentation.theme.spacings
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * What was watched each day, from the coordinator: a day picked from those it keeps (today first),
 * and what was played that day in the order first played, from TubeArchivist, JRWI and Jellyfin
 * alike, each with when it was first played and on which device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchHistoryScreen(
    onVideoClick: (youtubeId: String) -> Unit,
    onJrwiClick: (itemId: Long) -> Unit,
    onJellyfinClick: (FindroidItem) -> Unit,
    navigateBack: () -> Unit,
    viewModel: WatchHistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(CoreR.string.watch_history)) },
                navigationIcon = {
                    IconButton(onClick = navigateBack) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = null,
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
            )
        },
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            if (state.days.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = MaterialTheme.spacings.medium),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                ) {
                    items(state.days, key = { it }) { day ->
                        FilterChip(
                            selected = day == state.date,
                            onClick = { viewModel.load(day) },
                            label = { Text(dayLabel(day, state.days.firstOrNull())) },
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    state.unavailable ->
                        CenteredText(stringResource(CoreR.string.watch_history_unavailable))
                    state.loading && state.entries.isEmpty() ->
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.error != null && state.entries.isEmpty() ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier =
                                Modifier.align(Alignment.Center)
                                    .padding(MaterialTheme.spacings.default),
                        ) {
                            Text(
                                text = state.error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                            )
                            TextButton(onClick = viewModel::retry) {
                                Text(stringResource(CoreR.string.retry))
                            }
                        }
                    state.entries.isEmpty() ->
                        CenteredText(stringResource(CoreR.string.watch_history_none))
                    else ->
                        LazyColumn(
                            contentPadding =
                                PaddingValues(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                            verticalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.small),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(state.entries, key = { index, _ -> index }) { _, entry ->
                                WatchHistoryRow(
                                    entry = entry,
                                    onClick = {
                                        when (entry) {
                                            is WatchHistoryEntry.Ta -> onVideoClick(entry.youtubeId)
                                            is WatchHistoryEntry.Jrwi -> onJrwiClick(entry.itemId)
                                            is WatchHistoryEntry.Jellyfin ->
                                                entry.item?.let(onJellyfinClick)
                                        }
                                    },
                                )
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun CenteredText(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(MaterialTheme.spacings.default)) {
        Text(text = text, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center))
    }
}

/** One thing played: its picture, its title, where it's from, and when and where first played. */
@Composable
private fun WatchHistoryRow(entry: WatchHistoryEntry, onClick: () -> Unit) {
    val title: String
    val source: String
    when (entry) {
        is WatchHistoryEntry.Ta -> {
            title = entry.video?.title ?: entry.youtubeId
            source = entry.video?.channel?.name ?: stringResource(CoreR.string.watch_history_ta)
        }
        is WatchHistoryEntry.Jrwi -> {
            title = entry.item?.title?.takeIf { it.isNotBlank() } ?: "#${entry.itemId}"
            source = stringResource(CoreR.string.watch_history_jrwi)
        }
        is WatchHistoryEntry.Jellyfin -> {
            val item = entry.item
            title = item?.name ?: entry.itemId
            source =
                (item as? FindroidEpisode)?.seriesName
                    ?: stringResource(CoreR.string.watch_history_jellyfin)
        }
    }
    val time = entry.firstPlayed?.let(::clockTime)
    val detail =
        listOfNotNull(
                time?.let { stringResource(CoreR.string.watch_history_first_played, it) },
                entry.device,
            )
            .joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
                .padding(vertical = 4.dp),
    ) {
        val picture = Modifier.width(128.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small)
        when (entry) {
            is WatchHistoryEntry.Ta -> TaImage(path = entry.video?.thumbUrl, modifier = picture)
            is WatchHistoryEntry.Jrwi -> JrwiImage(path = entry.item?.thumbnail, modifier = picture)
            is WatchHistoryEntry.Jellyfin ->
                entry.item?.let { ItemPoster(it, Direction.HORIZONTAL, picture) } ?: Box(picture)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = source,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "Today" for the newest day kept, "Yesterday" for the day before, else the date. */
@Composable
private fun dayLabel(day: String, newest: String?): String {
    val date =
        try {
            LocalDate.parse(day)
        } catch (e: Exception) {
            return day
        }
    val today = newest?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
    return when (date) {
        LocalDate.now() -> stringResource(CoreR.string.watch_history_today)
        LocalDate.now().minusDays(1) -> stringResource(CoreR.string.watch_history_yesterday)
        else ->
            if (date.year == today.year) date.format(DateTimeFormatter.ofPattern("EEE d MMM"))
            else date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

/** The phone's clock time of [time], as the phone writes times. */
private fun clockTime(time: OffsetDateTime): String =
    time
        .atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
