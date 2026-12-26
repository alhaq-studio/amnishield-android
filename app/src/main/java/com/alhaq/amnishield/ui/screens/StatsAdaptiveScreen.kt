package com.alhaq.amnishield.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.state.ScreenTimeDay
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.AppHabitSignal
import com.alhaq.amnishield.utils.BlockingStatsManager
import com.alhaq.amnishield.utils.FocusHabitAdvisor
import com.alhaq.amnishield.utils.FocusRecommendation
import com.alhaq.amnishield.utils.HabitSnapshot
import com.alhaq.amnishield.utils.NotificationInboxStore
import com.alhaq.amnishield.utils.ReelsStatsManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ScreenTimeCalculator
import com.alhaq.amnishield.utils.UsageStatsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StatsAdaptiveScreen(
    state: AmniShieldState,
    viewModel: AmniShieldViewModel,
    onOpenNotifications: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenReelsMetrics: () -> Unit = {},
    onOpenWeeklyReport: () -> Unit = {},
    onOpenDetailedUsage: (targetPackage: String?) -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val loader = remember { SavedPreferencesLoader(appContext) }
    val coroutineScope = rememberCoroutineScope()

    var todayScreenTimeMs by remember { mutableLongStateOf(0L) }
    var weeklyStats by remember { mutableStateOf<List<ScreenTimeDay>>(emptyList()) }
    var distractionsBlocked by remember { mutableIntStateOf(0) }
    var focusTime by remember { mutableStateOf("0m") }
    var totalReelsWatched by remember { mutableIntStateOf(0) }
    var averageWatchSeconds by remember { mutableIntStateOf(0) }
    var totalReelsWatchTimeFormatted by remember { mutableStateOf("0s") }
    var reelsWeeklyTrend by remember { mutableStateOf<List<Int>>(emptyList()) }
    var topApps by remember { mutableStateOf<List<AppUsageItem>>(emptyList()) }
    var isAppUsageTrackingEnabled by remember { mutableStateOf(loader.isAppUsageTrackingEnabled(true)) }
    var isWebsiteUsageTrackingEnabled by remember { mutableStateOf(loader.isWebsiteUsageTrackingEnabled(true)) }
    var totalWebBrowsingTime by remember { mutableStateOf("0m") }
    var topWebDomain by remember { mutableStateOf<String?>(null) }
    var topWebDomainTime by remember { mutableStateOf<String?>(null) }
    var activeWebDomainsCount by remember { mutableIntStateOf(0) }
    var webDomainProportions by remember { mutableStateOf<List<Pair<String, Float>>>(emptyList()) }
    var userName by remember { mutableStateOf(loader.getProfileName()) }
    var userGoalMinutes by remember { mutableIntStateOf(loader.getProfileGoalMinutes()) }
    var unreadNotificationsCount by remember { mutableIntStateOf(0) }
    var recommendations by remember { mutableStateOf<List<FocusRecommendation>>(emptyList()) }

    fun refreshStats() {
        userName = loader.getProfileName()
        userGoalMinutes = loader.getProfileGoalMinutes()
        isAppUsageTrackingEnabled = loader.isAppUsageTrackingEnabled(true)
        isWebsiteUsageTrackingEnabled = loader.isWebsiteUsageTrackingEnabled(true)
        coroutineScope.launch {
            runCatching {
                val snapshot = withContext(Dispatchers.IO) {
                    loadRealStatsSnapshot(appContext, loader)
                }
                todayScreenTimeMs = snapshot.todayScreenTimeMs
                weeklyStats = snapshot.weeklyStats
                distractionsBlocked = snapshot.distractionsBlocked
                focusTime = snapshot.focusTime
                totalReelsWatched = snapshot.totalReelsWatched
                averageWatchSeconds = snapshot.averageWatchSeconds
                totalReelsWatchTimeFormatted = snapshot.totalReelsWatchTimeFormatted
                reelsWeeklyTrend = snapshot.reelsWeeklyTrend
                topApps = snapshot.topApps
                totalWebBrowsingTime = snapshot.totalWebBrowsingTime
                topWebDomain = snapshot.topWebDomain
                topWebDomainTime = snapshot.topWebDomainTime
                activeWebDomainsCount = snapshot.activeWebDomainsCount
                webDomainProportions = snapshot.webDomainProportions
                unreadNotificationsCount = snapshot.unreadNotificationsCount
                recommendations = snapshot.recommendations
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshStats()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshStats()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Insights",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Surface(
                    shape = CircleShape,
                    color = if (state.isMainServiceEnabled) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.isMainServiceEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                        )
                        Text(
                            text = if (state.isMainServiceEnabled) "Active" else "Paused",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.isMainServiceEnabled) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onOpenNotifications) {
                    BadgedBox(
                        badge = {
                            if (unreadNotificationsCount > 0) {
                                Badge {
                                    Text(
                                        text = if (unreadNotificationsCount > 99) "99+" else "$unreadNotificationsCount"
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = "Notifications",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val profileBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                    initialValue = null,
                    state.profileImageUri
                ) {
                    value = withContext(Dispatchers.IO) {
                        state.profileImageUri?.let { path ->
                            runCatching {
                                val file = java.io.File(path)
                                if (file.exists()) {
                                    android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                                } else null
                            }.getOrNull()
                        }
                    }
                }
                val initials = remember(userName) {
                    userName.trim()
                        .split(Regex("\\s+"))
                        .filter { it.isNotEmpty() }
                        .take(2)
                        .joinToString("") { it.first().uppercase() }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable(onClick = onOpenProfile),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = profileBitmap
                    if (bmp != null) {
                        androidx.compose.foundation.Image(
                            bitmap = bmp,
                            contentDescription = "Profile",
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (initials.isNotBlank()) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = "Profile",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            StatsScreen(
                todayScreenTimeMs = todayScreenTimeMs,
                weeklyStats = weeklyStats,
                distractionsBlocked = distractionsBlocked,
                focusTime = focusTime,
                totalReelsWatched = totalReelsWatched,
                averageWatchSeconds = averageWatchSeconds,
                totalReelsWatchTimeFormatted = totalReelsWatchTimeFormatted,
                reelsWeeklyTrend = reelsWeeklyTrend,
                topApps = topApps,
                isAppUsageTrackingEnabled = isAppUsageTrackingEnabled,
                totalWebBrowsingTime = totalWebBrowsingTime,
                topWebDomain = topWebDomain,
                topWebDomainTime = topWebDomainTime,
                activeWebDomainsCount = activeWebDomainsCount,
                webDomainProportions = webDomainProportions,
                isWebsiteUsageTrackingEnabled = isWebsiteUsageTrackingEnabled,
                userName = userName,
                userGoalMinutes = userGoalMinutes,
                recommendations = recommendations,
                onApplyRecommendation = { rec ->
                    coroutineScope.launch {
                        withContext(Dispatchers.IO) {
                            loader.upsertUnifiedBlockRule(rec.suggestedRule.sanitize())
                        }
                        refreshStats()
                    }
                },
                onDismissRecommendation = { recId ->
                    val prefs = appContext.getSharedPreferences("focus_advisor_prefs", Context.MODE_PRIVATE)
                    val updated = prefs.getStringSet("dismissed_ids", emptySet()).orEmpty().toMutableSet()
                    updated.add(recId)
                    prefs.edit().putStringSet("dismissed_ids", updated).apply()
                    recommendations = recommendations.filterNot { it.id == recId }
                },
                onEnableAppUsageTracking = {
                    loader.setAppUsageTrackingEnabled(true)
                    loader.setUsageTrackerFeatureEnabled(true)
                    viewModel.setAppUsageTrackingEnabled(true)
                    isAppUsageTrackingEnabled = true
                    refreshStats()
                },
                onEnableWebsiteUsageTracking = {
                    loader.setWebsiteUsageTrackingEnabled(true)
                    viewModel.setWebsiteUsageTrackingEnabled(true)
                    isWebsiteUsageTrackingEnabled = true
                    refreshStats()
                },
                onRefresh = { refreshStats() },
                onViewDetailedUsage = { onOpenDetailedUsage(null) },
                onViewWeeklyReport = onOpenWeeklyReport,
                onViewWebUsageDetails = { onOpenDetailedUsage(null) },
                onViewReelsMetrics = onOpenReelsMetrics,
                onAppClick = { pkg -> onOpenDetailedUsage(pkg) }
            )
        }
    }
}

private data class RealStatsSnapshot(
    val todayScreenTimeMs: Long,
    val weeklyStats: List<ScreenTimeDay>,
    val distractionsBlocked: Int,
    val focusTime: String,
    val totalReelsWatched: Int,
    val averageWatchSeconds: Int,
    val totalReelsWatchTimeFormatted: String,
    val reelsWeeklyTrend: List<Int>,
    val topApps: List<AppUsageItem>,
    val totalWebBrowsingTime: String,
    val topWebDomain: String?,
    val topWebDomainTime: String?,
    val activeWebDomainsCount: Int,
    val webDomainProportions: List<Pair<String, Float>>,
    val unreadNotificationsCount: Int,
    val recommendations: List<FocusRecommendation>
)

private fun loadRealStatsSnapshot(
    context: Context,
    loader: SavedPreferencesLoader
): RealStatsSnapshot {
    val startTime = ScreenTimeCalculator.getStartOfDayMillis(0)
    val endTime = System.currentTimeMillis()

    val todayScreenTime = ScreenTimeCalculator.getTodayScreenTime(context)
    val weeklyStatsList = ScreenTimeCalculator.getWeeklyScreenTime(context)

    val usageStatsHelper = UsageStatsHelper(context)
    val statsList = usageStatsHelper.getForegroundStatsByTimestamps(startTime, endTime)
    val excludedPackages = UsageStatsHelper.getExcludedPackages(context, loader)
    val ignoredByUser = loader.loadIgnoredAppUsageTracker()

    val trackableStats = statsList
        .filter { stat ->
            UsageStatsHelper.isTrackableApp(context, stat.packageName, excludedPackages)
        }
        .sortedByDescending { it.totalTime }

    val resolvedApps = trackableStats
        .take(5)
        .map { appStat ->
            val appName = runCatching {
                val appInfo = context.packageManager.getApplicationInfo(appStat.packageName, 0)
                context.packageManager.getApplicationLabel(appInfo).toString()
            }.getOrDefault(appStat.packageName)
            val appMins = appStat.totalTime / (1000 * 60)
            val appTimeFormatted = if (appMins >= 60) "${appMins / 60}h ${appMins % 60}m" else "${appMins}m"
            val progress = (appMins.toFloat() / 120f).coerceIn(0f, 1f)
            AppUsageItem(
                name = appName,
                packageName = appStat.packageName,
                timeFormatted = appTimeFormatted,
                progress = progress,
                icon = loadAppIconBitmap(context, appStat.packageName)
            )
        }

    val blockStats = BlockingStatsManager.getInstance(context).getTodayStats()
    val totalBlocks = blockStats.appBlocksCount + blockStats.keywordBlocksCount + blockStats.viewBlocksCount
    val focusTimeFormatted = formatStatsMinutes(blockStats.totalFocusMinutes)

    val reelsSummary = ReelsStatsManager.getInstance(context).getFullMetricsSummary()
    val reelsWatchSec = reelsSummary.totalWatchTimeTodaySeconds
    val reelsWatchMins = reelsWatchSec / 60
    val reelsWatchRem = reelsWatchSec % 60
    val formattedReelsTime = if (reelsWatchMins > 0) "${reelsWatchMins}m ${reelsWatchRem}s" else "${reelsWatchRem}s"

    val ignoredDomains = loader.loadIgnoredWebDomains().map { it.trim().lowercase() }.toSet()
    val domainStats = loader.loadWebsiteUsageStats()
        .filter { (domain, _) -> domain.trim().lowercase() !in ignoredDomains }
    val totalWebMillis = domainStats.values.sum()
    val totalWebHours = totalWebMillis / (1000 * 60 * 60)
    val totalWebMins = (totalWebMillis % (1000 * 60 * 60)) / (1000 * 60)
    val totalWebFormatted = if (totalWebHours > 0) "${totalWebHours}h ${totalWebMins}m" else "${totalWebMins}m"

    val topDomainEntry = domainStats.entries.maxByOrNull { it.value }
    val (topDomain, topDomainTime) = if (topDomainEntry != null && topDomainEntry.value > 0) {
        val mins = topDomainEntry.value / (1000 * 60)
        val formatted = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
        topDomainEntry.key to formatted
    } else {
        null to null
    }
    val domainProportions = if (totalWebMillis > 0) {
        domainStats.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key to (it.value.toFloat() / totalWebMillis.toFloat()) }
    } else {
        emptyList()
    }

    val unreadCount = runCatching { NotificationInboxStore.getUnreadCount(context) }.getOrDefault(0)

    val advisorRecommendations = if (loader.isSmartRecommendationsEnabled()) {
        val advisorPrefs = context.getSharedPreferences("focus_advisor_prefs", Context.MODE_PRIVATE)
        val dismissedIds = advisorPrefs.getStringSet("dismissed_ids", emptySet()).orEmpty()
        val habitSignals = trackableStats
            .map { appStat ->
                val appName = runCatching {
                    val appInfo = context.packageManager.getApplicationInfo(appStat.packageName, 0)
                    context.packageManager.getApplicationLabel(appInfo).toString()
                }.getOrDefault(appStat.packageName)
                AppHabitSignal(
                    packageName = appStat.packageName,
                    appName = appName,
                    todayMinutes = (appStat.totalTime / 60_000L).toInt(),
                    launchesToday = appStat.sessions.size,
                    category = FocusHabitAdvisor.classifyApp(context, appStat.packageName, excludedPackages)
                )
            }
        val topDomainMins = ((topDomainEntry?.value ?: 0L) / 60_000L).toInt()
        FocusHabitAdvisor.analyze(
            HabitSnapshot(
                apps = habitSignals,
                reelsWatchedToday = reelsSummary.totalScrolledToday,
                reelsWatchMinutesToday = (reelsWatchSec / 60L).toInt(),
                topWebDomain = topDomain,
                topWebDomainMinutes = topDomainMins,
                existingRules = loader.loadUnifiedBlockRules(),
                dismissedIds = dismissedIds,
                ignoredPackages = ignoredByUser + excludedPackages
            )
        ).filter { it.scope == com.alhaq.amnishield.utils.RecommendationScope.BLOCKING }
    } else {
        emptyList()
    }

    return RealStatsSnapshot(
        todayScreenTimeMs = todayScreenTime,
        weeklyStats = weeklyStatsList,
        distractionsBlocked = totalBlocks,
        focusTime = focusTimeFormatted,
        totalReelsWatched = reelsSummary.totalScrolledToday,
        averageWatchSeconds = reelsSummary.avgWatchTimePerReelSeconds,
        totalReelsWatchTimeFormatted = formattedReelsTime,
        reelsWeeklyTrend = reelsSummary.dailyRecords.map { it.totalScrolled },
        topApps = resolvedApps,
        totalWebBrowsingTime = totalWebFormatted,
        topWebDomain = topDomain,
        topWebDomainTime = topDomainTime,
        activeWebDomainsCount = domainStats.size,
        webDomainProportions = domainProportions,
        unreadNotificationsCount = unreadCount,
        recommendations = advisorRecommendations
    )
}

private fun formatStatsMinutes(minutes: Long): String {
    return if (minutes >= 60) {
        "${minutes / 60}h ${minutes % 60}m"
    } else {
        "${minutes}m"
    }
}

private fun loadAppIconBitmap(context: Context, packageName: String): Bitmap? {
    return runCatching {
        val iconDrawable = context.packageManager.getApplicationIcon(packageName)
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        iconDrawable.setBounds(0, 0, size, size)
        iconDrawable.draw(canvas)
        bitmap
    }.getOrNull()
}
