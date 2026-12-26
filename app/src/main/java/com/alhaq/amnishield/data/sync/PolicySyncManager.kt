package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.Intent
import android.util.Log
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.AppBlockScheduleRule
import com.alhaq.amnishield.data.blockers.AppLaunchLimitRule
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.BlockerType
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.db.AmniShieldRuleDatabase
import com.alhaq.amnishield.data.db.ScreenTimeLimitRule
import com.alhaq.amnishield.security.AuthType
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object PolicySyncManager {
    private const val TAG = "PolicySyncManager"
    private const val TOKEN_REFRESH_LEAD_TIME_MS = 60_000L
    const val MAX_PAIRED_DEVICES = 2
    const val MAX_PAIRED_DEVICES_PRO = 10
    const val ERR_DEVICE_LIMIT_REACHED = "ERR_DEVICE_LIMIT_REACHED"
    private const val PREF_CACHED_DESKTOP_APPS_KEY = "cached_blocked_desktop_apps_json"

    fun getMaxDevicesForPlan(isPremium: Boolean): Int =
        if (isPremium) MAX_PAIRED_DEVICES_PRO else MAX_PAIRED_DEVICES

    enum class PushTarget {
        SHARED_GLOBAL,
        DEVICE_CUSTOM
    }
    const val INTENT_ACTION_REFRESH_KEYWORD_BLOCKER =
        AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_BLOCKED_KEYWORD_LIST

    private val sessionRefreshMutex = Mutex()
    private val applyPolicyLock = Any()

    @Volatile
    internal var broadcastListenerForTesting: ((String) -> Unit)? = null

    @Volatile
    internal var keyStoreProviderForTesting: ((Context) -> SecureKeyStore)? = null

    @Volatile
    internal var sessionRefresherForTesting: ((String) -> SupabaseRest.Session)? = null

    @Volatile
    internal var remotePolicyFetcherForTesting: (suspend (Context, ApplyMode) -> JsonObject?)? = null

    @Volatile
    internal var clockProviderForTesting: (() -> Long)? = null

    private val gson = Gson()
    private val client = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    enum class ApplyMode {
        MERGE,
        FORCE_REPLACE
    }

    data class SyncSummary(
        val success: Boolean,
        val appsCount: Int = 0,
        val websitesCount: Int = 0,
        val keywordsCount: Int = 0,
        val schedulesCount: Int = 0,
        val launchLimitsCount: Int = 0,
        val unifiedRulesCount: Int = 0,
        val screenTimeLimitsCount: Int = 0,
        val message: String = "",
        val mode: ApplyMode = ApplyMode.MERGE,
        val timestamp: Long = System.currentTimeMillis()
    ) {
        fun toSummaryText(): String {
            if (!success) return message.ifBlank { "Policy sync failed." }
            return message.ifBlank {
                "Synced $unifiedRulesCount all-in-one, $schedulesCount schedules, $appsCount apps, $websitesCount domains, $keywordsCount keywords, $launchLimitsCount launch limits (${mode.name})."
            }
        }
    }

    suspend fun forcePullAndApply(
        context: Context,
        mode: ApplyMode = ApplyMode.FORCE_REPLACE,
        rest: SupabaseRest = SupabaseRest()
    ): SyncSummary = syncNow(context, mode, rest)

    suspend fun syncNow(
        context: Context,
        mode: ApplyMode = ApplyMode.MERGE,
        rest: SupabaseRest = SupabaseRest()
    ): SyncSummary = withContext(Dispatchers.IO) {
        val savedPrefs = SavedPreferencesLoader(context)
        if (savedPrefs.isStandaloneMode()) {
            return@withContext SyncSummary(
                success = false,
                mode = mode,
                message = "Offline Standalone Mode is active. Enable Cloud Sync or pair a device first."
            )
        }
        val appPrefs = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        val pairedDeviceId = appPrefs.getString("paired_device_id", null)?.trim()
        val pairedOwnerId = appPrefs.getString("paired_owner_id", null)?.trim()
        val isPaired = appPrefs.getBoolean("is_paired_with_console", false) ||
            appPrefs.getBoolean("is_console_managed", false)

        val testFetcher = remotePolicyFetcherForTesting
        if (testFetcher != null) {
            return@withContext try {
                var payload = testFetcher.invoke(context, mode)
                if (payload == null) {
                    if (mode == ApplyMode.FORCE_REPLACE) {
                        return@withContext SyncSummary(
                            success = false,
                            mode = mode,
                            message = "Cannot force-apply remote rules while offline or when remote policy is unavailable."
                        )
                    }
                    val cachedJson = savedPrefs.getCachedPolicyPayload()
                    if (!cachedJson.isNullOrBlank()) {
                        payload = runCatching { gson.fromJson(cachedJson, JsonObject::class.java) }.getOrNull()
                    }
                }
                if (payload != null) {
                    applyPolicyPayload(context, payload, mode)
                } else {
                    SyncSummary(
                        success = false,
                        mode = mode,
                        message = "No remote policy payload found for this account or device."
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Policy sync exception", e)
                SyncSummary(
                    success = false,
                    mode = mode,
                    message = e.message ?: "Policy synchronization failed."
                )
            }
        }

        val session = resolveActiveSession(context, rest)
        val fallbackOwnerId = pairedOwnerId
            ?.takeIf { it.isNotEmpty() }
            ?: savedPrefs.getUserId()?.takeIf { it.isNotBlank() }
        val userEmail = appPrefs.getString("profile_email", null)?.takeIf { it.isNotBlank() }
            ?: savedPrefs.getUserEmail()?.takeIf { it.isNotBlank() }

        if (!isPaired && pairedDeviceId.isNullOrBlank() && session == null && fallbackOwnerId.isNullOrBlank() && userEmail.isNullOrBlank()) {
            Log.d(TAG, "Device not linked with Cloud Sync Hub or signed-in account. Skipping remote policy pull.")
            return@withContext SyncSummary(
                success = false,
                mode = mode,
                message = "Device is not paired with Console or signed in to Cloud Sync."
            )
        }

        try {
            var payload: JsonObject? = null
            val dekBytes = getCachedDekBytes(context)

            if (session != null) {
                val effectiveDeviceId = pairedDeviceId?.takeIf { it.isNotEmpty() }
                    ?: runCatching { resolveKeyStore(context).deviceId }.getOrDefault(savedPrefs.getDeviceId())

                val deviceMeta = runCatching { rest.fetchDeviceMetadata(session, effectiveDeviceId) }.getOrNull()
                val userProfile = runCatching { rest.fetchProfile(session) }.getOrNull()
                if (userProfile != null) {
                    savedPrefs.setDeveloperAdmin(userProfile.isDeveloperAdmin)
                }

                appPrefs.edit().apply {
                    putString("cloud_policy_scope", deviceMeta?.policyScope ?: "global")
                    putString("cloud_profile_id", deviceMeta?.profileId.orEmpty())
                    putString("cloud_pin_scope", deviceMeta?.pinScope ?: "none")
                    putString("cloud_workspace_mode", userProfile?.workspaceMode ?: "unified")
                    putInt("cloud_max_devices", getMaxDevicesForPlan(userProfile?.isPremium == true))
                    if (deviceMeta != null) {
                        putBoolean("is_console_managed", deviceMeta.isManaged)
                        if (deviceMeta.isManaged) {
                            putBoolean("is_paired_with_console", true)
                        }
                    }
                }.apply()

                if (dekBytes == null || dekBytes.size != 32) {
                    return@withContext SyncSummary(
                        success = false,
                        mode = mode,
                        message = "Sync Vault Passphrase is locked. Unlock it to decrypt cloud rules."
                    )
                }

                // Strict Zero-Knowledge E2EE read from `sync_records` using device scope (custom -> profile -> global)
                payload = runCatching {
                    rest.fetchUserCloudPolicy(
                        session = session,
                        preferredDeviceId = effectiveDeviceId,
                        dekBytes = dekBytes,
                        policyScope = deviceMeta?.policyScope ?: "global",
                        profileId = deviceMeta?.profileId
                    )
                }.onFailure { Log.w(TAG, "fetchUserCloudPolicy failed", it) }.getOrNull()

                if (payload != null) {
                    val resolvedPinHash = resolveEffectivePinHash(
                        pinScope = deviceMeta?.pinScope,
                        profileMasterPinHash = userProfile?.guardianMasterPinHash,
                        devicePinHash = deviceMeta?.guardianPinHash,
                        payload = payload
                    )
                    if (!resolvedPinHash.isNullOrBlank()) {
                        payload.addProperty("masterPinEnabled", true)
                        payload.addProperty("master_pin_enabled", true)
                        payload.addProperty("masterPinHash", resolvedPinHash)
                        payload.addProperty("master_pin_hash", resolvedPinHash)
                    }

                    val syncRecordVersion = payload.get("_sync_record_version")?.takeIf { !it.isJsonNull }?.asLong
                        ?: System.currentTimeMillis()
                    payload.remove("_sync_record_version")

                    val summary = applyPolicyPayload(context, payload, mode)
                    appPrefs.edit().putLong("cloud_applied_policy_version", syncRecordVersion).apply()

                    val appliedSummaryJson = buildAppliedSummary(payload, savedPrefs.isPinSecurityEnabled())
                    runCatching {
                        rest.patchDeviceMetadata(
                            session = session,
                            deviceId = effectiveDeviceId,
                            appliedPolicyVersion = syncRecordVersion,
                            appliedSummary = appliedSummaryJson,
                            appVersion = resolveAppVersionName(context)
                        )
                    }
                    runCatching {
                        pushEncryptedInstalledAppInventory(context, rest, session, effectiveDeviceId, dekBytes)
                    }
                    return@withContext summary
                }

                sendHeartbeat(context, effectiveDeviceId, session.accessToken, rest.baseUrl)
            }

            // Offline resilience fallback: ONLY allowed in MERGE mode when unauthenticated/offline.
            // FORCE_REPLACE MUST fail closed when offline / remote unavailable so stale cache never wipes local rules.
            if (payload == null) {
                if (mode == ApplyMode.FORCE_REPLACE) {
                    return@withContext SyncSummary(
                        success = false,
                        mode = mode,
                        message = "Cannot force-apply remote rules while offline or when remote policy is unavailable."
                    )
                }
                val cachedJson = savedPrefs.getCachedPolicyPayload()
                if (!cachedJson.isNullOrBlank()) {
                    payload = runCatching { gson.fromJson(cachedJson, JsonObject::class.java) }.getOrNull()
                }
            }

            if (payload != null) {
                return@withContext applyPolicyPayload(context, payload, mode)
            }

            return@withContext SyncSummary(
                success = false,
                mode = mode,
                message = "No remote policy payload found for this account or device."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Policy sync exception", e)
            return@withContext SyncSummary(
                success = false,
                mode = mode,
                message = e.message ?: "Policy synchronization failed."
            )
        }
    }

    fun applyPolicyPayload(
        context: Context,
        payload: JsonObject,
        mode: ApplyMode = ApplyMode.MERGE
    ): SyncSummary = synchronized(applyPolicyLock) {
        val savedPrefs = SavedPreferencesLoader(context)

        // Save pre-sync recovery snapshot before applying remote rules (MERGE or FORCE_REPLACE)
        savedPrefs.savePreSyncRuleSnapshot()

        // Always cache the raw policy payload and update last_policy_sync_timestamp
        savedPrefs.saveCachedPolicyPayload(payload.toString())

        val hasNamedListsField = payload.has("named_block_lists") && payload.get("named_block_lists").isJsonObject
        val hasBlockedAppsField = payload.has("blocked_apps") && payload.get("blocked_apps").isJsonArray
        val hasDomainsField = payload.has("blocked_domains") && payload.get("blocked_domains").isJsonArray
        val hasKeywordsField = payload.has("blocked_keywords") && payload.get("blocked_keywords").isJsonArray
        val hasCategoriesField = payload.has("blocked_categories") && payload.get("blocked_categories").isJsonArray
        val hasReelBlockerField = payload.has("reel_blocker") && payload.get("reel_blocker").isJsonObject
        val hasSchedulesField = payload.has("schedules") && !payload.get("schedules").isJsonNull
        val hasLaunchLimitsField = payload.has("launch_limits") && payload.get("launch_limits").isJsonArray
        val hasUnifiedRulesField = payload.has("unified_rules") && payload.get("unified_rules").isJsonArray
        val hasAlwaysOnShieldsField = payload.has("always_on_shields") && payload.get("always_on_shields").isJsonObject
        val hasScreenTimeLimitsField = payload.has("screen_time_limits") && payload.get("screen_time_limits").isJsonArray

        // If force-replacing from a v2.0 payload that omits `unified_rules`, clear local unified rules first
        // so schedules and launch_limits below remain projected in AmniShieldRuleDatabase.
        if (mode == ApplyMode.FORCE_REPLACE && !hasUnifiedRulesField) {
            savedPrefs.saveUnifiedBlockRules(emptyList(), syncToEngines = false)
        }

        // A. Parse Blocked Apps & Named Block Lists
        val remoteNamedLists = mutableMapOf<String, MutableSet<String>>()
        if (hasNamedListsField) {
            val listsObj = payload.getAsJsonObject("named_block_lists")
            for ((listName, listElem) in listsObj.entrySet()) {
                if (listElem != null && listElem.isJsonArray) {
                    val pkgs = listElem.asJsonArray
                        .mapNotNull { it?.takeIf { !it.isJsonNull }?.asString?.trim() }
                        .filter { it.isNotEmpty() }
                        .toMutableSet()
                    if (listName.isNotBlank()) {
                        remoteNamedLists[listName.trim()] = pkgs
                    }
                }
            }
        }

        val remoteApps = mutableSetOf<String>()
        if (hasBlockedAppsField) {
            val appsArray = payload.getAsJsonArray("blocked_apps")
            for (elem in appsArray) {
                val pkg = elem?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (pkg.isNotEmpty()) {
                    remoteApps.add(pkg)
                }
            }
        }
        remoteNamedLists.values.forEach { remoteApps.addAll(it) }

        if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.saveAppBlockLists(remoteNamedLists)
            savedPrefs.saveBlockedApps(remoteApps)
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
        } else if (hasBlockedAppsField || hasNamedListsField) {
            if (hasNamedListsField) {
                val mergedLists = savedPrefs.loadAppBlockLists()
                for ((listName, pkgs) in remoteNamedLists) {
                    val targetSet = mergedLists.getOrPut(listName) { mutableSetOf() }
                    targetSet.addAll(pkgs)
                }
                savedPrefs.saveAppBlockLists(mergedLists)
            }
            val appSet = savedPrefs.loadBlockedApps().toMutableSet()
            appSet.addAll(remoteApps)
            savedPrefs.saveBlockedApps(appSet)
            if (appSet.isNotEmpty()) {
                savedPrefs.setAppBlockerFeatureEnabled(true)
            }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
        }

        // B1. Blocked Domains (Website Blocker - strictly separated from Blocked Keywords)
        val remoteDomains = mutableSetOf<String>()
        if (hasDomainsField) {
            val domArray = payload.getAsJsonArray("blocked_domains")
            for (elem in domArray) {
                val d = normalizeDomain(elem?.takeIf { !it.isJsonNull }?.asString)
                if (d.isNotEmpty()) {
                    remoteDomains.add(d)
                }
            }
        }

        if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.saveBlockedWebsites(remoteDomains)
            val enableWeb = remoteDomains.isNotEmpty()
            savedPrefs.setWebsiteBlockerEnabled(enableWeb)
            savedPrefs.setWebsiteBlockerFeatureEnabled(enableWeb)
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER)
        } else if (hasDomainsField) {
            val websiteSet = savedPrefs.loadBlockedWebsites().toMutableSet()
            websiteSet.addAll(remoteDomains)
            savedPrefs.saveBlockedWebsites(websiteSet)
            if (remoteDomains.isNotEmpty() || websiteSet.isNotEmpty()) {
                savedPrefs.setWebsiteBlockerEnabled(true)
                savedPrefs.setWebsiteBlockerFeatureEnabled(true)
            }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER)
        }

        // B2. Blocked Keywords (Keyword Blocker - strictly separated from Blocked Domains)
        val remoteKeywords = mutableSetOf<String>()
        if (hasKeywordsField) {
            val kwArray = payload.getAsJsonArray("blocked_keywords")
            for (elem in kwArray) {
                val k = elem?.takeIf { !it.isJsonNull }?.asString?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (k.isNotEmpty()) {
                    remoteKeywords.add(k)
                }
            }
        }

        if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.saveBlockedKeywords(remoteKeywords)
            sendRefreshBroadcast(context, INTENT_ACTION_REFRESH_KEYWORD_BLOCKER)
        } else if (hasKeywordsField) {
            val keywordSet = savedPrefs.loadBlockedKeywords().toMutableSet()
            keywordSet.addAll(remoteKeywords)
            savedPrefs.saveBlockedKeywords(keywordSet)
            if (remoteKeywords.isNotEmpty() || keywordSet.isNotEmpty()) {
                savedPrefs.setKeywordBlockerEnabled(true)
                savedPrefs.setKeywordBlockerFeatureEnabled(true)
            }
            sendRefreshBroadcast(context, INTENT_ACTION_REFRESH_KEYWORD_BLOCKER)
        }

        // C. Adult Pack & Categories Filter
        if (hasCategoriesField) {
            val catArray = payload.getAsJsonArray("blocked_categories")
            val categories = catArray.mapNotNull { it?.takeIf { !it.isJsonNull }?.asString?.trim()?.lowercase(Locale.ROOT) }
            val hasAdult = categories.any { it.contains("adult") || it.contains("porn") || it.contains("nsfw") }
            savedPrefs.setKeywordBlockerAdultPackEnabled(hasAdult)
            if (hasAdult) {
                savedPrefs.setKeywordBlockerEnabled(true)
                savedPrefs.setKeywordBlockerFeatureEnabled(true)
            }
        } else if (payload.has("adult_pack") && !payload.get("adult_pack").isJsonNull) {
            val adultPack = payload.get("adult_pack").asBoolean
            savedPrefs.setKeywordBlockerAdultPackEnabled(adultPack)
            if (adultPack) {
                savedPrefs.setKeywordBlockerEnabled(true)
                savedPrefs.setKeywordBlockerFeatureEnabled(true)
            }
        } else if (payload.has("allow_unblur") && !payload.get("allow_unblur").isJsonNull) {
            val adultPack = !payload.get("allow_unblur").asBoolean
            savedPrefs.setKeywordBlockerAdultPackEnabled(adultPack)
        } else if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.setKeywordBlockerAdultPackEnabled(false)
        }

        // D. Focus Mode & Strict Mode (explicit `focus_mode` object takes precedence over legacy `strict_mode`)
        val hasExplicitFocusMode = payload.has("focus_mode") && payload.get("focus_mode").isJsonObject
        val hasStrictMode = payload.has("strict_mode") && !payload.get("strict_mode").isJsonNull
        val strictFlag = if (hasStrictMode) payload.get("strict_mode").asBoolean else false

        if (hasExplicitFocusMode) {
            val fm = payload.getAsJsonObject("focus_mode")
            if (fm.has("strictness") && !fm.get("strictness").isJsonNull) {
                savedPrefs.setFocusModeStrictness(fm.get("strictness").asInt.coerceIn(0, 1))
            }
            if (fm.has("allow_early_stop") && !fm.get("allow_early_stop").isJsonNull) {
                savedPrefs.setFocusModeEarlyStopAllowed(fm.get("allow_early_stop").asBoolean)
            }
            if (fm.has("always_whitelisted_apps") && fm.get("always_whitelisted_apps").isJsonArray) {
                val whitelist = fm.getAsJsonArray("always_whitelisted_apps")
                    .mapNotNull { it?.takeIf { !it.isJsonNull }?.asString?.trim() }
                    .filter { it.isNotEmpty() }
                if (mode == ApplyMode.FORCE_REPLACE) {
                    savedPrefs.saveAlwaysWhitelistedApps(whitelist)
                } else {
                    val merged = (savedPrefs.getAlwaysWhitelistedApps() + whitelist).distinct()
                    savedPrefs.saveAlwaysWhitelistedApps(merged)
                }
            }
            if (fm.has("focus_websites") && fm.get("focus_websites").isJsonArray) {
                val websites = fm.getAsJsonArray("focus_websites")
                    .mapNotNull { it?.takeIf { !it.isJsonNull }?.asString?.trim() }
                    .map { com.alhaq.amnishield.blockers.FocusModeBlocker.normalizeDomain(it) }
                    .filter { it.isNotEmpty() }
                if (mode == ApplyMode.FORCE_REPLACE) {
                    savedPrefs.saveFocusModeSelectedWebsites(websites)
                } else {
                    val merged = (savedPrefs.getFocusModeSelectedWebsites() + websites).distinct()
                    savedPrefs.saveFocusModeSelectedWebsites(merged)
                }
            }
        }

        if (hasStrictMode) {
            savedPrefs.setFocusModeFeatureEnabled(strictFlag)
            if (!hasExplicitFocusMode) {
                if (strictFlag) {
                    savedPrefs.setFocusModeStrictness(1)
                    savedPrefs.setFocusModeEarlyStopAllowed(false)
                } else {
                    savedPrefs.setFocusModeStrictness(0)
                    savedPrefs.setFocusModeEarlyStopAllowed(true)
                }
            }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
        } else if (hasExplicitFocusMode) {
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
        }

        // E. Reel Blocker
        if (hasReelBlockerField) {
            val rb = payload.getAsJsonObject("reel_blocker")
            val enabled = rb.get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
            savedPrefs.setReelBlockerEnabled(enabled)
            savedPrefs.setReelsBlockerFeatureEnabled(enabled)
            if (rb.has("mode") && !rb.get("mode").isJsonNull) {
                savedPrefs.setReelBlockerMode(rb.get("mode").asInt)
            }
            val limitElem = rb.get("daily_limit_minutes")?.takeIf { !it.isJsonNull }
                ?: rb.get("daily_limit")?.takeIf { !it.isJsonNull }
            if (limitElem != null) {
                savedPrefs.setReelBlockerDailyLimit(limitElem.asInt)
            }
            if (rb.has("youtube") && !rb.get("youtube").isJsonNull) {
                savedPrefs.setReelBlockerYoutubeEnabled(rb.get("youtube").asBoolean)
            }
            if (rb.has("instagram") && !rb.get("instagram").isJsonNull) {
                savedPrefs.setReelBlockerInstagramEnabled(rb.get("instagram").asBoolean)
            }
            if (rb.has("tiktok") && !rb.get("tiktok").isJsonNull) {
                savedPrefs.setReelBlockerTiktokEnabled(rb.get("tiktok").asBoolean)
            }
            if (rb.has("browser") && !rb.get("browser").isJsonNull) {
                savedPrefs.setReelBlockerBrowserEnabled(rb.get("browser").asBoolean)
            }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER)
        } else if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.setReelBlockerEnabled(false)
            savedPrefs.setReelsBlockerFeatureEnabled(false)
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER)
        }

        // F. Launch Limits (`AppLaunchLimitRule`)
        val remoteLaunchLimits = mutableListOf<AppLaunchLimitRule>()
        if (hasLaunchLimitsField) {
            val limitsArr = payload.getAsJsonArray("launch_limits")
            limitsArr.forEachIndexed { index, elem ->
                if (elem != null && elem.isJsonObject) {
                    parseLaunchLimitRuleFromJson(elem.asJsonObject, index)?.let {
                        remoteLaunchLimits.add(it)
                    }
                }
            }
        }

        if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.saveAppLaunchLimitRules(remoteLaunchLimits)
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
        } else if (hasLaunchLimitsField) {
            for (limitRule in remoteLaunchLimits) {
                savedPrefs.addAppLaunchLimitRule(limitRule)
            }
            if (remoteLaunchLimits.isNotEmpty()) {
                savedPrefs.setAppBlockerFeatureEnabled(true)
            }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
        }

        // G. Schedules (v2 JsonArray of multi-blocker rules + v1 JsonObject backward compatibility)
        var syncedSchedulesCount = 0
        val parsedRemoteSchedules = mutableListOf<AppBlockScheduleRule>()

        if (hasSchedulesField) {
            val schedulesElement = payload.get("schedules")
            if (schedulesElement.isJsonArray) {
                val schArray = schedulesElement.asJsonArray
                schArray.forEachIndexed { index, elem ->
                    if (elem != null && elem.isJsonObject) {
                        parseScheduleRuleFromJson(elem.asJsonObject, index)?.let { rule ->
                            parsedRemoteSchedules.add(rule)
                        }
                    }
                }
                syncedSchedulesCount = parsedRemoteSchedules.size

                if (mode == ApplyMode.FORCE_REPLACE) {
                    savedPrefs.saveAppBlockerScheduleRules(parsedRemoteSchedules.toMutableList())
                } else {
                    for (rule in parsedRemoteSchedules) {
                        savedPrefs.upsertAppBlockerScheduleRule(rule)
                    }
                }
                enableFeaturesForSchedules(savedPrefs, parsedRemoteSchedules)
                sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
            } else if (schedulesElement.isJsonObject) {
                val sch = schedulesElement.asJsonObject
                val enabled = sch.get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                if (enabled) {
                    val startMinute = parseMinutesField(sch, "startMinute", "start", 9 * 60)
                    val endMinute = parseMinutesField(sch, "endMinute", "end", 17 * 60)
                    val daysSet = parseSelectedDays(sch.get("days") ?: sch.get("selectedDays"))
                        .ifEmpty { setOf(1, 2, 3, 4, 5) }

                    val rule = AppBlockScheduleRule(
                        id = "cloud_sync_schedule",
                        groupId = "cloud_sync_group",
                        title = "Cloud Sync Schedule",
                        packageName = "all",
                        blockerType = BlockerType.APP,
                        targets = listOf("all"),
                        type = AppBlockScheduleRule.RuleType.BLOCK,
                        recurrence = AppBlockScheduleRule.Recurrence.WEEKLY,
                        startMinute = startMinute,
                        endMinute = endMinute,
                        selectedDays = daysSet,
                        isEnabled = true
                    ).sanitize()

                    parsedRemoteSchedules.add(rule)
                    syncedSchedulesCount = 1

                    if (mode == ApplyMode.FORCE_REPLACE) {
                        savedPrefs.saveAppBlockerScheduleRules(mutableListOf(rule))
                    } else {
                        savedPrefs.upsertAppBlockerScheduleRule(rule)
                    }
                    savedPrefs.setAppBlockerFeatureEnabled(true)
                    sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
                } else {
                    // v1 enabled == false: remove or disable "cloud_sync_schedule"
                    if (mode == ApplyMode.FORCE_REPLACE) {
                        savedPrefs.saveAppBlockerScheduleRules(mutableListOf())
                    } else {
                        savedPrefs.removeAppBlockerScheduleRule("cloud_sync_schedule")
                    }
                    sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
                }
            }
        } else if (mode == ApplyMode.FORCE_REPLACE) {
            savedPrefs.saveAppBlockerScheduleRules(mutableListOf())
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
        }

        // H. Reconcile Feature Toggles in FORCE_REPLACE mode
        if (mode == ApplyMode.FORCE_REPLACE) {
            val activeSchedules = parsedRemoteSchedules.filter { it.isRuleEnabled }
            val appBlockerOn = remoteApps.isNotEmpty() ||
                remoteLaunchLimits.any { it.isEnabled } ||
                activeSchedules.any { it.blockerType == BlockerType.APP }
            val webBlockerOn = remoteDomains.isNotEmpty() ||
                activeSchedules.any { it.blockerType == BlockerType.WEBSITE }
            val keywordBlockerOn = remoteKeywords.isNotEmpty() ||
                savedPrefs.isKeywordBlockerAdultPackEnabled() ||
                activeSchedules.any { it.blockerType == BlockerType.KEYWORD }
            val reelBlockerFromField = if (hasReelBlockerField) {
                payload.getAsJsonObject("reel_blocker").get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
            } else false
            val reelBlockerOn = reelBlockerFromField ||
                activeSchedules.any { it.blockerType == BlockerType.REELS }

            savedPrefs.setAppBlockerFeatureEnabled(appBlockerOn)
            savedPrefs.setWebsiteBlockerEnabled(webBlockerOn)
            savedPrefs.setWebsiteBlockerFeatureEnabled(webBlockerOn)
            savedPrefs.setKeywordBlockerEnabled(keywordBlockerOn)
            savedPrefs.setKeywordBlockerFeatureEnabled(keywordBlockerOn)
            savedPrefs.setReelBlockerEnabled(reelBlockerOn)
            savedPrefs.setReelsBlockerFeatureEnabled(reelBlockerOn)
        }

        // I. Master PIN / Security Lock Configuration
        val remotePinEnabled = payload.get("masterPinEnabled")?.takeIf { !it.isJsonNull }?.asBoolean
            ?: payload.get("master_pin_enabled")?.takeIf { !it.isJsonNull }?.asBoolean
        val remotePinHash = payload.get("masterPinHash")?.takeIf { !it.isJsonNull }?.asString
            ?: payload.get("master_pin_hash")?.takeIf { !it.isJsonNull }?.asString

        if (remotePinEnabled != null) {
            if (remotePinEnabled && !remotePinHash.isNullOrBlank() && !com.alhaq.amnishield.utils.PasswordHasher.isPlainText(remotePinHash)) {
                savedPrefs.setPinSecurityEnabled(true)
                savedPrefs.setAppLockEnabled(true)
                savedPrefs.setBypassPinLockEnabled(true)
                savedPrefs.setPinCode(remotePinHash)
            } else if (!remotePinEnabled && mode == ApplyMode.FORCE_REPLACE) {
                savedPrefs.setPinSecurityEnabled(false)
                savedPrefs.setPinCode("")
                savedPrefs.setAppLockEnabled(false)
                savedPrefs.setBypassPinLockEnabled(false)
            }
        }

        // J. PolicyPayload v2.1: UnifiedBlockRules (v0.4.0 Blocks Manager)
        var syncedUnifiedRulesCount = 0
        if (hasUnifiedRulesField) {
            val existingUnified = savedPrefs.loadUnifiedBlockRules().associateBy { it.id }
            val parsedUnified = mutableListOf<UnifiedBlockRule>()
            payload.getAsJsonArray("unified_rules").forEachIndexed { idx, elem ->
                if (elem != null && elem.isJsonObject) {
                    parseUnifiedBlockRuleFromJson(elem.asJsonObject, existingUnified)?.let { parsedUnified.add(it) }
                } else {
                    Log.w(TAG, "Skipping non-object unified_rules entry at index $idx")
                }
            }
            syncedUnifiedRulesCount = parsedUnified.size
            val finalUnified = if (mode == ApplyMode.FORCE_REPLACE) {
                parsedUnified
            } else {
                val merged = LinkedHashMap<String, UnifiedBlockRule>()
                savedPrefs.loadUnifiedBlockRules().forEach { merged[it.id] = it }
                parsedUnified.forEach { merged[it.id] = it }
                merged.values.toList()
            }
            savedPrefs.saveUnifiedBlockRules(finalUnified, syncToEngines = false)
            if (finalUnified.any { it.status == BlockRuleStatus.ACTIVE && it.appTargets.isNotEmpty() }) {
                savedPrefs.setAppBlockerFeatureEnabled(true)
            }
            if (finalUnified.any { it.status == BlockRuleStatus.ACTIVE && it.blockedDomains.isNotEmpty() }) {
                savedPrefs.setWebsiteBlockerEnabled(true)
            }
            if (finalUnified.any { it.status == BlockRuleStatus.ACTIVE && it.blockedKeywords.isNotEmpty() }) {
                savedPrefs.setKeywordBlockerEnabled(true)
            }
            if (finalUnified.any {
                    it.status == BlockRuleStatus.ACTIVE && (
                        it.includeInBrowserShortform ||
                            it.appTargets.values.any { lvl -> lvl == com.alhaq.amnishield.data.blockers.AppInterceptionLevel.BLOCK_SHORTFORM_ONLY }
                        )
                }
            ) {
                savedPrefs.setReelBlockerEnabled(true)
                savedPrefs.setReelsBlockerFeatureEnabled(true)
                sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER)
            }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS)
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_BLOCKED_KEYWORD_LIST)
        }

        // K. PolicyPayload v2.1: AlwaysOnShieldsConfig (Reels / Website / Keyword Guards)
        if (hasAlwaysOnShieldsField) {
            val existingShields = savedPrefs.loadAlwaysOnShieldsConfig()
            val parsedShields = parseAlwaysOnShieldsFromJson(
                payload.getAsJsonObject("always_on_shields"),
                existingShields
            )
            if (parsedShields != null) {
                savedPrefs.saveAlwaysOnShieldsConfig(parsedShields, syncToEngines = false)
                if (parsedShields.website.enabled && parsedShields.website.customDomains.isNotEmpty()) {
                    savedPrefs.setWebsiteBlockerEnabled(true)
                }
                if (parsedShields.keyword.enabled && parsedShields.keyword.customKeywords.isNotEmpty()) {
                    savedPrefs.setKeywordBlockerEnabled(true)
                }
                if (parsedShields.reels.enabled) {
                    savedPrefs.setReelBlockerEnabled(true)
                }
                sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS)
            }
        } else if (mode == ApplyMode.FORCE_REPLACE) {
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ALWAYS_ON_SHIELDS)
        }

        // L. PolicyPayload v2.1: ScreenTimeLimitRule (Relational SQLite + StateFlow)
        var syncedScreenTimeLimitsCount = 0
        if (hasScreenTimeLimitsField) {
            val parsedLimits = mutableListOf<ScreenTimeLimitRule>()
            payload.getAsJsonArray("screen_time_limits").forEachIndexed { idx, elem ->
                if (elem != null && elem.isJsonObject) {
                    parseScreenTimeLimitRuleFromJson(elem.asJsonObject, idx)?.let { parsedLimits.add(it) }
                }
            }
            syncedScreenTimeLimitsCount = parsedLimits.size
            runCatching {
                val db = AmniShieldRuleDatabase.getInstance(context)
                if (mode == ApplyMode.FORCE_REPLACE && !hasUnifiedRulesField && remoteLaunchLimits.isEmpty()) {
                    db.syncScreenTimeLimitRules(parsedLimits)
                } else {
                    db.upsertScreenTimeLimitRules(parsedLimits)
                }
            }.onFailure { Log.e(TAG, "Failed to persist screen_time_limits to SQLite", it) }
            sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
        }

        // M. Layer 3 Desktop passthrough preservation (`blocked_desktop_apps`)
        val appPrefs = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        if (payload.has("blocked_desktop_apps") && payload.get("blocked_desktop_apps").isJsonArray) {
            val cleanedDesktopApps = JsonArray()
            payload.getAsJsonArray("blocked_desktop_apps").forEach { elem ->
                val item = elem?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (item.isNotEmpty()) cleanedDesktopApps.add(item)
            }
            appPrefs.edit().putString(PREF_CACHED_DESKTOP_APPS_KEY, cleanedDesktopApps.toString()).apply()
        } else if (mode == ApplyMode.FORCE_REPLACE) {
            appPrefs.edit().remove(PREF_CACHED_DESKTOP_APPS_KEY).apply()
        }

        SavedPreferencesLoader.invalidateScheduleRulesCache()
        sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
        sendRefreshBroadcast(context, AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER)

        val summaryMessage = buildString {
            append("Applied $syncedSchedulesCount schedules, ${remoteApps.size} apps, ${remoteDomains.size} websites, ${remoteKeywords.size} keywords")
            if (syncedUnifiedRulesCount > 0) {
                append(", $syncedUnifiedRulesCount all-in-one")
            }
            if (syncedScreenTimeLimitsCount > 0) {
                append(", $syncedScreenTimeLimitsCount screen-time limits")
            }
            append(".")
        }

        return SyncSummary(
            success = true,
            appsCount = remoteApps.size,
            websitesCount = remoteDomains.size,
            keywordsCount = remoteKeywords.size,
            schedulesCount = syncedSchedulesCount,
            launchLimitsCount = remoteLaunchLimits.size,
            unifiedRulesCount = syncedUnifiedRulesCount,
            screenTimeLimitsCount = syncedScreenTimeLimitsCount,
            mode = mode,
            timestamp = savedPrefs.getLastPolicySyncTimestamp().takeIf { it > 0L } ?: System.currentTimeMillis(),
            message = summaryMessage
        )
    }

    fun exportLocalPolicyPayload(context: Context): JsonObject {
        val savedPrefs = SavedPreferencesLoader(context)
        return JsonObject().apply {
            addProperty("schema_version", 2)
            addProperty("schema_minor", 1)
            addProperty("payload_version", "2.1")
            addProperty("updated_at", java.time.Instant.now().toString())

            val isStrict = savedPrefs.getFocusModeStrictness() >= 1 || !savedPrefs.isFocusModeEarlyStopAllowed()
            addProperty("strict_mode", isStrict)
            addProperty("allow_unblur", !savedPrefs.isKeywordBlockerAdultPackEnabled())

            val appsArray = JsonArray()
            savedPrefs.loadBlockedApps().sorted().forEach { appsArray.add(it) }
            add("blocked_apps", appsArray)

            val namedListsObj = JsonObject()
            savedPrefs.loadAppBlockLists().forEach { (listName, pkgs) ->
                val arr = JsonArray()
                pkgs.sorted().forEach { arr.add(it) }
                namedListsObj.add(listName, arr)
            }
            add("named_block_lists", namedListsObj)

            val domainsArray = JsonArray()
            savedPrefs.loadBlockedWebsites().sorted().forEach { domainsArray.add(it) }
            add("blocked_domains", domainsArray)

            val keywordsArray = JsonArray()
            savedPrefs.loadBlockedKeywords().sorted().forEach { keywordsArray.add(it) }
            add("blocked_keywords", keywordsArray)

            val categoriesArray = JsonArray()
            val categories = mutableSetOf<String>()
            if (savedPrefs.isKeywordBlockerAdultPackEnabled()) {
                categories.add("adult")
            }
            categories.addAll(savedPrefs.getAutoBlockCategories().map { it.lowercase(Locale.ROOT) })
            categories.sorted().forEach { categoriesArray.add(it) }
            add("blocked_categories", categoriesArray)

            val reelObj = JsonObject().apply {
                addProperty("enabled", savedPrefs.isReelBlockerEnabled(false))
                addProperty("mode", savedPrefs.getReelBlockerMode())
                addProperty("daily_limit_minutes", savedPrefs.getReelBlockerDailyLimit())
                addProperty("youtube", savedPrefs.isReelBlockerYoutubeEnabled(false))
                addProperty("instagram", savedPrefs.isReelBlockerInstagramEnabled(false))
                addProperty("tiktok", savedPrefs.isReelBlockerTiktokEnabled(false))
                addProperty("browser", savedPrefs.isReelBlockerBrowserEnabled(false))
            }
            add("reel_blocker", reelObj)

            val focusObj = JsonObject().apply {
                addProperty("strictness", savedPrefs.getFocusModeStrictness())
                addProperty("allow_early_stop", savedPrefs.isFocusModeEarlyStopAllowed())
                val whitelistArr = JsonArray()
                savedPrefs.getAlwaysWhitelistedApps().forEach { whitelistArr.add(it) }
                add("always_whitelisted_apps", whitelistArr)
                val focusWebsitesArr = JsonArray()
                savedPrefs.getFocusModeSelectedWebsites().forEach { focusWebsitesArr.add(it) }
                add("focus_websites", focusWebsitesArr)
            }
            add("focus_mode", focusObj)

            val schedulesArr = JsonArray()
            savedPrefs.loadAppBlockerScheduleRules().forEach { rule ->
                schedulesArr.add(serializeScheduleRuleToJson(rule))
            }
            add("schedules", schedulesArr)

            val launchLimitsArr = JsonArray()
            savedPrefs.loadAppLaunchLimitRules().forEach { limit ->
                launchLimitsArr.add(serializeLaunchLimitRuleToJson(limit))
            }
            add("launch_limits", launchLimitsArr)

            val unifiedRulesArr = JsonArray()
            savedPrefs.loadUnifiedBlockRules().forEach { unifiedRule ->
                unifiedRulesArr.add(serializeUnifiedBlockRuleToJson(unifiedRule))
            }
            add("unified_rules", unifiedRulesArr)

            add("always_on_shields", serializeAlwaysOnShieldsToJson(savedPrefs.loadAlwaysOnShieldsConfig()))

            val screenTimeLimitsArr = JsonArray()
            runCatching {
                AmniShieldRuleDatabase.getInstance(context).getAllScreenTimeLimitRules()
            }.getOrDefault(emptyList()).forEach { stRule ->
                screenTimeLimitsArr.add(serializeScreenTimeLimitRuleToJson(stRule))
            }
            add("screen_time_limits", screenTimeLimitsArr)

            val desktopAppsJson = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                .getString(PREF_CACHED_DESKTOP_APPS_KEY, null)
            if (!desktopAppsJson.isNullOrBlank()) {
                runCatching { gson.fromJson(desktopAppsJson, JsonArray::class.java) }
                    .getOrNull()
                    ?.takeIf { it.size() > 0 }
                    ?.let { add("blocked_desktop_apps", it) }
            }

            val pinEnabled = savedPrefs.isPinSecurityEnabled()
            addProperty("masterPinEnabled", pinEnabled)
            addProperty("master_pin_enabled", pinEnabled)
            val pinCode = savedPrefs.getPinCode()
            if (pinEnabled && pinCode.isNotBlank()) {
                val hash = if (pinCode.startsWith("v3$") || pinCode.startsWith("v2$")) {
                    pinCode
                } else {
                    com.alhaq.amnishield.utils.PasswordHasher.hash(pinCode)
                }
                addProperty("masterPinHash", hash)
                addProperty("master_pin_hash", hash)
            } else {
                add("masterPinHash", com.google.gson.JsonNull.INSTANCE)
                add("master_pin_hash", com.google.gson.JsonNull.INSTANCE)
            }

            add("extension_web_package", buildExtensionWebPackage(context))
        }
    }

    /**
     * Builds an extension-only Layer 1 web & keyword package so Browser Extensions can enforce
     * always-on domains/keywords and WEBSITE/KEYWORD schedules (including isolated domain/keyword
     * targets extracted from Android UnifiedBlockRules) without applying Android app rules or
     * losing Android's original UnifiedBlockRule/schedule logic.
     */
    internal fun buildExtensionWebPackage(context: Context): JsonObject {
        val savedPrefs = SavedPreferencesLoader(context)
        val alwaysOnDomains = linkedSetOf<String>()
        savedPrefs.loadBlockedWebsites()
            .map { normalizeDomain(it) }
            .filter { it.isNotEmpty() }
            .forEach { alwaysOnDomains.add(it) }

        val alwaysOnKeywords = linkedSetOf<String>()
        savedPrefs.loadBlockedKeywords()
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .forEach { alwaysOnKeywords.add(it) }

        val alwaysOnShields = savedPrefs.loadAlwaysOnShieldsConfig().sanitize()
        if (alwaysOnShields.website.enabled) {
            alwaysOnShields.website.customDomains
                .map { normalizeDomain(it) }
                .filter { it.isNotEmpty() }
                .forEach { alwaysOnDomains.add(it) }
        }
        if (alwaysOnShields.keyword.enabled) {
            alwaysOnShields.keyword.customKeywords
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .forEach { alwaysOnKeywords.add(it) }
        }

        val schedulesArr = JsonArray()
        savedPrefs.loadAppBlockerScheduleRules()
            .filter { it.blockerType == BlockerType.WEBSITE || it.blockerType == BlockerType.KEYWORD }
            .forEach { rule ->
                schedulesArr.add(serializeScheduleRuleToJson(rule))
            }

        val unifiedWebRulesArr = JsonArray()
        val unifiedRules = savedPrefs.loadUnifiedBlockRules().map { it.sanitize() }
        for (rule in unifiedRules) {
            if (rule.status == BlockRuleStatus.ARCHIVED) continue
            val cleanDomains = rule.blockedDomains
                .map { normalizeDomain(it) }
                .filter { it.isNotEmpty() }
                .distinct()
            val cleanKeywords = rule.blockedKeywords
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .distinct()
            if (cleanDomains.isEmpty() && cleanKeywords.isEmpty()) continue

            val isRuleActive = rule.status == BlockRuleStatus.ACTIVE
            if (isRuleActive) {
                if (rule.weeklySchedules.isEmpty()) {
                    alwaysOnDomains.addAll(cleanDomains)
                    alwaysOnKeywords.addAll(cleanKeywords)
                } else {
                    rule.weeklySchedules.forEachIndexed { idx, trig ->
                        val days = trig.sanitizedDays().sorted()
                        val recurrence = if (days.size == 7) "DAILY" else "WEEKLY"
                        if (cleanDomains.isNotEmpty()) {
                            schedulesArr.add(JsonObject().apply {
                                addProperty("id", "unified_web_${rule.id}_$idx")
                                addProperty("groupId", rule.id)
                                addProperty("groupTitle", rule.name)
                                addProperty("title", "${rule.name} (Web)")
                                addProperty("packageName", "all")
                                addProperty("blockerType", BlockerType.WEBSITE.name)
                                add("targets", JsonArray().apply { cleanDomains.forEach { add(it) } })
                                add("targetWebsites", JsonArray().apply { cleanDomains.forEach { add(it) } })
                                add("targetKeywords", JsonArray())
                                addProperty("type", AppBlockScheduleRule.RuleType.BLOCK.name)
                                addProperty("recurrence", recurrence)
                                addProperty("startMinute", trig.startTimeMinutes)
                                addProperty("endMinute", trig.endTimeMinutes)
                                add("selectedDays", JsonArray().apply { days.forEach { add(it) } })
                                addProperty("isEnabled", true)
                            })
                        }
                        if (cleanKeywords.isNotEmpty()) {
                            schedulesArr.add(JsonObject().apply {
                                addProperty("id", "unified_kw_${rule.id}_$idx")
                                addProperty("groupId", rule.id)
                                addProperty("groupTitle", rule.name)
                                addProperty("title", "${rule.name} (Keywords)")
                                addProperty("packageName", "all")
                                addProperty("blockerType", BlockerType.KEYWORD.name)
                                add("targets", JsonArray().apply { cleanKeywords.forEach { add(it) } })
                                add("targetWebsites", JsonArray())
                                add("targetKeywords", JsonArray().apply { cleanKeywords.forEach { add(it) } })
                                addProperty("type", AppBlockScheduleRule.RuleType.BLOCK.name)
                                addProperty("recurrence", recurrence)
                                addProperty("startMinute", trig.startTimeMinutes)
                                addProperty("endMinute", trig.endTimeMinutes)
                                add("selectedDays", JsonArray().apply { days.forEach { add(it) } })
                                addProperty("isEnabled", true)
                            })
                        }
                    }
                }
            }

            unifiedWebRulesArr.add(JsonObject().apply {
                addProperty("id", rule.id)
                addProperty("name", rule.name)
                addProperty("enabled", isRuleActive)
                add("blocked_domains", JsonArray().apply { cleanDomains.forEach { add(it) } })
                add("blocked_keywords", JsonArray().apply { cleanKeywords.forEach { add(it) } })
                add("weekly_schedules", JsonArray().apply {
                    rule.weeklySchedules.forEach { trig ->
                        add(JsonObject().apply {
                            addProperty("id", trig.id)
                            add("daysOfWeek", JsonArray().apply { trig.sanitizedDays().sorted().forEach { add(it) } })
                            addProperty("startTimeMinutes", trig.startTimeMinutes)
                            addProperty("endTimeMinutes", trig.endTimeMinutes)
                        })
                    }
                })
            })
        }

        return JsonObject().apply {
            add("always_on_domains", JsonArray().apply { alwaysOnDomains.sorted().forEach { add(it) } })
            add("always_on_keywords", JsonArray().apply { alwaysOnKeywords.sorted().forEach { add(it) } })
            add("schedules", schedulesArr)
            add("unified_web_rules", unifiedWebRulesArr)
        }
    }

    suspend fun syncBidirectional(
        context: Context,
        target: PushTarget = PushTarget.SHARED_GLOBAL,
        rest: SupabaseRest = SupabaseRest()
    ): SyncSummary = withContext(Dispatchers.IO) {
        val savedPrefs = SavedPreferencesLoader(context)
        if (savedPrefs.isStandaloneMode()) {
            return@withContext SyncSummary(
                success = false,
                mode = ApplyMode.MERGE,
                message = "Offline Standalone Mode is active. Enable Cloud Sync or pair a device first."
            )
        }
        if (remotePolicyFetcherForTesting != null) {
            return@withContext syncNow(context, ApplyMode.MERGE, rest)
        }

        val session = resolveActiveSession(context, rest)
            ?: return@withContext SyncSummary(
                success = false,
                mode = ApplyMode.MERGE,
                message = "Sign in to Cloud Sync before syncing across devices."
            )
        val dekBytes = getCachedDekBytes(context)
        if (dekBytes == null || dekBytes.size != 32) {
            return@withContext SyncSummary(
                success = false,
                mode = ApplyMode.MERGE,
                message = "Sync Vault Passphrase is locked. Unlock it to decrypt cloud rules."
            )
        }

        val appPrefs = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        val pairedDeviceId = appPrefs.getString("paired_device_id", null)?.trim()
        val effectiveDeviceId = pairedDeviceId?.takeIf { it.isNotEmpty() }
            ?: runCatching { resolveKeyStore(context).deviceId }.getOrDefault(savedPrefs.getDeviceId())
        val deviceMeta = runCatching { rest.fetchDeviceMetadata(session, effectiveDeviceId) }.getOrNull()
        val userProfile = runCatching { rest.fetchProfile(session) }.getOrNull()
        if (userProfile != null) {
            savedPrefs.setDeveloperAdmin(userProfile.isDeveloperAdmin)
        }

        val effectiveScope = when {
            target == PushTarget.DEVICE_CUSTOM && effectiveDeviceId.isNotBlank() -> "custom"
            deviceMeta?.policyScope != null -> deviceMeta.policyScope
            else -> "global"
        }

        return@withContext when (
            val fetchRes = rest.fetchUserCloudPolicyWithStatus(
                session = session,
                preferredDeviceId = effectiveDeviceId,
                dekBytes = dekBytes,
                policyScope = effectiveScope,
                profileId = deviceMeta?.profileId
            )
        ) {
            is SupabaseRest.CloudPolicyFetchResult.Locked -> SyncSummary(
                success = false,
                mode = ApplyMode.MERGE,
                message = "Sync Vault Passphrase is locked. Unlock it to decrypt cloud rules."
            )
            is SupabaseRest.CloudPolicyFetchResult.Error -> SyncSummary(
                success = false,
                mode = ApplyMode.MERGE,
                message = fetchRes.message.ifBlank { "Unable to reach Cloud Sync. Local rules unchanged." }
            )
            is SupabaseRest.CloudPolicyFetchResult.Found -> {
                val remotePayload = fetchRes.payload
                val resolvedPinHash = resolveEffectivePinHash(
                    pinScope = deviceMeta?.pinScope,
                    profileMasterPinHash = userProfile?.guardianMasterPinHash,
                    devicePinHash = deviceMeta?.guardianPinHash,
                    payload = remotePayload
                )
                if (!resolvedPinHash.isNullOrBlank()) {
                    remotePayload.addProperty("masterPinEnabled", true)
                    remotePayload.addProperty("master_pin_enabled", true)
                    remotePayload.addProperty("masterPinHash", resolvedPinHash)
                    remotePayload.addProperty("master_pin_hash", resolvedPinHash)
                }
                val syncRecordVersion = remotePayload.get("_sync_record_version")?.takeIf { !it.isJsonNull }?.asLong
                    ?: System.currentTimeMillis()
                remotePayload.remove("_sync_record_version")

                val mergeSummary = applyPolicyPayload(context, remotePayload, ApplyMode.MERGE)
                appPrefs.edit().putLong("cloud_applied_policy_version", syncRecordVersion).apply()

                val pushed = pushLocalPolicyToCloud(
                    context = context,
                    target = target,
                    mergeRemoteBeforePush = false,
                    rest = rest
                )
                val convergedPayload = exportLocalPolicyPayload(context)
                val appsCount = convergedPayload.getAsJsonArray("blocked_apps")?.size() ?: mergeSummary.appsCount
                val domainsCount = convergedPayload.getAsJsonArray("blocked_domains")?.size() ?: mergeSummary.websitesCount
                val keywordsCount = convergedPayload.getAsJsonArray("blocked_keywords")?.size() ?: mergeSummary.keywordsCount
                val schedulesCount = convergedPayload.getAsJsonArray("schedules")?.size() ?: mergeSummary.schedulesCount
                val unifiedCount = convergedPayload.getAsJsonArray("unified_rules")?.size() ?: mergeSummary.unifiedRulesCount
                val convergedMsg = buildString {
                    append("Synced $unifiedCount all-in-one, $schedulesCount schedules, $appsCount apps, $domainsCount domains, $keywordsCount keywords.")
                    if (pushed) append(" Synced to Cloud.")
                }
                mergeSummary.copy(
                    appsCount = appsCount,
                    websitesCount = domainsCount,
                    keywordsCount = keywordsCount,
                    schedulesCount = schedulesCount,
                    unifiedRulesCount = unifiedCount,
                    message = convergedMsg
                )
            }
            is SupabaseRest.CloudPolicyFetchResult.Empty -> {
                val pushed = pushLocalPolicyToCloud(
                    context = context,
                    target = target,
                    mergeRemoteBeforePush = false,
                    rest = rest
                )
                val localPayload = exportLocalPolicyPayload(context)
                val appsCount = localPayload.getAsJsonArray("blocked_apps")?.size() ?: 0
                val domainsCount = localPayload.getAsJsonArray("blocked_domains")?.size() ?: 0
                val keywordsCount = localPayload.getAsJsonArray("blocked_keywords")?.size() ?: 0
                val schedulesCount = localPayload.getAsJsonArray("schedules")?.size() ?: 0
                val unifiedCount = localPayload.getAsJsonArray("unified_rules")?.size() ?: 0
                if (pushed) {
                    SyncSummary(
                        success = true,
                        appsCount = appsCount,
                        websitesCount = domainsCount,
                        keywordsCount = keywordsCount,
                        schedulesCount = schedulesCount,
                        unifiedRulesCount = unifiedCount,
                        mode = ApplyMode.MERGE,
                        timestamp = System.currentTimeMillis(),
                        message = "Uploaded encrypted rules to Cloud Sync ($unifiedCount all-in-one, $schedulesCount schedules, $appsCount apps, $domainsCount domains, $keywordsCount keywords)."
                    )
                } else {
                    SyncSummary(
                        success = false,
                        mode = ApplyMode.MERGE,
                        message = "Failed to upload initial rules to Cloud Sync."
                    )
                }
            }
        }
    }

    suspend fun pushLocalPolicyToCloud(
        context: Context,
        target: PushTarget = PushTarget.SHARED_GLOBAL,
        mergeRemoteBeforePush: Boolean = true,
        rest: SupabaseRest = SupabaseRest()
    ): Boolean = withContext(Dispatchers.IO) {
        val savedPrefs = SavedPreferencesLoader(context)
        if (savedPrefs.isStandaloneMode()) {
            return@withContext false
        }
        val appPrefs = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        val pairedDeviceId = appPrefs.getString("paired_device_id", null)?.trim()
        val deviceLabel = runCatching { savedPrefs.getDeviceLabel() }.getOrDefault("Android")
        val session = resolveActiveSession(context, rest)
        if (session == null) {
            Log.w(TAG, "Cannot push policy to cloud without an authenticated Supabase session.")
            return@withContext false
        }
        val dekBytes = getCachedDekBytes(context)
        if (dekBytes == null || dekBytes.size != 32) {
            Log.w(TAG, "Cannot push policy to cloud while E2EE vault is locked.")
            return@withContext false
        }

        val targetDeviceId = pairedDeviceId?.takeIf { it.isNotEmpty() }
            ?: runCatching { resolveKeyStore(context).deviceId }.getOrDefault(savedPrefs.getDeviceId())
        val isCustomTarget = target == PushTarget.DEVICE_CUSTOM && targetDeviceId.isNotBlank()
        val targetRecordKey = if (isCustomTarget) {
            "device:$targetDeviceId"
        } else {
            "global"
        }
        val nextScope = if (isCustomTarget) "custom" else "global"

        if (mergeRemoteBeforePush) {
            when (
                val existingRemote = rest.fetchUserCloudPolicyWithStatus(
                    session = session,
                    preferredDeviceId = targetDeviceId,
                    dekBytes = dekBytes,
                    policyScope = nextScope
                )
            ) {
                is SupabaseRest.CloudPolicyFetchResult.Found -> {
                    existingRemote.payload.remove("_sync_record_version")
                    applyPolicyPayload(context, existingRemote.payload, ApplyMode.MERGE)
                }
                is SupabaseRest.CloudPolicyFetchResult.Empty -> Unit
                is SupabaseRest.CloudPolicyFetchResult.Locked,
                is SupabaseRest.CloudPolicyFetchResult.Error -> {
                    Log.w(TAG, "Aborting push because existing remote policy could not be verified before merge.")
                    return@withContext false
                }
            }
        }

        val payload = exportLocalPolicyPayload(context)
        savedPrefs.saveCachedPolicyPayload(payload.toString())
        val appliedSummary = buildAppliedSummary(payload, savedPrefs.isPinSecurityEnabled())

        return@withContext try {
            val ok = rest.pushUserCloudPolicy(
                session = session,
                deviceId = targetDeviceId,
                deviceName = deviceLabel,
                policyPayload = payload,
                dekBytes = dekBytes,
                targetRecordKey = targetRecordKey,
                appliedSummary = appliedSummary,
                appVersion = resolveAppVersionName(context)
            ).also { pushed ->
                if (pushed) {
                    if (targetDeviceId.isNotBlank()) {
                        rest.patchDeviceMetadata(
                            session = session,
                            deviceId = targetDeviceId,
                            appliedSummary = appliedSummary,
                            appVersion = resolveAppVersionName(context),
                            policyScope = nextScope,
                            clearProfileId = false
                        )
                    }
                    appPrefs.edit()
                        .putString("cloud_policy_scope", nextScope)
                        .apply()
                }
            }
            if (ok) {
                appPrefs.edit().putLong("cloud_applied_policy_version", System.currentTimeMillis()).apply()
                runCatching {
                    pushEncryptedInstalledAppInventory(context, rest, session, targetDeviceId, dekBytes)
                }
            }
            ok
        } catch (e: Exception) {
            Log.e(TAG, "Failed to push local policy to cloud", e)
            false
        }
    }

    internal fun resolveEffectivePinHash(
        pinScope: String?,
        profileMasterPinHash: String?,
        devicePinHash: String?,
        payload: JsonObject
    ): String? {
        val scopedCandidate = when (pinScope?.trim()?.lowercase(Locale.ROOT)) {
            "device" -> devicePinHash
            "shared" -> profileMasterPinHash
            else -> null
        }?.trim()

        if (!scopedCandidate.isNullOrBlank() && !com.alhaq.amnishield.utils.PasswordHasher.isPlainText(scopedCandidate)) {
            return scopedCandidate
        }

        val payloadCandidate = (payload.get("masterPinHash")?.takeIf { !it.isJsonNull }?.asString
            ?: payload.get("master_pin_hash")?.takeIf { !it.isJsonNull }?.asString)?.trim()

        return if (!payloadCandidate.isNullOrBlank() &&
            !com.alhaq.amnishield.utils.PasswordHasher.isPlainText(payloadCandidate)
        ) {
            payloadCandidate
        } else {
            null
        }
    }

    internal fun buildAppliedSummary(payload: JsonObject, pinActive: Boolean): JsonObject {
        val domainsCount = if (payload.has("blocked_domains") && payload.get("blocked_domains").isJsonArray) {
            payload.getAsJsonArray("blocked_domains").size()
        } else 0
        val appSet = mutableSetOf<String>()
        if (payload.has("blocked_apps") && payload.get("blocked_apps").isJsonArray) {
            payload.getAsJsonArray("blocked_apps").forEach { el ->
                el?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() }?.let { appSet.add(it) }
            }
        }
        if (payload.has("named_block_lists") && payload.get("named_block_lists").isJsonObject) {
            payload.getAsJsonObject("named_block_lists").entrySet().forEach { (_, listEl) ->
                if (listEl != null && listEl.isJsonArray) {
                    listEl.asJsonArray.forEach { item ->
                        item?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() }?.let { appSet.add(it) }
                    }
                }
            }
        }
        val keywordsCount = if (payload.has("blocked_keywords") && payload.get("blocked_keywords").isJsonArray) {
            payload.getAsJsonArray("blocked_keywords").size()
        } else 0
        val schedulesCount = if (payload.has("schedules") && payload.get("schedules").isJsonArray) {
            payload.getAsJsonArray("schedules").size()
        } else 0

        return JsonObject().apply {
            addProperty("domains", domainsCount)
            addProperty("apps", appSet.size)
            addProperty("keywords", keywordsCount)
            addProperty("schedules", schedulesCount)
            addProperty("pin_active", pinActive)
        }
    }

    private fun resolveAppVersionName(context: Context): String? =
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)?.versionName
        }.getOrNull()

    private fun pushEncryptedInstalledAppInventory(
        context: Context,
        rest: SupabaseRest,
        session: SupabaseRest.Session,
        deviceId: String,
        dekBytes: ByteArray
    ) {
        if (deviceId.isBlank()) return
        val appsJson = collectInstalledLaunchableAppsJson(context)
        rest.pushEncryptedAppInventory(session, deviceId, appsJson, dekBytes)
    }

    internal fun collectInstalledLaunchableAppsJson(context: Context): String {
        val entries = linkedMapOf<String, String>()
        runCatching {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            @Suppress("DEPRECATION")
            val resolved = pm.queryIntentActivities(launcherIntent, 0)
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName?.trim().orEmpty()
                if (pkg.isEmpty() || pkg == context.packageName) continue
                val label = runCatching { info.loadLabel(pm).toString().trim() }.getOrDefault(pkg)
                if (!entries.containsKey(pkg)) {
                    entries[pkg] = label.ifBlank { pkg }
                }
            }
        }
        val arr = JsonArray()
        entries.entries
            .sortedBy { it.value.lowercase(Locale.ROOT) }
            .take(400)
            .forEach { (pkg, name) ->
                arr.add(
                    JsonObject().apply {
                        addProperty("pkg", pkg)
                        addProperty("name", name)
                    }
                )
            }
        return arr.toString()
    }

    fun hasPreSyncSnapshot(context: Context): Boolean {
        return SavedPreferencesLoader(context).hasPreSyncRuleSnapshot()
    }

    fun restorePreSyncSnapshot(context: Context): Boolean {
        return SavedPreferencesLoader(context).restorePreSyncRuleSnapshot()
    }

    /**
     * Complete local session & cloud-sync teardown called by every sign-out or account-deletion
     * path across activities and fragments.
     */
    fun clearSessionOnSignOut(context: Context) {
        val appContext = runCatching { context.applicationContext }.getOrNull() ?: context
        runCatching { resolveKeyStore(appContext).clear() }
            .onFailure { Log.w(TAG, "SecureKeyStore clear failed during sign-out", it) }
        runCatching { SyncWorker.cancel(appContext) }
        runCatching { RealtimeClient.disconnectAll() }
        runCatching {
            val savedPrefs = SavedPreferencesLoader(appContext)
            savedPrefs.clearUserProfile()
            savedPrefs.setConsoleManaged(false)
            savedPrefs.setDeveloperAdmin(false)
        }
        runCatching {
            val appPrefs = appContext.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
            appPrefs.edit()
                .remove("profile_name")
                .remove("profile_email")
                .remove("profile_email_verified")
                .remove("profile_verified_email")
                .remove("last_policy_sync_timestamp")
                .remove("cloud_applied_policy_version")
                .remove("cloud_policy_scope")
                .remove("cloud_pin_scope")
                .putBoolean("is_google_signed_in", false)
                .putBoolean("is_paired_with_console", false)
                .putBoolean("is_console_managed", false)
                .remove("paired_device_id")
                .remove("paired_owner_id")
                .apply()
        }
    }

    internal fun parseScheduleRuleFromJson(obj: JsonObject, index: Int = 0): AppBlockScheduleRule? {
        return try {
            val rawId = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val safeId = rawId.ifEmpty { "cloud_sync_schedule_$index" }

            val groupId = obj.get("groupId")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: obj.get("group_id")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: "cloud_sync_group"
            val groupTitle = obj.get("groupTitle")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: obj.get("group_title")?.takeIf { !it.isJsonNull }?.asString?.trim()

            val rawTitle = obj.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val rawPackage = obj.get("packageName")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: obj.get("package_name")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: ""

            val rawBlockerTypeStr = obj.get("blockerType")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: obj.get("blocker_type")?.takeIf { !it.isJsonNull }?.asString?.trim()
            val blockerType = parseBlockerType(rawBlockerTypeStr, rawPackage)

            val targets = parseStringList(obj.get("targets"))
            val targetWebsites = parseStringList(obj.get("targetWebsites") ?: obj.get("target_websites"))
                .map { normalizeDomain(it) }
                .filter { it.isNotEmpty() }
            val targetKeywords = parseStringList(obj.get("targetKeywords") ?: obj.get("target_keywords"))
                .map { it.lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }

            val resolvedTargets = when {
                targets.isNotEmpty() -> when (blockerType) {
                    BlockerType.WEBSITE -> targets.map { normalizeDomain(it) }.filter { it.isNotEmpty() }
                    BlockerType.KEYWORD -> targets.map { it.lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
                    else -> targets
                }
                blockerType == BlockerType.WEBSITE && targetWebsites.isNotEmpty() -> targetWebsites
                blockerType == BlockerType.KEYWORD && targetKeywords.isNotEmpty() -> targetKeywords
                blockerType == BlockerType.REELS -> listOf("reel_blocker")
                blockerType == BlockerType.FOCUS_MODE -> listOf("FOCUS_MODE")
                rawPackage.isNotEmpty() -> listOf(rawPackage)
                else -> listOf("all")
            }

            val effectivePackage = when {
                rawPackage.isNotEmpty() -> rawPackage
                blockerType == BlockerType.APP -> resolvedTargets.firstOrNull() ?: "all"
                else -> blockerType.packageNameIdentifier
            }

            val ruleTypeStr = obj.get("type")?.takeIf { !it.isJsonNull }?.asString?.trim()?.uppercase(Locale.ROOT)
            val ruleType = if (ruleTypeStr == "CHEAT") {
                AppBlockScheduleRule.RuleType.CHEAT
            } else {
                AppBlockScheduleRule.RuleType.BLOCK
            }

            val selectedDays = parseSelectedDays(
                obj.get("selectedDays") ?: obj.get("selected_days") ?: obj.get("days")
            )

            val recurrenceStr = obj.get("recurrence")?.takeIf { !it.isJsonNull }?.asString?.trim()?.uppercase(Locale.ROOT)
            val recurrence = when (recurrenceStr) {
                "WEEKLY" -> AppBlockScheduleRule.Recurrence.WEEKLY
                "DAILY" -> AppBlockScheduleRule.Recurrence.DAILY
                "HOURLY" -> AppBlockScheduleRule.Recurrence.HOURLY
                "ALWAYS" -> AppBlockScheduleRule.Recurrence.ALWAYS
                else -> if (selectedDays.isNotEmpty() && selectedDays.size < 7) {
                    AppBlockScheduleRule.Recurrence.WEEKLY
                } else {
                    AppBlockScheduleRule.Recurrence.DAILY
                }
            }

            val startMinute = parseMinutesField(obj, "startMinute", "start", 0)
            val endMinute = parseMinutesField(obj, "endMinute", "end", 1439)

            val isEnabled = obj.get("isEnabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: obj.get("is_enabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: obj.get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: true

            AppBlockScheduleRule(
                id = safeId,
                groupId = groupId,
                groupTitle = groupTitle,
                title = rawTitle.ifEmpty { "Cloud Sync Schedule" },
                packageName = effectivePackage,
                blockerType = blockerType,
                targets = resolvedTargets,
                targetWebsites = if (blockerType == BlockerType.WEBSITE) resolvedTargets else targetWebsites,
                targetKeywords = if (blockerType == BlockerType.KEYWORD) resolvedTargets else targetKeywords,
                type = ruleType,
                recurrence = recurrence,
                startMinute = startMinute.coerceIn(0, 1439),
                endMinute = endMinute.coerceIn(0, 1439),
                selectedDays = if (selectedDays.isEmpty() && recurrence == AppBlockScheduleRule.Recurrence.WEEKLY) {
                    setOf(1, 2, 3, 4, 5, 6, 7)
                } else {
                    selectedDays
                },
                isEnabled = isEnabled
            ).sanitize()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse schedule rule at index $index", e)
            null
        }
    }

    internal fun parseLaunchLimitRuleFromJson(obj: JsonObject, index: Int = 0): AppLaunchLimitRule? {
        return try {
            val pkg = obj.get("packageName")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: obj.get("package_name")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: ""
            if (pkg.isEmpty()) return null

            val rawId = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val safeId = rawId.ifEmpty { "cloud_limit_${pkg}_$index" }
            val maxLaunches = obj.get("maxLaunches")?.takeIf { !it.isJsonNull }?.asInt
                ?: obj.get("max_launches")?.takeIf { !it.isJsonNull }?.asInt
                ?: 5

            val periodStr = obj.get("timePeriod")?.takeIf { !it.isJsonNull }?.asString?.trim()?.uppercase(Locale.ROOT)
                ?: obj.get("time_period")?.takeIf { !it.isJsonNull }?.asString?.trim()?.uppercase(Locale.ROOT)
            val timePeriod = when (periodStr) {
                "HOURLY" -> AppLaunchLimitRule.TimePeriod.HOURLY
                "WEEKLY" -> AppLaunchLimitRule.TimePeriod.WEEKLY
                else -> AppLaunchLimitRule.TimePeriod.DAILY
            }

            val dayOfWeekElem = obj.get("dayOfWeek")?.takeIf { !it.isJsonNull }
                ?: obj.get("day_of_week")?.takeIf { !it.isJsonNull }
            val dayOfWeek = parseDayOfWeekElement(dayOfWeekElem) ?: Calendar.MONDAY

            val isEnabled = obj.get("isEnabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: obj.get("is_enabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: obj.get("enabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: true

            AppLaunchLimitRule(
                id = safeId,
                packageName = pkg,
                maxLaunches = maxLaunches.coerceAtLeast(1),
                timePeriod = timePeriod,
                dayOfWeek = dayOfWeek.coerceIn(1, 7),
                isEnabled = isEnabled
            ).sanitize()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse launch limit rule at index $index", e)
            null
        }
    }

    internal fun parseSelectedDays(element: JsonElement?): Set<Int> {
        if (element == null || element.isJsonNull || !element.isJsonArray) return emptySet()
        val arr = element.asJsonArray
        val result = mutableSetOf<Int>()
        for (item in arr) {
            parseDayOfWeekElement(item)?.let { result.add(it) }
        }
        return result
    }

    internal fun parseDayOfWeekElement(element: JsonElement?): Int? {
        if (element == null || element.isJsonNull || !element.isJsonPrimitive) return null
        val prim = element.asJsonPrimitive
        if (prim.isNumber) {
            val n = runCatching { prim.asInt }.getOrNull() ?: return null
            return when {
                n in 1..7 -> n
                n == 0 -> Calendar.SUNDAY
                else -> null
            }
        }
        val str = prim.asString.trim().uppercase(Locale.ROOT)
        if (str.isEmpty()) return null
        str.toIntOrNull()?.let { n ->
            return when {
                n in 1..7 -> n
                n == 0 -> Calendar.SUNDAY
                else -> null
            }
        }
        return when {
            str.startsWith("SUN") || str == "SU" -> Calendar.SUNDAY
            str.startsWith("MON") || str == "MO" -> Calendar.MONDAY
            str.startsWith("TUE") || str == "TU" -> Calendar.TUESDAY
            str.startsWith("WED") || str == "WE" -> Calendar.WEDNESDAY
            str.startsWith("THU") || str == "TH" -> Calendar.THURSDAY
            str.startsWith("FRI") || str == "FR" -> Calendar.FRIDAY
            str.startsWith("SAT") || str == "SA" -> Calendar.SATURDAY
            else -> null
        }
    }

    private fun parseBlockerType(rawBlockerType: String?, rawPackageName: String?): BlockerType {
        if (!rawBlockerType.isNullOrBlank()) {
            when (rawBlockerType.trim().uppercase(Locale.ROOT)) {
                "APP", "APPS", "APPLICATION" -> return BlockerType.APP
                "WEBSITE", "WEBSITES", "DOMAIN", "DOMAINS", "WEB" -> return BlockerType.WEBSITE
                "KEYWORD", "KEYWORDS" -> return BlockerType.KEYWORD
                "REELS", "REEL", "SHORTS", "SHORT_FORM" -> return BlockerType.REELS
                "FOCUS_MODE", "FOCUS", "FOCUSMODE" -> return BlockerType.FOCUS_MODE
            }
            val byTarget = BlockerType.fromTargetTypeString(rawBlockerType)
            if (byTarget != BlockerType.APP) return byTarget
        }
        return BlockerType.fromPackageName(rawPackageName)
    }

    private fun parseMinutesField(
        obj: JsonObject,
        minuteKey: String,
        timeStrKey: String,
        defaultMinutes: Int
    ): Int {
        val snakeKey = minuteKey.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase(Locale.ROOT)
        val numElem = obj.get(minuteKey)?.takeIf { !it.isJsonNull }
            ?: obj.get(snakeKey)?.takeIf { !it.isJsonNull }
        if (numElem != null && numElem.isJsonPrimitive) {
            val prim = numElem.asJsonPrimitive
            if (prim.isNumber) {
                return runCatching { prim.asInt }.getOrDefault(defaultMinutes)
            }
            prim.asString.trim().toIntOrNull()?.let { return it }
        }
        val strElem = obj.get(timeStrKey)?.takeIf { !it.isJsonNull }
        if (strElem != null && strElem.isJsonPrimitive) {
            val timeStr = strElem.asString.trim()
            if (timeStr.contains(":")) {
                val parts = timeStr.split(":")
                val hour = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: (defaultMinutes / 60)
                val min = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: (defaultMinutes % 60)
                return (hour.coerceIn(0, 23) * 60) + min.coerceIn(0, 59)
            }
            timeStr.toIntOrNull()?.let { return it }
        }
        return defaultMinutes
    }

    private fun parseStringList(element: JsonElement?): List<String> {
        if (element == null || element.isJsonNull) return emptyList()
        if (element.isJsonArray) {
            return element.asJsonArray
                .mapNotNull { it?.takeIf { !it.isJsonNull }?.asString?.trim() }
                .filter { it.isNotEmpty() }
        }
        if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
            val single = element.asString.trim()
            return if (single.isNotEmpty()) listOf(single) else emptyList()
        }
        return emptyList()
    }

    private fun normalizeDomain(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var cleaned = raw.trim().lowercase(Locale.ROOT)
        if (cleaned.startsWith("http://")) cleaned = cleaned.removePrefix("http://")
        if (cleaned.startsWith("https://")) cleaned = cleaned.removePrefix("https://")
        if (cleaned.startsWith("www.")) cleaned = cleaned.removePrefix("www.")
        cleaned = cleaned.trimEnd('/')
        return cleaned.trim()
    }

    private fun enableFeaturesForSchedules(
        savedPrefs: SavedPreferencesLoader,
        schedules: List<AppBlockScheduleRule>
    ) {
        for (rule in schedules) {
            if (!rule.isRuleEnabled) continue
            when (rule.blockerType) {
                BlockerType.APP -> savedPrefs.setAppBlockerFeatureEnabled(true)
                BlockerType.WEBSITE -> {
                    savedPrefs.setWebsiteBlockerEnabled(true)
                    savedPrefs.setWebsiteBlockerFeatureEnabled(true)
                }
                BlockerType.KEYWORD -> {
                    savedPrefs.setKeywordBlockerEnabled(true)
                    savedPrefs.setKeywordBlockerFeatureEnabled(true)
                }
                BlockerType.REELS -> {
                    savedPrefs.setReelBlockerEnabled(true)
                    savedPrefs.setReelsBlockerFeatureEnabled(true)
                }
                BlockerType.FOCUS_MODE -> savedPrefs.setFocusModeFeatureEnabled(true)
            }
        }
    }

    private fun serializeScheduleRuleToJson(rule: AppBlockScheduleRule): JsonObject {
        val sanitized = rule.sanitize()
        return JsonObject().apply {
            addProperty("id", sanitized.id)
            addProperty("groupId", sanitized.groupId ?: "default_group")
            if (!sanitized.groupTitle.isNullOrBlank()) {
                addProperty("groupTitle", sanitized.groupTitle)
            }
            addProperty("title", sanitized.title)
            addProperty("packageName", sanitized.packageName)
            addProperty("blockerType", sanitized.blockerType.name)

            val targetsArr = JsonArray()
            sanitized.targets.forEach { targetsArr.add(it) }
            add("targets", targetsArr)

            val websitesArr = JsonArray()
            sanitized.targetWebsites.forEach { websitesArr.add(it) }
            add("targetWebsites", websitesArr)

            val keywordsArr = JsonArray()
            sanitized.targetKeywords.forEach { keywordsArr.add(it) }
            add("targetKeywords", keywordsArr)

            addProperty("type", sanitized.type.name)
            addProperty("recurrence", sanitized.recurrence.name)
            addProperty("startMinute", sanitized.startMinute)
            addProperty("endMinute", sanitized.endMinute)

            val daysArr = JsonArray()
            sanitized.selectedDays.sorted().forEach { daysArr.add(it) }
            add("selectedDays", daysArr)

            addProperty("isEnabled", sanitized.isRuleEnabled)
        }
    }

    private fun serializeLaunchLimitRuleToJson(rule: AppLaunchLimitRule): JsonObject {
        val sanitized = rule.sanitize()
        return JsonObject().apply {
            addProperty("id", sanitized.id)
            addProperty("packageName", sanitized.packageName)
            addProperty("maxLaunches", sanitized.maxLaunches)
            addProperty("timePeriod", sanitized.timePeriod.name)
            addProperty("dayOfWeek", sanitized.dayOfWeek)
            addProperty("isEnabled", sanitized.isEnabled)
        }
    }

    internal fun serializeUnifiedBlockRuleToJson(rule: UnifiedBlockRule): JsonObject {
        val sanitized = rule.sanitize().copy(
            // Strip local per-rule secret hashes/salts so custom PIN material is not leaked across devices
            rulePasswordHash = null,
            rulePasswordSalt = null
        )
        return gson.toJsonTree(sanitized).asJsonObject
    }

    internal fun parseUnifiedBlockRuleFromJson(
        obj: JsonObject,
        existingById: Map<String, UnifiedBlockRule> = emptyMap()
    ): UnifiedBlockRule? {
        return try {
            val parsed = gson.fromJson(obj, UnifiedBlockRule::class.java) ?: return null
            val existing = existingById[parsed.id]
            val merged = if (parsed.rulePasswordHash.isNullOrBlank() && existing != null) {
                parsed.copy(
                    rulePasswordHash = existing.rulePasswordHash,
                    rulePasswordSalt = existing.rulePasswordSalt
                )
            } else {
                parsed
            }
            merged.sanitize()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse UnifiedBlockRule", e)
            null
        }
    }

    internal fun serializeAlwaysOnShieldsToJson(config: AlwaysOnShieldsConfig): JsonObject {
        val sanitized = config.sanitize()
        val stripped = sanitized.copy(
            reels = sanitized.reels.copy(
                lockConfig = sanitized.reels.lockConfig.copy(customPinHash = null, customPinSalt = null)
            ),
            website = sanitized.website.copy(
                lockConfig = sanitized.website.lockConfig.copy(customPinHash = null, customPinSalt = null)
            ),
            keyword = sanitized.keyword.copy(
                lockConfig = sanitized.keyword.lockConfig.copy(customPinHash = null, customPinSalt = null)
            )
        )
        return gson.toJsonTree(stripped).asJsonObject
    }

    internal fun parseAlwaysOnShieldsFromJson(
        obj: JsonObject,
        existing: AlwaysOnShieldsConfig = AlwaysOnShieldsConfig()
    ): AlwaysOnShieldsConfig? {
        return try {
            val parsed = gson.fromJson(obj, AlwaysOnShieldsConfig::class.java) ?: return null
            val merged = parsed.copy(
                reels = parsed.reels.copy(
                    lockConfig = parsed.reels.lockConfig.copy(
                        customPinHash = parsed.reels.lockConfig.customPinHash ?: existing.reels.lockConfig.customPinHash,
                        customPinSalt = parsed.reels.lockConfig.customPinSalt ?: existing.reels.lockConfig.customPinSalt
                    )
                ),
                website = parsed.website.copy(
                    lockConfig = parsed.website.lockConfig.copy(
                        customPinHash = parsed.website.lockConfig.customPinHash ?: existing.website.lockConfig.customPinHash,
                        customPinSalt = parsed.website.lockConfig.customPinSalt ?: existing.website.lockConfig.customPinSalt
                    )
                ),
                keyword = parsed.keyword.copy(
                    lockConfig = parsed.keyword.lockConfig.copy(
                        customPinHash = parsed.keyword.lockConfig.customPinHash ?: existing.keyword.lockConfig.customPinHash,
                        customPinSalt = parsed.keyword.lockConfig.customPinSalt ?: existing.keyword.lockConfig.customPinSalt
                    )
                )
            )
            merged.sanitize()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse AlwaysOnShieldsConfig", e)
            null
        }
    }

    internal fun serializeScreenTimeLimitRuleToJson(rule: ScreenTimeLimitRule): JsonObject {
        return JsonObject().apply {
            addProperty("id", rule.id)
            addProperty("packageName", rule.packageName)
            addProperty("maxLaunches", rule.maxLaunches)
            addProperty("timePeriod", rule.timePeriod)
            addProperty("dayOfWeek", rule.dayOfWeek)
            addProperty("limitMinutes", rule.limitMinutes)
            addProperty("createdAt", rule.createdAt)
            addProperty("isEnabled", rule.isEnabled)
            addProperty("authType", rule.authType.name)
        }
    }

    internal fun parseScreenTimeLimitRuleFromJson(obj: JsonObject, index: Int = 0): ScreenTimeLimitRule? {
        return try {
            val pkg = obj.get("packageName")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: obj.get("package_name")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?: ""
            if (pkg.isEmpty()) return null
            val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "cloud_st_${pkg}_$index"
            val maxLaunches = obj.get("maxLaunches")?.takeIf { !it.isJsonNull }?.asInt
                ?: obj.get("max_launches")?.takeIf { !it.isJsonNull }?.asInt
                ?: 0
            val limitMinutes = obj.get("limitMinutes")?.takeIf { !it.isJsonNull }?.asInt
                ?: obj.get("limit_minutes")?.takeIf { !it.isJsonNull }?.asInt
                ?: 0
            val timePeriod = (obj.get("timePeriod")?.takeIf { !it.isJsonNull }?.asString
                ?: obj.get("time_period")?.takeIf { !it.isJsonNull }?.asString
                ?: "DAILY").trim().uppercase(Locale.ROOT)
            val dayOfWeek = obj.get("dayOfWeek")?.takeIf { !it.isJsonNull }?.asInt
                ?: obj.get("day_of_week")?.takeIf { !it.isJsonNull }?.asInt
                ?: 0
            val isEnabled = obj.get("isEnabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: obj.get("is_enabled")?.takeIf { !it.isJsonNull }?.asBoolean
                ?: true
            val createdAt = obj.get("createdAt")?.takeIf { !it.isJsonNull }?.asLong
                ?: obj.get("created_at")?.takeIf { !it.isJsonNull }?.asLong
                ?: System.currentTimeMillis()
            val authStr = obj.get("authType")?.takeIf { !it.isJsonNull }?.asString?.trim()
            val authType = runCatching { if (authStr != null) AuthType.valueOf(authStr) else AuthType.NONE }
                .getOrDefault(AuthType.NONE)

            ScreenTimeLimitRule(
                id = id,
                packageName = pkg,
                maxLaunches = maxLaunches.coerceAtLeast(0),
                timePeriod = timePeriod,
                dayOfWeek = dayOfWeek.coerceIn(0, 7),
                limitMinutes = limitMinutes.coerceAtLeast(0),
                createdAt = createdAt,
                isEnabled = isEnabled,
                authType = authType
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse ScreenTimeLimitRule at index $index", e)
            null
        }
    }

    internal fun resolveKeyStore(context: Context): SecureKeyStore {
        return keyStoreProviderForTesting?.invoke(context) ?: SecureKeyStore(context)
    }

    internal fun getCachedDekBytes(context: Context): ByteArray? {
        return runCatching {
            val dekB64 = resolveKeyStore(context).dekB64 ?: return@runCatching null
            val bytes = SyncCryptoEngine.decodeBase64(dekB64)
            bytes.takeIf { it.size == 32 }
        }.getOrNull()
    }

    /**
     * Initializes or unlocks the user's zero-knowledge E2EE vault (`public.vault`) using
     * PBKDF2-HMAC-SHA256 (600,000 iterations) and AES-256-GCM DEK wrapping, caching the
     * unwrapped 32-byte DEK in Android Keystore-backed [SecureKeyStore].
     */
    suspend fun initializeOrUnlockVault(
        context: Context,
        passphrase: String,
        sessionOverride: SupabaseRest.Session? = null,
        rest: SupabaseRest = SupabaseRest()
    ): Boolean = withContext(Dispatchers.IO) {
        if (passphrase.isBlank()) return@withContext false
        val session = sessionOverride ?: resolveActiveSession(context, rest) ?: return@withContext false
        return@withContext try {
            val keys = resolveKeyStore(context)
            val existingVault = rest.getVault(session)
            val dek = if (existingVault != null) {
                val salt = SyncCryptoEngine.decodeBase64(existingVault.saltB64)
                val kek = SyncCryptoEngine.deriveKek(passphrase, salt, existingVault.kdfIterations)
                SyncCryptoEngine.unwrapDek(existingVault.wrappedB64, kek, session.userId)
            } else {
                val salt = SyncCryptoEngine.generateSalt()
                val newDek = SyncCryptoEngine.generateDek()
                val iterations = SyncCryptoEngine.DEFAULT_KDF_ITERATIONS
                val kek = SyncCryptoEngine.deriveKek(passphrase, salt, iterations)
                val wrapped = SyncCryptoEngine.wrapDek(newDek, kek, session.userId)
                rest.insertVault(
                    session = session,
                    saltB64 = SyncCryptoEngine.encodeBase64(salt),
                    wrappedB64 = wrapped,
                    kdfIterations = iterations
                )
                newDek
            }
            keys.dekB64 = SyncCryptoEngine.encodeBase64(dek)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize or unlock E2EE vault", e)
            false
        }
    }

    internal suspend fun resolveActiveSession(
        context: Context,
        rest: SupabaseRest = SupabaseRest()
    ): SupabaseRest.Session? = sessionRefreshMutex.withLock {
        try {
            val keys = resolveKeyStore(context)
            val accessToken = keys.accessToken
            val refreshToken = keys.refreshToken
            val expiresAt = keys.expiresAt
            val savedPrefs = SavedPreferencesLoader(context)
            val storedUserId = keys.userId?.takeIf { it.isNotBlank() } ?: savedPrefs.getUserId().orEmpty()
            val storedEmail = keys.userEmail?.takeIf { it.isNotBlank() } ?: savedPrefs.getUserEmail()

            if (accessToken.isNullOrBlank() && refreshToken.isNullOrBlank()) {
                return@withLock null
            }

            val nowMs = clockProviderForTesting?.invoke() ?: System.currentTimeMillis()
            val needsRefresh = accessToken.isNullOrBlank() ||
                expiresAt <= 0L ||
                nowMs >= (expiresAt - TOKEN_REFRESH_LEAD_TIME_MS)

            if (!needsRefresh && storedUserId.isNotBlank()) {
                return@withLock SupabaseRest.Session(
                    accessToken = accessToken,
                    refreshToken = refreshToken.orEmpty(),
                    userId = storedUserId,
                    email = storedEmail,
                    expiresAt = expiresAt
                )
            }

            if (refreshToken.isNullOrBlank()) {
                return@withLock if (!accessToken.isNullOrBlank() && storedUserId.isNotBlank() && nowMs < expiresAt) {
                    SupabaseRest.Session(
                        accessToken = accessToken,
                        refreshToken = "",
                        userId = storedUserId,
                        email = storedEmail,
                        expiresAt = expiresAt
                    )
                } else {
                    null
                }
            }

            try {
                val refreshed = sessionRefresherForTesting?.invoke(refreshToken) ?: rest.refresh(refreshToken)
                keys.saveSession(refreshed)
                refreshed
            } catch (e: Exception) {
                Log.w(TAG, "Session token refresh failed", e)
                if (!accessToken.isNullOrBlank() && storedUserId.isNotBlank() && (expiresAt <= 0L || nowMs < expiresAt)) {
                    SupabaseRest.Session(
                        accessToken = accessToken,
                        refreshToken = refreshToken,
                        userId = storedUserId,
                        email = storedEmail,
                        expiresAt = expiresAt
                    )
                } else {
                    null
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to resolve active session", t)
            null
        }
    }

    private fun sendRefreshBroadcast(context: Context, action: String) {
        broadcastListenerForTesting?.invoke(action)
        runCatching {
            val pkg = runCatching { context.packageName }.getOrNull()
            val intent = Intent(action)
            if (!pkg.isNullOrBlank()) {
                intent.setPackage(pkg)
            }
            context.sendBroadcast(intent)
        }
    }

    private fun sendHeartbeat(
        context: Context,
        deviceId: String,
        accessToken: String? = null,
        baseUrl: String = SupabaseRest.BASE_URL
    ) {
        val bearer = accessToken?.takeIf { it.isNotBlank() } ?: return
        if (deviceId.isBlank()) return
        try {
            val nowIso = java.time.Instant.now().toString()
            val updateObj = JsonObject().apply {
                addProperty("last_heartbeat", nowIso)
                addProperty("last_seen", nowIso)
                addProperty("is_online", true)
                addProperty("platform", "android")
            }

            val encodedId = URLEncoder.encode(deviceId, "UTF-8")
            val patchReq = Request.Builder()
                .url("$baseUrl/rest/v1/devices?id=eq.$encodedId")
                .header("apikey", SupabaseRest.ANON_KEY)
                .header("Authorization", "Bearer $bearer")
                .header("Content-Type", "application/json")
                .patch(updateObj.toString().toRequestBody(jsonType))
                .build()

            client.newCall(patchReq).execute().close()
        } catch (e: Exception) {
            Log.e(TAG, "Heartbeat failed", e)
        }
    }
}
