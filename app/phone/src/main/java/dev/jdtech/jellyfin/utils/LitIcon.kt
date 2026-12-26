package dev.jdtech.jellyfin.utils

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * An icon with a part of it in another colour: [part] drawn over [whole], each in the tint it was
 * given. A LayerDrawable would do but for the button it's on, which tints or clears all its layers
 * alike, and copies them without their colour filters; this leaves the button's tint aside.
 */
class LitIcon(private val whole: Drawable, private val part: Drawable) : Drawable() {
    override fun draw(canvas: Canvas) {
        whole.draw(canvas)
        part.draw(canvas)
    }

    override fun onBoundsChange(bounds: Rect) {
        whole.bounds = bounds
        part.bounds = bounds
    }

    override fun getIntrinsicWidth(): Int = whole.intrinsicWidth

    override fun getIntrinsicHeight(): Int = whole.intrinsicHeight

    override fun setAlpha(alpha: Int) {
        whole.alpha = alpha
        part.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
