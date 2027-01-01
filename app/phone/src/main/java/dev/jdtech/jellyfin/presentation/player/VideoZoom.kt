package dev.jdtech.jellyfin.presentation.player

import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as Media3R
import dev.jdtech.jellyfin.R
import kotlin.math.abs
import kotlin.math.hypot

/**
 * How far the video is zoomed in and which part of it shows. It's the picture alone that grows: the
 * subtitles, the controls and all else over it stay as they are.
 */
internal class VideoZoom(private val playerView: PlayerView, startsFilled: Boolean) {
    private val frame = playerView.findViewById<ViewGroup>(Media3R.id.exo_content_frame)

    // The video, and what's in its place before it has a picture
    private val pictures: List<View> =
        listOfNotNull(
            playerView.videoSurfaceView,
            playerView.findViewById(Media3R.id.exo_shutter),
            playerView.findViewById(R.id.picture_meanwhile),
            playerView.findViewById(Media3R.id.exo_artwork),
        )

    private var room: ZoomRoom? = null
    private var place = ZoomPlace()
    private var level = if (startsFilled) ZoomLevel.FILLED else ZoomLevel.WHOLE

    // Whole or filled, whichever was last: what a video starts with
    private var usual = level

    // Where it was when a pinch began, which decides what a small one does
    private var before = level

    // Where the fingers of a pinch have it, which can be past the edges it's kept in
    private var pinched: ZoomPlace? = null

    // What it was before it had to be shown whole for a while
    private var kept: Kept? = null
    private var videoId: String? = null
    private var animator: ValueAnimator? = null

    private class Kept(val level: ZoomLevel, val place: ZoomPlace, val room: ZoomRoom?)

    init {
        // The picture grows past the place it has when it's whole, up to the player's edges. Each
        // cuts off what's in it: the frame its pictures, and the player the frame
        frame.clipChildren = false
        playerView.clipChildren = false
        playerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> followRoom() }
        followRoom()
    }

    /** Whether it's zoomed in on a part, so a finger moves the picture. */
    val isClose: Boolean
        get() = level == ZoomLevel.CLOSE

    /** How large it is now, against the whole picture. */
    val scale: Float
        get() = place.scale

    /** What it comes to rest at when it's let go of now. */
    val levelNow: ZoomLevel
        get() = room?.levelOf(place, before) ?: level

    fun startPinch() {
        animator?.cancel()
        before = level
        pinched = null
    }

    /**
     * The fingers' middle went from [fromX] and [fromY] to [toX] and [toY] in the player's view,
     * and they're [by] times as far apart.
     */
    fun pinch(by: Float, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val room = room ?: return
        val middleX = room.roomWidth / 2f
        val middleY = room.roomHeight / 2f
        val to =
            room.pinched(
                place = pinched ?: place,
                by = by,
                fromX = fromX - middleX,
                fromY = fromY - middleY,
                toX = toX - middleX,
                toY = toY - middleY,
            )
        pinched = to
        show(room.keptIn(to))
    }

    fun move(byX: Float, byY: Float) {
        pinched = null
        room?.let { show(it.moved(place, byX, byY)) }
    }

    /** The fingers are off the screen: a picture that's nearly whole or filled goes there. */
    fun settle() {
        val room = room ?: return
        level = levelNow
        if (level == ZoomLevel.CLOSE) return
        // Where it can't fill the screen, whole says nothing about where it can
        if (room.canFill) usual = level else level = usual
        glideTo(room.placeAt(level))
    }

    /** Shows it whole, as beside a panel or in the small window, until [resume]. */
    fun pause() {
        if (kept != null) return
        kept = Kept(level, place, room)
        level = ZoomLevel.WHOLE
        animator?.cancel()
        show(ZoomPlace())
    }

    /** Back to how it was before [pause], unless it was zoomed since. */
    fun resume() {
        val was = kept ?: return
        kept = null
        val room = room
        if (level != ZoomLevel.WHOLE || room == null) return
        level = was.level
        val then = was.room
        show(room.placeAt(level, if (then == null) was.place else room.sameAs(was.place, then)))
    }

    /** Another video starts as usual, not at the part that was looked at in the last one. */
    fun follow(id: String?) {
        if (id == null || id == videoId) return
        videoId = id
        kept = kept?.let { if (it.level == ZoomLevel.CLOSE) Kept(usual, ZoomPlace(), null) else it }
        if (level != ZoomLevel.CLOSE) return
        animator?.cancel()
        level = usual
        show(room?.placeAt(level) ?: ZoomPlace())
    }

    // The screen turned, a panel slid in or out, or the video has another shape
    private fun followRoom() {
        if (frame.width == 0 || frame.height == 0) return
        val now = ZoomRoom(playerView.width, playerView.height, frame.width, frame.height)
        val then = room
        if (now == then) return
        room = now
        animator?.cancel()
        show(now.placeAt(level, if (then == null) place else now.sameAs(place, then)))
    }

    private fun glideTo(target: ZoomPlace) {
        animator?.cancel()
        val from = place
        if (from == target) return
        animator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = GLIDE_MS
                // Material's fast out, slow in, as the panel's
                interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
                addUpdateListener {
                    val part = it.animatedValue as Float
                    show(
                        ZoomPlace(
                            scale = from.scale + (target.scale - from.scale) * part,
                            x = from.x + (target.x - from.x) * part,
                            y = from.y + (target.y - from.y) * part,
                        )
                    )
                }
                start()
            }
    }

    private fun show(to: ZoomPlace) {
        place = to
        for (picture in pictures) {
            picture.scaleX = to.scale
            picture.scaleY = to.scale
            picture.translationX = to.x
            picture.translationY = to.y
        }
    }

    private companion object {
        const val GLIDE_MS = 200L
    }
}

