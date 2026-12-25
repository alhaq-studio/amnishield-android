package com.alhaq.amnishield.utils

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.provider.Telephony
import android.telecom.TelecomManager
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.OpenLimitTrigger
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShortformInterceptionStyle
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WeeklyScheduleTrigger

enum class AppDistractionCategory {
    SOCIAL,
    VIDEO,
    GAME,
    NEWS,
    OTHER,
    EXEMPT
}

enum class RecommendationScope {
    BLOCKING,
    FOCUS
}

data class FocusRecommendation(
    val id: String,
    val title: String,
    val reason: String,
    val actionLabel: String,
    val suggestedRule: UnifiedBlockRule,
    val scope: RecommendationScope = RecommendationScope.BLOCKING
)

data class AppHabitSignal(
    val packageName: String,
    val appName: String,
    val todayMinutes: Int,
    val launchesToday: Int,
    val category: AppDistractionCategory = AppDistractionCategory.OTHER
)

data class HabitSnapshot(
    val apps: List<AppHabitSignal>,
    val reelsWatchedToday: Int,
    val reelsWatchMinutesToday: Int,
    val topWebDomain: String?,
    val topWebDomainMinutes: Int,
    val existingRules: List<UnifiedBlockRule>,
    val dismissedIds: Set<String> = emptySet(),
    val ignoredPackages: Set<String> = emptySet()
)

/**
 * Pure on-device smart suggestion engine.
 *
 * Design principles:
 * - Never recommends blocking productivity, navigation, audio, accessibility,
 *   essential communication (dialer/SMS/email/work chat), system, or user-ignored apps.
 * - Prioritizes genuine high-distraction categories (Social, Video, Games, News)
 *   before falling back to unclassified apps at higher usage thresholds.
 * - Emits 1-tap [UnifiedBlockRule] suggestions adapted directly to AmniShield's engine.
 */
object FocusHabitAdvisor {

    private const val DISTRACTION_DAILY_MINUTES_THRESHOLD = 35
    private const val OTHER_DAILY_MINUTES_THRESHOLD = 75
    private const val DISTRACTION_DAILY_LAUNCHES_THRESHOLD = 12
    private const val OTHER_DAILY_LAUNCHES_THRESHOLD = 25
    private const val REELS_COUNT_THRESHOLD = 20
    private const val REELS_MINUTES_THRESHOLD = 15
    private const val WEB_DOMAIN_MINUTES_THRESHOLD = 20

    private val KNOWN_DISTRACTION_CATEGORIES: Map<String, AppDistractionCategory> = mapOf(
        "com.instagram.android" to AppDistractionCategory.SOCIAL,
        "com.instagram.barcelona" to AppDistractionCategory.SOCIAL,
        "com.facebook.katana" to AppDistractionCategory.SOCIAL,
        "com.facebook.lite" to AppDistractionCategory.SOCIAL,
        "com.twitter.android" to AppDistractionCategory.SOCIAL,
        "com.snapchat.android" to AppDistractionCategory.SOCIAL,
        "com.reddit.frontpage" to AppDistractionCategory.SOCIAL,
        "com.zhiliaoapp.musically" to AppDistractionCategory.SOCIAL,
        "com.ss.android.ugc.trill" to AppDistractionCategory.SOCIAL,
        "com.pinterest" to AppDistractionCategory.SOCIAL,
        "com.tumblr" to AppDistractionCategory.SOCIAL,
        "xyz.blueskyweb.app" to AppDistractionCategory.SOCIAL,
        "com.google.android.youtube" to AppDistractionCategory.VIDEO,
        "app.revanced.android.youtube" to AppDistractionCategory.VIDEO,
        "org.schabi.newpipe" to AppDistractionCategory.VIDEO,
        "com.netflix.mediaclient" to AppDistractionCategory.VIDEO,
        "tv.twitch.android.app" to AppDistractionCategory.VIDEO,
        "com.amazon.avod.thirdpartyclient" to AppDistractionCategory.VIDEO,
        "com.disney.disneyplus" to AppDistractionCategory.VIDEO,
        "in.startv.hotstar" to AppDistractionCategory.VIDEO,
    )

