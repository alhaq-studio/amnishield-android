package com.alhaq.amnishield.utils

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Thread-safe date and duration formatting helpers backed by java.time.
 */
object DisplayTimeFormatter {
    private val DAY_MONTH_YEAR_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd MMMM yyyy", Locale.getDefault())
    private val SHORT_DATE_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.getDefault())
    private val CLOCK_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault())

    fun minutesSinceMidnight(hour: Int, minute: Int): Int = (hour * 60) + minute

    fun toHourMinute(totalMinutes: Int): Pair<Int, Int> = (totalMinutes / 60) to (totalMinutes % 60)

    fun todayLabel(): String = LocalDate.now().format(DAY_MONTH_YEAR_FMT)

    fun previousDayLabel(daysAgo: Long = 1L): String =
        LocalDate.now().minusDays(daysAgo).format(DAY_MONTH_YEAR_FMT)

    fun currentClock(): String = LocalTime.now().format(CLOCK_FMT)

    fun formatTimestampDate(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(SHORT_DATE_FMT)

    fun formatHoursMinutes(millis: Long): String {
        val totalMinutes = (millis / 60_000L).coerceAtLeast(0L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
    }

    fun formatDurationWords(millis: Long, includeSeconds: Boolean = true): String {
        val safeMillis = millis.coerceAtLeast(0L)
        val hours = safeMillis / 3_600_000L
        val minutes = (safeMillis % 3_600_000L) / 60_000L
        val seconds = (safeMillis % 60_000L) / 1_000L

        val segments = ArrayList<String>(3)
        if (hours > 0L) segments.add("${hours} hr")
        if (minutes > 0L) segments.add("${minutes} mins")
        if (includeSeconds && seconds > 0L) segments.add("${seconds} secs")
        return segments.joinToString(" ")
    }

    fun formatCompactDuration(millis: Long): String {
        val safeMillis = millis.coerceAtLeast(0L)
        val hours = safeMillis / 3_600_000L
        val minutes = (safeMillis % 3_600_000L) / 60_000L
        return when {
            hours > 0L && minutes > 0L -> "${hours}h${minutes}m"
            hours > 0L -> "${hours}h"
            minutes > 0L -> "${minutes}m"
            else -> "<1m"
        }
    }

    fun formatTimerClock(millis: Long): String {
        val safeMillis = millis.coerceAtLeast(0L)
        val hours = safeMillis / 3_600_000L
        val minutes = (safeMillis % 3_600_000L) / 60_000L
        val seconds = (safeMillis % 60_000L) / 1_000L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
