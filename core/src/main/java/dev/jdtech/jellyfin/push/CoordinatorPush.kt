package dev.jdtech.jellyfin.push

import android.app.Activity
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorApiException
import dev.jdtech.jellyfin.coordinator.CoordinatorEventType
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorPushState
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.unifiedpush.android.connector.UnifiedPush
import timber.log.Timber

/** Where push stands, for Settings. */
data class PushStatus(
    /** Switched on in Settings */
    val enabled: Boolean = false,
    /** The distributor (the ntfy app, say) has given an endpoint */
    val endpoint: String? = null,
    /** The coordinator has this endpoint for this device */
    val registered: Boolean = false,
    /** What last went wrong, if anything */
    val error: String? = null,
)

/**
 * UnifiedPush for the media coordinator's events (contract v0.3): asks the distributor on the phone
 * (the ntfy app) for an endpoint, hands it to the coordinator with the registration's keys, and
 * keeps the two in step. While the coordinator has the endpoint, it pushes `ta_blocked` and
 * `jellyfin_item_added` (among others) while the app is closed, so the checks every 15 minutes step
 * aside.
 */
@Singleton
class CoordinatorPush
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val coordinatorApi: CoordinatorApi,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<PushStatus> = _status.asStateFlow()

    /** Asks for the endpoint again as the app starts, as UnifiedPush asks apps to do. */
    fun start() {
        if (!enabled) return
        if (UnifiedPush.getAckDistributor(context) == null) return
        try {
            UnifiedPush.register(context)
        } catch (e: Exception) {
            Timber.w(e, "Could not ask the distributor for an endpoint")
        }
        scope.launch { sync() }
    }

    /**
     * Switches push on: picks the distributor (asking only when there are several) and asks it for
     * an endpoint. [done] gets false when the phone has no distributor.
     */
    fun enable(activity: Activity, done: (Boolean) -> Unit) {
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { found ->
            if (found) {
                prefs.edit().putBoolean(KEY_ENABLED, true).apply()
                UnifiedPush.register(context)
            }
            _status.value = readStatus()
            done(found)
        }
    }

    /** Switches push off, here, on the distributor and on the coordinator. */
    fun disable() {
        prefs.edit().putBoolean(KEY_ENABLED, false).apply()
        try {
            UnifiedPush.unregister(context)
        } catch (e: Exception) {
            Timber.w(e, "Could not unregister from the distributor")
        }
        scope.launch {
            forget()
            clearEndpoint()
        }
    }

    /**
     * Takes the endpoint off the coordinator, before its address or token are changed or removed.
     * The endpoint itself is kept, to be handed to the next coordinator.
     */
    suspend fun forget() {
        if (prefs.getString(KEY_SENT_TO, null) == null) return
        try {
            coordinatorApi.deletePush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not take the push endpoint off the coordinator")
        }
        prefs.edit().remove(KEY_SENT_TO).apply()
        _status.value = readStatus()
    }

    /**
     * Hands the endpoint to the coordinator if it doesn't have it yet: after a new endpoint, a new
     * coordinator or token, or once the coordinator offers push.
     */
    suspend fun sync(force: Boolean = false) = lock.withLock {
        val endpoint = prefs.getString(KEY_ENDPOINT, null)
        val p256dh = prefs.getString(KEY_P256DH, null)
        val auth = prefs.getString(KEY_AUTH, null)
        val target = target()
        if (!enabled || endpoint == null || p256dh == null || auth == null || target == null) {
            return@withLock
        }
        // Sent again when the types the phone asks for change, as in an update
        val sentTo = target + "|" + PUSHED_TYPES.joinToString(",")
        if (!force && prefs.getString(KEY_SENT_TO, null) == sentTo) return@withLock
        if (!coordinatorApi.has(CoordinatorFeature.UNIFIED_PUSH, fresh = true)) {
            prefs.edit().remove(KEY_SENT_TO).apply()
            _status.value = readStatus()
            return@withLock
        }
        try {
            coordinatorApi.registerPush(endpoint, p256dh, auth, PUSHED_TYPES)
            prefs.edit().putString(KEY_SENT_TO, sentTo).remove(KEY_ERROR).apply()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not hand the push endpoint to the coordinator")
            prefs.edit().remove(KEY_SENT_TO).putString(KEY_ERROR, e.message).apply()
        }
        _status.value = readStatus()
    }

    /** What the coordinator has for this device, to show in Settings. */
    suspend fun check(): CoordinatorPushState? {
        val state =
            try {
                coordinatorApi.getPush()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return null
            }
        val endpoint = prefs.getString(KEY_ENDPOINT, null)
        val target = target()
        val has = state.push?.endpoint != null && state.push?.endpoint == endpoint
        // Dropped on the coordinator (the push server answered 410, say): hand it over again
        if (!has && prefs.getString(KEY_SENT_TO, null) == target) {
            prefs.edit().remove(KEY_SENT_TO).apply()
            sync()
        } else {
            prefs.edit().putString(KEY_ERROR, state.push?.lastError).apply()
            _status.value = readStatus()
        }
        return state
    }

    /** Has the coordinator push a test message now; the error's words when it couldn't. */
    suspend fun test(): String? =
        try {
            coordinatorApi.testPush()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: CoordinatorApiException) {
            e.message
        } catch (e: Exception) {
            e.message ?: e.javaClass.simpleName
        }

    /**
     * Whether the coordinator pushes to this phone now, so a check every 15 minutes can step aside
     * for an event type the coordinator has.
     */
    val isActive: Boolean
        get() = enabled && target()?.let { it == prefs.getString(KEY_SENT_TO, null) } == true

    // From the push service

    internal fun onNewEndpoint(url: String, p256dh: String?, auth: String?) {
        if (p256dh == null || auth == null) {
            // Without keys the coordinator can't encrypt for us, and UnifiedPush needs it to
            prefs.edit().putString(KEY_ERROR, "The distributor gave no encryption keys").apply()
            _status.value = readStatus()
            return
        }
        val same =
            prefs.getString(KEY_ENDPOINT, null) == url &&
                prefs.getString(KEY_P256DH, null) == p256dh &&
                prefs.getString(KEY_AUTH, null) == auth
        val editor =
            prefs
                .edit()
                .putString(KEY_ENDPOINT, url)
                .putString(KEY_P256DH, p256dh)
                .putString(KEY_AUTH, auth)
        if (!same) editor.remove(KEY_SENT_TO)
        editor.apply()
        _status.value = readStatus()
        scope.launch { sync() }
    }

    internal fun onRegistrationFailed(reason: String) {
        prefs.edit().putString(KEY_ERROR, reason).apply()
        _status.value = readStatus()
    }

    internal fun onUnregistered() {
        // The distributor was removed, or dropped us: off until switched on again
        prefs.edit().putBoolean(KEY_ENABLED, false).apply()
        scope.launch {
            forget()
            clearEndpoint()
        }
    }

    private fun clearEndpoint() {
        prefs.edit().remove(KEY_ENDPOINT).remove(KEY_P256DH).remove(KEY_AUTH).apply()
        _status.value = readStatus()
    }

    private val enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)

    // The coordinator and token the endpoint went to, the token hashed so it isn't kept twice
    private fun target(): String? {
        val base = coordinatorApi.baseUrl ?: return null
        val token = coordinatorApi.token ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
        return base + "#" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun readStatus() =
        PushStatus(
            enabled = enabled,
            endpoint = prefs.getString(KEY_ENDPOINT, null),
            registered = isActive,
            error = prefs.getString(KEY_ERROR, null),
        )

    private companion object {
        const val PREFS_NAME = "coordinator_push"
        const val KEY_ENABLED = "enabled"
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_P256DH = "p256dh"
        const val KEY_AUTH = "auth"
        const val KEY_SENT_TO = "sent_to"
        const val KEY_ERROR = "error"

        // Only what the phone shows while closed: the coordinator's default also pushes every
        // download, which the phone doesn't tell of, and push servers limit messages a day
        val PUSHED_TYPES =
            listOf(
                CoordinatorEventType.TA_BLOCKED,
                CoordinatorEventType.JELLYFIN_ITEM_ADDED,
                CoordinatorEventType.VIDEO_REMOVED,
                // Phase 6: only ever made for a device holding the copy
                CoordinatorEventType.HELD_VIDEO_HANDED_OVER,
                CoordinatorEventType.HELD_TRANSCRIPT_CHANGED,
            )
    }
}
