package com.alhaq.amnishield.utils

import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusHabitAdvisorTest {

    @Test
    fun analyze_returnsEmpty_whenUsageIsBalanced() {
        val snapshot = HabitSnapshot(
            apps = listOf(AppHabitSignal("com.example.notes", "Notes", todayMinutes = 12, launchesToday = 4)),
            reelsWatchedToday = 5,
            reelsWatchMinutesToday = 3,
            topWebDomain = "docs.example.org",
            topWebDomainMinutes = 8,
            existingRules = emptyList()
        )

        val recs = FocusHabitAdvisor.analyze(snapshot)
        assertTrue(recs.isEmpty())
    }

    @Test
    fun analyze_generatesAppTimeLimit_openLimit_reelsGuard_andWebDomainRules() {
        val snapshot = HabitSnapshot(
            apps = listOf(
                AppHabitSignal("com.social.heavy", "HeavySocial", todayMinutes = 80, launchesToday = 22, category = AppDistractionCategory.SOCIAL),
                AppHabitSignal("com.chat.frequent", "QuickChat", todayMinutes = 18, launchesToday = 25)
            ),
            reelsWatchedToday = 35,
            reelsWatchMinutesToday = 20,
            topWebDomain = "video.example.com",
            topWebDomainMinutes = 30,
            existingRules = emptyList()
        )

        val recs = FocusHabitAdvisor.analyze(snapshot, maxRecommendations = 4)
        assertEquals(4, recs.size)

        val appLimitRec = recs.first { it.id == "app_limit_com.social.heavy" }
        assertEquals(60, appLimitRec.suggestedRule.screenTimeLimits.first().maxMinutes)
        assertEquals(
            AppInterceptionLevel.BLOCK_ENTIRE_APP,
            appLimitRec.suggestedRule.appTargets["com.social.heavy"]
        )

        val openLimitRec = recs.first { it.id == "open_limit_com.chat.frequent" }
        assertEquals(17, openLimitRec.suggestedRule.openLimits.first().maxLaunches)

        val reelsRec = recs.first { it.id == "reels_guard" }
        assertTrue(reelsRec.suggestedRule.includeInBrowserShortform)

        val webRec = recs.first { it.id == "web_domain_video.example.com" }
        assertEquals(listOf("video.example.com"), webRec.suggestedRule.blockedDomains)
    }

    @Test
    fun analyze_skipsAlreadyActiveRules_andDismissedRecommendations_andRespectsCap() {
        val existing = listOf(
            UnifiedBlockRule(
                name = "Social Active",
                status = BlockRuleStatus.ACTIVE,
                appTargets = mapOf("com.social.heavy" to AppInterceptionLevel.BLOCK_ENTIRE_APP)
            ),
            UnifiedBlockRule(
                name = "Paused Domain",
                status = BlockRuleStatus.PAUSED_UNTIL,
                blockedDomains = listOf("news.example.com")
            )
        )
        val snapshot = HabitSnapshot(
            apps = listOf(
                AppHabitSignal("com.social.heavy", "HeavySocial", todayMinutes = 100, launchesToday = 30, category = AppDistractionCategory.SOCIAL),
                AppHabitSignal("com.video.binge", "VideoApp", todayMinutes = 60, launchesToday = 10, category = AppDistractionCategory.VIDEO),
                AppHabitSignal("com.game.casual", "CasualGame", todayMinutes = 50, launchesToday = 12, category = AppDistractionCategory.GAME)
            ),
            reelsWatchedToday = 30,
            reelsWatchMinutesToday = 18,
            topWebDomain = "news.example.com",
            topWebDomainMinutes = 25,
            existingRules = existing,
            dismissedIds = setOf("reels_guard")
        )

        val recs = FocusHabitAdvisor.analyze(snapshot, maxRecommendations = 2)
        assertEquals(2, recs.size)
        assertTrue(recs.none { it.id == "app_limit_com.social.heavy" })
        assertTrue(recs.none { it.id == "reels_guard" })
    }

    @Test
    fun analyze_enforcesExactThresholdBoundaries_andSkipsActiveShortformAndIncludesPausedDomain() {
        val belowThresholds = HabitSnapshot(
            apps = listOf(AppHabitSignal("com.boundary.app", "Boundary", todayMinutes = 34, launchesToday = 11, category = AppDistractionCategory.SOCIAL)),
            reelsWatchedToday = 19,
            reelsWatchMinutesToday = 14,
            topWebDomain = "below.example.com",
            topWebDomainMinutes = 19,
            existingRules = emptyList()
        )
        assertTrue(FocusHabitAdvisor.analyze(belowThresholds, maxRecommendations = 4).isEmpty())

        val atThresholdsWithPausedDomain = HabitSnapshot(
            apps = listOf(AppHabitSignal("com.boundary.app", "Boundary", todayMinutes = 35, launchesToday = 12, category = AppDistractionCategory.SOCIAL)),
            reelsWatchedToday = 0,
            reelsWatchMinutesToday = 15,
            topWebDomain = "paused.example.com",
            topWebDomainMinutes = 20,
            existingRules = listOf(
                UnifiedBlockRule(
                    name = "Paused Domain",
                    status = BlockRuleStatus.PAUSED_UNTIL,
                    blockedDomains = listOf("paused.example.com")
                )
            )
        )
        val atRecs = FocusHabitAdvisor.analyze(atThresholdsWithPausedDomain, maxRecommendations = 5)
        assertTrue(atRecs.any { it.id == "app_limit_com.boundary.app" })
        assertTrue(atRecs.any { it.id == "reels_guard" })
        assertTrue(atRecs.any { it.id == "web_domain_paused.example.com" })

        val activeShortform = atThresholdsWithPausedDomain.copy(
            existingRules = listOf(
                UnifiedBlockRule(
                    name = "Shortform Active",
                    status = BlockRuleStatus.ACTIVE,
                    includeInBrowserShortform = true
                )
            )
        )
        assertTrue(FocusHabitAdvisor.analyze(activeShortform, maxRecommendations = 5).none { it.id == "reels_guard" })
    }
}
