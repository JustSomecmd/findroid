package dev.jdtech.jellyfin.presentation.player

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.MarkingStep
import dev.jdtech.jellyfin.player.local.domain.SleepTimer
import dev.jdtech.jellyfin.player.local.presentation.PlayerUiState
import dev.jdtech.jellyfin.settings.domain.PlayerButton

/**
 * An icon of the players' that can be on: [off] and [on], and the part of [on] that takes the
 * accent, [lit]. Without a part the whole of it does. The accent means "on" and nothing else, so an
 * icon that's never on stays as the ones around it.
 */
@Immutable
internal class PlayerIcon(
    @param:DrawableRes val off: Int,
    @param:DrawableRes val on: Int = off,
    @param:DrawableRes val lit: Int? = null,
    /** Fainter while it's off, for one that has the same shape then. */
    val faintOff: Boolean = false,
)

/** The buttons' icons, wherever they show: the player's bars, its menu, and the settings. */
internal val PlayerButton.icon: PlayerIcon
    get() =
        when (this) {
            PlayerButton.PLAYLIST -> PlayerIcon(CoreR.drawable.ic_list_video)
            PlayerButton.AUTOPLAY ->
                PlayerIcon(
                    off = CoreR.drawable.ic_autoplay_off,
                    on = CoreR.drawable.ic_autoplay_on,
                )
            PlayerButton.LOOP ->
                PlayerIcon(
                    off = CoreR.drawable.ic_loop_off,
                    on = CoreR.drawable.ic_loop_on,
                    lit = CoreR.drawable.ic_loop_on_part,
                )
            PlayerButton.LISTEN -> PlayerIcon(CoreR.drawable.ic_headphones)
            PlayerButton.MARK_SEGMENT -> PlayerIcon(CoreR.drawable.ic_scissors)
            PlayerButton.QUALITY -> PlayerIcon(CoreR.drawable.ic_film)
            PlayerButton.SPEED -> PlayerIcon(CoreR.drawable.ic_gauge)
            PlayerButton.SUBTITLES ->
                PlayerIcon(
                    off = CoreR.drawable.ic_closed_caption,
                    lit = CoreR.drawable.ic_closed_caption_part,
                    faintOff = true,
                )
            PlayerButton.TRANSCRIPT ->
                PlayerIcon(
                    off = CoreR.drawable.ic_transcript,
                    lit = CoreR.drawable.ic_transcript_part,
                )
            PlayerButton.COMMENTS -> PlayerIcon(CoreR.drawable.ic_message_square)
            PlayerButton.LOCK -> PlayerIcon(CoreR.drawable.ic_lock)
            PlayerButton.SLEEP_TIMER ->
                PlayerIcon(off = CoreR.drawable.ic_moon, on = CoreR.drawable.ic_moon_filled)
            PlayerButton.PIP -> PlayerIcon(CoreR.drawable.ic_picture_in_picture)
            PlayerButton.AUDIO -> PlayerIcon(CoreR.drawable.ic_speaker)
            PlayerButton.CHAPTERS -> PlayerIcon(CoreR.drawable.ic_list_chapters)
            PlayerButton.ROTATE -> PlayerIcon(CoreR.drawable.ic_rotate_to_portrait)
        }

// Turned to landscape, from upright
private val RotateBack = PlayerIcon(CoreR.drawable.ic_rotate_to_landscape)

/** The buttons' names, in the player's menu and in the settings. */
@get:StringRes
internal val PlayerButton.title: Int
    get() =
        when (this) {
            PlayerButton.PLAYLIST -> PlayerR.string.player_playlist
            PlayerButton.AUTOPLAY -> PlayerR.string.player_autoplay
            PlayerButton.LOOP -> PlayerR.string.player_loop
            PlayerButton.LISTEN -> PlayerR.string.player_audio_only
            PlayerButton.MARK_SEGMENT -> PlayerR.string.player_segment_mark
            PlayerButton.QUALITY -> PlayerR.string.select_quality
            PlayerButton.SPEED -> PlayerR.string.player_playback_speed
            PlayerButton.SUBTITLES -> PlayerR.string.player_captions
            PlayerButton.TRANSCRIPT -> CoreR.string.jrwi_transcript
            PlayerButton.COMMENTS -> CoreR.string.ta_comments
            PlayerButton.LOCK -> PlayerR.string.player_lock_screen
            PlayerButton.SLEEP_TIMER -> PlayerR.string.player_sleep_timer
            PlayerButton.PIP -> PlayerR.string.player_picture_in_picture
            PlayerButton.AUDIO -> PlayerR.string.player_audio_track
            PlayerButton.CHAPTERS -> PlayerR.string.chapters
            PlayerButton.ROTATE -> PlayerR.string.player_rotate_screen
        }

