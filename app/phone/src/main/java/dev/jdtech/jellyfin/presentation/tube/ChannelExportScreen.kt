package dev.jdtech.jellyfin.presentation.tube

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.export.ChannelExportWorker
import dev.jdtech.jellyfin.export.EXPORT_FOLDER
import dev.jdtech.jellyfin.export.ExportPhase
import dev.jdtech.jellyfin.export.ExportState
import dev.jdtech.jellyfin.film.presentation.tube.ChannelExportPageState
import dev.jdtech.jellyfin.film.presentation.tube.ChannelExportViewModel
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import timber.log.Timber

/**
 * Exports whole channels to a folder on the phone or a USB drive: where to, which ones, and how far
 * it is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelExportScreen(
    navigateBack: () -> Unit,
    viewModel: ChannelExportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val export by viewModel.export.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri?
            ->
            tree?.let(viewModel::use)
        }
    val pick: () -> Unit = {
        try {
            picker.launch(state.destination?.tree)
        } catch (e: ActivityNotFoundException) {
            Timber.w(e, "This device has no file picker")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(CoreR.string.channel_export)) },
                navigationIcon = {
                    IconButton(onClick = navigateBack) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = null,
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
            )
        },
        bottomBar = { if (!export.active) ExportBar(state = state, onStart = viewModel::start) },
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        LazyColumn(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            if (export.phase != ExportPhase.NONE) {
                item(key = "export") {
                    ExportCard(
                        export = export,
                        onStop = viewModel::stop,
                        onContinue = viewModel::resume,
                    )
                }
            }
            // While one runs, what's picked can't change it
            if (!export.active) {
                item(key = "destination") { ExportDestinationRow(state = state, onPick = pick) }
                item(key = "search") {
                    ChannelsHeader(
                        state = state,
                        onSearch = viewModel::search,
                        onToggleAll = viewModel::toggleAll,
                    )
                }
                if (state.loading) {
                    item(key = "loading") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier.fillMaxWidth().padding(MaterialTheme.spacings.default),
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                state.error?.let { error ->
                    item(key = "error") {
                        Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
                            Text(text = error, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = viewModel::load) {
                                Text(stringResource(CoreR.string.retry))
                            }
                        }
                    }
                }
                items(state.shown, key = { it.id }, contentType = { "channel" }) { channel ->
                    ChannelRow(
                        channel = channel,
                        selected = channel.id in state.selected,
                        size = state.totals[channel.id]?.mediaSize,
                        onToggle = { viewModel.toggle(channel.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportDestinationRow(state: ChannelExportPageState, onPick: () -> Unit) {
    val destination = state.destination
    Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
        Text(
            text = stringResource(CoreR.string.channel_export_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = MaterialTheme.spacings.medium),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(CoreR.string.channel_export_destination),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text =
                        destination?.name
                            ?: stringResource(CoreR.string.channel_export_no_destination),
                    style = MaterialTheme.typography.bodyLarge,
                )
                destination?.freeBytes?.let {
                    Text(
                        text = stringResource(CoreR.string.channel_export_free, formatBytes(it)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.destinationProblem?.let {
                    Text(
                        text = stringResource(ChannelExportWorker.storageError(it)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            OutlinedButton(onClick = onPick) {
                Text(
                    stringResource(
                        if (destination == null) CoreR.string.channel_export_pick
                        else CoreR.string.channel_export_change
                    )
                )
            }
        }
    }
}

@Composable
private fun ChannelsHeader(
    state: ChannelExportPageState,
    onSearch: (String) -> Unit,
    onToggleAll: () -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = MaterialTheme.spacings.medium)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(CoreR.string.channel_export_channels),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (state.shown.isNotEmpty()) {
                TextButton(onClick = onToggleAll) {
                    Text(
                        stringResource(
                            if (state.shown.all { it.id in state.selected }) {
                                CoreR.string.channel_export_select_none
                            } else CoreR.string.ta_select_all
                        )
                    )
                }
            }
        }
        OutlinedTextField(
            value = state.query,
            onValueChange = onSearch,
            placeholder = { Text(stringResource(CoreR.string.channel_export_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = MaterialTheme.spacings.small),
        )
    }
}

@Composable
private fun ChannelRow(channel: TaChannel, selected: Boolean, size: Long?, onToggle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier =
            Modifier.fillMaxWidth()
                .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
                .padding(horizontal = MaterialTheme.spacings.medium, vertical = 8.dp),
    ) {
        TaAvatar(path = channel.thumbUrl, size = 40.dp)
        Text(
            text = channel.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected && size != null) {
            Text(
                text = formatBytes(size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Checkbox(checked = selected, onCheckedChange = null)
    }
}

/** What's selected, and the button that starts it. */
@Composable
private fun ExportBar(state: ChannelExportPageState, onStart: () -> Unit) {
    if (state.selected.isEmpty()) return
    val bytes = state.bytes
    val videos = state.videos
    val free = state.destination?.freeBytes
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier =
                Modifier.padding(WindowInsets.navigationBars.asPaddingValues())
                    .padding(MaterialTheme.spacings.medium)
        ) {
            if (bytes != null && free != null && bytes > free) {
                Text(
                    text =
                        stringResource(
                            CoreR.string.channel_export_too_little,
                            formatBytes(bytes),
                            formatBytes(free),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = MaterialTheme.spacings.small),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text =
                            stringResource(
                                CoreR.string.channel_export_selected,
                                state.selected.size,
                            ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (bytes != null && videos != null) {
                        Text(
                            text =
                                pluralStringResource(
                                    CoreR.plurals.ta_video_count,
                                    videos.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                                    formatNumber(videos),
                                ) + " · " + formatBytes(bytes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Button(onClick = onStart, enabled = state.destination != null) {
                    Text(stringResource(CoreR.string.channel_export_start))
                }
            }
        }
    }
}

/** The export that runs, or how the last one ended. */
@Composable
private fun ExportCard(export: ExportState, onStop: () -> Unit, onContinue: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            modifier = Modifier.padding(MaterialTheme.spacings.medium),
        ) {
            val progress = export.progress
            Text(
                text =
                    when (export.phase) {
                        ExportPhase.NONE,
                        ExportPhase.WAITING -> stringResource(CoreR.string.channel_export_waiting)
                        ExportPhase.RUNNING ->
                            stringResource(
                                CoreR.string.channel_export_running,
                                progress?.channelName.orEmpty(),
                            )
                        ExportPhase.DONE -> stringResource(CoreR.string.channel_export_done)
                        ExportPhase.STOPPED -> stringResource(CoreR.string.channel_export_stopped)
                        ExportPhase.FAILED -> stringResource(CoreR.string.channel_export_failed)
                    },
                style = MaterialTheme.typography.titleMedium,
            )
            when (export.phase) {
                ExportPhase.RUNNING -> ExportRunning(export)
                ExportPhase.DONE -> ExportEnded(export)
                ExportPhase.FAILED ->
                    Text(
                        text = export.error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                ExportPhase.STOPPED ->
                    Muted(stringResource(CoreR.string.channel_export_stopped_text))
                else -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Muted(stringResource(CoreR.string.channel_export_waiting_text))
                }
            }
            if (export.active) {
                OutlinedButton(onClick = onStop, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(CoreR.string.channel_export_stop))
                }
            } else if (export.unfinished) {
                Button(onClick = onContinue, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(CoreR.string.channel_export_continue))
                }
            }
        }
    }
}

