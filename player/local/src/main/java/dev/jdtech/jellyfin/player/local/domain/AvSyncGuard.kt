package dev.jdtech.jellyfin.player.local.domain

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaFormat
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import timber.log.Timber

/**
 * Watches whether sound and picture stay in step while a video plays, puts right what it can, and
 * keeps a record of what happened to them for the player's Playback info.
 *
 * The player shows each frame of the picture by a clock it works out from the sound: how far the
 * phone says the sound has got. So they come apart in one of two ways, and this measures both:
 * - **The sound's clock is off.** The player asks the phone where the sound is only every ten
 *   seconds, and counts on from the last answer in between. After a hiccup in the sound, or an
 *   answer taken while the sound was only just starting, it times the picture by a clock that's
 *   wrong until it asks again, and then closes the gap slowly. [WatchedOutput] asks four times a
 *   second, and has the player ask afresh as soon as the two stay apart.
 * - **The picture is behind the clock**, because frames come out of the decoder too late.
 *   [PictureTiming] measures how late the frames shown were. Left to the player while it catches up
 *   by itself; a picture that stays behind is what [watch] asks a resync for.
 *
 * Both of those take two things on trust: the phone's word for where the sound is, and the
 * timestamps the sound and the picture come with. Where either is wrong, neither shows it: the
 * picture is then right by the clock and still out of step with what's heard. For telling such a
 * case apart, Playback info also says what the player goes by for the sound's place
 * ([WatchedOutput]) and whether the sound's samples keep to their timestamps ([WatchedSink]). Those
 * two only measure.
 *
 * One cause of that kind is put right here: the Opus sound of an MP4 file reaching the decoder with
 * its header misread ([OpusHeaderRenderer]).
 *
 * With tunneled playback the phone's video hardware times the picture itself, so neither the player
 * nor this can see or correct it. There, a resync is asked for after each rebuffer, as that's when
 * sound and picture were seen to come apart. Whether the hardware is what loses its place then
 * isn't settled: nothing here can measure it.
 */
class AvSyncGuard(val enabled: Boolean) {
    private val log = SyncLog()
    private val soundClock = SoundClock(log)
    private val picture = PictureTiming()
    private val window = Timeline.Window()
    private var player: ExoPlayer? = null

    // The video the counts below are for, which may be loaded more than once, such as when the
    // quality changes
    private var mediaId: String? = null

    // Since when it has played on without a break, in System.nanoTime, which is as far back as the
    // frames shown say anything about now. Not steady while it isn't playing
    private var steadySinceNs = NOT_STEADY

    // What's being waited out before a pause in loading counts as a rebuffer: the first loading of
    // a video, and the loading after a skip
    private var wasReady = false
    private var settling = false
    private var rebufferSinceMs = 0L

    // This video's counts, for Playback info
    private var rebuffers = 0
    private var rebufferMs = 0L
    private var underruns = 0
    private var resyncs = 0
    private var droppedFrames = 0

    // How late the picture is now and was at worst, and since when it has been too late
    private var pictureLateMs: Long? = null
    private var worstPictureLateMs = 0L
    private var lateSinceMs = 0L
    private var lateResyncs = 0

    // A resync asked for a moment from now, and when the last one was done
    private var pendingResync: String? = null
    private var pendingResyncAtMs = 0L
    private var lastResyncAtMs = 0L

    /**
     * The renderers to build the player with: the usual ones, with the sound's clock watched. With
     * the guard turned off in settings, exactly the usual ones.
     */
    fun renderersFactory(context: Context): DefaultRenderersFactory =
        if (enabled) WatchedRenderersFactory(context, soundClock)
        // Opus from an MP4 is put right either way: it's no matter of keeping in step
        else OpusHeaderRenderersFactory(context)

    /** Starts watching [player]. Called once, when the player is made. */
    fun attach(player: ExoPlayer) {
        if (!enabled) return
        this.player = player
        player.addAnalyticsListener(listener)
        player.setVideoFrameMetadataListener(picture)
    }

    /**
     * Looks at how sound and picture are doing, every [SYNC_WATCH_MS] while it plays. Gives the
     * reason when they should be put back in step with a resync now, or null when there's none,
     * which is nearly always.
     */
    fun watch(): String? {
        val player = player ?: return null
        val nowMs = SystemClock.elapsedRealtime()
        pendingResync?.let { reason ->
            // Waits its turn when it's too soon after the last one: nothing else puts right what
            // it was asked for
            if (nowMs >= pendingResyncAtMs && player.isPlaying && mayResync(nowMs)) {
                pendingResync = null
                return reason
            }
        }
        // Tunneled frames are shown by the phone's video hardware, which doesn't say when
        if (player.isTunnelingEnabled) {
            pictureLateMs = null
            lateSinceMs = 0
            return null
        }
        val late = pictureLate(player)
        pictureLateMs = late
        if (late == null) {
            lateSinceMs = 0
            return null
        }
        if (abs(late) > abs(worstPictureLateMs)) worstPictureLateMs = late
        if (late < LATE_MS) {
            if (lateSinceMs != 0L) log.add("Picture caught up with the sound")
            lateSinceMs = 0
            return null
        }
        if (lateSinceMs == 0L) {
            lateSinceMs = nowMs
            log.add("Picture $late ms behind the sound at ${clockTime(player.currentPosition)}")
            return null
        }
        // The player drops frames to catch up by itself, which usually takes under a second
        if (nowMs - lateSinceMs < LATE_FOR_MS) return null
        lateSinceMs = 0
        if (lateResyncs >= MAX_LATE_RESYNCS || !mayResync(nowMs)) return null
        lateResyncs++
        return "picture stayed $late ms behind"
    }

    /**
     * Notes that sound and picture were just put back in step with a skip to where it already was,
     * whoever asked for it, so it shows in the record and the next one waits its turn.
     */
    fun resynced(reason: String) {
        if (!enabled) return
        resyncs++
        lastResyncAtMs = SystemClock.elapsedRealtime()
        pendingResync = null
        lateSinceMs = 0
        steadySinceNs = NOT_STEADY
        log.add("Resynced: $reason")
    }

