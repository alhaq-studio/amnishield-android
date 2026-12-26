package com.alhaq.amnishield.utils

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Reconstructs accurate, non-overlapping foreground app sessions and durations
 * from Android [UsageEvents].
 *
 * Guarantees:
 * 1. Never fabricates usage from midnight when an exit event has no matching entry inside the window.
 * 2. Closes all open activities on SCREEN_NON_INTERACTIVE, KEYGUARD_SHOWN, and DEVICE_SHUTDOWN.
 * 3. Merges overlapping intervals per package so split-screen/sibling activities never double-count.
 * 4. Caps every query window at the current wall-clock time.
 */
class UsageStatsHelper(context: Context) {

    private val appContext = context.applicationContext
    private val statsManager = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private val packageManager = appContext.packageManager

    fun getForegroundStatsByTimestamps(start: Long, end: Long): List<AllAppsUsageFragment.Stat> {
        val safeEnd = minOf(end, System.currentTimeMillis())
        if (safeEnd <= start) return emptyList()
        val intervals = collectIntervals(start, safeEnd)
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

    /**
     * Computes merged non-overlapping total foreground duration across [includedPackages]
     * (or all non-excluded packages if [includedPackages] is null). Never exceeds [end] - [start].
     */
    fun getMergedForegroundDurationMs(
        start: Long,
        end: Long,
        excludedPackages: Set<String> = emptySet(),
    ): Long {
        val safeEnd = minOf(end, System.currentTimeMillis())
        if (safeEnd <= start) return 0L
        val intervals = collectIntervals(start, safeEnd)
            .filter { it.pkg !in excludedPackages }
        val merged = mergeIntervals(intervals.map { it.startMs to it.endMs })
        val maxWindow = (safeEnd - start).coerceAtLeast(0L)
        return merged.sumOf { (s, e) -> (e - s).coerceAtLeast(0L) }.coerceAtMost(maxWindow)
    }

    private fun dayBoundsMillis(date: LocalDate): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val begin = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val finish = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return begin to finish
    }

