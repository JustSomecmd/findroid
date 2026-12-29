package dev.jdtech.jellyfin.audio

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.player.local.domain.Place
import dev.jdtech.jellyfin.player.local.domain.PlaceSync
import dev.jdtech.jellyfin.player.local.domain.Playing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * When the audio player saves how far it is, and whether that goes to the servers ([places]) or
 * waits on the phone: every 15 seconds while it plays, and as it's paused, left or done.
 */
internal class AudioProgress(
    private val scope: CoroutineScope,
    private val places: PlaceSync,
    private val jrwiProgress: JrwiProgressSync,
    private val player: () -> Player?,
    /** What's loaded, or null while nothing is. */
    private val nowPlaying: () -> Playing?,
    /** Whether a page shows the player. */
    private val shown: () -> Boolean,
    /** Whether a place counts as watched, by the archive's rule. */
    private val watched: (Place) -> Boolean,
) {
    /** Why the place is saved: a regular save, a pause, the episode left, or its end. */
    enum class Save {
        TICK,
        PAUSE,
        LEAVE,
        END,
    }

    // Whether what plays is a file on the phone, and when a save was made and last went out
    private var fromPhone = false
    private var savedAtMs = 0L
    private var sentAtMs = 0L

    /** Something starts, [fromPhone] or streamed. */
    fun start(fromPhone: Boolean) {
        this.fromPhone = fromPhone
        savedAtMs = SystemClock.elapsedRealtime()
    }

    /** Whether it's time for a regular save. */
    val due: Boolean
        get() = SystemClock.elapsedRealtime() - savedAtMs >= SAVE_EVERY_MS

    /** Saves where it is; gives the save under way, or null when there's none. */
    fun save(kind: Save): Job? {
        val player = player() ?: return null
        val playing = nowPlaying() ?: return null
        val place =
            Place(
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 },
                standing = !player.isPlaying,
                leaving = kind == Save.LEAVE || kind == Save.END,
                // Before its end the servers decide from the place whether it's watched
                finished = kind == Save.END,
            )
        val now = SystemClock.elapsedRealtime()
        savedAtMs = now
        val episode = playing.episode?.takeIf { playing.audio }
        val waits =
            episode != null &&
                staysOnPhone(
                    kind = kind,
                    fromPhone = fromPhone,
                    shown = shown(),
                    sinceSentMs = now - sentAtMs,
                    watched = watched(place),
                )
        if (episode != null && waits) {
            jrwiProgress.audioKept(episode, place.seconds, place.durationSeconds, places.playerId)
            return null
        }
        sentAtMs = now
        return scope.launch {
            // Saved even when the player is closed meanwhile
            withContext(NonCancellable) { places.save(playing, place) }
        }
    }

    companion object {
        const val SAVE_EVERY_MS = 15_000L
        // How often a save goes to the archiver while an episode on the phone plays unseen
        private const val SEND_EVERY_MS = 120_000L

        /**
         * Whether a save of a JRWI episode's audio is only kept on the phone: a regular one, of an
         * episode on the phone with nothing showing it. One goes to the archiver every couple of
         * minutes, so the radio can rest, and at once where it counts as [watched].
         */
        fun staysOnPhone(
            kind: Save,
            fromPhone: Boolean,
            shown: Boolean,
            sinceSentMs: Long,
            watched: Boolean,
        ): Boolean =
            kind == Save.TICK && fromPhone && !shown && sinceSentMs < SEND_EVERY_MS && !watched
    }
}
