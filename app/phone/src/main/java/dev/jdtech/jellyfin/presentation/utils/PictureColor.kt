package dev.jdtech.jellyfin.presentation.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.get
import androidx.core.graphics.scale
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The main colour of the picture at [address], for what's tinted after it: a page, a show's band or
 * a channel's card. Null when the picture can't be loaded.
 */
suspend fun Context.pictureColor(address: Any): Color? =
    withContext(Dispatchers.IO) {
        val request =
            ImageRequest.Builder(this@pictureColor)
                .data(address)
                .size(SAMPLE)
                .allowHardware(false)
                .build()
        try {
            val result = SingletonImageLoader.get(this@pictureColor).execute(request)
            (result as? SuccessResult)?.image?.let { averageColor(it.toBitmap()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

/** The average of the picture's pixels, a little more saturated, as averages come out grey. */
private fun averageColor(bitmap: Bitmap): Color {
    val small = bitmap.scale(SIDE, SIDE)
    var red = 0
    var green = 0
    var blue = 0
    for (x in 0 until SIDE) {
        for (y in 0 until SIDE) {
            val pixel = small[x, y]
            red += AndroidColor.red(pixel)
            green += AndroidColor.green(pixel)
            blue += AndroidColor.blue(pixel)
        }
    }
    val count = SIDE * SIDE
    val hsv = FloatArray(3)
    AndroidColor.RGBToHSV(red / count, green / count, blue / count, hsv)
    hsv[1] = (hsv[1] * 1.4f).coerceAtMost(1f)
    return Color(AndroidColor.HSVToColor(hsv))
}

// The size the picture is read at, and what's averaged of it
private const val SAMPLE = 64
private const val SIDE = 8
