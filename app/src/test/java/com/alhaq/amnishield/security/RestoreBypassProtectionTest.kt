package com.alhaq.amnishield.security

import com.alhaq.amnishield.data.blockers.AlwaysOnShieldsConfig
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.KeywordGuardConfig
import com.alhaq.amnishield.data.blockers.PauseOptionConfig
import com.alhaq.amnishield.data.blockers.PauseOptionType
import com.alhaq.amnishield.data.blockers.ReelsGuardConfig
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.data.blockers.WebsiteGuardConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreBypassProtectionTest {

    @Test
    fun resolveFromSnapshot_returnsEmptyWhenNoProtectionsActive() {
        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = null,
            isGlobalPinEnforcementEnabled = false,
            alwaysOnConfig = AlwaysOnShieldsConfig(),
            unifiedRules = emptyList()
        )
        assertTrue(challenges.isEmpty())
    }

    @Test
    fun resolveFromSnapshot_enforcesGlobalPinWhenSecurityFlagEnabled() {
        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = "pbkdf2:v1:salt:hash",
            isGlobalPinEnforcementEnabled = true,
            alwaysOnConfig = AlwaysOnShieldsConfig(),
            unifiedRules = emptyList()
        )
        assertEquals(1, challenges.size)
        val challenge = challenges.first() as BypassProtectionChallenge.GlobalPin
        assertEquals("pbkdf2:v1:salt:hash", challenge.storedHash)
        assertTrue(challenge.sourceLabel.contains("Global Anti-Bypass PIN"))
    }

    @Test
    fun resolveFromSnapshot_enforcesAlwaysOnShieldLocksAndIgnoresDisabledShields() {
        val config = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.CUSTOM_PIN,
                    customPinHash = "hashA",
                    customPinSalt = "saltA"
                )
            ),
            website = WebsiteGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.QR_CODE,
                    registeredQrValue = "AMNI-QR-123"
                )
            ),
            keyword = KeywordGuardConfig(
                enabled = false, // Disabled shield must NOT enforce a lock
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.PAUSE_DELAY,
                    delaySeconds = 120
                )
            )
        )

        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = null,
            isGlobalPinEnforcementEnabled = false,
            alwaysOnConfig = config,
            unifiedRules = emptyList()
        )

        assertEquals(2, challenges.size)
        assertTrue(challenges[0] is BypassProtectionChallenge.CustomPin)
        assertTrue(challenges[1] is BypassProtectionChallenge.QrCode)
        assertEquals("AMNI-QR-123", (challenges[1] as BypassProtectionChallenge.QrCode).expectedValue)
    }

    @Test
    fun resolveFromSnapshot_enforcesUnifiedRuleNfcQrPinAndTypeOverTextInStrongestOrder() {
        val nfcRule = UnifiedBlockRule(
            id = "rule_nfc",
            name = "Deep Focus",
            status = BlockRuleStatus.ACTIVE,
            authType = AuthType.RULE_PIN,
            rulePasswordHash = "ruleHash",
            rulePasswordSalt = "ruleSalt",
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.SCAN_NFC_TAG,
                registeredTagIdHex = "04:aa:bb:cc"
            )
        )
        val qrAndTypeRule = UnifiedBlockRule(
            id = "rule_type",
            name = "Evening Wind Down",
            status = BlockRuleStatus.ACTIVE,
            authType = AuthType.GLOBAL_PIN,
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.TYPE_OVER_TEXT,
                customOrRandomText = "I choose discipline over distraction"
            )
        )
        val archivedRule = UnifiedBlockRule(
            id = "rule_archived",
            name = "Old Rule",
            status = BlockRuleStatus.ARCHIVED,
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.SCAN_QR_OR_BARCODE,
                registeredCodeValue = "SHOULD-BE-IGNORED"
            )
        )

        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = "globalHash",
            isGlobalPinEnforcementEnabled = false,
            alwaysOnConfig = AlwaysOnShieldsConfig(
                website = WebsiteGuardConfig(
                    enabled = true,
                    lockConfig = ShieldLockConfig(
                        mode = ShieldLockMode.QR_CODE,
                        registeredQrValue = "SHIELD-QR"
                    )
                )
            ),
            unifiedRules = listOf(nfcRule, qrAndTypeRule, archivedRule)
        )

        // Expected order: GlobalPin -> CustomPin -> NfcTag -> QrCode -> TypeOverText
        assertEquals(5, challenges.size)
        assertTrue(challenges[0] is BypassProtectionChallenge.GlobalPin)
        assertTrue(challenges[1] is BypassProtectionChallenge.CustomPin)
        assertTrue(challenges[2] is BypassProtectionChallenge.NfcTag)
        assertEquals("04AABBCC", (challenges[2] as BypassProtectionChallenge.NfcTag).expectedTagHex)
        assertTrue(challenges[3] is BypassProtectionChallenge.QrCode)
        assertEquals("SHIELD-QR", (challenges[3] as BypassProtectionChallenge.QrCode).expectedValue)
        assertTrue(challenges[4] is BypassProtectionChallenge.TypeOverText)
        assertEquals(
            "I choose discipline over distraction",
            (challenges[4] as BypassProtectionChallenge.TypeOverText).passage
        )
    }

    @Test
    fun resolveFromSnapshot_strictRuleRequiresTypeOverAndDelayWhenNoPinQrOrNfcExists() {
        val strictRule = UnifiedBlockRule(
            id = "strict_1",
            name = "Exam Mode",
            status = BlockRuleStatus.ACTIVE,
            authType = AuthType.NONE,
            pauseOption = PauseOptionConfig(type = PauseOptionType.STRICT_NO_PAUSING)
        )

        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = null,
            isGlobalPinEnforcementEnabled = false,
            alwaysOnConfig = AlwaysOnShieldsConfig(),
            unifiedRules = listOf(strictRule)
        )

        assertEquals(2, challenges.size)
        val typeOver = challenges[0] as BypassProtectionChallenge.TypeOverText
        assertTrue(typeOver.sourceLabel.contains("Exam Mode"))
        assertTrue(typeOver.passage.isNotBlank())
        val delay = challenges[1] as BypassProtectionChallenge.Delay
        assertEquals(30, delay.delaySeconds)
        assertTrue(delay.sourceLabel.contains("Exam Mode"))
    }

    @Test
    fun resolveFromSnapshot_enforcesDelayAlongsideGlobalPinAndQrCode() {
        val config = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.PAUSE_DELAY,
                    delaySeconds = 45
                )
            ),
            website = WebsiteGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.QR_CODE,
                    registeredQrValue = "SHIELD-QR-99"
                )
            )
        )

        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = "globalHash",
            isGlobalPinEnforcementEnabled = true,
            alwaysOnConfig = config,
            unifiedRules = emptyList()
        )

        assertEquals(3, challenges.size)
        assertTrue(challenges[0] is BypassProtectionChallenge.GlobalPin)
        assertTrue(challenges[1] is BypassProtectionChallenge.QrCode)
        val delay = challenges[2] as BypassProtectionChallenge.Delay
        assertEquals(45, delay.delaySeconds)
    }

    @Test
    fun resolveFromSnapshot_deduplicatesIdenticalQrAndPinAcrossShieldsAndRules() {
        val config = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.QR_CODE,
                    registeredQrValue = "SHARED-QR"
                )
            ),
            website = WebsiteGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.INHERIT_GLOBAL_PIN
                )
            )
        )
        val qrRule = UnifiedBlockRule(
            id = "rule_qr",
            name = "Social Block",
            status = BlockRuleStatus.ACTIVE,
            authType = AuthType.GLOBAL_PIN,
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.SCAN_QR_OR_BARCODE,
                registeredCodeValue = "SHARED-QR"
            )
        )

        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = "masterHash",
            isGlobalPinEnforcementEnabled = true,
            alwaysOnConfig = config,
            unifiedRules = listOf(qrRule)
        )

        assertEquals(2, challenges.size)
        assertTrue(challenges[0] is BypassProtectionChallenge.GlobalPin)
        assertTrue(challenges[1] is BypassProtectionChallenge.QrCode)
    }

    @Test
    fun resolveFromSnapshot_excludesPerRuleDelaysWhenFlagIsFalse() {
        val config = AlwaysOnShieldsConfig(
            reels = ReelsGuardConfig(
                enabled = true,
                lockConfig = ShieldLockConfig(
                    mode = ShieldLockMode.PAUSE_DELAY,
                    delaySeconds = 60
                )
            )
        )
        val delayRule = UnifiedBlockRule(
            id = "rule_delay",
            name = "News Delay",
            status = BlockRuleStatus.ACTIVE,
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.DELAY,
                delaySeconds = 120
            )
        )
        val qrRule = UnifiedBlockRule(
            id = "rule_qr",
            name = "Social QR",
            status = BlockRuleStatus.ACTIVE,
            pauseOption = PauseOptionConfig(
                type = PauseOptionType.SCAN_QR_OR_BARCODE,
                registeredCodeValue = "QR-SYNC-GUARD"
            )
        )

        val challenges = RestoreBypassProtectionResolver.resolveFromSnapshot(
            globalPinHash = "masterHash",
            isGlobalPinEnforcementEnabled = true,
            alwaysOnConfig = config,
            unifiedRules = listOf(delayRule, qrRule),
            includePerRuleDelays = false
        )

        assertTrue(challenges.any { it is BypassProtectionChallenge.GlobalPin })
        assertTrue(challenges.any { it is BypassProtectionChallenge.QrCode })
        assertTrue(challenges.none { it is BypassProtectionChallenge.Delay })
    }
}
