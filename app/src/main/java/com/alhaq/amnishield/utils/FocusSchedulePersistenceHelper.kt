package com.alhaq.amnishield.utils

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.screens.FocusAppItem
import com.alhaq.amnishield.ui.state.ScheduleRule
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/**
 * Single shared persistence and app-discovery helper for Focus Mode schedules used by
 * [com.alhaq.amnishield.ui.AmniShieldAdaptiveApp].
 */
object FocusSchedulePersistenceHelper {
    private const val TAG = "FocusScheduleHelper"

    fun loadInstalledFocusApps(context: Context): List<FocusAppItem> {
        val appContext = context.applicationContext
        return try {
            val pm = appContext.packageManager
            val launcherApps = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                ?: return emptyList()
            val profiles = launcherApps.profiles
            val appList = mutableListOf<FocusAppItem>()
            val installedPackages = mutableSetOf<String>()

            for (profile in profiles) {
                val apps = launcherApps.getActivityList(null, profile)
                    .map { it.applicationInfo }
                    .filter { it.packageName != appContext.packageName }

                apps.forEach { appInfo ->
                    if (installedPackages.add(appInfo.packageName)) {
                        val appLabel = appInfo.loadLabel(pm).toString()
                        val bitmap = getAppIconBitmap(appContext, appInfo.packageName)
                        appList.add(FocusAppItem(appInfo.packageName, appLabel, bitmap))
                    }
                }
            }
            appList.sortBy { it.label.lowercase(Locale.ROOT) }
            appList
        } catch (e: Exception) {
            Log.e(TAG, "Error loading installed apps for Focus Mode", e)
            emptyList()
        }
    }

