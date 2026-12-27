package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.jrwi.JrwiTranscript
import dev.jdtech.jellyfin.jrwi.JrwiTranscriptLine
import dev.jdtech.jellyfin.jrwi.JrwiTranscriptPart
import dev.jdtech.jellyfin.jrwi.JrwiTranscriptTimes
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.presentation.player.LocalPlayerLook
import dev.jdtech.jellyfin.presentation.player.PlayerLook
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay

/**
 * How the lines are drawn, from the player's look: [name] for the speakers and [button] for the way
 * back to the line being spoken, both in the show's accent; [turn], its main colour, behind the
 * turn being said; [text] and [muted] for what's said and the notes, and in that turn [said] for
 * the part being said and [rest] for the others.
 */
@Immutable
private class TranscriptLook(look: PlayerLook) {
    val turn: Color = look.turn
    // On the turn's colour, which is lighter than the panel
    val name: Color = look.accent.readableOn(look.turn)
    val button: Color = look.accent
    val onButton: Color = look.onAccent
    val text: Color = JrwiColors.BodyText
    val said: Color = JrwiColors.Text
    val rest: Color = JrwiQuietText
    val muted: Color = JrwiColors.Muted
    val turnShape: Shape = look.pictureShape
    val buttonShape: Shape = look.buttonShape
}

/** The rest of a turn while a part of it is being said, and the time and the notes in it. */
internal val JrwiQuietText = JrwiColors.BodyText.copy(alpha = 0.62f)

/** What there is to show of an episode's transcript. */
private sealed interface TranscriptLoad {
    data object Loading : TranscriptLoad

    data object None : TranscriptLoad

    data object Failed : TranscriptLoad

    @Immutable data class Shown(val transcript: JrwiTranscript) : TranscriptLoad
}

/**
 * An episode's transcript as the web app shows it under its player (v0.23): each speaker's turn
 * with the name in the show's accent, notes on their own in muted italics, and the line being
 * spoken on the show's main colour, kept a third of the way down. In a long turn the part being
 * said stands out (v0.42), and one taller than half the list goes along with its parts. Scrolling
 * the lines stops them following until "Back to the line being spoken"; a tap on a line, or on a
 * part of one, plays from there. [positionMs] is read four times a second while the page is on
 * screen, in the timeline of the post [postId], which the lines are timed in.
 */
@Composable
fun JrwiTranscriptLines(
    postId: Long,
    transcripts: JrwiTranscripts,
    positionMs: () -> Long,
    onPlayFrom: (positionMs: Long) -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    contentPadding: PaddingValues = PaddingValues(MaterialTheme.spacings.small),
) {
    val player = LocalPlayerLook.current
    val look = remember(player) { TranscriptLook(player) }
    var attempt by remember(postId) { mutableIntStateOf(0) }
    val load by
        produceState<TranscriptLoad>(TranscriptLoad.Loading, postId, attempt) {
            value = TranscriptLoad.Loading
            value =
                try {
                    transcripts.get(postId)?.let { TranscriptLoad.Shown(it) } ?: TranscriptLoad.None
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    TranscriptLoad.Failed
                }
        }
    Box(modifier = modifier) {
        when (val shown = load) {
            TranscriptLoad.Loading ->
                Message(stringResource(CoreR.string.jrwi_transcript_loading), look) {
                    CircularProgressIndicator(
                        color = look.button,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp),
                    )
                }
            TranscriptLoad.None -> Message(stringResource(CoreR.string.jrwi_transcript_none), look)
            TranscriptLoad.Failed ->
                Message(stringResource(CoreR.string.jrwi_transcript_failed), look) {
                    TextButton(onClick = { attempt++ }) {
                        Text(stringResource(CoreR.string.retry), color = look.button)
                    }
                }
            is TranscriptLoad.Shown ->
                TranscriptList(
                    transcript = shown.transcript,
                    positionMs = positionMs,
                    onPlayFrom = onPlayFrom,
                    textStyle = textStyle,
                    contentPadding = contentPadding,
                    look = look,
                )
        }
    }
}

@Composable
private fun Message(
    text: String,
    look: TranscriptLook,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement =
            Arrangement.spacedBy(MaterialTheme.spacings.small, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(MaterialTheme.spacings.medium),
    ) {
        extra?.invoke()
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = look.muted)
    }
}

