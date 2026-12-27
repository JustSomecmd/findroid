package dev.jdtech.jellyfin.presentation.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils

/** The color each accent preset is made from, by its value in the settings. */
private val accentSeeds =
    mapOf(
        "tubearchivist" to Color(0xFF259485),
        "jellyfin_blue" to Color(0xFF00A4DC),
        "jellyfin_purple" to Color(0xFFAA5CC3),
        "red" to Color(0xFFE53935),
        "orange" to Color(0xFFF4511E),
        "amber" to Color(0xFFFFB300),
        "green" to Color(0xFF43A047),
        "pink" to Color(0xFFD81B60),
        "rose" to Color(0xFFF06292),
        "crimson" to Color(0xFFB71C1C),
        "coral" to Color(0xFFFF7961),
        "deep_orange" to Color(0xFFE64A19),
        "yellow" to Color(0xFFFDD835),
        "lime" to Color(0xFFC0CA33),
        "mint" to Color(0xFF26C6A0),
        "emerald" to Color(0xFF00897B),
        "cyan" to Color(0xFF00ACC1),
        "sky" to Color(0xFF4FC3F7),
        "blue" to Color(0xFF1E88E5),
        "indigo" to Color(0xFF3949AB),
        "violet" to Color(0xFF7E57C2),
        "lavender" to Color(0xFFB39DDB),
        "magenta" to Color(0xFFC2185B),
        "brown" to Color(0xFF8D6E63),
        "slate" to Color(0xFF607D8B),
    )

/**
 * The color an accent setting is made from: a preset's, or a color of its own written as `#RRGGBB`.
 * Null for the app's own colors.
 */
fun accentSeed(accent: String): Color? = accentSeeds[accent] ?: parseAccentHex(accent)

/** A `#RRGGBB` (or `RRGGBB`, or `#RGB`) color, opaque; null when it isn't one. */
fun parseAccentHex(text: String): Color? {
    var hex = text.trim().removePrefix("#")
    if (hex.length == 3) hex = hex.map { "$it$it" }.joinToString("")
    if (hex.length != 6 || hex.any { it !in "0123456789abcdefABCDEF" }) return null
    return Color(0xFF000000 or hex.toLong(16))
}

/** The color as `#RRGGBB`, as a custom accent is kept. */
fun Color.toAccentHex(): String = "#%06X".format(toArgb() and 0xFFFFFF)

/**
 * The color scheme with its accent colors (buttons, highlights, the selected tab) made from a
 * preset, keeping the backgrounds and text as they are. The app's own colors for "default".
 */
fun ColorScheme.withAccent(accent: String, dark: Boolean): ColorScheme {
    val seed = accentSeed(accent) ?: return this
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val hue = hsl[0]
    val saturation = hsl[1]

    // A color of the same hue at a given lightness, from 0 to 1
    fun tone(lightness: Float, saturationScale: Float = 1f): Color =
        Color(
            ColorUtils.HSLToColor(
                floatArrayOf(hue, (saturation * saturationScale).coerceIn(0f, 1f), lightness)
            )
        )

    return if (dark) {
        copy(
            primary = tone(0.72f, 0.75f),
            onPrimary = tone(0.14f),
            primaryContainer = tone(0.27f, 0.8f),
            onPrimaryContainer = tone(0.88f, 0.8f),
            inversePrimary = tone(0.38f),
            secondary = tone(0.75f, 0.3f),
            onSecondary = tone(0.16f, 0.3f),
            secondaryContainer = tone(0.26f, 0.35f),
            onSecondaryContainer = tone(0.88f, 0.4f),
            surfaceTint = tone(0.72f, 0.75f),
        )
    } else {
        copy(
            primary = tone(0.36f),
            onPrimary = Color.White,
            primaryContainer = tone(0.88f, 0.8f),
            onPrimaryContainer = tone(0.12f),
            inversePrimary = tone(0.75f, 0.75f),
            secondary = tone(0.38f, 0.3f),
            onSecondary = Color.White,
            secondaryContainer = tone(0.88f, 0.35f),
            onSecondaryContainer = tone(0.12f, 0.4f),
            surfaceTint = tone(0.36f),
        )
    }
}

/**
 * The app's colors: the phone's own with [dynamicColor], or else the app's, with [accent] in both.
 */
fun appColorScheme(
    context: Context,
    dark: Boolean,
    dynamicColor: Boolean,
    accent: String,
): ColorScheme =
    when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkScheme
        else -> lightScheme
    }.withAccent(accent, dark)
