package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaPlaylistDownloadResult
import dev.jdtech.jellyfin.film.presentation.tube.TaPlaylistPhoneStatus
import dev.jdtech.jellyfin.film.presentation.tube.TaPlaylistViewModel
import dev.jdtech.jellyfin.presentation.theme.ServerSideTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.utils.ObserveAsEvents

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaPlaylistScreen(
    playlistId: String,
    onVideoClick: (videoId: String) -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    navigateBack: () -> Unit,
    viewModel: TaPlaylistViewModel = hiltViewModel(),
) {
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val phoneStatus by viewModel.phoneStatus.collectAsStateWithLifecycle()

    // Downloads may have finished or been deleted while away, and videos taken out of the
    // playlist or put in it, such as on a video's page
    LifecycleResumeEffect(Unit) {
        viewModel.checkPhoneStatus()
        viewModel.reload()
        onPauseOrDispose {}
    }
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }
    var confirmDownload by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    ObserveAsEvents(viewModel.downloadResults) { result ->
        Toast.makeText(context, playlistDownloadText(context, result), Toast.LENGTH_LONG).show()
    }

    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }

    LaunchedEffect(playlistId) { viewModel.load(playlistId) }

    val gridState = rememberLazyGridState()
    LoadMoreEffect(gridState) { viewModel.loadMore() }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    // The playlist and its settings on the server, to swipe between
    val scope = rememberCoroutineScope()
    val sides = rememberSidePagerState()

    ServerSideTheme(pagerState = sides) {
        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = {
                        TaSideTitle(
                            title = playlist?.name.orEmpty(),
                            onServer = sides.onServerSide,
                            onToggle = { sides.switchSide(scope) },
                            localIcon = CoreR.drawable.ic_list_video,
                            localLabel = stringResource(CoreR.string.ta_side_playlist),
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = navigateBack) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_arrow_left),
                                contentDescription = null,
                            )
                        }
                    },
                    actions = { TaOpenInWebButton(path = "/playlist/$playlistId") },
                    windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
                    scrollBehavior = scrollBehavior,
                )
            },
            contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        ) { innerPadding ->
            TaSidePager(
                state = sides,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = TA_CARD_MIN_WIDTH),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                            Column {
                                error?.let {
                                    Text(text = it, color = MaterialTheme.colorScheme.error)
                                }
                                playlist?.let { playlist ->
                                    playlist.channelName?.let { channelName ->
                                        Text(
                                            text = channelName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier =
                                                Modifier.clickable(
                                                    enabled = playlist.channelId != null
                                                ) {
                                                    playlist.channelId?.let(onChannelClick)
                                                },
                                        )
                                    }
                                    Text(
                                        text =
                                            stringResource(
                                                CoreR.string.ta_video_count,
                                                playlist.entries.size,
                                            ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (offline) {
                                        Text(
                                            text =
                                                stringResource(CoreR.string.ta_playlist_saved_copy),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    // Every video of the playlist onto this phone, or how far
                                    // that's come
                                    val progress = downloadProgress
                                    val buttonModifier =
                                        Modifier.padding(top = MaterialTheme.spacings.small)
                                    when {
                                        progress != null ->
                                            FilledTonalButton(
                                                onClick = {},
                                                enabled = false,
                                                modifier = buttonModifier,
                                            ) {
                                                Text(
                                                    stringResource(
                                                        CoreR.string.ta_playlist_downloading,
                                                        progress.done,
                                                        progress.total,
                                                    )
                                                )
                                            }
                                        phoneStatus == TaPlaylistPhoneStatus.DOWNLOADED ->
                                            TaPhoneStatusPill(
                                                text =
                                                    stringResource(
                                                        CoreR.string.ta_playlist_on_phone
                                                    ),
                                                done = true,
                                                modifier = buttonModifier,
                                            )
                                        phoneStatus == TaPlaylistPhoneStatus.DOWNLOADING ->
                                            TaPhoneStatusPill(
                                                text =
                                                    stringResource(
                                                        CoreR.string
                                                            .ta_playlist_downloading_to_phone
                                                    ),
                                                done = false,
                                                modifier = buttonModifier,
                                            )
                                        !offline ->
                                            FilledTonalButton(
                                                onClick = { confirmDownload = true },
                                                modifier = buttonModifier,
                                            ) {
                                                Icon(
                                                    painter =
                                                        painterResource(CoreR.drawable.ic_download),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(MaterialTheme.spacings.small))
                                                Text(
                                                    stringResource(
                                                        CoreR.string.ta_playlist_download
                                                    )
                                                )
                                            }
                                    }
                                    // TubeArchivist keeps false as the description of a
                                    // playlist made by hand, and hands it out as the word
                                    // "False" until it restarts
                                    playlist.description
                                        ?.takeIf { it.isNotBlank() && it != "False" }
                                        ?.let { description ->
                                            Text(
                                                text = rememberLinkedText(description),
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines =
                                                    if (descriptionExpanded) Int.MAX_VALUE else 3,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier =
                                                    Modifier.padding(
                                                            top = MaterialTheme.spacings.small
                                                        )
                                                        .animateContentSize()
                                                        .clickable {
                                                            descriptionExpanded =
                                                                !descriptionExpanded
                                                        },
                                            )
                                        }
                                }
                            }
                        }
                        // TubeArchivist's own playlists: a swipe to the right takes a video out
                        val canRemove = playlist?.isCustom == true && !offline
                        items(videos.items, key = { it.youtubeId }) { video ->
                            SwipeToRemove(
                                label = stringResource(CoreR.string.ta_playlist_swipe_remove),
                                onRemove = { viewModel.remove(video) },
                                enabled = canRemove,
                                modifier = Modifier.animateItem(),
                            ) {
                                TaVideoCard(
                                    video = video,
                                    onClick = { onVideoClick(video.youtubeId) },
                                )
                            }
                        }
                        item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                            TaListFooter(
                                state = videos,
                                onRetry = { viewModel.loadMore() },
                                emptyText = stringResource(CoreR.string.ta_no_videos),
                            )
                        }
                    }
                },
                server = {
                    val current = playlist
                    if (current == null) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center))
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(MaterialTheme.spacings.medium),
                        ) {
                            item(key = "server") {
                                TaPlaylistServerSide(
                                    playlist = current,
                                    onSubscribedChange = viewModel::setSubscribed,
                                    onReversedChange = viewModel::setReversed,
                                    onRefresh = viewModel::refresh,
                                )
                            }
                        }
                    }
                },
            )
        }
    }

    if (confirmDownload) {
        val count = playlist?.entries?.count { it.downloaded } ?: 0
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            title = {
                Text(pluralStringResource(CoreR.plurals.ta_confirm_playlist_download, count, count))
            },
            text = { Text(stringResource(CoreR.string.ta_confirm_playlist_download_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDownload = false
                        viewModel.downloadAll()
                    }
                ) {
                    Text(stringResource(CoreR.string.ta_playlist_download))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDownload = false }) {
                    Text(stringResource(CoreR.string.cancel))
                }
            },
        )
    }
}

