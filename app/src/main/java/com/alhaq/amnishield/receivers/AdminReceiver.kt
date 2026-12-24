package com.alhaq.amnishield.receivers

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.widget.Toast
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import java.util.Calendar
import kotlin.math.ceil

/**
 * Device administrator callback handler backing Anti-Uninstall protection state.
 */
class AdminReceiver : DeviceAdminReceiver() {

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val prefs = antiUninstallPrefs(context)
        if (!prefs.getBoolean(KEY_ENABLED, false)) {
            return super.onDisableRequested(context, intent) ?: ""
        }

        return when (prefs.getInt(KEY_MODE, MODE_UNSET)) {
            Constants.ANTI_UNINSTALL_PASSWORD_MODE ->
                context.getString(R.string.anti_uninstall_password_mode_warning)
            Constants.ANTI_UNINSTALL_TIMED_MODE ->
                buildTimedLockMessage(context, prefs)
            else ->
                context.getString(R.string.anti_uninstall_is_active)
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        val prefs = antiUninstallPrefs(context)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return

        disableAntiUninstall(prefs)
        Toast.makeText(context, R.string.anti_uninstall_removed, Toast.LENGTH_SHORT).show()
        val refreshBroadcast = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL)
            .setPackage(context.packageName)
        context.sendBroadcast(refreshBroadcast)
    }

    private fun buildTimedLockMessage(context: Context, prefs: SharedPreferences): CharSequence {
        val remainingDays = computeRemainingDays(prefs) ?: return context.getString(R.string.anti_uninstall_is_active)
        if (remainingDays > 0) {
            return context.getString(R.string.anti_uninstall_timed_mode_warning, remainingDays)
        }
        disableAntiUninstall(prefs)
        return context.getString(R.string.anti_uninstall_timed_mode_expired)
    }

    private fun computeRemainingDays(prefs: SharedPreferences): Int? {
        val unlockEpochMs = prefs.getLong(KEY_UNLOCK_EPOCH_MS, 0L)
        if (unlockEpochMs > 0L) {
            val deltaMs = unlockEpochMs - System.currentTimeMillis()
            return if (deltaMs > 0L) ceil(deltaMs / MILLIS_PER_DAY_DOUBLE).toInt().coerceAtLeast(1) else 0
        }

        val legacyDate = prefs.getString(KEY_LEGACY_DATE, null) ?: return null
        return parseLegacyDateDays(legacyDate)
    }

    private fun parseLegacyDateDays(rawDate: String): Int? = runCatching {
        val tokens = rawDate.split('/')
        if (tokens.size != 3) return null
        val target = startOfDayCalendar().apply {
            set(tokens[2].toInt(), tokens[0].toInt() - 1, tokens[1].toInt())
        }
        val today = startOfDayCalendar()
        ((target.timeInMillis - today.timeInMillis) / MILLIS_PER_DAY_LONG).toInt()
    }.getOrNull()

    private fun startOfDayCalendar(): Calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun antiUninstallPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun disableAntiUninstall(prefs: SharedPreferences) {
        prefs.edit().putBoolean(KEY_ENABLED, false).apply()
    }

    private companion object {
        private const val PREFS_NAME = "anti_uninstall"
        private const val KEY_ENABLED = "is_anti_uninstall_on"
        private const val KEY_MODE = "mode"
        private const val KEY_UNLOCK_EPOCH_MS = "unlock_at_millis"
        private const val KEY_LEGACY_DATE = "date"
        private const val MODE_UNSET = -1
        private const val MILLIS_PER_DAY_LONG = 86_400_000L
        private const val MILLIS_PER_DAY_DOUBLE = 86_400_000.0
    }
}
