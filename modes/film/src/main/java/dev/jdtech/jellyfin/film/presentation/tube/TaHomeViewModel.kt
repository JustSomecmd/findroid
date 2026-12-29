package dev.jdtech.jellyfin.film.presentation.tube

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorFeature
import dev.jdtech.jellyfin.coordinator.CoordinatorSessionVideo
import dev.jdtech.jellyfin.coordinator.CoordinatorWatchLater
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.film.presentation.HomeLoad
import dev.jdtech.jellyfin.film.presentation.HomeTrouble
import dev.jdtech.jellyfin.film.presentation.HomeTroubles
import dev.jdtech.jellyfin.film.presentation.OnPhone
import dev.jdtech.jellyfin.film.presentation.homeTrouble
import dev.jdtech.jellyfin.lists.CoordinatorLists
import dev.jdtech.jellyfin.net.Connection
import dev.jdtech.jellyfin.playqueue.PlayQueueStore
import dev.jdtech.jellyfin.progress.CoordinatorProgressSync
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaEpisodeFinder
import dev.jdtech.jellyfin.tubearchivist.TaJellyfinLookup
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaOfflineStore
import dev.jdtech.jellyfin.tubearchivist.TaPage
import dev.jdtech.jellyfin.tubearchivist.TaPhoneLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistRepository
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSession
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSessions
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class TaHomeViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val library: TaLibrary,
    private val phone: TaPhoneLibrary,
    private val taOfflineStore: TaOfflineStore,
    private val taJellyfinLookup: TaJellyfinLookup,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
    private val playlistSessions: TaPlaylistSessions,
    private val taPlaylists: TaPlaylistRepository,
    private val taEpisodes: TaEpisodeFinder,
    private val progressSync: CoordinatorProgressSync,
    private val lists: CoordinatorLists,
    private val coordinatorApi: CoordinatorApi,
    private val connection: Connection,
    private val troubles: HomeTroubles,
    playQueueStore: PlayQueueStore,
) : ViewModel() {
    /** What waits to be played, for a way to its page while there's something in it. */
    val playQueue = playQueueStore.queue

    private val _servers = MutableStateFlow(TaServersInfo(offline = library.offline))
    /** The Jellyfin and TubeArchivist servers the app is connected to. */
    val servers = _servers.asStateFlow()

    private val _continueWatching = MutableStateFlow<List<TaContinueItem>>(emptyList())
    /** Videos part way through, and playlists being watched through, most recent first. */
    val continueWatching = _continueWatching.asStateFlow()

    private val _canRemove = MutableStateFlow(false)
    /** Whether something can be taken off Continue watching, which only the coordinator does. */
    val canRemove = _canRemove.asStateFlow()

    /** Something was taken off Continue watching, which can be undone. */
    private val _removed = Channel<TaContinueRemoved>(Channel.BUFFERED)
    val removed = _removed.receiveAsFlow()

    /** Asks the page to start the player, to carry on with a playlist. */
    private val _play = Channel<TaPlayRequest>(Channel.BUFFERED)
    val play = _play.receiveAsFlow()

    private val _messages = Channel<TaMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _latest = MutableStateFlow(TaListState<TaVideo>())
    val latest = _latest.asStateFlow()

    /** What keeps the page from loading, or from anything new; null while nothing does. */
    val trouble: StateFlow<HomeTrouble?> =
        if (library.offline) MutableStateFlow(null)
        else
            homeTrouble(
                    load =
                        _latest.map {
                            when {
                                it.page > 0 -> HomeLoad.IN
                                it.error == null -> HomeLoad.ASKING
                                it.noAnswer -> HomeLoad.NO_ANSWER
                                else -> HomeLoad.FAILED
                            }
                        },
                    connected = connection.connected,
                    reaches = { connection.reaches(taApi.baseUrl) },
                    onPhone = { OnPhone(toPlay = phone.downloads().size) },
                )
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** For [onShown] again once the phone is back on a network, or on another one. */
    val network = connection.changes

    /** The phone is on no network, so there's nobody to ask and the page stays as it is. */
    private val cutOff: Boolean
        get() = !library.offline && !connection.isConnected

    /** Latest videos leaves out those already watched, as switched on Home and remembered. */
    val unwatchedOnly = appPreferences.stateOf(appPreferences.taHomeUnwatchedOnly, viewModelScope)

    private var latestJob: Job? = null
    // Which of the connection's changes Latest videos was last asked for after
    private var latestAskedAt = -1

    /** The playlist behind Home's Watch Later button, once looked up. */
    private val _watchLater = MutableStateFlow<TaWatchLater>(TaWatchLater.Unknown)

    private val _watchLaterUnwatched = MutableStateFlow<Int?>(null)
    /** How many of Watch Later's videos aren't watched yet, for the tally on its button. */
    val watchLaterUnwatched = _watchLaterUnwatched.asStateFlow()

    private val _watchLaterBusy = MutableStateFlow(false)
    /** True while Watch Later is being looked up or made after a tap. */
    val watchLaterBusy = _watchLaterBusy.asStateFlow()

    private val _offerWatchLater = MutableStateFlow(false)
    /** True when Watch Later was tapped but there's no such playlist, to offer to make it. */
    val offerWatchLater = _offerWatchLater.asStateFlow()

    /** Asks the page to open a playlist. */
    private val _openPlaylist = Channel<String>(Channel.BUFFERED)
    val openPlaylist = _openPlaylist.receiveAsFlow()

    private var lastLoad = 0L
    private var continueJob: Job? = null

    init {
        viewModelScope.launch { trouble.collect { troubles.tubeArchivist.value = it } }
        // Watched or downloaded elsewhere, such as in the player or on a video's page. Home stays
        // open under the other pages, so it isn't loaded again on coming back to it.
        library.followWatchedVideos(
            viewModelScope,
            shows = { id -> _latest.value.items.any { it.youtubeId == id } },
        ) { id, player ->
            _latest.update { it.withPlayer(id, player) }
        }
        // Watch Later's counts as the coordinator sees them change, from any device
        viewModelScope.launch { lists.watchLaterChanges.collect { showWatchLater(it) } }
        // Taken off Continue watching on another device, or put back
        viewModelScope.launch {
            lists.continueChanges.collect { if (lastLoad > 0) loadContinueWatching() }
        }
        // Videos put in or taken out of Watch Later
        viewModelScope.launch {
            MediaChanges.playlists.collectLatest { playlistId ->
                val found = _watchLater.value as? TaWatchLater.Found
                // Another may be Watch Later, just made from a video's menu, or it was deleted
                if (found?.playlistId == playlistId) countWatchLater()
                else if (found == null) loadWatchLater()
            }
        }
        viewModelScope.launch {
            MediaChanges.changes.collectLatest { change ->
                delay(CHANGE_SETTLE_MS)
                if (lastLoad > 0) loadContinueWatching()
                // Watched, which may have been in Watch Later
                if (change is MediaChanges.Watched) countWatchLater()
                // Deleted from the phone, which is all there is offline
                if (change is MediaChanges.Downloads && library.offline) {
                    _latest.reloadInPlace(key = { it.youtubeId }, fetch = ::latestPage)
                }
            }
        }
    }

    /**
     * Where Home's list is scrolled to. Kept here rather than on the page, so coming back from a
     * video's page finds it where it was left, even when the page was taken down meanwhile.
     */
    val gridState = LazyGridState()

    /** Loads the page the first time, and refreshes it when coming back after a while. */
    fun onShown() {
        loadServers()
        if (cutOff) return
        // Anything that couldn't be sent before. Continue watching may be asked for before the
        // servers have it, so it's asked for again after
        viewModelScope.launch {
            val waited = taOfflineStore.waits
            taOfflineStore.sync()
            if (waited && !taOfflineStore.waits) loadContinueWatching()
        }
        val now = System.currentTimeMillis()
        if (_latest.value.page == 0) {
            lastLoad = now
            // One asked for over a network that's gone since would only give up after a while
            if (latestAskedAt == connection.changes.value) loadMore() else startLatestOver()
            loadContinueWatching()
            loadWatchLater()
        } else if (now - lastLoad > STALE_AFTER_MS) {
            freshen()
        } else {
            // Progress may have changed while watching, and videos may have been saved for later
            loadContinueWatching()
            loadWatchLater()
        }
    }

    /**
     * Brings Latest videos up to date without starting it again: videos downloaded since go on top,
     * those of the first page take their new marks and progress, and the rest stay, so the list
     * stays where it was scrolled to. A pull to refresh starts it again instead.
     */
    private fun freshen() {
        lastLoad = System.currentTimeMillis()
        loadContinueWatching()
        loadWatchLater()
        if (latestJob?.isActive == true) return
        val unwatchedOnly = appPreferences.getValue(appPreferences.taHomeUnwatchedOnly)
        latestJob = viewModelScope.launch {
            try {
                val first = latestPage(1)
                _latest.update { state ->
                    val fresh = first.data.associateBy { it.youtubeId }
                    val known = state.items.map { it.youtubeId }.toSet()
                    val added = first.data.filter { it.youtubeId !in known }
                    val kept =
                        state.items
                            .map { fresh[it.youtubeId] ?: it }
                            // Watched elsewhere meanwhile, while only unwatched ones are shown
                            .filterNot { unwatchedOnly && it.player?.watched == true }
                    state.copy(
                        items = (added + kept).distinctBy { it.youtubeId },
                        total = first.paginate?.totalHits ?: state.total,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.d(e, "Could not bring Latest videos up to date")
            }
        }
    }

    fun refresh() {
        if (cutOff) return
        lastLoad = System.currentTimeMillis()
        startLatestOver()
        loadContinueWatching()
        loadWatchLater()
    }

    /** Latest videos from its first page, once what was still being asked for has stopped. */
    private fun startLatestOver() {
        val before = latestJob
        latestAskedAt = connection.changes.value
        latestJob = viewModelScope.launch {
            before?.cancelAndJoin()
            _latest.value = TaListState()
            _latest.loadNextPage(key = { it.youtubeId }, fetch = ::latestPage)
        }
    }

    fun loadMore() {
        if (_latest.value.loading) return
        latestJob = viewModelScope.launch {
            _latest.loadNextPage(key = { it.youtubeId }, fetch = ::latestPage)
        }
    }

    private suspend fun latestPage(page: Int): TaPage<TaVideo> =
        library.videos(
            page = page,
            watch =
                if (appPreferences.getValue(appPreferences.taHomeUnwatchedOnly)) "unwatched"
                else null,
            sort = "downloaded",
            order = "desc",
        )

    /** Shows only the videos not watched yet in Latest videos, or all of them again. */
    fun setUnwatchedOnly(on: Boolean) {
        if (on == appPreferences.getValue(appPreferences.taHomeUnwatchedOnly)) return
        appPreferences.setValue(appPreferences.taHomeUnwatchedOnly, on)
        startLatestOver()
    }

    /**
     * Looks up Watch Later ahead of time, so the button opens it straight away, and counts what's
     * left to watch in it.
     */
    private fun loadWatchLater() {
        viewModelScope.launch {
            if (library.offline) {
                _watchLater.value = savedWatchLater() ?: TaWatchLater.Unknown
                countWatchLater()
                return@launch
            }
            // The coordinator keeps it and its counts (phase 4)
            lists.watchLater()?.let {
                showWatchLater(it)
                return@launch
            }
            _watchLater.value =
                try {
                    lookUpWatchLater()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Couldn't look up Watch Later")
                    savedWatchLater() ?: TaWatchLater.Unknown
                }
            countWatchLater()
        }
    }

    /**
     * Counts Watch Later's videos that aren't watched yet: TubeArchivist's videos in the playlist
     * with `watch=unwatched`, those partly watched included. Videos in it that aren't downloaded
     * aren't counted, as TubeArchivist doesn't list them. Offline, those on the phone are. Kept as
     * it was when TubeArchivist can't be reached.
     */
    private suspend fun countWatchLater() {
        val found = _watchLater.value as? TaWatchLater.Found
        if (found == null) {
            if (_watchLater.value == TaWatchLater.Missing) _watchLaterUnwatched.value = null
            return
        }
        if (library.offline) {
            _watchLaterUnwatched.value =
                phone.playlist(found.playlistId)?.videos?.count { it.player?.watched != true }
            return
        }
        try {
            val page = taApi.getVideos(playlist = found.playlistId, watch = "unwatched")
            _watchLaterUnwatched.value = page.paginate?.totalHits ?: page.data.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Couldn't count Watch Later")
        }
    }

    /** Watch Later as the coordinator gives it, from asking or from its event. */
    private fun showWatchLater(watchLater: CoordinatorWatchLater) {
        val id = watchLater.playlistId
        _watchLater.value =
            if (id == null) TaWatchLater.Missing else TaWatchLater.Found(id, watchLater.total)
        _watchLaterUnwatched.value = if (id == null) null else watchLater.unwatched
    }

    private suspend fun lookUpWatchLater(): TaWatchLater =
        taPlaylists.watchLater()?.let { TaWatchLater.Found(it) } ?: TaWatchLater.Missing

    /**
     * Watch Later from the playlists saved on the phone, for when TubeArchivist can't be reached.
     */
    private suspend fun savedWatchLater(): TaWatchLater.Found? =
        taPlaylists.savedWatchLater()?.let { TaWatchLater.Found(it) }

    /**
     * Opens Watch Later. When it isn't known yet it's looked up first, and when there's no such
     * playlist the page is asked to offer to make it.
     */
    fun openWatchLater() {
        val known = _watchLater.value
        if (known is TaWatchLater.Found) {
            viewModelScope.launch { _openPlaylist.send(known.playlistId) }
            return
        }
        if (_watchLaterBusy.value) return
        _watchLaterBusy.value = true
        viewModelScope.launch {
            try {
                val state = lookUpWatchLater()
                _watchLater.value = state
                if (state is TaWatchLater.Found) {
                    _openPlaylist.send(state.playlistId)
                } else {
                    _offerWatchLater.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val saved = savedWatchLater()
                if (saved != null) {
                    _watchLater.value = saved
                    _openPlaylist.send(saved.playlistId)
                } else {
                    _messages.send(e.asMessage())
                }
            } finally {
                _watchLaterBusy.value = false
            }
        }
    }

    fun dismissWatchLaterOffer() {
        _offerWatchLater.value = false
    }

    /** Makes the Watch Later playlist and opens it. */
    fun createWatchLater() {
        _offerWatchLater.value = false
        if (_watchLaterBusy.value) return
        _watchLaterBusy.value = true
        viewModelScope.launch {
            try {
                val playlist = taPlaylists.watchLaterOrNew()
                _watchLater.value = TaWatchLater.Found(playlist)
                _openPlaylist.send(playlist.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asMessage())
            } finally {
                _watchLaterBusy.value = false
            }
        }
    }

    /** Names and addresses for the header, and whether TubeArchivist answers. */
    fun loadServers() {
        viewModelScope.launch {
            val serverId = appPreferences.getValue(appPreferences.currentServer)
            val server = serverId?.let { database.getServer(it) }
            _servers.update {
                it.copy(
                    jellyfinServerId = serverId,
                    jellyfinName = server?.name,
                    jellyfinAddress =
                        serverId?.let { id -> database.getServerCurrentAddress(id) }?.address,
                    jellyfinUser = serverId?.let { id -> database.getServerCurrentUser(id) }?.name,
                    taAddress = taApi.baseUrl,
                )
            }
            if (library.offline || cutOff) return@launch
            try {
                val version = taApi.ping(taApi.baseUrl.orEmpty(), taApi.token.orEmpty())
                _servers.update { it.copy(taVersion = version, taError = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _servers.update { it.copy(taError = e.errorText()) }
            }
        }
    }

    private fun loadContinueWatching() {
        // The newest wins, as each one can take a while
        continueJob?.cancel()
        continueJob = viewModelScope.launch {
            if (library.offline) {
                _continueWatching.value = continueOnPhone()
                return@launch
            }
            try {
                // Most recently watched first. The coordinator keeps that order across every
                // device once it writes progress (phase 3), so its list says which videos to show
                // and TubeArchivist only fills in each one. Without it, TubeArchivist's own list
                // (paged newest published first, so every page is read) is put in Jellyfin's last
                // played order, with anything Jellyfin doesn't know about after
                val coordinatorOrder = progressSync.continueOrder()
                _canRemove.value =
                    coordinatorOrder != null &&
                        coordinatorApi.has(CoordinatorFeature.CONTINUE_REMOVE)
                val videos: List<TaVideo>
                // When each video was last played, where that's known
                val playedAt: Map<String, Long>
                if (coordinatorOrder != null) {
                    playedAt = buildMap {
                        coordinatorOrder.forEach { video ->
                            video.playedAt?.let { put(video.videoId, it) }
                        }
                    }
                    // The coordinator gives TubeArchivist's video where it could ask for it; only
                    // the others are asked here
                    videos = coroutineScope {
                        coordinatorOrder
                            .take(MAX_CONTINUE_LOOKUPS)
                            .map { (id, _, given) ->
                                async {
                                    if (given != null) given.takeIf { it.player?.watched != true }
                                    else continueVideo(id)
                                }
                            }
                            .awaitAll()
                            .filterNotNull()
                    }
                } else {
                    videos = buildList {
                        var page = 1
                        while (page <= MAX_CONTINUE_PAGES) {
                            val found = taApi.getVideos(page = page, watch = "continue")
                            addAll(found.data)
                            if (!found.hasMore) break
                            page++
                        }
                    }
                    playedAt =
                        try {
                            taJellyfinLookup.recentlyPlayed()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "Could not get the play order from Jellyfin")
                            emptyMap()
                        }
                }

                // Playlists watched on the computer count too
                playlistSessions.sync()
                // A playlist takes the place of its video, by when it was last watched. Its video
                // says so only while that's part way through: one that was finished, or that's
                // next and wasn't started, isn't among those last played. The coordinator says
                // where each is in one request (v0.18); TubeArchivist is
                // asked only for those it leaves
                val given = coordinatorSessions()
                val playlists =
                    playlistSessions.sessions.value.take(MAX_PLAYLISTS).mapNotNull { session ->
                        val worked = given[session.playlistId]?.takeIf { it.resolved }
                        val item =
                            if (worked != null) givenPlaylist(session, worked)
                            else resolvePlaylist(session)
                        val watchedAt = maxOf(session.updatedAt, playedAt[session.videoId] ?: 0L)
                        item?.let { it to watchedAt }
                    }
                val inOrder =
                    byLastPlayed(
                        playlists,
                        videos.reversed().map { it to (playedAt[it.youtubeId] ?: 0L) },
                    )
                _continueWatching.value = inOrder
                // For when there's no connection
                phone.keepContinue(
                    order = inOrder.map { it.video.youtubeId },
                    playedAt = playedAt,
                    listed =
                        coordinatorOrder
                            ?.takeIf { it.size < CoordinatorProgressSync.CONTINUE_MAX }
                            ?.map { it.videoId },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not load continue watching")
                _continueWatching.value = continueOnPhone()
            }
        }
    }

    /**
     * [playlists] and [videos] in one list, each with when it was last played, the last one first.
     * A playlist takes the place of the video it's at, and of the one played last in it.
     */
    private fun byLastPlayed(
        playlists: List<Pair<TaContinueItem.Playlist, Long>>,
        videos: List<Pair<TaVideo, Long>>,
    ): List<TaContinueItem> {
        val inPlaylists = playlists.flatMap { (item, _) ->
            listOf(item.video.youtubeId, item.lastVideoId)
        }
        val single =
            videos
                .filter { (video, _) -> video.youtubeId !in inPlaylists }
                .map { (video, at) -> TaContinueItem.Video(video) to at }
        return (playlists + single).sortedByDescending { (_, at) -> at }.map { it.first }
    }

    /** What there is to go on with on the phone, for when there's no connection. */
    private suspend fun continueOnPhone(): List<TaContinueItem> {
        val videos = phone.continueWatching()
        val sessions = playlistSessions.sessions.value.take(MAX_PLAYLISTS)
        // By the same times as with a connection, so the order stays when offline mode is turned
        // on or off
        val playedAt = phone.lastPlayed(videos.map { it.youtubeId } + sessions.map { it.videoId })
        val playlists = sessions.mapNotNull { session ->
            playlistOnPhone(session)?.let {
                it to maxOf(session.updatedAt, playedAt[session.videoId] ?: 0L)
            }
        }
        return byLastPlayed(playlists, videos.map { it to (playedAt[it.youtubeId] ?: 0L) })
    }

    /**
     * One video from the coordinator's Continue watching, as TubeArchivist has it. Null when
     * TubeArchivist doesn't hold it (a JRWI video it never downloaded, say) or already has it
     * watched.
     */
    private suspend fun continueVideo(videoId: String): TaVideo? =
        try {
            taApi.getVideo(videoId).takeIf { it.player?.watched != true }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "Continue watching: TubeArchivist has no video $videoId")
            null
        }

    /**
     * A playlist being watched through, as far as it's on the phone: at the video played last in
     * it, or the next one there once that was watched. Null when that video isn't on the phone or
     * nothing follows it.
     */
    private suspend fun playlistOnPhone(session: TaPlaylistSession): TaContinueItem.Playlist? {
        val (playlist, videos) = phone.playlist(session.playlistId) ?: return null
        val last = videos.indexOfFirst { it.youtubeId == session.videoId }
        if (last < 0) return null
        val index = if (videos[last].player?.watched == true) last + 1 else last
        val video = videos.getOrNull(index) ?: return null
        return TaContinueItem.Playlist(
            playlistId = playlist.id,
            name = playlist.name.ifBlank { session.playlistName },
            channelName = playlist.channelName ?: video.channel?.name,
            video = video,
            number = index + 1,
            count = videos.size,
            lastVideoId = session.videoId,
        )
    }

    /** Each playlist's video to carry on with, from the coordinator, or none it can't give. */
    private suspend fun coordinatorSessions(): Map<String, CoordinatorSessionVideo> =
        try {
            if (
                coordinatorApi.isConfigured &&
                    coordinatorApi.has(CoordinatorFeature.PLAYLIST_SESSION_VIDEOS)
            ) {
                coordinatorApi.getPlaylistSessionVideos().associateBy { it.session.playlistId }
            } else {
                emptyMap()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The coordinator couldn't give the playlists' videos")
            emptyMap()
        }

    /**
     * A playlist's card from what the coordinator worked out, or null with it forgotten when the
     * playlist is gone or there's nothing left in it to watch.
     */
    private fun givenPlaylist(
        session: TaPlaylistSession,
        given: CoordinatorSessionVideo,
    ): TaContinueItem.Playlist? {
        val video = given.video?.takeIf { !given.gone && it.player?.watched != true }
        if (video == null) {
            playlistSessions.remove(session.playlistId)
            return null
        }
        return TaContinueItem.Playlist(
            playlistId = session.playlistId,
            name = given.playlist?.name?.takeIf { it.isNotBlank() } ?: session.playlistName,
            channelName = given.playlist?.channelName ?: video.channel?.name,
            video = video,
            number = given.number ?: 1,
            count = given.count ?: given.number ?: 1,
            lastVideoId = session.videoId,
        )
    }

    /**
     * The video a playlist is at, or the next one if that was watched. Forgets the playlist when
     * it's gone or was watched to the end.
     */
    private suspend fun resolvePlaylist(session: TaPlaylistSession): TaContinueItem.Playlist? =
        try {
            val playlist = taApi.getPlaylist(session.playlistId)
            val entries = playlist.entries.filter { it.downloaded }
            var index = entries.indexOfFirst { it.youtubeId == session.videoId }
            var video = entries.getOrNull(index)?.let { taApi.getVideo(it.youtubeId) }
            if (video?.player?.watched == true) {
                index++
                video = entries.getOrNull(index)?.let { taApi.getVideo(it.youtubeId) }
            }
            if (video == null) {
                playlistSessions.remove(session.playlistId)
                null
            } else {
                TaContinueItem.Playlist(
                    playlistId = playlist.id,
                    name = playlist.name.ifBlank { session.playlistName },
                    channelName = playlist.channelName ?: video.channel?.name,
                    video = video,
                    number = index + 1,
                    count = entries.size,
                    lastVideoId = session.videoId,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not load playlist ${session.playlistId}")
            null
        }

    /**
     * Takes [item] off Continue watching, on every device, until it's played again. Its place stays
     * as it is; a playlist is no longer being watched through.
     */
    fun removeFromContinue(item: TaContinueItem) {
        // What's being loaded still has it
        continueJob?.cancel()
        _continueWatching.update { list -> list.filter { it.key != item.key } }
        change {
            val videoId = item.video.youtubeId
            val changed = coordinatorApi.removeFromContinue(listOf(videoId)) > 0
            val playlistId = (item as? TaContinueItem.Playlist)?.playlistId
            val playlist = playlistId?.let(playlistSessions::leave)
            _removed.send(TaContinueRemoved(videoId.takeIf { changed }, playlist))
        }
    }

    /** Puts back what was just taken off Continue watching, in its old spot. */
    fun putBack(removed: TaContinueRemoved) = change {
        removed.videoId?.let { coordinatorApi.restoreToContinue(listOf(it)) }
        removed.playlist?.let(playlistSessions::restore)
    }

    private fun change(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asMessage())
            }
            loadContinueWatching()
        }
    }

    /** Starts the player at the playlist's video, with the rest of the playlist after it. */
    fun resumePlaylist(item: TaContinueItem.Playlist) =
        play(item.video, playlistId = item.playlistId)

    /** Plays [video] from where it was left, as Home's hero does, through its Jellyfin copy. */
    fun playVideo(video: TaVideo) = play(video, playlistId = null)

    private fun play(video: TaVideo, playlistId: String?) {
        viewModelScope.launch {
            try {
                val episodeId = taEpisodes.find(video)
                if (episodeId == null) {
                    _messages.send(TaNotice.NOT_IN_JELLYFIN)
                    return@launch
                }
                _play.send(
                    TaPlayRequest(
                        episodeId = episodeId,
                        positionSeconds = video.player?.position,
                        playlistId = playlistId,
                        videoId = video.youtubeId,
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asMessage())
            }
        }
    }

    companion object {
        private const val STALE_AFTER_MS = 60_000L
        // How long to wait for more changes before loading Continue watching again
        private const val CHANGE_SETTLE_MS = 300L
        private const val MAX_PLAYLISTS = 5
    }
}

data class TaServersInfo(
    val jellyfinServerId: String? = null,
    val jellyfinName: String? = null,
    val jellyfinAddress: String? = null,
    val jellyfinUser: String? = null,
    val taAddress: String? = null,
    val taVersion: String? = null,
    val taError: String? = null,
    /** Offline mode: neither is asked for anything. */
    val offline: Boolean = false,
)

/** Something on Home's Continue watching row. */
sealed interface TaContinueItem {
    val key: String

    /** The video to go on with. */
    val video: TaVideo

    data class Video(override val video: TaVideo) : TaContinueItem {
        override val key: String
            get() = "video:" + video.youtubeId
    }

    /**
     * A playlist being watched through, at [video], number [number] of its [count] videos.
     * [lastVideoId] is the video last played in it.
     */
    data class Playlist(
        val playlistId: String,
        val name: String,
        /** The playlist's channel, or the video's for a playlist of TubeArchivist's own. */
        val channelName: String?,
        override val video: TaVideo,
        val number: Int,
        val count: Int,
        val lastVideoId: String,
    ) : TaContinueItem {
        override val key: String
            get() = "playlist:$playlistId"
    }
}

/** What was taken off Continue watching: its video, if that was on it, and its playlist. */
class TaContinueRemoved(val videoId: String?, val playlist: TaPlaylistSession?)

/** The playlist behind Home's Watch Later button. */
sealed interface TaWatchLater {
    /** Not looked up yet, or TubeArchivist couldn't be reached. */
    data object Unknown : TaWatchLater

    /** TubeArchivist has no playlist of its own called Watch Later. */
    data object Missing : TaWatchLater

    data class Found(val playlistId: String, val count: Int) : TaWatchLater {
        constructor(playlist: TaPlaylist) : this(playlist.id, playlist.entries.size)
    }
}

/** Play a video's Jellyfin episode from [positionSeconds], with its playlist after it. */
data class TaPlayRequest(
    val episodeId: UUID,
    val positionSeconds: Double?,
    val playlistId: String?,
    /** The TubeArchivist video, so Settings' sound-only streaming can play it as audio. */
    val videoId: String? = null,
)

// The most pages of videos in progress read from TubeArchivist for Continue watching
private const val MAX_CONTINUE_PAGES = 10

// How many of the coordinator's Continue watching videos are looked up in TubeArchivist (together)
private const val MAX_CONTINUE_LOOKUPS = 20
