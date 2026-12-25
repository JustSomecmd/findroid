package dev.jdtech.jellyfin.presentation.jrwi

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiSettingsViewModel
import dev.jdtech.jellyfin.jrwi.JrwiTranscriptsCheck
import dev.jdtech.jellyfin.presentation.components.BackButton
import dev.jdtech.jellyfin.presentation.settings.components.ConnectedText
import dev.jdtech.jellyfin.presentation.settings.components.ServerConnection
import dev.jdtech.jellyfin.presentation.settings.components.ServerConnectionState
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.utils.ObserveAsEvents

/** The archiver's address and API token. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiSettingsScreen(
    navigateBack: () -> Unit,
    viewModel: JrwiSettingsViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        val context = LocalContext.current
        val state by viewModel.state.collectAsStateWithLifecycle()
        ObserveAsEvents(viewModel.messages) { message ->
            Toast.makeText(context, jrwiMessageText(context, message), Toast.LENGTH_SHORT).show()
        }
        JrwiScaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(CoreR.string.jrwi_archiver)) },
                    navigationIcon = { BackButton(onClick = navigateBack) },
                    windowInsets = TopBarInsets,
                    colors = jrwiTopBarColors(),
                )
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier.padding(innerPadding)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(MaterialTheme.spacings.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            ) {
                Text(
                    text = stringResource(CoreR.string.jrwi_connection_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ServerConnection(
                    state =
                        ServerConnectionState(
                            url = state.url,
                            token = state.token,
                            connected = state.connected,
                            checking = state.checking,
                            error = state.error,
                        ),
                    exampleUrl = "http://192.168.1.10:8090",
                    tokenHint = stringResource(CoreR.string.jrwi_api_token_hint),
                    onUrlChange = viewModel::onUrlChange,
                    onTokenChange = viewModel::onTokenChange,
                    onConnect = { viewModel.connect() },
                    onDisconnect = { viewModel.disconnect() },
                    jrwi = true,
                ) {
                    ConnectedText(
                        state.version?.let {
                            stringResource(CoreR.string.jrwi_connected_version, it)
                        } ?: stringResource(CoreR.string.ta_connected)
                    )
                }
                if (state.connected) {
                    val check by viewModel.transcriptsCheck.collectAsStateWithLifecycle()
                    TranscriptsCheck(check = check, onCheck = viewModel::checkTranscripts)
                    JrwiShowColorSettings()
                }
            }
        }
    }
}

/**
 * A button that checks the transcripts kept with downloads against the archive, with how far it has
 * got while it runs, and what it found once it's done.
 */
@Composable
private fun TranscriptsCheck(check: JrwiTranscriptsCheck?, onCheck: () -> Unit) {
    val running = check?.running == true
    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = Modifier.padding(top = MaterialTheme.spacings.medium),
    ) {
        HorizontalDivider(color = JrwiColors.LineSoft)
        Text(
            text = stringResource(CoreR.string.jrwi_transcripts_check_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
        )
        Text(
            text = stringResource(CoreR.string.jrwi_transcripts_check_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(shape = JrwiShape, onClick = onCheck, enabled = !running) {
            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(
                    if (check.total == 0) stringResource(CoreR.string.jrwi_transcripts_check)
                    else
                        stringResource(
                            CoreR.string.jrwi_transcripts_checking,
                            minOf(check.done + 1, check.total),
                            check.total,
                        )
                )
            } else {
                Text(stringResource(CoreR.string.jrwi_transcripts_check))
            }
        }
        if (check != null && !check.running) {
            Text(text = transcriptsCheckText(check), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What a finished check found, such as "Checked 40 downloads. 3 transcripts updated." */
@Composable
private fun transcriptsCheckText(check: JrwiTranscriptsCheck): String {
    if (check.total == 0) return stringResource(CoreR.string.jrwi_transcripts_nothing)
    val checked =
        pluralStringResource(CoreR.plurals.jrwi_transcripts_checked, check.total, check.total)
    val found =
        listOfNotNull(
            check.updated
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_updated, it, it) },
            check.added
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_added, it, it) },
            check.documents
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_documents, it, it) },
            check.failed
                .takeIf { it > 0 }
                ?.let { pluralStringResource(CoreR.plurals.jrwi_transcripts_failed, it, it) },
        )
    return if (found.isEmpty()) {
        "$checked ${stringResource(CoreR.string.jrwi_transcripts_up_to_date)}"
    } else {
        "$checked ${found.joinToString(", ")}."
    }
}
