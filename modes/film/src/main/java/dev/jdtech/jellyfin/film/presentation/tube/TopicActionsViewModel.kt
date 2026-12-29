package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorPlacedChannel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What a topic's menu does, from the topic's page or where it's held among the others. */
@HiltViewModel
class TopicActionsViewModel @Inject constructor(private val topics: TaTopics) : ViewModel() {
    /** Every topic, for the place of the one a menu is of. */
    val all = topics.all

    private val _messages = Channel<TaMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _channels = MutableStateFlow<List<CoordinatorPlacedChannel>?>(null)
    /** The channels a topic has whole; null while they're asked for. */
    val channels = _channels.asStateFlow()

    fun rename(topic: CoordinatorTopic, name: String) {
        if (name.isBlank() || name.trim() == topic.name) return
        change { topics.rename(topic.id, name) }
    }

    /** Moves [topic] to [index] in the user's order. */
    fun move(topic: CoordinatorTopic, index: Int) = change { topics.move(topic.id, index) }

    fun delete(topic: CoordinatorTopic) = change { topics.delete(topic.id) }

    fun loadChannels(topic: CoordinatorTopic) {
        _channels.value = null
        viewModelScope.launch {
            _channels.value =
                try {
                    topics.channelsIn(topic.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _messages.send(e.asTopicMessage())
                    emptyList()
                }
        }
    }

    /** Takes a whole channel out of [topic], to where it was before. */
    fun takeOut(topic: CoordinatorTopic, channel: CoordinatorPlacedChannel) = change {
        topics.place(null, channelIds = listOf(channel.channelId))
        _channels.update { all -> all?.filter { it.channelId != channel.channelId } }
        _messages.send(TaMessage.TakenOutOfTopic(topic.name.orEmpty()))
    }

    private fun change(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.asTopicMessage())
            }
        }
    }
}