    private val NEVER_SUGGEST_PACKAGES: Set<String> = setOf(
        // Messaging, phone, and email essentials
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.facebook.orca",
        "com.discord",
        "com.viber.voip",
        "jp.naver.line.android",
        "com.kakao.talk",
        "com.tencent.mm",
        "com.zing.zalo",
        "com.imo.android.imoim",
        "im.vector.app",
        "ch.threema.app",
        "com.Slack",
        "com.microsoft.teams",
        "us.zoom.videomeetings",
        "com.google.android.apps.dynamite",
        "com.google.android.apps.tachyon",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.dialer",
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.samsung.android.email.provider",
        "ch.protonmail.android",
        "com.fsck.k9",
        "eu.faircode.email",
        // Productivity, cloud storage, work & essential utilities
        "com.google.android.apps.docs",
        "com.google.android.apps.docs.editors.docs",
        "com.google.android.apps.docs.editors.sheets",
        "com.google.android.apps.docs.editors.slides",
        "com.google.android.calendar",
        "com.samsung.android.calendar",
        "com.google.android.keep",
        "com.samsung.android.app.notes",
        "com.google.android.apps.maps",
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.google.android.calculator",
        "com.sec.android.app.popupcalculator",
        "com.google.android.apps.nbu.files",
        "com.sec.android.app.myfiles",
        "com.google.android.googlequicksearchbox",
        "com.github.android",
        "com.microsoft.office.word",
        "com.microsoft.office.excel",
        "com.microsoft.office.powerpoint",
        "com.microsoft.office.onenote",
        "com.microsoft.skydrive",
        "com.dropbox.android",
        "notion.id",
        "md.obsidian",
    )

    fun resolveNeverSuggestPackages(context: Context): Set<String> {
        val result = mutableSetOf<String>()
        result.add(context.applicationContext.packageName)
        result.addAll(NEVER_SUGGEST_PACKAGES)
        runCatching {
            val telecom = context.getSystemService(TelecomManager::class.java)
            telecom?.defaultDialerPackage?.let(result::add)
        }
        runCatching {
            Telephony.Sms.getDefaultSmsPackage(context)?.let(result::add)
        }
        return result
    }

