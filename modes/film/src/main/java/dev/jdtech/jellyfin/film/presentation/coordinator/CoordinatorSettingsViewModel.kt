package dev.jdtech.jellyfin.film.presentation.coordinator

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.account.ConfigBackup
import dev.jdtech.jellyfin.account.CoordinatorAccount
import dev.jdtech.jellyfin.account.SharedGroup
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApiException
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorPing
import dev.jdtech.jellyfin.coordinator.CoordinatorWatchedRule
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.push.CoordinatorPush
import dev.jdtech.jellyfin.push.PushStatus
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.tubearchivist.TaTopics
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
    /** This phone's settings and the coordinator's differ, and the user picks which to keep */
    val needsChoice: Boolean = false,
    /** The groups of shared settings kept for this phone only */
    val deviceOnly: Set<SharedGroup> = emptySet(),
    /** Servers the coordinator has an address for that this phone hasn't set up */
    val offeredServers: List<OfferedServer> = emptyList(),
    /** When TubeArchivist videos count as watched, with who changed it last (contract v0.15) */
    val watchedRule: CoordinatorWatchedRule? = null,
    val watchedRuleBusy: Boolean = false,
    /** Why the rule couldn't be changed, in the coordinator's words */
    val watchedRuleError: String? = null,
    /** Why it couldn't be changed from how many videos a channel is on the Channels tab */
    val topicRuleError: String? = null,
) {
    /** Whether the coordinator gives channels' subscriber counts (contract v0.10) */
    val subscribersOffered: Boolean
        get() = ping?.features?.contains(CoordinatorFeature.CHANNEL_SIZES) == true

    /** Whether they're YouTube's own, read once a day, rather than TubeArchivist's (v0.21) */
    val subscribersFromYoutube: Boolean
        get() = ping?.features?.contains(YOUTUBE_CHANNELS) == true

    /** Whether the coordinator keeps its own watched rule for TubeArchivist videos (v0.15) */
    val watchedRuleOffered: Boolean
        get() = ping?.features?.contains(CoordinatorFeature.WATCHED_RULE) == true

    /** Whether the coordinator keeps shared settings (contract v0.8) */
    val settingsOffered: Boolean
        get() = ping?.features?.contains(CoordinatorFeature.SETTINGS) == true

    /** Whether the coordinator keeps each app's configuration as a file (contract v0.23) */
    val backupOffered: Boolean
        get() = ping?.features?.contains(CoordinatorFeature.CLIENT_CONFIGS) == true

    /** Whether the coordinator can push (contract v0.3) */
    val pushOffered: Boolean
        get() = ping?.features?.contains(CoordinatorFeature.UNIFIED_PUSH) == true
}

/** A server's address the coordinator gave, for a server this phone hasn't set up. */
data class OfferedServer(val server: OfferedServer.Kind, val url: String) {
    enum class Kind {
        TUBEARCHIVIST,
        ARCHIVER,
    }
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
    private val account: CoordinatorAccount,
    private val taTopics: TaTopics,
    private val configBackup: ConfigBackup,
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

    /** Whether channels' subscriber counts are the coordinator's, rather than TubeArchivist's. */
    val coordinatorSubscribers =
        appPreferences.stateOf(appPreferences.coordinatorSubscribers, viewModelScope)

    fun setCoordinatorSubscribers(coordinators: Boolean) =
        appPreferences.setValue(appPreferences.coordinatorSubscribers, coordinators)