    /** How sound and picture are doing, as lines for Playback info. */
    fun info(): List<Pair<String, String>> {
        if (!enabled) return listOf("Sync guard" to "Off in settings")
        return buildList {
            soundClock.output?.let { add("Sound output" to it) }
            add("Sound clock" to soundClockText())
            soundPositionText()?.let { add("Sound position" to it) }
            soundSamplesText()?.let { add("Sound samples" to it) }
            add("Picture timing" to pictureText())
            val rebufferSeconds = "%.1f".format(Locale.ROOT, rebufferMs / 1000.0)
            add(
                "Rebuffers" to
                    if (rebuffers == 0) "None" else "$rebuffers, $rebufferSeconds s in all"
            )
            if (underruns > 0) add("Sound underruns" to underruns.toString())
            add("Resyncs" to resyncs.toString())
        }
    }

    /** What happened to sound and picture lately, oldest first, each with its time of day. */
    fun record(): List<String> = log.lines()

    private fun soundClockText(): String {
        val unusable = noTimestampText()
        if (!soundClock.checked) {
            return if (unusable == null) "Not checked yet"
            else "No timestamp to check by: $unusable"
        }
        return buildString {
            append(signedMs(soundClock.offUs / 1000))
            append(" against the phone's own timing, ")
            append(signedMs(soundClock.worstOffUs / 1000))
            append(" at worst")
            val corrections = soundClock.corrections
            if (corrections > 0) append(", corrected ${times(corrections)}")
            val stuck = soundClock.stuckOffUs
            if (stuck != 0L) append(", stays ${signedMs(stuck / 1000)} off")
            if (unusable != null) append(", no timestamp now: $unusable")
        }
    }

    /** Why the phone's last answer on where the sound is couldn't be used, or null if it could. */
    private fun noTimestampText(): String? {
        val detail = soundClock.stampDetail
        val why =
            when (soundClock.stampWhy) {
                SoundClock.STAMP_NONE -> "the phone gives none"
                SoundClock.STAMP_OLD -> "the phone's is $detail ms old"
                SoundClock.STAMP_AHEAD -> "the phone's is timed $detail ms from now"
                SoundClock.STAMP_BEFORE_PLAY -> "the phone's is from before it played"
                SoundClock.STAMP_ZERO -> "the phone's stays at $detail samples"
                SoundClock.STAMP_BACK -> "the phone's went back $detail samples"
                else -> return null
            }
        return "$why, ${times(soundClock.stampMisses)} running"
    }

    /**
     * How the player's place for the sound compares with the other way of telling it: how much
     * sound the phone has taken, less the delay the phone reports for getting it out. The player
     * goes by this when it has no timestamps, so close to 0 then. The delay is what a Bluetooth
     * headset's own delay has to be part of.
     */
    private fun soundPositionText(): String? {
        if (!soundClock.headChecked) return null
        return buildString {
            append(signedMs(soundClock.headOffUs / 1000))
            append(" against sound taken less delay, ")
            append(signedMs(soundClock.worstHeadOffUs / 1000))
            append(" at worst; ")
            val delayUs = soundClock.delayUs
            if (delayUs < 0) append("the phone reports no delay")
            else append("the phone reports ${delayUs / 1000} ms delay")
        }
    }

    /**
     * Whether the sound's samples keep to their timestamps. The player counts the sound's place in
     * samples from where it last started, and lets up to a fifth of a second of difference from the
     * timestamps pass. Above 0, sound is missing, so what's heard runs ahead of the clock.
     */
    private fun soundSamplesText(): String? {
        if (!soundClock.samplesChecked) return null
        return buildString {
            append(signedMs(soundClock.samplesOffUs / 1000))
            append(" against their timestamps, ")
            append(signedMs(soundClock.worstSamplesOffUs / 1000))
            append(" at worst")
            val jumps = soundClock.sampleJumps
            if (jumps > 0) append(", ${times(jumps)} started counting anew")
        }
    }

    private fun pictureText(): String {
        if (player?.isTunnelingEnabled == true) return "Timed by the phone's video hardware"
        val late = pictureLateMs ?: return "Not measured right now"
        return buildString {
            append(lateText(late))
            append(" by the sound clock, ")
            append(lateText(worstPictureLateMs))
            append(" at worst")
            if (droppedFrames > 0) append(", $droppedFrames frames dropped")
        }
    }

    /**
     * How far behind the clock the frames shown lately were, in milliseconds, or null while it
     * hasn't played on for long enough to tell.
     */
    private fun pictureLate(player: ExoPlayer): Long? {
        val nowNs = System.nanoTime()
        if (!player.isPlaying || nowNs < steadySinceNs) return null
        val timeline = player.currentTimeline
        val index = player.currentMediaItemIndex
        if (timeline.isEmpty || index >= timeline.windowCount) return null
        // Frames carry their place in the stream, which for some streams starts before the video
        val streamUs = timeline.getWindow(index, window).positionInFirstPeriodUs
        val positionUs = Util.msToUs(player.currentPosition) + streamUs
        val sinceNs = maxOf(steadySinceNs, nowNs - LATE_WINDOW_NS)
        val late = picture.lateMs(positionUs, player.playbackParameters.speed, nowNs, sinceNs)
        // Further off than a picture can be: the stream counts its time some other way
        return late?.takeIf { abs(it) < IMPLAUSIBLE_MS }
    }

    private fun mayResync(nowMs: Long): Boolean =
        lastResyncAtMs == 0L || nowMs - lastResyncAtMs >= RESYNC_GAP_MS

    /** Frames shown before now say nothing more: something broke the flow of playing. */
    private fun notSteady(isPlaying: Boolean) {
        steadySinceNs = if (isPlaying) System.nanoTime() + STEADY_AFTER_NS else NOT_STEADY
        lateSinceMs = 0
    }

    private val listener =
        object : AnalyticsListener {
            override fun onMediaItemTransition(
                eventTime: AnalyticsListener.EventTime,
                mediaItem: MediaItem?,
                reason: Int,
            ) {
                // A video that plays straight on from the last one is loaded already, and nothing
                // says so again: any loading from here on is a rebuffer
                wasReady = player?.playbackState == Player.STATE_READY
                settling = false
                rebufferSinceMs = 0
                pictureLateMs = null
                lateSinceMs = 0
                pendingResync = null
                if (mediaItem?.mediaId == mediaId) return
                mediaId = mediaItem?.mediaId
                rebuffers = 0
                rebufferMs = 0
                underruns = 0
                resyncs = 0
                droppedFrames = 0
                worstPictureLateMs = 0
                lateResyncs = 0
                soundClock.newVideo()
                val title = mediaItem?.mediaMetadata?.title
                if (title != null) log.add("Playing \"$title\"")
            }

