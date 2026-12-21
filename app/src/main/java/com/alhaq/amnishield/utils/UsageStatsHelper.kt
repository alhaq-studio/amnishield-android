package com.alhaq.amnishield.utils

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Reconstructs foreground app sessions and aggregated durations from Android [UsageEvents].
 */
class UsageStatsHelper(context: Context) {

    private val statsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private val packageManager = context.packageManager

    fun getForegroundStatsByTimestamps(start: Long, end: Long): List<AllAppsUsageFragment.Stat> {
        val intervals = collectIntervals(start, end)
        return aggregateByPackage(intervals)
    }

    fun getForegroundStatsByRelativeDay(offset: Int): List<AllAppsUsageFragment.Stat> {
        val (dayStart, dayEnd) = dayBoundsMillis(LocalDate.now().minusDays(offset.toLong()))
        return getForegroundStatsByTimestamps(dayStart, dayEnd)
    }

    fun getForegroundStatsByDay(queryDate: LocalDate): List<AllAppsUsageFragment.Stat> {
        val (dayStart, dayEnd) = dayBoundsMillis(queryDate)
        return getForegroundStatsByTimestamps(dayStart, dayEnd)
    }

    fun getDefaultLauncherPackageName(context: Context): String? =
        AccessibilityUtils.getDefaultLauncherPackageName(context.packageManager ?: packageManager)

    private fun dayBoundsMillis(date: LocalDate): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val begin = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val finish = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return begin to finish
    }

    private fun collectIntervals(windowStart: Long, windowEnd: Long): List<ForegroundInterval> {
        val eventStream = statsManager.queryEvents(windowStart, windowEnd)
        val openActivities = mutableMapOf<ActivityKey, Long>()
        val intervals = mutableListOf<ForegroundInterval>()
        val cursor = UsageEvents.Event()

        while (eventStream.hasNextEvent()) {
            eventStream.getNextEvent(cursor)
            val cls = cursor.className ?: continue
            val pkg = cursor.packageName ?: continue
            val key = ActivityKey(pkg, cls)

            when (cursor.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED, EVENT_MOVE_TO_FOREGROUND -> {
                    openActivities[key] = cursor.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                EVENT_MOVE_TO_BACKGROUND -> {
                    handleActivityExit(
                        key = key,
                        eventTimeMs = cursor.timeStamp,
                        windowStart = windowStart,
                        windowEnd = windowEnd,
                        openActivities = openActivities,
                        sink = intervals,
                    )
                }
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    flushAllOpen(openActivities, cursor.timeStamp, windowStart, windowEnd, intervals)
                }
                UsageEvents.Event.DEVICE_STARTUP -> {
                    openActivities.clear()
                }
            }
        }

        val closeCap = minOf(System.currentTimeMillis(), windowEnd)
        flushAllOpen(openActivities, closeCap, windowStart, windowEnd, intervals)
        return intervals
    }

    private fun handleActivityExit(
        key: ActivityKey,
        eventTimeMs: Long,
        windowStart: Long,
        windowEnd: Long,
        openActivities: MutableMap<ActivityKey, Long>,
        sink: MutableList<ForegroundInterval>,
    ) {
        val startedAt = openActivities.remove(key)
        val hasSiblingOpen = openActivities.keys.any { it.pkg == key.pkg }
        val effectiveStart = when {
            startedAt != null -> startedAt
            !hasSiblingOpen -> windowStart
            else -> return
        }

        val earliestSibling = openActivities.entries
            .asSequence()
            .filter { it.key.pkg == key.pkg }
            .minOfOrNull { it.value }
        val effectiveEnd = earliestSibling ?: eventTimeMs

        appendClampedInterval(sink, key.pkg, effectiveStart, effectiveEnd, windowStart, windowEnd)
    }

    private fun flushAllOpen(
        openActivities: MutableMap<ActivityKey, Long>,
        endMs: Long,
        windowStart: Long,
        windowEnd: Long,
        sink: MutableList<ForegroundInterval>,
    ) {
        if (openActivities.isEmpty()) return
        val snapshot = openActivities.entries.toList()
        openActivities.clear()
        for ((activityKey, startMs) in snapshot) {
            appendClampedInterval(sink, activityKey.pkg, startMs, endMs, windowStart, windowEnd)
        }
    }

    private fun appendClampedInterval(
        sink: MutableList<ForegroundInterval>,
        pkg: String,
        rawStartMs: Long,
        rawEndMs: Long,
        windowStart: Long,
        windowEnd: Long,
    ) {
        val clampedStart = rawStartMs.coerceIn(windowStart, windowEnd)
        val clampedEnd = rawEndMs.coerceIn(windowStart, windowEnd)
        if (clampedEnd > clampedStart) {
            sink.add(ForegroundInterval(pkg, clampedStart, clampedEnd))
        }
    }

    private fun aggregateByPackage(intervals: List<ForegroundInterval>): List<AllAppsUsageFragment.Stat> {
        if (intervals.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        return intervals
            .groupBy { it.pkg }
            .map { (pkg, pkgIntervals) ->
                val sessions = pkgIntervals
                    .sortedBy { it.startMs }
                    .map { interval ->
                        AllAppsUsageFragment.UsageSession(
                            startTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(interval.startMs), zone),
                            durationMillis = interval.endMs - interval.startMs,
                        )
                    }
                AllAppsUsageFragment.Stat(
                    packageName = pkg,
                    totalTime = sessions.sumOf { it.durationMillis },
                    sessions = sessions,
                )
            }
            .sortedByDescending { it.totalTime }
    }

    private data class ActivityKey(val pkg: String, val cls: String)

    private data class ForegroundInterval(val pkg: String, val startMs: Long, val endMs: Long)

    private companion object {
        private const val EVENT_MOVE_TO_BACKGROUND = 3
        private const val EVENT_MOVE_TO_FOREGROUND = 4
    }
}
