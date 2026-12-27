package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.playqueue.PlayQueueEntry
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaPlayer
import dev.jdtech.jellyfin.tubearchivist.TaVideo

/**
 * A video as a row, as playlists and the play queue list them: a handle to move it by where it can
 * be moved ([handle] is its drag), or its [number], then its thumbnail, its title with who it's
 * from, and its menu. [current] marks the one playing. A topic's page has bigger pictures, and
 * something [under] the lines.
 */
@Composable
fun VideoListRow(
    video: TaVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    handle: Modifier? = null,
    number: Int? = null,
    current: Boolean = false,
    menu: VideoMenuRequest = VideoMenuRequest.of(video),
    pictureWidth: Dp = 120.dp,
    unseen: Boolean = false,
    under: (@Composable () -> Unit)? = null,
) {
    Row(
        // With more than its lines it's taller than the picture, whose top they stay beside
        verticalAlignment = if (under == null) Alignment.CenterVertically else Alignment.Top,
        modifier =
            modifier
                .fillMaxWidth()
                .background(
                    if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
                )
                .videoClickable(menu, onClick)
                .padding(vertical = 6.dp),
    ) {
        when {
            handle != null ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = handle.width(40.dp).height(68.dp),
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_grip),
                        contentDescription = stringResource(CoreR.string.ta_playlist_reorder),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            current || number != null ->
                Box(contentAlignment = Alignment.Center, modifier = Modifier.width(36.dp)) {
                    if (current) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_play),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            text = number.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            else -> Box(modifier = Modifier.width(MaterialTheme.spacings.medium))
        }
        TaVideoThumbnail(
            video = video,
            modifier = Modifier.width(pictureWidth),
            unseen = unseen,
        )
        Column(
            modifier =
                Modifier.weight(1f)
                    .padding(
                        start = MaterialTheme.spacings.medium,
                        end = MaterialTheme.spacings.small,
                    )
        ) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.bodyMedium,
                // So every row is as tall, where the picture doesn't see to that
                minLines = if (under == null) 1 else 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            video.channel
                ?.name
                ?.takeIf { it.isNotBlank() }
                ?.let { channel ->
                    Text(
                        text = channel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            under?.invoke()
        }
        VideoMenuButton(menu)
    }
}

/** A video of the play queue as a row shows one. */
fun PlayQueueEntry.toRowVideo(): TaVideo =
    TaVideo(
        youtubeId = videoId ?: key,
        title = title,
        thumbUrl = thumbUrl,
        channel = subtitle?.let { TaChannel(id = "", name = it) },
        player = duration?.let { TaPlayer(duration = it) },
    )
