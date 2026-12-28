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
     * How much was heard in the last [percent] of the time since the timer was set, at [setAtMs],
     * with [heardMs] now. Where it jumped back since to before where it was then, or something else
     * was picked, that's how much was heard since that.
     */
    fun inLast(percent: Int, setAtMs: Long, nowMs: Long, heardMs: Long): Long {
        if (marks.isEmpty()) return 0
        val fromMs = nowMs - (nowMs - setAtMs) * percent / 100
        // It may have been set in the other player: then all that was heard here
        val start = marks.indexOfLast { it.atMs <= fromMs }.coerceAtLeast(0)
        val least = marks.asSequence().drop(start).minOf { it.heardMs }
        return (heardMs - least).coerceAtLeast(0)
    }
}
