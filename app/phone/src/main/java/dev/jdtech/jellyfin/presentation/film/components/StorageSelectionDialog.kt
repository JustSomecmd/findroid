package dev.jdtech.jellyfin.presentation.film.components

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.components.BaseDialog
import dev.jdtech.jellyfin.presentation.theme.spacings

/** Which of the phone's storages a download goes to, each with the room it has left. */
@Composable
fun StorageSelectionDialog(onSelect: (storageIndex: Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val storages = remember {
        context.getExternalFilesDirs(null).map { dir ->
            val where =
                context.getString(
                    if (Environment.isExternalStorageRemovable(dir)) CoreR.string.external
                    else CoreR.string.internal
                )
            val freeMegabytes = StatFs(dir.path).availableBytes / 1_000_000
            context.getString(CoreR.string.storage_name, where, freeMegabytes)
        }
    }
    BaseDialog(
        title = stringResource(CoreR.string.select_storage_location),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = MaterialTheme.spacings.default)
        ) {
            storages.forEachIndexed { i, storage ->
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(48.dp)
                            .clickable { onSelect(i) }
                            .padding(horizontal = MaterialTheme.spacings.default),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = storage, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

/** Whether there's a choice of where a download goes, such as with an SD card in the phone. */
fun Context.hasSeveralStorages(): Boolean = getExternalFilesDirs(null).size > 1
