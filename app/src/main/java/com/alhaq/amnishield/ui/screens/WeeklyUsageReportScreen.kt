package com.alhaq.amnishield.ui.screens

import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ReportMetricMode {
    SCREEN_TIME,
    TIMES_OPENED,
    INTERCEPTIONS
}

data class WeeklyAppReportEntry(
    val packageName: String,
    val appName: String,
    val iconDrawable: Drawable?,
    val currentWeekMinutes: Int,
    val previousWeekMinutes: Int,
    val currentWeekOpens: Int,
    val currentWeekInterceptions: Int
) {
    val deltaMinutes: Int get() = currentWeekMinutes - previousWeekMinutes
    val deltaPercent: Int
        get() = if (previousWeekMinutes <= 0) {
            if (currentWeekMinutes > 0) 100 else 0
        } else {
            (((currentWeekMinutes - previousWeekMinutes).toFloat() / previousWeekMinutes.toFloat()) * 100f).roundToInt()
        }
}

data class ComputedWeeklyReport(
    val weekKey: String,
    val dateRangeLabel: String,
    val totalMinutes: Int,
    val prevWeekTotalMinutes: Int,
    val dailyMinutes: List<Pair<String, Int>>, // Mon..Sun
    val hourlyAverageMinutes: List<Int>, // 0..23
    val topApps: List<WeeklyAppReportEntry>,
    val topIncrease: WeeklyAppReportEntry?,
    val topDecrease: WeeklyAppReportEntry?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyUsageReportScreen(
    savedPreferencesLoader: SavedPreferencesLoader,
    onBack: () -> Unit,
    onOpenAppBreakdown: (packageName: String) -> Unit = {}
) {
    val context = LocalContext.current
    var metricMode by remember { mutableStateOf(ReportMetricMode.SCREEN_TIME) }
    var report by remember { mutableStateOf<ComputedWeeklyReport?>(null) }
    var noteText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            com.alhaq.amnishield.utils.WeeklyUsageReportCalculator.computeWeeklyReport(context, savedPreferencesLoader)
        }
        report = loaded
        noteText = savedPreferencesLoader.getWeeklyReportNote(loaded.weekKey)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("weekly_report_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Weekly usage report",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = report?.dateRangeLabel ?: "Current week",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { paddingValues ->
        val currentReport = report
        if (currentReport == null) {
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

        val totalDeltaPercent = if (currentReport.prevWeekTotalMinutes > 0) {
            (((currentReport.totalMinutes - currentReport.prevWeekTotalMinutes).toFloat() /
                currentReport.prevWeekTotalMinutes.toFloat()) * 100f).roundToInt()
        } else {
            0
        }
        val dailyAvgMinutes = currentReport.totalMinutes / 7

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Summary Row: Total usage & Daily average
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Total usage",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = formatMinutesHrsMins(currentReport.totalMinutes),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        DeltaPercentBadge(deltaPercent = totalDeltaPercent)
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Daily average",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = formatMinutesHrsMins(dailyAvgMinutes),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        DeltaPercentBadge(deltaPercent = totalDeltaPercent)
                    }
                }
            }

            // Segmented Metric Chips: Screen time | Times opened | Notifications
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReportMetricChip(
                    label = "Screen time",
                    selected = metricMode == ReportMetricMode.SCREEN_TIME,
                    onClick = { metricMode = ReportMetricMode.SCREEN_TIME }
                )
                ReportMetricChip(
                    label = "Times opened",
                    selected = metricMode == ReportMetricMode.TIMES_OPENED,
                    onClick = { metricMode = ReportMetricMode.TIMES_OPENED }
                )
                ReportMetricChip(
                    label = "Blocks",
                    selected = metricMode == ReportMetricMode.INTERCEPTIONS,
                    onClick = { metricMode = ReportMetricMode.INTERCEPTIONS }
                )
            }

            // Top 5 apps card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Top 5 apps",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val maxMetricVal = currentReport.topApps.maxOfOrNull {
                        when (metricMode) {
                            ReportMetricMode.SCREEN_TIME -> it.currentWeekMinutes
                            ReportMetricMode.TIMES_OPENED -> it.currentWeekOpens
                            ReportMetricMode.INTERCEPTIONS -> it.currentWeekInterceptions
                        }
                    }?.coerceAtLeast(1) ?: 1

                    if (currentReport.topApps.isEmpty()) {
                        Text(
                            text = "No usage data recorded yet. Grant Usage Access to populate weekly breakdowns.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    currentReport.topApps.take(5).forEach { entry ->
                        val valueInt = when (metricMode) {
                            ReportMetricMode.SCREEN_TIME -> entry.currentWeekMinutes
                            ReportMetricMode.TIMES_OPENED -> entry.currentWeekOpens
                            ReportMetricMode.INTERCEPTIONS -> entry.currentWeekInterceptions
                        }
                        val progress = (valueInt.toFloat() / maxMetricVal.toFloat()).coerceIn(0.05f, 1f)
                        val formattedValue = when (metricMode) {
                            ReportMetricMode.SCREEN_TIME -> formatMinutesHrsMins(entry.currentWeekMinutes)
                            ReportMetricMode.TIMES_OPENED -> "${entry.currentWeekOpens} opens"
                            ReportMetricMode.INTERCEPTIONS -> "${entry.currentWeekInterceptions} blocked"
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenAppBreakdown(entry.packageName) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AppDrawableIcon(
                                drawable = entry.iconDrawable,
                                contentDescription = entry.appName,
                                modifier = Modifier.size(36.dp)
                            )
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
                                        text = entry.appName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = formattedValue,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        DeltaPercentBadge(deltaPercent = entry.deltaPercent)
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progress)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Top increase & Top decrease side-by-side comparison cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TopDeltaComparisonCard(
                    title = "Top increase",
                    entry = currentReport.topIncrease,
                    isIncrease = true,
                    modifier = Modifier.weight(1f)
                )
                TopDeltaComparisonCard(
                    title = "Top decrease",
                    entry = currentReport.topDecrease,
                    isIncrease = false,
                    modifier = Modifier.weight(1f)
                )
            }

            // 7-Day Bar Chart (Mon - Sun)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WeeklyDaysBarChart(
                        dailyMinutes = currentReport.dailyMinutes,
                        averageMinutes = dailyAvgMinutes
                    )
                }
            }

            // 24-Hour Average Bar Chart
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Average by hour of day",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HourlyDistributionBarChart(
                        hourlyMinutes = currentReport.hourlyAverageMinutes
                    )
                }
            }

            // Notes Card (0 / 500)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Notes",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { updated ->
                            if (updated.length <= 500) {
                                noteText = updated
                                savedPreferencesLoader.saveWeeklyReportNote(currentReport.weekKey, updated)
                            }
                        },
                        placeholder = { Text("Add a note...") },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("weekly_report_notes_input")
                    )
                    Text(
                        text = "${noteText.length} / 500",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReportMetricChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else null,
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
private fun DeltaPercentBadge(deltaPercent: Int) {
    val isUp = deltaPercent > 0
    val tint = if (isUp) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 2.dp)
    ) {
        Icon(
            imageVector = if (isUp) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
            contentDescription = if (isUp) "Increased" else "Decreased",
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "${abs(deltaPercent)}%",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun TopDeltaComparisonCard(
    title: String,
    entry: WeeklyAppReportEntry?,
    isIncrease: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entry != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppDrawableIcon(
                        drawable = entry.iconDrawable,
                        contentDescription = entry.appName,
                        modifier = Modifier.size(34.dp)
                    )
                    Column {
                        Text(
                            text = entry.appName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sign = if (isIncrease) "+" else "-"
                        val diffMins = abs(entry.deltaMinutes)
                        Text(
                            text = "$sign${formatMinutesHrsMins(diffMins)} ($sign${abs(entry.deltaPercent)}%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Text(
                    text = "Not enough data",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WeeklyDaysBarChart(
    dailyMinutes: List<Pair<String, Int>>,
    averageMinutes: Int
) {
    val barColor = MaterialTheme.colorScheme.primary
    val avgLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val maxScaleMinutes = 12 * 60 // 12h scale

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val width = size.width
                val height = size.height

                // Horizontal grid lines (12h, 8h, 4h, 0h)
                for (i in 0..3) {
                    val y = height * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                val count = dailyMinutes.size.coerceAtLeast(1)
                val slotWidth = width / count
                val barWidth = (slotWidth * 0.56f).coerceAtMost(32.dp.toPx())

                dailyMinutes.forEachIndexed { idx, (_, mins) ->
                    val ratio = (mins.toFloat() / maxScaleMinutes.toFloat()).coerceIn(0.04f, 1f)
                    val barHeight = height * ratio
                    val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                    val y = height - barHeight
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }

                // Dashed average line
                val avgRatio = (averageMinutes.toFloat() / maxScaleMinutes.toFloat()).coerceIn(0.05f, 0.95f)
                val avgY = height * (1f - avgRatio)
                drawLine(
                    color = avgLineColor,
                    start = Offset(0f, avgY),
                    end = Offset(width, avgY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("12h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("8h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("4h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("0h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 28.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            dailyMinutes.forEach { (dayLabel, _) ->
                Text(
                    text = dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HourlyDistributionBarChart(
    hourlyMinutes: List<Int>
) {
    val barColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val width = size.width
                val height = size.height

                for (i in 0..3) {
                    val y = height * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                val count = 24
                val slotWidth = width / count
                val barWidth = (slotWidth * 0.65f).coerceAtLeast(3.dp.toPx())

                for (hour in 0 until 24) {
                    val mins = hourlyMinutes.getOrElse(hour) { 0 }
                    val ratio = (mins.toFloat() / 60f).coerceIn(0.03f, 1f)
                    val barHeight = height * ratio
                    val x = hour * slotWidth + (slotWidth - barWidth) / 2f
                    val y = height - barHeight
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("60m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("40m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("20m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("0m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 32.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Text("06:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("12:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("18:00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatMinutesHrsMins(totalMinutes: Int): String {
    val safe = totalMinutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

@Preview(showBackground = true, name = "Weekly usage report")
@Composable
private fun WeeklyUsageReportPreview() {
    AmniShieldTheme {
        WeeklyUsageReportScreen(
            savedPreferencesLoader = SavedPreferencesLoader(LocalContext.current),
            onBack = {}
        )
    }
}

@Preview(showBackground = true, name = "Metric chips")
@Composable
private fun ReportMetricChipPreview() {
    AmniShieldTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetricChip("Screen time", selected = true, onClick = {})
            ReportMetricChip("Times opened", selected = false, onClick = {})
        }
    }
}

@Preview(showBackground = true, name = "Usage change badge")
@Composable
private fun DeltaPercentBadgePreview() {
    AmniShieldTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DeltaPercentBadge(18)
            DeltaPercentBadge(-12)
        }
    }
}

@Preview(showBackground = true, name = "App usage comparison")
@Composable
private fun TopDeltaComparisonCardPreview() {
    val entry = WeeklyAppReportEntry(
        packageName = "com.example.app",
        appName = "Example app",
        iconDrawable = null,
        currentWeekMinutes = 320,
        previousWeekMinutes = 240,
        currentWeekOpens = 34,
        currentWeekInterceptions = 15
    )
    AmniShieldTheme {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TopDeltaComparisonCard("Top increase", entry, true, Modifier.weight(1f))
            TopDeltaComparisonCard("Top decrease", null, false, Modifier.weight(1f))
        }
    }
}

@Preview(showBackground = true, name = "Weekly usage chart")
@Composable
private fun WeeklyDaysBarChartPreview() {
    AmniShieldTheme {
        WeeklyDaysBarChart(
            dailyMinutes = listOf("Mon" to 90, "Tue" to 125, "Wed" to 180, "Thu" to 110, "Fri" to 210, "Sat" to 260, "Sun" to 150),
            averageMinutes = 161
        )
    }
}

@Preview(showBackground = true, name = "Hourly usage chart")
@Composable
private fun HourlyDistributionBarChartPreview() {
    AmniShieldTheme {
        HourlyDistributionBarChart(listOf(8, 5, 2, 1, 0, 1, 5, 12, 20, 25, 31, 35, 42, 38, 34, 30, 39, 45, 41, 34, 29, 22, 18, 12))
    }
}
