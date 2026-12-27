package dev.jdtech.jellyfin.tubearchivist

import android.content.Context
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaylistChanged
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaylistEvent
import dev.jdtech.jellyfin.coordinator.CoordinatorPlaylistPlace
import dev.jdtech.jellyfin.lists.CoordinatorLists
import dev.jdtech.jellyfin.lists.CoordinatorPlaylists
import dev.jdtech.jellyfin.net.OfflineModeException
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** A playlist with its videos in the playlist's own order, as far as they're known. */
data class TaPlaylistContent(
    val playlist: TaPlaylist,
    val videos: List<TaVideo>,
    /** From the copy on the phone, as TubeArchivist couldn't be reached or the app is offline. */
    val saved: Boolean = false,
    /** Whether TubeArchivist has answered for every video, or won't for the rest. */
    val complete: Boolean = false,
)

/** A playlist to play: its videos by ID and title, in the order it's listed in on this phone. */
data class TaPlayablePlaylist(val playlist: TaPlaylist, val entries: List<TaPlaylistEntry>)

/**
 * TubeArchivist's playlists, for every part of the app that shows, plays or changes one. The media
 * coordinator is asked first ([CoordinatorPlaylists]), and TubeArchivist itself without one.
 * Reading falls back on the copy the phone keeps; changing one needs either server, and is told to
 * the pages that show it ([MediaChanges.playlists]).
 */
