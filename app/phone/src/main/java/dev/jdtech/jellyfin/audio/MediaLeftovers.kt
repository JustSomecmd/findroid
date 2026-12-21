package dev.jdtech.jellyfin.audio

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import timber.log.Timber

/** What's left of the app's players in Android's media controls. */
object MediaLeftovers {
    /**
     * Cancels any of the app's media notifications still showing, for when no player of the app is
     * open: what's left of one is a card that no session stands behind any more.
     */
    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.activeNotifications
                .filter { it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
                .forEach { manager.cancel(it.tag, it.id) }
        } catch (e: Exception) {
            Timber.w(e, "Could not read the app's notifications")
        }
    }
}
