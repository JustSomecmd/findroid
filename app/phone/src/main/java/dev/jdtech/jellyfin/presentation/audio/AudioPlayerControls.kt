package dev.jdtech.jellyfin.presentation.audio

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jdtech.jellyfin.audio.AudioSegment
import dev.jdtech.jellyfin.audio.AudioState
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import dev.jdtech.jellyfin.utils.chapterName
import kotlin.math.max
import kotlinx.coroutines.delay

/** The video player's words for skipping each kind of segment, SponsorBlock's or Jellyfin's. */
internal fun skipLabel(segment: AudioSegment): Int =
    when (segment.category ?: segment.type) {
        "sponsor" -> PlayerR.string.player_controls_skip_sponsor
        "selfpromo" -> PlayerR.string.player_controls_skip_selfpromo
        "interaction" -> PlayerR.string.player_controls_skip_interaction
        "intro" -> PlayerR.string.player_controls_skip_intro
        "outro" -> PlayerR.string.player_controls_skip_outro
        "preview" -> PlayerR.string.player_controls_skip_preview
        "music_offtopic" -> PlayerR.string.player_controls_skip_music_offtopic
        "filler" -> PlayerR.string.player_controls_skip_filler
        // Jellyfin's media segments
        "INTRO" -> PlayerR.string.player_controls_skip_intro
        "OUTRO" -> PlayerR.string.player_controls_skip_outro
        "RECAP" -> PlayerR.string.player_controls_skip_recap
        "COMMERCIAL" -> PlayerR.string.player_controls_skip_commercial
        "PREVIEW" -> PlayerR.string.player_controls_skip_preview
        else -> PlayerR.string.player_controls_skip_unknown
    }

/** The bar to seek along, with the time gone under its start and the time left under its end. */
// Slider's thumb and track slots take its state, which Material 3 still calls experimental
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeekBar(
    state: AudioState,
    showLength: Boolean,
    onToggleEnd: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val look = LocalPlayerLook.current
    // Where the finger has it while it's held, so the bar doesn't jump back meanwhile
    var held by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs
    Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Thin, with a small thumb, as Spotify's: in the text's colour, and the accent while
            // it's held
            val active = if (held != null) look.accent else look.text
            Slider(
                value = held ?: state.fraction(),
                onValueChange = { held = it },
                onValueChangeFinished = {
                    held?.let { onSeek((it * duration).toLong()) }
                    held = null
                },
                enabled = duration > 0,
                thumb = {
                    // Material's slot is as tall as the slider and puts what's in it at its top,
                    // while the track is centred: centred here too, it sits on the track's middle
                    Box(
                        modifier =
                            Modifier.fillMaxHeight()
                                .wrapContentHeight(Alignment.CenterVertically)
                                .size(if (held != null) THUMB_HELD else THUMB)
                                .clip(look.buttonShape)
                                .background(if (duration > 0) active else look.muted)
                    )
                },
                track = { sliderState ->
                    val range = sliderState.valueRange
                    val fraction =
                        ((sliderState.value - range.start) /
                                (range.endInclusive - range.start).coerceAtLeast(1e-6f))
                            .coerceIn(0f, 1f)
                    Box(
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(TRACK_HEIGHT)
                                .clip(look.buttonShape)
                                .background(look.track)
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxWidth(fraction).fillMaxHeight().background(active)
                        )
                    }
                },
                modifier = Modifier.height(SLIDER_HEIGHT),
            )
            // The name of the chapter under the finger, over the thumb, while it's held
            held?.let { fraction ->
                chapterName(state.chapters, (fraction * duration).toLong())?.let { name ->
                    ChapterNote(name = name, fraction = fraction)
                }
            }
        }
        val shownMs = held?.let { (it * duration).toLong() } ?: state.positionMs
        Row(modifier = Modifier.fillMaxWidth()) {
            val labelStyle = MaterialTheme.typography.labelSmall
            Text(text = formatDuration(shownMs / 1000.0), style = labelStyle, color = look.muted)
            Spacer(Modifier.weight(1f))
            Text(
                text =
                    if (duration <= 0) ""
                    else if (showLength) formatDuration(duration / 1000.0)
                    else
                        "−" +
                            formatDuration(
                                max(0L, duration - shownMs) / state.speed.toDouble() / 1000.0
                            ),
                style = labelStyle,
                color = look.muted,
                modifier = Modifier.clip(look.buttonShape).clickable(onClick = onToggleEnd),
            )
        }
    }
}

