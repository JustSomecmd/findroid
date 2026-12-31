package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.components.PictureLabelShade
import dev.jdtech.jellyfin.presentation.components.PictureProgress
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TA_WATCH_LATER
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaNowPlaying
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo

/** A video with its thumbnail on top, as in a feed. */
@Composable
fun TaVideoCard(
    video: TaVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showChannel: Boolean = true,
    unseen: Boolean = false,
    /** What a page has to say of the video besides, in a line of its own under the others. */
    note: (@Composable () -> Unit)? = null,
) {
    val menu = VideoMenuRequest.of(video)
    Column(modifier = modifier.clip(MaterialTheme.shapes.medium).videoClickable(menu, onClick)) {
        TaVideoThumbnail(
            video = video,
            modifier = Modifier.fillMaxWidth(),
            unseen = unseen,
        )
        Row {
            // Kept clear of the rounded corners, which would cut off the first letters
            Column(modifier = Modifier.weight(1f).padding(TaCardTextPadding)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = videoSubtitle(video, showChannel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                note?.invoke()
            }
            VideoMenuButton(menu)
        }
    }
}

/**
 * A smaller video card for rows that scroll sideways, with its menu on holding it. Every card is as
 * tall as one whose title takes two lines, so the row keeps its height as it scrolls and what's
 * under it stays put. The channel sits right under the title, and the room a one-line title leaves
 * is under the channel.
 */
@Composable
fun TaVideoSmallCard(
    video: TaVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 240.dp,
    titleWeight: FontWeight? = null,
    /** What its menu has besides what every video's has. */
    menuExtra: List<VideoMenuAction> = emptyList(),
) {
    Column(
        modifier =
            modifier
                .width(width)
                .clip(MaterialTheme.shapes.medium)
                .videoClickable(VideoMenuRequest.of(video, menuExtra), onClick)
    ) {
        TaVideoThumbnail(video = video, modifier = Modifier.fillMaxWidth())
        CardWords(modifier = Modifier.padding(TaCardTextPadding)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = titleWeight,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = video.channel?.name.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The words under a small card's picture, a title and a quiet line: always as tall as with a title
 * of two lines, so the cards in a row are too.
 */
@Composable
fun CardWords(modifier: Modifier = Modifier, words: @Composable ColumnScope.() -> Unit) {
    Box(modifier = modifier) {
        // Takes that height, with nothing to show or read
        Column(modifier = Modifier.clearAndSetSemantics {}) {
            Text(text = "", style = MaterialTheme.typography.bodyMedium, minLines = 2)
            Text(text = "", style = MaterialTheme.typography.bodySmall)
        }
        Column(content = words)
    }
}

/** Padding of the text under a card's thumbnail, clear of the card's rounded corners. */
private val TaCardTextPadding =
    PaddingValues(
        start = 6.dp,
        end = 6.dp,
        top = 6.dp,
        bottom = 10.dp,
    )

/** The video open in the player, such as in a small window, which thumbnails mark. */
val LocalTaNowPlaying = compositionLocalOf<TaNowPlaying.State?> { null }

/**
 * A video's picture with its length, how far it was watched, and a tick when it was. One that's
 * [unseen], its page not opened yet, has a dot in that corner, as on a channel's page.
 */
@Composable
fun TaVideoThumbnail(
    video: TaVideo,
    modifier: Modifier = Modifier,
    unseen: Boolean = false,
) {
    Box(modifier = modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)) {
        TaImage(path = video.thumbUrl, modifier = Modifier.fillMaxSize())
        val nowPlaying = LocalTaNowPlaying.current
        if (nowPlaying?.videoId == video.youtubeId) {
            TaNowPlayingOverlay(playing = nowPlaying.playing)
        }
        val player = video.player
        if (player != null && player.duration > 0) {
            TaOverlayLabel(
                text = formatDuration(player.duration),
                modifier =
                    Modifier.align(Alignment.BottomEnd).padding(MaterialTheme.spacings.small),
            )
        }
        // One watched on another device can still be unseen, and then has both
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.small),
        ) {
            if (unseen) UnseenDot()
            if (player?.watched == true) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_check),
                        contentDescription = stringResource(CoreR.string.ta_watched),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(4.dp).size(14.dp),
                    )
                }
            }
        }
        val progress = player?.progress
        if (player?.watched != true && progress != null && progress > 0) {
            PictureProgress((progress / 100).toFloat(), Modifier.align(Alignment.BottomStart))
        }
    }
}

