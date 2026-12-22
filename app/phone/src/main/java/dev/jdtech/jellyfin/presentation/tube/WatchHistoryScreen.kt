package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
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
            if (!state.unavailable) {
                WatchHistoryDays(
                    shown = state.date,
                    kept = state.days,
                    onPick = { viewModel.load(it) },
                )
            }
            if (state.unavailable) {
                Box(modifier = Modifier.fillMaxSize()) {
                    CenteredText(stringResource(CoreR.string.watch_history_unavailable))
                }
                return@Column
            }
            // The days, newest first, to swipe between as between the chips: the three the chips
            // name, every day the coordinator keeps, and a day picked from the calendar
            val today = LocalDate.now()
            val shown = state.date ?: today.toString()
            val pages =
                remember(state.days, shown) {
                    (listOf(today, today.minusDays(1), today.minusDays(2)).map { it.toString() } +
                            state.days +
                            shown)
                        .distinct()
                        .sortedDescending()
                }
            val pagerState =
                rememberPagerState(initialPage = pages.indexOf(shown).coerceAtLeast(0)) {
                    pages.size
                }
            val currentPages by rememberUpdatedState(pages)
            val currentShown by rememberUpdatedState(shown)
            // A chip, the calendar or new days kept: to the day shown, at once when the days
            // changed under the pager, else sliding
            LaunchedEffect(pages, shown) {
                val index = pages.indexOf(shown)
                if (index < 0 || index == pagerState.currentPage) return@LaunchedEffect
                if (pagerState.isScrollInProgress) return@LaunchedEffect
                if (pagerState.settledPage == pagerState.currentPage) {
                    pagerState.animateScrollToPage(index)
                } else {
                    pagerState.scrollToPage(index)
                }
            }
            // A swipe: the day it settles on is read
            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.settledPage }
                    .collect { page ->
                        val day = currentPages.getOrNull(page) ?: return@collect
                        if (day != currentShown) viewModel.load(day)
                    }
            }
            HorizontalPager(
                state = pagerState,
                key = { pages[it] },
                beyondViewportPageCount = 0,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val day = pages[page]
                val current = day == shown
                WatchHistoryDay(
                    entries = if (current) state.entries else state.byDay[day].orEmpty(),
                    loading = !current || state.loading,
                    error = if (current) state.error else null,
                    onRetry = viewModel::retry,
                    onClick = { entry ->
                        when (entry) {
                            is WatchHistoryEntry.Ta -> onVideoClick(entry.youtubeId)
                            is WatchHistoryEntry.Jrwi -> onJrwiClick(entry.itemId)
                            is WatchHistoryEntry.Jellyfin -> entry.item?.let(onJellyfinClick)
                        }
                    },
                )
            }
        }
    }
}

/** One day's watch history, a page of the pager. */
@Composable
private fun WatchHistoryDay(
    entries: List<WatchHistoryEntry>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onClick: (WatchHistoryEntry) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        when {
            loading && entries.isEmpty() ->
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            error != null && entries.isEmpty() ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier.align(Alignment.Center).padding(MaterialTheme.spacings.default),
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(CoreR.string.retry)) }
                }
            entries.isEmpty() -> CenteredText(stringResource(CoreR.string.watch_history_none))
            else ->
                LazyColumn(
                    contentPadding =
                        PaddingValues(
                            horizontal = MaterialTheme.spacings.medium,
                            vertical = MaterialTheme.spacings.small,
                        ),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(entries, key = { index, _ -> index }) { _, entry ->
                        WatchHistoryRow(entry = entry, onClick = { onClick(entry) })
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

/**
 * The days to pick from: Today, Yesterday and the day before as chips, a chip for another day while
 * it's shown, and a calendar for any day the coordinator keeps something for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchHistoryDays(shown: String?, kept: List<String>, onPick: (String) -> Unit) {
    val today = LocalDate.now()
    val quick = listOf(today, today.minusDays(1), today.minusDays(2))
    val selected = shown?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
    var picking by remember { mutableStateOf(false) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier =
            Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.spacings.medium),
    ) {
        quick.forEach { day ->
            FilterChip(
                selected = day == selected,
                onClick = { onPick(day.toString()) },
                label = { Text(dayLabel(day, today)) },
            )
        }
        // A day picked from the calendar, while it's the one shown
        if (selected !in quick) {
            FilterChip(selected = true, onClick = {}, label = { Text(dayLabel(selected, today)) })
        }
        // Only the calendar's icon, so the four fit across a phone
        AssistChip(
            onClick = { picking = true },
            label = {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_calendar),
                    contentDescription = stringResource(CoreR.string.watch_history_pick_day),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(AssistChipDefaults.IconSize),
                )
            },
        )
    }
    if (picking) {
        // Only days the coordinator keeps something for, and today
        val days =
            remember(kept) {
                kept.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
            }
        val pickerState =
            rememberDatePickerState(
                initialSelectedDateMillis =
                    selected.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                selectableDates =
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                            val day =
                                Instant.ofEpochMilli(utcTimeMillis)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate()
                            return day == today || day in days
                        }

                        override fun isSelectableYear(year: Int): Boolean = year <= today.year
                    },
            )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picking = false
                        pickerState.selectedDateMillis?.let { millis ->
                            onPick(
                                Instant.ofEpochMilli(millis)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate()
                                    .toString()
                            )
                        }
                    }
                ) {
                    Text(stringResource(CoreR.string.watch_history_show_day))
                }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) {
                    Text(stringResource(CoreR.string.cancel))
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** "Today", "Yesterday", else the date, with its year when it isn't this one. */
@Composable
private fun dayLabel(date: LocalDate, today: LocalDate): String =
    when (date) {
        today -> stringResource(CoreR.string.watch_history_today)
        today.minusDays(1) -> stringResource(CoreR.string.watch_history_yesterday)
        else ->
            if (date.year == today.year) date.format(DateTimeFormatter.ofPattern("EEE d MMM"))
            else date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }

/** The phone's clock time of [time], as the phone writes times. */
private fun clockTime(time: OffsetDateTime): String =
    time
        .atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
