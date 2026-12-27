package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.coordinator.CoordinatorTopicVideo
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaLibrary
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** What's put in a topic: a video, of which the whole channel can go along, or only a channel. */
data class TopicPick(
    val title: String,
    val videoId: String? = null,
    val channel: TaChannel? = null,
    /** The topic it's suggested to belong in, when that's known. */
    val suggestedTopicId: String? = null,
)

/** Where a [TopicPick] is now; null for what's in no topic, or isn't known yet. */
data class TopicPlaces(
    /** The topic the video was put in itself. */
    val ofVideo: String? = null,
    /** The topic its channel was put in. */
    val ofChannel: String? = null,
    /** Known a moment after it was looked up, for one opened without it. */
    val channel: TaChannel? = null,
)

/** Puts a video or a whole channel in a topic, from a menu anywhere in the app. */
@HiltViewModel
class TopicPickViewModel
@Inject
constructor(
    private val topics: TaTopics,
    private val library: TaLibrary,
    private val appPreferences: AppPreferences,
) : ViewModel() {
    /** Every topic; null without any to put things in. */
    val all = topics.all

    /** Whether something can be put in a topic now. */
    val available: Boolean
        get() = topics.all.value != null && !appPreferences.getValue(appPreferences.offlineMode)

    private val _places = MutableStateFlow(TopicPlaces())
    val places = _places.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var looking: Job? = null

    /** Looks up where [pick] is. */
    fun open(pick: TopicPick) {
        _places.value = TopicPlaces(channel = pick.channel?.takeIf { it.id.isNotEmpty() })
        looking?.cancel()
        looking = viewModelScope.launch {
            val videoId = pick.videoId
            try {
                if (_places.value.channel == null && videoId != null) {
                    val channel = library.video(videoId).channel
                    _places.update { it.copy(channel = channel) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only the video itself can be put somewhere then
                Timber.d(e, "Could not look up the channel of $videoId")
            }
            try {
                val of = topics.of(videoId, _places.value.channel?.id)
                val video = of.videos.firstOrNull()
                _places.update {
                    it.copy(
                        ofVideo =
                            video?.topicId?.takeIf {
                                video.topicBy == CoordinatorTopicVideo.BY_VIDEO
                            },
                        ofChannel = of.channels.firstOrNull()?.topicId,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.send(e.topicErrorText())
            }
        }
    }

    /** Puts the video, or its whole channel, in [topic]. */
    fun place(pick: TopicPick, wholeChannel: Boolean, topic: CoordinatorTopic) {
        val put = putter(pick, wholeChannel)
        change {
            put(topic.id)
            _messages.send(TaMessages.MOVED_TO_TOPIC + topic.name.orEmpty())
        }
    }

    /** Makes a topic named [name] with it in it. */
    fun placeInNew(pick: TopicPick, wholeChannel: Boolean, name: String) {
        if (name.isBlank()) return
        val put = putter(pick, wholeChannel)
        change {
            val topic = topics.make(name)
            put(topic.id)
            _messages.send(TaMessages.MOVED_TO_TOPIC + topic.name.orEmpty())
        }
    }

    /** Takes it out of the topic it was put in itself, [topic]. */
    fun takeOut(pick: TopicPick, wholeChannel: Boolean, topic: CoordinatorTopic) {
        val put = putter(pick, wholeChannel)
        change {
            put(null)
            _messages.send(TaMessages.TAKEN_OUT_OF_TOPIC + topic.name.orEmpty())
        }
    }

    // What's moved is settled now, as the menu may be opened for something else meanwhile
    private fun putter(pick: TopicPick, wholeChannel: Boolean): suspend (topicId: String?) -> Unit {
        val channelId = _places.value.channel?.id?.takeIf { wholeChannel }
        return { topicId ->
            if (channelId != null) topics.place(topicId, channelIds = listOf(channelId))
            else topics.place(topicId, videoIds = listOfNotNull(pick.videoId))
        }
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
