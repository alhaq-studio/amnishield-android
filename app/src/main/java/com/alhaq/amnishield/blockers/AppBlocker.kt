package com.alhaq.amnishield.blockers

import android.content.Context
import android.os.SystemClock
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.security.SystemExclusionManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ScheduleUtils
import com.alhaq.amnishield.utils.TimeTools
import java.util.Calendar

class AppBlocker : BaseBlocker() {

    companion object {
        val ESSENTIAL_SYSTEM_APPS = setOf(
            "com.android.settings",
            "com.google.android.settings",
            "com.sec.android.app.launcher",
            "com.samsung.android.settings",
            "com.coloros.settings",
            "com.android.systemui",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher",
            "com.android.launcher3",
            "com.huawei.android.launcher",
            "com.miui.mihome2",
            "com.mi.android.globallauncher",
            "com.android.dialer",
            "com.android.phone",
            "com.android.contacts",
            "com.google.android.dialer",
            "com.google.android.contacts",
            "com.samsung.android.dialer",
            "com.samsung.android.contacts",
            "com.alhaq.amnishield",
            "com.alhaq.deenshield",
        )
    }

    private var scheduleRules: List<AppBlockScheduleRule> = emptyList()

    var blockedApps = hashSetOf<String>()

    /**
     * Check if app needs to be blocked
     *
     * @param packageName
     * @param savedPrefs Optional SavedPreferencesLoader for launch limit checking
     * @return
     */
    fun doesAppNeedToBeBlocked(
        packageName: String,
        savedPrefs: SavedPreferencesLoader? = null,
        context: Context? = null
    ): AppBlockerResult {

        // 1. Core exclusions (Emergency services, dialers, keyboards, launcher, system UI)
        if (context != null && SystemExclusionManager.isExempt(packageName, context, savedPreferencesLoader = savedPrefs)) {
            return AppBlockerResult(isBlocked = false)
        }

        if (ESSENTIAL_SYSTEM_APPS.contains(packageName) ||
            packageName.equals("com.alhaq.amnishield", ignoreCase = true) ||
            packageName.equals("com.alhaq.deenshield", ignoreCase = true) ||
            packageName.startsWith("com.alhaq.deenshield.", ignoreCase = true) ||
            packageName.equals("com.android.systemui", ignoreCase = true) ||
            packageName.equals("android", ignoreCase = true)
        ) {
            return AppBlockerResult(isBlocked = false)
        }

        // 2. User-configured Always-Whitelisted Emergency Apps
        if (savedPrefs != null && savedPrefs.getAlwaysWhitelistedApps().contains(packageName)) {
            return AppBlockerResult(isBlocked = false)
        }

        val activeRules = if (scheduleRules.isNotEmpty()) scheduleRules else (savedPrefs?.loadAppBlockerScheduleRules() ?: emptyList())
        val allPackageRules = activeRules.filter {
            it.blockerType == BlockerType.APP &&
            (it.packageName.equals("all", ignoreCase = true) ||
             it.targets.any { target -> target.equals("all", ignoreCase = true) } ||
             it.packageName.equals(packageName, ignoreCase = true) ||
             it.targets.any { target -> target.equals(packageName, ignoreCase = true) })
        }
        val packageRules = allPackageRules.filter { it.isRuleEnabled }

        // If custom rules exist for this package, but ALL of them are disabled by user, DO NOT BLOCK
        if (allPackageRules.isNotEmpty() && packageRules.isEmpty()) {
            return AppBlockerResult(isBlocked = false)
        }

        val hasLaunchLimit = savedPrefs?.getAppLaunchLimitRule(packageName)?.isEnabled == true
        val hasUsageLimit = packageRules.any { it.type == AppBlockScheduleRule.RuleType.BLOCK && it.durationHours > 0 }
        val isManuallyBlocked = blockedApps.contains(packageName) && packageRules.isNotEmpty()

        if (packageRules.isEmpty() && !hasLaunchLimit && !hasUsageLimit && !isManuallyBlocked) {
            return AppBlockerResult(isBlocked = false)
        }

        // 2. Check for active CHEAT rules (highest priority bypass)
        val activeCheatEnd = getActiveRuleEndTime(
            packageRules.filter { it.type == AppBlockScheduleRule.RuleType.CHEAT }
        )
        if (activeCheatEnd != null) {
            return AppBlockerResult(isBlocked = false, cheatHoursEndTime = activeCheatEnd)
        }

        // 3. Check for Cooldown/Bypass (grace period after warning screen "Proceed")
        if (isUnderCooldown(packageName)) {
            val bypassEnd = cooldownMap[packageName] ?: 0L
            return AppBlockerResult(isBlocked = false, cooldownEndTime = bypassEnd)
        }

        // 4. Check if the app should be blocked
        // A) Launch Limit check
        if (savedPrefs != null) {
            val launchLimitRule = savedPrefs.getAppLaunchLimitRule(packageName)
            if (launchLimitRule != null && launchLimitRule.isEnabled) {
                val currentCount = savedPrefs.getCurrentLaunchCount(packageName, launchLimitRule)
                if (currentCount >= launchLimitRule.maxLaunches) {
                    return AppBlockerResult(isBlocked = true)
                }
            }
        }

        // B) Usage Limit check
        val usageLimitRules = packageRules.filter { it.type == AppBlockScheduleRule.RuleType.BLOCK && it.durationHours > 0 }
        if (usageLimitRules.isNotEmpty() && savedPrefs != null) {
            val dailyUsageMs = getDailyAppUsageMillis(packageName, savedPrefs.context)
            val maxAllowedMs = usageLimitRules.maxOf { it.durationHours } * 60L * 60L * 1000L
            if (dailyUsageMs >= maxAllowedMs) {
                return AppBlockerResult(isBlocked = true)
            }
        }

        // C) Block Schedules check (Always Block 24/7 or Time Window schedules)
        val blockScheduleRules = packageRules.filter { it.type == AppBlockScheduleRule.RuleType.BLOCK && it.durationHours <= 0 }
        if (blockScheduleRules.isNotEmpty() || isManuallyBlocked) {
            val activeBlockEnd = getActiveRuleEndTime(blockScheduleRules)
            if (activeBlockEnd != null || isManuallyBlocked) {
                return AppBlockerResult(isBlocked = true)
            }
        }

        return AppBlockerResult(isBlocked = false)
    }

