package com.alhaq.amnishield.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.ui.activity.AmniSpaceActivity
import com.alhaq.amnishield.utils.SavedPreferencesLoader

/**
 * App widget provider that launches a timed mindful breathing session in AmniSpace.
 */
class BreathingWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            renderWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_START_BREATHING) {
            context.startActivity(buildLaunchIntent(context))
        }
    }

    private fun renderWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int
    ) {
        runCatching {
            val tapIntent = buildLaunchPendingIntent(context, widgetId)
            val remoteViews = RemoteViews(context.packageName, R.layout.widget_breathing)
            for (targetId in CLICK_TARGET_IDS) {
                remoteViews.setOnClickPendingIntent(targetId, tapIntent)
            }
            manager.updateAppWidget(widgetId, remoteViews)
        }.onFailure { error ->
            Log.e(LOG_TAG, "Failed to refresh breathing widget $widgetId", error)
        }
    }

    private fun buildLaunchPendingIntent(context: Context, widgetId: Int): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, widgetId, buildLaunchIntent(context), flags)
    }

    private fun buildLaunchIntent(context: Context): Intent {
        val minutes = SavedPreferencesLoader(context).getBreathingWidgetDurationMinutes()
        return Intent(context, AmniSpaceActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(Constants.AMNISPACE_EXTRA_MODE, Constants.AMNISPACE_MODE_MINDFUL_BREATHING)
            putExtra(Constants.AMNISPACE_EXTRA_TRIGGER_REASON, SESSION_REASON)
            putExtra(Constants.AMNISPACE_EXTRA_DURATION_SECONDS, minutes * SECONDS_PER_MINUTE)
        }
    }

    companion object {
        private const val LOG_TAG = "BreathingWidget"
        private const val SESSION_REASON = "Mindful Breathing Space"
        private const val SECONDS_PER_MINUTE = 60
        private val ACTION_START_BREATHING = "${BuildConfig.APPLICATION_ID}.breathing.START"
        private val CLICK_TARGET_IDS = intArrayOf(
            R.id.btn_start_breathing,
            R.id.widget_bg_breathing
        )
    }
}
