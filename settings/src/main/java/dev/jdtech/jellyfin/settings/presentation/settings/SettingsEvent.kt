package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.Intent

sealed interface SettingsEvent {
    data object NavigateToUsers : SettingsEvent

    data object NavigateToServers : SettingsEvent

    data object NavigateToAbout : SettingsEvent

    data class NavigateToSettings(val indexes: List<Int>) : SettingsEvent

    data class NavigateToSettingsFileEdit(val filePath: String) : SettingsEvent

    data object NavigateToPlayerButtons : SettingsEvent

    data object NavigateToStorage : SettingsEvent

    data object NavigateToTubeArchivist : SettingsEvent

    data object NavigateToJrwi : SettingsEvent

    data object NavigateToCoordinator : SettingsEvent

    data class UpdateTheme(val theme: String) : SettingsEvent

    data class LaunchIntent(val intent: Intent) : SettingsEvent

    data object RestartActivity : SettingsEvent

    /** Takes the app's leftover players out of Android's media controls. */
    data object ClearMediaControls : SettingsEvent
}
