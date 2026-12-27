package dev.jdtech.jellyfin.player.local.presentation

import dev.jdtech.jellyfin.jrwi.JrwiAfterEpisode
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.local.domain.JrwiFollowing
import dev.jdtech.jellyfin.player.local.domain.PlaylistManager
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/** A JRWI episode or Rolled in the version the video player goes on to. */
internal sealed interface NextEpisode {
    val item: JrwiItem

    /**
     * Its video, in this player: Jellyfin's [playerItem], from [startMs] when it was left there.
     */
    data class Here(
        override val item: JrwiItem,
        val playerItem: PlayerItem,
        val startMs: Long?,
    ) : NextEpisode

    /** Its audio, the post [postId], in the app's audio player. */
    data class InAudio(override val item: JrwiItem, val postId: Long) : NextEpisode
}

/** What the video player can go on to once the JRWI episode playing as [mediaId] ends. */
internal class VideoFollowing(
    val mediaId: String,
    /** The show's next episode. */
    val next: NextEpisode?,
    /** The next episode's other version, offered beside it. */
    val otherVersion: NextEpisode?,
    /** The Rolled to ask about first. */
    val rolled: NextEpisode?,
    val after: JrwiAfterEpisode?,
)

/**
 * Finds what the video player can play of what follows a JRWI episode: in the version that's
 * downloaded, else the one picked in the settings, else the one there is.
 */
internal class VideoFollowingLookup(
    private val showNext: JrwiShowNext,
    private val jrwiProgress: JrwiProgressSync,
    private val playlistManager: PlaylistManager,
) {
    suspend fun of(following: JrwiFollowing, mediaId: String): VideoFollowing {
        val next = following.next?.let { versionsOf(it) }.orEmpty()
        return VideoFollowing(
            mediaId = mediaId,
            next = next.getOrNull(0),
            otherVersion = next.getOrNull(1),
            rolled = following.after?.rolled?.let { versionsOf(it) }?.firstOrNull(),
            after = following.after,
        )
    }

    /** The versions of [item] that can be played, the one to go on in first. */
    private suspend fun versionsOf(item: JrwiItem): List<NextEpisode> {
        val audio = item.audio?.let { NextEpisode.InAudio(item, it.postId) }
        val video = videoOf(item)
        return if (showNext.versionFor(item) == JrwiNextVersion.AUDIO) listOfNotNull(audio, video)
        else listOfNotNull(video, audio)
    }

    /** Its video, or null without one that Jellyfin has. */
    private suspend fun videoOf(item: JrwiItem): NextEpisode.Here? =
        try {
            showNext.videoEpisodeId(item)?.let { episodeId ->
                val playerItem = playlistManager.episodePlayerItem(episodeId)
                val left = jrwiProgress.progress(item, audio = false)?.takeIf { !it.finished }
                NextEpisode.Here(
                    item,
                    playerItem,
                    startMs = left?.position?.takeIf { it > 0 }?.let { (it * 1000).toLong() },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load the video of ${item.id}")
            null
        }
}
