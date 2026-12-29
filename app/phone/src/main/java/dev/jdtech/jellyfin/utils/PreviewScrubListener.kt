package dev.jdtech.jellyfin.utils

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.media3.common.Player
import androidx.media3.ui.TimeBar
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import kotlinx.coroutines.Dispatchers
import timber.log.Timber

/**
 * While the seek bar is dragged, the picture of where the scrubber is, over it and kept beside the
 * ends of [timeBarView], whose bar starts and ends [inset] from its sides.
 */
class PreviewScrubListener(
    private val scrubbingPreview: ImageView,
    private val timeBarView: View,
    private val inset: Float,
    private val player: Player,
) : TimeBar.OnScrubListener {
    var currentTrickplay: Trickplay? = null
    private val roundedCorners = RoundedCornersTransformation(10f)
    private var currentBitMap: Bitmap? = null

    // Where the scrubber is while it's being dragged
    private var scrubbingAt: Long? = null

    override fun onScrubStart(timeBar: TimeBar, position: Long) {
        Timber.d("Scrubbing started at $position")

        if (currentTrickplay == null) {
            return
        }

        // Empty until its thumbnail is read, rather than showing what the last scrub left there
        scrubbingPreview.setImageDrawable(null)
        currentBitMap = null

        scrubbingPreview.visibility = View.VISIBLE
        onScrubMove(timeBar, position)
    }

    override fun onScrubMove(timeBar: TimeBar, position: Long) {
        Timber.d("Scrubbing to $position")

        try {
            val trickplay = currentTrickplay ?: return
            scrubbingAt = position
            // A thumbnail whose sheet is still to be read is shown once it is, if the scrubber is
            // still there. Until then the one before it stays
            val image =
                trickplay.image(position.div(trickplay.interval).toInt()) {
                    if (scrubbingAt == position) onScrubMove(timeBar, position)
                }

            val parent = scrubbingPreview.parent as ViewGroup

            val minX = scrubbingPreview.left
            val maxX = parent.width - parent.paddingRight

            val startX =
                placeOnBar(timeBarView, inset, position, player.duration) -
                    scrubbingPreview.width / 2
            val endX = startX + scrubbingPreview.width

            val layoutX =
                when {
                    startX >= minX && endX <= maxX -> startX
                    startX < minX -> minX
                    else -> maxX - scrubbingPreview.width
                }.toFloat()

            scrubbingPreview.x = layoutX

            if (image != null && currentBitMap != image) {
                scrubbingPreview.load(image) {
                    coroutineContext(Dispatchers.Main.immediate)
                    crossfade(false)
                    transformations(roundedCorners)
                }
                currentBitMap = image
            }
        } catch (e: Exception) {
            scrubbingPreview.visibility = View.GONE
            Timber.e(e)
        }
    }

    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
        Timber.d("Scrubbing stopped at $position")

        scrubbingAt = null
        scrubbingPreview.visibility = View.GONE
    }
}
