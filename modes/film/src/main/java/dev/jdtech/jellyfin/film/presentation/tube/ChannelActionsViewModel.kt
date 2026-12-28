package dev.jdtech.jellyfin.film.presentation.tube

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.repository.MediaChanges
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaChannelVideos
import dev.jdtech.jellyfin.tubearchivist.TaSeenVideos
import dev.jdtech.jellyfin.tubearchivist.TaTopics
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import dev.jdtech.jellyfin.tubearchivist.TaWatchedMarks
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** What there is to mark watched of a channel, for the question whether to. */
data class ChannelToMark(
    val channel: TaChannel,
    /** Those not watched yet; null while they're looked up. */
    val videos: List<TaVideo>? = null,
)

/** What a channel's menu does, without going to its page. */
@HiltViewModel
class ChannelActionsViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val channelVideos: TaChannelVideos,
    private val watchedMarks: TaWatchedMarks,
    private val seenVideos: TaSeenVideos,
    private val topics: TaTopics,
) : ViewModel() {
    /** Every topic, for the name of the one a channel is in. */
    val allTopics = topics.all

    /** Whether TubeArchivist may be asked, which only marking doesn't need. */
    val online: Boolean
        get() = taApi.isOnline

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _toMark = MutableStateFlow<ChannelToMark?>(null)

    /** The question whether to mark a whole channel watched; null while it isn't asked. */
    val toMark = _toMark.asStateFlow()
    private var looking: Job? = null

    /** Asks whether to mark all of [channel] watched, with how many videos that is. */
    fun askMarkWatched(channel: TaChannel) {
        looking?.cancel()
        _toMark.value = ChannelToMark(channel)
        looking = viewModelScope.launch {
            try {
                val videos = channelVideos.unwatched(channel.id)
                if (videos.isEmpty()) {
                    _toMark.value = null
                    _messages.send(TaMessages.ALL_WATCHED)
                } else {
                    _toMark.value = ChannelToMark(channel, videos)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _toMark.value = null
                _messages.send(e.errorText())
            }
        }
    }

    fun closeQuestion() {
        looking?.cancel()
        _toMark.value = null
    }

    /** Marks what was asked about, which goes on when the page is left. */
    fun markWatched() {
        val asked = _toMark.value ?: return
        val videos = asked.videos ?: return
        _toMark.value = null
        change {
            if (videos.size >= MANY) _messages.send(TaMessages.MARKING_WATCHED + videos.size)
            watchedMarks.setAll(videos, asked.channel, watched = true) {}
            _messages.send(TaMessages.MARKED_WATCHED + videos.size)
        }
    }

    fun markSeen(channel: TaChannel) = change {
        val videos = channelVideos.unseen(channel.id)
        seenVideos.markSeen(videos)
        _messages.send(
            if (videos.isEmpty()) TaMessages.ALL_SEEN else TaMessages.VIDEOS_SEEN + videos.size
        )
    }

    /** Takes the whole channel out of [topic], to where it was before. */
    fun takeOut(channel: TaChannel, topic: CoordinatorTopic) = change {
        topics.place(null, channelIds = listOf(channel.id))
        _messages.send(TaMessages.TAKEN_OUT_OF_TOPIC + topic.name.orEmpty())
    }

    /** Has the channel on the Channels tab whatever else it is, or no longer. */
    fun pin(channel: TaChannel, pinned: Boolean) = change {
        topics.pin(channel.id, pinned)
        _messages.send(if (pinned) TaMessages.CHANNEL_PINNED else TaMessages.CHANNEL_UNPINNED)
    }

    fun setSubscribed(channel: TaChannel, subscribed: Boolean) = change {
        taApi.setChannelSubscribed(channel.id, subscribed)
        // Which puts it on the Channels tab, or its videos among the topics
        topics.subscriptionsChanged()
        MediaChanges.subscriptionChanged(channel.copy(subscribed = subscribed))
        _messages.send(if (subscribed) TaMessages.SUBSCRIBED else TaMessages.UNSUBSCRIBED)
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

    private companion object {
        // From how many it's said that they're being marked, as it takes a while
        const val MANY = 20
    }
}
