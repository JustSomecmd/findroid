package dev.jdtech.jellyfin.presentation.jrwi

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.jrwi.JrwiCheckRun
import dev.jdtech.jellyfin.jrwi.JrwiStatus
import dev.jdtech.jellyfin.presentation.theme.spacings
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * What the archiver is doing, laid out as the cards around it: whether it's checking or waiting,
 * the check under way and the work in the background each in a tile of its own, with bars for how
 * far they've got and for the post being worked on, and the checks' times as the stats cards'
 * lines. [lastRun] is the last finished check from the archive's stats, for what it saved.
 */
@Composable
internal fun JrwiStatusCard(
    status: JrwiStatus,
    lastRun: JrwiCheckRun? = null,
    /** The archiver's admin page, at the card's top right. */
    linkUrl: String? = null,
) {
    JrwiStatsCard(
        title = stringResource(CoreR.string.jrwi_stats_status),
        action = linkUrl?.let { url -> { JrwiCardLinkButton(url) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            JrwiStatePill(running = status.running)
            if (status.running) {
                val progress = status.progress
                val total = progress?.total ?: 0
                val done = progress?.done ?: 0
                JrwiWorkTile(
                    title = status.phase?.takeIf { it.isNotBlank() },
                    count = workCount(progress?.unit, done, total),
                    // With the file that's downloading now as part of the one being worked on
                    overall =
                        if (total > 0) (done + (progress?.current ?: 0.0)).toFloat() / total
                        else null,
                    detail = status.detail,
                    current = progress?.current,
                )
            }
            // Work in the background, such as timing transcripts (v0.23): not a check, and since
            // the archiver's 0.13.0 alongside one, under it, as the admin page has it
            status.background?.let { background ->
                val progress = background.progress
                val total = progress?.total ?: 0
                val done = progress?.done ?: 0
                JrwiWorkTile(
                    title = background.phase?.takeIf { it.isNotBlank() },
                    count = workCount(progress?.unit, done, total),
                    overall = if (total > 0) done.toFloat() / total else null,
                    detail = background.detail,
                    current = progress?.current,
                )
            }
            if (status.loginOk == false) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_alert_circle),
                        contentDescription = null,
                        tint = JrwiColors.Bad,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(CoreR.string.jrwi_login_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = JrwiColors.Bad,
                    )
                }
            }
            HorizontalDivider(color = JrwiPurple.Line, modifier = Modifier.padding(top = 4.dp))
            JrwiCheckTimes(status, lastRun)
        }
    }
}

/** Checking, with the site's green dot, or waiting for the next check, as a pill. */
@Composable
private fun JrwiStatePill(running: Boolean) {
    Surface(shape = JrwiPillShape, color = JrwiPurple.Input, contentColor = JrwiColors.Text) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Box(
                Modifier.size(8.dp)
                    .clip(CircleShape)
                    .background(if (running) JrwiColors.Ok else JrwiPurple.Muted)
            )
            Text(
                text =
                    stringResource(
                        if (running) CoreR.string.jrwi_status_checking
                        else CoreR.string.jrwi_status_idle
                    ),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** "Post 3 of 12", as the web app counts, for the one being worked on. */
@Composable
private fun workCount(unit: String?, done: Int, total: Int): String? {
    if (total <= 0) return null
    val number = (done + 1).coerceAtMost(total)
    return when (unit) {
        "post" -> stringResource(CoreR.string.jrwi_count_post, number, total)
        "episode" -> stringResource(CoreR.string.jrwi_count_episode, number, total)
        "page" -> stringResource(CoreR.string.jrwi_count_page, number, total)
        else -> stringResource(CoreR.string.jrwi_count, number, total)
    }
}

/**
 * Work under way, in a tile of its own: what it is and which of how many, a bar for how far it has
 * got ([overall], or moving when it can't say), then the post it's on, what it's doing to it, and a
 * thin bar for how far that has got, from [current] or the percentage in the archiver's [detail].
 */
@Composable
private fun JrwiWorkTile(
    title: String?,
    count: String?,
    overall: Float?,
    detail: String?,
    current: Double?,
) {
    Surface(
        shape = JrwiShape,
        color = JrwiPurple.Sheet,
        contentColor = JrwiColors.Text,
        border = BorderStroke(1.dp, JrwiPurple.Line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(MaterialTheme.spacings.medium),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                count?.let {
                    Spacer(Modifier.width(MaterialTheme.spacings.small))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = JrwiPurple.Muted,
                    )
                }
            }
            if (overall != null) {
                JrwiStatsBar(fraction = overall)
            } else {
                LinearProgressIndicator(
                    color = JrwiPurple.Accent,
                    trackColor = JrwiPurple.Input,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(JrwiPillShape),
                )
            }
            val parts = remember(detail) { detail?.let { workDetail(it) } }
            if (parts != null) {
                parts.subject?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = parts.action,
                        style = MaterialTheme.typography.bodySmall,
                        color = JrwiPurple.Muted,
                        modifier = Modifier.weight(1f),
                    )
                    parts.size?.let {
                        Spacer(Modifier.width(MaterialTheme.spacings.small))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = JrwiPurple.Muted,
                        )
                    }
                }
                (current?.toFloat() ?: parts.fraction)?.let {
                    JrwiStatsBar(fraction = it, height = 4.dp)
                }
            }
        }
    }
}