            override fun onPlaybackStateChanged(
                eventTime: AnalyticsListener.EventTime,
                state: Int,
            ) {
                val nowMs = SystemClock.elapsedRealtime()
                when (state) {
                    Player.STATE_BUFFERING ->
                        if (wasReady && !settling && player?.playWhenReady == true) {
                            rebufferSinceMs = nowMs
                        }
                    Player.STATE_READY -> {
                        val since = rebufferSinceMs
                        if (since != 0L) {
                            rebufferSinceMs = 0
                            rebuffers++
                            rebufferMs += nowMs - since
                            val seconds = "%.1f".format(Locale.ROOT, (nowMs - since) / 1000.0)
                            val at = clockTime(eventTime.currentPlaybackPositionMs)
                            log.add("Rebuffered for $seconds s at $at")
                            if (player?.isTunnelingEnabled == true) {
                                pendingResync = "after rebuffering, tunneled"
                                pendingResyncAtMs = nowMs + RESYNC_AFTER_REBUFFER_MS
                            }
                        }
                        if (!wasReady) {
                            val at = clockTimeMs(eventTime.currentPlaybackPositionMs)
                            log.add("Loaded, playing from $at")
                        }
                        wasReady = true
                        settling = false
                    }
                    else -> {
                        // At its end, or stopped by an error: loading again isn't a rebuffer
                        rebufferSinceMs = 0
                        wasReady = false
                    }
                }
            }

            override fun onIsPlayingChanged(
                eventTime: AnalyticsListener.EventTime,
                isPlaying: Boolean,
            ) = notSteady(isPlaying)

            override fun onPositionDiscontinuity(
                eventTime: AnalyticsListener.EventTime,
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                // Loading after a skip isn't a rebuffer. Where it plays on without loading, as when
                // the sound's timestamps jump, the next loading is one
                if (
                    reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION &&
                        player?.playbackState != Player.STATE_READY
                ) {
                    settling = true
                }
                // A skip puts sound and picture back in step by itself
                if (reason == Player.DISCONTINUITY_REASON_SEEK) pendingResync = null
                notSteady(player?.isPlaying == true)
                // A skip of the viewer's own, which a resync is not
                val ownSkip =
                    reason == Player.DISCONTINUITY_REASON_SEEK &&
                        SystemClock.elapsedRealtime() - lastResyncAtMs > OWN_SKIP_AFTER_MS
                if (ownSkip && wasReady) {
                    val from = clockTime(oldPosition.positionMs)
                    log.add("Skipped from $from to ${clockTimeMs(newPosition.positionMs)}")
                }
            }

            override fun onPlaybackParametersChanged(
                eventTime: AnalyticsListener.EventTime,
                playbackParameters: PlaybackParameters,
            ) = notSteady(player?.isPlaying == true)

            override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) =
                notSteady(player?.isPlaying == true)

            override fun onAudioUnderrun(
                eventTime: AnalyticsListener.EventTime,
                bufferSize: Int,
                bufferSizeMs: Long,
                elapsedSinceLastFeedMs: Long,
            ) {
                underruns++
                val at = clockTime(eventTime.currentPlaybackPositionMs)
                log.add("Sound ran dry at $at, last fed $elapsedSinceLastFeedMs ms before")
            }

            override fun onAudioSinkError(
                eventTime: AnalyticsListener.EventTime,
                audioSinkError: Exception,
            ) {
                // Such as the sound's own timestamps jumping, which the player then follows
                log.add("Sound output: ${audioSinkError.message ?: audioSinkError.javaClass.name}")
            }

            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig,
            ) {
                val how =
                    when {
                        audioTrackConfig.tunneling -> ", tunneled"
                        audioTrackConfig.offload -> ", by the phone's audio chip"
                        else -> ""
                    }
                log.add("Sound output opened: ${audioTrackConfig.sampleRate} Hz$how")
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                log.add("Picture decoder: $decoderName")
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                this@AvSyncGuard.droppedFrames += droppedFrames
                if (droppedFrames >= DROPPED_WORTH_NOTING) {
                    val at = clockTime(eventTime.currentPlaybackPositionMs)
                    log.add("$droppedFrames frames dropped within $elapsedMs ms at $at")
                }
            }

            override fun onPlayerError(
                eventTime: AnalyticsListener.EventTime,
                error: PlaybackException,
            ) {
                log.add("Player error: ${error.errorCodeName}")
            }
        }

    private companion object {
        const val NOT_STEADY = Long.MAX_VALUE

        // Frames shown this soon after playing started or skipped are still finding their place
        const val STEADY_AFTER_NS = 1_500_000_000L

        // The frames looked at: those shown in the last second and a half
        const val LATE_WINDOW_NS = 1_500_000_000L

        // A picture this far behind the sound shows; this long behind, it isn't catching up
        const val LATE_MS = 100L
        const val LATE_FOR_MS = 2_000L

        // More than this isn't a late picture but a stream that counts its time differently
        const val IMPLAUSIBLE_MS = 30_000L

        // A resync stops playback for a moment, so they're kept apart, and a picture that falls
        // behind again and again isn't going to be fixed by another
        const val RESYNC_GAP_MS = 20_000L
        const val MAX_LATE_RESYNCS = 2
        const val RESYNC_AFTER_REBUFFER_MS = 1_500L

        // A skip this soon after a resync is the resync's own
        const val OWN_SKIP_AFTER_MS = 1_000L

        const val DROPPED_WORTH_NOTING = 15
    }
}

/** How often the player looks at sound and picture while a video plays, in milliseconds. */
const val SYNC_WATCH_MS = 500L

private const val TAG = "AvSync"

/** The last things that happened to sound and picture, with the time of day of each. */
internal class SyncLog {
    private val entries = ArrayDeque<Pair<Long, String>>()

