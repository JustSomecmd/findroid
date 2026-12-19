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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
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
 * The video's buttons (L of the video page mockups): a wide play button saying how much is left,
 * with watched and like as squares beside it, lit in the accent colour while on; under them, adding
 * to a playlist and downloading (or deleting what's on the phone) as two wide labelled buttons.
 * While it downloads, its card shows under them, as on the other pages.
 */
@Composable
fun TaVideoButtons(
    item: FindroidItem,
    downloaderState: DownloaderState,
    onPlay: () -> Unit,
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
    val minutesLeft = (item.runtimeTicks - item.playbackPositionTicks) / 600000000

    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            Button(
                onClick = onPlay,
                enabled = item.canPlay,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f).height(52.dp),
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
            TaVideoSquare(
                icon = CoreR.drawable.ic_check,
                // Red while watched, as the checkmark is on the other pages
                onColor = Color.Red,
                label =
                    stringResource(
                        if (item.played) CoreR.string.ta_mark_unwatched
                        else CoreR.string.ta_mark_watched
                    ),
                on = item.played,
                onClick = onToggleWatched,
            )
            TaVideoSquare(
                icon =
                    if (item.favorite) CoreR.drawable.ic_heart_filled else CoreR.drawable.ic_heart,
                label =
                    stringResource(
                        if (item.favorite) CoreR.string.ta_liked else CoreR.string.ta_like
                    ),
                on = item.favorite,
                onClick = onToggleFavorite,
                // Red while liked, as on the other pages
                onColor = Color.Red,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            if (onPlaylistClick != null) {
                TaVideoWide(
                    icon = CoreR.drawable.ic_list_plus,
                    label = stringResource(CoreR.string.ta_add_to_list),
                    onClick = onPlaylistClick,
                    modifier = Modifier.weight(1f),
                )
            }
            when {
                downloaderState.isDownloading ->
                    TaVideoWide(
                        icon = CoreR.drawable.ic_download,
                        label = stringResource(CoreR.string.ta_downloading_video),
                        enabled = false,
                        onClick = {},
                        modifier = Modifier.weight(1f),
                    )
                item.isDownloaded() ->
                    TaVideoWide(
                        icon = CoreR.drawable.ic_trash,
                        label = stringResource(CoreR.string.ta_delete_download),
                        onClick = { deleteDialog = true },
                        modifier = Modifier.weight(1f),
                    )
                item.canDownload ->
                    TaVideoWide(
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

/** A square icon button beside play, lit in [onColor] while [on]. */
@Composable
private fun TaVideoSquare(
    @DrawableRes icon: Int,
    label: String,
    on: Boolean,
    onClick: () -> Unit,
    onColor: Color = MaterialTheme.colorScheme.primary,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (on) onColor else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.size(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** A wide button with its icon and word side by side, under play. */
@Composable
private fun TaVideoWide(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.height(44.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacings.small),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
