package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import dev.jdtech.jellyfin.presentation.components.SIDE_COLOR_STEPS
import dev.jdtech.jellyfin.presentation.components.Sides
import dev.jdtech.jellyfin.presentation.components.rememberSideStep

/**
 * Shows the content in the colors of the side [sides] are on, moving between the two along with a
 * swipe. The server colors swap the main and accent colors: the backgrounds take the accent's hue
 * and the buttons and highlights take the plain text color.
 */
@Composable
fun ServerSideTheme(sides: Sides, content: @Composable () -> Unit) {
    val step by rememberSideStep(sides)
    ServerSideColors(step = step, content = content)
}

@Composable
private fun ServerSideColors(step: Int, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val dark = base.background.luminance() < 0.5f
    val server = remember(base, dark) { base.serverSide(dark) }
    // The same colors for the same step, so nothing below draws again until the step changes
    val scheme =
        remember(base, server, step) {
            when (step) {
                0 -> base
                SIDE_COLOR_STEPS -> server
                else -> base.blendTo(server, step / SIDE_COLOR_STEPS.toFloat())
            }
        }
    CompositionLocalProvider(LocalServerSideFraction provides step / SIDE_COLOR_STEPS.toFloat()) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
            content = content,
        )
    }
}

/** How far the colors are on their way to the server side's, from 0 to 1. */
val LocalServerSideFraction = compositionLocalOf { 0f }

/**
 * A top bar's background: the bar's own color on the phone side, and the page's background on the
 * server side, as JRWI's server sides have it, moving from one to the other with the colors.
 */
@Composable
fun sideTopBarColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return lerp(scheme.surfaceContainer, scheme.background, LocalServerSideFraction.current)
}

/** The server colors made from this scheme's accent. */
fun ColorScheme.serverSide(dark: Boolean): ColorScheme {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(primary.toArgb(), hsl)
    val hue = hsl[0]
    // Keeps a visible tint when the accent is close to grey, such as with some wallpapers
    val saturation = hsl[1].coerceAtLeast(0.35f)

    fun tone(lightness: Float, saturationScale: Float = 0.6f): Color =
        Color(
            ColorUtils.HSLToColor(
                floatArrayOf(hue, (saturation * saturationScale).coerceIn(0f, 1f), lightness)
            )
        )

    val text = onSurface
    return if (dark) {
        val background = tone(0.14f)
        copy(
            primary = text,
            onPrimary = background,
            primaryContainer = tone(0.86f, 0.2f),
            onPrimaryContainer = background,
            inversePrimary = primary,
            secondary = tone(0.82f, 0.25f),
            onSecondary = background,
            secondaryContainer = tone(0.30f),
            onSecondaryContainer = text,
            background = background,
            surface = background,
            surfaceVariant = tone(0.26f),
            onSurfaceVariant = tone(0.80f, 0.3f),
            surfaceTint = text,
            inverseSurface = text,
            inverseOnSurface = background,
            outline = tone(0.55f, 0.3f),
            outlineVariant = tone(0.30f, 0.5f),
            surfaceBright = tone(0.28f),
            surfaceDim = tone(0.12f),
            surfaceContainerLowest = tone(0.10f),
            surfaceContainerLow = tone(0.16f),
            surfaceContainer = tone(0.18f),
            surfaceContainerHigh = tone(0.22f),
            surfaceContainerHighest = tone(0.26f),
        )
    } else {
        val background = tone(0.90f)
        copy(
            primary = text,
            onPrimary = background,
            primaryContainer = tone(0.22f, 0.2f),
            onPrimaryContainer = background,
            inversePrimary = primary,
            secondary = tone(0.30f, 0.25f),
            onSecondary = background,
            secondaryContainer = tone(0.78f),
            onSecondaryContainer = text,
            background = background,
            surface = background,
            surfaceVariant = tone(0.82f),
            onSurfaceVariant = tone(0.28f, 0.3f),
            surfaceTint = text,
            inverseSurface = text,
            inverseOnSurface = background,
            outline = tone(0.45f, 0.3f),
            outlineVariant = tone(0.74f, 0.5f),
            surfaceBright = tone(0.95f),
            surfaceDim = tone(0.82f),
            surfaceContainerLowest = tone(0.96f),
            surfaceContainerLow = tone(0.92f),
            surfaceContainer = tone(0.88f),
            surfaceContainerHigh = tone(0.85f),
            surfaceContainerHighest = tone(0.82f),
        )
    }
}

/** The colors a fraction of the way from this scheme to [other], for the colors that change. */
internal fun ColorScheme.blendTo(other: ColorScheme, fraction: Float): ColorScheme =
    copy(
        primary = lerp(primary, other.primary, fraction),
        onPrimary = lerp(onPrimary, other.onPrimary, fraction),
        primaryContainer = lerp(primaryContainer, other.primaryContainer, fraction),
        onPrimaryContainer = lerp(onPrimaryContainer, other.onPrimaryContainer, fraction),
        inversePrimary = lerp(inversePrimary, other.inversePrimary, fraction),
        secondary = lerp(secondary, other.secondary, fraction),
        onSecondary = lerp(onSecondary, other.onSecondary, fraction),
        secondaryContainer = lerp(secondaryContainer, other.secondaryContainer, fraction),
        onSecondaryContainer = lerp(onSecondaryContainer, other.onSecondaryContainer, fraction),
        background = lerp(background, other.background, fraction),
        surface = lerp(surface, other.surface, fraction),
        surfaceVariant = lerp(surfaceVariant, other.surfaceVariant, fraction),
        onSurfaceVariant = lerp(onSurfaceVariant, other.onSurfaceVariant, fraction),
        surfaceTint = lerp(surfaceTint, other.surfaceTint, fraction),
        inverseSurface = lerp(inverseSurface, other.inverseSurface, fraction),
        inverseOnSurface = lerp(inverseOnSurface, other.inverseOnSurface, fraction),
        outline = lerp(outline, other.outline, fraction),
        outlineVariant = lerp(outlineVariant, other.outlineVariant, fraction),
        surfaceBright = lerp(surfaceBright, other.surfaceBright, fraction),
        surfaceDim = lerp(surfaceDim, other.surfaceDim, fraction),
        surfaceContainerLowest =
            lerp(surfaceContainerLowest, other.surfaceContainerLowest, fraction),
        surfaceContainerLow = lerp(surfaceContainerLow, other.surfaceContainerLow, fraction),
        surfaceContainer = lerp(surfaceContainer, other.surfaceContainer, fraction),
        surfaceContainerHigh = lerp(surfaceContainerHigh, other.surfaceContainerHigh, fraction),
        surfaceContainerHighest =
            lerp(surfaceContainerHighest, other.surfaceContainerHighest, fraction),
    )
