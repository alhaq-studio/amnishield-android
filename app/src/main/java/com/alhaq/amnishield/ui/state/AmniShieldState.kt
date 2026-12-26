package com.alhaq.amnishield.ui.state

import androidx.compose.ui.graphics.Color
import com.alhaq.amnishield.data.blockers.BaseRule
import com.alhaq.amnishield.security.AuthType

enum class AppTheme {
    SYSTEM_DEFAULT,
    SUNSET_GLOW,
    EMERALD_CALM,
    EMERALD_DARK,
    COSMIC_NIGHT,
    FOUNDER_OBSIDIAN
}

data class SchedulePeriod(
    val startTime: String, // "HH:MM" format
    val endTime: String,   // "HH:MM" format
    val days: List<String> // listOf("Mon", "Tue", etc.)
)

data class ScheduleRule(
    override val id: String = "",
    val name: String = "",
    val appOrCategory: String = "",
    val restrictionType: String = "Block Schedule", // "Block Schedule", "Launch Limit", "Cheat Window"
    val startTime: String = "00:00", // "HH:MM" format
    val endTime: String = "23:59", // "HH:MM" format
    val days: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), // listOf("Mon", "Tue", etc.)
    val limitValue: Int = 0, // e.g. limit opens or duration
    val isActive: Boolean = true,
    val periods: List<SchedulePeriod> = emptyList(),
    val targetBlockerType: String = "App Blocker", // "App Blocker", "Keyword Blocker", "Website Blocker", "Reels Blocker", "Notification Shielder"
    val selectedApps: List<String> = emptyList(),
    val selectedKeywords: List<String> = emptyList(),
    val selectedWebsites: List<String> = emptyList(),
    val selectedPlatforms: List<String> = emptyList(),
    val selectedBlockers: List<String> = emptyList(),
    
    // Side-by-side consolidated rule modes
    val isAlwaysBlockEnabled: Boolean = false,
    val isScheduleEnabled: Boolean = false,
    val isCheatEnabled: Boolean = false,
    val cheatStartTime: String = "12:00",
    val cheatEndTime: String = "13:00",
    val cheatDays: List<String> = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"),
    val isUsageLimitEnabled: Boolean = false,
    val usageLimitHours: Int = 0,
    val isLaunchLimitEnabled: Boolean = false,
    val launchLimitCount: Int = 0,
    
    // Focus Mode specific protection and trigger fields
    val focusProtectionMode: Int = 0, // Constants.FOCUS_MODE_BLOCK_SELECTED (0) or Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED (1)
    val isFocusLengthEnabled: Boolean = false,
    val focusLengthHours: Int = 1,

    // Rule-level granular authentication
    override val authType: AuthType = AuthType.NONE,
    override val rulePasswordHash: String? = null,
    override val rulePasswordSalt: String? = null
) : BaseRule {
    @Suppress("USELESS_ELVIS", "UNNECESSARY_NOT_NULL_ASSERTION")
    fun sanitize(): ScheduleRule {
        val safeId = if (id.isNullOrBlank()) java.util.UUID.randomUUID().toString() else id
        return ScheduleRule(
            id = safeId,
            name = name ?: "Blocker Rule",
            appOrCategory = appOrCategory ?: "Apps",
            restrictionType = restrictionType ?: "Block Schedule",
            startTime = startTime ?: "00:00",
            endTime = endTime ?: "23:59",
            days = days ?: listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
            limitValue = limitValue,
            isActive = isActive,
            periods = periods ?: emptyList(),
            targetBlockerType = targetBlockerType ?: "App Blocker",
            selectedApps = selectedApps ?: emptyList(),
            selectedKeywords = selectedKeywords ?: emptyList(),
            selectedWebsites = selectedWebsites ?: emptyList(),
            selectedPlatforms = selectedPlatforms ?: emptyList(),
            selectedBlockers = selectedBlockers ?: emptyList(),
            isAlwaysBlockEnabled = isAlwaysBlockEnabled,
            isScheduleEnabled = isScheduleEnabled,
            isCheatEnabled = isCheatEnabled,
            cheatStartTime = cheatStartTime ?: "12:00",
            cheatEndTime = cheatEndTime ?: "13:00",
            cheatDays = cheatDays ?: listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"),
            isUsageLimitEnabled = isUsageLimitEnabled,
            usageLimitHours = usageLimitHours,
            isLaunchLimitEnabled = isLaunchLimitEnabled,
            launchLimitCount = launchLimitCount,
            focusProtectionMode = focusProtectionMode,
            isFocusLengthEnabled = isFocusLengthEnabled,
            focusLengthHours = focusLengthHours,
            authType = authType ?: AuthType.NONE,
            rulePasswordHash = rulePasswordHash,
            rulePasswordSalt = rulePasswordSalt
        )
    }
}

