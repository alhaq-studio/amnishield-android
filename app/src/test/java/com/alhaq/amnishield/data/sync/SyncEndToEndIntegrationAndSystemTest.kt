package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.data.db.ScreenTimeLimitRule
import com.alhaq.amnishield.premium.LicensePayload
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Pillars 1, 2 & 3:
 * - Unit Testing: SyncCryptoEngine boundaries, SecureKeyStore session lifecycle, PolicySyncManager parsers, PremiumManager state reset.
 * - Integration Testing: Real local HTTP server (`HttpServer`) testing SupabaseRest + SyncCryptoEngine + PolicySyncManager + AmniShieldRuleDatabase + RealtimeClient teardown.
 * - System Testing: Cross-platform golden cryptographic & PolicyPayload v2.1 wire vectors shared with Browser Extension & Web Console.
 */
class SyncEndToEndIntegrationAndSystemTest {

    private var server: HttpServer? = null
    private lateinit var baseUrl: String

    // Simulated in-memory cloud tables for local HTTP integration tests
    private val vaultStore = ConcurrentHashMap<String, JsonObject>()
    private val syncRecordsStore = ConcurrentHashMap<String, JsonObject>()
    private val devicesStore = ConcurrentHashMap<String, JsonObject>()
    private val pairingTokens = ConcurrentHashMap<String, String>() // pin -> deviceId
    private val deletedUsers = ConcurrentHashMap.newKeySet<String>()

    @Before
    fun setUp() {
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        AmniShieldRuleDatabase.clearInstances()
        PolicySyncManager.broadcastListenerForTesting = null
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null
        RealtimeClient.disconnectAll()

        vaultStore.clear()
        syncRecordsStore.clear()
        devicesStore.clear()
        pairingTokens.clear()
        deletedUsers.clear()

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.executor = Executors.newCachedThreadPool()
        registerMockSupabaseRoutes(http)
        http.start()
        server = http
        baseUrl = "http://127.0.0.1:${http.address.port}"
    }

    @After
    fun tearDown() {
        PolicySyncManager.broadcastListenerForTesting = null
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null
        RealtimeClient.disconnectAll()
        AmniShieldRuleDatabase.clearInstances()
        server?.stop(0)
        server = null
    }

    private fun createDeviceEnv(): Triple<Context, MutableMap<String, InMemorySharedPreferences>, MutableList<String>> {
        val store = mutableMapOf<String, InMemorySharedPreferences>()
        val broadcasts = mutableListOf<String>()
        val ctx = object : ContextWrapper(null) {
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
        return Triple(ctx, store, broadcasts)
    }

    // =========================================================================
    // PILLAR 1: UNIT TESTING (Isolated Component Boundaries & Edge Cases)
    // =========================================================================

    @Test
    fun `UNIT - SyncCryptoEngine enforces strict parameter boundaries, iteration clamping, and Unicode fidelity`() {
        val validSalt = SyncCryptoEngine.generateSalt()
        val validDek = SyncCryptoEngine.generateDek()
        assertEquals(16, validSalt.size)
        assertEquals(32, validDek.size)

        // Reject empty passphrase & short salt
        assertThrowsIllegalArg { SyncCryptoEngine.deriveKek("", validSalt) }
        assertThrowsIllegalArg { SyncCryptoEngine.deriveKek("passphrase", ByteArray(4)) }

        // Iteration clamping: values < 100k clamp to 100k; values > 2M clamp to 2M
        val kekBelowMin = SyncCryptoEngine.deriveKek("same-pass", validSalt, 50)
        val kekAtMin = SyncCryptoEngine.deriveKek("same-pass", validSalt, SyncCryptoEngine.MIN_KDF_ITERATIONS)
        assertArrayEquals("Iterations below 100k must clamp to MIN_KDF_ITERATIONS", kekAtMin, kekBelowMin)

        // Reject invalid key sizes & blank AAD identifiers
        assertThrowsIllegalArg { SyncCryptoEngine.wrapDek(ByteArray(16), kekAtMin, "user-1") }
        assertThrowsIllegalArg { SyncCryptoEngine.wrapDek(validDek, ByteArray(16), "user-1") }
        assertThrowsIllegalArg { SyncCryptoEngine.wrapDek(validDek, kekAtMin, "   ") }
        assertThrowsIllegalArg { SyncCryptoEngine.encryptRecord("{}", validDek, "", "default") }
        assertThrowsIllegalArg { SyncCryptoEngine.encryptRecord("{}", validDek, "user-1", " ") }
        assertThrowsIllegalArg { SyncCryptoEngine.decodeBase64("   ") }

        // Envelope detector edge cases
        assertFalse(SyncCryptoEngine.isEncryptedEnvelope(null))
        assertFalse(SyncCryptoEngine.isEncryptedEnvelope(""))
        assertFalse(SyncCryptoEngine.isEncryptedEnvelope("plain:{\"a\":1}"))
        assertFalse(SyncCryptoEngine.isEncryptedEnvelope("v2:abc:def"))
        assertFalse(SyncCryptoEngine.isEncryptedEnvelope("v1::def"))

        // Unicode / Arabic / RTL JSON fidelity
        val unicodeJson = """{"title":"حماية التركيز - AmniShield","keywords":["قمار","رهان","focus"]}"""
        val enc = SyncCryptoEngine.encryptRecord(unicodeJson, validDek, "user-rtl", "master")
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(enc))
        assertEquals(unicodeJson, SyncCryptoEngine.decryptRecord(enc, validDek, "user-rtl", "master"))
    }

