package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.os.Bundle
import android.text.format.DateUtils
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel

/** Lists the chapters of the playing video with their start times. Tapping one jumps to it. */
class ChapterSelectionDialogFragment(private val viewModel: PlayerViewModel) :
    PlayerChoiceDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val chapters = viewModel.uiState.value.currentChapters
        val labels = chapters.mapIndexed { index, chapter ->
            val name =
                chapter.name?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.chapter_number, index + 1)
            val time = DateUtils.formatElapsedTime(chapter.startPosition / 1000)
            "$time  $name"
        }

        return choiceDialog(
            title = getString(R.string.chapters),
            labels = labels,
            checked = viewModel.currentChapterIndex() ?: -1,
        ) {
            viewModel.seekToChapterIndex(it)
        }
    }
}
