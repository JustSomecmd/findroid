package dev.jdtech.jellyfin.presentation.audio

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import dev.jdtech.jellyfin.presentation.jrwi.JrwiBarTrack
import dev.jdtech.jellyfin.presentation.jrwi.JrwiColors
import dev.jdtech.jellyfin.presentation.jrwi.JrwiPurple
import dev.jdtech.jellyfin.presentation.jrwi.JrwiShape
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTheme
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTonal
import dev.jdtech.jellyfin.presentation.jrwi.jrwiUrl
import dev.jdtech.jellyfin.presentation.jrwi.rememberJrwiPlayerAccent
import dev.jdtech.jellyfin.presentation.utils.pictureColor

/**
 * The player's colours and shapes: for JRWI audio the archiver's colours, its yellow buttons with
 * square corners, and the show's accent on the bars; for a TubeArchivist video the app's own
 * colours and round buttons.
 */
@Immutable
internal class PlayerLook(
    val jrwi: Boolean,
    /** The bars, sliders and spinner. */
    val accent: Color,
    val onAccent: Color,
    /** The buttons: filled, and the quieter ones next to them. */
    val button: Color,
    val onButton: Color,
    val tonal: Color,
    val onTonal: Color,
    val text: Color,
    val muted: Color,
    val track: Color,
    /** Behind the mini player. */
    val bar: Color,
    /** Behind the speed and sleep sheets. */
    val sheet: Color,
    val picture: Color,
    val buttonShape: Shape,
    val pictureShape: Shape,
)

internal val LocalPlayerLook = staticCompositionLocalOf<PlayerLook> { error("No player look") }

// The archiver's yellow buttons, with the show's accent on the bars, as in the video player
private fun jrwiLook(accent: Color) =
    PlayerLook(
        jrwi = true,
        accent = accent,
        onAccent = JrwiPurple.Ink,
        button = JrwiColors.Accent,
        onButton = JrwiColors.AccentInk,
        tonal = JrwiTonal,
        onTonal = JrwiColors.Accent,
        text = JrwiColors.Text,
        muted = JrwiColors.Muted,
        track = JrwiBarTrack,
        bar = JrwiColors.Header,
        sheet = JrwiColors.Header,
        picture = JrwiColors.Picture,
        buttonShape = JrwiShape,
        pictureShape = JrwiShape,
    )

/**
 * In the archiver's look for JRWI audio, with the accent of its show [jrwiShow], or the app's for a
 * video's sound.
 */
@Composable
internal fun PlayerLookTheme(
    appLook: Boolean,
    jrwiShow: String?,
    content: @Composable () -> Unit,
) {
    if (appLook) {
        val colors = MaterialTheme.colorScheme
        val shapes = MaterialTheme.shapes
        val look =
            remember(colors, shapes) {
                PlayerLook(
                    jrwi = false,
                    accent = colors.primary,
                    onAccent = colors.onPrimary,
                    button = colors.primary,
                    onButton = colors.onPrimary,
                    tonal = colors.secondaryContainer,
                    onTonal = colors.onSecondaryContainer,
                    text = colors.onSurface,
                    muted = colors.onSurfaceVariant,
                    track = colors.surfaceContainerHighest,
                    bar = colors.surfaceContainer,
                    sheet = colors.surfaceContainerLow,
                    picture = colors.surfaceContainerHighest,
                    buttonShape = CircleShape,
                    pictureShape = shapes.medium,
                )
            }
        CompositionLocalProvider(LocalPlayerLook provides look, content = content)
    } else {
        val accent = rememberJrwiPlayerAccent(jrwiShow)
        val look = remember(accent) { jrwiLook(accent) }
        JrwiTheme {
            // What takes the theme's accent, such as the sheets' switches, in the show's too
            MaterialTheme(
                colorScheme =
                    MaterialTheme.colorScheme.copy(
                        primary = accent,
                        onPrimary = JrwiPurple.Ink,
                        primaryContainer = accent,
                        onPrimaryContainer = JrwiPurple.Ink,
                        inversePrimary = accent,
                    ),
                typography = MaterialTheme.typography,
                shapes = MaterialTheme.shapes,
            ) {
                CompositionLocalProvider(LocalPlayerLook provides look, content = content)
            }
        }
    }
}

/** The episode picture's main colour, for the page's tint; null until it's found. */
@Composable
internal fun rememberArtworkColor(path: String?): Color? {
    val context = LocalContext.current
    val url = jrwiUrl(path)
    val color by produceState<Color?>(null, url) { value = url?.let { context.pictureColor(it) } }
    return color
}

// The page's tint from the episode's picture: how strong at the top, how far down it reaches
internal const val ARTWORK_TINT = 0.45f
internal const val ARTWORK_REACH = 0.75f
internal const val ARTWORK_FADE_MS = 600
