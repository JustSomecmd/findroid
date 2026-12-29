package dev.jdtech.jellyfin.utils

import android.view.View
import androidx.core.view.isInvisible
import androidx.media3.ui.TimeBar

/**
 * Takes [view] out of the way of the preview picture and the chapter's name, from when the seek bar
 * is dragged until it's let go. A tap on the bar leaves it where it is.
 */
class AsideWhileScrubbing(private val view: View) : TimeBar.OnScrubListener {
    override fun onScrubStart(timeBar: TimeBar, position: Long) = Unit

    override fun onScrubMove(timeBar: TimeBar, position: Long) {
        view.isInvisible = true
    }

    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
        view.isInvisible = false
    }
}