/** What the video player's buttons go by. */
@Immutable
internal data class PlayerControlsState(
    val playing: PlayerUiState,
    /** What's open beside the video. */
    val panel: SidePanel?,
    val upright: Boolean,
    /** Whether the phone has picture-in-picture, and lets the app use it. */
    val hasPip: Boolean,
)

/** One of the buttons as it is now, for the bars and the menu alike. */
@Immutable
internal data class PlayerButtonState(
    val button: PlayerButton,
    val icon: PlayerIcon,
    val on: Boolean,
    /** Whether a press does something yet; some wait for the video to be in. */
    val enabled: Boolean,
    /** What it says to a screen reader in a bar, where it has no name beside it. */
    @param:StringRes val description: Int,
    /** What it's set to, in the menu. */
    val value: String?,
    /** Whether it opens a list to choose from, which the menu shows. */
    val opensChoices: Boolean,
)

/** The button as [state] has it, or null while it has nothing to do for what plays. */
@Composable
internal fun PlayerButton.state(state: PlayerControlsState): PlayerButtonState? {
    val playing = state.playing
    fun button(
        @StringRes description: Int = title,
        on: Boolean = false,
        value: String? = null,
        opensChoices: Boolean = false,
        // Not before there's a video for it
        enabled: Boolean = true,
        icon: PlayerIcon = this.icon,
    ) = PlayerButtonState(this, icon, on, enabled, description, value, opensChoices)

    return when (this) {
        PlayerButton.PLAYLIST ->
            button(value = playing.playlist?.name?.ifBlank { null }, opensChoices = true).takeIf {
                playing.playlist != null || playing.queue.isNotEmpty()
            }
        PlayerButton.AUTOPLAY ->
            button(
                description =
                    if (playing.autoplay) PlayerR.string.player_autoplay_on
                    else PlayerR.string.player_autoplay_off,
                on = playing.autoplay,
                value = onOrOff(playing.autoplay),
            )
        PlayerButton.LOOP ->
            button(
                description =
                    if (playing.loopVideo) PlayerR.string.player_loop_on
                    else PlayerR.string.player_loop_off,
                on = playing.loopVideo,
                value = onOrOff(playing.loopVideo),
            )
        PlayerButton.LISTEN -> button()
        // Lit while one is being marked, and in one that was marked, which it opens
        PlayerButton.MARK_SEGMENT ->
            button(
                    description =
                        when {
                            playing.marking == MarkingStep.STARTED ->
                                PlayerR.string.player_segment_ends_here
                            playing.currentSegment?.markedId != null ->
                                PlayerR.string.player_segment_change
                            else -> PlayerR.string.player_segment_mark
                        },
                    on =
                        playing.marking == MarkingStep.STARTED ||
                            playing.marking == MarkingStep.DRAFT ||
                            playing.currentSegment?.markedId != null,
                    enabled = playing.fileLoaded,
                )
                .takeIf { playing.canMark }
        PlayerButton.QUALITY ->
            button(value = qualityLabel(playing.currentQuality), opensChoices = true).takeIf {
                playing.canChangeQuality
            }
        PlayerButton.SPEED ->
            button(
                description = PlayerR.string.select_playback_speed,
                value = speedLabel(playing.speed),
                opensChoices = true,
                enabled = playing.fileLoaded,
            )
        PlayerButton.SUBTITLES ->
            playing.captions.let { captions ->
                button(
                        description =
                            if (captions.selected != null) PlayerR.string.player_captions_on
                            else PlayerR.string.player_captions_off,
                        on = captions.selected != null,
                        value = captions.selected?.let(captions.names::getOrNull) ?: onOrOff(false),
                        opensChoices = true,
                        enabled = playing.fileLoaded,
                    )
                    .takeIf { captions.names.isNotEmpty() }
            }
        PlayerButton.TRANSCRIPT ->
            (state.panel == SidePanel.TRANSCRIPT).let { open ->
                button(
                        description =
                            if (open) CoreR.string.jrwi_transcript_hide
                            else CoreR.string.jrwi_transcript_show,
                        on = open,
                        value = onOrOff(open),
                    )
                    .takeIf { playing.transcriptPostId != null }
            }
        PlayerButton.COMMENTS ->
            (state.panel == SidePanel.COMMENTS).let { open ->
                button(
                        description =
                            if (open) CoreR.string.comments_hide else CoreR.string.comments_show,
                        on = open,
                        value = onOrOff(open),
                    )
                    .takeIf { playing.commentSource != null }
            }
        PlayerButton.LOCK ->
            button(
                description = PlayerR.string.player_controls_lock,
                enabled = playing.fileLoaded,
            )
        PlayerButton.SLEEP_TIMER ->
            button(
                description =
                    if (playing.sleepTimer != null) PlayerR.string.player_sleep_timer_on
                    else PlayerR.string.player_sleep_timer,
                on = playing.sleepTimer != null,
                value =
                    when (val timer = playing.sleepTimer) {
                        null -> onOrOff(false)
                        is SleepTimer.At -> {
                            val now = rememberTicker(running = true).value
                            stringResource(
                                PlayerR.string.player_sleep_time_left,
                                DateUtils.formatElapsedTime(timer.millisLeft(now) / 1000),
                            )
                        }
                        SleepTimer.AtEnd -> stringResource(PlayerR.string.player_sleep_at_end)
                    },
                opensChoices = true,
            )
        PlayerButton.PIP -> button(enabled = playing.fileLoaded).takeIf { state.hasPip }
        PlayerButton.AUDIO ->
            button(
                description = PlayerR.string.select_audio_track,
                value = playing.audioTracks.let { it.selected?.let(it.names::getOrNull) },
                opensChoices = true,
                enabled = playing.fileLoaded,
            )
        // A single chapter has nothing to skip to
        PlayerButton.CHAPTERS ->
            button(opensChoices = true).takeIf { playing.currentChapters.size > 1 }
        PlayerButton.ROTATE ->
            button(
                description = PlayerR.string.player_controls_rotate,
                icon = if (state.upright) RotateBack else icon,
            )
    }
}

