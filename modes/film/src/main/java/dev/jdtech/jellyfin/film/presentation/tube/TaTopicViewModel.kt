package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorPlacedChannel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicVideo
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaPage
import dev.jdtech.jellyfin.tubearchivist.TaPaginate
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaTopicOrder
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The topic a page is of, and its place among the others. */
data class TaTopicState(
    /** Null for one that's gone, or before it's read. */
    val topic: CoordinatorTopic? = null,
    /** Its place in the user's order, counted from 0; -1 for Unsorted, which is always first. */
    val index: Int = -1,
    val count: Int = 0,
) {
    val isUnsorted: Boolean
        get() = topic?.id == CoordinatorTopic.UNSORTED
}

/**
 * A topic's page, or Unsorted's: its videos page by page from the coordinator, read again as they
 * change, and what can be done with the topic.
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

    val state =
        combine(topicId, topics.all) { id, all ->
                val index = all?.topics.orEmpty().indexOfFirst { it.id == id }
                TaTopicState(
                    topic =
                        if (id == CoordinatorTopic.UNSORTED) all?.unsorted
                        else all?.topics?.getOrNull(index),
                    index = index,
                    count = all?.topics.orEmpty().size,
                )
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, TaTopicState())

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

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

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

    fun rename(name: String) {
        val topic = state.value.topic ?: return
        if (name.isBlank() || name.trim() == topic.name) return
        change { topics.rename(topic.id, name) }
    }

    /** Moves the topic to [index] in the user's order. */
    fun move(index: Int) {
        val topic = state.value.topic ?: return
        change { topics.move(topic.id, index) }
    }

    private val _channels = MutableStateFlow<List<CoordinatorPlacedChannel>?>(null)
    /** The channels in the topic whole; null while they're asked for. */
    val channels = _channels.asStateFlow()

    fun loadChannels() {
        val topic = state.value.topic ?: return
        _channels.value = null
        viewModelScope.launch {
            _channels.value =
                try {
                    topics.channelsIn(topic.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _messages.send(e.topicErrorText())
                    emptyList()
                }
        }
    }

    /** Takes a whole channel out of the topic, to where it was before. */
    fun takeOut(channel: CoordinatorPlacedChannel) {
        val topic = state.value.topic ?: return
        change {
            topics.place(null, channelIds = listOf(channel.channelId))
            _channels.update { all -> all?.filter { it.channelId != channel.channelId } }
            _messages.send(TaMessages.TAKEN_OUT_OF_TOPIC + topic.name.orEmpty())
        }
    }

    fun delete() {
        val topic = state.value.topic ?: return
        change { topics.delete(topic.id) }
    }

    private fun change(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.topicErrorText())
            }
        }
    }
}
