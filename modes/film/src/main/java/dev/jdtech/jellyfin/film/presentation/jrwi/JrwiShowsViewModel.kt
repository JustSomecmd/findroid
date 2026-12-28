package dev.jdtech.jellyfin.film.presentation.jrwi

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.HomeLoad
import dev.jdtech.jellyfin.film.presentation.HomeTrouble
import dev.jdtech.jellyfin.film.presentation.HomeTroubles
import dev.jdtech.jellyfin.film.presentation.OnPhone
import dev.jdtech.jellyfin.film.presentation.homeTrouble
import dev.jdtech.jellyfin.film.presentation.noAnswer
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.jrwi.JrwiContinue
import dev.jdtech.jellyfin.jrwi.JrwiDownloads
import dev.jdtech.jellyfin.jrwi.JrwiFeature
import dev.jdtech.jellyfin.jrwi.JrwiFeedEntry
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiPdfSource
import dev.jdtech.jellyfin.jrwi.JrwiPhoneLibrary
import dev.jdtech.jellyfin.jrwi.JrwiPostFile
import dev.jdtech.jellyfin.jrwi.JrwiProgressChange
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.jrwi.JrwiUpNext
import dev.jdtech.jellyfin.net.Connection
import dev.jdtech.jellyfin.repository.MediaChanges
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class JrwiShowsState(
    val shows: List<JrwiShow> = emptyList(),
    val latest: List<JrwiItem> = emptyList(),
    /**
     * For shows without a picture from archivers older than 0.6.0, the picture of their newest
     * item, by show ID.
     */
    val showPictures: Map<String, String> = emptyMap(),
    /** Episodes started and not finished, the one played most recently first. */
    val continueWatching: List<JrwiContinue> = emptyList(),
    /**
     * Per show, what follows the last episode finished, as the archiver works it out (v0.38): the
     * show watched most recently first. Empty offline and from archivers without it.
     */
    val upNext: List<JrwiUpNext> = emptyList(),
    /** The archive's feed, as the web app's Home: every post on its own, newest first. */
    val feed: List<JrwiFeedPost> = emptyList(),
    /** How many posts the feed has in all, to load more of as it's scrolled. */
    val feedTotal: Int = 0,
    val feedLoading: Boolean = false,
    /** The archiver's version, for its card behind Home's pill. */
    val version: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** The [error] is that the archiver couldn't be reached. */
    val noAnswer: Boolean = false,
    /** The shows came in since the page was opened. */
    val loaded: Boolean = false,
    /** Offline mode: only what's on the phone, and nothing asked of the archiver. */
    val offline: Boolean = false,
)

/**
 * A post in the feed, on its own as the web app's feed has it. Its text, pictures, files, tags and
 * first comments come once its card shows.
 */
data class JrwiFeedPost(
    val post: JrwiItem,
    val full: JrwiItem? = null,
    /** Its first comments, pinned ones first, as the site's feed shows them. */
    val comments: List<JrwiComment> = emptyList(),
    /** It has more comments than those. */
    val moreComments: Boolean = false,
)

// As many as the archiver's Continue watching gives
private const val OFFLINE_CONTINUE_COUNT = 12

// How many shows Up next lists
private const val UP_NEXT_COUNT = 20