/**
 * The chapter's name in a small note over the seek bar, centred on where the thumb is ([fraction]
 * along it) and kept inside the bar's width, square or round as the look has it.
 */
@Composable
private fun ChapterNote(name: String, fraction: Float) {
    val look = LocalPlayerLook.current
    val inset = with(LocalDensity.current) { SLIDER_THUMB_INSET.roundToPx() }
    val gap = with(LocalDensity.current) { CHAPTER_NOTE_GAP.roundToPx() }
    Surface(
        shape = look.buttonShape,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        modifier =
            Modifier.layout { measurable, constraints ->
                val note = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val width = constraints.maxWidth
                val thumb = inset + (width - 2 * inset) * fraction
                val x = (thumb - note.width / 2f).toInt().coerceIn(0, maxOf(0, width - note.width))
                // Above the bar, over what's above it, without moving anything
                layout(0, 0) { note.placeRelative(x, -note.height - gap) }
            },
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

// How far in from the slider's ends its thumb's centre goes, and how far above it the note sits
private val SLIDER_THUMB_INSET = 6.dp
private val CHAPTER_NOTE_GAP = 4.dp

/**
 * Play or pause in the buttons' colour, square or round as the look has it, with a spinner while it
 * loads.
 */
@Composable
internal fun PlayPauseButton(state: AudioState, onClick: () -> Unit, size: Dp) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        enabled = !state.loading,
        shape = look.buttonShape,
        color = look.button,
        contentColor = look.onButton,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (state.loading || (state.buffering && !state.playing && !state.ended)) {
                CircularProgressIndicator(
                    color = look.onButton,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(size / 2),
                )
            } else {
                Icon(
                    painter =
                        painterResource(
                            if (state.playing) CoreR.drawable.ic_pause else CoreR.drawable.ic_play
                        ),
                    contentDescription =
                        stringResource(
                            if (state.playing) CoreR.string.jrwi_player_pause else CoreR.string.play
                        ),
                    modifier = Modifier.size(size / 2),
                )
            }
        }
    }
}

/**
 * A plain button in the row under the title, square or round as the look has it, with a thin edge:
 * the video's button, where Spotify has its plus.
 */
@Composable
internal fun OutlinedIconButton(icon: Int, contentDescription: String?, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        shape = look.buttonShape,
        color = Color.Transparent,
        contentColor = look.text,
        border = BorderStroke(1.5.dp, look.text),
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(icon),
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * A button at an end of the main row, as Spotify's shuffle and repeat: plain while off, in the
 * accent with a small mark under it while on.
 */
@Composable
private fun EndToggle(
    on: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val look = LocalPlayerLook.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier.clip(look.buttonShape)
                .clickable(onClick = onClick)
                .semantics { this.contentDescription = contentDescription }
                .widthIn(min = 56.dp)
                .padding(vertical = 6.dp, horizontal = 4.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides if (on) look.accent else look.text) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.height(28.dp)) {
                content()
            }
        }
        Box(
            modifier =
                Modifier.padding(top = 4.dp)
                    .size(4.dp)
                    .clip(look.buttonShape)
                    .background(if (on) look.accent else Color.Transparent)
        )
    }
}

