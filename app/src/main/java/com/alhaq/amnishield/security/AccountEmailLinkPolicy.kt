package com.alhaq.amnishield.security

import android.content.Context
import com.alhaq.amnishield.data.sync.SecureKeyStore
import com.alhaq.amnishield.utils.SavedPreferencesLoader

/**
 * Pure policy helpers for:
 * 1) Enforcing email consistency when linking a Google Account to an existing email-authenticated profile.
 * 2) Resolving Global Anti-Bypass Protection challenges before destructive cloud/sync actions.
 */
object AccountEmailLinkPolicy {

    sealed class GoogleLinkDecision {
        data object Allowed : GoogleLinkDecision()
        data class MismatchBlocked(
            val existingEmail: String,
            val googleEmail: String,
            val guidanceMessage: String
        ) : GoogleLinkDecision()
    }

    /**
     * Evaluates whether a newly selected Google Account email may be linked to this profile.
     *
     * Rules:
     * - If the user is NOT currently signed in with an email account (no active session email and no
     *   verified profile email), linking any Google account is allowed.
     * - If the user IS already signed in / verified with [existingEmail], the selected Google account
     *   MUST match [existingEmail] (case-insensitive). Otherwise linking is blocked with clear
     *   instructions to either sign out of the existing account or change the recovery email first.
     */
    fun evaluateGoogleLink(
        existingEmail: String?,
        hasExistingEmailAccount: Boolean,
        googleEmail: String?
    ): GoogleLinkDecision {
        val cleanExisting = existingEmail?.trim()?.lowercase().orEmpty()
        val cleanGoogle = googleEmail?.trim()?.lowercase().orEmpty()

        if (!hasExistingEmailAccount || cleanExisting.isBlank() || cleanGoogle.isBlank()) {
            return GoogleLinkDecision.Allowed
        }

        if (cleanExisting == cleanGoogle) {
            return GoogleLinkDecision.Allowed
        }

        return GoogleLinkDecision.MismatchBlocked(
            existingEmail = cleanExisting,
            googleEmail = cleanGoogle,
            guidanceMessage = "You are currently signed in with $cleanExisting, but selected Google account $cleanGoogle. " +
                "Please link the same email address, or sign out / update your recovery email to $cleanGoogle first."
        )
    }

    /**
     * Convenience wrapper resolving the active cloud/verified email from [SecureKeyStore] and [SavedPreferencesLoader].
     */
    fun evaluateGoogleLinkForContext(
        context: Context,
        googleEmail: String?
    ): GoogleLinkDecision {
        val appContext = context.applicationContext ?: context
        val loader = SavedPreferencesLoader(appContext)
        val keyStore = runCatching { SecureKeyStore(appContext) }.getOrNull()

        val sessionEmail = keyStore?.userEmail?.takeIf { it.isNotBlank() }
        val hasActiveCloudSession = !keyStore?.accessToken.isNullOrBlank() || !keyStore?.refreshToken.isNullOrBlank()
        val verifiedProfileEmail = loader.getProfileEmail().takeIf { it.isNotBlank() && loader.isProfileEmailVerified(it) }

        val existingEmail = sessionEmail ?: verifiedProfileEmail
        val hasExistingEmailAccount = (hasActiveCloudSession && !existingEmail.isNullOrBlank()) ||
            !verifiedProfileEmail.isNullOrBlank()

        return evaluateGoogleLink(
            existingEmail = existingEmail,
            hasExistingEmailAccount = hasExistingEmailAccount,
            googleEmail = googleEmail
        )
    }

    /**
     * Resolves Global Anti-Bypass Protection challenges (Global Master PIN, Anti-Uninstall PIN,
     * Always-On Shield locks, and active Unified Rule locks) required before executing
     * destructive or override-capable cloud sync actions (Pull / Force Apply, Push, Restore
     * Pre-Sync Snapshot, Unlink, Mode downgrade, or Account Deletion).
     *
     * App Lock is intentionally decoupled so enabling app launch lock does not trigger
     * Global Anti-Bypass sync/vault challenges on its own.
     */
    fun resolveGlobalSyncChallenges(context: Context): List<BypassProtectionChallenge> {
        val appContext = context.applicationContext ?: context
        val baseChallenges = RestoreBypassProtectionResolver.resolveRequiredChallenges(
            context = appContext,
            includePerRuleDelays = false
        )
        if (baseChallenges.any { it is BypassProtectionChallenge.GlobalPin }) {
            return baseChallenges
        }

        // Also enforce Global PIN when PIN Security or Bypass PIN Lock has a configured Master PIN
        val loader = SavedPreferencesLoader(appContext)
        val authResolver = AuthResolver.getInstance(appContext)
        val globalPinHash = authResolver.getGlobalPinHash()
        val hasAnyGlobalPinLock = !globalPinHash.isNullOrBlank() && (
            loader.isPinSecurityEnabled() ||
                loader.isBypassPinLockEnabled()
            )
        if (!hasAnyGlobalPinLock) {
            return baseChallenges
        }

        val pinChallenge = BypassProtectionChallenge.GlobalPin(
            storedHash = globalPinHash,
            sourceLabel = "Global Anti-Bypass PIN"
        )
        return listOf(pinChallenge) + baseChallenges
    }
}
