package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.film.presentation.tube.TaMessages
import dev.jdtech.jellyfin.presentation.components.openInApp
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.sideTopBarColor
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.tubearchivist.TA_WATCH_LATER
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaNowPlaying
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.text.NumberFormat
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.round
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Whether TubeArchivist is the main interface right now. */
val LocalTubeArchivistMode = staticCompositionLocalOf { false }

/** Address of the TubeArchivist server, for the images it serves. */
val LocalTaBaseUrl = staticCompositionLocalOf<String?> { null }

/** Full address of a path such as /media/thumb/video/abc.jpg; one that's full already stays. */
@Composable
fun taUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    if ("://" in path) return path
    val base = LocalTaBaseUrl.current ?: return null
    return base + (if (path.startsWith("/")) path else "/$path")
}

@Composable
fun TaImage(
    path: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    AsyncImage(
        model = taUrl(path),
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

@Composable
fun TaAvatar(path: String?, size: Dp, modifier: Modifier = Modifier) {
    TaImage(path = path, modifier = modifier.size(size).clip(CircleShape))
}

/** A video with its thumbnail on top, as in a feed. */
@Composable
fun TaVideoCard(
    video: TaVideo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showChannel: Boolean = true,
) {
    val menu = VideoMenuRequest.of(video)
    Column(modifier = modifier.clip(MaterialTheme.shapes.medium).videoClickable(menu, onClick)) {
        TaVideoThumbnail(video = video, modifier = Modifier.fillMaxWidth())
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
) {
    Column(
        modifier =
            modifier
                .width(width)
                .clip(MaterialTheme.shapes.medium)
                .videoClickable(VideoMenuRequest.of(video), onClick)
    ) {
        TaVideoThumbnail(video = video, modifier = Modifier.fillMaxWidth())
        Box(modifier = Modifier.padding(TaCardTextPadding)) {
            // Takes the height of a two-line title and the channel, with nothing to show or read
            Column(modifier = Modifier.clearAndSetSemantics {}) {
                Text(text = "", style = MaterialTheme.typography.bodyMedium, minLines = 2)
                Text(text = "", style = MaterialTheme.typography.bodySmall)
            }
            Column {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.bodyMedium,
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

@Composable
fun TaVideoThumbnail(video: TaVideo, modifier: Modifier = Modifier) {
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
        if (player?.watched == true) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.small),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_check),
                    contentDescription = stringResource(CoreR.string.ta_watched),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(4.dp).size(14.dp),
                )
            }
        }
        val progress = player?.progress
        if (player?.watched != true && progress != null && progress > 0) {
            Box(
                modifier =
                    Modifier.align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.4f))
            ) {
                Box(
                    modifier =
                        Modifier.fillMaxWidth((progress / 100).toFloat().coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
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
                .background(Color.Black.copy(alpha = 0.75f), MaterialTheme.shapes.extraSmall)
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
        channel.subs?.let { subs ->
            Text(
                text = stringResource(CoreR.string.ta_subscribers, formatCount(subs)),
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
                    text = stringResource(CoreR.string.ta_video_count, playlist.videoCount),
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
                .clickable(onClick = onClick)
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
                        .background(Color.Black.copy(alpha = 0.7f))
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
            val from =
                if (playlist.isCustom) stringResource(CoreR.string.ta_playlist_yours)
                else playlist.channelName
            val count =
                playlist.videoCount
                    .takeIf { it > 0 }
                    ?.let { stringResource(CoreR.string.ta_video_count, it) }
            Text(
                text = listOfNotNull(from, count).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Loading spinner, error with retry, or nothing, for the end of a list that loads in pages. */
@Composable
fun <T> TaListFooter(state: TaListState<T>, onRetry: () -> Unit, emptyText: String? = null) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.loading -> CircularProgressIndicator()
            state.error != null ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(CoreR.string.retry)) }
                }
            state.isEmpty && emptyText != null ->
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    }
}

/** Calls [onLoadMore] when the list is scrolled close to its end. */
@Composable
fun LoadMoreEffect(state: LazyGridState, onLoadMore: () -> Unit) {
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state) {
        snapshotFlow {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_MORE_THRESHOLD
        }
            .distinctUntilChanged()
            .collect { nearEnd -> if (nearEnd) currentOnLoadMore() }
    }
}

@Composable
fun LoadMoreEffect(state: LazyListState, onLoadMore: () -> Unit) {
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state) {
        snapshotFlow {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_MORE_THRESHOLD
        }
            .distinctUntilChanged()
            .collect { nearEnd -> if (nearEnd) currentOnLoadMore() }
    }
}

private const val LOAD_MORE_THRESHOLD = 4

/** Text with web addresses that can be tapped. */
@Composable
fun rememberLinkedText(text: String): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(text, linkColor) {
        val styles = TextLinkStyles(style = SpanStyle(color = linkColor))
        buildAnnotatedString {
            var last = 0
            urlPattern.findAll(text).forEach { match ->
                append(text.substring(last, match.range.first))
                val url = match.value.trimEnd('.', ',', ')', '!', '?', ':', ';')
                withLink(LinkAnnotation.Url(url, styles)) { append(url) }
                last = match.range.first + url.length
            }
            append(text.substring(last))
        }
    }
}

