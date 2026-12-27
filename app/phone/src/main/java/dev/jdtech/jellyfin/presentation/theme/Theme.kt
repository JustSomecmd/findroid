package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.jdtech.jellyfin.presentation.utils.collectAsState
import dev.jdtech.jellyfin.settings.domain.AppPreferences

/** The app's theme, by its settings: the accent, and whether the phone's own colors are used. */
@Composable
fun AppTheme(
    preferences: AppPreferences,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val dynamicColor by preferences.collectAsState(preferences.dynamicColors)
    val accent by preferences.collectAsState(preferences.accentColor)
    val context = LocalContext.current
    val colorScheme =
        remember(context, darkTheme, dynamicColor, accent) {
            appColorScheme(context, darkTheme, dynamicColor, accent)
        }
    MaterialTheme(colorScheme = colorScheme, shapes = shapes) {
        CompositionLocalProvider(
            LocalContentColor provides contentColorFor(MaterialTheme.colorScheme.background),
            content = content,
        )
    }
}
