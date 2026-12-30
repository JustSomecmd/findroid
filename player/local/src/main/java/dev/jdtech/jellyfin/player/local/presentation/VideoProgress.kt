package dev.jdtech.jellyfin.player.local.presentation

import android.os.SystemClock
import androidx.media3.common.Player
import dev.jdtech.jellyfin.player.local.domain.Place
import dev.jdtech.jellyfin.player.local.domain.PlaceSync
import dev.jdtech.jellyfin.player.local.domain.Playing
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * When the video player saves how far its video is, with [places]: every so often while it plays,
 * once where it's paused, as something else starts, at its end, and when the player closes.
 */
internal class VideoProgress(
    private val player: Player,
    /** What plays, or null while there's nothing. */
    private val nowPlaying: () -> Playing?,
    private val places: PlaceSync,
) {
    private val jellyfin = SaveClock(everyMs = 0)
    private val others = SaveClock(everyMs = 15_000)

    private fun placeNow(leaving: Boolean = false, finished: Boolean = false) =
        Place(
            // Right after a seek past the end it says it's there
            positionMs =
                player.duration.let { length ->
                    if (length > 0) player.currentPosition.coerceAtMost(length)
                    else player.currentPosition
                },
            durationMs = player.duration.takeIf { it > 0 },
            standing = !player.isPlaying,
            leaving = leaving,
            finished = finished,
        )

    /** Another video starts. */
    fun start() {
        jellyfin.start()
        others.start()
    }

    /** Asked every few seconds, and as the player is paused or left for another app. */
    suspend fun save() {
        val playing = nowPlaying() ?: return
        val place = placeNow()
        val toJellyfin = jellyfin.due(place)
        // Not looked up yet: saved the next time, under the right video
        val everywhere = playing.known && others.due(place)
        if (toJellyfin || everywhere) places.save(playing, place, everywhere, toJellyfin)
    }

    /** Something else is about to start in its place. */
    suspend fun leave() {
        val playing = nowPlaying() ?: return
        places.save(playing, placeNow(leaving = true))
    }

    /** It played to its end. */
    suspend fun end() {
        val playing = nowPlaying() ?: return
        jellyfin.end()
        others.end()
        places.save(playing, placeNow(leaving = true, finished = true))
    }

    /** The player closes, and saves on after that. */
    @OptIn(DelicateCoroutinesApi::class)
    fun close() {
        val playing = nowPlaying() ?: return
        // Before the end, however close: the servers decide from the place whether that's watched
        val place = placeNow(leaving = true)
        GlobalScope.launch {
            delay(CLOSING_MS)
            places.save(playing, place)
        }
    }

    /** When a place is due: [everyMs] while it plays, and once for each it stands still at. */
    private class SaveClock(private val everyMs: Long) {
        private var savedAt: Long? = null
        private var stoodAt: Long? = null
        private var ended = false

        fun start() {
            savedAt = null
            stoodAt = null
            ended = false
        }

        /** Nothing more to save until it plays again. */
        fun end() {
            ended = true
        }

        fun due(place: Place): Boolean {
            if (place.standing) {
                if (ended || stoodAt == place.positionMs) return false
                stoodAt = place.positionMs
                // Saved again as soon as it plays on, as another player may have moved it
                savedAt = null
                return true
            }
            ended = false
            stoodAt = null
            val now = SystemClock.elapsedRealtime()
            if (savedAt?.let { now - it < everyMs } == true) return false
            savedAt = now
            return true
        }
    }

    private companion object {
        // Lets the saves under way finish first
        const val CLOSING_MS = 200L
    }
}
