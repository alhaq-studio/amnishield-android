package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.util.UUID

class SecureKeyStore private constructor(
    private val prefs: SharedPreferences
) {
    class KeyStoreUnavailableException(message: String, cause: Throwable? = null) :
        SecurityException(message, cause)

    constructor(context: Context) : this(createEncryptedPreferences(context))

    internal companion object {
        private const val TAG = "SecureKeyStore"
        private const val PREFS_NAME = "amnishield_sync_secrets"
        private const val LEGACY_FALLBACK_NAME = "amnishield_sync_secrets_fallback"

        internal fun createForTesting(prefs: SharedPreferences): SecureKeyStore = SecureKeyStore(prefs)

        private fun createEncryptedPreferences(context: Context): SharedPreferences {
            // Proactively purge any legacy insecure plaintext fallback file
            runCatching {
                val legacyFile = File(context.filesDir.parent, "shared_prefs/$LEGACY_FALLBACK_NAME.xml")
                if (legacyFile.exists()) {
                    legacyFile.delete()
                }
            }

            return try {
                openEncrypted(context)
            } catch (e: Throwable) {
                Log.e(TAG, "EncryptedSharedPreferences open failed; attempting single self-healing reset", e)
                try {
                    val sharedPrefsFile = File(context.filesDir.parent, "shared_prefs/$PREFS_NAME.xml")
                    if (sharedPrefsFile.exists()) {
                        sharedPrefsFile.delete()
                    }
                    openEncrypted(context)
                } catch (e2: Throwable) {
                    Log.e(TAG, "EncryptedSharedPreferences recovery failed; failing closed without plaintext fallback", e2)
                    throw KeyStoreUnavailableException(
                        "Hardware-backed key store unavailable. Please sign in again to re-initialize secure sync storage.",
                        e2
                    )
                }
            }
        }

        private fun openEncrypted(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }

    var dekB64: String?
        get() = prefs.getString("dek", null)
        set(v) = prefs.edit().putString("dek", v).apply()

    var accessToken: String?
        get() = prefs.getString("access_token", null)
        set(v) = prefs.edit().putString("access_token", v).apply()

    var refreshToken: String?
        get() = prefs.getString("refresh_token", null)
        set(v) = prefs.edit().putString("refresh_token", v).apply()

    var expiresAt: Long
        get() = prefs.getLong("expires_at", 0L)
        set(v) = prefs.edit().putLong("expires_at", v).apply()

    var userId: String?
        get() = prefs.getString("user_id", null)
        set(v) = prefs.edit().putString("user_id", v).apply()

    var userEmail: String?
        get() = prefs.getString("user_email", null)
        set(v) = prefs.edit().putString("user_email", v).apply()

    var cursor: String
        get() = prefs.getString("cursor", "1970-01-01T00:00:00Z") ?: "1970-01-01T00:00:00Z"
        set(v) = prefs.edit().putString("cursor", v).apply()

    var fcmToken: String?
        get() = prefs.getString("fcm_token", null)
        set(v) = prefs.edit().putString("fcm_token", v).apply()

    val deviceId: String
        get() = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }

    var deviceName: String
        get() = prefs.getString("device_name", "Android") ?: "Android"
        set(v) = prefs.edit().putString("device_name", v).apply()

    var syncUsageStats: Boolean
        get() = prefs.getBoolean("sync_usage_stats", true)
        set(v) = prefs.edit().putBoolean("sync_usage_stats", v).apply()

    var syncReducerConfigs: Boolean
        get() = prefs.getBoolean("sync_reducer_configs", true)
        set(v) = prefs.edit().putBoolean("sync_reducer_configs", v).apply()

    var usageDeviceIds: Set<String>
        get() = prefs.getStringSet("usage_device_ids", emptySet())?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet("usage_device_ids", v).apply()

    fun saveSession(session: SupabaseRest.Session) {
        prefs.edit()
            .putString("access_token", session.accessToken)
            .putString("refresh_token", session.refreshToken)
            .putLong("expires_at", session.expiresAt)
            .putString("user_id", session.userId)
            .apply {
                if (!session.email.isNullOrBlank()) {
                    putString("user_email", session.email)
                }
            }
            .apply()
    }

    fun clear() {
        prefs.edit()
            .remove("dek")
            .remove("access_token")
            .remove("refresh_token")
            .remove("expires_at")
            .remove("user_id")
            .remove("user_email")
            .remove("cursor")
            .remove("fcm_token")
            .apply()
    }
}
