package com.alhaq.amnishield.utils

import android.content.Context
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import com.alhaq.amnishield.ui.screens.ComputedWeeklyReport
import com.alhaq.amnishield.ui.screens.WeeklyAppReportEntry
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Computes real 7-day usage, week-over-week deltas, session open counts, 24-hour distribution,
 * and per-app interception counts without synthetic weights or hardcoded fallback data.
 */
object WeeklyUsageReportCalculator {

    private val systemPackages = setOf(
        "com.android.systemui",
        "android"
    )

    fun computeHourlyAverageMinutes(
        sessions: List<AllAppsUsageFragment.UsageSession>,
        daysCount: Int = 7
    ): List<Int> {
        val safeDays = daysCount.coerceAtLeast(1)
        val hourlyMs = LongArray(24)
        for (session in sessions) {
            if (session.durationMillis <= 0L) continue
            var cursor: ZonedDateTime = session.startTime
            var remainingMs = session.durationMillis
            while (remainingMs > 0L) {
                val hour = cursor.hour.coerceIn(0, 23)
                val nextHour = cursor.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                val msToNextHour = Duration.between(cursor, nextHour).toMillis().coerceAtLeast(1L)
                val slice = minOf(remainingMs, msToNextHour)
                hourlyMs[hour] += slice
                remainingMs -= slice
                cursor = nextHour
            }
        }
        return hourlyMs.map { totalMs ->
            (totalMs / 60_000.0 / safeDays).roundToInt().coerceAtLeast(0)
        }
    }

    fun aggregateInterceptionsByPackage(
        events: List<BlockingStatsManager.BlockEvent>
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        for (event in events) {
            val pkg = event.packageName?.takeIf { it.isNotBlank() } ?: continue
            counts[pkg] = (counts[pkg] ?: 0) + 1
        }
        return counts
    }

    fun computeWeeklyReport(
        context: Context,
        savedPreferencesLoader: SavedPreferencesLoader
    ): ComputedWeeklyReport {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val excludedPackages = UsageStatsHelper.getExcludedPackages(appContext, savedPreferencesLoader)
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val weekKey = "${cal.get(Calendar.YEAR)}-W${cal.get(Calendar.WEEK_OF_YEAR)}"

        val startCal = Calendar.getInstance().apply {
            timeInMillis = now - 6L * 24L * 60L * 60L * 1000L
        }
        val fmt = SimpleDateFormat("d MMM", Locale.getDefault())
        val dateRangeLabel = "${fmt.format(startCal.time)} - ${fmt.format(cal.time)}"

        val weekStart = ScreenTimeCalculator.getStartOfDayMillis(6)
        val prevWeekStart = ScreenTimeCalculator.getStartOfDayMillis(13)

        val helper = UsageStatsHelper(appContext)
        val currentStats = runCatching {
            helper.getForegroundStatsByTimestamps(weekStart, now)
        }.getOrDefault(emptyList())
        val prevStatsByPkg = runCatching {
            helper.getForegroundStatsByTimestamps(prevWeekStart, weekStart)
                .associateBy { it.packageName }
        }.getOrDefault(emptyMap())

        val blockingStats = BlockingStatsManager.getInstance(appContext)
        val today = LocalDate.now()
        val weeklyBlockEvents = (0L..6L).flatMap { offset ->
            runCatching {
                blockingStats.getBlockEventsForDate(today.minusDays(offset))
            }.getOrDefault(emptyList())
        }
        val interceptionsByPkg = aggregateInterceptionsByPackage(weeklyBlockEvents)

        val entries = mutableListOf<WeeklyAppReportEntry>()
        val allSessions = mutableListOf<AllAppsUsageFragment.UsageSession>()

        for (stat in currentStats) {
            val pkg = stat.packageName
            if (!UsageStatsHelper.isTrackableApp(appContext, pkg, excludedPackages)) continue
            allSessions.addAll(stat.sessions)

            val mins = (stat.totalTime / 60_000L).toInt()
            if (mins <= 0 && stat.sessions.isEmpty()) continue

            val prevMins = ((prevStatsByPkg[pkg]?.totalTime ?: 0L) / 60_000L).toInt()
            val label = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(
                pkg.substringAfterLast('.').replaceFirstChar { it.uppercase(Locale.getDefault()) }
            )
            val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()

            entries.add(
                WeeklyAppReportEntry(
                    packageName = pkg,
                    appName = label,
                    iconDrawable = icon,
                    currentWeekMinutes = mins,
                    previousWeekMinutes = prevMins,
                    currentWeekOpens = stat.sessions.size,
                    currentWeekInterceptions = interceptionsByPkg[pkg] ?: 0
                )
            )
        }

        val sortedEntries = entries.sortedByDescending { it.currentWeekMinutes }
        val dailyMinutes = runCatching {
            ScreenTimeCalculator.getWeeklyScreenTime(appContext).map { it.dayOfWeek to it.minutes }
        }.getOrDefault(emptyList())

        val totalMinsFromDaily = dailyMinutes.sumOf { it.second }
        val totalMins = if (totalMinsFromDaily > 0) totalMinsFromDaily else sortedEntries.sumOf { it.currentWeekMinutes }
        val prevDailyMinutes = runCatching {
            val result = mutableListOf<Int>()
            for (offset in 13 downTo 7) {
                val startOfDay = ScreenTimeCalculator.getStartOfDayMillis(offset)
                val endOfDay = ScreenTimeCalculator.getEndOfDayMillis(offset)
                val ms = ScreenTimeCalculator.getScreenTimeInRange(appContext, startOfDay, endOfDay)
                result.add((ms / 60_000L).toInt())
            }
            result.sum()
        }.getOrDefault(0)
        val prevTotalMins = if (prevDailyMinutes > 0) {
            prevDailyMinutes
        } else {
            prevStatsByPkg.entries
                .filter { UsageStatsHelper.isTrackableApp(appContext, it.key, excludedPackages) }
                .sumOf { (it.value.totalTime / 60_000L).toInt() }
        }

        val topIncrease = sortedEntries
            .filter { it.previousWeekMinutes > 0 && it.deltaMinutes > 0 }
            .maxByOrNull { it.deltaMinutes }
        val topDecrease = sortedEntries
            .filter { it.previousWeekMinutes > 0 && it.deltaMinutes < 0 }
            .minByOrNull { it.deltaMinutes }

        return ComputedWeeklyReport(
            weekKey = weekKey,
            dateRangeLabel = dateRangeLabel,
            totalMinutes = totalMins,
            prevWeekTotalMinutes = prevTotalMins,
            dailyMinutes = dailyMinutes,
            hourlyAverageMinutes = computeHourlyAverageMinutes(allSessions, daysCount = 7),
            topApps = sortedEntries.take(5),
            topIncrease = topIncrease,
            topDecrease = topDecrease
        )
    }
}
