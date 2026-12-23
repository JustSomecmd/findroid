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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.jdtech.jellyfin.film.presentation.tube.TaPlaylistState
import dev.jdtech.jellyfin.film.presentation.tube.TaPlaylistViewModel
import dev.jdtech.jellyfin.presentation.components.ReorderableItem
import dev.jdtech.jellyfin.presentation.components.rememberLazyReorderState
import dev.jdtech.jellyfin.presentation.components.reorderHandle
import dev.jdtech.jellyfin.presentation.theme.ServerSideTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistOrder
import dev.jdtech.jellyfin.tubearchivist.isWatchLater
import dev.jdtech.jellyfin.tubearchivist.toQueueEntry
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlinx.coroutines.launch

/**
 * A playlist: its buttons and videos on the phone's side, and its details and settings on the
 * server's. Its order is picked here for this phone, for the list and for playing. One of
 * TubeArchivist's own can be changed: a drag by the handle moves a video while it's in its own
 * order, a swipe to the right takes one out, and the menu does the rest.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaPlaylistScreen(
    playlistId: String,
    onVideoClick: (videoId: String) -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    navigateBack: () -> Unit,
    /** Opens the playlist's page anew, as another name gives it another ID. */
    onReplaced: (playlistId: String) -> Unit,
    viewModel: TaPlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playlist = state.playlist
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }
    val videoMenu = LocalVideoMenu.current
    var dialog by rememberSaveable { mutableStateOf<PlaylistDialog?>(null) }

    // Downloads may have finished or been deleted while away, and the playlist changed
    LifecycleResumeEffect(playlistId) {
        viewModel.load(playlistId)
        viewModel.checkPhoneStatus()
        onPauseOrDispose {}
    }
    ObserveAsEvents(viewModel.downloadResults) { result ->
        Toast.makeText(context, playlistDownloadText(context, result), Toast.LENGTH_LONG).show()
    }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    ObserveAsEvents(viewModel.play) { request ->
        startTaPlayback(
            context = context,
            episodeId = request.episodeId,
            startFromBeginning = false,
            positionSeconds = request.positionSeconds,
            playlistId = request.playlistId,
            shuffle = request.shuffle,
            videoId = request.videoId,
        )
    }
    ObserveAsEvents(viewModel.moved) { id -> if (id == null) navigateBack() else onReplaced(id) }
    ObserveAsEvents(viewModel.removed) { removed ->
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val result =
                snackbars.showSnackbar(
                    message = context.getString(CoreR.string.ta_playlist_removed),
                    actionLabel = context.getString(CoreR.string.undo),
                    duration = SnackbarDuration.Short,
                )
            if (result == SnackbarResult.ActionPerformed) viewModel.putBack(removed)
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    // The playlist and its settings on the server, to swipe between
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
                    actions = {
                        TaOpenInWebButton(path = "/playlist/$playlistId")
                        if (playlist != null) {
                            val extra = playlistActions(state, viewModel) { dialog = it }
                            IconButton(
                                onClick = { videoMenu?.open(playlistMenu(state, playlist, extra)) }
                            ) {
                                Icon(
                                    painter = painterResource(CoreR.drawable.ic_more_vertical),
                                    contentDescription =
                                        stringResource(CoreR.string.ta_playlist_menu),
                                )
                            }
                        }
                    },
                    windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbars,
                    modifier = Modifier.padding(WindowInsets.navigationBars.asPaddingValues()),
                )
            },
            contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        ) { innerPadding ->
            TaSidePager(
                state = sides,
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                phone = {
                    PlaylistVideos(
                        state = state,
                        viewModel = viewModel,
                        onVideoClick = onVideoClick,
                        onChannelClick = onChannelClick,
                        onDownload = { dialog = PlaylistDialog.DOWNLOAD },
                    )
                },
                server = {
                    if (playlist == null) {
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
                                    playlist = playlist,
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

    if (playlist != null) {
        PlaylistDialogs(
            dialog = dialog,
            playlist = playlist,
            viewModel = viewModel,
            onDismiss = { dialog = null },
        )
    }
}

/** What the playlist's page asks before it's done. */
private enum class PlaylistDialog {
    DOWNLOAD,
    RENAME,
    COPY,
    DELETE,
}

/** The playlist as a menu: what a video's does, for all of its videos in the order listed. */
private fun playlistMenu(
    state: TaPlaylistState,
    playlist: TaPlaylist,
    extra: List<VideoMenuAction>,
) =
    VideoMenuRequest(
        title = playlist.name,
        subtitle = playlist.channelName,
        thumbUrl = playlist.thumbUrl ?: state.videos.firstOrNull()?.thumbUrl,
        entries = state.videos.map { it.toQueueEntry() },
        extra = extra,
        link =
            if (playlist.isCustom) null else "https://www.youtube.com/playlist?list=${playlist.id}",
    )

/** What only a playlist's menu does. */
@Composable
private fun playlistActions(
    state: TaPlaylistState,
    viewModel: TaPlaylistViewModel,
    onAsk: (PlaylistDialog) -> Unit,
): List<VideoMenuAction> {
    val copy = stringResource(CoreR.string.ta_playlist_copy)
    val rename = stringResource(CoreR.string.ta_playlist_rename)
    val watched = stringResource(CoreR.string.ta_playlist_remove_watched)
    val delete = stringResource(CoreR.string.ta_playlist_delete)
    return buildList {
        if (state.offline || state.busy) return@buildList
        add(VideoMenuAction(CoreR.drawable.ic_copy, copy) { onAsk(PlaylistDialog.COPY) })
        if (!state.editable) return@buildList
        // Home finds Watch Later by its name
        if (state.playlist?.isWatchLater == false) {
            add(VideoMenuAction(CoreR.drawable.ic_pencil, rename) { onAsk(PlaylistDialog.RENAME) })
        }
        add(VideoMenuAction(CoreR.drawable.ic_check_check, watched) { viewModel.removeWatched() })
        add(VideoMenuAction(CoreR.drawable.ic_trash, delete) { onAsk(PlaylistDialog.DELETE) })
    }
}

/** The playlist's own side: its buttons, then its videos. */
@Composable
private fun PlaylistVideos(
    state: TaPlaylistState,
    viewModel: TaPlaylistViewModel,
    onVideoClick: (videoId: String) -> Unit,
    onChannelClick: (channelId: String) -> Unit,
    onDownload: () -> Unit,
) {
    val list = rememberLazyListState()
    val reorder =
        rememberLazyReorderState(list, state.videos.map { it.youtubeId }) { videoId, order ->
            viewModel.move(videoId, order.getOrNull(order.indexOf(videoId) - 1))
        }
    val byId = state.videos.associateBy { it.youtubeId }
    // In another order than the playlist's own there's no place to move a video to
    val movable = state.editable && state.order == TaPlaylistOrder.PLAYLIST && state.videos.size > 1
    val remove = stringResource(CoreR.string.ta_playlist_swipe_remove)
    val toTop = stringResource(CoreR.string.ta_playlist_move_top)
    val toBottom = stringResource(CoreR.string.ta_playlist_move_bottom)
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            ),
    ) {
        item(key = "header") {
            PlaylistHeader(
                state = state,
                viewModel = viewModel,
                onChannelClick = onChannelClick,
                onDownload = onDownload,
                modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium),
            )
        }
        items(reorder.order.mapNotNull(byId::get), key = { it.youtubeId }) { video ->
            val id = video.youtubeId
            ReorderableItem(reorder, id) {
                SwipeToRemove(
                    label = remove,
                    onRemove = { viewModel.remove(video) },
                    enabled = state.editable,
                ) {
                    val extra = buildList {
                        if (movable) {
                            add(
                                VideoMenuAction(CoreR.drawable.ic_arrow_up_to_line, toTop) {
                                    viewModel.moveToTop(id)
                                }
                            )
                            add(
                                VideoMenuAction(CoreR.drawable.ic_arrow_down_to_line, toBottom) {
                                    viewModel.moveToBottom(id)
                                }
                            )
                        }
                        if (state.editable) {
                            add(
                                VideoMenuAction(CoreR.drawable.ic_trash, remove) {
                                    viewModel.remove(video)
                                }
                            )
                        }
                    }
                    VideoListRow(
                        video = video,
                        onClick = { onVideoClick(id) },
                        handle = if (movable) Modifier.reorderHandle(reorder, id) else null,
                        menu = VideoMenuRequest.of(video, extra),
                    )
                }
            }
        }
        item(key = "footer") {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
            ) {
                when {
                    state.loading || state.busy -> CircularProgressIndicator()
                    state.error == null && state.videos.isEmpty() ->
                        Text(
                            text = stringResource(CoreR.string.ta_no_videos),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                }
            }
        }
    }
}