private val urlPattern = Regex("""https?://[^\s<>"]+""")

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

/** 1234 as 1.2K, 3400000 as 3.4M. */
fun formatCount(count: Long): String =
    when {
        count >= 1_000_000_000 -> trimDecimal(count / 1_000_000_000.0) + "B"
        count >= 1_000_000 -> trimDecimal(count / 1_000_000.0) + "M"
        count >= 1_000 -> trimDecimal(count / 1_000.0) + "K"
        else -> count.toString()
    }

private fun trimDecimal(value: Double): String =
    if (value >= 100) value.toLong().toString()
    else String.format(java.util.Locale.getDefault(), "%.1f", value).trimEnd('0').trimEnd('.', ',')

/** Seconds as 4:05 or 1:02:03. */
fun formatDuration(seconds: Double): String {
    val total = seconds.toLong()
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, secs)
    else "%d:%02d".format(minutes, secs)
}

private fun parseDate(iso: String?): OffsetDateTime? =
    try {
        iso?.let { OffsetDateTime.parse(it) }
    } catch (_: Exception) {
        null
    }

/** "3 days ago" */
fun relativeDate(iso: String?): String? {
    val date = parseDate(iso) ?: return null
    return DateUtils.getRelativeTimeSpanString(
            date.toInstant().toEpochMilli(),
            System.currentTimeMillis(),
            DateUtils.DAY_IN_MILLIS,
        )
        .toString()
}

/**
 * The time now, in milliseconds, moving on every half minute while shown, for times given as how
 * long ago they were.
 */
@Composable
fun rememberNowMillis(): Long {
    val now by
        produceState(System.currentTimeMillis()) {
            while (true) {
                delay(NOW_TICK_MS)
                value = System.currentTimeMillis()
            }
        }
    return now
}

/**
 * How long ago [epochSeconds] was, from [nowMillis]: "just now" in its first minute, then the
 * minutes in its first hour, the hours in its first day, the days in its first month, and after
 * that the date.
 */
