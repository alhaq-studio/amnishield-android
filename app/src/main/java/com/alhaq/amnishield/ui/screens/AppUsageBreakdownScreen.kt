package com.alhaq.amnishield.ui.screens

import android.app.DatePickerDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.data.blockers.AppInterceptionLevel
import com.alhaq.amnishield.data.blockers.BlockRuleStatus
import com.alhaq.amnishield.data.blockers.LimitPeriod
import com.alhaq.amnishield.data.blockers.ScreenTimeLimitTrigger
import com.alhaq.amnishield.data.blockers.UnifiedBlockRule
import com.alhaq.amnishield.utils.AppDistractionCategory
import com.alhaq.amnishield.utils.FocusHabitAdvisor
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.UsageStatsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private data class DayDetail(
    val minutes: Int,
    val opens: Int,
    val hourlyMinutes: List<Int>
)

private data class PeakWindow(
    val startHour: Int,
    val endHour: Int,
    val totalMinutes: Int
)

private fun findPeakWindow(hourlyMinutes: List<Int>, windowSize: Int = 2): PeakWindow? {
    if (hourlyMinutes.size < windowSize) return null
    var bestStart = -1
    var bestSum = 0
    for (h in 0..(24 - windowSize)) {
        var sum = 0
        for (offset in 0 until windowSize) {
            sum += hourlyMinutes[h + offset]
        }
        if (sum > bestSum) {
            bestSum = sum
            bestStart = h
        }
    }
    return if (bestStart >= 0 && bestSum > 0) {
        PeakWindow(startHour = bestStart, endHour = (bestStart + windowSize) % 24, totalMinutes = bestSum)
    } else {
        null
    }
}

private fun formatHour(hour: Int): String = String.format("%02d:00", hour % 24)