@Composable
private fun TranscriptList(
    transcript: JrwiTranscript,
    positionMs: () -> Long,
    onPlayFrom: (Long) -> Unit,
    textStyle: TextStyle,
    contentPadding: PaddingValues,
    look: TranscriptLook,
) {
    val times = remember(transcript) { JrwiTranscriptTimes(transcript) }
    val lines = transcript.lines
    val listState = rememberLazyListState()
    var current by remember(transcript) { mutableIntStateOf(-1) }
    // The part of that line, or -1 for a line that has none
    var part by remember(transcript) { mutableIntStateOf(-1) }
    // How the long turns' text lies on the screen, by their place in the list, to find a part in it
    val laidOut = remember(transcript) { mutableMapOf<Int, LaidOutLine>() }
    var follow by remember(transcript) { mutableStateOf(true) }
    // Whether the list was brought to the line yet, which the first time is done without moving
    var placed by remember(transcript) { mutableStateOf(false) }
    val position by rememberUpdatedState(positionMs)

    // The line and the part being said, only while the page is on screen
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(times, lifecycle) {
        if (!times.any) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val seconds = position() / 1000.0
                val line = times.lineAt(seconds)
                current = line
                part = lines.getOrNull(line)?.let { times.partAt(it, seconds) } ?: -1
                delay(POSITION_EVERY_MS)
            }
        }
    }
    // Scrolling the lines by hand stops them following along
    LaunchedEffect(listState, times) {
        if (!times.any) return@LaunchedEffect
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) follow = false
        }
    }
    LaunchedEffect(current, part, follow) {
        if (!follow || current < 0) return@LaunchedEffect
        listState.bringToThird(current, animate = placed) {
            laidOut[current]?.topOf(part) ?: 0
        }
        placed = true
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!transcript.aligned) {
            Text(
                text = stringResource(CoreR.string.jrwi_transcript_untimed),
                style = MaterialTheme.typography.bodySmall,
                color = look.muted,
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacings.medium,
                        vertical = MaterialTheme.spacings.small,
                    ),
            )
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(lines, contentType = { _, line -> line.speaker == null }) { index, line
                    ->
                    TranscriptLine(
                        line = line,
                        timed = transcript.aligned && line.start != null,
                        untimed = transcript.aligned && line.start == null,
                        now = index == current,
                        part = if (index == current) part else -1,
                        laidOut =
                            if (line.parts.isEmpty()) null
                            else {
                                remember(laidOut, line) {
                                    laidOut.getOrPut(index) { LaidOutLine(line) }
                                }
                            },
                        textStyle = textStyle,
                        look = look,
                        onPlayFrom = { start ->
                            follow = true
                            onPlayFrom((start * 1000).toLong())
                        },
                    )
                }
            }
            // The one of its own, not the column's around the list
            androidx.compose.animation.AnimatedVisibility(
                visible = !follow && times.any,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier =
                    Modifier.align(Alignment.BottomEnd).padding(MaterialTheme.spacings.small),
            ) {
                Button(
                    onClick = { follow = true },
                    shape = look.buttonShape,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = look.button,
                            contentColor = look.onButton,
                        ),
                ) {
                    Text(stringResource(CoreR.string.jrwi_transcript_follow))
                }
            }
        }
    }
}

/**
 * Where a long turn's parts are on the screen. Written as its text is laid out and only read when
 * the list moves or a tap lands, so nothing is drawn again for it.
 */
private class LaidOutLine(line: JrwiTranscriptLine) {
    val parts: List<JrwiTranscriptPart> = JrwiTranscriptTimes.parts(line)

    // How long the speaker's name is, which stands before the line's own text
    private val before = speakerPrefix(line).length
    var layout: TextLayoutResult? = null
    var whole: LayoutCoordinates? = null
    var text: LayoutCoordinates? = null

    /** Where the text begins in the line, under the time it's said at. */
    private fun textPlace(): Offset? {
        val whole = whole?.takeIf { it.isAttached } ?: return null
        return whole.localPositionOf(text?.takeIf { it.isAttached } ?: return null, Offset.Zero)
    }

    /** How far down the line [part] begins, in pixels: 0 for the first. */
    fun topOf(part: Int): Int {
        val layout = layout ?: return 0
        val from = parts.getOrNull(part)?.from?.takeIf { it > 0 } ?: return 0
        val offset = (before + from).coerceAtMost(layout.layoutInput.text.length)
        val top = textPlace()?.y ?: return 0
        return (top + layout.getLineTop(layout.getLineForOffset(offset))).toInt()
    }

    /** The part drawn at [place] in the line, or null before the text is laid out. */
    fun partAt(place: Offset): JrwiTranscriptPart? {
        val layout = layout ?: return null
        val inText = place - (textPlace() ?: return null)
        // The time over the name belongs to the start of the turn
        if (inText.y < 0f) return parts.firstOrNull()
        val offset = layout.getOffsetForPosition(inText) - before
        return parts.lastOrNull { it.from <= offset } ?: parts.firstOrNull()
    }
}

/** What stands before a line's own text: the speaker's name, unless it's a note of its own. */
private fun speakerPrefix(line: JrwiTranscriptLine): String = line.speaker?.let { "$it " }.orEmpty()

/**
 * A line's text, with its [part] standing out from the rest of it while it's being said ([now]), or
 * all alike for -1.
 */
