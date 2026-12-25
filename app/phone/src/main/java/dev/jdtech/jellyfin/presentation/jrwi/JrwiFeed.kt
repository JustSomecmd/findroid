package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiFeedPost
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiPostFile
import dev.jdtech.jellyfin.jrwi.asPostFile
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatBytes
import dev.jdtech.jellyfin.presentation.tube.fullDate
import dev.jdtech.jellyfin.presentation.tube.jrwiClickable
import dev.jdtech.jellyfin.presentation.utils.openUrl
import kotlinx.coroutines.flow.map

/** A small outlined button at a card's top right that opens [url], a page of the archiver's. */
@Composable
internal fun JrwiCardLinkButton(url: String) {
    val context = LocalContext.current
    val label = stringResource(CoreR.string.jrwi_open_in_archiver)
    OutlinedButton(
        onClick = { openUrl(context, url) },
        shape = LocalPillShape.current,
        border = BorderStroke(1.dp, JrwiPurple.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = JrwiColors.Text),
        contentPadding = PaddingValues(horizontal = 10.dp),
        modifier = Modifier.height(36.dp).semantics { contentDescription = label },
    ) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_external_link),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(CoreR.string.jrwi_open_short),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

// How many posts before the end of the feed the next page is asked for
internal const val FEED_PREFETCH = 5

/**
 * A post in the feed, laid out as the web app's feed has it: its media, then the show and date, its
 * title, a short preview of its text that opens in place, its files and tags, likes, comments, the
 * post in the archive's web app, and its first comments. A tap opens the post's page, and pictures
 * open full screen.
 */
