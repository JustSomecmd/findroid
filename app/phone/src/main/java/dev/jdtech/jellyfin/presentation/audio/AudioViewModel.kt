package dev.jdtech.jellyfin.presentation.audio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayingComments
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject

/** The app's one audio player, for the pages that show or control it. */
@HiltViewModel
class AudioViewModel
@Inject
constructor(
    val player: AudioPlayer,
    val transcripts: JrwiTranscripts,
    val playedDownloads: PlayedDownloads,
    val comments: PlayingComments,
    appPreferences: AppPreferences,
) : ViewModel() {
    /** Whether the play button has the accent, as the video player's has with the same setting. */
    val accentControls = appPreferences.stateOf(appPreferences.playerAccentControls, viewModelScope)
}
