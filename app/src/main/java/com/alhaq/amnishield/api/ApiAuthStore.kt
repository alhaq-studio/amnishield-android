package com.alhaq.amnishield.api

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Synchronized persistence for external IPC authorization entries.
 * Each authorized package is bound to its sorted SHA-256 signing certificate digest.
 */
object ApiAuthStore {
    private const val STORE_FILE = "app_preferences"
    private const val KEY_API_ENABLED = "apiEnabled"
    private const val KEY_AUTHORIZED_PACKAGES = "apiAuthorizedPackages"
    private const val KEY_CERT_DIGESTS = "apiAuthorizedCertDigests"

    private fun store(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(STORE_FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun isApiEnabled(context: Context): Boolean =
        store(context).getBoolean(KEY_API_ENABLED, false)

    @Synchronized
    fun setApiEnabled(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY_API_ENABLED, enabled).apply()
    }

    @Synchronized
    fun grants(context: Context): Map<String, Long> =
        decodeLongMap(store(context).getString(KEY_AUTHORIZED_PACKAGES, null))

    @Synchronized
    fun grantedPackages(context: Context): Set<String> =
        grants(context).keys

    @Synchronized
    fun isAnyGranted(context: Context, packageNames: Array<String>?): Boolean {
        if (packageNames.isNullOrEmpty() || !isApiEnabled(context)) return false
        val activeGrants = grants(context)
        val pinnedCerts = decodeStringMap(store(context).getString(KEY_CERT_DIGESTS, null))
        for (pkg in packageNames) {
            if (!activeGrants.containsKey(pkg)) continue
            val expectedDigest = pinnedCerts[pkg] ?: continue
            val currentDigest = computeSigningDigest(context, pkg) ?: continue
            if (expectedDigest.equals(currentDigest, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    @Synchronized
    fun grant(context: Context, packageName: String) {
        val digest = computeSigningDigest(context, packageName) ?: return
        val prefs = store(context)
        val nextGrants = decodeLongMap(prefs.getString(KEY_AUTHORIZED_PACKAGES, null)).toMutableMap()
        val nextDigests = decodeStringMap(prefs.getString(KEY_CERT_DIGESTS, null)).toMutableMap()
        nextGrants[packageName] = System.currentTimeMillis()
        nextDigests[packageName] = digest
        prefs.edit()
            .putString(KEY_AUTHORIZED_PACKAGES, encodeMap(nextGrants))
            .putString(KEY_CERT_DIGESTS, encodeMap(nextDigests))
            .apply()
    }

    @Synchronized
    fun revoke(context: Context, packageName: String) {
        val prefs = store(context)
        val nextGrants = decodeLongMap(prefs.getString(KEY_AUTHORIZED_PACKAGES, null)).toMutableMap()
        val nextDigests = decodeStringMap(prefs.getString(KEY_CERT_DIGESTS, null)).toMutableMap()
        nextGrants.remove(packageName)
        nextDigests.remove(packageName)
        prefs.edit()
            .putString(KEY_AUTHORIZED_PACKAGES, encodeMap(nextGrants))
            .putString(KEY_CERT_DIGESTS, encodeMap(nextDigests))
            .apply()
    }

    fun computeSigningDigest(context: Context, packageName: String): String? {
        return runCatching {
            val signatures = fetchPackageSignatures(context.packageManager, packageName)
            if (signatures.isNullOrEmpty()) return null
            val hasher = MessageDigest.getInstance("SHA-256")
            signatures
                .map { cert -> formatDigestHex(hasher.digest(cert.toByteArray())) }
                .sorted()
                .joinToString(separator = ",")
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun fetchPackageSignatures(pm: PackageManager, packageName: String): Array<Signature>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pkgInfo = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = pkgInfo.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }
    }

    private fun formatDigestHex(bytes: ByteArray): String {
        val hex = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            hex.append(HEX_CHARS[value ushr 4])
            hex.append(HEX_CHARS[value and 0x0F])
        }
        return hex.toString()
    }

    private fun decodeLongMap(rawJson: String?): Map<String, Long> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(rawJson)
            buildMap {
                val iter = obj.keys()
                while (iter.hasNext()) {
                    val key = iter.next()
                    val num = obj.opt(key)
                    if (num is Number) {
                        put(key, num.toLong())
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun decodeStringMap(rawJson: String?): Map<String, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(rawJson)
            buildMap {
                val iter = obj.keys()
                while (iter.hasNext()) {
                    val key = iter.next()
                    val value = obj.optString(key, "")
                    if (value.isNotEmpty()) {
                        put(key, value)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeMap(entries: Map<String, *>): String {
        val obj = JSONObject()
        for ((key, value) in entries) {
            obj.put(key, value)
        }
        return obj.toString()
    }

    private const val HEX_CHARS = "0123456789ABCDEF"
}