@Composable
fun timeAgo(epochSeconds: Long, nowMillis: Long): String {
    val seconds = (nowMillis / 1000 - epochSeconds).coerceAtLeast(0)
    val minutes = (seconds / 60).toInt()
    val hours = minutes / 60
    val days = hours / 24
    return when {
        minutes < 1 -> stringResource(CoreR.string.ta_just_now)
        hours < 1 -> pluralStringResource(CoreR.plurals.ta_minutes_ago, minutes, minutes)
        days < 1 -> pluralStringResource(CoreR.plurals.ta_hours_ago, hours, hours)
        days < 30 -> pluralStringResource(CoreR.plurals.ta_days_ago, days, days)
        else ->
            java.time.Instant.ofEpochSecond(epochSeconds)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
                .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

private const val NOW_TICK_MS = 30_000L

/** "18 Nov 2026" in the phone's own format. */
fun fullDate(iso: String?): String? {
    val date = parseDate(iso) ?: return null
    return date.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}

/** Turns a message from a TubeArchivist screen into text. */
fun taMessageText(context: Context, message: String): String =
    when (message) {
        TaMessages.SUBSCRIBE_STARTED -> context.getString(CoreR.string.ta_subscribe_started)
        TaMessages.PLAYLIST_SUBSCRIBE_STARTED ->
            context.getString(CoreR.string.ta_playlist_subscribe_started)
        TaMessages.ADDED_TO_QUEUE -> context.getString(CoreR.string.ta_added_to_queue)
        TaMessages.REDOWNLOAD_STARTED -> context.getString(CoreR.string.ta_redownload_started)
        TaMessages.DELETED -> context.getString(CoreR.string.ta_deleted)
        TaMessages.IGNORED -> context.getString(CoreR.string.ta_ignored_done)
        TaMessages.NOT_IGNORED -> context.getString(CoreR.string.ta_ignored_failed)
        TaMessages.NOT_IN_JELLYFIN -> context.getString(CoreR.string.ta_not_in_jellyfin)
        TaMessages.PLAYLIST_CREATED -> context.getString(CoreR.string.ta_playlist_created)
        TaMessages.PLAYLIST_RENAMED -> context.getString(CoreR.string.ta_playlist_renamed)
        TaMessages.PLAYLIST_DELETED -> context.getString(CoreR.string.ta_playlist_deleted)
        TaMessages.PLAYLIST_COPIED -> context.getString(CoreR.string.ta_playlist_copied)
        TaMessages.NONE_WATCHED -> context.getString(CoreR.string.ta_playlist_no_watched)
        TaMessages.SAVED_FOR_LATER -> context.getString(CoreR.string.ta_saved_watch_later)
        TaMessages.PLAYS_NEXT -> context.getString(CoreR.string.play_queue_added_next)
        TaMessages.QUEUED -> context.getString(CoreR.string.play_queue_added)
        TaMessages.UNQUEUED -> context.getString(CoreR.string.play_queue_removed)
        TaMessages.NOTHING_PLAYABLE -> context.getString(CoreR.string.play_queue_nothing_playable)
        TaMessages.TASK_STARTED -> context.getString(CoreR.string.ta_task_started)
        TaMessages.SAVED -> context.getString(CoreR.string.ta_saved)
        TaMessages.REFRESH_STARTED -> context.getString(CoreR.string.ta_refresh_started)
        TaMessages.ERRORS_CLEARED -> context.getString(CoreR.string.ta_errors_cleared)
        TaMessages.MARKED_UNSEEN -> context.getString(CoreR.string.ta_marked_unseen)
        TaMessages.MARKED_UNSEEN_HERE -> context.getString(CoreR.string.ta_marked_unseen_here)
        TaMessages.VPN_SWITCHING -> context.getString(CoreR.string.ta_vpn_switching)
        TaMessages.VPN_BUSY -> context.getString(CoreR.string.ta_vpn_busy)
        TaMessages.VPN_SAME -> context.getString(CoreR.string.ta_vpn_same)
        else ->
            when {
                message.startsWith(TaMessages.VPN_NOW) ->
                    context.getString(
                        CoreR.string.ta_vpn_now,
                        message.removePrefix(TaMessages.VPN_NOW),
                    )
                message.startsWith(TaMessages.SAVED_TO_PLAYLIST) ->
                    context.getString(
                        CoreR.string.ta_saved_playlist,
                        message.removePrefix(TaMessages.SAVED_TO_PLAYLIST),
                    )
                message.startsWith(TaMessages.WATCHED_REMOVED) -> {
                    val count = message.removePrefix(TaMessages.WATCHED_REMOVED).toInt()
                    context.resources.getQuantityString(
                        CoreR.plurals.ta_playlist_watched_removed,
                        count,
                        count,
                    )
                }
                else -> message
            }
    }

/** A top bar button that opens a page of the TubeArchivist web app, such as /video/<id>. */
@Composable
fun TaOpenInWebButton(path: String) {
    val context = LocalContext.current
    val url = taUrl(path)
    if (url != null) {
        IconButton(
            // Inside the app, as Gmail opens links
            onClick = { openInApp(context, url) }
        ) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_external_link),
                contentDescription = stringResource(CoreR.string.ta_open_in_web),
            )
        }
    }
}

/** A main tab's title, in the bold type of Home's header (Channels, Shows, Downloads). */
@Composable
fun TabTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * A page title that switches between the side of something the app shows (such as the downloads on
 * this phone) and its side on the TubeArchivist server. Tapping the title or the switch flips it.
 */
