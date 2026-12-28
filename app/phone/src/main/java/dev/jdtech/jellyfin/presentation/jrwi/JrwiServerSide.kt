package dev.jdtech.jellyfin.presentation.jrwi

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiServerViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiStatsViewModel
import dev.jdtech.jellyfin.presentation.components.heroBleed
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.TA_CARD_MIN_WIDTH
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The server side of JRWI Home: the archive's numbers, as TubeArchivist's stats on its Home's
 * server side. What the archiver is doing, its controls and the posts it couldn't fully save are on
 * the server side of JRWI's Downloads. While it's shown, the status is read every few seconds
 * during a check, and once a minute otherwise, for the numbers to follow it. The numbers are loaded
 * once while the app runs, and again on a pull or once a check has finished.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JrwiServerContent(
    onShowClick: (String) -> Unit,
    onItemClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: JrwiServerViewModel = hiltViewModel(),
    statsViewModel: JrwiStatsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats by statsViewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    FollowArchiver(viewModel, details = false, onShown = statsViewModel::onShown)
    // The numbers again once a check has finished
    LaunchedEffect(state.status?.running, state.status?.lastCheckFinished) {
        state.status?.let { statsViewModel.onStatus(it.running, it.lastCheckFinished) }
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, jrwiMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    PullToRefreshBox(
        isRefreshing = stats.loading && stats.stats != null,
        onRefresh = {
            statsViewModel.refresh()
            scope.launch { viewModel.refresh(force = true) }
        },
        modifier = modifier,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
            contentPadding = PaddingValues(MaterialTheme.spacings.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            modifier = Modifier.fillMaxSize(),
        ) {
            jrwiWideItem("hero") {
                JrwiStatsHero(
                    stats = stats.stats,
                    status = state.status,
                    modifier =
                        Modifier.heroBleed(
                            horizontal = MaterialTheme.spacings.medium,
                            top = MaterialTheme.spacings.medium,
                        ),
                )
            }
            state.error?.let { error ->
                jrwiWideItem("error") {
                    Text(text = error, color = MaterialTheme.colorScheme.error)
                }
            }
            val numbers = stats.stats
            when {
                numbers != null ->
                    jrwiStatsCards(
                        stats = numbers,
                        status = state.status,
                        onShowClick = onShowClick,
                        onItemClick = onItemClick,
                    )
                stats.error != null ->
                    jrwiWideItem("stats_error") {
                        Column {
                            Text(
                                text = stats.error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = { statsViewModel.refresh() }) {
                                Text(stringResource(CoreR.string.retry))
                            }
                        }
                    }
                else ->
                    jrwiWideItem("stats_loading") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
            }
        }
    }
}

/**
 * Follows the archiver's status while a page shows it: from its stream where it has one (v0.34),
 * and otherwise by asking every few seconds while a check or work in the background runs, to follow
 * it, and once a minute while the archiver waits, to see a check start. A check started from the
 * page is followed from then on. [onShown] runs each time the page shows. With [details], the
 * page's problems, events and podcast feed too, once a check has finished.
 */
@Composable
internal fun FollowArchiver(
    viewModel: JrwiServerViewModel,
    details: Boolean,
    onShown: () -> Unit = {},
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val shown by rememberUpdatedState(onShown)
    LaunchedEffect(lifecycle, viewModel, details) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            shown()
            // Read at once, whatever the stream does, and again within seconds until that worked,
            // as the phone's network can take a moment when the app is opened again
            val opened = launch {
                var quick = true
                while (!viewModel.refresh(details = details, quick = quick)) {
                    quick = false
                    delay(SERVER_RETRY_MILLIS)
                }
            }
            // The archiver's stream while it has one, which says when anything changes; this
            // returns without it, or once it's been lost a while, to ask as before
            viewModel.followStream(details)
            if (opened.isCompleted) viewModel.refresh(details = details) else opened.join()
            // Every few seconds too while the archiver times transcripts, which reports how far
            // it has got every few seconds
            viewModel.state
                .map { it.status?.running == true || it.status?.background != null }
                .distinctUntilChanged()
                .collectLatest { running ->
                    while (true) {
                        delay(if (running) SERVER_REFRESH_MILLIS else SERVER_IDLE_REFRESH_MILLIS)
                        viewModel.refresh(details = details)
                    }
                }
        }
    }
}

internal const val SERVER_REFRESH_MILLIS = 5_000L
private const val SERVER_RETRY_MILLIS = 3_000L
internal const val SERVER_IDLE_REFRESH_MILLIS = 60_000L