/**
 * Two fingers zoom the video and move it along, and one moves it while it's zoomed in. One gesture
 * goes from the first finger down to the last one up.
 */
internal class VideoZoomGesture(
    playerView: PlayerView,
    private val zoom: VideoZoom,
    /** Not while the screen is locked, or a finger is doing something else already. */
    private val mayStart: () -> Boolean,
    /** Told as it's zoomed. */
    private val onZoom: () -> Unit,
) {
    private val slop = ViewConfiguration.get(playerView.context).scaledTouchSlop

    private enum class Doing {
        NOTHING,
        /** Two fingers are down, or were in this gesture. */
        PINCHING,
        /** One finger moves the picture. */
        MOVING,
    }

    private var doing = Doing.NOTHING

    // Whether the fingers moved far enough to mean it
    private var moved = false

    // The fingers' middle, and how far they are from it, when last looked at
    private var x = 0f
    private var y = 0f
    private var span = 0f

    /** Whether [event] is part of a zoom, so nothing else should do anything with it. */
    fun onTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                doing = Doing.NOTHING
                moved = false
                look(event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (doing == Doing.NOTHING && mayStart()) doing = Doing.PINCHING
                if (doing == Doing.MOVING) doing = Doing.PINCHING
                look(event)
            }
            MotionEvent.ACTION_POINTER_UP -> look(event, lifted = event.actionIndex)
            MotionEvent.ACTION_MOVE -> follow(event)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val wasZooming = doing != Doing.NOTHING
                if (wasZooming && moved) zoom.settle()
                doing = Doing.NOTHING
                return wasZooming
            }
        }
        return doing != Doing.NOTHING
    }

    private fun follow(event: MotionEvent) {
        val far = distance(event)
        if (doing == Doing.NOTHING) {
            if (event.pointerCount > 1 || !zoom.isClose || far < slop || !mayStart()) return
            doing = Doing.MOVING
        }
        if (!moved) {
            if (far < slop) return
            moved = true
            zoom.startPinch()
            // Without what it took to mean it, so it doesn't jump by that. All else counts, as a
            // quick pinch can be over in one step
            val (nowX, nowY, nowSpan) = middle(event, lifted = -1)
            val part = slop / far
            x += (nowX - x) * part
            y += (nowY - y) * part
            span += (nowSpan - span) * part
        }
        val fromX = x
        val fromY = y
        val fromSpan = span
        look(event)
        if (event.pointerCount > 1 && fromSpan > 0f && span > 0f) {
            zoom.pinch(span / fromSpan, fromX, fromY, x, y)
            onZoom()
        } else {
            zoom.move(x - fromX, y - fromY)
        }
    }

    /** How far the fingers went since they were last looked at, along or apart. */
    private fun distance(event: MotionEvent): Float {
        val (nowX, nowY, nowSpan) = middle(event, lifted = -1)
        val along = if (doing == Doing.PINCHING && !zoom.isClose) 0f else hypot(nowX - x, nowY - y)
        return maxOf(along, abs(nowSpan - span))
    }

    private fun look(event: MotionEvent, lifted: Int = -1) {
        val (nowX, nowY, nowSpan) = middle(event, lifted)
        x = nowX
        y = nowY
        span = nowSpan
    }

    /** The middle of the fingers but the one [lifted], and how far they are from it on average. */
    private fun middle(event: MotionEvent, lifted: Int): Triple<Float, Float, Float> {
        val fingers = (0 until event.pointerCount).filter { it != lifted }
        val middleX = fingers.map(event::getX).average().toFloat()
        val middleY = fingers.map(event::getY).average().toFloat()
        val apart = fingers.map { hypot(event.getX(it) - middleX, event.getY(it) - middleY) }
        return Triple(middleX, middleY, apart.average().toFloat())
    }
}
