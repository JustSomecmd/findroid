package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Marks TubeArchivist videos watched, or not, everywhere the mark is kept: with the coordinator, in
 * TubeArchivist, on its copy in Jellyfin, on this phone's download, and on the JRWI episode the
 * video is a version of. The one way it's set by hand, for a video on its page or from its menu,
 * and for many of a channel. While the coordinator writes progress, TubeArchivist and Jellyfin are
 * left to it. In offline mode the mark goes on the phone's copy, and to the servers once there's a
 * connection.
 */
class TaWatchedMarks(
    private val taApi: TaApi,
    private val lookup: TaJellyfinLookup,
    private val offlineStore: TaOfflineStore,
    private val progressSync: CoordinatorProgressSync,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    // Online or offline, as it is at the time
    private val repository: () -> JellyfinRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Marks [video]. [episodeId] is its copy in Jellyfin and [jrwiItemId] the JRWI episode it's a
     * version of, each when known. Throws when the mark couldn't be kept; a failure in Jellyfin or
     * the archive alone doesn't count.
     */
    suspend fun set(
        video: TaVideo,
        watched: Boolean,
        episodeId: UUID? = null,
        jrwiItemId: Long? = null,
    ) {
        val videoId = video.youtubeId
        if (!taApi.isOnline) {
            setOnPhone(videoId, watched, episodeId)
            return
        }
        // The coordinator keeps the mark too (phase 3), and writes it itself once it writes
        // progress, to TubeArchivist and its copy in Jellyfin
        val appWrites = progressSync.appWrites()
        val kept =
            progressSync.save(
                youtubeId = videoId,
                positionSeconds = if (watched) video.player?.position ?: 0.0 else 0.0,
                durationSeconds = video.player?.duration?.takeIf { it > 0 },
                finished = watched,
            )
        if (appWrites) {
            progressSync.wrote(CoordinatorWriteTarget.TUBEARCHIVIST, videoId, null, watched) {
                taApi.setWatched(videoId, watched)
            }
        } else if (kept == null) {
            throw IOException("The media coordinator can't be reached, so the mark wasn't saved")
        }
        MediaChanges.watched(videoId = videoId, marked = watched)
        coroutineScope {
            // A JRWI episode's YouTube version: the episode is watched, or not, in JRWI mode too,
            // both its versions on the archive and its archived video
            launch {
                val itemId = jrwiItemId ?: jrwiProgress.itemIdForYoutube(videoId)
                if (itemId != null) jrwiProgress.setWatchedById(itemId, watched)
            }
            val episode = episodeId ?: offlineStore.savedItemId(videoId)
            if (appWrites) {
                (episode ?: lookup.knownEpisodeId(videoId))?.let {
                    markInJellyfin(it, videoId, watched)
                }
            } else {
                // The coordinator writes Jellyfin, but not the phone's download of it: its mark
                // goes on the phone here, so Downloads shows it
                episode?.let { repository().setPlayedOnPhone(it, watched, 0L) }
            }
        }
    }

    private suspend fun setOnPhone(videoId: String, watched: Boolean, episodeId: UUID?) =
        withContext(Dispatchers.IO) {
            offlineStore.addPendingMark(videoId, watched)
            val episode = episodeId ?: offlineStore.savedItemId(videoId)
            if (episode != null) {
                if (watched) repository().markAsPlayed(episode)
                else repository().markAsUnplayed(episode)
            }
            MediaChanges.watched(videoId = videoId, marked = watched)
            // The JRWI episode it's a version of, as kept with the download
            episode
                ?.let { jrwiDownloads.savedVideoForEpisode(it.toString()) }
                ?.let { jrwiProgress.setWatched(it.item, watched) }
        }

    /**
     * Marks every one of [videos], all of [channel], a few at a time, going on when the page that
     * asked closes. [onMarked] is told of each. Throws at the first that couldn't be kept, which
     * leaves those not marked yet as they were.
     */
    suspend fun setAll(
        videos: List<TaVideo>,
        channel: TaChannel?,
        watched: Boolean,
        onMarked: (TaVideo) -> Unit,
    ) {
        scope
            .async {
                if (taApi.isOnline && progressSync.appWrites()) {
                    findInJellyfin(videos.map { it.youtubeId }, channel)
                }
                val limit = Semaphore(MARKS_AT_ONCE)
                coroutineScope {
                    videos.forEach { video ->
                        launch {
                            limit.withPermit {
                                set(video, watched)
                                onMarked(video)
                            }
                        }
                    }
                }
            }
            .await()
    }

    /** Their copies in Jellyfin, asked for together rather than each on its own. */
    private suspend fun findInJellyfin(videoIds: List<String>, channel: TaChannel?) {
        try {
            lookup.prefetch(videoIds, channel)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not look the channel's videos up in Jellyfin")
        }
    }

    /** Keeps Jellyfin in step, which the coordinator does while it writes progress. */
    private suspend fun markInJellyfin(episodeId: UUID, videoId: String, watched: Boolean) {
        try {
            progressSync.wrote(
                CoordinatorWriteTarget.JELLYFIN,
                jellyfinId(episodeId),
                null,
                watched,
                played = videoId,
            ) {
                if (watched) repository().markAsPlayed(episodeId)
                else repository().markAsUnplayed(episodeId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not mark $videoId in Jellyfin")
        }
    }

    private companion object {
        // How many videos are marked at once
        const val MARKS_AT_ONCE = 4
    }
}

/** The video as [TaWatchedMarks] leaves it: unwatched starts over. */
fun TaVideo.markedAs(watched: Boolean): TaVideo = copy(player = player.markedAs(watched))

fun TaPlayer?.markedAs(watched: Boolean): TaPlayer {
    val player = this ?: TaPlayer()
    return player.copy(
        watched = watched,
        progress = null,
        position = if (watched) player.position else 0.0,
    )
}
