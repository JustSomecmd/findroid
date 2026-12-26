package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.Intent

sealed interface SettingsEvent {
    data object NavigateToUsers : SettingsEvent

    data object NavigateToServers : SettingsEvent

    data object NavigateToAbout : SettingsEvent

    data class NavigateToSettings(val indexes: List<Int>) : SettingsEvent

    data object NavigateToPlayerButtons : SettingsEvent

    data object NavigateToStorage : SettingsEvent

    data object NavigateToTubeArchivist : SettingsEvent

    data object NavigateToJrwi : SettingsEvent

    data object NavigateToCoordinator : SettingsEvent

    data object NavigateToWatchHistory : SettingsEvent

    data class UpdateTheme(val theme: String) : SettingsEvent

    data class LaunchIntent(val intent: Intent) : SettingsEvent

    /** Opens Android's setting for drawing over other apps. */
    data object AllowOverOtherApps : SettingsEvent

    data object RestartActivity : SettingsEvent

    /** Takes the app's leftover players out of Android's media controls. */
    data object ClearMediaControls : SettingsEvent
}
