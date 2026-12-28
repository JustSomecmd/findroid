package dev.jdtech.jellyfin.presentation.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString

/** What a tap on a time in a text, such as 07:30 in a comment, does while something plays. */
@Immutable
class TimeLinks(
    /** How long what plays is, as a later time isn't one of it; 0 or less while it isn't known. */
    val lengthMs: Long,
    val onTap: (positionMs: Long) -> Unit,
)

/** This text with the times in it to tap, as [times] says, but for those in a link already. */
fun AnnotatedString.withTimeLinks(times: TimeLinks?, styles: TextLinkStyles): AnnotatedString {
    if (times == null) return this
    val plain = this
    return buildAnnotatedString {
        append(plain)
        timePattern.findAll(plain.text).forEach { match ->
            val positionMs = match.positionMs()
            val start = match.range.first
            val end = match.range.last + 1
            val within = times.lengthMs <= 0 || positionMs < times.lengthMs
            if (within && !plain.hasLinkAnnotations(start, end)) {
                val link = LinkAnnotation.Clickable("time", styles) { times.onTap(positionMs) }
                addLink(link, start, end)
            }
        }
    }
}

private fun MatchResult.positionMs(): Long {
    val (hours, minutes, minutesAlone, seconds) = destructured
    val allMinutes =
        if (minutesAlone.isNotEmpty()) minutesAlone.toLong()
        else hours.toLong() * 60 + minutes.toLong()
    return (allMinutes * 60 + seconds.toLong()) * 1000
}

// 7:30, 07:30, 90:15 or 1:02:03, but not the time of day in "7:30 pm"
private val timePattern =
    Regex(
        """(?<![0-9:])(?:([0-9]{1,2}):([0-5][0-9])|([0-9]{1,3})):([0-5][0-9])""" +
            """(?!:?[0-9])(?!\s?[AaPp]\.?[Mm]\b)"""
    )
