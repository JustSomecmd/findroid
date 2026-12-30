package dev.jdtech.jellyfin.player.local.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StillWatchingTest {
    private val stillWatching = StillWatching().apply { started(again = false) }

    /** It ends, and another follows by itself. */
    private fun goesOn(again: Boolean = false) {
        stillWatching.goesOnByItself()
        stillWatching.started(again)
    }

    private fun asksAtEnd(): Boolean {
        stillWatching.ended()
        return stillWatching.asks
    }

    @Test
    fun `not after a video that was picked`() {
        assertFalse(asksAtEnd())
    }

    @Test
    fun `after one that started by itself and wasn't touched`() {
        asksAtEnd()
        goesOn()
        assertTrue(asksAtEnd())
    }

    @Test
    fun `not when something was touched while it played`() {
        asksAtEnd()
        goesOn()
        stillWatching.touched()
        assertFalse(asksAtEnd())
        // The next one plays by itself again
        goesOn()
        assertTrue(asksAtEnd())
    }

    @Test
    fun `what was touched in the video before doesn't count`() {
        stillWatching.touched()
        assertFalse(asksAtEnd())
        goesOn()
        assertTrue(asksAtEnd())
    }

    @Test
    fun `whoever answers is there for the next one`() {
        asksAtEnd()
        goesOn()
        assertTrue(asksAtEnd())
        stillWatching.touched()
        assertFalse(stillWatching.asks)
        goesOn()
        assertFalse(asksAtEnd())
        goesOn()
        assertTrue(asksAtEnd())
    }

    @Test
    fun `the same video loaded again changes nothing`() {
        asksAtEnd()
        goesOn()
        stillWatching.started(again = true)
        assertTrue(asksAtEnd())
    }

    @Test
    fun `a playlist of one video that starts over`() {
        asksAtEnd()
        goesOn(again = true)
        assertTrue(asksAtEnd())
    }

    @Test
    fun `skipped back at the end and watched again`() {
        asksAtEnd()
        goesOn()
        assertTrue(asksAtEnd())
        stillWatching.touched()
        assertFalse(asksAtEnd())
    }
}