/**
 * The archiver's detail taken apart: the post it's on ([subject]), what it's doing to it
 * ([action]), and how far that has got as a [fraction] with the [size] it's out of, from "Through
 * the Fire | Riptide #136 · downloading the video, 42% of ~4.1 GB". Its wording can change between
 * versions, so what doesn't fit stays as it is in [action].
 */
private data class WorkDetail(
    val subject: String?,
    val action: String,
    val fraction: Float?,
    val size: String?,
)

private fun workDetail(detail: String): WorkDetail? {
    val text = detail.trim().takeIf { it.isNotEmpty() } ?: return null
    val split = text.indexOf(" · ")
    val subject = if (split > 0) text.substring(0, split).trim() else null
    val rest = if (split > 0) text.substring(split + 3).trim() else text
    val match = PERCENT_AT_END.find(rest)
    val percent = match?.groupValues?.get(2)?.replace(',', '.')?.toFloatOrNull()
    val action =
        (if (match != null && percent != null) match.groupValues[1] else rest)
            .trim()
            .trimEnd(',', ':')
            .replaceFirstChar { it.uppercase() }
    return WorkDetail(
        subject = subject,
        action = action,
        fraction = percent?.let { it / 100f },
        size = match?.groupValues?.get(3)?.takeIf { it.isNotBlank() && percent != null },
    )
}

// "downloading the video, 42% of ~4.1 GB" or "hearing, 42%"
private val PERCENT_AT_END = Regex("""^(.*?)[,:]?\s*(\d{1,3}(?:[.,]\d+)?)\s?%(?:\s+of\s+(.+))?$""")

/**
 * When the running check started, when the last one ran, how long it took, how it went and what it
 * saved, and when the next one is, as the stats cards' lines: what it is on the left with how long
 * ago or how soon under it, and the time of day on the right, the phone's way, kept up to date
 * while shown.
 */
@Composable
private fun JrwiCheckTimes(status: JrwiStatus, lastRun: JrwiCheckRun?) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Only while the page is on screen, and up to date as soon as it's back
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(CLOCK_TICK_MILLIS)
            }
        }
    }
    Column {
        val started = epochMillis(status.lastCheckStarted)
        if (status.running && started != null) {
            JrwiTimeLine(
                label = stringResource(CoreR.string.jrwi_check_started_at),
                time = clockTime(context, started, now),
                detail = relativeTime(context, started, now),
            )
        }
        // The last check that finished: while one runs, the status's start is the running one's
        val run = lastRun?.takeIf { it.finished != null }
        val lastStart = if (status.running) epochMillis(run?.started) else started
        val lastEnd =
            if (status.running) epochMillis(run?.finished)
            else epochMillis(status.lastCheckFinished)
        if (lastEnd != null) {
            val took =
                lastStart?.takeIf { it <= lastEnd }?.let { durationText(context, lastEnd - it) }
            // The stats' run, when it's this one
            val sameRun = run?.takeIf {
                epochMillis(it.finished)?.let { end -> abs(end - lastEnd) < SAME_RUN_MILLIS } ==
                    true
            }
            val result = if (status.running) run?.result else status.lastResult ?: run?.result
            val message =
                (if (status.running) run?.message else status.message)?.takeIf { it.isNotBlank() }
            val outcome =
                listOfNotNull(
                    result?.let { checkResultText(context, it) },
                    sameRun?.let {
                        context.resources.getQuantityString(
                            CoreR.plurals.jrwi_check_new_posts,
                            it.newItems,
                            it.newItems,
                        )
                    },
                    sameRun?.let {
                        context.resources.getQuantityString(
                            CoreR.plurals.jrwi_check_saved,
                            it.archived,
                            it.archived,
                        )
                    },
                    message,
                )
            JrwiTimeLine(
                label = stringResource(CoreR.string.jrwi_check_last),
                time = clockTime(context, lastEnd, now),
                detail =
                    listOfNotNull(
                            relativeTime(context, lastEnd, now),
                            took?.let { stringResource(CoreR.string.jrwi_check_took, it) },
                        )
                        .joinToString(" · "),
                outcome = outcome.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                failed = result in FAILED_RESULTS,
            )
        }
        val next = epochMillis(status.nextCheck)
        JrwiTimeLine(
            label = stringResource(CoreR.string.jrwi_check_next),
            time = next?.let { clockTime(context, it, now) },
            detail =
                if (next != null) relativeTime(context, next, now)
                else stringResource(CoreR.string.jrwi_next_check_manual),
        )
    }
}

