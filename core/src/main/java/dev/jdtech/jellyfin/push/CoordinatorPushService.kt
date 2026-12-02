package dev.jdtech.jellyfin.push

import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.work.LiveNotifier
import javax.inject.Inject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import timber.log.Timber

/**
 * Receives what the UnifiedPush distributor (the ntfy app) passes on: the endpoint for the
 * coordinator, and the coordinator's events, decrypted by the connector.
 */
@AndroidEntryPoint
class CoordinatorPushService : PushService() {
    @Inject lateinit var coordinatorPush: CoordinatorPush
    @Inject lateinit var liveNotifier: LiveNotifier

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet
        coordinatorPush.onNewEndpoint(endpoint.url, keys?.pubKey, keys?.auth)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) {
            // The coordinator always encrypts, so this came from someone else
            Timber.w("Dropped a push message that wasn't encrypted")
            return
        }
        liveNotifier.pushed(message.content)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        coordinatorPush.onRegistrationFailed(reason.toString())
    }

    override fun onUnregistered(instance: String) {
        coordinatorPush.onUnregistered()
    }
}
