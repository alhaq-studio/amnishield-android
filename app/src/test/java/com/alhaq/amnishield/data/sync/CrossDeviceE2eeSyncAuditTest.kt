package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockInterceptionStyle
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.data.blockers.KeywordGuardConfig
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.OpenLimitTrigger
import com.alhaq.amnishield.data.blockers.PauseOptionConfig
import com.alhaq.amnishield.data.blockers.PauseOptionType
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShortformInterceptionStyle
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WebsiteGuardConfig
import com.alhaq.amnishield.data.blockers.WeeklyScheduleTrigger
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.GeneralSecurityException
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Comprehensive audit & integration tests covering:
 * 1) MODE_STANDALONE zero-network invariant.
 * 2) Self-managed Sign-In + Sync Vault Passphrase E2EE unlock (no QR/PIN pairing required) & AAD binding.
 * 3) Android <-> Android multi-device E2EE round-trip (`policy_v2:global`), pull-then-push safety,
 *    automatic pre-sync snapshot on MERGE & FORCE_REPLACE, and fail-closed HTTP 500 protection.
 * 4) Separate `extension_web_package` projection (isolating web/keyword targets from unified rules while
 *    excluding app schedules) and Android <-> Browser Extension Capability-Layered Passthrough.
 */
class CrossDeviceE2eeSyncAuditTest {

    private val gson = Gson()
    private var server: HttpServer? = null
    private lateinit var baseUrl: String
    private lateinit var rest: SupabaseRest

    private val vaultStore = ConcurrentHashMap<String, JsonObject>()
    private val syncRecordsStore = ConcurrentHashMap<String, JsonObject>()
    private val devicePatches = CopyOnWriteArrayList<JsonObject>()
    private val requestCount = AtomicInteger(0)
    @Volatile
    private var simulateSyncRecordsFailure = false

    @Before
    fun setUp() {
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        AmniShieldRuleDatabase.clearInstances()
        PolicySyncManager.broadcastListenerForTesting = null
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null

        vaultStore.clear()
        syncRecordsStore.clear()
        devicePatches.clear()
        requestCount.set(0)
        simulateSyncRecordsFailure = false

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.executor = Executors.newCachedThreadPool()
        registerRoutes(http)
        http.start()
        server = http
        baseUrl = "http://127.0.0.1:${http.address.port}"
        rest = SupabaseRest(baseUrl = baseUrl, anonKey = "test-anon-key")
    }

    @After
    fun tearDown() {
        PolicySyncManager.broadcastListenerForTesting = null
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null
        AmniShieldRuleDatabase.clearInstances()
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        server?.stop(0)
        server = null
    }

    private fun createDeviceEnv(): Pair<Context, SecureKeyStore> {
        val store = ConcurrentHashMap<String, InMemorySharedPreferences>()
        val ctx = object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.alhaq.amnishield"
            override fun getApplicationContext(): Context = this

            @Synchronized
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                return store.getOrPut(name ?: "default") { InMemorySharedPreferences() }
            }

