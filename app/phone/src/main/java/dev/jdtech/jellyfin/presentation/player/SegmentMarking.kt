package dev.jdtech.jellyfin.presentation.player

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.coordinator.CoordinatorSegment
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.Marking
import dev.jdtech.jellyfin.player.local.domain.SegmentMarker
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatDuration
import kotlinx.coroutines.delay

/**
 * What stays over the video while a part of it is being marked: where it starts, the button for
 * where it ends, a way to those that were [marked] before, and a cross. Once one was taken away,
 * the way to undo that.
 */
@Composable
internal fun MarkingPill(
    marking: Marking?,
    marked: List<CoordinatorSegment>,
    marker: SegmentMarker,
    onEnd: () -> Unit,
    onList: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val look = LocalPlayerLook.current
    if (marking == null || marking is Marking.Draft) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .clip(shape)
                .background(look.pill)
                .border(1.dp, look.text, shape)
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, end = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_scissors),
            contentDescription = null,
            tint = look.accent,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text =
                if (marking is Marking.Started) {
                    stringResource(PlayerR.string.player_segment_starts_at, timeOf(marking.startMs))
                } else stringResource(PlayerR.string.player_segment_deleted),
            style = MaterialTheme.typography.labelLarge,
            color = look.text,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        MainButton(
            text =
                stringResource(
                    if (marking is Marking.Started) PlayerR.string.player_segment_ends_here
                    else CoreR.string.undo
                ),
            onClick = if (marking is Marking.Started) onEnd else marker::undoDelete,
        )
        if (marking is Marking.Started && marked.isNotEmpty()) {
            PillIcon(CoreR.drawable.ic_pencil, PlayerR.string.player_segments_yours, onList)
        }
        PillIcon(
            CoreR.drawable.ic_x,
            if (marking is Marking.Started) PlayerR.string.player_segment_stop
            else CoreR.string.close,
            marker::close,
        )
    }
}

@Composable
private fun PillIcon(@DrawableRes icon: Int, @StringRes name: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(icon),
            contentDescription = stringResource(name),
            tint = LocalPlayerLook.current.text,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * The part being marked, on the bar to seek along: from its start to where the video is, or to its
 * end once it has one. Laid over the bar, which starts and ends [inset] from its sides.
 */
@Composable
internal fun MarkingBand(
    marking: Marking?,
    positionMs: () -> Long,
    durationMs: () -> Long,
    inset: Dp,
    modifier: Modifier = Modifier,
) {
    if (marking !is Marking.Started && marking !is Marking.Draft) return
    val at by
        produceState(positionMs(), marking) {
            while (true) {
                value = positionMs()
                delay(BAND_REFRESH_MS)
            }
        }
    val length = durationMs()
    if (length <= 0) return
    val (from, to) =
        when (marking) {
            is Marking.Draft -> marking.startMs to marking.endMs
            is Marking.Started -> minOf(marking.startMs, at) to maxOf(marking.startMs, at)
            else -> return
        }
    val ends =
        when (marking) {
            is Marking.Started -> listOf(marking.startMs)
            else -> listOf(from, to)
        }
    Canvas(modifier) {
        val along = size.width - 2 * inset.toPx()
        fun x(ms: Long) = inset.toPx() + along * (ms.toFloat() / length).coerceIn(0f, 1f)
        drawRect(
            color = Color.White.copy(alpha = BAND_ALPHA),
            topLeft = Offset(x(from), center.y - BAND.toPx() / 2),
            size = Size(x(to) - x(from), BAND.toPx()),
        )
        for (end in ends) {
            drawRoundRect(
                color = Color.White,
                topLeft =
                    Offset(x(end) - BAND_END_WIDTH.toPx() / 2, center.y - BAND_END.toPx() / 2),
                size = Size(BAND_END_WIDTH.toPx(), BAND_END.toPx()),
                cornerRadius = CornerRadius(BAND_END_WIDTH.toPx() / 2),
            )
        }
    }
}

/**
 * A look at [draft] before it's saved: its kind, both ends to move by a second, and playing across
 * it. The video stays in sight, and shows an end that's moved. One that was marked before can be
 * deleted.
 */
@Composable
internal fun SegmentSheet(draft: Marking.Draft, marker: SegmentMarker, onSave: () -> Unit) {
    val look = LocalPlayerLook.current
    PlayerBottomSheet(onDismiss = marker::back, fullScreen = true, showsBehind = true) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            if (draft.isNew) PlayerR.string.player_segment_new
                            else PlayerR.string.player_segment_yours
                        ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                PillIcon(CoreR.drawable.ic_x, CoreR.string.close, marker::close)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
                modifier =
                    Modifier.horizontalScroll(rememberScrollState())
                        .selectableGroup()
                        .padding(horizontal = 24.dp),
            ) {
                CoordinatorSegment.CATEGORIES.forEach { category ->
                    Choice(
                        text = stringResource(kindOf(category)),
                        selected = category == draft.category,
                        onClick = { marker.pick(category) },
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            ) {
                EndOfSegment(
                    name = stringResource(PlayerR.string.player_segment_start),
                    atMs = draft.startMs,
                    earlier = PlayerR.string.player_segment_start_earlier,
                    later = PlayerR.string.player_segment_start_later,
                    onShift = marker::shiftStart,
                )
                EndOfSegment(
                    name = stringResource(PlayerR.string.player_segment_end),
                    atMs = draft.endMs,
                    earlier = PlayerR.string.player_segment_end_earlier,
                    later = PlayerR.string.player_segment_end_later,
                    onShift = marker::shiftEnd,
                )
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(MaterialTheme.spacings.small, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!draft.isNew) {
                        IconButton(onClick = marker::delete) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_trash),
                                contentDescription = stringResource(CoreR.string.ta_action_delete),
                                tint = look.text,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Button(
                        onClick = marker::tryIt,
                        shape = look.buttonShape,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = look.tonal,
                                contentColor = look.onTonal,
                            ),
                    ) {
                        Text(stringResource(PlayerR.string.player_segment_try))
                    }
                    MainButton(stringResource(CoreR.string.ta_save), onSave)
                }
            }
        }
    }
}

