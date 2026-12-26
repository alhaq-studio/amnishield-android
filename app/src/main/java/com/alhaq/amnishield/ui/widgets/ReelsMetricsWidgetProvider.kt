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
import com.alhaq.amnishield.data.blockers.ReelsLimitMode
import com.alhaq.amnishield.ui.activity.MainActivity
import com.alhaq.amnishield.utils.SavedPreferencesLoader

/**
 * App widget displaying daily Reels scroll count, configured limit usage, and blocker status.
 */
class ReelsMetricsWidgetProvider : AppWidgetProvider() {

    private data class ReelsSnapshot(
        val scrolledToday: Int,
        val dailyLimit: Int,
        val blockerActive: Boolean
    )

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
        val action = intent.action
        if (action != ACTION_WIDGET_REFRESH && action != AppWidgetManager.ACTION_APPWIDGET_UPDATE) {
            return
        }
        val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS) ?: return
        val manager = AppWidgetManager.getInstance(context)
        for (id in ids) {
            renderWidget(context, manager, id)
        }
    }

    private fun renderWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int
    ) {
        runCatching {
            val snapshot = readSnapshot(context)
            val remoteViews = RemoteViews(context.packageName, R.layout.widget_reels_metrics).apply {
                setTextViewText(R.id.txt_reels_scrolled_count, "${snapshot.scrolledToday} Reels")
                setTextViewText(R.id.txt_reels_limit_info, formatLimitSummary(snapshot))
                setTextViewText(
                    R.id.txt_reels_status_badge,
                    if (snapshot.blockerActive) BADGE_ACTIVE else BADGE_PAUSED
                )
                setOnClickPendingIntent(
                    R.id.refresh_reels_stats,
                    buildRefreshPendingIntent(context, widgetId)
                )

                val openMetrics = buildMetricsPendingIntent(context, widgetId)
                setOnClickPendingIntent(R.id.txt_reels_scrolled_count, openMetrics)
                setOnClickPendingIntent(R.id.txt_reels_limit_info, openMetrics)
            }
            manager.updateAppWidget(widgetId, remoteViews)
        }.onFailure { error ->
            Log.e(LOG_TAG, "Failed to refresh reels metrics widget $widgetId", error)
        }
    }

    private fun readSnapshot(context: Context): ReelsSnapshot {
        val loader = SavedPreferencesLoader(context)
        val reelsConfig = loader.loadAlwaysOnShieldsConfig().reels
        val countLimit = if (reelsConfig.enabled && reelsConfig.limitMode == ReelsLimitMode.LIMIT_BY_COUNT) {
            reelsConfig.dailyReelLimit
        } else {
            0
        }
        return ReelsSnapshot(
            scrolledToday = loader.getReelsScrolledToday(),
            dailyLimit = countLimit,
            blockerActive = loader.isReelBlockerEnabled()
        )
    }

    private fun formatLimitSummary(snapshot: ReelsSnapshot): String {
        if (snapshot.dailyLimit <= 0) return LABEL_NO_LIMIT
        val usedPercent = ((snapshot.scrolledToday.toFloat() / snapshot.dailyLimit) * 100f).toInt()
        return "Limit: ${snapshot.dailyLimit} \u2022 $usedPercent% Used"
    }

    private fun buildRefreshPendingIntent(context: Context, widgetId: Int): PendingIntent {
        val refreshIntent = Intent(context, ReelsMetricsWidgetProvider::class.java).apply {
            action = ACTION_WIDGET_REFRESH
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(widgetId))
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, widgetId, refreshIntent, flags)
    }

    private fun buildMetricsPendingIntent(context: Context, widgetId: Int): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAVIGATE_TO, DEST_REELS_METRICS)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, widgetId, openIntent, flags)
    }

    companion object {
        private const val LOG_TAG = "ReelsMetricsWidget"
        private const val EXTRA_NAVIGATE_TO = "navigate_to"
        private const val DEST_REELS_METRICS = "reels_metrics"
        private const val BADGE_ACTIVE = "ACTIVE"
        private const val BADGE_PAUSED = "PAUSED"
        private const val LABEL_NO_LIMIT = "No Daily Limit Set"
        private val ACTION_WIDGET_REFRESH = "${BuildConfig.APPLICATION_ID}.reels.WIDGET_REFRESH"
    }
}
