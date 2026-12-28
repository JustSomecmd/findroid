package dev.jdtech.jellyfin.player.local.domain

/**
 * How much a player had played at each moment since the sleep timer was set, to go back to where it
 * was at one of those. The clock and what's heard don't go alike: it can be paused, or play faster.
 */
class HeardOverTime {
    private class Mark(val atMs: Long, val heardMs: Long)

    private val marks = ArrayDeque<Mark>()

    /** The timer is set. */
    fun restart() = marks.clear()

    /** At [atMs] on the clock, [heardMs] had been heard ([PlayedTrail.heardMs]). */
    fun note(atMs: Long, heardMs: Long) = marks.addLast(Mark(atMs, heardMs))

    /**
     * How much was heard since [atMs] on the clock, with [heardMs] by now. Where it jumped back
     * since to before where it was then, or something else was picked, that's how much was heard
     * since that. All that was heard here, when it was still in the other player at that moment.
     */
    fun since(atMs: Long, heardMs: Long): Long {
        val start = marks.indexOfLast { it.atMs <= atMs }.coerceAtLeast(0)
        val least = marks.asSequence().drop(start).minOfOrNull { it.heardMs } ?: return 0
        return (heardMs - least).coerceAtLeast(0)
    }
}