/**
 * The playlist's side on the server, as a video's: actions as squares, then its details and, for
 * one from YouTube, its settings.
 */
@Composable
private fun TaPlaylistServerSide(
    playlist: TaPlaylist,
    onSubscribedChange: (Boolean) -> Unit,
    onReversedChange: (Boolean) -> Unit,
    onRefresh: (withVideos: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val custom = playlist.type == "custom"
    val details = buildList {
        add(
            stringResource(CoreR.string.ta_videos) to
                stringResource(
                    CoreR.string.ta_info_downloaded_of,
                    playlist.entries.count { it.downloaded },
                    playlist.entries.size,
                )
        )
        add(
            stringResource(CoreR.string.ta_info_type) to
                stringResource(
                    if (custom) CoreR.string.ta_info_custom_playlist
                    else CoreR.string.ta_info_youtube_playlist
                )
        )
        playlist.active?.let { active ->
            add(
                stringResource(CoreR.string.ta_info_on_youtube) to
                    stringResource(
                        if (active) CoreR.string.ta_info_available else CoreR.string.ta_info_removed
                    )
            )
        }
        formatTaDate(playlist.lastRefresh)?.let {
            add(stringResource(CoreR.string.ta_info_last_refreshed) to it)
        }
    }
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
        ) {
            // A playlist made in TubeArchivist has nothing on YouTube to open or check against
            if (!custom) {
                TaServerSquare(
                    icon = CoreR.drawable.ic_external_link,
                    label = stringResource(CoreR.string.ta_server_youtube),
                    description = stringResource(CoreR.string.ta_open_on_youtube),
                    onClick = {
                        val url = "https://www.youtube.com/playlist?list=${playlist.id}"
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                        } catch (_: android.content.ActivityNotFoundException) {
                            Toast.makeText(context, url, Toast.LENGTH_LONG).show()
                        }
                    },
                )
                TaServerSquare(
                    icon = CoreR.drawable.ic_refresh,
                    label = stringResource(CoreR.string.ta_action_reindex),
                    onClick = { onRefresh(false) },
                )
            }
            TaServerSquare(
                icon = CoreR.drawable.ic_list_video,
                label = stringResource(CoreR.string.ta_server_with_videos),
                description = stringResource(CoreR.string.ta_refresh_with_videos),
                onClick = { onRefresh(true) },
            )
        }
        TaServerLabel(stringResource(CoreR.string.ta_info_details))
        TaServerInfoCard(
            rows = details,
            wide = stringResource(CoreR.string.ta_info_playlist_id) to playlist.id,
        )
        if (!custom) {
            TaServerLabel(stringResource(CoreR.string.title_settings))
            TaServerGroup {
                TaServerGroupRow(
                    label = stringResource(CoreR.string.ta_subscribe),
                    value = stringResource(CoreR.string.ta_playlist_subscribe_summary),
                    onClick = { onSubscribedChange(!playlist.subscribed) },
                    first = true,
                    trailing = {
                        Switch(checked = playlist.subscribed, onCheckedChange = onSubscribedChange)
                    },
                )
                val reversed = playlist.sortOrder == "bottom"
                TaServerGroupRow(
                    label = stringResource(CoreR.string.ta_playlist_reverse),
                    value = stringResource(CoreR.string.ta_playlist_reverse_summary),
                    onClick = { onReversedChange(!reversed) },
                    trailing = { Switch(checked = reversed, onCheckedChange = onReversedChange) },
                )
            }
        }
    }
}

/** What adding the playlist to the downloads came to, in words. */
private fun playlistDownloadText(context: Context, result: TaPlaylistDownloadResult): String {
    val parts = mutableListOf<String>()
    parts +=
        context.resources.getQuantityString(
            CoreR.plurals.ta_playlist_download_added,
            result.added,
            result.added,
        )
    if (result.already > 0) {
        parts +=
            context.resources.getQuantityString(
                CoreR.plurals.ta_playlist_download_already,
                result.already,
                result.already,
            )
    }
    if (result.failed > 0) {
        parts +=
            context.resources.getQuantityString(
                CoreR.plurals.ta_playlist_download_failed,
                result.failed,
                result.failed,
            )
    }
    return parts.joinToString(" ")
}

/**
 * Where the Download to phone button goes once the playlist is on the phone, or on its way: a pill
 * of the same shape, with a tick or a spinner, that can't be pressed.
 */
@Composable
private fun TaPhoneStatusPill(text: String, done: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = ButtonDefaults.shape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(ButtonDefaults.ContentPadding),
        ) {
            if (done) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(text = text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
