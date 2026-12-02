package dev.jdtech.jellyfin.film.presentation.coordinator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApiException
import dev.jdtech.jellyfin.coordinator.CoordinatorPing
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CoordinatorSettingsState(
    val url: String = "",
    val token: String = "",
    val connected: Boolean = false,
    val checking: Boolean = false,
    /** What the coordinator said when last asked: its version, features and this token's device. */
    val ping: CoordinatorPing? = null,
    val error: String? = null,
    /** The saved token was refused, taken back on the Devices page, say. */
    val refused: Boolean = false,
)

/**
 * The media coordinator's address and this phone's device token, made on the coordinator's Devices
 * page. Checked with the ping, which names the token's device.
 */
@HiltViewModel
class CoordinatorSettingsViewModel
@Inject
constructor(
    private val appPreferences: AppPreferences,
    private val coordinatorApi: CoordinatorApi,
) : ViewModel() {
    private val _state =
        MutableStateFlow(
            CoordinatorSettingsState(
                url = coordinatorApi.baseUrl.orEmpty(),
                token = coordinatorApi.token.orEmpty(),
                connected = coordinatorApi.isConfigured,
            )
        )
    val state = _state.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        if (coordinatorApi.isConfigured) refresh()
    }

    fun onUrlChange(url: String) = _state.update { it.copy(url = url, error = null) }

    fun onTokenChange(token: String) = _state.update { it.copy(token = token, error = null) }

    /** Asks the saved coordinator again, to show its version and whose the token is. */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(checking = true, error = null) }
            try {
                val ping = coordinatorApi.getPing()
                _state.update { it.copy(checking = false, ping = ping, refused = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        checking = false,
                        error = e.errorText(),
                        refused = e is CoordinatorApiException && e.code == UNAUTHORIZED,
                    )
                }
            }
        }
    }

    /** Checks the address and token, and saves them if the coordinator accepts the token. */
    fun connect() {
        val url = normalizeUrl(_state.value.url)
        val token = _state.value.token.trim()
        if (url.isEmpty() || token.isEmpty()) return
        _state.update { it.copy(url = url, checking = true, error = null) }
        viewModelScope.launch {
            try {
                val ping = coordinatorApi.check(url, token)
                appPreferences.setValue(appPreferences.coordinatorUrl, url)
                appPreferences.setValue(appPreferences.coordinatorToken, token)
                _state.update {
                    it.copy(checking = false, connected = true, ping = ping, refused = false)
                }
                _messages.send(SAVED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, error = e.errorText()) }
            }
        }
    }

    fun disconnect() {
        appPreferences.setValue(appPreferences.coordinatorUrl, null)
        appPreferences.setValue(appPreferences.coordinatorToken, null)
        _state.update {
            it.copy(connected = false, ping = null, token = "", error = null, refused = false)
        }
    }

    private fun normalizeUrl(input: String): String {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed
        else "http://$trimmed"
    }

    companion object {
        const val SAVED = "saved"
        private const val UNAUTHORIZED = 401
    }
}
