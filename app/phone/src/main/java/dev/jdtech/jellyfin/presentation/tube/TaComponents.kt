package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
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
import dev.jdtech.jellyfin.film.presentation.tube.TaMessages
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
        TaMessages.NOT_DOWNLOADED -> context.getString(CoreR.string.ta_not_downloaded)
        TaMessages.NOT_DOWNLOADED_IGNORED ->
            context.getString(CoreR.string.ta_not_downloaded_ignored)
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
        TaMessages.TOPIC_NAME_TAKEN -> context.getString(CoreR.string.ta_topic_name_taken)
        TaMessages.ALL_WATCHED -> context.getString(CoreR.string.channel_all_watched)
        TaMessages.ALL_SEEN -> context.getString(CoreR.string.channel_all_seen)
        TaMessages.SUBSCRIBED -> context.getString(CoreR.string.ta_subscribed)
        TaMessages.UNSUBSCRIBED -> context.getString(CoreR.string.ta_unsubscribed)
        TaMessages.CHANNEL_PINNED -> context.getString(CoreR.string.ta_channel_pinned)
        TaMessages.CHANNEL_UNPINNED -> context.getString(CoreR.string.ta_channel_unpinned)
        TaMessages.ADDED_WITHOUT_TOPIC -> context.getString(CoreR.string.ta_added_without_topic)
        else ->
            when {
                message.startsWith(TaMessages.VPN_NOW) ->
                    context.getString(
                        CoreR.string.ta_vpn_now,
                        message.removePrefix(TaMessages.VPN_NOW),
                    )
                message.startsWith(TaMessages.MOVED_TO_TOPIC) ->
                    context.getString(
                        CoreR.string.ta_topic_moved,
                        message.removePrefix(TaMessages.MOVED_TO_TOPIC),
                    )
                message.startsWith(TaMessages.TAKEN_OUT_OF_TOPIC) ->
                    context.getString(
                        CoreR.string.ta_topic_taken_out,
                        message.removePrefix(TaMessages.TAKEN_OUT_OF_TOPIC),
                    )
                message.startsWith(TaMessages.SAVED_TO_PLAYLIST) ->
                    context.getString(
                        CoreR.string.ta_saved_playlist,
                        message.removePrefix(TaMessages.SAVED_TO_PLAYLIST),
                    )
                message.startsWith(TaMessages.MARKING_WATCHED) -> {
                    val count = message.removePrefix(TaMessages.MARKING_WATCHED).toInt()
                    context.resources.getQuantityString(
                        CoreR.plurals.channel_marking_watched,
                        count,
                        count,
                    )
                }
                message.startsWith(TaMessages.MARKED_WATCHED) -> {
                    val count = message.removePrefix(TaMessages.MARKED_WATCHED).toInt()
                    context.resources.getQuantityString(
                        CoreR.plurals.ta_marked_watched,
                        count,
                        count,
                    )
                }
                message.startsWith(TaMessages.MARKED_UNWATCHED) -> {
                    val count = message.removePrefix(TaMessages.MARKED_UNWATCHED).toInt()
                    context.resources.getQuantityString(
                        CoreR.plurals.ta_marked_unwatched,
                        count,
                        count,
                    )
                }
                message.startsWith(TaMessages.VIDEOS_SEEN) -> {
                    val count = message.removePrefix(TaMessages.VIDEOS_SEEN).toInt()
                    context.resources.getQuantityString(CoreR.plurals.ta_marked_seen, count, count)
                }
                message.startsWith(TaMessages.VIDEOS_UNSEEN) -> {
                    val count = message.removePrefix(TaMessages.VIDEOS_UNSEEN).toInt()
                    context.resources.getQuantityString(
                        CoreR.plurals.ta_marked_unseen,
                        count,
                        count,
                    )
                }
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
