package dev.jdtech.jellyfin.presentation.tube

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
    val haptic = LocalHapticFeedback.current
    return combinedClickable(
        onClick = onClick,
        onLongClickLabel = stringResource(CoreR.string.channel_menu),
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            menu.openChannel(request)
        },
    )
}

/**
 * What can be done with a whole channel: marking its videos, moving it to a topic or straight out
 * of the one it's in, pinning it to the Channels tab, and its subscription.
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
        fun add(@DrawableRes icon: Int, label: String, onClick: () -> Unit) =
            add(VideoMenuAction(icon, label, onClick))
        add(CoreR.drawable.ic_check, context.getString(CoreR.string.channel_mark_watched)) {
            viewModel.askMarkWatched(channel)
        }
        if (request.unseen != 0) {
            add(CoreR.drawable.ic_eye, context.getString(CoreR.string.channel_mark_seen)) {
                viewModel.markSeen(channel)
            }
        }
        if (!viewModel.online) return@buildList
        topics?.let { all ->
            add(CoreR.drawable.ic_folder, context.getString(CoreR.string.ta_topic_move), onMove)
            val topic = all.topics.firstOrNull { it.id == request.topicId }
            if (topic != null) {
                add(
                    CoreR.drawable.ic_folder_output,
                    context.getString(CoreR.string.ta_topic_take_out, topic.name.orEmpty()),
                ) {
                    viewModel.takeOut(channel, topic)
                }
            }
            if (request.pinned || !request.listed) {
                add(
                    if (request.pinned) CoreR.drawable.ic_pin_off else CoreR.drawable.ic_pin,
                    context.getString(
                        if (request.pinned) CoreR.string.ta_channel_unpin
                        else CoreR.string.ta_channel_pin
                    ),
                ) {
                    viewModel.pin(channel, !request.pinned)
                }
            }
        }
        add(
            if (channel.subscribed) CoreR.drawable.ic_bell_off else CoreR.drawable.ic_bell_plus,
            context.getString(
                if (channel.subscribed) CoreR.string.ta_unsubscribe else CoreR.string.ta_subscribe
            ),
        ) {
            viewModel.setSubscribed(channel, !channel.subscribed)
        }
    }
    MenuSheet(
        title = channel.name,
        subtitle = subscribersText(channel),
        actions = actions,
        onDismiss = onDismiss,
        picture = { TaAvatar(path = channel.thumbUrl, size = 48.dp) },
    )
}

/** Whether to mark every video of a channel watched, which can't be taken back in one go. */
@Composable
internal fun MarkChannelWatchedDialog(viewModel: ChannelActionsViewModel) {
    val asked = viewModel.toMark.collectAsStateWithLifecycle().value ?: return
    val count = asked.videos?.size
    AlertDialog(
        onDismissRequest = viewModel::closeQuestion,
        title = { Text(stringResource(CoreR.string.channel_mark_watched_title)) },
        text = {
            if (count == null) CircularProgressIndicator()
            else {
                Text(
                    pluralStringResource(
                        CoreR.plurals.channel_mark_watched_text,
                        count,
                        count,
                        asked.channel.name,
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::markWatched, enabled = count != null) {
                Text(stringResource(CoreR.string.ta_mark_watched_short))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::closeQuestion) {
                Text(stringResource(CoreR.string.cancel))
            }
        },
    )
}
