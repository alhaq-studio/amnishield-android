package com.alhaq.amnishield.utils

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.core.graphics.scale
import androidx.core.net.toUri
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.datastore.AmniShieldDataStore
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.security.AuthType
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

/**
 * Full-fidelity JSON Backup & Restore engine for AmniShield.
 *
 * Exports and restores:
 * - User profile identity (display name, recovery email, focus motto/bio, daily screen time goal,
 *   profile type, avatar ID, custom profile photo encoded as JPEG Base64, theme mode)
 * - Unified Block Rules & Always-On Shields configuration
 * - Legacy blocklists (apps, websites, keywords, pinned apps) & feature toggles
 * - Telemetry snapshot metadata
 *
 * Strictly excludes secret sync keystores (`amnishield_sync_secrets`) and hardware auth locks.
 * All disk/JSON I/O must be invoked on `Dispatchers.IO`.
 */
object ProfileBackupManager {

    private const val TAG = "ProfileBackupManager"
    const val CURRENT_SCHEMA_VERSION = 3
    private const val MAX_PHOTO_DIMENSION_PX = 512

    data class BackupImportResult(
        val success: Boolean,
        val restoredRuleCount: Int = 0,
        val restoredProfileName: String? = null,
        val restoredGoalMinutes: Int? = null,
        val restoredProfilePhoto: Boolean = false,
        val schemaVersion: Int = 0,
        val errorMessage: String? = null
    )

