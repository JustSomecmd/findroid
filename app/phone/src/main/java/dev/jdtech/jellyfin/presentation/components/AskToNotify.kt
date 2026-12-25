package dev.jdtech.jellyfin.presentation.components

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.jdtech.jellyfin.utils.mayNotify

/**
 * Asks to show notifications unless they may show already, for a download's progress, which is in
 * one. The download starts whatever the answer is.
 */
@SuppressLint("InlinedApi")
@Composable
fun rememberAskToNotify(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return { if (!context.mayNotify()) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}