@Composable
fun TaSideTitle(
    title: String,
    onServer: Boolean,
    onToggle: () -> Unit,
    @DrawableRes localIcon: Int = CoreR.drawable.ic_smartphone,
    localLabel: String = stringResource(CoreR.string.ta_side_phone),
    /** In Home's bold type, for the main tabs. */
    bold: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.clip(MaterialTheme.shapes.small)
                .clickable(onClick = onToggle)
                .padding(vertical = 4.dp, horizontal = 4.dp),
    ) {
        if (bold) {
            TabTitle(text = title, modifier = Modifier.weight(1f, fill = false))
        } else {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        TaSideSwitch(onServer = onServer, localIcon = localIcon, localLabel = localLabel)
    }
}

/**
 * The switch of [TaSideTitle] on its own, for pages whose title is already shown below. Tapping it
 * flips the side when [onToggle] is set.
 */
@Composable
fun TaSideSwitch(
    onServer: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
    @DrawableRes localIcon: Int = CoreR.drawable.ic_smartphone,
    localLabel: String = stringResource(CoreR.string.ta_side_phone),
    /** Names the side shown next to its icon. Off where room is short. */
    showLabel: Boolean = true,
    /** Puts the server on the left, for pages whose server side is to the left. */
    serverFirst: Boolean = false,
) {
    // Round, or square on the JRWI pages
    val shape = LocalPillShape.current
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier =
            if (onToggle != null) modifier.clip(shape).clickable(onClick = onToggle) else modifier,
    ) {
        Row(modifier = Modifier.padding(2.dp)) {
            val local =
                @Composable {
                    TaSideSegment(
                        icon = localIcon,
                        label = localLabel,
                        selected = !onServer,
                        showLabel = showLabel,
                    )
                }
            val server =
                @Composable {
                    TaSideSegment(
                        icon = CoreR.drawable.ic_server,
                        label = stringResource(CoreR.string.ta_side_server),
                        selected = onServer,
                        showLabel = showLabel,
                    )
                }
            if (serverFirst) {
                server()
                local()
            } else {
                local()
                server()
            }
        }
    }
}

@Composable
private fun TaSideSegment(
    @DrawableRes icon: Int,
    label: String,
    selected: Boolean,
    showLabel: Boolean,
) {
    val background by
        animateColorAsState(
            if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
            label = "side background",
        )
    val content by
        animateColorAsState(
            if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            label = "side content",
        )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.clip(LocalPillShape.current)
                .background(background)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .animateContentSize(),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = content,
            modifier = Modifier.size(16.dp),
        )
        // Only the side that is shown is named, so the switch stays small
        if (selected && showLabel) {
            Spacer(Modifier.width(4.dp))
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = content)
        }
    }
}

/**
 * True for the main pages shown side by side in the pager that swipes between Home, Channels and
 * Downloads.
 */
val LocalInMainPager = staticCompositionLocalOf { false }

/**
 * Works out the screen's insets from where it is on screen, as screens inside the app's navigation
 * do, except in the main pager: there a page that slides would get different insets at each step,
 * so the pager works them out once for all its pages.
 */
@Composable
fun Modifier.recalculateWindowInsetsUnlessPaged(): Modifier =
    if (LocalInMainPager.current) this else this.recalculateWindowInsets()

/**
 * Top bar colors with the bar's background always shown, not only once the page scrolls. On a
 * page's server side the bar takes the page's background instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun alwaysShownTopAppBarColors(): TopAppBarColors =
    TopAppBarDefaults.topAppBarColors(
        containerColor = sideTopBarColor(),
        scrolledContainerColor = sideTopBarColor(),
    )

/**
 * Pages of something shown on the phone side and the server side. The phone side is the first page,
 * or with [serverFirst] the second, with the server side to its left. It starts on the phone side,
 * or with [onServer] on the server side.
 */
@Composable
fun rememberSidePagerState(serverFirst: Boolean = false, onServer: Boolean = false): PagerState =
    rememberPagerState(initialPage = if (onServer != serverFirst) 1 else 0) { 2 }

/** Whether the server side is the page mostly in view. */
val PagerState.onServerSide: Boolean
    get() = currentPage == 1

/** Whether the server side is the page mostly in view, with the server side first when set. */
fun PagerState.serverSideShown(serverFirst: Boolean): Boolean =
    currentPage == if (serverFirst) 0 else 1

/** Slides a side pager over to its other side. */
fun PagerState.switchSide(scope: CoroutineScope) {
    scope.launch { animateScrollToPage(1 - currentPage) }
}

