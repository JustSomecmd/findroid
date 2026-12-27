package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaDownload
import dev.jdtech.jellyfin.tubearchivist.TaFound
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaPhoneLibrary
import dev.jdtech.jellyfin.tubearchivist.TaSearch
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.utils.Downloader
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

data class TaSearchState(
    val query: String = "",
    val results: TaFound? = null,
    /** What was typed when those were found. */
    val resultsFor: String = "",
    val loading: Boolean = false,
    val error: String? = null,
)

/** Searches TubeArchivist, or in offline mode what's on the phone of it. */
@HiltViewModel
class TaSearchViewModel
@Inject
constructor(
    library: TaLibrary,
    private val taSearch: TaSearch,
    private val phone: TaPhoneLibrary,
    private val downloader: Downloader,
) : ViewModel() {
    private val _state = MutableStateFlow(TaSearchState())
    val state = _state.asStateFlow()

    private val _videos = MutableStateFlow(TaListState<TaVideo>())

    /** The videos of the results, more as they're scrolled. */
    val videos = _videos.asStateFlow()

    // Read once, as searching goes on with each letter
    private val onPhone = MutableStateFlow<List<TaDownload>>(emptyList())

    /** What's on the phone of the channels that were found, the newest first. */
    val downloads =
        combine(_state, onPhone) { state, onPhone ->
                val channels = state.results?.withDownloads.orEmpty()
                if (channels.isEmpty()) emptyList()
                else onPhone.filter { it.video.channel?.id in channels }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var searchJob: Job? = null
    private var moreJob: Job? = null

    init {
        // Watched in the player or on a video's page
        library.followWatchedVideos(
            viewModelScope,
            shows = { id -> _videos.value.items.any { it.youtubeId == id } },
        ) { id, player ->
            _videos.update { it.copy(items = it.items.withPlayer(id, player)) }
        }
        viewModelScope.launch {
            readDownloads()
            MediaChanges.changes.collectLatest {
                // Changes often come in a burst, such as a stop reported to both servers
                delay(CHANGE_SETTLE_MS)
                readDownloads()
            }
        }
    }

    private suspend fun readDownloads() {
        try {
            onPhone.value = phone.downloads()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not read the downloads for the search")
        }
    }

    /** Searches a moment after typing stops. */
    fun onQueryChange(query: String) {
        val same = query.trim() == _state.value.query.trim()
        _state.update { it.copy(query = query) }
        // A space more is the same search
        if (same) return
        searchJob?.cancel()
        moreJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(results = null, loading = false, error = null) }
            _videos.value = TaListState()
            return
        }
        searchJob = viewModelScope.launch {
            delay(if (taSearch.quick) QUICK_DELAY_MS else SEARCH_DELAY_MS)
            _state.update { it.copy(loading = true, error = null) }
            try {
                val asked = query.trim()
                val results = taSearch.search(asked)
                _videos.value =
                    TaListState(
                        items = results.videos.data.distinctBy { it.youtubeId },
                        page = 1,
                        hasMore = results.videos.hasMore,
                        total = results.videos.paginate?.totalHits,
                    )
                _state.update { it.copy(results = results, resultsFor = asked, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.errorText()) }
            }
        }
    }

    fun loadMore() {
        // Not of a search that's about to be another
        if (searchJob?.isActive == true || moreJob?.isActive == true) return
        if (_videos.value.page == 0) return
        val query = _state.value.resultsFor
        moreJob = viewModelScope.launch {
            _videos.loadNextPage(key = { it.youtubeId }) { taSearch.videos(query, it) }
        }
    }

    /** Takes a download off the phone. The list is read again as that's told. */
    fun delete(itemId: UUID) {
        viewModelScope.launch { downloader.deleteDownload(itemId) }
    }

    companion object {
        private const val SEARCH_DELAY_MS = 400L
        private const val QUICK_DELAY_MS = 150L
        private const val CHANGE_SETTLE_MS = 300L
    }
}
