package dev.jdtech.jellyfin.presentation.utils

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.restart
import javax.inject.Inject

/**
 * The reminder in the main tabs' bars that the app is in offline mode: the Offline Mode setting's
 * icon, in the accent. A tap says what that means, with Go online, which turns it off and starts
 * the app again, as the setting does.
 */
@Composable
fun OfflineModeButton(shape: Shape, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(
        onClick = { open = true },
        modifier = modifier.fillMaxHeight().aspectRatio(1f),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_server_off),
                contentDescription = stringResource(CoreR.string.offline_mode),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
    if (open) OfflineModeDialog(onDismiss = { open = false })
}

@Composable
private fun OfflineModeDialog(
    onDismiss: () -> Unit,
    viewModel: OfflineModeViewModel = hiltViewModel(),
) {
    val switchTo = rememberOfflineModeSwitch(viewModel)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(CoreR.drawable.ic_server_off), contentDescription = null) },
        title = { Text(stringResource(CoreR.string.offline_mode)) },
        text = { Text(stringResource(CoreR.string.offline_mode_reminder)) },
        confirmButton = {
            TextButton(onClick = { switchTo(false) }) {
                Text(stringResource(CoreR.string.offline_mode_go_online))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.close)) }
        },
    )
}

/** Turns offline mode on or off and starts the app again, as the setting does. */
@Composable
fun rememberOfflineModeSwitch(
    viewModel: OfflineModeViewModel = hiltViewModel()
): (on: Boolean) -> Unit {
    val context = LocalContext.current
    return { on ->
        viewModel.set(on)
        try {
            (context as Activity).restart()
        } catch (_: Exception) {}
    }
}

@HiltViewModel
class OfflineModeViewModel @Inject constructor(private val appPreferences: AppPreferences) :
    ViewModel() {
    /** Turns offline mode on or off, as the setting does; the app starts again after. */
    fun set(on: Boolean) {
        appPreferences.setValue(appPreferences.offlineMode, on)
    }
}