    @Test
    fun `UNIT - SecureKeyStore persists session metadata, generates stable UUID deviceId, and wipes secrets on clear`() {
        val backingPrefs = InMemorySharedPreferences()
        val ks1 = SecureKeyStore.createForTesting(backingPrefs)
        val generatedDeviceId = ks1.deviceId
        assertTrue("Generated deviceId must be non-blank UUID", generatedDeviceId.length >= 32)

        val ks2 = SecureKeyStore.createForTesting(backingPrefs)
        assertEquals("deviceId must remain stable across instances", generatedDeviceId, ks2.deviceId)

        val session = SupabaseRest.Session(
            accessToken = "jwt-access-xyz",
            refreshToken = "jwt-refresh-xyz",
            userId = "uid-999",
            email = "unit@amnishield.com",
            expiresAt = 1_900_000_000_000L
        )
        ks1.saveSession(session)
        ks1.dekB64 = SyncCryptoEngine.encodeBase64(SyncCryptoEngine.generateDek())

        assertEquals("jwt-access-xyz", ks2.accessToken)
        assertEquals("jwt-refresh-xyz", ks2.refreshToken)
        assertEquals("uid-999", ks2.userId)
        assertEquals("unit@amnishield.com", ks2.userEmail)
        assertEquals(1_900_000_000_000L, ks2.expiresAt)
        assertNotNull(ks2.dekB64)

        ks2.clear()
        assertNull(ks1.accessToken)
        assertNull(ks1.refreshToken)
        assertNull(ks1.userId)
        assertNull(ks1.userEmail)
        assertEquals(0L, ks1.expiresAt)
        assertNull(ks1.dekB64)
    }

