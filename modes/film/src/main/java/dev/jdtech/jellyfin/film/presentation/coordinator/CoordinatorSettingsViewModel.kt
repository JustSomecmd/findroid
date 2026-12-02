package dev.jdtech.jellyfin.film.presentation.coordinator

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApiException
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorPing
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.push.CoordinatorPush
import dev.jdtech.jellyfin.push.PushStatus
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
    /** UnifiedPush, while the app is closed */
    val push: PushStatus = PushStatus(),
    val pushBusy: Boolean = false,
    /** Why the last test push didn't come, in the push server's words */
    val pushError: String? = null,
) {
    /** Whether the coordinator can push (contract v0.3) */
    val pushOffered: Boolean
        get() = ping?.features?.contains(CoordinatorFeature.UNIFIED_PUSH) == true
}

/**
 * The media coordinator's address and this phone's device token, made on the coordinator's Devices
 * page. Checked with the ping, which names the token's device. Also switches UnifiedPush on and
 * off, for the coordinator's events while the app is closed.
 */
@HiltViewModel
class CoordinatorSettingsViewModel
@Inject
constructor(
    private val appPreferences: AppPreferences,
    private val coordinatorApi: CoordinatorApi,
    private val coordinatorPush: CoordinatorPush,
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
        viewModelScope.launch {
            coordinatorPush.status.collect { push -> _state.update { it.copy(push = push) } }
        }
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
                if (CoordinatorFeature.UNIFIED_PUSH in ping.features) {
                    coordinatorPush.sync()
                    coordinatorPush.check()
                }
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
                // Off the coordinator it was with, while its address and token are still saved
                coordinatorPush.forget()
                appPreferences.setValue(appPreferences.coordinatorUrl, url)
                appPreferences.setValue(appPreferences.coordinatorToken, token)
                coordinatorPush.sync()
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
        _state.update {
            it.copy(connected = false, ping = null, token = "", error = null, refused = false)
        }
        viewModelScope.launch {
            withTimeoutOrNull(FORGET_TIMEOUT_MS) { coordinatorPush.forget() }
            appPreferences.setValue(appPreferences.coordinatorUrl, null)
            appPreferences.setValue(appPreferences.coordinatorToken, null)
        }
    }

    /** Switches push on, asking which distributor to use when the phone has several. */
    fun enablePush(activity: Activity) {
        _state.update { it.copy(pushError = null) }
        coordinatorPush.enable(activity) { found -> if (!found) _messages.trySend(NO_DISTRIBUTOR) }
    }

    fun disablePush() {
        _state.update { it.copy(pushError = null) }
        coordinatorPush.disable()
    }

    /** Has the coordinator push a test message, which shows as a notification. */
    fun testPush() {
        viewModelScope.launch {
            _state.update { it.copy(pushBusy = true, pushError = null) }
            coordinatorPush.sync()
            val error = coordinatorPush.test()
            _state.update { it.copy(pushBusy = false, pushError = error) }
            if (error == null) _messages.send(TEST_SENT)
            coordinatorPush.check()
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
        const val NO_DISTRIBUTOR = "no_distributor"
        const val TEST_SENT = "test_sent"
        private const val FORGET_TIMEOUT_MS = 5_000L
        private const val UNAUTHORIZED = 401
    }
}
