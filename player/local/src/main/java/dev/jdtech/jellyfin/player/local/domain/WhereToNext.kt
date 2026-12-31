package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.jrwi.JrwiAfterEpisode
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiNextVersion
import dev.jdtech.jellyfin.jrwi.JrwiShowNext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What can be picked on the "Where to next?" card. */
enum class NextPick {
    ROLLED,
    EPISODE,
    /** The next episode in its other version than the one it goes on in. */
    OTHER_VERSION,
}

/** One of the card's rows: a Just Rolled With It, or the show's next episode. */
data class NextOption(
    val title: String,
    /** Loaded as the player's other pictures are. */
    val picture: String?,
    val watched: Boolean,
    /** It goes on in the app's audio player, where the video player asks. */
    val inAudio: Boolean = false,
)

/**
 * Where to go once a JRWI episode has ended: the Rolled about it, or the show's next episode.
 * [rolledFirst] is what plays when [secondsLeft] runs out.
 */
data class NextQuestion(
    /** Null after the last Rolled in its tab, when only the next episode is offered. */
    val rolled: NextOption?,
    /** Null after the show's last episode. */
    val episode: NextOption?,
    val rolledFirst: Boolean,
    /** Null with autoplay off: nothing plays until one is picked. */
    val secondsLeft: Int?,
    /** What ended was a Rolled itself, and the one offered is the next in its tab. */
    val nextRolled: Boolean,
    /** The next episode's other version to offer; null with none. */
    val otherVersion: JrwiNextVersion?,
) {
    /** What plays on its own, once the seconds have run out. */
    val first: NextPick
        get() = if (rolledFirst) NextPick.ROLLED else NextPick.EPISODE

    /** The seconds until [pick] plays on its own; null for what doesn't. */
    fun secondsUntil(pick: NextPick): Int? = secondsLeft?.takeIf { pick == first }
}

/**
 * What follows the JRWI episode or Rolled [itemId]: [next], the episode it goes on to, and [after],
 * the Rolled to ask about first, when there's one.
 */
class JrwiFollowing(val itemId: Long, val next: JrwiItem?, val after: JrwiAfterEpisode?)

/**
 * The "Where to next?" question at the end of a JRWI episode, the same in both players: what
 * follows the episode, and the card that asks about it, for a few seconds or until it's answered.
 * The player says what each choice is called and plays the one that's picked.
 */
class WhereToNext(
    private val scope: CoroutineScope,
    private val showNext: JrwiShowNext,
    /** Without a connection, what follows is looked for in the downloaded videos, or the audio. */
    private val video: Boolean,
    /** Whether nobody is asked, as they may be asleep: the setting's pick then plays at once. */
    private val unasked: () -> Boolean,
) {
    private val _question = MutableStateFlow<NextQuestion?>(null)

    /** The question on the card, or null while nothing is asked. */
    val question: StateFlow<NextQuestion?> = _question.asStateFlow()

    private var countdown: Job? = null

    /**
     * The Rolled picked after an episode, by its ID, and that episode's next one, which it goes on
     * to rather than to what's after the Rolled in its own tab.
     */
    private var picked: Pair<Long, JrwiItem?>? = null

    /** Looks up what follows [item], whatever versions that has. */
    suspend fun following(item: JrwiItem): JrwiFollowing {
        val pickedAfter = picked?.takeIf { it.first == item.id }
        val after =
            when {
                // At the end of a Rolled: the next Rolled, or the episode after those it's about
                item.covers.isNotEmpty() ->
                    showNext.afterRolled(item, video, episodeAfter = pickedAfter?.second)
                pickedAfter != null -> null
                else -> showNext.rolledAfter(item, video)
            }
        val next = pickedAfter?.second ?: after?.next ?: showNext.after(item, video)
        return JrwiFollowing(item.id, next, after)
    }

    /**
     * Asks whether to watch [rolled] or go on to [episode]. With [timed], the setting's pick is
     * handed to [goOn] when nothing was picked within a few seconds, or at once while nobody is
     * asked; without, it waits.
     */
    fun ask(
        rolled: NextOption?,
        episode: NextOption?,
        nextRolled: Boolean,
        timed: Boolean,
        otherVersion: JrwiNextVersion? = null,
        goOn: (NextPick) -> Unit,
    ) {
        close()
        if (rolled == null && episode == null) return
        val rolledFirst = rolled != null && (episode == null || showNext.prefersRolled(nextRolled))
        val first = if (rolledFirst) NextPick.ROLLED else NextPick.EPISODE
        if (timed && unasked()) {
            goOn(first)
            return
        }
        val question =
            NextQuestion(
                rolled = rolled,
                episode = episode,
                rolledFirst = rolledFirst,
                secondsLeft = ANSWER_SECONDS.takeIf { timed },
                nextRolled = nextRolled,
                otherVersion = otherVersion,
            )
        _question.value = question
        if (!timed) return
        countdown = scope.launch {
            for (left in ANSWER_SECONDS downTo 1) {
                _question.value = question.copy(secondsLeft = left)
                delay(1_000)
            }
            close()
            goOn(first)
        }
    }

    /** [after]'s Rolled was picked: remembers which episode it goes on to. */
    fun rolledPicked(after: JrwiAfterEpisode) {
        // The next Rolled in the tab goes on to the episode after those it's about itself, which is
        // found when it starts
        picked = after.rolled?.takeIf { !after.nextRolled }?.let { it.id to after.next }
    }

    /** Nothing plays on its own any more: the question waits for an answer. */
    fun stopTimer() {
        countdown?.cancel()
        _question.update { it?.copy(secondsLeft = null) }
    }

    /** Takes the card away, and nothing plays on its own any more. */
    fun close() {
        countdown?.cancel()
        _question.value = null
    }
}
