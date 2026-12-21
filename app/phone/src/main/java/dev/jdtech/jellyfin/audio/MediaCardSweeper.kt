package dev.jdtech.jellyfin.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import dev.jdtech.jellyfin.core.R as CoreR
import timber.log.Timber

/**
 * Takes the app's leftover card out of Android's media controls.
 *
 * When a player's session ends, Android keeps its card as one for carrying on, if the app said it
 * could carry on when the card was made. Once what played is finished, there's nothing to carry on
 * with: the card stays, still naming it, and its play does nothing, until the phone restarts. Only
 * a new card from the app takes its place, so this puts one up for a moment and takes it down
 * again. Asked then whether it can carry on, the app says no, and Android drops the card as well.
 */
object MediaCardSweeper {
    private const val CHANNEL_ID = "media_controls_sweep"
    private const val NOTIFICATION_ID = 4240

    // Long enough for Android's media controls to make the card from the notification
    private const val SHOWN_MS = 1_000L

    private val handler = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null

    fun sweep(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        if (session != null) return
        try {
            manager.createNotificationChannel(
                NotificationChannel(
                        CHANNEL_ID,
                        app.getString(CoreR.string.media_controls_sweep_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    )
                    .apply { setShowBadge(false) }
            )
            val sweeping =
                MediaSession(app, "Tubedroid sweep").apply {
                    setMetadata(
                        MediaMetadata.Builder()
                            .putString(
                                MediaMetadata.METADATA_KEY_TITLE,
                                app.getString(CoreR.string.media_controls_sweep_title),
                            )
                            .build()
                    )
                    setPlaybackState(
                        PlaybackState.Builder()
                            .setState(PlaybackState.STATE_STOPPED, 0L, 0f)
                            .build()
                    )
                    isActive = true
                }
            session = sweeping
            val notification =
                Notification.Builder(app, CHANNEL_ID)
                    .setSmallIcon(CoreR.drawable.ic_play)
                    .setContentTitle(app.getString(CoreR.string.media_controls_sweep_title))
                    .setStyle(Notification.MediaStyle().setMediaSession(sweeping.sessionToken))
                    .setOnlyAlertOnce(true)
                    .build()
            manager.notify(NOTIFICATION_ID, notification)
            handler.postDelayed({ takeDown(manager) }, SHOWN_MS)
        } catch (e: Exception) {
            Timber.w(e, "Could not clear the media controls")
            takeDown(manager)
        }
    }

    private fun takeDown(manager: NotificationManager) {
        manager.cancel(NOTIFICATION_ID)
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null
    }

    /**
     * Cancels any of the app's media notifications still showing, for when no player of the app is
     * open: what's left of one is a card that no session stands behind any more.
     */
    fun cancelLeftovers(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        try {
            manager.activeNotifications
                .filter { it.id != NOTIFICATION_ID }
                .filter { it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
                .forEach { manager.cancel(it.tag, it.id) }
        } catch (e: Exception) {
            Timber.w(e, "Could not read the app's notifications")
        }
    }
}
