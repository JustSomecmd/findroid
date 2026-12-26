package dev.jdtech.jellyfin.film.presentation.jrwi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Whether the archiver is set up, which adds the JRWI tab, and its address for its images. */
@HiltViewModel
class JrwiNavViewModel @Inject constructor(appPreferences: AppPreferences, jrwiApi: JrwiApi) :
    ViewModel() {
    val baseUrl =
        combine(
                appPreferences.observe(appPreferences.jrwiUrl),
                appPreferences.observe(appPreferences.jrwiToken),
            ) { url, token ->
                url?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() && !token.isNullOrBlank() }
            }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                jrwiApi.baseUrl.takeIf { jrwiApi.isConfigured },
            )

    /** Whether the bottom bar's double tap and hold are swapped (Settings > Interface). */
    val barGesturesSwapped =
        appPreferences
            .observe(appPreferences.barGesturesSwapped)
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                appPreferences.getValue(appPreferences.barGesturesSwapped),
            )

    /** Whether Home and Downloads always open on the phone's side (Settings > Interface). */
    val tabsOpenOnPhone =
        appPreferences
            .observe(appPreferences.tabsOpenOnPhone)
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                appPreferences.getValue(appPreferences.tabsOpenOnPhone),
            )
}
