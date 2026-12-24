package com.alhaq.amnishield.utils

import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class WeeklyUsageReportCalculatorTest {

    @Test
    fun `computeHourlyAverageMinutes returns 24 zeros when no sessions exist`() {
        val result = WeeklyUsageReportCalculator.computeHourlyAverageMinutes(emptyList())
        assertEquals(24, result.size)
        assertTrue(result.all { it == 0 })
    }

    @Test
    fun `computeHourlyAverageMinutes splits sessions accurately across hour boundaries`() {
        val zone = ZoneId.of("UTC")
        // 40 minutes starting at 09:40 -> 20m in hour 9 and 20m in hour 10 (over 1 day = 20m each)
        val session = AllAppsUsageFragment.UsageSession(
            startTime = ZonedDateTime.of(2026, 12, 16, 9, 40, 0, 0, zone),
            durationMillis = 40L * 60_000L
        )
        val result = WeeklyUsageReportCalculator.computeHourlyAverageMinutes(listOf(session), daysCount = 1)
        assertEquals(24, result.size)
        assertEquals(20, result[9])
        assertEquals(20, result[10])
        assertEquals(0, result[8])
        assertEquals(0, result[11])
    }

    @Test
    fun `aggregateInterceptionsByPackage counts only events with non-blank packages`() {
        val events = listOf(
            BlockingStatsManager.BlockEvent(
                timestamp = 1L,
                type = BlockingStatsManager.BlockType.APP_BLOCK,
                packageName = "com.instagram.android"
            ),
            BlockingStatsManager.BlockEvent(
                timestamp = 2L,
                type = BlockingStatsManager.BlockType.VIEW_REEL_BLOCK,
                packageName = "com.instagram.android"
            ),
            BlockingStatsManager.BlockEvent(
                timestamp = 3L,
                type = BlockingStatsManager.BlockType.KEYWORD_BLOCK,
                packageName = null
            ),
            BlockingStatsManager.BlockEvent(
                timestamp = 4L,
                type = BlockingStatsManager.BlockType.APP_BLOCK,
                packageName = "com.zhiliaoapp.musically"
            )
        )
        val aggregated = WeeklyUsageReportCalculator.aggregateInterceptionsByPackage(events)
        assertEquals(2, aggregated["com.instagram.android"])
        assertEquals(1, aggregated["com.zhiliaoapp.musically"])
        assertEquals(2, aggregated.size)
    }
}
