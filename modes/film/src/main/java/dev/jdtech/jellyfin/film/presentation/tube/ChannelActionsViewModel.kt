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
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** What a channel's menu does, without going to its page. */
@HiltViewModel
class ChannelActionsViewModel
@Inject
constructor(
    private val taApi: TaApi,
    private val channelVideos: TaChannelVideos,
    private val seenVideos: TaSeenVideos,
    private val topics: TaTopics,
) : ViewModel() {
    /** Every topic, for the name of the one a channel is in. */
    val allTopics = topics.all

    /** Whether TubeArchivist may be asked, which only marking them seen doesn't need. */
    val online: Boolean
        get() = taApi.isOnline

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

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
}
