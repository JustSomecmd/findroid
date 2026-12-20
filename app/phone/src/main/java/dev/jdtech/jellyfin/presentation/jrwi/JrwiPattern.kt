package dev.jdtech.jellyfin.presentation.jrwi

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.net.URI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** The site's background pattern, decoded, and how the site sizes it (`contain` on JRWI's). */
@Stable internal class JrwiPatternImage(val image: ImageBitmap, val size: String)

/**
 * The pattern under the JRWI pages, for what's drawn on them: set by [JrwiScaffold] for its page,
 * null when there's none to show.
 */
internal val LocalJrwiPattern = staticCompositionLocalOf<JrwiPatternImage?> { null }

// The last picture decoded, so each page doesn't decode it again
private var decoded: Pair<String, ImageBitmap>? = null

/**
 * The pattern decoded at no more pixels than the window can show: when each tile is drawn as wide
 * as the window ([fitted], as JRWI's `contain`), a picture wider than the screen's longer side is
 * decoded at a half, a quarter and so on, which takes a quarter, a sixteenth of the memory.
 */
private fun decodeForScreen(
    path: String,
    context: android.content.Context,
    fitted: Boolean,
): android.graphics.Bitmap? {
    // A tile at the picture's own size ("auto") needs every pixel
    if (!fitted) return BitmapFactory.decodeFile(path)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val metrics = context.resources.displayMetrics
    val widest = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= widest) sample *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}

/**
 * The site's background pattern as the archiver gives it (contract v0.39), kept on the phone and
 * asked for again once per run of the app; null while there's none, or the archiver's web app has
 * it switched off.
 */
@Composable
internal fun rememberJrwiPattern(): JrwiPatternImage? {
    val context = LocalContext.current
    val look = remember {
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                JrwiTaThumbsEntryPoint::class.java,
            )
            .jrwiSiteLook()
    }
    LaunchedEffect(look) { look.refresh() }
    val pattern by look.pattern.collectAsStateWithLifecycle()
    val file = pattern?.file
    val image by
        produceState(decoded?.takeIf { it.first == file }?.second, file) {
            if (file == null) {
                value = null
                return@produceState
            }
            if (value != null) return@produceState
            value =
                withContext(Dispatchers.IO) {
                    try {
                        decodeForScreen(
                                File(URI(file)).path,
                                context,
                                fitted = pattern?.size in setOf("contain", "cover", "100%"),
                            )
                            ?.asImageBitmap()
                    } catch (e: Exception) {
                        Timber.d(e, "Could not read the site's pattern")
                        null
                    }
                }
            value?.let { decoded = file to it }
        }
    val size = pattern?.size ?: "auto"
    return remember(image, size) { image?.let { JrwiPatternImage(it, size) } }
}

/**
 * The site's pattern drawn behind the content, recoloured for a page of [color]: the pattern is
 * made for the site's own page colour, so every colour in it is moved by as much as [color] differs
 * from that, keeping its lines as far from the page as on the site. It's laid as the site lays it,
 * from the top of the window and centred, as wide as the window with `contain`, so pieces drawn
 * apart (the Shows tab's bands, each in its own colour) meet as one pattern.
 *
 * With [fadeFrom], the page fades from that colour at the top to [color] at [fadeEnd] (given the
 * element's height, in pixels), along [fadeEasing], and the pattern follows it.
 */
internal fun Modifier.jrwiPattern(
    pattern: JrwiPatternImage?,
    color: Color,
    fadeFrom: Color? = null,
    fadeEnd: (Float) -> Float = { 0f },
    fadeEasing: (Float) -> Float = { it },
): Modifier =
    if (pattern == null) this
    else this then JrwiPatternElement(pattern, color, fadeFrom, fadeEnd, fadeEasing)

