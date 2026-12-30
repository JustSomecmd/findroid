package dev.jdtech.jellyfin.player.local.presentation

import android.os.SystemClock
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import dev.jdtech.jellyfin.tubearchivist.TaChannelNext
import dev.jdtech.jellyfin.tubearchivist.TaNextVideo
import dev.jdtech.jellyfin.utils.orNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What follows a TubeArchivist video that's from neither a playlist nor the JRWI archive: more of
 * its channel ([TaChannelNext]). It's looked up as the video starts, so the first of it can wait in
 * the player, and once more shortly before the end.
 */
internal class ChannelFollowing(
    private val scope: CoroutineScope,
    private val channelNext: TaChannelNext,
    private val playlistManager: PlaylistManager,
    /** The video [mediaId] is followed by this one, or by none. */
    private val onFound: (mediaId: String, first: PlayerItem?) -> Unit,
) {
    /** What follows the video playing as [mediaId]: no [videos] when the channel has no more. */
    class Found(val mediaId: String, val videos: List<TaNextVideo>) {
        val channel: String
            get() = videos.firstOrNull()?.video?.channel?.name.orEmpty()
    }

    private var found: Found? = null

    // Of which video that is, by its IDs in Jellyfin and TubeArchivist, and when it was asked
    private var mediaId: String? = null
    private var videoId: String? = null
    private var lookedUpAt = 0L
    private var looking: Job? = null

    // Those this player has played, or left part way: going on to them again would go round
    private val played = mutableSetOf<String>()

    /** [videoId] plays here, from wherever. */
    fun played(videoId: String) {
        played += videoId
    }

    /** The player starts anew, with a video that was opened from a page. */
    fun clear() {
        stop()
        played.clear()
    }

    /** What plays is followed by something else than its channel. */
    fun stop() {
        looking?.cancel()
        found = null
        mediaId = null
        videoId = null
    }

    /** The video playing as [mediaId] is followed by more of the channel of [videoId]. */
    fun start(mediaId: String, videoId: String) {
        // The same video loaded again, as in another quality
        if (mediaId == this.mediaId) return
        stop()
        this.mediaId = mediaId
        this.videoId = videoId
        lookUp()
    }

    /**
     * What follows [mediaId], which has [leftMs] to go. Near the end that's looked up again, as
     * videos may have come in or been watched elsewhere since.
     */
    fun keepUp(mediaId: String, leftMs: Long) {
        if (mediaId != this.mediaId || looking?.isActive == true || leftMs > NEAR_END_MS) return
        if (SystemClock.elapsedRealtime() - lookedUpAt > FRESH_MS) lookUp()
    }

    private fun lookUp() {
        val mediaId = mediaId ?: return
        val videoId = videoId ?: return
        lookedUpAt = SystemClock.elapsedRealtime()
        looking = scope.launch {
            // What Jellyfin has next stays when it can't be told
            val next = channelNext.after(videoId, without = played.toSet()) ?: return@launch
            var videos = next
            var first: PlayerItem? = null
            while (first == null && videos.isNotEmpty()) {
                first = load(videos.first())
                if (first == null) videos = videos.drop(1)
            }
            if (first == null && next.isNotEmpty()) return@launch
            found = Found(mediaId, videos)
            onFound(mediaId, first)
        }
    }

    /** Waits for what's still being looked up, for [timeoutMs] at most. */
    suspend fun await(timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) { looking?.join() }
    }

    /** What follows [mediaId], or null when that isn't more of its channel, or not known. */
    fun of(mediaId: String): Found? =
        found?.takeIf { it.mediaId == mediaId && it.videos.isNotEmpty() }

    /** Whether the player goes on to [next] from the video before it, as more of its channel. */
    fun leadsTo(next: String?): Boolean =
        found?.videos.orEmpty().any { it.itemId.toString() == next }

    /** [next] to play, from where it was left; null when Jellyfin can't give it. */
    suspend fun load(next: TaNextVideo): PlayerItem? =
        orNull({ "load ${next.itemId}, more of the channel" }) {
            playlistManager.playerItem(next)
        }

    private companion object {
        const val NEAR_END_MS = 60_000L
        const val FRESH_MS = 120_000L
    }
}