    fun createBackupFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val formatter = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        return "amnishield_backup_${formatter.format(Date(nowMillis))}.json"
    }

    /**
     * Builds a pretty-printed JSON v3 backup snapshot from local preferences, rules, and profile photo.
     */
    fun buildBackupJson(context: Context): String {
        val appContext = context.applicationContext ?: context
        val loader = SavedPreferencesLoader(appContext)
        val gson = GsonBuilder().setPrettyPrinting().create()

        val root = JsonObject().apply {
            addProperty("format", "amnishield_backup")
            addProperty("schema_version", CURRENT_SCHEMA_VERSION)
            addProperty("export_version", "3.0")
            addProperty("app_version", BuildConfig.VERSION_NAME)
            addProperty("studio", "Al-Haq Studio (alhaq.uk)")
            addProperty("exported_at_utc", formatUtcIso(System.currentTimeMillis()))
            addProperty("device_id", loader.getDeviceId())
        }

        // 1. Profile & Identity
        val profileImageUri = loader.getProfileImageUri()
        val encodedPhoto = encodeProfilePhotoToBase64(appContext, profileImageUri)
        val profileObj = JsonObject().apply {
            addProperty("display_name", loader.getProfileName())
            addProperty("email", loader.getProfileEmail())
            addProperty("email_verified", loader.isProfileEmailVerified())
            addProperty("bio", loader.getProfileBio())
            addProperty("goal_minutes", loader.getProfileGoalMinutes())
            addProperty("profile_type", loader.getProfileType())
            addProperty("avatar_id", loader.getProfileAvatarId())
            addProperty("smart_recommendations_enabled", loader.isSmartRecommendationsEnabled())
            addProperty("theme_mode", ThemeUtils.getSelectedThemePref(appContext))
            if (!encodedPhoto.isNullOrBlank()) {
                addProperty("profile_image_base64", encodedPhoto)
            }
        }
        root.add("user_profile", profileObj)

        // 2. Unified Block Rules & Always-On Shields (strip raw PIN hashes/salts from export)
        val unifiedRules = loader.loadUnifiedBlockRules().map { rule ->
            val sanitized = rule.sanitize()
            if (sanitized.authType == AuthType.RULE_PIN ||
                !sanitized.rulePasswordHash.isNullOrBlank() ||
                !sanitized.rulePasswordSalt.isNullOrBlank()
            ) {
                sanitized.copy(
                    authType = if (sanitized.authType == AuthType.RULE_PIN) AuthType.GLOBAL_PIN else sanitized.authType,
                    rulePasswordHash = null,
                    rulePasswordSalt = null
                )
            } else {
                sanitized
            }
        }
        val rawAlwaysOn = loader.loadAlwaysOnShieldsConfig().sanitize()
        val alwaysOn = rawAlwaysOn.copy(
            reels = rawAlwaysOn.reels.copy(lockConfig = rawAlwaysOn.reels.lockConfig.stripSecretPin()),
            website = rawAlwaysOn.website.copy(lockConfig = rawAlwaysOn.website.lockConfig.stripSecretPin()),
            keyword = rawAlwaysOn.keyword.copy(lockConfig = rawAlwaysOn.keyword.lockConfig.stripSecretPin())
        )
        root.add("unified_block_rules", gson.toJsonTree(unifiedRules))
        root.add("always_on_shields", gson.toJsonTree(alwaysOn))

        // 3. Legacy Blocklists & Feature Toggles
        val legacyObj = JsonObject().apply {
            add("blocked_apps", gson.toJsonTree(loader.loadBlockedApps().sorted()))
            add("blocked_websites", gson.toJsonTree(loader.loadBlockedWebsites().sorted()))
            add("blocked_keywords", gson.toJsonTree(loader.loadBlockedKeywords().sorted()))
            add("pinned_apps", gson.toJsonTree(loader.loadPinnedApps().sorted()))
            addProperty("app_blocker_enabled", loader.isAppBlockerFeatureEnabled(true))
            addProperty("reels_blocker_enabled", loader.isReelsBlockerFeatureEnabled(true))
            addProperty("keyword_blocker_enabled", loader.isKeywordBlockerFeatureEnabled(true))
            addProperty("website_blocker_enabled", loader.isWebsiteBlockerFeatureEnabled(true))
            addProperty("usage_limit_enabled", loader.isAppUsageLimitEnabled())
            addProperty("app_usage_tracking_enabled", loader.isAppUsageTrackingEnabled(true))
            addProperty("website_usage_tracking_enabled", loader.isWebsiteUsageTrackingEnabled(true))
            addProperty("reels_tracking_enabled", loader.isReelsTrackingEnabled(true))
        }
        root.add("blocking_rules", legacyObj)

        // 4. Telemetry Snapshot (read-only informational + stats)
        val stats = runCatching { GuardianStatsEngine.computeGuardianStats(appContext) }.getOrNull()
        if (stats != null) {
            val telemetryObj = JsonObject().apply {
                addProperty("focus_streak_days", stats.focusStreakDays)
                addProperty("focus_shield_score", stats.focusShieldScore)
                addProperty("total_threats_blocked", stats.totalThreatsBlocked)
                addProperty("today_focus_minutes", stats.todayFocusMinutes)
                addProperty("today_threats_blocked", stats.todayThreatsBlocked)
                addProperty("total_reels_scrolled", stats.totalReelsScrolled)
            }
            root.add("telemetry_snapshot", telemetryObj)
        }

        return gson.toJson(root)
    }

    /**
     * Writes the JSON backup to a user-selected document URI.
     */
    fun exportBackupToUri(context: Context, outputUri: Uri): Result<String> {
        return runCatching {
            val json = buildBackupJson(context)
            val stream = context.contentResolver.openOutputStream(outputUri)
                ?: throw IllegalStateException("Could not open destination file for writing.")
            stream.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            json
        }
    }

    /**
     * Imports a backup from a user-selected URI (supports JSON v3, legacy JSON v2, and legacy ZIP).
     */
    suspend fun importBackupFromUri(context: Context, inputUri: Uri): BackupImportResult {
        val appContext = context.applicationContext ?: context
        return try {
            val bytes = appContext.contentResolver.openInputStream(inputUri)?.use { it.readBytes() }
                ?: return BackupImportResult(success = false, errorMessage = "Unable to read selected file.")

            if (bytes.isEmpty()) {
                return BackupImportResult(success = false, errorMessage = "Selected backup file is empty.")
            }

            // Detect ZIP magic header (PK\x03\x04) for seamless legacy backup compatibility
            if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                val zipOk = ZipUtils.unzipSharedPreferencesFromUri(appContext, inputUri)
                if (!zipOk) {
                    return BackupImportResult(
                        success = false,
                        errorMessage = "Selected ZIP archive does not contain valid AmniShield backup data."
                    )
                }
                val loader = SavedPreferencesLoader(appContext)
                SavedPreferencesLoader.invalidateScheduleRulesCache()
                val restoredRules = loader.loadUnifiedBlockRules()
                val restoredAlwaysOn = loader.loadAlwaysOnShieldsConfig()
                AmniShieldRuleDatabase.getInstance(appContext).syncUnifiedBlockRules(restoredRules)
                loader.syncUnifiedRulesToLegacyEngines(restoredRules, restoredAlwaysOn)
                broadcastAllRefreshes(appContext)
                return BackupImportResult(
                    success = true,
                    restoredRuleCount = restoredRules.size,
                    restoredProfileName = loader.getProfileName(),
                    restoredGoalMinutes = loader.getProfileGoalMinutes(),
                    schemaVersion = 1
                )
            }

            val jsonText = bytes.toString(Charsets.UTF_8).trim()
            restoreBackupFromJson(appContext, jsonText)
        } catch (e: Exception) {
            Log.e(TAG, "Backup import failed", e)
            BackupImportResult(
                success = false,
                errorMessage = e.message ?: "Failed to import backup file."
            )
        }
    }

    /**
     * Parses and restores a JSON backup payload (v3 full backup or legacy v2 export).
     */
    suspend fun restoreBackupFromJson(context: Context, jsonText: String): BackupImportResult {
        val appContext = context.applicationContext ?: context
        val rootElement: JsonElement = try {
            JsonParser.parseString(jsonText)
        } catch (_: Exception) {
            return BackupImportResult(
                success = false,
                errorMessage = "Selected file is not valid JSON."
            )
        }

        if (!rootElement.isJsonObject) {
            return BackupImportResult(
                success = false,
                errorMessage = "Unsupported backup format: expected a JSON object."
            )
        }

        val root = rootElement.asJsonObject
        val hasProfile = root.has("user_profile") && root.get("user_profile").isJsonObject
        val hasUnifiedRules = root.has("unified_block_rules") && root.get("unified_block_rules").isJsonArray
        val hasAlwaysOn = root.has("always_on_shields") && root.get("always_on_shields").isJsonObject
        val legacyRulesObject = when {
            root.has("blocking_rules") && root.get("blocking_rules").isJsonObject -> root.getAsJsonObject("blocking_rules")
            root.has("rules") && root.get("rules").isJsonObject -> root.getAsJsonObject("rules")
            else -> null
        }
        val hasLegacyRules = legacyRulesObject != null

        if (!hasProfile && !hasUnifiedRules && !hasAlwaysOn && !hasLegacyRules) {
            return BackupImportResult(
                success = false,
                errorMessage = "This JSON file does not appear to be an AmniShield backup."
            )
        }

        val schemaVersion = root.get("schema_version")?.takeIf { !it.isJsonNull }?.asInt
            ?: if (root.get("export_version")?.takeIf { !it.isJsonNull }?.asString?.startsWith("2") == true) 2 else 3

        val loader = SavedPreferencesLoader(appContext)
        val gson = Gson()
        var restoredName: String? = null
        var restoredGoal: Int? = null
        var restoredPhoto = false

        // 1. Restore Profile & Identity
        if (hasProfile) {
            val profile = root.getAsJsonObject("user_profile")
            val parsedName = profile.optString("display_name")?.takeIf { it.isNotBlank() }
                ?: profile.optString("name")?.takeIf { it.isNotBlank() }
            parsedName?.let { displayName ->
                loader.setProfileName(displayName)
                restoredName = displayName
            }
            if (profile.has("email") && !profile.get("email").isJsonNull) {
                val email = profile.get("email").asString.trim()
                val verified = profile.optBoolean("email_verified") ?: false
                loader.setProfileEmail(email, verified = verified)
            }
            if (profile.has("bio") && !profile.get("bio").isJsonNull) {
                loader.setProfileBio(profile.get("bio").asString)
            }
            val parsedGoal = profile.optInt("goal_minutes") ?: profile.optInt("daily_goal_minutes")
            parsedGoal?.let { goalMins ->
                val clamped = goalMins.coerceIn(15, 720)
                loader.setProfileGoalMinutes(clamped)
                restoredGoal = clamped
            }
            profile.optString("profile_type")?.takeIf { it.isNotBlank() }?.let { type ->
                loader.setProfileType(type)
            }
            profile.optBoolean("smart_recommendations_enabled")?.let { enabled ->
                loader.setSmartRecommendationsEnabled(enabled)
            }
            profile.optString("theme_mode")?.takeIf { it.isNotBlank() }?.let { themeMode ->
                runCatching { ThemeUtils.setAppTheme(appContext, themeMode) }
                runCatching { AmniShieldDataStore.getInstance(appContext).setThemeMode(themeMode) }
            }

            val photoBase64 = profile.optString("profile_image_base64")
            val avatarId = profile.optString("avatar_id")
            if (!photoBase64.isNullOrBlank()) {
                val savedPath = decodeAndSaveProfilePhoto(appContext, photoBase64)
                if (savedPath != null) {
                    loader.setProfileImageUri(savedPath)
                    loader.setProfileAvatarId("custom_photo")
                    restoredPhoto = true
                } else if (!avatarId.isNullOrBlank()) {
                    loader.setProfileImageUri(null)
                    loader.setProfileAvatarId(avatarId)
                }
            } else if (!avatarId.isNullOrBlank()) {
                loader.setProfileImageUri(null)
                loader.setProfileAvatarId(avatarId)
            }
        }

        // 2. Restore Always-On Shields
        var restoredAlwaysOn = loader.loadAlwaysOnShieldsConfig()
        if (hasAlwaysOn) {
            runCatching {
                val parsed = gson.fromJson(root.getAsJsonObject("always_on_shields"), AlwaysOnShieldsConfig::class.java)
                if (parsed != null) {
                    restoredAlwaysOn = parsed.sanitize()
                    loader.saveAlwaysOnShieldsConfig(restoredAlwaysOn, syncToEngines = false)
                }
            }.onFailure { Log.w(TAG, "Failed to parse always_on_shields from backup", it) }
        }

        // 3. Restore Unified Block Rules
        var restoredRules: List<UnifiedBlockRule> = loader.loadUnifiedBlockRules()
        if (hasUnifiedRules) {
            runCatching {
                val listType = object : TypeToken<List<UnifiedBlockRule>>() {}.type
                val parsed: List<UnifiedBlockRule>? = gson.fromJson(root.getAsJsonArray("unified_block_rules"), listType)
                if (parsed != null) {
                    restoredRules = parsed.map { it.sanitize() }
                    loader.saveUnifiedBlockRules(restoredRules, syncToEngines = false)
                }
            }.onFailure { Log.w(TAG, "Failed to parse unified_block_rules from backup", it) }
        }

        // 4. Restore Legacy Blocklists & Feature Toggles
        if (legacyRulesObject != null) {
            val legacy = legacyRulesObject
            legacy.optStringSet("blocked_apps")?.let { loader.saveBlockedApps(it) }
            legacy.optStringSet("blocked_websites")?.let { loader.saveBlockedWebsites(it) }
            legacy.optStringSet("blocked_keywords")?.let { loader.saveBlockedKeywords(it) }
            legacy.optStringSet("pinned_apps")?.let { loader.savePinned(it) }

            legacy.optBoolean("app_blocker_enabled")?.let { loader.setAppBlockerFeatureEnabled(it) }
            legacy.optBoolean("reels_blocker_enabled")?.let { loader.setReelsBlockerFeatureEnabled(it) }
            legacy.optBoolean("keyword_blocker_enabled")?.let { loader.setKeywordBlockerFeatureEnabled(it) }
            legacy.optBoolean("website_blocker_enabled")?.let { loader.setWebsiteBlockerFeatureEnabled(it) }
            legacy.optBoolean("web_filter_enabled")?.let { loader.setWebsiteBlockerFeatureEnabled(it) }
            legacy.optBoolean("usage_limit_enabled")?.let { loader.setAppUsageLimitEnabled(it) }
            legacy.optBoolean("app_usage_tracking_enabled")?.let { loader.setAppUsageTrackingEnabled(it) }
            legacy.optBoolean("website_usage_tracking_enabled")?.let { loader.setWebsiteUsageTrackingEnabled(it) }
            legacy.optBoolean("reels_tracking_enabled")?.let { loader.setReelsTrackingEnabled(it) }
            legacy.optBoolean("smart_recommendations_enabled")?.let { loader.setSmartRecommendationsEnabled(it) }
        }

        // 5. Invalidate caches, sync SQLite DB & engines, and broadcast package-scoped refresh intents
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        if (hasUnifiedRules || hasAlwaysOn) {
            AmniShieldRuleDatabase.getInstance(appContext).syncUnifiedBlockRules(restoredRules)
            loader.syncUnifiedRulesToLegacyEngines(restoredRules, restoredAlwaysOn)
        }
        broadcastAllRefreshes(appContext)

        return BackupImportResult(
            success = true,
            restoredRuleCount = restoredRules.size,
            restoredProfileName = restoredName ?: loader.getProfileName(),
            restoredGoalMinutes = restoredGoal ?: loader.getProfileGoalMinutes(),
            restoredProfilePhoto = restoredPhoto,
            schemaVersion = schemaVersion
        )
    }

    private fun broadcastAllRefreshes(context: Context) {
        runCatching {
            val actions = listOf(
                AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS,
                AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES,
                AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER,
                AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER,
                AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER,
                AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_BLOCKED_KEYWORD_LIST
            )
            actions.forEach { action ->
                val intent = Intent(action)
                intent.setPackage(context.packageName)
                context.sendBroadcast(intent)
            }
        }
    }

    private fun encodeProfilePhotoToBase64(context: Context, imageUri: String?): String? {
        if (imageUri.isNullOrBlank()) return null
        return runCatching {
            val bitmap: Bitmap? = File(imageUri).takeIf { it.exists() }?.let { file ->
                BitmapFactory.decodeFile(file.absolutePath)
            } ?: runCatching {
                context.contentResolver.openInputStream(imageUri.toUri())?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()

            if (bitmap == null) return@runCatching null
            val maxDim = max(bitmap.width, bitmap.height)
            val scaled = if (maxDim > MAX_PHOTO_DIMENSION_PX) {
                val scale = MAX_PHOTO_DIMENSION_PX.toFloat() / maxDim.toFloat()
                bitmap.scale(
                    width = (bitmap.width * scale).toInt().coerceAtLeast(1),
                    height = (bitmap.height * scale).toInt().coerceAtLeast(1),
                    filter = true
                )
            } else {
                bitmap
            }
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            val bytes = baos.toByteArray()
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun decodeAndSaveProfilePhoto(context: Context, base64: String): String? {
        return runCatching {
            val decoded = Base64.decode(base64, Base64.DEFAULT)
            if (decoded.isEmpty()) return@runCatching null
            val destDir = File(context.filesDir, "profile_pictures").apply { mkdirs() }
            destDir.listFiles { file ->
                file.name.startsWith("profile_photo") && file.name.endsWith(".jpg")
            }?.forEach { oldFile -> runCatching { oldFile.delete() } }
            val destFile = File(destDir, "profile_photo_${System.currentTimeMillis()}.jpg")
            destFile.writeBytes(decoded)
            destFile.absolutePath
        }.getOrNull()
    }

    private fun ShieldLockConfig.stripSecretPin(): ShieldLockConfig {
        val clean = sanitize()
        return if (clean.mode == ShieldLockMode.CUSTOM_PIN ||
            !clean.customPinHash.isNullOrBlank() ||
            !clean.customPinSalt.isNullOrBlank()
        ) {
            clean.copy(
                mode = if (clean.mode == ShieldLockMode.CUSTOM_PIN) ShieldLockMode.INHERIT_GLOBAL_PIN else clean.mode,
                customPinHash = null,
                customPinSalt = null
            )
        } else {
            clean
        }
    }

    private fun formatUtcIso(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(millis))
    }

    private fun JsonObject.optString(key: String): String? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else runCatching { el.asString }.getOrNull()
    }

    private fun JsonObject.optInt(key: String): Int? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else runCatching { el.asInt }.getOrNull()
    }

    private fun JsonObject.optBoolean(key: String): Boolean? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else runCatching { el.asBoolean }.getOrNull()
    }

    private fun JsonObject.optStringSet(key: String): Set<String>? {
        val el = get(key) ?: return null
        if (!el.isJsonArray) return null
        return el.asJsonArray.mapNotNull { item ->
            if (item.isJsonNull) null else runCatching { item.asString }.getOrNull()
        }.toSet()
    }
}
