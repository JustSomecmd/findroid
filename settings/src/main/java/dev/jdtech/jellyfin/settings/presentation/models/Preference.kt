package dev.jdtech.jellyfin.settings.presentation.models

import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference as PreferenceBackend

interface Preference {
    val nameStringResource: Int
    val descriptionStringRes: Int?
    val iconDrawableId: Int?
    val enabled: Boolean
    val dependencies: List<PreferenceBackend<Boolean>>
    val minSdk: Int?
        get() = null

    /** This setting with its value as it's saved now. */
    fun read(appPreferences: AppPreferences): Preference = this

    /** Saves its value. */
    fun save(appPreferences: AppPreferences) = Unit

    /** Whether it can be changed, as the settings it hangs on are on. */
    fun usable(appPreferences: AppPreferences): Boolean =
        enabled && dependencies.all { appPreferences.getValue(it) }
}
