package dev.jdtech.jellyfin.presentation.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.presentation.components.Moves
import dev.jdtech.jellyfin.presentation.components.ReorderableItem
import dev.jdtech.jellyfin.presentation.components.moved
import dev.jdtech.jellyfin.presentation.components.rememberLazyReorderState
import dev.jdtech.jellyfin.presentation.components.reorderHandle
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.PlayQueueRow
import dev.jdtech.jellyfin.presentation.tube.VideoListRow
import dev.jdtech.jellyfin.tubearchivist.TaVideo

/** What the Up next panel shows: the play queue, and the playlist that comes after it. */
class PlayerUpNext(
    val queue: List<PlayQueueEntry>,
    /** Null while no playlist plays. */
    val playlistName: String?,
    /** In the order they play in. */
    val videos: List<TaVideo>,
    val currentVideoId: String?,
    val loop: Boolean,
)

/** What the Up next panel can be asked for. */
class PlayerUpNextActions(
    val onPlay: (videoId: String) -> Unit,
    val onPlayQueued: (key: String) -> Unit,
    val onRemoveQueued: (key: String) -> Unit,
    val onReorderQueue: (keys: List<String>) -> Unit,
    val onClearQueue: () -> Unit,
    val onLoopChange: (Boolean) -> Unit,
    val onOpenPlaylist: () -> Unit,
)

/**
 * Up next, slid open over the player as on YouTube: from the right when the screen is wider than
 * tall, from the bottom otherwise. First the play queue, to put in another order or take videos out
 * of, then the playlist being played, with the video playing marked. Tapping another plays it. The
 * heading of the first stays at the top as the list scrolls, with the cross that closes the panel.
 */
@Composable
fun PlayerUpNextPanel(
    open: Boolean,
    upNext: PlayerUpNext,
    actions: PlayerUpNextActions,
    onClose: () -> Unit,
) {
    BackHandler(enabled = open, onBack = onClose)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
            // Tapping beside the panel closes it
            Box(
                modifier =
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClose,
                        )
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = if (wide) slideInHorizontally { it } else slideInVertically { it },
            exit = if (wide) slideOutHorizontally { it } else slideOutVertically { it },
            modifier = Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape =
                    if (wide) RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
                    else RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                modifier =
                    if (wide) Modifier.fillMaxHeight().width(min(maxWidth * 0.5f, 440.dp))
                    else Modifier.fillMaxWidth().fillMaxHeight(0.65f),
            ) {
                // Clear of a notch, on the sides that reach the screen's edges: a notch on the far
                // side of the screen would only push the list in
                val edges =
                    if (wide) WindowInsetsSides.End + WindowInsetsSides.Vertical
                    else WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                Box(
                    modifier = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(edges))
                ) {
                    UpNextLists(open, upNext, actions, onClose)
                }
            }
        }
    }
}

@Composable
private fun UpNextLists(
    open: Boolean,
    upNext: PlayerUpNext,
    actions: PlayerUpNextActions,
    onClose: () -> Unit,
) {
    val list = rememberLazyListState()
    val reorder =
        rememberLazyReorderState(list, upNext.queue.map { it.key }) { _, order ->
            actions.onReorderQueue(order)
        }
    val queued = upNext.queue.associateBy { it.key }
    val playing = upNext.videos.indexOfFirst { it.youtubeId == upNext.currentVideoId }
    // Opens at the video playing, with the one before it above, or at the queue while there's one
    LaunchedEffect(open, playing >= 0) {
        if (open && playing > 0 && upNext.queue.isEmpty()) list.scrollToItem(playing - 1)
        else if (open) list.scrollToItem(0)
    }
    val look = LocalPlayerLook.current
    val queueFirst = upNext.queue.isNotEmpty() || upNext.playlistName == null
    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.background(look.panelBar)) {
            val close =
                @Composable { PanelCloseButton(stringResource(CoreR.string.close), onClose) }
            if (queueFirst) QueuePanelHeader(upNext, actions, close)
            else PlaylistPanelHeader(upNext, playing, actions, close)
        }
        HorizontalDivider(color = look.line)
        LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f)) {
            itemsIndexed(
                reorder.order.mapNotNull(queued::get),
                key = { _, entry -> entry.key },
            ) { index, entry ->
                ReorderableItem(reorder, entry.key) {
                    PlayQueueRow(
                        entry = entry,
                        handle = Modifier.reorderHandle(reorder, entry.key),
                        moves =
                            Moves(index, reorder.order.size) { target ->
                                actions.onReorderQueue(reorder.order.moved(index, target))
                            },
                        onClick = { actions.onPlayQueued(entry.key) },
                        onRemove = { actions.onRemoveQueued(entry.key) },
                    )
                }
            }
            if (upNext.playlistName != null) {
                if (queueFirst) {
                    item(key = PLAYLIST_HEADER) {
                        Column {
                            HorizontalDivider()
                            PlaylistPanelHeader(upNext, playing, actions)
                        }
                    }
                }
                itemsIndexed(upNext.videos, key = { _, video -> video.youtubeId }) { index, video ->
                    VideoListRow(
                        video = video,
                        onClick = { actions.onPlay(video.youtubeId) },
                        number = index + 1,
                        current = index == playing,
                    )
                }
            }
        }
    }
}

/** The play queue's length, with emptying it, and [close] at the end. */
@Composable
private fun QueuePanelHeader(
    upNext: PlayerUpNext,
    actions: PlayerUpNextActions,
    close: @Composable () -> Unit,
) {
    PanelHeader(
        title = stringResource(CoreR.string.play_queue),
        subtitle = videoCount(upNext.queue.size),
    ) {
        IconButton(onClick = actions.onClearQueue) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_trash),
                contentDescription = stringResource(CoreR.string.play_queue_clear),
                modifier = Modifier.size(20.dp),
            )
        }
        close()
    }
}

/** The playlist's name and how far it is, with looping and its page, and [close] at the end. */
@Composable
private fun PlaylistPanelHeader(
    upNext: PlayerUpNext,
    playing: Int,
    actions: PlayerUpNextActions,
    close: @Composable () -> Unit = {},
) {
    PanelHeader(
        title = upNext.playlistName.orEmpty(),
        subtitle =
            if (playing >= 0) {
                stringResource(
                    PlayerR.string.player_playlist_position,
                    playing + 1,
                    upNext.videos.size,
                )
            } else {
                videoCount(upNext.videos.size)
            },
    ) {
        FilledIconToggleButton(checked = upNext.loop, onCheckedChange = actions.onLoopChange) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_repeat),
                contentDescription = stringResource(PlayerR.string.player_loop_playlist),
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(onClick = actions.onOpenPlaylist) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_external_link),
                contentDescription = stringResource(PlayerR.string.player_open_playlist),
                modifier = Modifier.size(20.dp),
            )
        }
        close()
    }
}

@Composable
private fun PanelHeader(
    title: String,
    subtitle: String,
    buttons: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
        modifier =
            Modifier.padding(
                start = MaterialTheme.spacings.medium,
                end = MaterialTheme.spacings.extraSmall,
                top = MaterialTheme.spacings.small,
                bottom = MaterialTheme.spacings.small,
            ),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        buttons()
    }
}

@Composable
private fun videoCount(count: Int): String =
    pluralStringResource(CoreR.plurals.ta_video_count, count, count.toString())

// The header's key in the list, which no video has
private const val PLAYLIST_HEADER = "header:playlist"
