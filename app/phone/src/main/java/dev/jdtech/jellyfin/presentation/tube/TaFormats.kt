package dev.jdtech.jellyfin.presentation.tube

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.core.R as CoreR
import java.text.NumberFormat
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.round
import kotlinx.coroutines.delay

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

/** A server's date, which some of TubeArchivist's videos have without a time or a time zone. */
internal fun parseDate(iso: String?): OffsetDateTime? {
    if (iso == null) return null
    return try {
        OffsetDateTime.parse(iso)
    } catch (_: DateTimeParseException) {
        try {
            LocalDate.parse(iso.take(DATE_LENGTH)).atStartOfDay().atOffset(ZoneOffset.UTC)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

// "2026-12-31"
private const val DATE_LENGTH = 10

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

/** "18 Nov 2026, 18:04", the phone's way. */
fun fullTime(context: Context, millis: Long): String =
    DateUtils.formatDateTime(
        context,
        millis,
        DateUtils.FORMAT_SHOW_DATE or
            DateUtils.FORMAT_SHOW_TIME or
            DateUtils.FORMAT_SHOW_YEAR or
            DateUtils.FORMAT_ABBREV_MONTH,
    )

/** A size on the phone, as the phone's own settings and files app have it: 4.3 GB. */
fun Context.phoneSize(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

/** A size as the JRWI archiver writes it, in steps of 1024: 1536 as 1.5 KB. */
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

/** A date TubeArchivist sends, in the phone's format, or as it is when it can't be read. */
fun formatTaDate(value: String?): String? = value?.let { fullDate(it) ?: it }