private data class BreakdownSnapshot(
    val appName: String,
    val icon: Bitmap?,
    val category: AppDistractionCategory,
    val dailyDetails: Map<LocalDate, DayDetail>,
    val hourlyAvg7dMinutes: List<Int>,
    val peakWindow7d: PeakWindow?,
    val dailyHistory: List<Pair<LocalDate, Int>>,
    val activePackNames: List<String>,
    val ruleHistorySummaries: List<String>,
    val isIgnored: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUsageBreakdownScreen(
    packageName: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val loader = remember { SavedPreferencesLoader(appContext) }

    var snapshot by remember { mutableStateOf<BreakdownSnapshot?>(null) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var hourlyChartMode by remember { mutableIntStateOf(0) } // 0 = selected day, 1 = 7d avg, 2 = custom range
    var rangeStartDate by remember { mutableStateOf(LocalDate.now().minusDays(6)) }
    var rangeEndDate by remember { mutableStateOf(LocalDate.now()) }
    var refreshKey by remember { mutableIntStateOf(0) }

    val openDatePickerFor: (LocalDate, (LocalDate) -> Unit) -> Unit = { initial, onPicked ->
        val dlg = DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val picked = LocalDate.of(year, month + 1, dayOfMonth)
                if (!picked.isAfter(LocalDate.now())) {
                    onPicked(picked)
                }
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth
        )
        dlg.datePicker.maxDate = System.currentTimeMillis()
        dlg.show()
    }

    LaunchedEffect(packageName, refreshKey) {
        val loaded = withContext(Dispatchers.IO) {
            val helper = UsageStatsHelper(appContext)
            val pm = appContext.packageManager
            val appName = runCatching {
                val info = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(info).toString()
            }.getOrDefault(packageName.substringAfterLast('.'))
            val icon = runCatching {
                val drawable = pm.getApplicationIcon(packageName)
                val w = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 96
                val h = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 96
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                    val c = Canvas(bmp)
                    drawable.setBounds(0, 0, c.width, c.height)
                    drawable.draw(c)
                }
            }.getOrNull()

            val today = LocalDate.now()
            val detailsMap = mutableMapOf<LocalDate, DayDetail>()
            val hourly7dTotalMs = LongArray(24)

            // 28-day (4-week) history for the calendar heatmap + per-day drilldown
            val history = (27L downTo 0L).map { offset ->
                val date = today.minusDays(offset)
                val stat = helper.getForegroundStatsByDay(date)
                    .firstOrNull { it.packageName == packageName }
                val dayHourlyMs = LongArray(24)
                stat?.sessions?.forEach { session ->
                    val h = session.startTime.hour.coerceIn(0, 23)
                    dayHourlyMs[h] += session.durationMillis
                    if (offset < 7L) {
                        hourly7dTotalMs[h] += session.durationMillis
                    }
                }
                val mins = ((stat?.totalTime ?: 0L) / 60_000L).toInt()
                detailsMap[date] = DayDetail(
                    minutes = mins,
                    opens = stat?.sessions?.size ?: 0,
                    hourlyMinutes = dayHourlyMs.map { (it / 60_000L).toInt() }
                )
                date to mins
            }

            val hourlyAvg7d = hourly7dTotalMs.map { ((it / 7L) / 60_000L).toInt() }
            val peak7d = findPeakWindow(hourlyAvg7d, windowSize = 2)

            val allRulesForApp = loader.loadUnifiedBlockRules()
                .filter { packageName in it.appTargets.keys }
            val activeRules = allRulesForApp
                .filter { it.status == BlockRuleStatus.ACTIVE }
                .map { it.name }
            val ruleHistory = allRulesForApp.map { rule ->
                val stateLabel = when (rule.status) {
                    BlockRuleStatus.ACTIVE -> "Active"
                    BlockRuleStatus.PAUSED_UNTIL -> "Paused"
                    BlockRuleStatus.INACTIVE_MANUAL -> "Inactive"
                    BlockRuleStatus.ARCHIVED -> "Archived"
                }
                val limitSummary = buildList {
                    rule.screenTimeLimits.firstOrNull()?.let { add("${it.maxMinutes}m/${it.period.name.lowercase()}") }
                    rule.openLimits.firstOrNull()?.let { add("${it.maxLaunches} opens/${it.period.name.lowercase()}") }
                    if (rule.weeklySchedules.isNotEmpty()) add("${rule.weeklySchedules.size} schedule(s)")
                }.joinToString(" · ").ifBlank { "Always on" }
                "${rule.name} ($stateLabel) — $limitSummary"
            }

            val ignored = packageName in loader.loadIgnoredAppUsageTracker()
            val category = FocusHabitAdvisor.classifyApp(appContext, packageName)

            BreakdownSnapshot(
                appName = appName,
                icon = icon,
                category = category,
                dailyDetails = detailsMap,
                hourlyAvg7dMinutes = hourlyAvg7d,
                peakWindow7d = peak7d,
                dailyHistory = history,
                activePackNames = activeRules,
                ruleHistorySummaries = ruleHistory,
                isIgnored = ignored
            )
        }
        snapshot = loaded
    }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM") }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = snapshot?.appName ?: "App Breakdown",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        val data = snapshot
        if (data == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero identity card
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (data.icon != null) {
                                Image(
                                    bitmap = data.icon.asImageBitmap(),
                                    contentDescription = data.appName,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = data.appName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = data.category.name.lowercase().replaceFirstChar { it.uppercase() } +
                                        if (data.activePackNames.isNotEmpty()) " · ${data.activePackNames.joinToString(", ")}" else " · Unguarded",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        val today = LocalDate.now()
                        val activeDay = data.dailyDetails[selectedDate] ?: DayDetail(0, 0, List(24) { 0 })
                        val dayPillLabel = if (selectedDate == today) "Today" else selectedDate.format(DateTimeFormatter.ofPattern("d MMM"))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricPill(
                                label = dayPillLabel,
                                value = if (activeDay.minutes >= 60) "${activeDay.minutes / 60}h ${activeDay.minutes % 60}m" else "${activeDay.minutes}m",
                                modifier = Modifier.weight(1f)
                            )
                            MetricPill(
                                label = "Opens",
                                value = "${activeDay.opens}",
                                modifier = Modifier.weight(1f)
                            )
                            val avg = if (activeDay.opens > 0) activeDay.minutes / activeDay.opens else 0
                            MetricPill(
                                label = "Avg/open",
                                value = "${avg}m",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 28-day Calendar Activity Heatmap (positioned between Hero card and Hourly card)
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "28-DAY ACTIVITY HEATMAP",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val selMins = data.dailyDetails[selectedDate]?.minutes ?: 0
                            val fmt = if (selMins >= 60) "${selMins / 60}h ${selMins % 60}m" else "${selMins}m"
                            Text(
                                text = "${selectedDate.format(dateFormatter)}: $fmt",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        val maxDayMins = (data.dailyHistory.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                        val weekLabels = listOf("W1", "W2", "W3", "W4")
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            data.dailyHistory.chunked(7).forEachIndexed { rowIndex, week ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = weekLabels.getOrElse(rowIndex) { "W${rowIndex + 1}" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(22.dp)
                                    )
                                    week.forEach { dayPair ->
                                        val ratio = dayPair.second.toFloat() / maxDayMins.toFloat()
                                        val cellColor = when {
                                            dayPair.second <= 0 -> MaterialTheme.colorScheme.surfaceContainerHighest
                                            ratio < 0.25f -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                            ratio < 0.55f -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                                            ratio < 0.85f -> MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                        val isSelected = dayPair.first == selectedDate
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(cellColor)
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(
                                                            width = 2.dp,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            shape = RoundedCornerShape(6.dp)
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clickable {
                                                    selectedDate = dayPair.first
                                                    hourlyChartMode = 0
                                                }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Hourly activity chart (Selected Day | 7d Avg + Peak Window)
            item {
                val today = LocalDate.now()
                val activeDay = data.dailyDetails[selectedDate] ?: DayDetail(0, 0, List(24) { 0 })
                val rangeHourly = remember(data.dailyDetails, rangeStartDate, rangeEndDate) {
                    val start = if (rangeStartDate.isAfter(rangeEndDate)) rangeEndDate else rangeStartDate
                    val end = if (rangeEndDate.isBefore(rangeStartDate)) rangeStartDate else rangeEndDate
                    val totals = IntArray(24)
                    var dayCount = 0
                    var cursor = start
                    while (!cursor.isAfter(end) && dayCount < 365) {
                        val dayHourly = data.dailyDetails[cursor]?.hourlyMinutes
                        if (dayHourly != null) {
                            for (h in 0 until 24) {
                                totals[h] += dayHourly[h]
                            }
                        }
                        dayCount++
                        cursor = cursor.plusDays(1)
                    }
                    val divisor = dayCount.coerceAtLeast(1)
                    totals.map { it / divisor }
                }
                val displayedHourly = when (hourlyChartMode) {
                    1 -> data.hourlyAvg7dMinutes
                    2 -> rangeHourly
                    else -> activeDay.hourlyMinutes
                }
                val peakWindow = when (hourlyChartMode) {
                    1 -> data.peakWindow7d
                    2 -> findPeakWindow(rangeHourly, windowSize = 2)
                    else -> findPeakWindow(activeDay.hourlyMinutes, windowSize = 2)
                }
                val chartTitle = when (hourlyChartMode) {
                    1 -> "7D AVERAGE"
                    2 -> "RANGE AVERAGE"
                    else -> if (selectedDate == today) "TODAY" else selectedDate.format(dateFormatter).uppercase()
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = chartTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = hourlyChartMode == 0,
                                    onClick = { hourlyChartMode = 0 },
                                    label = { Text("Day", maxLines = 1) }
                                )
                                FilterChip(
                                    selected = hourlyChartMode == 1,
                                    onClick = { hourlyChartMode = 1 },
                                    label = { Text("7d Avg", maxLines = 1) }
                                )
                                FilterChip(
                                    selected = hourlyChartMode == 2,
                                    onClick = { hourlyChartMode = 2 },
                                    label = { Text("Range", maxLines = 1) }
                                )
                            }
                        }

                        if (hourlyChartMode == 2) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { openDatePickerFor(rangeStartDate) { rangeStartDate = it } }) {
                                    Text(rangeStartDate.format(dateFormatter), maxLines = 1)
                                }
                                Text("to", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { openDatePickerFor(rangeEndDate) { rangeEndDate = it } }) {
                                    Text(rangeEndDate.format(dateFormatter), maxLines = 1)
                                }
                            }
                        }

                        if (peakWindow != null) {
                            Text(
                                text = "Peak window: ${formatHour(peakWindow.startHour)} - ${formatHour(peakWindow.endHour)} (${peakWindow.totalMinutes}m${if (hourlyChartMode != 0) "/day avg" else ""})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        val barColor = MaterialTheme.colorScheme.primary
                        val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        val maxHour = (displayedHourly.maxOrNull() ?: 1).coerceAtLeast(1)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                        ) {
                            val count = 24
                            val gap = 4.dp.toPx()
                            val barWidth = (size.width - gap * (count - 1)) / count
                            for (i in 0 until count) {
                                val x = i * (barWidth + gap)
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = Offset(x, 0f),
                                    size = Size(barWidth, size.height),
                                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                )
                                val h = (displayedHourly[i].toFloat() / maxHour.toFloat()) * size.height
                                if (h > 0f) {
                                    drawRoundRect(
                                        color = barColor,
                                        topLeft = Offset(x, size.height - h),
                                        size = Size(barWidth, h),
                                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("00:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("12:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("23:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Per-app Smart Suggestion Card (based on 7-day peak window)
            val suggestedPeak = data.peakWindow7d
            if (!data.isIgnored && suggestedPeak != null && data.activePackNames.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "SMART SUGGESTION",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Most used between ${formatHour(suggestedPeak.startHour)} and ${formatHour(suggestedPeak.endHour)} (${suggestedPeak.totalMinutes}m/day avg).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                onClick = {
                                    val limitMins = suggestedPeak.totalMinutes.coerceIn(15, 60)
                                    val newRule = UnifiedBlockRule(
                                        name = "${data.appName} Limit",
                                        appTargets = mapOf(packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                                        screenTimeLimits = listOf(
                                            ScreenTimeLimitTrigger(period = LimitPeriod.DAILY, maxMinutes = limitMins)
                                        )
                                    )
                                    loader.upsertUnifiedBlockRule(newRule.sanitize())
                                    Toast.makeText(context, "Added ${limitMins}m/day limit for ${data.appName}", Toast.LENGTH_SHORT).show()
                                    refreshKey++
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("Add ${suggestedPeak.totalMinutes.coerceIn(15, 60)}m daily limit")
                            }
                        }
                    }
                }
            }

            // Rule, Limit & Ignore History Card (real persisted rule records)
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "RULE & TRACKING STATUS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (data.isIgnored) "Tracking: Ignored across all screens" else "Tracking: Active across all screens",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (data.isIgnored) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        if (data.ruleHistorySummaries.isEmpty()) {
                            Text(
                                text = "No current or archived block rules reference this app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            data.ruleHistorySummaries.forEach { summary ->
                                Text(
                                    text = "• $summary",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 1-Tap Smart Actions
            item {
                Text(
                    text = "CONTROLS",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val newRule = UnifiedBlockRule(
                                        name = "${data.appName} Daily Limit",
                                        appTargets = mapOf(packageName to AppInterceptionLevel.BLOCK_ENTIRE_APP),
                                        screenTimeLimits = listOf(
                                            ScreenTimeLimitTrigger(period = LimitPeriod.DAILY, maxMinutes = 30)
                                        )
                                    )
                                    loader.upsertUnifiedBlockRule(newRule.sanitize())
                                    Toast.makeText(context, "Added 30m/day limit for ${data.appName}", Toast.LENGTH_SHORT).show()
                                    refreshKey++
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Outlined.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Set 30m daily limit", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Creates a Unified Block Rule for ${data.appName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val current = loader.loadIgnoredAppUsageTracker().toMutableSet()
                                    if (data.isIgnored) {
                                        current.remove(packageName)
                                        Toast.makeText(context, "${data.appName} included in tracking", Toast.LENGTH_SHORT).show()
                                    } else {
                                        current.add(packageName)
                                        Toast.makeText(context, "${data.appName} ignored everywhere", Toast.LENGTH_SHORT).show()
                                    }
                                    loader.saveIgnoredAppUsageTracker(current)
                                    refreshKey++
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                if (data.isIgnored) Icons.Outlined.Shield else Icons.Outlined.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (data.isIgnored) "Include in usage tracking" else "Ignore from usage tracking",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Applies across Insights, Usage Stats, Weekly Report & Advisor",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = data.isIgnored,
                                onCheckedChange = {
                                    val current = loader.loadIgnoredAppUsageTracker().toMutableSet()
                                    if (it) current.add(packageName) else current.remove(packageName)
                                    loader.saveIgnoredAppUsageTracker(current)
                                    refreshKey++
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