data class BlockedApp(
    val packageName: String,
    val name: String,
    val iconUrl: String? = null,
    val usageMinutes: Int = 0,
    val maxLaunches: Int = 0,
    val currentLaunches: Int = 0,
    val isCategoryBlocked: Boolean = false
)

data class NotificationItem(
    val id: String,
    val title: String,
    val message: String,
    val timeAgo: String,
    val isToday: Boolean,
    val iconType: String // "error", "chart", "warning", "info"
)

data class ScreenTimeDay(
    val dayOfWeek: String, // "Mon", "Tue", etc.
    val minutes: Int
)

data class ReelsScrollHour(
    val hour: Int, // 6, 12, 18, 24
    val value: Int
)

data class AmniShieldState(
    // Onboarding
    val isSetupComplete: Boolean = false,
    val permissionAccessibilityDone: Boolean = false,
    val permissionBackgroundDone: Boolean = false,
    val permissionNotificationsDone: Boolean = false,

    // Active theme
    val currentTheme: AppTheme = AppTheme.SYSTEM_DEFAULT,

    // System Status
    val isMainServiceEnabled: Boolean = false,
    val isPremiumUser: Boolean = false,
    val isFounderPassActive: Boolean = false,
    val isFounderBadgeUnlocked: Boolean = false,
    val isFounderThemeUnlocked: Boolean = false,
    val founderSupporterName: String = "",
    val isUsageTrackerEnabled: Boolean = false,
    val isAntiUninstallEnabled: Boolean = false,

    // Core Protection Feature Switches
    val isAppBlockerEnabled: Boolean = true,
    val isReelsBlockerEnabled: Boolean = true,
    val isKeywordBlockerEnabled: Boolean = true,
    val isWebFilterEnabled: Boolean = true,
    val isScheduleEnabled: Boolean = false,
    val isUsageLimitEnabled: Boolean = true,
    val isAppUsageTrackingEnabled: Boolean = true,
    val isWebsiteUsageTrackingEnabled: Boolean = true,
    val isReelsTrackingEnabled: Boolean = true,
    val isFocusModeActive: Boolean = false,

    // Stats
    val distractionsBlocked: Int = 0,
    val focusTimeMinutes: Int = 0,
    val totalReelsWatched: Int = 0,
    val averageWatchSeconds: Int = 0,

    // App & Website Usage Log list
    val appsUsage: List<BlockedApp> = emptyList(),

    val customBlockedWebsites: List<String> = emptyList(),

    // Keywords Blocker
    val keywords: List<String> = emptyList(),

    // Screen Time history (Mon - Sun)
    val weeklyScreenTime: List<ScreenTimeDay> = emptyList(),

    // Reels daily scroll hour distribution
    val peakReelsScrollHours: List<ReelsScrollHour> = emptyList(),

    // Notifications list
    val notifications: List<NotificationItem> = emptyList(),

    // Modals
    val isShowingForgotPasswordModal: Boolean = false,
    val isShowingAddKeywordModal: Boolean = false,
    val isShowingAddAppModal: Boolean = false,

    // Profile settings
    val scheduleRules: List<ScheduleRule> = emptyList(),
    val userName: String = "",
    val userEmail: String = "",
    val userBio: String = "",
    val profileImageUri: String? = null,
    val profileAvatarId: String = "avatar_shield",
    val focusStreakDays: Int = 0,
    val focusShieldScore: Int = 0,
    val totalThreatsBlocked: Int = 0,
    val userGoalMinutes: Int = 120,
    val focusProfileType: String = "Deep Focus",
    val isPinProtectionEnabled: Boolean = false,
    val profilePin: String = "",
    val isAppLockEnabled: Boolean = false,
    val isBypassPinLockEnabled: Boolean = false,
    val pinResetCooldownMinutes: Int = 5,
    val emergencyAccessCooldownMinutes: Int = 5,
    val pinResetRequestedTimestamp: Long = 0L,
    val emergencyOverrideRequestedTimestamp: Long = 0L,
    val isEmergencyOverrideActive: Boolean = false,
    val isEmergencyWindowActive: Boolean = false,
    val isAdvancedMode: Boolean = true,

    // Sync & Data Privacy Settings
    val syncRulesEnabled: Boolean = true,
    val syncAppUsageEnabled: Boolean = true,
    val syncWebUsageEnabled: Boolean = true,
    val smartRecommendationsEnabled: Boolean = true
)
