package dev.jdtech.jellyfin.film.presentation.jrwi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.presentation.tube.errorText
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiApiException
import dev.jdtech.jellyfin.jrwi.JrwiFeature
import dev.jdtech.jellyfin.jrwi.JrwiFoundComment
import dev.jdtech.jellyfin.jrwi.JrwiFoundEpisode
import dev.jdtech.jellyfin.jrwi.JrwiFoundLine
import dev.jdtech.jellyfin.jrwi.JrwiFoundTotal
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiLibrary
import dev.jdtech.jellyfin.jrwi.JrwiProgressSync
import dev.jdtech.jellyfin.jrwi.JrwiSearchOrder
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.jrwi.JrwiTagCount
import dev.jdtech.jellyfin.jrwi.JrwiTextSearch
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** What the search looks through. */
enum class JrwiSearchPlace {
    /** The posts' titles, text and tags. */
    POSTS,
    /** What's said in the episodes. */
    TRANSCRIPTS,
    COMMENTS,
}

data class JrwiSearchState(
    val query: String = "",
    val place: JrwiSearchPlace = JrwiSearchPlace.POSTS,
    /** Whether transcripts and comments can be searched too; see [JrwiTextSearch.isOffered]. */
    val hasText: Boolean = false,
    /** Only the posts the site's tags put in this show, or in every show when null. */
    val show: String? = null,
    /** Only the posts in this tab: episodes, aftershow, extras, art or posts. */
    val tab: String? = null,
    /** Only the posts with this tag, on archivers that list their tags. */
    val tag: String? = null,
    /** desc for newest first, asc for oldest first. */
    val order: String = "desc",
    /** What comes first of the transcripts and comments. */
    val textOrder: JrwiSearchOrder = JrwiSearchOrder.BEST,
    val shows: List<JrwiShow> = emptyList(),
    /** The site's tags, once the archiver has listed them; null until then. */
    val tags: List<JrwiTagCount>? = null,
    /** The archiver doesn't list its tags, so posts can't be kept to one. */
    val tagsUnsupported: Boolean = false,
    /** Every post found so far, newest first unless [order] says otherwise. */
    val results: List<JrwiItem> = emptyList(),
    /** The episodes with lines found so far. */
    val episodes: List<JrwiFoundEpisode> = emptyList(),
    /** The episodes of [episodes] that show every line found, by ID, rather than the best three. */
    val opened: Map<Long, List<JrwiFoundLine>> = emptyMap(),
    /** The comments found so far. */
    val comments: List<JrwiFoundComment> = emptyList(),
    /** Nothing has every word, and these have the most of them. */
    val near: Boolean = false,
    /** How many of each were found in all: posts, episodes with lines, and comments. */
    val totals: Map<JrwiSearchPlace, Int> = emptyMap(),
    /** A search was made with what's set now. */
    val searched: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
) {
    /** What's said and written can only be kept to a show. */
    val filtered: Boolean
        get() = show != null || place == JrwiSearchPlace.POSTS && (tab != null || tag != null)

    /** Something to search for: words, or for posts also a show, tab or tag. */
    val active: Boolean
        get() = query.isNotBlank() || place == JrwiSearchPlace.POSTS && filtered

    /** How many were found in all where it looks now. */
    val total: Int
        get() = totals[place] ?: 0

    /** How many of them are in. */
    val shown: Int
        get() =
            when (place) {
                JrwiSearchPlace.POSTS -> results.size
                JrwiSearchPlace.TRANSCRIPTS -> episodes.size
                JrwiSearchPlace.COMMENTS -> comments.size
            }
}

/**
 * Searches the archive's posts as the web app's feed does: by their title and text, kept to a show,
 * tab or tag, newest or oldest first. Every post is listed on its own, as in the feed. What's said
 * in the transcripts and written in the comments are searched apart, each in a list of its own, and
 * with words typed each list's count is asked for with the one that shows. In offline mode it
 * searches what's on the phone.
 */
