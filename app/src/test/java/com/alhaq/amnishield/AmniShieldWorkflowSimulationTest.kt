package com.alhaq.amnishield

import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.PauseOptionConfig
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.utils.AppDistractionCategory
import com.alhaq.amnishield.utils.AppHabitSignal
import com.alhaq.amnishield.utils.FocusHabitAdvisor
import com.alhaq.amnishield.utils.HabitSnapshot
import com.alhaq.amnishield.utils.RecommendationScope
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end pure-JVM workflow simulation covering:
 * usage signals -> smart advisor suggestion -> rule creation/sanitization ->
 * pause/time-window lifecycle -> JSON backup/sync round-trip.
 */
class AmniShieldWorkflowSimulationTest {

    private val gson = Gson()

    @Test
    fun fullUserWorkflow_usageToSuggestionToRuleToPauseWindowToSyncRoundTrip() {
        // 1. Simulated daily usage snapshot (distracting social app vs productivity app)
        val snapshot = HabitSnapshot(
            apps = listOf(
                AppHabitSignal(
                    packageName = "com.social.distract",
                    appName = "SocialFeed",
                    todayMinutes = 90,
                    launchesToday = 24,
                    category = AppDistractionCategory.SOCIAL
                ),
                AppHabitSignal(
                    packageName = "com.work.docs",
                    appName = "WorkDocs",
                    todayMinutes = 120,
                    launchesToday = 15,
                    category = AppDistractionCategory.EXEMPT
                )
            ),
            reelsWatchedToday = 40,
            reelsWatchMinutesToday = 25,
            topWebDomain = "video.example.com",
            topWebDomainMinutes = 35,
            existingRules = emptyList()
        )

        // 2. Smart suggestion recommends blocking only the distracting app (never productivity)
        val blockingRecs = FocusHabitAdvisor.analyze(snapshot, maxRecommendations = 5)
            .filter { it.scope == RecommendationScope.BLOCKING }
        assertTrue(blockingRecs.any { it.id == "app_limit_com.social.distract" })
        assertFalse(blockingRecs.any { it.id.contains("com.work.docs") })

        // 3. Accept suggested rule, enrich with isolated domain & keyword lists, and sanitize
        val accepted = blockingRecs.first { it.id == "app_limit_com.social.distract" }.suggestedRule
        val createdRule = accepted.copy(
            name = "  Daily Social Guard  ",
            blockedDomains = listOf("  YouTube.com ", "youtube.com"),
            blockedKeywords = listOf("  SPOILER ", "spoiler"),
            pauseOption = PauseOptionConfig(delaySeconds = 5, maxPauseDurationMinutes = 15)
        ).sanitize()

        assertEquals("Daily Social Guard", createdRule.name)
        assertEquals(listOf("youtube.com"), createdRule.blockedDomains)
        assertEquals(listOf("spoiler"), createdRule.blockedKeywords)
        assertEquals(
            AppInterceptionLevel.BLOCK_ENTIRE_APP,
            createdRule.appTargets["com.social.distract"]
        )
        assertTrue(createdRule.screenTimeLimits.isNotEmpty())

        // 4. Simulate rule pause time window & monotonic expiry (resists wall-clock rollback)
        val startElapsed = 1_000_000L
        val startWall = 1_750_000_000_000L
        val pausedMs = 10 * 60_000L
        val pausedRule = createdRule.copy(
            status = BlockRuleStatus.PAUSED_UNTIL,
            pausedUntilElapsedRealtime = startElapsed + pausedMs,
            pausedUntilWallClockMillis = startWall + pausedMs
        )

        assertTrue(pausedRule.isPaused(startElapsed, startWall))
        assertEquals(10, pausedRule.remainingPauseMinutes(startElapsed, startWall))
        assertFalse(pausedRule.isUnconditionalOrScheduledActiveNow(startElapsed, startWall))

        val afterElapsed = startElapsed + 11 * 60_000L
        val rolledBackWall = startWall - 60_000L
        assertFalse(pausedRule.isPaused(afterElapsed, rolledBackWall))

        // 5. Simulate backup / sync JSON round-trip and confirm no data loss or domain/keyword bleed
        val serialized = gson.toJson(createdRule)
        val restored = gson.fromJson(serialized, UnifiedBlockRule::class.java)

        assertEquals(createdRule.id, restored.id)
        assertEquals(createdRule.name, restored.name)
        assertEquals(createdRule.appTargets, restored.appTargets)
        assertEquals(createdRule.blockedDomains, restored.blockedDomains)
        assertEquals(createdRule.blockedKeywords, restored.blockedKeywords)
        assertEquals(createdRule.screenTimeLimits, restored.screenTimeLimits)

        // 6. Verify rule is no longer suggested once active in existingRules
        val updatedSnapshot = snapshot.copy(existingRules = listOf(restored))
        val postRuleRecs = FocusHabitAdvisor.analyze(updatedSnapshot, maxRecommendations = 5)
            .filter { it.scope == RecommendationScope.BLOCKING }
        assertFalse(postRuleRecs.any { it.id == "app_limit_com.social.distract" })
    }
}
