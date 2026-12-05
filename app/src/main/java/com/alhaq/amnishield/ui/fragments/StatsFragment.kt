package com.alhaq.amnishield.ui.fragments

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityOptionsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alhaq.amnishield.R
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.activity.MainActivity
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment
import com.alhaq.amnishield.ui.screens.AppUsageItem
import com.alhaq.amnishield.ui.screens.StatsScreen
import com.alhaq.amnishield.ui.state.ScreenTimeDay
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.BlockingStatsManager
import com.alhaq.amnishield.utils.ScreenTimeCalculator
import com.alhaq.amnishield.utils.UsageStatsHelper
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

import androidx.lifecycle.ViewModelProvider
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class StatsFragment : Fragment() {

    private val premiumManager by lazy { PremiumManager.getInstance(requireContext()) }
    private val savedPreferencesLoader by lazy { SavedPreferencesLoader(requireContext()) }
    private lateinit var viewModel: AmniShieldViewModel

    // Compose States
    private val isAppUsageTrackingState = mutableStateOf(true)
    private val todayScreenTimeMsState = mutableLongStateOf(0L)
    private val weeklyStatsState = mutableStateListOf<ScreenTimeDay>()
    private val distractionsBlockedState = mutableStateOf(0)
    private val focusTimeState = mutableStateOf("0m")
    private val totalReelsWatchedState = mutableStateOf(0)
    private val averageWatchSecondsState = mutableStateOf(0)
    private val totalReelsWatchTimeFormattedState = mutableStateOf("0m")
    private val reelsWeeklyTrendState = mutableStateListOf<Int>()
    private val isWebsiteUsageTrackingState = mutableStateOf(true)
    private val totalWebBrowsingTimeState = mutableStateOf("0m")
    private val topWebDomainState = mutableStateOf<String?>(null)
    private val topWebDomainTimeState = mutableStateOf<String?>(null)
    private val activeWebDomainsCountState = mutableStateOf(0)
    private val webDomainProportionsState = mutableStateListOf<Pair<String, Float>>()
    private val topAppsState = mutableStateListOf<AppUsageItem>()
    private val userNameState = mutableStateOf("Guardian")
    private val userGoalMinutesState = mutableIntStateOf(180)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(this)[AmniShieldViewModel::class.java]
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setContent {
                val activeTheme = com.alhaq.amnishield.utils.ThemeUtils.resolveAppTheme(requireContext())
                viewModel.updateTheme(activeTheme)
                val state by viewModel.state.collectAsState()
                AmniShieldTheme(appTheme = activeTheme) {
                    StatsScreen(
                        todayScreenTimeMs = todayScreenTimeMsState.longValue,
                        weeklyStats = weeklyStatsState,
                        distractionsBlocked = distractionsBlockedState.value,
                        focusTime = focusTimeState.value,
                        totalReelsWatched = totalReelsWatchedState.value,
                        averageWatchSeconds = averageWatchSecondsState.value,
                        totalReelsWatchTimeFormatted = totalReelsWatchTimeFormattedState.value,
                        reelsWeeklyTrend = reelsWeeklyTrendState,
                        topApps = topAppsState,
                        isAppUsageTrackingEnabled = isAppUsageTrackingState.value,
                        totalWebBrowsingTime = totalWebBrowsingTimeState.value,
                        topWebDomain = topWebDomainState.value,
                        topWebDomainTime = topWebDomainTimeState.value,
                        activeWebDomainsCount = activeWebDomainsCountState.value,
                        webDomainProportions = webDomainProportionsState,
                        isWebsiteUsageTrackingEnabled = isWebsiteUsageTrackingState.value,
                        userName = userNameState.value,
                        userGoalMinutes = userGoalMinutesState.intValue,
                        onEnableAppUsageTracking = {
                            savedPreferencesLoader.setAppUsageTrackingEnabled(true)
                            isAppUsageTrackingState.value = true
                            loadStats()
                        },
                        onEnableWebsiteUsageTracking = {
                            savedPreferencesLoader.setWebsiteUsageTrackingEnabled(true)
                            isWebsiteUsageTrackingState.value = true
                            loadStats()
                        },
                        onRefresh = { loadStats() },
                        onViewDetailedUsage = {
                            val intent = Intent(requireContext(), FragmentActivity::class.java)
                            intent.putExtra("fragment", AllAppsUsageFragment.FRAGMENT_ID)
                            val options = ActivityOptionsCompat.makeCustomAnimation(
                                requireContext(),
                                R.anim.fade_in,
                                R.anim.fade_out
                            )
                            startActivity(intent, options.toBundle())
                        },
                        onViewWebUsageDetails = {
                            val intent = Intent(requireContext(), FragmentActivity::class.java)
                            intent.putExtra("fragment", AllAppsUsageFragment.FRAGMENT_ID)
                            val options = ActivityOptionsCompat.makeCustomAnimation(
                                requireContext(),
                                R.anim.fade_in,
                                R.anim.fade_out
                            )
                            startActivity(intent, options.toBundle())
                        },
                        onViewReelsMetrics = {
                            val intent = Intent(requireContext(), FragmentActivity::class.java)
                            intent.putExtra("feature_type", "reels_metrics")
                            val options = ActivityOptionsCompat.makeCustomAnimation(
                                requireContext(),
                                R.anim.fade_in,
                                R.anim.fade_out
                            )
                            startActivity(intent, options.toBundle())
                        },
                        onAppClick = { packageName ->
                            val intent = Intent(requireContext(), FragmentActivity::class.java)
                            intent.putExtra("fragment", AllAppsUsageFragment.FRAGMENT_ID)
                            intent.putExtra("target_package_name", packageName)
                            val options = ActivityOptionsCompat.makeCustomAnimation(
                                requireContext(),
                                R.anim.fade_in,
                                R.anim.fade_out
                            )
                            startActivity(intent, options.toBundle())
                        }
                    )
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadStats()
    }

    override fun onResume() {
        super.onResume()
        loadStats()
    }

    private fun showPremiumUpsell() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.premium_required_title)
            .setMessage(getString(R.string.premium_required_message))
            .setPositiveButton(R.string.premium_view_plans) { _, _ ->
                val intent = Intent(requireContext(), FragmentActivity::class.java).apply {
                    putExtra("feature_type", "premium_features")
                }
                startActivity(intent)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun loadStats() {
        userNameState.value = savedPreferencesLoader.getProfileName()
        userGoalMinutesState.intValue = savedPreferencesLoader.getProfileGoalMinutes()
        isAppUsageTrackingState.value = savedPreferencesLoader.isAppUsageTrackingEnabled(true)
        lifecycleScope.launch {
            context?.let { ctx ->
                try {
                    val usageStatsHelper = UsageStatsHelper(ctx)

                    withContext(Dispatchers.IO) {
                        val startTime = ScreenTimeCalculator.getStartOfDayMillis(0)
                        val endTime = System.currentTimeMillis()

                        // Calculate accurate midnight-aligned device screen time
                        val todayScreenTime = ScreenTimeCalculator.getTodayScreenTime(ctx)
                        val weeklyStatsList = ScreenTimeCalculator.getWeeklyScreenTime(ctx)

                        val statsList = usageStatsHelper.getForegroundStatsByTimestamps(startTime, endTime)

                        // 1. Gather all launcher packages
                        val launcherIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
                        val resolveInfos = ctx.packageManager.queryIntentActivities(launcherIntent, 0)
                        val launcherPackages = resolveInfos.map { it.activityInfo.packageName }.toSet()

                        val systemPackages = setOf(
                            "android",
                            "com.android.systemui",
                            "com.android.settings",
                            "com.google.android.gms",
                            "com.google.android.inputmethod.latin",
                            "com.sec.android.inputmethod",
                            ctx.packageName
                        )

                        // 2. Filter stats: ignore system and launcher apps, and require a launch intent (user-facing)
                        val filteredStats = statsList.filter { stat ->
                            val pkg = stat.packageName
                            !systemPackages.contains(pkg) &&
                            !launcherPackages.contains(pkg) &&
                            pkg.isNotBlank() &&
                            ctx.packageManager.getLaunchIntentForPackage(pkg) != null
                        }

                        val sortedApps = filteredStats.sortedByDescending { it.totalTime }.take(5)

                        // 3. Resolve app labels and load icons on IO thread
                        val resolvedApps = sortedApps.map { appStat ->
                            val appName = try {
                                val appInfo = ctx.packageManager.getApplicationInfo(appStat.packageName, 0)
                                ctx.packageManager.getApplicationLabel(appInfo).toString()
                            } catch (e: Exception) {
                                appStat.packageName
                            }
                            val appTime = appStat.totalTime / (1000 * 60)
                            val appTimeFormatted = if (appTime >= 60) "${appTime / 60}h ${appTime % 60}m" else "${appTime}m"
                            val progress = (appTime.toFloat() / 120f).coerceIn(0f, 1f)
                            
                            val iconBitmap = getAppIconBitmap(ctx, appStat.packageName)
                            
                            AppUsageItem(appName, appStat.packageName, appTimeFormatted, progress, iconBitmap)
                        }

                        withContext(Dispatchers.Main) {
                            // Update screen time states
                            todayScreenTimeMsState.longValue = todayScreenTime
                            weeklyStatsState.clear()
                            weeklyStatsState.addAll(weeklyStatsList)

                            // Update blocking stats
                            val blockStats = BlockingStatsManager.getInstance(ctx).getTodayStats()
                            val totalBlocks = blockStats.appBlocksCount + blockStats.keywordBlocksCount + blockStats.viewBlocksCount
                            distractionsBlockedState.value = totalBlocks
                            focusTimeState.value = formatMinutes(blockStats.totalFocusMinutes)

                            // Update reels stats
                            val reelsStatsManager = com.alhaq.amnishield.utils.ReelsStatsManager.getInstance(ctx)
                            val reelsSummary = reelsStatsManager.getFullMetricsSummary()
                            val reelsScrolled = reelsSummary.totalScrolledToday
                            val reelsWatchTime = reelsSummary.totalWatchTimeTodaySeconds
                            val avgWatch = reelsSummary.avgWatchTimePerReelSeconds
                            val reelsWatchMins = reelsWatchTime / 60
                            val reelsWatchSecRemainder = reelsWatchTime % 60
                            totalReelsWatchTimeFormattedState.value = if (reelsWatchMins > 0) "${reelsWatchMins}m ${reelsWatchSecRemainder}s" else "${reelsWatchSecRemainder}s"

                            totalReelsWatchedState.value = reelsScrolled
                            averageWatchSecondsState.value = avgWatch
                            reelsWeeklyTrendState.clear()
                            reelsWeeklyTrendState.addAll(reelsSummary.dailyRecords.map { it.totalScrolled })

                            // Update web browsing stats
                            isWebsiteUsageTrackingState.value = savedPreferencesLoader.isWebsiteUsageTrackingEnabled(true)
                            val domainStats = savedPreferencesLoader.loadWebsiteUsageStats()
                            val totalWebMillis = domainStats.values.sum()
                            val totalWebHours = totalWebMillis / (1000 * 60 * 60)
                            val totalWebMins = (totalWebMillis % (1000 * 60 * 60)) / (1000 * 60)
                            totalWebBrowsingTimeState.value = if (totalWebHours > 0) "${totalWebHours}h ${totalWebMins}m" else "${totalWebMins}m"

                            val topDomainEntry = domainStats.entries.maxByOrNull { it.value }
                            if (topDomainEntry != null && topDomainEntry.value > 0) {
                                topWebDomainState.value = topDomainEntry.key
                                val topMins = topDomainEntry.value / (1000 * 60)
                                topWebDomainTimeState.value = if (topMins >= 60) "${topMins / 60}h ${topMins % 60}m" else "${topMins}m"
                            } else {
                                topWebDomainState.value = null
                                topWebDomainTimeState.value = null
                            }
                            activeWebDomainsCountState.value = domainStats.size

                            webDomainProportionsState.clear()
                            if (totalWebMillis > 0) {
                                val proportions = domainStats.entries
                                    .sortedByDescending { it.value }
                                    .take(3)
                                    .map { it.key to (it.value.toFloat() / totalWebMillis.toFloat()) }
                                webDomainProportionsState.addAll(proportions)
                            }

                            topAppsState.clear()
                            topAppsState.addAll(resolvedApps)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("StatsFragment", "Error loading stats", e)
                }
            }
        }
    }

    private fun formatMinutes(minutes: Long): String {
        return if (minutes >= 60) {
            val hours = minutes / 60
            val remMins = minutes % 60
            "${hours}h ${remMins}m"
        } else {
            "${minutes}m"
        }
    }

    private fun getAppIconBitmap(context: android.content.Context, packageName: String): android.graphics.Bitmap? {
        return try {
            val pm = context.packageManager
            val iconDrawable = pm.getApplicationIcon(packageName)
            val size = 96
            val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            iconDrawable.setBounds(0, 0, size, size)
            iconDrawable.draw(canvas)
            bitmap
        } catch (e: Exception) {
            null
        }
    }
}
