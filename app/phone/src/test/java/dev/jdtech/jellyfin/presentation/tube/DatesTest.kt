package dev.jdtech.jellyfin.presentation.tube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DatesTest {
    private fun day(date: String?) = parseDate(date)?.toLocalDate()?.toString()

    @Test
    fun `with a time and a time zone`() {
        assertEquals("2026-12-02", day("2026-12-02T01:12:00+00:00"))
        assertEquals("2026-12-02", day("2026-12-02T01:12:00Z"))
    }

    @Test
    fun `without a time zone, or without a time`() {
        assertEquals("2026-12-02", day("2026-12-02T01:12:00"))
        assertEquals("2026-12-02", day("2026-12-02"))
    }

    @Test
    fun `anything else is no date`() {
        assertNull(day(null))
        assertNull(day(""))
        assertNull(day("yesterday"))
    }
}
