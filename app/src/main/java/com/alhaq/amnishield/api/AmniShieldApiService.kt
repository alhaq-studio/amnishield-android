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
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking

/**
 * The bound service that Guardian and other authorized clients bind to.
 * Checks calling package permissions using [ApiAuthStore].
 */
class AmniShieldApiService : Service() {

    private val gson = Gson()

    private val binder = object : IAmniShieldApi.Stub() {

        override fun apiVersion(): Int = AmniShieldApiContract.API_VERSION

        override fun isGranted(): Boolean = callerAllowed()

        override fun execute(command: String?, args: Bundle?): String {
            if (!callerAllowed()) return AmniShieldApiContract.STATUS_DENIED
            if (ApiCommand.fromNameOrNull(command) == null) return AmniShieldApiContract.STATUS_UNKNOWN_COMMAND
            return try {
                val applied = runBlocking {
                    AmniShieldApiCommands.runCommand(applicationContext, command, args ?: Bundle())
                }
                if (applied) AmniShieldApiContract.STATUS_OK else AmniShieldApiContract.STATUS_FAILED
            } catch (e: Exception) {
                Log.e(TAG, "execute failed for $command", e)
                AmniShieldApiContract.STATUS_FAILED
            }
        }

        override fun query(state: String?): String? {
            if (!callerAllowed()) return null
            return try {
                val values = runBlocking {
                    AmniShieldApiCommands.queryState(applicationContext, state)
                } ?: return null
                gson.toJson(values)
            } catch (e: Exception) {
                Log.e(TAG, "query failed for $state", e)
                null
            }
        }

        override fun list(kind: String?): String? {
            if (!callerAllowed()) return null
            return try {
                val data = runBlocking {
                    AmniShieldApiCommands.list(applicationContext, kind)
                } ?: return null
                gson.toJson(data)
            } catch (e: Exception) {
                Log.e(TAG, "list failed for $kind", e)
                null
            }
        }
    }

    private fun callerAllowed(): Boolean {
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) return true

        if (packageManager.checkSignatures(callingUid, Process.myUid()) == PackageManager.SIGNATURE_MATCH) {
            return true
        }

        val packages = packageManager.getPackagesForUid(callingUid)
        if (ApiAuthStore.isAnyGranted(applicationContext, packages)) {
            return true
        }

        // Debug builds only: allow known debuggable companion builds signed with a different dev keystore.
        if (BuildConfig.DEBUG && !packages.isNullOrEmpty()) {
            val isDebugCompanion = packages.any { pkg ->
                if (pkg !in DEBUG_COMPANION_PACKAGES) return false
                try {
                    val appInfo = packageManager.getApplicationInfo(pkg, 0)
                    (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
            }
            if (isDebugCompanion) return true
        }

        Log.w(
            TAG,
            "Rejected unauthorized API caller uid=$callingUid packages=[${packages?.joinToString(",") ?: "unknown"}]",
        )
        return false
    }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        private const val TAG = "AmniShieldApiService"

        private val DEBUG_COMPANION_PACKAGES = setOf(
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
