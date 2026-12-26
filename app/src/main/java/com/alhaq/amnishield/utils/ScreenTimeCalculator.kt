package com.alhaq.amnishield.utils

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.alhaq.amnishield.ui.state.ScreenTimeDay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Midnight-aligned interactive screen time calculator backed by Android UsageEvents
 * with single-source-of-truth ignored-app and system-package exclusion.
 *
 * Guarantees:
 * 1. Resets automatically at 00:00:00.000 local time.
 * 2. Prevents overlap inflation by merging intervals instead of summing concurrent packages.
 * 3. Strictly bounded by elapsed wall-clock time within the query window.
 */
object ScreenTimeCalculator {

    fun getStartOfDayMillis(offsetDays: Int = 0): Long {
        return Calendar.getInstance().apply {
            if (offsetDays > 0) {
                add(Calendar.DAY_OF_YEAR, -offsetDays)
            }
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun getEndOfDayMillis(offsetDays: Int = 0): Long {
        return Calendar.getInstance().apply {
            if (offsetDays > 0) {
                add(Calendar.DAY_OF_YEAR, -offsetDays)
            }
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    /**
     * Calculate true screen-on interactive time for today (from 00:00:00.000 to now).
     * Never exceeds elapsed wall-clock time since midnight.
     */
    fun getTodayScreenTime(context: Context): Long {
        val startOfDay = getStartOfDayMillis(0)
        val now = System.currentTimeMillis()
        return getScreenTimeInRange(context, startOfDay, now)
    }

    /**
     * Calculate screen-on time for [startMillis, endMillis], clamped to current wall-clock time.
     */
    fun getScreenTimeInRange(context: Context, startMillis: Long, endMillis: Long): Long {
        val safeEnd = minOf(endMillis, System.currentTimeMillis())
        if (safeEnd <= startMillis) return 0L
        return getFallbackForegroundScreenTime(context, startMillis, safeEnd)
    }

    /**
     * Fallback computing merged non-overlapping foreground duration across trackable,
     * non-ignored apps so split-screen or background packages never inflate total time.
     */
    private fun getFallbackForegroundScreenTime(
        context: Context,
        startMillis: Long,
        endMillis: Long,
    ): Long {
        return try {
            val helper = UsageStatsHelper(context)
            val excluded = UsageStatsHelper.getExcludedPackages(context)
            helper.getMergedForegroundDurationMs(startMillis, endMillis, excluded)
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * Returns real screen time statistics for the past 7 days (oldest first, today last).
     */
    fun getWeeklyScreenTime(context: Context): List<ScreenTimeDay> {
        val result = mutableListOf<ScreenTimeDay>()
        val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val now = System.currentTimeMillis()

        for (offset in 6 downTo 0) {
            val startOfDay = getStartOfDayMillis(offset)
            val endOfDay = if (offset == 0) now else getEndOfDayMillis(offset)
            val screenTimeMs = getScreenTimeInRange(context, startOfDay, endOfDay)
            val minutes = (screenTimeMs / 60_000L).toInt()
            val dayLabel = dayFormat.format(Date(startOfDay))
            result.add(ScreenTimeDay(dayOfWeek = dayLabel, minutes = minutes))
        }
        return result
    }
}
