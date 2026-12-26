package com.alhaq.amnishield.data.sync

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.util.UUID
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class SecureKeyStore private constructor(
    private val backingPrefs: SharedPreferences
) {
    class KeyStoreUnavailableException(message: String, cause: Throwable? = null) :
        SecurityException(message, cause)

    constructor(context: Context) : this(initializeEncryptedStore(context))

    private object Keys {
        const val DEK = "dek"
        const val ACCESS_TOKEN = "access_token"
        const val REFRESH_TOKEN = "refresh_token"
        const val EXPIRES_AT = "expires_at"
        const val USER_ID = "user_id"
        const val USER_EMAIL = "user_email"
        const val CURSOR = "cursor"
        const val FCM_TOKEN = "fcm_token"
        const val DEVICE_ID = "device_id"
        const val DEVICE_NAME = "device_name"
        const val SYNC_USAGE_STATS = "sync_usage_stats"
        const val SYNC_REDUCER_CONFIGS = "sync_reducer_configs"
        const val USAGE_DEVICE_IDS = "usage_device_ids"

        val SESSION_SCOPED = listOf(
            DEK,
            ACCESS_TOKEN,
            REFRESH_TOKEN,
            EXPIRES_AT,
            USER_ID,
            USER_EMAIL,
            CURSOR,
            FCM_TOKEN,
        )
    }

    var dekB64: String? by nullableStringPref(Keys.DEK)
    var accessToken: String? by nullableStringPref(Keys.ACCESS_TOKEN)
    var refreshToken: String? by nullableStringPref(Keys.REFRESH_TOKEN)
    var expiresAt: Long by longPref(Keys.EXPIRES_AT, 0L)
    var userId: String? by nullableStringPref(Keys.USER_ID)
    var userEmail: String? by nullableStringPref(Keys.USER_EMAIL)
    var cursor: String by stringPref(Keys.CURSOR, EPOCH_CURSOR)
    var fcmToken: String? by nullableStringPref(Keys.FCM_TOKEN)
    var deviceName: String by stringPref(Keys.DEVICE_NAME, DEFAULT_DEVICE_NAME)
    var syncUsageStats: Boolean by booleanPref(Keys.SYNC_USAGE_STATS, true)
    var syncReducerConfigs: Boolean by booleanPref(Keys.SYNC_REDUCER_CONFIGS, true)
    var usageDeviceIds: Set<String> by stringSetPref(Keys.USAGE_DEVICE_IDS)

    val deviceId: String
        get() {
            val stored = backingPrefs.getString(Keys.DEVICE_ID, null)
            if (stored != null) return stored
            val generated = UUID.randomUUID().toString()
            backingPrefs.edit().putString(Keys.DEVICE_ID, generated).apply()
            return generated
        }

    fun saveSession(session: SupabaseRest.Session) {
        val editor = backingPrefs.edit()
            .putString(Keys.ACCESS_TOKEN, session.accessToken)
            .putString(Keys.REFRESH_TOKEN, session.refreshToken)
            .putLong(Keys.EXPIRES_AT, session.expiresAt)
            .putString(Keys.USER_ID, session.userId)
        val email = session.email
        if (!email.isNullOrBlank()) {
            editor.putString(Keys.USER_EMAIL, email)
        }
        editor.apply()
    }

    fun clear() {
        val editor = backingPrefs.edit()
        for (key in Keys.SESSION_SCOPED) {
            editor.remove(key)
        }
        editor.apply()
    }

    private fun nullableStringPref(key: String): ReadWriteProperty<Any?, String?> =
        object : ReadWriteProperty<Any?, String?> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): String? =
                backingPrefs.getString(key, null)

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: String?) {
                backingPrefs.edit().putString(key, value).apply()
            }
        }

    private fun stringPref(key: String, defaultValue: String): ReadWriteProperty<Any?, String> =
        object : ReadWriteProperty<Any?, String> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): String =
                backingPrefs.getString(key, defaultValue) ?: defaultValue

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
                backingPrefs.edit().putString(key, value).apply()
            }
        }

    private fun longPref(key: String, defaultValue: Long): ReadWriteProperty<Any?, Long> =
        object : ReadWriteProperty<Any?, Long> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): Long =
                backingPrefs.getLong(key, defaultValue)

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: Long) {
                backingPrefs.edit().putLong(key, value).apply()
            }
        }

    private fun booleanPref(key: String, defaultValue: Boolean): ReadWriteProperty<Any?, Boolean> =
        object : ReadWriteProperty<Any?, Boolean> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean =
                backingPrefs.getBoolean(key, defaultValue)

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
                backingPrefs.edit().putBoolean(key, value).apply()
            }
        }

    private fun stringSetPref(key: String): ReadWriteProperty<Any?, Set<String>> =
        object : ReadWriteProperty<Any?, Set<String>> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): Set<String> =
                backingPrefs.getStringSet(key, emptySet())?.toSet().orEmpty()

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: Set<String>) {
                backingPrefs.edit().putStringSet(key, value).apply()
            }
        }

    internal companion object {
        private const val TAG = "SecureKeyStore"
        private const val STORE_NAME = "amnishield_sync_secrets"
        private const val DEPRECATED_PLAINTEXT_STORE = "amnishield_sync_secrets_fallback"
        private const val EPOCH_CURSOR = "1970-01-01T00:00:00Z"
        private const val DEFAULT_DEVICE_NAME = "Android"

        internal fun createForTesting(prefs: SharedPreferences): SecureKeyStore =
            SecureKeyStore(prefs)

        private fun prefsXmlFile(context: Context, name: String): File =
            File(context.filesDir.parent, "shared_prefs/$name.xml")

        private fun deleteStoreFileIfPresent(context: Context, name: String) {
            runCatching {
                val target = prefsXmlFile(context, name)
                if (target.exists()) {
                    target.delete()
                }
            }
        }

        private fun initializeEncryptedStore(context: Context): SharedPreferences {
            deleteStoreFileIfPresent(context, DEPRECATED_PLAINTEXT_STORE)

            val firstAttempt = runCatching { buildEncryptedPrefs(context) }
            if (firstAttempt.isSuccess) return firstAttempt.getOrThrow()

            Log.e(TAG, "Encrypted store open failed; attempting single clean reset", firstAttempt.exceptionOrNull())
            deleteStoreFileIfPresent(context, STORE_NAME)

            return runCatching { buildEncryptedPrefs(context) }.getOrElse { failure ->
                Log.e(TAG, "Encrypted store reset failed; refusing plaintext fallback", failure)
                throw KeyStoreUnavailableException(
                    "Hardware-backed key store unavailable. Please sign in again to re-initialize secure sync storage.",
                    failure
                )
            }
        }

        private fun buildEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                STORE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
