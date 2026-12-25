package dev.jdtech.jellyfin.presentation.jrwi

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadEntry
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.presentation.film.components.CancelDownloadDialog
import dev.jdtech.jellyfin.presentation.film.components.DeleteDownloadDialog
import dev.jdtech.jellyfin.presentation.film.components.DownloaderCard
import dev.jdtech.jellyfin.presentation.film.components.StorageSelectionDialog
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlin.math.ceil

/**
 * An episode's buttons in the archiver's yellow: Play across the page, saying Resume and the
 * minutes left once it's started, then one row of actions with their names under them: from the
 * start once it's a minute in, watched or not, the play queue ([onQueue], for an episode with a
 * video) with [queued] once it waits there, and the download of the version picked: the audio from
 * the archiver, or the video through Jellyfin like the app's other downloads. Either asks first
 * whether to keep the post's files with it, when the post has any ([hasFiles]).
 */
@Composable
fun JrwiItemButtons(
    item: JrwiItem,
    playsAudio: Boolean,
    position: Double,
    finished: Boolean,
    lookingUp: Boolean,
    onPlay: (fromStart: Boolean) -> Unit,
    onToggleWatched: () -> Unit,
    queued: Boolean,
    onQueue: (() -> Unit)?,
    audioDownload: JrwiDownloadEntry?,
    onDownloadAudio: (withFiles: Boolean) -> Unit,
    onRemoveAudio: () -> Unit,
    episode: FindroidEpisode?,
    hasFiles: Boolean,
    videoDownload: DownloaderState,
    /** Starts the video's download in the storage picked, with the post's files or not. */
    onDownloadVideo: (storageIndex: Int, withFiles: Boolean) -> Unit,
    onVideoAction: (DownloaderAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val length = (if (playsAudio) item.audio?.duration else item.video?.duration) ?: item.duration
    val started = !finished && position > 0
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
    ) {
        Button(
            onClick = { onPlay(false) },
            enabled = !lookingUp,
            shape = JrwiShape,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = JrwiColors.Accent,
                    contentColor = JrwiColors.AccentInk,
                ),
            modifier = Modifier.fillMaxWidth().height(BUTTON_SIZE),
        ) {
            if (lookingUp) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = JrwiColors.AccentInk,
                )
            } else {
                Icon(painterResource(CoreR.drawable.ic_play), contentDescription = null)
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(
                    text =
                        if (started && length != null && length > position) {
                            val minutes = ceil((length - position) / 60).toInt()
                            stringResource(CoreR.string.jrwi_resume_left, minutes)
                        } else {
                            stringResource(CoreR.string.play)
                        },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        // The rest side by side, each with its name under it
        Row(modifier = Modifier.fillMaxWidth()) {
            // From a minute in, as on a TubeArchivist video's page
            if (started && position >= 60) {
                JrwiAction(
                    icon = CoreR.drawable.ic_rotate_ccw,
                    label = stringResource(CoreR.string.jrwi_from_start),
                    onClick = { onPlay(true) },
                    enabled = !lookingUp,
                )
            }
            JrwiAction(
                icon = CoreR.drawable.ic_check,
                label =
                    stringResource(
                        if (finished) CoreR.string.jrwi_watched else CoreR.string.jrwi_mark_watched
                    ),
                onClick = onToggleWatched,
                on = finished,
            )
            // The play queue, and for an episode on YouTube TubeArchivist's lists
            if (onQueue != null) {
                JrwiAction(
                    icon =
                        if (queued) CoreR.drawable.ic_list_video else CoreR.drawable.ic_list_plus,
                    label =
                        stringResource(
                            if (queued) CoreR.string.jrwi_action_queued
                            else CoreR.string.jrwi_action_queue
                        ),
                    onClick = onQueue,
                    on = queued,
                )
            }
            if (playsAudio) {
                if (item.audio != null) {
                    JrwiAudioDownloadButton(audioDownload, hasFiles, onDownloadAudio, onRemoveAudio)
                }
            } else if (episode != null && (episode.canDownload || episode.isDownloaded())) {
                JrwiVideoDownloadButton(
                    episode,
                    hasFiles,
                    videoDownload,
                    onDownloadVideo,
                    onVideoAction,
                )
            }
        }
        if (playsAudio) {
            JrwiAudioDownloadProgress(audioDownload)
        } else if (episode != null) {
            JrwiVideoDownloadProgress(episode, videoDownload, onVideoAction)
        }
    }
}

/**
 * A square button in the archiver's yellow: [filled] for one that's on, such as a watched episode,
 * or else yellow on a dark yellow.
 */
