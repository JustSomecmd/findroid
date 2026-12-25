package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.os.Bundle
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel

class SpeedSelectionDialogFragment(private val viewModel: PlayerViewModel) :
    PlayerChoiceDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        choiceDialog(
            title = getString(R.string.select_playback_speed),
            labels = SPEEDS.map { "${it.toString().removeSuffix(".0")}x" },
            checked = SPEEDS.indexOf(viewModel.playbackSpeed),
        ) {
            viewModel.selectSpeed(SPEEDS[it])
        }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
