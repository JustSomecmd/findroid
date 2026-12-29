package dev.jdtech.jellyfin.progress

import dev.jdtech.jellyfin.coordinator.CoordinatorWatchedRule
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayedRuleTest {
    private fun watched(position: Int, duration: Int, rule: CoordinatorWatchedRule?) =
        PlayedRule.watched(position * 1_000L, duration * 1_000L, rule)

    @Test
    fun `the app's own rule is nine tenths of the way`() {
        assertFalse(watched(539, 600, rule = null))
        assertTrue(watched(540, 600, rule = null))
    }

    @Test
    fun `a server's rule is the seconds left`() {
        val rule = CoordinatorWatchedRule(leftSeconds = 60.0, shortPercent = 5.0)
        assertFalse(watched(3_530, 3_600, rule))
        assertTrue(watched(3_545, 3_600, rule))
    }

    @Test
    fun `or a share of something short`() {
        // 5% of 100 seconds, rather than its last minute
        val rule = CoordinatorWatchedRule(leftSeconds = 60.0, shortPercent = 5.0)
        assertFalse(watched(90, 100, rule))
        assertTrue(watched(96, 100, rule))
    }

    @Test
    fun `without a length nothing is watched`() {
        assertFalse(watched(100, 0, rule = null))
        assertFalse(watched(100, 0, CoordinatorWatchedRule()))
        // As ExoPlayer gives a length it doesn't know
        assertFalse(PlayedRule.watched(100, Long.MIN_VALUE + 1, rule = null))
    }

    @Test
    fun `an episode goes by the archive's rule and the rest by the coordinator's`() {
        val rules =
            PlayedRule.Rules(
                ta = CoordinatorWatchedRule(leftSeconds = 10.0),
                jrwi = CoordinatorWatchedRule(leftSeconds = 120.0),
            )
        // A minute and a half before the end of an hour
        val position = 3_510_000L
        assertTrue(rules.watched(position, 3_600_000, jrwi = true))
        assertFalse(rules.watched(position, 3_600_000, jrwi = false))
    }

    @Test
    fun `before anything's read, the app's own for both`() {
        for (jrwi in listOf(true, false)) {
            assertFalse(PlayedRule.OWN.watched(3_200_000, 3_600_000, jrwi))
            assertTrue(PlayedRule.OWN.watched(3_250_000, 3_600_000, jrwi))
        }
    }
}
