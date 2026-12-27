package dev.jdtech.jellyfin.presentation.player

import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import coil3.load
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.player.local.R as PlayerR
import dev.jdtech.jellyfin.player.local.domain.NextOption
import dev.jdtech.jellyfin.player.local.domain.NextPick
import dev.jdtech.jellyfin.player.local.domain.NextQuestion
import dev.jdtech.jellyfin.player.local.domain.UpNext

/**
 * The cards over the video about what comes next: Up next in its last seconds, and "Where to next?"
 * once a JRWI episode has ended. The small picture-in-picture window has neither.
 */
internal class NextCards(
    private val playerView: View,
    onPlayNext: () -> Unit,
    onCancelNext: () -> Unit,
    private val onPick: (NextPick) -> Unit,
    onStopHere: () -> Unit,
) {
    private val upNextCard: View = find(R.id.up_next_card)
    private val upNextLabel: TextView = find(R.id.up_next_label)
    private val upNextTitle: TextView = find(R.id.up_next_title)
    private val upNextPicture = Picture(R.id.up_next_thumbnail)

    private val questionCard: View = find(R.id.where_to_next_card)
    private val rolledRow =
        Row(
            NextPick.ROLLED,
            R.id.where_to_next_rolled,
            R.id.where_to_next_rolled_label,
            R.id.where_to_next_rolled_title,
            R.id.where_to_next_rolled_thumbnail,
        )
    private val episodeRow =
        Row(
            NextPick.EPISODE,
            R.id.where_to_next_episode,
            R.id.where_to_next_episode_label,
            R.id.where_to_next_episode_title,
            R.id.where_to_next_episode_thumbnail,
        )
    private val otherVersion: Button = find(R.id.where_to_next_other)

    private var upNext: UpNext? = null
    private var question: NextQuestion? = null

    /** Whether the video is in its small window. */
    var inSmallWindow: Boolean = false
        set(value) {
            field = value
            showCards()
        }

    init {
        find<View>(R.id.up_next_play).setOnClickListener { onPlayNext() }
        find<View>(R.id.up_next_cancel).setOnClickListener { onCancelNext() }
        otherVersion.setOnClickListener { onPick(NextPick.OTHER_VERSION) }
        find<View>(R.id.where_to_next_cancel).setOnClickListener { onStopHere() }
    }

    fun show(upNext: UpNext?) {
        this.upNext = upNext
        showCards()
        upNext ?: return
        upNextLabel.text = string(PlayerR.string.player_up_next_in, upNext.secondsLeft)
        upNextTitle.text = upNext.title
        upNextPicture.show(upNext.picture)
    }

    fun show(question: NextQuestion?) {
        this.question = question
        showCards()
        question ?: return
        rolledRow.show(
            question.rolled,
            if (question.nextRolled) PlayerR.string.player_after_episode_next_rolled
            else PlayerR.string.player_after_episode_rolled,
            question.secondsUntil(NextPick.ROLLED),
        )
        episodeRow.show(
            question.episode,
            PlayerR.string.player_after_episode_next,
            question.secondsUntil(NextPick.EPISODE),
        )
        otherVersion.isVisible = question.otherVersion != null
        question.otherVersion?.let { version ->
            otherVersion.text =
                string(
                    when (version) {
                        JrwiNextVersion.AUDIO -> PlayerR.string.player_after_episode_as_audio
                        JrwiNextVersion.VIDEO -> PlayerR.string.player_after_episode_as_video
                    }
                )
        }
    }

    private fun showCards() {
        upNextCard.isVisible = upNext != null && !inSmallWindow
        questionCard.isVisible = question != null && !inSmallWindow
    }

    private fun <T : View> find(@IdRes id: Int): T = playerView.findViewById(id)

    private fun string(@StringRes id: Int, vararg args: Any): String =
        playerView.context.getString(id, *args)

    /** One of the question's choices, marked with the seconds when it plays on its own. */
    private inner class Row(
        private val pick: NextPick,
        @IdRes row: Int,
        @IdRes label: Int,
        @IdRes title: Int,
        @IdRes thumbnail: Int,
    ) {
        private val row: View = find(row)
        private val label: TextView = find(label)
        private val title: TextView = find(title)
        private val picture = Picture(thumbnail)

        init {
            this.row.setOnClickListener { onPick(pick) }
        }

        fun show(option: NextOption?, @StringRes name: Int, secondsLeft: Int?) {
            row.isVisible = option != null
            option ?: return
            row.isSelected = secondsLeft != null
            val watched = pick == NextPick.ROLLED && option.watched
            label.text =
                listOfNotNull(
                        string(name),
                        if (watched) string(PlayerR.string.player_after_episode_watched) else null,
                        // Said when it goes on in the audio player
                        if (option.inAudio) string(PlayerR.string.player_after_episode_in_audio)
                        else null,
                        secondsLeft?.let { string(PlayerR.string.player_after_episode_in, it) },
                    )
                    .joinToString(" · ")
            title.text = option.title
            picture.show(option.picture)
        }
    }

    /**
     * A picture loaded once rather than on every update, without an empty box when there's none.
     */
    private inner class Picture(@IdRes id: Int) {
        private val view: ImageView = find(id)
        private var shown: String? = null

        init {
            view.isVisible = false
        }

        fun show(picture: String?) {
            if (picture == shown) return
            shown = picture
            view.isVisible = picture != null
            view.setImageDrawable(null)
            picture?.let {
                view.load(it) { listener(onError = { _, _ -> view.isVisible = false }) }
            }
        }
    }
}
