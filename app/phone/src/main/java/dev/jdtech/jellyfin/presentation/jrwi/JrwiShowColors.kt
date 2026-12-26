package dev.jdtech.jellyfin.presentation.jrwi

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.presentation.utils.pictureColor
import dev.jdtech.jellyfin.presentation.utils.rememberKept
import dev.jdtech.jellyfin.thumbs.JrwiShowPictures

/**
 * Each JRWI show's two colours: its main colour, behind its spread on the Shows tab, and its
 * accent, for the spread's number and count and in place of the purple on the show's page. Either
 * can be picked in the archiver's settings and kept; otherwise both come from the show's picture,
 * once it has been looked at.
 */
@Stable
class JrwiShowColors private constructor(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Picked, by show ID: main and accent, either missing when it comes from the picture
    private val pickedMain = mutableStateMapOf<String, Color>()
    private val pickedAccent = mutableStateMapOf<String, Color>()

    /** The average colour of each show's picture, by show ID, while the app runs. */
    val fromPicture = mutableStateMapOf<String, Color>()

    // Picks that come from the media coordinator, made on another device, show at once. Kept
    // here, as the preferences only hold a weak reference to their listeners
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        key?.let(::load)
    }

    init {
        prefs.all.keys.forEach(::load)
        prefs.registerOnSharedPreferenceChangeListener(changed)
    }

    private fun load(key: String) {
        val argb = if (prefs.contains(key)) prefs.all[key] as? Int else null
        val (map, show) =
            when {
                key.endsWith(MAIN) -> pickedMain to key.removeSuffix(MAIN)
                key.endsWith(ACCENT) -> pickedAccent to key.removeSuffix(ACCENT)
                else -> return
            }
        if (argb == null) map.remove(show) else map[show] = Color(argb)
    }

    fun pickedMain(showId: String): Color? = pickedMain[showId]

    fun pickedAccent(showId: String): Color? = pickedAccent[showId]

    /** The show's main colour: picked, or from its picture, or null before that's known. */
    fun main(showId: String): Color? =
        pickedMain[showId] ?: fromPicture[showId]?.let { spreadBackground(it) }

    /** The show's accent: picked, or from its picture, or null before that's known. */
    fun accent(showId: String): Color? =
        pickedAccent[showId] ?: fromPicture[showId]?.let { spreadHighlight(it) }

    /** Keeps [color] as the show's main colour, or goes back to its picture's with null. */
    fun setMain(showId: String, color: Color?) {
        if (color == null) pickedMain.remove(showId) else pickedMain[showId] = color
        prefs.edit {
            if (color == null) remove(showId + MAIN) else putInt(showId + MAIN, color.toArgb())
        }
    }

    /** Keeps [color] as the show's accent, or goes back to its picture's with null. */
    fun setAccent(showId: String, color: Color?) {
        if (color == null) pickedAccent.remove(showId) else pickedAccent[showId] = color
        prefs.edit {
            if (color == null) remove(showId + ACCENT) else putInt(showId + ACCENT, color.toArgb())
        }
    }

    companion object {
        private const val PREFS = "jrwi_show_colors"
        private const val MAIN = ".main"
        private const val ACCENT = ".accent"

        @Volatile private var instance: JrwiShowColors? = null

        fun get(context: Context): JrwiShowColors =
            instance
                ?: synchronized(this) {
                    instance ?: JrwiShowColors(context.applicationContext).also { instance = it }
                }
    }
}

@Composable
fun rememberJrwiShowColors(): JrwiShowColors {
    val context = LocalContext.current
    return remember { JrwiShowColors.get(context) }
}

/**
 * Finds the accent of [showId] in its picture kept on the phone, unless it's known already. Until
 * then, and for a show without a picture of its own, [JrwiShowColors.accent] has none.
 */
internal suspend fun JrwiShowColors.findAccent(
    context: Context,
    pictures: JrwiShowPictures,
    showId: String,
) {
    if (accent(showId) != null) return
    val picture = pictures.saved(showId) ?: return
    context.pictureColor(picture)?.let { fromPicture[showId] = it }
}

/**
 * The accent the players take from a show's: the same, lightened when it's too dark to be seen on
 * the players' purple. JRWI's own purple for null, a show whose accent isn't known.
 */
internal fun jrwiPlayerAccent(accent: Color?): Color {
    var argb = (accent ?: return JrwiPurple.Accent).copy(alpha = 1f).toArgb()
    val behind = JrwiPurple.Card.toArgb()
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    // Lighter in its own hue, rather than mixed with white, which would grey it
    while (hsl[2] < 1f && ColorUtils.calculateContrast(argb, behind) < PLAYER_ACCENT_CONTRAST) {
        hsl[2] = (hsl[2] + 0.02f).coerceAtMost(1f)
        argb = ColorUtils.HSLToColor(hsl)
    }
    return Color(argb)
}

// Enough for the time played, which is text in the accent
private const val PLAYER_ACCENT_CONTRAST = 4.5

/** The players' accent for an episode of [showId], as [jrwiPlayerAccent] has it. */
@Composable
internal fun rememberJrwiPlayerAccent(showId: String?): Color {
    val context = LocalContext.current
    val colors = rememberJrwiShowColors()
    val pictures = rememberKept { jrwiShowPictures() }
    val changes by pictures.changes.collectAsStateWithLifecycle()
    LaunchedEffect(showId, changes) {
        if (showId != null) colors.findAccent(context, pictures, showId)
    }
    return jrwiPlayerAccent(showId?.let(colors::accent))
}

/** A spread's band from a picture's colour: its hue, deep enough for white text on it. */
internal fun spreadBackground(color: Color): Color =
    withHsv(color) { hsv ->
        hsv[1] = keptSaturation(hsv[1], 0.35f, 0.75f)
        hsv[2] = 0.32f
    }

/** A spread's number and count from a picture's colour: the same hue, light. */
internal fun spreadHighlight(color: Color): Color =
    withHsv(color) { hsv ->
        hsv[1] = keptSaturation(hsv[1], 0.25f, 0.5f)
        hsv[2] = 1f
    }

/**
 * What a show's page has in place of the purple, from its accent: the accent's hue, as dark as the
 * purple is.
 */
internal fun showHeaderColor(accent: Color): Color =
    withHsv(accent) { hsv ->
        hsv[1] = keptSaturation(hsv[1], 0.45f, 0.85f)
        hsv[2] = 0.15f
    }

/**
 * A colour's saturation kept between [min] and [max], except a near grey one (a black and white
 * cover, a white accent), which stays grey: raised to [min], its faint and arbitrary hue (usually a
 * warm one) came out brown.
 */
private fun keptSaturation(saturation: Float, min: Float, max: Float): Float =
    if (saturation < NEAR_GREY) saturation else saturation.coerceIn(min, max)

// Below this saturation a colour counts as grey
private const val NEAR_GREY = 0.15f

private inline fun withHsv(color: Color, change: (FloatArray) -> Unit): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    change(hsv)
    return Color(android.graphics.Color.HSVToColor(hsv))
}
