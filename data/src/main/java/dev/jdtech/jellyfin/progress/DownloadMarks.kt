package dev.jdtech.jellyfin.progress

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.jrwi.JRWI_DEVICE_NAME
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiApiException
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiProgressStore
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.links.jellyfinUuid
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.TICKS_PER_SECOND
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaApiException
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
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

    private val _finished = MutableSharedFlow<DownloadFinished>(extraBufferCapacity = 256)

    /** The downloads the servers say are finished, by another device than this, as they're read. */
    val finished: SharedFlow<DownloadFinished> = _finished.asSharedFlow()

    /**
     * Brings them all up to date. False when a server couldn't be reached. With [again] also those
     * asked about a moment ago.
     */
    suspend fun update(again: Boolean = false): Boolean {
        if (again) {
            coordinatorAskedAt = 0
            askedAt.clear()
        }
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
        val others = jellyfinDownloads()
        if (downloads.isEmpty() && others.isEmpty()) return emptySet()
        val thisPhone = coordinatorApi.deviceName()
        val places =
            coordinatorApi.getProgress(
                youtubeIds = downloads.keys.toList(),
                jellyfinIds = others.keys.map(::jellyfinId),
            )
        return places.mapNotNullTo(HashSet<String>()) { saved ->
            // No place: never saved, so there's nothing to follow
            if (!saved.finished && saved.position == null) return@mapNotNullTo null
            val videoId = saved.youtubeId
            val item =
                if (videoId != null) downloads[videoId]
                else saved.jellyfinId?.let(::jellyfinUuid)?.let(others::get)
            if (item == null) return@mapNotNullTo null
            // Without a device it may be this phone's own mark, which its copy has already
            if (saved.finished && saved.device != thisPhone) {
                if (saved.device != null || !item.played) tell(item, saved.updatedAt)
            }
            if (videoId == null) return@mapNotNullTo null
            (item as? FindroidEpisode)?.let { take(it, saved.finished, saved.position) }
            videoId
        }
    }

    /**
     * Jellyfin's own movies and episodes on the phone, by ID. Not the JRWI ones, whose places the
     * archive has.
     */
    private suspend fun jellyfinDownloads(): Map<UUID, FindroidItem> =
        withContext(Dispatchers.IO) {
            val jrwi = jrwiDownloads.savedVideos().map { it.episodeId }.toSet()
            (repository().getDownloads().filterIsInstance<FindroidMovie>() +
                    repository().getDownloadedEpisodes())
                .filter {
                    it.id.toString() !in jrwi && taOfflineStore.videoIdForItem(it.id) == null
                }
                .associateBy { it.id }
        }

    // A JRWI episode's is told from the archive, which knows the device where this is its copy
    private suspend fun tell(item: FindroidItem, at: String?) {
        val downloadedAt = item.downloadedAt() ?: return
        // Without a time, one watched before it was downloaded looks the same. That's seen at the
        // first look, soon after the download, and its copy is marked then
        if (at == null && System.currentTimeMillis() - downloadedAt < FIRST_LOOK_MS) return
        withContext(Dispatchers.IO) {
            if (jrwiDownloads.savedVideoForEpisode(item.id.toString()) != null) return@withContext
            _finished.tryEmit(
                DownloadFinished(item.name, millis(at), downloadedAt, videoItemId = item.id)
            )
        }
    }

    /** When the file of a whole download was last written, or null without one. */
    private fun FindroidItem.downloadedAt(): Long? =
        sources
            .firstOrNull { it.type == FindroidSourceType.LOCAL && !it.path.endsWith(".download") }
            ?.let { File(it.path).lastModified() }

    private fun millis(at: String?): Long =
        try {
            at?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
        } catch (_: DateTimeParseException) {
            null
        } ?: System.currentTimeMillis()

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
            if (player != null) {
                // The phone's own marks are on its copy already, so this is another device's
                if (player.watched && !episode.played) tell(episode, null)
                take(episode, player.watched, player.position)
            }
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
            if (there != null && there.finished && there.device != JRWI_DEVICE_NAME) {
                tellJrwi(id, there.updatedAt)
            }
        }
    }

    // Its audio and its video, whichever are on the phone
    private suspend fun tellJrwi(itemId: Long, at: String?) =
        withContext(Dispatchers.IO) {
            val audio = jrwiDownloads.get(itemId)?.takeIf { it.done && it.isAudio }
            if (audio != null) {
                val downloadedAt = jrwiDownloads.audioFile(itemId).lastModified()
                _finished.tryEmit(
                    DownloadFinished(audio.title, millis(at), downloadedAt, jrwiAudioId = itemId)
                )
            }
            val video = jrwiDownloads.savedVideos().firstOrNull { it.item.id == itemId }
            if (video != null) {
                val episode =
                    repository().getDownloadedEpisodes().firstOrNull {
                        it.id.toString() == video.episodeId
                    }
                val downloadedAt = episode?.downloadedAt() ?: return@withContext
                _finished.tryEmit(
                    DownloadFinished(
                        video.item.title,
                        millis(at),
                        downloadedAt,
                        videoItemId = episode.id,
                        jrwiItemId = itemId,
                    )
                )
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
        const val FIRST_LOOK_MS = 10 * 60_000L
        // A place this close to the phone's isn't worth changing
        const val SLACK_SECONDS = 15L
    }
}

/**
 * A download finished on another device at [finishedAt], in milliseconds as the rest: a video by
 * its Jellyfin item [videoItemId], with [jrwiItemId] when it's a JRWI episode's, or a JRWI
 * episode's audio, [jrwiAudioId]. Its file was there from [downloadedAt].
 */
data class DownloadFinished(
    val title: String,
    val finishedAt: Long,
    val downloadedAt: Long,
    val videoItemId: UUID? = null,
    val jrwiItemId: Long? = null,
    val jrwiAudioId: Long? = null,
)