    fun getAppIconBitmap(context: Context, packageName: String): Bitmap? {
        return try {
            val iconDrawable = context.packageManager.getApplicationIcon(packageName)
            val size = 96
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            iconDrawable.setBounds(0, 0, size, size)
            iconDrawable.draw(canvas)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun loadFocusSchedules(loader: SavedPreferencesLoader): List<ScheduleRule> {
        val rawRules = loader.loadAppBlockerScheduleRules().filter {
            it.blockerType == BlockerType.FOCUS_MODE || it.packageName.equals("FOCUS_MODE", ignoreCase = true)
        }
        val grouped = rawRules.groupBy { it.groupId ?: it.id }
        return grouped.map { (groupId, entries) ->
            val blockEntry = entries.firstOrNull { it.type == AppBlockScheduleRule.RuleType.BLOCK } ?: entries.first()
            val cheatEntry = entries.firstOrNull { it.type == AppBlockScheduleRule.RuleType.CHEAT }
            val isAlways = blockEntry.recurrence == AppBlockScheduleRule.Recurrence.ALWAYS
            val mappedDays = if (blockEntry.selectedDays.isEmpty()) {
                listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            } else {
                blockEntry.selectedDays.map { calendarIntToDay(it) }.distinct()
            }
            val mappedCheatDays = if (cheatEntry == null || cheatEntry.selectedDays.isEmpty()) {
                listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
            } else {
                cheatEntry.selectedDays.map { calendarIntToDay(it) }.distinct()
            }
            ScheduleRule(
                id = groupId,
                name = (blockEntry.groupTitle ?: blockEntry.title)
                    .removePrefix("Block Always • ")
                    .removePrefix("Block • ")
                    .ifBlank { "Auto Focus Schedule" },
                targetBlockerType = "Focus Mode",
                startTime = minutesToTime(blockEntry.startMinute),
                endTime = minutesToTime(blockEntry.endMinute),
                days = mappedDays,
                isActive = blockEntry.isRuleEnabled,
                isAlwaysBlockEnabled = isAlways,
                isScheduleEnabled = !isAlways && blockEntry.type == AppBlockScheduleRule.RuleType.BLOCK,
                isCheatEnabled = cheatEntry != null,
                cheatStartTime = cheatEntry?.let { minutesToTime(it.startMinute) } ?: "12:00",
                cheatEndTime = cheatEntry?.let { minutesToTime(it.endMinute) } ?: "13:00",
                cheatDays = mappedCheatDays,
                selectedApps = blockEntry.targets.filter {
                    !it.equals("FOCUS_MODE", ignoreCase = true)
                },
                selectedWebsites = blockEntry.targetWebsites,
                focusProtectionMode = blockEntry.focusProtectionMode,
                authType = blockEntry.authType,
                rulePasswordHash = blockEntry.rulePasswordHash,
                rulePasswordSalt = blockEntry.rulePasswordSalt
            )
        }
    }

    fun saveFocusScheduleRule(
        context: Context,
        loader: SavedPreferencesLoader,
        rule: ScheduleRule
    ): List<ScheduleRule> {
        val groupId = rule.id.ifBlank { UUID.randomUUID().toString() }
        loader.removeAppBlockerScheduleGroup(groupId)
        loader.removeAppBlockerScheduleRule(groupId)

        val groupTitle = rule.name.ifBlank { "Auto Focus Schedule" }
        val targets = rule.selectedApps.ifEmpty { loader.getFocusModeSelectedApps() }
        val targetWebsites = rule.selectedWebsites.ifEmpty { loader.getFocusModeSelectedWebsites() }

        if (rule.isAlwaysBlockEnabled || rule.isScheduleEnabled) {
            val startMin = if (rule.isAlwaysBlockEnabled) 0 else timeToMinutes(rule.startTime)
            val endMin = if (rule.isAlwaysBlockEnabled) 0 else timeToMinutes(rule.endTime)
            val calendarDays = if (rule.isAlwaysBlockEnabled) {
                emptySet()
            } else {
                rule.days.map { dayToCalendarInt(it) }.toSet()
            }
            val recurrence = when {
                rule.isAlwaysBlockEnabled -> AppBlockScheduleRule.Recurrence.ALWAYS
                rule.days.size == 7 -> AppBlockScheduleRule.Recurrence.DAILY
                else -> AppBlockScheduleRule.Recurrence.WEEKLY
            }
            loader.upsertAppBlockerScheduleRule(
                AppBlockScheduleRule(
                    id = UUID.randomUUID().toString(),
                    title = if (rule.isAlwaysBlockEnabled) "Block Always • $groupTitle" else "Block • $groupTitle",
                    packageName = "FOCUS_MODE",
                    type = AppBlockScheduleRule.RuleType.BLOCK,
                    recurrence = recurrence,
                    startMinute = startMin,
                    endMinute = endMin,
                    selectedDays = calendarDays,
                    createdAt = System.currentTimeMillis(),
                    groupId = groupId,
                    groupTitle = groupTitle,
                    isEnabled = rule.isActive,
                    blockerType = BlockerType.FOCUS_MODE,
                    targets = targets,
                    targetWebsites = targetWebsites,
                    focusProtectionMode = rule.focusProtectionMode,
                    authType = rule.authType,
                    rulePasswordHash = rule.rulePasswordHash,
                    rulePasswordSalt = rule.rulePasswordSalt
                )
            )
        }

        if (rule.isCheatEnabled) {
            val calendarDays = rule.cheatDays.map { dayToCalendarInt(it) }.toSet()
            val recurrence = if (rule.cheatDays.size == 7) {
                AppBlockScheduleRule.Recurrence.DAILY
            } else {
                AppBlockScheduleRule.Recurrence.WEEKLY
            }
            loader.upsertAppBlockerScheduleRule(
                AppBlockScheduleRule(
                    id = UUID.randomUUID().toString(),
                    title = "Cheat • $groupTitle",
                    packageName = "FOCUS_MODE",
                    type = AppBlockScheduleRule.RuleType.CHEAT,
                    recurrence = recurrence,
                    startMinute = timeToMinutes(rule.cheatStartTime),
                    endMinute = timeToMinutes(rule.cheatEndTime),
                    selectedDays = calendarDays,
                    createdAt = System.currentTimeMillis(),
                    groupId = groupId,
                    groupTitle = groupTitle,
                    isEnabled = rule.isActive,
                    blockerType = BlockerType.FOCUS_MODE,
                    targets = targets,
                    targetWebsites = targetWebsites,
                    focusProtectionMode = rule.focusProtectionMode,
                    authType = rule.authType,
                    rulePasswordHash = rule.rulePasswordHash,
                    rulePasswordSalt = rule.rulePasswordSalt
                )
            )
        }

        broadcastFocusScheduleRefresh(context)
        return loadFocusSchedules(loader)
    }

    fun toggleFocusScheduleRule(
        context: Context,
        loader: SavedPreferencesLoader,
        id: String,
        enabled: Boolean
    ): List<ScheduleRule> {
        val current = loader.loadAppBlockerScheduleRules()
        val updated = current.map { entry ->
            if ((entry.groupId ?: entry.id) == id) entry.copy(isEnabled = enabled) else entry
        }.toMutableList()
        loader.saveAppBlockerScheduleRules(updated)
        broadcastFocusScheduleRefresh(context)
        return loadFocusSchedules(loader)
    }

    fun deleteFocusScheduleRule(
        context: Context,
        loader: SavedPreferencesLoader,
        id: String
    ): List<ScheduleRule> {
        loader.removeAppBlockerScheduleGroup(id)
        loader.removeAppBlockerScheduleRule(id)
        broadcastFocusScheduleRefresh(context)
        return loadFocusSchedules(loader)
    }

    fun broadcastFocusScheduleRefresh(context: Context) {
        val appContext = context.applicationContext
        appContext.sendBroadcast(
            Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE).apply {
                setPackage(appContext.packageName)
            }
        )
        appContext.sendBroadcast(
            Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER).apply {
                setPackage(appContext.packageName)
            }
        )
    }

    fun timeToMinutes(timeStr: String): Int {
        val parts = timeStr.split(":")
        if (parts.size != 2) return 0
        val hours = parts[0].toIntOrNull() ?: 0
        val minutes = parts[1].toIntOrNull() ?: 0
        return (hours * 60 + minutes).coerceIn(0, 1439)
    }

    fun minutesToTime(totalMinutes: Int): String {
        val clamped = totalMinutes.coerceIn(0, 1439)
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
    }

    fun dayToCalendarInt(day: String): Int {
        return when (day.lowercase(Locale.ROOT)) {
            "sun" -> Calendar.SUNDAY
            "mon" -> Calendar.MONDAY
            "tue" -> Calendar.TUESDAY
            "wed" -> Calendar.WEDNESDAY
            "thu" -> Calendar.THURSDAY
            "fri" -> Calendar.FRIDAY
            "sat" -> Calendar.SATURDAY
            else -> Calendar.MONDAY
        }
    }

    fun calendarIntToDay(dayInt: Int): String {
        return when (dayInt) {
            Calendar.SUNDAY -> "Sun"
            Calendar.MONDAY -> "Mon"
            Calendar.TUESDAY -> "Tue"
            Calendar.WEDNESDAY -> "Wed"
            Calendar.THURSDAY -> "Thu"
            Calendar.FRIDAY -> "Fri"
            Calendar.SATURDAY -> "Sat"
            else -> "Mon"
        }
    }
}