@Composable
private fun onOrOff(on: Boolean): String =
    stringResource(if (on) PlayerR.string.player_on else PlayerR.string.player_sleep_off)

@Composable
internal fun qualityLabel(quality: StreamQuality): String =
    when (quality) {
        StreamQuality.ORIGINAL -> stringResource(PlayerR.string.quality_original)
        StreamQuality.AUDIO_ONLY -> stringResource(PlayerR.string.player_audio_only)
        else -> quality.key
    }

/**
 * Draws [icon] in [tint], or while it's [on] with its lit part, or all of it, in [accent]. A null
 * [accent] leaves it plain, as the settings can have it in the video player.
 */
@Composable
internal fun LitIcon(
    icon: PlayerIcon,
    on: Boolean,
    contentDescription: String?,
    tint: Color,
    accent: Color?,
    modifier: Modifier = Modifier,
) {
    val lit = accent.takeIf { on }
    Box(
        modifier = modifier.alpha(if (icon.faintOff && !on) FAINT_ALPHA else 1f),
        propagateMinConstraints = true,
    ) {
        Icon(
            painter = painterResource(if (on) icon.on else icon.off),
            contentDescription = contentDescription,
            tint = if (lit != null && icon.lit == null) lit else tint,
        )
        if (lit != null && icon.lit != null) {
            Icon(painter = painterResource(icon.lit), contentDescription = null, tint = lit)
        }
    }
}

/**
 * The buttons of one of the video player's bars, white over the video, with [accent] where they're
 * on. [padding] around each icon makes it as tall as its bar.
 */
@Composable
internal fun PlayerButtonBar(
    buttons: List<PlayerButtonState>,
    accent: Color?,
    padding: Dp,
    onClick: (PlayerButton) -> Unit,
    onLongClick: (PlayerButton) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    /** After the buttons. */
    end: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        modifier = modifier,
    ) {
        buttons.forEach { state ->
            key(state.button) {
                BarButton(
                    onClick = { onClick(state.button) },
                    onLongClick = { onLongClick(state.button) },
                    padding = padding,
                    enabled = state.enabled,
                ) {
                    LitIcon(
                        icon = state.icon,
                        on = state.on,
                        contentDescription = stringResource(state.description),
                        tint = Color.White,
                        accent = accent,
                        modifier = Modifier.size(ICON_SIZE),
                    )
                }
            }
        }
        end()
    }
}

/** A round button over the video, as large as its icon and the [padding] around it. */
@Composable
internal fun BarButton(
    onClick: () -> Unit,
    padding: Dp,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier.clip(CircleShape)
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onLongClick = onLongClick,
                    onClick = onClick,
                )
                .padding(padding)
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
    ) {
        content()
    }
}

internal val ICON_SIZE = 24.dp

private const val FAINT_ALPHA = 0.5f

// As Material has disabled icons
private const val DISABLED_ALPHA = 0.38f
