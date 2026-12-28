package dev.jdtech.jellyfin.presentation.player

import android.app.Activity
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Process
import android.util.Rational
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.media3.ui.PlayerView
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import timber.log.Timber

/**
 * The small picture-in-picture window the video can carry on in: whether the phone has it, its
 * shape, and its buttons, which play, pause and go on in the background.
 */
internal class SmallWindow(
    private val activity: Activity,
    private val playerView: PlayerView,
    /** With playback in the background on, the window has buttons of its own. */
    private val withButtons: Boolean,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onToBackground: () -> Unit,
) {
    val isSupported: Boolean by lazy {
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return@lazy false
        }
        // It can be turned off for the app
        val appOps = activity.getSystemService(AppOpsManager::class.java)
        appOps?.checkOpNoThrow(
            AppOpsManager.OPSTR_PICTURE_IN_PICTURE,
            Process.myUid(),
            activity.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    // The player's view as it is when it fills the screen
    private var fullSize = Size(0, 0)
    private var opensItself = false
    private var isKeptCurrent = false

    init {
        // Android shrinks the window from where the picture is, and grows it back to there. It's
        // laid out anew before it grows, and as the screen is turned
        playerView.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            val resized = r - l != oldR - oldL || b - t != oldB - oldT
            val fillsScreen = !activity.isInPictureInPictureMode && !activity.isFinishing
            if (resized && isKeptCurrent && fillsScreen) update(opensItself)
        }
    }

    /** Shrinks the player to the window. False when the phone doesn't let it. */
    fun open(): Boolean =
        try {
            isSupported && activity.enterPictureInPictureMode(params(opensItself = isPlaying))
        } catch (e: RuntimeException) {
            // Such as a video whose size isn't known yet
            Timber.w(e, "Could not open the small window")
            false
        }

    /** Keeps its button current, and whether it [opensItself] as the app is left. */
    fun update(opensItself: Boolean) {
        this.opensItself = opensItself
        isKeptCurrent = true
        try {
            activity.setPictureInPictureParams(params(opensItself))
        } catch (e: IllegalArgumentException) {
            Timber.d(e, "The small window has no shape yet")
        }
    }

    private val isPlaying: Boolean
        get() = playerView.player?.isPlaying == true

    private fun params(opensItself: Boolean): PictureInPictureParams {
        val video = requireNotNull(playerView.player).videoSize
        val shape =
            Rational(
                video.width.coerceAtMost((video.height * WIDEST).toInt()),
                video.height.coerceAtMost((video.width * WIDEST).toInt()),
            )
        // As small as the window, the view says nothing about where the picture is on the screen
        if (!activity.isInPictureInPictureMode) {
            fullSize = Size(playerView.width, playerView.height)
        }
        val builder =
            PictureInPictureParams.Builder()
                .setAspectRatio(shape)
                .setSourceRectHint(pictureIn(fullSize.width, fullSize.height, shape))
        // Buttons of its own replace the default ones, so play and pause is one of them
        if (withButtons) builder.setActions(buttons())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(opensItself)
        }
        return builder.build()
    }

    /** Where the picture is in the player's view, which it shrinks from. */
    private fun pictureIn(width: Int, height: Int, shape: Rational): Rect =
        if (Rational(width, height) < shape) {
            val shown = (width.toFloat() / shape.toFloat()).toInt()
            val above = (height - shown) / 2
            Rect(0, above, width, above + shown)
        } else {
            val shown = (height.toFloat() * shape.toFloat()).toInt()
            val beside = (width - shown) / 2
            Rect(beside, 0, beside + shown, height)
        }

    private fun buttons(): List<RemoteAction> {
        val playPause =
            if (isPlaying) button(CoreR.drawable.ic_pause, PlayerR.string.player_pip_pause, PAUSE)
            else button(CoreR.drawable.ic_play, PlayerR.string.player_pip_play, PLAY)
        val background =
            button(CoreR.drawable.ic_headphones, PlayerR.string.player_pip_background, BACKGROUND)
        // Android puts these in a row in the middle at the bottom, so an empty one on the left
        // puts play and pause in the middle with the headphones to its right
        return listOf(spacer(), playPause, background)
    }

    /** A button that can't be seen or pressed, to take up a place in the window's row. */
    private fun spacer(): RemoteAction {
        val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val intent = Intent(ACTION).setPackage(activity.packageName)
        return RemoteAction(Icon.createWithBitmap(empty), " ", " ", pending(intent, NONE)).apply {
            isEnabled = false
        }
    }

    private fun button(icon: Int, title: Int, control: Int): RemoteAction {
        val intent =
            Intent(ACTION).setPackage(activity.packageName).putExtra(EXTRA_CONTROL, control)
        val name = activity.getString(title)
        return RemoteAction(
            Icon.createWithResource(activity, icon),
            name,
            name,
            pending(intent, control),
        )
    }

    private fun pending(intent: Intent, control: Int): PendingIntent =
        PendingIntent.getBroadcast(activity, control, intent, PendingIntent.FLAG_IMMUTABLE)

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION) return
                when (intent.getIntExtra(EXTRA_CONTROL, NONE)) {
                    PLAY -> onPlay()
                    PAUSE -> onPause()
                    BACKGROUND -> onToBackground()
                }
            }
        }
    private var listening = false

    /** Hears the window's buttons, until [stop]. */
    fun listen() {
        if (!withButtons || !isSupported || listening) return
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter(ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        listening = true
    }

    fun stop() {
        if (listening) activity.unregisterReceiver(receiver)
        listening = false
    }

    private companion object {
        const val ACTION = "dev.jdtech.jellyfin.PIP_CONTROL"
        const val EXTRA_CONTROL = "control"
        const val NONE = 0
        const val PLAY = 1
        const val PAUSE = 2
        const val BACKGROUND = 3

        // The longest side Android allows the window, for a side of 1
        const val WIDEST = 2.39f
    }
}
