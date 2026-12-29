package dev.jdtech.jellyfin.presentation.tube

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.PlaylistActionsViewModel
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.isWatchLater
import dev.jdtech.jellyfin.tubearchivist.toQueueEntry
import dev.jdtech.jellyfin.utils.ObserveAsEvents

/** What a playlist's page or menu asks before it's done. */
internal enum class PlaylistDialog {
    DOWNLOAD,
    RENAME,
    COPY,
    DELETE,
}

/** A tap opens the playlist, and holding it its menu, where the page has one. */
@Composable
internal fun Modifier.playlistClickable(playlist: TaPlaylist, onClick: () -> Unit): Modifier {
    val menu = LocalVideoMenu.current ?: return clickable(onClick = onClick)
    return menuClickable(CoreR.string.ta_playlist_held, onClick) { menu.openPlaylist(playlist) }
}

/**
 * The menu of [playlist] while there's one that's held, with what the menu on its page has. What it
 * asks stays open after the menu went.
 */
@Composable
internal fun PlaylistMenu(
    playlist: TaPlaylist?,
    menu: VideoMenu,
    onDismiss: () -> Unit,
    viewModel: PlaylistActionsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf<Pair<TaPlaylist, PlaylistDialog>?>(null) }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    if (playlist != null) {
        PlaylistMenuSheet(
            playlist = playlist,
            viewModel = viewModel,
            menu = menu,
            onAsk = { asking = playlist to it },
            onDismiss = onDismiss,
        )
    }
    asking?.let { (asked, dialog) ->
        PlaylistDialogs(
            dialog = dialog,
            playlist = asked,
            onRename = { viewModel.rename(asked, it) },
            onCopy = { viewModel.copyTo(asked, it) },
            onDelete = { viewModel.delete(asked) },
            onDismiss = { asking = null },
        )
    }
}

@Composable
private fun PlaylistMenuSheet(
    playlist: TaPlaylist,
    viewModel: PlaylistActionsViewModel,
    menu: VideoMenu,
    onAsk: (PlaylistDialog) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val own = playlistActions(playlist, { viewModel.removeWatched(playlist) }, onAsk)
    val actions = buildList {
        if (playlist.videoCount > 0) {
            val next = context.getString(CoreR.string.play_queue_next)
            add(
                VideoMenuAction(CoreR.drawable.ic_list_start, next, MenuGroup.PLAY, next) {
                    viewModel.playNext(playlist)
                }
            )
            add(
                VideoMenuAction(
                    CoreR.drawable.ic_list_end,
                    context.getString(CoreR.string.play_queue_add),
                    MenuGroup.PLAY,
                    context.getString(CoreR.string.ta_add_to_queue),
                ) {
                    viewModel.addToQueue(playlist)
                }
            )
        }
        if (!queue.isEmpty) {
            add(
                VideoMenuAction(
                    CoreR.drawable.ic_list_video,
                    context.getString(CoreR.string.play_queue_open, queue.entries.size),
                    MenuGroup.PLAY,
                    onClick = menu.openQueue,
                )
            )
        }
        if (!viewModel.online) return@buildList
        if (playlist.videoCount > 0) {
            add(
                VideoMenuAction(
                    CoreR.drawable.ic_list_plus,
                    context.getString(CoreR.string.ta_playlist_add_all),
                    MenuGroup.KEEP,
                    context.getString(CoreR.string.ta_save_to_playlist),
                ) {
                    viewModel.withVideos(playlist) { videos ->
                        menu.saveToPlaylist(playlistMenu(playlist, videos))
                    }
                }
            )
        }
        playlist.shareLink?.let { link ->
            add(
                VideoMenuAction(
                    CoreR.drawable.ic_share,
                    context.getString(CoreR.string.video_menu_share),
                ) {
                    shareLink(context, playlist.name, link)
                }
            )
        }
        addAll(own)
    }
    MenuSheet(
        title = playlist.name,
        subtitle = playlistLine(playlist),
        actions = actions,
        onDismiss = onDismiss,
        picture = {
            TaImage(
                path = playlist.thumbUrl,
                modifier =
                    Modifier.width(96.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small),
            )
        },
    )
}

/** The playlist as a menu: what a video's does, for all of its [videos] in the order listed. */
internal fun playlistMenu(
    playlist: TaPlaylist,
    videos: List<TaVideo>,
    subtitle: String? = null,
    extra: List<VideoMenuAction> = emptyList(),
) =
    VideoMenuRequest(
        title = playlist.name,
        subtitle = subtitle,
        thumbUrl = playlist.thumbUrl ?: videos.firstOrNull()?.thumbUrl,
        entries = videos.map { it.toQueueEntry() },
        extra = extra,
        link = playlist.shareLink,
    )

/** Where it is on YouTube, for one that's from there. */
private val TaPlaylist.shareLink: String?
    get() = if (isCustom) null else "https://www.youtube.com/playlist?list=$id"

/** What only a playlist's menu does, while TubeArchivist can be asked. */
@Composable
internal fun playlistActions(
    playlist: TaPlaylist,
    onRemoveWatched: () -> Unit,
    onAsk: (PlaylistDialog) -> Unit,
): List<VideoMenuAction> {
    val copy = stringResource(CoreR.string.ta_playlist_copy)
    val copyShort = stringResource(CoreR.string.ta_playlist_copy_short)
    val rename = stringResource(CoreR.string.ta_playlist_rename)
    val watched = stringResource(CoreR.string.ta_playlist_remove_watched)
    val delete = stringResource(CoreR.string.ta_playlist_delete)
    return buildList {
        add(
            VideoMenuAction(CoreR.drawable.ic_copy, copy, MenuGroup.KEEP, copyShort) {
                onAsk(PlaylistDialog.COPY)
            }
        )
        if (!playlist.isCustom) return@buildList
        // Home finds Watch Later by its name
        if (!playlist.isWatchLater) {
            add(
                VideoMenuAction(CoreR.drawable.ic_pencil, rename, MenuGroup.KEEP) {
                    onAsk(PlaylistDialog.RENAME)
                }
            )
        }
        add(VideoMenuAction(CoreR.drawable.ic_check_check, watched, onClick = onRemoveWatched))
        add(VideoMenuAction(CoreR.drawable.ic_trash, delete) { onAsk(PlaylistDialog.DELETE) })
    }
}

/** Asks what [dialog] is about, then does it. Only the playlist's page has [onDownload]. */
@Composable
internal fun PlaylistDialogs(
    dialog: PlaylistDialog?,
    playlist: TaPlaylist,
    onRename: (name: String) -> Unit,
    onCopy: (name: String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onDownload: () -> Unit = {},
) {
    when (dialog) {
        PlaylistDialog.DOWNLOAD -> {
            val count = playlist.entries.count { it.downloaded }
            ConfirmDialog(
                title =
                    pluralStringResource(CoreR.plurals.ta_confirm_playlist_download, count, count),
                text = stringResource(CoreR.string.ta_confirm_playlist_download_text),
                confirm = stringResource(CoreR.string.ta_playlist_download),
                onConfirm = onDownload,
                onDismiss = onDismiss,
            )
        }
        PlaylistDialog.DELETE ->
            ConfirmDialog(
                title = stringResource(CoreR.string.ta_playlist_delete),
                text = stringResource(CoreR.string.ta_playlist_delete_text, playlist.name),
                confirm = stringResource(CoreR.string.ta_playlist_delete),
                onConfirm = onDelete,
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
                    onRename(it)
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
                    onCopy(it)
                },
                onDismiss = onDismiss,
            )
        null -> Unit
    }
}
