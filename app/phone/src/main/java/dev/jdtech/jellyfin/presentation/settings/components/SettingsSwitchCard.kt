package dev.jdtech.jellyfin.presentation.settings.components

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch

@Composable
fun SettingsSwitchCard(
    preference: PreferenceSwitch,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsBaseCard(
        preference = preference,
        text = preference.descriptionStringRes?.let { stringResource(it) },
        onClick = onClick,
        modifier = modifier,
    ) {
        Switch(
            checked = preference.enabled && preference.value,
            onCheckedChange = { onClick() },
            enabled = preference.enabled,
        )
    }
}
