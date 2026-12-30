package dev.jdtech.jellyfin.presentation.audio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.audio.AudioState
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.SleepRewind
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.player.local.domain.SleepTimerControl
import dev.jdtech.jellyfin.player.local.domain.skipLabel
import dev.jdtech.jellyfin.presentation.jrwi.JRWI_BAR_HEIGHT
import dev.jdtech.jellyfin.presentation.player.LitIcon
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.player.PlayerIcon
import dev.jdtech.jellyfin.presentation.player.SidePanel
import dev.jdtech.jellyfin.presentation.player.SleepMark
import dev.jdtech.jellyfin.presentation.player.SleepPins
import dev.jdtech.jellyfin.presentation.player.holdsSleepPins
import dev.jdtech.jellyfin.presentation.player.icon
import dev.jdtech.jellyfin.presentation.player.rememberTicker
import dev.jdtech.jellyfin.presentation.player.speedLabel
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import dev.jdtech.jellyfin.settings.domain.PlayerButton
import dev.jdtech.jellyfin.utils.chapterName
import kotlin.math.max

/** The bar to seek along, with the time gone under its start and the time left under its end. */
// Slider's thumb and track slots take its state, which Material 3 still calls experimental
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeekBar(
    state: AudioState,
    sleep: SleepTimerControl,
    rewind: SleepRewind<*>,
    showLength: Boolean,
    onToggleEnd: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    val look = LocalPlayerLook.current
    // Where the finger has it while it's held, so the bar doesn't jump back meanwhile
    var held by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs
    val pins = remember(sleep, rewind) { SleepPins(sleep, rewind) }
    Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().holdsSleepPins(pins, SLIDER_THUMB_INSET)) {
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
            SleepMark(
                pins,
                inset = SLIDER_THUMB_INSET,
                modifier = Modifier.matchParentSize(),
                under = JRWI_BAR_HEIGHT,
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
 * Play or pause, coloured as the video player's: in the accent, a JRWI show's own, unless "Accent
 * colored controls" is off ([accented]). Square or round as the look has it, with a spinner while
 * it loads.
 */
@Composable
internal fun PlayPauseButton(
    state: AudioState,
    accented: Boolean,
    onClick: () -> Unit,
    size: Dp,
) {
    val look = LocalPlayerLook.current
    val content = if (accented) look.onAccent else look.text
    Surface(
        onClick = onClick,
        enabled = !state.loading,
        shape = look.buttonShape,
        color = look.playButton(accented),
        contentColor = content,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (state.loading || (state.buffering && !state.playing && !state.ended)) {
                CircularProgressIndicator(
                    color = content,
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
 * accent with a small mark under it while on, or with a [note] in the mark's place. It's as tall
 * either way, so nothing moves as it's turned on.
 */
@Composable
private fun EndToggle(
    on: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    note: String? = null,
    content: @Composable () -> Unit,
) {
    val look = LocalPlayerLook.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            // Not the round shape, which would cut the note's corners off
            Modifier.clip(look.pictureShape)
                .clickable(onClick = onClick)
                .semantics { this.contentDescription = contentDescription }
                .widthIn(min = 56.dp)
                .padding(start = 4.dp, top = 12.dp, end = 4.dp, bottom = 6.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides if (on) look.accent else look.text) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.height(28.dp)) {
                content()
            }
        }
        Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.height(14.dp)) {
            if (on && note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = look.accent,
                    maxLines = 1,
                    softWrap = false,
                    // A larger text of the phone's goes on under it, rather than being cut off
                    modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true),
                )
            } else if (on) {
                Box(
                    modifier =
                        Modifier.padding(top = 4.dp)
                            .size(4.dp)
                            .clip(look.buttonShape)
                            .background(look.accent)
                )
            }
        }
    }
}

