package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.jrwi.JrwiAuthor
import dev.jdtech.jellyfin.jrwi.JrwiBadge
import dev.jdtech.jellyfin.jrwi.JrwiComment
import dev.jdtech.jellyfin.presentation.components.TimeLinks
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.fullDate
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.map

/**
 * A comment's date as the site shows it, once: the archive reads replies' dates with the time in
 * twice ("2d 2d"), so a text that's the same thing twice over is shown halved.
 */
private fun shownOnce(text: String): String {
    val words = text.trim().split(WHITESPACE)
    if (words.size % 2 != 0) return text
    val half = words.size / 2
    return if (words.subList(0, half) == words.subList(half, words.size)) {
        words.subList(0, half).joinToString(" ")
    } else {
        text
    }
}

private val WHITESPACE = Regex("\\s+")

internal data class FlatComment(val comment: JrwiComment, val depth: Int)

/** The comments with their replies under each, as deep as they go, each ID once. */
internal fun List<JrwiComment>.withReplies(): List<FlatComment> =
    flattenReplies().distinctBy { it.comment.id }

internal fun List<JrwiComment>.flattenReplies(depth: Int = 0): List<FlatComment> = flatMap {
    listOf(FlatComment(it, depth)) + it.replies.flattenReplies(depth + 1)
}

/**
 * A comment as the site shows it: the name in its tier's colour, its badges, Pinned, how long ago,
 * and a link to it on the site.
 */
@Composable
internal fun JrwiCommentRow(
    comment: JrwiComment,
    depth: Int,
    onOpen: (String) -> Unit,
    times: TimeLinks? = null,
) {
    val author = comment.author
    val avatarSize = if (depth == 0) 36.dp else 28.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        modifier =
            Modifier.fillMaxWidth()
                .padding(
                    start = MaterialTheme.spacings.medium + (depth.coerceAtMost(3) * 24).dp,
                    end = MaterialTheme.spacings.medium,
                    top = MaterialTheme.spacings.small,
                    bottom = MaterialTheme.spacings.small,
                ),
    ) {
        JrwiCommentAvatar(author, avatarSize)
        Column(modifier = Modifier.weight(1f)) {
            JrwiCommentHeader(comment, onOpen)
            JrwiHtmlText(
                html = comment.bodyHtml?.takeIf { it.isNotBlank() },
                text = comment.bodyText,
                style = MaterialTheme.typography.bodyMedium,
                gap = JRWI_COMMENT_PARAGRAPH_GAP,
                times = times,
            )
            comment.likeCount
                ?.takeIf { it > 0 }
                ?.let { likes ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painterResource(CoreR.drawable.ic_heart),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = likes.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
        }
    }
}

/** A commenter's picture, or the name's first letter, as the site shows members without one. */
@Composable
internal fun JrwiCommentAvatar(author: JrwiAuthor, size: Dp) {
    if (author.avatar != null) {
        JrwiImage(path = author.avatar, modifier = Modifier.size(size).clip(CircleShape))
        return
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size).clip(CircleShape).background(JrwiColors.LineSoft),
    ) {
        Text(
            text = author.name.take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = JrwiColors.Text,
        )
    }
}

/**
 * Who wrote a comment, as the site shows it: the name in its tier's colour, the badges (tier,
 * months as a member, Verified), Pinned, how long ago, and a link to it on the site.
 */
@Composable
internal fun JrwiCommentHeader(comment: JrwiComment, onOpen: (String) -> Unit) {
    Row(verticalAlignment = Alignment.Top) {
        JrwiAuthorName(
            author = comment.author,
            pinned = comment.pinned,
            modifier = Modifier.weight(1f),
        )
        JrwiCommentAge(comment, Modifier.padding(start = MaterialTheme.spacings.small))
        comment.link?.let { link ->
            // Wider than it shows, for a finger
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier =
                    Modifier.size(width = 40.dp, height = 24.dp).clickable(role = Role.Button) {
                        onOpen(link)
                    },
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_external_link),
                    contentDescription = stringResource(CoreR.string.jrwi_open_comment),
                    tint = JrwiColors.Muted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * How long ago a comment was posted, as the web app shows it: worked out from its `date` ("today",
 * "4d", "2w", "5mo", "1y"), or else the site's own text. A long press shows the date, and what the
 * site showed, as the web app's tooltip does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiCommentAge(comment: JrwiComment, modifier: Modifier = Modifier) {
    val siteText = comment.dateText?.takeIf { it.isNotBlank() }?.let(::shownOnce)
    val age = commentAge(comment.date) ?: siteText ?: fullDate(comment.date) ?: return
    val date = fullDate(comment.date)
    val details =
        when {
            date != null && siteText != null ->
                stringResource(CoreR.string.jrwi_comment_date_site, date, siteText)
            else -> date
        }
    val text =
        @Composable {
            Text(
                text = age,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = modifier,
            )
        }
    if (details == null) {
        text()
        return
    }
    TooltipBox(
        positionProvider =
            TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(details) } },
        state = rememberTooltipState(),
        content = text,
    )
}

