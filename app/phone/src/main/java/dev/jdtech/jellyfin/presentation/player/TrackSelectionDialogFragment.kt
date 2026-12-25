package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.os.Bundle
import androidx.media3.common.C
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.getTrackNames
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel

class TrackSelectionDialogFragment(
    private val type: @C.TrackType Int,
    private val viewModel: PlayerViewModel,
) : PlayerChoiceDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val titleResource =
            when (type) {
                C.TRACK_TYPE_AUDIO -> R.string.select_audio_track
                C.TRACK_TYPE_TEXT -> R.string.select_subtitle_track
                else -> throw IllegalStateException("TrackType must be AUDIO or TEXT")
            }
        val tracksGroups =
            viewModel.player.currentTracks.groups.filter { it.type == type && it.isSupported }
        // "None" comes first, which switchToTrack knows as -1
        return choiceDialog(
            title = getString(titleResource),
            labels = listOf(getString(R.string.none)) + tracksGroups.getTrackNames(),
            checked = tracksGroups.indexOfFirst { it.isSelected } + 1,
        ) {
            viewModel.switchToTrack(type, it - 1)
        }
    }
}