@HiltViewModel
class JrwiSearchViewModel
@Inject
constructor(
    private val jrwiApi: JrwiApi,
    private val library: JrwiLibrary,
    private val jrwiProgress: JrwiProgressSync,
) : ViewModel() {
    private val _state = MutableStateFlow(JrwiSearchState())
    val state = _state.asStateFlow()

    private val text = library.textSearch()

    private var searchJob: Job? = null
    private var countJob: Job? = null
    private var page = 0
    // Posts whose progress is being asked for, or was
    private val progressAsked = mutableSetOf<Long>()

    init {
        viewModelScope.launch { loadFilters() }
        viewModelScope.launch {
            if (!text.isOffered()) return@launch
            _state.update { it.copy(hasText = true) }
            countOthers()
        }
        // Marks what's been played since the results came
        viewModelScope.launch {
            jrwiProgress.changes.collect { change ->
                _state.update { state ->
                    state.copy(
                        results = state.results.map { it.withEpisodeProgress(change) },
                        episodes =
                            state.episodes.map {
                                it.copy(item = it.item.withEpisodeProgress(change))
                            },
                    )
                }
            }
        }
    }

    /** The shows and tags to pick from. */
    private suspend fun loadFilters() {
        try {
            val shows = library.shows()
            _state.update { it.copy(shows = shows) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "The shows could not be loaded for the search")
        }
        // An archiver that lists its features and not tags has none to give
        if (!library.offline && jrwiApi.has(JrwiFeature.TAGS) == false) {
            _state.update { it.copy(tagsUnsupported = true) }
            return
        }
        try {
            val tags = library.tags().sortedBy { it.name.lowercase() }
            _state.update { it.copy(tags = tags, tagsUnsupported = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: JrwiApiException) {
            // Archivers without the tag list answer 404, and can't keep posts to a tag either
            if (e.code == NOT_FOUND) _state.update { it.copy(tagsUnsupported = true) }
        } catch (e: Exception) {
            Timber.d(e, "The tags could not be loaded for the search")
        }
    }

    /** Searches for what's typed, once typing stops for a moment. */
    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        search(wait = true)
    }

    /** Looks through [place] instead, for the same words. */
    fun setPlace(place: JrwiSearchPlace) {
        if (place == _state.value.place) return
        _state.update { it.copy(place = place) }
        search(again = false)
    }

    fun setTextOrder(order: JrwiSearchOrder) {
        _state.update { it.copy(textOrder = order) }
        search()
    }

    fun setShow(show: String?) {
        _state.update { it.copy(show = show) }
        search()
    }

    fun setTab(tab: String?) {
        _state.update { it.copy(tab = tab) }
        search()
    }

    fun setTag(tag: String?) {
        _state.update { it.copy(tag = tag) }
        search()
    }

    /** Newest first, or oldest first. */
    fun toggleOrder() {
        _state.update { it.copy(order = if (it.order == "asc") "desc" else "asc") }
        search()
    }

    fun clearFilters() {
        _state.update { it.copy(show = null, tab = null, tag = null) }
        search()
    }

    /** Searches right away, as when the keyboard's search key is pressed. */
    fun searchNow() = search()

    /** Not [again] when only the place changed: the counts are still those of these words. */
    private fun search(wait: Boolean = false, again: Boolean = true) {
        searchJob?.cancel()
        if (again) countJob?.cancel()
        progressAsked.clear()
        // A list of another place, or of other words, isn't this one's
        if (!_state.value.active || !again) _state.update { it.withoutResults() }
        if (again && _state.value.query.isBlank()) _state.update { it.copy(totals = emptyMap()) }
        if (!_state.value.active) return
        searchJob = viewModelScope.launch {
            if (wait) delay(TYPING_PAUSE_MS)
            page = 0
            loadPage(reset = true)
            if (again) countOthers()
        }
    }

    private fun JrwiSearchState.withoutResults() =
        copy(
            results = emptyList(),
            episodes = emptyList(),
            opened = emptyMap(),
            comments = emptyList(),
            near = false,
            searched = false,
            loading = false,
            error = null,
        )

    /**
     * Counts what the words typed give in the other places, for the row they're picked in. Looking
     * through transcripts or comments gives both their counts at once.
     */
    private fun countOthers() {
        val asked = _state.value
        if (!asked.hasText || asked.query.isBlank()) return
        countJob?.cancel()
        countJob = viewModelScope.launch {
            val counts =
                try {
                    if (asked.place == JrwiSearchPlace.POSTS) {
                        text
                            .lines(asked.query, asked.show, asked.textOrder, page = 1, pageSize = 1)
                            .total
                            .asTotals()
                    } else {
                        mapOf(JrwiSearchPlace.POSTS to posts(asked, page = 1, pageSize = 1).total)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.d(e, "The other places could not be counted")
                    return@launch
                }
            _state.update {
                if (it.query == asked.query) it.copy(totals = it.totals + counts) else it
            }
        }
    }

    private fun JrwiFoundTotal.asTotals() =
        mapOf(JrwiSearchPlace.TRANSCRIPTS to transcripts, JrwiSearchPlace.COMMENTS to comments)

    /** The next page of results, as the list is scrolled near its end. */
    fun loadMore() {
        val state = _state.value
        if (searchJob?.isActive == true || !state.searched || state.shown >= state.total) return
        searchJob = viewModelScope.launch { loadPage(reset = false) }
    }

    private suspend fun posts(state: JrwiSearchState, page: Int, pageSize: Int) =
        library.posts(
            page = page,
            pageSize = pageSize,
            order = state.order,
            query = state.query.trim().takeIf { it.isNotEmpty() },
            show = state.show,
            tab = state.tab,
            // Only archivers that list their tags keep posts to one
            tag = state.tag?.takeIf { state.tags != null },
        )

    private suspend fun loadPage(reset: Boolean) {
        val state = _state.value
        val next = page + 1
        _state.update { it.copy(loading = true, error = null) }
        try {
            val add: (JrwiSearchState) -> JrwiSearchState =
                when (state.place) {
                    JrwiSearchPlace.POSTS -> postsPage(state, next)
                    JrwiSearchPlace.TRANSCRIPTS -> episodesPage(state, next)
                    JrwiSearchPlace.COMMENTS -> commentsPage(state, next)
                }
            page = next
            _state.update { current ->
                add(if (reset) current.withoutResults() else current)
                    .copy(searched = true, loading = false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, searched = true, error = e.errorText()) }
        }
    }

    private suspend fun postsPage(
        state: JrwiSearchState,
        page: Int,
    ): (JrwiSearchState) -> JrwiSearchState {
        val found = posts(state, page, PAGE_SIZE)
        return { current ->
            current.copy(
                results = current.results.plusNew(found.items) { it.id },
                totals = current.totals + (JrwiSearchPlace.POSTS to found.total),
            )
        }
    }

    private suspend fun episodesPage(
        state: JrwiSearchState,
        page: Int,
    ): (JrwiSearchState) -> JrwiSearchState {
        val found = text.lines(state.query, state.show, state.textOrder, page, TEXT_PAGE_SIZE)
        return { current ->
            current.copy(
                episodes = current.episodes.plusNew(found.items) { it.item.id },
                near = found.near,
                totals = current.totals + found.total.asTotals(),
            )
        }
    }

    private suspend fun commentsPage(
        state: JrwiSearchState,
        page: Int,
    ): (JrwiSearchState) -> JrwiSearchState {
        val found = text.comments(state.query, state.show, state.textOrder, page, TEXT_PAGE_SIZE)
        return { current ->
            current.copy(
                comments = current.comments.plusNew(found.items) { it.comment.id },
                near = found.near,
                totals = current.totals + found.total.asTotals(),
            )
        }
    }

    /** With those of [more] that aren't among them yet, as one can move a page down meanwhile. */
    private fun <T> List<T>.plusNew(more: List<T>, key: (T) -> Any): List<T> {
        val known = map(key).toSet()
        return this + more.filter { key(it) !in known }
    }

    /** Shows every line found in the episode [itemId], or only the best three again. */
    fun toggleLines(itemId: Long) {
        val state = _state.value
        if (itemId in state.opened) {
            _state.update { it.copy(opened = it.opened - itemId) }
            return
        }
        viewModelScope.launch {
            val lines =
                try {
                    text.linesOf(itemId, state.query)?.hits ?: return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(error = e.errorText()) }
                    return@launch
                }
            _state.update {
                if (it.query == state.query) it.copy(opened = it.opened + (itemId to lines)) else it
            }
        }
    }

    /** A result's progress, for its watched mark, once it shows. Asked for once per search. */
    fun loadProgress(postId: Long) {
        val post = _state.value.results.firstOrNull { it.id == postId } ?: return
        if (post.progress != null || !progressAsked.add(postId)) return
        viewModelScope.launch {
            // Posts come with their progress since 0.9.7, so one without has none yet
            if (jrwiApi.has(JrwiFeature.POST_PROGRESS) == true) return@launch
            val progress = jrwiApi.postProgress(post) ?: return@launch
            _state.update { state ->
                state.copy(
                    results =
                        state.results.map {
                            if (it.id == postId) it.copy(progress = progress) else it
                        }
                )
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val TEXT_PAGE_SIZE = 20
        const val TYPING_PAUSE_MS = 400L
        const val NOT_FOUND = 404
    }
}