/**
 * Marks a video whose page wasn't opened yet: a dot in the watched tick's colours, with a ring
 * around it, so it shows on any picture.
 */
@Composable
private fun UnseenDot() {
    val unseen = stringResource(CoreR.string.ta_server_unseen)
    Box(
        modifier =
            Modifier.size(16.dp)
                .background(MaterialTheme.colorScheme.onPrimary, CircleShape)
                .padding(2.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .semantics { contentDescription = unseen }
    )
}

/** Darkens a thumbnail and says the video is the one playing, or paused, in the player. */
@Composable
private fun TaNowPlayingOverlay(playing: Boolean) {
    Row(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter =
                painterResource(if (playing) CoreR.drawable.ic_play else CoreR.drawable.ic_pause),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text =
                stringResource(
                    if (playing) CoreR.string.ta_now_playing else CoreR.string.ta_now_paused
                ),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
        )
    }
}

@Composable
fun TaOverlayLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier =
            modifier
                .background(PictureLabelShade, MaterialTheme.shapes.extraSmall)
                .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@Composable
fun TaChannelItem(channel: TaChannel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
                .padding(MaterialTheme.spacings.small),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TaAvatar(path = channel.thumbUrl, size = 80.dp)
        Spacer(Modifier.height(MaterialTheme.spacings.small))
        Text(
            text = channel.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        subscribersText(channel)?.let { subscribers ->
            Text(
                text = subscribers,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun TaPlaylistCard(playlist: TaPlaylist, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick)) {
        Box(
            modifier =
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)
        ) {
            TaImage(path = playlist.thumbUrl, modifier = Modifier.fillMaxSize())
            if (playlist.videoCount > 0) {
                TaOverlayLabel(
                    text = videoCount(playlist),
                    modifier =
                        Modifier.align(Alignment.BottomEnd).padding(MaterialTheme.spacings.small),
                )
            }
        }
        // Kept clear of the rounded corners, which would cut off the first letters
        Column(modifier = Modifier.padding(TaCardTextPadding)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            playlist.channelName?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * A playlist as a row, as in YouTube's library: the picture on the left with a small badge (a clock
 * for Watch Later, a list otherwise) and its video count, and the name with who it's from on the
 * right.
 */
@Composable
fun TaPlaylistRow(playlist: TaPlaylist, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val watchLater = playlist.isCustom && playlist.name == TA_WATCH_LATER
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .playlistClickable(playlist, onClick)
                .padding(vertical = MaterialTheme.spacings.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.weight(0.42f)
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            TaImage(path = playlist.thumbUrl, modifier = Modifier.fillMaxSize())
            Row(
                modifier =
                    Modifier.align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(PictureLabelShade)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter =
                        painterResource(
                            if (watchLater) CoreR.drawable.ic_clock
                            else CoreR.drawable.ic_list_video
                        ),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                if (playlist.videoCount > 0) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = formatCount(playlist.videoCount.toLong()),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }
        }
        Spacer(Modifier.width(MaterialTheme.spacings.default))
        Column(modifier = Modifier.weight(0.58f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = playlistLine(playlist),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun videoSubtitle(video: TaVideo, showChannel: Boolean): String {
    val parts = mutableListOf<String>()
    if (showChannel) video.channel?.name?.let { parts.add(it) }
    video.stats?.viewCount?.let {
        parts.add(stringResource(CoreR.string.ta_views, formatCount(it)))
    }
    relativeDate(video.published)?.let { parts.add(it) }
    return parts.joinToString(" • ")
}

/** Who a playlist is from and how many videos it has, such as "Your playlist · 24 videos". */
@Composable
internal fun playlistLine(playlist: TaPlaylist): String {
    val from =
        if (playlist.isCustom) stringResource(CoreR.string.ta_playlist_yours)
        else playlist.channelName
    val count = if (playlist.videoCount > 0) videoCount(playlist) else null
    return listOfNotNull(from, count).joinToString(" · ")
}

/** Such as "1 video" or "1,240 videos". */
@Composable
private fun videoCount(playlist: TaPlaylist): String =
    pluralStringResource(
        CoreR.plurals.ta_video_count,
        playlist.videoCount,
        formatNumber(playlist.videoCount.toLong()),
    )
