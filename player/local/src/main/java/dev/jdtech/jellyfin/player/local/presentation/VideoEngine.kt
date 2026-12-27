package dev.jdtech.jellyfin.player.local.presentation

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.domain.AvSyncGuard
import dev.jdtech.jellyfin.player.local.domain.SYNC_WATCH_MS
import dev.jdtech.jellyfin.player.local.domain.offlineAwareMediaSources
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The ExoPlayer the video player plays with, and how it decodes: made as the settings say, with
 * sound and picture watched and put back in step ([AvSyncGuard]), tunneled playback, the picture
 * turned off in the background, and what's in use, for the Playback info.
 */
class VideoEngine(
    context: Context,
    private val scope: CoroutineScope,
    private val appPreferences: AppPreferences,
) {
    // Watches sound and picture staying in step while a video plays, and what happened to them
    private val syncGuard = AvSyncGuard(appPreferences.getValue(appPreferences.playerSyncGuard))
    private var syncWatchJob: Job? = null

    // Whether each video is put back in step once it has played for a moment, needed or not, and
    // the one that already was, so it's only done once for each
    private val resyncAfterStart = appPreferences.getValue(appPreferences.playerResyncAfterStart)
    private var resyncedMediaId: String? = null
    private var resyncJob: Job? = null

    // Whether playback was tunneled when the picture was last turned off, as it will be again
    // when it comes back
    private var tunneledBeforeHidden = false

    private val trackSelector =
        DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setTunnelingEnabled(appPreferences.getValue(appPreferences.playerTunneling))
                    .setPreferredAudioLanguage(
                        appPreferences.getValue(appPreferences.preferredAudioLanguage)
                    )
                    .setPreferredTextLanguage(
                        appPreferences.getValue(appPreferences.preferredSubtitleLanguage)
                    )
            )
        }

    // The names of the decoders in use, which only ExoPlayer's events tell
    private var videoDecoderName: String? = null
    private var audioDecoderName: String? = null
    private val decoderNames =
        object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                videoDecoderName = decoderName
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                audioDecoderName = decoderName
            }
        }

    private val syncListener =
        object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) resyncOnce()
                watchSync(isPlaying)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // A looping video starting over is the same video
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
                // One that plays straight on from the last one doesn't pause in between
                resyncJob?.cancel()
                if (player.isPlaying) resyncOnce()
            }
        }

    val player: ExoPlayer = build(context)

    private fun build(context: Context): ExoPlayer {
        val audioAttributes =
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build()
        val renderersFactory =
            syncGuard
                .renderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val seekBackMs = appPreferences.getValue(appPreferences.playerSeekBackInc)
        // What was just played stays loaded for a few seconds, back to a frame the picture can
        // start from. A skip back, the picture coming back after the background, and a resync then
        // play from what's loaded, rather than loading the stream again. Kept short, as it comes
        // out of the same memory as what's loaded ahead
        val loadControl =
            DefaultLoadControl.Builder()
                .setBackBuffer(
                    seekBackMs.coerceIn(0L, BACK_BUFFER_MAX_MS).toInt(),
                    /* retainBackBufferFromKeyframe= */ true,
                )
                .build()
        return ExoPlayer.Builder(context, renderersFactory)
            // Offline, only what's on the phone plays
            .setMediaSourceFactory(
                offlineAwareMediaSources(context) {
                    appPreferences.getValue(appPreferences.offlineMode)
                }
            )
            .setAudioAttributes(audioAttributes, true)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(seekBackMs)
            .setSeekForwardIncrementMs(appPreferences.getValue(appPreferences.playerSeekForwardInc))
            .setPauseAtEndOfMediaItems(true)
            .build()
            .also {
                it.addAnalyticsListener(decoderNames)
                it.addListener(syncListener)
                syncGuard.attach(it)
            }
    }

    /**
     * Turns video decoding off while playing in the background and back on when the player is shown
     * again. The picture coming back joins the sound as it plays on and catches up by itself, which
     * the guard watches, and resyncs if it stays behind. Tunneled, where the phone times the
     * picture and nothing can be measured, or without the guard, it's put back in step with a
     * resync as before.
     */
    fun setVideoEnabled(enabled: Boolean) {
        val parameters = player.trackSelectionParameters
        if (parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == !enabled) return
        try {
            if (!enabled) tunneledBeforeHidden = player.isTunnelingEnabled
            player.trackSelectionParameters =
                parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled).build()
            if (enabled && (!syncGuard.enabled || tunneledBeforeHidden)) {
                resync("picture back after the background")
            }
            // The guard has nothing to look at without the picture, so it rests until it's back
            watchSync(player.isPlaying)
        } catch (e: IllegalStateException) {
            Timber.e(e)
        }
    }

    /** Whether tunneled playback is asked for, which the menu and settings turn on and off. */
    val tunnelingOn: Boolean
        get() = trackSelector.parameters.tunnelingEnabled

    /**
     * Turns tunneled playback on or off, for this video and from now on. ExoPlayer restarts the
     * decoders for it, so sound and picture are put back in step after.
     */
    fun setTunneling(enabled: Boolean) {
        appPreferences.setValue(appPreferences.playerTunneling, enabled)
        trackSelector.setParameters(
            trackSelector.buildUponParameters().setTunnelingEnabled(enabled)
        )
        resync(if (enabled) "tunneled playback turned on" else "tunneled playback turned off")
    }

    /**
     * Videos, streamed and downloaded alike, can start with sound and picture out of step, which a
     * seek puts right. With this turned on in settings, each video gets that seek once it has
     * played for a moment, to where it already is, whether it needs it or not. Waits until it's
     * actually playing, so a video that starts paused is still done. Off, as it is unless turned
     * on, a video is only resynced when the guard measures that it needs it.
     */
    private fun resyncOnce() {
        if (!resyncAfterStart) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        if (mediaId == resyncedMediaId || resyncJob?.isActive == true) return
        resync("a moment after starting") { resyncedMediaId = mediaId }
    }

    /**
     * Puts sound and picture back in step with a seek to where it already is, once it has played
     * for a moment: from now if it's playing, or from when it next is, such as after the stream has
     * loaded again. Also for when the picture comes back after playing in the background, and after
     * tunneling is turned on or off. [reason] says why, for the Playback info.
     */
    private fun resync(reason: String, onDone: () -> Unit = {}) {
        val mediaId = player.currentMediaItem?.mediaId ?: return
        resyncJob?.cancel()
        resyncJob = scope.launch {
            var waitedMs = 0L
            while (!player.isPlaying && waitedMs < RESYNC_WAIT_MS) {
                delay(RESYNC_POLL_MS)
                waitedMs += RESYNC_POLL_MS
            }
            delay(RESYNC_DELAY_MS)
            if (player.isPlaying && player.currentMediaItem?.mediaId == mediaId) {
                onDone()
                resyncNow(reason)
            }
        }
    }

    /**
     * Puts sound and picture back in step right now, with a seek that starts both afresh from
     * what's already loaded. It goes a millisecond back from where it is: a seek to the very
     * millisecond the player is at is one the player takes as done already and drops, which is what
     * became of most of these before.
     */
    private fun resyncNow(reason: String) {
        syncGuard.resynced(reason)
        player.seekTo((player.currentPosition - RESYNC_BACK_MS).coerceAtLeast(0L))
    }

    /**
     * Has the guard look at sound and picture twice a second while it plays, and resyncs when it
     * finds they've come apart and stayed apart, which is rare. Not while the picture is off, as in
     * the background, where there's nothing to measure and the phone can sleep in between instead.
     */
    private fun watchSync(isPlaying: Boolean) {
        syncWatchJob?.cancel()
        syncWatchJob = null
        val pictureOff =
            player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
        if (!isPlaying || !syncGuard.enabled || pictureOff) return
        syncWatchJob = scope.launch {
            while (true) {
                delay(SYNC_WATCH_MS)
                val reason = syncGuard.watch() ?: continue
                // Not on top of a resync that's already on its way
                if (resyncJob?.isActive != true) resyncNow(reason)
            }
        }
    }

    /**
     * What's playing and how, for the player's Playback info: the formats, the decoders, whether
     * playback is tunneled, and the frames shown and dropped. For finding out why sound and picture
     * drift apart. A stream is in [quality].
     */
    fun info(quality: StreamQuality): List<Pair<String, String>> {
        val uri = player.currentMediaItem?.localConfiguration?.uri
        val local = uri?.scheme == "file" || uri?.scheme == "content"
        return buildList {
            add("Source" to if (local) "Downloaded" else "Streamed, ${quality.name.lowercase()}")
            player.videoFormat?.let { format ->
                add(
                    "Video" to
                        listOfNotNull(
                                format.kind,
                                "${format.width}×${format.height}",
                                format.frameRate.takeIf { it > 0 }?.let { "%.2f fps".format(it) },
                                format.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                            )
                            .joinToString(", ")
                )
            }
            add("Video decoder" to describeDecoder(videoDecoderName))
            player.audioFormat?.let { format ->
                add(
                    "Audio" to
                        listOfNotNull(
                                format.kind,
                                format.sampleRate.takeIf { it > 0 }?.let { "$it Hz" },
                                format.channelCount.takeIf { it > 0 }?.let { "$it channels" },
                            )
                            .joinToString(", ")
                )
            }
            add("Audio decoder" to describeDecoder(audioDecoderName))
            add(
                "Tunneled playback" to
                    when {
                        !tunnelingOn -> "Off"
                        player.isTunnelingEnabled -> "On, in use"
                        else -> "On, but not possible for this video on this phone"
                    }
            )
            player.videoDecoderCounters?.let {
                it.ensureUpdated()
                add(
                    "Frames" to
                        "${it.renderedOutputBufferCount} shown, ${it.droppedBufferCount} dropped, " +
                            "${it.skippedOutputBufferCount} skipped"
                )
                add("Most dropped in a row" to it.maxConsecutiveDroppedBufferCount.toString())
            }
            add("Speed" to "${player.playbackParameters.speed}x")
            add(
                "Buffered ahead" to
                    "%.1f s".format((player.bufferedPosition - player.currentPosition) / 1000.0)
            )
            addAll(syncGuard.info())
        }
    }

    /**
     * What happened to sound and picture lately, oldest first, each with its time of day:
     * rebuffers, the sound running dry, resyncs and why. Shown under the Playback info.
     */
    fun record(): List<String> = syncGuard.record()

    private val Format.kind: String?
        get() = codecs ?: sampleMimeType

    private fun describeDecoder(name: String?): String =
        when {
            name == null -> "Not known yet"
            // Android's own decoders run on the processor rather than the video hardware
            name.startsWith("c2.android.") || name.startsWith("OMX.google.") -> "$name (software)"
            name.contains("ffmpeg", ignoreCase = true) -> "$name (software)"
            else -> name
        }

    private companion object {
        // How long a video plays before sound and picture are put back in step, and how long that
        // waits for it to be playing, looking this often
        const val RESYNC_DELAY_MS = 1_000L
        const val RESYNC_WAIT_MS = 15_000L
        const val RESYNC_POLL_MS = 250L

        // How far back from where it is a resync seeks, so the player doesn't take it as already
        // there
        const val RESYNC_BACK_MS = 1L

        // How much of what was just played stays loaded at most: as far as the back button goes
        const val BACK_BUFFER_MAX_MS = 5_000L
    }
}
