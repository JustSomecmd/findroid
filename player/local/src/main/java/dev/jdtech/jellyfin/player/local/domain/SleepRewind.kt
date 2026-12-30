package dev.jdtech.jellyfin.player.local.domain

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.jdtech.jellyfin.settings.domain.Constants
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Goes back in what played by as much as the settings say, for who fell asleep to it: by itself
 * once the sleep timer has stopped the player, and with its button before that, as if it had
 * stopped then. The same for both players; [T] is what one needs to play something again ([Host]).
 *
 * Not by itself when they paused what played or left it on their own ([pausedByHand]), as they
 * weren't asleep then.
 *
 * That can be in the video before, or the one before that. It then counts as not finished, and what
 * started after it as not started. The way back from there is offered ([WayBack]).
 *
 * It listens to the player before the player's own listener does, as that one can start something
 * else at the end of a video.
 */
class SleepRewind<T : Any>(
    private val scope: CoroutineScope,
    private val settings: SleepSettings,
    private val sleep: SleepTimerControl,
    private val places: PlaceSync,
    private val wayBack: WayBack,
    private val host: Host<T>,
) : Player.Listener {
    /** The player, for what each does its own way. */
    interface Host<T> {
        /** Null while there's none. */
        val player: Player?

        /** What plays now, to play it again later. */
        fun current(): T?

        fun nowPlaying(): Playing?

        /** Saves the place it went to, in what was playing anyway. */
        fun savePlace()

        /**
         * Plays [what] from [positionMs], or has it wait there when it isn't [playing]. [later]
         * follows it again, the last one first.
         */
        suspend fun play(what: T, positionMs: Long, playing: Boolean, later: List<T>)

        /** [what] is at [place] now: takes back what came of playing it further than that. */
        fun wentBack(what: T, playing: Playing?, place: Place)

        /** [what] has played to its end after all. */
        fun finished(what: T, playing: Playing?)
    }

    /** Something that played: known by its end, or as it's gone back from. */
    private class Played<T> {
        var what: T? = null
        var playing: Playing? = null
        var durationMs: Long? = null
    }

    private val trail = PlayedTrail<Played<T>>()
    private var ended = false
    private var follows = false

    /** Whether the player stands still because it was paused by hand, or the app was left. */
    var pausedByHand = false
        private set

    /** While it goes to another video, when the place of the one it leaves isn't to be saved. */
    var going = false
        private set

    private val _wanted = MutableStateFlow(false)

    /** Whether to go back this time, where the setting is to [ask][asks] each time. */
    val wanted: StateFlow<Boolean> = _wanted.asStateFlow()

    /** Answers that, as the timer is set or later on. */
    fun want(goesBack: Boolean) {
        _wanted.value = goesBack
    }

    /** The timer that runs, for the other player to go on with; this one is without it then. */
    fun handOver(): RunningSleep? {
        val timer = sleep.timer.value ?: return null
        return RunningSleep(timer, sleep.setAtMs, wanted.value, pickedMs).also { sleep.cancel() }
    }

    /** Goes on with the timer the other player [handed over][handOver]. */
    fun takeOver(running: RunningSleep) {
        want(running.goesBack)
        picked = running.goesBackByMs?.let { Picked(running.setAtMs, it) }
        sleep.takeOver(running)
    }

    val asks: Boolean
        get() = settings.rewinds == Constants.SleepRewind.ASK

    /** How far to go back [by][byMs], picked by hand for the timer that was set at [setAtMs]. */
    private class Picked(val setAtMs: Long, val byMs: Long)

    private var picked: Picked? = null

    // Only for that timer: the next one goes by the settings again
    private val pickedMs: Long?
        get() = picked?.takeIf { it.setAtMs == sleep.setAtMs }?.byMs

    /** Goes back by [backMs] of what was heard this time, whatever the settings say. */
    fun goBackBy(backMs: Long) {
        picked = Picked(sleep.setAtMs, backMs)
    }

    /** Whether it goes back once the timer is done. */
    val isOn: Boolean
        get() = settings.rewinds == Constants.SleepRewind.ON || (asks && wanted.value)

    /** How far that is: what the settings say, or what was picked for this timer. */
    val length: SleepRewindLength
        get() = pickedMs?.let { SleepRewindLength.Minutes(inMinutes(it)) } ?: settings.rewindLength

    /** How far it would go back now, in minutes; 0 while that's off. */
    val minutes: Int
        get() = inMinutes(byMs())

    private fun inMinutes(ms: Long) = (ms / MILLIS_PER_MINUTE.toFloat()).roundToInt()

    /**
     * How far it goes back, 0 while that's off: from where it is, or from where the timer stops it,
     * with [toComeMs] of what plays still to come before that.
     */
    private fun byMs(toComeMs: Long = 0): Long {
        if (!isOn) return 0
        pickedMs?.let {
            return it
        }
        return when (val length = settings.rewindLength) {
            is SleepRewindLength.Minutes -> length.minutes * MILLIS_PER_MINUTE
            is SleepRewindLength.Share ->
                heardInLast(length.percent, toComeMs).coerceAtLeast(MILLIS_PER_MINUTE)
        }
    }

    /** How much is heard in the last [percent] of the time from when the timer was set. */
    private fun heardInLast(percent: Int, toComeMs: Long): Long {
        val player = host.player ?: return 0
        val speed = player.playbackParameters.speed
        val clockMs = SystemClock.elapsedRealtime()
        val endMs = clockMs + (toComeMs / speed).toLong()
        val fromMs = endMs - (endMs - sleep.setAtMs) * percent / 100
        // That moment may still be to come
        if (fromMs >= clockMs) return ((endMs - fromMs) * speed).toLong()
        return toComeMs + heard.since(fromMs, trail.heardMs(player.currentPosition))
    }

    /**
     * Where in what plays it lands once the timer has stopped it at [stopsAtMs], when it plays on
     * as it does now, or when it goes back by [backMs]. Null while that's off, and when that's in
     * what played before.
     */
    fun landsAtMs(stopsAtMs: Long, backMs: Long? = null): Long? {
        val nowMs = host.player?.currentPosition ?: return null
        if (!isOn) return null
        val toComeMs = (stopsAtMs - nowMs).coerceAtLeast(0)
        val goesBackMs = backMs ?: byMs(toComeMs)
        return if (goesBackMs <= toComeMs) stopsAtMs - goesBackMs
        else trail.placeBack(nowMs, goesBackMs - toComeMs)
    }

    /**
     * How far back it is to [placeMs] from where the timer stops what plays, at [stopsAtMs]: by
     * what was heard, as [goBackBy] takes it, and a minute at least.
     */
    fun backMsTo(placeMs: Long, stopsAtMs: Long): Long? {
        val nowMs = host.player?.currentPosition ?: return null
        val toComeMs = (stopsAtMs - nowMs).coerceAtLeast(0)
        val backMs =
            if (placeMs >= nowMs) stopsAtMs - placeMs
            else toComeMs + trail.heardSince(nowMs, placeMs)
        return backMs.coerceAtLeast(MILLIS_PER_MINUTE)
    }

    private val heard = HeardOverTime()

    init {
        // Kept until the next time it's set, as it goes back once the timer is done
        scope.launch {
            sleep.timer
                .map { it != null }
                .distinctUntilChanged()
                .collectLatest { on ->
                    if (!on) return@collectLatest
                    heard.restart()
                    while (true) {
                        host.player?.let {
                            heard.note(
                                SystemClock.elapsedRealtime(),
                                trail.heardMs(it.currentPosition),
                            )
                        }
                        delay(HEARD_EVERY_MS)
                    }
                }
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val atEnd = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
        if (!playWhenReady && atEnd) atEnd()
        pausedByHand = !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) atEnd()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) ended = false
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId) {
            trail.moved(oldPosition.positionMs, newPosition.positionMs)
            ended = false
        } else {
            trail.left(oldPosition.positionMs)
            // Picked by hand before the end, it isn't gone back from
            follows = ended
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val position = host.player?.currentPosition
        val followed = follows
        ended = false
        follows = false
        if (mediaItem == null || position == null) return
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        trail.start(mediaItem.mediaId, position, followed) { Played() }
    }

    /** A seek took what plays to its end, where the player paused it: as if it had played there. */
    fun takenToEnd() {
        pausedByHand = false
        atEnd()
    }

    private fun atEnd() {
        ended = true
        note()
    }

    /** Notes what plays, while the player still knows it. */
    private fun note() {
        val played = trail.current ?: return
        played.what = host.current()
        played.playing = host.nowPlaying()
        played.durationMs = host.player?.duration?.takeIf { it > 0 }
    }

    /** Goes back, and plays on from there, or waits there without [playOn]. */
    fun back(playOn: Boolean) {
        val player = host.player ?: return
        val byMs = byMs()
        if (byMs == 0L || going) return
        if (!playOn) player.pause()
        note()
        val fromMs = player.currentPosition
        val spot = trail.back(fromMs, byMs) ?: return
        if (spot.later.isEmpty()) backWithin(player, spot, fromMs, playOn)
        else backInto(player, spot, fromMs, playOn)
    }

    private fun backWithin(
        player: Player,
        spot: PlayedTrail.Spot<Played<T>>,
        fromMs: Long,
        playOn: Boolean,
    ) {
        player.seekTo(spot.positionMs)
        if (playOn) player.play()
        host.savePlace()
        wentBack(spot.what, spot.positionMs)
        wayBack.offer(fromMs) {
            host.player?.let {
                it.seekTo(fromMs)
                it.play()
            }
        }
    }

    /** Into a video before the one playing. */
    private fun backInto(
        player: Player,
        spot: PlayedTrail.Spot<Played<T>>,
        fromMs: Long,
        playOn: Boolean,
    ) {
        val what = spot.what.what ?: return
        val left = player.currentMediaItem?.mediaId
        move {
            player.pause()
            save {
                place(spot.what, placeAt(spot.what, spot.positionMs))
                // What followed starts over from where it did, as nobody heard it
                spot.later.forEach { place(it.what, placeAt(it.what, it.startedAtMs)) }
            }
            // Something else was picked meanwhile
            if (host.player?.currentMediaItem?.mediaId != left) return@move
            val later = spot.later.map { it.what }
            host.play(what, spot.positionMs, playOn, later.mapNotNull { it.what })
            wentBack(spot.what, spot.positionMs)
            spot.later.drop(1).forEach { wentBack(it.what, it.startedAtMs) }
            wayBack.offer(fromMs) { forward(spot.what, later, fromMs) }
        }
    }

    /** Back to where it was before it went [into] a video from the last one of [later]. */
    private fun forward(into: Played<T>, later: List<Played<T>>, fromMs: Long) {
        val last = later.firstOrNull()?.what ?: return
        val finished = later.drop(1) + into
        move {
            host.player?.pause()
            save {
                finished.forEach { played ->
                    val end = played.durationMs ?: return@forEach
                    place(played, placeAt(played, end).copy(finished = true))
                }
            }
            host.play(last, fromMs, playing = true, later = emptyList())
            finished.forEach { played -> played.what?.let { host.finished(it, played.playing) } }
        }
    }

    private fun move(block: suspend () -> Unit) {
        going = true
        scope.launch {
            try {
                block()
            } finally {
                going = false
            }
        }
    }

    /** Before the player goes on, though servers that are slow don't hold it up. */
    private suspend fun save(block: suspend () -> Unit) {
        val saving = scope.launch { withContext(NonCancellable) { block() } }
        withTimeoutOrNull(SAVE_WAIT_MS) { saving.join() }
    }

    private suspend fun place(played: Played<T>, place: Place) {
        played.playing?.let { places.putBack(it, place) }
    }

    private fun wentBack(played: Played<T>, positionMs: Long) {
        played.what?.let { host.wentBack(it, played.playing, placeAt(played, positionMs)) }
    }

    private fun placeAt(played: Played<T>, positionMs: Long) =
        Place(positionMs, played.durationMs, standing = true, leaving = true)

    private companion object {
        const val SAVE_WAIT_MS = 2_000L
        const val MILLIS_PER_MINUTE = 60_000L
        const val HEARD_EVERY_MS = 5_000L
    }
}
