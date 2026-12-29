package dev.jdtech.jellyfin.presentation.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.domain.CommentSource
import dev.jdtech.jellyfin.player.local.domain.LoadedComments
import dev.jdtech.jellyfin.player.local.domain.PlayingComments
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.jrwi.JrwiCommentRow
import dev.jdtech.jellyfin.presentation.jrwi.withReplies
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.TaCommentItem
import dev.jdtech.jellyfin.presentation.utils.openUrl

/** What's known of the comments: loading, not to be had, or them. */
private sealed interface CommentsLoad {
    data object Loading : CommentsLoad

    data object Failed : CommentsLoad

    data class Shown(val comments: LoadedComments) : CommentsLoad
}

/**
 * The comments of what's playing to scroll through, each as its own page shows it: TubeArchivist's
 * with their replies behind a tap, the archive's with theirs under them. [listState] keeps the
 * place while they're closed. A time in one, such as 07:30, goes there with a tap ([times]).
 * [onCount] is told how many there are, replies too, or null while that isn't known.
 */
@Composable
fun PlayingCommentList(
    source: CommentSource,
    comments: PlayingComments,
    listState: LazyListState,
    times: TimeLinks,
    modifier: Modifier = Modifier,
    onCount: (Int?) -> Unit = {},
) {
    var attempt by remember(source) { mutableIntStateOf(0) }
    val load by
        produceState(shown(comments.loaded(source)), source, attempt) {
            // The last ones are still here when they're opened again
            value = shown(comments.loaded(source))
            if (value is CommentsLoad.Shown) return@produceState
            value = comments.load(source)?.let { CommentsLoad.Shown(it) } ?: CommentsLoad.Failed
        }
    LaunchedEffect(load) { onCount((load as? CommentsLoad.Shown)?.comments?.total()) }
    Box(modifier = modifier) {
        when (val now = load) {
            CommentsLoad.Loading ->
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.Center).size(24.dp),
                )
            CommentsLoad.Failed ->
                Note(stringResource(CoreR.string.comments_failed)) {
                    TextButton(onClick = { attempt++ }) { Text(stringResource(CoreR.string.retry)) }
                }
            is CommentsLoad.Shown -> CommentList(now.comments, listState, times)
        }
    }
}

/** How many there are with their replies, as their page counts them. */
private fun LoadedComments.total(): Int =
    when (this) {
        is LoadedComments.TubeArchivist -> comments.sumOf { 1 + it.replies.size }
        is LoadedComments.Jrwi -> comments.withReplies().size
    }

private fun shown(comments: LoadedComments?): CommentsLoad =
    comments?.let { CommentsLoad.Shown(it) } ?: CommentsLoad.Loading

@Composable
private fun CommentList(loaded: LoadedComments, listState: LazyListState, times: TimeLinks) {
    val context = LocalContext.current
    when (loaded) {
        is LoadedComments.TubeArchivist -> {
            if (loaded.comments.isEmpty()) {
                Note(stringResource(CoreR.string.ta_no_comments))
                return
            }
            LazyColumn(
                state = listState,
                contentPadding =
                    PaddingValues(
                        horizontal = MaterialTheme.spacings.medium,
                        vertical = MaterialTheme.spacings.small,
                    ),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(loaded.comments, key = { it.id }) { TaCommentItem(it, times = times) }
            }
        }
        is LoadedComments.Jrwi -> {
            val rows = remember(loaded) { loaded.comments.withReplies() }
            if (rows.isEmpty()) {
                Note(stringResource(CoreR.string.jrwi_no_comments))
                return
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = MaterialTheme.spacings.small),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(rows, key = { it.comment.id }) { row ->
                    JrwiCommentRow(
                        comment = row.comment,
                        depth = row.depth,
                        onOpen = { openUrl(context, it) },
                        times = times,
                    )
                }
            }
        }
    }
}

@Composable
private fun Note(text: String, action: (@Composable () -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement =
            Arrangement.spacedBy(MaterialTheme.spacings.small, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(MaterialTheme.spacings.medium),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.invoke()
    }
}
