package dev.jdtech.jellyfin

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.PlayedDownload
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.presentation.components.PlayedDownloadPopup
import dev.jdtech.jellyfin.presentation.theme.AppTheme
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.mayNotify
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Asks whether to delete a played download over other apps, when it played to its end in the small
 * window (picture-in-picture) with nothing else of the app on screen: the same popup, at the bottom
 * of the screen, where Android allows the app to draw over others, or else a notification with
 * Delete and Keep. Only about what ends then, not what was left unanswered before. The popup goes
 * by itself after a while; the question then waits in the app as ever.
 */
@Singleton
class PlayedDownloadOverApps
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val playedDownloads: PlayedDownloads,
    private val appPreferences: AppPreferences,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    // The app's screens in view, the player's small window among them
    private val started = mutableSetOf<Activity>()
    // Those in use, which the player's small window isn't
    private val resumed = mutableSetOf<Activity>()
    private var smallWindow = false
    private var smallWindowEndedAt = Long.MIN_VALUE

    // What's asked about over other apps, by key
    private val asking = MutableStateFlow<Set<String>>(emptySet())
    private val notified = mutableSetOf<String>()
    private var popup: Popup? = null
    private var hiding: Job? = null

    /** Follows the questions and the app's screens, for as long as the app runs. */
    fun start(application: Application) {
        application.registerActivityLifecycleCallbacks(screens)
        scope.launch {
            var known = playedDownloads.waiting.value.map { it.key }.toSet()
            playedDownloads.waiting.collect { offers ->
                val keys = offers.map { it.key }.toSet()
                val new = offers.filter { it.key !in known }
                known = keys
                (notified - keys).forEach(::answered)
                // All answered: the popup says so for a moment and drops away by itself
                if (popup != null && asking.value.none { it in keys }) hideAfter(ANSWERED_MS)
                if (new.isNotEmpty() && inSmallWindowLately()) {
                    launch {
                        // The player's window may be closing, or opening up
                        delay(SETTLE_MS)
                        if (!inFront()) ask(new)
                    }
                }
            }
        }
    }

    /** Told by the player as its small window opens and goes. */
    fun inSmallWindow(shown: Boolean) {
        if (smallWindow && !shown) smallWindowEndedAt = SystemClock.elapsedRealtime()
        smallWindow = shown
        if (!shown) leaveToApp()
    }

    /** With the app itself in use again, its own popup asks, so it isn't asked twice. */
    private fun leaveToApp() {
        if (resumed.none(::fillsScreen)) return
        hidePopup()
        notified.toList().forEach(::answered)
    }

    /** The question about [key] was answered, so its notification goes. */
    fun answered(key: String) {
        notified -= key
        notifications.cancel(key, NOTIFICATION_ID)
    }

    // The window is gone by the time a video that ended in it is asked about
    private fun inSmallWindowLately(): Boolean =
        smallWindow ||
            smallWindowEndedAt != Long.MIN_VALUE &&
                SystemClock.elapsedRealtime() - smallWindowEndedAt < LATELY_MS

    /** Whether the app itself is on screen, where its own popup asks. */
    private fun inFront(): Boolean = started.any(::fillsScreen)

    private fun fillsScreen(screen: Activity): Boolean =
        !screen.isFinishing && !(screen is PlayerActivity && screen.isInPictureInPictureMode)

    private fun ask(offers: List<PlayedDownload>) {
        if (Settings.canDrawOverlays(context) && showPopup(offers)) return
        offers.forEach(::askByNotification)
    }

    private fun showPopup(offers: List<PlayedDownload>): Boolean {
        val keys = offers.map { it.key }.toSet()
        if (popup == null) asking.value = keys else asking.update { it + keys }
        if (popup == null) {
            popup =
                try {
                    Popup()
                } catch (e: RuntimeException) {
                    Timber.w(e, "Could not ask over other apps")
                    return false
                }
        }
        hideAfter(SHOWN_MS)
        return true
    }

    private fun hideAfter(millis: Long) {
        hiding?.cancel()
        hiding = scope.launch {
            delay(millis)
            hidePopup()
        }
    }

    private fun hidePopup() {
        hiding?.cancel()
        popup?.remove()
        popup = null
        asking.value = emptySet()
    }

    /** The popup in a window of its own over whatever is on screen. */
    private inner class Popup : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle
            get() = registry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedState.savedStateRegistry

        private val windowContext =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val display =
                    context
                        .getSystemService(DisplayManager::class.java)
                        .getDisplay(Display.DEFAULT_DISPLAY)
                context
                    .createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            } else {
                context
            }
        private val windows = windowContext.getSystemService(WindowManager::class.java)
        private val view = ComposeView(windowContext)

        init {
            savedState.performRestore(null)
            // A tap meant for something another app draws on top of it never deletes anything
            view.filterTouchesWhenObscured = true
            view.setViewTreeLifecycleOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)
            view.setContent {
                val keys by asking.collectAsStateWithLifecycle()
                AppTheme(appPreferences) {
                    // As wide as the window only around the popup, so it narrows as in the app
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        PlayedDownloadPopup(
                            playedDownloads = playedDownloads,
                            onOpen = { route ->
                                PendingNavigation.request(route)
                                openIntent()?.let(context::startActivity)
                            },
                            modifier = Modifier.padding(12.dp),
                            only = keys,
                        )
                    }
                }
            }
            registry.currentState = Lifecycle.State.RESUMED
            val metrics = windowContext.resources.displayMetrics
            val widest = (MAX_WIDTH_DP * metrics.density).toInt()
            val params =
                WindowManager.LayoutParams(
                    min(metrics.widthPixels, widest),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    // Only taps on the popup are its own; typing stays with the app under it
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT,
                )
            params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Above the keyboard too, when the app under it has one open
                params.fitInsetsTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
            }
            windows.addView(view, params)
        }

        fun remove() {
            registry.currentState = Lifecycle.State.DESTROYED
            try {
                windows.removeView(view)
            } catch (e: IllegalArgumentException) {
                Timber.w(e, "The popup over other apps was gone already")
            }
        }
    }

    private fun askByNotification(offer: PlayedDownload) {
        if (!context.mayNotify()) return
        notifications.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(CoreR.string.played_download_channel),
                // On screen for a moment, as the popup would be
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        val open =
            openIntent()?.let {
                PendingIntent.getActivity(
                    context,
                    offer.key.hashCode(),
                    it,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
        val notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(CoreR.drawable.ic_trash)
                .setContentTitle(context.getString(CoreR.string.played_download_question))
                .setContentText(offer.title)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                // Apart from the finished downloads' notifications, so its buttons show
                .setGroup(CHANNEL_ID)
                .setContentIntent(open)
                .addAction(
                    0,
                    context.getString(CoreR.string.played_download_delete),
                    answer(offer, PlayedDownloadReceiver.ACTION_DELETE),
                )
                .addAction(
                    0,
                    context.getString(CoreR.string.played_download_keep),
                    answer(offer, PlayedDownloadReceiver.ACTION_KEEP),
                )
                .build()
        notified += offer.key
        notifications.notify(offer.key, NOTIFICATION_ID, notification)
    }

    private fun answer(offer: PlayedDownload, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            offer.key.hashCode(),
            Intent(context, PlayedDownloadReceiver::class.java)
                .setAction(action)
                .putExtra(PlayedDownloadReceiver.EXTRA_KEY, offer.key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openIntent(): Intent? =
        context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private val screens =
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                started += activity
            }

            override fun onActivityStopped(activity: Activity) {
                started -= activity
            }

            override fun onActivityDestroyed(activity: Activity) {
                started -= activity
                resumed -= activity
                if (activity is PlayerActivity) inSmallWindow(false)
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit

            override fun onActivityResumed(activity: Activity) {
                resumed += activity
                leaveToApp()
            }

            override fun onActivityPaused(activity: Activity) {
                resumed -= activity
            }

            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        }

    private companion object {
        const val CHANNEL_ID = "played_downloads"
        const val NOTIFICATION_ID = 4230

        // How long the small window counts as there after it closed
        const val LATELY_MS = 5_000L
        const val SETTLE_MS = 700L
        // How long the popup stays without an answer, and once there is one
        const val SHOWN_MS = 30_000L
        const val ANSWERED_MS = 2_500L

        // The popup at its widest, with the room around it
        const val MAX_WIDTH_DP = 444
    }
}
