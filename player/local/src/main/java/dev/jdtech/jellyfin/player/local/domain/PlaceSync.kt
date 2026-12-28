package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.coordinator.CoordinatorUpdate
import dev.jdtech.jellyfin.coordinator.CoordinatorWriteTarget
import dev.jdtech.jellyfin.jrwi.JRWI_DEVICE_NAME
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiUpdate
import dev.jdtech.jellyfin.links.jellyfinId
import dev.jdtech.jellyfin.links.jellyfinUuid
import dev.jdtech.jellyfin.models.TICKS_PER_MS
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.repository.WatchedAgain
import dev.jdtech.jellyfin.streams.ServerStreams
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** What a player plays, as the servers that keep its place know it. */
data class Playing(
    /** The player's own name for it, the same for as long as it plays. */
    val key: String,
    /** Its item in Jellyfin; null for a JRWI episode's audio. */
    val itemId: UUID?,
    /** Its video in TubeArchivist, when it's one. */
    val videoId: String?,
    /** Its episode in the JRWI archive, when it's one. */
    val episode: JrwiItem?,
    /** The episode's audio plays, rather than its video or that video's sound. */
    val audio: Boolean = false,
    /** Whether [videoId] was looked up yet: until then it isn't known whose place this is. */
    val known: Boolean = true,
) {
    /** What the server that decides its place calls it; null while that isn't [known]. */
    internal val id: String?
        get() =
            when {
                episode != null -> archiveId(episode.id)
                known -> videoId ?: itemId?.toString()
                else -> null
            }
}

/** A moment in what plays, to save. */
data class Place(
    val positionMs: Long,
    val durationMs: Long?,
    /** Paused or ended there, rather than playing on. */
    val standing: Boolean,
    /** Something else plays next, or the player closes. */
    val leaving: Boolean = false,
    /** Played to its end. */
    val finished: Boolean = false,
) {
    /** It stays there for now: a JRWI episode's other version is moved along, pages update. */
    val settled: Boolean
        get() = standing || leaving
}

/** Where another player left what plays here, after this one last saved it. */
data class Elsewhere(val positionMs: Long, val finished: Boolean)

/**
 * Keeps the place of what a player plays on the servers, and knows when another player, on this
 * phone or another device, moved it on since. One for each player, and the same in both:
 * - **Who decides:** the JRWI archive for its episodes; the coordinator for the rest while it takes
 *   saves, else TubeArchivist for its videos and Jellyfin for its own items.
 * - **Saving:** to each server that keeps the place ([save]). While the player stands still, a
 *   place that was saved already isn't saved again, nor one another player has moved on from, so an
 *   older place can't take a newer one's.
 * - **Following:** what the others save is told by the servers' streams ([follow]), and asked for
 *   when coming back to the player ([lookElsewhere]).
 */
