package dev.jdtech.jellyfin.player.local.domain

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.coordinator.CoordinatorProgress
import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.JrwiProgressSaved
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiUpdate
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.models.TICKS_PER_MS
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.WatchedAgain
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

/**
 * The servers that keep the place of what plays. [PlaceSync] decides what is saved with them and
 * which place is the newer one; this only carries that out, so its deciding can be tested without a
 * server. What can't be reached throws, except where it says otherwise. `player` is the player's
 * name for its saves ([PlaceSync.playerId]).
 */
interface PlaceServers {
    /** Each place another player, or this one, saved with the coordinator, as it happens. */
    val coordinatorSaves: Flow<CoordinatorProgress>

    /** The same for the JRWI archive. */
    val archiveSaves: Flow<JrwiProgressSaved>

    suspend fun saveInArchive(item: JrwiItem, audio: Boolean, place: Place, player: String)

    suspend fun inArchive(item: JrwiItem, audio: Boolean): JrwiProgress?

    /** False when the coordinator didn't take it; it doesn't throw. */
    suspend fun saveWithCoordinator(playing: Playing, place: Place, player: String): Boolean

    /** What the coordinator keeps, or null when it has nothing or can't be asked. */
    suspend fun withCoordinator(playing: Playing): CoordinatorProgress?

    /** Whether the app writes to TubeArchivist and Jellyfin itself, as the coordinator doesn't. */
    suspend fun appWrites(): Boolean

    val hasTubeArchivist: Boolean

    suspend fun saveInTubeArchivist(playing: Playing, videoId: String, place: Place, player: String)

    /** In seconds; null when it has none. */
    suspend fun inTubeArchivist(videoId: String): Double?

    /** Kept on the phone, to send to TubeArchivist once it's there. */
    fun sendLater(videoId: String, place: Place)

    /** A play session's place, or its end at [positionMs] once it's left. */
    suspend fun saveInJellyfin(
        playing: Playing,
        itemId: UUID,
        place: Place,
        positionMs: Long,
        player: String,
    )

    /** In seconds; null when Jellyfin doesn't have the item. */
    suspend fun inJellyfin(itemId: UUID): Double?

    /** A [WatchedMarks] of its own, for one thing that plays after the other. */
    fun watchedMarks(player: () -> String): WatchedMarks
}

/** Takes the watched marks off what's watched again, as [WatchedAgain] does. */
interface WatchedMarks {
    fun start(itemId: UUID, played: Boolean)

    fun taVideo(itemId: UUID, videoId: String)

    suspend fun beforeSave(itemId: UUID, positionMs: Long, durationMs: Long?)
}

class RealPlaceServers
@Inject
constructor(
    private val jrwiProgress: JrwiProgressSync,
    private val progressSync: CoordinatorProgressSync,
    private val taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val repository: JellyfinRepository,
    streams: ServerStreams,
) : PlaceServers {
    override val coordinatorSaves: Flow<CoordinatorProgress> = streams.coordinator.mapNotNull {
        (it as? CoordinatorUpdate.Progress)?.progress
    }

    override val archiveSaves: Flow<JrwiProgressSaved> = streams.archiver.mapNotNull {
        (it as? JrwiUpdate.Progress)?.saved
    }

    override suspend fun saveInArchive(
        item: JrwiItem,
        audio: Boolean,
        place: Place,
        player: String,
    ) {
        if (audio) {
            jrwiProgress.audioPlayed(
                item,
                place.seconds,
                place.finished,
                handOff = place.settled,
                place.durationSeconds,
                player,
            )
        } else {
            jrwiProgress.videoPlayed(
                item,
                place.seconds,
                place.finished,
                place.durationSeconds,
                player,
            )
        }
    }

    override suspend fun inArchive(item: JrwiItem, audio: Boolean): JrwiProgress? =
        jrwiProgress.progress(item, audio)

    override suspend fun saveWithCoordinator(
        playing: Playing,
        place: Place,
        player: String,
    ): Boolean =
        progressSync.save(
            youtubeId = playing.videoId,
            jellyfinItem = playing.itemId.takeIf { playing.videoId == null },
            positionSeconds = place.seconds,
            durationSeconds = place.durationSeconds,
            player = player,
        ) != null

    override suspend fun withCoordinator(playing: Playing): CoordinatorProgress? =
        progressSync.kept(
            youtubeId = playing.videoId,
            jellyfinItem = playing.itemId.takeIf { playing.videoId == null },
        )

    override suspend fun appWrites(): Boolean = progressSync.appWrites()

    override val hasTubeArchivist: Boolean
        get() = taApi.isConfigured

    override suspend fun saveInTubeArchivist(
        playing: Playing,
        videoId: String,
        place: Place,
        player: String,
    ) {
        progressSync.wrote(
            CoordinatorWriteTarget.TUBEARCHIVIST,
            videoId,
            place.seconds,
            watched = null,
            player = player,
            played = playing.episode?.video?.postId?.toString(),
        ) {
            taApi.postProgress(videoId, place.seconds)
        }
        taOfflineStore.clearPendingProgress(videoId)
    }

    override suspend fun inTubeArchivist(videoId: String): Double? =
        taApi.getVideo(videoId).player?.position

    override fun sendLater(videoId: String, place: Place) =
        taOfflineStore.addPendingProgress(videoId, place.seconds)

    override suspend fun saveInJellyfin(
        playing: Playing,
        itemId: UUID,
        place: Place,
        positionMs: Long,
        player: String,
    ) {
        val length = place.durationMs
        val ticks = positionMs * TICKS_PER_MS
        val report: suspend () -> Unit = {
            if (place.leaving && length != null) {
                repository.postPlaybackStop(itemId, ticks, (positionMs * 100 / length).toInt())
            } else {
                repository.postPlaybackProgress(itemId, ticks, isPaused = place.standing)
            }
        }
        val played = playing.videoId ?: playing.episode?.video?.postId?.toString()
        if (played == null) {
            report()
        } else {
            // Noted for the coordinator's comparison, as it writes this place too
            progressSync.wrote(
                CoordinatorWriteTarget.JELLYFIN,
                jellyfinId(itemId),
                positionMs / 1000.0,
                watched = null,
                player = player,
                played = played,
                write = report,
            )
        }
    }

    override suspend fun inJellyfin(itemId: UUID): Double? =
        repository.getItem(itemId)?.let { it.playbackPositionTicks / TICKS_PER_MS / 1000.0 }

    override fun watchedMarks(player: () -> String): WatchedMarks =
        object : WatchedMarks {
            private val again = WatchedAgain(taApi, progressSync, player)

            override fun start(itemId: UUID, played: Boolean) = again.start(itemId, played)

            override fun taVideo(itemId: UUID, videoId: String) = again.taVideo(itemId, videoId)

            override suspend fun beforeSave(itemId: UUID, positionMs: Long, durationMs: Long?) =
                again.beforeSave(repository, itemId, positionMs, durationMs)
        }
}

@Module
@InstallIn(SingletonComponent::class)
interface PlaceServersModule {
    @Binds fun servers(servers: RealPlaceServers): PlaceServers
}