    fun classifyApp(
        context: Context,
        packageName: String,
        excludedPackages: Set<String> = emptySet(),
    ): AppDistractionCategory {
        if (packageName.isBlank() ||
            packageName in excludedPackages ||
            packageName in NEVER_SUGGEST_PACKAGES ||
            packageName == context.applicationContext.packageName
        ) {
            return AppDistractionCategory.EXEMPT
        }
        runCatching {
            val telecom = context.getSystemService(TelecomManager::class.java)
            if (telecom?.defaultDialerPackage == packageName) return AppDistractionCategory.EXEMPT
        }
        runCatching {
            if (Telephony.Sms.getDefaultSmsPackage(context) == packageName) return AppDistractionCategory.EXEMPT
        }

        KNOWN_DISTRACTION_CATEGORIES[packageName]?.let { return it }

        val pm = context.packageManager
        if (runCatching { pm.getLaunchIntentForPackage(packageName) }.getOrNull() == null) {
            return AppDistractionCategory.EXEMPT
        }
        val appInfo = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
            ?: return AppDistractionCategory.EXEMPT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return when (appInfo.category) {
                ApplicationInfo.CATEGORY_SOCIAL -> AppDistractionCategory.SOCIAL
                ApplicationInfo.CATEGORY_VIDEO -> AppDistractionCategory.VIDEO
                ApplicationInfo.CATEGORY_GAME -> AppDistractionCategory.GAME
                ApplicationInfo.CATEGORY_NEWS -> AppDistractionCategory.NEWS
                ApplicationInfo.CATEGORY_PRODUCTIVITY,
                ApplicationInfo.CATEGORY_MAPS,
                ApplicationInfo.CATEGORY_AUDIO,
                ApplicationInfo.CATEGORY_ACCESSIBILITY -> AppDistractionCategory.EXEMPT
                else -> AppDistractionCategory.OTHER
            }
        }
        return AppDistractionCategory.OTHER
    }

    /**
     * Generates Focus Mode and Auto Focus Schedule suggestions intended exclusively
     * for the Focus screen (kept separate from Insights blocking suggestions).
     */
    fun suggestFocusSuggestions(
        hasActiveFocusSession: Boolean,
        focusScheduleCount: Int,
        dismissedIds: Set<String> = emptySet(),
    ): List<FocusRecommendation> {
        val suggestions = mutableListOf<FocusRecommendation>()
        if (focusScheduleCount == 0 && "focus_schedule_daily" !in dismissedIds) {
            suggestions += FocusRecommendation(
                id = "focus_schedule_daily",
                title = "Create a daily focus schedule",
                reason = "Automate recurring distraction-free blocks during work or study hours.",
                actionLabel = "Create Schedule",
                suggestedRule = UnifiedBlockRule(name = "Daily Focus Schedule"),
                scope = RecommendationScope.FOCUS
            )
        }
        if (!hasActiveFocusSession && "focus_session_quick" !in dismissedIds) {
            suggestions += FocusRecommendation(
                id = "focus_session_quick",
                title = "Start a 30m Quick Focus session",
                reason = "Block selected distractions right now and protect your deep work.",
                actionLabel = "Start Focus",
                suggestedRule = UnifiedBlockRule(name = "Quick Focus Session"),
                scope = RecommendationScope.FOCUS
            )
        }
        return suggestions
    }

    fun analyze(
        snapshot: HabitSnapshot,
        maxRecommendations: Int = 3
    ): List<FocusRecommendation> {
        if (maxRecommendations <= 0) return emptyList()

        val activeRules = snapshot.existingRules.filter { it.status == BlockRuleStatus.ACTIVE }
        val activelyBlockedApps = activeRules.flatMap { it.appTargets.keys }.toSet()
        val activelyBlockedDomains = activeRules
            .flatMap { it.blockedDomains }
            .map { it.trim().lowercase() }
            .toSet()
        val hasActiveShortformRule = activeRules.any { rule ->
            rule.includeInBrowserShortform ||
                rule.appTargets.values.any { it == AppInterceptionLevel.BLOCK_SHORTFORM_ONLY }
        }

        val recommendations = mutableListOf<FocusRecommendation>()
        val suggestedPackages = mutableSetOf<String>()

        val eligibleApps = snapshot.apps.filter { app ->
            app.packageName.isNotBlank() &&
                app.packageName !in activelyBlockedApps &&
                app.packageName !in snapshot.ignoredPackages &&
                app.packageName !in NEVER_SUGGEST_PACKAGES &&
                app.category != AppDistractionCategory.EXEMPT
        }

        // Prioritize known distraction categories first, then OTHER only at higher thresholds
        val prioritizedApps = eligibleApps.sortedWith(
            compareBy<AppHabitSignal> { if (it.category == AppDistractionCategory.OTHER) 1 else 0 }
                .thenByDescending { it.todayMinutes }
        )

        // Heuristic 1: High daily screen-time app
        // - Known distraction categories (Social/Video/Game/News) -> daily time limit
        // - General apps (OTHER) -> daily schedule window (avoids harsh daily lockouts)
        prioritizedApps.forEach { app ->
            val isGeneralApp = app.category == AppDistractionCategory.OTHER
            val minThreshold = if (isGeneralApp) {
                OTHER_DAILY_MINUTES_THRESHOLD
            } else {
                DISTRACTION_DAILY_MINUTES_THRESHOLD
            }
            if (app.todayMinutes < minThreshold) return@forEach

            val recId = if (isGeneralApp) "app_schedule_${app.packageName}" else "app_limit_${app.packageName}"
            if (recId !in snapshot.dismissedIds && app.packageName !in suggestedPackages) {
                val displayName = app.appName.ifBlank { app.packageName }
                if (isGeneralApp) {
                    recommendations += FocusRecommendation(
                        id = recId,
                        title = "Schedule $displayName (22:00 - 06:30)",
                        reason = "You spent ${app.todayMinutes}m in $displayName today. A daily schedule is gentler than a hard cap for general apps.",
                        actionLabel = "Apply Schedule",
                        suggestedRule = UnifiedBlockRule(
                            name = "$displayName Daily Schedule",
                            appTargets = mapOf(app.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                            weeklySchedules = listOf(
                                WeeklyScheduleTrigger(
                                    startTimeMinutes = 22 * 60,
                                    endTimeMinutes = 6 * 60 + 30
                                )
                            )
                        )
                    )
                } else {
                    val targetMinutes = (app.todayMinutes * 0.75).toInt().coerceIn(20, 90)
                    recommendations += FocusRecommendation(
                        id = recId,
                        title = "Cap $displayName at ${targetMinutes}m/day",
                        reason = "You spent ${app.todayMinutes}m in $displayName today.",
                        actionLabel = "Apply Rule",
                        suggestedRule = UnifiedBlockRule(
                            name = "$displayName Daily Limit",
                            appTargets = mapOf(app.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                            screenTimeLimits = listOf(
                                ScreenTimeLimitTrigger(
                                    period = LimitPeriod.DAILY,
                                    maxMinutes = targetMinutes
                                )
                            )
                        )
                    )
                }
                suggestedPackages += app.packageName
            }
        }

        // Heuristic 2: Frequent app opens -> daily launch limit rule
        eligibleApps
            .sortedWith(
                compareBy<AppHabitSignal> { if (it.category == AppDistractionCategory.OTHER) 1 else 0 }
                    .thenByDescending { it.launchesToday }
            )
            .forEach { app ->
                val openThreshold = if (app.category == AppDistractionCategory.OTHER) {
                    OTHER_DAILY_LAUNCHES_THRESHOLD
                } else {
                    DISTRACTION_DAILY_LAUNCHES_THRESHOLD
                }
                if (app.launchesToday < openThreshold) return@forEach

                val recId = "open_limit_${app.packageName}"
                if (recId !in snapshot.dismissedIds && app.packageName !in suggestedPackages) {
                    val targetLaunches = (app.launchesToday * 0.7).toInt().coerceIn(8, 25)
                    val displayName = app.appName.ifBlank { app.packageName }
                    recommendations += FocusRecommendation(
                        id = recId,
                        title = "Limit $displayName opens to $targetLaunches/day",
                        reason = "Opened ${app.launchesToday} times today without an active guard.",
                        actionLabel = "Apply Rule",
                        suggestedRule = UnifiedBlockRule(
                            name = "$displayName Open Limit",
                            appTargets = mapOf(app.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                            openLimits = listOf(
                                OpenLimitTrigger(
                                    period = LimitPeriod.DAILY,
                                    maxLaunches = targetLaunches
                                )
                            )
                        )
                    )
                    suggestedPackages += app.packageName
                }
            }

        // Heuristic 3: Heavy short-form video consumption -> Reels & Shorts guard
        val reelsRecId = "reels_guard"
        if (!hasActiveShortformRule &&
            reelsRecId !in snapshot.dismissedIds &&
            (snapshot.reelsWatchedToday >= REELS_COUNT_THRESHOLD ||
                snapshot.reelsWatchMinutesToday >= REELS_MINUTES_THRESHOLD)
        ) {
            val detail = if (snapshot.reelsWatchedToday >= REELS_COUNT_THRESHOLD) {
                "${snapshot.reelsWatchedToday} short videos watched today."
            } else {
                "${snapshot.reelsWatchMinutesToday}m spent in short-form feeds today."
            }
            recommendations += FocusRecommendation(
                id = reelsRecId,
                title = "Guard short-form feeds (15m/day)",
                reason = detail,
                actionLabel = "Apply Rule",
                suggestedRule = UnifiedBlockRule(
                    name = "Short-Form Feed Guard",
                    includeInBrowserShortform = true,
                    shortformInterceptionStyle = ShortformInterceptionStyle.REDIRECT_TO_FEED,
                    screenTimeLimits = listOf(
                        ScreenTimeLimitTrigger(
                            period = LimitPeriod.DAILY,
                            maxMinutes = 15
                        )
                    )
                )
            )
        }

        // Heuristic 4: Heavy web domain usage -> domain block rule
        val normalizedDomain = snapshot.topWebDomain?.trim()?.lowercase().orEmpty()
        if (normalizedDomain.isNotBlank() &&
            normalizedDomain !in activelyBlockedDomains &&
            snapshot.topWebDomainMinutes >= WEB_DOMAIN_MINUTES_THRESHOLD
        ) {
            val webRecId = "web_domain_$normalizedDomain"
            if (webRecId !in snapshot.dismissedIds) {
                recommendations += FocusRecommendation(
                    id = webRecId,
                    title = "Block $normalizedDomain",
                    reason = "Spent ${snapshot.topWebDomainMinutes}m on $normalizedDomain today.",
                    actionLabel = "Apply Rule",
                    suggestedRule = UnifiedBlockRule(
                        name = "Block $normalizedDomain",
                        blockedDomains = listOf(normalizedDomain)
                    )
                )
            }
        }

        // Heuristic 5: Social Media Pack (opt-in pack suggestion; adds to existing pack if present)
        val existingSocialPack = activeRules.firstOrNull {
            it.name.contains("social", ignoreCase = true)
        }
        val socialApps = eligibleApps
            .filter { it.category == AppDistractionCategory.SOCIAL && it.todayMinutes >= DISTRACTION_DAILY_MINUTES_THRESHOLD }
            .sortedByDescending { it.todayMinutes }
        if (socialApps.isNotEmpty()) {
            if (existingSocialPack != null) {
                val candidate = socialApps.firstOrNull { it.packageName !in existingSocialPack.appTargets.keys }
                if (candidate != null) {
                    val recId = "social_pack_add_${candidate.packageName}"
                    if (recId !in snapshot.dismissedIds) {
                        val displayName = candidate.appName.ifBlank { candidate.packageName }
                        recommendations += FocusRecommendation(
                            id = recId,
                            title = "Add $displayName to ${existingSocialPack.name}",
                            reason = "Group social media apps together instead of creating a separate rule.",
                            actionLabel = "Add to Pack",
                            suggestedRule = existingSocialPack.copy(
                                appTargets = existingSocialPack.appTargets + (candidate.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP)
                            )
                        )
                    }
                }
            } else {
                val recId = "social_media_pack"
                if (recId !in snapshot.dismissedIds) {
                    val targets = socialApps.associate { it.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP }
                    val names = socialApps.take(3).joinToString(", ") { it.appName.ifBlank { it.packageName } }
                    recommendations += FocusRecommendation(
                        id = recId,
                        title = "Create Social Media Pack (45m/day)",
                        reason = "Bundle $names into one shared pack instead of separate rules.",
                        actionLabel = "Add Pack",
                        suggestedRule = UnifiedBlockRule(
                            name = "Social Media Pack",
                            appTargets = targets,
                            screenTimeLimits = listOf(
                                ScreenTimeLimitTrigger(
                                    period = LimitPeriod.DAILY,
                                    maxMinutes = 45
                                )
                            )
                        )
                    )
                }
            }
        }

        // Heuristic 6: Bedtime Pack (opt-in schedule 22:30-06:30 with non-productivity distracting apps)
        val existingBedtimePack = activeRules.firstOrNull {
            it.name.contains("bedtime", ignoreCase = true)
        }
        val bedtimeApps = eligibleApps
            .filter {
                it.category == AppDistractionCategory.SOCIAL ||
                    it.category == AppDistractionCategory.VIDEO ||
                    it.category == AppDistractionCategory.GAME ||
                    it.category == AppDistractionCategory.NEWS
            }
            .filter { it.todayMinutes >= DISTRACTION_DAILY_MINUTES_THRESHOLD }
            .sortedByDescending { it.todayMinutes }
        if (bedtimeApps.isNotEmpty()) {
            if (existingBedtimePack != null) {
                val candidate = bedtimeApps.firstOrNull { it.packageName !in existingBedtimePack.appTargets.keys }
                if (candidate != null) {
                    val recId = "bedtime_pack_add_${candidate.packageName}"
                    if (recId !in snapshot.dismissedIds) {
                        val displayName = candidate.appName.ifBlank { candidate.packageName }
                        recommendations += FocusRecommendation(
                            id = recId,
                            title = "Add $displayName to ${existingBedtimePack.name}",
                            reason = "Keep late-night distractions out of your bedtime schedule.",
                            actionLabel = "Add to Pack",
                            suggestedRule = existingBedtimePack.copy(
                                appTargets = existingBedtimePack.appTargets + (candidate.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP)
                            )
                        )
                    }
                }
            } else {
                val recId = "bedtime_pack"
                if (recId !in snapshot.dismissedIds) {
                    val targets = bedtimeApps.take(5).associate { it.packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP }
                    val names = bedtimeApps.take(3).joinToString(", ") { it.appName.ifBlank { it.packageName } }
                    recommendations += FocusRecommendation(
                        id = recId,
                        title = "Create Bedtime Pack (22:30 - 06:30)",
                        reason = "Schedule $names overnight — productivity & utility apps stay allowed.",
                        actionLabel = "Add Pack",
                        suggestedRule = UnifiedBlockRule(
                            name = "Bedtime Pack",
                            appTargets = targets,
                            weeklySchedules = listOf(
                                WeeklyScheduleTrigger(
                                    startTimeMinutes = 22 * 60 + 30,
                                    endTimeMinutes = 6 * 60 + 30
                                )
                            )
                        )
                    )
                }
            }
        }

        return recommendations.take(maxRecommendations)
    }
}