class PlaceSync
@Inject
constructor(
    private val jrwiProgress: JrwiProgressSync,
    private val progressSync: CoordinatorProgressSync,
    private val taApi: TaApi,
    private val taOfflineStore: TaOfflineStore,
    private val repository: JellyfinRepository,
    private val streams: ServerStreams,
) {
    /** This player, as its saves name it (the archive's v0.33). */
    var playerId: String = UUID.randomUUID().toString()
        private set

    /** What each server that took a place was last told, for what plays as [key]. */
    private class Told(val key: String) {
        var archive: Place? = null
        var tubeArchivistMs: Long? = null
        var coordinatorMs: Long? = null
        var jellyfinMs: Long? = null

        /** Something was sent to the coordinator, whether it took it or not. */
        var toCoordinator = false
    }

    private var told: Told? = null

    /** The last save of another player, by what the server calls it ([Playing.id]). */
    private var elsewhere: Pair<String, Elsewhere>? = null

    /** Takes the watched mark off what's watched again. */
    private val watchedAgain = WatchedAgain(taApi, progressSync, player = { playerId })

    private fun toldOf(playing: Playing): Told? = told?.takeIf { it.key == playing.key }

    /** The player is made anew: other saves than its own are another player's from here on. */
    fun renew() {
        playerId = UUID.randomUUID().toString()
        told = null
        elsewhere = null
    }

    /**
     * Something starts playing as [key] ([Playing.key]): Jellyfin's item [itemId], [watched] before
     * or not, or a JRWI episode's audio without one.
     */
    fun start(key: String, itemId: UUID? = null, watched: Boolean = false) {
        told = Told(key)
        elsewhere = null
        itemId?.let { watchedAgain.start(it, watched) }
    }

    /** Playing (again): this player moves it from here on, wherever another one left it. */
    fun playsOn() {
        elsewhere = null
    }

    /** Where another player left [playing] after this one last saved it, as the streams told. */
    private fun leftElsewhere(playing: Playing): Elsewhere? =
        elsewhere?.takeIf { (id) -> id == playing.id }?.second

    /**
     * Saves [place] with every server that keeps it, at once, and comes back when they have it, or
     * couldn't take it. With [everywhere] false only Jellyfin is told, and without [toJellyfin]
     * only the others.
     */
    suspend fun save(
        playing: Playing,
        place: Place,
        everywhere: Boolean = true,
        toJellyfin: Boolean = true,
    ) {
        val left = leftElsewhere(playing)?.takeIf { place.standing }
        if (left == null) {
            send(playing, place, watchedAgain, everywhere, toJellyfin)
        } else if (place.leaving) {
            // Another player moved it on while this one stood still: the older place here isn't
            // saved over it, and the play session ends where the newer save is
            val end = place.durationMs.takeIf { left.finished } ?: left.positionMs
            toJellyfin(playing, place, end)
        }
        // Pages showing the video update when it's paused or left, not every few seconds; for
        // Jellyfin, saving it tells them
        if (everywhere && place.settled) playing.videoId?.let { MediaChanges.watched(videoId = it) }
    }

    /**
     * Saves [place] for something that played before, wherever it was saved since: finished or not
     * after all. Short of its end, the watched marks come off.
     */
    suspend fun putBack(playing: Playing, place: Place) {
        val again = WatchedAgain(taApi, progressSync, player = { playerId })
        playing.itemId?.let { again.start(it, played = true) }
        send(playing, place, again, everywhere = true, toJellyfin = true)
        playing.videoId?.let { MediaChanges.watched(videoId = it) }
    }

    private suspend fun send(
        playing: Playing,
        place: Place,
        again: WatchedAgain,
        everywhere: Boolean,
        toJellyfin: Boolean,
    ) = coroutineScope {
        if (everywhere) launch { toArchive(playing, place) }
        // Watched before, it's being watched again: the marks come off before the saves that give
        // it a place to carry on from
        playing.itemId?.let { itemId ->
            playing.videoId?.let { again.taVideo(itemId, it) }
            again.beforeSave(repository, itemId, place.positionMs, place.durationMs)
        }
        if (everywhere) {
            launch { toCoordinator(playing, place) }
            launch { toTubeArchivist(playing, place) }
        }
        if (toJellyfin) launch { toJellyfin(playing, place, place.positionMs) }
        Unit
    }

    /** Jellyfin follows a play session: how far it is, and where it ended once it's left. */
    private suspend fun toJellyfin(playing: Playing, place: Place, positionMs: Long) {
        val itemId = playing.itemId ?: return
        val length = place.durationMs
        // Left before it loaded
        if (place.leaving && length == null) return
        val ticks = positionMs * TICKS_PER_MS
        val report: suspend () -> Unit = {
            if (place.leaving && length != null) {
                repository.postPlaybackStop(itemId, ticks, (positionMs * 100 / length).toInt())
            } else {
                repository.postPlaybackProgress(itemId, ticks, isPaused = place.standing)
            }
        }
        val played = playing.videoId ?: playing.episode?.video?.postId?.toString()
        attempt("the progress in Jellyfin") {
            if (played == null) {
                report()
            } else {
                // Noted for the coordinator's comparison, as it writes this place too
                progressSync.wrote(
                    CoordinatorWriteTarget.JELLYFIN,
                    jellyfinId(itemId),
                    positionMs / 1000.0,
                    watched = null,
                    player = playerId,
                    played = played,
                    write = report,
                )
            }
            toldOf(playing)?.jellyfinMs = positionMs
        }
    }

    /** The JRWI archive keeps one place for an episode's video and audio. */
    private suspend fun toArchive(playing: Playing, place: Place) {
        val item = playing.episode ?: return
        val last = toldOf(playing)?.archive
        val same = last != null && last.positionMs == place.positionMs && last.settled
        if (place.standing && same && (last.finished || !place.finished)) return
        val seconds = place.positionMs / 1000.0
        val length = place.durationMs?.div(1000.0)
        attempt("the JRWI progress of ${item.id}") {
            if (playing.audio) {
                jrwiProgress.audioPlayed(
                    item,
                    seconds,
                    place.finished,
                    handOff = place.settled,
                    length,
                    playerId,
                )
            } else {
                jrwiProgress.videoPlayed(item, seconds, place.finished, length, playerId)
            }
            toldOf(playing)?.archive = place
            savedHere(playing)
        }
    }

    /**
     * The coordinator (phase 3) keeps the places of TubeArchivist's videos and Jellyfin's own
     * items. The archive's episodes it copies from there. While it writes progress, a save it
     * couldn't take waits on the phone, as nothing else saves a TubeArchivist video's place then.
     */
    private suspend fun toCoordinator(playing: Playing, place: Place) {
        if (playing.episode != null || !playing.known) return
        val last = toldOf(playing)
        if (place.standing && last?.coordinatorMs == place.positionMs) return
        last?.toCoordinator = true
        val videoId = playing.videoId
        val seconds = place.positionMs / 1000.0
        val kept =
            progressSync.save(
                youtubeId = videoId,
                jellyfinItem = playing.itemId.takeIf { videoId == null },
                positionSeconds = seconds,
                durationSeconds = place.durationMs?.div(1000.0),
                player = playerId,
            )
        if (kept != null) {
            toldOf(playing)?.coordinatorMs = place.positionMs
            savedHere(playing)
        } else if (videoId != null && !progressSync.appWrites()) {
            taOfflineStore.addPendingProgress(videoId, seconds)
        }
    }

    /** TubeArchivist, unless the coordinator writes there; kept to send later when it's away. */
    private suspend fun toTubeArchivist(playing: Playing, place: Place) {
        val videoId = playing.videoId ?: return
        if (!taApi.isConfigured || !progressSync.appWrites()) return
        if (place.standing && toldOf(playing)?.tubeArchivistMs == place.positionMs) return
        val seconds = place.positionMs / 1000.0
        val saved =
            attempt("the progress in TubeArchivist") {
                progressSync.wrote(
                    CoordinatorWriteTarget.TUBEARCHIVIST,
                    videoId,
                    seconds,
                    watched = null,
                    player = playerId,
                    played = playing.episode?.video?.postId?.toString(),
                ) {
                    taApi.postProgress(videoId, seconds)
                }
                taOfflineStore.clearPendingProgress(videoId)
                toldOf(playing)?.tubeArchivistMs = place.positionMs
            }
        if (!saved) taOfflineStore.addPendingProgress(videoId, seconds)
    }

    private suspend fun attempt(what: String, save: suspend () -> Unit): Boolean =
        try {
            save()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not save $what")
            false
        }

    /** The server that decides has this player's place, so another's before it is the older one. */
    private fun savedHere(playing: Playing) {
        if (elsewhere?.first == playing.id) elsewhere = null
    }

    /**
     * Follows what other players save of what [current] gives, for as long as this runs, through
     * the servers' streams. [current] is null while it plays here, as this player then moves it.
     * [onFinished] is called when another played it to its end.
     */
    suspend fun follow(current: () -> Playing?, onFinished: () -> Unit): Unit = coroutineScope {
        fun saved(id: String, player: String?, left: Elsewhere?) {
            // One place is kept, that of what plays here
            if (id != current()?.id) return
            // This player's own save is newer than what another one left
            if (player == playerId) {
                elsewhere = null
                return
            }
            elsewhere = id to (left ?: return)
            if (left.finished) onFinished()
        }
        launch {
            streams.coordinator.collect { update ->
                val save = (update as? CoordinatorUpdate.Progress)?.progress ?: return@collect
                val id =
                    save.youtubeId
                        ?: save.jellyfinId?.let { jellyfinUuid(it) }?.toString()
                        ?: return@collect
                val left = save.position?.let { Elsewhere(it.toMillis(), save.finished) }
                saved(id, save.player, left)
            }
        }
        launch {
            streams.archiver.collect { update ->
                val save = (update as? JrwiUpdate.Progress)?.saved ?: return@collect
                if (markedHere(save.device, save.player)) return@collect
                val playing = current() ?: return@collect
                val item = playing.episode?.takeIf { it.id == save.itemId } ?: return@collect
                // In the timeline of the version it was saved in
                val inAudio = save.postId != null && save.postId == item.audio?.postId
                val seconds =
                    when {
                        inAudio == playing.audio || save.postId == null -> save.position
                        playing.audio -> item.audioSeconds(save.position)
                        else -> item.videoSeconds(save.position)
                    }
                val left = Elsewhere(seconds.toMillis(), save.finished)
                saved(archiveId(item.id), save.player, left)
            }
        }
    }

    /**
     * Coming back to the player, which stands still at [positionMs]: where another player left
     * [playing] since, when that's its end or more than a few seconds from here. Null when there's
     * nothing to go to: it was saved here last, this player saved nothing yet to compare with, or
     * the servers didn't answer in time.
     */
    suspend fun lookElsewhere(playing: Playing, positionMs: Long): Elsewhere? =
        try {
            withTimeoutOrNull(LOOK_TIMEOUT_MS) {
                    val item = playing.episode
                    if (item != null) askArchive(playing, item) else askOthers(playing, positionMs)
                }
                // Kept, so leaving it here ends it where the other player did
                ?.also { left -> playing.id?.let { if (left.finished) elsewhere = it to left } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not ask where it was left elsewhere")
            null
        }

    private suspend fun askArchive(playing: Playing, item: JrwiItem): Elsewhere? {
        val last = toldOf(playing)?.archive?.takeIf { !it.finished } ?: return null
        val now = jrwiProgress.progress(item, playing.audio) ?: return null
        if (now.player == playerId || markedHere(now.device, now.player)) return null
        if (now.finished) return Elsewhere(now.position.toMillis(), finished = true)
        elsewhere = null
        return movedFrom(last.positionMs, now.position)
    }

    private suspend fun askOthers(playing: Playing, positionMs: Long): Elsewhere? {
        // Not looked up yet, so the video it is isn't known: nothing to compare
        val itemId = playing.itemId?.takeIf { playing.known } ?: return null
        val videoId = playing.videoId
        // Told as it happened, while the app was away
        leftElsewhere(playing)?.let { left ->
            if (left.finished) return left
            elsewhere = null
            return movedFrom(positionMs, left.positionMs / 1000.0)
        }
        // The coordinator knows which player saved last
        val kept =
            progressSync.kept(
                youtubeId = videoId,
                jellyfinItem = itemId.takeIf { videoId == null },
            )
        if (kept != null && (kept.finished || kept.position != null)) {
            val seconds = kept.position ?: 0.0
            return when {
                kept.player == playerId -> null
                // Only once something was sent from here, so a finished video that's opened to be
                // watched again doesn't close
                kept.finished ->
                    Elsewhere(seconds.toMillis(), finished = true).takeIf {
                        toldOf(playing)?.toCoordinator == true
                    }
                else -> movedFrom(positionMs, seconds)
            }
        }
        val last = toldOf(playing) ?: return null
        if (videoId != null && taApi.isConfigured) {
            val lastMs = last.tubeArchivistMs ?: last.coordinatorMs ?: return null
            return taApi.getVideo(videoId).player?.position?.let { movedFrom(lastMs, it) }
        }
        val lastMs = last.jellyfinMs ?: return null
        val item = repository.getItem(itemId) ?: return null
        return movedFrom(lastMs, item.playbackPositionTicks / TICKS_PER_MS / 1000.0)
    }

    /**
     * Whether a save in the archive is a mark set by hand on this phone, such as on the episode's
     * page, rather than a player's: whoever set it can see what plays here.
     */
    private fun markedHere(device: String?, player: String?): Boolean =
        player == null && device == JRWI_DEVICE_NAME

    /**
     * The place at [seconds], when that's far enough from [fromMs] to be another player's. Not the
     * start, which is where Jellyfin puts a video played to its end or barely begun.
     */
    private fun movedFrom(fromMs: Long, seconds: Double): Elsewhere? =
        seconds
            .toMillis()
            .takeIf { it > 0 && abs(it - fromMs) > TOLERANCE_MS }
            ?.let { Elsewhere(it, finished = false) }

    private fun Double.toMillis(): Long = (this * 1000).toLong()

    private companion object {
        // How long coming back to a player waits for the servers
        const val LOOK_TIMEOUT_MS = 4_000L
        const val TOLERANCE_MS = 10_000L
        // Jellyfin counts time in ticks of 100 nanoseconds
    }
}

private fun archiveId(itemId: Long): String = "jrwi:$itemId"
