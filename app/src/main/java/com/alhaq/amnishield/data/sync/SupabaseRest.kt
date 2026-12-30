package com.alhaq.amnishield.data.sync

import android.util.Log
import com.alhaq.amnishield.BuildConfig
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class SupabaseRest(
    internal val baseUrl: String = BASE_URL,
    internal val anonKey: String = ANON_KEY,
) {
    private val client = OkHttpClient()
    private val gson = Gson()
    private val jsonType = "application/json".toMediaType()

    /** Exception raised for non-2xx responses from Supabase Auth endpoints, retaining the HTTP status code. */
    class AuthHttpException(val code: Int, message: String) : IOException(message)

    data class Session(
        val accessToken: String,
        val refreshToken: String,
        val userId: String,
        val email: String? = null,
        val expiresAt: Long = System.currentTimeMillis() + 3600_000L,
    )

    data class VaultRow(
        val saltB64: String,
        val kdfIterations: Int = SyncCryptoEngine.DEFAULT_KDF_ITERATIONS,
        val paramsJson: String = """{"alg":"PBKDF2-SHA256","iterations":${SyncCryptoEngine.DEFAULT_KDF_ITERATIONS}}""",
        val wrappedB64: String
    )

    data class SyncRow(
        val namespace: String,
        val recordKey: String,
        val deviceId: String?,
        val ciphertext: String,
        val version: Long,
        val deleted: Boolean,
        val updatedAt: String,
    )

    data class DeviceRow(
        val id: String,
        val platform: String,
        val label: String,
        val lastSeen: String?,
        val deviceName: String = label,
        val ownerId: String? = null,
        val userId: String? = null,
        val isManaged: Boolean = false,
        val isOnline: Boolean = false,
        val syncEnabled: Boolean = true,
        val lastHeartbeat: String? = lastSeen,
        val policyPayload: JsonObject? = null,
        val policyScope: String = "global",
        val profileId: String? = null,
        val pinScope: String = "none",
        val guardianPinHash: String? = null,
        val appliedPolicyVersion: Long = 0L,
        val appliedSummary: JsonObject? = null,
        val appVersion: String? = null
    )

    data class UserProfile(
        val id: String,
        val email: String?,
        val isPremium: Boolean,
        val role: String,
        val licenseKey: String?,
        val workspaceMode: String = "unified",
        val guardianMasterPinHash: String? = null,
        val isDeveloperAdmin: Boolean = false,
        val username: String? = null
    )

    data class FounderEntitlement(
        val isEligible: Boolean,
        val qualifyingPlan: String? = null,
        val paidMonthlyStreak: Int = 0,
        val revokedReason: String? = null
    )

    sealed class UsernameUpdateResult {
        data class Success(val username: String) : UsernameUpdateResult()
        data class Error(val message: String) : UsernameUpdateResult()
    }

    data class PairingSessionResult(
        val success: Boolean,
        val deviceId: String? = null,
        val ownerId: String? = null,
        val pairingToken: String? = null,
        val expiresAt: String? = null,
        val activeCount: Int = 0,
        val errorCode: String? = null,
        val message: String = ""
    )

    data class PairingResult(
        val success: Boolean,
        val deviceId: String?,
        val ownerId: String?,
        val isManaged: Boolean,
        val policyPayload: JsonObject?,
        val message: String,
        val errorCode: String? = null,
        val activeCount: Int = 0
    )

    data class DeviceQuotaResult(
        val allowed: Boolean,
        val activeCount: Int = 0,
        val message: String = "",
        val maxDevices: Int = PolicySyncManager.MAX_PAIRED_DEVICES
    )

    data class CommunityAccessResult(
        val success: Boolean,
        val status: String? = null,
        val appId: String? = null,
        val licenseKey: String? = null,
        val tempExpiresAt: Long? = null,
        val verifiedExpiresAt: Long? = null,
        val message: String? = null,
    )

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value.trim(), StandardCharsets.UTF_8.name())

    private fun parseJsonArrayOrNull(text: String?): JsonArray? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            JsonParser.parseString(text).takeIf { it.isJsonArray }?.asJsonArray
        }.getOrNull()
    }

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString

    private fun JsonObject.long(key: String): Long? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong

    private fun JsonObject.bool(key: String): Boolean? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonObject }?.asJsonObject

    private fun parseObjectSafely(rawText: String): JsonObject {
        if (rawText.isBlank()) return JsonObject()
        return runCatching { JsonParser.parseString(rawText).takeIf { it.isJsonObject }?.asJsonObject }
            .getOrNull() ?: JsonObject()
    }

    private fun extractAuthError(obj: JsonObject, statusCode: Int): String =
        listOf("error_description", "msg", "message", "error")
            .firstNotNullOfOrNull { field -> obj.str(field)?.takeIf { it.isNotBlank() } }
            ?: "Request failed ($statusCode)"

    private fun parseSession(payload: JsonObject): Session? {
        val jwt = payload.str("access_token") ?: return null
        val userNode = payload.obj("user") ?: return null
        val uid = userNode.str("id") ?: return null
        val ttlSeconds = payload.long("expires_in") ?: 3600L
        return Session(
            accessToken = jwt,
            refreshToken = payload.str("refresh_token").orEmpty(),
            userId = uid,
            email = userNode.str("email"),
            expiresAt = System.currentTimeMillis() + ttlSeconds * 1_000L,
        )
    }

    private fun postAuth(path: String, payload: JsonObject): JsonObject {
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/$path")
            .header("apikey", anonKey)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        return client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            val parsed = parseObjectSafely(rawBody)
            if (!response.isSuccessful) {
                throw AuthHttpException(response.code, extractAuthError(parsed, response.code))
            }
            parsed
        }
    }

    private fun credentialsBody(email: String, password: String): JsonObject =
        JsonObject().apply {
            addProperty("email", email.trim().lowercase())
            addProperty("password", password)
        }

    fun signUp(email: String, password: String): Session? {
        val responseObj = postAuth("signup", credentialsBody(email, password))
        parseSession(responseObj)?.let { return it }
        val identitiesElem = responseObj.get("identities")
        val noIdentities = identitiesElem != null && identitiesElem.isJsonArray && identitiesElem.asJsonArray.size() == 0
        if (noIdentities) {
            throw AuthHttpException(409, "An account with this email already exists. Please sign in instead.")
        }
        return null
    }

    fun signIn(email: String, password: String): Session =
        parseSession(postAuth("token?grant_type=password", credentialsBody(email, password)))
            ?: throw IOException("Authentication succeeded without returning a session payload.")

    fun signInWithGoogleIdToken(idToken: String): Session? {
        val body = JsonObject().apply {
            addProperty("provider", "google")
            addProperty("id_token", idToken.trim())
        }
        return parseSession(postAuth("token?grant_type=id_token", body))
    }

    fun refresh(refreshToken: String): Session {
        val body = JsonObject().apply { addProperty("refresh_token", refreshToken) }
        return parseSession(postAuth("token?grant_type=refresh_token", body))
            ?: throw IOException("Session refresh response did not contain a valid token pair.")
    }

    fun sendEmailOtp(
        email: String,
        emailRedirectTo: String = "https://app.amnishield.com/activate",
        createUser: Boolean = true
    ) {
        val trimmedEmail = email.trim().lowercase()
        val body = JsonObject().apply {
            addProperty("email", trimmedEmail)
            addProperty("create_user", createUser)
            val options = JsonObject().apply {
                addProperty("email_redirect_to", emailRedirectTo)
            }
            add("options", options)
            addProperty("email_redirect_to", emailRedirectTo)
        }
        postAuth("otp", body)
    }

    /**
     * Initiates an authenticated email change on the existing Supabase Auth user (`PUT /auth/v1/user`),
     * triggering GoTrue's email-change OTP/confirmation flow without creating a duplicate account.
     */
    fun requestEmailChange(session: Session, newEmail: String) {
        val cleanEmail = newEmail.trim().lowercase()
        if (cleanEmail.isBlank()) {
            throw IllegalArgumentException("Email address cannot be blank.")
        }
        val body = JsonObject().apply { addProperty("email", cleanEmail) }
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/user")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Content-Type", "application/json")
            .put(body.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val obj = if (text.isBlank()) JsonObject() else {
                try {
                    gson.fromJson(text, JsonObject::class.java)
                } catch (_: Exception) {
                    JsonObject()
                }
            }
            if (!resp.isSuccessful) {
                val msg = obj.get("error_description")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: obj.get("msg")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: obj.get("message")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: obj.get("error")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                    ?: "Email change request failed (${resp.code})"
                throw AuthHttpException(resp.code, msg)
            }
        }
    }

    /**
     * Verifies a Supabase Auth email-change OTP code (`type = "email_change"`, with fallback to `"email"`),
     * returning the updated [Session] for the existing user.
     */
    fun verifyEmailChangeOtp(email: String, token: String): Session {
        val cleanToken = token.replace("\\s+".toRegex(), "").trim()
        val cleanEmail = email.trim().lowercase()
        try {
            val body = JsonObject().apply {
                addProperty("email", cleanEmail)
                addProperty("token", cleanToken)
                addProperty("type", "email_change")
            }
            val session = parseSession(postAuth("verify", body))
            if (session != null) return session
        } catch (e: Exception) {
            try {
                val fallbackBody = JsonObject().apply {
                    addProperty("email", cleanEmail)
                    addProperty("token", cleanToken)
                    addProperty("type", "email")
                }
                val session = parseSession(postAuth("verify", fallbackBody))
                if (session != null) return session
            } catch (_: Exception) {
                // ignore fallback error and throw primary error
            }
            throw e
        }
        throw IOException("Invalid or expired email change verification code.")
    }

    fun verifyOtp(email: String, token: String, type: String = "email"): Session {
        val normalizedToken = token.filterNot { it.isWhitespace() }
        val normalizedEmail = email.trim().lowercase()
        val candidateTypes = buildList {
            add(type)
            when (type) {
                "email" -> { add("signup"); add("magiclink"); add("recovery") }
                "signup" -> { add("email"); add("magiclink") }
            }
        }
        var primaryError: AuthHttpException? = null
        for (otpType in candidateTypes) {
            val requestBody = JsonObject().apply {
                addProperty("email", normalizedEmail)
                addProperty("token", normalizedToken)
                addProperty("type", otpType)
            }
            try {
                parseSession(postAuth("verify", requestBody))?.let { return it }
            } catch (err: AuthHttpException) {
                if (primaryError == null) primaryError = err
            }
        }
        primaryError?.let { throw it }
        throw IOException("Invalid or expired verification code.")
    }

    fun fetchProfile(session: Session): UserProfile? {
        val encodedUserId = urlEncode(session.userId)
        val text = try {
            authedGet(
                session,
                "profiles?id=eq.$encodedUserId&select=id,email,is_premium,role,license_key,workspace_mode,guardian_master_pin_hash,is_developer_admin,username"
            )
        } catch (e: IOException) {
            if (e.message?.contains("read failed (400)") == true) {
                authedGet(
                    session,
                    "profiles?id=eq.$encodedUserId&select=id,email,is_premium,role,license_key,workspace_mode,guardian_master_pin_hash"
                )
            } else {
                throw e
            }
        }
        val arr = parseJsonArrayOrNull(text) ?: return null
        if (arr.size() == 0) return null
        val o = arr[0].takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val userId = o.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return null
        return UserProfile(
            id = userId,
            email = o.get("email")?.takeIf { !it.isJsonNull }?.asString,
            isPremium = o.get("is_premium")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
            role = o.get("role")?.takeIf { !it.isJsonNull }?.asString ?: "user",
            licenseKey = o.get("license_key")?.takeIf { !it.isJsonNull }?.asString,
            workspaceMode = o.get("workspace_mode")?.takeIf { !it.isJsonNull }?.asString ?: "unified",
            guardianMasterPinHash = o.get("guardian_master_pin_hash")?.takeIf { !it.isJsonNull }?.asString,
            isDeveloperAdmin = o.get("is_developer_admin")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
            username = o.get("username")?.takeIf { !it.isJsonNull }?.asString,
        )
    }

    fun fetchUserProfile(session: Session): UserProfile? = fetchProfile(session)

    fun fetchProfileByEmail(email: String, accessToken: String? = null): UserProfile? {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return null
        val cleanEmail = email.trim().lowercase()
        val encodedEmail = urlEncode(cleanEmail)
        val selectPaths = listOf(
            "profiles?email=eq.$encodedEmail&select=id,email,is_premium,role,license_key,is_developer_admin",
            "profiles?email=eq.$encodedEmail&select=id,email,is_premium,role,license_key"
        )
        for (path in selectPaths) {
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/$path")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 400) return@use
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful || text.isBlank()) return null
                val arr = gson.fromJson(text, JsonArray::class.java)
                if (arr == null || arr.size() == 0) return null
                val o = arr[0].asJsonObject
                return UserProfile(
                    id = o.get("id")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                    email = o.get("email")?.takeIf { !it.isJsonNull }?.asString ?: cleanEmail,
                    isPremium = o.get("is_premium")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                    role = o.get("role")?.takeIf { !it.isJsonNull }?.asString ?: "user",
                    licenseKey = o.get("license_key")?.takeIf { !it.isJsonNull }?.asString,
                    isDeveloperAdmin = o.get("is_developer_admin")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                )
            }
        }
        return null
    }

    fun resend(email: String, type: String) {
        val payload = JsonObject().apply {
            addProperty("email", email.trim().lowercase())
            addProperty("type", type)
        }
        postAuth("resend", payload)
    }

    fun recover(email: String) {
        val payload = JsonObject().apply {
            addProperty("email", email.trim().lowercase())
        }
        postAuth("recover", payload)
    }

    fun updatePassword(session: Session, newPassword: String) {
        val payload = JsonObject().apply { addProperty("password", newPassword) }
        val request = Request.Builder()
            .url("$baseUrl/auth/v1/user")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Content-Type", "application/json")
            .put(payload.toString().toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Password update rejected (${response.code})")
            }
        }
    }

    fun deleteAccount(session: Session): Boolean {
        val req = Request.Builder()
            .url("$baseUrl/functions/v1/delete-account")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Content-Type", "application/json")
            .post("{}".toRequestBody(jsonType))
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.e(TAG, "delete-account Edge Function failed (${resp.code}): ${resp.body?.string()}")
                }
                resp.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "delete-account Edge Function exception", e)
            false
        }
    }

    private fun executeRestRequest(
        session: Session,
        path: String,
        method: String,
        bodyJson: String? = null,
        preferHeader: String? = null,
        failureLabel: String,
    ): String {
        val builder = Request.Builder()
            .url("$baseUrl/rest/v1/$path")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer ${session.accessToken}")
        if (preferHeader != null) {
            builder.header("Prefer", preferHeader)
        }
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder
                .header("Content-Type", "application/json")
                .post((bodyJson ?: "").toRequestBody(jsonType))
            "PATCH" -> builder
                .header("Content-Type", "application/json")
                .patch((bodyJson ?: "").toRequestBody(jsonType))
            else -> throw IllegalArgumentException("Unsupported REST method: $method")
        }
        return client.newCall(builder.build()).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("$failureLabel (${response.code}): $responseText")
            }
            responseText
        }
    }

    private fun authedGet(session: Session, path: String): String =
        executeRestRequest(
            session = session,
            path = path,
            method = "GET",
            failureLabel = "read failed",
        )

    private fun authedPost(session: Session, path: String, jsonBody: String, prefer: String): String =
        executeRestRequest(
            session = session,
            path = path,
            method = "POST",
            bodyJson = jsonBody,
            preferHeader = prefer,
            failureLabel = "write failed",
        )

    fun getVault(session: Session): VaultRow? {
        val uid = urlEncode(session.userId)
        val raw = authedGet(session, "vault?user_id=eq.$uid&select=kdf_salt,kdf_iterations,kdf_params,wrapped_dek")
        val firstRow = parseJsonArrayOrNull(raw)?.takeIf { it.size() > 0 }?.get(0)
            ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val paramsNode = firstRow.obj("kdf_params")
        val rawIterations = firstRow.get("kdf_iterations")?.takeIf { !it.isJsonNull }?.asInt
            ?: paramsNode?.get("iterations")?.takeIf { !it.isJsonNull }?.asInt
            ?: SyncCryptoEngine.DEFAULT_KDF_ITERATIONS
        val boundedIterations = rawIterations.coerceIn(
            SyncCryptoEngine.MIN_KDF_ITERATIONS,
            SyncCryptoEngine.MAX_KDF_ITERATIONS,
        )
        val serializedParams = paramsNode?.toString()
            ?: """{"alg":"PBKDF2-SHA256","iterations":$rawIterations}"""
        return VaultRow(
            saltB64 = firstRow.str("kdf_salt") ?: return null,
            kdfIterations = boundedIterations,
            paramsJson = serializedParams,
            wrappedB64 = firstRow.str("wrapped_dek") ?: return null,
        )
    }

    fun insertVault(
        session: Session,
        saltB64: String,
        wrappedB64: String,
        kdfIterations: Int = SyncCryptoEngine.DEFAULT_KDF_ITERATIONS,
        paramsJson: String = """{"alg":"PBKDF2-SHA256","iterations":$kdfIterations}"""
    ) {
        val boundedIterations = kdfIterations.coerceIn(
            SyncCryptoEngine.MIN_KDF_ITERATIONS,
            SyncCryptoEngine.MAX_KDF_ITERATIONS,
        )
        val record = JsonObject().apply {
            addProperty("user_id", session.userId)
            addProperty("kdf_salt", saltB64)
            addProperty("kdf_iterations", boundedIterations)
            add("kdf_params", parseObjectSafely(paramsJson))
            addProperty("wrapped_dek", wrappedB64)
            addProperty("updated_at", java.time.Instant.now().toString())
        }
        authedPost(
            session = session,
            path = "vault?on_conflict=user_id",
            jsonBody = JsonArray().apply { add(record) }.toString(),
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    fun upsertDevice(
        session: Session,
        id: String,
        platform: String,
        label: String,
        fcmToken: String? = null,
        policyPayload: JsonObject? = null
    ) {
        val timestamp = java.time.Instant.now().toString()
        val record = JsonObject().apply {
            addProperty("id", id)
            addProperty("user_id", session.userId)
            addProperty("owner_id", session.userId)
            addProperty("platform", platform)
            addProperty("label", label)
            addProperty("device_name", label)
            addProperty("last_seen", timestamp)
            addProperty("last_heartbeat", timestamp)
            addProperty("is_online", true)
            addProperty("sync_enabled", true)
            fcmToken?.let { addProperty("fcm_token", it) }
            policyPayload?.let { add("policy_payload", it) }
        }
        authedPost(
            session = session,
            path = "devices?on_conflict=id",
            jsonBody = JsonArray().apply { add(record) }.toString(),
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    private fun parseDeviceRow(node: JsonObject): DeviceRow? {
        val deviceId = node.str("id") ?: return null
        val displayLabel = node.str("label") ?: node.str("device_name").orEmpty()
        val resolvedName = node.str("device_name") ?: displayLabel
        val seenAt = node.str("last_seen") ?: node.str("last_heartbeat")
        val heartbeatAt = node.str("last_heartbeat") ?: seenAt
        return DeviceRow(
            id = deviceId,
            platform = node.str("platform") ?: "device",
            label = displayLabel,
            lastSeen = seenAt,
            deviceName = resolvedName,
            ownerId = node.str("owner_id"),
            userId = node.str("user_id"),
            isManaged = node.bool("is_managed") ?: false,
            isOnline = node.bool("is_online") ?: false,
            syncEnabled = node.bool("sync_enabled") ?: true,
            lastHeartbeat = heartbeatAt,
            policyPayload = node.obj("policy_payload"),
        )
    }

    fun devices(session: Session): List<DeviceRow> {
        val uid = urlEncode(session.userId)
        val projection = "id,owner_id,user_id,device_name,label,platform,is_managed,policy_payload,last_heartbeat,last_seen,is_online,sync_enabled"
        val query = "devices?or=(user_id.eq.$uid,owner_id.eq.$uid)&select=$projection&order=last_heartbeat.desc.nullslast"
        val array = parseJsonArrayOrNull(authedGet(session, query)) ?: return emptyList()
        return array.mapNotNull { element ->
            element.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseDeviceRow)
        }
    }

    fun clearDeviceToken(session: Session, id: String) {
        val encodedDeviceId = urlEncode(id)
        val patchBody = JsonObject().apply { add("fcm_token", JsonNull.INSTANCE) }.toString()
        runCatching {
            executeRestRequest(
                session = session,
                path = "devices?id=eq.$encodedDeviceId",
                method = "PATCH",
                bodyJson = patchBody,
                preferHeader = "return=minimal",
                failureLabel = "token clear failed",
            )
        }
    }

    fun fetchDevicePolicy(deviceId: String, accessToken: String?): JsonObject? {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return null
        if (deviceId.isBlank()) return null
        val encodedId = urlEncode(deviceId)
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/devices?id=eq.$encodedId&select=id,owner_id,user_id,device_name,label,is_managed,policy_payload,sync_enabled")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            val array = gson.fromJson(body, JsonArray::class.java)
            if (array == null || array.size() == 0) return null
            val devObj = array[0].asJsonObject
            return if (devObj.has("policy_payload") && !devObj.get("policy_payload").isJsonNull && devObj.get("policy_payload").isJsonObject) {
                devObj.getAsJsonObject("policy_payload")
            } else {
                null
            }
        }
    }

    fun updateDevicePolicy(
        deviceId: String,
        policyPayload: JsonObject,
        deviceName: String? = null,
        accessToken: String?
    ): Boolean {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return false
        if (deviceId.isBlank()) return false
        val encodedId = urlEncode(deviceId)
        val nowIso = java.time.Instant.now().toString()
        val updateObj = JsonObject().apply {
            add("policy_payload", policyPayload)
            addProperty("last_heartbeat", nowIso)
            addProperty("last_seen", nowIso)
            addProperty("is_online", true)
            addProperty("sync_enabled", true)
            addProperty("platform", "android")
            if (!deviceName.isNullOrBlank()) {
                addProperty("device_name", deviceName)
                addProperty("label", deviceName)
            }
        }
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/devices?id=eq.$encodedId")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(updateObj.toString().toRequestBody(jsonType))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "updateDevicePolicy failed (${resp.code})")
            }
            return resp.isSuccessful
        }
    }

    fun fetchPolicyByOwner(ownerId: String, accessToken: String?): JsonObject? {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return null
        if (ownerId.isBlank()) return null
        val encodedOwner = urlEncode(ownerId)
        val req = Request.Builder()
            .url("$baseUrl/rest/v1/devices?or=(owner_id.eq.$encodedOwner,user_id.eq.$encodedOwner)&select=id,policy_payload,last_heartbeat&order=last_heartbeat.desc.nullslast")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            val array = gson.fromJson(body, JsonArray::class.java) ?: return null
            for (elem in array) {
                val obj = elem.asJsonObject
                if (obj.has("policy_payload") && !obj.get("policy_payload").isJsonNull && obj.get("policy_payload").isJsonObject) {
                    val payload = obj.getAsJsonObject("policy_payload")
                    if (payload.entrySet().isNotEmpty()) {
                        return payload
                    }
                }
            }
            return null
        }
    }

    fun upsertDevicePolicyForOwner(
        ownerId: String,
        deviceId: String?,
        deviceName: String,
        policyPayload: JsonObject,
        accessToken: String?
    ): Boolean {
        val token = accessToken?.takeIf { it.isNotBlank() } ?: return false
        if (ownerId.isBlank()) return false
        val nowIso = java.time.Instant.now().toString()
        if (!deviceId.isNullOrBlank()) {
            if (updateDevicePolicy(deviceId, policyPayload, deviceName, token)) {
                return true
            }
        }
        val encodedOwner = urlEncode(ownerId)
        val updateObj = JsonObject().apply {
            add("policy_payload", policyPayload)
            addProperty("last_heartbeat", nowIso)
            addProperty("last_seen", nowIso)
            addProperty("is_online", true)
            addProperty("sync_enabled", true)
        }
        val patchReq = Request.Builder()
            .url("$baseUrl/rest/v1/devices?or=(owner_id.eq.$encodedOwner,user_id.eq.$encodedOwner)&platform=eq.android")
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(updateObj.toString().toRequestBody(jsonType))
            .build()
        client.newCall(patchReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "upsertDevicePolicyForOwner failed (${resp.code})")
            }
            return resp.isSuccessful
        }
    }

    fun fetchDeviceMetadata(session: Session, deviceId: String): DeviceRow? {
        if (deviceId.isBlank()) return null
        return try {
            val encodedId = urlEncode(deviceId)
            val cols = "id,platform,label,device_name,owner_id,user_id,is_managed,policy_scope,profile_id," +
                "pin_scope,guardian_pin_hash,applied_policy_version,applied_summary,app_version,last_seen,last_heartbeat,is_online,sync_enabled"
            val text = authedGet(session, "devices?id=eq.$encodedId&select=$cols&limit=1")
            val arr = parseJsonArrayOrNull(text) ?: return null
            if (arr.size() == 0) return null
            val o = arr[0].asJsonObject
            val labelVal = o.get("label")?.takeIf { !it.isJsonNull }?.asString
                ?: o.get("device_name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val devNameVal = o.get("device_name")?.takeIf { !it.isJsonNull }?.asString ?: labelVal
            val summaryObj = if (o.has("applied_summary") && !o.get("applied_summary").isJsonNull && o.get("applied_summary").isJsonObject) {
                o.getAsJsonObject("applied_summary")
            } else null
            DeviceRow(
                id = o.get("id").asString,
                platform = o.get("platform")?.takeIf { !it.isJsonNull }?.asString ?: "android",
                label = labelVal,
                lastSeen = o.get("last_seen")?.takeIf { !it.isJsonNull }?.asString,
                deviceName = devNameVal,
                ownerId = o.get("owner_id")?.takeIf { !it.isJsonNull }?.asString,
                userId = o.get("user_id")?.takeIf { !it.isJsonNull }?.asString,
                isManaged = o.get("is_managed")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                isOnline = o.get("is_online")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                syncEnabled = o.get("sync_enabled")?.takeIf { !it.isJsonNull }?.asBoolean ?: true,
                lastHeartbeat = o.get("last_heartbeat")?.takeIf { !it.isJsonNull }?.asString,
                policyPayload = null,
                policyScope = o.get("policy_scope")?.takeIf { !it.isJsonNull }?.asString ?: "global",
                profileId = o.get("profile_id")?.takeIf { !it.isJsonNull }?.asString,
                pinScope = o.get("pin_scope")?.takeIf { !it.isJsonNull }?.asString ?: "none",
                guardianPinHash = o.get("guardian_pin_hash")?.takeIf { !it.isJsonNull }?.asString,
                appliedPolicyVersion = o.get("applied_policy_version")?.takeIf { !it.isJsonNull }?.asLong ?: 0L,
                appliedSummary = summaryObj,
                appVersion = o.get("app_version")?.takeIf { !it.isJsonNull }?.asString
            )
        } catch (e: Exception) {
            Log.w(TAG, "fetchDeviceMetadata failed for $deviceId", e)
            null
        }
    }

    fun patchDeviceMetadata(
        session: Session,
        deviceId: String,
        deviceName: String? = null,
        appliedPolicyVersion: Long? = null,
        appliedSummary: JsonObject? = null,
        appVersion: String? = null,
        policyScope: String? = null,
        clearProfileId: Boolean = false
    ): Boolean {
        if (deviceId.isBlank()) return false
        return try {
            val encodedId = urlEncode(deviceId)
            val nowIso = java.time.Instant.now().toString()
            val updateObj = JsonObject().apply {
                addProperty("last_heartbeat", nowIso)
                addProperty("last_seen", nowIso)
                addProperty("is_online", true)
                addProperty("sync_enabled", true)
                addProperty("platform", "android")
                if (!deviceName.isNullOrBlank()) {
                    addProperty("device_name", deviceName)
                    addProperty("label", deviceName)
                }
                if (appliedPolicyVersion != null && appliedPolicyVersion > 0L) {
                    addProperty("applied_policy_version", appliedPolicyVersion)
                }
                if (appliedSummary != null) {
                    add("applied_summary", appliedSummary)
                }
                if (!appVersion.isNullOrBlank()) {
                    addProperty("app_version", appVersion)
                }
                if (!policyScope.isNullOrBlank()) {
                    addProperty("policy_scope", policyScope)
                }
                if (clearProfileId) {
                    add("profile_id", JsonNull.INSTANCE)
                }
            }
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/devices?id=eq.$encodedId")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(updateObj.toString().toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "patchDeviceMetadata failed (${resp.code})")
                }
                resp.isSuccessful
            }
        } catch (e: Exception) {
            Log.w(TAG, "patchDeviceMetadata exception", e)
            false
        }
    }

    sealed class CloudPolicyFetchResult {
        data class Found(val payload: JsonObject) : CloudPolicyFetchResult()
        data object Empty : CloudPolicyFetchResult()
        data object Locked : CloudPolicyFetchResult()
        data class Error(val message: String) : CloudPolicyFetchResult()
    }

    fun fetchUserCloudPolicy(
        session: Session,
        preferredDeviceId: String? = null,
        dekBytes: ByteArray? = null,
        policyScope: String = "global",
        profileId: String? = null
    ): JsonObject? {
        return when (
            val res = fetchUserCloudPolicyWithStatus(
                session = session,
                preferredDeviceId = preferredDeviceId,
                dekBytes = dekBytes,
                policyScope = policyScope,
                profileId = profileId
            )
        ) {
            is CloudPolicyFetchResult.Found -> res.payload
            else -> null
        }
    }

    fun fetchUserCloudPolicyWithStatus(
        session: Session,
        preferredDeviceId: String? = null,
        dekBytes: ByteArray? = null,
        policyScope: String = "global",
        profileId: String? = null
    ): CloudPolicyFetchResult {
        // Strict Zero-Knowledge E2EE: only read encrypted `sync_records` (`policy_v2` / `amnishield_config`).
        if (dekBytes == null || dekBytes.size != 32) {
            return CloudPolicyFetchResult.Locked
        }
        val candidateKeys = when {
            policyScope == "custom" && !preferredDeviceId.isNullOrBlank() ->
                listOf("device:$preferredDeviceId", "global", "default", "master")
            policyScope == "profile" && !profileId.isNullOrBlank() ->
                listOf("profile:$profileId", "global", "default", "master")
            else ->
                listOf("global", "default", "master")
        }
        try {
            val encodedUid = urlEncode(session.userId)
            val inList = candidateKeys.joinToString(",") { urlEncode(it) }
            val path = "sync_records?user_id=eq.$encodedUid&namespace=in.(policy_v2,amnishield_config)" +
                "&record_key=in.($inList)&deleted=eq.false&order=updated_at.desc&limit=8&select=namespace,record_key,ciphertext,version,updated_at"
            val text = authedGet(session, path)
            val arr = parseJsonArrayOrNull(text)
                ?: return CloudPolicyFetchResult.Error("Malformed sync_records response")
            val rows = arr.mapNotNull { it.takeIf { el -> el.isJsonObject }?.asJsonObject }
            var hadDecryptFailure = false
            for (targetKey in candidateKeys) {
                val matchingRows = rows.filter {
                    it.get("record_key")?.takeIf { rk -> !rk.isJsonNull }?.asString == targetKey
                }
                for (row in matchingRows) {
                    val rawCipher = row.get("ciphertext")?.takeIf { !it.isJsonNull }?.asString ?: continue
                    if (!SyncCryptoEngine.isEncryptedEnvelope(rawCipher)) continue
                    try {
                        val decryptedJson = SyncCryptoEngine.decryptRecord(
                            envelope = rawCipher,
                            dek = dekBytes,
                            userId = session.userId,
                            recordKey = targetKey
                        )
                        val parsed = gson.fromJson(decryptedJson, JsonObject::class.java)
                        if (parsed != null && parsed.entrySet().isNotEmpty()) {
                            row.get("version")?.takeIf { !it.isJsonNull }?.asLong?.let { ver ->
                                parsed.addProperty("_sync_record_version", ver)
                            }
                            return CloudPolicyFetchResult.Found(parsed)
                        }
                    } catch (decErr: Exception) {
                        hadDecryptFailure = true
                        Log.e(TAG, "Failed to decrypt sync_records entry ($targetKey)", decErr)
                    }
                }
            }
            return if (hadDecryptFailure) {
                CloudPolicyFetchResult.Error("Failed to decrypt existing encrypted sync record.")
            } else {
                CloudPolicyFetchResult.Empty
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query encrypted sync_records", e)
            return CloudPolicyFetchResult.Error(e.message ?: "Failed to query sync_records")
        }
    }

    fun pushUserCloudPolicy(
        session: Session,
        deviceId: String,
        deviceName: String,
        policyPayload: JsonObject,
        dekBytes: ByteArray? = null,
        targetRecordKey: String = "global",
        appliedSummary: JsonObject? = null,
        appVersion: String? = null
    ): Boolean {
        val nowVersion = System.currentTimeMillis()
        val plaintextJson = policyPayload.toString()

        // Strictly require client-side AES-256-GCM encryption for sync_records (zero cleartext policy uploads).
        if (dekBytes == null || dekBytes.size != 32) {
            Log.w(TAG, "Refusing sync_records upload: E2EE vault DEK not unlocked.")
            return false
        }
        return try {
            val cleanKey = targetRecordKey.ifBlank { "global" }
            val encrypted = SyncCryptoEngine.encryptRecord(
                plaintextJson = plaintextJson,
                dek = dekBytes,
                userId = session.userId,
                recordKey = cleanKey
            )
            upsertRecord(
                session = session,
                namespace = "policy_v2",
                recordKey = cleanKey,
                deviceId = deviceId,
                ciphertextB64 = encrypted,
                version = nowVersion,
                deleted = false
            )
            patchDeviceMetadata(
                session = session,
                deviceId = deviceId,
                deviceName = deviceName,
                appliedPolicyVersion = nowVersion,
                appliedSummary = appliedSummary,
                appVersion = appVersion
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to push encrypted policy_v2 sync record", e)
            false
        }
    }

    fun pushEncryptedAppInventory(
        session: Session,
        deviceId: String,
        appsJson: String,
        dekBytes: ByteArray?
    ): Boolean {
        if (dekBytes == null || dekBytes.size != 32 || deviceId.isBlank()) return false
        return try {
            val recordKey = "apps:$deviceId"
            val encrypted = SyncCryptoEngine.encryptRecord(
                plaintextJson = appsJson,
                dek = dekBytes,
                userId = session.userId,
                recordKey = recordKey
            )
            upsertRecord(
                session = session,
                namespace = "device_inventory",
                recordKey = recordKey,
                deviceId = deviceId,
                ciphertextB64 = encrypted,
                version = System.currentTimeMillis(),
                deleted = false
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to push encrypted app inventory", e)
            false
        }
    }

    private fun parseSyncRow(node: JsonObject): SyncRow? {
        val namespace = node.str("namespace") ?: return null
        val key = node.str("record_key") ?: return null
        val cipher = node.str("ciphertext") ?: return null
        val version = node.long("version") ?: return null
        val deleted = node.bool("deleted") ?: return null
        val updatedAt = node.str("updated_at") ?: return null
        return SyncRow(
            namespace = namespace,
            recordKey = key,
            deviceId = node.str("device_id"),
            ciphertext = cipher,
            version = version,
            deleted = deleted,
            updatedAt = updatedAt,
        )
    }

    fun pull(session: Session, cursor: String): List<SyncRow> {
        val uid = urlEncode(session.userId)
        val since = urlEncode(cursor)
        val projection = "namespace,record_key,device_id,ciphertext,version,deleted,updated_at"
        val query = "sync_records?user_id=eq.$uid&updated_at=gt.$since&order=updated_at.asc&select=$projection"
        val array = parseJsonArrayOrNull(authedGet(session, query)) ?: return emptyList()
        return array.mapNotNull { element ->
            element.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseSyncRow)
        }
    }

    fun upsertRecord(
        session: Session,
        namespace: String,
        recordKey: String,
        deviceId: String,
        ciphertextB64: String,
        version: Long,
        deleted: Boolean = false
    ) {
        if (!deleted && !SyncCryptoEngine.isEncryptedEnvelope(ciphertextB64)) {
            throw SecurityException("Refusing unencrypted sync_records write; expected v1 AES-GCM envelope.")
        }
        val entry = JsonObject().apply {
            addProperty("user_id", session.userId)
            addProperty("namespace", namespace)
            addProperty("record_key", recordKey)
            addProperty("device_id", deviceId)
            addProperty("ciphertext", ciphertextB64)
            addProperty("version", version)
            addProperty("deleted", deleted)
            addProperty("updated_at", java.time.Instant.now().toString())
        }
        authedPost(
            session = session,
            path = "sync_records?on_conflict=user_id,namespace,record_key",
            jsonBody = JsonArray().apply { add(entry) }.toString(),
            prefer = "resolution=merge-duplicates,return=minimal",
        )
    }

    fun checkDeviceQuota(
        userId: String,
        currentDeviceId: String? = null,
        accessToken: String? = null
    ): DeviceQuotaResult {
        val token = accessToken?.takeIf { it.isNotBlank() }
            ?: return DeviceQuotaResult(allowed = false, activeCount = 0, message = "Authentication required to verify device quota.")
        return try {
            val encodedUid = urlEncode(userId)
            var isPremium = false
            runCatching {
                val profReq = Request.Builder()
                    .url("$baseUrl/rest/v1/profiles?id=eq.$encodedUid&select=is_premium&limit=1")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
                client.newCall(profReq).execute().use { profResp ->
                    if (profResp.isSuccessful) {
                        val profArr = parseJsonArrayOrNull(profResp.body?.string())
                        if (profArr != null && profArr.size() > 0 && profArr[0].isJsonObject) {
                            isPremium = profArr[0].asJsonObject.get("is_premium")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                        }
                    }
                }
            }
            val maxDevices = PolicySyncManager.getMaxDevicesForPlan(isPremium)

            val req = Request.Builder()
                .url("$baseUrl/rest/v1/devices?or=(user_id.eq.$encodedUid,owner_id.eq.$encodedUid)&select=id,platform,pairing_token")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return DeviceQuotaResult(allowed = false, activeCount = 0, message = "Quota check failed (${resp.code})", maxDevices = maxDevices)
                }
                val text = resp.body?.string().orEmpty()
                val parsed = if (text.isBlank()) JsonArray() else JsonParser.parseString(text)
                val arr = when {
                    parsed.isJsonNull -> return DeviceQuotaResult(allowed = true, activeCount = 0, maxDevices = maxDevices)
                    parsed.isJsonArray -> parsed.asJsonArray
                    else -> return DeviceQuotaResult(allowed = false, activeCount = 0, message = "Unexpected quota response format", maxDevices = maxDevices)
                }
                val activeDevices = mutableListOf<JsonObject>()
                for (elem in arr) {
                    if (elem.isJsonObject) {
                        val obj = elem.asJsonObject
                        val isClaimed = !obj.has("pairing_token") || obj.get("pairing_token").isJsonNull
                        val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString
                        if (isClaimed || (currentDeviceId != null && id == currentDeviceId)) {
                            activeDevices.add(obj)
                        }
                    }
                }
                val isExisting = currentDeviceId != null && activeDevices.any {
                    it.get("id")?.takeIf { idElem -> !idElem.isJsonNull }?.asString == currentDeviceId
                }
                if (isExisting) {
                    return DeviceQuotaResult(allowed = true, activeCount = activeDevices.size, maxDevices = maxDevices)
                }
                if (activeDevices.size >= maxDevices) {
                    return DeviceQuotaResult(
                        allowed = false,
                        activeCount = activeDevices.size,
                        message = "Device limit reached (${activeDevices.size}/$maxDevices active devices). Please remove an existing device or upgrade to Pro.",
                        maxDevices = maxDevices
                    )
                }
                DeviceQuotaResult(allowed = true, activeCount = activeDevices.size, maxDevices = maxDevices)
            }
        } catch (e: Exception) {
            Log.e(TAG, "checkDeviceQuota exception", e)
            DeviceQuotaResult(allowed = false, activeCount = 0, message = e.message ?: "Quota check error")
        }
    }

    /**
     * Calls the atomic SECURITY DEFINER RPC `create_pairing_session` as an authenticated user.
     */
    fun createPairingSession(
        session: Session,
        deviceName: String,
        platform: String = "android",
        policyPayload: JsonObject = JsonObject()
    ): PairingSessionResult {
        return try {
            val rpcBody = JsonObject().apply {
                addProperty("p_device_name", deviceName)
                addProperty("p_platform", platform)
                add("p_policy_payload", policyPayload)
            }
            val text = authedPost(session, "rpc/create_pairing_session", rpcBody.toString(), "return=representation")
            val obj = gson.fromJson(text, JsonObject::class.java) ?: JsonObject()
            PairingSessionResult(
                success = obj.get("success")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                deviceId = obj.get("device_id")?.takeIf { !it.isJsonNull }?.asString,
                ownerId = obj.get("owner_id")?.takeIf { !it.isJsonNull }?.asString,
                pairingToken = obj.get("pairing_token")?.takeIf { !it.isJsonNull }?.asString,
                expiresAt = obj.get("expires_at")?.takeIf { !it.isJsonNull }?.asString,
                activeCount = obj.get("active_count")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                errorCode = obj.get("error_code")?.takeIf { !it.isJsonNull }?.asString,
                message = obj.get("message")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            )
        } catch (e: Exception) {
            Log.e(TAG, "createPairingSession RPC failed", e)
            PairingSessionResult(success = false, message = e.message ?: "Failed to create pairing session")
        }
    }

    /**
     * Claims an ephemeral 6-digit pairing PIN atomically via SECURITY DEFINER RPC `claim_pairing_token`.
     * Requires a valid authenticated Supabase user JWT.
     */
    fun claimPairingToken(
        token: String,
        deviceName: String,
        platform: String = "android",
        claimingUserId: String? = null,
        currentDeviceId: String? = null,
        claimerPolicyPayload: JsonObject? = null,
        accessToken: String? = null
    ): PairingResult {
        val cleanToken = token.trim()
        if (!cleanToken.matches(Regex("^\\d{6}$"))) {
            return PairingResult(false, null, null, false, null, "Invalid 6-digit pairing PIN format")
        }

        val bearer = accessToken?.takeIf { it.isNotBlank() }
            ?: return PairingResult(
                success = false,
                deviceId = null,
                ownerId = null,
                isManaged = false,
                policyPayload = null,
                message = "Please sign in to your AmniShield account before pairing a device.",
                errorCode = "ERR_AUTH_REQUIRED"
            )

        return try {
            val rpcBody = JsonObject().apply {
                addProperty("p_pin", cleanToken)
                if (!currentDeviceId.isNullOrBlank()) {
                    addProperty("p_device_identifier", currentDeviceId)
                } else {
                    add("p_device_identifier", JsonNull.INSTANCE)
                }
                addProperty("p_device_name", deviceName)
                addProperty("p_platform", platform)
            }

            val req = Request.Builder()
                .url("$baseUrl/rest/v1/rpc/claim_pairing_token")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $bearer")
                .header("Content-Type", "application/json")
                .post(rpcBody.toString().toRequestBody(jsonType))
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    Log.e(TAG, "claim_pairing_token RPC HTTP ${resp.code}: $text")
                    return PairingResult(false, null, null, false, null, "Server error (${resp.code})")
                }
                val obj = gson.fromJson(text, JsonObject::class.java)
                    ?: return PairingResult(false, null, null, false, null, "Invalid server response")
                val success = obj.get("success")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                val devId = obj.get("device_id")?.takeIf { !it.isJsonNull }?.asString
                val ownerId = obj.get("owner_id")?.takeIf { !it.isJsonNull }?.asString ?: claimingUserId
                val isManaged = obj.get("is_managed")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                val policyPayload = obj.get("policy_payload")?.takeIf { !it.isJsonNull && it.isJsonObject }?.asJsonObject
                val errorCode = obj.get("error_code")?.takeIf { !it.isJsonNull }?.asString
                val activeCount = obj.get("active_count")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val msg = obj.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?: if (success) "Device paired successfully." else "Pairing failed."

                // If caller supplied a local policy payload on personal non-managed pairing and remote was empty, push it
                if (success && !isManaged && !devId.isNullOrBlank() && claimerPolicyPayload != null &&
                    (policyPayload == null || policyPayload.entrySet().isEmpty())
                ) {
                    updateDevicePolicy(devId, claimerPolicyPayload, deviceName, bearer)
                }

                PairingResult(
                    success = success,
                    deviceId = devId,
                    ownerId = ownerId,
                    isManaged = isManaged,
                    policyPayload = policyPayload,
                    message = msg,
                    errorCode = errorCode,
                    activeCount = activeCount
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "claimPairingToken exception", e)
            PairingResult(false, null, null, false, null, e.message ?: "Connection error")
        }
    }

    fun registerCommunityAccess(
        userName: String,
        email: String,
        appId: String,
        deviceIdentifier: String? = null
    ): CommunityAccessResult {
        return try {
            val payload = JsonObject().apply {
                addProperty("action", "request")
                addProperty("name", userName)
                addProperty("email", email)
                addProperty("app_id", appId)
                if (!deviceIdentifier.isNullOrBlank()) {
                    addProperty("device_identifier", deviceIdentifier)
                }
            }
            val req = Request.Builder()
                .url("$baseUrl/functions/v1/community-access")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $anonKey")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonType))
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val obj = if (text.isNotBlank()) {
                    try {
                        gson.fromJson(text, JsonObject::class.java) ?: JsonObject()
                    } catch (_: Exception) {
                        JsonObject()
                    }
                } else JsonObject()

                if (resp.isSuccessful) {
                    CommunityAccessResult(
                        success = true,
                        status = obj.get("status")?.takeIf { !it.isJsonNull }?.asString ?: "pending_review",
                        appId = obj.get("app_id")?.takeIf { !it.isJsonNull }?.asString ?: appId,
                        licenseKey = obj.get("license_key")?.takeIf { !it.isJsonNull }?.asString,
                        tempExpiresAt = obj.get("temp_expires_at")?.takeIf { !it.isJsonNull }?.asLong,
                        verifiedExpiresAt = obj.get("verified_expires_at")?.takeIf { !it.isJsonNull }?.asLong,
                        message = obj.get("message")?.takeIf { !it.isJsonNull }?.asString
                    )
                } else {
                    val errMsg = obj.get("error")?.takeIf { !it.isJsonNull }?.asString
                        ?: "Request failed (${resp.code})"
                    val status = obj.get("status")?.takeIf { !it.isJsonNull }?.asString
                    CommunityAccessResult(success = false, status = status, message = errMsg)
                }
            }
        } catch (e: Exception) {
            CommunityAccessResult(success = false, message = e.message ?: "Network error")
        }
    }

    fun cancelCommunityAccess(email: String): CommunityAccessResult {
        return try {
            val payload = JsonObject().apply {
                addProperty("action", "cancel")
                addProperty("email", email)
            }
            val req = Request.Builder()
                .url("$baseUrl/functions/v1/community-access")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $anonKey")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonType))
                .build()

            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val obj = if (text.isNotBlank()) {
                    try {
                        gson.fromJson(text, JsonObject::class.java) ?: JsonObject()
                    } catch (_: Exception) {
                        JsonObject()
                    }
                } else JsonObject()

                if (resp.isSuccessful) {
                    CommunityAccessResult(
                        success = true,
                        status = "cancelled",
                        message = obj.get("message")?.takeIf { !it.isJsonNull }?.asString ?: "Cancelled"
                    )
                } else {
                    val errMsg = obj.get("error")?.takeIf { !it.isJsonNull }?.asString
                        ?: "Cancellation failed (${resp.code})"
                    CommunityAccessResult(success = false, message = errMsg)
                }
            }
        } catch (e: Exception) {
            CommunityAccessResult(success = false, message = e.message ?: "Network error")
        }
    }

    /**
     * Updates the authenticated user's recovery email in the `profiles` table (best-effort)
     * after OTP ownership verification has succeeded.
     */
    fun updateProfileEmail(session: Session, newEmail: String): Boolean {
        val cleanEmail = newEmail.trim().lowercase()
        if (cleanEmail.isBlank()) return false
        return try {
            val encodedUserId = urlEncode(session.userId)
            val patchObj = JsonObject().apply {
                addProperty("email", cleanEmail)
                addProperty("updated_at", java.time.Instant.now().toString())
            }
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/profiles?id=eq.$encodedUserId")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(patchObj.toString().toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp -> resp.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    internal fun encryptPayloadWithDekOrPlain(dekB64: String?, payloadJson: String): String {
        val cleanKey = dekB64?.trim()
        if (!cleanKey.isNullOrBlank()) {
            val keyBytes = try {
                java.util.Base64.getDecoder().decode(cleanKey)
            } catch (_: Exception) {
                null
            }
            if (keyBytes != null && keyBytes.size in setOf(16, 24, 32)) {
                val iv = ByteArray(12)
                java.security.SecureRandom().nextBytes(iv)
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    javax.crypto.Cipher.ENCRYPT_MODE,
                    javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
                    javax.crypto.spec.GCMParameterSpec(128, iv)
                )
                val ciphertext = cipher.doFinal(payloadJson.toByteArray(Charsets.UTF_8))
                val encoder = java.util.Base64.getEncoder()
                return "enc:${encoder.encodeToString(iv)}:${encoder.encodeToString(ciphertext)}"
            }
        }
        val encoded = java.util.Base64.getEncoder()
            .encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        return "plain:$encoded"
    }

    /**
     * Ties and syncs the user's Username, Daily Screen Time Goal, Bio/Motto, Email, Avatar,
     * and App ID (deviceId) locally and (when authenticated with an unlocked E2EE DEK) remotely.
     */
    fun syncUserIdentityWithAppId(
        context: android.content.Context,
        userName: String,
        goalMinutes: Int? = null,
        avatarId: String? = null,
        imageUri: String? = null,
        bio: String? = null,
        email: String? = null
    ): Boolean {
        val loader = com.alhaq.amnishield.utils.SavedPreferencesLoader(context.applicationContext)
        val cleanName = userName.trim().ifEmpty { "Guardian" }
        val appId = loader.getDeviceId()

        loader.setProfileName(cleanName)
        if (goalMinutes != null) {
            loader.setProfileGoalMinutes(goalMinutes)
        }
        if (avatarId != null) {
            loader.setProfileAvatarId(avatarId)
        }
        if (imageUri != null) {
            loader.setProfileImageUri(imageUri.ifBlank { null })
        }
        if (bio != null) {
            loader.setProfileBio(bio)
        }
        if (email != null) {
            loader.setProfileEmail(email)
        }

        val resolvedGoal = goalMinutes ?: loader.getProfileGoalMinutes()
        val resolvedAvatar = avatarId ?: loader.getProfileAvatarId()
        val resolvedBio = bio ?: loader.getProfileBio()
        val resolvedEmail = email ?: loader.getProfileEmail()

        var remoteSynced = false
        try {
            val keys = SecureKeyStore(context.applicationContext)
            keys.deviceName = "$cleanName (${android.os.Build.MODEL})"
            val session = kotlinx.coroutines.runBlocking {
                PolicySyncManager.resolveActiveSession(context.applicationContext, this@SupabaseRest)
            }
            if (session != null) {
                upsertDevice(
                    session = session,
                    id = appId,
                    platform = "android",
                    label = keys.deviceName,
                    fcmToken = keys.fcmToken
                )
                val dekB64 = keys.dekB64
                if (!dekB64.isNullOrBlank()) {
                    val dekBytes = SyncCryptoEngine.decodeBase64(dekB64)
                    val recordKey = "profile_$appId"
                    val payloadObj = JsonObject().apply {
                        addProperty("username", cleanName)
                        addProperty("app_id", appId)
                        addProperty("goal_minutes", resolvedGoal)
                        addProperty("avatar_id", resolvedAvatar)
                        addProperty("bio", resolvedBio)
                        if (resolvedEmail.isNotBlank()) {
                            addProperty("email", resolvedEmail)
                        }
                        addProperty("updated_at_ms", System.currentTimeMillis())
                    }
                    val encrypted = SyncCryptoEngine.encryptRecord(
                        plaintextJson = payloadObj.toString(),
                        dek = dekBytes,
                        userId = session.userId,
                        recordKey = recordKey
                    )
                    upsertRecord(
                        session = session,
                        namespace = "amnishield_identity",
                        recordKey = recordKey,
                        deviceId = appId,
                        ciphertextB64 = encrypted,
                        version = System.currentTimeMillis(),
                        deleted = false
                    )
                }
                remoteSynced = true
            }

            val caEmail = loader.getCompassionateAccessEmail()
            if (caEmail.isNotBlank() && anonKey.isNotBlank()) {
                val payload = JsonObject().apply {
                    addProperty("action", "sync_identity")
                    addProperty("email", caEmail)
                    addProperty("name", cleanName)
                    addProperty("device_identifier", appId)
                    addProperty("app_id", appId)
                    addProperty("goal_minutes", resolvedGoal)
                }
                val req = Request.Builder()
                    .url("$baseUrl/functions/v1/community-access")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $anonKey")
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonType))
                    .build()
                client.newCall(req).execute().close()
                remoteSynced = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "syncUserIdentityWithAppId remote sync skipped", e)
        }

        loader.markIdentitySynced(cleanName, appId)
        return remoteSynced
    }

    fun updateProfileUsername(session: Session, rawUsername: String): UsernameUpdateResult {
        val clean = rawUsername.trim().lowercase()
        if (!isValidAccountUsername(clean)) {
            return UsernameUpdateResult.Error(
                "Use 3-24 lowercase letters, digits, or underscores. Reserved names are not allowed."
            )
        }
        val body = JsonObject().apply {
            addProperty("username", clean)
        }
        return try {
            val encodedUid = urlEncode(session.userId)
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/profiles?id=eq.$encodedUid")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .header("Prefer", "return=minimal")
                .patch(body.toString().toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    UsernameUpdateResult.Success(clean)
                } else {
                    val errText = resp.body?.string().orEmpty()
                    when {
                        resp.code == 409 || errText.contains("23505") ->
                            UsernameUpdateResult.Error("That username is already taken. Please choose another.")
                        errText.contains("Cannot clear account username") ->
                            UsernameUpdateResult.Error("You cannot clear your username while listed on the Founders Wall.")
                        errText.contains("23514") || errText.contains("profiles_username_format_check") ->
                            UsernameUpdateResult.Error("Username format invalid or reserved.")
                        else ->
                            UsernameUpdateResult.Error("Could not update username (HTTP ${resp.code}).")
                    }
                }
            }
        } catch (e: Exception) {
            UsernameUpdateResult.Error("Network error updating username: ${e.message ?: "offline"}")
        }
    }

    fun fetchFounderEntitlement(session: Session): FounderEntitlement? {
        return try {
            val encodedUid = urlEncode(session.userId)
            val raw = authedGet(
                session,
                "founder_entitlements?user_id=eq.$encodedUid&select=is_eligible,qualifying_plan,paid_monthly_streak,revoked_reason&limit=1"
            )
            val arr = parseJsonArrayOrNull(raw) ?: return null
            if (arr.size() == 0) return FounderEntitlement(isEligible = false)
            val obj = arr[0].takeIf { it.isJsonObject }?.asJsonObject ?: return null
            FounderEntitlement(
                isEligible = obj.get("is_eligible")?.takeIf { !it.isJsonNull }?.asBoolean ?: false,
                qualifyingPlan = obj.get("qualifying_plan")?.takeIf { !it.isJsonNull }?.asString,
                paidMonthlyStreak = obj.get("paid_monthly_streak")?.takeIf { !it.isJsonNull }?.asInt ?: 0,
                revokedReason = obj.get("revoked_reason")?.takeIf { !it.isJsonNull }?.asString,
            )
        } catch (e: Exception) {
            Log.w(TAG, "fetchFounderEntitlement skipped", e)
            null
        }
    }

    fun claimFounderSupporterSlot(session: Session): Result<String> {
        return try {
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/rpc/claim_founder_supporter_slot")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .post("{}".toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val handle = parseObjectSafely(text).str("handle") ?: ""
                    Result.success(handle)
                } else {
                    val msg = parseObjectSafely(text).str("message")
                        ?: "Could not claim Founder Pass slot (HTTP ${resp.code})."
                    Result.failure(IllegalStateException(msg))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun setFounderWallVisibility(session: Session, visible: Boolean): Result<Unit> {
        return try {
            val body = JsonObject().apply { addProperty("p_visible", visible) }
            val req = Request.Builder()
                .url("$baseUrl/rest/v1/rpc/set_founder_wall_visibility")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Content-Type", "application/json")
                .post(body.toString().toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success(Unit)
                } else {
                    Result.failure(IllegalStateException("Could not update wall visibility (HTTP ${resp.code})."))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        private val ACCOUNT_USERNAME_REGEX = Regex("^[a-z0-9_]{3,24}$")
        private val RESERVED_ACCOUNT_USERNAMES = setOf(
            "admin", "administrator", "root", "system", "support", "moderator", "staff",
            "official", "founder", "founders", "alhaq", "al_haq", "alhaq_team", "al_haq_team",
            "amnishield", "amnishield_team", "amniquest", "amniblur", "amnigaze",
            "habib", "habibur", "habibur_rahman", "anonymous"
        )

        fun isValidAccountUsername(username: String): Boolean {
            val clean = username.trim().lowercase()
            return ACCOUNT_USERNAME_REGEX.matches(clean) && clean !in RESERVED_ACCOUNT_USERNAMES
        }
        private const val TAG = "SupabaseRest"
        private const val DEFAULT_SUPABASE_URL = "https://jrgpmcomvibgklmvnxud.supabase.co"
        private const val DEFAULT_SUPABASE_ANON_KEY =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImpyZ3BtY29tdmliZ2tsbXZueHVkIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODM4NzE0MjQsImV4cCI6MjA5OTQ0NzQyNH0.JvPyt8ye2OCBsLXMBUoIOXUz1E5UHDHOY55oDH6Ce10"

        val BASE_URL: String
            get() {
                val raw = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
                return if (raw.isEmpty() || raw.startsWith("YOUR_")) DEFAULT_SUPABASE_URL else raw
            }

        val ANON_KEY: String
            get() {
                val raw = BuildConfig.SUPABASE_ANON_KEY.trim()
                return if (raw.isEmpty() || raw.startsWith("YOUR_")) DEFAULT_SUPABASE_ANON_KEY else raw
            }
    }
}