/** Who the playlist is from, how long it is, and its buttons: play, shuffle, download and sort. */
@Composable
private fun PlaylistHeader(
    state: TaPlaylistState,
    viewModel: TaPlaylistViewModel,
    onChannelClick: (channelId: String) -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier.padding(bottom = MaterialTheme.spacings.small),
    ) {
        state.error?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
        val playlist = state.playlist ?: return@Column
        playlist.channelName?.let { channelName ->
            Text(
                text = channelName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier.clickable(enabled = playlist.channelId != null) {
                        playlist.channelId?.let(onChannelClick)
                    },
            )
        }
        val count = state.videos.size
        val seconds = state.videos.sumOf { it.player?.duration ?: 0.0 }
        Text(
            text =
                listOfNotNull(
                        pluralStringResource(
                            CoreR.plurals.ta_video_count,
                            count,
                            count.toString(),
                        ),
                        // Once every video's length is known
                        formatDuration(seconds).takeIf { !state.loading && seconds > 0 },
                        if (state.offline) stringResource(CoreR.string.ta_playlist_saved_copy)
                        else null,
                    )
                    .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // TubeArchivist keeps false as the description of a playlist made by hand, and hands it
        // out as the word "False" until it restarts
        playlist.description
            ?.takeIf { it.isNotBlank() && it != "False" }
            ?.let { description ->
                Text(
                    text = rememberLinkedText(description),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier.animateContentSize().clickable {
                            descriptionExpanded = !descriptionExpanded
                        },
                )
            }
        if (count > 0) {
            PlayButtons(
                onPlay = { viewModel.playAll(shuffle = false) },
                onShuffle = { viewModel.playAll(shuffle = true) },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PlaylistDownload(state.offline, viewModel, onDownload)
                PlaylistSort(order = state.order, onOrder = viewModel::setOrder)
            }
        }
    }
}