            override fun sendBroadcast(intent: Intent?) = Unit
            override fun getSystemService(name: String): Any? = null
        }
        val keyStore = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        return ctx to keyStore
    }

    @Test
    fun standaloneMode_blocksAllNetworkCallsAcrossSyncPushAndBidirectional() = runBlocking {
        val (ctx, ks) = createDeviceEnv()
        ks.saveSession(
            SupabaseRest.Session(
                accessToken = "jwt-standalone",
                refreshToken = "rt-standalone",
                userId = "user-standalone",
                email = "offline@amnishield.com",
                expiresAt = System.currentTimeMillis() + 3_600_000L
            )
        )
        ks.dekB64 = SyncCryptoEngine.encodeBase64(SyncCryptoEngine.generateDek())
        PolicySyncManager.keyStoreProviderForTesting = { ks }

        val loader = SavedPreferencesLoader(ctx)
        loader.setStandaloneMode()

        val pullSummary = PolicySyncManager.syncNow(ctx, PolicySyncManager.ApplyMode.MERGE, rest)
        val bidirectionalSummary = PolicySyncManager.syncBidirectional(ctx, rest = rest)
        val pushed = PolicySyncManager.pushLocalPolicyToCloud(ctx, rest = rest)

        assertFalse(pullSummary.success)
        assertFalse(bidirectionalSummary.success)
        assertFalse(pushed)
        assertEquals("MODE_STANDALONE must execute zero network requests", 0, requestCount.get())
    }

    @Test
    fun selfManagedVaultUnlock_withoutPairing_derivesIdenticalDekAndEnforcesAad() = runBlocking {
        val (ctxA, ksA) = createDeviceEnv()
        val (ctxB, ksB) = createDeviceEnv()
        val userId = "user-self-managed-1"
        val passphrase = "correct horse battery staple"

        val session = SupabaseRest.Session(
            accessToken = "jwt-self-managed",
            refreshToken = "rt-self-managed",
            userId = userId,
            email = "self@amnishield.com",
            expiresAt = System.currentTimeMillis() + 3_600_000L
        )
        ksA.saveSession(session)
        ksB.saveSession(session)
        SavedPreferencesLoader(ctxA).setPersonalSyncEnabled(true)
        SavedPreferencesLoader(ctxB).setPersonalSyncEnabled(true)

        PolicySyncManager.keyStoreProviderForTesting = { target ->
            if (target === ctxA) ksA else ksB
        }

        // Device A creates vault with zero pairing
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxA, passphrase, rest = rest))
        val vaultRow = vaultStore[userId]
        assertNotNull(vaultRow)
        assertEquals(600_000, vaultRow!!.get("kdf_iterations").asInt)
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(vaultRow.get("wrapped_dek").asString))

        // Device B unlocks with wrong passphrase -> rejected
        assertFalse(PolicySyncManager.initializeOrUnlockVault(ctxB, "wrong-passphrase", rest = rest))

        // Device B unlocks with matching passphrase -> exact 32-byte DEK match
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxB, passphrase, rest = rest))
        val dekA = SyncCryptoEngine.decodeBase64(ksA.dekB64!!)
        val dekB = SyncCryptoEngine.decodeBase64(ksB.dekB64!!)
        assertArrayEquals(dekA, dekB)

        // AAD binding check: ciphertext for userId + policy_v2:global cannot decrypt under wrong userId or recordKey
        val envelope = SyncCryptoEngine.encryptRecord(
            plaintextJson = """{"schema_version":2,"blocked_domains":["example.com"]}""",
            dek = dekA,
            userId = userId,
            recordKey = "global"
        )
        try {
            SyncCryptoEngine.decryptRecord(envelope, dekB, "other-user", "global")
            fail("Expected GeneralSecurityException on wrong userId AAD")
        } catch (_: GeneralSecurityException) {
            // expected
        }
        try {
            SyncCryptoEngine.decryptRecord(envelope, dekB, userId, "device:dev-1")
            fail("Expected GeneralSecurityException on wrong recordKey AAD")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    @Test
    fun androidToAndroid_bidirectionalSync_mergesWithoutOverwriting_preservesProfileId_andCapturesSnapshot() = runBlocking {
        val (ctxA, ksA) = createDeviceEnv()
        val (ctxB, ksB) = createDeviceEnv()
        val userId = "user-android-pair"
        val passphrase = "vault-passphrase-android"

        val session = SupabaseRest.Session(
            accessToken = "jwt-multi",
            refreshToken = "rt-multi",
            userId = userId,
            email = "multi@amnishield.com",
            expiresAt = System.currentTimeMillis() + 3_600_000L
        )
        ksA.saveSession(session)
        ksB.saveSession(session)

        val loaderA = SavedPreferencesLoader(ctxA).apply {
            setPersonalSyncEnabled(true)
            saveBlockedApps(setOf("com.instagram.android"))
            saveBlockedWebsites(setOf("reddit.com"))
            saveBlockedKeywords(setOf("doomscroll"))
            upsertAppBlockerScheduleRule(
                AppBlockScheduleRule(
                    id = "sched_a_app",
                    title = "Focus Apps",
                    packageName = "com.tiktok.android",
                    blockerType = BlockerType.APP,
                    targets = listOf("com.tiktok.android"),
                    startMinute = 9 * 60,
                    endMinute = 17 * 60,
                    selectedDays = setOf(Calendar.MONDAY, Calendar.TUESDAY),
                    isEnabled = true
                )
            )
            saveUnifiedBlockRules(
                listOf(
                    UnifiedBlockRule(
                        id = "unified_a",
                        name = "Social Shield",
                        appTargets = mapOf("com.instagram.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                        blockedDomains = listOf("threads.net"),
                        blockedKeywords = listOf("reels"),
                        screenTimeLimits = listOf(ScreenTimeLimitTrigger(id = "stl_a", period = LimitPeriod.DAILY, maxMinutes = 25))
                    )
                ),
                syncToEngines = false
            )
        }
        val loaderB = SavedPreferencesLoader(ctxB).apply {
            setPersonalSyncEnabled(true)
            saveBlockedWebsites(setOf("news.ycombinator.com"))
            saveBlockedKeywords(setOf("spoilers"))
        }

        PolicySyncManager.keyStoreProviderForTesting = { target ->
            if (target === ctxA) ksA else ksB
        }

        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxA, passphrase, rest = rest))
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxB, passphrase, rest = rest))

        // Device A pushes initial rules without QR/PIN pairing
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        val syncA = PolicySyncManager.syncBidirectional(ctxA, rest = rest)
        assertTrue(syncA.success)

        // Verify server holds strictly v1: encrypted payload and never received cleartext or profile_id: null
        val storedRow = syncRecordsStore["$userId:policy_v2:global"]
        assertNotNull(storedRow)
        val rawCipher = storedRow!!.get("ciphertext").asString
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(rawCipher))
        assertFalse(rawCipher.contains("reddit.com"))
        assertFalse(rawCipher.contains("com.instagram.android"))
        assertTrue(devicePatches.none { it.has("profile_id") })

        // Device B runs syncBidirectional -> must pull Device A's rules AND push merged Device A + Device B rules
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        val syncB = PolicySyncManager.syncBidirectional(ctxB, rest = rest)
        assertTrue(syncB.success)
        assertTrue("Pre-sync snapshot must be saved automatically on MERGE pull", loaderB.hasPreSyncRuleSnapshot())

        assertEquals(setOf("com.instagram.android"), loaderB.loadBlockedApps())
        assertEquals(setOf("reddit.com", "news.ycombinator.com"), loaderB.loadBlockedWebsites())
        assertEquals(setOf("doomscroll", "spoilers"), loaderB.loadBlockedKeywords())
        assertTrue(loaderB.loadUnifiedBlockRules().any { it.id == "unified_a" })

        // Device A pulls again -> receives Device B's website & keyword cleanly without losing Device A's apps
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        val pullA = PolicySyncManager.syncNow(ctxA, PolicySyncManager.ApplyMode.MERGE, rest = rest)
        assertTrue(pullA.success)
        assertEquals(setOf("reddit.com", "news.ycombinator.com"), loaderA.loadBlockedWebsites())
        assertEquals(setOf("doomscroll", "spoilers"), loaderA.loadBlockedKeywords())
        assertEquals(setOf("com.instagram.android"), loaderA.loadBlockedApps())

        // Restore Device B's pre-sync snapshot -> reverts Device B cleanly back to its original local rules
        assertTrue(PolicySyncManager.restorePreSyncSnapshot(ctxB))
        assertEquals(setOf("news.ycombinator.com"), loaderB.loadBlockedWebsites())
        assertEquals(setOf("spoilers"), loaderB.loadBlockedKeywords())
        assertTrue(loaderB.loadBlockedApps().isEmpty())

        // HTTP 500 resilience: FORCE_REPLACE fails closed AND pushLocalPolicyToCloud refuses to overwrite server
        simulateSyncRecordsFailure = true
        val forceFail = PolicySyncManager.forcePullAndApply(ctxB, PolicySyncManager.ApplyMode.FORCE_REPLACE, rest = rest)
        assertFalse("FORCE_REPLACE must fail closed on HTTP 500", forceFail.success)
        assertEquals(setOf("news.ycombinator.com"), loaderB.loadBlockedWebsites())

        val pushAbort = PolicySyncManager.pushLocalPolicyToCloud(ctxB, mergeRemoteBeforePush = true, rest = rest)
        assertFalse("Push must abort when remote fetch returns HTTP 500", pushAbort)
        simulateSyncRecordsFailure = false

        // Server policy remained untouched during HTTP 500 abort
        val dekA = SyncCryptoEngine.decodeBase64(ksA.dekB64!!)
        val decryptedStillIntact = SyncCryptoEngine.decryptRecord(
            syncRecordsStore["$userId:policy_v2:global"]!!.get("ciphertext").asString,
            dekA,
            userId,
            "global"
        )
        val intactJson = JsonParser.parseString(decryptedStillIntact).asJsonObject
        val intactDomains = intactJson.getAsJsonArray("blocked_domains").map { it.asString }.toSet()
        assertEquals(setOf("reddit.com", "news.ycombinator.com"), intactDomains)
    }

    @Test
    fun extensionWebPackage_isolatesWebAndKeywordsFromUnifiedRules_andPreservesAndroidLayer2OnExtensionPush() = runBlocking {
        val (ctxAndroid, ksAndroid) = createDeviceEnv()
        val userId = "user-ext-bridge"
        val passphrase = "extension-bridge-pass"
        val session = SupabaseRest.Session(
            accessToken = "jwt-ext",
            refreshToken = "rt-ext",
            userId = userId,
            email = "bridge@amnishield.com",
            expiresAt = System.currentTimeMillis() + 3_600_000L
        )
        ksAndroid.saveSession(session)
        PolicySyncManager.keyStoreProviderForTesting = { ksAndroid }

        val loader = SavedPreferencesLoader(ctxAndroid).apply {
            setPersonalSyncEnabled(true)
            saveBlockedApps(setOf("com.snapchat.android"))
            saveBlockedWebsites(setOf("reddit.com"))
            saveBlockedKeywords(setOf("doomscroll"))
            saveAlwaysOnShieldsConfig(
                AlwaysOnShieldsConfig(
                    reels = ReelsGuardConfig(enabled = true, blockYoutubeShorts = true),
                    website = WebsiteGuardConfig(enabled = true, customDomains = listOf("9gag.com")),
                    keyword = KeywordGuardConfig(enabled = true, customKeywords = listOf("gossip"))
                ),
                syncToEngines = false
            )
            upsertAppBlockerScheduleRule(
                AppBlockScheduleRule(
                    id = "app_only_sched",
                    title = "App Night Block",
                    packageName = "com.discord",
                    blockerType = BlockerType.APP,
                    targets = listOf("com.discord"),
                    startMinute = 22 * 60,
                    endMinute = 6 * 60,
                    selectedDays = setOf(Calendar.MONDAY),
                    isEnabled = true
                )
            )
            upsertAppBlockerScheduleRule(
                AppBlockScheduleRule(
                    id = "web_sched",
                    title = "Workday Web",
                    packageName = "all",
                    blockerType = BlockerType.WEBSITE,
                    targets = listOf("facebook.com"),
                    targetWebsites = listOf("facebook.com"),
                    startMinute = 9 * 60,
                    endMinute = 17 * 60,
                    selectedDays = setOf(Calendar.MONDAY, Calendar.TUESDAY),
                    isEnabled = true
                )
            )
            saveUnifiedBlockRules(
                listOf(
                    UnifiedBlockRule(
                        id = "u_app_only",
                        name = "TikTok App Only",
                        appTargets = mapOf("com.zhiliaoapp.musically" to AppInterceptionLevel.BLOCK_ENTIRE_APP)
                    ),
                    UnifiedBlockRule(
                        id = "u_unscheduled_mixed",
                        name = "Unscheduled Mixed",
                        appTargets = mapOf("com.twitter.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                        blockedDomains = listOf("https://www.X.com/"),
                        blockedKeywords = listOf("Politics"),
                        rulePasswordHash = "secret-hash",
                        rulePasswordSalt = "secret-salt"
                    ),
                    UnifiedBlockRule(
                        id = "u_scheduled_mixed",
                        name = "Workday Video",
                        appTargets = mapOf("com.google.android.youtube" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                        blockedDomains = listOf("youtube.com"),
                        blockedKeywords = listOf("shorts"),
                        weeklySchedules = listOf(
                            WeeklyScheduleTrigger(
                                id = "trig_1",
                                daysOfWeek = setOf(Calendar.MONDAY, Calendar.WEDNESDAY),
                                startTimeMinutes = 9 * 60,
                                endTimeMinutes = 17 * 60
                            )
                        )
                    )
                ),
                syncToEngines = false
            )
        }

        // Verify exported payload keeps top-level Android fields clean AND builds isolated extension_web_package
        val exported = PolicySyncManager.exportLocalPolicyPayload(ctxAndroid)
        assertEquals(setOf("reddit.com"), exported.getAsJsonArray("blocked_domains").map { it.asString }.toSet())
        assertEquals(setOf("doomscroll"), exported.getAsJsonArray("blocked_keywords").map { it.asString }.toSet())

        val extPkg = exported.getAsJsonObject("extension_web_package")
        assertNotNull(extPkg)

        // Unscheduled active web/keyword targets (direct + website/keyword shields + unscheduled unified rule)
        // must be present; scheduled unified rule (`youtube.com`, `shorts`) must NOT leak into always-on lists.
        val extDomains = extPkg.getAsJsonArray("always_on_domains").map { it.asString }.toSet()
        assertEquals(setOf("reddit.com", "9gag.com", "x.com"), extDomains)

        val extKeywords = extPkg.getAsJsonArray("always_on_keywords").map { it.asString }.toSet()
        assertEquals(setOf("doomscroll", "gossip", "politics"), extKeywords)

        // Extension schedules include WEBSITE/KEYWORD schedules + isolated projections from scheduled unified rule,
        // and strictly EXCLUDE APP schedules (`app_only_sched`).
        val extSchedules = extPkg.getAsJsonArray("schedules").map { it.asJsonObject }
        assertTrue(extSchedules.none { it.get("blockerType").asString == "APP" })
        assertTrue(extSchedules.any { it.get("id").asString == "web_sched" })
        val unifiedWebSched = extSchedules.firstOrNull { it.get("id").asString == "unified_web_u_scheduled_mixed_0" }
        assertNotNull(unifiedWebSched)
        assertEquals("WEBSITE", unifiedWebSched!!.get("blockerType").asString)
        assertEquals(listOf("youtube.com"), unifiedWebSched.getAsJsonArray("targetWebsites").map { it.asString })
        val unifiedKwSched = extSchedules.firstOrNull { it.get("id").asString == "unified_kw_u_scheduled_mixed_0" }
        assertNotNull(unifiedKwSched)
        assertEquals("KEYWORD", unifiedKwSched!!.get("blockerType").asString)
        assertEquals(listOf("shorts"), unifiedKwSched.getAsJsonArray("targetKeywords").map { it.asString })

        // unified_web_rules excludes app-only rule and strips all appTargets/secrets
        val unifiedWebRules = extPkg.getAsJsonArray("unified_web_rules").map { it.asJsonObject }
        assertEquals(2, unifiedWebRules.size)
        assertTrue(unifiedWebRules.none { it.get("id").asString == "u_app_only" })
        unifiedWebRules.forEach { entry ->
            assertFalse(entry.has("appTargets"))
            assertFalse(entry.has("rulePasswordHash"))
            assertFalse(entry.has("rulePasswordSalt"))
        }

        // Now unlock vault on Android, push initial payload, and simulate Browser Extension pushing Layer 1 + Layer 3 update
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxAndroid, passphrase, rest = rest))
        assertTrue(PolicySyncManager.pushLocalPolicyToCloud(ctxAndroid, mergeRemoteBeforePush = false, rest = rest))

        val dek = SyncCryptoEngine.decodeBase64(ksAndroid.dekB64!!)
        val extPayload = JsonObject().apply {
            addProperty("schema_version", 2)
            addProperty("schema_minor", 1)
            addProperty("payload_version", "2.1")
            add("blocked_domains", JsonArray().apply {
                add("reddit.com")
                add("twitch.tv")
            })
            add("blocked_keywords", JsonArray().apply {
                add("doomscroll")
                add("clickbait")
            })
            add("blocked_desktop_apps", JsonArray().apply { add("steam.exe") })
            // Extension preserves Layer 2 fields untouched OR omits them; here test omits unified_rules/always_on_shields
        }
        val extCipher = SyncCryptoEngine.encryptRecord(extPayload.toString(), dek, userId, "global")
        syncRecordsStore["$userId:policy_v2:global"] = JsonObject().apply {
            addProperty("user_id", userId)
            addProperty("namespace", "policy_v2")
            addProperty("record_key", "global")
            addProperty("ciphertext", extCipher)
            addProperty("version", System.currentTimeMillis() + 5000L)
            addProperty("deleted", false)
        }

        // Android pulls Extension update via MERGE -> gains Extension's twitch.tv & clickbait while keeping Layer 2 & Layer 3 intact
        val pullResult = PolicySyncManager.syncNow(ctxAndroid, PolicySyncManager.ApplyMode.MERGE, rest = rest)
        assertTrue(pullResult.success)

        // Domains & keywords strictly isolated (no cross-contamination)
        val androidDomains = loader.loadBlockedWebsites()
        val androidKeywords = loader.loadBlockedKeywords()
        assertEquals(setOf("reddit.com", "twitch.tv"), androidDomains)
        assertEquals(setOf("doomscroll", "clickbait"), androidKeywords)
        assertFalse(androidDomains.contains("clickbait"))
        assertFalse(androidKeywords.contains("twitch.tv"))

        // Layer 2 Android fields untouched
        assertEquals(setOf("com.snapchat.android"), loader.loadBlockedApps())
        assertEquals(3, loader.loadUnifiedBlockRules().size)
        assertTrue(loader.loadAlwaysOnShieldsConfig().reels.enabled)

        // Layer 3 Desktop passthrough preserved on next Android export
        val reExported = PolicySyncManager.exportLocalPolicyPayload(ctxAndroid)
        assertEquals(listOf("steam.exe"), reExported.getAsJsonArray("blocked_desktop_apps").map { it.asString })
    }

    @Test
    fun richUnifiedBlockRule_roundTripsLosslessly_enablesShortform_andReportsAccurateConvergedCounts() = runBlocking {
        val (ctxA, ksA) = createDeviceEnv()
        val (ctxB, ksB) = createDeviceEnv()
        val userId = "user-unified-rich"
        val passphrase = "rich-unified-passphrase"
        val session = SupabaseRest.Session(
            accessToken = "jwt-unified-rich",
            refreshToken = "rt-unified-rich",
            userId = userId,
            email = "rich@amnishield.com",
            expiresAt = System.currentTimeMillis() + 3_600_000L
        )
        ksA.saveSession(session)
        ksB.saveSession(session)
        PolicySyncManager.keyStoreProviderForTesting = { target -> if (target === ctxA) ksA else ksB }

        val loaderA = SavedPreferencesLoader(ctxA).apply { setPersonalSyncEnabled(true) }
        val loaderB = SavedPreferencesLoader(ctxB).apply { setPersonalSyncEnabled(true) }
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxA, passphrase, rest = rest))
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctxB, passphrase, rest = rest))

        val richRule = UnifiedBlockRule(
            id = "rich_all_in_one_1",
            name = "Deep Focus Package",
            status = BlockRuleStatus.ACTIVE,
            appTargets = mapOf(
                "com.instagram.android" to AppInterceptionLevel.BLOCK_SHORTFORM_ONLY,
                "com.zhiliaoapp.musically" to AppInterceptionLevel.BLOCK_ENTIRE_APP
            ),
            blockedDomains = listOf("youtube.com", "reddit.com"),
            blockedKeywords = listOf("shorts", "trending"),
            includeInBrowserShortform = true,
            weeklySchedules = listOf(
                WeeklyScheduleTrigger(
                    id = "sched_morning",
                    daysOfWeek = setOf(Calendar.MONDAY, Calendar.TUESDAY),
                    startTimeMinutes = 8 * 60,
                    endTimeMinutes = 12 * 60
                ),
                WeeklyScheduleTrigger(
                    id = "sched_evening",
                    daysOfWeek = setOf(Calendar.FRIDAY),
                    startTimeMinutes = 20 * 60,
                    endTimeMinutes = 23 * 60
                )
            ),
            screenTimeLimits = listOf(ScreenTimeLimitTrigger(id = "stl_rich", period = LimitPeriod.DAILY, maxMinutes = 15)),
            openLimits = listOf(OpenLimitTrigger(id = "ol_rich", period = LimitPeriod.HOURLY, maxLaunches = 3)),
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.TYPE_OVER_TEXT,
                customOrRandomText = "I stay focused on my real priorities",
                maxPauseDurationMinutes = 15
            ),
            interceptionStyle = BlockInterceptionStyle.MINDFUL_BREATHING_PAUSE,
            shortformInterceptionStyle = ShortformInterceptionStyle.WARNING_SCREEN,
            customWarningMessage = "Stay mindful of your time."
        )
        loaderA.saveUnifiedBlockRules(listOf(richRule), syncToEngines = false)

        // Simulate Extension already stored 110 domains and 0 unified_rules in policy_v2:global
        val dek = SyncCryptoEngine.decodeBase64(ksA.dekB64!!)
        val extOnlyDomains = JsonArray().apply {
            (1..110).forEach { idx -> add("site$idx.example.com") }
        }
        val extInitialPayload = JsonObject().apply {
            addProperty("schema_version", 2)
            addProperty("schema_minor", 1)
            addProperty("payload_version", "2.1")
            add("blocked_domains", extOnlyDomains)
            add("blocked_keywords", JsonArray())
            add("schedules", JsonArray())
        }
        syncRecordsStore["$userId:policy_v2:global"] = JsonObject().apply {
            addProperty("user_id", userId)
            addProperty("namespace", "policy_v2")
            addProperty("record_key", "global")
            addProperty("ciphertext", SyncCryptoEngine.encryptRecord(extInitialPayload.toString(), dek, userId, "global"))
            addProperty("version", System.currentTimeMillis())
            addProperty("deleted", false)
        }

        // Android A runs syncBidirectional -> merges 110 Extension domains + pushes Android A's UnifiedBlockRule
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        val syncSummaryA = PolicySyncManager.syncBidirectional(ctxA, rest = rest)
        assertTrue(syncSummaryA.success)
        assertEquals(1, syncSummaryA.unifiedRulesCount)
        assertEquals(110, syncSummaryA.websitesCount)
        assertTrue("Summary message must report 1 all-in-one rule", syncSummaryA.message.contains("1 all-in-one"))

        // Android B pulls from cloud -> receives full rich UnifiedBlockRule AND 110 domains AND enables shortform ReelBlocker
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        val pullB = PolicySyncManager.syncNow(ctxB, PolicySyncManager.ApplyMode.MERGE, rest = rest)
        assertTrue(pullB.success)
        assertEquals(1, pullB.unifiedRulesCount)
        assertEquals(110, loaderB.loadBlockedWebsites().size)
        assertTrue(loaderB.isReelBlockerEnabled())

        val syncedRule = loaderB.loadUnifiedBlockRules().firstOrNull { it.id == "rich_all_in_one_1" }
        assertNotNull(syncedRule)
        assertEquals("Deep Focus Package", syncedRule!!.name)
        assertEquals(2, syncedRule.weeklySchedules.size)
        assertEquals(PauseOptionType.TYPE_OVER_TEXT, syncedRule.pauseOption.type)
        assertEquals(BlockInterceptionStyle.MINDFUL_BREATHING_PAUSE, syncedRule.interceptionStyle)
        assertEquals(ShortformInterceptionStyle.WARNING_SCREEN, syncedRule.shortformInterceptionStyle)
        assertEquals("Stay mindful of your time.", syncedRule.customWarningMessage)
        assertEquals(AppInterceptionLevel.BLOCK_SHORTFORM_ONLY, syncedRule.appTargets["com.instagram.android"])
        assertEquals(AppInterceptionLevel.BLOCK_ENTIRE_APP, syncedRule.appTargets["com.zhiliaoapp.musically"])
        assertEquals(listOf("youtube.com", "reddit.com"), syncedRule.blockedDomains)
        assertEquals(listOf("shorts", "trending"), syncedRule.blockedKeywords)
        assertTrue(syncedRule.includeInBrowserShortform)
        assertEquals(15, syncedRule.screenTimeLimits.first().maxMinutes)
        assertEquals(3, syncedRule.openLimits.first().maxLaunches)
    }

    private fun registerRoutes(http: HttpServer) {
        http.createContext("/rest/v1/profiles") { ex ->
            requestCount.incrementAndGet()
            val uid = extractEqParam(ex.requestURI.rawQuery, "id").ifBlank { "user-unknown" }
            val resp = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("id", uid)
                    addProperty("is_premium", false)
                    addProperty("workspace_mode", "unified")
                    addProperty("is_developer_admin", false)
                })
            }
            sendJson(ex, 200, resp.toString())
        }

        http.createContext("/rest/v1/vault") { ex ->
            requestCount.incrementAndGet()
            when (ex.requestMethod) {
                "GET" -> {
                    val uid = extractEqParam(ex.requestURI.rawQuery, "user_id")
                    val row = vaultStore[uid]
                    val arr = JsonArray().apply { if (row != null) add(row) }
                    sendJson(ex, 200, arr.toString())
                }
                "POST" -> {
                    val arr = gson.fromJson(ex.requestBody.bufferedReader().readText(), JsonArray::class.java)
                    arr.forEach { el ->
                        val obj = el.asJsonObject
                        vaultStore[obj.get("user_id").asString] = obj
                    }
                    sendJson(ex, 201, "")
                }
                else -> sendJson(ex, 405, "")
            }
        }

        http.createContext("/rest/v1/sync_records") { ex ->
            requestCount.incrementAndGet()
            if (simulateSyncRecordsFailure) {
                sendJson(ex, 500, """{"error":"simulated_failure"}""")
                return@createContext
            }
            when (ex.requestMethod) {
                "GET" -> {
                    val uid = extractEqParam(ex.requestURI.rawQuery, "user_id")
                    val arr = JsonArray()
                    syncRecordsStore.entries
                        .filter { it.key.startsWith("$uid:") }
                        .forEach { arr.add(it.value) }
                    sendJson(ex, 200, arr.toString())
                }
                "POST" -> {
                    val arr = gson.fromJson(ex.requestBody.bufferedReader().readText(), JsonArray::class.java)
                    arr.forEach { el ->
                        val obj = el.asJsonObject
                        val uid = obj.get("user_id").asString
                        val ns = obj.get("namespace").asString
                        val rk = obj.get("record_key").asString
                        syncRecordsStore["$uid:$ns:$rk"] = obj
                    }
                    sendJson(ex, 201, "")
                }
                else -> sendJson(ex, 405, "")
            }
        }

        http.createContext("/rest/v1/devices") { ex ->
            requestCount.incrementAndGet()
            when (ex.requestMethod) {
                "GET" -> sendJson(ex, 200, "[]")
                "POST", "PATCH" -> {
                    val bodyText = ex.requestBody.bufferedReader().readText()
                    if (bodyText.isNotBlank()) {
                        runCatching { gson.fromJson(bodyText, JsonObject::class.java) }
                            .getOrNull()
                            ?.let { devicePatches.add(it) }
                    }
                    sendJson(ex, 204, "")
                }
                else -> sendJson(ex, 405, "")
            }
        }
    }

    private fun extractEqParam(rawQuery: String?, key: String): String {
        if (rawQuery.isNullOrBlank()) return ""
        return rawQuery.split("&")
            .firstOrNull { it.startsWith("$key=eq.") }
            ?.removePrefix("$key=eq.")
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
            .orEmpty()
    }

    private fun sendJson(ex: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.add("Content-Type", "application/json")
        if (status == 204 || bytes.isEmpty()) {
            ex.sendResponseHeaders(status, -1)
        } else {
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        ex.close()
    }
}
