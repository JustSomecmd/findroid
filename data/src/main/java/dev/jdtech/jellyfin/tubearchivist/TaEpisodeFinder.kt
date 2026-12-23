package dev.jdtech.jellyfin.tubearchivist

import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Finds the Jellyfin episode that a TubeArchivist video is played and downloaded through. */
class TaEpisodeFinder(
    private val taApi: TaApi,
    private val lookup: TaJellyfinLookup,
    private val offlineStore: TaOfflineStore,
) {
    /**
     * The episode of a video of which only the ID and [title] are known, as in a playlist: the one
     * its download is for, which needs no connection, else found by its title, or else through its
     * channel. Null when Jellyfin doesn't have it.
     */
    suspend fun find(videoId: String, title: String): UUID? =
        saved(videoId)
            ?: lookup.findEpisodeId(videoId, title, null, null)
            ?: find(taApi.getVideo(videoId))

    /** The episode of [video], as [find] finds it, without asking for its channel first. */
    suspend fun find(video: TaVideo): UUID? =
        saved(video.youtubeId)
            ?: lookup.findEpisodeId(
                videoId = video.youtubeId,
                title = video.title,
                channelId = video.channel?.id,
                channelName = video.channel?.name,
            )

    /** As [find], with null when a server couldn't be asked either. */
    suspend fun findOrNull(videoId: String, title: String): UUID? =
        try {
            find(videoId, title)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not find the video $videoId in Jellyfin")
            null
        }

    private suspend fun saved(videoId: String): UUID? =
        withContext(Dispatchers.IO) { offlineStore.savedItemId(videoId) }
}
