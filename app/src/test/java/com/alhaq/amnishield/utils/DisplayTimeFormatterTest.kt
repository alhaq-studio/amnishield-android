package com.alhaq.amnishield.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayTimeFormatterTest {

    @Test
    fun formatDurationWords_formatsWithoutLeadingSpaces() {
        assertEquals("5 mins", DisplayTimeFormatter.formatDurationWords(5 * 60_000L, includeSeconds = false))
        assertEquals("1 hr 12 mins", DisplayTimeFormatter.formatDurationWords(72 * 60_000L, includeSeconds = false))
        assertEquals("2 mins 30 secs", DisplayTimeFormatter.formatDurationWords(150_000L, includeSeconds = true))
        assertEquals("", DisplayTimeFormatter.formatDurationWords(0L))
    }

    @Test
    fun formatCompactDuration_handlesSubMinuteAndHours() {
        assertEquals("<1m", DisplayTimeFormatter.formatCompactDuration(30_000L))
        assertEquals("45m", DisplayTimeFormatter.formatCompactDuration(45 * 60_000L))
        assertEquals("2h", DisplayTimeFormatter.formatCompactDuration(120 * 60_000L))
        assertEquals("1h15m", DisplayTimeFormatter.formatCompactDuration(75 * 60_000L))
    }

    @Test
    fun minutesConversion_roundTripsCleanly() {
        val total = DisplayTimeFormatter.minutesSinceMidnight(14, 35)
        assertEquals(875, total)
        assertEquals(14 to 35, DisplayTimeFormatter.toHourMinute(total))
        assertTrue(DisplayTimeFormatter.todayLabel().isNotBlank())
    }
}
