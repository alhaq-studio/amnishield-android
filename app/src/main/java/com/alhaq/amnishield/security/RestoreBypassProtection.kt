package com.alhaq.amnishield.security

import android.content.Context
import android.os.SystemClock
import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.OverrideChallengeValidator
import com.alhaq.amnishield.data.blockers.PauseOptionType
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.ShieldType
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.utils.SavedPreferencesLoader

/**
 * Individual bypass protection challenge that must be satisfied before restoring or importing
 * backup data when anti-bypass protections are active on the device.
 */
sealed class BypassProtectionChallenge {
    abstract val sourceLabel: String

    data class GlobalPin(
        val storedHash: String,
        override val sourceLabel: String
    ) : BypassProtectionChallenge()

    data class CustomPin(
        val hash: String,
        val salt: String,
        override val sourceLabel: String
    ) : BypassProtectionChallenge()

    data class QrCode(
        val expectedValue: String,
        override val sourceLabel: String
    ) : BypassProtectionChallenge()

    data class NfcTag(
        val expectedTagHex: String,
        override val sourceLabel: String
    ) : BypassProtectionChallenge()

    data class TypeOverText(
        val passage: String,
        override val sourceLabel: String
    ) : BypassProtectionChallenge()

    data class Delay(
        val delaySeconds: Int,
        override val sourceLabel: String
    ) : BypassProtectionChallenge()
}

/**
 * Resolves all active bypass protection challenges across Global Anti-Bypass PIN,
 * Always-On Shields (PIN / Custom PIN / QR / Pause Delay), and active Unified Block Rules
 * (Rule PIN / QR / NFC Tag / Type-Over-Text / Delay / Strict Mode) so importing a backup
 * cannot be used to silently bypass active locks.
 *
 * Pro expiry safety: always evaluates active Custom PIN, QR Code, and NFC Tag locks
 * regardless of current Pro status so users are never trapped or silently unprotected.
 */
object RestoreBypassProtectionResolver {

    fun resolveRequiredChallenges(
        context: Context,
        includePerRuleDelays: Boolean = true
    ): List<BypassProtectionChallenge> {
        val appContext = context.applicationContext ?: context
        val authResolver = AuthResolver.getInstance(appContext)
        val loader = SavedPreferencesLoader(appContext)

        val globalPinHash = authResolver.getGlobalPinHash()
        val hasAntiUninstall = appContext
            .getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE)
            .getBoolean("is_anti_uninstall_on", false)
        val isPinSecurityEnabled = loader.isPinSecurityEnabled() ||
            loader.isBypassPinLockEnabled() ||
            hasAntiUninstall

        val alwaysOnConfig = loader.loadAlwaysOnShieldsConfig()
        val unifiedRules = loader.loadUnifiedBlockRules()
        val nowElapsed = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        val nowWall = System.currentTimeMillis()

