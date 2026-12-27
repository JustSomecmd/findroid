package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference

/** The setting [preference] as it is, followed as it's changed, here or by another device. */
@Composable
internal inline fun <reified T> AppPreferences.collectAsState(preference: Preference<T>): State<T> =
    remember(preference) { observe(preference) }
        .collectAsStateWithLifecycle(initialValue = remember(preference) { getValue(preference) })