    /** The topics, for from how many videos a channel is on the Channels tab; null without any. */
    val topics = taTopics.all

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        if (coordinatorApi.isConfigured) refresh()
        viewModelScope.launch {
            coordinatorPush.status.collect { push -> _state.update { it.copy(push = push) } }
        }
        viewModelScope.launch {
            account.needsChoice.collect { needs -> _state.update { it.copy(needsChoice = needs) } }
        }
        viewModelScope.launch {
            account.deviceOnly.collect { groups -> _state.update { it.copy(deviceOnly = groups) } }
        }
    }

    /** The user's pick: this phone's settings go to the coordinator. */
    fun sendThisPhone() = account.sendThisPhone()

    /** The user's pick: the coordinator's settings come to this phone. */
    fun takeCoordinators() = account.takeCoordinators()

    fun setDeviceOnly(group: SharedGroup, only: Boolean) = account.setDeviceOnly(group, only)

    /** Fills in a server's address from the coordinator; its token is entered as before. */
    fun useServer(offered: OfferedServer) {
        val preference =
            when (offered.server) {
                OfferedServer.Kind.TUBEARCHIVIST -> appPreferences.tubeArchivistUrl
                OfferedServer.Kind.ARCHIVER -> appPreferences.jrwiUrl
            }
        appPreferences.setValue(preference, offered.url)
        _state.update { state ->
            state.copy(offeredServers = state.offeredServers.filter { it.server != offered.server })
        }
        _messages.trySend(
            when (offered.server) {
                OfferedServer.Kind.TUBEARCHIVIST -> SERVER_TA_FILLED
                OfferedServer.Kind.ARCHIVER -> SERVER_ARCHIVER_FILLED
            }
        )
    }

    /**
     * Changes when TubeArchivist videos count as watched, on the coordinator for every device: with
     * at most [leftSeconds] left, or the last [shortPercent] of a shorter video.
     */
    fun setWatchedRule(leftSeconds: Double, shortPercent: Double) {
        viewModelScope.launch {
            _state.update { it.copy(watchedRuleBusy = true, watchedRuleError = null) }
            try {
                val rule = coordinatorApi.setWatchedRule(leftSeconds, shortPercent)
                _state.update { it.copy(watchedRule = rule, watchedRuleBusy = false) }
                _messages.send(RULE_SAVED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(watchedRuleBusy = false, watchedRuleError = e.errorText()) }
            }
        }
    }

    /**
     * Has a channel on the Channels tab by itself from [videos] videos on, on the coordinator for
     * every device; null for never.
     */
    fun setTopicRule(videos: Int?) {
        viewModelScope.launch {
            _state.update { it.copy(topicRuleError = null) }
            try {
                taTopics.setRule(videos)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(topicRuleError = e.errorText()) }
            }
        }
    }

    // The coordinator's watched rule, with who changed it last
    private suspend fun watchedRule(ping: CoordinatorPing) {
        if (CoordinatorFeature.WATCHED_RULE !in ping.features) {
            _state.update { it.copy(watchedRule = null) }
            return
        }
        val rule =
            try {
                coordinatorApi.getWatchedRule()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ping.watchedRule
            }
        _state.update { it.copy(watchedRule = rule) }
    }

    // The account's parts, once the coordinator has said what it has
    private suspend fun account(ping: CoordinatorPing) {
        if (CoordinatorFeature.SETTINGS in ping.features) account.refresh()
        if (CoordinatorFeature.SERVER_ADDRESSES !in ping.features) return
        val servers =
            try {
                coordinatorApi.getServers()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return
            }
        fun missing(preference: Preference<String?>) =
            appPreferences.getValue(preference).isNullOrBlank()
        val offered = buildList {
            servers.tubearchivist
                ?.url
                ?.takeIf { missing(appPreferences.tubeArchivistUrl) }
                ?.let { add(OfferedServer(OfferedServer.Kind.TUBEARCHIVIST, it)) }
            servers.archiver
                ?.url
                ?.takeIf { missing(appPreferences.jrwiUrl) }
                ?.let { add(OfferedServer(OfferedServer.Kind.ARCHIVER, it)) }
        }
        _state.update { it.copy(offeredServers = offered) }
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
                account(ping)
                watchedRule(ping)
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
                configBackup.coordinatorChanged()
                coordinatorPush.sync()
                _state.update {
                    it.copy(checking = false, connected = true, ping = ping, refused = false)
                }
                _messages.send(SAVED)
                account(ping)
                watchedRule(ping)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, error = e.errorText()) }
            }
        }
    }

    fun disconnect() {
        _state.update {
            it.copy(
                connected = false,
                ping = null,
                token = "",
                error = null,
                refused = false,
                offeredServers = emptyList(),
            )
        }
        viewModelScope.launch {
            withTimeoutOrNull(FORGET_TIMEOUT_MS) { coordinatorPush.forget() }
            appPreferences.setValue(appPreferences.coordinatorUrl, null)
            appPreferences.setValue(appPreferences.coordinatorToken, null)
            account.refresh()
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
        const val SERVER_TA_FILLED = "server_ta_filled"
        const val SERVER_ARCHIVER_FILLED = "server_archiver_filled"
        const val RULE_SAVED = "rule_saved"
        private const val FORGET_TIMEOUT_MS = 5_000L
        private const val UNAUTHORIZED = 401
    }
}

/** Coordinator 0.26.0: every channel as its page on YouTube has it, its subscribers among it. */
private const val YOUTUBE_CHANNELS = "youtube_channels"