/** The JRWI tab: the shows, like the channels on the Channels tab, and what's new. */
@HiltViewModel
class JrwiShowsViewModel
@Inject
constructor(
    private val jrwiApi: JrwiApi,
    private val phone: JrwiPhoneLibrary,
    private val jrwiProgress: JrwiProgressSync,
    private val jrwiDownloads: JrwiDownloads,
    private val connection: Connection,
    private val troubles: HomeTroubles,
) : ViewModel() {
    // Read once: switching it starts the app again
    private val offline = !jrwiApi.isOnline
    private val _state = MutableStateFlow(JrwiShowsState(offline = offline))
    val state = _state.asStateFlow()

    /** What keeps Home from loading, or from anything new; null while nothing does. */
    val trouble: StateFlow<HomeTrouble?> =
        if (offline) MutableStateFlow(null)
        else
            homeTrouble(
                    load =
                        _state.map {
                            when {
                                it.loaded || it.feed.isNotEmpty() -> HomeLoad.IN
                                it.error == null -> HomeLoad.ASKING
                                it.noAnswer -> HomeLoad.NO_ANSWER
                                else -> HomeLoad.FAILED
                            }
                        },
                    connected = connection.connected,
                    reaches = { connection.reaches(jrwiApi.baseUrl) },
                    onPhone = ::onPhone,
                )
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private suspend fun onPhone(): OnPhone {
        val (toPlay, toRead) =
            phone.posts().items.partition { it.video != null || it.audio != null }
        return OnPhone(toPlay.size, toRead.size)
    }

    /** For [load] again once the phone is back on a network, or on another one. */
    val network = connection.changes

    private var job: Job? = null
    // Which of the connection's changes the page was last asked for after
    private var askedAt = -1
    private var continueJob: Job? = null
    private var upNextJob: Job? = null

    /**
     * Where JRWI Home's list and the Shows page are scrolled to, kept here so coming back from a
     * post's or a show's page finds them where they were left.
     */
    val homeListState = LazyListState()
    val showsGridState = LazyGridState()
    private var feedJob: Job? = null
    private var feedPage = 0
    // The feed's posts whose text and comments are being loaded
    private val detailsLoading = mutableSetOf<Long>()

    init {
        viewModelScope.launch { trouble.collect { troubles.jrwi.value = it } }
        // Marks what's been played since the rows were loaded
        viewModelScope.launch {
            jrwiProgress.changes.collect { change ->
                _state.update {
                    it.copy(
                        latest = it.latest.withProgress(change),
                        continueWatching = continueWith(it.continueWatching, change),
                        feed =
                            it.feed.map { entry ->
                                entry.copy(post = entry.post.withEpisodeProgress(change))
                            },
                    )
                }
            }
        }
        // Up next again once an episode is finished, here or in a player
        viewModelScope.launch {
            jrwiProgress.changes
                .filter { it.progress.finished }
                .collect { if (!offline) loadUpNext() }
        }
        if (offline) {
            // Deleted from the phone, which is all there is
            viewModelScope.launch {
                MediaChanges.changes.filterIsInstance<MediaChanges.Downloads>().collect { load() }
            }
        } else {
            // Progress made without a connection, now that the archiver may be back
            viewModelScope.launch { jrwiProgress.sendPending() }
        }
    }

    /**
     * Loads the shows, unless they're in already. [force] loads them again anyway. Continue
     * watching is loaded again each time, as playing elsewhere changes it.
     */
    fun load(force: Boolean = false) {
        if (offline) {
            loadFromPhone()
            return
        }
        // The phone is on no network, so there's nobody to ask and the page stays as it is
        if (!connection.isConnected) return
        // What was asked for over a network that's gone since would only give up after a while
        val again = askedAt != connection.changes.value
        askedAt = connection.changes.value
        if (again) {
            continueJob?.cancel()
            upNextJob?.cancel()
        }
        loadContinue()
        loadUpNext()
        loadFeed(force || again && _state.value.feed.isEmpty())
        if (!force && _state.value.shows.isNotEmpty()) return
        if (!force && !again && job?.isActive == true) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val shows = jrwiApi.getShows()
                // Downloads lists its shows in the same order, with or without a connection
                withContext(Dispatchers.IO) { jrwiDownloads.keepShowOrder(shows.map { it.id }) }
                val version =
                    try {
                        jrwiApi.getPing().version
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                val latest =
                    try {
                        jrwiApi.getLatest(limit = LATEST_COUNT)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                _state.update {
                    it.copy(
                        shows = shows,
                        latest = latest,
                        version = version,
                        loading = false,
                        error = null,
                        loaded = true,
                    )
                }
                loadShowPictures(shows, latest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, error = e.errorText(), noAnswer = e.noAnswer)
                }
            }
        }
    }

    private fun loadContinue() {
        if (continueJob?.isActive == true) return
        continueJob = viewModelScope.launch {
            try {
                val entries = jrwiProgress.continueWatching()
                _state.update { it.copy(continueWatching = entries) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The row is left as it was
                Timber.d(e, "Continue watching could not be loaded")
            }
        }
    }

    private fun loadUpNext() {
        if (upNextJob?.isActive == true) return
        upNextJob = viewModelScope.launch {
            try {
                // Only from archivers that list it (0.20.0 and later)
                if (jrwiApi.has(JrwiFeature.UP_NEXT) != true) return@launch
                val entries = jrwiApi.getUpNext(limit = UP_NEXT_COUNT)
                _state.update { it.copy(upNext = entries) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The row is left as it was
                Timber.d(e, "Up next could not be loaded")
            }
        }
    }

    /**
     * Takes [show] out of Up next until one of its episodes is played again; it goes from the row
     * at once, and comes back if the archiver can't be told.
     */
    fun hideUpNext(show: String) {
        val before = _state.value.upNext
        _state.update { state -> state.copy(upNext = state.upNext.filter { it.show != show }) }
        viewModelScope.launch {
            try {
                jrwiApi.hideUpNext(show)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Could not take $show out of Up next")
                _state.update { it.copy(upNext = before, error = e.errorText()) }
            }
        }
    }

    /** Offline: the shows, the feed and Continue watching, with what's on the phone. */
    private fun loadFromPhone() {
        job?.cancel()
        job = viewModelScope.launch {
            val feed = phone.feed().items
            val shows = phone.shows()
            val started = phone.continueWatching(OFFLINE_CONTINUE_COUNT)
            _state.update { state ->
                state.copy(
                    shows = shows,
                    latest = feed.map { it.post },
                    continueWatching = started,
                    feed = feed.map(::feedPost),
                    feedTotal = feed.size,
                )
            }
        }
    }

    /** A post that came whole, with its first comments, so its card asks for nothing more. */
    private fun feedPost(entry: JrwiFeedEntry) =
        JrwiFeedPost(
            post = entry.post,
            full = entry.post,
            comments = entry.topComments,
            moreComments = entry.moreComments,
        )

    /** The feed's first page, unless it's in already; [force] loads it again from the top. */
    private fun loadFeed(force: Boolean) {
        if (!force && (_state.value.feed.isNotEmpty() || feedJob?.isActive == true)) return
        feedJob?.cancel()
        feedPage = 0
        detailsLoading.clear()
        feedJob = viewModelScope.launch { loadFeedPage(reset = true) }
    }

    /** The feed's next page, as it's scrolled near its end. */
    fun loadMoreFeed() {
        val state = _state.value
        if (
            feedJob?.isActive == true || state.feed.isEmpty() || state.feed.size >= state.feedTotal
        ) {
            return
        }
        feedJob = viewModelScope.launch { loadFeedPage(reset = false) }
    }

    private suspend fun loadFeedPage(reset: Boolean) {
        val page = feedPage + 1
        _state.update { it.copy(feedLoading = true) }
        try {
            // Archivers with the feed (0.9.7) give each post whole with its first comments, so
            // its card needs nothing more; older ones give the list, and each card asks for the
            // rest as it shows
            val (entries, total) =
                if (jrwiApi.has(JrwiFeature.FEED) == true) {
                    val result = jrwiApi.getFeed(page = page, pageSize = FEED_PAGE_SIZE)
                    result.items.map(::feedPost) to result.total
                } else {
                    val result = jrwiApi.getPosts(page = page, pageSize = FEED_PAGE_SIZE)
                    result.items.map { JrwiFeedPost(it) } to result.total
                }
            feedPage = page
            _state.update { state ->
                val shown = if (reset) emptyList() else state.feed
                val ids = shown.map { it.post.id }.toSet()
                state.copy(
                    feed = shown + entries.filter { it.post.id !in ids },
                    feedTotal = total,
                    feedLoading = false,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The feed could not be loaded")
            _state.update { it.copy(feedLoading = false) }
        }
    }

    /**
     * A feed post's text, pictures, files and tags, its first comments, and for a video or audio
     * how far it was played, once its card shows. One that couldn't be loaded is tried again when
     * it shows again.
     */
    fun loadFeedDetails(postId: Long) {
        val entry = _state.value.feed.firstOrNull { it.post.id == postId } ?: return
        if (entry.full != null || !detailsLoading.add(postId)) return
        viewModelScope.launch {
            try {
                coroutineScope {
                    val full = async { jrwiApi.getPost(postId) }
                    val comments = async {
                        try {
                            jrwiApi.getPostComments(postId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    // Posts carry their progress since 0.9.7, so it's asked for only of older
                    // archivers
                    val progress =
                        if (jrwiApi.has(JrwiFeature.POST_PROGRESS) == true) null
                        else async { jrwiApi.postProgress(entry.post) }
                    val post = full.await()
                    val page = comments.await()
                    val played = progress?.await() ?: post.progress
                    _state.update { state ->
                        state.copy(
                            feed =
                                state.feed.map {
                                    if (it.post.id != postId) it
                                    else
                                        it.copy(
                                            post =
                                                if (played != null) {
                                                    it.post.copy(progress = played)
                                                } else {
                                                    it.post
                                                },
                                            full = post,
                                            comments =
                                                page?.items.orEmpty().topComments(FEED_COMMENTS),
                                            moreComments = (page?.total ?: 0) > FEED_COMMENTS,
                                        )
                                }
                        )
                    }
                }
            } catch (e: CancellationException) {
                detailsLoading.remove(postId)
                throw e
            } catch (e: Exception) {
                Timber.d(e, "Post $postId could not be loaded for the feed")
                detailsLoading.remove(postId)
            }
        }
    }

    /** A file's address with the token, for saving a picture through the download manager. */
    fun fileUrl(path: String?): String? = jrwiApi.fileUrlWithToken(path)

    /**
     * Where the picture viewer gets the pages of a feed post's PDF: from the copy kept with a
     * download, the archiver's pictures of them, or else a copy fetched now and drawn on the phone.
     */
    suspend fun pdfSource(file: JrwiPostFile): JrwiPdfSource {
        jrwiDownloads.keptFile(file.path)?.let {
            return JrwiPdfSource.Phone(it)
        }
        val preview =
            try {
                file.preview?.let { jrwiApi.getPreview(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.d(e, "No page pictures for ${file.name}")
                null
            }
        return jrwiPdfSource(preview)
            ?: JrwiPdfSource.Phone(jrwiCachedCopy(jrwiApi, jrwiDownloads, file))
    }

    /**
     * Continue watching after progress was saved from the app: the episode goes first with its new
     * progress, or leaves the row once it's finished. One not in the row yet comes with the next
     * load, when the tab is shown again.
     */
    private fun continueWith(
        entries: List<JrwiContinue>,
        change: JrwiProgressChange,
    ): List<JrwiContinue> {
        val index = entries.indexOfFirst { it.item.id == change.itemId }
        val progress = change.progress
        if (index < 0) return entries
        val rest = entries.filterIndexed { i, _ -> i != index }
        if (progress.finished) return rest
        return listOf(entries[index].copy(progress = progress)) + rest
    }

    /**
     * Shows without any picture, from archivers older than 0.6.0, get the picture of their newest
     * item, as on the web app of those: from the Latest row when it has one of theirs, or else
     * asked for. Newer archivers give every show a picture, the JRWI logo when it has none of its
     * own.
     */
    private suspend fun loadShowPictures(shows: List<JrwiShow>, latest: List<JrwiItem>) {
        val missing =
            shows
                .filter { it.image == null && it.poster == null && it.banner == null }
                .map { it.id }
        if (missing.isEmpty()) return
        val pictures = mutableMapOf<String, String>()
        // Newest first, so the first picture of a show is its newest
        latest.forEach { item ->
            val picture = item.thumbnail ?: return@forEach
            if (item.show in missing) pictures.putIfAbsent(item.show, picture)
        }
        val toAsk = missing.filter { it !in pictures }
        val found = coroutineScope { toAsk.map { async { it to newestPicture(it) } }.awaitAll() }
        found.forEach { (showId, picture) -> picture?.let { pictures[showId] = it } }
        _state.update { it.copy(showPictures = pictures.toMap()) }
    }

    /** The picture of a show's newest item that has one, or null. */
    private suspend fun newestPicture(showId: String): String? =
        try {
            val items = jrwiApi.search(show = showId, pageSize = PICTURE_SEARCH_SIZE).items
            items.firstNotNullOfOrNull { it.thumbnail }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private companion object {
        const val LATEST_COUNT = 20
        // As many as the web app's feed shows on a page
        const val FEED_PAGE_SIZE = 20
        // The site's feed shows each post's first two comments
        const val FEED_COMMENTS = 2

        // Text posts have no picture, so a few items in case the newest are those
        const val PICTURE_SEARCH_SIZE = 10
    }
}
