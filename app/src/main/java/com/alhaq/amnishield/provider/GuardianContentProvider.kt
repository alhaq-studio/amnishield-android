package com.alhaq.amnishield.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.api.ApiAuthStore
import com.alhaq.amnishield.contract.GuardianContract
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.BlockingStatsManager
import com.alhaq.amnishield.utils.GuardianStatsEngine
import com.alhaq.amnishield.utils.FocusTimerNotificationController
import com.alhaq.amnishield.utils.ReelsStatsManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import java.time.LocalDate

open class GuardianContentProvider(
    private val injectedContext: Context? = null,
) : ContentProvider() {

    private val effectiveContext: Context?
        get() = injectedContext ?: context

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!isCallerAuthorized()) {
            logUnauthorizedCaller(method)
            throw SecurityException("Caller is not authorized to invoke GuardianContentProvider method: $method")
        }

        val ctx = effectiveContext ?: return null

        return when (method) {
            GuardianContract.METHOD_START_FOCUS -> {
                val minutes = extras?.getInt(GuardianContract.ARG_MINUTES, 0)?.takeIf { it > 0 }
                    ?: arg?.toIntOrNull()?.takeIf { it > 0 }
                    ?: 25
                val (isActive, remainingMinutes) = startFocusSession(ctx, minutes)
                Bundle().apply {
                    putBoolean(GuardianContract.KEY_FOCUS_ACTIVE, isActive)
                    putInt(GuardianContract.KEY_FOCUS_REMAINING_MINUTES, remainingMinutes)
                }
            }

            GuardianContract.METHOD_STOP_FOCUS -> {
                val (isActive, remainingMinutes) = stopFocusSession(ctx)
                Bundle().apply {
                    putBoolean(GuardianContract.KEY_FOCUS_ACTIVE, isActive)
                    putInt(GuardianContract.KEY_FOCUS_REMAINING_MINUTES, remainingMinutes)
                }
            }

            GuardianContract.METHOD_GET_SNAPSHOT -> {
                with(computeSnapshot(ctx)) {
                    Bundle().apply {
                        putInt(GuardianContract.KEY_API_VERSION, apiVersion)
                        putBoolean(GuardianContract.KEY_FOCUS_ACTIVE, isFocusActive)
                        putInt(GuardianContract.KEY_FOCUS_REMAINING_MINUTES, focusRemainingMinutes)
                        putInt(GuardianContract.KEY_FOCUS_TODAY_MINUTES, focusTodayMinutes)
                        putInt(GuardianContract.KEY_FOCUS_SESSIONS_COUNT, focusSessionsCount)
                        putInt(GuardianContract.KEY_REELS_SCROLLED_TODAY, reelsScrolledToday)
                        putLong(GuardianContract.KEY_REELS_WATCH_SECONDS_TODAY, reelsWatchSecondsToday)
                        putInt(GuardianContract.KEY_STREAK_DAYS, streakDays)
                        putInt(GuardianContract.KEY_SHIELD_SCORE, shieldScore)
                        putInt(GuardianContract.KEY_TOTAL_THREATS_BLOCKED, totalThreatsBlocked)
                        putInt(GuardianContract.KEY_TODAY_THREATS_BLOCKED, todayThreatsBlocked)
                    }
                }
            }

            else -> null
        }
    }

    override fun getType(uri: Uri): String? {
        return when (uri) {
            GuardianContract.URI_FOCUS -> "vnd.android.cursor.item/vnd.com.alhaq.deenshield.guardian.focus"
            GuardianContract.URI_REELS -> "vnd.android.cursor.item/vnd.com.alhaq.deenshield.guardian.reels"
            GuardianContract.URI_STATS -> "vnd.android.cursor.item/vnd.com.alhaq.deenshield.guardian.stats"
            else -> null
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    protected open fun isCallerAuthorized(): Boolean {
        val ctx = effectiveContext ?: return false
        val callingUid = Binder.getCallingUid()
        return verifyCaller(ctx, callingUid)
    }

    internal fun verifyCaller(
        ctx: Context,
        callingUid: Int,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
        signatureCheck: (Int, Int) -> Int = { uid1, uid2 -> ctx.packageManager.checkSignatures(uid1, uid2) },
    ): Boolean {
        if (callingUid == Process.myUid()) return true

        val pm = ctx.packageManager
        if (signatureCheck(callingUid, Process.myUid()) == PackageManager.SIGNATURE_MATCH) {
            return true
        }

        val packages = pm.getPackagesForUid(callingUid)
        return ApiAuthStore.isAnyGranted(ctx, packages) ||
            (isDebugBuild && isKnownDebugCompanion(pm, packages))
    }

    private fun isKnownDebugCompanion(pm: PackageManager, packages: Array<String>?): Boolean {
        return !packages.isNullOrEmpty() && packages.any { pkg ->
            if (pkg !in DEBUG_COMPANION_PACKAGES) return@any false
            try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    private fun logUnauthorizedCaller(method: String) {
        val callingUid = Binder.getCallingUid()
        val callerPackages = try {
            effectiveContext?.packageManager?.getPackagesForUid(callingUid)?.joinToString(",")
        } catch (_: Throwable) {
            null
        } ?: "unknown"
        Log.w(
            TAG,
            "Rejected unauthorized IPC call '$method' from uid=$callingUid packages=[$callerPackages] (signature mismatch and not granted in ApiAuthStore)",
        )
    }

    companion object {
        private const val TAG = "GuardianContentProvider"

        private val DEBUG_COMPANION_PACKAGES = setOf(
            "com.alhaq.amniquest",
            "com.alhaq.amniquest.debug",
            "com.alhaq.amnishield.guardian",
            "com.alhaq.amnishield.guardian.debug",
            "com.alhaq.amniguard",
            "com.alhaq.amniguard.debug",
        )
        fun startFocusSession(ctx: Context, minutes: Int): FocusResult {
            val loader = SavedPreferencesLoader(ctx)
            val durationMillis = minutes * 60_000L
            val startTime = System.currentTimeMillis()
            val endTime = startTime + durationMillis

            loader.setFocusModeFeatureEnabled(enabled = true)
            loader.saveFocusModeData(
                loader.getFocusModeData().copy(
                    isTurnedOn = true,
                    endTime = endTime,
                ),
            )
            loader.saveFocusSessionStartTime(startTime, endTime)

            val refreshIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE).apply {
                setPackage(ctx.packageName)
            }
            ctx.sendBroadcast(refreshIntent)

            try {
                FocusTimerNotificationController(ctx).startSessionCountdown(durationMillis)
            } catch (_: Exception) {
            }

            try {
                ctx.contentResolver.notifyChange(GuardianContract.URI_FOCUS, null)
            } catch (_: Exception) {
            }

            return FocusResult(isActive = true, remainingMinutes = minutes)
        }

        fun stopFocusSession(ctx: Context): FocusResult {
            val loader = SavedPreferencesLoader(ctx)
            loader.stopFocusSession(isCancelled = true)

            val refreshIntent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE).apply {
                setPackage(ctx.packageName)
            }
            ctx.sendBroadcast(refreshIntent)

            try {
                FocusTimerNotificationController(ctx).cancelSessionNotification()
            } catch (_: Exception) {
            }

            try {
                ctx.contentResolver.notifyChange(GuardianContract.URI_FOCUS, null)
            } catch (_: Exception) {
            }

            return FocusResult(isActive = false, remainingMinutes = 0)
        }

        fun computeSnapshot(ctx: Context): GuardianSnapshot {
            val loader = SavedPreferencesLoader(ctx)
            val (isTurnedOn, endTime) = loader.getFocusModeData()
            val now = System.currentTimeMillis()
            val hasTimeRemaining = endTime > now
            val isFocusActive = isTurnedOn && ((endTime <= 0L) || hasTimeRemaining)
            val remainingMinutes = if (isFocusActive && hasTimeRemaining) {
                ((endTime - now) / 60000L).toInt().coerceAtLeast(1)
            } else {
                0
            }

            val (
                focusStreakDays,
                focusShieldScore,
                totalThreatsBlocked,
                todayFocusMinutes,
                todayThreatsBlocked,
            ) = GuardianStatsEngine.computeGuardianStats(ctx)
            val focusSessionsCount = BlockingStatsManager.getInstance(ctx)
                .getStatsSummaryForDate(LocalDate.now())
                .focusSessionsCount
            val (_, _, reelsScrolledToday, reelsWatchSecondsToday) = ReelsStatsManager.getInstance(ctx)
                .loadDailyRecord(LocalDate.now().toString())

            return GuardianSnapshot(
                apiVersion = 1,
                isFocusActive = isFocusActive,
                focusRemainingMinutes = remainingMinutes,
                focusTodayMinutes = todayFocusMinutes.toInt(),
                focusSessionsCount = focusSessionsCount,
                reelsScrolledToday = reelsScrolledToday,
                reelsWatchSecondsToday = reelsWatchSecondsToday,
                streakDays = focusStreakDays,
                shieldScore = focusShieldScore,
                totalThreatsBlocked = totalThreatsBlocked,
                todayThreatsBlocked = todayThreatsBlocked,
            )
        }
    }
}

data class FocusResult(
    val isActive: Boolean,
    val remainingMinutes: Int,
)

data class GuardianSnapshot(
    val apiVersion: Int = 1,
    val isFocusActive: Boolean = false,
    val focusRemainingMinutes: Int = 0,
    val focusTodayMinutes: Int = 0,
    val focusSessionsCount: Int = 0,
    val reelsScrolledToday: Int = 0,
    val reelsWatchSecondsToday: Long = 0L,
    val streakDays: Int = 0,
    val shieldScore: Int = 0,
    val totalThreatsBlocked: Int = 0,
    val todayThreatsBlocked: Int = 0,
)
