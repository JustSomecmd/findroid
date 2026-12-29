package dev.jdtech.jellyfin.presentation.player

import kotlin.math.max

/** How much of the picture shows: all of it, what fills the screen, or a part it's zoomed in on. */
internal enum class ZoomLevel {
    WHOLE,
    FILLED,
    CLOSE,
}

/**
 * The picture [scale] times the size it has when it's shown whole, with its middle [x] and [y]
 * pixels from the middle of the room it's in.
 */
internal data class ZoomPlace(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

/**
 * The room for a picture, and the picture's size in it when it's shown whole, in pixels: how far it
 * can be zoomed and moved there. Places in the room count from its middle.
 */
internal data class ZoomRoom(
    val roomWidth: Int,
    val roomHeight: Int,
    val width: Int,
    val height: Int,
) {
    private val fill = max(roomWidth / width.toFloat(), roomHeight / height.toFloat())

    /**
     * Whether there's a size that fills the room. Not where the picture has the room's shape
     * already, nor where most of it would be cut off, as of a wide video on an upright phone.
     */
    val canFill = fill > 1.01f && fill <= 2f

    /** Where the picture goes at [level], which for one zoomed in on is where it [was]. */
    fun placeAt(level: ZoomLevel, was: ZoomPlace = ZoomPlace()): ZoomPlace =
        when (level) {
            ZoomLevel.WHOLE -> ZoomPlace()
            ZoomLevel.FILLED -> if (canFill) ZoomPlace(fill) else ZoomPlace()
            ZoomLevel.CLOSE -> keptIn(was)
        }

    /**
     * The picture [by] times as large as at [place], with what was under the fingers' middle at
     * [fromX] and [fromY] still under it now it's at [toX] and [toY]. That can be past the room's
     * edges, which only what's shown is [kept in][keptIn]: a picture that's still small can't go
     * along with fingers at its side yet, and would be off from them once it's large.
     */
    fun pinched(
        place: ZoomPlace,
        by: Float,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
    ): ZoomPlace {
        val scale = (place.scale * by).coerceIn(1f, MOST)
        val grown = scale / place.scale
        return ZoomPlace(
            scale = scale,
            x = toX - (fromX - place.x) * grown,
            y = toY - (fromY - place.y) * grown,
        )
    }

    fun moved(place: ZoomPlace, byX: Float, byY: Float): ZoomPlace =
        keptIn(place.copy(x = place.x + byX, y = place.y + byY))

    /** The same part of the picture as [place] showed in [other], such as before a turn. */
    fun sameAs(place: ZoomPlace, other: ZoomRoom): ZoomPlace =
        keptIn(
            place.copy(
                x = place.x / other.width * width,
                y = place.y / other.height * height,
            )
        )

    /**
     * What a picture let go of at [place] comes to rest at, zoomed from [before]. Just short of or
     * past filling the room it does fill it, and a small pinch goes from whole to filled and back.
     */
    fun levelOf(place: ZoomPlace, before: ZoomLevel): ZoomLevel {
        if (!canFill) return if (place.scale < NEARLY_WHOLE) ZoomLevel.WHOLE else ZoomLevel.CLOSE
        if (place.scale > fill * NEARLY_FILLED) return ZoomLevel.CLOSE
        val fromWhole = (place.scale - 1f) / (fill - 1f)
        val enough =
            when (before) {
                ZoomLevel.WHOLE -> 0.25f
                ZoomLevel.FILLED -> 0.75f
                ZoomLevel.CLOSE -> 0.5f
            }
        return if (fromWhole > enough) ZoomLevel.FILLED else ZoomLevel.WHOLE
    }

    /**
     * [place] with no edge away from the room's, and a side that's shorter than the room's in its
     * middle.
     */
    fun keptIn(place: ZoomPlace): ZoomPlace {
        val alongX = max(0f, (width * place.scale - roomWidth) / 2f)
        val alongY = max(0f, (height * place.scale - roomHeight) / 2f)
        return place.copy(
            x = place.x.coerceIn(-alongX, alongX),
            y = place.y.coerceIn(-alongY, alongY),
        )
    }

    companion object {
        /** The most a picture is zoomed in, as in YouTube's app. */
        const val MOST = 8f
        private const val NEARLY_WHOLE = 1.05f
        private const val NEARLY_FILLED = 1.08f
    }
}
