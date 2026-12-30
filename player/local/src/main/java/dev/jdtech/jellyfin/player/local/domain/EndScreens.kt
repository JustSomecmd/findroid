package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.tubearchivist.TaNextVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the video player shows once a video is over, before anything else plays. */
sealed interface EndScreen {
    /** Whether anybody is still watching, after the video called [title]. */
    data class StillWatching(val title: String) : EndScreen

    /** More of the [channel] to go on to. */
    data class MoreVideos(
        val channel: String,
        val videos: List<TaNextVideo>,
        /** Until the first of them plays; null while nothing plays by itself. */
        val secondsLeft: Int?,
    ) : EndScreen
}

/**
 * The screens at the end of a video in the video player, one at a time: whether anybody is still
 * watching, and more of the channel, of which the first plays after a few seconds. The player
 * decides when they show and plays what's picked.
 */
class EndScreens(private val scope: CoroutineScope) {
    private val _shown = MutableStateFlow<EndScreen?>(null)

    /** The one showing, or null while there's none. */
    val shown: StateFlow<EndScreen?> = _shown.asStateFlow()

    private var countdown: Job? = null
    private var onStillWatching: () -> Unit = {}
    private var onTimeUp: () -> Unit = {}

    /** Asks whether anybody is still watching after [title], and goes [on] once somebody is. */
    fun askStillWatching(title: String, on: () -> Unit) {
        close()
        onStillWatching = on
        _shown.value = EndScreen.StillWatching(title)
    }

    /** Somebody is. */
    fun stillWatching() {
        if (_shown.value !is EndScreen.StillWatching) return
        close()
        onStillWatching()
    }

    /**
     * Offers [videos], more of the [channel]. With [timed], the first is to be played by [onTimeUp]
     * when nothing was picked within a few seconds.
     */
    fun offer(channel: String, videos: List<TaNextVideo>, timed: Boolean, onTimeUp: () -> Unit) {
        close()
        this.onTimeUp = onTimeUp
        _shown.value = EndScreen.MoreVideos(channel, videos, secondsLeft = null)
        if (timed) startTimer()
    }

    /** The seconds until the first video plays run, from the start. */
    fun startTimer() {
        val offered = _shown.value as? EndScreen.MoreVideos ?: return
        countdown?.cancel()
        countdown = scope.launch {
            for (left in ANSWER_SECONDS downTo 1) {
                _shown.value = offered.copy(secondsLeft = left)
                delay(1_000)
            }
            onTimeUp()
        }
    }

    /** Nothing plays by itself any more: the videos stay until one is picked. */
    fun stopTimer() {
        countdown?.cancel()
        (_shown.value as? EndScreen.MoreVideos)?.let { _shown.value = it.copy(secondsLeft = null) }
    }

    /** Takes away what shows, and nothing plays by itself any more. */
    fun close() {
        countdown?.cancel()
        _shown.value = null
    }
}