/** The segments that were marked in the video, to open one. */
@Composable
internal fun SegmentListSheet(
    marked: List<CoordinatorSegment>,
    onPick: (CoordinatorSegment) -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerMenuSheet(
        lines =
            marked.map { segment ->
                PlayerMenuLine(
                    icon = PlayerIcon(CoreR.drawable.ic_scissors),
                    title =
                        stringResource(
                            PlayerR.string.player_segment_range,
                            formatDuration(segment.start),
                            formatDuration(segment.end),
                        ),
                    value = stringResource(kindOf(segment.category)),
                    opensChoices = true,
                ) {
                    onPick(segment)
                }
            },
        accent = null,
        onDismiss = onDismiss,
    )
}

/** One end of a segment: a second earlier, when it is, and a second later. */
@Composable
private fun EndOfSegment(
    name: String,
    atMs: Long,
    @StringRes earlier: Int,
    @StringRes later: Int,
    onShift: (Long) -> Unit,
) {
    val look = LocalPlayerLook.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShiftButton("−1 s", stringResource(earlier)) { onShift(-SECOND_MS) }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier.widthIn(min = 60.dp).semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                },
        ) {
            Text(text = name, style = MaterialTheme.typography.bodySmall, color = look.muted)
            Text(
                text = timeOf(atMs),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        ShiftButton("+1 s", stringResource(later)) { onShift(SECOND_MS) }
    }
}

@Composable
private fun ShiftButton(text: String, description: String, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Button(
        onClick = onClick,
        shape = look.buttonShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = look.tonal,
                contentColor = look.onTonal,
            ),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(SHIFT_BUTTON),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}

@Composable
private fun MainButton(text: String, onClick: () -> Unit) {
    val look = LocalPlayerLook.current
    Button(
        onClick = onClick,
        shape = look.buttonShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = look.button,
                contentColor = look.onButton,
            ),
        contentPadding = PaddingValues(horizontal = 18.dp),
    ) {
        Text(text, maxLines = 1)
    }
}

private fun timeOf(ms: Long): String = formatDuration(ms / 1000.0)

/** What a SponsorBlock category is called. */
@StringRes
private fun kindOf(category: String): Int =
    when (category) {
        "sponsor" -> PlayerR.string.player_segment_sponsor
        "selfpromo" -> PlayerR.string.player_segment_selfpromo
        "interaction" -> PlayerR.string.player_segment_interaction
        "intro" -> PlayerR.string.player_segment_intro
        "outro" -> PlayerR.string.player_segment_outro
        "preview" -> PlayerR.string.player_segment_preview
        "filler" -> PlayerR.string.player_segment_filler
        "music_offtopic" -> PlayerR.string.player_segment_music_offtopic
        else -> PlayerR.string.player_segment_other
    }

private const val SECOND_MS = 1_000L
private const val BAND_REFRESH_MS = 250L
private const val BAND_ALPHA = 0.9f
private val BAND = 12.dp
private val BAND_END = 24.dp
private val BAND_END_WIDTH = 3.dp
private val SHIFT_BUTTON = 48.dp
