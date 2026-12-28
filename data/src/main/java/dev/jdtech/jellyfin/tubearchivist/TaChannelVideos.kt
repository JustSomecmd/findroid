package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

/** All of a channel's videos, or those of them to be marked, for what's done to a whole channel. */
class TaChannelVideos(
    private val taApi: TaApi,
    private val library: TaLibrary,
    private val coordinatorApi: CoordinatorApi,
    private val seenVideos: TaSeenVideos,
) {
    /**
     * Every video of [channelId], by ID. The coordinator lists them in one request (contract
     * v0.17); without it TubeArchivist does, a page at a time.
     */
    suspend fun ids(channelId: String): Set<String> =
        byCoordinator(channelId)
            ?: pages {
                    taApi.getVideos(
                        page = it,
                        channel = channelId,
                        sort = "published",
                        order = "desc",
                    )
                }
                .map { it.youtubeId }
                .toSet()

    /** Those of [channelId] that aren't marked watched, some of them maybe part way through. */
    suspend fun unwatched(channelId: String): List<TaVideo> =
        pages { library.videos(page = it, channel = channelId, watch = "unwatched") }
            .filter { it.player?.watched != true }

    /** Those of [channelId] whose page wasn't opened yet. */
    suspend fun unseen(channelId: String): Set<String> {
        val all = byCoordinator(channelId)
        if (all != null && coordinatorApi.has(CoordinatorFeature.SEEN_VIDEOS)) {
            return coordinatorApi.getSeen(all).unseen.toSet()
        }
        val videos = pages {
            library.videos(page = it, channel = channelId, sort = "downloaded", order = "desc")
        }
        return videos.map { it.youtubeId }.toSet() - seenVideos.seenAmong(videos)
    }

    // From the coordinator, or null when it can't say: not set up, without the feature, not read
    // TubeArchivist whole yet, or not reached
    private suspend fun byCoordinator(channelId: String): Set<String>? =
        try {
            if (
                coordinatorApi.isConfigured &&
                    coordinatorApi.isOnline &&
                    coordinatorApi.has(CoordinatorFeature.CHANNEL_VIDEOS)
            ) {
                coordinatorApi
                    .getChannelVideos(channelId)
                    .takeIf { it.indexed != null }
                    ?.youtubeIds
                    ?.toSet()
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask the coordinator for the channel's videos")
            null
        }

    // The first page, and then the rest a few at once
    private suspend fun pages(page: suspend (Int) -> TaPage<TaVideo>): List<TaVideo> =
        coroutineScope {
            val limit = Semaphore(PAGES_AT_ONCE)
            val first = page(1)
            val last = first.paginate?.lastPage ?: 1
            val rest =
                (2..last).map { number -> async { limit.withPermit { page(number) } } }.awaitAll()
            (listOf(first) + rest).flatMap { it.data }.distinctBy { it.youtubeId }
        }

    private companion object {
        const val PAGES_AT_ONCE = 4
    }
}
