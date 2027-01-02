package dev.jdtech.jellyfin.lists

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorContinueChange
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.coordinator.CoordinatorWatchLater
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaUnavailableReason
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import timber.log.Timber

/** The videos that can't be watched on YouTube any more, as the media coordinator has them. */
data class RemovedVideos(
    /** Newest published first. */
    val videos: List<TaVideo>,
    /**
     * Those for a channel's members, newest first as well: YouTube still has them, so they aren't
     * in [videos] and don't count with them.
     */
    val membersOnly: List<TaVideo>,
    /**
     * Whether the coordinator asked YouTube about each, and so knows why ([TaVideo.unavailable]).
     * An older one gives every video TubeArchivist marks removed.
     */
    val checked: Boolean,
    /** How many more TubeArchivist marks removed that YouTube hasn't been asked about yet. */
    val checking: Int,
)

/** How much [RemovedVideos] comes to, without the videos for members only. */
data class RemovedCount(
    val videos: Int,
    /** In bytes. */
    val mediaSize: Long,
    /** In seconds. */
    val duration: Long,
    /** As [RemovedVideos.checking]. */
    val checking: Int,
)

/**
 * The lists the media coordinator keeps (phase 4): the videos that can't be watched on YouTube any
 * more, and Watch Later with its counts. Each answers null when the coordinator isn't set up,
 * doesn't have the list or can't be reached, so the app looks for itself as before.
 *
 * A video put in or taken out of Watch Later on this phone is told to the coordinator, so its count
 * changes at once rather than at its next read.
 */
class CoordinatorLists(
    private val coordinatorApi: CoordinatorApi,
    streams: ServerStreams,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Watch Later's playlist, once the coordinator has said which it is
    @Volatile private var watchLaterId: String? = null

    /** Watch Later's counts each time the coordinator says they changed. */
    val watchLaterChanges: Flow<CoordinatorWatchLater> =
        streams.coordinator
            .mapNotNull { (it as? CoordinatorUpdate.Event)?.event?.watchLater }
            .onEach { watchLaterId = it.playlistId }

    /** What any device takes off Continue watching, or puts back. */
    val continueChanges: Flow<CoordinatorContinueChange> =
        streams.coordinator.mapNotNull { (it as? CoordinatorUpdate.Event)?.event?.continueChange }

    init {
        scope.launch {
            MediaChanges.playlists.collect { playlistId ->
                // One that changes playlists itself counts Watch Later again without being told
                if (coordinatorApi.has(CoordinatorFeature.PLAYLIST_EDITS)) return@collect
                // Before Watch Later is known, any playlist may be it
                val known = watchLaterId
                if (known == null || known == playlistId) tellWatchLaterChanged()
            }
        }
    }

    /** Watch Later's playlist and counts, or null to look for it on TubeArchivist. */
    suspend fun watchLater(): CoordinatorWatchLater? =
        ask("Watch Later") {
            if (!coordinatorApi.has(CoordinatorFeature.WATCH_LATER)) return@ask null
            coordinatorApi.getWatchLater().also { watchLaterId = it.playlistId }
        }

    /** Tells the coordinator Watch Later was made on this phone, so it finds it at once. */
    fun watchLaterMade() {
        scope.launch { tellWatchLaterChanged() }
    }

    private suspend fun tellWatchLaterChanged() {
        ask("Watch Later's change") {
            if (!coordinatorApi.has(CoordinatorFeature.WATCH_LATER)) return@ask null
            coordinatorApi.watchLaterChanged().also { watchLaterId = it.playlistId }
        }
    }

    /** The [removedVideos] as last read, so their page opens with them while it asks again. */
    @Volatile
    var lastRemoved: RemovedVideos? = null
        private set

    /**
     * Every video that can't be watched on YouTube any more, newest published first, or null when
     * the coordinator hasn't read the list whole yet.
     */
    suspend fun removedVideos(): RemovedVideos? =
        ask("the removed videos") {
                if (!coordinatorApi.has(CoordinatorFeature.REMOVED_LIST)) return@ask null
                val videos = mutableListOf<TaVideo>()
                var checking = 0
                var page = 1
                while (true) {
                    val answer = coordinatorApi.getRemoved(page = page, size = REMOVED_PAGE)
                    if (answer.indexed == null) return@ask null
                    videos += answer.videos
                    checking = answer.checking
                    if (!answer.more || answer.videos.isEmpty()) break
                    page++
                }
                // One that came or went between two pages can be on both
                val (membersOnly, gone) =
                    videos
                        .distinctBy { it.youtubeId }
                        .partition { it.unavailable?.why == TaUnavailableReason.MEMBERS_ONLY }
                RemovedVideos(
                    videos = gone,
                    membersOnly = membersOnly,
                    checked = coordinatorApi.has(CoordinatorFeature.REMOVED_CHECKED),
                    checking = checking,
                )
            }
            .also { lastRemoved = it }

    /**
     * How many of them there are, for the button to them: counted by the coordinator since its
     * 0.37.0, so only the numbers are sent. An older one gives the whole list to count. Null as
     * [removedVideos], and when the coordinator doesn't ask YouTube itself.
     */
    suspend fun removedCount(): RemovedCount? {
        if (!coordinatorApi.has(CoordinatorFeature.REMOVED_CHECKED)) return null
        if (!coordinatorApi.has(CoordinatorFeature.REMOVED_KINDS)) {
            return removedVideos()?.let { removed ->
                RemovedCount(
                    videos = removed.videos.size,
                    mediaSize = removed.videos.sumOf { it.mediaSize ?: 0L },
                    duration = removed.videos.sumOf { it.player?.duration?.toLong() ?: 0L },
                    checking = removed.checking,
                )
            }
        }
        return ask("the count of removed videos") {
            val answer = coordinatorApi.getRemoved(size = 1)
            if (answer.indexed == null) return@ask null
            val count = answer.unavailable
            RemovedCount(
                videos = count.videos,
                mediaSize = count.mediaSize,
                duration = count.duration.toLong(),
                checking = answer.checking,
            )
        }
    }

    private suspend fun <T> ask(what: String, block: suspend () -> T?): T? {
        if (!coordinatorApi.isConfigured) return null
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The coordinator couldn't give $what")
            null
        }
    }

    private companion object {
        const val REMOVED_PAGE = 100
    }
}
