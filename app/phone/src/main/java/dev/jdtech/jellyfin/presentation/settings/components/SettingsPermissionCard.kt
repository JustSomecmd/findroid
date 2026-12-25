package dev.jdtech.jellyfin.presentation.settings.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.settings.presentation.models.PreferencePermission
import dev.jdtech.jellyfin.utils.isPermissionGranted
import dev.jdtech.jellyfin.utils.openAppSettings
import dev.jdtech.jellyfin.utils.shouldShowPermissionRationale

@Composable
fun SettingsPermissionCard(
    preference: PreferencePermission,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var isGranted by remember {
        mutableStateOf(isPermissionGranted(context, preference.permission))
    }

    // Refresh the status when returning to the screen, e.g. after visiting the system settings.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isGranted = isPermissionGranted(context, preference.permission)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            isGranted = granted
            if (!granted) {
                val activity = context as? Activity
                if (
                    activity != null &&
                        !shouldShowPermissionRationale(activity, preference.permission)
                ) {
                    // The system dialog is suppressed ("don't ask again").
                    openAppSettings(context)
                }
            }
        }

    SettingsBaseCard(
        preference = preference,
        text = preference.descriptionStringRes?.let { stringResource(it) },
        onClick = {
            if (!isGranted) {
                launcher.launch(preference.permission.id)
            }
        },
        modifier = modifier,
    ) {
        Icon(
            painter =
                painterResource(
                    if (isGranted) {
                        CoreR.drawable.ic_check
                    } else {
                        CoreR.drawable.ic_x
                    }
                ),
            contentDescription =
                stringResource(
                    if (isGranted) {
                        SettingsR.string.permission_status_granted
                    } else {
                        SettingsR.string.permission_status_denied
                    }
                ),
            tint =
                if (isGranted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
        )
    }
}