/**
 * How long ago [iso] was, in whole days as the web app counts them (by the day in UTC, as the
 * archive gives its dates): "today", then days, weeks, months of 30 days and years. Null without a
 * date.
 */
@Composable
private fun commentAge(iso: String?): String? {
    val day =
        try {
            iso?.let {
                OffsetDateTime.parse(it).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate()
            }
        } catch (_: Exception) {
            null
        } ?: return null
    val days = ChronoUnit.DAYS.between(day, LocalDate.now(ZoneOffset.UTC))
    return when {
        days < 1 -> stringResource(CoreR.string.jrwi_age_today)
        days < 7 -> stringResource(CoreR.string.jrwi_age_days, days)
        days < 30 -> stringResource(CoreR.string.jrwi_age_weeks, days / 7)
        days < 365 -> stringResource(CoreR.string.jrwi_age_months, days / 30)
        else -> stringResource(CoreR.string.jrwi_age_years, days / 365)
    }
}

/** A member's name in their tier's colour, with their badges and, for a comment, Pinned. */
@Composable
internal fun JrwiAuthorName(
    author: JrwiAuthor,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Text(
            text = author.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = cssColor(author.color) ?: JrwiColors.Text,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        author.badges.forEach { badge ->
            JrwiBadgeLabel(badge, Modifier.align(Alignment.CenterVertically))
        }
        if (pinned) {
            Text(
                text = stringResource(CoreR.string.jrwi_pinned),
                style = MaterialTheme.typography.labelSmall,
                color = JrwiColors.PillText,
                modifier =
                    Modifier.align(Alignment.CenterVertically)
                        .background(JrwiColors.Pill, JrwiLabelShape)
                        .padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}

/**
 * A badge next to a commenter's name, as the site shows it: the tier as its picture alone, others
 * outlined with their picture or emoji and their text.
 */
@Composable
private fun JrwiBadgeLabel(badge: JrwiBadge, modifier: Modifier = Modifier) {
    val image = badge.image
    val icon = badge.icon
    if (image != null && icon == null) {
        JrwiBadgeImage(image, badge.name, modifier.height(16.dp))
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            modifier
                .border(1.dp, JrwiColors.Line, JrwiLabelShape)
                .padding(horizontal = 8.dp, vertical = 1.dp),
    ) {
        when {
            image != null -> JrwiBadgeImage(image, null, Modifier.height(14.dp))
            icon != null -> Text(icon, style = MaterialTheme.typography.labelSmall)
        }
        badge.name?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = JrwiColors.BodyText,
            )
        }
    }
}

/** A badge's picture, as wide as it is for its height. */
@Composable
private fun JrwiBadgeImage(path: String, description: String?, modifier: Modifier) {
    AsyncImage(
        model = jrwiUrl(path),
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

// Labels and tags, as the web app's badges and chips
internal val JrwiLabelShape = RoundedCornerShape(6.dp)

/** A CSS colour as the site writes it, such as "rgb(247, 221, 210)" or "#f7ddd2"; else null. */
private fun cssColor(value: String?): Color? {
    val text = value?.trim()?.lowercase() ?: return null
    RGB_REGEX.matchEntire(text)?.let { match ->
        val channels = (1..3).map { match.groupValues[it].toFloatOrNull() ?: return null }
        val alpha = match.groupValues[4].toFloatOrNull() ?: 1f
        return Color(
            red = (channels[0] / 255f).coerceIn(0f, 1f),
            green = (channels[1] / 255f).coerceIn(0f, 1f),
            blue = (channels[2] / 255f).coerceIn(0f, 1f),
            alpha = alpha.coerceIn(0f, 1f),
        )
    }
    if (!text.startsWith("#")) return null
    val hex = text.removePrefix("#")
    val full = if (hex.length == 3) hex.map { "$it$it" }.joinToString("") else hex
    val rgb = full.takeIf { it.length == 6 }?.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or rgb)
}

private val RGB_REGEX =
    Regex("""rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*(?:,\s*([\d.]+)\s*)?\)""")
