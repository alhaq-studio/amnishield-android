package com.alhaq.amnishield.services

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alhaq.amnishield.R
import com.alhaq.amnishield.permissions.PermissionsManager
import com.alhaq.amnishield.utils.NotificationHelper
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager watchdog that verifies AmniShield's Accessibility Service stays active
 * once onboarding is complete, prompting the user with an actionable Settings shortcut if the
 * OS terminated or disabled the service.
 */
class AccessibilityWatchdogWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val permissionsManager = PermissionsManager(applicationContext)
        val isOnboardingComplete = applicationContext
            .getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
            .getBoolean("isFirstLaunchComplete", false)

        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastNotifiedMs = prefs.getLong(KEY_LAST_NOTIFIED_MS, 0L)
        val nowMs = System.currentTimeMillis()

        val shouldNotify = shouldNotifyServiceDown(
            isOnboardingComplete = isOnboardingComplete,
            isAccessibilityEnabled = permissionsManager.isAccessibilityServiceEnabled(),
            lastNotifiedMs = lastNotifiedMs,
            nowMs = nowMs
        )

        if (shouldNotify) {
            val helper = NotificationHelper.getInstance(applicationContext)
            if (helper.areNotificationsAllowed() && postAccessibilityPausedNotification(applicationContext)) {
                prefs.edit().putLong(KEY_LAST_NOTIFIED_MS, nowMs).apply()
            }
        }

        return Result.success()
    }

    private fun postAccessibilityPausedNotification(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            settingsIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(
            context,
            NotificationHelper.CHANNEL_ID_SECURITY_ALERTS
        )
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("Protection Paused")
            .setContentText("AmniShield Accessibility Service is off. Tap to re-enable protection.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        const val WORK_NAME = "amni_accessibility_watchdog"
        private const val PREFS_NAME = "accessibility_watchdog_prefs"
        private const val KEY_LAST_NOTIFIED_MS = "last_notified_ms"
        private const val NOTIFICATION_ID = 48195
        const val DEFAULT_COOLDOWN_MS = 6L * 60L * 60L * 1000L

        fun shouldNotifyServiceDown(
            isOnboardingComplete: Boolean,
            isAccessibilityEnabled: Boolean,
            lastNotifiedMs: Long,
            nowMs: Long,
            cooldownMs: Long = DEFAULT_COOLDOWN_MS
        ): Boolean {
            if (!isOnboardingComplete || isAccessibilityEnabled) return false
            if (lastNotifiedMs <= 0L) return true
            return (nowMs - lastNotifiedMs) >= cooldownMs
        }

        fun schedule(context: Context) {
            val appContext = context.applicationContext
            if (!WorkManager.isInitialized()) {
                try {
                    WorkManager.initialize(appContext, Configuration.Builder().build())
                } catch (_: IllegalStateException) {
                    // Already initialized concurrently
                }
            }
            val request = PeriodicWorkRequestBuilder<AccessibilityWatchdogWorker>(
                15,
                TimeUnit.MINUTES
            ).build()
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
