package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsScope
import dev.jdtech.jellyfin.film.presentation.tube.TaQueueViewModel
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.components.Sides
import dev.jdtech.jellyfin.presentation.film.DownloadsScreen
import dev.jdtech.jellyfin.presentation.film.components.TabTopBar
import dev.jdtech.jellyfin.presentation.theme.ServerSideTheme
import dev.jdtech.jellyfin.presentation.theme.sideTopBarColor
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import java.util.UUID

/**
 * Downloads with TubeArchivist: the downloads on this phone and the download queue on the server,
 * side by side under one top bar, like the other pages with a phone and a server side.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaDownloadsScreen(
    onItemClick: (FindroidItem) -> Unit,
    /** Opens a video of the server's queue that's on the server after all. */
    onVideoClick: (videoId: String) -> Unit,
    /** Opens a channel's page, one of Jellyfin's own shows', or a JRWI show's. */
    onChannelClick: (channelId: String) -> Unit,
    onShowClick: (showId: UUID) -> Unit,
    onJrwiShowClick: (showId: String) -> Unit,
    /** Opens the page of a JRWI episode whose audio is on the phone, or of a post kept on it. */
    onJrwiItemClick: (itemId: Long) -> Unit,
    /** The phone and server sides, which the main pager turns. */
    sides: Sides,
    /** Which downloads on the phone it lists: without JRWI's when JRWI has its own mode. */
    downloadsScope: DownloadsScope,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val queue: TaQueueViewModel = hiltViewModel()
    // Up to date each time the server side is turned to
    LaunchedEffect(sides.onServer) { if (sides.onServer) queue.refresh() }

    ServerSideTheme(sides) {
        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                Surface(color = sideTopBarColor()) {
                    TabTopBar(
                        title = stringResource(CoreR.string.title_download),
                        // The queue's options are a row over it, so the bar has the room
                        actions = {
                            TaSideSwitch(
                                sides = sides,
                                showLabel = false,
                            )
                        },
                        barKey = sides.onServer,
                        modifier =
                            Modifier.windowInsetsPadding(TopBarInsets)
                                .padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                    )
                }
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            TaSidePager(
                sides = sides,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    DownloadsScreen(
                        onItemClick = onItemClick,
                        onJrwiItemClick = onJrwiItemClick,
                        onChannelClick = onChannelClick,
                        onShowClick = onShowClick,
                        onJrwiShowClick = onJrwiShowClick,
                        scope = downloadsScope,
                    )
                },
                server = {
                    TaQueueScreen(onVideoClick = onVideoClick, onChannelClick = onChannelClick)
                },
            )
        }
    }
}
