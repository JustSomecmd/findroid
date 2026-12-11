package dev.jdtech.jellyfin.audio

import android.content.Intent
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Keeps the audio player going with the app in the background or closed, with its notification and
 * the phone's media controls. The player itself is [AudioPlayer]'s.
 *
 * A library service so Android's media controls, headphones and the car can carry on with what
 * played last once the app is closed, or after a restart: asked for its session then, it makes the
 * player empty, and the session's resumption fills it.
 */
@AndroidEntryPoint
class AudioService : MediaLibraryService() {
    @Inject lateinit var audio: AudioPlayer

    override fun onCreate() {
        super.onCreate()
        attach()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started again for each episode the player opens
        attach()
        return super.onStartCommand(intent, flags, startId)
    }

    private fun attach() {
        val session = audio.session ?: return
        if (!isSessionAdded(session)) addSession(session)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        audio.session ?: audio.sessionForResumption()

    override fun onDestroy() {
        // The player and its session outlive the service: let go of the session here, so the next
        // start adds it to the new service and its notification afresh
        audio.session?.let { if (isSessionAdded(it)) removeSession(it) }
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away from the recent apps: it plays on, as podcast apps do, unless it's paused
        if (audio.session?.player?.playWhenReady != true) {
            audio.stop()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }
}
