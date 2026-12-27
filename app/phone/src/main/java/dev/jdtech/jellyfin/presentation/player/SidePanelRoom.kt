package dev.jdtech.jellyfin.presentation.player

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import kotlin.math.max
import kotlin.math.min

/**
 * The room beside the video for what's read there ([SidePanel]): the video, and what's shown over
 * it, such as the volume while it's changed, move over in [root], gliding as the panel slides in or
 * out.
 */
internal class SidePanelRoom(private val root: ViewGroup) {
    /** At the side ([wide]) or the bottom, and how wide or tall in pixels. */
    data class Space(val wide: Boolean, val size: Int)

    /** Where the panel goes, on the screen as it was held when it last opened or turned. */
    var space by mutableStateOf(Space(wide = true, size = 0))
        private set

    // How far the video is moved over now, and the animation doing it
    private var shownPx = 0
    private var animator: ValueAnimator? = null

    // The margins each view of the screen had before
    private val plainMargins = HashMap<View, IntArray>()

    fun open() {
        space = spaceNow()
        makeRoom(space.size, animate = true)
    }

    fun close(animate: Boolean) = makeRoom(0, animate)

    /** The screen turned: the panel moves to its side or bottom, if it's [stillOpen] by then. */
    fun screenTurned(stillOpen: () -> Boolean) {
        root.doOnNextLayout {
            if (!stillOpen()) return@doOnNextLayout
            makeRoom(0, animate = false)
            space = spaceNow()
            makeRoom(space.size, animate = false)
        }
    }

    /**
     * On the screen as it's held now: at the side, at most 40% of a screen wider than tall; or at
     * the bottom, below the video at the screen's width and room for its controls.
     */
    private fun spaceNow(): Space {
        val metrics = root.resources.displayMetrics
        val width = root.width.takeIf { it > 0 } ?: metrics.widthPixels
        val height = root.height.takeIf { it > 0 } ?: metrics.heightPixels
        val density = metrics.density
        return if (width > height) {
            Space(wide = true, size = min(width * 0.4f, MAX_WIDTH_DP * density).toInt())
        } else {
            val video = (width * 9f / 16f + CONTROLS_DP * density).toInt()
            val player = max(video, (height * 0.4f).toInt()).coerceAtMost((height * 0.6f).toInt())
            Space(wide = false, size = height - player)
        }
    }

    private fun makeRoom(px: Int, animate: Boolean) {
        animator?.cancel()
        animator = null
        val wide = space.wide
        if (!animate || shownPx == px) {
            moveOver(px, wide)
            return
        }
        animator =
            ValueAnimator.ofInt(shownPx, px).apply {
                duration = SLIDE_MS
                // As the panel's slide: Material's fast out, slow in
                interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
                addUpdateListener { moveOver(it.animatedValue as Int, wide) }
                start()
            }
    }

    private fun moveOver(px: Int, wide: Boolean) {
        shownPx = px
        for (child in root.children) {
            // The panels themselves stay over the whole screen
            if (child is ComposeView) continue
            val params = child.layoutParams as? FrameLayout.LayoutParams ?: continue
            val plain =
                plainMargins.getOrPut(child) { intArrayOf(params.marginEnd, params.bottomMargin) }
            params.marginEnd = plain[0] + if (wide) px else 0
            params.bottomMargin = plain[1] + if (wide) 0 else px
            child.layoutParams = params
        }
    }

    companion object {
        /** How long the panel slides, and the video with it. */
        const val SLIDE_MS = 250L

        // At the side at most this wide, and below the video this much room is left for its
        // controls
        private const val MAX_WIDTH_DP = 420
        private const val CONTROLS_DP = 120
    }
}