@Composable
internal fun JrwiFeedCard(
    entry: JrwiFeedPost,
    showName: String?,
    onClick: () -> Unit,
    onPicture: (JrwiPictures) -> Unit,
    onOpen: (String?) -> Unit,
) {
    val post = entry.post
    val full = entry.full
    // Its pictures, then its picture files and PDFs, in one viewer, as on the web app's feed
    val shown = remember(full) { full?.let { jrwiViewerItems(it) }.orEmpty() }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(JrwiShape)
                // See-through over the site's pattern, as the site's posts are
                .background(
                    if (LocalJrwiPattern.current != null) Color.Transparent else JrwiColors.Card
                )
                .border(1.dp, JrwiColors.Line, JrwiShape)
                .jrwiClickable(post, showName, onClick = onClick)
    ) {
        JrwiFeedMedia(
            post = post,
            pictures = full?.images.orEmpty().map { it.url },
            // The post's pictures come first among what the viewer goes through
            onPicture = { picked ->
                onPicture(JrwiPictures(shown.ifEmpty { picked.items }, picked.start))
            },
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            modifier = Modifier.padding(vertical = MaterialTheme.spacings.medium),
        ) {
            val inset = Modifier.padding(horizontal = MaterialTheme.spacings.medium)
            JrwiFeedMeta(post = post, showName = showName, modifier = inset)
            Text(
                text = post.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = JrwiColors.Text,
                modifier = inset,
            )
            if (full != null) {
                JrwiFeedText(post = full, modifier = inset)
                JrwiFeedFiles(
                    post = full,
                    onClick = onClick,
                    onShow = { file ->
                        val at = shown.indexOfFile(file)
                        if (at >= 0) onPicture(JrwiPictures(shown, at)) else onClick()
                    },
                )
                if (full.tags.isNotEmpty()) JrwiTags(full.tags)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier = inset.padding(top = MaterialTheme.spacings.small),
            ) {
                post.likeCount?.let { JrwiPill(CoreR.drawable.ic_heart, it.toString()) }
                JrwiPill(
                    icon = CoreR.drawable.ic_message_square,
                    text = (post.commentCount ?: 0).toString(),
                    onClick = onClick,
                )
                // The post in the archiver's web app, as the post's page opens it
                jrwiUrl("/items/${post.id}")?.let { url ->
                    JrwiPill(
                        icon = CoreR.drawable.ic_external_link,
                        text = stringResource(CoreR.string.jrwi_original_post),
                        onClick = { onOpen(url) },
                    )
                }
            }
            if (entry.comments.isNotEmpty()) {
                Column(modifier = Modifier.padding(top = MaterialTheme.spacings.small)) {
                    entry.comments.forEach { comment -> JrwiFeedComment(comment, onOpen) }
                    if (entry.moreComments) {
                        Text(
                            text = stringResource(CoreR.string.jrwi_more_comments),
                            style = MaterialTheme.typography.labelLarge,
                            color = JrwiColors.Accent,
                            modifier =
                                Modifier.clickable(onClick = onClick)
                                    .padding(
                                        horizontal = MaterialTheme.spacings.medium,
                                        vertical = MaterialTheme.spacings.small,
                                    ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * A feed post's media, as the web app's feed shows it: an audio or video post's picture with its
 * length and watched mark, or the post's pictures, up to four with how many more.
 */
@Composable
private fun JrwiFeedMedia(
    post: JrwiItem,
    pictures: List<String>,
    onPicture: (JrwiPictures) -> Unit,
) {
    val thumbnail = post.thumbnail
    when {
        post.audio != null || (post.video != null && thumbnail != null) ->
            JrwiThumbnail(
                item = post,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(),
            )
        pictures.isNotEmpty() -> JrwiImageGrid(paths = pictures, onPicture = onPicture)
        thumbnail != null ->
            JrwiImage(
                path = thumbnail,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
    }
}

/**
 * Up to four of a post's pictures, as the web app's feed lays them out: one whole, two or four side
 * by side, or three with the first across the top. The fourth says how many more there are. A tap
 * opens them all full screen.
 */
@Composable
private fun JrwiImageGrid(paths: List<String>, onPicture: (JrwiPictures) -> Unit) {
    if (paths.size == 1) {
        JrwiPostPicture(
            path = paths[0],
            modifier =
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clickable {
                    onPicture(jrwiPictures(paths, 0))
                },
        )
        return
    }
    val rows =
        if (paths.size == 3) listOf(listOf(0), listOf(1, 2))
        else listOf(listOf(0, 1), listOf(2, 3).filter { it < paths.size })
    Column(verticalArrangement = Arrangement.spacedBy(GRID_GAP)) {
        rows
            .filter { it.isNotEmpty() }
            .forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(GRID_GAP)) {
                    row.forEach { index ->
                        // One across the top is twice as wide as it's tall
                        val ratio = if (row.size == 1) 2f else 1f
                        JrwiGridPicture(
                            paths = paths,
                            index = index,
                            onPicture = onPicture,
                            modifier = Modifier.weight(1f).aspectRatio(ratio),
                        )
                    }
                }
            }
    }
}

/** One picture of the grid; the last says how many more there are. */
@Composable
private fun JrwiGridPicture(
    paths: List<String>,
    index: Int,
    onPicture: (JrwiPictures) -> Unit,
    modifier: Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clickable { onPicture(jrwiPictures(paths, index)) },
    ) {
        JrwiPostPicture(
            path = paths[index],
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        val more = paths.size - MAX_GRID
        if (index == MAX_GRID - 1 && more > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Text(
                    text = "+$more",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

private const val MAX_GRID = 4
private val GRID_GAP = 2.dp

/** The show and date of a feed post, and whether it's pinned and which version it is. */
@Composable
private fun JrwiFeedMeta(post: JrwiItem, showName: String?, modifier: Modifier = Modifier) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Text(
            text = listOfNotNull(showName, fullDate(post.date)).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = JrwiColors.Muted,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        if (post.pinned) JrwiTag(stringResource(CoreR.string.jrwi_pinned))
        versionLabel(post)?.let { JrwiTag(it) }
    }
}

/**
 * A short preview of a post's text, as the web app's feed has it, and "...Continue reading" to open
 * the rest in place, with its links.
 */
@Composable
private fun JrwiFeedText(post: JrwiItem, modifier: Modifier = Modifier) {
    val text = post.bodyText?.trim().orEmpty()
    if (text.isEmpty()) return
    var open by rememberSaveable(post.id) { mutableStateOf(false) }
    var cut by remember(post.id) { mutableStateOf(false) }
    if (open) {
        JrwiHtmlText(
            html = post.bodyHtml?.takeIf { it.isNotBlank() },
            text = text,
            modifier = modifier,
        )
        return
    }
    Column(modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = JrwiColors.BodyText,
            maxLines = PREVIEW_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { cut = it.hasVisualOverflow },
        )
        if (cut) {
            Text(
                text = stringResource(CoreR.string.jrwi_continue_reading),
                style = MaterialTheme.typography.labelLarge,
                color = JrwiColors.Accent,
                modifier =
                    Modifier.clickable { open = true }
                        .padding(vertical = MaterialTheme.spacings.small),
            )
        }
    }
}

private const val PREVIEW_LINES = 4

/**
 * A feed post's attachments and documents, the first few listed: pictures and PDFs open in the
 * picture viewer ([onShow]), the rest on the post's page.
 */
@Composable
private fun JrwiFeedFiles(post: JrwiItem, onClick: () -> Unit, onShow: (JrwiPostFile) -> Unit) {
    val files =
        (post.attachments.map { it.asPostFile("attachment") } +
                post.documents.map { it.asPostFile("document") })
            .distinctBy { it.url }
    if (files.isEmpty()) return
    Column {
        files.take(FEED_FILES).forEach { file ->
            JrwiLinkRow(
                icon =
                    jrwiFileIcon(
                        if (file.type == "other" && file.role == "document") "document"
                        else file.type
                    ),
                text = file.name,
                detail = file.size?.let { formatBytes(it) },
                onClick = { onShow(file) },
            )
        }
        if (files.size > FEED_FILES) {
            Text(
                text = stringResource(CoreR.string.jrwi_more_files, files.size - FEED_FILES),
                style = MaterialTheme.typography.labelLarge,
                color = JrwiColors.Accent,
                modifier =
                    Modifier.clickable(onClick = onClick)
                        .padding(
                            horizontal = MaterialTheme.spacings.medium,
                            vertical = MaterialTheme.spacings.small,
                        ),
            )
        }
    }
}

private const val FEED_FILES = 3

/** An outlined pill under a feed post, as the web app's: its likes, comments or a link. */
@Composable
private fun JrwiPill(icon: Int, text: String, onClick: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            Modifier.clip(JrwiPillShape)
                .border(1.dp, JrwiColors.Line, JrwiPillShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = JrwiColors.PillText,
            modifier = Modifier.size(16.dp),
        )
        Text(text = text, style = MaterialTheme.typography.labelLarge, color = JrwiColors.PillText)
    }
}

/**
 * One of a feed post's first comments, as the web app's feed shows them: the name in its tier's
 * colour with its badges, Pinned, how long ago and a link to it on the site, the start of the text
 * with "Read more" to open the rest, its likes, and its replies, which open under it.
 */
@Composable
private fun JrwiFeedComment(comment: JrwiComment, onOpen: (String) -> Unit) {
    var open by rememberSaveable(comment.id) { mutableStateOf(false) }
    var cut by remember(comment.id) { mutableStateOf(false) }
    var replies by rememberSaveable(comment.id) { mutableStateOf(false) }
    Column {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            modifier =
                Modifier.fillMaxWidth()
                    .padding(
                        horizontal = MaterialTheme.spacings.medium,
                        vertical = MaterialTheme.spacings.small,
                    ),
        ) {
            JrwiCommentAvatar(comment.author, 36.dp)
            Column(modifier = Modifier.weight(1f)) {
                JrwiCommentHeader(comment, onOpen)
                if (open) {
                    JrwiHtmlText(
                        html = comment.bodyHtml?.takeIf { it.isNotBlank() },
                        text = comment.bodyText,
                        style = MaterialTheme.typography.bodyMedium,
                        gap = JRWI_COMMENT_PARAGRAPH_GAP,
                    )
                } else {
                    Text(
                        text = comment.bodyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = JrwiColors.BodyText,
                        maxLines = COMMENT_LINES,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { cut = it.hasVisualOverflow },
                    )
                    if (cut) {
                        Text(
                            text = stringResource(CoreR.string.jrwi_read_more),
                            style = MaterialTheme.typography.labelLarge,
                            color = JrwiColors.Accent,
                            modifier = Modifier.clickable { open = true }.padding(vertical = 4.dp),
                        )
                    }
                }
                // The web feed's foot: likes, and the replies, which open under the comment
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    JrwiCommentCount(
                        icon = CoreR.drawable.ic_heart,
                        text = comment.likeCount?.takeIf { it > 0 }?.toString(),
                    )
                    val count = comment.replies.size
                    if (count > 0) {
                        JrwiCommentCount(
                            icon = CoreR.drawable.ic_message_square,
                            text = count.toString(),
                            action =
                                stringResource(
                                    if (replies) CoreR.string.jrwi_hide_replies
                                    else CoreR.string.jrwi_load_replies
                                ),
                            onClick = { replies = !replies },
                        )
                    }
                }
            }
        }
        if (replies) {
            comment.replies.flattenReplies(depth = 1).forEach { (reply, depth) ->
                JrwiCommentRow(comment = reply, depth = depth, onOpen = onOpen)
            }
        }
    }
}

private const val COMMENT_LINES = 3

/** A count under a comment in the feed, with what a tap does, as the web feed's foot. */
@Composable
private fun JrwiCommentCount(
    icon: Int,
    text: String?,
    action: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            Modifier.clip(JrwiShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(vertical = 4.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = JrwiColors.Muted,
            modifier = Modifier.size(14.dp),
        )
        text?.let {
            Text(text = it, style = MaterialTheme.typography.labelMedium, color = JrwiColors.Muted)
        }
        action?.let {
            Text(text = it, style = MaterialTheme.typography.labelMedium, color = JrwiColors.Accent)
        }
    }
}
