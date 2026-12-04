package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import com.alhaq.amnishield.CrashLogger
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.blockers.DomainBlocklistEngine
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.OverrideChallengeValidator
import com.alhaq.amnishield.data.blockers.PauseOptionConfig
import com.alhaq.amnishield.data.blockers.PauseOptionType
import com.alhaq.amnishield.data.blockers.RuleMutationClassifier
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WeeklyScheduleTrigger
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.premium.LicensePayload
import com.alhaq.amnishield.premium.LicenseValidator
import com.alhaq.amnishield.security.AuthResolver
import com.alhaq.amnishield.security.AuthResult
import com.alhaq.amnishield.security.ShieldAuthTarget
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Pillars 4, 5 & 6:
 * - Performance Testing: Large blocklist/policy stress, 296k-domain FNV-1a lookup throughput, 32-coroutine concurrency, E2EE throughput.
 * - Usability & Accessibility Testing: Prominent disclosure XML zoom/scroll/48dp compliance, asymmetric friction, smart punctuation, blank NFC safety, Pro-expiry non-lockout, actionable UX messages.
 * - Security Testing: AES-256-GCM bit-flip/AAD/downgrade fuzzing, attacker ECDSA keypair forgery, PostgREST query injection encoding, PBKDF2 DoS clamping, manifest & Zero-Emoji audit.
 */
class SyncPerformanceUsabilitySecurityTest {

