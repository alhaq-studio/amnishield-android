package com.alhaq.amnishield.utils

import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.OpenLimitTrigger
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShortformInterceptionStyle
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule

data class FocusRecommendation(
    val id: String,
    val title: String,
    val reason: String,
    val actionLabel: String,
    val suggestedRule: UnifiedBlockRule
)

data class AppHabitSignal(
    val packageName: String,
    val appName: String,
    val todayMinutes: Int,
    val launchesToday: Int
)

data class HabitSnapshot(
    val apps: List<AppHabitSignal>,
    val reelsWatchedToday: Int,
    val reelsWatchMinutesToday: Int,
    val topWebDomain: String?,
    val topWebDomainMinutes: Int,
    val existingRules: List<UnifiedBlockRule>,
    val dismissedIds: Set<String> = emptySet()
)

/**
 * Pure on-device heuristic engine that inspects local screen-time, launch-count,
 * short-form video, and web browsing signals to surface 1-tap UnifiedBlockRule
 * recommendations without any network calls or external telemetry.
 */
object FocusHabitAdvisor {

    private const val APP_DAILY_MINUTES_THRESHOLD = 45
    private const val APP_DAILY_LAUNCHES_THRESHOLD = 15
    private const val REELS_COUNT_THRESHOLD = 20
    private const val REELS_MINUTES_THRESHOLD = 15
    private const val WEB_DOMAIN_MINUTES_THRESHOLD = 20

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

        // Heuristic 1: High daily screen-time app -> daily time limit rule
        snapshot.apps
            .filter { it.packageName.isNotBlank() && it.packageName !in activelyBlockedApps }
            .filter { it.todayMinutes >= APP_DAILY_MINUTES_THRESHOLD }
            .sortedByDescending { it.todayMinutes }
            .forEach { app ->
                val recId = "app_limit_${app.packageName}"
                if (recId !in snapshot.dismissedIds && app.packageName !in suggestedPackages) {
                    val targetMinutes = (app.todayMinutes * 0.75).toInt().coerceIn(20, 90)
                    val displayName = app.appName.ifBlank { app.packageName }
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
                    suggestedPackages += app.packageName
                }
            }

        // Heuristic 2: Frequent app opens -> daily launch limit rule
        snapshot.apps
            .filter { it.packageName.isNotBlank() && it.packageName !in activelyBlockedApps }
            .filter { it.launchesToday >= APP_DAILY_LAUNCHES_THRESHOLD }
            .sortedByDescending { it.launchesToday }
            .forEach { app ->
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

        return recommendations.take(maxRecommendations)
    }
}