    @Synchronized
    fun add(text: String) {
        Timber.tag(TAG).d(text)
        if (entries.size == MAX_ENTRIES) entries.removeFirst()
        entries.addLast(System.currentTimeMillis() to text)
    }

    @Synchronized
    fun lines(): List<String> {
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
        return entries.map { (at, text) -> "${time.format(Date(at))} $text" }
    }

    private companion object {
        const val MAX_ENTRIES = 60
    }
}

/**
 * What the sound's clock was found to be doing. Written on the player's own thread, where the sound
 * is fed, and read for Playback info.
 */
internal class SoundClock(val log: SyncLog) {
    /** Where the sound goes and how, such as "Bluetooth, 48000 Hz, 500 ms buffer". */
    @Volatile var output: String? = null

    /** Whether the phone has said where the sound is, to check the player's clock against. */
    @Volatile var checked = false

    /** How far the player's clock is ahead of what the phone says, now and at worst. */
    @Volatile var offUs = 0L
    @Volatile var worstOffUs = 0L

    /** How often the player was made to ask the phone afresh. */
    @Volatile var corrections = 0

    /** How far off the clock stayed when asking afresh didn't help, or 0 when it's fine. */
    @Volatile var stuckOffUs = 0L

    /**
     * Why the phone's last answer on where the sound is couldn't be used, a number that goes with
     * it, and how many looks in a row had none that could.
     */
    @Volatile var stampWhy = STAMP_FINE
    @Volatile var stampDetail = 0L
    @Volatile var stampMisses = 0

    /**
     * How far the player's clock is ahead of the sound the phone has taken less the delay the phone
     * reports, now and at worst, and that delay, or -1 when the phone gives none.
     */
    @Volatile var headChecked = false
    @Volatile var headOffUs = 0L
    @Volatile var worstHeadOffUs = 0L
    @Volatile var delayUs = -1L

    /** The reported delay that last went into the record. Only for the player's own thread. */
    var notedDelayUs = NOTHING_NOTED

    /**
     * How far the sound's timestamps are ahead of its samples counted from where the player last
     * started counting, now and at worst, and how often it started counting anew mid-stream.
     */
    @Volatile var samplesChecked = false
    @Volatile var samplesOffUs = 0L
    @Volatile var worstSamplesOffUs = 0L
    @Volatile var sampleJumps = 0

    fun newVideo() {
        worstOffUs = 0
        corrections = 0
        stuckOffUs = 0
        sampleJumps = 0
    }

    /**
     * A new way out for the sound, as after every skip: what was found for the last no longer
     * holds.
     */
    fun newOutput() {
        checked = false
        offUs = 0
        worstOffUs = 0
        stuckOffUs = 0
        stampWhy = STAMP_FINE
        stampDetail = 0
        stampMisses = 0
        headChecked = false
        headOffUs = 0
        worstHeadOffUs = 0
        delayUs = -1
    }

    /** The player counts the sound's samples from a new start, as after every skip. */
    fun newCount() {
        samplesChecked = false
        samplesOffUs = 0
        worstSamplesOffUs = 0
    }

    companion object {
        const val NOTHING_NOTED = Long.MIN_VALUE

        const val STAMP_FINE = 0
        const val STAMP_NONE = 1
        const val STAMP_OLD = 2
        const val STAMP_AHEAD = 3
        const val STAMP_BEFORE_PLAY = 4
        const val STAMP_ZERO = 5
        const val STAMP_BACK = 6
    }
}

/**
 * The usual renderers, with Opus sound from an MP4 file given to the phone's decoder the right way
 * round ([OpusHeaderRenderer]). For any player that plays such files, the audio player's too.
 */
open class OpusHeaderRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    /** Where a header put right goes on record, if anywhere. */
    internal open val opusLog: SyncLog?
        get() = null

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val first = out.size
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        // The phone's own decoders are used through the one renderer that's exactly this class.
        // Its stand-in is made after it, so the sink reports to the stand-in
        for (i in first until out.size) {
            if (out[i].javaClass == MediaCodecAudioRenderer::class.java) {
                out[i] =
                    OpusHeaderRenderer(
                        context,
                        codecAdapterFactory,
                        mediaCodecSelector,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        audioSink,
                        opusLog,
                    )
            }
        }
    }
}

/**
 * The usual renderers, with the sound decoded by an [OpusHeaderRenderer], going through a
 * [WatchedSink] and out through a [WatchedOutput].
 */
private class WatchedRenderersFactory(context: Context, private val soundClock: SoundClock) :
    OpusHeaderRenderersFactory(context) {
    override val opusLog: SyncLog
        get() = soundClock.log

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink =
        WatchedSink(
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioOutputProvider(
                    WatchedOutputProvider(
                        AudioTrackAudioOutputProvider.Builder(context).build(),
                        soundClock,
                    )
                )
                .build(),
            soundClock,
        )
}

/**
 * The usual renderer for sound the phone decodes, with the Opus header of an MP4 file put right
 * before the decoder gets it.
 *
 * An MP4 file keeps the numbers of its Opus header with the high byte first, an Ogg or WebM file
 * with the low byte first, which is how decoders are given them. The player hands an MP4 file's
 * over as they are. One of them is how many samples to drop from the start of the sound, 312 for
 * nearly all Opus there is, which read the wrong way round is 14337: the decoder then drops the
 * first 0.3 seconds it decodes whenever it's started, rather than 0.0065. On a Pixel 10 the sound
 * then played 0.3 seconds ahead of the picture, from each start or reload until a skip, which
 * clears the decoder: it then drops a set 80 ms of packets from before where the skip went, which
 * the player throws away anyway. Without a picture, the first 0.3 seconds were missing at each
 * start. media3 itself reads the header right from 1.12 (its issue 3431); a header that's right is
 * left alone here.
 */
private class OpusHeaderRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
    private val log: SyncLog?,
) :
    MediaCodecAudioRenderer(
        context,
        codecAdapterFactory,
        mediaCodecSelector,
        enableDecoderFallback,
        eventHandler,
        eventListener,
        audioSink,
    ) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxInputSize: Int,
        codecOperatingRate: Float,
    ): MediaFormat {
        val mediaFormat =
            super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
        if (format.sampleMimeType == MimeTypes.AUDIO_OPUS) {
            try {
                val data = format.initializationData
                val right = opusHeaderPutRight(data)
                if (right != null) {
                    MediaFormatUtil.setCsdBuffers(mediaFormat, right)
                    val was = opusPreSkip(data[0])
                    log?.add(
                        "Opus header from an MP4 put right: ${opusPreSkip(right[0])} samples " +
                            "dropped at the start, not $was"
                    )
                }
            } catch (e: RuntimeException) {
                // The decoder then gets what it always got
                Timber.tag(TAG).w(e, "Left the Opus header as it was")
            }
        }
        return mediaFormat
    }
}

