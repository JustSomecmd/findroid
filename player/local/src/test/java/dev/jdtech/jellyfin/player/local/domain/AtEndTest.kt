package dev.jdtech.jellyfin.player.local.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a seek ends what plays, and which skips go all the way there. */
class AtEndTest {
    private val length = 634_500L

    @Test
    fun `the last moment and anything past it is the end`() {
        assertTrue(isEnd(length, length))
        assertTrue(isEnd(length - 1, length))
        assertTrue(isEnd(length + 9_000, length))
        assertFalse(isEnd(length - 500, length))
    }

    @Test
    fun `without a length there's no end yet`() {
        assertFalse(isEnd(10_000, Long.MIN_VALUE + 1))
        assertFalse(isEnd(0, 0))
        assertFalse(isEnd(0, 80))
    }

    @Test
    fun `a segment up to the last second goes all the way`() {
        assertEquals(length, skipTarget(length - 900, length))
        assertEquals(length, skipTarget(length + 700, length))
    }

    @Test
    fun `any other ends where it ends`() {
        assertEquals(600_000L, skipTarget(600_000, length))
        assertEquals(600_000L, skipTarget(600_000, Long.MIN_VALUE + 1))
    }
}