private data class JrwiPatternElement(
    val pattern: JrwiPatternImage,
    val color: Color,
    val fadeFrom: Color?,
    val fadeEnd: (Float) -> Float,
    val fadeEasing: (Float) -> Float,
) : ModifierNodeElement<JrwiPatternNode>() {
    override fun create() = JrwiPatternNode(pattern, color, fadeFrom, fadeEnd, fadeEasing)

    override fun update(node: JrwiPatternNode) {
        node.pattern = pattern
        node.color = color
        node.fadeFrom = fadeFrom
        node.fadeEnd = fadeEnd
        node.fadeEasing = fadeEasing
        node.invalidateDraw()
    }
}

private class JrwiPatternNode(
    var pattern: JrwiPatternImage,
    var color: Color,
    var fadeFrom: Color?,
    var fadeEnd: (Float) -> Float,
    var fadeEasing: (Float) -> Float,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var coordinates: LayoutCoordinates? = null

    // Moved on the screen, as a band in a scrolled list is: drawn again where it now is
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        coordinates?.takeIf { it.isAttached }?.let { drawPattern(it) }
        drawContent()
    }

    private fun DrawScope.drawPattern(coordinates: LayoutCoordinates) {
        val image = pattern.image
        if (image.width <= 0 || image.height <= 0) return
        val root = coordinates.findRootCoordinates()
        val at = root.localPositionOf(coordinates, Offset.Zero)
        val rootWidth = root.size.width.toFloat()
        val tileWidth: Float =
            when (pattern.size) {
                "contain",
                "cover",
                "100%" -> rootWidth
                // As many of the page's pixels as the picture's own, as in a browser
                else -> image.width * density
            }
        if (tileWidth <= 0f) return
        val tileHeight = tileWidth * image.height / image.width
        // The tiles' corner nearest the top left, in this element's own place
        val left = (rootWidth - tileWidth) / 2 - at.x
        val top = -at.y
        val firstX = left - ceil(left / tileWidth) * tileWidth
        val firstY = top - ceil(top / tileHeight) * tileHeight

        fun tiles(from: Float, to: Float, tint: Color) {
            val filter = shiftFor(tint)
            clipRect(top = from, bottom = to) {
                var y: Float = firstY + floor((from - firstY) / tileHeight) * tileHeight
                while (y < to) {
                    var x: Float = firstX
                    while (x < size.width) {
                        drawImage(
                            image = image,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(image.width, image.height),
                            dstOffset = IntOffset(x.roundToInt(), y.roundToInt()),
                            dstSize = IntSize(ceil(tileWidth).toInt(), ceil(tileHeight).toInt()),
                            colorFilter = filter,
                        )
                        x += tileWidth
                    }
                    y += tileHeight
                }
            }
        }

        val from = fadeFrom?.takeIf { it != color }
        val end = if (from == null) 0f else fadeEnd(size.height).coerceIn(0f, size.height)
        if (from != null && end > 0f) {
            // Strips along the fade, each in the page's colour at its middle
            val step = FADE_STRIP.toPx()
            var y = 0f
            while (y < end) {
                val next = (y + step).coerceAtMost(end)
                tiles(
                    y,
                    next,
                    lerp(from, color, fadeEasing(((y + next) / 2 / end).coerceIn(0f, 1f))),
                )
                y = next
            }
        }
        if (end < size.height) tiles(end, size.height, color)
    }
}

// How tall each strip of a fading page's pattern is, each in one colour
private val FADE_STRIP = 12.dp

/**
 * Moves every colour in the pattern by as much as [page] differs from the site's page colour, or
 * nothing for the site's own colour.
 */
private fun shiftFor(page: Color): ColorFilter? {
    if (page == JrwiColors.Background) return null
    val r = (page.red - JrwiColors.Background.red) * 255f
    val g = (page.green - JrwiColors.Background.green) * 255f
    val b = (page.blue - JrwiColors.Background.blue) * 255f
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1f,
                0f,
                0f,
                0f,
                r,
                0f,
                1f,
                0f,
                0f,
                g,
                0f,
                0f,
                1f,
                0f,
                b,
                0f,
                0f,
                0f,
                1f,
                0f,
            )
        )
    )
}