@Composable
fun JrwiSquareButton(
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
    content: (@Composable () -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = JrwiShape,
        color = if (filled) JrwiColors.Accent else JrwiTonal,
        contentColor = if (filled) JrwiColors.AccentInk else JrwiColors.Accent,
        modifier = modifier.size(BUTTON_SIZE),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (content != null) content()
            else Icon(painterResource(icon), contentDescription = contentDescription)
        }
    }
}

/**
 * One of the episode's actions in the row under Play: its icon, and its [label] under it, in yellow
 * when it's [on], such as a watched episode or a download on the phone. [content] takes the icon's
 * place, such as a download's progress.
 */
@Composable
private fun RowScope.JrwiAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    on: Boolean = false,
    enabled: Boolean = true,
    /** What a tap does, for screen readers, when the label doesn't say it. */
    clickLabel: String? = null,
    content: (@Composable () -> Unit)? = null,
) {
    val color = if (on) JrwiColors.Accent else JrwiColors.BodyText
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
            Modifier.weight(1f)
                .heightIn(min = ACTION_HEIGHT)
                .clip(JrwiShape)
                .clickable(
                    enabled = enabled,
                    onClickLabel = clickLabel,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(vertical = 6.dp),
    ) {
        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (content != null) content()
            else Icon(painterResource(icon), contentDescription = null, tint = color)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

private val ACTION_HEIGHT = 60.dp

/** The archiver's yellow, dimmed on its navy, for buttons that aren't on. */
val JrwiTonal: Color = JrwiColors.Accent.copy(alpha = 0.16f).compositeOver(JrwiColors.Background)

private val BUTTON_SIZE = 48.dp

/** Asks whether to keep the post's files with a download; tapping outside starts none. */
@Composable
private fun JrwiFilesDialog(onChoose: (withFiles: Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        title = { Text(text = stringResource(CoreR.string.jrwi_download_files_title)) },
        text = { Text(text = stringResource(CoreR.string.jrwi_download_files_text)) },
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onChoose(true) }) {
                Text(text = stringResource(CoreR.string.jrwi_download_with_files))
            }
        },
        dismissButton = {
            TextButton(onClick = { onChoose(false) }) {
                Text(text = stringResource(CoreR.string.jrwi_download_without_files))
            }
        },
    )
}

/**
 * The audio's download: download, with the post's files or not, how far it's got (tapping cancels
 * it), or delete once it's on the phone, each asked first as the app's other downloads do.
 */
@Composable
private fun RowScope.JrwiAudioDownloadButton(
    entry: JrwiDownloadEntry?,
    hasFiles: Boolean,
    onDownload: (withFiles: Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    var filesOpen by remember { mutableStateOf(false) }
    var cancelOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    val download = entry?.download
    when {
        download == null || download.failed ->
            JrwiAction(
                icon = CoreR.drawable.ic_download,
                label = stringResource(CoreR.string.jrwi_action_download),
                onClick = { if (hasFiles) filesOpen = true else onDownload(false) },
            )
        // Tapped, it asks whether to delete it
        download.done ->
            JrwiAction(
                icon = CoreR.drawable.ic_trash,
                label = stringResource(CoreR.string.jrwi_action_downloaded),
                onClick = { deleteOpen = true },
                on = true,
                clickLabel = stringResource(CoreR.string.jrwi_download_remove),
            )
        // Tapped, it asks whether to cancel it
        else ->
            JrwiAction(
                icon = CoreR.drawable.ic_x,
                label = stringResource(CoreR.string.jrwi_action_downloading),
                onClick = { cancelOpen = true },
                clickLabel = stringResource(CoreR.string.jrwi_download_cancel),
            ) {
                val progress = entry.progress
                if (progress != null) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 3.dp,
                        color = JrwiColors.Accent,
                        trackColor = JrwiColors.Accent.copy(alpha = 0.25f),
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 3.dp,
                        color = JrwiColors.Accent,
                    )
                }
            }
    }
    if (filesOpen) {
        JrwiFilesDialog(
            onChoose = { withFiles ->
                filesOpen = false
                onDownload(withFiles)
            },
            onDismiss = { filesOpen = false },
        )
    }
    if (cancelOpen) {
        CancelDownloadDialog(
            onCancel = {
                cancelOpen = false
                onRemove()
            },
            onDismiss = { cancelOpen = false },
        )
    }
    if (deleteOpen) {
        DeleteDownloadDialog(
            onDelete = {
                deleteOpen = false
                onRemove()
            },
            onDismiss = { deleteOpen = false },
        )
    }
}