/**
 * Slides a side pager to its server side, to its own side, or with null to the side it isn't on,
 * with the server side first when [serverFirst] is set.
 */
fun PagerState.showSide(scope: CoroutineScope, server: Boolean?, serverFirst: Boolean = false) {
    val page = if (server == null) 1 - currentPage else if (server == serverFirst) 0 else 1
    scope.launch { animateScrollToPage(page) }
}

/** Puts a side pager on its own side at once, for a page that's out of sight. */
fun PagerState.requestOwnSide(serverFirst: Boolean = false) {
    val page = if (serverFirst) 1 else 0
    if (currentPage != page || currentPageOffsetFraction != 0f) requestScrollToPage(page)
}

/**
 * The phone side and the server side of something, side by side, so a swipe moves between them like
 * the tabs on the Channels page.
 */
@Composable
fun TaSidePager(
    state: PagerState,
    phone: @Composable () -> Unit,
    server: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** Puts the server side to the left of the phone side. */
    serverFirst: Boolean = false,
    /**
     * Keeps the side out of view built, for busy pages such as Home, so a swipe doesn't wait for
     * the other side to be built first. Its effects keep running too, so not for pages that check
     * the server while shown.
     */
    keepBothSides: Boolean = false,
) {
    val defaultConnection = PagerDefaults.pageNestedScrollConnection(state, Orientation.Horizontal)
    val flickSpeed = with(LocalDensity.current) { SIDE_FLICK_SPEED.toPx() }
    val connection =
        remember(defaultConnection, state, flickSpeed) {
            SideSwipeConnection(state, defaultConnection, flickSpeed)
        }
    HorizontalPager(
        state = state,
        modifier = modifier,
        beyondViewportPageCount = if (keepBothSides) 1 else 0,
        // In the main pager, its swiper moves the sides with the main pages
        userScrollEnabled = !LocalInMainPager.current,
        pageNestedScrollConnection = connection,
        // Turns over after a shorter drag than the default of half the screen
        flingBehavior =
            PagerDefaults.flingBehavior(
                state = state,
                snapPositionalThreshold = SIDE_SWIPE_THRESHOLD,
            ),
        key = { page -> page },
    ) { page ->
        if ((page == 0) != serverFirst) phone() else server()
    }
}

// How far a slow drag has to go, as part of the screen's width, to turn to the other side
private const val SIDE_SWIPE_THRESHOLD = 0.3f

// How fast a flick has to be to turn to the other side, as for the main pages
private val SIDE_FLICK_SPEED = 400.dp

/**
 * Swipes that start on something on a side that scrolls sideways too, such as Home's carousel, move
 * the pager once that thing is at its end. When such a swipe let go, Compose's own handling stopped
 * the thing's fling, which also left the pager between its sides until the next swipe. Here the
 * pager turns to a side itself when let go between them, as it does for swipes on the pager.
 */
private class SideSwipeConnection(
    private val state: PagerState,
    private val default: NestedScrollConnection,
    private val flickSpeed: Float,
) : NestedScrollConnection by default {
    private val betweenSides: Boolean
        get() = abs(state.currentPageOffsetFraction) > 0.001f

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!betweenSides) return default.onPreFling(available)
        val from = state.settledPage
        val moved = state.currentPage + state.currentPageOffsetFraction - from
        val target =
            when {
                available.x < -flickSpeed -> from + 1
                available.x > flickSpeed -> from - 1
                moved > SIDE_SWIPE_THRESHOLD -> from + 1
                moved < -SIDE_SWIPE_THRESHOLD -> from - 1
                else -> from
            }.coerceIn(0, state.pageCount - 1)
        state.animateScrollToPage(target)
        // The swipe was the pager's, so what scrolls inside doesn't fling as well
        return Velocity(available.x, 0f)
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        // In case a fling inside still left it between the sides
        if (betweenSides) state.animateScrollToPage(state.currentPage)
        return default.onPostFling(consumed, available)
    }
}

/**
 * Lets a row scroll sideways by itself, apart from the pages around it that swipe sideways too. Set
 * on a row whose own scrolling is turned off, it takes the whole swipe, also at the row's ends, and
 * passes nothing on: the pages never move with the row, a fling in the row never stops or turns
 * them as the bottom bar turns them, and a page that's still sliding never takes over the row's
 * swipe. Compose's own scrolling always shares a swipe with the pages around it, so the row is
 * moved here directly instead.
 */
