package com.alhaq.amnishield.ui.screens

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.ui.activity.SelectAppsActivity
import com.alhaq.amnishield.ui.components.InteractiveScreenTimeDonut
import com.alhaq.amnishield.utils.AccessibilityUtils
import com.alhaq.amnishield.utils.FocusHabitAdvisor
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.UsageStatsHelper
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class UsageTab { APPS, WEBSITES }
private enum class UsageRangeMode { DAY, WEEK, RANGE }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DetailedUsageScreen(
    onBack: () -> Unit,
    onOpenAppBreakdown: (packageName: String) -> Unit,
    onOpenWeeklyReport: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val loader = remember { SavedPreferencesLoader(appContext) }

    var rangeMode by remember { mutableStateOf(UsageRangeMode.DAY) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var rangeStartDate by remember { mutableStateOf(LocalDate.now().minusDays(6)) }
    var rangeEndDate by remember { mutableStateOf(LocalDate.now()) }
    var selectedTab by remember { mutableStateOf(UsageTab.APPS) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var appItems by remember { mutableStateOf<List<AppUsageItem>>(emptyList()) }
    var appTotalsMs by remember { mutableLongStateOf(0L) }
    var webItems by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var dailyBars by remember { mutableStateOf<List<Pair<LocalDate, Long>>>(emptyList()) }
    var selectedDonutKey by remember { mutableStateOf<String?>(null) }
    var appToIgnore by remember { mutableStateOf<AppUsageItem?>(null) }

    val ignoredAppsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val chosen = result.data?.getStringArrayListExtra("SELECTED_APPS") ?: return@rememberLauncherForActivityResult
            loader.saveIgnoredAppUsageTracker(chosen.toSet())
            refreshKey++
        }
    }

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

    val openDatePicker: () -> Unit = {
        openDatePickerFor(selectedDate) { picked -> selectedDate = picked }
    }

    val isAccessibilityOn = remember(selectedDate, selectedTab, rangeMode) {
        AccessibilityUtils.isAccessibilityServiceEnabled(appContext, AmniShieldAccessibilityService::class.java)
    }

    LaunchedEffect(rangeMode, selectedDate, rangeStartDate, rangeEndDate, refreshKey) {
        isLoading = true
        val effectiveStart = when (rangeMode) {
            UsageRangeMode.DAY -> selectedDate
            UsageRangeMode.WEEK -> LocalDate.now().minusDays(6)
            UsageRangeMode.RANGE -> if (rangeStartDate.isAfter(rangeEndDate)) rangeEndDate else rangeStartDate
        }
        val effectiveEnd = when (rangeMode) {
            UsageRangeMode.DAY -> selectedDate
            UsageRangeMode.WEEK -> LocalDate.now()
            UsageRangeMode.RANGE -> if (rangeStartDate.isAfter(rangeEndDate)) rangeStartDate else rangeEndDate
        }

        val result = withContext(Dispatchers.IO) {
            val helper = UsageStatsHelper(appContext)
            val excluded = UsageStatsHelper.getExcludedPackages(appContext, loader)
            val zone = java.time.ZoneId.systemDefault()
            val windowStartMs = effectiveStart.atStartOfDay(zone).toInstant().toEpochMilli()
            val windowEndMs = minOf(
                effectiveEnd.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                System.currentTimeMillis()
            )

            val stats = helper.getForegroundStatsByTimestamps(windowStartMs, windowEndMs)
                .filter { stat ->
                    stat.totalTime >= 60_000L &&
                        UsageStatsHelper.isTrackableApp(appContext, stat.packageName, excluded)
                }
                .sortedByDescending { it.totalTime }

            val totalMs = stats.sumOf { it.totalTime }
            val items = stats.map { stat ->
                val label = runCatching {
                    val info = appContext.packageManager.getApplicationInfo(stat.packageName, 0)
                    appContext.packageManager.getApplicationLabel(info).toString()
                }.getOrDefault(stat.packageName.substringAfterLast('.'))
                val mins = stat.totalTime / 60_000L
                val formatted = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
                val progress = if (totalMs > 0L) (stat.totalTime.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f
                val icon = loadDrawableBitmap(appContext, stat.packageName)
                AppUsageItem(
                    name = label,
                    packageName = stat.packageName,
                    timeFormatted = formatted,
                    progress = progress,
                    icon = icon
                )
            }

            val bars = mutableListOf<Pair<LocalDate, Long>>()
            if (rangeMode != UsageRangeMode.DAY) {
                var cursor = effectiveStart
                var count = 0
                while (!cursor.isAfter(effectiveEnd) && count < 14) {
                    val dayMs = helper.getForegroundStatsByDay(cursor)
                        .filter { UsageStatsHelper.isTrackableApp(appContext, it.packageName, excluded) }
                        .sumOf { it.totalTime }
                    bars.add(cursor to dayMs)
                    cursor = cursor.plusDays(1)
                    count++
                }
            }

            val ignoredDomains = loader.loadIgnoredWebDomains().map { it.trim().lowercase() }.toSet()
            val domains = loader.loadWebsiteUsageStats()
                .filter { (d, ms) -> ms > 0L && d.trim().lowercase() !in ignoredDomains }
                .toList()
                .sortedByDescending { it.second }

            listOf(items, totalMs, domains, bars)
        }
        @Suppress("UNCHECKED_CAST")
        appItems = result[0] as List<AppUsageItem>
        appTotalsMs = result[1] as Long
        @Suppress("UNCHECKED_CAST")
        webItems = result[2] as List<Pair<String, Long>>
        @Suppress("UNCHECKED_CAST")
        dailyBars = result[3] as List<Pair<LocalDate, Long>>
        isLoading = false
    }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM") }
    val today = LocalDate.now()
    val dateLabel = if (selectedDate == today) "Today" else selectedDate.format(dateFormatter)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Usage Stats",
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
                actions = {
                    IconButton(
                        onClick = {
                            val launch = Intent(context, SelectAppsActivity::class.java).apply {
                                putStringArrayListExtra(
                                    "PRE_SELECTED_APPS",
                                    ArrayList(loader.loadIgnoredAppUsageTracker())
                                )
                            }
                            ignoredAppsLauncher.launch(launch)
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Manage ignored apps"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Range Mode selector: Day | 7 Days | Range
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = rangeMode == UsageRangeMode.DAY,
                        onClick = { rangeMode = UsageRangeMode.DAY },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3)
                    ) {
                        Text("Day", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SegmentedButton(
                        selected = rangeMode == UsageRangeMode.WEEK,
                        onClick = { rangeMode = UsageRangeMode.WEEK },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3)
                    ) {
                        Text("7 Days", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SegmentedButton(
                        selected = rangeMode == UsageRangeMode.RANGE,
                        onClick = { rangeMode = UsageRangeMode.RANGE },
                        shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3)
                    ) {
                        Text("Range", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Date / Range Controls
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    when (rangeMode) {
                        UsageRangeMode.DAY -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { selectedDate = selectedDate.minusDays(1) }) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day")
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(onClick = openDatePicker)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DateRange,
                                        contentDescription = "Select date",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = dateLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                IconButton(
                                    onClick = { if (selectedDate.isBefore(today)) selectedDate = selectedDate.plusDays(1) },
                                    enabled = selectedDate.isBefore(today)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day")
                                }
                            }
                        }
                        UsageRangeMode.WEEK -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${today.minusDays(6).format(dateFormatter)} – ${today.format(dateFormatter)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                TextButton(onClick = onOpenWeeklyReport) {
                                    Text("Full Report", maxLines = 1)
                                }
                            }
                        }
                        UsageRangeMode.RANGE -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    }
                }
            }

            if (rangeMode != UsageRangeMode.DAY && dailyBars.isNotEmpty() && !isLoading) {
                item {
                    val maxBar = (dailyBars.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val avgMs = if (dailyBars.isNotEmpty()) dailyBars.sumOf { it.second } / dailyBars.size else 0L
                            val avgMins = avgMs / 60_000L
                            val avgLabel = if (avgMins >= 60) "${avgMins / 60}h ${avgMins % 60}m" else "${avgMins}m"
                            Text(
                                text = "AVERAGE · $avgLabel / DAY (TAP A DAY)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(84.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                dailyBars.forEach { (date, ms) ->
                                    val frac = (ms.toFloat() / maxBar.toFloat()).coerceIn(0.08f, 1f)
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                selectedDate = date
                                                rangeMode = UsageRangeMode.DAY
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height((60f * frac).dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (date == today) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                                )
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (dailyBars.size > 7) date.dayOfMonth.toString() else date.dayOfWeek.name.take(1),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Apps | Websites segmented tabs
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedTab == UsageTab.APPS,
                        onClick = { selectedTab = UsageTab.APPS },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) {
                        Text("Apps", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    SegmentedButton(
                        selected = selectedTab == UsageTab.WEBSITES,
                        onClick = { selectedTab = UsageTab.WEBSITES },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) {
                        Text("Websites", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (isLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (selectedTab == UsageTab.APPS) {
                if (appItems.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val totalMins = appTotalsMs / 60_000L
                                val centerLabel = if (totalMins >= 60) "${totalMins / 60}h ${totalMins % 60}m" else "${totalMins}m"
                                InteractiveScreenTimeDonut(
                                    totalDurationFormatted = centerLabel,
                                    apps = appItems.take(6),
                                    selectedAppPackage = selectedDonutKey,
                                    onAppSelected = { pkg -> selectedDonutKey = pkg }
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = "TRACKED APPS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    items(appItems, key = { it.packageName }) { item ->
                        val category = remember(item.packageName) {
                            FocusHabitAdvisor.classifyApp(appContext, item.packageName)
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { onOpenAppBreakdown(item.packageName) },
                                    onLongClick = { appToIgnore = item }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                if (item.icon != null) {
                                    Image(
                                        bitmap = item.icon.asImageBitmap(),
                                        contentDescription = item.name,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = item.name.take(1).uppercase(),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = item.timeFormatted,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { item.progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                    if (category != com.alhaq.amnishield.utils.AppDistractionCategory.OTHER) {
                                        Text(
                                            text = category.name.lowercase().replaceFirstChar { it.uppercase() },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        EmptyUsageCard(
                            title = "No tracked app usage",
                            subtitle = "No non-ignored launchable apps had usage on $dateLabel."
                        )
                    }
                }
            } else {
                if (!isAccessibilityOn) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = "Accessibility Service is paused. Enable it to record live website domain usage.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                if (webItems.isNotEmpty()) {
                    val totalWeb = webItems.sumOf { it.second }.coerceAtLeast(1L)
                    items(webItems, key = { it.first }) { (domain, ms) ->
                        val mins = ms / 60_000L
                        val label = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
                        val progress = (ms.toFloat() / totalWeb.toFloat()).coerceIn(0f, 1f)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = domain,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                }
                            }
                        }
                    }
                } else {
                    item {
                        EmptyUsageCard(
                            title = "No website activity recorded",
                            subtitle = "Visited browser domains appear here once Accessibility tracking is active."
                        )
                    }
                }
            }
        }
    }

    val pendingIgnore = appToIgnore
    if (pendingIgnore != null) {
        AlertDialog(
            onDismissRequest = { appToIgnore = null },
            title = { Text("Add to ignore list?") },
            text = {
                Text("${pendingIgnore.name} will be ignored across Insights, Usage Stats, Weekly Report, and Smart Focus Insights.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = loader.loadIgnoredAppUsageTracker().toMutableSet()
                        updated.add(pendingIgnore.packageName)
                        loader.saveIgnoredAppUsageTracker(updated)
                        Toast.makeText(context, "${pendingIgnore.name} added to ignore list", Toast.LENGTH_SHORT).show()
                        appToIgnore = null
                        refreshKey++
                    }
                ) {
                    Text("Add to ignore list")
                }
            },
            dismissButton = {
                TextButton(onClick = { appToIgnore = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun EmptyUsageCard(title: String, subtitle: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun loadDrawableBitmap(context: Context, packageName: String): Bitmap? {
    return runCatching {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 96
        val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 96
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bitmap
    }.getOrNull()
}
