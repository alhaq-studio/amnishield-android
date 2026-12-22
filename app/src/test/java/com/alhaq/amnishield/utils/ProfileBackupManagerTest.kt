package com.alhaq.amnishield.utils

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.blockers.ReelBlocker
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.AppLaunchLimitRule
import com.alhaq.amnishield.data.blockers.BlockInterceptionStyle
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.KeywordGuardConfig
import com.alhaq.amnishield.data.blockers.PauseOptionConfig
import com.alhaq.amnishield.data.blockers.PauseOptionType
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.ShortformInterceptionStyle
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WebsiteGuardConfig
import com.alhaq.amnishield.data.blockers.WeeklyScheduleTrigger
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.data.db.ScreenTimeLimitRule
import com.alhaq.amnishield.security.AuthType
import com.alhaq.amnishield.ui.activity.MainActivity
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ProfileBackupManagerTest {

    private lateinit var prefsMap: ConcurrentHashMap<String, InMemorySharedPreferences>
    private var broadcastCount: Int = 0
    private lateinit var fakeContext: Context
    private lateinit var loader: SavedPreferencesLoader

    @Before
    fun setUp() {
        AmniShieldRuleDatabase.clearInstances()
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        prefsMap = ConcurrentHashMap()
        broadcastCount = 0
        fakeContext = object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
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
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()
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

        // Export JSON v4 full snapshot
        val exportedJson = ProfileBackupManager.buildBackupJson(fakeContext)
        assertTrue(exportedJson.contains("\"schema_version\": 4"))
        assertTrue(exportedJson.contains("\"backup_scope\": \"all\""))
        assertTrue(exportedJson.contains("Habib Guardian"))
        assertTrue(exportedJson.contains("habib@alhaq.uk"))
        assertTrue(exportedJson.contains("Morning Deep Work"))

        // Wipe local storage to simulate fresh device restore
        prefsMap.clear()
        broadcastCount = 0
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()
        AmniShieldRuleDatabase.clearInstances()
        SavedPreferencesLoader.invalidateScheduleRulesCache()

        // Restore into wiped storage
        val result = ProfileBackupManager.restoreBackupFromJson(fakeContext, exportedJson)

        assertTrue("Expected restore success, got: ${result.errorMessage}", result.success)
        assertEquals(4, result.schemaVersion)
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

    @Test
    fun backupAllScope_roundTripsCustomizationsSchedulesLimitsStatsStreaksAndRichUnifiedRules() = runBlocking {
        // 1. Rich profile & theme customizations
        loader.setProfileName("Full Backup Guardian")
        loader.setProfileEmail("full@alhaq.uk", verified = true)
        loader.setProfileBio("Full fidelity snapshot test")
        loader.setProfileGoalMinutes(240)
        ThemeUtils.setAppTheme(fakeContext, ThemeUtils.THEME_SUNSET)
        loader.setAdaptiveShellEnabled(true)
        loader.setPinResetCooldownMinutes(10)
        loader.setEmergencyAccessCooldownMinutes(15)
        loader.setAppLockEnabled(true)
        loader.setAppLockMode(SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN)
        loader.setFocusModeStrictness(2)
        loader.setFocusModeEarlyStopAllowed(false)
        loader.saveQuickFocusDurationPresets(25, 50, 90)
        loader.saveFocusModeSelectedApps(listOf("com.reddit.frontpage"))
        loader.saveAlwaysWhitelistedApps(listOf("com.android.dialer"))
        loader.setFocusModeInterceptionStyle("DIALOG")
        loader.saveAppBlockerWarningInfo(MainActivity.WarningData(message = "Stay focused!", proceedDelayInSecs = 20))
        loader.setAppBlockerWarningStyle("CUSTOM")
        loader.setWebsiteBlockerWarningStyle("BANNER")
        loader.setKeywordBlockerFeedbackMode("NOTIFY")
        fakeContext.getSharedPreferences("keyword_blocker_configs", Context.MODE_PRIVATE).edit()
            .putBoolean("whole_word_only", false)
            .putBoolean("search_all_text_fields", true)
            .apply()
        loader.setReelBlockerMode(ReelBlocker.MODE_BLOCK_AFTER_DAILY_COUNT)
        loader.setReelBlockerDailyLimit(45)
        loader.setReelBlockerBlockResponseMode(ReelBlocker.BlockResponseMode.MINDFUL_PAUSE)
        loader.setReelBlockerYoutubeEnabled(true)
        loader.setReelBlockerInstagramEnabled(true)
        loader.setReelsOverlayCounterEnabled(false)
        loader.setAmniSpaceFocusLauncherEnabled(true)
        loader.setAmniSpaceBreathingDurationSeconds(12)
        loader.setBreathingWidgetDurationMinutes(5)

        // 2. Multi-feature UnifiedBlockRule + AlwaysOnShields + Schedules + Launch/ScreenTime Limits + Named Lists
        val richRule = UnifiedBlockRule(
            id = "unified_multi_1",
            name = "Deep Focus Suite",
            status = BlockRuleStatus.ACTIVE,
            appTargets = mapOf(
                "com.instagram.android" to AppInterceptionLevel.BLOCK_SHORTFORM_ONLY,
                "com.zhiliaoapp.musically" to AppInterceptionLevel.BLOCK_ENTIRE_APP
            ),
            blockedDomains = listOf("youtube.com", "tiktok.com"),
            blockedKeywords = listOf("spoilers", "gossip"),
            includeInBrowserShortform = true,
            weeklySchedules = listOf(
                WeeklyScheduleTrigger(
                    id = "sched_trig_1",
                    daysOfWeek = setOf(Calendar.MONDAY, Calendar.WEDNESDAY, Calendar.FRIDAY),
                    startTimeMinutes = 9 * 60,
                    endTimeMinutes = 17 * 60
                )
            ),
            pauseOption = PauseOptionConfig(type = PauseOptionType.DELAY, delaySeconds = 60),
            interceptionStyle = BlockInterceptionStyle.MINDFUL_BREATHING_PAUSE,
            shortformInterceptionStyle = ShortformInterceptionStyle.MINDFUL_BREATHING_PAUSE,
            customWarningMessage = "Return to your goals"
        )
        loader.saveUnifiedBlockRules(listOf(richRule), syncToEngines = false)

        loader.saveAppBlockLists(
            mutableMapOf("Social Pack" to mutableSetOf("com.facebook.katana"))
        )
        loader.saveBlockedApps(setOf("com.facebook.katana", "com.snapchat.android"))
        val schedRule = AppBlockScheduleRule(
            id = "standalone_sched_1",
            title = "Evening Wind Down",
            packageName = "com.twitter.android",
            startMinute = 21 * 60,
            endMinute = 23 * 60,
            selectedDays = setOf(Calendar.MONDAY, Calendar.TUESDAY)
        )
        loader.saveAppBlockerScheduleRules(mutableListOf(schedRule))

        val launchRule = AppLaunchLimitRule(
            id = "launch_limit_1",
            packageName = "com.reddit.frontpage",
            maxLaunches = 3,
            timePeriod = AppLaunchLimitRule.TimePeriod.DAILY
        )
        loader.saveAppLaunchLimitRules(listOf(launchRule))

        val screenTimeRule = ScreenTimeLimitRule(
            id = "screen_time_1",
            packageName = "com.google.android.youtube",
            maxLaunches = 0,
            timePeriod = "DAILY",
            limitMinutes = 25
        )
        AmniShieldRuleDatabase.getInstance(fakeContext).syncScreenTimeLimitRules(listOf(screenTimeRule))

        // 3. Stats, Streaks, Blocking Events, Focus Sessions & Reels Metrics
        val statsDate = LocalDate.now()
        val statsMgr = BlockingStatsManager.getInstance(fakeContext)
        statsMgr.recordAppBlock("com.snapchat.android", "Blocked app launch")
        statsMgr.recordKeywordBlock("spoilers", "com.android.chrome")
        val sessionStart = Calendar.getInstance().apply {
            set(Calendar.YEAR, statsDate.year)
            set(Calendar.MONTH, statsDate.monthValue - 1)
            set(Calendar.DAY_OF_MONTH, statsDate.dayOfMonth)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        statsMgr.recordFocusSession(sessionStart, sessionStart + 30 * 60_000L)
        fakeContext.getSharedPreferences("streak_prefs", Context.MODE_PRIVATE)
            .edit()
            .putInt("current_streak", 9)
            .apply()

        val reelsMgr = ReelsStatsManager.getInstance(fakeContext)
        reelsMgr.recordReelScroll("com.instagram.android")
        reelsMgr.recordReelWatchTime("com.instagram.android", 95L)
        loader.recordWebsiteUsage("news.ycombinator.com", 42_000L)

        // Export ALL backup
        val json = ProfileBackupManager.buildBackupJson(fakeContext, ProfileBackupManager.BackupScope.ALL)

        // Wipe clean and restore onto clean device
        prefsMap.clear()
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()
        AmniShieldRuleDatabase.clearInstances()
        SavedPreferencesLoader.invalidateScheduleRulesCache()

        val result = ProfileBackupManager.restoreBackupFromJson(fakeContext, json)
        assertTrue(result.success)
        assertEquals(ProfileBackupManager.BackupScope.ALL, result.restoredScope)
        assertEquals(1, result.restoredScheduleCount)
        assertTrue(result.restoredStatsDays >= 1)

        // Verify Theme & Customizations
        assertEquals(ThemeUtils.THEME_SUNSET, ThemeUtils.getSelectedThemePref(fakeContext))
        assertTrue(loader.isAdaptiveShellEnabled())
        assertEquals(10, loader.getPinResetCooldownMinutes())
        assertEquals(15, loader.getEmergencyAccessCooldownMinutes())
        assertTrue(loader.isAppLockEnabled())
        assertEquals(SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN, loader.getAppLockMode())
        assertEquals(2, loader.getFocusModeStrictness())
        assertFalse(loader.isFocusModeEarlyStopAllowed())
        assertEquals(Triple(25, 50, 90), loader.getQuickFocusDurationPresets())
        assertEquals(listOf("com.reddit.frontpage"), loader.getFocusModeSelectedApps())
        assertEquals(listOf("com.android.dialer"), loader.getAlwaysWhitelistedApps())
        assertEquals("Stay focused!", loader.loadAppBlockerWarningInfo().message)
        assertEquals(ReelBlocker.MODE_BLOCK_AFTER_DAILY_COUNT, loader.getReelBlockerMode())
        assertEquals(45, loader.getReelBlockerDailyLimit())
        assertEquals(ReelBlocker.BlockResponseMode.MINDFUL_PAUSE, loader.getReelBlockerBlockResponseMode())
        assertEquals(12, loader.getAmniSpaceBreathingDurationSeconds())
        assertEquals(5, loader.getBreathingWidgetDurationMinutes())

        // Verify Rules, Schedules & Limits
        val restoredUnified = loader.loadUnifiedBlockRules().single()
        assertEquals("Deep Focus Suite", restoredUnified.name)
        assertEquals(1, restoredUnified.weeklySchedules.size)
        assertEquals(PauseOptionType.DELAY, restoredUnified.pauseOption.type)
        assertEquals(60, restoredUnified.pauseOption.delaySeconds)
        assertEquals(BlockInterceptionStyle.MINDFUL_BREATHING_PAUSE, restoredUnified.interceptionStyle)
        assertTrue(restoredUnified.blockedDomains.contains("youtube.com"))
        assertTrue(restoredUnified.blockedKeywords.contains("spoilers"))
        assertTrue(loader.loadAppBlockLists().containsKey("Social Pack"))
        assertTrue(loader.loadBlockedApps().contains("com.snapchat.android"))
        assertEquals("Evening Wind Down", loader.loadAppBlockerScheduleRules().single().title)
        assertEquals(3, loader.loadAppLaunchLimitRules().single().maxLaunches)
        val restoredSt = AmniShieldRuleDatabase.getInstance(fakeContext).getAllScreenTimeLimitRules().single()
        assertEquals(25, restoredSt.limitMinutes)

        // Verify Stats & Streaks
        val restoredStats = BlockingStatsManager.getInstance(fakeContext)
        assertEquals(9, restoredStats.getCurrentStreak())
        assertEquals(1, restoredStats.getStatsSummaryForDate(statsDate).appBlocksCount)
        assertEquals(1, restoredStats.getStatsSummaryForDate(statsDate).keywordBlocksCount)
        assertEquals(30L, restoredStats.getStatsSummaryForDate(statsDate).totalFocusMinutes)
        val restoredReels = ReelsStatsManager.getInstance(fakeContext).getFullMetricsSummary()
        assertEquals(1, restoredReels.totalScrolledToday)
        assertEquals(95L, restoredReels.totalWatchTimeTodaySeconds)
        assertEquals(42_000L, loader.loadWebsiteUsageStats()["news.ycombinator.com"])
    }

    @Test
    fun backupRulesAndSchedulesScope_excludesProfileAndStats_andPreservesRecipientProfileAndStatsOnImport() = runBlocking {
        loader.setProfileName("Sender Private Name")
        loader.setProfileEmail("sender@private.uk", verified = true)
        loader.setPinCode("9182")
        loader.saveUnifiedBlockRules(
            listOf(
                UnifiedBlockRule(
                    id = "shared_rule_1",
                    name = "Shared Study Pack",
                    blockedDomains = listOf("instagram.com"),
                    blockedKeywords = listOf("distraction"),
                    authType = AuthType.RULE_PIN,
                    rulePasswordHash = "sender_secret_hash",
                    rulePasswordSalt = "sender_secret_salt"
                )
            ),
            syncToEngines = false
        )
        loader.saveAppBlockerScheduleRules(
            mutableListOf(
                AppBlockScheduleRule(id = "shared_sched_1", title = "Work Hours", packageName = "com.instagram.android")
            )
        )
        BlockingStatsManager.getInstance(fakeContext).recordAppBlock("com.instagram.android")

        val rulesJson = ProfileBackupManager.buildBackupJson(fakeContext, ProfileBackupManager.BackupScope.RULES_AND_SCHEDULES)
        val parsedRoot = JsonParser.parseString(rulesJson).asJsonObject
        assertEquals("rules_and_schedules", parsedRoot.get("backup_scope").asString)
        assertFalse(parsedRoot.has("user_profile"))
        assertFalse(parsedRoot.has("customization_settings"))
        assertFalse(parsedRoot.has("stats_data"))
        assertFalse(parsedRoot.has("telemetry_snapshot"))
        assertFalse(rulesJson.contains("sender@private.uk"))
        assertFalse(rulesJson.contains("sender_secret_hash"))
        assertFalse(rulesJson.contains("9182"))

        // Simulate a DIFFERENT recipient device with its own profile, theme, and streak
        prefsMap.clear()
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()
        AmniShieldRuleDatabase.clearInstances()
        SavedPreferencesLoader.invalidateScheduleRulesCache()

        loader.setProfileName("Recipient Guardian")
        loader.setProfileEmail("recipient@alhaq.uk", verified = true)
        ThemeUtils.setAppTheme(fakeContext, ThemeUtils.THEME_PURPLE)
        fakeContext.getSharedPreferences("streak_prefs", Context.MODE_PRIVATE).edit().putInt("current_streak", 14).apply()

        val result = ProfileBackupManager.restoreBackupFromJson(fakeContext, rulesJson)
        assertTrue(result.success)
        assertEquals(ProfileBackupManager.BackupScope.RULES_AND_SCHEDULES, result.restoredScope)
        assertEquals(1, result.restoredRuleCount)
        assertEquals(1, result.restoredScheduleCount)
        assertNull(result.restoredProfileName)

        // Recipient profile, theme, and stats remain completely untouched
        assertEquals("Recipient Guardian", loader.getProfileName())
        assertEquals("recipient@alhaq.uk", loader.getProfileEmail())
        assertEquals(ThemeUtils.THEME_PURPLE, ThemeUtils.getSelectedThemePref(fakeContext))
        assertEquals(14, BlockingStatsManager.getInstance(fakeContext).getCurrentStreak())

        // Imported shared rules & schedules are applied
        assertEquals("Shared Study Pack", loader.loadUnifiedBlockRules().single().name)
        assertEquals("Work Hours", loader.loadAppBlockerScheduleRules().single().title)
    }

    @Test
    fun backupStatsOnlyScope_excludesRulesAndProfile_andPreservesExistingRulesOnImport() = runBlocking {
        loader.setProfileName("Sender Name")
        loader.setProfileEmail("sender@alhaq.uk", verified = true)
        loader.saveUnifiedBlockRules(listOf(UnifiedBlockRule(id = "r1", name = "Private Rule")), syncToEngines = false)
        BlockingStatsManager.getInstance(fakeContext).recordKeywordBlock("doomscroll")
        fakeContext.getSharedPreferences("streak_prefs", Context.MODE_PRIVATE).edit().putInt("current_streak", 21).apply()
        ReelsStatsManager.getInstance(fakeContext).recordReelScroll("com.youtube.android")

        val statsJson = ProfileBackupManager.buildBackupJson(fakeContext, ProfileBackupManager.BackupScope.STATS_ONLY)
        val parsedRoot = JsonParser.parseString(statsJson).asJsonObject
        assertEquals("stats_only", parsedRoot.get("backup_scope").asString)
        assertTrue(parsedRoot.has("stats_data"))
        assertTrue(parsedRoot.has("telemetry_snapshot"))
        assertFalse(parsedRoot.has("user_profile"))
        assertFalse(parsedRoot.has("customization_settings"))
        assertFalse(parsedRoot.has("unified_block_rules"))
        assertFalse(parsedRoot.has("blocking_rules"))
        assertFalse(statsJson.contains("sender@alhaq.uk"))
        assertFalse(statsJson.contains("Private Rule"))

        // Simulate target device with existing rules and profile
        prefsMap.clear()
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()
        AmniShieldRuleDatabase.clearInstances()
        SavedPreferencesLoader.invalidateScheduleRulesCache()

        loader.setProfileName("My Device")
        loader.saveUnifiedBlockRules(listOf(UnifiedBlockRule(id = "local_rule", name = "My Local Rule")), syncToEngines = false)

        val result = ProfileBackupManager.restoreBackupFromJson(fakeContext, statsJson)
        assertTrue(result.success)
        assertEquals(ProfileBackupManager.BackupScope.STATS_ONLY, result.restoredScope)
        assertEquals("My Device", loader.getProfileName())
        assertEquals("My Local Rule", loader.loadUnifiedBlockRules().single().name)
        assertEquals(21, BlockingStatsManager.getInstance(fakeContext).getCurrentStreak())
        assertEquals(1, BlockingStatsManager.getInstance(fakeContext).getTodayStats().keywordBlocksCount)
        assertEquals(1, ReelsStatsManager.getInstance(fakeContext).getFullMetricsSummary().totalScrolledToday)
    }
}
