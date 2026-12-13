package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.AppLaunchLimitRule
import com.alhaq.amnishield.data.blockers.BlockInterceptionStyle
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.data.blockers.KeywordGuardConfig
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.OpenLimitTrigger
import com.alhaq.amnishield.data.blockers.PauseOptionConfig
import com.alhaq.amnishield.data.blockers.PauseOptionType
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ReelsLimitMode
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.ShortformInterceptionStyle
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WebsiteGuardConfig
import com.alhaq.amnishield.data.blockers.WeeklyScheduleTrigger
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.data.db.ScreenTimeLimitRule
import com.alhaq.amnishield.security.AuthType
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.Calendar
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PolicySyncV2AndAdversarialTest {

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
        val tempDir = java.nio.file.Files.createTempDirectory("amnishield_v2_test").toFile().apply {
            deleteOnExit()
        }
        return object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.alhaq.amnishield"
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = tempDir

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
    fun `PolicyPayload v2_1 full round-trip preserves all 3 layers, all 7 schedule days, and strips all custom PIN secrets`() {
        // Seed rich local configuration across Layer 1, Layer 2, and Layer 3
        savedPrefs.saveAppBlockLists(
            mutableMapOf(
                "Social Media" to mutableSetOf("com.instagram.android", "com.zhiliaoapp.musically"),
                "Gaming" to mutableSetOf("com.supercell.clashroyale")
            )
        )
        savedPrefs.saveBlockedApps(
            setOf("com.instagram.android", "com.zhiliaoapp.musically", "com.supercell.clashroyale")
        )
        savedPrefs.saveBlockedWebsites(setOf("tiktok.com", "reddit.com", "news.ycombinator.com"))
        savedPrefs.saveBlockedKeywords(setOf("casino", "sports betting", "http://not-a-domain-keyword"))
        savedPrefs.setKeywordBlockerAdultPackEnabled(true)
        savedPrefs.setFocusModeStrictness(1)
        savedPrefs.setFocusModeEarlyStopAllowed(false)
        savedPrefs.saveAlwaysWhitelistedApps(listOf("com.google.android.dialer", "com.android.calculator2"))

        val (rulePinHash, rulePinSalt) = PasswordHasher.hashWithSalt("2468")
        val unifiedRules = listOf(
            UnifiedBlockRule(
                id = "unified_deep_work",
                name = "Deep Work Sanctuary",
                status = BlockRuleStatus.ACTIVE,
                appTargets = mapOf(
                    "com.instagram.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP,
                    "com.google.android.youtube" to AppInterceptionLevel.BLOCK_SHORTFORM_ONLY
                ),
                blockedDomains = listOf("reddit.com", "x.com"),
                blockedKeywords = listOf("trending", "viral shorts"),
                blockNewlyInstalledApps = true,
                includeInBrowserShortform = true,
                weeklySchedules = listOf(
                    WeeklyScheduleTrigger(
                        id = "ws_all_7_days",
                        daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7),
                        startTimeMinutes = 540,
                        endTimeMinutes = 1020
                    )
                ),
                screenTimeLimits = listOf(
                    ScreenTimeLimitTrigger(id = "stl_daily", period = LimitPeriod.DAILY, maxMinutes = 35),
                    ScreenTimeLimitTrigger(id = "stl_hourly", period = LimitPeriod.HOURLY, maxMinutes = 10)
                ),
                openLimits = listOf(
                    OpenLimitTrigger(id = "ol_daily", period = LimitPeriod.DAILY, maxLaunches = 6)
                ),
                pauseOption = PauseOptionConfig(
                    type = PauseOptionType.TYPE_OVER_TEXT,
                    delaySeconds = 45,
                    maxPauseDurationMinutes = 30,
                    customOrRandomText = "I stay focused on meaningful work."
                ),
                interceptionStyle = BlockInterceptionStyle.MINDFUL_BREATHING_PAUSE,
                shortformInterceptionStyle = ShortformInterceptionStyle.EXIT_TO_HOME,
                authType = AuthType.RULE_PIN,
                rulePasswordHash = rulePinHash,
                rulePasswordSalt = rulePinSalt
            )
        )
        savedPrefs.saveUnifiedBlockRules(unifiedRules, syncToEngines = false)

        val (reelsHash, reelsSalt) = PasswordHasher.hashWithSalt("1111")
        val (webHash, webSalt) = PasswordHasher.hashWithSalt("2222")
        val (kwHash, kwSalt) = PasswordHasher.hashWithSalt("3333")
        val shields = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                blockYoutubeShorts = true,
                blockInstagramReels = true,
                blockTikTok = false,
                blockInBrowserShorts = true,
                limitMode = ReelsLimitMode.LIMIT_BY_COUNT,
                dailyReelLimit = 15,
                interceptionStyle = ShortformInterceptionStyle.WARNING_SCREEN,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    delaySeconds = 60,
                    customPinHash = reelsHash,
                    customPinSalt = reelsSalt
                )
            ),
            website = WebsiteGuardConfig(
                enabled = true,
                enabledPackIds = setOf("web_adult_blocklist", "web_gambling_blocklist"),
                customDomains = listOf("distract.example.com"),
                blockUnsupportedBrowsers = true,
                blockIncognitoMode = true,
                interceptionStyle = BlockInterceptionStyle.INSTANT_HOME_OR_BACK,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    delaySeconds = 90,
                    customPinHash = webHash,
                    customPinSalt = webSalt
                )
            ),
            keyword = KeywordGuardConfig(
                enabled = true,
                enabledPackIds = setOf("kw_adult"),
                customKeywords = listOf("lootbox", "slot machine"),
                ignoredPackages = setOf("com.android.settings"),
                wholeWordOnly = false,
                scanAllTextFields = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    delaySeconds = 30,
                    customPinHash = kwHash,
                    customPinSalt = kwSalt
                )
            )
        )
        savedPrefs.saveAlwaysOnShieldsConfig(shields, syncToEngines = false)

        val all7Days = setOf(
            Calendar.SUNDAY,
            Calendar.MONDAY,
            Calendar.TUESDAY,
            Calendar.WEDNESDAY,
            Calendar.THURSDAY,
            Calendar.FRIDAY,
            Calendar.SATURDAY
        )
        val schedules = listOf(
            AppBlockScheduleRule(
                id = "sched_7days_app",
                groupId = "grp_focus",
                groupTitle = "7-Day App Focus",
                title = "All Week App Block",
                packageName = "com.instagram.android",
                blockerType = BlockerType.APP,
                targets = listOf("com.instagram.android"),
                type = AppBlockScheduleRule.RuleType.BLOCK,
                recurrence = AppBlockScheduleRule.Recurrence.WEEKLY,
                startMinute = 480,
                endMinute = 1080,
                selectedDays = all7Days,
                isEnabled = true
            ),
            AppBlockScheduleRule(
                id = "sched_cheat_web",
                groupId = "grp_cheat",
                title = "Evening Cheat Window",
                packageName = "WEBSITE_BLOCKER",
                blockerType = BlockerType.WEBSITE,
                targets = listOf("news.ycombinator.com"),
                targetWebsites = listOf("news.ycombinator.com"),
                type = AppBlockScheduleRule.RuleType.CHEAT,
                recurrence = AppBlockScheduleRule.Recurrence.DAILY,
                startMinute = 1140,
                endMinute = 1200,
                selectedDays = all7Days,
                isEnabled = true
            ),
            AppBlockScheduleRule(
                id = "sched_hourly_kw",
                groupId = "grp_kw",
                title = "Hourly Keyword Guard",
                packageName = "KEYWORD_BLOCKER",
                blockerType = BlockerType.KEYWORD,
                targets = listOf("casino"),
                targetKeywords = listOf("casino"),
                type = AppBlockScheduleRule.RuleType.BLOCK,
                recurrence = AppBlockScheduleRule.Recurrence.HOURLY,
                startMinute = 0,
                endMinute = 1439,
                selectedDays = all7Days,
                isEnabled = true
            )
        )
        savedPrefs.saveAppBlockerScheduleRules(schedules.toMutableList())

        savedPrefs.saveAppLaunchLimitRules(
            listOf(
                AppLaunchLimitRule(
                    id = "launch_ig",
                    packageName = "com.instagram.android",
                    maxLaunches = 4,
                    timePeriod = AppLaunchLimitRule.TimePeriod.DAILY,
                    dayOfWeek = Calendar.WEDNESDAY,
                    isEnabled = true
                )
            )
        )
        AmniShieldRuleDatabase.getInstance(context).upsertScreenTimeLimitRules(
            listOf(
                ScreenTimeLimitRule(
                    id = "st_yt_daily",
                    packageName = "com.google.android.youtube",
                    maxLaunches = 0,
                    timePeriod = "DAILY",
                    dayOfWeek = 0,
                    limitMinutes = 30,
                    isEnabled = true,
                    authType = AuthType.GLOBAL_PIN
                )
            )
        )

        // Seed Layer 3 blocked_desktop_apps via initial import so exportLocalPolicyPayload preserves it
        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
            .edit()
            .putString("cached_blocked_desktop_apps_json", """["steam.exe","Battle.net.exe"]""")
            .apply()

        val exported = PolicySyncManager.exportLocalPolicyPayload(context)
        assertEquals(2, exported.get("schema_version").asInt)
        assertEquals(1, exported.get("schema_minor").asInt)
        assertEquals("2.1", exported.get("payload_version").asString)

        // Verify ALL custom PIN hashes AND salts are stripped on export
        val exportedRule = exported.getAsJsonArray("unified_rules")[0].asJsonObject
        assertFalse(exportedRule.has("rulePasswordHash"))
        assertFalse(exportedRule.has("rulePasswordSalt"))

        val exportedShields = exported.getAsJsonObject("always_on_shields")
        for (shieldKey in listOf("reels", "website", "keyword")) {
            val lockObj = exportedShields.getAsJsonObject(shieldKey).getAsJsonObject("lockConfig")
            assertFalse("$shieldKey customPinHash must be stripped", lockObj.has("customPinHash"))
            assertFalse("$shieldKey customPinSalt must be stripped", lockObj.has("customPinSalt"))
        }

        // Verify Layer 3 desktop passthrough is present
        val exportedDesktop = exported.getAsJsonArray("blocked_desktop_apps")
        assertEquals(listOf("steam.exe", "Battle.net.exe"), exportedDesktop.map { it.asString })

        // Import into a brand-new target device context
        val targetStore = mutableMapOf<String, InMemorySharedPreferences>()
        val targetBroadcasts = mutableListOf<String>()
        val targetCtx = createTestContext(targetStore, targetBroadcasts)
        val targetPrefs = SavedPreferencesLoader(targetCtx)
        PolicySyncManager.broadcastListenerForTesting = { targetBroadcasts.add(it) }

        val applySummary = PolicySyncManager.applyPolicyPayload(
            targetCtx,
            exported,
            PolicySyncManager.ApplyMode.FORCE_REPLACE
        )
        assertTrue(applySummary.success)
        assertEquals(3, applySummary.schedulesCount)
        assertEquals(1, applySummary.unifiedRulesCount)

        // Verify Layer 1 isolation: blocked_domains vs blocked_keywords
        assertEquals(setOf("tiktok.com", "reddit.com", "news.ycombinator.com"), targetPrefs.loadBlockedWebsites())
        assertEquals(setOf("casino", "sports betting", "http://not-a-domain-keyword"), targetPrefs.loadBlockedKeywords())
        assertFalse(targetPrefs.loadBlockedWebsites().contains("casino"))
        assertFalse(targetPrefs.loadBlockedKeywords().contains("tiktok.com"))
        assertEquals(listOf("com.google.android.dialer", "com.android.calculator2"), targetPrefs.getAlwaysWhitelistedApps())

        // Verify all 7 schedule days (1..7) and rule types survived round-trip
        val importedSchedules = targetPrefs.loadAppBlockerScheduleRules()
        val importedAppSched = importedSchedules.first { it.id == "sched_7days_app" }
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), importedAppSched.selectedDays)
        assertEquals("7-Day App Focus", importedAppSched.groupTitle)
        assertEquals(AppBlockScheduleRule.RuleType.CHEAT, importedSchedules.first { it.id == "sched_cheat_web" }.type)
        assertEquals(AppBlockScheduleRule.Recurrence.HOURLY, importedSchedules.first { it.id == "sched_hourly_kw" }.recurrence)

        // Verify Layer 2 UnifiedBlockRule & AlwaysOnShieldsConfig
        val importedUnified = targetPrefs.loadUnifiedBlockRules().first()
        assertEquals(AppInterceptionLevel.BLOCK_SHORTFORM_ONLY, importedUnified.appTargets["com.google.android.youtube"])
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), importedUnified.weeklySchedules.first().daysOfWeek)
        assertEquals(2, importedUnified.screenTimeLimits.size)
        assertEquals(6, importedUnified.openLimits.first().maxLaunches)
        assertEquals(PauseOptionType.TYPE_OVER_TEXT, importedUnified.pauseOption.type)
        assertNull("Target device must not receive source device per-rule PIN hash", importedUnified.rulePasswordHash)

        val importedShields = targetPrefs.loadAlwaysOnShieldsConfig()
        assertEquals(setOf("web_adult_blocklist", "web_gambling_blocklist"), importedShields.website.enabledPackIds)
        assertTrue(importedShields.website.blockUnsupportedBrowsers)
        assertTrue(importedShields.website.blockIncognitoMode)
        assertEquals(setOf("kw_adult"), importedShields.keyword.enabledPackIds)
        assertEquals(setOf("com.android.settings"), importedShields.keyword.ignoredPackages)
        assertTrue(importedShields.keyword.scanAllTextFields)
        assertNull(importedShields.website.lockConfig.customPinHash)
        assertNull(importedShields.keyword.lockConfig.customPinHash)

        // Re-export from target device and verify Layer 3 blocked_desktop_apps survived intact
        val reExported = PolicySyncManager.exportLocalPolicyPayload(targetCtx)
        assertEquals(
            listOf("steam.exe", "Battle.net.exe"),
            reExported.getAsJsonArray("blocked_desktop_apps").map { it.asString }
        )
    }

    @Test
    fun `applyPolicyPayload preserves local per-rule and per-shield custom PINs when remote omits them`() {
        val (ruleHash, ruleSalt) = PasswordHasher.hashWithSalt("5566")
        savedPrefs.saveUnifiedBlockRules(
            listOf(
                UnifiedBlockRule(
                    id = "keep_pin_rule",
                    name = "Protected Rule",
                    authType = AuthType.RULE_PIN,
                    rulePasswordHash = ruleHash,
                    rulePasswordSalt = ruleSalt
                )
            ),
            syncToEngines = false
        )
        val (webHash, webSalt) = PasswordHasher.hashWithSalt("7788")
        savedPrefs.saveAlwaysOnShieldsConfig(
            AlwaysOnShieldsConfig(
                website = WebsiteGuardConfig(
                    enabled = true,
                    lockConfig = ShieldLockConfig(
                        mode = ShieldLockMode.CUSTOM_PIN,
                        customPinHash = webHash,
                        customPinSalt = webSalt
                    )
                )
            ),
            syncToEngines = false
        )

        val remoteWithoutSecrets = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "schema_minor": 1,
              "payload_version": "2.1",
              "unified_rules": [
                {
                  "id": "keep_pin_rule",
                  "name": "Protected Rule Updated",
                  "blockedDomains": ["reddit.com"]
                }
              ],
              "always_on_shields": {
                "website": {
                  "enabled": true,
                  "customDomains": ["tiktok.com"],
                  "lockConfig": { "mode": "CUSTOM_PIN", "delaySeconds": 60 }
                }
              }
            }
            """.trimIndent()
        ).asJsonObject

        PolicySyncManager.applyPolicyPayload(context, remoteWithoutSecrets, PolicySyncManager.ApplyMode.FORCE_REPLACE)

        val updatedRule = savedPrefs.loadUnifiedBlockRules().first { it.id == "keep_pin_rule" }
        assertEquals("Protected Rule Updated", updatedRule.name)
        assertEquals(ruleHash, updatedRule.rulePasswordHash)
        assertEquals(ruleSalt, updatedRule.rulePasswordSalt)

        val updatedShield = savedPrefs.loadAlwaysOnShieldsConfig().website.lockConfig
        assertEquals(webHash, updatedShield.customPinHash)
        assertEquals(webSalt, updatedShield.customPinSalt)
    }

    @Test
    fun `rejects plaintext master_pin_hash downgrades even when a strong v3 Master PIN is already active`() {
        val strongHash = PasswordHasher.hash("948271")
        savedPrefs.setPinSecurityEnabled(true)
        savedPrefs.setAppLockEnabled(true)
        savedPrefs.setBypassPinLockEnabled(true)
        savedPrefs.setPinCode(strongHash)

        for (mode in listOf(PolicySyncManager.ApplyMode.MERGE, PolicySyncManager.ApplyMode.FORCE_REPLACE)) {
            val downgradePayload = JsonParser.parseString(
                """
                {
                  "schema_version": 2,
                  "masterPinEnabled": true,
                  "master_pin_enabled": true,
                  "masterPinHash": "1234",
                  "master_pin_hash": "1234"
                }
                """.trimIndent()
            ).asJsonObject

            PolicySyncManager.applyPolicyPayload(context, downgradePayload, mode)

            assertTrue("Master PIN must remain enabled ($mode)", savedPrefs.isPinSecurityEnabled())
            assertEquals("Existing strong v3 PIN must never be downgraded to plaintext ($mode)", strongHash, savedPrefs.getPinCode())
            assertTrue(savedPrefs.verifyMasterPin("948271"))
            assertFalse(savedPrefs.verifyMasterPin("1234"))
        }
    }

    @Test
    fun `resolveEffectivePinHash respects pin_scope none, shared, device and blocks plaintext`() {
        val sharedHash = PasswordHasher.hash("111111")
        val deviceHash = PasswordHasher.hash("222222")
        val payloadHash = PasswordHasher.hash("333333")
        val payloadWithHash = JsonParser.parseString(
            """{"master_pin_hash":"$payloadHash"}"""
        ).asJsonObject
        val emptyPayload = JsonObject()

        assertEquals(sharedHash, PolicySyncManager.resolveEffectivePinHash("shared", sharedHash, deviceHash, payloadWithHash))
        assertEquals(deviceHash, PolicySyncManager.resolveEffectivePinHash("device", sharedHash, deviceHash, payloadWithHash))
        assertEquals(payloadHash, PolicySyncManager.resolveEffectivePinHash("none", sharedHash, deviceHash, payloadWithHash))
        assertNull(PolicySyncManager.resolveEffectivePinHash("none", sharedHash, deviceHash, emptyPayload))

        // Plaintext hashes at every scope level must be rejected
        val plaintextPayload = JsonParser.parseString("""{"master_pin_hash":"9999"}""").asJsonObject
        assertNull(PolicySyncManager.resolveEffectivePinHash("shared", "0000", "0000", plaintextPayload))
        assertNull(PolicySyncManager.resolveEffectivePinHash("device", "0000", "0000", plaintextPayload))
        assertNull(PolicySyncManager.resolveEffectivePinHash("none", sharedHash, deviceHash, plaintextPayload))
    }

    @Test
    fun `MODE_STANDALONE enforces zero-network lockdown against real HTTP server`() = runBlocking {
        val networkHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            networkHits.incrementAndGet()
            val body = "{}".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            savedPrefs.setStandaloneMode()
            assertEquals(SavedPreferencesLoader.MODE_STANDALONE, savedPrefs.getDeviceOperationMode())
            assertTrue(savedPrefs.isStandaloneMode())

            val ks = SecureKeyStore.createForTesting(InMemorySharedPreferences())
            ks.saveSession(
                SupabaseRest.Session(
                    accessToken = "jwt-standalone",
                    refreshToken = "rt-standalone",
                    userId = "uid-standalone",
                    email = "local@amnishield.com"
                )
            )
            ks.dekB64 = SyncCryptoEngine.encodeBase64(SyncCryptoEngine.generateDek())
            PolicySyncManager.keyStoreProviderForTesting = { ks }
            PolicySyncManager.sessionRefresherForTesting = {
                networkHits.incrementAndGet()
                throw AssertionError("Session refresh must NEVER execute in MODE_STANDALONE")
            }
            PolicySyncManager.remotePolicyFetcherForTesting = { _, _ ->
                networkHits.incrementAndGet()
                throw AssertionError("Remote policy fetch must NEVER execute in MODE_STANDALONE")
            }

            val mergeRes = PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
            val forceRes = PolicySyncManager.forcePullAndApply(context, PolicySyncManager.ApplyMode.FORCE_REPLACE)
            val pushRes = PolicySyncManager.pushLocalPolicyToCloud(context, PolicySyncManager.PushTarget.SHARED_GLOBAL)

            assertFalse(mergeRes.success)
            assertFalse(forceRes.success)
            assertFalse(pushRes)
            assertEquals("Zero network calls or refreshes allowed in MODE_STANDALONE", 0, networkHits.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `FORCE_REPLACE vs MERGE handles blocked_desktop_apps and legacy v1 schedule edge cases`() {
        // Seed desktop apps + legacy v1 schedule
        val initialPayload = JsonParser.parseString(
            """
            {
              "schema_version": 2,
              "blocked_desktop_apps": ["  discord.exe ", "", "obs64.exe"],
              "schedules": {
                "enabled": true,
                "start": "09:15",
                "end": "17:45",
                "days": []
              }
            }
            """.trimIndent()
        ).asJsonObject

        PolicySyncManager.applyPolicyPayload(context, initialPayload, PolicySyncManager.ApplyMode.FORCE_REPLACE)

        val exported1 = PolicySyncManager.exportLocalPolicyPayload(context)
        assertEquals(
            listOf("discord.exe", "obs64.exe"),
            exported1.getAsJsonArray("blocked_desktop_apps").map { it.asString }
        )
        val v1Rule = savedPrefs.loadAppBlockerScheduleRules().first { it.id == "cloud_sync_schedule" }
        assertEquals(9 * 60 + 15, v1Rule.startMinute)
        assertEquals(17 * 60 + 45, v1Rule.endMinute)
        assertEquals(setOf(1, 2, 3, 4, 5), v1Rule.selectedDays)

        // MERGE without blocked_desktop_apps must preserve existing desktop passthrough
        val mergeWithoutDesktop = JsonParser.parseString("""{"schema_version":2,"blocked_domains":["example.org"]}""").asJsonObject
        PolicySyncManager.applyPolicyPayload(context, mergeWithoutDesktop, PolicySyncManager.ApplyMode.MERGE)
        val exported2 = PolicySyncManager.exportLocalPolicyPayload(context)
        assertEquals(2, exported2.getAsJsonArray("blocked_desktop_apps").size())

        // FORCE_REPLACE without blocked_desktop_apps and with disabled v1 schedule clears both
        val replaceClearsDesktop = JsonParser.parseString(
            """{"schema_version":2,"schedules":{"enabled":false}}"""
        ).asJsonObject
        PolicySyncManager.applyPolicyPayload(context, replaceClearsDesktop, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        val exported3 = PolicySyncManager.exportLocalPolicyPayload(context)
        assertFalse(exported3.has("blocked_desktop_apps"))
        assertTrue(savedPrefs.loadAppBlockerScheduleRules().isEmpty())
    }

    @Test
    fun `migrateLegacyRulesToUnifiedIfNeeded converts legacy apps, websites, keywords, schedules, and limits`() {
        savedPrefs.saveBlockedApps(setOf("com.instagram.android", "com.zhiliaoapp.musically"))
        savedPrefs.saveBlockedWebsites(setOf("reddit.com"))
        savedPrefs.saveBlockedKeywords(setOf("gambling"))
        savedPrefs.saveAppBlockerScheduleRules(
            mutableListOf(
                AppBlockScheduleRule(
                    id = "legacy_s1",
                    groupId = "legacy_grp",
                    groupTitle = "Legacy Evening Block",
                    title = "Legacy Evening Block",
                    packageName = "com.instagram.android",
                    blockerType = BlockerType.APP,
                    targets = listOf("com.instagram.android"),
                    startMinute = 1200,
                    endMinute = 1380,
                    selectedDays = setOf(Calendar.MONDAY, Calendar.TUESDAY),
                    isEnabled = true
                ),
                AppBlockScheduleRule(
                    id = "legacy_web_s1",
                    groupId = "legacy_web_grp",
                    groupTitle = "Legacy Web Block",
                    title = "Legacy Web Block",
                    packageName = "website_blocker",
                    blockerType = BlockerType.WEBSITE,
                    targets = listOf("reddit.com"),
                    targetWebsites = listOf("reddit.com"),
                    startMinute = 0,
                    endMinute = 1439,
                    recurrence = AppBlockScheduleRule.Recurrence.ALWAYS,
                    isEnabled = true
                ),
                AppBlockScheduleRule(
                    id = "legacy_kw_s1",
                    groupId = "legacy_kw_grp",
                    groupTitle = "Legacy Keyword Block",
                    title = "Legacy Keyword Block",
                    packageName = "keyword_blocker",
                    blockerType = BlockerType.KEYWORD,
                    targets = listOf("gambling"),
                    targetKeywords = listOf("gambling"),
                    startMinute = 0,
                    endMinute = 1439,
                    recurrence = AppBlockScheduleRule.Recurrence.ALWAYS,
                    isEnabled = true
                )
            )
        )
        savedPrefs.saveAppLaunchLimitRules(
            listOf(
                AppLaunchLimitRule(
                    id = "legacy_lim1",
                    packageName = "com.zhiliaoapp.musically",
                    maxLaunches = 3,
                    timePeriod = AppLaunchLimitRule.TimePeriod.DAILY
                )
            )
        )

        val migrated = savedPrefs.migrateLegacyRulesToUnifiedIfNeeded()
        assertTrue("Migration must produce unified rules from legacy items", migrated.isNotEmpty())
        assertTrue(migrated.any { it.appTargets.containsKey("com.instagram.android") && it.weeklySchedules.isNotEmpty() })
        assertTrue(migrated.any { it.appTargets.containsKey("com.zhiliaoapp.musically") && it.openLimits.isNotEmpty() })
        assertTrue(migrated.any { it.blockedDomains.contains("reddit.com") })
        assertTrue(migrated.any { it.blockedKeywords.contains("gambling") })

        // Calling migration again is idempotent
        val secondRun = savedPrefs.migrateLegacyRulesToUnifiedIfNeeded()
        assertEquals(migrated.size, secondRun.size)
    }

    @Test
    fun `concurrent sync apply, export, schedule upserts, and launch stats stay race-free under rulesLock and statsLock`() {
        val threadCount = 12
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(1)

        try {
            val tasks = (1..threadCount).map { idx ->
                Callable {
                    latch.await(5, TimeUnit.SECONDS)
                    val localLoader = SavedPreferencesLoader(context)
                    repeat(5) { iter ->
                        val payload = JsonParser.parseString(
                            """
                            {
                              "schema_version": 2,
                              "schema_minor": 1,
                              "payload_version": "2.1",
                              "blocked_domains": ["domain-${idx}-${iter}.example"],
                              "blocked_keywords": ["kw_${idx}_${iter}"],
                              "schedules": [
                                {
                                  "id": "race_sched_${idx}_${iter}",
                                  "title": "Race Sched $idx",
                                  "blockerType": "APP",
                                  "targets": ["com.race.app$idx"],
                                  "startMinute": 60,
                                  "endMinute": 180,
                                  "selectedDays": [1, 2, 3, 4, 5, 6, 7],
                                  "isEnabled": true
                                }
                              ]
                            }
                            """.trimIndent()
                        ).asJsonObject

                        PolicySyncManager.applyPolicyPayload(context, payload, PolicySyncManager.ApplyMode.MERGE)
                        val exported = PolicySyncManager.exportLocalPolicyPayload(context)
                        assertEquals("2.1", exported.get("payload_version").asString)

                        localLoader.recordUniversalAppLaunch("com.stats.app$idx", nowMillis = 1_700_000_000_000L + iter * 1000L)
                    }
                }
            }

            val futures = tasks.map { executor.submit(it) }
            latch.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }

            val domains = savedPrefs.loadBlockedWebsites()
            val keywords = savedPrefs.loadBlockedKeywords()
            val schedules = savedPrefs.loadAppBlockerScheduleRules()
            assertEquals(threadCount * 5, domains.size)
            assertEquals(threadCount * 5, keywords.size)
            assertEquals(threadCount * 5, schedules.size)

            for (idx in 1..threadCount) {
                val count = savedPrefs.getUniversalDailyLaunchCount("com.stats.app$idx", nowMillis = 1_700_000_005_000L)
                assertEquals("Stats lock must preserve all 5 launches for app $idx", 5, count)
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