@Composable
fun rememberSeparateRowScroll(state: LazyListState): Modifier {
    val fling = ScrollableDefaults.flingBehavior()
    // Dragging right shows what's to the left, which is the other way round right to left
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    val drag = rememberDraggableState { delta -> state.dispatchRawDelta(delta * sign) }
    return Modifier.draggable(
        state = drag,
        orientation = Orientation.Horizontal,
        // Catches a row that's still moving, as touching any list does
        startDragImmediately = state.isScrollInProgress,
        onDragStarted = { state.stopScroll() },
        onDragStopped = { velocity ->
            state.scroll { with(fling) { performFling(velocity * sign) } }
        },
    )
}

/**
 * A tap target that reads as a button: a raised tile with a chevron at its end, or [trailing] in
 * its place, such as a switch. Its [content] takes the room left with `Modifier.weight(1f)`.
 */
@Composable
fun TaButtonTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    verticalPadding: Dp = 12.dp,
    trailing: @Composable () -> Unit = {
        Icon(
            painter = painterResource(CoreR.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    },
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(color)
                .clickable(onClick = onClick)
                .padding(
                    start = MaterialTheme.spacings.medium,
                    end = 12.dp,
                    top = verticalPadding,
                    bottom = verticalPadding,
                ),
    ) {
        content()
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        trailing()
    }
}

/**
 * Something a swipe from left to right takes off the screen, then [onRemove]. Under it as it goes,
 * in the error colour, a bin and [label]. A swipe the other way isn't taken, so it still goes to
 * what's around it, such as a page's server side; nor is one up or down, which scrolls the list.
 * Let go short of 40% of the way across, without a fling, it slides back.
 */
@Composable
fun SwipeToRemove(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier = modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    val removeNow by rememberUpdatedState(onRemove)
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    val flingPx = with(LocalDensity.current) { SWIPE_FLING_DP.dp.toPx() }
    val shape = MaterialTheme.shapes.medium
    // Fades in as the swipe starts, and out once it's back in place
    val swiped = offset > 0f
    val behind by
        animateFloatAsState(
            targetValue = if (swiped) 1f else 0f,
            animationSpec = tween(SWIPE_FADE_MS),
            label = "swipe background",
        )
    Box(
        modifier =
            modifier
                .onSizeChanged { width = it.width }
                // What's swiped goes behind the background's right edge, as a tab's title goes
                // behind the search field, rather than over what's beside it
                .then(if (swiped) Modifier.clip(shape) else Modifier)
    ) {
        if (swiped || behind > 0f) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.matchParentSize()
                        .graphicsLayer { alpha = behind }
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 24.dp),
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_trash),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.width(MaterialTheme.spacings.small))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        Box(
            modifier =
                Modifier.graphicsLayer {
                        translationX = offset
                        alpha = 1f - 0.4f * (offset / width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                    .pointerInput(Unit) {
                        val tracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            tracker.resetTracking()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var rightwards = false
                            // Only rightwards: the change is left alone otherwise, for others
                            val start =
                                awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                                    if (over > 0f) {
                                        rightwards = true
                                        change.consume()
                                    }
                                }
                            if (start == null || !rightwards) return@awaitEachGesture
                            offset = (offset + start.positionChange().x).coerceAtLeast(0f)
                            tracker.addPosition(start.uptimeMillis, start.position)
                            val lifted =
                                horizontalDrag(start.id) { change ->
                                    offset = (offset + change.positionChange().x).coerceAtLeast(0f)
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    change.consume()
                                }
                            val velocity = tracker.calculateVelocity().x
                            val gone = lifted && (offset > width * 0.4f || velocity > flingPx)
                            scope.launch {
                                if (gone) {
                                    animate(offset, width.toFloat(), animationSpec = tween(180)) {
                                        value,
                                        _ ->
                                        offset = value
                                    }
                                    removeNow()
                                } else {
                                    animate(offset, 0f, animationSpec = spring()) { value, _ ->
                                        offset = value
                                    }
                                }
                            }
                        }
                    }
        ) {
            content()
        }
    }
}

// A fling at least this fast takes it off, however far it went
private const val SWIPE_FLING_DP = 800

// How long the red under a swipe takes to come and go
private const val SWIPE_FADE_MS = 200

