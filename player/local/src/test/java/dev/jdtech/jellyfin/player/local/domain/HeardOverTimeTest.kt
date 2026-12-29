package dev.jdtech.jellyfin.player.local.domain

import kotlin.test.Test
import kotlin.test.assertEquals

/** In minutes: what matters is how the clock and what was heard differ. */
class HeardOverTimeTest {
    private val heard = HeardOverTime()

    /** Notes each of [marks], a time on the clock with how much had been heard by then. */
    private fun played(vararg marks: Pair<Long, Long>) = marks.forEach { (clock, heardBy) ->
        heard.note(clock, heardBy)
    }

    @Test
    fun `as much as the clock while it plays on`() {
        played(0L to 0L, 15L to 15L, 30L to 30L)
        assertEquals(45L, heard.since(15, 60))
    }

    @Test
    fun `less after a pause`() {
        // Paused from 20 to 50
        played(0L to 0L, 15L to 15L, 20L to 20L, 35L to 20L, 50L to 20L)
        assertEquals(15L, heard.since(15, 30))
    }

    @Test
    fun `more at another speed`() {
        played(0L to 0L, 15L to 30L, 30L to 60L)
        assertEquals(60L, heard.since(15, 90))
    }

    @Test
    fun `from where it jumped back to when that's before the moment`() {
        // At 40 it went back to before what had been heard by 15
        played(0L to 0L, 15L to 15L, 30L to 30L, 40L to 5L, 50L to 15L)
        assertEquals(20L, heard.since(15, 25))
    }

    @Test
    fun `a jump back to after the moment doesn't change where that was`() {
        played(0L to 0L, 15L to 15L, 40L to 40L, 45L to 25L)
        assertEquals(20L, heard.since(15, 35))
    }

    @Test
    fun `all of it when it wasn't here yet at that moment`() {
        // Handed over by the other player after 30 minutes
        played(30L to 0L, 45L to 15L)
        assertEquals(30L, heard.since(10, 30))
    }

    @Test
    fun `nothing before it's noted, or after a new start`() {
        assertEquals(0L, heard.since(0, 10))
        played(0L to 0L, 15L to 15L)
        heard.restart()
        assertEquals(0L, heard.since(0, 20))
    }
}