/** The speed, at the row's left end: the gauge at 1×, and the speed itself otherwise. */
@Composable
internal fun SpeedToggle(speed: Float, onClick: () -> Unit) {
    EndToggle(
        on = speed != 1f,
        contentDescription = stringResource(PlayerR.string.player_playback_speed),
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

/**
 * The sleep timer, at the row's right end: the moon, filled in the accent once it's set, with the
 * time left under it.
 */
@Composable
internal fun SleepToggle(state: AudioState, onClick: () -> Unit) {
    val timer = state.sleep
    val now by rememberTicker(running = timer is SleepTimer.At)
    EndToggle(
        on = timer != null,
        contentDescription = stringResource(PlayerR.string.player_sleep_timer),
        onClick = onClick,
        note = (timer as? SleepTimer.At)?.let { formatDuration(it.millisLeft(now) / 1000.0) },
    ) {
        val icon = PlayerButton.SLEEP_TIMER.icon
        Icon(
            painterResource(if (timer != null) icon.on else icon.off),
            contentDescription = null,
        )
    }
}

/** A button in the quiet row at the bottom: muted, with its lit part in the accent while [on]. */
@Composable
internal fun QuietButton(
    icon: PlayerIcon,
    contentDescription: String?,
    onClick: () -> Unit,
    on: Boolean = false,
) {
    val look = LocalPlayerLook.current
    IconButton(onClick = onClick) {
        LitIcon(
            icon = icon,
            on = on,
            contentDescription = contentDescription,
            tint = look.muted,
            accent = look.accent,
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

/** How far through it is, from 0 to 1. */
internal fun AudioState.fraction(): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** What's left, in the time it takes at the speed it plays at. */
internal fun AudioState.leftAtSpeedMs(): Long =
    (max(0L, durationMs - positionMs) / speed.toDouble()).toLong()

// The seek bar, as thin as Spotify's, with a small thumb that grows while it's held
private val TRACK_HEIGHT = 4.dp
private val THUMB = 12.dp
private val THUMB_HELD = 16.dp
private val SLIDER_HEIGHT = 28.dp

/**
 * Everything under the picture, as Spotify lays it out: the title on the left with the video's
 * button beside it, a thin bar, the buttons across the whole width, and a quieter row under them.
 * Closer together, or [compact], next to the transcript.
 */
@Composable
internal fun PlayerControls(
    state: AudioState,
    player: AudioPlayer,
    compact: Boolean,
    accentControls: Boolean,
    showLength: Boolean,
    onToggleEnd: () -> Unit,
    /** Null when there's no video to watch. */
    onWatchVideo: (() -> Unit)?,
    onOpenSpeed: () -> Unit,
    onOpenSleep: () -> Unit,
    panel: SidePanel?,
    onTogglePanel: (SidePanel) -> Unit,
    onOpenQueue: () -> Unit,
) {
    TitleRow(state, compact, onWatchVideo)
    if (state.error != null) {
        Text(
            text =
                state.error.takeIf { it.isNotBlank() }
                    ?: stringResource(CoreR.string.jrwi_player_error),
            color = MaterialTheme.colorScheme.error,
            modifier =
                Modifier.widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(top = MaterialTheme.spacings.small),
        )
    }
    Spacer(
        Modifier.height(
            if (compact) MaterialTheme.spacings.small else MaterialTheme.spacings.medium
        )
    )
    SeekBar(
        state = state,
        sleep = player.sleep,
        rewind = player.rewind,
        showLength = showLength,
        onToggleEnd = onToggleEnd,
        onSeek = player::seekTo,
    )
    // A segment, when the video player's settings ask for a button rather than skipping
    state.segment?.let { SkipSegmentButton(it, onClick = player::skipSegment) }
    Spacer(Modifier.height(if (compact) 4.dp else MaterialTheme.spacings.small))
    MainButtons(
        state = state,
        backSeconds = (player.backMs / 1000).toInt(),
        forwardSeconds = (player.forwardMs / 1000).toInt(),
        accentControls = accentControls,
        playSize = if (compact) 60.dp else 72.dp,
        onSpeed = onOpenSpeed,
        onBack = player::skipBack,
        onPlayPause = player::toggle,
        onForward = player::skipForward,
        onSleep = onOpenSleep,
    )
    Spacer(Modifier.height(if (compact) 0.dp else MaterialTheme.spacings.small))
    QuietRow(
        panels =
            listOfNotNull(
                SidePanel.TRANSCRIPT.takeIf { state.transcriptPostId != null },
                SidePanel.COMMENTS.takeIf { state.commentSource != null },
            ),
        open = panel,
        onTogglePanel = onTogglePanel,
        onOpenQueue = onOpenQueue,
        onNext = if (state.hasNext) player::skipToNext else null,
    )
}

/** The title and what it's from, with the button to its video at the end. */
@Composable
private fun TitleRow(state: AudioState, compact: Boolean, onWatchVideo: (() -> Unit)?) {
    val look = LocalPlayerLook.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.episode?.title.orEmpty(),
                style =
                    if (compact) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = look.text,
                maxLines = 1,
                // A long title scrolls by, as Spotify's do
                modifier = Modifier.basicMarquee(),
            )
            val subtitle =
                listOfNotNull(
                        state.subtitle,
                        if (state.fromPhone) stringResource(CoreR.string.jrwi_player_from_phone)
                        else null,
                    )
                    .joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = look.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onWatchVideo != null) {
            Spacer(Modifier.width(MaterialTheme.spacings.medium))
            OutlinedIconButton(
                icon = CoreR.drawable.ic_film,
                contentDescription = stringResource(CoreR.string.jrwi_player_watch_video),
                onClick = onWatchVideo,
            )
        }
    }
}

@Composable
private fun SkipSegmentButton(segment: FindroidSegment, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Button(
        onClick = onClick,
        shape = look.buttonShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = look.button,
                contentColor = look.onButton,
            ),
        modifier = Modifier.padding(top = MaterialTheme.spacings.small),
    ) {
        Text(stringResource(segment.skipLabel))
    }
}

/**
 * Play in the middle of the whole width, the speed and the sleep timer at the ends, where Spotify
 * has shuffle and repeat, lit up while they're set.
 */
@Composable
private fun MainButtons(
    state: AudioState,
    backSeconds: Int,
    forwardSeconds: Int,
    accentControls: Boolean,
    playSize: Dp,
    onSpeed: () -> Unit,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onForward: () -> Unit,
    onSleep: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        SpeedToggle(speed = state.speed, onClick = onSpeed)
        IconButton(onClick = onBack, modifier = Modifier.size(56.dp)) {
            SeekIcon(seconds = backSeconds, forward = false, size = 36.dp)
        }
        PlayPauseButton(
            state = state,
            accented = accentControls,
            onClick = onPlayPause,
            size = playSize,
        )
        IconButton(onClick = onForward, modifier = Modifier.size(56.dp)) {
            SeekIcon(seconds = forwardSeconds, forward = true, size = 36.dp)
        }
        SleepToggle(state = state, onClick = onSleep)
    }
}

