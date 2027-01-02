package dev.jdtech.jellyfin.presentation.jrwi

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.jrwi.JrwiFoundComment
import dev.jdtech.jellyfin.jrwi.JrwiFoundEpisode
import dev.jdtech.jellyfin.jrwi.JrwiFoundLine
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.jrwiClickable
import dev.jdtech.jellyfin.search.TextPiece

/**
 * An episode whose transcript has what was searched for: its picture and title, which open its
 * page, and under them its best lines, or every one once [allLines] are asked for. A line plays
 * from there.
 */
@Composable
internal fun JrwiFoundEpisodeCard(
    found: JrwiFoundEpisode,
    allLines: List<JrwiFoundLine>?,
    showName: String?,
    onOpen: () -> Unit,
    onLine: (JrwiFoundLine) -> Unit,
    onToggleLines: () -> Unit,
) {
    val colors = rememberJrwiShowColors()
    val speaker = jrwiPlayerAccent(colors.accent(found.item.show), on = JrwiColors.Card)
    Column(modifier = Modifier.fillMaxWidth().clip(JrwiShape).background(JrwiColors.Card)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier.fillMaxWidth()
                    .jrwiClickable(found.item, showName, onClick = onOpen)
                    .padding(12.dp),
        ) {
            JrwiThumbnail(item = found.item, modifier = Modifier.width(104.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = found.item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                itemDetails(found.item, showName)?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = JrwiColors.Muted,
                    )
                }
            }
        }
        (allLines ?: found.hits).forEach { line ->
            HorizontalDivider(color = JrwiColors.LineSoft)
            FoundLineRow(line = line, speaker = speaker, onClick = { onLine(line) })
        }
        val more = found.count - found.hits.size
        if (more > 0) {
            HorizontalDivider(color = JrwiColors.LineSoft)
            Text(
                text =
                    if (allLines != null) stringResource(CoreR.string.jrwi_fewer_lines)
                    else pluralStringResource(CoreR.plurals.jrwi_more_lines, more, more),
                style = MaterialTheme.typography.labelLarge,
                color = JrwiColors.Accent,
                modifier =
                    Modifier.fillMaxWidth()
                        .clickable(role = Role.Button, onClick = onToggleLines)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
            )
        }
    }
}

/** When it's said, who says it in the show's own colour, and the words around what was found. */
@Composable
private fun FoundLineRow(line: JrwiFoundLine, speaker: Color, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clickable(
                    onClickLabel =
                        stringResource(CoreR.string.jrwi_transcript_play_from).takeIf {
                            line.start != null
                        },
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = line.start?.let { DateUtils.formatElapsedTime(it.toLong()) }.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = JrwiColors.Muted,
            modifier = Modifier.width(52.dp).padding(top = 1.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            line.speaker?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = speaker,
                )
            }
            Text(text = markedText(line), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * A comment that has what was searched for, with what it answers and the post it's on. It opens
 * that post's page at the comment.
 */
@Composable
internal fun JrwiFoundCommentCard(
    found: JrwiFoundComment,
    showName: String?,
    onClick: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier =
            Modifier.fillMaxWidth()
                .clip(JrwiShape)
                .background(JrwiColors.Card)
                .clickable(onClick = onClick)
                .padding(12.dp),
    ) {
        JrwiCommentAvatar(found.comment.author, 36.dp)
        Column(modifier = Modifier.weight(1f)) {
            JrwiCommentHeader(found.comment, onOpenLink)
            found.replyTo?.let {
                Text(
                    text = stringResource(CoreR.string.jrwi_reply_to, it.author.name, it.text),
                    style = MaterialTheme.typography.bodySmall,
                    color = JrwiColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(text = markedText(found), style = MaterialTheme.typography.bodyMedium)
            JrwiCommentLikes(found.comment.likeCount)
            Text(
                text =
                    listOfNotNull(found.post.title, showName).joinToString(" · ").let {
                        stringResource(CoreR.string.jrwi_comment_on, it)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = JrwiColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** The piece's text with what was searched for in the yellow, and bold. */
@Composable
private fun markedText(piece: TextPiece): AnnotatedString =
    remember(piece) {
        buildAnnotatedString {
            var at = 0
            for (range in piece.ranges) {
                // Marks that overlap would be written twice
                if (range.first < at) continue
                append(piece.text, at, range.first)
                withStyle(SpanStyle(JrwiColors.Accent, fontWeight = FontWeight.Bold)) {
                    append(piece.text, range.first, range.last + 1)
                }
                at = range.last + 1
            }
            append(piece.text, at, piece.text.length)
        }
    }
