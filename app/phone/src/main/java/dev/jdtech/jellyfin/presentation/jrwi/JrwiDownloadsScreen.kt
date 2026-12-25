package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsScope
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.film.DownloadsScreen
import dev.jdtech.jellyfin.presentation.film.components.TabTopBar
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.TaSidePager
import dev.jdtech.jellyfin.presentation.tube.TaSideSwitch
import dev.jdtech.jellyfin.presentation.tube.onServerSide
import dev.jdtech.jellyfin.presentation.tube.switchSide
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets

/**
 * JRWI mode's Downloads: the JRWI episodes and posts on the phone, and on the server side the
 * archiver at work, as its admin page has it, side by side under one bar as TubeArchivist's
 * Downloads has the phone's and the server's queue. The bar takes the server side's purple along
 * with a swipe, as Home's does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiDownloadsScreen(
    onItemClick: (FindroidItem) -> Unit,
    /** Opens the page of an episode or post of the archive. */
    onJrwiItemClick: (Long) -> Unit,
    /** The phone and server sides, which the main pager turns. */
    sides: PagerState,
) {
    val scope = rememberCoroutineScope()
    JrwiTheme {
        JrwiScaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                JrwiSideTheme(sides = sides, serverFirst = false) {
                    // As tall as Home's header, so the bar stays put between the tabs
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        TabTopBar(
                            title = stringResource(CoreR.string.title_download),
                            // The archiver's admin page is at the Status card's top right
                            actions = {
                                TaSideSwitch(
                                    onServer = sides.onServerSide,
                                    onToggle = { sides.switchSide(scope) },
                                    showLabel = false,
                                )
                            },
                            barKey = sides.onServerSide,
                            modifier =
                                Modifier.windowInsetsPadding(TopBarInsets)
                                    .padding(
                                        horizontal = MaterialTheme.spacings.medium,
                                        vertical = MaterialTheme.spacings.small,
                                    ),
                        )
                    }
                }
            },
            contentWindowInsets = WindowInsets(0),
        ) { innerPadding ->
            TaSidePager(
                state = sides,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    DownloadsScreen(
                        onItemClick = onItemClick,
                        onJrwiItemClick = onJrwiItemClick,
                        scope = DownloadsScope.JRWI,
                        // Apart from TubeArchivist's, which lists the others
                        viewModel = hiltViewModel(key = "jrwiDownloads"),
                    )
                },
                server = {
                    // Only while it's shown, so the archiver is asked only then
                    JrwiSheetTheme {
                        Box(
                            modifier =
                                Modifier.fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background)
                        ) {
                            JrwiArchiverContent(
                                onItemClick = onJrwiItemClick,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                },
            )
        }
    }
}
