package com.alhaq.amnishield.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.R
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import com.alhaq.amnishield.utils.AccessibilityUtils
import com.alhaq.amnishield.utils.DisplayTimeFormatter
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ScreenTimeCalculator
import com.alhaq.amnishield.utils.UsageStatsHelper

class ScreentimeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        runCatching {
            for (id in appWidgetIds) {
                renderWidget(context, appWidgetManager, id)
            }
        }.onFailure { err ->
            Log.e(TAG, "Widget batch update failed", err)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action == ACTION_WIDGET_REFRESH || action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) {
            runCatching {
                refreshRequestedWidgets(context, intent)
            }.onFailure { err ->
                Log.e(TAG, "Widget broadcast handling failed for action=$action", err)
            }
        }
    }

    private fun refreshRequestedWidgets(context: Context, intent: Intent) {
        val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS)
        if (ids == null) {
            Log.w(TAG, "Refresh broadcast omitted widget IDs")
            return
        }
        val manager = AppWidgetManager.getInstance(context)
        for (id in ids) {
            renderWidget(context, manager, id)
        }
    }

    private fun loadExcludedPackages(context: Context): Set<String> = buildSet {
        AccessibilityUtils.getDefaultLauncherPackageName(context.packageManager)?.let(::add)
        addAll(SavedPreferencesLoader(context).loadIgnoredAppUsageTracker())
    }

    private fun renderWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
    ) {
        val excluded = loadExcludedPackages(context)
        val topStats = UsageStatsHelper(context)
            .getForegroundStatsByRelativeDay(0)
            .filter { stat -> stat.totalTime >= MIN_DISPLAY_DURATION_MS && stat.packageName !in excluded }
        val totalTodayMs = ScreenTimeCalculator.getTodayScreenTime(context)

        runCatching {
            val remoteViews = RemoteViews(context.packageName, R.layout.widget_app_stats)
            remoteViews.setTextViewText(
                R.id.screentime_widget,
                if (totalTodayMs > 0L) formatTime(totalTodayMs) else "0m",
            )
            for ((slotIndex, viewId) in TOP_APP_SLOT_IDS.withIndex()) {
                setAppUsageText(remoteViews, slotIndex, topStats, viewId, context)
            }
            remoteViews.setOnClickPendingIntent(
                R.id.refresh_stats_screentime,
                buildRefreshPendingIntent(context, widgetId),
            )
            remoteViews.setOnClickPendingIntent(
                R.id.screentime_widget,
                buildOpenUsagePendingIntent(context),
            )
            manager.updateAppWidget(widgetId, remoteViews)
        }.onFailure { err ->
            Log.e(TAG, "Failed rendering widget id=$widgetId", err)
        }
    }

    private fun buildRefreshPendingIntent(context: Context, widgetId: Int): PendingIntent {
        val broadcast = Intent(context, ScreentimeWidgetProvider::class.java).apply {
            action = ACTION_WIDGET_REFRESH
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(widgetId))
        }
        return PendingIntent.getBroadcast(
            context,
            widgetId,
            broadcast,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildOpenUsagePendingIntent(context: Context): PendingIntent {
        val launchIntent = Intent(context, FragmentActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("fragment", AllAppsUsageFragment.FRAGMENT_ID)
        }
        return PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun setAppUsageText(
        remoteViews: RemoteViews,
        index: Int,
        list: List<AllAppsUsageFragment.Stat>,
        textViewId: Int,
        context: Context,
    ) {
        val entry = list.getOrNull(index)
        if (entry == null) {
            remoteViews.setTextViewText(textViewId, "")
            return
        }
        val durationLabel = DisplayTimeFormatter.formatCompactDuration(entry.totalTime)
        val appLabel = runCatching {
            val info = context.packageManager.getApplicationInfo(entry.packageName, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(entry.packageName)
        remoteViews.setTextViewText(textViewId, "- $durationLabel : $appLabel")
    }

    fun formatTime(timeInMillis: Long): String {
        val totalMinutes = timeInMillis / MILLIS_PER_MINUTE
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return buildString {
            if (hours > 0L) append("${hours}h")
            if (hours > 0L && minutes > 0L) append(' ')
            if (minutes > 0L) append("${minutes}m")
        }
    }

    companion object {
        private const val TAG = "ScreentimeWidgetProvider"
        private const val MILLIS_PER_MINUTE = 60_000L
        private const val MIN_DISPLAY_DURATION_MS = 180_000L
        private val ACTION_WIDGET_REFRESH = "${BuildConfig.APPLICATION_ID}.screentime.WIDGET_REFRESH"
        private val TOP_APP_SLOT_IDS = listOf(
            R.id.app_1_sm,
            R.id.app_2_sm,
            R.id.app_3_sm,
        )
    }
}
