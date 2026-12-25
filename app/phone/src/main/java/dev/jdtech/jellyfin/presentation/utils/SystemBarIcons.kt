package dev.jdtech.jellyfin.presentation.utils

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * The phone's own icons at the top and bottom of the window this is in, the app's or a dialog's:
 * light over a page that's dark whatever the theme is ([overDark]), and as the theme has them
 * otherwise.
 */
@Composable
fun SystemBarIcons(overDark: Boolean) {
    val view = LocalView.current
    val window =
        (view.parent as? DialogWindowProvider)?.window ?: LocalActivity.current?.window ?: return
    val darkIcons = !overDark && !isSystemInDarkTheme()
    LaunchedEffect(window, darkIcons) {
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
}