        return resolveFromSnapshot(
            globalPinHash = globalPinHash,
            isGlobalPinEnforcementEnabled = isPinSecurityEnabled,
            alwaysOnConfig = alwaysOnConfig,
            unifiedRules = unifiedRules,
            nowElapsedRealtime = nowElapsed,
            nowWallClockMillis = nowWall,
            includePerRuleDelays = includePerRuleDelays
        )
    }

    /**
     * Pure deterministic resolver for unit testing and runtime enforcement.
     */
    fun resolveFromSnapshot(
        globalPinHash: String?,
        isGlobalPinEnforcementEnabled: Boolean,
        alwaysOnConfig: AlwaysOnShieldsConfig,
        unifiedRules: List<UnifiedBlockRule>,
        nowElapsedRealtime: Long = 0L,
        nowWallClockMillis: Long = System.currentTimeMillis(),
        includePerRuleDelays: Boolean = true
    ): List<BypassProtectionChallenge> {
        val challenges = mutableListOf<BypassProtectionChallenge>()
        var requiresGlobalPin = false
        val globalPinSources = mutableListOf<String>()

        val seenCustomPins = mutableSetOf<String>()
        val seenQrValues = mutableSetOf<String>()
        val seenNfcTags = mutableSetOf<String>()
        val seenPassages = mutableSetOf<String>()
        var maxDelaySeconds = 0
        var maxDelaySource = "Active protection"

        val hasGlobalPin = !globalPinHash.isNullOrBlank()

        // 1. Global / Anti-Uninstall / Bypass PIN protection
        if (hasGlobalPin && isGlobalPinEnforcementEnabled) {
            requiresGlobalPin = true
            globalPinSources.add("Global Anti-Bypass PIN")
        }

        // 2. Always-On Shields active locks
        val sanitizedAlwaysOn = alwaysOnConfig.sanitize()
        val shieldEntries: List<Pair<ShieldType, Pair<Boolean, ShieldLockConfig>>> = listOf(
            ShieldType.REELS to (sanitizedAlwaysOn.reels.enabled to sanitizedAlwaysOn.reels.lockConfig),
            ShieldType.WEBSITE to (sanitizedAlwaysOn.website.enabled to sanitizedAlwaysOn.website.lockConfig),
            ShieldType.KEYWORD to (sanitizedAlwaysOn.keyword.enabled to sanitizedAlwaysOn.keyword.lockConfig)
        )

        shieldEntries.forEach { (type, pair) ->
            val (enabled, lockConfig) = pair
            if (!enabled) return@forEach
            val cleanLock = lockConfig.sanitize()
            when (cleanLock.mode) {
                ShieldLockMode.NONE -> Unit
                ShieldLockMode.INHERIT_GLOBAL_PIN -> {
                    if (hasGlobalPin) {
                        requiresGlobalPin = true
                        globalPinSources.add(type.pillLabel)
                    }
                }
                ShieldLockMode.CUSTOM_PIN -> {
                    val hash = cleanLock.customPinHash
                    val salt = cleanLock.customPinSalt
                    if (!hash.isNullOrBlank() && !salt.isNullOrBlank()) {
                        val key = "$hash:$salt"
                        if (seenCustomPins.add(key)) {
                            challenges.add(
                                BypassProtectionChallenge.CustomPin(
                                    hash = hash,
                                    salt = salt,
                                    sourceLabel = "${type.pillLabel} Custom PIN"
                                )
                            )
                        }
                    }
                }
                ShieldLockMode.QR_CODE -> {
                    val qr = cleanLock.registeredQrValue
                    if (!qr.isNullOrBlank() && seenQrValues.add(qr)) {
                        challenges.add(
                            BypassProtectionChallenge.QrCode(
                                expectedValue = qr,
                                sourceLabel = "${type.pillLabel} QR Lock"
                            )
                        )
                    }
                }
                ShieldLockMode.PAUSE_DELAY -> {
                    if (includePerRuleDelays) {
                        val secs = cleanLock.delaySeconds.coerceIn(5, 300)
                        if (secs > maxDelaySeconds) {
                            maxDelaySeconds = secs
                            maxDelaySource = "${type.pillLabel} Pause Delay"
                        }
                    }
                }
            }
        }

        // 3. Active Unified Block Rules (Auth PIN + Pause Override Challenges)
        val activeRules = unifiedRules
            .map { it.sanitize() }
            .filter { rule ->
                rule.status != BlockRuleStatus.ARCHIVED &&
                    rule.isEffectivelyActive(nowElapsedRealtime, nowWallClockMillis)
            }

        var hasStrictRule = false
        var strictRuleName = "Strict Block Rule"

        activeRules.forEach { rule ->
            // Rule-level PIN protection
            when (rule.authType) {
                AuthType.NONE -> Unit
                AuthType.GLOBAL_PIN -> {
                    if (hasGlobalPin) {
                        requiresGlobalPin = true
                        globalPinSources.add(rule.name)
                    }
                }
                AuthType.RULE_PIN -> {
                    val hash = rule.rulePasswordHash
                    val salt = rule.rulePasswordSalt
                    if (!hash.isNullOrBlank() && !salt.isNullOrBlank()) {
                        val key = "$hash:$salt"
                        if (seenCustomPins.add(key)) {
                            challenges.add(
                                BypassProtectionChallenge.CustomPin(
                                    hash = hash,
                                    salt = salt,
                                    sourceLabel = "${rule.name} PIN"
                                )
                            )
                        }
                    } else if (!hash.isNullOrBlank() && seenCustomPins.add(hash)) {
                        challenges.add(
                            BypassProtectionChallenge.GlobalPin(
                                storedHash = hash,
                                sourceLabel = "${rule.name} PIN"
                            )
                        )
                    }
                }
            }

            // Pause / Override friction type
            val pause = rule.pauseOption
            when (pause.type) {
                PauseOptionType.SCAN_QR_OR_BARCODE -> {
                    val code = pause.registeredCodeValue.trim()
                    if (code.isNotEmpty() && seenQrValues.add(code)) {
                        challenges.add(
                            BypassProtectionChallenge.QrCode(
                                expectedValue = code,
                                sourceLabel = "${rule.name} QR / Barcode"
                            )
                        )
                    }
                }
                PauseOptionType.SCAN_NFC_TAG -> {
                    val tagHex = OverrideChallengeValidator.sanitizeNfcTagIdHex(pause.registeredTagIdHex)
                    if (seenNfcTags.add(tagHex)) {
                        challenges.add(
                            BypassProtectionChallenge.NfcTag(
                                expectedTagHex = tagHex,
                                sourceLabel = "${rule.name} NFC Tag"
                            )
                        )
                    }
                }
                PauseOptionType.TYPE_OVER_TEXT -> {
                    val passage = OverrideChallengeValidator.normalizeOverrideText(pause.customOrRandomText)
                    if (passage.length >= OverrideChallengeValidator.MIN_PASSAGE_LENGTH && seenPassages.add(passage)) {
                        challenges.add(
                            BypassProtectionChallenge.TypeOverText(
                                passage = passage,
                                sourceLabel = "${rule.name} Type-Over Check"
                            )
                        )
                    }
                }
                PauseOptionType.STRICT_NO_PAUSING -> {
                    hasStrictRule = true
                    strictRuleName = rule.name
                    if (hasGlobalPin) {
                        requiresGlobalPin = true
                        globalPinSources.add(rule.name)
                    }
                }
                PauseOptionType.DELAY -> {
                    if (includePerRuleDelays) {
                        val secs = pause.delaySeconds.coerceIn(3, 3600)
                        if (secs > maxDelaySeconds) {
                            maxDelaySeconds = secs
                            maxDelaySource = "${rule.name} Delay"
                        }
                    }
                }
            }
        }

        // Order strongest first: Global PIN -> Custom PINs -> NFC -> QR -> TypeOver -> Delay
        val ordered = mutableListOf<BypassProtectionChallenge>()
        if (requiresGlobalPin && !globalPinHash.isNullOrBlank()) {
            ordered.add(
                BypassProtectionChallenge.GlobalPin(
                    storedHash = globalPinHash,
                    sourceLabel = globalPinSources.distinct().take(2).joinToString(" & ")
                )
            )
        }

        ordered.addAll(challenges.filterIsInstance<BypassProtectionChallenge.GlobalPin>())
        ordered.addAll(challenges.filterIsInstance<BypassProtectionChallenge.CustomPin>())
        ordered.addAll(challenges.filterIsInstance<BypassProtectionChallenge.NfcTag>())
        ordered.addAll(challenges.filterIsInstance<BypassProtectionChallenge.QrCode>())
        ordered.addAll(challenges.filterIsInstance<BypassProtectionChallenge.TypeOverText>())

        val hasStrongCredential = ordered.any {
            it is BypassProtectionChallenge.GlobalPin ||
                it is BypassProtectionChallenge.CustomPin ||
                it is BypassProtectionChallenge.NfcTag ||
                it is BypassProtectionChallenge.QrCode ||
                it is BypassProtectionChallenge.TypeOverText
        }

        // Strict rules with no PIN/NFC/QR/TypeOver require BOTH a Type-Over confirmation AND a >=30s delay
        if (hasStrictRule && !hasStrongCredential) {
            ordered.add(
                BypassProtectionChallenge.TypeOverText(
                    passage = "I confirm importing a backup will replace my strict rules",
                    sourceLabel = "$strictRuleName Strict Guard"
                )
            )
        }

        val effectiveDelaySecs = if (hasStrictRule && !hasStrongCredential) {
            maxOf(maxDelaySeconds, 30)
        } else {
            maxDelaySeconds
        }
        val effectiveDelaySource = if (hasStrictRule && !hasStrongCredential && maxDelaySeconds < 30) {
            "$strictRuleName Strict Guard"
        } else {
            maxDelaySource
        }

        if (effectiveDelaySecs > 0) {
            ordered.add(
                BypassProtectionChallenge.Delay(
                    delaySeconds = effectiveDelaySecs,
                    sourceLabel = effectiveDelaySource
                )
            )
        }

        return ordered
    }
}
