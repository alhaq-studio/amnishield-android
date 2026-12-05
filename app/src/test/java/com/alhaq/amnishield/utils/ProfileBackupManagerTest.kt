package com.alhaq.amnishield.utils

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.KeywordGuardConfig
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WebsiteGuardConfig
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.security.AuthType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class ProfileBackupManagerTest {

    private lateinit var prefsMap: ConcurrentHashMap<String, InMemorySharedPreferences>
    private var broadcastCount: Int = 0
    private lateinit var fakeContext: Context
    private lateinit var loader: SavedPreferencesLoader

    @Before
    fun setUp() {
        AmniShieldRuleDatabase.clearInstances()
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        prefsMap = ConcurrentHashMap()
        broadcastCount = 0
        fakeContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.alhaq.deenshield"
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                return prefsMap.getOrPut(name ?: "default") { InMemorySharedPreferences() }
            }
            override fun sendBroadcast(intent: Intent?) {
                if (intent != null) {
                    broadcastCount += 1
                }
            }
        }
        loader = SavedPreferencesLoader(fakeContext)
    }

    @After
    fun tearDown() {
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        AmniShieldRuleDatabase.clearInstances()
    }

    @Test
    fun buildAndRestoreBackupJson_roundTripsProfileGoalRulesShieldsAndToggles() = runBlocking {
        // Populate profile & rules on source device
        loader.setProfileName("Habib Guardian")
        loader.setProfileEmail("habib@alhaq.uk", verified = true)
        loader.setProfileBio("Protect deep focus and guard my attention.")
        loader.setProfileGoalMinutes(150)
        loader.setProfileAvatarId("avatar_crescent")
        loader.setSmartRecommendationsEnabled(false)
        loader.saveBlockedApps(setOf("com.instagram.android", "com.zhiliaoapp.musically"))
        loader.saveBlockedWebsites(setOf("reddit.com", "x.com"))
        loader.saveBlockedKeywords(setOf("doomscroll"))

        val sourceRule = UnifiedBlockRule(
            id = "rule_morning_focus",
            name = "Morning Deep Work",
            status = BlockRuleStatus.ACTIVE,
            appTargets = mapOf("com.instagram.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
            blockedDomains = listOf("reddit.com"),
            blockedKeywords = listOf("doomscroll")
        )
        loader.saveUnifiedBlockRules(listOf(sourceRule))

        val sourceShields = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(mode = ShieldLockMode.PAUSE_DELAY, delaySeconds = 45)
            ),
            website = WebsiteGuardConfig(enabled = true),
            keyword = KeywordGuardConfig(enabled = false)
        )
        loader.saveAlwaysOnShieldsConfig(sourceShields)

        // Export JSON v3 snapshot
        val exportedJson = ProfileBackupManager.buildBackupJson(fakeContext)
        assertTrue(exportedJson.contains("\"schema_version\": 3"))
        assertTrue(exportedJson.contains("Habib Guardian"))
        assertTrue(exportedJson.contains("habib@alhaq.uk"))
        assertTrue(exportedJson.contains("Morning Deep Work"))

        // Wipe local storage to simulate fresh device restore
        prefsMap.clear()
        broadcastCount = 0
        SavedPreferencesLoader.invalidateScheduleRulesCache()

        // Restore into wiped storage
        val result = ProfileBackupManager.restoreBackupFromJson(fakeContext, exportedJson)

        assertTrue("Expected restore success, got: ${result.errorMessage}", result.success)
        assertEquals(3, result.schemaVersion)
        assertEquals("Habib Guardian", result.restoredProfileName)
        assertEquals(150, result.restoredGoalMinutes)
        assertEquals(1, result.restoredRuleCount)

        // Verify all profile fields are synchronized across SavedPreferencesLoader
        assertEquals("Habib Guardian", loader.getProfileName())
        assertEquals("habib@alhaq.uk", loader.getProfileEmail())
        assertTrue(loader.isProfileEmailVerified("habib@alhaq.uk"))
        assertEquals("Protect deep focus and guard my attention.", loader.getProfileBio())
        assertEquals(150, loader.getProfileGoalMinutes())
        assertEquals("avatar_crescent", loader.getProfileAvatarId())
        assertFalse(loader.isSmartRecommendationsEnabled())

        // Verify unified rules, always-on shields, and legacy blocklists restored
        val restoredRules = loader.loadUnifiedBlockRules()
        assertEquals(1, restoredRules.size)
        assertEquals("Morning Deep Work", restoredRules.first().name)
        assertTrue(restoredRules.first().appTargets.containsKey("com.instagram.android"))
        assertTrue(restoredRules.first().blockedDomains.contains("reddit.com"))

        val restoredShields = loader.loadAlwaysOnShieldsConfig()
        assertTrue(restoredShields.reels.enabled)
        assertEquals(ShieldLockMode.PAUSE_DELAY, restoredShields.reels.lockConfig.mode)
        assertEquals(45, restoredShields.reels.lockConfig.delaySeconds)
        assertFalse(restoredShields.keyword.enabled)

        assertTrue(loader.loadBlockedWebsites().contains("reddit.com"))
        assertTrue(loader.loadBlockedKeywords().contains("doomscroll"))

        // Verify package-scoped refresh broadcasts were dispatched
        assertTrue("Expected at least 6 refresh broadcasts, got $broadcastCount", broadcastCount >= 6)
    }

    @Test
    fun restoreBackupFromJson_supportsLegacyV2ProfileAndBlocklists() = runBlocking {
        val legacyV2Json = """
            {
              "export_version": "2.0",
              "user_profile": {
                "name": "Legacy User",
                "daily_goal_minutes": 90,
                "avatar_id": "avatar_shield"
              },
              "rules": {
                "blocked_apps": ["com.twitter.android"],
                "blocked_websites": ["news.ycombinator.com"],
                "blocked_keywords": ["shorts"]
              }
            }
        """.trimIndent()

        val result = ProfileBackupManager.restoreBackupFromJson(fakeContext, legacyV2Json)

        assertTrue("Legacy v2 import should succeed: ${result.errorMessage}", result.success)
        assertEquals("Legacy User", loader.getProfileName())
        assertEquals(90, loader.getProfileGoalMinutes())
        assertEquals("avatar_shield", loader.getProfileAvatarId())
        assertTrue(loader.loadBlockedApps().contains("com.twitter.android"))
        assertTrue(loader.loadBlockedWebsites().contains("news.ycombinator.com"))
        assertTrue(loader.loadBlockedKeywords().contains("shorts"))
    }

    @Test
    fun restoreBackupFromJson_rejectsMalformedOrUnrecognizedPayload() = runBlocking {
        val invalidResult = ProfileBackupManager.restoreBackupFromJson(fakeContext, "{ not valid json")
        assertFalse(invalidResult.success)

        val unrelatedResult = ProfileBackupManager.restoreBackupFromJson(fakeContext, """{"hello":"world"}""")
        assertFalse(unrelatedResult.success)
    }

    @Test
    fun buildBackupJson_stripsRawPinHashesAndSaltsFromRulesAndShields() = runBlocking {
        val pinRule = UnifiedBlockRule(
            id = "rule_with_pin",
            name = "Pin Locked Rule",
            status = BlockRuleStatus.ACTIVE,
            authType = AuthType.RULE_PIN,
            rulePasswordHash = "secret_rule_hash_value",
            rulePasswordSalt = "secret_rule_salt_value",
            blockedDomains = listOf("example.com")
        )
        loader.saveUnifiedBlockRules(listOf(pinRule))

        val shields = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    customPinHash = "secret_shield_hash_value",
                    customPinSalt = "secret_shield_salt_value"
                )
            )
        )
        loader.saveAlwaysOnShieldsConfig(shields)

        val exportedJson = ProfileBackupManager.buildBackupJson(fakeContext)

        assertFalse(exportedJson.contains("secret_rule_hash_value"))
        assertFalse(exportedJson.contains("secret_rule_salt_value"))
        assertFalse(exportedJson.contains("secret_shield_hash_value"))
        assertFalse(exportedJson.contains("secret_shield_salt_value"))

        // Verify restored rules downgrade RULE_PIN / CUSTOM_PIN safely without leaking hashes
        prefsMap.clear()
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        val restoreResult = ProfileBackupManager.restoreBackupFromJson(fakeContext, exportedJson)
        assertTrue(restoreResult.success)

        val restoredRule = loader.loadUnifiedBlockRules().single()
        assertEquals(AuthType.GLOBAL_PIN, restoredRule.authType)
        assertEquals(null, restoredRule.rulePasswordHash)

        val restoredShields = loader.loadAlwaysOnShieldsConfig()
        assertEquals(ShieldLockMode.INHERIT_GLOBAL_PIN, restoredShields.reels.lockConfig.mode)
        assertEquals(null, restoredShields.reels.lockConfig.customPinHash)
    }
}