    @Test
    fun `UNIT - PolicySyncManager parsers handle malformed inputs, preserve local PIN secrets, and reset PremiumManager`() {
        // Day parser boundaries
        assertEquals(Calendar.SUNDAY, PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("0")))
        assertEquals(Calendar.SUNDAY, PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("1")))
        assertEquals(Calendar.SATURDAY, PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("7")))
        assertNull(PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("8")))
        assertNull(PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("-1")))
        assertEquals(Calendar.WEDNESDAY, PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("\"we\"")))
        assertNull(PolicySyncManager.parseDayOfWeekElement(JsonParser.parseString("\"invalid_day\"")))

        // Preserve local rulePasswordHash & customPinHash when remote omits them during MERGE
        val existingRule = UnifiedBlockRule(
            id = "u_keep_secret",
            name = "Old Name",
            rulePasswordHash = "local_pbkdf2_hash",
            rulePasswordSalt = "local_salt"
        )
        val parsedUnified = PolicySyncManager.parseUnifiedBlockRuleFromJson(
            JsonParser.parseString("""{"id":"u_keep_secret","name":"Updated Name","blockedDomains":["x.com"]}""").asJsonObject,
            mapOf("u_keep_secret" to existingRule)
        )
        assertNotNull(parsedUnified)
        assertEquals("Updated Name", parsedUnified!!.name)
        assertEquals("local_pbkdf2_hash", parsedUnified.rulePasswordHash)
        assertEquals("local_salt", parsedUnified.rulePasswordSalt)

        val existingShields = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    customPinHash = "shield_secret_hash",
                    customPinSalt = "shield_secret_salt"
                )
            )
        )
        val parsedShields = PolicySyncManager.parseAlwaysOnShieldsFromJson(
            JsonParser.parseString("""{"reels":{"enabled":true,"dailyReelLimit":20,"lockConfig":{"mode":"CUSTOM_PIN"}}}""").asJsonObject,
            existingShields
        )
        assertNotNull(parsedShields)
        assertEquals(20, parsedShields!!.reels.dailyReelLimit)
        assertEquals("shield_secret_hash", parsedShields.reels.lockConfig.customPinHash)

        // PremiumManager.removeLicenseKey() must reset both license key AND is_premium flag
        val (ctx, _, _) = createDeviceEnv()
        val loader = SavedPreferencesLoader(ctx)
        val pm = PremiumManager(ctx)
        val validKey = signTestEcdsaLicense(
            LicensePayload(email = "pro@amnishield.com", type = "lifetime", expires = System.currentTimeMillis() + 86_400_000L, version = 1)
        )
        assertTrue(pm.redeemLicenseKey(validKey))
        assertTrue(loader.isPremiumUser())
        assertTrue(pm.isLicenseKeyValid())

        pm.removeLicenseKey()
        assertFalse("removeLicenseKey must reset is_premium to false", loader.isPremiumUser())
        assertNull(loader.getLicenseKey())
    }

    // =========================================================================
    // PILLAR 2: INTEGRATION TESTING (Local HTTP Server + Multi-Module Pipeline)
    // =========================================================================

    @Test
    fun `INTEGRATION - Multi-device E2EE Vault, Pairing RPCs, Encrypted SyncRecords, SQLite StateFlow, and Account Deletion over HTTP`() = runBlocking {
        val rest = SupabaseRest(baseUrl = baseUrl, anonKey = "test-anon-key")
        val sessionA = SupabaseRest.Session(
            accessToken = "jwt-user-alpha",
            refreshToken = "rt-user-alpha",
            userId = "user-alpha-uuid",
            email = "alpha@amnishield.com",
            expiresAt = System.currentTimeMillis() + 3_600_000L
        )

        // --- Device A: Initialize E2EE Vault & Create Pairing Session ---
        val (ctxA, _, _) = createDeviceEnv()
        val ksA = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        ksA.saveSession(sessionA)
        PolicySyncManager.keyStoreProviderForTesting = { ksA }

        val unlockedA = PolicySyncManager.initializeOrUnlockVault(
            context = ctxA,
            passphrase = "CorrectHorseBatteryStaple!99",
            sessionOverride = sessionA,
            rest = rest
        )
        assertTrue("Device A must initialize and cache E2EE vault DEK", unlockedA)
        assertNotNull(ksA.dekB64)
        assertTrue("Cloud vault row must exist for user-alpha-uuid", vaultStore.containsKey("user-alpha-uuid"))

        val pairSession = rest.createPairingSession(
            session = sessionA,
            deviceName = "Pixel 9 Pro",
            platform = "android",
            policyPayload = JsonObject().apply { addProperty("schema_version", 2) }
        )
        assertTrue(pairSession.success)
        assertEquals(6, pairSession.pairingToken?.length)

        // --- Device B: Claim Pairing PIN, Unlock SAME Vault, and Pull PolicyPayload v2.1 ---
        val (ctxB, _, broadcastsB) = createDeviceEnv()
        val ksB = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        ksB.saveSession(sessionA)

        val claimRes = rest.claimPairingToken(
            token = pairSession.pairingToken!!,
            deviceName = "Galaxy Tab S9",
            platform = "android",
            claimingUserId = sessionA.userId,
            currentDeviceId = ksB.deviceId,
            accessToken = sessionA.accessToken
        )
        assertTrue("First claim of valid PIN must succeed", claimRes.success)
        assertEquals(pairSession.deviceId, claimRes.deviceId)

        // Replay of the same PIN must fail atomically
        val replayRes = rest.claimPairingToken(
            token = pairSession.pairingToken,
            deviceName = "Attacker Clone",
            platform = "android",
            accessToken = sessionA.accessToken
        )
        assertFalse("Replayed PIN must be rejected", replayRes.success)
        assertEquals("ERR_INVALID_PIN", replayRes.errorCode)

        // Unauthenticated claim must fail immediately without network mutation
        val unauthClaim = rest.claimPairingToken(token = "123456", deviceName = "Anon", accessToken = null)
        assertFalse(unauthClaim.success)
        assertEquals("ERR_AUTH_REQUIRED", unauthClaim.errorCode)

        // Wrong passphrase on Device B must fail to unwrap vault DEK
        PolicySyncManager.keyStoreProviderForTesting = { ksB }
        val wrongUnlock = PolicySyncManager.initializeOrUnlockVault(
            context = ctxB,
            passphrase = "WrongPassphrase!000",
            sessionOverride = sessionA,
            rest = rest
        )
        assertFalse("Wrong passphrase must fail GCM authentication", wrongUnlock)
        assertNull(ksB.dekB64)

        // Correct passphrase on Device B unwraps the exact same 32-byte DEK as Device A
        val rightUnlock = PolicySyncManager.initializeOrUnlockVault(
            context = ctxB,
            passphrase = "CorrectHorseBatteryStaple!99",
            sessionOverride = sessionA,
            rest = rest
        )
        assertTrue(rightUnlock)
        assertEquals("Device A and Device B must unwrap identical DEK", ksA.dekB64, ksB.dekB64)

        // Seed rich PolicyPayload v2.1 on Device A and push encrypted sync_records over HTTP
        val prefsA = SavedPreferencesLoader(ctxA)
        prefsA.saveBlockedWebsites(setOf("distract.io", "reels.example"))
        prefsA.saveBlockedKeywords(setOf("gamble", "slots"))
        prefsA.saveUnifiedBlockRules(
            listOf(
                UnifiedBlockRule(
                    id = "int_unified_1",
                    name = "Integration Focus Rule",
                    appTargets = mapOf("com.instagram.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                    blockedDomains = listOf("distract.io"),
                    screenTimeLimits = listOf(ScreenTimeLimitTrigger(id = "st_int", period = LimitPeriod.DAILY, maxMinutes = 25))
                )
            ),
            syncToEngines = false
        )
        AmniShieldRuleDatabase.getInstance(ctxA).upsertScreenTimeLimitRules(
            listOf(
                ScreenTimeLimitRule(
                    id = "st_direct_1",
                    packageName = "com.zhiliaoapp.musically",
                    limitMinutes = 15,
                    timePeriod = "DAILY"
                )
            )
        )

        val exportedA = PolicySyncManager.exportLocalPolicyPayload(ctxA)
        val dekBytes = SyncCryptoEngine.decodeBase64(ksA.dekB64!!)
        val pushed = rest.pushUserCloudPolicy(sessionA, ksA.deviceId, "Pixel 9 Pro", exportedA, dekBytes)
        assertTrue(pushed)

        val storedSyncRow = syncRecordsStore["${sessionA.userId}:policy_v2:default"]
        assertNotNull("Encrypted sync_records entry must be stored", storedSyncRow)
        val rawCipher = storedSyncRow!!.get("ciphertext").asString
        assertTrue("Wire ciphertext must use v1 AES-GCM envelope", SyncCryptoEngine.isEncryptedEnvelope(rawCipher))
        assertFalse("Wire ciphertext must NEVER leak plaintext domains", rawCipher.contains("distract.io"))

        // Device B fetches & decrypts from sync_records and applies into local storage + SQLite
        val fetchedOnB = rest.fetchUserCloudPolicy(sessionA, preferredDeviceId = null, dekBytes = dekBytes)
        assertNotNull(fetchedOnB)
        PolicySyncManager.broadcastListenerForTesting = { broadcastsB.add(it) }
        val summaryB = PolicySyncManager.applyPolicyPayload(ctxB, fetchedOnB!!, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        assertTrue(summaryB.success)

        val prefsB = SavedPreferencesLoader(ctxB)
        assertEquals(setOf("distract.io", "reels.example"), prefsB.loadBlockedWebsites())
        assertEquals(setOf("gamble", "slots"), prefsB.loadBlockedKeywords())
        assertEquals(1, prefsB.loadUnifiedBlockRules().size)
        assertTrue(
            AmniShieldRuleDatabase.getInstance(ctxB).appBlockRulesFlow.value.any {
                it.groupId == "int_unified_1" && it.packageName == "com.instagram.android"
            }
        )
        assertTrue(broadcastsB.contains(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER))

        // Account deletion + full sign-out teardown integration
        val rtClient = RealtimeClient(sessionA.userId, sessionA.accessToken, onChange = {}, anonKey = "test-anon-key")
        rtClient.start()
        assertTrue(RealtimeClient.getActiveClientCount() > 0)

        assertTrue("deleteAccount Edge Function must return true", rest.deleteAccount(sessionA))
        assertTrue(deletedUsers.contains(sessionA.userId))

        PolicySyncManager.clearSessionOnSignOut(ctxB)
        assertNull(ksB.accessToken)
        assertNull(ksB.dekB64)
        assertEquals(0, RealtimeClient.getActiveClientCount())
    }

    // =========================================================================
    // PILLAR 3: SYSTEM TESTING (Cross-Platform Wire Vector Compatibility)
    // =========================================================================

    @Test
    fun `SYSTEM - Cross-platform WebCrypto golden vectors unwrap DEK, decrypt PolicyPayload v2_1, and verify 600k Master PIN`() {
        // Golden vectors generated by Browser Extension / Web Portal WebCrypto engine
        val userId = "550e8400-e29b-41d4-a716-446655440000"
        val passphrase = "AmniShield-CrossPlatform-Vault-Passphrase-2026!"
        val saltB64 = "AQIDBAUGBwgJCgsMDQ4PEA=="
        val expectedDekB64 = "DRQbIikwNz5FTFNaYWhvdn2Ei5KZoKeutbzDytHY3+Y="
        val webWrappedDek = "v1:FRYXGBkaGxwdHh8g:wTAfaCqNrKYu4Z+bQyGeBOiG4ZJ2+rNuARMpybhClAvEu7G5TLh1EchUfmVJHdV/"
        val webPinHashV3 = "v3\$600000\$CQgHBgUEAwIBAAsMDQ4PEA\$F4QiDn6Ok1XxhpZDjMNk5kLQsoPlmxCeUv0y8KKIz_U"
        val webEncryptedRecord =
            "v1:KSorLC0uLzAxMjM0:UTUW8WlDfraJn8URWmh55Ot1NPr+2Np0vdILk3gp4SbJ/f3Q2xDtX6nO1kVjw+fGxgn7StOZWiqegnsGSsilY9OYUGKUQe3KirPd6N3RL15t3JSHoNE69vT73nAcye+IZgajHpWs5wXEdqkxvZg5G3PvK5ZtfVJBY+iABnoWleWLirwTwHn09VT85ff6QTHtDpFPwbI6kr0aOLTrj/mN+gXI/yb0oKA6+BAWwlsmhgvUgGJcqZJx+TjEDE5oQLtYkiD6IkL+yEDj+6/q/frGbLne/lrePOhp/EsFkIwMPRJsSU7WkvufGI/XmF/qJN/zkfa35LrBCkdPkZLgz+s9yzbDJsdPI3Vg4nB/X7foxmr2Yo2By48g4GGo2mrTbgsKhV70i6OOF/MOulT6hgVPl0UqCpORpUaTicL6osKlBeYZCWuK9rUTIsCScfYo4RxYuL65aHFpSPJAdRxF8xhqcPYnPAeb0CSX5gvYN/kf6LahjHg9M39n+pgJqbZpifqOQxQGzSodlHJ5XavnjBoMKM1uUZ5ovWp79dAdEX9oY0ZwkGULdjq0cMPgfzVPBEJSJYRoO7QZOKodPhdqP0uUoadlNFl4aDb1SoadsvifYyBay4qrmwNVfx6eELD++IIGNOJLtUdfDaYU+Ene/czpG/PdngXul+7d8m3uX413CvqaBopq6VjRl0neOGubsBsEvSSsp+B2o0+3eDHR7eOcuyFDl/vBeapRvjknXOptV5NR75uib6s+X9kVwtqkuau/YVQBn0NAeRX2XJAbWxF9PrYrRdMVBQDbizhlzQ73MZ1uNO/yCKhRoDE11583TJoUKZ0ivdhGiT92mizKljNo7QEJxZgvKFHZl4KgHjEWRQJLYSEqo/kQm2zuKVjHsw+uZz/o86TR3os0ZnQgKqnLbqQOE+hv/GylyC0dE9EpkkcQiz2rx1YycVOmxhngmKARWw=="

        // 1. Derive KEK & unwrap WebCrypto-wrapped DEK on Android JVM
        val kek = SyncCryptoEngine.deriveKek(passphrase, SyncCryptoEngine.decodeBase64(saltB64), 600_000)
        val unwrappedDek = SyncCryptoEngine.unwrapDek(webWrappedDek, kek, userId)
        assertEquals(expectedDekB64, SyncCryptoEngine.encodeBase64(unwrappedDek))

        // 2. Decrypt WebCrypto-encrypted PolicyPayload v2.1 record on Android JVM
        val decryptedJson = SyncCryptoEngine.decryptRecord(webEncryptedRecord, unwrappedDek, userId, "default")
        val payloadObj = JsonParser.parseString(decryptedJson).asJsonObject
        assertEquals(2, payloadObj.get("schema_version").asInt)
        assertEquals("2.1", payloadObj.get("payload_version").asString)

        // 3. Apply decrypted payload & verify 600k WebCrypto Master PIN hash on Android
        val (ctx, _, _) = createDeviceEnv()
        val summary = PolicySyncManager.applyPolicyPayload(ctx, payloadObj, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        assertTrue(summary.success)

        val prefs = SavedPreferencesLoader(ctx)
        assertEquals(setOf("tiktok.com", "gambling.example"), prefs.loadBlockedWebsites())
        assertEquals(setOf("casino", "lootbox"), prefs.loadBlockedKeywords())
        assertEquals(1, prefs.loadAppBlockerScheduleRules().size)
        assertEquals(BlockerType.WEBSITE, prefs.loadAppBlockerScheduleRules()[0].blockerType)
        assertTrue("Android PasswordHasher must verify 600k URL-safe Base64 PIN from Extension/Web", PasswordHasher.verify("739182", webPinHashV3))
        assertTrue(prefs.verifyMasterPin("739182"))
        assertFalse(prefs.verifyMasterPin("000000"))
    }

    // =========================================================================
    // Mock Supabase HTTP Server Routes
    // =========================================================================

    private fun registerMockSupabaseRoutes(http: HttpServer) {
        val gson = Gson()
        http.createContext("/rest/v1/vault") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer jwt-")) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
                return@createContext
            }
            when (ex.requestMethod) {
                "GET" -> {
                    val uid = extractEqParam(ex.requestURI.rawQuery, "user_id")
                    val arr = JsonArray()
                    vaultStore[uid]?.let { arr.add(it) }
                    sendJson(ex, 200, arr.toString())
                }
                "POST" -> {
                    val body = ex.requestBody.bufferedReader().readText()
                    val arr = gson.fromJson(body, JsonArray::class.java)
                    for (el in arr) {
                        val obj = el.asJsonObject
                        vaultStore[obj.get("user_id").asString] = obj
                    }
                    sendJson(ex, 201, "")
                }
                else -> sendJson(ex, 405, "")
            }
        }

        http.createContext("/rest/v1/sync_records") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer jwt-")) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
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
                    val body = ex.requestBody.bufferedReader().readText()
                    val arr = gson.fromJson(body, JsonArray::class.java)
                    for (el in arr) {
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
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer jwt-")) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
                return@createContext
            }
            when (ex.requestMethod) {
                "GET" -> {
                    val arr = JsonArray()
                    devicesStore.values.forEach { arr.add(it) }
                    sendJson(ex, 200, arr.toString())
                }
                "POST", "PATCH" -> {
                    ex.requestBody.bufferedReader().readText()
                    sendJson(ex, 204, "")
                }
                else -> sendJson(ex, 405, "")
            }
        }

        http.createContext("/rest/v1/rpc/create_pairing_session") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer jwt-")) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
                return@createContext
            }
            val body = gson.fromJson(ex.requestBody.bufferedReader().readText(), JsonObject::class.java)
            val devId = "dev-paired-001"
            val pin = "482910"
            pairingTokens[pin] = devId
            devicesStore[devId] = JsonObject().apply {
                addProperty("id", devId)
                addProperty("owner_id", "user-alpha-uuid")
                addProperty("is_managed", false)
                add("policy_payload", body.get("p_policy_payload"))
            }
            val resp = JsonObject().apply {
                addProperty("success", true)
                addProperty("device_id", devId)
                addProperty("owner_id", "user-alpha-uuid")
                addProperty("pairing_token", pin)
                addProperty("expires_at", "2099-01-01T00:00:00Z")
                addProperty("active_count", 1)
            }
            sendJson(ex, 200, resp.toString())
        }

        http.createContext("/rest/v1/rpc/claim_pairing_token") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer jwt-")) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
                return@createContext
            }
            val body = gson.fromJson(ex.requestBody.bufferedReader().readText(), JsonObject::class.java)
            val pin = body.get("p_pin")?.asString.orEmpty()
            val devId = pairingTokens.remove(pin)
            if (devId == null) {
                val err = JsonObject().apply {
                    addProperty("success", false)
                    addProperty("error_code", "ERR_INVALID_PIN")
                    addProperty("message", "Pairing PIN not found or already claimed.")
                }
                sendJson(ex, 200, err.toString())
                return@createContext
            }
            val dev = devicesStore[devId]!!
            val resp = JsonObject().apply {
                addProperty("success", true)
                addProperty("device_id", devId)
                addProperty("owner_id", dev.get("owner_id").asString)
                addProperty("is_managed", dev.get("is_managed").asBoolean)
                add("policy_payload", dev.get("policy_payload"))
            }
            sendJson(ex, 200, resp.toString())
        }

        http.createContext("/functions/v1/delete-account") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization").orEmpty()
            if (!auth.startsWith("Bearer jwt-")) {
                sendJson(ex, 401, """{"error":"unauthorized"}""")
                return@createContext
            }
            deletedUsers.add("user-alpha-uuid")
            sendJson(ex, 200, """{"success":true}""")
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

    private fun assertThrowsIllegalArg(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private fun signTestEcdsaLicense(payload: LicensePayload): String {
        val privateKeyBase64 = "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCADPX9tuEQ27m1lup+nj/tar6XV7sqbp3IHCWE/7Yh1qQ=="
        val payloadJson = Gson().toJson(payload)
        val payloadBase64 = Base64.getEncoder().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val sig = Signature.getInstance("SHA256withECDSA")
        val privateKey = KeyFactory.getInstance("EC")
            .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKeyBase64)))
        sig.initSign(privateKey)
        sig.update(Base64.getDecoder().decode(payloadBase64))
        val sigBase64 = Base64.getEncoder().encodeToString(sig.sign())
        return "$payloadBase64.$sigBase64"
    }
}
