package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaSearchViewModel
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.film.SideBySide
import dev.jdtech.jellyfin.presentation.film.VideoDownloadRow
import dev.jdtech.jellyfin.presentation.film.bytesOnPhone
import dev.jdtech.jellyfin.presentation.film.components.DeleteDownloadDialog
import dev.jdtech.jellyfin.presentation.film.components.FoldingRows
import dev.jdtech.jellyfin.presentation.film.components.GroupFold
import dev.jdtech.jellyfin.presentation.film.components.rememberGroupFolds
import dev.jdtech.jellyfin.presentation.film.downloadsInARow
import dev.jdtech.jellyfin.presentation.film.downloadsOnScreen
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.tubearchivist.TaDownload

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaSearchScreen(
    onVideoClick: (videoId: String) -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
    navigateBack: () -> Unit,
    viewModel: TaSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    // The field keeps what's typed itself: from the state it comes back a moment later, which mixes
    // up letters typed or deleted quickly
    var typed by remember { mutableStateOf(state.query) }
    val focusRequester = remember { FocusRequester() }
    val grid = rememberLazyGridState()
    val folds = rememberGroupFolds(grid)
    var deleting by remember { mutableStateOf<TaDownload?>(null) }

    LaunchedEffect(Unit) { if (state.query.isEmpty()) focusRequester.requestFocus() }
    LoadMoreEffect(grid) { viewModel.loadMore() }
    // Another search starts at its top; coming back to the same one finds it where it was left
    var shownFor by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(state.resultsFor) {
        if (shownFor != state.resultsFor) {
            shownFor = state.resultsFor
            grid.scrollToItem(0)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    TextField(
                        value = typed,
                        onValueChange = {
                            typed = it
                            viewModel.onQueryChange(it)
                        },
                        placeholder = {
                            Text(
                                stringResource(
                                    if (LocalOfflineMode.current) CoreR.string.search_hint_phone
                                    else CoreR.string.ta_search_hint
                                )
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    )
                },
                navigationIcon = { BackButton(onClick = navigateBack) },
                windowInsets = TopBarInsets,
            )
        },
        contentWindowInsets = TopBarInsets,
    ) { innerPadding ->
        BoxWithConstraints(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            val results = state.results
            when {
                state.loading && results == null ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error != null ->
                    Text(
                        text = state.error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        modifier =
                            Modifier.align(Alignment.Center)
                                .padding(MaterialTheme.spacings.default),
                    )
                results == null -> Unit
                results.isEmpty ->
                    Text(
                        text = stringResource(CoreR.string.ta_no_results),
                        modifier = Modifier.align(Alignment.Center),
                    )
                else -> {
                    val spacing = MaterialTheme.spacings.medium
                    val rowSize = downloadsInARow(maxWidth - spacing * 2)
                    val fitting = downloadsOnScreen(maxHeight, rowSize)
                    LazyVerticalGrid(
                        state = grid,
                        columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
                        modifier = Modifier.fillMaxSize().nestedScroll(folds.scrolling),
                        contentPadding = PaddingValues(spacing),
                        horizontalArrangement = Arrangement.spacedBy(spacing),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    ) {
                        if (results.channels.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "channels") {
                                LazyRow(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(MaterialTheme.spacings.small)
                                ) {
                                    items(results.channels, key = { it.id }) { channel ->
                                        TaChannelItem(
                                            channel = channel,
                                            onClick = { onChannelClick(channel.id) },
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (downloads.isNotEmpty()) {
                            // Folded again once it's of other channels
                            val key = "downloads " + results.withDownloads.sorted().joinToString()
                            item(span = { GridItemSpan(maxLineSpan) }, key = key) {
                                val atFirst = rowSize * DOWNLOAD_ROWS_AT_FIRST
                                FoundDownloads(
                                    downloads = downloads,
                                    fold = folds[key],
                                    rowSize = rowSize,
                                    atFirst = atFirst,
                                    onToggle = {
                                        folds.toggle(key, downloads.size - atFirst, fitting)
                                    },
                                    onClick = { onVideoClick(it.video.youtubeId) },
                                    onDelete = { deleting = it },
                                )
                            }
                        }
                        if (results.playlists.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "playlists_title") {
                                TaSectionTitle(stringResource(CoreR.string.ta_playlists))
                            }
                            items(results.playlists, key = { "p" + it.id }) { playlist ->
                                TaPlaylistCard(
                                    playlist = playlist,
                                    onClick = { onPlaylistClick(playlist.id) },
                                )
                            }
                        }
                        if (videos.items.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "videos_title") {
                                TaSectionTitle(stringResource(CoreR.string.ta_videos))
                            }
                            items(videos.items, key = { "v" + it.youtubeId }) { video ->
                                TaVideoCard(
                                    video = video,
                                    onClick = { onVideoClick(video.youtubeId) },
                                )
                            }
                            if (videos.loading || videos.error != null) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                    TaListFooter(state = videos, onRetry = viewModel::loadMore)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { download ->
        DeleteDownloadDialog(
            onDelete = {
                viewModel.delete(download.episode.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

/**
 * What's on the phone of the channels that were found, in rows as on Downloads (mockup A): the
 * newest few, and the rest under a line that opens them.
 */
@Composable
private fun FoundDownloads(
    downloads: List<TaDownload>,
    fold: GroupFold,
    rowSize: Int,
    atFirst: Int,
    onToggle: () -> Unit,
    onClick: (TaDownload) -> Unit,
    onDelete: (TaDownload) -> Unit,
) {
    val context = LocalContext.current
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            modifier = Modifier.semantics(mergeDescendants = true) { heading() },
        ) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_smartphone),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            TaSectionTitle(stringResource(CoreR.string.downloads_on_phone))
            Text(
                text =
                    "· " +
                        pluralStringResource(
                            CoreR.plurals.ta_video_count,
                            downloads.size,
                            formatNumber(downloads.size.toLong()),
                        ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FoldingRows(
            fold = fold,
            count = downloads.size,
            atFirst = atFirst,
            onToggle = onToggle,
            inset = 0.dp,
        ) { shown ->
            SideBySide(downloads.slice(shown), rowSize) { download, row ->
                val item = download.episode
                val size = item.bytesOnPhone().takeIf { it > 0 }?.let { context.phoneSize(it) }
                VideoDownloadRow(
                    item = item,
                    title = item.name,
                    size = listOfNotNull(download.video.channel?.name, size).joinToString(" · "),
                    length =
                        item.runtimeTicks
                            .takeIf { it > 0 }
                            ?.let { formatPlaytime((it / TICKS_PER_SECOND).toLong()) },
                    onClick = { onClick(download) },
                    onDelete = { onDelete(download) },
                    modifier = row,
                    inset = 0.dp,
                )
            }
        }
    }
}

/** How many rows of downloads show before the rest is opened. */
private const val DOWNLOAD_ROWS_AT_FIRST = 3
