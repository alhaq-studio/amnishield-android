package com.alhaq.amnishield.ui.navigation

import android.content.Intent
import com.alhaq.amnishield.ui.fragments.BlocksManagerFragment
import com.alhaq.amnishield.ui.fragments.anti_uninstall.ChooseModeFragment
import com.alhaq.amnishield.ui.fragments.features.PremiumFeaturesFragment
import com.alhaq.amnishield.ui.fragments.installation.WelcomeFragment
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FragmentDestinationTest {

    @Test
    fun `fromKey resolves remaining live destination keys and legacy aliases`() {
        assertEquals(FragmentDestination.AntiUninstall, FragmentDestination.fromKey("anti_uninstall"))
        assertEquals(FragmentDestination.SetupPasswordMode, FragmentDestination.fromKey("setup_password_mode"))
        assertEquals(FragmentDestination.SetupTimedMode, FragmentDestination.fromKey("setup_timed_mode"))
        assertEquals(FragmentDestination.PremiumFeatures, FragmentDestination.fromKey("premium_features"))
        assertEquals(FragmentDestination.PremiumFeatures, FragmentDestination.fromKey("additional_features"))
        assertEquals(FragmentDestination.Roadmap, FragmentDestination.fromKey("roadmap"))
        assertEquals(FragmentDestination.AllAppsUsage, FragmentDestination.fromKey("all_apps_usage"))
    }

    @Test
    fun `fromKey resolves remaining live FRAGMENT_ID constants`() {
        assertEquals(FragmentDestination.AntiUninstall, FragmentDestination.fromKey(ChooseModeFragment.FRAGMENT_ID))
        assertEquals(FragmentDestination.AllAppsUsage, FragmentDestination.fromKey(AllAppsUsageFragment.FRAGMENT_ID))
        assertEquals(FragmentDestination.ManageLaunchLimits, FragmentDestination.fromKey("manage_launch_limits"))
        assertEquals(FragmentDestination.Welcome, FragmentDestination.fromKey(WelcomeFragment.FRAGMENT_ID))
        assertEquals(FragmentDestination.PremiumFeatures, FragmentDestination.fromKey(PremiumFeaturesFragment.FRAGMENT_ID))
    }

    @Test
    fun `fromKey preserves filterType distinction between AppBlockerSchedules and BlocksManager`() {
        val defaultAppSchedules = FragmentDestination.fromKey("app_blocker_schedules")
        assertTrue(defaultAppSchedules is FragmentDestination.AppBlockerSchedules)
        assertEquals("App Blocker", (defaultAppSchedules as FragmentDestination.AppBlockerSchedules).filterType)

        val customAppSchedules = FragmentDestination.fromKey("app_blocker_schedules", "Focus Mode")
        assertEquals("Focus Mode", (customAppSchedules as FragmentDestination.AppBlockerSchedules).filterType)

        val unfilteredBlocksManager = FragmentDestination.fromKey(BlocksManagerFragment.FRAGMENT_ID)
        assertTrue(unfilteredBlocksManager is FragmentDestination.BlocksManager)
        assertNull((unfilteredBlocksManager as FragmentDestination.BlocksManager).filterType)

        val filteredBlocksManager = FragmentDestination.fromKey(BlocksManagerFragment.FRAGMENT_ID, "Website Blocker")
        assertEquals("Website Blocker", (filteredBlocksManager as FragmentDestination.BlocksManager).filterType)
    }

    @Test
    fun `fromKey returns null for retired or unknown routes`() {
        assertNull(FragmentDestination.fromKey(null))
        assertNull(FragmentDestination.fromKey(""))
        assertNull(FragmentDestination.fromKey("   "))
        assertNull(FragmentDestination.fromKey("view_blocker"))
        assertNull(FragmentDestination.fromKey("app_blocker"))
        assertNull(FragmentDestination.fromKey("website_blocker"))
        assertNull(FragmentDestination.fromKey("keyword_blocker"))
        assertNull(FragmentDestination.fromKey("reel_blocker"))
        assertNull(FragmentDestination.fromKey("usage_tracker"))
        assertNull(FragmentDestination.fromKey("non_existent_route"))
    }

    @Test
    fun `requiresBypassPin accurately classifies protected blocker configs vs non-protected screens`() {
        assertTrue(FragmentDestination.AppBlockerSchedules().requiresBypassPin)
        assertTrue(FragmentDestination.BlocksManager().requiresBypassPin)
        assertTrue(FragmentDestination.AntiUninstall.requiresBypassPin)
        assertTrue(FragmentDestination.SetupPasswordMode.requiresBypassPin)
        assertTrue(FragmentDestination.SetupTimedMode.requiresBypassPin)
        assertTrue(FragmentDestination.ManageLaunchLimits.requiresBypassPin)

        assertFalse(FragmentDestination.PremiumFeatures.requiresBypassPin)
        assertFalse(FragmentDestination.Roadmap.requiresBypassPin)
        assertFalse(FragmentDestination.AllAppsUsage.requiresBypassPin)
        assertFalse(FragmentDestination.Welcome.requiresBypassPin)
    }

    @Test
    fun `ManageLaunchLimits routes to BlocksManagerFragment and fromIntent enriches BlocksManager extras`() {
        assertTrue(FragmentDestination.ManageLaunchLimits.createFragment() is BlocksManagerFragment)
        assertTrue(FragmentDestination.ManageLaunchLimits.requiresBypassPin)

        val extras = mapOf(
            FragmentDestination.EXTRA_DESTINATION_KEY to BlocksManagerFragment.FRAGMENT_ID,
            "filter_type" to "Limits",
            "action" to "create_website",
            "prefill_website" to "example.com",
            "initial_tab" to "MY_BLOCKS"
        )
        val fakeIntent = object : Intent() {
            override fun getStringExtra(name: String?): String? = extras[name]
        }

        val resolved = FragmentDestination.fromIntent(fakeIntent)
        assertTrue(resolved is FragmentDestination.BlocksManager)
        val blocks = resolved as FragmentDestination.BlocksManager
        assertEquals("Limits", blocks.filterType)
        assertEquals("create_website", blocks.action)
        assertEquals("example.com", blocks.prefillWebsite)
        assertEquals("MY_BLOCKS", blocks.initialTab)
    }
}