class TaPlaylistRepository(
    context: Context,
    private val taApi: TaApi,
    private val cache: TaPlaylistCache,
    private val offlineStore: TaOfflineStore,
    private val phone: TaPhoneLibrary,
    private val sessions: TaPlaylistSessions,
    private val lists: CoordinatorLists,
    private val coordinator: CoordinatorPlaylists,
    private val appPreferences: AppPreferences,
) {
    private val orders = context.getSharedPreferences(ORDERS, Context.MODE_PRIVATE)

    // One change to a playlist at a time, in the order they were asked for: moving a video takes
    // several requests, which another change in between would send to the wrong place
    private val changing = ConcurrentHashMap<String, Mutex>()

    private suspend fun <T> inTurn(playlistId: String, change: suspend () -> T): T =
        changing.getOrPut(playlistId) { Mutex() }.withLock { change() }

    private val offline: Boolean
        get() = appPreferences.getValue(appPreferences.offlineMode)

    // Reading

    /** The playlist itself, or the copy kept of it. Throws when there's neither. */
    suspend fun playlist(playlistId: String): TaPlaylist =
        try {
            taApi.getPlaylist(playlistId).also { cache.updatePlaylist(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cache.loadPlaylist(playlistId)?.playlist ?: throw e
        }

    /**
     * The playlist and its videos: first with what the phone knows of each, then filled in as
     * TubeArchivist sends them, or whole from the coordinator. With [keptFirst] the phone's copy
     * comes before anything is asked, for a page with nothing to show yet. In offline mode, what of
     * it is on the phone. Throws when neither server can be reached and the playlist was never seen
     * before.
     */
    fun content(playlistId: String, keptFirst: Boolean = false): Flow<TaPlaylistContent> = flow {
        if (offline) {
            emit(phone.playlist(playlistId) ?: throw OfflineModeException())
            return@flow
        }
        val kept = cache.loadPlaylist(playlistId)
        if (keptFirst && kept != null) {
            emit(kept.content().copy(saved = false, complete = false))
        }
        coordinator.playlist(playlistId)?.let { (playlist, videos) ->
            val known = kept?.videos.orEmpty().associateByTo(HashMap()) { it.youtubeId }
            // One without a thumbnail came with only its title, which the phone may know more of
            videos.filter { it.thumbUrl != null }.associateByTo(known) { it.youtubeId }
            val ordered = playlist.ordered(known).ifEmpty { videos }
            cache.savePlaylist(playlist, ordered)
            emit(TaPlaylistContent(playlist, ordered, complete = true))
            return@flow
        }
        val playlist =
            try {
                taApi.getPlaylist(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(kept?.content() ?: throw e)
                return@flow
            }
        val known = kept?.videos.orEmpty().associateByTo(LinkedHashMap()) { it.youtubeId }
        // What TubeArchivist lists, for a playlist that doesn't say which are downloaded
        val listed = mutableListOf<TaVideo>()
        emit(TaPlaylistContent(playlist, playlist.ordered(known)))
        try {
            val first = taApi.getVideos(page = 1, playlist = playlistId)
            val pages = first.paginate?.lastPage ?: 1
            listed += first.data
            (2..pages).chunked(PAGES_AT_ONCE).forEach { numbers ->
                listed.associateByTo(known) { it.youtubeId }
                emit(TaPlaylistContent(playlist, playlist.ordered(known)))
                listed += coroutineScope {
                    numbers
                        .map { async { taApi.getVideos(page = it, playlist = playlistId) } }
                        .awaitAll()
                        .flatMap { it.data }
                }
            }
            listed.associateByTo(known) { it.youtubeId }
            cache.savePlaylist(playlist, playlist.ordered(known).ifEmpty { listed })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load every video of playlist $playlistId")
            cache.updatePlaylist(playlist)
        }
        val videos = playlist.ordered(known).ifEmpty { listed }
        emit(TaPlaylistContent(playlist, videos, complete = true))
    }
        .flowOn(Dispatchers.IO)

    /** The playlist to play, in the order picked for it. Throws as [playlist] does. */
    suspend fun playable(playlistId: String): TaPlayablePlaylist {
        val order = order(playlistId)
        if (order == TaPlaylistOrder.PLAYLIST && !offline) {
            val playlist = playlist(playlistId)
            return TaPlayablePlaylist(playlist, playlist.entries.filter { it.downloaded })
        }
        val content = content(playlistId).last()
        return TaPlayablePlaylist(
            content.playlist,
            order.apply(content.videos).map { TaPlaylistEntry(it.youtubeId, it.title, true) },
        )
    }

    private fun TaCachedPlaylist.content() =
        TaPlaylistContent(
            playlist = playlist,
            videos = orderedVideos { offlineStore.savedVideo(it) },
            saved = true,
            complete = true,
        )

    /** The playlist's downloaded videos in its order, those not in [known] with only a title. */
    private fun TaPlaylist.ordered(known: Map<String, TaVideo>): List<TaVideo> =
        TaCachedPlaylist(copy(entries = entries.filter { it.downloaded })).orderedVideos {
            known[it]
        }

    /** The order the playlist is listed and played in on this phone. */
    fun order(playlistId: String): TaPlaylistOrder =
        TaPlaylistOrder.fromName(orders.getString(playlistId, null))

    /** Every order that was picked, by its playlist's ID. */
    fun orders(): Map<String, TaPlaylistOrder> =
        orders.all.keys.associateWith(::order).filterValues { it != TaPlaylistOrder.PLAYLIST }

    private val _orderPicked =
        MutableSharedFlow<Unit>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    /** Another order was picked for a playlist. */
    val orderPicked: SharedFlow<Unit> = _orderPicked.asSharedFlow()

    fun setOrder(playlistId: String, order: TaPlaylistOrder) {
        val edit = orders.edit()
        if (order == TaPlaylistOrder.PLAYLIST) edit.remove(playlistId)
        else edit.putString(playlistId, order.name)
        edit.apply()
        _orderPicked.tryEmit(Unit)
    }

    /**
     * Keeps every playlist as it is now, and what's in those with a video on the phone, so offline
     * mode has them whether or not they were opened. False when they couldn't be read.
     */
    suspend fun keepForOffline(): Boolean {
        if (offline || !taApi.isConfigured) return true
        return try {
            val playlists = every()
            cache.savePlaylists(playlists)
            val onPhone =
                offlineStore.savedVideoIds().mapNotNull(offlineStore::savedVideo).flatMapTo(
                    HashSet()
                ) {
                    it.playlist
                }
            // The coordinator's list leaves out what's in YouTube's, which is asked for when
            // it's not what's kept
            playlists
                .filter { it.entries.isEmpty() && it.id in onPhone }
                .filter { playlist ->
                    val kept = cache.loadPlaylist(playlist.id)?.playlist
                    kept?.lastRefresh != playlist.lastRefresh ||
                        kept?.entries?.size != playlist.videoCount
                }
                .forEach { content(it.id).last() }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not keep the playlists")
            false
        }
    }

    private suspend fun every(): List<TaPlaylist> = buildList {
        var number = 1
        do {
            val result = page(number++)
            addAll(result.data)
        } while (result.hasMore)
    }

    /** A page of every playlist, for a list that loads as it's scrolled: all at once if it can. */
    suspend fun page(page: Int): TaPage<TaPlaylist> =
        if (offline) phone.playlists()
        else
            (if (page == 1) coordinator.playlists() else null)?.let {
                // Every one is in it, so the list has its total
                TaPage(it, TaPaginate(currentPage = 1, lastPage = 1, totalHits = it.size))
            } ?: taApi.getPlaylists(page = page)

    /** TubeArchivist's own playlists, which videos can be put in, Watch Later first. */
    suspend fun own(): List<TaPlaylist> =
        (coordinator.playlists("custom") ?: ownFromTubeArchivist()).sortedByDescending {
            it.isWatchLater
        }

    private suspend fun ownFromTubeArchivist(): List<TaPlaylist> {
        val playlists = mutableListOf<TaPlaylist>()
        var page = 1
        do {
            val result = taApi.getPlaylists(page = page, type = "custom")
            playlists += result.data
            page++
        } while (result.hasMore && result.data.isNotEmpty())
        return playlists
    }

    // Watch Later

    /** Watch Later from TubeArchivist, or null when there's no such playlist. */
    suspend fun watchLater(): TaPlaylist? = taApi.findCustomPlaylist(TA_WATCH_LATER)

    /** Watch Later from the list the phone keeps, for when TubeArchivist can't be reached. */
    suspend fun savedWatchLater(): TaPlaylist? =
        cache.loadPlaylists().firstOrNull {
            it.type != "regular" && it.name.trim().equals(TA_WATCH_LATER, ignoreCase = true)
        }

    /** Watch Later, made when there's none yet: one may have been made since it was looked for. */
    suspend fun watchLaterOrNew(): TaPlaylist =
        watchLater() ?: create(TA_WATCH_LATER).also { lists.watchLaterMade() }

    /** Puts videos in Watch Later. */
    suspend fun saveForLater(videoIds: List<String>): TaPlaylist? {
        val id = lists.watchLater()?.playlistId ?: watchLaterOrNew().id
        return add(id, videoIds)
    }

    // Changing

    /** Makes a playlist of TubeArchivist's own with [videoIds] in it. */
    suspend fun create(name: String, videoIds: List<String> = emptyList()): TaPlaylist {
        val made =
            if (coordinator.canChange()) {
                coordinator.change(playlistId = null) { makePlaylist(name, videoIds) }
                    ?: throw missing()
            } else {
                taApi.createCustomPlaylistWith(name, videoIds)
            }
        MediaChanges.playlistChanged(made.id)
        return made
    }

    /** Adds videos at the end of one of TubeArchivist's own playlists. */
    suspend fun add(playlistId: String, videoIds: List<String>): TaPlaylist? =
        if (videoIds.isEmpty()) null
        else
            change(playlistId, { addToPlaylist(playlistId, videoIds) }) {
                videoIds.fold(null as TaPlaylist?) { _, id ->
                    taApi.addToCustomPlaylist(playlistId, id)
                }
            }

    /** Takes videos out of one of TubeArchivist's own playlists. */
    suspend fun remove(playlistId: String, videoIds: List<String>): TaPlaylist? =
        if (videoIds.isEmpty()) null
        else
            change(playlistId, { removeFromPlaylist(playlistId, videoIds) }) {
                videoIds.fold(null as TaPlaylist?) { _, id ->
                    taApi.removeFromCustomPlaylist(playlistId, id)
                }
            }

    /** Moves a video to right after [after] in a playlist, or to the top for null. */
    suspend fun move(playlistId: String, videoId: String, after: String?): TaPlaylist? =
        change(playlistId, { moveInPlaylist(playlistId, videoId, after) }) {
            taApi.moveInCustomPlaylist(playlistId, videoId, after)
        }

    /** Puts a video that was taken out back in, right after [after]. */
    suspend fun putBack(playlistId: String, videoId: String, after: String?): TaPlaylist? =
        change(
            playlistId,
            { addToPlaylist(playlistId, listOf(videoId), CoordinatorPlaylistPlace.After(after)) },
        ) {
            taApi.addToCustomPlaylist(playlistId, videoId)
            taApi.moveInCustomPlaylist(playlistId, videoId, after)
        }

    /**
     * Gives one of TubeArchivist's own playlists another name. It has another ID afterwards, which
     * its order and where it was left are moved to.
     */
    suspend fun rename(playlistId: String, name: String): TaPlaylist =
        inTurn(playlistId) {
            val renamed =
                if (coordinator.canChange()) {
                    coordinator.change(playlistId) { renamePlaylist(playlistId, name) }
                        ?: throw missing()
                } else {
                    taApi.renameCustomPlaylist(playlistId, name)
                }
            moved(playlistId, renamed.id, renamed.name)
            renamed
        }

    /** Deletes a playlist from TubeArchivist. Its videos stay. */
    suspend fun delete(playlistId: String) {
        inTurn(playlistId) {
            if (coordinator.canChange()) {
                coordinator.change(playlistId) { deletePlaylist(playlistId) }
            } else {
                taApi.deletePlaylist(playlistId)
            }
            forget(playlistId, newId = null)
        }
    }

    /** Tells other devices of a change the app made to a playlist in TubeArchivist itself. */
    suspend fun tellOthers(playlistId: String) = coordinator.tellChanged(playlistId)

    /**
     * Follows a change the coordinator told of, made on another device or on this one: what the
     * phone keeps by a playlist's ID goes along with a new name, and goes with a playlist that's
     * deleted. Safe to be told twice.
     */
    suspend fun follow(event: CoordinatorPlaylistEvent) {
        val playlistId = event.playlistId ?: return
        val newId = event.newId
        when (event.what) {
            CoordinatorPlaylistEvent.RENAMED ->
                if (newId != null) moved(playlistId, newId, name = null)
            CoordinatorPlaylistEvent.DELETED -> if (event.complete) forget(playlistId, newId = null)
            // The pages here know of this phone's own already
            else -> if (!coordinator.isFromHere(event)) MediaChanges.playlistChanged(playlistId)
        }
    }

    /** Takes what's kept for a playlist along to the ID it has under its new [name], if known. */
    private suspend fun moved(playlistId: String, newId: String, name: String?) {
        // The coordinator moves the place in it as well, so another device's is only waited for
        val session = sessions.get(playlistId)
        if (session != null && name != null) sessions.update(newId, name, session.videoId)
        order(playlistId).takeIf { it != TaPlaylistOrder.PLAYLIST }?.let { setOrder(newId, it) }
        forget(playlistId, newId)
        MediaChanges.playlistChanged(newId)
    }

    private suspend fun forget(playlistId: String, newId: String?) {
        sessions.remove(playlistId)
        setOrder(playlistId, TaPlaylistOrder.PLAYLIST)
        cache.deletePlaylist(playlistId)
        MediaChanges.playlistChanged(playlistId)
        MediaChanges.playlistGone(playlistId, newId)
    }

    private fun missing() = IOException("The coordinator didn't give the playlist back")

    /** Makes a change [throughCoordinator] when there's one that can, or else [directly]. */
    private suspend fun change(
        playlistId: String,
        throughCoordinator: suspend CoordinatorApi.() -> CoordinatorPlaylistChanged,
        directly: suspend () -> TaPlaylist?,
    ): TaPlaylist? =
        inTurn(playlistId) {
            try {
                val changed =
                    if (coordinator.canChange()) coordinator.change(playlistId, throughCoordinator)
                    else directly()
                changed?.also { cache.updatePlaylist(it) }
            } finally {
                // Also when only some of it went through
                MediaChanges.playlistChanged(playlistId)
            }
        }

    private companion object {
        const val ORDERS = "tubearchivist_playlist_orders"
        const val PAGES_AT_ONCE = 4
    }
}

/** Whether this is the playlist Home's Watch Later button opens. */
val TaPlaylist.isWatchLater: Boolean
    get() = isCustom && name.trim().equals(TA_WATCH_LATER, ignoreCase = true)

/** A TubeArchivist video to wait in the play queue. */
fun TaVideo.toQueueEntry() =
    PlayQueueEntry(
        videoId = youtubeId,
        title = title,
        subtitle = channel?.name,
        thumbUrl = thumbUrl,
        duration = player?.duration?.takeIf { it > 0 },
    )
