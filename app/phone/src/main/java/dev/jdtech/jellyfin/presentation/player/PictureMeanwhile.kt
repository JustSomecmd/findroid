package dev.jdtech.jellyfin.presentation.player

import android.widget.ImageView
import androidx.core.view.isVisible
import androidx.media3.common.Player
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay

/**
 * What's in the video's place while its own picture is loaded again, after only the sound played
 * with the app away: the preview picture of where it is now, from those for the bar, in [view].
 * Without any it stays black there.
 */
internal class PictureMeanwhile(private val view: ImageView, private val player: Player) {
    private var shown: Trickplay? = null

    /** The picture of this moment out of [pictures], or nothing when there are none. */
    fun show(pictures: Trickplay?) {
        view.animate().cancel()
        view.alpha = 1f
        view.isVisible = true
        // Not the one of another moment or video until this one is read
        view.setImageDrawable(null)
        shown = pictures
        if (pictures != null) place(pictures)
    }

    private fun place(pictures: Trickplay) {
        val index = (player.currentPosition / pictures.interval.coerceAtLeast(1)).toInt()
        pictures
            .image(index) { if (shown === pictures) place(pictures) }
            ?.let { view.setImageBitmap(it) }
    }

    /** The video has its own picture again. */
    fun hide() {
        shown = null
        if (!view.isVisible) return
        view
            .animate()
            .alpha(0f)
            .setDuration(FADE_MS)
            .withEndAction {
                view.isVisible = false
                view.setImageDrawable(null)
            }
            .start()
    }

    private companion object {
        const val FADE_MS = 200L
    }
}
