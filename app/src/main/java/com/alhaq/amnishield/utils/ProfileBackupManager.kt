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
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppLaunchLimitRule
import com.alhaq.amnishield.blockers.FocusModeBlocker
import com.alhaq.amnishield.blockers.ReelBlocker
import com.alhaq.amnishield.contract.GuardianContract
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.datastore.AmniShieldDataStore
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.data.db.ScreenTimeLimitRule
import com.alhaq.amnishield.security.AuthType
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.activity.MainActivity
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

/**
 * Full-fidelity & granular JSON Backup & Restore engine for AmniShield.
 *
 * Supports three explicit user backup scopes:
 * - [BackupScope.ALL]: Full backup (profile, theme & customization settings, rules/schedules/limits, and stats/history)
 * - [BackupScope.RULES_AND_SCHEDULES]: Shareable rule pack (Unified Block Rules, Always-On Shields, schedules,
 *   launch/screen-time limits, Focus Mode & standalone blocklists) without personal profile or usage stats
 * - [BackupScope.STATS_ONLY]: Shareable progress snapshot (streaks, shield score, blocking events, reels & web usage history)
 *
 * Strictly excludes secret sync keystores (`amnishield_sync_secrets`), OAuth tokens, and PIN hashes/salts.
 * All disk/JSON I/O must be invoked on `Dispatchers.IO`.
 */
object ProfileBackupManager {

    private const val TAG = "ProfileBackupManager"
    const val CURRENT_SCHEMA_VERSION = 4
    private const val MAX_PHOTO_DIMENSION_PX = 512

    enum class BackupScope(
        val wireValue: String,
        val title: String,
        val subtitle: String
    ) {
        ALL(
            wireValue = "all",
            title = "All (Profile, Settings, Rules & Stats)",
            subtitle = "Complete backup of profile details, theme & app customizations, all rules/schedules/limits, and usage stats."
        ),
        RULES_AND_SCHEDULES(
            wireValue = "rules_and_schedules",
            title = "Rules & Schedules Only",
            subtitle = "Unified rules, Always-On Shields, schedules, limits, Focus Mode & standalone blocklists (no personal stats or profile)."
        ),
        STATS_ONLY(
            wireValue = "stats_only",
            title = "Stats & Usage History Only",
            subtitle = "Focus streaks, shield score, blocking history, and reels/usage metrics (no rules or profile details)."
        );

        companion object {
            fun fromWire(raw: String?): BackupScope {
                val clean = raw?.trim()?.lowercase(Locale.US)
                return entries.firstOrNull { it.wireValue == clean } ?: ALL
            }
        }
    }

    data class BackupImportResult(
        val success: Boolean,
        val restoredRuleCount: Int = 0,
        val restoredScheduleCount: Int = 0,
        val restoredStatsDays: Int = 0,
        val restoredScope: BackupScope = BackupScope.ALL,
        val restoredProfileName: String? = null,
        val restoredGoalMinutes: Int? = null,
        val restoredProfilePhoto: Boolean = false,
        val schemaVersion: Int = 0,
        val errorMessage: String? = null
    )

    fun createBackupFileName(
        scope: BackupScope = BackupScope.ALL,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val formatter = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        val prefix = when (scope) {
            BackupScope.ALL -> "amnishield_backup"
            BackupScope.RULES_AND_SCHEDULES -> "amnishield_rules"
            BackupScope.STATS_ONLY -> "amnishield_stats"
        }
        return "${prefix}_${formatter.format(Date(nowMillis))}.json"
    }