/** The speed, at the row's left end: the gauge at 1×, and the speed itself otherwise. */
@Composable
internal fun SpeedToggle(speed: Float, onClick: () -> Unit) {
    EndToggle(
        on = speed != 1f,
        contentDescription = stringResource(CoreR.string.jrwi_player_speed),
        onClick = onClick,
    ) {
        if (speed == 1f) {
            Icon(painterResource(CoreR.drawable.ic_gauge), contentDescription = null)
        } else {
            Text(
                text = speedLabel(speed),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** The sleep timer, at the row's right end: the moon, or the time left on it once it's set. */
@Composable
internal fun SleepToggle(state: AudioState, onClick: () -> Unit) {
    val sleep = state.sleep
    val endsAt = sleep?.endsAtMs
    val now by rememberTicker(running = endsAt != null)
    EndToggle(
        on = sleep != null,
        contentDescription = stringResource(CoreR.string.jrwi_player_sleep),
        onClick = onClick,
    ) {
        if (endsAt != null) {
            Text(
                text = formatDuration(max(0L, endsAt - now) / 1000.0),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Icon(
                painterResource(
                    if (sleep != null) CoreR.drawable.ic_moon_filled else CoreR.drawable.ic_moon
                ),
                contentDescription = null,
            )
        }
    }
}

/**
 * A button in the speed sheet: [filled] in the accent for one that's on, or else tonal. Square for
 * JRWI audio, round for a TubeArchivist video.
 */
@Composable
internal fun PlayerButton(
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
) {
    val look = LocalPlayerLook.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = look.buttonShape,
        color = if (filled) look.button else look.tonal,
        contentColor = if (filled) look.onButton else look.onTonal,
        modifier = modifier.size(BUTTON_SIZE).alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = contentDescription)
        }
    }
}

/** A button in the quiet row at the bottom: muted, and in the accent while [on]. */
@Composable
internal fun QuietButton(
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    on: Boolean = false,
) {
    val look = LocalPlayerLook.current
    IconButton(onClick = onClick) {
        Icon(
            painterResource(icon),
            contentDescription = contentDescription,
            tint = if (on) look.accent else look.muted,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A round arrow with how many seconds it goes, turned the other way to go forward. */
@Composable
internal fun SeekIcon(seconds: Int, forward: Boolean, size: Dp = 24.dp) {
    val color = LocalPlayerLook.current.text
    Box(contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_rotate_ccw),
            contentDescription =
                stringResource(
                    if (forward) CoreR.string.jrwi_player_forward
                    else CoreR.string.jrwi_player_back,
                    seconds,
                ),
            tint = color,
            modifier = Modifier.size(size).graphicsLayer { if (forward) scaleX = -1f },
        )
        Text(
            text = seconds.toString(),
            color = color,
            fontSize = (size.value * 0.27f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** The phone's clock for counting down, read every second while [running]. */
@Composable
internal fun rememberTicker(running: Boolean) =
    produceState(SystemClock.elapsedRealtime(), running) {
        value = SystemClock.elapsedRealtime()
        while (running) {
            delay(TICK_MILLIS)
            value = SystemClock.elapsedRealtime()
        }
    }

/** How far through it is, from 0 to 1. */
internal fun AudioState.fraction(): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** What's left, in the time it takes at the speed it plays at. */
internal fun AudioState.leftAtSpeedMs(): Long =
    (max(0L, durationMs - positionMs) / speed.toDouble()).toLong()

/** Such as 1.25×. */
internal fun speedLabel(speed: Float): String =
    "%.2f".format(java.util.Locale.ROOT, speed).trimEnd('0').trimEnd('.') + "×"

private val BUTTON_SIZE = 48.dp
private const val DISABLED_ALPHA = 0.38f

// The seek bar, as thin as Spotify's, with a small thumb that grows while it's held
private val TRACK_HEIGHT = 4.dp
private val THUMB = 12.dp
private val THUMB_HELD = 16.dp
private val SLIDER_HEIGHT = 28.dp

private const val TICK_MILLIS = 1000L
