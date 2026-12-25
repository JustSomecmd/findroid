package dev.jdtech.jellyfin.presentation.jrwi

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiPageDownload
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiPageDownloadResult
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowPage
import dev.jdtech.jellyfin.presentation.components.rememberAskToNotify
import dev.jdtech.jellyfin.presentation.film.components.StorageSelectionDialog
import dev.jdtech.jellyfin.presentation.film.components.hasSeveralStorages
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode

/**
 * What a page's download button says: "Download season" on a season's page, "Download show" on the
 * episodes of a show with one season, and "Download all" on its Just Rolled With It. Other pages,
 * such as the extras, have none, and in offline mode none does.
 */
@Composable
internal fun pageDownloadLabel(page: JrwiShowPage): String? =
    when {
        LocalOfflineMode.current -> null
        page.tab != "episodes" && page.tab != "aftershow" -> null
        page.season != null -> stringResource(CoreR.string.jrwi_download_season)
        page.tab == "episodes" -> stringResource(CoreR.string.jrwi_download_show)
        else -> stringResource(CoreR.string.jrwi_download_all)
    }

/**
 * Puts the page's episodes in the download queue, after its pop-up. Their progress shows in a
 * notification, which needs asking for on Android 13 and newer; the downloads start either way.
 */
@Composable
internal fun JrwiPageDownloadButton(label: String, busy: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val askToNotify = rememberAskToNotify()
    OutlinedButton(
        shape = JrwiShape,
        border = JrwiGhostBorder,
        colors = jrwiGhostButtonColors(),
        enabled = !busy,
        onClick = {
            askToNotify()
            onClick()
        },
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                painter = painterResource(CoreR.drawable.ic_download),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        Text(label)
    }
}

/**
 * The pop-up for downloading a page whole: the audio or the archived videos, when the page has
 * both, then with or without the posts' files, as an episode's own download asks. Videos go to the
 * storage picked when the phone has more than one.
 */
@Composable
internal fun JrwiPageDownloadDialog(
    download: JrwiPageDownload,
    onDownload: (video: Boolean, withFiles: Boolean, storageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val both = download.audioCount > 0 && download.videoCount > 0
    var video by remember(download) { mutableStateOf(download.audioCount == 0) }
    // The files choice, waiting for the storage to be picked
    var storageFor by remember(download) { mutableStateOf<Boolean?>(null) }
    val waiting = storageFor
    if (waiting != null) {
        StorageSelectionDialog(
            onSelect = { index -> onDownload(true, waiting, index) },
            onDismiss = onDismiss,
        )
        return
    }
    val choose: (Boolean) -> Unit = { withFiles ->
        if (video && context.hasSeveralStorages()) storageFor = withFiles
        else onDownload(video, withFiles, 0)
    }
    // Every episode comes, those without the version picked in their other one
    val count = download.items.size
    val other = count - (if (video) download.videoCount else download.audioCount)
    AlertDialog(
        title = {
            Text(pluralStringResource(CoreR.plurals.jrwi_download_page_title, count, count))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium)) {
                if (both) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)
                    ) {
                        listOf(false, true).forEach { isVideo ->
                            val number = if (isVideo) download.videoCount else download.audioCount
                            val name =
                                stringResource(
                                    if (isVideo) CoreR.string.jrwi_video
                                    else CoreR.string.jrwi_audio
                                )
                            FilterChip(
                                selected = video == isVideo,
                                onClick = { video = isVideo },
                                label = {
                                    Text(
                                        stringResource(
                                            CoreR.string.jrwi_version_count,
                                            name,
                                            number,
                                        )
                                    )
                                },
                                shape = JrwiPillShape,
                            )
                        }
                    }
                }
                if (other > 0) {
                    Text(
                        pluralStringResource(
                            if (video) CoreR.plurals.jrwi_download_page_as_audio
                            else CoreR.plurals.jrwi_download_page_as_video,
                            other,
                            other,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(stringResource(CoreR.string.jrwi_download_page_files_text))
            }
        },
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { choose(true) }) {
                Text(stringResource(CoreR.string.jrwi_download_with_files))
            }
        },
        dismissButton = {
            TextButton(onClick = { choose(false) }) {
                Text(stringResource(CoreR.string.jrwi_download_without_files))
            }
        },
    )
}

/** What came of downloading a page whole, as a short note. */
internal fun pageDownloadText(context: Context, result: JrwiPageDownloadResult): String {
    val resources = context.resources
    return when (result) {
        is JrwiPageDownloadResult.Added ->
            listOfNotNull(
                    result.added
                        .takeIf { it > 0 }
                        ?.let {
                            resources.getQuantityString(
                                CoreR.plurals.jrwi_download_page_added,
                                it,
                                it,
                            )
                        },
                    result.missing
                        .takeIf { it > 0 }
                        ?.let {
                            resources.getQuantityString(
                                CoreR.plurals.jrwi_download_page_missing,
                                it,
                                it,
                            )
                        },
                )
                .joinToString(" ")
        JrwiPageDownloadResult.AllThere ->
            context.getString(CoreR.string.jrwi_download_page_all_there)
        JrwiPageDownloadResult.NothingToDownload ->
            context.getString(CoreR.string.jrwi_download_page_nothing)
        is JrwiPageDownloadResult.Failed ->
            listOfNotNull(
                    result.added
                        .takeIf { it > 0 }
                        ?.let {
                            resources.getQuantityString(
                                CoreR.plurals.jrwi_download_page_added,
                                it,
                                it,
                            )
                        },
                    result.error.asString(resources),
                )
                .joinToString(" ")
    }
}
