package dev.jdtech.jellyfin.presentation.tube

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.presentation.film.components.CancelDownloadDialog
import dev.jdtech.jellyfin.presentation.film.components.DeleteDownloadDialog
import dev.jdtech.jellyfin.presentation.film.components.DownloaderCard
import dev.jdtech.jellyfin.presentation.film.components.StorageSelectionDialog
import dev.jdtech.jellyfin.presentation.theme.spacings

/**
 * The video's play buttons, for the details card (C of the video page mockups): a wide play button
 * saying how much is left, and once it's been started, "From start" with its word.
 */
@Composable
fun TaVideoPlayRow(
    item: FindroidItem,
    onPlay: (startFromBeginning: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val started = item.playbackPositionTicks.div(600000000) > 0
    val minutesLeft = (item.runtimeTicks - item.playbackPositionTicks) / 600000000
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier,
    ) {
        Button(
            onClick = { onPlay(false) },
            enabled = item.canPlay,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.weight(1f).height(48.dp),
        ) {
            Icon(painter = painterResource(CoreR.drawable.ic_play), contentDescription = null)
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(
                text =
                    if (item.playbackPositionTicks > 0) {
                        stringResource(CoreR.string.runtime_minutes_left, minutesLeft)
                    } else {
                        stringResource(CoreR.string.play)
                    },
                maxLines = 1,
            )
        }
        if (started) {
            FilledTonalButton(
                onClick = { onPlay(true) },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.height(48.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_rotate_ccw),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(stringResource(CoreR.string.ta_from_start), maxLines = 1)
            }
        }
    }
}

/**
 * The video's other buttons as a row of labelled tiles under the details card: watched, liked, add
 * to a playlist, and download or delete what's on the phone. While it downloads, its card shows
 * under them, as on the other pages.
 */
@Composable
fun TaVideoTiles(
    item: FindroidItem,
    downloaderState: DownloaderState,
    onToggleWatched: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlaylistClick: (() -> Unit)?,
    onDownload: (storageIndex: Int) -> Unit,
    onDownloadCancel: () -> Unit,
    onDownloadDelete: () -> Unit,
    onDownloadPause: () -> Unit,
    onDownloadResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Download progress is shown in a notification, which needs this permission on Android 13+.
    // The download starts whether or not it is granted.
    val notificationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var storageDialog by remember { mutableStateOf(false) }
    var cancelDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var storageIndex by remember { mutableIntStateOf(0) }
    var storageLocations = remember { context.getExternalFilesDirs(null) }

    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            TaVideoTile(
                icon = CoreR.drawable.ic_check,
                label = stringResource(CoreR.string.ta_watched),
                on = item.played,
                onClick = onToggleWatched,
                modifier = Modifier.weight(1f),
            )
            TaVideoTile(
                icon =
                    if (item.favorite) CoreR.drawable.ic_heart_filled else CoreR.drawable.ic_heart,
                label =
                    stringResource(
                        if (item.favorite) CoreR.string.ta_liked else CoreR.string.ta_like
                    ),
                on = item.favorite,
                onClick = onToggleFavorite,
                modifier = Modifier.weight(1f),
            )
            if (onPlaylistClick != null) {
                TaVideoTile(
                    icon = CoreR.drawable.ic_list_plus,
                    label = stringResource(CoreR.string.ta_add_to_list),
                    onClick = onPlaylistClick,
                    modifier = Modifier.weight(1f),
                )
            }
            when {
                downloaderState.isDownloading ->
                    TaVideoTile(
                        icon = CoreR.drawable.ic_download,
                        label = stringResource(CoreR.string.ta_downloading_video),
                        on = true,
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.weight(1f),
                    )
                item.isDownloaded() ->
                    TaVideoTile(
                        icon = CoreR.drawable.ic_trash,
                        label = stringResource(CoreR.string.ta_delete_download),
                        onClick = { deleteDialog = true },
                        modifier = Modifier.weight(1f),
                    )
                item.canDownload ->
                    TaVideoTile(
                        icon = CoreR.drawable.ic_download,
                        label = stringResource(CoreR.string.ta_download_video),
                        onClick = {
                            if (
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    context.checkSelfPermission(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                            storageLocations = context.getExternalFilesDirs(null)
                            if (storageLocations.size > 1) {
                                storageDialog = true
                            } else {
                                storageIndex = 0
                                onDownload(0)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
            }
        }
        AnimatedVisibility(downloaderState.isDownloading) {
            DownloaderCard(
                state = downloaderState,
                onCancelClick = { cancelDialog = true },
                onRetryClick = {
                    if (downloaderState.canResume) onDownloadResume() else onDownload(storageIndex)
                },
                onPauseClick = onDownloadPause,
                onResumeClick = onDownloadResume,
            )
        }
    }

    if (storageDialog) {
        val locations = remember {
            storageLocations.map { dir ->
                val where =
                    context.getString(
                        if (Environment.isExternalStorageRemovable(dir)) CoreR.string.external
                        else CoreR.string.internal
                    )
                val availableMegaBytes = StatFs(dir.path).availableBytes.div(1000000)
                context.getString(CoreR.string.storage_name, where, availableMegaBytes)
            }
        }
        StorageSelectionDialog(
            storageLocations = locations,
            onSelect = { index ->
                storageIndex = index
                onDownload(index)
                storageDialog = false
            },
            onDismiss = { storageDialog = false },
        )
    }
    if (cancelDialog) {
        CancelDownloadDialog(
            onCancel = {
                onDownloadCancel()
                cancelDialog = false
            },
            onDismiss = { cancelDialog = false },
        )
    }
    if (deleteDialog) {
        DeleteDownloadDialog(
            onDelete = {
                onDownloadDelete()
                deleteDialog = false
            },
            onDismiss = { deleteDialog = false },
        )
    }
}

/** One of the video's tiles: an icon over its word, in the accent colour while [on]. */
@Composable
private fun TaVideoTile(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor =
            if (on) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.height(64.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
