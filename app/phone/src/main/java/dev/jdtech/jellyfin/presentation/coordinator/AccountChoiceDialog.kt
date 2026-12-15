package dev.jdtech.jellyfin.presentation.coordinator

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.coordinator.AccountChoiceViewModel

/**
 * Asks once which settings to keep, when this phone meets a coordinator that already holds another
 * device's. Nothing is sent or taken until it's answered; it comes back the next time the app opens
 * if it's dismissed.
 */
@Composable
fun AccountChoiceDialog(viewModel: AccountChoiceViewModel = hiltViewModel()) {
    val needsChoice by viewModel.needsChoice.collectAsStateWithLifecycle()
    if (!needsChoice) return
    AccountChoiceQuestion(
        onSend = viewModel::sendThisPhone,
        onTake = viewModel::takeCoordinators,
        onDismiss = {},
    )
}

@Composable
fun AccountChoiceQuestion(onSend: () -> Unit, onTake: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CoreR.string.coordinator_account_choice_title)) },
        text = { Text(stringResource(CoreR.string.coordinator_account_choice)) },
        confirmButton = {
            TextButton(onClick = onTake) {
                Text(stringResource(CoreR.string.coordinator_account_take))
            }
        },
        dismissButton = {
            TextButton(onClick = onSend) {
                Text(stringResource(CoreR.string.coordinator_account_send))
            }
        },
    )
}
