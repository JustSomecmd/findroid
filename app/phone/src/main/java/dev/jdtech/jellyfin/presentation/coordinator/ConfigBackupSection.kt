package dev.jdtech.jellyfin.presentation.coordinator

import android.content.Context
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorClientConfig
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.coordinator.ConfigBackupViewModel
import dev.jdtech.jellyfin.film.presentation.coordinator.KeptConfigsState
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.rememberNowMillis
import dev.jdtech.jellyfin.presentation.tube.timeAgo
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import dev.jdtech.jellyfin.utils.restart
import java.time.OffsetDateTime

/**
 * The file the coordinator keeps of this phone's settings (contract v0.23): when it was last saved,
 * saving it now, and putting one back, of this phone or another.
 */
@Composable
internal fun ConfigBackupSection(viewModel: ConfigBackupViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val kept by viewModel.kept.collectAsStateWithLifecycle()

    ObserveAsEvents(viewModel.restored) {
        Toast.makeText(context, CoreR.string.coordinator_backup_restored, Toast.LENGTH_LONG).show()
        // Some are only read as the app opens, such as the theme
        context.findActivity()?.restart()
    }

    Spacer(Modifier.height(MaterialTheme.spacings.medium))
    Text(
        text = stringResource(CoreR.string.coordinator_backup),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(
        text = stringResource(CoreR.string.coordinator_backup_summary),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text =
            state.savedAt?.let {
                stringResource(
                    CoreR.string.coordinator_backup_saved,
                    timeAgo(it / 1000, rememberNowMillis()),
                )
            } ?: stringResource(CoreR.string.coordinator_backup_never),
        style = MaterialTheme.typography.bodyMedium,
    )
    state.error?.let {
        Text(
            text = stringResource(CoreR.string.coordinator_backup_failed, it),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
        OutlinedButton(onClick = viewModel::saveNow, enabled = !state.saving) {
            Text(stringResource(CoreR.string.coordinator_backup_now))
        }
        OutlinedButton(onClick = viewModel::openKept) {
            Text(stringResource(CoreR.string.coordinator_backup_restore))
        }
    }

    kept?.let {
        KeptConfigsDialog(
            state = it,
            onRestore = viewModel::restore,
            onDismiss = viewModel::closeKept,
        )
    }
}

/** The backups to pick from, the newest first, and then whether to put the picked one back. */
@Composable
private fun KeptConfigsDialog(
    state: KeptConfigsState,
    onRestore: (CoordinatorClientConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var picked by remember { mutableStateOf<CoordinatorClientConfig?>(null) }
    val config = picked
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (config == null) CoreR.string.coordinator_backup_pick
                    else CoreR.string.coordinator_backup_confirm
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                when {
                    config != null ->
                        Text(
                            stringResource(
                                CoreR.string.coordinator_backup_confirm_text,
                                config.device.orEmpty(),
                                savedText(context, config.saved),
                            )
                        )
                    state.configs == null -> CircularProgressIndicator()
                    state.configs.orEmpty().isNotEmpty() ->
                        LazyColumn {
                            items(state.configs.orEmpty(), key = { it.id }) {
                                KeptConfigRow(it) { picked = it }
                            }
                        }
                    state.error == null ->
                        Text(stringResource(CoreR.string.coordinator_backup_none))
                }
                state.error?.let { Text(text = it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (config != null) {
                TextButton(onClick = { onRestore(config) }, enabled = !state.restoring) {
                    if (state.restoring) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else Text(stringResource(CoreR.string.coordinator_backup_restore))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.restoring) {
                Text(stringResource(CoreR.string.cancel))
            }
        },
    )
}

@Composable
private fun KeptConfigRow(config: CoordinatorClientConfig, onClick: () -> Unit) {
    val context = LocalContext.current
    val device = config.device.orEmpty()
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(vertical = MaterialTheme.spacings.small),
    ) {
        Text(
            text =
                if (config.thisDevice) {
                    stringResource(CoreR.string.coordinator_backup_this_phone, device)
                } else device,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text =
                listOfNotNull(savedText(context, config.saved), config.appVersion)
                    .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** "27 Dec 2026, 18:04", the phone's way. */
private fun savedText(context: Context, saved: String?): String {
    val millis =
        saved?.let {
            runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull()
        } ?: return ""
    return DateUtils.formatDateTime(
        context,
        millis,
        DateUtils.FORMAT_SHOW_DATE or
            DateUtils.FORMAT_SHOW_TIME or
            DateUtils.FORMAT_SHOW_YEAR or
            DateUtils.FORMAT_ABBREV_MONTH,
    )
}
