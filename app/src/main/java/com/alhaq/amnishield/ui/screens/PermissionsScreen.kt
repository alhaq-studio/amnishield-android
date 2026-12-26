package com.alhaq.amnishield.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.permissions.PermissionsManager
import com.alhaq.amnishield.utils.AccessibilityDisclosureComposableDialog
import com.alhaq.amnishield.utils.AccessibilityDisclosureDialog
import com.alhaq.amnishield.utils.ProminentPermissionDisclosureDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(
    onContinue: () -> Unit,
    onRestoreBackup: () -> Unit = {}
) {
    val context = LocalContext.current
    val permManager = remember { PermissionsManager(context) }
    val powerManager = remember { context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager }

    var isAccessibilityGranted by remember { mutableStateOf(permManager.isAccessibilityServiceEnabled()) }
    var isOverlayGranted by remember { mutableStateOf(permManager.isDrawOverOtherAppsEnabled()) }
    var isUsageGranted by remember { mutableStateOf(permManager.isUsageStatsPermissionGranted()) }
    var isBatteryGranted by remember { mutableStateOf(powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true) }
    var isNotifGranted by remember { mutableStateOf(permManager.areNotificationsEnabled()) }

    var showOemGuide by remember { mutableStateOf(false) }

    // Dialog States
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var showOverlayDisclosure by remember { mutableStateOf(false) }
    var showUsageDisclosure by remember { mutableStateOf(false) }
    var showBatteryDisclosure by remember { mutableStateOf(false) }

    fun openAppNotificationSettings() {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            } catch (_: Exception) {}
        }
    }

    // Activity Launchers
    val overlayLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isOverlayGranted = permManager.isDrawOverOtherAppsEnabled()
    }
    val usageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isUsageGranted = permManager.isUsageStatsPermissionGranted()
    }
    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isBatteryGranted = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val enabled = granted || permManager.areNotificationsEnabled()
        isNotifGranted = enabled
        if (!enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val activity = context as? Activity
            val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            )
            if (!canAskAgain) {
                openAppNotificationSettings()
            }
        }
    }

    // Refresh permissions on resume
    DisposableEffect(Unit) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isAccessibilityGranted = permManager.isAccessibilityServiceEnabled()
                isOverlayGranted = permManager.isDrawOverOtherAppsEnabled()
                isUsageGranted = permManager.isUsageStatsPermissionGranted()
                isBatteryGranted = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
                isNotifGranted = permManager.areNotificationsEnabled()
            }
        }
        val lifecycle = (context as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Permission Setup",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp
                        )
                        Text(
                            text = "Enable protections for seamless distraction blocking",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 8.dp,
                shadowElevation = 8.dp
            ) {
                val canProceed = isAccessibilityGranted
                var grantedCount = 0
                if (isAccessibilityGranted) grantedCount++
                if (isOverlayGranted) grantedCount++
                if (isUsageGranted) grantedCount++
                if (isBatteryGranted) grantedCount++
                if (isNotifGranted) grantedCount++

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnimatedVisibility(visible = !canProceed) {
                            Text(
                                text = "Enable Accessibility Service above to continue",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }

                        Button(
                            onClick = onContinue,
                            enabled = canProceed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "Continue ($grantedCount/5 Ready)",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onRestoreBackup) {
                            Text("Restore from Backup Archive")
                        }
                    }
                }
            }
        }
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection) + 20.dp,
                    end = padding.calculateEndPadding(layoutDirection) + 20.dp,
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp
                )
            ) {
                // 1. Accessibility Service (Primary)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PermissionCard(
                            title = "Accessibility Service",
                            description = "Required to detect active apps, inspect search keywords, and redirect away from short video reels.",
                            icon = Icons.Outlined.Shield,
                            isGranted = isAccessibilityGranted,
                            badgeLabel = "Required",
                            onClick = {
                                if (!isAccessibilityGranted) {
                                    showAccessibilityDisclosure = true
                                }
                            }
                        )

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showOemGuide = !showOemGuide }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "How to enable & fix 'Restricted Setting' (Android 13+)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (showOemGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                AnimatedVisibility(visible = showOemGuide) {
                                    Column(
                                        modifier = Modifier.padding(top = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "1. Tap Accessibility Service above and select 'Agree & Enable' in the disclosure dialog.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "2. Open 'Installed Apps' or 'Downloaded Services' -> AmniShield -> turn ON.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "3. If Android shows 'Restricted Setting': Open Settings -> Apps -> AmniShield -> top-right menu -> 'Allow restricted settings'.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Display Over Other Apps (Overlay)
                item {
                    PermissionCard(
                        title = "Display Over Other Apps",
                        description = "Enables floating focus timers, mindful break overlays, and instant blocking shields over restricted apps.",
                        icon = Icons.Outlined.Layers,
                        isGranted = isOverlayGranted,
                        badgeLabel = "Required",
                        onClick = {
                            if (!isOverlayGranted) {
                                showOverlayDisclosure = true
                            }
                        }
                    )
                }

                // 3. App Usage Access (Stats)
                item {
                    PermissionCard(
                        title = "App Usage Access",
                        description = "Provides precise screen-time tracking, daily launch counts, and habit analytics for detailed insights.",
                        icon = Icons.Outlined.BarChart,
                        isGranted = isUsageGranted,
                        badgeLabel = "Recommended",
                        onClick = {
                            if (!isUsageGranted) {
                                showUsageDisclosure = true
                            }
                        }
                    )
                }

                // 4. Unrestricted Background / Battery Optimization
                item {
                    PermissionCard(
                        title = "Unrestricted Background",
                        description = "Prevents system battery optimizations from killing scheduled focus sessions and timers.",
                        icon = Icons.Outlined.BatteryChargingFull,
                        isGranted = isBatteryGranted,
                        badgeLabel = "Recommended",
                        onClick = {
                            if (!isBatteryGranted) {
                                showBatteryDisclosure = true
                            }
                        }
                    )
                }

                // 5. Notifications
                item {
                    PermissionCard(
                        title = "Notification Alerts",
                        description = "Delivers mindful reminders, daily usage recaps, and focus session completion alerts.",
                        icon = Icons.Outlined.Notifications,
                        isGranted = isNotifGranted,
                        badgeLabel = "Optional",
                        onClick = {
                            if (!isNotifGranted) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openAppNotificationSettings()
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    // Standalone Non-Dismissible Scroll-Safe Accessibility Disclosure Dialog
    if (showAccessibilityDisclosure) {
        AccessibilityDisclosureComposableDialog(
            onAgree = {
                showAccessibilityDisclosure = false
                AccessibilityDisclosureDialog.openAccessibilitySettings(context)
            },
            onDecline = {
                showAccessibilityDisclosure = false
            }
        )
    }

    // Overlay Disclosure Dialog
    if (showOverlayDisclosure) {
        ProminentPermissionDisclosureDialog(
            icon = Icons.Outlined.Layers,
            title = "Display Over Other Apps",
            introText = "AmniShield requires the Display Over Other Apps (Overlay) permission to render distraction shields and mindful pause timers when a restricted app is opened:",
            bulletPoints = listOf(
                "Displays instant full-screen distraction shields over blocked apps.",
                "Shows mindful breathing exercises and pause countdown timers.",
                "Renders floating focus session progress indicators."
            ),
            privacyGuaranteeText = "100% On-Device Privacy: Overlay screens are rendered strictly locally and never capture or transmit screen pixels.",
            confirmButtonText = "Agree & Configure",
            declineButtonText = "Decline",
            onConfirm = {
                showOverlayDisclosure = false
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    overlayLauncher.launch(intent)
                } catch (e: Exception) {
                    try {
                        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        overlayLauncher.launch(intent)
                    } catch (e2: Exception) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                    }
                }
            },
            onDecline = { showOverlayDisclosure = false }
        )
    }

    // Usage Stats Disclosure Dialog
    if (showUsageDisclosure) {
        ProminentPermissionDisclosureDialog(
            icon = Icons.Outlined.BarChart,
            title = "App Usage Access",
            introText = "AmniShield requires App Usage Access (UsageStatsManager) to calculate screen time, count daily app opens, and enforce your daily screen time goals:",
            bulletPoints = listOf(
                "Tracks daily screen time and compares progress against your personal daily goal.",
                "Counts app launches and short-video reel sessions for habit insights.",
                "Enforces scheduled screen-time thresholds and app launch limits."
            ),
            privacyGuaranteeText = "100% On-Device Privacy: All usage statistics remain in your local device database and are never shared with third parties.",
            confirmButtonText = "Agree & Configure",
            declineButtonText = "Decline",
            onConfirm = {
                showUsageDisclosure = false
                try {
                    val intent = Intent(
                        Settings.ACTION_USAGE_ACCESS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    )
                    usageLauncher.launch(intent)
                } catch (e: Exception) {
                    try {
                        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        usageLauncher.launch(intent)
                    } catch (e2: Exception) {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                }
            },
            onDecline = { showUsageDisclosure = false }
        )
    }

    // Battery Optimization Disclosure Dialog
    if (showBatteryDisclosure) {
        ProminentPermissionDisclosureDialog(
            icon = Icons.Outlined.BatteryChargingFull,
            title = "Unrestricted Background",
            introText = "AmniShield requests exemption from aggressive battery optimizations so your focus sessions and scheduled blocks stay reliable:",
            bulletPoints = listOf(
                "Prevents Android OS from pausing active focus mode timers.",
                "Ensures scheduled blocks and daily goal reminders fire on time.",
                "Maintains lightweight local protection with minimal battery impact."
            ),
            privacyGuaranteeText = "Zero Background Telemetry: Unrestricted background execution is used solely for local timer and blocker enforcement.",
            confirmButtonText = "Agree & Configure",
            declineButtonText = "Decline",
            onConfirm = {
                showBatteryDisclosure = false
                if (BuildConfig.IS_PLAYSTORE) {
                    try {
                        batteryLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: Exception) {
                        try {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        } catch (_: Exception) {}
                    }
                } else {
                    try {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        batteryLauncher.launch(intent)
                    } catch (_: Exception) {
                        try {
                            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }
                }
            },
            onDecline = { showBatteryDisclosure = false }
        )
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    icon: ImageVector,
    isGranted: Boolean,
    badgeLabel: String,
    onClick: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val errorColor = MaterialTheme.colorScheme.error
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (isGranted) 1.5.dp else 1.dp,
            color = if (isGranted) primaryColor else outlineColor
        ),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isGranted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (isGranted) primaryColor.copy(alpha = 0.15f) else onSurfaceVariant.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isGranted) primaryColor else onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isGranted) primaryColor.copy(alpha = 0.15f) else if (badgeLabel == "Required") errorColor.copy(alpha = 0.15f) else onSurfaceVariant.copy(alpha = 0.1f)
                    ) {
                        Text(
                            text = if (isGranted) "Active" else badgeLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = if (isGranted) primaryColor else if (badgeLabel == "Required") errorColor else onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Icon(
                    imageVector = if (isGranted) Icons.Filled.CheckCircle else Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = if (isGranted) primaryColor else onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant,
                lineHeight = 18.sp
            )
        }
    }
}
