package dev.jdtech.jellyfin.progress

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiApiException
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiProgressStore
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaApiException
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Keeps the watched marks and places the phone has for its downloads in step with the servers',
 * which change when something is watched or marked on another device. While the media coordinator
 * writes them (`progress_writes` `on`), those marked on this phone reach the phone's copy this way
 * too. One made on the phone that still waits to be sent stays as it is.
 */
class DownloadMarks(
    private val coordinatorApi: CoordinatorApi,
    private val progressSync: CoordinatorProgressSync,
    private val taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val jrwiApi: JrwiApi,
    private val jrwiDownloads: JrwiDownloads,
    private val jrwiProgress: JrwiProgressStore,
    // Online or offline, as it is at the time
    private val repository: () -> JellyfinRepository,
) {
    private var coordinatorAskedAt = 0L

    // When each video and episode was last asked about on its own
    private val askedAt = ConcurrentHashMap<String, Long>()

    /** Brings them all up to date. False when a server couldn't be reached. */
    suspend fun update(): Boolean {
        val archive = reached("the archive") { followArchive() }
        return reached("TubeArchivist") {
            if (taApi.isConfigured && taApi.isOnline) {
                followTubeArchivist(downloads() - followCoordinator())
            }
        } && archive
    }

    /**
     * Brings TubeArchivist's downloads in step with the coordinator in one request, while it writes
     * progress, and gives those it has a place or mark for. Downloads asks for this each time it
     * opens, so it's left for half a minute after.
     */
    suspend fun followCoordinator(): Set<String> {
        if (
            !taApi.isOnline ||
                !coordinatorApi.isConfigured ||
                progressSync.appWrites() ||
                coordinatorApi.has(CoordinatorFeature.PROGRESS) != true
        ) {
            return emptySet()
        }
        val now = System.currentTimeMillis()
        if (now - coordinatorAskedAt < COORDINATOR_EVERY_MS) return emptySet()
        coordinatorAskedAt = now
        val downloads = downloads()
        if (downloads.isEmpty()) return emptySet()
        return coordinatorApi.getProgress(youtubeIds = downloads.keys.toList()).mapNotNullTo(
            HashSet<String>()
        ) { saved ->
            // No place: never saved, so there's nothing to follow
            val videoId = saved.youtubeId?.takeIf { saved.finished || saved.position != null }
            val episode = downloads[videoId] ?: return@mapNotNullTo null
            take(episode, saved.finished, saved.position)
            videoId
        }
    }

    /** The rest one by one, as TubeArchivist has them. */
    private suspend fun followTubeArchivist(downloads: Map<String, FindroidEpisode>) {
        for ((videoId, episode) in downloads) {
            if (!due(videoId)) continue
            val player =
                try {
                    taApi.getVideo(videoId).player
                } catch (e: TaApiException) {
                    Timber.d(e, "TubeArchivist doesn't have $videoId")
                    null
                }
            if (player != null) take(episode, player.watched, player.position)
        }
    }

    /** The JRWI episodes, as the archive has them. */
    private suspend fun followArchive() {
        if (!jrwiApi.isConfigured || !jrwiApi.isOnline) return
        val episodes =
            withContext(Dispatchers.IO) {
                (jrwiDownloads.downloads.value.mapNotNull { jrwiDownloads.savedItem(it.itemId) } +
                        jrwiDownloads.savedVideos().map { it.item })
                    .filter { it.video != null || it.audio != null }
                    .map { it.id }
                    .distinct()
            }
        for (id in episodes) {
            if (jrwiProgress.pending(id) != null || !due("jrwi-$id")) continue
            val there =
                try {
                    jrwiApi.getItem(id).progress
                } catch (e: JrwiApiException) {
                    Timber.d(e, "The archive doesn't have $id")
                    null
                }
            val newer = there?.updatedAt.orEmpty() > jrwiProgress.last(id)?.updatedAt.orEmpty()
            if (there != null && newer) jrwiProgress.remember(id, there)
        }
    }

    /** TubeArchivist's downloads by video ID, without those that wait to be sent themselves. */
    private suspend fun downloads(): Map<String, FindroidEpisode> =
        withContext(Dispatchers.IO) {
            repository()
                .getDownloadedEpisodes()
                .mapNotNull { episode ->
                    taOfflineStore
                        .videoIdForItem(episode.id)
                        ?.takeIf { !taOfflineStore.hasPendingProgress(it) }
                        ?.let { it to episode }
                }
                .toMap()
        }

    private suspend fun take(episode: FindroidEpisode, watched: Boolean, position: Double?) {
        val ticks = if (watched) 0L else ((position ?: 0.0) * TICKS_PER_SECOND).toLong()
        val moved = abs(ticks - episode.playbackPositionTicks) > SLACK_SECONDS * TICKS_PER_SECOND
        if (watched == episode.played && !moved) return
        repository().setPlayedOnPhone(episode.id, watched, ticks)
        MediaChanges.watched(itemId = episode.id)
    }

    private fun due(key: String): Boolean {
        val now = System.currentTimeMillis()
        if (now - (askedAt[key] ?: 0L) < EACH_EVERY_MS) return false
        askedAt[key] = now
        return true
    }

    private suspend fun reached(what: String, follow: suspend () -> Unit): Boolean =
        try {
            follow()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Could not follow the marks of $what")
            false
        }

    private companion object {
        const val COORDINATOR_EVERY_MS = 30_000L
        const val EACH_EVERY_MS = 10 * 60_000L
        const val TICKS_PER_SECOND = 10_000_000L
        // A place this close to the phone's isn't worth changing
        const val SLACK_SECONDS = 15L
    }
}
