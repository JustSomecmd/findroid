package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorChannelSize
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.ChannelActionsViewModel
import dev.jdtech.jellyfin.tubearchivist.TaChannel

/** A TubeArchivist channel a menu is opened for, with what its page knows of it already. */
class ChannelMenuRequest(
    val channel: TaChannel,
    /** The topic it was put in whole; null for none. */
    val topicId: String? = null,
    /** On the Channels tab because it was pinned there. */
    val pinned: Boolean = false,
    /** On the Channels tab, for whatever reason. */
    val listed: Boolean = true,
    /** How many of its videos weren't opened yet; null when that isn't known. */
    val unseen: Int? = null,
) {
    companion object {
        /** With its place among the topics from the coordinator's list ([size]), if it has one. */
        fun of(channel: TaChannel, size: CoordinatorChannelSize?, unseen: Int?) =
            ChannelMenuRequest(
                channel = channel,
                topicId = size?.topicId,
                pinned = size?.pinned == true,
                listed = size?.listed != false,
                unseen = unseen,
            )
    }
}

/** A tap opens the channel, and holding it its menu, where the page has one. */
@Composable
fun Modifier.channelClickable(request: ChannelMenuRequest, onClick: () -> Unit): Modifier {
    val menu = LocalVideoMenu.current ?: return clickable(onClick = onClick)
    return menuClickable(CoreR.string.channel_menu, onClick) { menu.openChannel(request) }
}

/**
 * What can be done with a whole channel: marking its videos seen, moving it to a topic or straight
 * out of the one it's in, pinning it to the Channels tab, and its subscription.
 */
@Composable
internal fun ChannelMenuSheet(
    request: ChannelMenuRequest,
    viewModel: ChannelActionsViewModel,
    onMove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val topics by viewModel.allTopics.collectAsStateWithLifecycle()
    val channel = request.channel
    val actions = buildList {
        // Offline it's all there is, so it's there then either way
        if (request.unseen != 0 || !viewModel.online) {
            add(
                VideoMenuAction(
                    icon = CoreR.drawable.ic_eye,
                    label = context.getString(CoreR.string.channel_mark_seen),
                    group = MenuGroup.MARK,
                ) {
                    viewModel.markSeen(channel)
                }
            )
        }
        if (!viewModel.online) return@buildList
        topics?.let { all ->
            val move = context.getString(CoreR.string.ta_topic_move)
            add(
                VideoMenuAction(
                    icon = CoreR.drawable.ic_folder,
                    label = move,
                    group = MenuGroup.KEEP,
                    short = move,
                    onClick = onMove,
                )
            )
            if (request.pinned || !request.listed) add(pinAction(context, request, viewModel))
            all.topics
                .firstOrNull { it.id == request.topicId }
                ?.let { topic ->
                    val takeOut =
                        context.getString(CoreR.string.ta_topic_take_out, topic.name.orEmpty())
                    add(
                        VideoMenuAction(
                            CoreR.drawable.ic_folder_output,
                            takeOut,
                            MenuGroup.KEEP,
                        ) {
                            viewModel.takeOut(channel, topic)
                        }
                    )
                }
        }
        add(
            VideoMenuAction(
                icon =
                    if (channel.subscribed) CoreR.drawable.ic_bell_off
                    else CoreR.drawable.ic_bell_plus,
                label =
                    context.getString(
                        if (channel.subscribed) CoreR.string.ta_unsubscribe
                        else CoreR.string.ta_subscribe
                    ),
            ) {
                viewModel.setSubscribed(channel, !channel.subscribed)
            }
        )
    }
    MenuSheet(
        title = channel.name,
        subtitle = subscribersText(channel),
        actions = actions,
        onDismiss = onDismiss,
        picture = { TaAvatar(path = channel.thumbUrl, size = 48.dp) },
    )
}

private fun pinAction(
    context: Context,
    request: ChannelMenuRequest,
    viewModel: ChannelActionsViewModel,
): VideoMenuAction {
    val pinned = request.pinned
    return VideoMenuAction(
        icon = if (pinned) CoreR.drawable.ic_pin_off else CoreR.drawable.ic_pin,
        label =
            context.getString(
                if (pinned) CoreR.string.ta_channel_unpin else CoreR.string.ta_channel_pin
            ),
        group = MenuGroup.KEEP,
        short =
            context.getString(
                if (pinned) CoreR.string.ta_channel_unpin_short
                else CoreR.string.ta_channel_pin_short
            ),
    ) {
        viewModel.pin(request.channel, !pinned)
    }
}
