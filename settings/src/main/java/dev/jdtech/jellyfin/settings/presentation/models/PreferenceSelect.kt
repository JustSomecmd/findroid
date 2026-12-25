package dev.jdtech.jellyfin.settings.presentation.models

import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference as PreferenceBackend

data class PreferenceSelect(
    @param:StringRes override val nameStringResource: Int,
    @param:StringRes override val descriptionStringRes: Int? = null,
    @param:DrawableRes override val iconDrawableId: Int? = null,
    override val enabled: Boolean = true,
    override val dependencies: List<PreferenceBackend<Boolean>> = emptyList(),
    val onUpdate: (String?) -> Unit = {},
    val backendPreference: PreferenceBackend<String?>,
    val options: Int,
    val optionValues: Int,
    val optionsIncludeNull: Boolean = false,
    /** Optional array of colors (#RRGGBB, or empty) shown next to each option. */
    @param:ArrayRes val optionColors: Int? = null,
    val value: String? = null,
) : Preference {
    override fun read(appPreferences: AppPreferences) =
        copy(
            enabled = usable(appPreferences),
            value = appPreferences.getValue(backendPreference),
        )

    override fun save(appPreferences: AppPreferences) =
        appPreferences.setValue(backendPreference, value)
}