/** Every video of the playlist onto this phone, or how far that has come. */
@Composable
private fun PlaylistDownload(
    offline: Boolean,
    viewModel: TaPlaylistViewModel,
    onDownload: () -> Unit,
) {
    val progress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val status by viewModel.phoneStatus.collectAsStateWithLifecycle()
    val adding = progress
    when {
        adding != null ->
            TaPhoneStatusPill(
                text =
                    stringResource(CoreR.string.ta_playlist_downloading, adding.done, adding.total),
                done = false,
            )
        status == TaPlaylistPhoneStatus.DOWNLOADED ->
            TaPhoneStatusPill(
                text = stringResource(CoreR.string.ta_playlist_on_phone),
                done = true,
            )
        status == TaPlaylistPhoneStatus.DOWNLOADING ->
            TaPhoneStatusPill(
                text = stringResource(CoreR.string.ta_playlist_downloading_to_phone),
                done = false,
            )
        !offline ->
            FilledTonalButton(onClick = onDownload) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_download),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(stringResource(CoreR.string.ta_playlist_download))
            }
        // Keeps the sorting at the end of the row
        else -> Spacer(Modifier)
    }
}

/** The order the playlist is listed and played in, and the others to pick from. */
@Composable
private fun PlaylistSort(order: TaPlaylistOrder, onOrder: (TaPlaylistOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TaSortChip(label = playlistOrderLabel(order), onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TaPlaylistOrder.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(playlistOrderLabel(option)) },
                    trailingIcon = {
                        if (option == order) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_check),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onOrder(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun playlistOrderLabel(order: TaPlaylistOrder): String =
    stringResource(
        when (order) {
            TaPlaylistOrder.PLAYLIST -> CoreR.string.ta_playlist_sort_own
            TaPlaylistOrder.PLAYLIST_REVERSED -> CoreR.string.ta_playlist_sort_reversed
            TaPlaylistOrder.NEWEST -> CoreR.string.ta_playlist_sort_newest
            TaPlaylistOrder.OLDEST -> CoreR.string.ta_playlist_sort_oldest
            TaPlaylistOrder.MOST_VIEWED -> CoreR.string.ta_playlist_sort_viewed
            TaPlaylistOrder.LONGEST -> CoreR.string.ta_playlist_sort_longest
            TaPlaylistOrder.SHORTEST -> CoreR.string.ta_playlist_sort_shortest
            TaPlaylistOrder.TITLE -> CoreR.string.ta_playlist_sort_title
        }
    )

@Composable
private fun PlaylistDialogs(
    dialog: PlaylistDialog?,
    playlist: TaPlaylist,
    viewModel: TaPlaylistViewModel,
    onDismiss: () -> Unit,
) {
    when (dialog) {
        PlaylistDialog.DOWNLOAD -> {
            val count = playlist.entries.count { it.downloaded }
            ConfirmDialog(
                title =
                    pluralStringResource(CoreR.plurals.ta_confirm_playlist_download, count, count),
                text = stringResource(CoreR.string.ta_confirm_playlist_download_text),
                confirm = stringResource(CoreR.string.ta_playlist_download),
                onConfirm = viewModel::downloadAll,
                onDismiss = onDismiss,
            )
        }
        PlaylistDialog.DELETE ->
            ConfirmDialog(
                title = stringResource(CoreR.string.ta_playlist_delete),
                text = stringResource(CoreR.string.ta_playlist_delete_text, playlist.name),
                confirm = stringResource(CoreR.string.ta_playlist_delete),
                onConfirm = viewModel::delete,
                onDismiss = onDismiss,
            )
        PlaylistDialog.RENAME ->
            TaNameDialog(
                title = stringResource(CoreR.string.ta_playlist_rename),
                confirm = stringResource(CoreR.string.ta_playlist_rename),
                name = playlist.name,
                note = stringResource(CoreR.string.ta_playlist_rename_note),
                onConfirm = {
                    onDismiss()
                    viewModel.rename(it)
                },
                onDismiss = onDismiss,
            )
        PlaylistDialog.COPY ->
            TaNameDialog(
                title = stringResource(CoreR.string.ta_playlist_copy),
                confirm = stringResource(CoreR.string.ta_create),
                name = playlist.name,
                onConfirm = {
                    onDismiss()
                    viewModel.copyTo(it)
                },
                onDismiss = onDismiss,
            )
        null -> Unit
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                }
            ) {
                Text(confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.cancel)) }
        },
    )
}

/** Asks for a playlist's name, starting from [name]. */
@Composable
fun TaNameDialog(
    title: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    name: String = "",
    note: String? = null,
) {
    var text by rememberSaveable { mutableStateOf(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(CoreR.string.ta_playlist_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                note?.let { Text(text = it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.cancel)) }
        },
    )
}

/** Play all and shuffle side by side, as a playlist and the play queue have them. */
@Composable
fun PlayButtons(onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier.fillMaxWidth(),
    ) {
        Button(onClick = onPlay, modifier = Modifier.weight(1f)) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_play),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(text = stringResource(CoreR.string.ta_playlist_play_all), maxLines = 1)
        }
        FilledTonalButton(onClick = onShuffle, modifier = Modifier.weight(1f)) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_shuffle),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(text = stringResource(CoreR.string.ta_playlist_shuffle), maxLines = 1)
        }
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