/** How many samples an Opus header says to drop from the start, read the way decoders read it. */
private fun opusPreSkip(header: ByteArray): Int =
    ((header[11].toInt() and 0xFF) shl 8) or (header[10].toInt() and 0xFF)

/**
 * What to give an Opus decoder in place of [data], the header and the two numbers the player makes
 * from it, when the header is an MP4 file's with its numbers the wrong way round for a decoder.
 * Null when it's fine as it is, or isn't what's expected.
 *
 * An MP4 file's header says version 0 where an Ogg one says 1. To be sure, the sample rate has to
 * make sense read the MP4 way and none read the other way, or where the file gives no rate, the
 * samples to drop have to come out fewer.
 */
internal fun opusHeaderPutRight(data: List<ByteArray>): List<ByteArray>? {
    if (data.size != 3) return null
    val header = data[0]
    if (header.size < OPUS_HEADER_SIZE || data[1].size != 8) return null
    if (!OPUS_MAGIC.indices.all { header[it] == OPUS_MAGIC[it] } || header[8].toInt() != 0) {
        return null
    }
    val asIs = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    val swapped = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
    val rate = swapped.getInt(12)
    val rateAsIs = asIs.getInt(12)
    val preSkip = swapped.getShort(10).toInt() and 0xFFFF
    val preSkipAsIs = asIs.getShort(10).toInt() and 0xFFFF
    val isMp4s =
        if (rate == 0) preSkip < preSkipAsIs else rate in OPUS_RATES && rateAsIs !in OPUS_RATES
    if (!isMp4s) return null

    val right = header.copyOf()
    val out = ByteBuffer.wrap(right).order(ByteOrder.LITTLE_ENDIAN)
    right[8] = 1
    out.putShort(10, preSkip.toShort())
    out.putInt(12, rate)
    // How much louder or quieter to play it
    out.putShort(16, swapped.getShort(16))
    val preSkipNs = preSkip * 1_000_000_000L / OPUS_RATE
    val delay = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(preSkipNs).array()
    return listOf(right, delay, data[2])
}

private val OPUS_MAGIC = "OpusHead".toByteArray(Charsets.US_ASCII)

// The header up to and including how its channels are laid out
private const val OPUS_HEADER_SIZE = 19

// Opus counts in 48000 samples a second, whatever the sound was recorded at
private const val OPUS_RATE = 48_000

private val OPUS_RATES = 8_000..192_000

/**
 * Where the decoded sound goes in, before it's handed to the phone. This passes everything on as it
 * is and only measures: whether each piece of sound comes with the timestamp its place in the
 * stream of samples gives it.
 *
 * The player takes the timestamp of the first piece after a start or a skip, and from there on
 * counts samples. A piece whose timestamp is off from that count by under a fifth of a second it
 * plays as if it weren't, so sound that's missing or too much moves everything after it against the
 * picture by that much, until the next skip has it count anew. That count is redone here.
 */
private class WatchedSink(sink: AudioSink, private val clock: SoundClock) :
    ForwardingAudioSink(sink) {
    // The size of a sample for all channels in bytes and how many there are a second, or 0 for
    // sound that isn't plain samples, which isn't measured
    private var frameSize = 0
    private var sampleRate = 0

    // The piece being taken in, which is handed over again until all of it is taken
    private var taking: ByteBuffer? = null

    // The timestamp counted from, and the samples since. Counted anew with the next piece when not
    // set, or when the player says the sound doesn't follow on
    private var countedFromUs = C.TIME_UNSET
    private var samples = 0L
    private var countAnew = true

    // The last difference that went into the record
    private var notedOffUs = 0L

    // What the player has added to the sound's timestamps, to take off for the place in the video
    private var streamOffsetUs = 0L

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        streamOffsetUs = outputStreamOffsetUs
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        val format = audioSinkConfig.format
        val plain =
            format.sampleMimeType == MimeTypes.AUDIO_RAW &&
                Util.isEncodingLinearPcm(format.pcmEncoding) &&
                format.channelCount > 0 &&
                format.sampleRate > 0
        frameSize = if (plain) Util.getPcmFrameSize(format.pcmEncoding, format.channelCount) else 0
        sampleRate = if (plain) format.sampleRate else 0
        countAnew = true
    }

    override fun handleDiscontinuity() {
        super.handleDiscontinuity()
        countAnew = true
    }

    override fun flush() {
        super.flush()
        taking = null
        countedFromUs = C.TIME_UNSET
        samples = 0
        countAnew = true
        notedOffUs = 0
        clock.newCount()
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int,
    ): Boolean {
        if (frameSize > 0 && buffer !== taking) {
            taking = buffer
            try {
                measure(buffer.remaining(), presentationTimeUs)
            } catch (e: RuntimeException) {
                // Measuring never gets in the way of playing
                frameSize = 0
                Timber.tag(TAG).w(e, "Stopped measuring the sound's samples")
                clock.log.add("Sound samples no longer measured: ${e.javaClass.simpleName}")
            }
        }
        val taken = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        // The decoder hands the same few buffers round, so the next piece may well be this one
        if (taken) taking = null
        return taken
    }

    private fun measure(bytes: Int, timestampUs: Long) {
        if (countedFromUs == C.TIME_UNSET) {
            // After a start or a skip the player counts from the first piece it's handed, even an
            // empty one. Where the sound takes up says how much the decoder dropped before it
            countedFromUs = timestampUs
            samples = 0
            countAnew = false
            val atMs = (timestampUs - streamOffsetUs) / 1000
            if (atMs in 0..MAX_PLACE_MS) clock.log.add("Sound takes up at ${clockTimeMs(atMs)}")
        }
        // An empty piece is passed over by the player from here on
        if (bytes <= 0) return
        if (countAnew) {
            countAnew = false
            countedFromUs = timestampUs
            samples = 0
        } else {
            val offUs =
                timestampUs - (countedFromUs + Util.sampleCountToDurationUs(samples, sampleRate))
            if (abs(offUs) > TOLERATED_US) {
                // Too far for the player to let pass: it counts anew from here, and says so itself
                clock.sampleJumps++
                countedFromUs = timestampUs
                samples = 0
            } else {
                clock.samplesChecked = true
                clock.samplesOffUs = offUs
                if (abs(offUs) > abs(clock.worstSamplesOffUs)) {
                    clock.worstSamplesOffUs = offUs
                    // Each time it gets a good deal worse, as it does in steps when sound is
                    // missing
                    if (abs(offUs) - abs(notedOffUs) >= NOTE_STEP_US) {
                        notedOffUs = offUs
                        clock.log.add(
                            "Sound samples ${signedMs(offUs / 1000)} against their timestamps"
                        )
                    }
                }
            }
        }
        samples += bytes / frameSize
    }

    private companion object {
        // What DefaultAudioSink lets pass before it counts anew
        const val TOLERATED_US = 200_000L

        const val NOTE_STEP_US = 15_000L

        // A place in a video beyond this isn't one
        const val MAX_PLACE_MS = 360_000_000L
    }
}

