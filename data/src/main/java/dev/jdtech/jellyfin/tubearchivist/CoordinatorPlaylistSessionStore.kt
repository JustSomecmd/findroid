package dev.jdtech.jellyfin.tubearchivist

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * The playlists being watched, kept by the media coordinator (phase 5) when it has them, else in
 * Jellyfin as before ([fallback]). The coordinator keeps one note per playlist, so only the notes
 * that differ from what it gave are sent back, one each. Until both apps use the coordinator, it
 * keeps Jellyfin's copy in step itself.
 */
class CoordinatorPlaylistSessionStore(
    private val coordinatorApi: CoordinatorApi,
    private val fallback: TaPlaylistSessionStore,
) : TaPlaylistSessionStore {
    // What the coordinator gave at the last read, or null when that read was Jellyfin's
    @Volatile private var held: List<TaPlaylistSession>? = null

    override suspend fun read(): String? {
        val fromCoordinator =
            try {
                if (
                    coordinatorApi.isConfigured &&
                        coordinatorApi.has(CoordinatorFeature.PLAYLIST_SESSIONS)
                )
                    coordinatorApi.getPlaylistSessions()
                else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "The coordinator couldn't give the playlists being watched")
                null
            }
        held = fromCoordinator
        return if (fromCoordinator != null) TaPlaylistSessionSync.encode(fromCoordinator)
        else fallback.read()
    }

    override suspend fun write(text: String) {
        val given = held
        if (given == null) {
            fallback.write(text)
            return
        }
        val byPlaylist = given.associateBy { it.playlistId }
        TaPlaylistSessionSync.decode(text)
            .filter { byPlaylist[it.playlistId] != it }
            .forEach { coordinatorApi.savePlaylistSession(it) }
    }
}
