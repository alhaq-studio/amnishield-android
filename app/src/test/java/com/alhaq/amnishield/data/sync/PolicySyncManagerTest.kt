package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.blockers.ReelBlocker
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.AppLaunchLimitRule
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.data.blockers.KeywordGuardConfig
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ReelsLimitMode
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WebsiteGuardConfig
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.data.db.ScreenTimeLimitRule
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.premium.LicensePayload
import com.alhaq.amnishield.premium.LicenseValidator
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class PolicySyncManagerTest {

    private lateinit var prefsMap: MutableMap<String, InMemorySharedPreferences>
    private lateinit var broadcastedActions: MutableList<String>
    private lateinit var context: Context
    private lateinit var savedPrefs: SavedPreferencesLoader

    @Before
    fun setUp() {
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        AmniShieldRuleDatabase.clearInstances()
        prefsMap = mutableMapOf()
        broadcastedActions = mutableListOf()
        PolicySyncManager.broadcastListenerForTesting = { action ->
            broadcastedActions.add(action)
        }
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null
        context = createTestContext(prefsMap, broadcastedActions)
        savedPrefs = SavedPreferencesLoader(context)
    }

    @After
    fun tearDown() {
        PolicySyncManager.broadcastListenerForTesting = null
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null
        AmniShieldRuleDatabase.clearInstances()
    }

    private fun createTestContext(
        store: MutableMap<String, InMemorySharedPreferences>,
        broadcasts: MutableList<String>
    ): Context {
        return object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.alhaq.amnishield"
            override fun getApplicationContext(): Context = this

            @Synchronized
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                return store.getOrPut(name ?: "default") { InMemorySharedPreferences() }
            }

            override fun sendBroadcast(intent: Intent?) {
                intent?.action?.let { broadcasts.add(it) }
            }

            override fun getSystemService(name: String): Any? = null
        }
    }

    @Test
    fun `blocked_domains and blocked_keywords are saved to separate stores and broadcast respective intents`() {
        val payloadJson = """
            {
              "schema_version": 2,
              "blocked_domains": ["tiktok.com", "https://www.reddit.com/", "GAMBLING.COM"],
              "blocked_keywords": ["casino", "Betting", "poker"]
            }
        """.trimIndent()
        val payload = JsonParser.parseString(payloadJson).asJsonObject

        val summary = PolicySyncManager.applyPolicyPayload(
            context = context,
            payload = payload,
            mode = PolicySyncManager.ApplyMode.MERGE
        )

        assertTrue(summary.success)
        assertEquals(3, summary.websitesCount)
        assertEquals(3, summary.keywordsCount)

        val websites = savedPrefs.loadBlockedWebsites()
        assertEquals(setOf("tiktok.com", "reddit.com", "gambling.com"), websites)
        assertFalse("Websites must not contain keywords", websites.contains("casino"))

        val keywords = savedPrefs.loadBlockedKeywords()
        assertEquals(setOf("casino", "betting", "poker"), keywords)
        assertFalse("Keywords must not contain domains", keywords.contains("tiktok.com"))

        assertTrue(savedPrefs.isWebsiteBlockerEnabled())
        assertTrue(savedPrefs.isWebsiteBlockerFeatureEnabled())
        assertTrue(savedPrefs.isKeywordBlockerEnabled())
        assertTrue(savedPrefs.isKeywordBlockerFeatureEnabled())

        assertTrue(broadcastedActions.contains(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER))
        assertTrue(broadcastedActions.contains(PolicySyncManager.INTENT_ACTION_REFRESH_KEYWORD_BLOCKER))
    }

    @Test
    fun `v2 multi-schedule array deserializes all blocker types and supports numeric and string days`() {
        val payloadJson = """
            {
              "schema_version": 2,
              "schedules": [
                {
                  "id": "sched_app_1",
                  "groupId": "grp_work",
                  "title": "Work Hours App Block",
                  "packageName": "com.instagram.android",
                  "blockerType": "APP",
                  "targets": ["com.instagram.android", "com.zhiliaoapp.musically"],
                  "type": "BLOCK",
                  "recurrence": "WEEKLY",
                  "startMinute": 540,
                  "endMinute": 1020,
                  "selectedDays": [2, 3, 4, 5, 6],
                  "isEnabled": true
                },
                {
                  "id": "sched_web_2",
                  "groupId": "grp_web",
                  "title": "Night Website Block",
                  "blockerType": "WEBSITE",
                  "targets": ["youtube.com", "reddit.com"],
                  "targetWebsites": ["youtube.com", "reddit.com"],
                  "type": "BLOCK",
                  "recurrence": "WEEKLY",
                  "startMinute": 1320,
                  "endMinute": 1439,
                  "selectedDays": ["SUN", "Monday", "FRI", "7"],
                  "isEnabled": true
                },
                {
                  "id": "sched_kw_3",
                  "groupId": "grp_kw",
                  "title": "Keyword Guard",
                  "blockerType": "KEYWORD",
                  "targetKeywords": ["nsfw", "bet"],
                  "type": "CHEAT",
                  "recurrence": "DAILY",
                  "startMinute": 720,
                  "endMinute": 780,
                  "selectedDays": [1, 2, 3, 4, 5, 6, 7],
                  "isEnabled": false
                },
                {
                  "id": "sched_reels_4",
                  "title": "Reels Evening Lock",
                  "blockerType": "REELS",
                  "type": "BLOCK",
                  "recurrence": "DAILY",
                  "startMinute": 1080,
                  "endMinute": 1380,
                  "isEnabled": true
                },
                {
                  "id": "sched_focus_5",
                  "title": "Morning Deep Focus",
                  "blockerType": "FOCUS_MODE",
                  "type": "BLOCK",
                  "recurrence": "WEEKLY",
                  "startMinute": 360,
                  "endMinute": 540,
                  "selectedDays": ["TUE", "THU"],
                  "isEnabled": true
                }
              ]
            }
        """.trimIndent()
        val payload = JsonParser.parseString(payloadJson).asJsonObject

        val summary = PolicySyncManager.applyPolicyPayload(
            context = context,
            payload = payload,
            mode = PolicySyncManager.ApplyMode.FORCE_REPLACE
        )

        assertTrue(summary.success)
        assertEquals(5, summary.schedulesCount)

        val rules = savedPrefs.loadAppBlockerScheduleRules()
        assertEquals(5, rules.size)

        val appRule = rules.first { it.id == "sched_app_1" }
        assertEquals(BlockerType.APP, appRule.blockerType)
        assertEquals(listOf("com.instagram.android", "com.zhiliaoapp.musically"), appRule.targets)
        assertEquals(setOf(2, 3, 4, 5, 6), appRule.selectedDays)
        assertEquals(540, appRule.startMinute)
        assertEquals(1020, appRule.endMinute)
        assertTrue(appRule.isRuleEnabled)

        val webRule = rules.first { it.id == "sched_web_2" }
        assertEquals(BlockerType.WEBSITE, webRule.blockerType)
        assertEquals(listOf("youtube.com", "reddit.com"), webRule.targetWebsites)
        assertEquals(
            setOf(Calendar.SUNDAY, Calendar.MONDAY, Calendar.FRIDAY, Calendar.SATURDAY),
            webRule.selectedDays
        )

        val kwRule = rules.first { it.id == "sched_kw_3" }
        assertEquals(BlockerType.KEYWORD, kwRule.blockerType)
        assertEquals(AppBlockScheduleRule.RuleType.CHEAT, kwRule.type)
        assertEquals(AppBlockScheduleRule.Recurrence.DAILY, kwRule.recurrence)
        assertEquals(listOf("nsfw", "bet"), kwRule.targetKeywords)
        assertFalse(kwRule.isRuleEnabled)

        val reelsRule = rules.first { it.id == "sched_reels_4" }
        assertEquals(BlockerType.REELS, reelsRule.blockerType)
        assertTrue(reelsRule.isRuleEnabled)

        val focusRule = rules.first { it.id == "sched_focus_5" }
        assertEquals(BlockerType.FOCUS_MODE, focusRule.blockerType)
        assertEquals(setOf(Calendar.TUESDAY, Calendar.THURSDAY), focusRule.selectedDays)
    }

    @Test
    fun `legacy v1 schedule object creates cloud_sync_schedule when enabled and removes it when disabled`() {
        val localRule = AppBlockScheduleRule(
            id = "local_custom_rule",
            title = "Local Custom Rule",
            packageName = "com.twitter.android",
            blockerType = BlockerType.APP,
            targets = listOf("com.twitter.android"),
            startMinute = 60,
            endMinute = 120,
            isEnabled = true
        )
        savedPrefs.saveAppBlockerScheduleRules(mutableListOf(localRule))

        val enableV1Json = """
            {
              "schedules": {
                "enabled": true,
                "start": "08:30",
                "end": "16:45",
                "days": [2, 3, 4, 5, 6]
              }
            }
        """.trimIndent()
        PolicySyncManager.applyPolicyPayload(
            context = context,
            payload = JsonParser.parseString(enableV1Json).asJsonObject,
            mode = PolicySyncManager.ApplyMode.MERGE
        )

        val afterEnable = savedPrefs.loadAppBlockerScheduleRules()
        assertEquals(2, afterEnable.size)
        val syncedV1 = afterEnable.firstOrNull { it.id == "cloud_sync_schedule" }
        assertNotNull(syncedV1)
        assertEquals(8 * 60 + 30, syncedV1!!.startMinute)
        assertEquals(16 * 60 + 45, syncedV1.endMinute)
        assertEquals(setOf(2, 3, 4, 5, 6), syncedV1.selectedDays)
        assertTrue(syncedV1.isRuleEnabled)

        val disableV1Json = """
            {
              "schedules": {
                "enabled": false,
                "start": "08:30",
                "end": "16:45"
              }
            }
        """.trimIndent()
        PolicySyncManager.applyPolicyPayload(
            context = context,
            payload = JsonParser.parseString(disableV1Json).asJsonObject,
            mode = PolicySyncManager.ApplyMode.MERGE
        )

        val afterDisable = savedPrefs.loadAppBlockerScheduleRules()
        assertFalse(
            "Disabled v1 schedule must remove cloud_sync_schedule",
            afterDisable.any { it.id == "cloud_sync_schedule" }
        )
        assertTrue(
            "Unrelated local rule must remain intact in MERGE mode",
            afterDisable.any { it.id == "local_custom_rule" }
        )
    }

    @Test
    fun `cached_policy_payload and last_policy_sync_timestamp are updated on applyPolicyPayload`() {
        assertEquals(0L, savedPrefs.getLastPolicySyncTimestamp())

        val payloadJson = """{"schema_version":2,"blocked_domains":["example.com"]}"""
        val payload = JsonParser.parseString(payloadJson).asJsonObject

        val summary = PolicySyncManager.applyPolicyPayload(context, payload, PolicySyncManager.ApplyMode.MERGE)
        assertTrue(summary.success)
        assertTrue(savedPrefs.getLastPolicySyncTimestamp() > 0L)

        val cached = savedPrefs.getCachedPolicyPayload()
        assertNotNull(cached)
        val parsedCached = JsonParser.parseString(cached).asJsonObject
        assertEquals(2, parsedCached.get("schema_version").asInt)
    }

    @Test
    fun `MERGE preserves local rules while FORCE_REPLACE overwrites local rules and reconciles feature toggles`() {
        savedPrefs.saveBlockedApps(setOf("com.local.one"))
        savedPrefs.saveBlockedWebsites(setOf("local-site.com"))
        savedPrefs.saveBlockedKeywords(setOf("local-keyword"))
        savedPrefs.upsertAppBlockerScheduleRule(
            AppBlockScheduleRule(
                id = "local_sched_1",
                title = "Local Schedule",
                packageName = "com.local.one",
                blockerType = BlockerType.APP,
                targets = listOf("com.local.one"),
                isEnabled = true
            )
        )
        savedPrefs.addAppLaunchLimitRule(
            AppLaunchLimitRule(
                id = "local_limit_1",
                packageName = "com.local.one",
                maxLaunches = 3,
                timePeriod = AppLaunchLimitRule.TimePeriod.DAILY
            )
        )

        // 1. Apply in MERGE mode
        val mergePayload = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "blocked_apps": ["com.remote.two"],
              "blocked_domains": ["remote-site.org"],
              "blocked_keywords": ["remote-keyword"],
              "schedules": [
                {
                  "id": "remote_sched_1",
                  "title": "Remote Schedule",
                  "packageName": "com.remote.two",
                  "blockerType": "APP",
                  "targets": ["com.remote.two"],
                  "startMinute": 60,
                  "endMinute": 180,
                  "isEnabled": true
                }
              ],
              "launch_limits": [
                {
                  "id": "remote_limit_1",
                  "packageName": "com.remote.two",
                  "maxLaunches": 7,
                  "timePeriod": "DAILY"
                }
              ]
            }
            """.trimIndent()
        ).asJsonObject

        PolicySyncManager.applyPolicyPayload(context, mergePayload, PolicySyncManager.ApplyMode.MERGE)

        assertEquals(setOf("com.local.one", "com.remote.two"), savedPrefs.loadBlockedApps())
        assertEquals(setOf("local-site.com", "remote-site.org"), savedPrefs.loadBlockedWebsites())
        assertEquals(setOf("local-keyword", "remote-keyword"), savedPrefs.loadBlockedKeywords())
        assertEquals(2, savedPrefs.loadAppBlockerScheduleRules().size)
        assertEquals(2, savedPrefs.loadAppLaunchLimitRules().size)

        // 2. Apply in FORCE_REPLACE mode where websites and local items were removed in Console
        val replacePayload = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "blocked_apps": ["com.console.enforced"],
              "blocked_domains": [],
              "blocked_keywords": ["strict-kw"],
              "schedules": [],
              "launch_limits": []
            }
            """.trimIndent()
        ).asJsonObject

        val replaceSummary = PolicySyncManager.applyPolicyPayload(
            context,
            replacePayload,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )

        assertTrue(replaceSummary.success)
        assertEquals(PolicySyncManager.ApplyMode.FORCE_REPLACE, replaceSummary.mode)
        assertEquals(setOf("com.console.enforced"), savedPrefs.loadBlockedApps())
        assertTrue(savedPrefs.loadBlockedWebsites().isEmpty())
        assertEquals(setOf("strict-kw"), savedPrefs.loadBlockedKeywords())
        assertTrue(savedPrefs.loadAppBlockerScheduleRules().isEmpty())
        assertTrue(savedPrefs.loadAppLaunchLimitRules().isEmpty())

        assertTrue(savedPrefs.isAppBlockerFeatureEnabled())
        assertFalse("Website blocker must be disabled when remote domains and web schedules are empty", savedPrefs.isWebsiteBlockerEnabled())
        assertTrue(savedPrefs.isKeywordBlockerEnabled())
        assertFalse(savedPrefs.isReelBlockerEnabled())
    }

    @Test
    fun `pre-sync snapshot is saved automatically before FORCE_REPLACE and restores full local state`() {
        savedPrefs.saveAppBlockLists(mutableMapOf("Work Apps" to mutableSetOf("com.slack")))
        savedPrefs.saveBlockedApps(setOf("com.slack", "com.discord"))
        savedPrefs.saveBlockedWebsites(setOf("news.ycombinator.com"))
        savedPrefs.saveBlockedKeywords(setOf("spoilers"))
        savedPrefs.setAppBlockerFeatureEnabled(true)
        savedPrefs.setWebsiteBlockerEnabled(true)
        savedPrefs.setKeywordBlockerEnabled(true)
        savedPrefs.setReelBlockerEnabled(true)
        savedPrefs.setReelBlockerMode(ReelBlocker.MODE_BLOCK_AFTER_DAILY_COUNT)
        savedPrefs.setReelBlockerDailyLimit(45)
        savedPrefs.setReelBlockerYoutubeEnabled(true)
        savedPrefs.setFocusModeStrictness(1)
        savedPrefs.setFocusModeEarlyStopAllowed(false)

        savedPrefs.upsertAppBlockerScheduleRule(
            AppBlockScheduleRule(
                id = "pre_sync_sched",
                title = "Pre Sync Schedule",
                packageName = "com.discord",
                blockerType = BlockerType.APP,
                targets = listOf("com.discord"),
                startMinute = 120,
                endMinute = 240,
                isEnabled = true
            )
        )
        savedPrefs.addAppLaunchLimitRule(
            AppLaunchLimitRule(
                id = "pre_sync_limit",
                packageName = "com.discord",
                maxLaunches = 4,
                timePeriod = AppLaunchLimitRule.TimePeriod.WEEKLY,
                dayOfWeek = Calendar.FRIDAY
            )
        )

        assertFalse(savedPrefs.hasPreSyncRuleSnapshot())

        // Destructive remote FORCE_REPLACE
        val emptyRemotePayload = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "strict_mode": false,
              "blocked_apps": [],
              "blocked_domains": [],
              "blocked_keywords": [],
              "schedules": [],
              "launch_limits": []
            }
            """.trimIndent()
        ).asJsonObject

        PolicySyncManager.applyPolicyPayload(
            context,
            emptyRemotePayload,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )

        assertTrue("Pre-sync snapshot must exist after FORCE_REPLACE", savedPrefs.hasPreSyncRuleSnapshot())
        assertTrue(savedPrefs.getPreSyncRuleSnapshotTimestamp() > 0L)
        assertTrue(savedPrefs.loadBlockedApps().isEmpty())
        assertTrue(savedPrefs.loadBlockedWebsites().isEmpty())
        assertTrue(savedPrefs.loadAppBlockerScheduleRules().isEmpty())

        // Restore pre-sync snapshot
        val restored = PolicySyncManager.restorePreSyncSnapshot(context)
        assertTrue(restored)

        assertEquals(setOf("com.slack", "com.discord"), savedPrefs.loadBlockedApps())
        assertEquals(setOf("com.slack"), savedPrefs.loadAppBlockLists()["Work Apps"])
        assertEquals(setOf("news.ycombinator.com"), savedPrefs.loadBlockedWebsites())
        assertEquals(setOf("spoilers"), savedPrefs.loadBlockedKeywords())
        assertEquals(1, savedPrefs.loadAppBlockerScheduleRules().size)
        assertEquals("pre_sync_sched", savedPrefs.loadAppBlockerScheduleRules().first().id)
        assertEquals(1, savedPrefs.loadAppLaunchLimitRules().size)
        assertEquals(4, savedPrefs.loadAppLaunchLimitRules().first().maxLaunches)
        assertTrue(savedPrefs.isReelBlockerEnabled())
        assertEquals(ReelBlocker.MODE_BLOCK_AFTER_DAILY_COUNT, savedPrefs.getReelBlockerMode())
        assertEquals(45, savedPrefs.getReelBlockerDailyLimit())
        assertTrue(savedPrefs.isReelBlockerYoutubeEnabled())
        assertEquals(1, savedPrefs.getFocusModeStrictness())
        assertFalse(savedPrefs.isFocusModeEarlyStopAllowed())
    }

    @Test
    fun `strict_mode, reel_blocker, launch_limits and exportLocalPolicyPayload round-trip accurately`() {
        val payloadJson = """
            {
              "schema_version": 2,
              "strict_mode": true,
              "allow_unblur": false,
              "blocked_apps": ["com.zhiliaoapp.musically"],
              "named_block_lists": {
                "Social": ["com.instagram.android"]
              },
              "blocked_domains": ["tiktok.com"],
              "blocked_keywords": ["shorts"],
              "blocked_categories": ["adult"],
              "reel_blocker": {
                "enabled": true,
                "mode": 1,
                "daily_limit_minutes": 25,
                "youtube": true,
                "instagram": true,
                "tiktok": false,
                "browser": true
              },
              "focus_mode": {
                "strictness": 1,
                "allow_early_stop": false,
                "always_whitelisted_apps": ["com.google.android.dialer"]
              },
              "schedules": [
                {
                  "id": "roundtrip_sched",
                  "groupId": "grp_1",
                  "title": "Focus Window",
                  "packageName": "all",
                  "blockerType": "APP",
                  "targets": ["com.instagram.android"],
                  "type": "BLOCK",
                  "recurrence": "WEEKLY",
                  "startMinute": 600,
                  "endMinute": 900,
                  "selectedDays": [2, 4, 6],
                  "isEnabled": true
                }
              ],
              "launch_limits": [
                {
                  "id": "roundtrip_limit",
                  "packageName": "com.instagram.android",
                  "maxLaunches": 5,
                  "timePeriod": "WEEKLY",
                  "dayOfWeek": 2,
                  "isEnabled": true
                }
              ]
            }
        """.trimIndent()

        PolicySyncManager.applyPolicyPayload(
            context,
            JsonParser.parseString(payloadJson).asJsonObject,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )

        assertEquals(1, savedPrefs.getFocusModeStrictness())
        assertFalse(savedPrefs.isFocusModeEarlyStopAllowed())
        assertTrue(savedPrefs.isKeywordBlockerAdultPackEnabled())
        assertTrue(savedPrefs.isReelBlockerEnabled())
        assertEquals(1, savedPrefs.getReelBlockerMode())
        assertEquals(25, savedPrefs.getReelBlockerDailyLimit())
        assertTrue(savedPrefs.isReelBlockerYoutubeEnabled())
        assertTrue(savedPrefs.isReelBlockerInstagramEnabled())
        assertFalse(savedPrefs.isReelBlockerTiktokEnabled())
        assertTrue(savedPrefs.isReelBlockerBrowserEnabled())

        val exported = PolicySyncManager.exportLocalPolicyPayload(context)
        assertEquals(2, exported.get("schema_version").asInt)
        assertTrue(exported.get("strict_mode").asBoolean)

        // Apply exported payload to a brand-new context and verify parity
        val freshStore = mutableMapOf<String, InMemorySharedPreferences>()
        val freshContext = createTestContext(freshStore, mutableListOf())
        val freshPrefs = SavedPreferencesLoader(freshContext)

        PolicySyncManager.applyPolicyPayload(
            freshContext,
            exported,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )

        assertEquals(savedPrefs.loadBlockedApps(), freshPrefs.loadBlockedApps())
        assertEquals(savedPrefs.loadBlockedWebsites(), freshPrefs.loadBlockedWebsites())
        assertEquals(savedPrefs.loadBlockedKeywords(), freshPrefs.loadBlockedKeywords())
        assertEquals(savedPrefs.getFocusModeStrictness(), freshPrefs.getFocusModeStrictness())
        assertEquals(savedPrefs.isFocusModeEarlyStopAllowed(), freshPrefs.isFocusModeEarlyStopAllowed())
        assertEquals(savedPrefs.getReelBlockerDailyLimit(), freshPrefs.getReelBlockerDailyLimit())
        assertEquals(savedPrefs.loadAppBlockerScheduleRules().size, freshPrefs.loadAppBlockerScheduleRules().size)
        assertEquals(savedPrefs.loadAppLaunchLimitRules().size, freshPrefs.loadAppLaunchLimitRules().size)
    }

    @Test
    fun testStandaloneModePersistenceAndSwitching() {
        // Initial state before onboarding choice
        assertTrue(savedPrefs.isStandaloneMode())
        assertFalse(savedPrefs.isAccountModeChosen())
        assertEquals("OFFLINE_STANDALONE", savedPrefs.getAccountSetupChoice())

        // Set standalone mode
        savedPrefs.setStandaloneMode()
        assertTrue(savedPrefs.isStandaloneMode())
        assertTrue(savedPrefs.isAccountModeChosen())
        assertEquals("OFFLINE_STANDALONE", savedPrefs.getAccountSetupChoice())
        assertFalse(savedPrefs.isPersonalSyncEnabled())
        assertFalse(savedPrefs.isConsoleManaged())

        // Enable personal cloud sync
        savedPrefs.setPersonalSyncEnabled(true)
        assertTrue(savedPrefs.isPersonalSyncEnabled())
        assertFalse(savedPrefs.isStandaloneMode())
        assertEquals("CLOUD_SYNC", savedPrefs.getAccountSetupChoice())

        // Enable console managed mode
        savedPrefs.setConsoleManaged(true, deviceId = "test_dev_01", ownerId = "test_owner_01")
        assertTrue(savedPrefs.isConsoleManaged())
        assertFalse(savedPrefs.isStandaloneMode())
        assertEquals("CONSOLE_MANAGED", savedPrefs.getAccountSetupChoice())

        // Switch back to standalone mode
        savedPrefs.setStandaloneMode()
        assertTrue(savedPrefs.isStandaloneMode())
        assertEquals("OFFLINE_STANDALONE", savedPrefs.getAccountSetupChoice())
        assertFalse(savedPrefs.isPersonalSyncEnabled())
        assertFalse(savedPrefs.isConsoleManaged())
    }

    @Test
    fun testPolicySyncManagerNetworkGateInStandaloneMode() = runBlocking {
        savedPrefs.setStandaloneMode()
        assertTrue(savedPrefs.isStandaloneMode())

        val mergeSummary = PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
        assertFalse("syncNow must fail in standalone mode", mergeSummary.success)
        assertEquals("Offline Standalone Mode is active. Enable Cloud Sync or pair a device first.", mergeSummary.message)

        val forceSummary = PolicySyncManager.forcePullAndApply(context, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        assertFalse("forcePullAndApply must fail in standalone mode", forceSummary.success)
        assertEquals("Offline Standalone Mode is active. Enable Cloud Sync or pair a device first.", forceSummary.message)

        val pushResult = PolicySyncManager.pushLocalPolicyToCloud(context)
        assertFalse("pushLocalPolicyToCloud must return false in standalone mode", pushResult)
    }

    @Test
    fun testRealtimeClientDisconnectAllInStandaloneMode() {
        val client = RealtimeClient(
            userId = "unit_test_user",
            accessToken = "unit_test_token",
            onChange = {},
            anonKey = "unit_test_anon_key"
        )
        client.start()
        assertTrue("RealtimeClient instance must register as active", RealtimeClient.getActiveClientCount() > 0)

        RealtimeClient.disconnectAll()
        assertEquals("disconnectAll must clear all active RealtimeClient instances", 0, RealtimeClient.getActiveClientCount())
    }

    @Test
    fun testOfflineLicenseValidatorOperatesInStandaloneMode() {
        savedPrefs.setStandaloneMode()
        assertTrue(savedPrefs.isStandaloneMode())

        val email = "standalone-supporter@alhaq.org"
        val expires = System.currentTimeMillis() + 86400000L
        val type = "lifetime"
        val payload = LicensePayload(email = email, type = type, expires = expires, version = 1)

        val licenseKey = generateLicenseKeyForTest(payload)
        val verified = LicenseValidator.verifyLicense(licenseKey)

        assertNotNull("Offline ECDSA license verification must succeed without network", verified)
        assertEquals(email, verified?.email)
        assertEquals(type, verified?.type)
        assertEquals(expires, verified?.expires)
    }

    @Test
    fun testMasterPinSerializationInExportAndApplicationInSync() {
        savedPrefs.setPinSecurityEnabled(true)
        savedPrefs.setPinCode("v3\$10000\$saltsaltsalt\$hashhashhash")

        val exported = PolicySyncManager.exportLocalPolicyPayload(context)
        assertTrue("masterPinEnabled must be true", exported.get("masterPinEnabled").asBoolean)
        assertTrue("master_pin_enabled must be true", exported.get("master_pin_enabled").asBoolean)
        assertEquals("v3\$10000\$saltsaltsalt\$hashhashhash", exported.get("masterPinHash").asString)

        // Remote applies updated PIN
        val remoteJson = """
            {
              "schema_version": 2,
              "masterPinEnabled": true,
              "masterPinHash": "v3${'$'}10000${'$'}newsalt${'$'}newhash"
            }
        """.trimIndent()
        val remotePayload = JsonParser.parseString(remoteJson).asJsonObject
        val summary = PolicySyncManager.applyPolicyPayload(context, remotePayload, PolicySyncManager.ApplyMode.MERGE)
        assertTrue(summary.success)
        assertTrue(savedPrefs.isPinSecurityEnabled())
        assertEquals("v3\$10000\$newsalt\$newhash", savedPrefs.getPinCode())

        // Remote disables PIN in FORCE_REPLACE
        val disabledJson = """
            {
              "schema_version": 2,
              "masterPinEnabled": false,
              "masterPinHash": null
            }
        """.trimIndent()
        val disabledPayload = JsonParser.parseString(disabledJson).asJsonObject
        val forceSummary = PolicySyncManager.applyPolicyPayload(context, disabledPayload, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        assertTrue(forceSummary.success)
        assertFalse(savedPrefs.isPinSecurityEnabled())
        assertEquals("", savedPrefs.getPinCode())
    }

    @Test
    fun testFiveDeviceQuotaConstantsAndErrorCodes() {
        assertEquals(2, PolicySyncManager.MAX_PAIRED_DEVICES)
        assertEquals(10, PolicySyncManager.MAX_PAIRED_DEVICES_PRO)
        assertEquals(2, PolicySyncManager.getMaxDevicesForPlan(false))
        assertEquals(10, PolicySyncManager.getMaxDevicesForPlan(true))
        assertEquals("ERR_DEVICE_LIMIT_REACHED", PolicySyncManager.ERR_DEVICE_LIMIT_REACHED)
    }

    @Test
    fun testStandaloneModeGatesRemotePolicyPull() = runBlocking {
        savedPrefs.setStandaloneMode()
        assertTrue(savedPrefs.isStandaloneMode())

        val summary = PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
        assertFalse(summary.success)
        assertTrue(summary.message.contains("Offline Standalone Mode is active"))
    }

    @Test
    fun testSyncedMasterPinEnablesAppAndBypassLocksMirrorsAntiUninstallAndVerifies() {
        val realHash = com.alhaq.amnishield.utils.PasswordHasher.hash("847291")
        val remoteJson = """
            {
              "schema_version": 2,
              "masterPinEnabled": true,
              "masterPinHash": "$realHash"
            }
        """.trimIndent()
        val remotePayload = JsonParser.parseString(remoteJson).asJsonObject
        val summary = PolicySyncManager.applyPolicyPayload(context, remotePayload, PolicySyncManager.ApplyMode.MERGE)

        assertTrue(summary.success)
        assertTrue(savedPrefs.isPinSecurityEnabled())
        assertTrue(savedPrefs.isAppLockEnabled())
        assertTrue(savedPrefs.isBypassPinLockEnabled())
        assertEquals(realHash, savedPrefs.getPinCode())
        assertEquals(
            realHash,
            context.getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).getString("password", "")
        )
        assertTrue("Master PIN verification must succeed for 6-digit v3 hash", savedPrefs.verifyMasterPin("847291"))
        assertFalse("Wrong Master PIN must be rejected", savedPrefs.verifyMasterPin("000000"))

        // FORCE_REPLACE with masterPinEnabled=false clears all lock flags and anti_uninstall password
        val disableJson = """
            {
              "schema_version": 2,
              "masterPinEnabled": false,
              "masterPinHash": null
            }
        """.trimIndent()
        val disableSummary = PolicySyncManager.applyPolicyPayload(
            context,
            JsonParser.parseString(disableJson).asJsonObject,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )
        assertTrue(disableSummary.success)
        assertFalse(savedPrefs.isPinSecurityEnabled())
        assertFalse(savedPrefs.isAppLockEnabled())
        assertFalse(savedPrefs.isBypassPinLockEnabled())
        assertEquals("", savedPrefs.getPinCode())
        assertEquals(
            "",
            context.getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).getString("password", "")
        )
    }

    @Test
    fun testPairedPersonalSyncSetsModePersonalSync() {
        savedPrefs.setPairedPersonalSync("dev-123", "owner-456")
        assertEquals(SavedPreferencesLoader.MODE_CLOUD_SYNC, savedPrefs.getDeviceOperationMode())
        assertEquals("dev-123", savedPrefs.getPairedDeviceId())
        assertEquals("owner-456", savedPrefs.getPairedOwnerId())
        assertTrue(savedPrefs.isPersonalSyncEnabled())
    }

    @Test
    fun testLegacyPersonalSyncChoiceMigratesToCloudConnectedUnsupervised() {
        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit()
            .putBoolean("personal_cloud_sync_enabled", true)
            .putString("account_setup_choice", "PERSONAL_SYNC")
            .putBoolean("is_console_managed", false)
            .commit()

        assertEquals(SavedPreferencesLoader.MODE_CLOUD_SYNC, savedPrefs.getDeviceOperationMode())
        assertFalse(savedPrefs.isStandaloneMode())
        assertFalse(savedPrefs.isConsoleManaged())
    }

    @Test
    fun `v2_1 payload round-trips UnifiedBlockRule, AlwaysOnShieldsConfig, and ScreenTimeLimitRule with SQLite projection`() {
        val unified = UnifiedBlockRule(
            id = "unified_focus_1",
            name = "Deep Work Block",
            appTargets = mapOf("com.instagram.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
            blockedDomains = listOf("reddit.com"),
            blockedKeywords = listOf("doomscroll"),
            screenTimeLimits = listOf(ScreenTimeLimitTrigger(id = "stl_1", period = LimitPeriod.DAILY, maxMinutes = 30)),
            rulePasswordHash = "local-secret-hash",
            rulePasswordSalt = "local-secret-salt"
        )
        savedPrefs.saveUnifiedBlockRules(listOf(unified), syncToEngines = false)

        val shields = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                blockYoutubeShorts = true,
                blockInstagramReels = true,
                limitMode = ReelsLimitMode.LIMIT_BY_COUNT,
                dailyReelLimit = 15,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    delaySeconds = 45,
                    customPinHash = "secret-shield-hash",
                    customPinSalt = "secret-shield-salt"
                )
            ),
            website = WebsiteGuardConfig(
                enabled = true,
                customDomains = listOf("news.example.com"),
                blockIncognitoMode = true
            ),
            keyword = KeywordGuardConfig(
                enabled = true,
                customKeywords = listOf("casino"),
                wholeWordOnly = false
            )
        )
        savedPrefs.saveAlwaysOnShieldsConfig(shields, syncToEngines = false)

        val standaloneLimit = ScreenTimeLimitRule(
            id = "standalone_limit_yt",
            packageName = "com.google.android.youtube",
            maxLaunches = 0,
            timePeriod = "DAILY",
            limitMinutes = 45,
            isEnabled = true
        )
        AmniShieldRuleDatabase.getInstance(context).upsertScreenTimeLimitRules(listOf(standaloneLimit))

        val exported = PolicySyncManager.exportLocalPolicyPayload(context)
        assertEquals(2, exported.get("schema_version").asInt)
        assertEquals(1, exported.get("schema_minor").asInt)
        assertEquals("2.1", exported.get("payload_version").asString)

        // Verify local per-rule and shield custom PIN secrets are stripped on export
        val exportedUnified = exported.getAsJsonArray("unified_rules")[0].asJsonObject
        assertFalse("Exported unified rule must not leak rulePasswordHash", exportedUnified.has("rulePasswordHash"))
        val exportedReelsLock = exported.getAsJsonObject("always_on_shields")
            .getAsJsonObject("reels")
            .getAsJsonObject("lockConfig")
        assertFalse("Exported shield lock must not leak customPinHash", exportedReelsLock.has("customPinHash"))

        // Import into a fresh target device context
        val targetStore = mutableMapOf<String, InMemorySharedPreferences>()
        val targetBroadcasts = mutableListOf<String>()
        val targetContext = createTestContext(targetStore, targetBroadcasts)
        val targetPrefs = SavedPreferencesLoader(targetContext)
        PolicySyncManager.broadcastListenerForTesting = { action -> targetBroadcasts.add(action) }

        val summary = PolicySyncManager.applyPolicyPayload(
            targetContext,
            exported,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )
        assertTrue(summary.success)
        assertEquals(1, summary.unifiedRulesCount)
        assertTrue(summary.screenTimeLimitsCount >= 1)

        val importedUnified = targetPrefs.loadUnifiedBlockRules()
        assertEquals(1, importedUnified.size)
        assertEquals("unified_focus_1", importedUnified[0].id)
        assertEquals("Deep Work Block", importedUnified[0].name)
        assertEquals(listOf("reddit.com"), importedUnified[0].blockedDomains)

        val importedShields = targetPrefs.loadAlwaysOnShieldsConfig()
        assertTrue(importedShields.reels.enabled)
        assertEquals(ReelsLimitMode.LIMIT_BY_COUNT, importedShields.reels.limitMode)
        assertEquals(15, importedShields.reels.dailyReelLimit)
        assertTrue(importedShields.website.blockIncognitoMode)
        assertEquals(listOf("news.example.com"), importedShields.website.customDomains)
        assertFalse(importedShields.keyword.wholeWordOnly)

        val db = AmniShieldRuleDatabase.getInstance(targetContext)
        assertTrue(
            "SQLite StateFlow must reflect projected UnifiedBlockRule",
            db.appBlockRulesFlow.value.any { it.groupId == "unified_focus_1" && it.packageName == "com.instagram.android" }
        )
        assertTrue(
            "SQLite StateFlow must reflect synced ScreenTimeLimitRule",
            db.screenTimeLimitRulesFlow.value.any { it.id == "standalone_limit_yt" && it.limitMinutes == 45 }
        )
        assertTrue(
            "Applying AlwaysOnShieldsConfig must broadcast INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS",
            targetBroadcasts.contains(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS)
        )
    }

    @Test
    fun `offline FORCE_REPLACE fails closed without overwriting local rules from stale cache`() = runBlocking {
        savedPrefs.setPairedPersonalSync("dev-1", "owner-1")
        savedPrefs.saveBlockedApps(setOf("com.local.protected"))
        savedPrefs.saveBlockedWebsites(setOf("keep-me.com"))
        // Seed a stale cached payload that would wipe local rules if incorrectly used offline
        savedPrefs.saveCachedPolicyPayload("""{"schema_version":2,"blocked_apps":[],"blocked_domains":[]}""")

        PolicySyncManager.remotePolicyFetcherForTesting = { _, _ -> null }

        val forceResult = PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        assertFalse("Offline FORCE_REPLACE must fail closed", forceResult.success)
        assertEquals(setOf("com.local.protected"), savedPrefs.loadBlockedApps())
        assertEquals(setOf("keep-me.com"), savedPrefs.loadBlockedWebsites())

        // MERGE mode still falls back to cached payload gracefully when offline
        val mergeResult = PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
        assertTrue("Offline MERGE may fall back to cached payload", mergeResult.success)
        assertEquals(setOf("com.local.protected"), savedPrefs.loadBlockedApps())
    }

    @Test
    fun `resolveActiveSession skips refresh when token is valid and executes single refresh under mutex when expiring`() = runBlocking {
        val fakeKeyStore = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        val baseNow = 1_700_000_000_000L
        fakeKeyStore.saveSession(
            SupabaseRest.Session(
                accessToken = "valid_access_token",
                refreshToken = "refresh_tok_1",
                userId = "user-uuid-1",
                email = "test@amnishield.com",
                expiresAt = baseNow + 300_000L // 5 minutes remaining
            )
        )

        val refreshCount = AtomicInteger(0)
        PolicySyncManager.keyStoreProviderForTesting = { fakeKeyStore }
        PolicySyncManager.clockProviderForTesting = { baseNow }
        PolicySyncManager.sessionRefresherForTesting = { rt ->
            refreshCount.incrementAndGet()
            SupabaseRest.Session(
                accessToken = "refreshed_access_${refreshCount.get()}",
                refreshToken = "refreshed_rt_${refreshCount.get()}",
                userId = "user-uuid-1",
                email = "test@amnishield.com",
                expiresAt = baseNow + 3_600_000L
            )
        }

        // Token still has 5m left (> 60s lead time): must NOT call refresh
        val active1 = PolicySyncManager.resolveActiveSession(context)
        assertNotNull(active1)
        assertEquals("valid_access_token", active1!!.accessToken)
        assertEquals(0, refreshCount.get())

        // Advance clock to within 30s of expiry and fire concurrent resolve calls
        PolicySyncManager.clockProviderForTesting = { baseNow + 270_000L }
        val results = (1..4).map {
            async { PolicySyncManager.resolveActiveSession(context) }
        }.awaitAll()

        assertEquals("Mutex must serialize refresh so refresh token rotates exactly once", 1, refreshCount.get())
        results.forEach { s ->
            assertNotNull(s)
            assertEquals("refreshed_access_1", s!!.accessToken)
        }
        assertEquals("refreshed_rt_1", fakeKeyStore.refreshToken)
    }

    @Test
    fun `PreSyncRuleSnapshot preserves and restores Master PIN, UnifiedBlockRule, and AlwaysOnShieldsConfig`() {
        val pinHash = PasswordHasher.hash("135790")
        savedPrefs.setPinSecurityEnabled(true)
        savedPrefs.setPinCode(pinHash)
        savedPrefs.setAppLockEnabled(true)
        savedPrefs.setBypassPinLockEnabled(true)
        savedPrefs.saveUnifiedBlockRules(
            listOf(UnifiedBlockRule(id = "snap_unified", name = "Snapshot Rule", blockedDomains = listOf("snap.org"))),
            syncToEngines = false
        )
        savedPrefs.saveAlwaysOnShieldsConfig(
            AlwaysOnShieldsConfig(reels = ReelsGuardConfig(enabled = true, dailyReelLimit = 10)),
            syncToEngines = false
        )

        // Trigger FORCE_REPLACE that disables PIN and clears unified rules
        val wipePayload = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "masterPinEnabled": false,
              "masterPinHash": null,
              "unified_rules": [],
              "always_on_shields": { "reels": { "enabled": false, "dailyReelLimit": 50 } }
            }
            """.trimIndent()
        ).asJsonObject
        PolicySyncManager.applyPolicyPayload(context, wipePayload, PolicySyncManager.ApplyMode.FORCE_REPLACE)

        assertFalse(savedPrefs.isPinSecurityEnabled())
        assertTrue(savedPrefs.loadUnifiedBlockRules().isEmpty())
        assertFalse(savedPrefs.loadAlwaysOnShieldsConfig().reels.enabled)

        assertTrue(PolicySyncManager.restorePreSyncSnapshot(context))
        assertTrue(savedPrefs.isPinSecurityEnabled())
        assertEquals(pinHash, savedPrefs.getPinCode())
        assertTrue(savedPrefs.isAppLockEnabled())
        assertTrue(savedPrefs.isBypassPinLockEnabled())
        assertTrue(savedPrefs.verifyMasterPin("135790"))
        assertEquals(1, savedPrefs.loadUnifiedBlockRules().size)
        assertEquals("snap_unified", savedPrefs.loadUnifiedBlockRules()[0].id)
        assertTrue(savedPrefs.loadAlwaysOnShieldsConfig().reels.enabled)
        assertEquals(10, savedPrefs.loadAlwaysOnShieldsConfig().reels.dailyReelLimit)
    }

    @Test
    fun `PasswordHasher rejects zero iterations, huge DoS iterations, and empty decoded hash`() {
        assertFalse("Zero iterations must be rejected", PasswordHasher.verify("1234", "v3\$0\$AAAA\$AAAA"))
        assertFalse("Negative iterations must be rejected", PasswordHasher.verify("1234", "v3\$-5\$AAAA\$AAAA"))
        assertFalse("Empty salt/hash must be rejected", PasswordHasher.verify("1234", "v3\$100000\$\$"))
        assertFalse("Malformed huge iteration count must not match bogus hash", PasswordHasher.verify("1234", "v3\$999999999\$AAAAAAAAAAAAAAAAAAAAAA==\$AAAA"))
        val valid = PasswordHasher.hash("654321")
        assertTrue(PasswordHasher.verify("654321", valid))
        assertFalse(PasswordHasher.verify("000000", valid))
    }

    @Test
    fun `SyncCryptoEngine wraps DEK and encrypts sync records with AAD and tamper detection`() {
        val salt = SyncCryptoEngine.generateSalt()
        val dek = SyncCryptoEngine.generateDek()
        val kek = SyncCryptoEngine.deriveKek("correct-horse-battery-staple", salt, SyncCryptoEngine.MIN_KDF_ITERATIONS)

        val wrapped = SyncCryptoEngine.wrapDek(dek, kek, "user-42")
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(wrapped))
        val unwrapped = SyncCryptoEngine.unwrapDek(wrapped, kek, "user-42")
        assertArrayEquals(dek, unwrapped)

        // Wrong userId AAD must fail authentication
        try {
            SyncCryptoEngine.unwrapDek(wrapped, kek, "user-99")
            fail("Expected GeneralSecurityException for wrong vault AAD")
        } catch (_: GeneralSecurityException) {
            // expected
        }

        val plaintext = """{"schema_version":2,"blocked_domains":["distraction.example"]}"""
        val envelope = SyncCryptoEngine.encryptRecord(plaintext, dek, "user-42", "default")
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(envelope))
        assertFalse(envelope.contains("distraction.example"))
        assertEquals(plaintext, SyncCryptoEngine.decryptRecord(envelope, dek, "user-42", "default"))

        // Tampered recordKey AAD must fail authentication
        try {
            SyncCryptoEngine.decryptRecord(envelope, dek, "user-42", "other_key")
            fail("Expected GeneralSecurityException for wrong record AAD")
        } catch (_: GeneralSecurityException) {
            // expected
        }

        // Tampered ciphertext byte must fail authentication
        val parts = envelope.split(":")
        val ctBytes = SyncCryptoEngine.decodeBase64(parts[2])
        ctBytes[0] = (ctBytes[0].toInt() xor 0xFF).toByte()
        val tampered = "${parts[0]}:${parts[1]}:${SyncCryptoEngine.encodeBase64(ctBytes)}"
        try {
            SyncCryptoEngine.decryptRecord(tampered, dek, "user-42", "default")
            fail("Expected GeneralSecurityException for tampered ciphertext")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    @Test
    fun `applyPolicyPayload FORCE_REPLACE with unified_rules and always_on_shields enables blockers and reports unified count`() {
        val unifiedOnlyPayload = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "schema_minor": 1,
              "payload_version": "2.1",
              "blocked_apps": [],
              "blocked_domains": [],
              "blocked_keywords": [],
              "schedules": [],
              "unified_rules": [
                {
                  "id": "rule_study_1",
                  "name": "Study Guard",
                  "status": "ACTIVE",
                  "appTargets": { "com.instagram.android": "BLOCK_ENTIRE_APP" },
                  "blockedDomains": ["reddit.com"],
                  "blockedKeywords": ["spoiler"]
                }
              ],
              "always_on_shields": {
                "reels": { "enabled": true, "blockYoutubeShorts": true },
                "website": { "enabled": true, "customDomains": ["tiktok.com"] },
                "keyword": { "enabled": true, "customKeywords": ["casino"] }
              }
            }
            """.trimIndent()
        ).asJsonObject

        val summary = PolicySyncManager.applyPolicyPayload(
            context,
            unifiedOnlyPayload,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )

        assertTrue(summary.success)
        assertEquals(1, summary.unifiedRulesCount)
        assertTrue(summary.message.contains("1 all-in-one"))
        assertTrue(savedPrefs.isAppBlockerFeatureEnabled())
        assertTrue(savedPrefs.isWebsiteBlockerEnabled())
        assertTrue(savedPrefs.isKeywordBlockerEnabled())
        assertTrue(savedPrefs.isReelBlockerEnabled())
    }

    private fun generateLicenseKeyForTest(payload: LicensePayload): String {
        val privateKeyBase64 = "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCADPX9tuEQ27m1lup+nj/tar6XV7sqbp3IHCWE/7Yh1qQ=="
        val gson = Gson()
        val payloadJson = gson.toJson(payload)
        val payloadBase64 = Base64.getEncoder().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))

        val sig = Signature.getInstance("SHA256withECDSA")
        val privateKeyBytes = Base64.getDecoder().decode(privateKeyBase64)
        val keySpec = PKCS8EncodedKeySpec(privateKeyBytes)
        val keyFactory = KeyFactory.getInstance("EC")
        val privateKey = keyFactory.generatePrivate(keySpec)

        sig.initSign(privateKey)
        sig.update(Base64.getDecoder().decode(payloadBase64))
        val signatureBytes = sig.sign()
        val signatureBase64 = Base64.getEncoder().encodeToString(signatureBytes)

        return "$payloadBase64.$signatureBase64"
    }
}
