package com.alhaq.amnishield.utils

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.alhaq.amnishield.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Displays a silent ongoing chronometer notification for an active Focus Mode session
 * and cancels it via coroutine delay when the session elapses.
 */
class FocusTimerNotificationController(context: Context) {

    private val appContext = context.applicationContext
    private val notificationManager: NotificationManager by lazy {
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }
    private val timerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var cancellationJob: Job? = null

    init {
        registerSilentChannel()
    }

    fun startSessionCountdown(
        durationMillis: Long,
        onComplete: (() -> Unit)? = null,
    ) {
        val clampedDuration = durationMillis.coerceAtLeast(MIN_DURATION_MS)
        cancellationJob?.cancel()

        val targetWallTime = System.currentTimeMillis() + clampedDuration
        val targetElapsed = SystemClock.elapsedRealtime() + clampedDuration
        notificationManager.notify(NOTIFICATION_ID, buildCountdownNotification(targetWallTime))
        scheduleAutoCancel(targetElapsed, onComplete)
    }

    fun cancelSessionNotification() {
        cancellationJob?.cancel()
        cancellationJob = null
        notificationManager.cancel(NOTIFICATION_ID)
    }

    private fun registerSilentChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.focus_mode),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = CHANNEL_DESCRIPTION
            setSound(null, null)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildCountdownNotification(endWallClockMs: Long): Notification =
        NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setContentTitle(appContext.getString(R.string.focus_mode))
            .setSmallIcon(R.drawable.ic_shield)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(endWallClockMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()

    private fun scheduleAutoCancel(
        targetElapsedMs: Long,
        onComplete: (() -> Unit)?,
    ) {
        cancellationJob = timerScope.launch {
            val remainingMs = (targetElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if (remainingMs > 0L) {
                delay(remainingMs)
            }
            notificationManager.cancel(NOTIFICATION_ID)
            onComplete?.invoke()
        }
    }

    companion object {
        private const val CHANNEL_ID = "amni_focus_timer_channel"
        private const val CHANNEL_DESCRIPTION = "Active focus session countdown"
        private const val NOTIFICATION_ID = 1041
        private const val MIN_DURATION_MS = 1_000L
    }
}