/**
 * The quieter row under those, as Spotify's devices, share and queue: the transcript and the
 * comments on the left, of what has them ([panels]), the play queue and what's next on the right.
 */
@Composable
private fun QuietRow(
    panels: List<SidePanel>,
    open: SidePanel?,
    onTogglePanel: (SidePanel) -> Unit,
    onOpenQueue: () -> Unit,
    onNext: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        panels.forEach { panel ->
            val on = panel == open
            QuietButton(
                icon =
                    when (panel) {
                        SidePanel.TRANSCRIPT -> PlayerButton.TRANSCRIPT.icon
                        SidePanel.COMMENTS -> PlayerButton.COMMENTS.icon
                    },
                contentDescription =
                    stringResource(
                        when (panel) {
                            SidePanel.TRANSCRIPT ->
                                if (on) CoreR.string.jrwi_transcript_hide
                                else CoreR.string.jrwi_transcript_show
                            SidePanel.COMMENTS ->
                                if (on) CoreR.string.comments_hide else CoreR.string.comments_show
                        }
                    ),
                on = on,
                onClick = { onTogglePanel(panel) },
            )
        }
        Spacer(Modifier.weight(1f))
        QuietButton(
            icon = PlayerIcon(CoreR.drawable.ic_list_end),
            contentDescription = stringResource(CoreR.string.play_queue),
            onClick = onOpenQueue,
        )
        if (onNext != null) {
            QuietButton(
                icon = PlayerIcon(CoreR.drawable.ic_skip_forward),
                contentDescription = stringResource(CoreR.string.audio_player_next),
                onClick = onNext,
            )
        }
    }
}
