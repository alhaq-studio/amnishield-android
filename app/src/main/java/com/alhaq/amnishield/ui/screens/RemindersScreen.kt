package com.alhaq.amnishield.ui.screens

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.alhaq.amnishield.notifications.SmartBehavioralBrain
import com.alhaq.amnishield.notifications.SmartNotificationScheduler
import com.alhaq.amnishield.utils.NotificationInboxStore
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(
    onNavigateBack: () -> Unit,
    onOpenInbox: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val sharedPreferences = remember {
        context.getSharedPreferences("reminder_settings", Context.MODE_PRIVATE)
    }
    val scheduler = remember { SmartNotificationScheduler(context) }
    val smartBrain = remember { SmartBehavioralBrain(context) }
    val prefsLoader = remember { SavedPreferencesLoader(context) }

    var masterNotificationsEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("master_notifications_enabled", true))
    }
    var dailyReportEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("daily_report_enabled", true))
    }
    var reportHour by remember {
        mutableIntStateOf(sharedPreferences.getInt("daily_report_hour", 20))
    }
    var reportMinute by remember {
        mutableIntStateOf(sharedPreferences.getInt("daily_report_minute", 0))
    }
    var doomscrollAlertsEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("doomscroll_alerts_enabled", true))
    }
    var preBlockWarningsEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("pre_block_warnings_enabled", true))
    }
    var focusReminderEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("focus_reminder_enabled", true))
    }
    var blockingAlertsEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("blocking_alerts_enabled", true))
    }
    var achievementEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("achievement_enabled", true))
    }
    var wellnessTipsEnabled by remember {
        mutableStateOf(sharedPreferences.getBoolean("wellness_tips_enabled", true))
    }
    var dailyGoalMinutes by remember {
        mutableIntStateOf(prefsLoader.getProfileGoalMinutes())
    }
    var inboxItems by remember {
        mutableStateOf(NotificationInboxStore.getAll(context))
    }
    val unreadInboxCount = remember(inboxItems) { inboxItems.count { !it.read } }

    val hasNotifPermission = remember {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val hasExactAlarmPermission = remember {
        scheduler.canScheduleExactAlarms()
    }
    val needsPermission = !hasNotifPermission || !hasExactAlarmPermission

    fun openNotificationInbox(expandItemId: Long = -1L) {
        onOpenInbox?.invoke(expandItemId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Notifications & Reminders",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { openNotificationInbox() }) {
                        BadgedBox(
                            badge = {
                                if (unreadInboxCount > 0) {
                                    Badge {
                                        Text(
                                            text = if (unreadInboxCount > 99) "99+" else "$unreadInboxCount",
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Notifications,
                                contentDescription = "Open Notification Inbox"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Permission banner only when something actually needs attention
            if (needsPermission) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!hasNotifPermission) {
                            ReminderPermissionRow(
                                title = "Allow push notifications",
                                onGrant = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                    )
                                }
                            )
                        }
                        if (!hasExactAlarmPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            ReminderPermissionRow(
                                title = "Allow exact alarms for scheduled reports",
                                onGrant = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // Master Toggle Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                ReminderSwitchRow(
                    icon = Icons.Outlined.NotificationsActive,
                    title = "Allow Notifications",
                    subtitle = if (masterNotificationsEnabled) "Active" else "Paused — no alerts will be sent",
                    checked = masterNotificationsEnabled,
                    enabled = true,
                    onCheckedChange = { checked ->
                        masterNotificationsEnabled = checked
                        sharedPreferences.edit()
                            .putBoolean("master_notifications_enabled", checked)
                            .putBoolean("reminders_enabled", checked)
                            .apply()
                        if (checked) {
                            scheduler.startSmartPeriodicChecks()
                        }
                    }
                )
            }

            // DAILY SUMMARY
            ReminderSectionHeader("DAILY SUMMARY")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column {
                    ReminderSwitchRow(
                        icon = Icons.Outlined.Schedule,
                        title = "Daily Report",
                        subtitle = "Summary of screen time, blocks & focus",
                        checked = dailyReportEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            dailyReportEnabled = checked
                            sharedPreferences.edit().putBoolean("daily_report_enabled", checked).apply()
                            if (checked && masterNotificationsEnabled) {
                                scheduler.scheduleDailyReport(reportHour, reportMinute)
                            } else {
                                scheduler.cancelDailyReport()
                            }
                        }
                    )
                    AnimatedVisibility(visible = dailyReportEnabled && masterNotificationsEnabled) {
                        Column {
                            ReminderDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        TimePickerDialog(
                                            context,
                                            { _, selectedHour, selectedMinute ->
                                                reportHour = selectedHour
                                                reportMinute = selectedMinute
                                                sharedPreferences.edit()
                                                    .putInt("daily_report_hour", selectedHour)
                                                    .putInt("daily_report_minute", selectedMinute)
                                                    .apply()
                                                scheduler.scheduleDailyReport(selectedHour, selectedMinute)
                                                Toast.makeText(
                                                    context,
                                                    "Scheduled for ${formatReportTime(selectedHour, selectedMinute)}",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            reportHour,
                                            reportMinute,
                                            false
                                        ).show()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ReminderIconTile(Icons.Outlined.Alarm)
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = "Report Time",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatReportTime(reportHour, reportMinute),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // ALERTS & NUDGES (all granular toggles consolidated into one clean card)
            ReminderSectionHeader("ALERTS & NUDGES")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column {
                    ReminderSwitchRow(
                        icon = Icons.Outlined.AutoAwesome,
                        title = "Doomscroll Alerts",
                        subtitle = "Warn when screen time or Reels spike",
                        checked = doomscrollAlertsEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            doomscrollAlertsEnabled = checked
                            sharedPreferences.edit()
                                .putBoolean("doomscroll_alerts_enabled", checked)
                                .putBoolean("smart_DailyInsights", checked)
                                .apply()
                        }
                    )
                    ReminderDivider()
                    ReminderSwitchRow(
                        icon = Icons.Outlined.WarningAmber,
                        title = "Pre-Block Warnings",
                        subtitle = "5-minute heads-up before scheduled blocks",
                        checked = preBlockWarningsEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            preBlockWarningsEnabled = checked
                            sharedPreferences.edit()
                                .putBoolean("pre_block_warnings_enabled", checked)
                                .putBoolean("smart_ProtectionStatus", checked)
                                .apply()
                        }
                    )
                    ReminderDivider()
                    ReminderSwitchRow(
                        icon = Icons.Outlined.Timer,
                        title = "Focus Reminders",
                        subtitle = "Nudges during your focus windows",
                        checked = focusReminderEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            focusReminderEnabled = checked
                            sharedPreferences.edit()
                                .putBoolean("focus_reminder_enabled", checked)
                                .apply()
                        }
                    )
                    ReminderDivider()
                    ReminderSwitchRow(
                        icon = Icons.Outlined.Shield,
                        title = "Blocking Alerts",
                        subtitle = "Notify when apps or keywords are blocked",
                        checked = blockingAlertsEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            blockingAlertsEnabled = checked
                            sharedPreferences.edit()
                                .putBoolean("blocking_alerts_enabled", checked)
                                .apply()
                            context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                                .edit()
                                .putBoolean("blocking_alerts_enabled", checked)
                                .apply()
                        }
                    )
                    ReminderDivider()
                    ReminderSwitchRow(
                        icon = Icons.Outlined.EmojiEvents,
                        title = "Milestones & Streaks",
                        subtitle = "Celebrate focus streaks and achievements",
                        checked = achievementEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            achievementEnabled = checked
                            sharedPreferences.edit()
                                .putBoolean("achievement_enabled", checked)
                                .putBoolean("smart_StreakMotivation", checked)
                                .apply()
                        }
                    )
                    ReminderDivider()
                    ReminderSwitchRow(
                        icon = Icons.Outlined.Lightbulb,
                        title = "Wellbeing Tips",
                        subtitle = "Short daily digital wellness insights",
                        checked = wellnessTipsEnabled && masterNotificationsEnabled,
                        enabled = masterNotificationsEnabled,
                        onCheckedChange = { checked ->
                            wellnessTipsEnabled = checked
                            sharedPreferences.edit()
                                .putBoolean("wellness_tips_enabled", checked)
                                .putBoolean("smart_FeatureDiscovery", checked)
                                .apply()
                        }
                    )
                }
            }

            // MORE
            ReminderSectionHeader("MORE")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column {
                    val goalH = dailyGoalMinutes / 60
                    val goalM = dailyGoalMinutes % 60
                    val goalDisplay = when {
                        goalH > 0 && goalM > 0 -> "${goalH}h ${goalM}m"
                        goalH > 0 -> "${goalH}h"
                        else -> "${goalM}m"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReminderIconTile(Icons.Outlined.TrackChanges)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Screen Time Goal",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Used by alerts and daily reports",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalIconButton(
                                onClick = {
                                    val updated = (dailyGoalMinutes - 15).coerceIn(30, 480)
                                    dailyGoalMinutes = updated
                                    prefsLoader.setProfileGoalMinutes(updated)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "Decrease goal",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = goalDisplay,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FilledTonalIconButton(
                                onClick = {
                                    val updated = (dailyGoalMinutes + 15).coerceIn(30, 480)
                                    dailyGoalMinutes = updated
                                    prefsLoader.setProfileGoalMinutes(updated)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Increase goal",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    ReminderDivider()

                    ReminderActionRow(
                        icon = Icons.Outlined.Assessment,
                        title = "Send Test Report",
                        subtitle = "Generate a live snapshot and open Inbox",
                        onClick = {
                            val payload = smartBrain.generateInstantSmartSnapshot()
                            val createdItem = scheduler.fireNotification(payload)
                            inboxItems = NotificationInboxStore.getAll(context)
                            Toast.makeText(context, "Report generated", Toast.LENGTH_SHORT).show()
                            openNotificationInbox(createdItem?.id ?: -1L)
                        }
                    )

                    ReminderDivider()

                    ReminderActionRow(
                        icon = Icons.Outlined.Settings,
                        title = "System Notification Settings",
                        subtitle = "Manage Android channels and sounds",
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ReminderSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun ReminderIconTile(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ReminderDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 68.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    )
}

@Composable
private fun ReminderSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReminderIconTile(icon)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@Composable
private fun ReminderActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReminderIconTile(icon)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ReminderPermissionRow(
    title: String,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onGrant) {
            Text(
                text = "Grant",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

private fun formatReportTime(hour: Int, minute: Int): String {
    val calendar = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
    }
    val hour12 = calendar.get(Calendar.HOUR).let { if (it == 0) 12 else it }
    val amPm = if (hour < 12) "AM" else "PM"
    return String.format(Locale.getDefault(), "%d:%02d %s", hour12, minute, amPm)
}