private class WatchedOutputProvider(
    provider: AudioOutputProvider,
    private val soundClock: SoundClock,
) : ForwardingAudioOutputProvider(provider) {
    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val output = super.getAudioOutput(config)
        return if (output is AudioTrackAudioOutput) WatchedOutput(output, config, soundClock)
        else output
    }
}

/**
 * The sound's way out, which is also the player's clock: it says how far the sound has got. This
 * passes everything on as it is, and four times a second compares what the player takes the sound's
 * place to be with what the phone itself says ([AudioTrack.getTimestamp]).
 *
 * The player only asks the phone every ten seconds and counts on from the last answer, and when a
 * new answer differs it closes the gap by a tenth of a second per second. So when the two stay
 * apart without the gap closing, the player is counting on from an answer that no longer holds, and
 * it's made to ask afresh. That changes nothing in the sound.
 *
 * Where the phone gives no answer it can use, as was seen over Bluetooth, the player goes by how
 * much sound the phone has taken, less the delay the phone reports for getting it out. There's
 * nothing to check that against, so it's only measured, for Playback info: which of the two the
 * player's clock keeps to, what delay the phone reports, and why its answers couldn't be used.
 */
private class WatchedOutput(
    output: AudioTrackAudioOutput,
    private val config: AudioOutputProvider.OutputConfig,
    private val clock: SoundClock,
) : ForwardingAudioOutput(output) {
    private val track: AudioTrack = output.audioTrack
    private val sampleRate = track.sampleRate
    private val timestamp = AudioTimestamp()

    // The buffer the player asked for, as it takes it off the delay the phone reports
    private val bufferUs: Long =
        if (sampleRate > 0 && Util.isEncodingLinearPcm(config.encoding) && track.channelCount > 0) {
            val frameSize = Util.getPcmFrameSize(config.encoding, track.channelCount)
            Util.sampleCountToDurationUs((config.bufferSize / frameSize).toLong(), sampleRate)
        } else {
            0L
        }

    // Plain sound played the usual way: sound handed to the phone's audio chip, or sped up by the
    // phone rather than the player, keeps its place differently
    private var watching =
        sampleRate > 0 &&
            Util.isEncodingLinearPcm(config.encoding) &&
            !config.isOffload &&
            !config.usePlaybackParameters

    // In System.nanoTime: when it last started playing, from when on it's judged, and when it's
    // next looked at. Not judged while it isn't playing
    private var playedAtNs = 0L
    private var settledAtNs = NOT_PLAYING
    private var nextCheckNs = 0L
    private var nextOutputCheckNs = 0L

    // The end of the stream was handed over, after which the player counts on by itself
    private var stopped = false
    private var lastFrames = 0L

    // Since when the clock has been off, and how far it was then, to see whether the gap closes
    private var offSinceNs = 0L
    private var offAtStartUs = 0L
    private var correctedAtNs = 0L
    private var corrections = 0

    // How much sound the phone had taken when it was last told to play, while it's still to be
    // seen taking more
    private var takenAtPlay = NOT_WAITING

    // The delay the phone reports, when it's next asked for, and how often one went into the record
    private var latency: Method? = LATENCY
    private var reportedUs = -1L
    private var nextDelayCheckNs = 0L
    private var delaysNoted = 0

    init {
        clock.newOutput()
    }

    override fun play() {
        super.play()
        val nowNs = System.nanoTime()
        playedAtNs = nowNs
        settledAtNs = nowNs + SETTLE_NS
        offSinceNs = 0
        if (watching) {
            try {
                takenAtPlay = taken()
            } catch (e: RuntimeException) {
                takenAtPlay = NOT_WAITING
            }
        }
    }

    override fun pause() {
        super.pause()
        settledAtNs = NOT_PLAYING
        offSinceNs = 0
        takenAtPlay = NOT_WAITING
    }

    override fun stop() {
        super.stop()
        stopped = true
    }

    override fun flush() {
        super.flush()
        stopped = false
        lastFrames = 0
        offSinceNs = 0
        if (settledAtNs != NOT_PLAYING) settledAtNs = System.nanoTime() + SETTLE_NS
    }

    override fun getPositionUs(): Long {
        val positionUs = super.getPositionUs()
        if (watching) {
            val nowNs = System.nanoTime()
            if (takenAtPlay != NOT_WAITING) {
                try {
                    noteStart(nowNs)
                } catch (e: RuntimeException) {
                    takenAtPlay = NOT_WAITING
                }
            }
            if (nowNs >= nextCheckNs) {
                nextCheckNs = nowNs + CHECK_EVERY_NS
                try {
                    check(positionUs, nowNs)
                } catch (e: RuntimeException) {
                    // Measuring never gets in the way of playing
                    watching = false
                    Timber.tag(TAG).w(e, "Stopped checking the sound clock")
                    clock.log.add("Sound clock no longer checked: ${e.javaClass.simpleName}")
                }
            }
        }
        return positionUs
    }

    private fun check(positionUs: Long, nowNs: Long) {
        if (stopped || nowNs < settledAtNs || track.playState != AudioTrack.PLAYSTATE_PLAYING) {
            offSinceNs = 0
            return
        }
        if (nowNs >= nextOutputCheckNs) {
            nextOutputCheckNs = nowNs + OUTPUT_EVERY_NS
            describeOutput()
        }
        checkAgainstTaken(positionUs, nowNs)
        if (!track.getTimestamp(timestamp)) {
            noTimestamp(SoundClock.STAMP_NONE, 0)
            offSinceNs = 0
            return
        }
        val frames = timestamp.framePosition
        val ageNs = nowNs - timestamp.nanoTime
        val usable =
            // From since it last started, and recent: an older one says nothing about now
            timestamp.nanoTime >= playedAtNs &&
                ageNs in 0..MAX_TIMESTAMP_AGE_NS &&
                // The count started over, as it does after very long
                frames > 0 &&
                frames >= lastFrames
        if (!usable) {
            when {
                frames <= 0 -> noTimestamp(SoundClock.STAMP_ZERO, frames)
                frames < lastFrames -> noTimestamp(SoundClock.STAMP_BACK, lastFrames - frames)
                ageNs < 0 -> noTimestamp(SoundClock.STAMP_AHEAD, -ageNs / 1_000_000)
                timestamp.nanoTime < playedAtNs -> noTimestamp(SoundClock.STAMP_BEFORE_PLAY, 0)
                else -> noTimestamp(SoundClock.STAMP_OLD, ageNs / 1_000_000)
            }
        }
        lastFrames = frames
        if (!usable) {
            offSinceNs = 0
            return
        }
        clock.stampWhy = SoundClock.STAMP_FINE
        clock.stampMisses = 0
        val phoneUs = Util.sampleCountToDurationUs(frames, sampleRate) + ageNs / 1000
        val offUs = positionUs - phoneUs
        clock.checked = true
        clock.offUs = offUs
        if (abs(offUs) > abs(clock.worstOffUs)) clock.worstOffUs = offUs

        if (abs(offUs) < OFF_US) {
            offSinceNs = 0
            clock.stuckOffUs = 0
            return
        }
        if (offSinceNs == 0L) {
            offSinceNs = nowNs
            offAtStartUs = offUs
            return
        }
        val offForNs = nowNs - offSinceNs
        if (offForNs < OFF_FOR_NS) return
        // The player closes a gap by itself, a tenth of a second every second. Left to it while it
        // does at least half that; the next look starts from here
        val closedUs = abs(offAtStartUs) - abs(offUs)
        offSinceNs = nowNs
        offAtStartUs = offUs
        if (closedUs >= offForNs / 1000 / 20) return
        // Tunneled, the phone's hardware times the picture by the sound itself
        if (config.isTunneling) return
        if (corrections >= MAX_CORRECTIONS) {
            if (clock.stuckOffUs == 0L) {
                clock.log.add("Sound clock stays ${signedMs(offUs / 1000)} off the phone's timing")
            }
            clock.stuckOffUs = offUs
            return
        }
        if (correctedAtNs != 0L && nowNs - correctedAtNs < CORRECT_GAP_NS) return
        corrections++
        correctedAtNs = nowNs
        clock.corrections++
        clock.log.add(
            "Sound clock ${signedMs(offUs / 1000)} off the phone's timing, asked it afresh"
        )
        // Giving it the speed it already has changes nothing in the sound, and has the player drop
        // what it was counting on from and ask the phone where the sound is
        super.setPlaybackParameters(super.getPlaybackParameters())
        settledAtNs = nowNs + SETTLE_NS
        offSinceNs = 0
    }

    private fun noTimestamp(why: Int, detail: Long) {
        clock.stampWhy = why
        clock.stampDetail = detail
        clock.stampMisses++
    }

    /** How much sound the phone has taken from the player, in samples. Wraps round after a day. */
    private fun taken(): Long = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL

    /**
     * Notes when the phone took long to start taking sound after it was told to play, as a
     * Bluetooth link that has to start up makes it.
     */
    private fun noteStart(nowNs: Long) {
        if (taken() == takenAtPlay) {
            // Not looked for forever: it may be at the end, with nothing more to take
            if (nowNs - playedAtNs > START_WAIT_NS) takenAtPlay = NOT_WAITING
            return
        }
        takenAtPlay = NOT_WAITING
        val afterMs = (nowNs - playedAtNs) / 1_000_000
        if (afterMs >= SLOW_START_MS) {
            clock.log.add("Sound started going out $afterMs ms after play")
        }
    }

    /**
     * Compares the player's place for the sound with the sound the phone has taken less the delay
     * the phone reports, which is what the player goes by without timestamps. Only measured.
     */
    private fun checkAgainstTaken(positionUs: Long, nowNs: Long) {
        // Asked of the phone's sound service, so not at every look
        if (nowNs >= nextDelayCheckNs) {
            nextDelayCheckNs = nowNs + DELAY_EVERY_NS
            reportedUs = reportedDelayUs()
        }
        val delayUs = reportedUs
        val takenUs = Util.sampleCountToDurationUs(taken(), sampleRate)
        val offUs = positionUs - (takenUs - delayUs.coerceAtLeast(0L)).coerceAtLeast(0L)
        clock.delayUs = delayUs
        clock.headOffUs = offUs
        if (abs(offUs) > abs(clock.worstHeadOffUs)) clock.worstHeadOffUs = offUs
        clock.headChecked = true
        // Into the record when it's not what it was for the way out before, or changes
        val noted = clock.notedDelayUs
        val changed = noted == SoundClock.NOTHING_NOTED || abs(delayUs - noted) >= DELAY_STEP_US
        if (changed && delaysNoted < MAX_DELAYS_NOTED) {
            clock.notedDelayUs = delayUs
            delaysNoted++
            clock.log.add(
                when {
                    delayUs < 0 -> "The phone reports no sound delay"
                    noted == SoundClock.NOTHING_NOTED ->
                        "The phone reports ${delayUs / 1000} ms sound delay"
                    else -> "The phone now reports ${delayUs / 1000} ms sound delay"
                }
            )
        }
    }

    /**
     * The delay the phone reports for getting sound out, as the player works it out: without the
     * buffer, and never below nothing or beyond belief. -1 when the phone gives none.
     */
    private fun reportedDelayUs(): Long {
        val reportedMs: Int? =
            try {
                latency?.invoke(track) as? Int
            } catch (e: Exception) {
                // Not asked again, as the player doesn't either
                latency = null
                null
            }
        if (reportedMs == null) return -1L
        val withoutBufferUs = (reportedMs * 1000L - bufferUs).coerceAtLeast(0L)
        return if (withoutBufferUs > MAX_DELAY_US) 0L else withoutBufferUs
    }

    /** Where the sound goes, which says a lot about how well its timing can be known. */
    private fun describeOutput() {
        val bufferMs = track.bufferSizeInFrames * 1000L / sampleRate
        val roomMs = track.bufferCapacityInFrames * 1000L / sampleRate
        val described =
            listOfNotNull(
                    track.routedDevice?.let { deviceName(it.type) },
                    "$sampleRate Hz",
                    if (roomMs == bufferMs) "$bufferMs ms buffer"
                    else "$bufferMs ms buffer with room for $roomMs",
                    "tunneled".takeIf { config.isTunneling },
                )
                .joinToString(", ")
        val before = clock.output
        if (described != before) {
            clock.output = described
            if (before != null) clock.log.add("Sound output now: $described")
        }
    }

    private companion object {
        const val NOT_PLAYING = Long.MAX_VALUE
        const val NOT_WAITING = -1L

        // How long the phone is watched for starting to take sound, and what counts as slow
        const val START_WAIT_NS = 5_000_000_000L
        const val SLOW_START_MS = 300L

        // The player takes a reported delay of more than this for a mistake, and leaves it out
        const val MAX_DELAY_US = 10_000_000L

        // A reported delay goes into the record when it differs by this, a few times at most
        const val DELAY_STEP_US = 20_000L
        const val MAX_DELAYS_NOTED = 6
        const val DELAY_EVERY_NS = 1_000_000_000L

        /**
         * AudioTrack.getLatency, which Android keeps out of its public API and the player reads the
         * same way: the delay from sound being written to it being heard, in milliseconds, as far
         * as the phone knows. Null where it can't be had, when the player goes without too.
         */
        @SuppressLint("DiscouragedPrivateApi", "SoonBlockedPrivateApi", "PrivateApi")
        val LATENCY: Method? =
            try {
                AudioTrack::class.java.getMethod("getLatency")
            } catch (e: Exception) {
                null
            }

        const val CHECK_EVERY_NS = 250_000_000L
        const val OUTPUT_EVERY_NS = 10_000_000_000L

        // After it starts playing, the player takes a moment to find the sound's place
        const val SETTLE_NS = 1_500_000_000L

        // The phone renews its answer every few hundredths of a second while sound comes out
        const val MAX_TIMESTAMP_AGE_NS = 500_000_000L

        // A gap this big shows as sound and picture out of step; this long, and it isn't a blip.
        // Smaller ones are left alone: asking afresh makes the clock hop, which is worse than them
        const val OFF_US = 60_000L
        const val OFF_FOR_NS = 1_000_000_000L

        const val CORRECT_GAP_NS = 5_000_000_000L
        const val MAX_CORRECTIONS = 3
    }
}

