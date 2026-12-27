package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicVideo
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** What's put in a topic: a video, of which the whole channel can go along, or only a channel. */
data class TopicPick(
    val title: String,
    val videoId: String? = null,
    val channel: TaChannel? = null,
)

/** Where a [TopicPick] is now; null for what's in no topic, or isn't known yet. */
data class TopicPlaces(
    /** The topic the video was put in itself. */
    val ofVideo: String? = null,
    /** The topic its channel was put in. */
    val ofChannel: String? = null,
)

/** Puts a video or a whole channel in a topic, from a topic's page or the channel's. */
@HiltViewModel
class TopicPickViewModel
@Inject
constructor(private val topics: TaTopics) : ViewModel() {
    /** Every topic; null without any to put things in. */
    val all = topics.all

    private val _places = MutableStateFlow(TopicPlaces())
    val places = _places.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var looking: Job? = null

    /** Looks up where [pick] is. */
    fun open(pick: TopicPick) {
        _places.value = TopicPlaces()
        looking?.cancel()
        looking = viewModelScope.launch {
            try {
                val of = topics.of(pick.videoId, pick.channel?.id)
                val video = of.videos.firstOrNull()
                _places.value =
                    TopicPlaces(
                        ofVideo =
                            video?.topicId?.takeIf {
                                video.topicBy == CoordinatorTopicVideo.BY_VIDEO
                            },
                        ofChannel = of.channels.firstOrNull()?.topicId,
                    )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.topicErrorText())
            }
        }
    }

    /** Puts the video, or its whole channel, in [topic]. */
    fun place(pick: TopicPick, wholeChannel: Boolean, topic: CoordinatorTopic) {
        change {
            put(pick, wholeChannel, topic.id)
            _messages.send(TaMessages.MOVED_TO_TOPIC + topic.name.orEmpty())
        }
    }

    /** Makes a topic named [name] with it in it. */
    fun placeInNew(pick: TopicPick, wholeChannel: Boolean, name: String) {
        if (name.isBlank()) return
        change {
            val topic = topics.make(name)
            put(pick, wholeChannel, topic.id)
            _messages.send(TaMessages.MOVED_TO_TOPIC + topic.name.orEmpty())
        }
    }

    /** Takes it out of the topic it was put in itself, [topic]. */
    fun takeOut(pick: TopicPick, wholeChannel: Boolean, topic: CoordinatorTopic) {
        change {
            put(pick, wholeChannel, null)
            _messages.send(TaMessages.TAKEN_OUT_OF_TOPIC + topic.name.orEmpty())
        }
    }

    private suspend fun put(pick: TopicPick, wholeChannel: Boolean, topicId: String?) {
        if (wholeChannel) topics.place(topicId, channelIds = listOfNotNull(pick.channel?.id))
        else topics.place(topicId, videoIds = listOfNotNull(pick.videoId))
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
