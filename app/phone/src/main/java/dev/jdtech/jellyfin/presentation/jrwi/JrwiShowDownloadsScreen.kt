package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsScope
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadsViewModel
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.GridCellsAdaptiveWithMinColumns
import kotlinx.coroutines.launch

/**
 * One show's downloads, opened from its tile on JRWI's Downloads: the episodes, Rolleds and other
 * posts of the show that are on the phone, in the tabs the show's own page has (a page per season
 * where it has one), leaving out tabs with nothing downloaded. It closes once the show has nothing
 * left on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiShowDownloadsScreen(
    showName: String,
    onItemClick: (FindroidItem) -> Unit,
    onJrwiItemClick: (Long) -> Unit,
    navigateBack: () -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel(),
    jrwiViewModel: JrwiDownloadsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val entries by jrwiViewModel.entries.collectAsStateWithLifecycle()
    val videoWatch by jrwiViewModel.videoWatch.collectAsStateWithLifecycle()
    val fromTa by jrwiViewModel.tubeArchivist.collectAsStateWithLifecycle()
    val videoItems by jrwiViewModel.videoItems.collectAsStateWithLifecycle()
    val keptShows by jrwiViewModel.keptShows.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.setScope(DownloadsScope.JRWI)
        viewModel.loadItems()
    }
    LifecycleResumeEffect(Unit) {
        jrwiViewModel.loadWatch()
        onPauseOrDispose {}
    }

    val other = stringResource(CoreR.string.jrwi_downloads_other)
    val otherTab = stringResource(CoreR.string.jrwi_downloads_other_tab)
    val show =
        remember(state.sections, entries, videoWatch, fromTa, videoItems, other, showName) {
            jrwiDownloadsByShow(state.sections, entries, other, videoWatch, fromTa, videoItems)
                .firstOrNull { it.name == showName }
        }
    val kept = show?.showId?.let { keptShows[it] }
    val pages =
        remember(show, kept, otherTab) {
            show?.let { jrwiDownloadPages(it.cards, kept?.show, otherTab) }.orEmpty()
        }

    // Gone once its last download is removed, not while the downloads are still being read
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(show == null) { if (show != null) seen = true else if (seen) navigateBack() }

    JrwiTheme {
        JrwiScaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = showName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            show?.let {
                                Text(
                                    text =
                                        pluralStringResource(
                                            CoreR.plurals.jrwi_downloaded_count,
                                            it.cards.size,
                                            it.cards.size,
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JrwiColors.Muted,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = navigateBack) {
                            Icon(
                                painterResource(CoreR.drawable.ic_arrow_left),
                                contentDescription = null,
                            )
                        }
                    },
                    windowInsets = TOP_BAR_INSETS,
                    colors = jrwiTopBarColors(),
                )
            },
            contentWindowInsets = TOP_BAR_INSETS,
        ) { innerPadding ->
            Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                if (pages.isEmpty()) return@Column
                val pager = rememberPagerState { pages.size }
                val scope = rememberCoroutineScope()
                if (pages.size > 1) {
                    JrwiShowTabs(
                        tabs = pages.map { it.first },
                        selected = pager.currentPage.coerceIn(0, pages.lastIndex),
                        onSelect = { scope.launch { pager.animateScrollToPage(it) } },
                    )
                }
                HorizontalPager(
                    state = pager,
                    key = { page -> pages.getOrNull(page)?.first?.key ?: page },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val cards = pages.getOrNull(page)?.second.orEmpty()
                    LazyVerticalGrid(
                        columns = GridCellsAdaptiveWithMinColumns(minSize = 160.dp, minColumns = 2),
                        contentPadding = PaddingValues(MaterialTheme.spacings.default),
                        horizontalArrangement =
                            Arrangement.spacedBy(MaterialTheme.spacings.default),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        jrwiDownloadCards(
                            cards = cards,
                            onVideoClick = { item ->
                                // TubeArchivist's copy of an episode opens on the episode's page
                                val copy = fromTa[item.id.toString()]
                                if (copy != null) onJrwiItemClick(copy.itemId)
                                else onItemClick(item)
                            },
                            onAudioClick = onJrwiItemClick,
                            onAudioRemove = jrwiViewModel::remove,
                        )
                    }
                }
            }
        }
    }
}
