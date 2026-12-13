package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.alhaq.amnishield.InMemorySharedPreferences
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.GeneralSecurityException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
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

class SupabaseRestFailureAndContractTest {

    private var server: HttpServer? = null
    private lateinit var baseUrl: String
    private val session = SupabaseRest.Session(
        accessToken = "jwt-contract-test",
        refreshToken = "rt-contract-test",
        userId = "550e8400-e29b-41d4-a716-446655440000",
        email = "contract@amnishield.com",
        expiresAt = System.currentTimeMillis() + 3_600_000L
    )

    @Before
    fun setUp() {
        PolicySyncManager.keyStoreProviderForTesting = null
    }

    @After
    fun tearDown() {
        PolicySyncManager.keyStoreProviderForTesting = null
        server?.stop(0)
        server = null
    }

    private fun startServer(configure: (HttpServer) -> Unit): SupabaseRest {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.executor = Executors.newCachedThreadPool()
        configure(http)
        http.start()
        server = http
        baseUrl = "http://127.0.0.1:${http.address.port}"
        return SupabaseRest(baseUrl = baseUrl, anonKey = "test-anon-key")
    }

    private fun createTestContext(): Context {
        val store = mutableMapOf<String, InMemorySharedPreferences>()
        return object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.alhaq.amnishield"
            override fun getApplicationContext(): Context = this

            @Synchronized
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                return store.getOrPut(name ?: "default") { InMemorySharedPreferences() }
            }
        }
    }

    @Test
    fun `SupabaseRest handles HTTP 401, 403, 429, and 500 across auth and REST endpoints cleanly`() {
        val statusCode = AtomicInteger(401)
        val rest = startServer { http ->
            http.createContext("/") { ex ->
                val code = statusCode.get()
                val body = when (code) {
                    401 -> """{"error":"invalid_grant","error_description":"JWT expired"}"""
                    403 -> """{"message":"RLS policy violation"}"""
                    429 -> """{"msg":"Rate limit exceeded"}"""
                    else -> """{"error":"internal_server_error"}"""
                }.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(code, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }

        for (code in listOf(401, 403, 429, 500)) {
            statusCode.set(code)

            try {
                rest.signIn("a@b.com", "secret123")
                fail("signIn should throw AuthHttpException for HTTP $code")
            } catch (e: SupabaseRest.AuthHttpException) {
                assertEquals(code, e.code)
            }

            try {
                rest.refresh("rt-123")
                fail("refresh should throw AuthHttpException for HTTP $code")
            } catch (e: SupabaseRest.AuthHttpException) {
                assertEquals(code, e.code)
            }

            try {
                rest.getVault(session)
                fail("getVault should throw IOException for HTTP $code")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("$code"))
            }

            assertNull(rest.fetchDeviceMetadata(session, "dev-1"))
            assertFalse(rest.patchDeviceMetadata(session, "dev-1", appVersion = "0.4.1"))
            assertNull(rest.fetchUserCloudPolicy(session, "dev-1", SyncCryptoEngine.generateDek()))
            assertFalse(rest.deleteAccount(session))

            val quota = rest.checkDeviceQuota(session.userId, "dev-1", session.accessToken)
            assertFalse(quota.allowed)
            assertTrue(quota.message.contains("$code"))

            val pairSession = rest.createPairingSession(session, "Pixel 9")
            assertFalse(pairSession.success)

            val claim = rest.claimPairingToken("482910", "Pixel 9", accessToken = session.accessToken)
            assertFalse(claim.success)
            assertTrue(claim.message.contains("$code"))
        }
    }

    @Test
    fun `SupabaseRest tolerates malformed JSON, wrong types, and truncated responses without crashing`() {
        val payloadMode = AtomicInteger(0)
        val rest = startServer { http ->
            http.createContext("/") { ex ->
                val raw = when (payloadMode.get()) {
                    0 -> "{not-valid-json"
                    1 -> "null"
                    else -> """{"unexpected":"object_instead_of_array"}"""
                }.toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, raw.size.toLong())
                ex.responseBody.use { it.write(raw) }
            }
        }

        // Mode 0: broken JSON syntax
        payloadMode.set(0)
        assertNull(rest.fetchDeviceMetadata(session, "dev-1"))
        assertNull(rest.fetchUserCloudPolicy(session, "dev-1", SyncCryptoEngine.generateDek()))
        assertFalse(rest.claimPairingToken("482910", "Phone", accessToken = session.accessToken).success)
        assertFalse(rest.createPairingSession(session, "Phone").success)
        assertFalse(rest.checkDeviceQuota(session.userId, "dev-1", session.accessToken).allowed)

        // Mode 1: literal "null"
        payloadMode.set(1)
        assertNull(rest.fetchProfile(session))
        assertNull(rest.getVault(session))
        assertTrue(rest.pull(session, "2026-01-01T00:00:00Z").isEmpty())
        assertTrue(rest.checkDeviceQuota(session.userId, "dev-1", session.accessToken).allowed)

        // Mode 2: JSON object returned for PostgREST array endpoints
        payloadMode.set(2)
        assertNull(rest.fetchDeviceMetadata(session, "dev-1"))
        assertNull(rest.fetchUserCloudPolicy(session, "dev-1", SyncCryptoEngine.generateDek()))
    }

    @Test
    fun `SupabaseRest handles premature EOF and unreachable socket timeouts gracefully`() {
        // Raw ServerSocket accepts connection and immediately closes without HTTP headers (ProtocolException/EOFException)
        val rawSocket = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val acceptThread = Thread {
            while (!rawSocket.isClosed) {
                try {
                    val client = rawSocket.accept()
                    client.close()
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val rest = SupabaseRest(baseUrl = "http://127.0.0.1:${rawSocket.localPort}", anonKey = "anon")
            val claimRes = rest.claimPairingToken("482910", "Pixel 9", accessToken = session.accessToken)
            assertFalse(claimRes.success)
            assertTrue(claimRes.message.isNotBlank())

            val quotaRes = rest.checkDeviceQuota(session.userId, "dev-1", session.accessToken)
            assertFalse(quotaRes.allowed)

            assertFalse(rest.pushUserCloudPolicy(session, "dev-1", "Pixel 9", JsonObject(), SyncCryptoEngine.generateDek()))
            assertFalse(rest.pushEncryptedAppInventory(session, "dev-1", "[]", SyncCryptoEngine.generateDek()))
        } finally {
            rawSocket.close()
            acceptThread.interrupt()
        }
    }

    @Test
    fun `pushEncryptedAppInventory encrypts device_inventory with AAD userId colon apps colon deviceId and decrypts cleanly`() {
        val storedRows = ConcurrentHashMap<String, JsonObject>()
        val rest = startServer { http ->
            http.createContext("/rest/v1/sync_records") { ex ->
                if (ex.requestMethod == "POST") {
                    val body = ex.requestBody.bufferedReader().readText()
                    val arr = JsonParser.parseString(body).asJsonArray
                    arr.forEach { el ->
                        val o = el.asJsonObject
                        storedRows["${o.get("namespace").asString}:${o.get("record_key").asString}"] = o
                    }
                    ex.sendResponseHeaders(201, -1)
                    ex.close()
                } else {
                    val arr = JsonArray()
                    storedRows.values.forEach { arr.add(it) }
                    val bytes = arr.toString().toByteArray()
                    ex.sendResponseHeaders(200, bytes.size.toLong())
                    ex.responseBody.use { it.write(bytes) }
                }
            }
        }

        val dek = SyncCryptoEngine.generateDek()
        val appsJson = """[{"pkg":"com.instagram.android","name":"Instagram"},{"pkg":"com.reddit.frontpage","name":"Reddit"}]"""

        // Must refuse when DEK missing, wrong length, or deviceId blank
        assertFalse(rest.pushEncryptedAppInventory(session, "dev-android-9", appsJson, null))
        assertFalse(rest.pushEncryptedAppInventory(session, "dev-android-9", appsJson, ByteArray(16)))
        assertFalse(rest.pushEncryptedAppInventory(session, "   ", appsJson, dek))
        assertTrue(storedRows.isEmpty())

        // Valid upload stores encrypted v1 envelope under device_inventory / apps:dev-android-9
        assertTrue(rest.pushEncryptedAppInventory(session, "dev-android-9", appsJson, dek))
        val row = storedRows["device_inventory:apps:dev-android-9"]
        assertNotNull(row)
        val cipher = row!!.get("ciphertext").asString
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(cipher))
        assertFalse("Encrypted inventory must never leak package names", cipher.contains("com.instagram.android"))

        // Decrypt using canonical AAD `<userId>:apps:<deviceId>`
        val decrypted = SyncCryptoEngine.decryptRecord(cipher, dek, session.userId, "apps:dev-android-9")
        assertEquals(appsJson, decrypted)

        // Swapped deviceId in AAD must fail GCM verification
        try {
            SyncCryptoEngine.decryptRecord(cipher, dek, session.userId, "apps:other-device")
            fail("Expected GeneralSecurityException on wrong device inventory AAD")
        } catch (_: GeneralSecurityException) {
            // expected
        }
    }

    @Test
    fun `fetchUserCloudPolicy respects policy_scope priority and skips corrupt, tampered, or plaintext fallback rows`() {
        val dek = SyncCryptoEngine.generateDek()
        val deviceId = "dev-custom-7"
        val profileId = "prof-child-1"

        val customCipher = SyncCryptoEngine.encryptRecord(
            """{"schema_version":2,"blocked_domains":["custom-device.example"]}""",
            dek,
            session.userId,
            "device:$deviceId"
        )
        val profileCipher = SyncCryptoEngine.encryptRecord(
            """{"schema_version":2,"blocked_domains":["profile-rule.example"]}""",
            dek,
            session.userId,
            "profile:$profileId"
        )
        val globalCipher = SyncCryptoEngine.encryptRecord(
            """{"schema_version":2,"blocked_domains":["global-fallback.example"]}""",
            dek,
            session.userId,
            "global"
        )
        val tamperedCustomCipher = customCipher.dropLast(4) + "AAAA"

        val returnedRows = AtomicInteger(0)
        val rest = startServer { http ->
            http.createContext("/rest/v1/sync_records") { ex ->
                val arr = JsonArray()
                when (returnedRows.get()) {
                    0 -> {
                        // Tampered custom + valid global -> must fall back cleanly to valid global
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "device:$deviceId")
                            addProperty("ciphertext", tamperedCustomCipher)
                            addProperty("version", 200)
                        })
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "global")
                            addProperty("ciphertext", globalCipher)
                            addProperty("version", 150)
                        })
                    }
                    1 -> {
                        // Valid custom + valid global -> custom wins
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "global")
                            addProperty("ciphertext", globalCipher)
                            addProperty("version", 150)
                        })
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "device:$deviceId")
                            addProperty("ciphertext", customCipher)
                            addProperty("version", 210)
                        })
                    }
                    2 -> {
                        // Profile scope: valid profile + valid global -> profile wins
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "profile:$profileId")
                            addProperty("ciphertext", profileCipher)
                            addProperty("version", 300)
                        })
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "global")
                            addProperty("ciphertext", globalCipher)
                            addProperty("version", 150)
                        })
                    }
                    else -> {
                        // Cleartext downgrade attempt in sync_records -> must be rejected
                        arr.add(JsonObject().apply {
                            addProperty("namespace", "policy_v2")
                            addProperty("record_key", "global")
                            addProperty("ciphertext", """{"blocked_domains":["cleartext-attack.example"]}""")
                            addProperty("version", 999)
                        })
                    }
                }
                val bytes = arr.toString().toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }

        returnedRows.set(0)
        val fallbackRes = rest.fetchUserCloudPolicy(session, deviceId, dek, policyScope = "custom")
        assertEquals("global-fallback.example", fallbackRes?.getAsJsonArray("blocked_domains")?.get(0)?.asString)
        assertEquals(150L, fallbackRes?.get("_sync_record_version")?.asLong)

        returnedRows.set(1)
        val customRes = rest.fetchUserCloudPolicy(session, deviceId, dek, policyScope = "custom")
        assertEquals("custom-device.example", customRes?.getAsJsonArray("blocked_domains")?.get(0)?.asString)
        assertEquals(210L, customRes?.get("_sync_record_version")?.asLong)

        returnedRows.set(2)
        val profileRes = rest.fetchUserCloudPolicy(session, deviceId, dek, policyScope = "profile", profileId = profileId)
        assertEquals("profile-rule.example", profileRes?.getAsJsonArray("blocked_domains")?.get(0)?.asString)
        assertEquals(300L, profileRes?.get("_sync_record_version")?.asLong)

        returnedRows.set(3)
        assertNull(rest.fetchUserCloudPolicy(session, deviceId, dek, policyScope = "global"))
    }

    @Test
    fun `upsertRecord rejects cleartext writes when deleted is false and permits tombstones when deleted is true`() {
        val recordedPosts = mutableListOf<String>()
        val rest = startServer { http ->
            http.createContext("/rest/v1/sync_records") { ex ->
                recordedPosts.add(ex.requestBody.bufferedReader().readText())
                ex.sendResponseHeaders(201, -1)
                ex.close()
            }
        }

        for (badCipher in listOf("", "plain:abc", """{"schema_version":2}""", "v2:iv:ct", "v1::ct")) {
            try {
                rest.upsertRecord(session, "policy_v2", "global", "dev-1", badCipher, 1L, deleted = false)
                fail("Cleartext/invalid ciphertext '$badCipher' must throw SecurityException")
            } catch (_: SecurityException) {
                // expected
            }
        }
        assertTrue(recordedPosts.isEmpty())

        // Tombstone write with deleted=true is permitted without ciphertext
        rest.upsertRecord(session, "policy_v2", "device:dev-1", "dev-1", "", 2L, deleted = true)
        assertEquals(1, recordedPosts.size)
    }

    @Test
    fun `checkDeviceQuota enforces Free 2 vs Pro 10, ignores pending pairing tokens, and supports graceful downgrade`() {
        var isPremium = false
        val deviceRows = mutableListOf<JsonObject>()
        val rest = startServer { http ->
            http.createContext("/rest/v1/profiles") { ex ->
                val arr = JsonArray().apply {
                    add(JsonObject().apply { addProperty("is_premium", isPremium) })
                }
                val bytes = arr.toString().toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            http.createContext("/rest/v1/devices") { ex ->
                val arr = JsonArray().apply { deviceRows.forEach { add(it) } }
                val bytes = arr.toString().toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }

        fun claimedDevice(id: String) = JsonObject().apply {
            addProperty("id", id)
            addProperty("platform", "android")
        }

        fun pendingExpiredPairingDevice(id: String, pin: String) = JsonObject().apply {
            addProperty("id", id)
            addProperty("platform", "android")
            addProperty("pairing_token", pin)
        }

        // Free tier: 1 active + 2 unclaimed pending rows -> activeCount=1, maxDevices=2, allowed=true
        isPremium = false
        deviceRows.clear()
        deviceRows.add(claimedDevice("dev-1"))
        deviceRows.add(pendingExpiredPairingDevice("pending-1", "111222"))
        deviceRows.add(pendingExpiredPairingDevice("pending-2", "333444"))
        val freeWithPending = rest.checkDeviceQuota(session.userId, "dev-new", session.accessToken)
        assertTrue(freeWithPending.allowed)
        assertEquals(1, freeWithPending.activeCount)
        assertEquals(2, freeWithPending.maxDevices)

        // Free tier: 2 active devices -> 3rd new device blocked
        deviceRows.add(claimedDevice("dev-2"))
        val freeAtLimit = rest.checkDeviceQuota(session.userId, "dev-3", session.accessToken)
        assertFalse(freeAtLimit.allowed)
        assertEquals(2, freeAtLimit.activeCount)
        assertEquals(2, freeAtLimit.maxDevices)

        // Pro tier: up to 10 devices allowed, 11th blocked
        isPremium = true
        val proAllows3rd = rest.checkDeviceQuota(session.userId, "dev-3", session.accessToken)
        assertTrue(proAllows3rd.allowed)
        assertEquals(10, proAllows3rd.maxDevices)

        repeat(8) { idx -> deviceRows.add(claimedDevice("dev-pro-${idx + 3}")) } // now 10 active
        val proAtLimit = rest.checkDeviceQuota(session.userId, "dev-11", session.accessToken)
        assertFalse(proAtLimit.allowed)
        assertEquals(10, proAtLimit.activeCount)
        assertEquals(10, proAtLimit.maxDevices)

        // Graceful downgrade: user drops from Pro (with 5 active devices) to Free (cap=2)
        // Existing paired device dev-4 remains allowed; new device dev-6 is blocked
        isPremium = false
        deviceRows.clear()
        (1..5).forEach { i -> deviceRows.add(claimedDevice("dev-$i")) }
        val existingAfterDowngrade = rest.checkDeviceQuota(session.userId, "dev-4", session.accessToken)
        assertTrue("Existing paired device must stay allowed after Pro downgrade", existingAfterDowngrade.allowed)
        assertEquals(5, existingAfterDowngrade.activeCount)

        val newAfterDowngrade = rest.checkDeviceQuota(session.userId, "dev-6", session.accessToken)
        assertFalse("Adding new device above Free cap after Pro downgrade must be blocked", newAfterDowngrade.allowed)
        assertEquals(2, newAfterDowngrade.maxDevices)
    }

    @Test
    fun `pairing RPCs reject invalid format, expired tokens, and ERR_DEVICE_LIMIT_REACHED cleanly`() {
        val rpcCalls = AtomicInteger(0)
        var nextRpcResponse = JsonObject()
        val rest = startServer { http ->
            http.createContext("/rest/v1/rpc/claim_pairing_token") { ex ->
                rpcCalls.incrementAndGet()
                val bytes = nextRpcResponse.toString().toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            http.createContext("/rest/v1/rpc/create_pairing_session") { ex ->
                rpcCalls.incrementAndGet()
                val bytes = nextRpcResponse.toString().toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }

        // Client-side format validation must reject without network call
        for (badPin in listOf("", "12345", "1234567", "12ab56")) {
            val res = rest.claimPairingToken(badPin, "Pixel", accessToken = session.accessToken)
            assertFalse(res.success)
        }
        assertEquals(0, rpcCalls.get())

        // Expired pairing token from RPC
        nextRpcResponse = JsonObject().apply {
            addProperty("success", false)
            addProperty("error_code", "ERR_EXPIRED_PIN")
            addProperty("message", "Pairing PIN expired after 10 minutes.")
        }
        val expiredRes = rest.claimPairingToken("482910", "Pixel", accessToken = session.accessToken)
        assertFalse(expiredRes.success)
        assertEquals("ERR_EXPIRED_PIN", expiredRes.errorCode)

        // Device quota reached from create_pairing_session RPC
        nextRpcResponse = JsonObject().apply {
            addProperty("success", false)
            addProperty("error_code", PolicySyncManager.ERR_DEVICE_LIMIT_REACHED)
            addProperty("active_count", 2)
            addProperty("message", "Free tier limit of 2 devices reached.")
        }
        val quotaSessionRes = rest.createPairingSession(session, "Tablet")
        assertFalse(quotaSessionRes.success)
        assertEquals(PolicySyncManager.ERR_DEVICE_LIMIT_REACHED, quotaSessionRes.errorCode)
        assertEquals(2, quotaSessionRes.activeCount)
    }

    @Test
    fun `initializeOrUnlockVault uses 600k PBKDF2 iterations, creates and unlocks vault, and handles server errors`() = runBlocking {
        val vaultRows = ConcurrentHashMap<String, JsonObject>()
        var failVaultWith500 = false
        val rest = startServer { http ->
            http.createContext("/rest/v1/vault") { ex ->
                if (failVaultWith500) {
                    val b = """{"error":"db_down"}""".toByteArray()
                    ex.sendResponseHeaders(500, b.size.toLong())
                    ex.responseBody.use { it.write(b) }
                    return@createContext
                }
                when (ex.requestMethod) {
                    "GET" -> {
                        val arr = JsonArray()
                        vaultRows[session.userId]?.let { arr.add(it) }
                        val b = arr.toString().toByteArray()
                        ex.sendResponseHeaders(200, b.size.toLong())
                        ex.responseBody.use { it.write(b) }
                    }
                    "POST" -> {
                        val body = ex.requestBody.bufferedReader().readText()
                        val arr = JsonParser.parseString(body).asJsonArray
                        vaultRows[session.userId] = arr[0].asJsonObject
                        ex.sendResponseHeaders(201, -1)
                        ex.close()
                    }
                }
            }
        }

        val ctx1 = createTestContext()
        val ks1 = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        PolicySyncManager.keyStoreProviderForTesting = { ks1 }

        // Blank passphrase rejected immediately
        assertFalse(PolicySyncManager.initializeOrUnlockVault(ctx1, "   ", session, rest))

        // HTTP 500 during vault check returns false cleanly without corrupting keystore
        failVaultWith500 = true
        assertFalse(PolicySyncManager.initializeOrUnlockVault(ctx1, "StrongVaultPass!2026", session, rest))
        assertNull(ks1.dekB64)

        // Create vault -> stores 600,000 iterations & wrapped DEK
        failVaultWith500 = false
        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctx1, "StrongVaultPass!2026", session, rest))
        val storedVault = vaultRows[session.userId]
        assertNotNull(storedVault)
        assertEquals(600_000, storedVault!!.get("kdf_iterations").asInt)
        assertTrue(SyncCryptoEngine.isEncryptedEnvelope(storedVault.get("wrapped_dek").asString))

        // Second device unlocks same DEK, and rejects wrong passphrase
        val ctx2 = createTestContext()
        val ks2 = SecureKeyStore.createForTesting(InMemorySharedPreferences())
        PolicySyncManager.keyStoreProviderForTesting = { ks2 }

        assertFalse(PolicySyncManager.initializeOrUnlockVault(ctx2, "WrongVaultPass", session, rest))
        assertNull(ks2.dekB64)

        assertTrue(PolicySyncManager.initializeOrUnlockVault(ctx2, "StrongVaultPass!2026", session, rest))
        assertArrayEquals(
            SyncCryptoEngine.decodeBase64(ks1.dekB64!!),
            SyncCryptoEngine.decodeBase64(ks2.dekB64!!)
        )
    }
}