/** A label and its value on a server page, such as "Size" and "1.2 GB". */
@Composable
fun TaInfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

/** A heading on a server page. */
@Composable
fun TaInfoHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = MaterialTheme.spacings.medium, bottom = 4.dp),
    )
}

/** 1536 as 1.5 KB. */
fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit == 0) "$bytes B"
    else String.format(java.util.Locale.getDefault(), "%.1f %s", value, units[unit])
}

/**
 * A size as TubeArchivist shows it: 643.0 GB in metric units (powers of 1000), or 598.9 GiB in
 * binary ones (powers of 1024), following the unit picked in TubeArchivist's settings.
 */
fun formatSize(bytes: Long, metric: Boolean): String {
    val step = if (metric) 1000.0 else 1024.0
    if (abs(bytes) < step) return "$bytes B"
    val units =
        if (metric) listOf("kB", "MB", "GB", "TB", "PB", "EB")
        else listOf("KiB", "MiB", "GiB", "TiB", "PiB", "EiB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= step
        unit++
    } while (round(abs(value) * 10) / 10 >= step && unit < units.lastIndex)
    return String.format(java.util.Locale.getDefault(), "%.1f %s", value, units[unit])
}

/** A long playing time by its two largest units: 137d 10h, 19h 19m, 45m or 30s. */
fun formatPlaytime(seconds: Long): String {
    val days = seconds / 86_400
    val hours = (seconds % 86_400) / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m"
        else -> "${seconds}s"
    }
}

/** 5890 as 5,890, in the phone's own way of writing numbers. */
fun formatNumber(count: Long): String = NumberFormat.getIntegerInstance().format(count)

/** "18 Nov 2026, 14:03" for seconds since 1970. */
fun formatEpochSeconds(seconds: Long): String =
    java.time.Instant.ofEpochSecond(seconds)
        .atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))

/** A date TubeArchivist sends, in the phone's format, or as it is when it can't be read. */
fun formatTaDate(value: String?): String? = value?.let { fullDate(it) ?: it }

/** The TubeArchivist logo, with its letters in the text color so it suits light and dark themes. */
@Composable
fun TaLogo(modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_ta_logo_mark),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.matchParentSize(),
        )
        Icon(
            painter = painterResource(CoreR.drawable.ic_ta_logo_letters),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.matchParentSize(),
        )
    }
}

/**
 * Tubedroid's logo: the ring of TubeArchivist's logo with the Android figure of Findroid's in the
 * middle. The figure is white on dark themes and in the text color on light ones.
 */
@Composable
fun TubedroidLogo(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Box(modifier = modifier) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_ta_logo_ring),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.matchParentSize(),
        )
        Icon(
            painter = painterResource(CoreR.drawable.ic_tubedroid_head),
            contentDescription = null,
            tint = if (dark) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.matchParentSize(),
        )
    }
}

/** A square action with its name under it, as on the video side; red for one that deletes. */
@Composable
internal fun RowScope.TaServerSquare(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    description: String = label,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val content =
        when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            danger -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.weight(1f)
                .clip(MaterialTheme.shapes.medium)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    if (!enabled) disabled()
                }
                .padding(vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color =
                if (danger) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            // A longer name, such as "Reindex with videos", takes a second line
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A small heading in capitals over a card on the server side. */
@Composable
internal fun TaServerLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp),
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
    )
}

/**
 * Labels over their values, two to a row, in one card; [wide] last, across the card, its value in a
 * font of even width, for an ID.
 */
@Composable
internal fun TaServerInfoCard(
    rows: List<Pair<String, String>>,
    wide: Pair<String, String>? = null,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            rows.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    pair.forEach { (label, value) ->
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            wide?.let { (label, value) ->
                Column {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = value,
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                    )
                }
            }
        }
    }
}

/** Settings in one card, a line between each, as [TaServerGroupRow]s. */
@Composable
internal fun TaServerGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(content = content)
    }
}

/**
 * A setting in a [TaServerGroup]: its name, its value under it in the accent when [accent], and a
 * chevron, or [trailing] in its place. All but the [first] have a line above them.
 */
@Composable
internal fun TaServerGroupRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    first: Boolean = false,
    accent: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    if (!first) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color =
                    if (accent) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(MaterialTheme.spacings.small))
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                painter = painterResource(CoreR.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
