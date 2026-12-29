package dev.jdtech.jellyfin.presentation.tube

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorPlacedChannel
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TopicActionsViewModel
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.utils.ObserveAsEvents

/** What a topic's menu asks or lists before it's done. */
private enum class TopicStep {
    CHANNELS,
    RENAME,
    DELETE,
}

/** A tap opens the topic, and holding it its menu, which Unsorted has none of. */
@Composable
internal fun Modifier.topicClickable(topic: CoordinatorTopic, onClick: () -> Unit): Modifier {
    val menu = LocalVideoMenu.current
    if (menu == null || topic.id == CoordinatorTopic.UNSORTED) return clickable(onClick = onClick)
    return menuClickable(CoreR.string.ta_topic_menu, onClick) { menu.openTopic(topic) }
}

/**
 * The menu of [topic] while there's one: its channels, another name, another place among the
 * others, or none at all. What it asks stays open after the menu went.
 */
@Composable
internal fun TopicMenu(
    topic: CoordinatorTopic?,
    onDismiss: () -> Unit,
    viewModel: TopicActionsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var step by remember { mutableStateOf<Pair<CoordinatorTopic, TopicStep>?>(null) }
    ObserveAsEvents(viewModel.messages) { message ->
        Toast.makeText(context, taMessageText(context, message), Toast.LENGTH_LONG).show()
    }
    if (topic != null) {
        TopicMenuSheet(
            topic = topic,
            viewModel = viewModel,
            onStep = { next ->
                if (next == TopicStep.CHANNELS) viewModel.loadChannels(topic)
                step = topic to next
            },
            onDismiss = onDismiss,
        )
    }
    val (asked, what) = step ?: return
    val close = { step = null }
    when (what) {
        TopicStep.CHANNELS -> {
            val channels by viewModel.channels.collectAsStateWithLifecycle()
            TopicChannelsSheet(
                topic = asked,
                channels = channels,
                onTakeOut = { viewModel.takeOut(asked, it) },
                onDismiss = close,
            )
        }
        TopicStep.RENAME ->
            TaNameDialog(
                title = stringResource(CoreR.string.ta_topic_rename),
                confirm = stringResource(CoreR.string.ta_playlist_rename),
                name = asked.name.orEmpty(),
                onConfirm = { name ->
                    viewModel.rename(asked, name)
                    close()
                },
                onDismiss = close,
            )
        TopicStep.DELETE ->
            ConfirmDialog(
                title = stringResource(CoreR.string.ta_topic_delete),
                text = stringResource(CoreR.string.ta_topic_delete_text, asked.name.orEmpty()),
                confirm = stringResource(CoreR.string.ta_topic_delete),
                onConfirm = { viewModel.delete(asked) },
                onDismiss = close,
            )
    }
}

@Composable
private fun TopicMenuSheet(
    topic: CoordinatorTopic,
    viewModel: TopicActionsViewModel,
    onStep: (TopicStep) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val all by viewModel.all.collectAsStateWithLifecycle()
    val topics = all?.topics.orEmpty()
    val index = topics.indexOfFirst { it.id == topic.id }
    val actions = buildList {
        if (topic.channels > 0) {
            add(
                VideoMenuAction(
                    CoreR.drawable.ic_users,
                    context.getString(CoreR.string.ta_topic_channels),
                    MenuGroup.KEEP,
                ) {
                    onStep(TopicStep.CHANNELS)
                }
            )
        }
        add(
            VideoMenuAction(
                CoreR.drawable.ic_pencil,
                context.getString(CoreR.string.ta_topic_rename),
                MenuGroup.KEEP,
            ) {
                onStep(TopicStep.RENAME)
            }
        )
        if (index >= 0 && topics.size > 1) {
            val up = context.getString(CoreR.string.move_up)
            val down = context.getString(CoreR.string.move_down)
            add(
                moveAction(CoreR.drawable.ic_arrow_up, up, enabled = index > 0) {
                    viewModel.move(topic, index - 1)
                }
            )
            add(
                moveAction(CoreR.drawable.ic_arrow_down, down, enabled = index < topics.size - 1) {
                    viewModel.move(topic, index + 1)
                }
            )
            add(
                VideoMenuAction(
                    icon = CoreR.drawable.ic_arrow_up_to_line,
                    label = context.getString(CoreR.string.ta_playlist_move_top),
                    group = MenuGroup.MOVE,
                    enabled = index > 0,
                ) {
                    viewModel.move(topic, 0)
                }
            )
        }
        add(
            VideoMenuAction(
                CoreR.drawable.ic_trash,
                context.getString(CoreR.string.ta_topic_delete),
            ) {
                onStep(TopicStep.DELETE)
            }
        )
    }
    MenuSheet(
        title = topic.name.orEmpty(),
        subtitle = topicVideoCount(topic.videos),
        actions = actions,
        onDismiss = onDismiss,
        picture = {
            TopicPicture(topic.thumbs, Modifier.width(96.dp).clip(MaterialTheme.shapes.small))
        },
    )
}

/** The channels that are in a topic whole, each with a button that takes it out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopicChannelsSheet(
    topic: CoordinatorTopic,
    channels: List<CoordinatorPlacedChannel>?,
    onTakeOut: (CoordinatorPlacedChannel) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Text(
            text = stringResource(CoreR.string.ta_topic_channels),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacings.default),
        )
        Text(
            text = stringResource(CoreR.string.ta_topic_channels_text, topic.name.orEmpty()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier.padding(
                    start = MaterialTheme.spacings.default,
                    end = MaterialTheme.spacings.default,
                    bottom = MaterialTheme.spacings.small,
                ),
        )
        when {
            channels == null ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
                ) {
                    CircularProgressIndicator()
                }
            channels.isEmpty() ->
                Text(
                    text = stringResource(CoreR.string.ta_topic_channels_none),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(MaterialTheme.spacings.default),
                )
            else ->
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(channels, key = { it.channelId }) { channel ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier.animateItem()
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(start = MaterialTheme.spacings.default, end = 12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name ?: channel.channelId,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = topicVideoCount(channel.videos),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { onTakeOut(channel) }) {
                                Text(stringResource(CoreR.string.ta_topic_channel_take_out))
                            }
                        }
                    }
                }
        }
        Spacer(Modifier.height(MaterialTheme.spacings.medium))
    }
}
