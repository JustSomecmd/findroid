package dev.jdtech.jellyfin.settings.presentation.models

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference as PreferenceBackend

data class PreferenceSwitch(
    @param:StringRes override val nameStringResource: Int,
    @param:StringRes override val descriptionStringRes: Int? = null,
    @param:DrawableRes override val iconDrawableId: Int? = null,
    override val enabled: Boolean = true,
    override val dependencies: List<PreferenceBackend<Boolean>> = emptyList(),
    val onClick: (PreferenceSwitch) -> Unit = {},
    val backendPreference: PreferenceBackend<Boolean>,
    val value: Boolean = false,
) : Preference {
    override fun read(appPreferences: AppPreferences) =
        copy(
            enabled = usable(appPreferences),
            value = appPreferences.getValue(backendPreference),
        )

    override fun save(appPreferences: AppPreferences) =
        appPreferences.setValue(backendPreference, value)
}
