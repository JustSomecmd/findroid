package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.os.Bundle
import dev.jdtech.jellyfin.player.core.domain.models.StreamQuality
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel

/**
 * Lets the user pick the original file or a lower quality converted by the server. Only the sound
 * has a button of its own, which goes on in the app's audio player; when the video plays only its
 * sound already, as Settings can start it, none is ticked.
 */
class QualitySelectionDialogFragment(private val viewModel: PlayerViewModel) :
    PlayerChoiceDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val qualities = StreamQuality.entries.filter { it != StreamQuality.AUDIO_ONLY }
        val labels = qualities.map { quality ->
            when (quality) {
                StreamQuality.ORIGINAL -> getString(R.string.quality_original_summary)
                else -> quality.label
            }
        }

        return choiceDialog(
            title = getString(R.string.select_quality),
            labels = labels,
            checked = qualities.indexOf(viewModel.uiState.value.currentQuality),
        ) {
            viewModel.selectQuality(qualities[it])
        }
    }
}
