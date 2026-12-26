package com.alhaq.amnishield.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the unified 4-tab top-level navigation shell and unique Compose route table.
 */
class AppDestinationsTest {

    @Test
    fun `top level destinations expose exact four streamlined tabs`() {
        val entries = TopLevelDestination.entries
        assertEquals(4, entries.size)
        assertEquals(
            listOf(AppRoutes.STATS, AppRoutes.BLOCKS, AppRoutes.FOCUS, AppRoutes.SETTINGS),
            entries.map { it.route }
        )
        assertEquals(
            listOf("Insights", "Shield", "Focus", "Settings"),
            entries.map { it.label }
        )
    }

    @Test
    fun `settings tab requires bypass pin while primary dashboards remain accessible`() {
        assertFalse(TopLevelDestination.STATS.requiresBypassPin)
        assertFalse(TopLevelDestination.BLOCKS.requiresBypassPin)
        assertFalse(TopLevelDestination.FOCUS.requiresBypassPin)
        assertTrue(TopLevelDestination.SETTINGS.requiresBypassPin)
    }

    @Test
    fun `all declared compose app routes are non-blank and unique`() {
        val allRoutes = listOf(
            AppRoutes.STATS,
            AppRoutes.BLOCKS,
            AppRoutes.FOCUS,
            AppRoutes.SETTINGS,
            AppRoutes.PROFILE,
            AppRoutes.CREATE_FOCUS_RULE,
            AppRoutes.FOCUS_CONFIG,
            AppRoutes.REELS_METRICS,
            AppRoutes.WEEKLY_REPORT,
            AppRoutes.DIAGNOSTICS,
            AppRoutes.NOTIFICATIONS,
            AppRoutes.REMINDERS,
            AppRoutes.JOURNEY,
            AppRoutes.ONBOARDING_PERMISSIONS,
            AppRoutes.SETUP_MODE,
            AppRoutes.ACCESSIBILITY_GUIDE
        )
        assertTrue(allRoutes.all { it.isNotBlank() })
        assertEquals(allRoutes.size, allRoutes.toSet().size)
    }
}
