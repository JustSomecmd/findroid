package dev.jdtech.jellyfin.presentation.player

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import dev.jdtech.jellyfin.player.local.domain.PlayerStyle
import dev.jdtech.jellyfin.presentation.jrwi.JrwiBarTrack
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPanel
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiQuietText
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShape
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShowColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTheme
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTonal
import dev.jdtech.jellyfin.presentation.jrwi.jrwiPlayerAccent
import dev.jdtech.jellyfin.presentation.jrwi.jrwiTurnColor
import dev.jdtech.jellyfin.presentation.jrwi.rememberJrwiShowColors
import dev.jdtech.jellyfin.presentation.theme.shapes

/**
 * The colours and shapes of both players, and of everything they open: for a JRWI episode the
 * archive's, with its show's accent; otherwise the app's own, with the accent picked in its
 * settings. [playerLook] is the one place they're worked out.
 */
@Immutable
internal data class PlayerLook(
    val jrwi: Boolean,
    /** The bars, sliders and spinner, and in a button what says that it's on. */
    val accent: Color,
    val onAccent: Color,
    /** The buttons besides play: filled, and the quieter ones next to them. */
    val button: Color,
    val onButton: Color,
    val tonal: Color,
    val onTonal: Color,
    val text: Color,
    val muted: Color,
    val track: Color,
    /** Around an upright video, and its cards. */
    val main: Color,
    /** Behind the time and the row of buttons in the video player. */
    val pill: Color,
    /** Behind the mini player. */
    val bar: Color,
    /** Behind the sheets. */
    val sheet: Color,
    /** The panel beside the video, its heading's bar and the line under that. */
    val panel: Color,
    val panelBar: Color,
    val line: Color,
    /** Behind the turn of a transcript that's being said. */
    val turn: Color,
    val picture: Color,
    val buttonShape: Shape,
    val pictureShape: Shape,
) {
    /**
     * The play button of either player: the accent, or with [accentControls] off, a player setting,
     * what the video player has behind its other buttons.
     */
    fun playButton(accentControls: Boolean): Color = if (accentControls) accent else pill
}

internal val LocalPlayerLook = staticCompositionLocalOf<PlayerLook> { error("No player look") }

/** The look for [style]: in the app's own colours, [app], or with the accent [shows] has. */
internal fun playerLook(style: PlayerStyle, app: ColorScheme, shows: JrwiShowColors): PlayerLook =
    when (style) {
        PlayerStyle.App ->
            PlayerLook(
                jrwi = false,
                accent = app.primary,
                onAccent = app.onPrimary,
                button = app.primary,
                onButton = app.onPrimary,
                tonal = app.secondaryContainer,
                onTonal = app.onSecondaryContainer,
                text = app.onSurface,
                muted = app.onSurfaceVariant,
                track = app.surfaceContainerHighest,
                main = app.background,
                pill = app.surfaceContainerHigh,
                bar = app.surfaceContainer,
                sheet = app.surfaceContainerLow,
                panel = app.surfaceContainerLow,
                panelBar = app.surfaceContainerHigh,
                line = app.outlineVariant,
                turn = app.surfaceContainerHigh,
                picture = app.surfaceContainerHighest,
                buttonShape = CircleShape,
                pictureShape = shapes.medium,
            )
        // The archiver's yellow for the buttons, the show's accent on play and the rest, and its
        // main colour on the turn being said and the video player's pills, with a hint of it in the
        // panel
        is PlayerStyle.Jrwi -> {
            val turn = jrwiTurnColor(style.show?.let(shows::main), text = JrwiQuietText)
            val panel = lerp(JrwiPanel, turn, PANEL_TINT)
            PlayerLook(
                jrwi = true,
                accent = jrwiPlayerAccent(style.show?.let(shows::accent), on = turn),
                onAccent = JrwiPurple.Ink,
                button = JrwiColors.Accent,
                onButton = JrwiColors.AccentInk,
                tonal = JrwiTonal,
                onTonal = JrwiColors.Accent,
                text = JrwiColors.Text,
                muted = JrwiColors.Muted,
                track = JrwiBarTrack,
                main = JrwiColors.Header,
                pill = turn,
                bar = JrwiColors.Header,
                sheet = JrwiColors.Header,
                panel = panel,
                panelBar = panel,
                line = JrwiColors.BodyText.copy(alpha = 0.12f),
                turn = turn,
                picture = JrwiColors.Picture,
                buttonShape = JrwiShape,
                pictureShape = JrwiShape,
            )
        }
    }

// How much of the show's main colour is in the panel
private const val PANEL_TINT = 0.16f

// How much darker than the sheet its buttons and sliders are
private const val SHEET_SHADE = 0.35f

/**
 * This look over the video, where the play button has the accent and there's none of the archive's
 * yellow. Its sheets have [inSheet] of it.
 */
internal fun PlayerLook.overVideo(): PlayerLook =
    if (!jrwi) this
    else copy(button = accent, onButton = onAccent, tonal = JrwiPurple.Card, onTonal = accent)

/**
 * This look in the video player's sheets: for a JRWI episode they're in its show's main colour, as
 * the pills under the bar are, with a darker shade of that for what's set apart in them.
 */
internal fun PlayerLook.inSheet(): PlayerLook {
    if (!jrwi) return this
    val shade = lerp(pill, Color.Black, SHEET_SHADE)
    return copy(sheet = pill, muted = JrwiQuietText, tonal = shade, track = shade, turn = shade)
}

/** Shows [content] in the look for [style], in the theme's colours or the archive's. */
@Composable
internal fun PlayerLookTheme(style: PlayerStyle, content: @Composable () -> Unit) {
    val shows = rememberJrwiShowColors()
    PlayerLookTheme(playerLook(style, MaterialTheme.colorScheme, shows), content)
}

/** Shows [content] in [look], which also gives what takes the theme's colours its accent. */
@Composable
internal fun PlayerLookTheme(look: PlayerLook, content: @Composable () -> Unit) {
    val provided =
        @Composable { CompositionLocalProvider(LocalPlayerLook provides look, content = content) }
    if (!look.jrwi) {
        provided()
        return
    }
    JrwiTheme {
        val base = MaterialTheme.colorScheme
        MaterialTheme(
            colorScheme =
                remember(base, look) {
                    base.copy(
                        primary = look.accent,
                        onPrimary = look.onAccent,
                        primaryContainer = look.accent,
                        onPrimaryContainer = look.onAccent,
                        inversePrimary = look.accent,
                    )
                },
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = provided,
        )
    }
}
