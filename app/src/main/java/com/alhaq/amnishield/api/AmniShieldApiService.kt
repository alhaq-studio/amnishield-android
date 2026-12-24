package com.alhaq.amnishield.api

import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.util.Log
import com.alhaq.amnishield.BuildConfig
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bound AIDL service exposing AmniShield command, query, and listing operations
 * to same-signature, pinned, or debug-allowlisted companion packages.
 */
class AmniShieldApiService : Service() {

    private val stub = object : IAmniShieldApi.Stub() {
        override fun apiVersion(): Int = AmniShieldApiContract.API_VERSION

        override fun isGranted(): Boolean = verifyCallerAuthorization()

        override fun execute(command: String?, args: Bundle?): String {
            if (!verifyCallerAuthorization()) return AmniShieldApiContract.STATUS_DENIED
            if (ApiCommand.fromNameOrNull(command) == null) {
                return AmniShieldApiContract.STATUS_UNKNOWN_COMMAND
            }
            return runCatching {
                val ok = runBlocking {
                    AmniShieldApiCommands.runCommand(applicationContext, command, args ?: Bundle())
                }
                if (ok) AmniShieldApiContract.STATUS_OK else AmniShieldApiContract.STATUS_FAILED
            }.getOrElse { err ->
                Log.e(TAG, "execute error for command=$command", err)
                AmniShieldApiContract.STATUS_FAILED
            }
        }

        override fun query(state: String?): String? {
            if (!verifyCallerAuthorization()) return null
            return runCatching {
                val payload = runBlocking {
                    AmniShieldApiCommands.queryState(applicationContext, state)
                } ?: return null
                serializeToJson(payload)
            }.getOrElse { err ->
                Log.e(TAG, "query error for state=$state", err)
                null
            }
        }

        override fun list(kind: String?): String? {
            if (!verifyCallerAuthorization()) return null
            return runCatching {
                val payload = runBlocking {
                    AmniShieldApiCommands.list(applicationContext, kind)
                } ?: return null
                serializeToJson(payload)
            }.getOrElse { err ->
                Log.e(TAG, "list error for kind=$kind", err)
                null
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = stub

    private fun verifyCallerAuthorization(): Boolean {
        val callerUid = Binder.getCallingUid()
        val ownUid = Process.myUid()
        if (callerUid == ownUid) return true
        if (packageManager.checkSignatures(callerUid, ownUid) == PackageManager.SIGNATURE_MATCH) {
            return true
        }

        val callerPackages = packageManager.getPackagesForUid(callerUid)
        if (ApiAuthStore.isAnyGranted(applicationContext, callerPackages)) {
            return true
        }
        if (BuildConfig.DEBUG && isDebuggableCompanion(callerPackages)) {
            return true
        }

        val packageList = callerPackages?.joinToString(",") ?: "unknown"
        Log.w(TAG, "Denied API IPC caller uid=$callerUid packages=[$packageList]")
        return false
    }

    private fun isDebuggableCompanion(packages: Array<String>?): Boolean {
        if (packages.isNullOrEmpty()) return false
        return packages.any { pkg ->
            if (pkg !in DEBUG_ALLOWED_COMPANIONS) return@any false
            runCatching {
                val info = packageManager.getApplicationInfo(pkg, 0)
                (info.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            }.getOrDefault(false)
        }
    }

    private fun serializeToJson(value: Any?): String = when (val converted = toJsonNode(value)) {
        is JSONObject -> converted.toString()
        is JSONArray -> converted.toString()
        is String -> JSONObject.quote(converted)
        JSONObject.NULL -> "null"
        else -> converted.toString()
    }

    private fun toJsonNode(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is JSONObject, is JSONArray, is Boolean, is Number, is String -> value
        is Map<*, *> -> JSONObject().apply {
            for ((k, v) in value) {
                if (k != null) {
                    put(k.toString(), toJsonNode(v))
                }
            }
        }
        is Iterable<*> -> JSONArray().apply {
            for (item in value) {
                put(toJsonNode(item))
            }
        }
        is Array<*> -> JSONArray().apply {
            for (item in value) {
                put(toJsonNode(item))
            }
        }
        else -> value.toString()
    }

    companion object {
        private const val TAG = "AmniShieldApiService"

        private val DEBUG_ALLOWED_COMPANIONS = setOf(
            "com.alhaq.amniquest",
            "com.alhaq.amniquest.debug",
            "com.alhaq.amnishield.guardian",
            "com.alhaq.amnishield.guardian.debug",
            "com.alhaq.amguard",
            "com.alhaq.amniguard",
            "com.alhaq.amniguard.debug",
            "com.alhaq.amnishield.netblock",
        )
    }
}
