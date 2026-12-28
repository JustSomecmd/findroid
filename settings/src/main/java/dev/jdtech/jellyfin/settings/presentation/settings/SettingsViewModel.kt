package dev.jdtech.jellyfin.settings.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.presentation.models.Preference
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(private val appPreferences: AppPreferences) :
    ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<SettingsEvent>()
    val events = eventsChannel.receiveAsFlow()

    private val pages = SettingsPages(appPreferences, openPage = ::openPage, send = ::send)

    /** Shows the last of [indexes], the pages' names from the top. */
    fun loadPreferences(indexes: List<Int>) {
        viewModelScope.launch {
            // As they're saved now
            val groups =
                pages.groupsOf(indexes.last()).map { group ->
                    group.copy(preferences = group.preferences.map { it.read(appPreferences) })
                }
            _state.emit(_state.value.copy(preferenceGroups = groups))
        }
    }

    fun onAction(action: SettingsAction) {
        if (action is SettingsAction.OnUpdate) action.preference.save(appPreferences)
    }

    private fun openPage(preference: Preference) =
        send(SettingsEvent.NavigateToSettings(listOf(preference.nameStringResource)))

    private fun send(event: SettingsEvent) {
        viewModelScope.launch { eventsChannel.send(event) }
    }
}
