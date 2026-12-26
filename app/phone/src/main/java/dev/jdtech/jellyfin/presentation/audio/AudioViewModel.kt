package dev.jdtech.jellyfin.presentation.audio

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.audio.AudioPlayer
import dev.jdtech.jellyfin.jrwi.JrwiTranscripts
import dev.jdtech.jellyfin.player.local.domain.PlayedDownloads
import dev.jdtech.jellyfin.player.local.domain.PlayingComments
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
) : ViewModel()
