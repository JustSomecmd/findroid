package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Coming back to a player that stands still: when another device saved a newer place for what it
 * has since this one last saved its own, it goes there. Nothing changes while it plays, as this
 * player is then the one saving. One for each player, which says itself where it [went][onMoved],
 * and closes when it was [finished][onFinished] there.
 */
class CatchUp(
    private val scope: CoroutineScope,
    private val places: PlaceSync,
    private val player: () -> Player?,
    private val nowPlaying: () -> Playing?,
    private val onFinished: () -> Unit,
    private val onMoved: (positionMs: Long) -> Unit,
) {
    private var job: Job? = null

    /** Looks for such a place, and calls [settled] once that's done, or there's nothing to do. */
    fun start(settled: () -> Unit = {}) {
        job?.cancel()
        val now = player()
        val playing = nowPlaying()
        if (now == null || playing == null || now.isPlaying) {
            settled()
            return
        }
        job = scope.launch {
            try {
                val left = places.lookElsewhere(playing, now.currentPosition) ?: return@launch
                val same = player() === now && nowPlaying()?.key == playing.key
                if (!same || now.isPlaying) return@launch
                if (left.finished) {
                    onFinished()
                } else {
                    now.seekTo(left.positionMs)
                    onMoved(left.positionMs)
                }
            } finally {
                settled()
            }
        }
    }
}
