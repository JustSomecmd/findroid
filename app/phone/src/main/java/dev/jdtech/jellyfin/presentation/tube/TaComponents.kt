package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.PHONE_PICTURES
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.tube.TaListState
import dev.jdtech.jellyfin.film.presentation.tube.TaMessage
import dev.jdtech.jellyfin.film.presentation.tube.TaNotice
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.components.openInApp
import dev.jdtech.jellyfin.presentation.components.withTimeLinks
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.openUrl
import kotlinx.coroutines.flow.distinctUntilChanged

/** Address of the TubeArchivist server, for the images it serves. */
val LocalTaBaseUrl = staticCompositionLocalOf<String?> { null }

/** Full address of a path such as /media/thumb/video/abc.jpg; one that's full already stays. */
@Composable
fun taUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    if ("://" in path || path.startsWith(PHONE_PICTURES)) return path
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

/** In the place of TubeArchivist's library before its server is set up: the way to do that. */
@Composable
fun TaSetUpPrompt(onSetUp: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(MaterialTheme.spacings.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(CoreR.string.ta_not_set_up),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(MaterialTheme.spacings.medium))
        Button(onClick = onSetUp) { Text(stringResource(CoreR.string.ta_set_up)) }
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

/**
 * Text with web addresses that can be tapped, which open as every other link does, and with [times]
 * the times in it too. The text itself is only ever shown: it's anyone's, as a comment is.
 */
@Composable
fun rememberLinkedText(text: String, times: TimeLinks? = null): AnnotatedString {
    val context = LocalContext.current
    val linkColor = MaterialTheme.colorScheme.primary
    return remember(text, linkColor, context, times) {
        val styles = TextLinkStyles(style = SpanStyle(color = linkColor))
        val linked = buildAnnotatedString {
            var last = 0
            urlPattern.findAll(text).forEach { match ->
                append(text.substring(last, match.range.first))
                val url = match.value.trimEnd('.', ',', ')', '!', '?', ':', ';')
                withLink(LinkAnnotation.Url(url, styles) { openUrl(context, url) }) { append(url) }
                last = match.range.first + url.length
            }
            append(text.substring(last))
        }
        linked.withTimeLinks(times, styles)
    }
}

// Without the invisible characters that can make an address read as another
private val urlPattern = Regex("""https?://[^\s<>"\p{Cf}]+""")

/** Turns a message from a TubeArchivist screen into text. */
fun taMessageText(context: Context, message: TaMessage): String {
    fun counted(@PluralsRes text: Int, count: Int) =
        context.resources.getQuantityString(text, count, count)
    return when (message) {
        is TaNotice -> context.getString(message.text)
        is TaMessage.WatchedRemoved ->
            counted(CoreR.plurals.ta_playlist_watched_removed, message.count)
        is TaMessage.MarkedWatched -> counted(CoreR.plurals.ta_marked_watched, message.count)
        is TaMessage.MarkedUnwatched -> counted(CoreR.plurals.ta_marked_unwatched, message.count)
        is TaMessage.MarkedSeen -> counted(CoreR.plurals.ta_marked_seen, message.count)
        is TaMessage.MarkedUnseen -> counted(CoreR.plurals.ta_marked_unseen, message.count)
        is TaMessage.SavedToPlaylist ->
            context.getString(CoreR.string.ta_saved_playlist, message.playlist)
        is TaMessage.MovedToTopic -> context.getString(CoreR.string.ta_topic_moved, message.topic)
        is TaMessage.TakenOutOfTopic ->
            context.getString(CoreR.string.ta_topic_taken_out, message.topic)
        is TaMessage.VpnNow -> context.getString(CoreR.string.ta_vpn_now, message.address)
        is TaMessage.Error -> message.text
    }
}

@get:StringRes
private val TaNotice.text: Int
    get() =
        when (this) {
            TaNotice.MARKED_UNSEEN -> CoreR.string.ta_marked_unseen
            TaNotice.MARKED_UNSEEN_HERE -> CoreR.string.ta_marked_unseen_here
            TaNotice.SUBSCRIBE_STARTED -> CoreR.string.ta_subscribe_started
            TaNotice.PLAYLIST_SUBSCRIBE_STARTED -> CoreR.string.ta_playlist_subscribe_started
            TaNotice.ADDED_TO_QUEUE -> CoreR.string.ta_added_to_queue
            TaNotice.TASK_STARTED -> CoreR.string.ta_task_started
            TaNotice.SAVED -> CoreR.string.ta_saved
            TaNotice.REFRESH_STARTED -> CoreR.string.ta_refresh_started
            TaNotice.REDOWNLOAD_STARTED -> CoreR.string.ta_redownload_started
            TaNotice.DELETED -> CoreR.string.ta_deleted
            TaNotice.IGNORED -> CoreR.string.ta_ignored_done
            TaNotice.NOT_IGNORED -> CoreR.string.ta_ignored_failed
            TaNotice.NOT_IN_JELLYFIN -> CoreR.string.ta_not_in_jellyfin
            TaNotice.PLAYLIST_CREATED -> CoreR.string.ta_playlist_created
            TaNotice.PLAYLIST_RENAMED -> CoreR.string.ta_playlist_renamed
            TaNotice.PLAYLIST_DELETED -> CoreR.string.ta_playlist_deleted
            TaNotice.PLAYLIST_COPIED -> CoreR.string.ta_playlist_copied
            TaNotice.NONE_WATCHED -> CoreR.string.ta_playlist_no_watched
            TaNotice.ALL_SEEN -> CoreR.string.channel_all_seen
            TaNotice.SUBSCRIBED -> CoreR.string.ta_subscribed
            TaNotice.UNSUBSCRIBED -> CoreR.string.ta_unsubscribed
            TaNotice.NOT_DOWNLOADED -> CoreR.string.ta_not_downloaded
            TaNotice.NOT_DOWNLOADED_IGNORED -> CoreR.string.ta_not_downloaded_ignored
            TaNotice.SAVED_FOR_LATER -> CoreR.string.ta_saved_watch_later
            TaNotice.PLAYS_NEXT -> CoreR.string.play_queue_added_next
            TaNotice.QUEUED -> CoreR.string.play_queue_added
            TaNotice.UNQUEUED -> CoreR.string.play_queue_removed
            TaNotice.NOTHING_PLAYABLE -> CoreR.string.play_queue_nothing_playable
            TaNotice.ERRORS_CLEARED -> CoreR.string.ta_errors_cleared
            TaNotice.TOPIC_NAME_TAKEN -> CoreR.string.ta_topic_name_taken
            TaNotice.CHANNEL_PINNED -> CoreR.string.ta_channel_pinned
            TaNotice.CHANNEL_UNPINNED -> CoreR.string.ta_channel_unpinned
            TaNotice.ADDED_WITHOUT_TOPIC -> CoreR.string.ta_added_without_topic
            TaNotice.VPN_SWITCHING -> CoreR.string.ta_vpn_switching
            TaNotice.VPN_BUSY -> CoreR.string.ta_vpn_busy
            TaNotice.VPN_SAME -> CoreR.string.ta_vpn_same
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
