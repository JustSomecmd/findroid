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
import kotlinx.coroutines.launch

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

    /**
     * Has the player let go of the JRWI episode [itemId], with its place saved, so its video can go
     * on from there. [then] is told whether it had it.
     */
    fun handOver(itemId: Long?, then: (Boolean) -> Unit) {
        if (itemId == null || player.state.value.jrwiItem?.id != itemId) {
            then(false)
            return
        }
        viewModelScope.launch {
            player.closeForVideo()
            then(true)
        }
    }
}