/**
 * When each frame of the picture was shown, as the player reports them on its own thread, for
 * working out how late they were against the player's clock.
 */
internal class PictureTiming : VideoFrameMetadataListener {
    // Which moment of the video each frame is, and when it was put on screen
    private val frameUs = LongArray(FRAMES)
    private val shownAtNs = LongArray(FRAMES)
    private val late = LongArray(FRAMES)
    private var next = 0
    private var filled = 0

    override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long,
        releaseTimeNs: Long,
        format: Format,
        mediaFormat: MediaFormat?,
    ) {
        // Without a time, it's shown right away
        val atNs = if (releaseTimeNs == C.TIME_UNSET) System.nanoTime() else releaseTimeNs
        synchronized(this) {
            frameUs[next] = presentationTimeUs
            shownAtNs[next] = atNs
            next = (next + 1) % FRAMES
            if (filled < FRAMES) filled++
        }
    }

    /**
     * How many milliseconds behind the clock the frames shown since [sinceNs] were, taking the
     * middle one of them, with the clock at [positionUs] at [nowNs] and running at [speed]. Below
     * zero when they were early. Null when too few were shown to tell.
     */
    @Synchronized
    fun lateMs(positionUs: Long, speed: Float, nowNs: Long, sinceNs: Long): Long? {
        var count = 0
        for (i in 0 until filled) {
            val atNs = shownAtNs[i]
            // Those set for a moment still to come are looked at next time
            if (atNs < sinceNs || atNs > nowNs) continue
            val clockUs = positionUs - ((nowNs - atNs) / 1000 * speed).toLong()
            late[count++] = clockUs - frameUs[i]
        }
        if (count < MIN_FRAMES) return null
        Arrays.sort(late, 0, count)
        return late[count / 2] / 1000
    }

    private companion object {
        // Over two seconds of frames, up to 120 a second
        const val FRAMES = 256
        const val MIN_FRAMES = 6
    }
}

/** A position in a video as it shows on the player's clock, such as 1:02:03. */
private fun clockTime(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0) / 1000
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return if (hours > 0) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds % 60)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds % 60)
}

/** The same to the millisecond, such as 1:02:03.456, for telling where sound and picture start. */
private fun clockTimeMs(positionMs: Long): String =
    "%s.%03d".format(Locale.ROOT, clockTime(positionMs), positionMs.coerceAtLeast(0) % 1000)

private fun signedMs(ms: Long): String = if (ms > 0) "+$ms ms" else "$ms ms"

private fun lateText(ms: Long): String = if (ms >= 0) "$ms ms late" else "${-ms} ms early"

private fun times(count: Int): String = if (count == 1) "once" else "$count times"

/** What kind of output the sound is going to, by Android's name for it. */
private fun deviceName(type: Int): String =
    when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Phone speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Wired"
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_DOCK -> "USB"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth"
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE"
        AudioDeviceInfo.TYPE_HEARING_AID -> "Hearing aid"
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "Cast or recording"
        else -> "Output type $type"
    }
