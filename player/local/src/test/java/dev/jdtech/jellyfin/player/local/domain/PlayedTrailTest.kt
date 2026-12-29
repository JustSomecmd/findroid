package dev.jdtech.jellyfin.player.local.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlayedTrailTest {
    private val trail = PlayedTrail<String>()

    private fun starts(key: String, atSeconds: Int = 0, follows: Boolean = false) =
        trail.start(key, atSeconds.ms, follows) { "video $key" }

    private fun jumps(from: Int, to: Int) = trail.moved(from.ms, to.ms)

    private val Int.ms: Long
        get() = this * 1_000L

    /** Goes back by [seconds] from [now], and checks where that is. */
    private fun assertBack(now: Int, seconds: Int, to: Int, inVideo: String = "a") {
        val spot = assertNotNull(trail.back(now.ms, seconds.ms))
        assertEquals("video $inVideo" to to.ms, spot.what to spot.positionMs)
    }

    @Test
    fun `back in what played without a jump`() {
        starts("a", atSeconds = 100)
        assertEquals(60.ms, trail.heardMs(160.ms))
        assertBack(now = 160, seconds = 20, to = 140)
    }

    @Test
    fun `what was jumped over isn't counted`() {
        starts("a")
        jumps(from = 60, to = 300)
        assertEquals(90.ms, trail.heardMs(330.ms))
        // Half of it since the jump, the other half before
        assertBack(now = 330, seconds = 60, to = 30)
    }

    @Test
    fun `what plays again after a jump back isn't counted twice`() {
        starts("a")
        jumps(from = 100, to = 40)
        assertEquals(60.ms, trail.heardMs(60.ms))
        assertBack(now = 60, seconds = 30, to = 30)
    }

    @Test
    fun `a jump back over an earlier jump forgets both`() {
        starts("a")
        jumps(from = 50, to = 200)
        jumps(from = 260, to = 20)
        assertEquals(25.ms, trail.heardMs(25.ms))
    }

    @Test
    fun `a jump back to what was never heard starts anew there`() {
        starts("a", atSeconds = 100)
        jumps(from = 130, to = 50)
        assertEquals(10.ms, trail.heardMs(60.ms))
    }

    /** What was heard since [place] is [seconds], and going back by that is at [lands]. */
    private fun assertSince(now: Int, place: Int, seconds: Int, lands: Int = place) {
        assertEquals(seconds.ms, trail.heardSince(now.ms, place.ms))
        assertEquals(lands.ms, trail.placeBack(now.ms, seconds.ms))
    }

    @Test
    fun `back to a place that was picked`() {
        starts("a", atSeconds = 100)
        assertSince(now = 160, place = 140, seconds = 20)
        // Before where it started, as far as the video goes
        assertSince(now = 160, place = 30, seconds = 130)
    }

    @Test
    fun `a picked place that was jumped over is where it went on`() {
        starts("a")
        jumps(from = 60, to = 300)
        assertSince(now = 330, place = 310, seconds = 20)
        assertSince(now = 330, place = 200, seconds = 30, lands = 300)
        assertSince(now = 330, place = 50, seconds = 40)
    }

    @Test
    fun `a picked place isn't in the video before`() {
        starts("a")
        trail.left(200.ms)
        starts("b", atSeconds = 10, follows = true)
        assertSince(now = 50, place = 20, seconds = 30)
        assertSince(now = 50, place = 0, seconds = 40, lands = 10)
    }

    @Test
    fun `settling on a place isn't a jump`() {
        starts("a")
        trail.moved(30.ms, 30.ms + 400)
        assertEquals(60.ms, trail.heardMs(60.ms))
        assertBack(now = 60, seconds = 45, to = 15)
    }

    @Test
    fun `into the video before when that one was followed`() {
        starts("a")
        trail.left(200.ms)
        starts("b", follows = true)
        val spot = assertNotNull(trail.back(30.ms, 50.ms))
        assertEquals("video a", spot.what)
        assertEquals(180.ms, spot.positionMs)
        assertEquals(listOf("video b" to 0L), spot.later.map { it.what to it.startedAtMs })
    }

    @Test
    fun `over a whole video into the one before it`() {
        starts("a")
        trail.left(100.ms)
        starts("b", atSeconds = 5, follows = true)
        trail.left(25.ms)
        starts("c", follows = true)
        val spot = assertNotNull(trail.back(10.ms, 40.ms))
        assertEquals("video a" to 90.ms, spot.what to spot.positionMs)
        // The last one first, each from where it started
        assertEquals(
            listOf("video c" to 0L, "video b" to 5.ms),
            spot.later.map { it.what to it.startedAtMs },
        )
    }

    @Test
    fun `not into a video that was left for another one`() {
        starts("a")
        trail.left(200.ms)
        starts("b", atSeconds = 60, follows = false)
        assertEquals(20.ms, trail.heardMs(80.ms))
        // Further than was heard: on in the video itself
        assertBack(now = 80, seconds = 50, to = 30, inVideo = "b")
    }

    @Test
    fun `not before the start`() {
        starts("a", atSeconds = 10)
        assertBack(now = 20, seconds = 300, to = 0)
    }

    @Test
    fun `the same video again plays on`() {
        starts("a")
        trail.left(50.ms)
        // As in another quality
        starts("a", atSeconds = 50)
        assertEquals(70.ms, trail.heardMs(70.ms))
    }

    @Test
    fun `after going back it goes on from there`() {
        starts("a")
        assertBack(now = 100, seconds = 40, to = 60)
        assertEquals(70.ms, trail.heardMs(70.ms))
    }

    @Test
    fun `where it would land is where it lands`() {
        starts("a")
        jumps(from = 60, to = 300)
        assertEquals(30.ms, trail.placeBack(330.ms, 60.ms))
        assertBack(now = 330, seconds = 60, to = 30)
    }

    @Test
    fun `no place in what plays when it's in the video before`() {
        starts("a")
        trail.left(200.ms)
        starts("b", follows = true)
        assertNull(trail.placeBack(30.ms, 50.ms))
        assertEquals(10.ms, trail.placeBack(30.ms, 20.ms))
    }

    @Test
    fun `nothing to go back in`() {
        assertNull(trail.back(0, 60.ms))
        assertNull(trail.placeBack(0, 60.ms))
        assertEquals(0L, trail.heardMs(0))
    }

    @Test
    fun `what's too long ago to keep still counts as heard`() {
        starts("a")
        // A jump ahead after each second, more often than is kept
        repeat(300) { jumps(from = it * 10 + 1, to = it * 10 + 10) }
        assertEquals(300.ms, trail.heardMs(3_000.ms))
        assertEquals(2_900.ms, trail.back(3_000.ms, 10.ms)?.positionMs)
    }
}
