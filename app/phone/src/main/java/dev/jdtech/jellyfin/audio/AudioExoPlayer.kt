package dev.jdtech.jellyfin.audio

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import dev.jdtech.jellyfin.player.local.domain.OpusHeaderRenderersFactory
import dev.jdtech.jellyfin.player.local.domain.offlineAwareMediaSources
import dev.jdtech.jellyfin.settings.domain.AppPreferences

/** The ExoPlayer the audio player plays with: only sound, in the background too. */
internal fun audioExoPlayer(context: Context, preferences: AppPreferences): ExoPlayer {
    // The app's FFmpeg decoders too, for videos' sound that the phone can't play itself, and Opus
    // from an MP4 given to the phone's decoder the right way round, so its first 0.3 seconds
    // aren't lost
    val renderers =
        OpusHeaderRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    val player =
        ExoPlayer.Builder(context, renderers)
            // Offline, only what's on the phone plays
            .setMediaSourceFactory(
                offlineAwareMediaSources(context) { preferences.getValue(preferences.offlineMode) }
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                // Pauses for calls and other players, and the video player pauses it
                true,
            )
            // Pauses when headphones are unplugged
            .setHandleAudioBecomingNoisy(true)
            // Keeps the phone and Wi-Fi awake while it streams with the screen off; set for each
            // episode, as one on the phone needs no Wi-Fi
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // For the notification and Bluetooth, as far as the buttons
            .setSeekBackIncrementMs(preferences.getValue(preferences.playerSeekBackInc))
            .setSeekForwardIncrementMs(preferences.getValue(preferences.playerSeekForwardInc))
            .build()
    // Only the sound of a video file on the phone, without decoding its picture
    player.trackSelectionParameters =
        player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            // Not handed to the audio chip: on some phones, with the app in the background, the
            // sound stopped after a while as the player went on as if it played
            .setAudioOffloadPreferences(AudioOffloadPreferences.DEFAULT)
            .build()
    return player
}
