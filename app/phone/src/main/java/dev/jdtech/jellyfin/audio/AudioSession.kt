package dev.jdtech.jellyfin.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.jdtech.jellyfin.MainActivity
import dev.jdtech.jellyfin.MediaButtons
import dev.jdtech.jellyfin.PlaybackService
import dev.jdtech.jellyfin.player.local.domain.LastPlayed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import timber.log.Timber

/** The player an [AudioSession] is of. */
internal interface AudioSessionOwner {
    val speed: Float

    /** How far its buttons skip, in milliseconds. */
    val backMs: Long
    val forwardMs: Long

    /** Whether the player has, or is getting, something to play. */
    val holdsSomething: Boolean

    fun setSpeed(speed: Float)

    /** Goes on to what follows now, if anything does. */
    fun next()

    /** Makes the player when there's none, without anything in it, and opens its session. */
    fun makePlayer()

    fun releasePlayer()

    /** Loads what played last, which then goes to [AudioSession.resumeWith]. */
    fun play(last: LastPlayed.Entry)
}

/**
 * The audio player's session: what Android's media controls, headphones and the car see of it and
 * control, how they carry on with what played last after the app was closed, and the media
 * controls' card, which it shares with the video player. [AudioService] holds the session while it
 * plays.
 */
internal class AudioSession(
    private val context: Context,
    private val scope: CoroutineScope,
    private val lastPlayed: LastPlayed,
    private val pictures: ArchiverBitmapLoader,
    private val owner: AudioSessionOwner,
) {
    /** The session, while there's a player. */
    var session: MediaLibraryService.MediaLibrarySession? = null
        private set

    /**
     * Set while Android's media controls, headphones or the car carry on with what played last
     * after the app was closed: the next start hands its item to the session, which plays it.
     */
    private var resuming: CompletableDeferred<Pair<MediaItem, Long>>? = null

    fun open(player: Player) {
        session =
            MediaLibraryService.MediaLibrarySession.Builder(context, player, callback)
                // The video player has a session of its own
                .setId(SESSION_ID)
                .setSessionActivity(
                    PendingIntent.getActivity(
                        context,
                        SESSION_ACTIVITY_REQUEST,
                        Intent(context, MainActivity::class.java)
                            .putExtra(AudioPlayer.EXTRA_OPEN_AUDIO_PLAYER, true)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
                // The archiver's pictures with its token, which the session doesn't share
                .setBitmapLoader(pictures)
                .setMediaButtonPreferences(buttons())
                .build()
    }

    fun close() {
        session?.release()
        session = null
    }

    /**
     * The session for carrying on with what played last, when the app was closed and Android asks
     * to play: the player is made without anything in it, and [resumeLast] fills it.
     */
    private fun forResumption(): MediaLibraryService.MediaLibrarySession? {
        if (session == null && lastPlayed.get() != null) owner.makePlayer()
        return session
    }

    /**
     * The session to give headphones or the car when they ask for one. A session made only for
     * being asked, with nothing to carry on with any more, is let go of here and none is given.
     * Android's media controls can't ask (see AudioService in the manifest), so a card goes when
     * its player closes.
     */
    fun toOffer(): MediaLibraryService.MediaLibrarySession? {
        val current = session ?: return forResumption()
        if (holdsSomething || lastPlayed.get() != null) return current
        releaseEmpty()
        return null
    }

    private val holdsSomething: Boolean
        get() = owner.holdsSomething || resuming != null

    private fun releaseEmpty() {
        close()
        owner.releasePlayer()
    }

    /**
     * Loads what played last, in either player, as its sound: a JRWI episode's audio, or a video's
     * sound from where it was left. Its item and place go to the session, which plays it.
     */
    private fun resumeLast(): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
        val last = lastPlayed.get()
        if (last == null) {
            future.setException(IllegalStateException("Nothing played yet"))
            return future
        }
        val waiting = CompletableDeferred<Pair<MediaItem, Long>>()
        resuming = waiting
        scope.launch {
            try {
                owner.play(last)
                val (item, startMs) = withTimeout(RESUME_TIMEOUT_MS) { waiting.await() }
                future.set(MediaSession.MediaItemsWithStartPosition(listOf(item), 0, startMs))
            } catch (e: Exception) {
                Timber.w(e, "Could not carry on with what played last")
                future.setException(e)
            } finally {
                if (resuming === waiting) resuming = null
            }
        }
        return future
    }

    /**
     * [item] is about to play from [startMs]. True when Android's media controls asked for it, so
     * the session sets it and plays, rather than the player.
     */
    fun resumeWith(item: MediaItem, startMs: Long): Boolean =
        resuming?.complete(item to startMs) == true

    /** What played last, named for Android's media controls after a restart, without loading it. */
    private fun lastPlayedPreview(): MediaSession.MediaItemsWithStartPosition? {
        val last = lastPlayed.get() ?: return null
        val item =
            MediaItem.Builder()
                .setMediaId("last-played")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(last.title)
                        .setArtist(last.subtitle)
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .build()
                )
                .build()
        return MediaSession.MediaItemsWithStartPosition(listOf(item), 0, C.TIME_UNSET)
    }

    /** The media controls' buttons: skipping by the player's steps, and its speed. */
    private fun buttons(): List<CommandButton> =
        listOf(
            MediaButtons.skipBack(owner.backMs),
            MediaButtons.skipForward(owner.forwardMs),
            MediaButtons.speed(owner.speed),
        )

    /** The speed changed, which one of the buttons shows. */
    fun updateButtons() {
        session?.setMediaButtonPreferences(buttons())
    }

    private val callback =
        object : MediaLibraryService.MediaLibrarySession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult =
                MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                            .buildUpon()
                            .add(MediaButtons.SPEED)
                            .build()
                    )
                    .build()

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == MediaButtons.SPEED.customAction) {
                    owner.setSpeed(MediaButtons.nextSpeed(owner.speed))
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }

            // The player has only what plays in it, so the session knows of nothing after that
            override fun onMediaButtonEvent(
                session: MediaSession,
                controllerInfo: MediaSession.ControllerInfo,
                intent: Intent,
            ): Boolean = MediaButtons.onItemKey(intent, next = owner::next)

            // Other apps on the phone (media controls, the car, headphones) can control what
            // plays, but not hand the player addresses of their own to play
            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFailedFuture(UnsupportedOperationException())

            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                isForPlayback: Boolean,
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                if (isForPlayback) return resumeLast()
                return lastPlayedPreview()?.let { Futures.immediateFuture(it) }
                    ?: Futures.immediateFailedFuture(IllegalStateException("Nothing played yet"))
            }
        }

    /** Until when the service, and so the media controls' card, waits after a hand-over. */
    private var serviceHeldUntil = 0L
    private var heldStart: Job? = null

    /**
     * The video player just let go of its session to hand the video to this player. Android turns
     * the video's card into one it keeps for carrying on, which takes a moment; a card of this
     * player's that came before that would sit beside it as a second one, while one that comes
     * after takes its place. So the service starts a little later, while the sound plays already.
     */
    fun takeOverCard() {
        serviceHeldUntil = SystemClock.elapsedRealtime() + CARD_HANDOVER_MS
    }

    /**
     * The video player closed. Android keeps its card as one for carrying on, still naming the
     * video, while a play there reaches this player's session and plays what this player holds.
     * When this player holds something and isn't playing it, its own card is put up again once
     * Android has made that card, so it takes that card's place rather than leaving the video's.
     */
    fun reclaimCard() {
        scope.launch {
            delay(CARD_HANDOVER_MS)
            val player = session?.player
            if (player == null || player.currentMediaItem == null) {
                // Nothing here to put up instead: with what the video played finished, a session
                // left only for Android to ask about carrying on goes
                val done = !holdsSomething && lastPlayed.get() == null
                if (done && PlaybackService.currentSession == null) releaseEmpty()
                return@launch
            }
            if (player.isPlaying) return@launch
            // The service lets go of the session as it ends, which takes its card down
            stopService()
            takeOverCard()
            startService()
        }
    }

    fun startService() {
        val wait = serviceHeldUntil - SystemClock.elapsedRealtime()
        if (wait > 0) {
            if (heldStart?.isActive != true) {
                heldStart = scope.launch {
                    delay(wait)
                    startService()
                }
            }
            return
        }
        try {
            context.startService(Intent(context, AudioService::class.java))
        } catch (e: IllegalStateException) {
            // From the background while the service isn't running: a media button or the media
            // controls start it themselves
            Timber.w(e, "Could not start the audio service")
        }
    }

    fun stopService() {
        context.stopService(Intent(context, AudioService::class.java))
    }

    private companion object {
        const val SESSION_ID = "audio"
        const val SESSION_ACTIVITY_REQUEST = 7311

        // Long enough to look an episode up on a slow connection, short enough for a car to wait
        const val RESUME_TIMEOUT_MS = 20_000L

        // Long enough for Android to take the video player's card down after a hand-over
        const val CARD_HANDOVER_MS = 1_500L
    }
}
