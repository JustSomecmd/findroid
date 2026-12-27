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
import dev.jdtech.jellyfin.account.ShowColorPicks.ACCENT
import dev.jdtech.jellyfin.account.ShowColorPicks.MAIN
import dev.jdtech.jellyfin.account.ShowColorPicks.PREFS
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.presentation.utils.pictureColor
import dev.jdtech.jellyfin.presentation.utils.rememberKept
import dev.jdtech.jellyfin.thumbs.JrwiShowPictures

/**
 * Each JRWI show's two colours: its main colour, behind its spread on the Shows tab, and its
 * accent, for the spread's number and count and in place of the purple on the show's page. Either
 * can be picked in the archiver's settings; otherwise it comes from the show's poster.
 *
 * Set in two places only: by hand in the settings, and by [read], when a show is read from the
 * archive. Everything else, the players among it, only asks for them. A show with no poster of its
 * own has none, and keeps the purple.
 */
@Stable
class JrwiShowColors private constructor(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Picked, by show ID: main and accent, either missing when it comes from the poster
    private val pickedMain = mutableStateMapOf<String, Color>()
    private val pickedAccent = mutableStateMapOf<String, Color>()

    // The average colour of each show's poster, by show ID, kept with the file it was read from.
    // Apart from the picks, which are shared with the media coordinator
    private val posterPrefs = context.getSharedPreferences(POSTER_PREFS, Context.MODE_PRIVATE)
    private val fromPoster = mutableStateMapOf<String, Color>()

    // Picks that come from the media coordinator, made on another device, show at once. Kept
    // here, as the preferences only hold a weak reference to their listeners
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        key?.let(::load)
    }

    init {
        prefs.all.keys.forEach(::load)
        prefs.registerOnSharedPreferenceChangeListener(changed)
        posterPrefs.all.forEach { (key, value) ->
            if (key.endsWith(COLOR) && value is Int) {
                fromPoster[key.removeSuffix(COLOR)] = Color(value)
            }
        }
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

    /** The show's main colour: picked, or from its poster, or null without one. */
    fun main(showId: String): Color? =
        pickedMain[showId] ?: fromPoster[showId]?.let { spreadBackground(it) }

    /** The show's accent: picked, or from its poster, or null without one. */
    fun accent(showId: String): Color? =
        pickedAccent[showId] ?: fromPoster[showId]?.let { spreadHighlight(it) }

    /** Keeps [color] as the show's main colour, or goes back to its poster's with null. */
    fun setMain(showId: String, color: Color?) {
        if (color == null) pickedMain.remove(showId) else pickedMain[showId] = color
        prefs.edit {
            if (color == null) remove(showId + MAIN) else putInt(showId + MAIN, color.toArgb())
        }
    }

    /** Keeps [color] as the show's accent, or goes back to its poster's with null. */
    fun setAccent(showId: String, color: Color?) {
        if (color == null) pickedAccent.remove(showId) else pickedAccent[showId] = color
        prefs.edit {
            if (color == null) remove(showId + ACCENT) else putInt(showId + ACCENT, color.toArgb())
        }
    }

    /**
     * Works out the colours of [show], just read from the archive, from its poster: the first time,
     * and when the poster has changed since. With a colour picked by hand, a new poster changes
     * nothing until the user goes back to the poster's colours, which is [asked].
     */
    internal suspend fun read(
        context: Context,
        pictures: JrwiShowPictures,
        show: JrwiShow,
        asked: Boolean = false,
    ) {
        val picked = !asked && (show.id in pickedMain || show.id in pickedAccent)
        val known = show.id in fromPoster
        if (known && picked) return
        val own = show.poster ?: show.banner
        if (own == null) {
            // Its picture is the JRWI logo, whose colour says nothing about the show
            if (known && show.image != null) forget(show.id)
            return
        }
        val path = show.image ?: own
        val poster =
            if (path.startsWith("file:")) {
                // As kept with a download, for offline: no newer than what's been read
                if (known) return
                path
            } else {
                pictures.savedFrom(show.id, path)
                    ?: run {
                        pictures.refresh(show.id, path)
                        pictures.savedFrom(show.id, path)
                    }
                    ?: return
            }
        if (known && posterPrefs.getString(show.id + POSTER, null) == poster) return
        val color = context.pictureColor(poster) ?: return
        fromPoster[show.id] = color
        posterPrefs.edit {
            putInt(show.id + COLOR, color.toArgb())
            putString(show.id + POSTER, poster)
        }
    }

    private fun forget(showId: String) {
        fromPoster.remove(showId)
        posterPrefs.edit {
            remove(showId + COLOR)
            remove(showId + POSTER)
        }
    }

    companion object {
        private const val POSTER_PREFS = "jrwi_show_poster_colors"
        private const val COLOR = ".color"
        private const val POSTER = ".poster"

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

/** Has the colours of [shows], just read from the archive, worked out where they aren't yet. */
@Composable
internal fun ReadShowColors(shows: List<JrwiShow>) {
    val context = LocalContext.current
    val colors = rememberJrwiShowColors()
    val pictures = rememberKept { jrwiShowPictures() }
    // Again once a poster has come in, or was swapped for a new one
    val changes by pictures.changes.collectAsStateWithLifecycle()
    LaunchedEffect(shows, changes) { shows.forEach { colors.read(context, pictures, it) } }
}

/**
 * The accent the players take from a show's: the same, lightened when it's too dark to be read on
 * the players' purple or [on] the show's main colour, as the time played is. JRWI's own purple for
 * null, a show whose accent isn't known.
 */
internal fun jrwiPlayerAccent(accent: Color?, on: Color): Color =
    (accent ?: JrwiPurple.Accent).readableOn(JrwiPurple.Card).readableOn(on)

/**
 * Behind the turn being said in a transcript, and the video player's pills: the show's main colour,
 * a little lighter when it's too dark to stand out on the panel, and darker when [text] can't be
 * read on it, as a picked one can be any colour. The players' purple for null, a show whose main
 * colour isn't known.
 */
internal fun jrwiTurnColor(main: Color?, text: Color): Color {
    val panel = JrwiPanel.toArgb()
    return (main ?: return JrwiPurple.Card)
        .until(0.02f) { ColorUtils.calculateContrast(it, panel) >= TURN_CONTRAST }
        .until(-0.02f) { ColorUtils.calculateContrast(text.toArgb(), it) >= TEXT_CONTRAST }
}

/** This colour, lightened when it's too dark for text on [behind]. */
private fun Color.readableOn(behind: Color): Color =
    until(0.02f) { ColorUtils.calculateContrast(it, behind.toArgb()) >= TEXT_CONTRAST }

/**
 * This colour in steps of [step] lighter, or darker for one below 0, until it's [enough]: in its
 * own hue, rather than mixed with white, which would grey it.
 */
private inline fun Color.until(step: Float, enough: (argb: Int) -> Boolean): Color {
    val hsl = FloatArray(3)
    var argb = copy(alpha = 1f).toArgb()
    ColorUtils.colorToHSL(argb, hsl)
    val last = if (step > 0f) 1f else 0f
    while (hsl[2] != last && !enough(argb)) {
        hsl[2] = (hsl[2] + step).coerceIn(0f, 1f)
        argb = ColorUtils.HSLToColor(hsl)
    }
    return Color(argb)
}

/** The panel beside the video before a show's colour is in it. */
internal val JrwiPanel = Color(0xFF0E0F18)

// WCAG's for text, such as the time played, which is in the accent
private const val TEXT_CONTRAST = 4.5

// A block of colour that only has to be told from the panel around it
private const val TURN_CONTRAST = 1.4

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
