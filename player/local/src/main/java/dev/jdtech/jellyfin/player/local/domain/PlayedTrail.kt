package dev.jdtech.jellyfin.player.local.domain

/**
 * What a player played lately, so it can go back by how much of it was heard: not counting what was
 * skipped, and from one video into the one before it. It's kept as stretches played without a jump,
 * each of one [T].
 */
class PlayedTrail<T> {
    private class Stretch<T>(val key: String, val what: T, val fromMs: Long, var toMs: Long)

    /** One that started after the place gone back to, first played from [startedAtMs]. */
    class Later<T>(val what: T, val startedAtMs: Long)

    /** The place gone back to, and what started after it, the last one first. */
    class Spot<T>(val what: T, val positionMs: Long, val later: List<Later<T>>)

    private val stretches = ArrayDeque<Stretch<T>>()
    // How much was heard in what isn't kept any more
    private var forgottenMs = 0L

    /** What plays, or played last. */
    val current: T?
        get() = stretches.lastOrNull()?.what

    /**
     * What's known as [key] starts at [positionMs]. Unless it [follows] what played before, that
     * isn't gone back into. The same one again, such as in another quality, plays on.
     */
    fun start(key: String, positionMs: Long, follows: Boolean, what: () -> T) {
        val last = stretches.lastOrNull()
        if (last?.key == key) {
            moved(last.toMs, positionMs)
            return
        }
        if (!follows) {
            stretches.clear()
            forgottenMs = 0
        }
        add(Stretch(key, what(), positionMs, positionMs))
    }

    /** It was left at [positionMs] for something else. */
    fun left(positionMs: Long) {
        val last = stretches.lastOrNull() ?: return
        last.toMs = maxOf(last.fromMs, positionMs)
    }

    /** What plays jumped from one place to another. */
    fun moved(fromMs: Long, toMs: Long) {
        val last = stretches.lastOrNull() ?: return
        left(fromMs)
        when {
            // Nothing of it played yet: it starts there instead
            last.toMs == last.fromMs -> stretches.removeLast()
            toMs in last.toMs..last.toMs + SAME_MS -> {
                last.toMs = toMs
                return
            }
            // Back: what plays again doesn't count twice
            toMs < last.toMs -> {
                while (true) {
                    val heard = stretches.lastOrNull() ?: break
                    if (heard.key != last.key || heard.fromMs <= toMs) break
                    stretches.removeLast()
                }
                val there = stretches.lastOrNull()?.takeIf { it.key == last.key }
                if (there != null && toMs <= there.toMs) {
                    there.toMs = toMs
                    return
                }
            }
        }
        add(Stretch(last.key, last.what, toMs, toMs))
    }

    /** How much of it was heard until [nowMs]: less than before after a jump back. */
    fun heardMs(nowMs: Long): Long {
        left(nowMs)
        return forgottenMs + stretches.sumOf { it.toMs - it.fromMs }
    }

    /**
     * Goes back by [byMs] of what played until [nowMs], which is then where the trail ends. Where
     * less than that was played, it's further back in the first of it, as far as that goes.
     */
    fun back(nowMs: Long, byMs: Long): Spot<T>? {
        left(nowMs)
        val later = mutableListOf<Later<T>>()
        var toGo = byMs
        while (true) {
            val last = stretches.lastOrNull() ?: return null
            val length = last.toMs - last.fromMs
            if (length >= toGo) {
                last.toMs -= toGo
                return Spot(last.what, last.toMs, later)
            }
            toGo -= length
            stretches.removeLast()
            val before = stretches.lastOrNull()
            if (before == null) {
                val at = (last.fromMs - toGo).coerceAtLeast(0)
                add(Stretch(last.key, last.what, at, at))
                return Spot(last.what, at, later)
            }
            if (before.key != last.key) later += Later(last.what, last.fromMs)
        }
    }

    /** Where [back] would go in what plays, without going; null when it's in what played before. */
    fun placeBack(nowMs: Long, byMs: Long): Long? {
        left(nowMs)
        val playing = stretches.lastOrNull()?.key ?: return null
        var toGo = byMs
        for (stretch in stretches.asReversed()) {
            if (stretch.key != playing) return null
            val length = stretch.toMs - stretch.fromMs
            if (length >= toGo) return stretch.toMs - toGo
            toGo -= length
        }
        return (stretches.first().fromMs - toGo).coerceAtLeast(0)
    }

    /**
     * How much of what plays was heard since it was at [placeMs], so [placeBack] by that is there
     * again. A place that was skipped is where it went on after that, and one before where it
     * started, when something else played before it, is where it started.
     */
    fun heardSince(nowMs: Long, placeMs: Long): Long {
        left(nowMs)
        val playing = stretches.lastOrNull()?.key ?: return 0
        var heardMs = 0L
        for (stretch in stretches.asReversed()) {
            if (stretch.key != playing || placeMs >= stretch.toMs) return heardMs
            if (placeMs >= stretch.fromMs) return heardMs + stretch.toMs - placeMs
            heardMs += stretch.toMs - stretch.fromMs
        }
        return heardMs + stretches.first().fromMs - placeMs
    }

    private fun add(stretch: Stretch<T>) {
        stretches.addLast(stretch)
        if (stretches.size > KEPT) {
            val first = stretches.removeFirst()
            forgottenMs += first.toMs - first.fromMs
        }
    }

    private companion object {
        // A jump this small forward isn't one: the player settling on a place
        const val SAME_MS = 1_000L
        const val KEPT = 200
    }
}
