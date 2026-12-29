package dev.jdtech.jellyfin.player.local.domain

import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidSegmentType
import kotlin.test.Test
import kotlin.test.assertEquals

/** When the players look again whether there's something to skip. */
class SkipRulesTest {
    private val segments = listOf(segment(60_000, 90_000), segment(10_300, 20_000))

    private fun segment(startMs: Long, endMs: Long) =
        FindroidSegment(FindroidSegmentType.UNKNOWN, startMs, endMs)

    private fun nextLook(positionMs: Long, speed: Float = 1f) =
        segments.nextStartInMs(positionMs, speed, atMostMs = 250)

    @Test
    fun `right when the next one starts`() {
        assertEquals(120L, nextLook(10_180))
        assertEquals(40L, nextLook(59_960))
    }

    @Test
    fun `sooner when it plays faster`() {
        assertEquals(60L, nextLook(10_180, speed = 2f))
    }

    @Test
    fun `no later than asked while the next one is far off, or there's none`() {
        assertEquals(250L, nextLook(5_000))
        assertEquals(250L, nextLook(95_000))
    }

    @Test
    fun `not over and over in the last moment before it`() {
        assertEquals(10L, nextLook(10_299))
    }

    @Test
    fun `one that starts where the last one ended is next`() {
        val touching = segments + segment(20_000, 25_000)
        assertEquals(10L, touching.nextStartInMs(20_000, 1f, atMostMs = 250))
    }
}
