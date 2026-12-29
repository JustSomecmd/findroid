package dev.jdtech.jellyfin.presentation.player

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * The room of the video player's bar. Holding one of the sleep timer's marks on it takes that, and
 * moves it along with the finger. Until then the bar has the touch as ever, and a seek it had begun
 * is called off. The moon can be taken off the bar that way, which turns the timer off.
 */
internal class SleepBarLayout
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    var pins: SleepPins? = null

    /** How far in from the sides the bar starts and ends, in pixels. */
    var inset = 0f

    /** Told when a finger takes a mark, and when it's let go. */
    var onHolding: (Boolean) -> Unit = {}

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = resources.displayMetrics.density
    private val reach = REACH_DP * density
    private var downX = 0f
    private var downY = 0f

    // What the finger is on, while it isn't known yet whether it stays there
    private var waiting: SleepPin? = null
    private var holding = false
    private val taking = Runnable { take() }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                release()
                downX = event.x
                downY = event.y
                waiting = pins?.near(along(event.x), reach / length())
                if (waiting != null) {
                    postDelayed(taking, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE ->
                if (holding) pins?.move(along(event.x), up = (downY - event.y) / density)
                else if (hypot(event.x - downX, event.y - downY) > slop) stopWaiting()
            MotionEvent.ACTION_POINTER_DOWN -> stopWaiting()
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> {
                stopWaiting()
                // Another finger going up is no matter
                if (holding && event.actionIndex == 0) {
                    pins?.letGo()
                    release()
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                stopWaiting()
                if (holding) {
                    release()
                    return true
                }
            }
        }
        if (holding) return true
        return super.dispatchTouchEvent(event) || waiting != null
    }

    private fun take() {
        val pin = waiting ?: return
        waiting = null
        holding = true
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
        // Media3's bar goes on showing the place it was touched at, until what plays moves on
        for (index in 0 until childCount) getChildAt(index).requestLayout()
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        pins?.take(pin, along(downX))
        onHolding(true)
    }

    private fun stopWaiting() {
        removeCallbacks(taking)
        waiting = null
    }

    private fun release() {
        stopWaiting()
        if (!holding) return
        holding = false
        pins?.drop()
        onHolding(false)
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun length() = (width - 2 * inset).coerceAtLeast(1f)

    private fun along(x: Float) = (x - inset) / length()

    companion object {
        /** How far from a mark's middle a finger still takes it: half of a finger's 48 dp. */
        const val REACH_DP = 24f
    }
}
