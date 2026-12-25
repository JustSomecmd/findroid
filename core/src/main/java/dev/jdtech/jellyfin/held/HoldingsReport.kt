package dev.jdtech.jellyfin.held

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorHoldings
import dev.jdtech.jellyfin.coordinator.CoordinatorJrwiHolding
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.isDownloading
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Tells the media coordinator everything this phone has downloaded (phase 6), so it can tell the
 * phone when one of those copies changes, and other devices where else something is downloaded: as
 * the app comes to the front, and a few seconds after a download is added, finished or deleted. The
 * whole list each time, as the coordinator keeps the last one sent.
 */
class HoldingsReport(
    private val coordinatorApi: CoordinatorApi,
    private val appPreferences: AppPreferences,
    private val repository: () -> JellyfinRepository,
    private val jrwiDownloads: JrwiDownloads,
    private val taOfflineStore: TaOfflineStore,
) {
    // What was last sent, so the same list isn't sent again
    private var sent: CoordinatorHoldings? = null

    /** Sends the list now and after each change, until cancelled as the app leaves the front. */
    @OptIn(FlowPreview::class)
    suspend fun run() {
        merge(
                MediaChanges.changes.filter { it is MediaChanges.Downloads }.map {},
                jrwiDownloads.downloads.map {},
            )
            .onStart { emit(Unit) }
            .debounce(SETTLE_MS)
            .collect { send() }
    }

    private suspend fun send() {
        try {
            if (
                appPreferences.getValue(appPreferences.offlineMode) ||
                    !coordinatorApi.isConfigured ||
                    !coordinatorApi.has(CoordinatorFeature.HOLDINGS)
            ) {
                return
            }
            val holdings = withContext(Dispatchers.IO) { gather() }
            if (holdings == sent) return
            coordinatorApi.putHoldings(holdings)
            sent = holdings
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not tell the coordinator what's downloaded")
        }
    }

    private suspend fun gather(): CoordinatorHoldings {
        val jrwi = mutableListOf<CoordinatorJrwiHolding>()
        // The archive's audio downloads
        jrwiDownloads.downloads.value
            .filter { it.done }
            .forEach { download ->
                val post = download.audioPostId ?: return@forEach
                jrwi += CoordinatorJrwiHolding(download.itemId, post, CoordinatorJrwiHolding.AUDIO)
            }
        // The archived videos, downloaded through Jellyfin
        val saved = jrwiDownloads.savedVideos()
        val archivedEpisodes = mutableSetOf<String>()
        saved
            .filter { it.youtubeId == null }
            .forEach { video ->
                val post = video.item.video?.postId ?: return@forEach
                archivedEpisodes += video.episodeId
                jrwi += CoordinatorJrwiHolding(video.item.id, post, CoordinatorJrwiHolding.VIDEO)
            }
        // Jellyfin's downloads: TubeArchivist's copies by their YouTube ID, the rest by their own
        val youtubeIds = mutableListOf<String>()
        val jellyfinIds = mutableListOf<String>()
        val repository = repository()
        val downloaded =
            repository
                .getDownloads()
                .filterIsInstance<FindroidMovie>()
                .filter { !it.isDownloading() }
                .map { it.id } +
                repository.getDownloadedEpisodes().filter { !it.isDownloading() }.map { it.id }
        downloaded.distinct().forEach { id ->
            if (id.toString() in archivedEpisodes) return@forEach
            val videoId = taOfflineStore.videoIdForItem(id)
            if (videoId != null) youtubeIds += videoId else jellyfinIds += id.toString()
        }
        return CoordinatorHoldings(
            jrwi = jrwi.distinct(),
            youtubeIds = youtubeIds.distinct(),
            jellyfinIds = jellyfinIds.distinct(),
        )
    }

    private companion object {
        const val SETTLE_MS = 5_000L
    }
}
