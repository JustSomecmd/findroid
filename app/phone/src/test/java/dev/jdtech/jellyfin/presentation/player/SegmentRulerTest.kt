package dev.jdtech.jellyfin.presentation.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SegmentRulerTest {
    @Test
    fun `an end is written to the hundredth`() {
        assertEquals("4:12.34", toTheHundredth(252_349))
        assertEquals("0:00.05", toTheHundredth(50))
        assertEquals("1:00:01.00", toTheHundredth(3_601_009))
    }
}