    private fun collectIntervals(windowStart: Long, windowEnd: Long): List<ForegroundInterval> {
        val eventStream = try {
            statsManager.queryEvents(windowStart, windowEnd)
        } catch (_: Exception) {
            return emptyList()
        } ?: return emptyList()

        val openActivities = mutableMapOf<ActivityKey, Long>()
        val intervals = mutableListOf<ForegroundInterval>()
        val cursor = UsageEvents.Event()

        while (eventStream.hasNextEvent()) {
            eventStream.getNextEvent(cursor)
            val ts = cursor.timeStamp
            if (ts < windowStart || ts > windowEnd) continue

            when (cursor.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED, EVENT_MOVE_TO_FOREGROUND -> {
                    val pkg = cursor.packageName ?: continue
                    val cls = cursor.className ?: ""
                    val key = ActivityKey(pkg, cls)
                    if (!openActivities.containsKey(key)) {
                        openActivities[key] = ts
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                EVENT_MOVE_TO_BACKGROUND -> {
                    val pkg = cursor.packageName ?: continue
                    val cls = cursor.className ?: ""
                    handleActivityExit(
                        key = ActivityKey(pkg, cls),
                        eventTimeMs = ts,
                        windowStart = windowStart,
                        windowEnd = windowEnd,
                        openActivities = openActivities,
                        sink = intervals,
                    )
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.KEYGUARD_SHOWN,
                UsageEvents.Event.DEVICE_SHUTDOWN -> {
                    flushAllOpen(openActivities, ts, windowStart, windowEnd, intervals)
                }
                UsageEvents.Event.DEVICE_STARTUP -> {
                    openActivities.clear()
                }
            }
        }

        // Only close genuinely recent unclosed activities (e.g., the currently open app);
        // cap each open session to avoid phantom multi-hour counts if an exit event was dropped.
        val now = minOf(System.currentTimeMillis(), windowEnd)
        flushAllOpen(openActivities, now, windowStart, windowEnd, intervals, maxSessionMs = MAX_UNCLOSED_SESSION_MS)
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
        val startedAt = openActivities.remove(key) ?: return
        appendClampedInterval(sink, key.pkg, startedAt, eventTimeMs, windowStart, windowEnd)
    }

    private fun flushAllOpen(
        openActivities: MutableMap<ActivityKey, Long>,
        endMs: Long,
        windowStart: Long,
        windowEnd: Long,
        sink: MutableList<ForegroundInterval>,
        maxSessionMs: Long = Long.MAX_VALUE,
    ) {
        if (openActivities.isEmpty()) return
        val snapshot = openActivities.entries.toList()
        openActivities.clear()
        for ((activityKey, startMs) in snapshot) {
            val cappedEnd = if (maxSessionMs == Long.MAX_VALUE) {
                endMs
            } else {
                minOf(endMs, startMs + maxSessionMs)
            }
            appendClampedInterval(sink, activityKey.pkg, startMs, cappedEnd, windowStart, windowEnd)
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
                val mergedRanges = mergeIntervals(pkgIntervals.map { it.startMs to it.endMs })
                val sessions = mergedRanges.map { (startMs, endMs) ->
                    AllAppsUsageFragment.UsageSession(
                        startTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(startMs), zone),
                        durationMillis = (endMs - startMs).coerceAtLeast(0L),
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

    companion object {
        private const val EVENT_MOVE_TO_BACKGROUND = 3
        private const val EVENT_MOVE_TO_FOREGROUND = 4
        private const val MAX_UNCLOSED_SESSION_MS = 2L * 60L * 60L * 1_000L // 2h cap for dropped exit events

        private val CORE_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.samsung.android.settings",
            "com.google.android.gms",
            "com.google.android.inputmethod.latin",
            "com.sec.android.inputmethod",
            "com.samsung.android.honeyboard",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
        )

        /**
         * Merges overlapping or contiguous [startMs, endMs] intervals so concurrent
         * activities or split-screen apps never double-count wall-clock duration.
         */
        fun mergeIntervals(raw: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
            if (raw.size <= 1) return raw.filter { it.second > it.first }
            val sorted = raw
                .filter { it.second > it.first }
                .sortedBy { it.first }
            if (sorted.isEmpty()) return emptyList()

            val result = mutableListOf<Pair<Long, Long>>()
            var currentStart = sorted[0].first
            var currentEnd = sorted[0].second
            for (i in 1 until sorted.size) {
                val (s, e) = sorted[i]
                if (s <= currentEnd) {
                    if (e > currentEnd) currentEnd = e
                } else {
                    result.add(currentStart to currentEnd)
                    currentStart = s
                    currentEnd = e
                }
            }
            result.add(currentStart to currentEnd)
            return result
        }

        /**
         * Single source of truth for packages excluded from usage tracking, insights,
         * weekly reports, notification snapshots, and smart suggestions.
         */
        fun getExcludedPackages(
            context: Context,
            loader: SavedPreferencesLoader = SavedPreferencesLoader(context.applicationContext),
        ): Set<String> {
            val appContext = context.applicationContext
            val pm = appContext.packageManager
            val excluded = mutableSetOf<String>()
            excluded.add(appContext.packageName)
            excluded.addAll(CORE_SYSTEM_PACKAGES)
            runCatching {
                AccessibilityUtils.getDefaultLauncherPackageName(pm)?.let(excluded::add)
            }
            runCatching {
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                pm.queryIntentActivities(launcherIntent, 0)
                    .mapNotNull { it.activityInfo?.packageName }
                    .forEach(excluded::add)
            }
            runCatching {
                excluded.addAll(loader.loadIgnoredAppUsageTracker())
            }
            return excluded
        }

        /**
         * Returns true when [packageName] represents a user-facing launchable app
         * that is not ignored or excluded from usage tracking.
         */
        fun isTrackableApp(
            context: Context,
            packageName: String,
            excludedPackages: Set<String>,
        ): Boolean {
            if (packageName.isBlank() || packageName in excludedPackages) return false
            return runCatching {
                context.packageManager.getLaunchIntentForPackage(packageName) != null
            }.getOrDefault(false)
        }
    }
}