/** How far the audio's download has got, or that it failed, under the buttons. */
@Composable
private fun JrwiAudioDownloadProgress(entry: JrwiDownloadEntry?) {
    val download = entry?.download ?: return
    if (download.done) return
    val progress = entry.progress
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text =
                when {
                    download.failed -> stringResource(CoreR.string.jrwi_download_failed)
                    progress != null ->
                        stringResource(CoreR.string.jrwi_download_running, (progress * 100).toInt())
                    else -> stringResource(CoreR.string.jrwi_download_waiting)
                },
            style = MaterialTheme.typography.bodySmall,
            color =
                if (download.failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!download.failed) {
            val bar = Modifier.fillMaxWidth()
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = JrwiColors.Accent,
                    trackColor = JrwiBarTrack,
                    modifier = bar,
                )
            } else {
                LinearProgressIndicator(
                    color = JrwiColors.Accent,
                    trackColor = JrwiBarTrack,
                    modifier = bar,
                )
            }
        }
    }
}

/**
 * The archived video's download through Jellyfin: download, asking whether to keep the post's files
 * with it, then where when the phone has more than one place for it, or delete once it's on the
 * phone. While it downloads, the app's download card shows under the buttons.
 */
@Composable
private fun RowScope.JrwiVideoDownloadButton(
    episode: FindroidEpisode,
    hasFiles: Boolean,
    state: DownloaderState,
    onDownload: (storageIndex: Int, withFiles: Boolean) -> Unit,
    onAction: (DownloaderAction) -> Unit,
) {
    val context = LocalContext.current
    var filesOpen by remember { mutableStateOf(false) }
    var withFiles by remember { mutableStateOf(false) }
    var storageOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    // Where it goes, once it's known whether the files come too
    val choose: (Boolean) -> Unit = { files ->
        withFiles = files
        if (context.getExternalFilesDirs(null).size > 1) {
            storageOpen = true
        } else {
            onDownload(0, files)
        }
    }
    // Progress shows in a notification, which needs this permission on Android 13 and newer. The
    // download starts whether or not it's given.
    val notificationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if (state.isDownloading) {
        // The download card under the row pauses and cancels it
        JrwiAction(
            icon = CoreR.drawable.ic_download,
            label = stringResource(CoreR.string.jrwi_action_downloading),
            onClick = {},
            enabled = false,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 3.dp,
                color = JrwiColors.Accent,
            )
        }
        return
    }
    if (episode.isDownloaded()) {
        // Tapped, it asks whether to delete it
        JrwiAction(
            icon = CoreR.drawable.ic_trash,
            label = stringResource(CoreR.string.jrwi_action_downloaded),
            onClick = { deleteOpen = true },
            on = true,
            clickLabel = stringResource(CoreR.string.jrwi_download_remove),
        )
    } else {
        JrwiAction(
            icon = CoreR.drawable.ic_download,
            label = stringResource(CoreR.string.jrwi_action_download),
            onClick = {
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (hasFiles) filesOpen = true else choose(false)
            },
        )
    }
    if (filesOpen) {
        JrwiFilesDialog(
            onChoose = { files ->
                filesOpen = false
                choose(files)
            },
            onDismiss = { filesOpen = false },
        )
    }
    if (storageOpen) {
        val locations = remember {
            context.getExternalFilesDirs(null).map { dir ->
                val where =
                    context.getString(
                        if (Environment.isExternalStorageRemovable(dir)) CoreR.string.external
                        else CoreR.string.internal
                    )
                context.getString(
                    CoreR.string.storage_name,
                    where,
                    StatFs(dir.path).availableBytes / 1_000_000,
                )
            }
        }
        StorageSelectionDialog(
            storageLocations = locations,
            onSelect = { index ->
                storageOpen = false
                onDownload(index, withFiles)
            },
            onDismiss = { storageOpen = false },
        )
    }
    if (deleteOpen) {
        DeleteDownloadDialog(
            onDelete = {
                deleteOpen = false
                onAction(DownloaderAction.DeleteDownload(episode))
            },
            onDismiss = { deleteOpen = false },
        )
    }
}

/** The app's download card while the video downloads, with pause, resume and cancel. */
@Composable
private fun JrwiVideoDownloadProgress(
    episode: FindroidEpisode,
    state: DownloaderState,
    onAction: (DownloaderAction) -> Unit,
) {
    var cancelOpen by remember { mutableStateOf(false) }
    AnimatedVisibility(state.isDownloading) {
        DownloaderCard(
            state = state,
            onCancelClick = { cancelOpen = true },
            onRetryClick = {
                if (state.canResume) onAction(DownloaderAction.ResumeDownload(episode))
                else onAction(DownloaderAction.Download(episode, 0))
            },
            onPauseClick = { onAction(DownloaderAction.PauseDownload(episode)) },
            onResumeClick = { onAction(DownloaderAction.ResumeDownload(episode)) },
        )
    }
    if (cancelOpen) {
        CancelDownloadDialog(
            onCancel = {
                cancelOpen = false
                onAction(DownloaderAction.CancelDownload(episode))
            },
            onDismiss = { cancelOpen = false },
        )
    }
}