    /**
     * Builds a pretty-printed JSON v4 backup snapshot for the requested [BackupScope].
     */
    fun buildBackupJson(
        context: Context,
        scope: BackupScope = BackupScope.ALL
    ): String {
        val appContext = context.applicationContext ?: context
        val loader = SavedPreferencesLoader(appContext)
        val gson = GsonBuilder().setPrettyPrinting().create()

        val root = JsonObject().apply {
            addProperty("format", "amnishield_backup")
            addProperty("schema_version", CURRENT_SCHEMA_VERSION)
            addProperty("export_version", "4.0")
            addProperty("backup_scope", scope.wireValue)
            addProperty("app_version", BuildConfig.VERSION_NAME)
            addProperty("studio", "Al-Haq Studio (alhaq.uk)")
            addProperty("exported_at_utc", formatUtcIso(System.currentTimeMillis()))
            if (scope == BackupScope.ALL) {
                addProperty("device_id", loader.getDeviceId())
            }
        }

        // 1. Profile & Customization Settings (ALL only)
        if (scope == BackupScope.ALL) {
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

            root.add("customization_settings", buildCustomizationJson(appContext, loader, gson))
        }

        // 2. Rules, Schedules & Shields (ALL or RULES_AND_SCHEDULES)
        if (scope == BackupScope.ALL || scope == BackupScope.RULES_AND_SCHEDULES) {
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

            val scheduleRules = loader.loadAppBlockerScheduleRules().map { rule ->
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
            val launchLimitRules = loader.loadAppLaunchLimitRules().map { rule ->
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
            val screenTimeLimitRules = runCatching {
                AmniShieldRuleDatabase.getInstance(appContext).getAllScreenTimeLimitRules()
            }.getOrDefault(emptyList()).map { rule ->
                if (rule.authType == AuthType.RULE_PIN ||
                    !rule.rulePasswordHash.isNullOrBlank() ||
                    !rule.rulePasswordSalt.isNullOrBlank()
                ) {
                    rule.copy(
                        authType = if (rule.authType == AuthType.RULE_PIN) AuthType.GLOBAL_PIN else rule.authType,
                        rulePasswordHash = null,
                        rulePasswordSalt = null
                    )
                } else {
                    rule
                }
            }
            val namedLists = loader.loadAppBlockLists().mapValues { (_, pkgs) -> pkgs.sorted() }
            val desktopAppsJson = appContext.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                .getString("cached_blocked_desktop_apps_json", null)
            val desktopApps = runCatching {
                if (desktopAppsJson.isNullOrBlank()) emptyList<String>()
                else {
                    val listType = object : TypeToken<List<String>>() {}.type
                    gson.fromJson<List<String>>(desktopAppsJson, listType) ?: emptyList()
                }
            }.getOrDefault(emptyList())

            val blockingObj = JsonObject().apply {
                add("blocked_apps", gson.toJsonTree(loader.loadBlockedApps().sorted()))
                add("named_block_lists", gson.toJsonTree(namedLists))
                add("blocked_websites", gson.toJsonTree(loader.loadBlockedWebsites().sorted()))
                add("blocked_websites_apps", gson.toJsonTree(loader.loadBlockedWebsitesApps().sorted()))
                add("blocked_keywords", gson.toJsonTree(loader.loadBlockedKeywords().sorted()))
                add("pinned_apps", gson.toJsonTree(loader.loadPinnedApps().sorted()))
                add("blocked_desktop_apps", gson.toJsonTree(desktopApps.distinct().sorted()))
                add("schedule_rules", gson.toJsonTree(scheduleRules))
                add("launch_limit_rules", gson.toJsonTree(launchLimitRules))
                add("screen_time_limit_rules", gson.toJsonTree(screenTimeLimitRules))

                // Standalone Focus Mode & rule-pack configurations (always portable with rules)
                add("focus_mode_selected_apps", gson.toJsonTree(loader.getFocusModeSelectedApps().sorted()))
                add("focus_mode_always_whitelisted_apps", gson.toJsonTree(loader.getAlwaysWhitelistedApps().sorted()))
                addProperty("focus_mode_strictness", loader.getFocusModeStrictness())
                addProperty("focus_mode_early_stop_allowed", loader.isFocusModeEarlyStopAllowed())
                addProperty("auto_block_enabled", loader.isAutoBlockEnabled())
                add("auto_block_categories", gson.toJsonTree(loader.getAutoBlockCategories().sorted()))
                addProperty("adult_pack_enabled", loader.isKeywordBlockerAdultPackEnabled())
                addProperty("reel_blocker_mode", loader.getReelBlockerMode())
                addProperty("reel_blocker_daily_limit", loader.getReelBlockerDailyLimit())
                addProperty("reel_blocker_youtube_enabled", loader.isReelBlockerYoutubeEnabled())
                addProperty("reel_blocker_instagram_enabled", loader.isReelBlockerInstagramEnabled())
                addProperty("reel_blocker_tiktok_enabled", loader.isReelBlockerTiktokEnabled())
                addProperty("reel_blocker_browser_enabled", loader.isReelBlockerBrowserEnabled())

                // Engine toggles
                addProperty("app_blocker_enabled", loader.isAppBlockerFeatureEnabled(true))
                addProperty("reels_blocker_enabled", loader.isReelsBlockerFeatureEnabled(true))
                addProperty("keyword_blocker_enabled", loader.isKeywordBlockerFeatureEnabled(true))
                addProperty("website_blocker_enabled", loader.isWebsiteBlockerFeatureEnabled(true))
                addProperty("focus_mode_enabled", loader.isFocusModeFeatureEnabled(false))
                addProperty("usage_limit_enabled", loader.isAppUsageLimitEnabled())
                if (scope == BackupScope.ALL) {
                    addProperty("app_usage_tracking_enabled", loader.isAppUsageTrackingEnabled(true))
                    addProperty("website_usage_tracking_enabled", loader.isWebsiteUsageTrackingEnabled(true))
                    addProperty("reels_tracking_enabled", loader.isReelsTrackingEnabled(true))
                }
            }
            root.add("blocking_rules", blockingObj)
        }

        // 3. Stats, Streaks & Usage History (ALL or STATS_ONLY)
        if (scope == BackupScope.ALL || scope == BackupScope.STATS_ONLY) {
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
            root.add("stats_data", buildStatsDataJson(appContext, loader, gson))
        }

        return gson.toJson(root)
    }

    /**
     * Writes the JSON backup for [scope] to a user-selected document URI.
     */
    fun exportBackupToUri(
        context: Context,
        outputUri: Uri,
        scope: BackupScope = BackupScope.ALL
    ): Result<String> {
        return runCatching {
            val json = buildBackupJson(context, scope)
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
        val hasCustomization = root.has("customization_settings") && root.get("customization_settings").isJsonObject
        val hasUnifiedRules = root.has("unified_block_rules") && root.get("unified_block_rules").isJsonArray
        val hasAlwaysOn = root.has("always_on_shields") && root.get("always_on_shields").isJsonObject
        val legacyRulesObject = when {
            root.has("blocking_rules") && root.get("blocking_rules").isJsonObject -> root.getAsJsonObject("blocking_rules")
            root.has("rules") && root.get("rules").isJsonObject -> root.getAsJsonObject("rules")
            else -> null
        }
        val hasLegacyRules = legacyRulesObject != null
        val hasStatsData = root.has("stats_data") && root.get("stats_data").isJsonObject
        val hasTelemetrySnapshot = root.has("telemetry_snapshot") && root.get("telemetry_snapshot").isJsonObject

        if (!hasProfile && !hasCustomization && !hasUnifiedRules && !hasAlwaysOn && !hasLegacyRules && !hasStatsData && !hasTelemetrySnapshot) {
            return BackupImportResult(
                success = false,
                errorMessage = "This JSON file does not appear to be an AmniShield backup."
            )
        }

        val schemaVersion = root.get("schema_version")?.takeIf { !it.isJsonNull }?.asInt
            ?: if (root.get("export_version")?.takeIf { !it.isJsonNull }?.asString?.startsWith("2") == true) 2 else CURRENT_SCHEMA_VERSION
        val restoredScope = BackupScope.fromWire(
            root.optString("backup_scope") ?: when {
                hasStatsData && !hasProfile && !hasUnifiedRules && !hasLegacyRules -> BackupScope.STATS_ONLY.wireValue
                (hasUnifiedRules || hasLegacyRules) && !hasProfile && !hasStatsData -> BackupScope.RULES_AND_SCHEDULES.wireValue
                else -> BackupScope.ALL.wireValue
            }
        )

        val loader = SavedPreferencesLoader(appContext)
        val gson = Gson()
        var restoredName: String? = null
        var restoredGoal: Int? = null
        var restoredPhoto = false
        var restoredScheduleCount = 0
        var restoredStatsDays = 0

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

        // 2. Restore Customization Settings (when present)
        if (hasCustomization) {
            restoreCustomizationJson(
                appContext = appContext,
                loader = loader,
                gson = gson,
                obj = root.getAsJsonObject("customization_settings")
            )
        }

        // 3. Restore Always-On Shields & Unified Block Rules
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

        if (hasUnifiedRules || hasAlwaysOn) {
            AmniShieldRuleDatabase.getInstance(appContext).syncUnifiedBlockRules(restoredRules)
            loader.syncUnifiedRulesToLegacyEngines(restoredRules, restoredAlwaysOn)
        }

        // 4. Restore Schedules, Limits, Named Lists, Standalone Blocklists & Toggles
        if (legacyRulesObject != null) {
            val legacy = legacyRulesObject
            if (legacy.has("named_block_lists") && legacy.get("named_block_lists").isJsonObject) {
                runCatching {
                    val listsType = object : TypeToken<MutableMap<String, MutableSet<String>>>() {}.type
                    val parsedLists: MutableMap<String, MutableSet<String>>? =
                        gson.fromJson(legacy.getAsJsonObject("named_block_lists"), listsType)
                    if (parsedLists != null) {
                        loader.saveAppBlockLists(parsedLists)
                    }
                }
            }
            legacy.optStringSet("blocked_apps")?.let { apps ->
                val combined = if (hasUnifiedRules) loader.loadBlockedApps() + apps else apps
                loader.saveBlockedApps(combined)
            }
            legacy.optStringSet("blocked_websites")?.let { websites ->
                val combined = if (hasUnifiedRules) loader.loadBlockedWebsites() + websites else websites
                loader.saveBlockedWebsites(combined)
            }
            legacy.optStringSet("blocked_websites_apps")?.let { loader.saveBlockedWebsitesApps(it) }
            legacy.optStringSet("blocked_keywords")?.let { keywords ->
                val combined = if (hasUnifiedRules) loader.loadBlockedKeywords() + keywords else keywords
                loader.saveBlockedKeywords(combined)
            }
            legacy.optStringSet("pinned_apps")?.let { loader.savePinned(it) }

            if (legacy.has("blocked_desktop_apps") && legacy.get("blocked_desktop_apps").isJsonArray) {
                appContext.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                    .edit()
                    .putString("cached_blocked_desktop_apps_json", legacy.getAsJsonArray("blocked_desktop_apps").toString())
                    .apply()
            }

            if (legacy.has("schedule_rules") && legacy.get("schedule_rules").isJsonArray) {
                runCatching {
                    val schedType = object : TypeToken<MutableList<AppBlockScheduleRule>>() {}.type
                    val parsedSchedules: MutableList<AppBlockScheduleRule>? =
                        gson.fromJson(legacy.getAsJsonArray("schedule_rules"), schedType)
                    if (parsedSchedules != null) {
                        val sanitizedSchedules = parsedSchedules.map { it.sanitize() }.toMutableList()
                        loader.saveAppBlockerScheduleRules(sanitizedSchedules)
                        restoredScheduleCount = sanitizedSchedules.size
                    }
                }.onFailure { Log.w(TAG, "Failed to parse schedule_rules from backup", it) }
            }

            if (legacy.has("launch_limit_rules") && legacy.get("launch_limit_rules").isJsonArray) {
                runCatching {
                    val launchType = object : TypeToken<List<AppLaunchLimitRule>>() {}.type
                    val parsedLimits: List<AppLaunchLimitRule>? =
                        gson.fromJson(legacy.getAsJsonArray("launch_limit_rules"), launchType)
                    if (parsedLimits != null) {
                        loader.saveAppLaunchLimitRules(parsedLimits.map { it.sanitize() })
                    }
                }.onFailure { Log.w(TAG, "Failed to parse launch_limit_rules from backup", it) }
            }

            // Restore ScreenTimeLimitRule AFTER saveAppLaunchLimitRules so custom screen-time limits are never wiped
            if (legacy.has("screen_time_limit_rules") && legacy.get("screen_time_limit_rules").isJsonArray) {
                runCatching {
                    val stType = object : TypeToken<List<ScreenTimeLimitRule>>() {}.type
                    val parsedSt: List<ScreenTimeLimitRule>? =
                        gson.fromJson(legacy.getAsJsonArray("screen_time_limit_rules"), stType)
                    if (parsedSt != null) {
                        AmniShieldRuleDatabase.getInstance(appContext).syncScreenTimeLimitRules(parsedSt)
                    }
                }.onFailure { Log.w(TAG, "Failed to parse screen_time_limit_rules from backup", it) }
            }

            // Focus Mode standalone & auto-block settings inside rule packs
            legacy.optStringList("focus_mode_selected_apps")?.let { loader.saveFocusModeSelectedApps(it) }
            legacy.optStringList("focus_mode_always_whitelisted_apps")?.let { loader.saveAlwaysWhitelistedApps(it) }
            legacy.optInt("focus_mode_strictness")?.let { loader.setFocusModeStrictness(it) }
            legacy.optBoolean("focus_mode_early_stop_allowed")?.let { loader.setFocusModeEarlyStopAllowed(it) }
            legacy.optBoolean("auto_block_enabled")?.let { loader.setAutoBlockEnabled(it) }
            legacy.optStringSet("auto_block_categories")?.let { loader.setAutoBlockCategories(it) }
            legacy.optBoolean("adult_pack_enabled")?.let { loader.setKeywordBlockerAdultPackEnabled(it) }
            legacy.optInt("reel_blocker_mode")?.let { loader.setReelBlockerMode(it) }
            legacy.optInt("reel_blocker_daily_limit")?.let { loader.setReelBlockerDailyLimit(it) }
            legacy.optBoolean("reel_blocker_youtube_enabled")?.let { loader.setReelBlockerYoutubeEnabled(it) }
            legacy.optBoolean("reel_blocker_instagram_enabled")?.let { loader.setReelBlockerInstagramEnabled(it) }
            legacy.optBoolean("reel_blocker_tiktok_enabled")?.let { loader.setReelBlockerTiktokEnabled(it) }
            legacy.optBoolean("reel_blocker_browser_enabled")?.let { loader.setReelBlockerBrowserEnabled(it) }

            legacy.optBoolean("app_blocker_enabled")?.let { loader.setAppBlockerFeatureEnabled(it) }
            legacy.optBoolean("reels_blocker_enabled")?.let { loader.setReelsBlockerFeatureEnabled(it) }
            legacy.optBoolean("keyword_blocker_enabled")?.let { loader.setKeywordBlockerFeatureEnabled(it) }
            legacy.optBoolean("website_blocker_enabled")?.let { loader.setWebsiteBlockerFeatureEnabled(it) }
            legacy.optBoolean("web_filter_enabled")?.let { loader.setWebsiteBlockerFeatureEnabled(it) }
            legacy.optBoolean("focus_mode_enabled")?.let { loader.setFocusModeFeatureEnabled(it) }
            legacy.optBoolean("usage_limit_enabled")?.let { loader.setAppUsageLimitEnabled(it) }
            legacy.optBoolean("app_usage_tracking_enabled")?.let { loader.setAppUsageTrackingEnabled(it) }
            legacy.optBoolean("website_usage_tracking_enabled")?.let { loader.setWebsiteUsageTrackingEnabled(it) }
            legacy.optBoolean("reels_tracking_enabled")?.let { loader.setReelsTrackingEnabled(it) }
            legacy.optBoolean("smart_recommendations_enabled")?.let { loader.setSmartRecommendationsEnabled(it) }
        }

        // 5. Restore Stats, Streaks & Usage History (when present)
        if (hasStatsData) {
            restoredStatsDays = restoreStatsDataJson(
                appContext = appContext,
                gson = gson,
                statsObj = root.getAsJsonObject("stats_data")
            )
        } else if (hasTelemetrySnapshot && !hasProfile && !hasUnifiedRules && !hasLegacyRules) {
            val snap = root.getAsJsonObject("telemetry_snapshot")
            snap.optInt("focus_streak_days")?.let { streak ->
                appContext.getSharedPreferences("streak_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putInt("current_streak", streak.coerceAtLeast(0))
                    .apply()
                restoredStatsDays = 1
            }
        }

        // 6. Invalidate caches and broadcast package-scoped refresh intents
        SavedPreferencesLoader.invalidateScheduleRulesCache()
        broadcastAllRefreshes(appContext)
        runCatching {
            appContext.contentResolver?.notifyChange(GuardianContract.URI_REELS, null)
            appContext.contentResolver?.notifyChange(GuardianContract.URI_FOCUS, null)
            appContext.contentResolver?.notifyChange(GuardianContract.URI_STATS, null)
        }

        return BackupImportResult(
            success = true,
            restoredRuleCount = restoredRules.size,
            restoredScheduleCount = restoredScheduleCount,
            restoredStatsDays = restoredStatsDays,
            restoredScope = restoredScope,
            restoredProfileName = if (hasProfile) restoredName ?: loader.getProfileName() else null,
            restoredGoalMinutes = if (hasProfile) restoredGoal ?: loader.getProfileGoalMinutes() else null,
            restoredProfilePhoto = restoredPhoto,
            schemaVersion = schemaVersion
        )
    }

    private fun buildCustomizationJson(
        appContext: Context,
        loader: SavedPreferencesLoader,
        gson: Gson
    ): JsonObject {
        val kwPrefs = appContext.getSharedPreferences("keyword_blocker_configs", Context.MODE_PRIVATE)
        val presets = loader.getQuickFocusDurationPresets()
        return JsonObject().apply {
            addProperty("adaptive_shell_enabled", loader.isAdaptiveShellEnabled())
            addProperty("pin_reset_cooldown_minutes", loader.getPinResetCooldownMinutes())
            addProperty("emergency_access_cooldown_minutes", loader.getEmergencyAccessCooldownMinutes())
            addProperty("app_lock_enabled", loader.isAppLockEnabled())
            val appLockMode = loader.getAppLockMode()
            // Avoid restoring standalone APP_PIN mode without a local custom PIN hash
            addProperty(
                "app_lock_mode",
                if (appLockMode == SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN) {
                    SavedPreferencesLoader.APP_LOCK_MODE_DEVICE
                } else {
                    appLockMode
                }
            )
            addProperty("focus_strictness", loader.getFocusModeStrictness())
            addProperty("focus_allow_early_stop", loader.isFocusModeEarlyStopAllowed())
            add("focus_quick_presets", gson.toJsonTree(listOf(presets.first, presets.second, presets.third)))
            addProperty("focus_interception_style", loader.getFocusModeInterceptionStyle())
            add("focus_warning_info", gson.toJsonTree(loader.loadFocusModeWarningInfo()))
            add("focus_always_whitelisted_apps", gson.toJsonTree(loader.getAlwaysWhitelistedApps().sorted()))

            addProperty("app_blocker_warning_style", loader.getAppBlockerWarningStyle())
            add("app_blocker_warning_info", gson.toJsonTree(loader.loadAppBlockerWarningInfo()))
            addProperty("website_blocker_warning_style", loader.getWebsiteBlockerWarningStyle())
            add("view_blocker_warning_info", gson.toJsonTree(loader.loadViewBlockerWarningInfo()))
            add("overlay_apps", gson.toJsonTree(loader.getOverlayApps().sorted()))
            add("grayscale_apps", gson.toJsonTree(loader.loadGrayScaleApps().sorted()))
            add("ignored_app_usage_tracker", gson.toJsonTree(loader.loadIgnoredAppUsageTracker().sorted()))
            add("ignored_web_domains", gson.toJsonTree(loader.loadIgnoredWebDomains().sorted()))

            addProperty("keyword_feedback_mode", loader.getKeywordBlockerFeedbackMode())
            addProperty("keyword_whole_word_only", kwPrefs.getBoolean("whole_word_only", true))
            addProperty("keyword_search_all_text_fields", kwPrefs.getBoolean("search_all_text_fields", false))
            add("keyword_warning_info", gson.toJsonTree(loader.loadKeywordBlockerWarningInfo()))
            add("keyword_ignored_apps", gson.toJsonTree(loader.getKeywordBlockerIgnoredApps().sorted()))

            addProperty("reel_blocker_mode", loader.getReelBlockerMode())
            addProperty("reel_blocker_daily_limit", loader.getReelBlockerDailyLimit())
            addProperty("reel_blocker_block_response_mode", loader.getReelBlockerBlockResponseMode().value)
            addProperty("reel_overlay_counter_enabled", loader.isReelsOverlayCounterEnabled())
            add("reel_overlay_apps", gson.toJsonTree(loader.getReelsOverlayApps().sorted()))
            addProperty("reel_overlay_display_mode", loader.getOverlayCounterDisplayMode())

            addProperty("amnispace_focus_launcher_enabled", loader.isAmniSpaceFocusLauncherEnabled())
            add("amnispace_essential_apps", gson.toJsonTree(loader.getAmniSpaceEssentialApps().sorted()))
            addProperty("amnispace_breathing_duration_seconds", loader.getAmniSpaceBreathingDurationSeconds())
            addProperty("amnispace_usage_limit_friction_enabled", loader.isAmniSpaceUsageLimitFrictionEnabled())
            addProperty("amnispace_widget_breathing_duration_minutes", loader.getBreathingWidgetDurationMinutes())
        }
    }

    private fun restoreCustomizationJson(
        appContext: Context,
        loader: SavedPreferencesLoader,
        gson: Gson,
        obj: JsonObject
    ) {
        obj.optBoolean("adaptive_shell_enabled")?.let { loader.setAdaptiveShellEnabled(it) }
        obj.optInt("pin_reset_cooldown_minutes")?.let { loader.setPinResetCooldownMinutes(it) }
        obj.optInt("emergency_access_cooldown_minutes")?.let { loader.setEmergencyAccessCooldownMinutes(it) }
        obj.optBoolean("app_lock_enabled")?.let { loader.setAppLockEnabled(it) }
        obj.optString("app_lock_mode")?.let { mode ->
            val safeMode = if (mode == SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN &&
                loader.getAppLockCustomPin().isBlank()
            ) {
                SavedPreferencesLoader.APP_LOCK_MODE_DEVICE
            } else {
                mode
            }
            loader.setAppLockMode(safeMode)
        }

        obj.optInt("focus_strictness")?.let { loader.setFocusModeStrictness(it) }
        obj.optBoolean("focus_allow_early_stop")?.let { loader.setFocusModeEarlyStopAllowed(it) }
        if (obj.has("focus_quick_presets") && obj.get("focus_quick_presets").isJsonArray) {
            val arr = obj.getAsJsonArray("focus_quick_presets")
            if (arr.size() >= 3) {
                runCatching {
                    loader.saveQuickFocusDurationPresets(
                        arr[0].asInt.coerceIn(1, 240),
                        arr[1].asInt.coerceIn(1, 240),
                        arr[2].asInt.coerceIn(1, 240)
                    )
                }
            }
        }
        obj.optString("focus_interception_style")?.let { loader.setFocusModeInterceptionStyle(it) }
        if (obj.has("focus_warning_info") && obj.get("focus_warning_info").isJsonObject) {
            runCatching {
                gson.fromJson(obj.getAsJsonObject("focus_warning_info"), MainActivity.WarningData::class.java)
                    ?.let { loader.saveFocusModeWarningInfo(it) }
            }
        }
        obj.optStringList("focus_always_whitelisted_apps")?.let { loader.saveAlwaysWhitelistedApps(it) }

        obj.optString("app_blocker_warning_style")?.let { loader.setAppBlockerWarningStyle(it) }
        if (obj.has("app_blocker_warning_info") && obj.get("app_blocker_warning_info").isJsonObject) {
            runCatching {
                gson.fromJson(obj.getAsJsonObject("app_blocker_warning_info"), MainActivity.WarningData::class.java)
                    ?.let { loader.saveAppBlockerWarningInfo(it) }
            }
        }
        obj.optString("website_blocker_warning_style")?.let { loader.setWebsiteBlockerWarningStyle(it) }
        if (obj.has("view_blocker_warning_info") && obj.get("view_blocker_warning_info").isJsonObject) {
            runCatching {
                gson.fromJson(obj.getAsJsonObject("view_blocker_warning_info"), MainActivity.WarningData::class.java)
                    ?.let { loader.saveViewBlockerWarningInfo(it) }
            }
        }
        obj.optStringSet("overlay_apps")?.let { loader.setOverlayApps(it) }
        obj.optStringSet("grayscale_apps")?.let { loader.saveGrayScaleApps(it) }
        obj.optStringSet("ignored_app_usage_tracker")?.let { loader.saveIgnoredAppUsageTracker(it) }
        obj.optStringSet("ignored_web_domains")?.let { loader.saveIgnoredWebDomains(it) }

        obj.optString("keyword_feedback_mode")?.let { loader.setKeywordBlockerFeedbackMode(it) }
        val kwPrefsEdit = appContext.getSharedPreferences("keyword_blocker_configs", Context.MODE_PRIVATE).edit()
        var kwChanged = false
        obj.optBoolean("keyword_whole_word_only")?.let {
            kwPrefsEdit.putBoolean("whole_word_only", it)
            kwChanged = true
        }
        obj.optBoolean("keyword_search_all_text_fields")?.let {
            kwPrefsEdit.putBoolean("search_all_text_fields", it)
            kwChanged = true
        }
        if (kwChanged) kwPrefsEdit.apply()
        if (obj.has("keyword_warning_info") && obj.get("keyword_warning_info").isJsonObject) {
            runCatching {
                gson.fromJson(obj.getAsJsonObject("keyword_warning_info"), MainActivity.WarningData::class.java)
                    ?.let { loader.saveKeywordBlockerWarningInfo(it) }
            }
        }
        obj.optStringList("keyword_ignored_apps")?.let { loader.saveKeywordBlockerIgnoredApps(it) }

        obj.optInt("reel_blocker_mode")?.let { loader.setReelBlockerMode(it) }
        obj.optInt("reel_blocker_daily_limit")?.let { loader.setReelBlockerDailyLimit(it) }
        obj.optInt("reel_blocker_block_response_mode")?.let { raw ->
            loader.setReelBlockerBlockResponseMode(ReelBlocker.BlockResponseMode.fromInt(raw))
        }
        obj.optBoolean("reel_overlay_counter_enabled")?.let { loader.setReelsOverlayCounterEnabled(it) }
        obj.optStringSet("reel_overlay_apps")?.let { loader.setReelsOverlayApps(it) }
        obj.optInt("reel_overlay_display_mode")?.let { loader.setOverlayCounterDisplayMode(it) }

        obj.optBoolean("amnispace_focus_launcher_enabled")?.let { loader.setAmniSpaceFocusLauncherEnabled(it) }
        obj.optStringSet("amnispace_essential_apps")?.let { loader.setAmniSpaceEssentialApps(it) }
        obj.optInt("amnispace_breathing_duration_seconds")?.let { loader.setAmniSpaceBreathingDurationSeconds(it) }
        obj.optBoolean("amnispace_usage_limit_friction_enabled")?.let { loader.setAmniSpaceUsageLimitFrictionEnabled(it) }
        obj.optInt("amnispace_widget_breathing_duration_minutes")?.let { loader.setBreathingWidgetDurationMinutes(it) }
    }

    private fun buildStatsDataJson(
        appContext: Context,
        loader: SavedPreferencesLoader,
        gson: Gson
    ): JsonObject {
        val blockingPrefs = appContext.getSharedPreferences("blocking_stats", Context.MODE_PRIVATE)
        val eventsMap = mutableMapOf<String, String>()
        val focusMap = mutableMapOf<String, String>()
        blockingPrefs.all.forEach { (key, value) ->
            if (value is String) {
                when {
                    key.startsWith("events_") -> eventsMap[key] = value
                    key.startsWith("focus_") -> focusMap[key] = value
                }
            }
        }

        val reelsPrefs = appContext.getSharedPreferences("reels_metrics_stats", Context.MODE_PRIVATE)
        val reelsRecordsMap = mutableMapOf<String, String>()
        reelsPrefs.all.forEach { (key, value) ->
            if (value is String && key.startsWith("record_")) {
                reelsRecordsMap[key] = value
            }
        }

        val streakPrefs = appContext.getSharedPreferences("streak_prefs", Context.MODE_PRIVATE)
        val currentStreak = BlockingStatsManager.getInstance(appContext).getCurrentStreak()
            .coerceAtLeast(streakPrefs.getInt("current_streak", 0))

        val reelLegacyPrefs = appContext.getSharedPreferences("reel_blocker", Context.MODE_PRIVATE)
        val webTrackerPrefs = appContext.getSharedPreferences("website_usage_tracker", Context.MODE_PRIVATE)
        val webUsageStats = loader.loadWebsiteUsageStats()

        return JsonObject().apply {
            addProperty("current_streak", currentStreak)
            add("blocking_stats_events", gson.toJsonTree(eventsMap.toSortedMap()))
            add("blocking_stats_focus", gson.toJsonTree(focusMap.toSortedMap()))
            add("reels_daily_records", gson.toJsonTree(reelsRecordsMap.toSortedMap()))
            addProperty("reels_stats_date", reelLegacyPrefs.getString("reels_stats_date", LocalDate.now().toString()))
            addProperty("reels_scrolled_today", reelLegacyPrefs.getInt("reels_scrolled_today", 0))
            addProperty("reels_watch_time_seconds_today", reelLegacyPrefs.getLong("reels_watch_time_seconds_today", 0L))
            addProperty("website_stats_date", webTrackerPrefs.getString("domain_stats_date", LocalDate.now().toString()))
            add("website_usage_stats", gson.toJsonTree(webUsageStats))
        }
    }

    private fun restoreStatsDataJson(
        appContext: Context,
        gson: Gson,
        statsObj: JsonObject
    ): Int {
        var restoredEntries = 0
        BlockingStatsManager.clearInstance()
        ReelsStatsManager.clearInstance()

        statsObj.optInt("current_streak")?.let { streak ->
            appContext.getSharedPreferences("streak_prefs", Context.MODE_PRIVATE)
                .edit()
                .putInt("current_streak", streak.coerceAtLeast(0))
                .apply()
        }

        val blockingEditor = appContext.getSharedPreferences("blocking_stats", Context.MODE_PRIVATE).edit()
        var hasBlockingChanges = false
        val mapType = object : TypeToken<Map<String, String>>() {}.type

        if (statsObj.has("blocking_stats_events") && statsObj.get("blocking_stats_events").isJsonObject) {
            runCatching {
                val parsed: Map<String, String>? =
                    gson.fromJson(statsObj.getAsJsonObject("blocking_stats_events"), mapType)
                parsed?.forEach { (k, v) ->
                    if (k.startsWith("events_")) {
                        blockingEditor.putString(k, v)
                        hasBlockingChanges = true
                        restoredEntries++
                    }
                }
            }
        }
        if (statsObj.has("blocking_stats_focus") && statsObj.get("blocking_stats_focus").isJsonObject) {
            runCatching {
                val parsed: Map<String, String>? =
                    gson.fromJson(statsObj.getAsJsonObject("blocking_stats_focus"), mapType)
                parsed?.forEach { (k, v) ->
                    if (k.startsWith("focus_")) {
                        blockingEditor.putString(k, v)
                        hasBlockingChanges = true
                        restoredEntries++
                    }
                }
            }
        }
        if (hasBlockingChanges) {
            blockingEditor.apply()
        }

        if (statsObj.has("reels_daily_records") && statsObj.get("reels_daily_records").isJsonObject) {
            runCatching {
                val parsed: Map<String, String>? =
                    gson.fromJson(statsObj.getAsJsonObject("reels_daily_records"), mapType)
                if (!parsed.isNullOrEmpty()) {
                    val reelsEditor = appContext.getSharedPreferences("reels_metrics_stats", Context.MODE_PRIVATE).edit()
                    parsed.forEach { (k, v) ->
                        if (k.startsWith("record_")) {
                            reelsEditor.putString(k, v)
                            restoredEntries++
                        }
                    }
                    reelsEditor.apply()
                }
            }
        }

        val reelLegacyEdit = appContext.getSharedPreferences("reel_blocker", Context.MODE_PRIVATE).edit()
        var reelLegacyChanged = false
        statsObj.optString("reels_stats_date")?.let {
            reelLegacyEdit.putString("reels_stats_date", it)
            reelLegacyChanged = true
        }
        statsObj.optInt("reels_scrolled_today")?.let {
            reelLegacyEdit.putInt("reels_scrolled_today", it.coerceAtLeast(0))
            reelLegacyChanged = true
        }
        statsObj.optLong("reels_watch_time_seconds_today")?.let {
            reelLegacyEdit.putLong("reels_watch_time_seconds_today", it.coerceAtLeast(0L))
            reelLegacyChanged = true
        }
        if (reelLegacyChanged) {
            reelLegacyEdit.apply()
        }

        if (statsObj.has("website_usage_stats") && statsObj.get("website_usage_stats").isJsonObject) {
            val webDate = statsObj.optString("website_stats_date") ?: LocalDate.now().toString()
            appContext.getSharedPreferences("website_usage_tracker", Context.MODE_PRIVATE)
                .edit()
                .putString("domain_stats_date", webDate)
                .putString("domain_stats_today", statsObj.getAsJsonObject("website_usage_stats").toString())
                .apply()
        }

        return restoredEntries.coerceAtLeast(if (statsObj.has("current_streak")) 1 else 0)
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

    private fun JsonObject.optLong(key: String): Long? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else runCatching { el.asLong }.getOrNull()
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

    private fun JsonObject.optStringList(key: String): List<String>? {
        val el = get(key) ?: return null
        if (!el.isJsonArray) return null
        return el.asJsonArray.mapNotNull { item ->
            if (item.isJsonNull) null else runCatching { item.asString }.getOrNull()
        }
    }
}