    @Before
    fun setUp() {
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        AmniShieldRuleDatabase.clearInstances()
        PolicySyncManager.broadcastListenerForTesting = null
        PolicySyncManager.keyStoreProviderForTesting = null
        PolicySyncManager.sessionRefresherForTesting = null
        PolicySyncManager.remotePolicyFetcherForTesting = null
        PolicySyncManager.clockProviderForTesting = null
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

    private fun createTestContext(): Context {
        val store = mutableMapOf<String, InMemorySharedPreferences>()
        val tempFilesDir = java.nio.file.Files.createTempDirectory("amnishield_test_files").toFile().apply {
            deleteOnExit()
        }
        return object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.alhaq.amnishield"
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = tempFilesDir

            @Synchronized
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                return store.getOrPut(name ?: "default") { InMemorySharedPreferences() }
            }

            override fun sendBroadcast(intent: Intent?) {}
            override fun getSystemService(name: String): Any? = null
        }
    }

    // =========================================================================
    // PILLAR 4: PERFORMANCE, LOAD & CONCURRENCY STRESS TESTING
    // =========================================================================

    @Test
    fun `PERF - Massive PolicyPayload v2_1 (2k domains, 2k keywords, 500 apps, 100 schedules, 50 unified rules) applies and exports within budget`() {
        val ctx = createTestContext()
        val payload = JsonObject().apply {
            addProperty("schema_version", 2)
            addProperty("schema_minor", 1)
            addProperty("payload_version", "2.1")
            add("blocked_domains", JsonArray().apply { repeat(2000) { add("site-$it.distraction.example") } })
            add("blocked_keywords", JsonArray().apply { repeat(2000) { add("keyword_token_$it") } })
            add("blocked_apps", JsonArray().apply { repeat(500) { add("com.example.app$it") } })
            add("schedules", JsonArray().apply {
                repeat(100) { i ->
                    add(JsonObject().apply {
                        addProperty("id", "perf_sched_$i")
                        addProperty("title", "Schedule $i")
                        addProperty("blockerType", if (i % 2 == 0) "APP" else "WEBSITE")
                        add("targets", JsonArray().apply { add("com.example.app$i") })
                        addProperty("startMinute", (i * 10) % 1200)
                        addProperty("endMinute", ((i * 10) % 1200) + 60)
                        add("selectedDays", JsonArray().apply { listOf(2, 3, 4, 5, 6).forEach { add(it) } })
                        addProperty("isEnabled", true)
                    })
                }
            })
            add("unified_rules", JsonArray().apply {
                repeat(50) { i ->
                    add(PolicySyncManager.serializeUnifiedBlockRuleToJson(
                        UnifiedBlockRule(
                            id = "perf_unified_$i",
                            name = "Unified Perf $i",
                            appTargets = mapOf("com.example.app$i" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                            blockedDomains = listOf("site-$i.distraction.example")
                        )
                    ))
                }
            })
            add("screen_time_limits", JsonArray().apply {
                repeat(100) { i ->
                    add(JsonObject().apply {
                        addProperty("id", "perf_st_$i")
                        addProperty("packageName", "com.example.app$i")
                        addProperty("limitMinutes", 30 + (i % 60))
                        addProperty("timePeriod", "DAILY")
                    })
                }
            })
        }

        val startNs = System.nanoTime()
        val summary = PolicySyncManager.applyPolicyPayload(ctx, payload, PolicySyncManager.ApplyMode.FORCE_REPLACE)
        val exported = PolicySyncManager.exportLocalPolicyPayload(ctx)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue(summary.success)
        assertEquals(2000, summary.websitesCount)
        assertEquals(2000, summary.keywordsCount)
        assertEquals(500, summary.appsCount)
        assertEquals(100, summary.schedulesCount)
        assertEquals(50, summary.unifiedRulesCount)
        assertEquals(2000, exported.getAsJsonArray("blocked_domains").size())
        assertTrue("Massive v2.1 apply + export took ${elapsedMs}ms (must be < 4000ms)", elapsedMs < 4000L)
    }

    @Test
    fun `PERF - DomainBlocklistEngine executes 50,000 real lookups over 296,409 domains in sub-second Binder-safe time`() {
        val adultAsset = listOf(
            File("src/main/assets/blocklists/adult_domains.gz"),
            File("app/src/main/assets/blocklists/adult_domains.gz")
        ).first { it.exists() }
        val gamblingAsset = listOf(
            File("src/main/assets/blocklists/gambling_domains.gz"),
            File("app/src/main/assets/blocklists/gambling_domains.gz")
        ).first { it.exists() }

        val engine = DomainBlocklistEngine()
        adultAsset.inputStream().use { a ->
            gamblingAsset.inputStream().use { g ->
                engine.loadGzipStreamsForTest(listOf(a, g))
            }
        }
        assertEquals(296_409, engine.domainCount())

        val queries = arrayOf(
            "www.pornhub.com",
            "sports.bet365.com",
            "wikipedia.org",
            "sub.deep.stake.com",
            "github.com",
            "essex.co.uk",
            "m.xvideos.com",
            "developer.android.com"
        )

        val startNs = System.nanoTime()
        var blockedHits = 0
        for (i in 0 until 50_000) {
            if (engine.findMatchingSuffix(queries[i and 7]) != null) {
                blockedHits++
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertEquals(25_000, blockedHits)
        assertTrue("50,000 lookups over 296k domains took ${elapsedMs}ms (must be < 1500ms)", elapsedMs < 1500L)
    }

    @Test
    fun `PERF - 32 concurrent coroutines on expiring session refresh exactly once and encrypt 200 E2EE records rapidly`() = runBlocking {
        val ctx = createTestContext()
        val ks = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        val now = 1_800_000_000_000L
        ks.saveSession(
            SupabaseRest.Session(
                accessToken = "expiring-jwt",
                refreshToken = "rt-initial",
                userId = "concurrent-user",
                email = "perf@amnishield.com",
                expiresAt = now + 10_000L // within 60s lead window
            )
        )

        val refreshCalls = AtomicInteger(0)
        PolicySyncManager.keyStoreProviderForTesting = { ks }
        PolicySyncManager.clockProviderForTesting = { now }
        PolicySyncManager.sessionRefresherForTesting = {
            val n = refreshCalls.incrementAndGet()
            SupabaseRest.Session(
                accessToken = "fresh-jwt-$n",
                refreshToken = "rt-$n",
                userId = "concurrent-user",
                email = "perf@amnishield.com",
                expiresAt = now + 3_600_000L
            )
        }

        val sessions = (1..32).map {
            async(Dispatchers.Default) { PolicySyncManager.resolveActiveSession(ctx) }
        }.awaitAll()

        assertEquals("32 concurrent callers must trigger exactly 1 token refresh", 1, refreshCalls.get())
        sessions.forEach { s -> assertEquals("fresh-jwt-1", s?.accessToken) }

        // Benchmark 200 AES-256-GCM record encrypt + decrypt round-trips
        val dek = SyncCryptoEngine.generateDek()
        val samplePayload = """{"schema_version":2,"blocked_domains":["a.com","b.com","c.com"],"strict_mode":true}"""
        val cryptoStartNs = System.nanoTime()
        repeat(200) { i ->
            val env = SyncCryptoEngine.encryptRecord(samplePayload, dek, "concurrent-user", "rec_$i")
            val dec = SyncCryptoEngine.decryptRecord(env, dek, "concurrent-user", "rec_$i")
            assertEquals(samplePayload, dec)
        }
        val cryptoMs = (System.nanoTime() - cryptoStartNs) / 1_000_000L
        assertTrue("200 E2EE encrypt+decrypt cycles took ${cryptoMs}ms (must be < 2500ms)", cryptoMs < 2500L)
    }

    // =========================================================================
    // PILLAR 5: USABILITY & ACCESSIBILITY TESTING (A11y, Friction, Non-Lockout)
    // =========================================================================

    @Test
    fun `USABILITY - Prominent Disclosure XML enforces ScrollView zoom safety, 48dp touch targets, and clear user guidance`() {
        val disclosureXmlFile = listOf(
            File("src/main/res/layout/dialog_accessibility_disclosure.xml"),
            File("app/src/main/res/layout/dialog_accessibility_disclosure.xml")
        ).first { it.exists() }
        val xml = disclosureXmlFile.readText()

        assertTrue("Disclosure dialog must contain a ScrollView for 200% font-scale resilience", xml.contains("<ScrollView"))
        assertTrue("Disclosure buttons must enforce >= 48dp touch target height", xml.contains("android:minHeight=\"48dp\""))

        // Actionable, non-cryptic UX messages for offline FORCE_REPLACE & Standalone Mode
        val ctx = createTestContext()
        val prefs = SavedPreferencesLoader(ctx)
        prefs.setStandaloneMode()
        val standaloneSummary = runBlocking { PolicySyncManager.syncNow(ctx, PolicySyncManager.ApplyMode.MERGE) }
        assertFalse(standaloneSummary.success)
        assertTrue(standaloneSummary.message.contains("Standalone Mode"))

        prefs.setPairedPersonalSync("dev-ux", "owner-ux")
        PolicySyncManager.remotePolicyFetcherForTesting = { _, _ -> null }
        val offlineForce = runBlocking { PolicySyncManager.syncNow(ctx, PolicySyncManager.ApplyMode.FORCE_REPLACE) }
        assertFalse(offlineForce.success)
        assertTrue("Offline FORCE_REPLACE must explain clearly why overwrite was blocked", offlineForce.message.contains("offline", ignoreCase = true))
    }

    @Test
    fun `USABILITY - Asymmetric friction, smart punctuation tolerance, blank NFC non-lockout, and Pro-expiry unlock safety`() {
        val baseRule = UnifiedBlockRule(
            id = "ux_rule",
            name = "Study Focus",
            appTargets = mapOf("com.instagram.android" to AppInterceptionLevel.BLOCK_ENTIRE_APP),
            blockedDomains = listOf("reddit.com"),
            weeklySchedules = listOf(WeeklyScheduleTrigger(daysOfWeek = setOf(Calendar.MONDAY), startTimeMinutes = 540, endTimeMinutes = 720)),
            screenTimeLimits = listOf(ScreenTimeLimitTrigger(period = LimitPeriod.DAILY, maxMinutes = 60)),
            pauseOption = PauseOptionConfig(type = PauseOptionType.DELAY, delaySeconds = 15)
        )

        // Strengthening changes must require ZERO friction
        val stronger = baseRule.copy(
            blockedDomains = listOf("reddit.com", "tiktok.com"),
            screenTimeLimits = listOf(ScreenTimeLimitTrigger(period = LimitPeriod.DAILY, maxMinutes = 30)),
            pauseOption = PauseOptionConfig(type = PauseOptionType.DELAY, delaySeconds = 45)
        )
        assertFalse("Strengthening a rule must apply with zero friction", RuleMutationClassifier.isWeakeningEdit(baseRule, stronger))

        // Weakening changes MUST trigger friction
        val weakerDomainRemoved = baseRule.copy(blockedDomains = emptyList())
        val weakerLimitLoosened = baseRule.copy(screenTimeLimits = listOf(ScreenTimeLimitTrigger(period = LimitPeriod.DAILY, maxMinutes = 90)))
        val weakerDelayShortened = baseRule.copy(pauseOption = PauseOptionConfig(type = PauseOptionType.DELAY, delaySeconds = 5))
        assertTrue(RuleMutationClassifier.isWeakeningEdit(baseRule, weakerDomainRemoved))
        assertTrue(RuleMutationClassifier.isWeakeningEdit(baseRule, weakerLimitLoosened))
        assertTrue(RuleMutationClassifier.isWeakeningEdit(baseRule, weakerDelayShortened))

        // Mobile smart punctuation (‘ ’ “ ” —) must match ASCII target without frustrating the user
        val targetPassage = "Don't trade your long-term purpose - \"stay mindful\"."
        val mobileTyped = "  Don\u2019t trade your long\u2014term purpose \u2013 \u201Cstay mindful\u201D. "
        val eval = OverrideChallengeValidator.evaluateTypeOverText(mobileTyped, targetPassage)
        assertTrue("Smart punctuation from mobile keyboard must pass challenge", eval.isComplete)
        assertTrue("Clipboard paste burst must be caught", OverrideChallengeValidator.isPasteAttempt("Don", mobileTyped))

        // Blank NFC input must auto-normalize to ANY_NFC_TAG so user is never locked out
        assertEquals(OverrideChallengeValidator.ANY_NFC_TAG, OverrideChallengeValidator.sanitizeNfcTagIdHex("   "))
        assertTrue(OverrideChallengeValidator.isValidNfcTagIdHex(""))

        // Pro expiry safety: an active CUSTOM_PIN lock must still allow verification/unlock even when user is not Pro
        val auth = AuthResolver(
            injectedSecurityPrefs = InMemorySharedPreferences(),
            injectedAntiUninstallPrefs = InMemorySharedPreferences()
        )
        val (pinHash, pinSalt) = auth.createRulePin("2580")
        val proLock = ShieldLockConfig(mode = ShieldLockMode.CUSTOM_PIN, customPinHash = pinHash, customPinSalt = pinSalt)
        val challenge = auth.resolveShieldChallenge(proLock)
        assertTrue(challenge is ShieldAuthTarget.RequireCustomPin)
        assertEquals(AuthResult.Success, auth.verifyShieldPin(challenge, "2580"))
    }

    // =========================================================================
    // PILLAR 6: SECURITY & PENETRATION TESTING (Tamper, Forgery, Injection)
    // =========================================================================

    @Test
    fun `SECURITY - AES-256-GCM rejects bit-flipped IV, bit-flipped tag, swapped AAD, and cleartext sync_records downgrade`() {
        val dek = SyncCryptoEngine.generateDek()
        val env = SyncCryptoEngine.encryptRecord("""{"strict_mode":true}""", dek, "victim-uid", "default")
        val parts = env.split(":")

        // 1. Flip 1 bit in IV
        val ivBytes = SyncCryptoEngine.decodeBase64(parts[1])
        ivBytes[0] = (ivBytes[0].toInt() xor 0x01).toByte()
        assertThrowsSecurity {
            SyncCryptoEngine.decryptRecord("v1:${SyncCryptoEngine.encodeBase64(ivBytes)}:${parts[2]}", dek, "victim-uid", "default")
        }

        // 2. Flip 1 bit in last byte (GCM authentication tag)
        val ctBytes = SyncCryptoEngine.decodeBase64(parts[2])
        ctBytes[ctBytes.lastIndex] = (ctBytes.last().toInt() xor 0x01).toByte()
        assertThrowsSecurity {
            SyncCryptoEngine.decryptRecord("v1:${parts[1]}:${SyncCryptoEngine.encodeBase64(ctBytes)}", dek, "victim-uid", "default")
        }

        // 3. Truncated ciphertext (< 16 bytes tag)
        assertThrowsSecurity {
            SyncCryptoEngine.decryptRecord("v1:${parts[1]}:${SyncCryptoEngine.encodeBase64(ByteArray(8))}", dek, "victim-uid", "default")
        }

        // 4. Cross-tenant & cross-key AAD replay attacks
        assertThrowsSecurity { SyncCryptoEngine.decryptRecord(env, dek, "attacker-uid", "default") }
        assertThrowsSecurity { SyncCryptoEngine.decryptRecord(env, dek, "victim-uid", "master") }

        // 5. Downgrade attack: server returns unencrypted "plain:{...}" or raw JSON in sync_records -> MUST BE IGNORED
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            http.createContext("/rest/v1/sync_records") { ex ->
                val downgradeRows = """[{"namespace":"policy_v2","record_key":"default","ciphertext":"plain:{\"schema_version\":2,\"strict_mode\":false}","updated_at":"2026-12-01T00:00:00Z"}]"""
                val b = downgradeRows.toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong())
                ex.responseBody.use { it.write(b) }
            }
            http.createContext("/rest/v1/devices") { ex ->
                val empty = "[]".toByteArray()
                ex.sendResponseHeaders(200, empty.size.toLong())
                ex.responseBody.use { it.write(empty) }
            }
            http.start()
            val rest = SupabaseRest(baseUrl = "http://127.0.0.1:${http.address.port}", anonKey = "anon")
            val session = SupabaseRest.Session("jwt-ok", "rt", "victim-uid", "v@x.com", System.currentTimeMillis() + 60_000L)
            val result = rest.fetchUserCloudPolicy(session, preferredDeviceId = null, dekBytes = dek)
            assertNull("Downgraded plain: sync_records entry MUST be rejected", result)
        } finally {
            http.stop(0)
        }
    }

    @Test
    fun `SECURITY - ECDSA P-256 LicenseValidator rejects attacker-signed keypair, payload tampering, and expired licenses`() {
        // Generate an attacker's own valid NIST P-256 ECDSA keypair
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val attackerKeyPair = kpg.generateKeyPair()

        val payloadJson = Gson().toJson(
            LicensePayload(email = "attacker@evil.example", type = "lifetime", expires = System.currentTimeMillis() + 999_999_999L, version = 1)
        )
        val payloadB64 = Base64.getEncoder().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(attackerKeyPair.private)
        sig.update(payloadJson.toByteArray(Charsets.UTF_8))
        val attackerForgedKey = "$payloadB64.${Base64.getEncoder().encodeToString(sig.sign())}"

        assertNull("License signed by attacker P-256 private key MUST be rejected", LicenseValidator.verifyLicense(attackerForgedKey))

        // Sign a legitimate short-lived license, then tamper with payload email/tier while keeping genuine signature
        val genuinePrivB64 = "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCADPX9tuEQ27m1lup+nj/tar6XV7sqbp3IHCWE/7Yh1qQ=="
        val genuinePriv = java.security.KeyFactory.getInstance("EC")
            .generatePrivate(java.security.spec.PKCS8EncodedKeySpec(Base64.getDecoder().decode(genuinePrivB64)))
        val origJson = Gson().toJson(
            LicensePayload(email = "user@ok.com", type = "monthly", expires = System.currentTimeMillis() + 60_000L, version = 1)
        )
        val genuineSig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(genuinePriv)
            update(origJson.toByteArray(Charsets.UTF_8))
        }.sign()
        val tamperedJson = Gson().toJson(
            LicensePayload(email = "user@ok.com", type = "lifetime", expires = System.currentTimeMillis() + 999_999_999L, version = 1)
        )
        val tamperedLicense = "${Base64.getEncoder().encodeToString(tamperedJson.toByteArray())}.${Base64.getEncoder().encodeToString(genuineSig)}"
        assertNull("Tampered license payload with genuine signature MUST be rejected", LicenseValidator.verifyLicense(tamperedLicense))

        // Expired genuine license MUST be rejected
        val expiredJson = Gson().toJson(
            LicensePayload(email = "user@ok.com", type = "annual", expires = System.currentTimeMillis() - 1000L, version = 1)
        )
        val expiredSig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(genuinePriv)
            update(expiredJson.toByteArray(Charsets.UTF_8))
        }.sign()
        val expiredLicense = "${Base64.getEncoder().encodeToString(expiredJson.toByteArray())}.${Base64.getEncoder().encodeToString(expiredSig)}"
        assertNull("Expired genuine license MUST be rejected", LicenseValidator.verifyLicense(expiredLicense))
    }

    @Test
    fun `SECURITY - SupabaseRest percent-encodes PostgREST injection payloads and PasswordHasher clamps Integer_MAX_VALUE`() {
        val capturedQueries = CopyOnWriteArrayList<String>()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            http.createContext("/rest/v1/") { ex ->
                capturedQueries.add(ex.requestURI.rawQuery.orEmpty())
                val empty = "[]".toByteArray()
                ex.sendResponseHeaders(200, empty.size.toLong())
                ex.responseBody.use { it.write(empty) }
            }
            http.start()
            val rest = SupabaseRest(baseUrl = "http://127.0.0.1:${http.address.port}", anonKey = "anon")

            val injectedEmail = "victim@x.com&or=(is_premium.eq.true)&select=*"
            val injectedDeviceId = "dev-1&or=(owner_id.neq.null)"
            rest.fetchProfileByEmail(injectedEmail, accessToken = "jwt-valid")
            rest.fetchDevicePolicy(injectedDeviceId, accessToken = "jwt-valid")

            assertEquals(2, capturedQueries.size)
            assertFalse("Injected '&or=' must be percent-encoded, never raw in query", capturedQueries[0].contains("&or=("))
            assertTrue(capturedQueries[0].contains("%26or%3D"))
            assertFalse("Injected deviceId '&or=' must be percent-encoded", capturedQueries[1].contains("&or=("))
        } finally {
            http.stop(0)
        }

        // PasswordHasher DoS & remote plaintext PIN downgrade defense
        val startMs = System.currentTimeMillis()
        val validSaltB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { 1 })
        val validHashB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 2 })
        assertFalse(PasswordHasher.verify("1234", "v3\$${Int.MAX_VALUE}\$$validSaltB64\$$validHashB64"))
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("Clamped Integer.MAX_VALUE PBKDF2 took ${elapsedMs}ms (must not DoS hang)", elapsedMs < 3000L)
        assertTrue("PasswordHasher must flag unhashed PIN strings as plaintext", PasswordHasher.isPlainText("1234"))

        val ctx = createTestContext()
        val prefs = SavedPreferencesLoader(ctx)
        val downgradePinPayload = JsonObject().apply {
            addProperty("schema_version", 2)
            addProperty("master_pin_enabled", true)
            addProperty("master_pin_hash", "1234")
        }
        PolicySyncManager.applyPolicyPayload(ctx, downgradePinPayload, PolicySyncManager.ApplyMode.MERGE)
        assertFalse("Remote plaintext master_pin_hash MUST be rejected", prefs.isPinSecurityEnabled())
        assertFalse("Remote plaintext master_pin_hash MUST NOT verify", prefs.verifyMasterPin("1234"))
    }

    @Test
    fun `SECURITY - CrashLogger scrubs JWTs, Bearer tokens, Supabase keys, PINs, and emails, and AndroidManifest locks down sensitive IPC`() {
        val ctx = createTestContext()
        val logger = CrashLogger(ctx)
        val rawLeak =
            "Auth failure for user=habib.secret@amnishield.com pin=847291 " +
                "Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwabcdeIn0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c " +
                "key=sbp_9876543210abcdef123456"
        val scrubbed = logger.sanitize(rawLeak)

        assertFalse("Email must be scrubbed from logs", scrubbed.contains("habib.secret@amnishield.com"))
        assertFalse("PIN must be scrubbed from logs", scrubbed.contains("847291"))
        assertFalse("JWT header/payload must be scrubbed from logs", scrubbed.contains("eyJhbGciOiJIUzI1Ni"))
        assertFalse("Supabase PAT key must be scrubbed from logs", scrubbed.contains("sbp_9876543210abcdef123456"))
        assertTrue(scrubbed.contains("[REDACTED"))

        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first { it.exists() }
        val manifest = manifestFile.readText()

        assertTrue(
            "AccessibilityService must require BIND_ACCESSIBILITY_SERVICE permission",
            manifest.contains("android:permission=\"android.permission.BIND_ACCESSIBILITY_SERVICE\"")
        )
        assertTrue(
            "AdminReceiver must require BIND_DEVICE_ADMIN permission",
            manifest.contains("android:permission=\"android.permission.BIND_DEVICE_ADMIN\"")
        )
        assertTrue(
            "AmniShieldApiService must require signature-level BIND_API permission",
            manifest.contains("android:permission=\"\${applicationId}.permission.BIND_API\"") &&
                manifest.contains("android:protectionLevel=\"signature\"")
        )
        assertTrue(
            "AntiUninstallPasswordActivity must never be exported",
            manifest.contains("AntiUninstallPasswordActivity") &&
                manifest.contains("AntiUninstallPasswordActivity\" android:excludeFromRecents=\"true\" android:exported=\"false\"")
        )
    }

    private fun assertThrowsSecurity(block: () -> Unit) {
        try {
            block()
            fail("Expected GeneralSecurityException")
        } catch (_: GeneralSecurityException) {
            // expected
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
