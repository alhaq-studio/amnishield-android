package com.alhaq.amnishield.premium

import android.content.Context
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.utils.SavedPreferencesLoader

class PremiumManager internal constructor(
    private val preferencesLoader: SavedPreferencesLoader,
    private val licenseVerifier: (String) -> LicensePayload? = LicenseValidator::verifyLicense
) {
    constructor(context: Context) : this(SavedPreferencesLoader(context.applicationContext))

    enum class UserType {
        FREE,
        COMPASSIONATE,
        FOUNDER,
        PREMIUM
    }

    /**
     * Check if user has premium or special access
     */
    fun isPremium(): Boolean {
        val hasLocalPremium = if (BuildConfig.IS_PLAYSTORE) {
            preferencesLoader.isPremiumUser()
        } else {
            isLicenseKeyValid()
        }
        return hasLocalPremium || isCompassionateAccessActive() || isFounderPassActive()
    }

    fun isFounderPassActive(): Boolean {
        return preferencesLoader.isFounderPassActive()
    }

    fun isCompassionateAccessActive(): Boolean {
        val status = preferencesLoader.getCompassionateAccessStatus()
        if (status == "cancelled" || status == "flagged_email") {
            return false
        }

        // Verify cryptographic offline ECDSA license key if present
        val communityKey = preferencesLoader.getCompassionateAccessLicenseKey()
        if (!communityKey.isNullOrBlank()) {
            val payload = licenseVerifier(communityKey)
            if (payload != null && payload.expires > System.currentTimeMillis()) {
                return true
            }
        }

        // Anti-clock manipulation guard & monotonic verification
        return preferencesLoader.updateCompassionateUptimeAndVerify()
    }

    /**
     * Check if the offline license key is valid
     */
    fun isLicenseKeyValid(): Boolean {
        val key = preferencesLoader.getLicenseKey() ?: return false
        val email = preferencesLoader.getLicenseEmail() ?: return false
        val payload = licenseVerifier(key) ?: return false
        return payload.email.equals(email, ignoreCase = true) && payload.expires > System.currentTimeMillis()
    }

    /**
     * Returns true when the account holds an active paid subscription/plan (recurring Play Billing
     * or verified paid Pro license). Free users, Compassionate/Community Access grants, and free
     * 3-month Founder Passes are NOT treated as active paid subscriptions unless a paid plan is also active.
     *
     * Used to prevent accidental account deletion while recurring billing is still active.
     */
    fun hasActivePaidSubscription(): Boolean {
        val key = preferencesLoader.getLicenseKey()
        if (!key.isNullOrBlank()) {
            val payload = licenseVerifier(key)
            if (payload != null && payload.expires > System.currentTimeMillis()) {
                val tier = payload.type.trim().lowercase()
                if (tier !in setOf("compassionate", "community", "founder", "free")) {
                    return true
                }
            }
        }
        return preferencesLoader.isPremiumUser()
    }

    /**
     * Get the current user type
     */
    fun getUserType(): UserType {
        val isPremiumActive = preferencesLoader.isPremiumUser() || isLicenseKeyValid()
        return when {
            isFounderPassActive() -> UserType.FOUNDER
            isCompassionateAccessActive() -> UserType.COMPASSIONATE
            isPremiumActive -> UserType.PREMIUM
            else -> UserType.FREE
        }
    }

    /**
     * Get user type as display string
     */
    fun getUserTypeLabel(): String {
        return when (getUserType()) {
            UserType.FREE -> "Free"
            UserType.COMPASSIONATE -> {
                val status = preferencesLoader.getCompassionateAccessStatus()
                if (status == "verified_active") {
                    "Al-Haq Community Pass"
                } else {
                    "Community Access (Review)"
                }
            }
            UserType.FOUNDER -> "Founder Pass (3-Month Early Supporter)"
            UserType.PREMIUM -> "Premium"
        }
    }

    /**
     * Update regular premium status (purchased)
     */
    fun updatePremiumStatus(active: Boolean) {
        preferencesLoader.setPremiumUser(active)
    }

    /**
     * Redeem offline license key
     */
    fun redeemLicenseKey(licenseString: String): Boolean {
        val payload = licenseVerifier(licenseString) ?: return false
        preferencesLoader.saveLicenseKey(payload.email, licenseString)
        preferencesLoader.setPremiumUser(true)
        if (!payload.user_id.isNullOrEmpty()) {
            preferencesLoader.saveUserProfile(payload.user_id, payload.email)
        }
        return true
    }

    /**
     * Remove offline license key and reset premium entitlement flag cleanly.
     */
    fun removeLicenseKey() {
        preferencesLoader.clearLicenseKey()
        preferencesLoader.setPremiumUser(false)
    }

    fun shouldShowReminder(): Boolean {
        if (isPremium()) return false
        val now = System.currentTimeMillis()
        val last = preferencesLoader.getLastPremiumReminder()
        return now - last >= REMINDER_INTERVAL_MS
    }

    fun markReminderShown() {
        preferencesLoader.setLastPremiumReminder(System.currentTimeMillis())
    }

    fun resetReminderWindow() {
        preferencesLoader.setLastPremiumReminder(0L)
    }

    companion object {
        private const val REMINDER_INTERVAL_MS = 3L * 24 * 60 * 60 * 1000 // ~twice per week

        @Volatile
        private var instance: PremiumManager? = null

        @Volatile
        private var cachedAppContext: Context? = null

        fun getInstance(context: Context): PremiumManager {
            val appContext = context.applicationContext ?: context
            val existing = instance
            if (existing != null && cachedAppContext === appContext) {
                return existing
            }
            return synchronized(this) {
                val current = instance
                if (current != null && cachedAppContext === appContext) {
                    current
                } else {
                    PremiumManager(appContext).also {
                        instance = it
                        cachedAppContext = appContext
                    }
                }
            }
        }
    }
}