@Composable
private fun ExportRunning(export: ExportState) {
    val progress = export.progress ?: return
    if (progress.channels > 1) {
        Muted(
            stringResource(
                CoreR.string.channel_export_channel_of,
                progress.channel,
                progress.channels,
            )
        )
    }
    if (progress.listing || progress.bytesTotal <= 0) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Muted(
            stringResource(CoreR.string.channel_export_listing) +
                " · " +
                formatNumber(progress.videosTotal.toLong())
        )
        return
    }
    val fraction = (progress.bytesDone.toDouble() / progress.bytesTotal).coerceIn(0.0, 1.0)
    LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
    Text(
        text =
            listOfNotNull(
                    "${formatNumber(progress.videosDone.toLong())} / " +
                        formatNumber(progress.videosTotal.toLong()),
                    "${formatBytes(progress.bytesDone)} / ${formatBytes(progress.bytesTotal)}",
                    export.speed?.let {
                        stringResource(CoreR.string.channel_export_speed, formatBytes(it))
                    },
                )
                .joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
    )
    if (progress.title.isNotEmpty()) {
        Text(
            text = progress.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Muted(stringResource(CoreR.string.channel_export_keep_plugged))
}

@Composable
private fun ExportEnded(export: ExportState) {
    val report = export.report ?: return
    Text(
        text =
            pluralStringResource(
                CoreR.plurals.ta_video_count,
                report.videos,
                formatNumber(report.videos.toLong()),
            ) + " · " + formatBytes(report.bytes),
        style = MaterialTheme.typography.bodyMedium,
    )
    Muted(stringResource(CoreR.string.channel_export_done_text, EXPORT_FOLDER))
    if (report.gaps.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text(
            pluralStringResource(
                CoreR.plurals.channel_export_gaps,
                report.gaps.size,
                report.gaps.size,
            )
        )
    }
    if (open) {
        // The rest are in the export's index.json
        report.gaps.take(MOST_GAPS).forEach { gap ->
            Text(
                text = gap.title.ifEmpty { gap.channelId },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Muted("${gap.what}: ${gap.reason}")
        }
        if (report.gaps.size > MOST_GAPS) Muted("… index.json")
    }
}

@Composable
private fun Muted(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private const val MOST_GAPS = 50
