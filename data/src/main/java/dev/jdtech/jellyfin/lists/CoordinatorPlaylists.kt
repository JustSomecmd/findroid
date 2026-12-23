package dev.jdtech.jellyfin.lists

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaylist
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaylistChanged
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaylistEvent
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * TubeArchivist's playlists through the media coordinator, which reads one whole in a single
 * request and does what TubeArchivist can't, such as a rename or a move to anywhere, itself.
 *
 * Reading answers null when the coordinator isn't set up, doesn't have this or can't be reached, so
 * the app asks TubeArchivist as before. A change is only sent to a coordinator that answers just
 * then ([canChange]): once it's sent, a failure is the change's own, as TubeArchivist may have part
 * of it already.
 */
class CoordinatorPlaylists(private val coordinatorApi: CoordinatorApi) {
    suspend fun canRead(): Boolean =
        coordinatorApi.isConfigured && coordinatorApi.has(CoordinatorFeature.PLAYLISTS)

    suspend fun canChange(): Boolean =
        coordinatorApi.isConfigured &&
            coordinatorApi.has(CoordinatorFeature.PLAYLIST_EDITS, fresh = true)

    /** A playlist with its downloaded videos in order. */
    suspend fun playlist(playlistId: String): CoordinatorPlaylist? =
        ask("playlist $playlistId") { coordinatorApi.getPlaylist(playlistId) }

    /** Every playlist, or those of one [type]. */
    suspend fun playlists(type: String? = null): List<TaPlaylist>? =
        ask("the playlists") { coordinatorApi.getPlaylists(type) }

    /** Tells the coordinator, and through it other devices, of a change made in TubeArchivist. */
    suspend fun tellChanged(playlistId: String) {
        ask("a playlist's change") { coordinatorApi.playlistChanged(playlistId) }
    }

    /** Whether [event] is about something this phone did. */
    suspend fun isFromHere(event: CoordinatorPlaylistEvent): Boolean =
        event.device != null && event.device == coordinatorApi.deviceName()

    /**
     * Has the coordinator change the playlist [playlistId], or make one for null, with [request],
     * and answers the playlist as it is once it's done, or null once it's deleted. A long one, such
     * as copying hundreds of videos, is waited for; it's finished on the coordinator also when this
     * is cancelled. Throws when it didn't all go through.
     */
    suspend fun change(
        playlistId: String?,
        request: suspend CoordinatorApi.() -> CoordinatorPlaylistChanged,
    ): TaPlaylist? {
        // What was told before the change isn't about it
        val before = coordinatorApi.getEvents(limit = 1).lastId ?: 0L
        val answer = coordinatorApi.request()
        if (!answer.pending) {
            if (!answer.complete) throw IOException(answer.error ?: INCOMPLETE)
            return answer.playlist
        }
        val done =
            withTimeoutOrNull(WAIT_MS) { finished(playlistId, before) } ?: throw IOException(SLOW)
        if (!done.complete) throw IOException(done.error ?: INCOMPLETE)
        if (done.what == CoordinatorPlaylistEvent.DELETED) return null
        val id = done.newId ?: done.playlistId ?: return null
        return coordinatorApi.getPlaylist(id).playlist
    }

    /**
     * Waits for the coordinator's word that this phone's change to [playlistId] is done, or that
     * the playlist it asked for is made, asking after the event [last].
     */
    private suspend fun finished(playlistId: String?, last: Long): CoordinatorPlaylistEvent {
        var after = last
        while (true) {
            delay(ASK_AGAIN_MS)
            val events =
                try {
                    coordinatorApi.getEvents(after = after).events
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Out of reach for a moment, while it carries on
                    Timber.w(e, "Could not ask whether a playlist's change is done")
                    continue
                }
            events
                .mapNotNull { it.playlistChange }
                .firstOrNull {
                    val ofThis =
                        if (playlistId == null) it.what == CoordinatorPlaylistEvent.MADE
                        else it.playlistId == playlistId
                    ofThis && isFromHere(it)
                }
                ?.let {
                    return it
                }
            events.lastOrNull()?.let { after = it.id }
        }
    }

    private suspend fun <T> ask(what: String, block: suspend () -> T): T? {
        return try {
            if (canRead()) block() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The coordinator couldn't give $what")
            null
        }
    }

    private companion object {
        const val ASK_AGAIN_MS = 3_000L
        const val WAIT_MS = 30 * 60_000L
        const val INCOMPLETE = "Not all of the change went through"
        const val SLOW = "The coordinator is still working on the playlist"
    }
}