    private fun getDailyAppUsageMillis(packageName: String, context: android.content.Context): Long {
        val usageStatsManager = context.getSystemService(android.content.Context.USAGE_STATS_SERVICE) as? android.app.usage.UsageStatsManager
            ?: return 0L
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startTime = calendar.timeInMillis
        val endTime = System.currentTimeMillis()
        
        val stats = usageStatsManager.queryUsageStats(
            android.app.usage.UsageStatsManager.INTERVAL_DAILY,
            startTime,
            endTime
        )
        if (stats.isNullOrEmpty()) return 0L
        
        val packageStat = stats.firstOrNull { it.packageName == packageName }
        return packageStat?.totalTimeInForeground ?: 0L
    }

    fun putCooldownTo(packageName: String, endTime: Long) {
        applyCooldown(packageName, endTime)
    }

    fun removeCooldownFrom(packageName: String) {
        cooldownMap.remove(packageName)
    }



    fun refreshScheduleRules(rules: List<AppBlockScheduleRule>) {
        scheduleRules = rules
    }

    private fun getActiveRuleEndTime(rules: List<AppBlockScheduleRule>): Long? {
        if (rules.isEmpty()) return null

        val nowMillis = System.currentTimeMillis()
        var latestEnd: Long? = null

        rules.forEach { rule ->
            // Defensive Elvis guards kept because Gson reflection can leave non-null fields null on legacy JSON
            @Suppress("USELESS_ELVIS")
            val recurrence = rule.recurrence ?: AppBlockScheduleRule.Recurrence.DAILY
            val candidateEnd = when (recurrence) {
                AppBlockScheduleRule.Recurrence.ALWAYS -> nowMillis + (24L * 60L * 60L * 1000L)
                AppBlockScheduleRule.Recurrence.HOURLY -> {
                    if (rule.activeUntilMillis > nowMillis) rule.activeUntilMillis else null
                }
                AppBlockScheduleRule.Recurrence.DAILY -> {
                    ScheduleUtils.getDailyWindowEndTime(rule.startMinute, rule.endMinute, nowMillis)
                }
                AppBlockScheduleRule.Recurrence.WEEKLY -> {
                    @Suppress("USELESS_ELVIS")
                    val selectedDays = rule.selectedDays ?: emptySet()
                    ScheduleUtils.getWeeklyWindowEndTime(rule.startMinute, rule.endMinute, selectedDays, nowMillis)
                }
            }

            if (candidateEnd != null) {
                latestEnd = if (latestEnd == null) candidateEnd else maxOf(latestEnd, candidateEnd)
            }
        }

        return latestEnd
    }

    data class AppBlockerResult(
        val isBlocked: Boolean,
        val cheatHoursEndTime: Long = -1L,
        val cooldownEndTime: Long = -1L
    )
}
