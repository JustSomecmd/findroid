package dev.jdtech.jellyfin.player.local.presentation

import androidx.media3.common.Player
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter

/** Which of its chapters what plays is in, and moving between them. */
class PlayerChapters(
    private val player: Player,
    private val chapters: () -> List<PlayerChapter>,
) {
    /** The chapter that's playing, or null before the first and without any. */
    val current: Int?
        get() =
            chapters().indexOfLast { it.startPosition <= player.currentPosition }.takeIf { it >= 0 }

    val inLast: Boolean
        get() = chapters().isNotEmpty() && current == chapters().lastIndex

    /** Goes to the chapter at [index], and gives it. */
    fun goTo(index: Int): PlayerChapter? =
        chapters().getOrNull(index)?.also { player.seekTo(it.startPosition) }

    fun next(): PlayerChapter? = current?.let { goTo(minOf(it + 1, chapters().lastIndex)) }

    /** The chapter before, or once this one has played for a few seconds its own start. */
    fun previous(): PlayerChapter? {
        val index = current ?: return null
        val playedMs = player.currentPosition - chapters()[index].startPosition
        return goTo(if (playedMs > START_AGAIN_MS) index else maxOf(index - 1, 0))
    }

    private companion object {
        const val START_AGAIN_MS = 5_000L
    }
}
