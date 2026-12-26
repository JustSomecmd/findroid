package dev.jdtech.jellyfin.presentation.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.jrwi.JrwiGhostBorder
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShape
import dev.jdtech.jellyfin.presentation.jrwi.jrwiFieldColors
import dev.jdtech.jellyfin.presentation.jrwi.jrwiGhostButtonColors
import dev.jdtech.jellyfin.presentation.theme.spacings

/**
 * A server's address and token as they're filled in, and whether the app is connected with them.
 */
class ServerConnectionState(
    val url: String,
    val token: String,
    val connected: Boolean,
    val checking: Boolean,
    val error: String?,
)

/**
 * The address and token of a server, with the buttons that connect and disconnect it, as the
 * settings of TubeArchivist, the JRWI archiver and the media coordinator start. [connectedText]
 * says what it's connected to, once it is and nothing is wrong. With [jrwi], in the archiver's
 * look.
 */
@Composable
fun ServerConnection(
    state: ServerConnectionState,
    exampleUrl: String,
    tokenHint: String,
    onUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    urlLabel: String = stringResource(CoreR.string.ta_server_address),
    tokenLabel: String = stringResource(CoreR.string.ta_api_token),
    jrwi: Boolean = false,
    connectedText: @Composable () -> Unit,
) {
    var showToken by rememberSaveable { mutableStateOf(false) }
    val fieldShape = if (jrwi) JrwiShape else OutlinedTextFieldDefaults.shape
    val fieldColors = if (jrwi) jrwiFieldColors() else OutlinedTextFieldDefaults.colors()
    val buttonShape = if (jrwi) JrwiShape else ButtonDefaults.shape

    Column(
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = state.url,
            onValueChange = onUrlChange,
            label = { Text(urlLabel) },
            placeholder = { Text(exampleUrl) },
            singleLine = true,
            shape = fieldShape,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.token,
            onValueChange = onTokenChange,
            label = { Text(tokenLabel) },
            singleLine = true,
            shape = fieldShape,
            colors = fieldColors,
            visualTransformation =
                if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(
                        painter =
                            painterResource(
                                if (showToken) CoreR.drawable.ic_eye_off else CoreR.drawable.ic_eye
                            ),
                        contentDescription =
                            stringResource(
                                if (showToken) CoreR.string.hide_shown_text
                                else CoreR.string.show_hidden_text
                            ),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            supportingText = { Text(tokenHint) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.error != null) {
            Text(
                text = state.error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (state.connected) {
            connectedText()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            Button(
                onClick = onConnect,
                enabled = !state.checking && state.url.isNotBlank() && state.token.isNotBlank(),
                shape = buttonShape,
            ) {
                if (state.checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(stringResource(CoreR.string.ta_connect))
                }
            }
            if (state.connected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    shape = buttonShape,
                    colors =
                        if (jrwi) jrwiGhostButtonColors()
                        else ButtonDefaults.outlinedButtonColors(),
                    border = if (jrwi) JrwiGhostBorder else ButtonDefaults.outlinedButtonBorder(),
                ) {
                    Text(stringResource(CoreR.string.ta_disconnect))
                }
            }
        }
    }
}

/** What a server says it is once it's connected, as [ServerConnection] shows it. */
@Composable
fun ConnectedText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}
