package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.coordinator.CoordinatorTopic
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TopicPick
import dev.jdtech.jellyfin.film.presentation.tube.TopicPickViewModel
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlinx.coroutines.launch

/**
 * The topics to put a video in, or its whole channel, with where it is now ticked and where it's
 * suggested to belong first. A tap does it and closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TopicPickSheet(
    pick: TopicPick,
    viewModel: TopicPickViewModel,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val all by viewModel.all.collectAsStateWithLifecycle()
    val places by viewModel.places.collectAsStateWithLifecycle()
    var wholeChannel by rememberSaveable(pick) { mutableStateOf(pick.videoId == null) }
    var naming by rememberSaveable { mutableStateOf(false) }

    val topics =
        remember(all, pick) {
            // Where it may belong is seen without looking through them all
            all?.topics.orEmpty().sortedByDescending { it.id == pick.suggestedTopicId }
        }
    val own = if (wholeChannel) places.ofChannel else places.ofVideo
    // A video is where its channel is, until it has a place of its own
    val current = own ?: places.ofChannel
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Text(
            text = stringResource(CoreR.string.ta_topic_move),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacings.default),
        )
        Text(
            text = pick.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier.padding(
                    start = MaterialTheme.spacings.default,
                    end = MaterialTheme.spacings.default,
                    bottom = MaterialTheme.spacings.small,
                ),
        )
        if (pick.videoId != null) {
            VideoOrChannel(
                wholeChannel = wholeChannel,
                // Looked up while the sheet is open, for a video that came without it
                channelName = places.channel?.name,
                onPick = { wholeChannel = it },
            )
        }
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(topics, key = { it.id }) { topic ->
                TopicOption(
                    topic = topic,
                    current = topic.id == current,
                    suggested = current == null && topic.id == pick.suggestedTopicId,
                    onClick = {
                        if (topic.id != current) viewModel.place(pick, wholeChannel, topic)
                        close()
                    },
                )
            }
            item(key = "new") {
                SheetOption(
                    icon = CoreR.drawable.ic_plus,
                    label = stringResource(CoreR.string.ta_topic_new),
                    onClick = { naming = true },
                )
            }
            val from = topics.firstOrNull { it.id == own }
            if (from != null) {
                item(key = "out") {
                    SheetOption(
                        icon = CoreR.drawable.ic_x,
                        label =
                            stringResource(CoreR.string.ta_topic_take_out, from.name.orEmpty()),
                        onClick = {
                            viewModel.takeOut(pick, wholeChannel, from)
                            close()
                        },
                    )
                }
            }
            item(key = "end") { Spacer(Modifier.size(MaterialTheme.spacings.medium)) }
        }
    }

    if (naming) {
        TaNameDialog(
            title = stringResource(CoreR.string.ta_topic_new),
            confirm = stringResource(CoreR.string.ta_create),
            onConfirm = { name ->
                viewModel.placeInNew(pick, wholeChannel, name)
                naming = false
                close()
            },
            onDismiss = { naming = false },
        )
    }
}

@Composable
private fun VideoOrChannel(
    wholeChannel: Boolean,
    channelName: String?,
    onPick: (wholeChannel: Boolean) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(
        modifier =
            Modifier.fillMaxWidth()
                .padding(
                    horizontal = MaterialTheme.spacings.default,
                    vertical = MaterialTheme.spacings.small,
                )
    ) {
        for (channel in listOf(false, true)) {
            SegmentedButton(
                selected = wholeChannel == channel,
                onClick = { onPick(channel) },
                enabled = !channel || channelName != null,
                shape = SegmentedButtonDefaults.itemShape(index = if (channel) 1 else 0, count = 2),
                icon = {},
            ) {
                Text(
                    text =
                        when {
                            !channel -> stringResource(CoreR.string.ta_topic_this_video)
                            channelName.isNullOrBlank() ->
                                stringResource(CoreR.string.ta_topic_whole_channel)
                            else -> stringResource(CoreR.string.ta_topic_all_of, channelName)
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TopicOption(
    topic: CoordinatorTopic,
    current: Boolean,
    suggested: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .background(
                    if (suggested) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent
                )
                .clickable(onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = MaterialTheme.spacings.default, vertical = 8.dp),
    ) {
        Box(
            modifier =
                Modifier.width(64.dp)
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            topic.thumbs.firstOrNull()?.let { thumb ->
                TaImage(path = thumb, modifier = Modifier.matchParentSize())
            }
        }
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Text(
            text = topic.name.orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        when {
            current ->
                Icon(
                    painter = painterResource(CoreR.drawable.ic_check),
                    contentDescription = stringResource(CoreR.string.ta_topic_here),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            suggested ->
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = stringResource(CoreR.string.ta_topic_suggested),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            else ->
                Text(
                    text = topicVideoCount(topic.videos),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    }
}

/** Something besides the topics, its icon under their pictures. */
@Composable
private fun SheetOption(icon: Int, label: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = MaterialTheme.spacings.default),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.width(64.dp)) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
