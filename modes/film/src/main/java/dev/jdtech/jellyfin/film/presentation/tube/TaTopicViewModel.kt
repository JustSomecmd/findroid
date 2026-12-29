package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicVideo
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaPage
import dev.jdtech.jellyfin.tubearchivist.TaPaginate
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaTopicOrder
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * A topic's page, or Unsorted's: its videos page by page from the coordinator, read again as they
 * change. What can be done with the topic is with [TopicActionsViewModel].
 */
@HiltViewModel
class TaTopicViewModel
@Inject
constructor(
    private val topics: TaTopics,
    private val appPreferences: AppPreferences,
    seenVideos: TaSeenVideos,
) : ViewModel() {
    private val topicId = MutableStateFlow<String?>(null)

    /** Null for one that's gone, or before it's read. */
    val topic =
        combine(topicId, topics.all) { id, all ->
                if (id == CoordinatorTopic.UNSORTED) all?.unsorted
                else all?.topics?.firstOrNull { it.id == id }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _videos = MutableStateFlow(TaListState<CoordinatorTopicVideo>())
    val videos = _videos.asStateFlow()

    /** Whether each video was seen, by ID, for the dot on those that weren't. */
    val seen =
        seenVideos
            .seenOf(_videos.map { state -> state.items.map { it.video } })
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The order of every topic's page, as picked on one and remembered. */
    val order =
        appPreferences
            .observe(appPreferences.taTopicOrder)
            .map { pickedOrder() }
            .stateIn(viewModelScope, SharingStarted.Eagerly, pickedOrder())

    private val _gone = Channel<Unit>(Channel.CONFLATED)
    /** The topic was deleted, here or on another device. */
    val gone = _gone.receiveAsFlow()

    private var loading: Job? = null
    private var rereading: Job? = null

    init {
        viewModelScope.launch {
            topics.changes.collect { change ->
                val id = topicId.value ?: return@collect
                val all = topics.all.value ?: return@collect
                if (id != CoordinatorTopic.UNSORTED && all.topics.none { it.id == id }) {
                    _gone.send(Unit)
                } else if (change.touches(id)) {
                    reread()
                }
            }
        }
    }

    fun load(id: String) {
        if (topicId.value == id) return
        topicId.value = id
        loadMore()
    }

    fun loadMore() {
        if (loading?.isActive == true) return
        loading = viewModelScope.launch { loadNext() }
    }

    private suspend fun loadNext() {
        val id = topicId.value ?: return
        _videos.loadNextPage(key = { it.video.youtubeId }) { page(id, it) }
    }

    fun refresh() {
        viewModelScope.launch { topics.refresh() }
        startOver()
    }

    private fun startOver() {
        val before = loading
        rereading?.cancel()
        loading = viewModelScope.launch {
            // A page of the order before would end up among these
            before?.cancelAndJoin()
            _videos.value = TaListState()
            loadNext()
        }
    }

    /** Reads the videos again after a while away, as some may have been watched. */
    fun onResumed() {
        if (_videos.value.page > 0) reread()
    }

    // In place, so the list stays where it is
    private fun reread() {
        rereading?.cancel()
        rereading = viewModelScope.launch {
            val id = topicId.value ?: return@launch
            // What's on its way may be from before the change
            loading?.join()
            _videos.reloadInPlace(key = { it.video.youtubeId }) { page(id, it) }
        }
    }

    private suspend fun page(id: String, page: Int): TaPage<CoordinatorTopicVideo> {
        val answer = topics.videos(id, page, pickedOrder())
        // By the total, as a page leaves out what was deleted a moment ago
        val pages = (answer.total + answer.size - 1) / answer.size.coerceAtLeast(1)
        return TaPage(answer.videos, TaPaginate(page, pages, answer.total))
    }

    private fun pickedOrder(): TaTopicOrder {
        val name = appPreferences.getValue(appPreferences.taTopicOrder)
        return TaTopicOrder.entries.firstOrNull { it.name == name }
            ?: TaTopicOrder.NEWEST_DOWNLOADED
    }

    fun setOrder(order: TaTopicOrder) {
        if (order == pickedOrder()) return
        appPreferences.setValue(appPreferences.taTopicOrder, order.name)
        startOver()
    }
}