/**
 * One of the checks' times, as the stats cards' lines: what it is with how long ago or how soon
 * under it, the time of day on the right, and how it went on a line of its own, in red when it
 * [failed].
 */
@Composable
private fun JrwiTimeLine(
    label: String,
    time: String?,
    detail: String,
    outcome: String? = null,
    failed: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            outcome?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (failed) JrwiColors.Bad else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        time?.let {
            Spacer(Modifier.width(MaterialTheme.spacings.small))
            Text(
                text = it,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

// The checks that didn't go as they should
private val FAILED_RESULTS = setOf("login_failed", "blocked", "error")

private fun epochMillis(iso: String?): Long? =
    try {
        iso?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    } catch (_: Exception) {
        null
    }

/** The time of day, the phone's way (24 hours or not), with the day too when it's not today. */
private fun clockTime(context: Context, millis: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val flags =
        if (day == today) DateUtils.FORMAT_SHOW_TIME
        else
            DateUtils.FORMAT_SHOW_TIME or
                DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_WEEKDAY or
                DateUtils.FORMAT_ABBREV_WEEKDAY or
                DateUtils.FORMAT_ABBREV_MONTH
    return DateUtils.formatDateTime(context, millis, flags)
}

/** "in 3 hours", "24 minutes ago", or for under a minute either way, now. */
private fun relativeTime(context: Context, millis: Long, now: Long): String =
    when {
        abs(millis - now) < DateUtils.MINUTE_IN_MILLIS ->
            context.getString(
                if (millis >= now) CoreR.string.jrwi_any_moment else CoreR.string.jrwi_just_now
            )
        else ->
            DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS)
                .toString()
                .replaceFirstChar { it.lowercase() }
    }

/** How long a check took: "1 h 5 min", "4 min 12 s" or "12 s". */
private fun durationText(context: Context, millis: Long): String {
    val seconds = millis / 1000
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        hours > 0 -> context.getString(CoreR.string.jrwi_duration_h_min, hours, minutes)
        minutes > 0 -> context.getString(CoreR.string.jrwi_duration_min_s, minutes, seconds % 60)
        else -> context.getString(CoreR.string.jrwi_duration_s, seconds)
    }
}

/** How a check ended, in words: ok, login_failed, blocked, error or stopped. */
private fun checkResultText(context: Context, result: String): String =
    when (result) {
        "ok" -> context.getString(CoreR.string.jrwi_result_ok)
        "login_failed" -> context.getString(CoreR.string.jrwi_result_login_failed)
        "blocked" -> context.getString(CoreR.string.jrwi_result_blocked)
        "error" -> context.getString(CoreR.string.jrwi_result_error)
        "stopped" -> context.getString(CoreR.string.jrwi_result_stopped)
        "running" -> context.getString(CoreR.string.jrwi_result_running)
        else -> result.replace('_', ' ')
    }

// How often the times' "ago" and "in" move on while shown
private const val CLOCK_TICK_MILLIS = 30_000L

// The stats' run and the status's last check are the same one when they ended this close together
private const val SAME_RUN_MILLIS = 5_000L
