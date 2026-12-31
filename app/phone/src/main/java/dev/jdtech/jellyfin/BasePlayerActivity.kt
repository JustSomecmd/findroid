package dev.jdtech.jellyfin

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.updatePadding
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import dev.jdtech.jellyfin.presentation.player.hideSystemBars

abstract class BasePlayerActivity : AppCompatActivity() {

    abstract val viewModel: PlayerViewModel

    /** Whether playback continues with the screen off or the app in the background. */
    protected abstract fun isBackgroundPlaybackEnabled(): Boolean

    // Read once, so changing the setting mid-playback can't leave things half set up
    protected val backgroundPlayback: Boolean by lazy { isBackgroundPlaybackEnabled() }

    private var mediaSession: MediaSession? = null
    private var wasPip: Boolean = false

    // Out of sight since the last time it was shown, as when the app was left
    private var wasStopped = false

    /** Set when the picture-in-picture window is closed to keep listening in the background. */
    protected var continueInBackgroundAfterPip = false

    // What's pressed on a headset or in the phone's media controls comes through the session
    private val sessionPresses =
        object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = noted()

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) = noted()

            private fun noted() {
                if (mediaSession?.controllerForCurrentRequest != null) viewModel.touched()
            }
        }

    private val sessionCallback =
        object : MediaSession.Callback {
            override fun onMediaButtonEvent(
                session: MediaSession,
                controllerInfo: MediaSession.ControllerInfo,
                intent: Intent,
            ): Boolean =
                MediaButtons.onItemKey(
                    intent,
                    next = {
                        viewModel.touched()
                        viewModel.player.seekToNext()
                    },
                    previous = {
                        viewModel.touched()
                        viewModel.player.seekToPrevious()
                    },
                )
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        viewModel.player.addListener(sessionPresses)
    }

    override fun onStart() {
        super.onStart()

        val session =
            mediaSession
                ?: MediaSession.Builder(this, viewModel.player)
                    .setCallback(sessionCallback)
                    .setSessionActivity(
                        PendingIntent.getActivity(
                            this,
                            0,
                            Intent(this, javaClass),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        )
                    )
                    // Skipping in the media controls, by the player's own steps
                    .setMediaButtonPreferences(
                        listOf(
                            MediaButtons.skipBack(viewModel.player.seekBackIncrement),
                            MediaButtons.skipForward(viewModel.player.seekForwardIncrement),
                            MediaButtons.next(),
                        )
                    )
                    .build()
                    .also { mediaSession = it }

        if (backgroundPlayback) {
            // Started while the player is on screen, which Android allows
            PlaybackService.currentSession = session
            startService(Intent(this, PlaybackService::class.java))
            viewModel.engine.setVideoEnabled(true)
            viewModel.onPlayerShown()
        }
    }

    override fun onResume() {
        super.onResume()

        // Back in the app: another device may have saved a newer place meanwhile, which the player
        // goes to before playing on
        val back = wasStopped
        wasStopped = false
        if (wasPip) {
            wasPip = false
        } else if (!backgroundPlayback) {
            if (back) viewModel.catchUpWithServer(resume = viewModel.playWhenReady)
            else viewModel.player.playWhenReady = viewModel.playWhenReady
        } else if (back) {
            viewModel.catchUpWithServer(resume = null)
        }
        hideSystemUI()
    }

    override fun onPause() {
        super.onPause()

        if (isInPictureInPictureMode) {
            wasPip = true
        } else if (backgroundPlayback && !isFinishing) {
            // Keeps playing; only save where it is
            viewModel.updatePlaybackProgress()
        } else {
            viewModel.playWhenReady = viewModel.player.playWhenReady
            viewModel.player.playWhenReady = false
            viewModel.updatePlaybackProgress()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing) wasStopped = true

        // The screen went off with the small window showing, which stops it too. With background
        // playback on, it plays on with the sound only, and the window comes back with the screen.
        // Closing it later still ends playback.
        val screenOffInPip = wasPip && backgroundPlayback && !isFinishing && !isScreenOn()

        // Closing picture-in-picture normally ends playback; this keeps it going instead
        if (wasPip && continueInBackgroundAfterPip) {
            wasPip = false
            continueInBackgroundAfterPip = false
        }

        if (!backgroundPlayback || isFinishing) {
            releaseSession()
        } else if (!wasPip || screenOffInPip) {
            // Nothing is shown, so stop decoding video and only play the sound
            viewModel.engine.setVideoEnabled(false)
            viewModel.onPlayerHidden()
        }

        if (wasPip && !screenOffInPip) {
            finish()
        }
    }

    private fun isScreenOn(): Boolean =
        (getSystemService(POWER_SERVICE) as PowerManager).isInteractive

    override fun onDestroy() {
        viewModel.player.removeListener(sessionPresses)
        releaseSession()
        super.onDestroy()
    }

    protected fun releaseSession() {
        val session = mediaSession ?: return
        if (backgroundPlayback) {
            if (PlaybackService.currentSession === session) {
                PlaybackService.currentSession = null
            }
            stopService(Intent(this, PlaybackService::class.java))
        }
        session.release()
        mediaSession = null
    }

    protected fun hideSystemUI() {
        window.hideSystemBars()
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    protected fun configureInsets(playerControls: View) {
        playerControls.setOnApplyWindowInsetsListener { _, windowInsets ->
            val cutout = windowInsets.displayCutout
            // The camera cutout is on the left or the right depending on which way the phone is
            // held. Padding both sides equally keeps the controls clear of it and centred, instead
            // of shifting them sideways every time the phone is turned around.
            val horizontal = maxOf(cutout?.safeInsetLeft ?: 0, cutout?.safeInsetRight ?: 0)
            val vertical = maxOf(cutout?.safeInsetTop ?: 0, cutout?.safeInsetBottom ?: 0)
            playerControls.updatePadding(
                left = horizontal,
                top = vertical,
                right = horizontal,
                bottom = vertical,
            )
            return@setOnApplyWindowInsetsListener windowInsets
        }
    }

    /** Lifts [view], which lies over the foot of the controls, along with them, as upright. */
    protected fun liftWithControls(view: View) {
        view.setOnApplyWindowInsetsListener { _, windowInsets ->
            val cutout = windowInsets.displayCutout
            view.updatePadding(
                bottom = maxOf(cutout?.safeInsetTop ?: 0, cutout?.safeInsetBottom ?: 0)
            )
            return@setOnApplyWindowInsetsListener windowInsets
        }
    }
}