private fun lineText(
    line: JrwiTranscriptLine,
    parts: List<JrwiTranscriptPart>,
    now: Boolean,
    part: Int,
    look: TranscriptLook,
): AnnotatedString = buildAnnotatedString {
    val prefix = speakerPrefix(line)
    if (line.speaker != null) {
        withStyle(SpanStyle(color = look.name, fontWeight = FontWeight.Bold)) { append(prefix) }
        append(line.text)
    } else {
        val color = if (now) look.rest else look.muted
        withStyle(SpanStyle(color = color, fontStyle = FontStyle.Italic)) { append(line.text) }
    }
    val said = parts.getOrNull(part) ?: return@buildAnnotatedString
    val end = parts.getOrNull(part + 1)?.from ?: line.text.length
    addStyle(SpanStyle(color = look.rest), prefix.length, prefix.length + line.text.length)
    addStyle(SpanStyle(color = look.said), prefix.length + said.from, prefix.length + end)
}

/**
 * A speaker's turn: the name in bold in the show's accent, then what they said; a note of its own
 * in muted italics; a line that couldn't be placed dimmed. The line being spoken lies on the show's
 * main colour, and with a [part] being said the rest of it is quieter. A tap plays from the part it
 * lands on, or from the line's start.
 */
@Composable
private fun TranscriptLine(
    line: JrwiTranscriptLine,
    timed: Boolean,
    untimed: Boolean,
    now: Boolean,
    part: Int,
    laidOut: LaidOutLine?,
    textStyle: TextStyle,
    look: TranscriptLook,
    onPlayFrom: (seconds: Double) -> Unit,
) {
    val text =
        remember(line, now, part, look) {
            lineText(line, laidOut?.parts.orEmpty(), now, part, look)
        }
    // Where the finger went down, for the part under it; nowhere for a screen reader's tap
    var pressed by remember { mutableStateOf<Offset?>(null) }
    // When it's said sits over the speaker's name, small and quiet, in the block's top padding
    // rather than a row of its own
    val start = line.start?.takeIf { timed }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .onPlaced { laidOut?.whole = it }
                .then(if (now) Modifier.turnBackground(look) else Modifier)
                .clip(look.turnShape)
                .then(
                    if (timed && laidOut != null) {
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                pressed = awaitFirstDown(requireUnconsumed = false).position
                            }
                        }
                    } else Modifier
                )
                .then(
                    if (timed) {
                        Modifier.clickable(
                            onClickLabel = stringResource(CoreR.string.jrwi_transcript_play_from)
                        ) {
                            val said = pressed?.let { laidOut?.partAt(it) }
                            pressed = null
                            (said?.start ?: line.start)?.let(onPlayFrom)
                        }
                    } else Modifier
                )
                .padding(
                    start = 8.dp,
                    end = 8.dp,
                    top = if (start != null) 1.dp else 3.dp,
                    bottom = 3.dp,
                )
    ) {
        if (start != null) {
            Text(
                text = formatDuration(start.coerceAtLeast(0.0)),
                style =
                    TextStyle(
                        fontSize = 11.sp,
                        lineHeight = 12.sp,
                        fontFeatureSettings = "tnum",
                        letterSpacing = 0.2.sp,
                        lineHeightStyle =
                            LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.Both,
                            ),
                    ),
                color = if (now) look.rest else look.muted,
            )
        }
        Text(
            text = text,
            style =
                textStyle.copy(
                    lineHeight = 1.45.em,
                    // The space above the first line goes to the time, so it adds little height
                    lineHeightStyle =
                        if (start != null) {
                            LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.FirstLineTop,
                            )
                        } else textStyle.lineHeightStyle,
                ),
            color =
                when {
                    now -> look.said
                    untimed -> look.text.copy(alpha = UNTIMED_ALPHA)
                    else -> look.text
                },
            onTextLayout = { laidOut?.layout = it },
            modifier = Modifier.onPlaced { laidOut?.text = it },
        )
    }
}

/**
 * The show's main colour behind a line, and a little past it into the empty room between the lines,
 * so that it has air around the text without the lines moving as one lights up.
 */
private fun Modifier.turnBackground(look: TranscriptLook): Modifier = drawBehind {
    val past = TURN_PAST.toPx()
    val area = Size(size.width, size.height + 2 * past)
    translate(top = -past) {
        drawOutline(look.turnShape.createOutline(area, layoutDirection, this), look.turn)
    }
}

/**
 * Brings the line at [index] a third of the way down the list: gliding there when it's on screen
 * and [animate], or else straight there. For a line taller than half the list it's the part being
 * said that goes there, [partTop] pixels into it.
 */
private suspend fun LazyListState.bringToThird(
    index: Int,
    animate: Boolean,
    partTop: () -> Int,
) {
    val info = layoutInfo
    val viewport = info.viewportEndOffset - info.viewportStartOffset
    if (viewport <= 0) {
        scrollToItem(index)
        return
    }
    val target = viewport / 3
    val inside = { line: LazyListItemInfo -> if (line.size > viewport / 2) partTop() else 0 }
    val visible = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (visible != null && animate) {
        animateScrollBy((visible.offset + inside(visible) - target).toFloat())
    } else {
        scrollToItem(index)
        // The lines before it above, as far as there are any
        val placed = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        scrollBy(((placed?.let(inside) ?: 0) - target).toFloat())
    }
}

private val TURN_PAST = 5.dp
private const val UNTIMED_ALPHA = 0.65f
private const val POSITION_EVERY_MS = 250L
