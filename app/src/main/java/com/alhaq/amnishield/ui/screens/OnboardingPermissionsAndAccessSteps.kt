package com.alhaq.amnishield.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.premium.PaymentManager
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.AccessibilityDisclosureComposableDialog
import com.alhaq.amnishield.utils.AccessibilityDisclosureDialog
import com.alhaq.amnishield.utils.ProminentPermissionDisclosureDialog
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OnboardingPinAndBarriersStep(
    pinDraft: OnboardingPinDraft,
    alreadyHasPin: Boolean,
    onUpdateDraft: ((OnboardingPinDraft) -> OnboardingPinDraft) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var showMasterPinChars by remember { mutableStateOf(false) }
    var showConfirmPinChars by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Establish mindful barriers",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (alreadyHasPin) {
                    "A protection PIN is already configured. Update your 4-digit barrier below or skip to keep it."
                } else {
                    "An intentional friction barrier prevents impulsive disarming during deep focus intervals."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
        }

        // Outlined PIN Fields
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Master Shield PIN",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "4 digits",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = pinDraft.pin,
                    onValueChange = { raw ->
                        val filtered = raw.filter { it.isDigit() }.take(4)
                        onUpdateDraft { it.copy(pin = filtered) }
                    },
                    placeholder = { Text("Enter 4-digit PIN") },
                    singleLine = true,
                    visualTransformation = if (showMasterPinChars) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showMasterPinChars = !showMasterPinChars }) {
                            Icon(
                                imageVector = if (showMasterPinChars) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = "Toggle Master Shield PIN visibility",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_pin_input")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Confirm Master PIN",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (pinDraft.isMatching()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Matches",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else if (pinDraft.hasMismatchError()) {
                        Text(
                            text = "PINs do not match",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                OutlinedTextField(
                    value = pinDraft.confirmPin,
                    onValueChange = { raw ->
                        val filtered = raw.filter { it.isDigit() }.take(4)
                        onUpdateDraft { it.copy(confirmPin = filtered) }
                    },
                    placeholder = { Text("Re-enter 4-digit PIN") },
                    singleLine = true,
                    isError = pinDraft.hasMismatchError(),
                    visualTransformation = if (showConfirmPinChars) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showConfirmPinChars = !showConfirmPinChars }) {
                            Icon(
                                imageVector = if (showConfirmPinChars) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = "Toggle Confirm Master PIN visibility",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_pin_confirm_input")
                )
            }
        }

        // Bypass Cooldown Delay filter chips
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Bypass cooldown delay",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Mandatory wait before a forgotten PIN reset or override applies.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val cooldownOptions = listOf(2 to "2m", 5 to "5m", 15 to "15m", 30 to "30m")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                cooldownOptions.forEach { (mins, label) ->
                    val isSelected = pinDraft.cooldownMinutes == mins
                    Surface(
                        onClick = { onUpdateDraft { it.copy(cooldownMinutes = mins) } },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("onboarding_cooldown_${mins}m")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }

        // Lock rules & settings card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = pinDraft.lockSettingsWithPin,
                        role = Role.Switch,
                        onValueChange = { checked ->
                            onUpdateDraft { it.copy(lockSettingsWithPin = checked) }
                        }
                    )
                    .padding(16.dp)
                    .testTag("onboarding_lock_settings_toggle"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Lock rules & settings",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Require Master PIN before modifying rules or disabling protection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = pinDraft.lockSettingsWithPin,
                    onCheckedChange = null
                )
            }
        }
    }
}

@Composable
fun OnboardingPermissionsStep(
    isAccessibilityGranted: Boolean,
    isOverlayGranted: Boolean,
    isUsageGranted: Boolean,
    isBatteryGranted: Boolean,
    isNotifGranted: Boolean,
    onRefreshPermissions: () -> Unit,
    onRequestRestoreBackup: () -> Unit = {}
) {
    val context = LocalContext.current
    var showOemGuide by remember { mutableStateOf(false) }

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

    val overlayLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefreshPermissions()
    }
    val usageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefreshPermissions()
    }
    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRefreshPermissions()
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onRefreshPermissions()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section Header
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Grant device access",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "AmniShield needs key Android permissions to shield distractions locally.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
        }

        // Grouped Permissions List
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Accessibility Service + Collapsible Android 13+ Guide
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isAccessibilityGranted) {
                            showAccessibilityDisclosure = true
                        }
                        .padding(16.dp)
                        .testTag("onboarding_perm_accessibility"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PermissionIconBubble(
                            icon = Icons.Outlined.Shield,
                            isHighlighted = true
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Accessibility Service",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                PermissionRequirementPill(label = "Required", isRequired = true)
                            }
                            Text(
                                text = "Detects active apps, URLs, and short-video feeds.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )
                        }
                        PermissionActionPill(
                            isGranted = isAccessibilityGranted,
                            isRequired = true,
                            onClick = {
                                if (!isAccessibilityGranted) {
                                    showAccessibilityDisclosure = true
                                }
                            }
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showOemGuide = !showOemGuide }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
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
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Fix 'Restricted Setting' (Android 13+)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = if (showOemGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            AnimatedVisibility(visible = showOemGuide) {
                                Column(
                                    modifier = Modifier.padding(top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Open App Info, tap the top-right menu, and choose Allow restricted settings before enabling Accessibility.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        lineHeight = 16.sp
                                    )
                                    Text(
                                        text = "Then tap Grant -> Agree & Enable -> Installed Apps -> AmniShield -> ON.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 2. Display Over Apps
                OnboardingPermissionItemRow(
                    title = "Display Over Apps",
                    description = "Shows calm breathing shields before scrolling.",
                    icon = Icons.Outlined.Layers,
                    isGranted = isOverlayGranted,
                    requirementLabel = "Required",
                    isRequired = true,
                    isHighlighted = true,
                    testTag = "onboarding_perm_overlay",
                    onClick = {
                        if (!isOverlayGranted) {
                            showOverlayDisclosure = true
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 3. Usage Access
                OnboardingPermissionItemRow(
                    title = "Usage Access",
                    description = "Measures screen time and launch limits locally.",
                    icon = Icons.Outlined.BarChart,
                    isGranted = isUsageGranted,
                    requirementLabel = "Recommended",
                    isRequired = false,
                    isHighlighted = true,
                    testTag = "onboarding_perm_usage",
                    onClick = {
                        if (!isUsageGranted) {
                            showUsageDisclosure = true
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 4. Background Access
                OnboardingPermissionItemRow(
                    title = "Background Access",
                    description = "Keeps active schedules running during battery saver.",
                    icon = Icons.Outlined.BatteryChargingFull,
                    isGranted = isBatteryGranted,
                    requirementLabel = "Recommended",
                    isRequired = false,
                    isHighlighted = isBatteryGranted,
                    testTag = "onboarding_perm_battery",
                    onClick = {
                        if (!isBatteryGranted) {
                            showBatteryDisclosure = true
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // 5. Notifications
                OnboardingPermissionItemRow(
                    title = "Notifications",
                    description = "Daily goal recaps and active session reminders.",
                    icon = Icons.Outlined.Notifications,
                    isGranted = isNotifGranted,
                    requirementLabel = "Optional",
                    isRequired = false,
                    isHighlighted = isNotifGranted,
                    testTag = "onboarding_perm_notifications",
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

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            TextButton(
                onClick = onRequestRestoreBackup,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("onboarding_restore_backup_button"),
                shape = CircleShape
            ) {
                Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Restore Configuration from Backup (.zip)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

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
                } catch (_: Exception) {
                    try {
                        overlayLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                    } catch (_: Exception) {}
                }
            },
            onDecline = { showOverlayDisclosure = false }
        )
    }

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
                } catch (_: Exception) {
                    try {
                        usageLauncher.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    } catch (_: Exception) {}
                }
            },
            onDecline = { showUsageDisclosure = false }
        )
    }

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
                            batteryLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } catch (_: Exception) {
                            try {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                            } catch (_: Exception) {}
                        }
                    }
                }
            },
            onDecline = { showBatteryDisclosure = false }
        )
    }
}

@Composable
private fun OnboardingPermissionItemRow(
    title: String,
    description: String,
    icon: ImageVector,
    isGranted: Boolean,
    requirementLabel: String,
    isRequired: Boolean,
    isHighlighted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isGranted, onClick = onClick)
            .padding(16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PermissionIconBubble(icon = icon, isHighlighted = isHighlighted)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                PermissionRequirementPill(label = requirementLabel, isRequired = isRequired)
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
        PermissionActionPill(
            isGranted = isGranted,
            isRequired = isRequired,
            onClick = onClick
        )
    }
}

@Composable
private fun PermissionIconBubble(icon: ImageVector, isHighlighted: Boolean) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(
                if (isHighlighted) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isHighlighted) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun PermissionRequirementPill(label: String, isRequired: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (isRequired) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            color = if (isRequired) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun PermissionActionPill(
    isGranted: Boolean,
    isRequired: Boolean,
    onClick: () -> Unit
) {
    val bgColor = when {
        isGranted -> MaterialTheme.colorScheme.secondaryContainer
        isRequired -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        isGranted -> MaterialTheme.colorScheme.onSecondaryContainer
        isRequired -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        onClick = onClick,
        enabled = !isGranted,
        shape = CircleShape,
        color = bgColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (isGranted) "Allowed" else "Grant",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                color = contentColor
            )
            if (isGranted) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
fun OnboardingReadyAndSupportStep(
    userName: String,
    dailyGoalMinutes: Int,
    shortAppId: String,
    fullAppId: String,
    quickShieldSummary: String,
    isPinEnabled: Boolean,
    cooldownMinutes: Int,
    appTrackerEnabled: Boolean = true,
    webTrackerEnabled: Boolean = true,
    reelsTrackerEnabled: Boolean = true,
    isAccessibilityGranted: Boolean = true,
    isLocalPrivateMode: Boolean = true,
    cloudAccountEmail: String = ""
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val loader = remember { SavedPreferencesLoader(context) }
    val premiumManager = remember { PremiumManager.getInstance(context.applicationContext) }

    var userType by remember { mutableStateOf(premiumManager.getUserType()) }
    var showCommunityDialog by remember { mutableStateOf(false) }
    var showProAndLicenseSection by rememberSaveable { mutableStateOf(false) }
    var selectedTier by rememberSaveable { mutableStateOf("annual") }
    var licenseInput by rememberSaveable { mutableStateOf("") }
    var copiedAppIdJustNow by remember { mutableStateOf(false) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    LaunchedEffect(copiedAppIdJustNow) {
        if (copiedAppIdJustNow) {
            kotlinx.coroutines.delay(1500L)
            copiedAppIdJustNow = false
        }
    }

    var communityEmail by rememberSaveable { mutableStateOf(loader.getCompassionateAccessEmail()) }
    var communityReason by rememberSaveable { mutableStateOf("") }
    var isSubmittingCommunity by remember { mutableStateOf(false) }

    val goalFormatted = "${formatDailyGoalDuration(dailyGoalMinutes)}/day"
    val activeTrackersList = buildList {
        if (appTrackerEnabled) add("Apps")
        if (webTrackerEnabled) add("Web")
        if (reelsTrackerEnabled) add("Reels")
    }
    val trackersSummaryText = if (activeTrackersList.isEmpty()) "Paused" else activeTrackersList.joinToString(", ")

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Left-aligned M3 Hero
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (isAccessibilityGranted) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isAccessibilityGranted) Icons.Filled.VerifiedUser else Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = if (isAccessibilityGranted) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (isAccessibilityGranted) {
                    "AmniShield is ready, ${userName.ifBlank { "Guardian" }}."
                } else {
                    "Almost ready, ${userName.ifBlank { "Guardian" }}."
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isAccessibilityGranted) {
                    "Your digital sanctuary is configured and active locally on this device."
                } else {
                    "Your preferences are saved. Enable Accessibility Service to activate on-device blocking."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
        }

        if (!isAccessibilityGranted) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Shields are currently paused until Accessibility Service is enabled.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Button(
                        onClick = { showAccessibilityDisclosure = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        shape = CircleShape
                    ) {
                        Text("Enable Accessibility Service", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Setup Summary List
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("onboarding_protection_summary_card")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SummaryCheckRow(
                    icon = Icons.Outlined.FilterAlt,
                    title = "Shields & Guards",
                    subtitle = if (isAccessibilityGranted) {
                        quickShieldSummary
                    } else {
                        "Saved ($quickShieldSummary) - Accessibility Off"
                    },
                    isWarning = !isAccessibilityGranted
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                SummaryCheckRow(
                    icon = Icons.Outlined.Lock,
                    title = if (isPinEnabled) "Strict PIN Lock" else "PIN Friction",
                    subtitle = if (isPinEnabled) {
                        "Master PIN active ($cooldownMinutes min cooldown)"
                    } else {
                        "Optional (manage in Settings)"
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                SummaryCheckRow(
                    icon = Icons.Outlined.Timer,
                    title = "Daily Goal & Trackers",
                    subtitle = "$goalFormatted - $trackersSummaryText"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                SummaryCheckRow(
                    icon = if (isLocalPrivateMode) Icons.Outlined.CloudOff else Icons.Outlined.CloudDone,
                    title = "Profile Mode",
                    subtitle = if (isLocalPrivateMode) {
                        "Local / Private (100% offline · change anytime in Settings > Profile)"
                    } else {
                        val accountSuffix = if (cloudAccountEmail.isNotBlank()) " ($cloudAccountEmail)" else ""
                        "Cloud Connected$accountSuffix · change anytime in Settings > Profile"
                    },
                    modifier = Modifier.testTag("onboarding_summary_profile_mode")
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Device Privacy ID",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = shortAppId,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("AmniShield App ID", fullAppId))
                            copiedAppIdJustNow = true
                            Toast.makeText(context, "App ID copied: $shortAppId", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(
                            imageVector = if (copiedAppIdJustNow) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                            contentDescription = "Copy Device Privacy ID",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        if (userType != PremiumManager.UserType.FREE) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.WorkspacePremium,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Supporter / Pro Features Unlocked (${userType.name})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // Community & Optional Supporter Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VolunteerActivism,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Open-source & ad-free",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Core blockers stay 100% free. Claim a free 1-year Community Pass anytime if you need Pro tamper-locks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )
                    }
                }

                Surface(
                    onClick = { showCommunityDialog = true },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("onboarding_community_access_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Favorite,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Request Free 1-Year Community Access",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // Expandable Supporter Tiers & License Key
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_collapsible_pro_section")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showProAndLicenseSection = !showProAndLicenseSection }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WorkspacePremium,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Supporter Tiers & License Key",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (showProAndLicenseSection) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(visible = showProAndLicenseSection) {
                            Column(
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SupportTierChip(
                                        modifier = Modifier.weight(1f),
                                        title = "Monthly",
                                        price = "$4.99",
                                        selected = selectedTier == "monthly",
                                        onClick = {
                                            selectedTier = "monthly"
                                            if (!BuildConfig.IS_PLAYSTORE) {
                                                PaymentManager.openStripeCheckout(context, plan = "monthly")
                                            } else {
                                                Toast.makeText(context, "Subscribe anytime from Profile -> Pro", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                    SupportTierChip(
                                        modifier = Modifier.weight(1f),
                                        title = "Annual",
                                        price = "$39.99",
                                        selected = selectedTier == "annual",
                                        onClick = {
                                            selectedTier = "annual"
                                            if (!BuildConfig.IS_PLAYSTORE) {
                                                PaymentManager.openStripeCheckout(context, plan = "annual")
                                            } else {
                                                Toast.makeText(context, "Subscribe anytime from Profile -> Pro", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                    SupportTierChip(
                                        modifier = Modifier.weight(1f),
                                        title = "Lifetime",
                                        price = "$89.99",
                                        selected = selectedTier == "lifetime",
                                        onClick = {
                                            selectedTier = "lifetime"
                                            if (!BuildConfig.IS_PLAYSTORE) {
                                                PaymentManager.openStripeCheckout(context, plan = "lifetime")
                                            } else {
                                                Toast.makeText(context, "Unlock Lifetime anytime from Profile -> Pro", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedTextField(
                                        value = licenseInput,
                                        onValueChange = { licenseInput = it },
                                        placeholder = { Text("Paste Pro License Key") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            val key = licenseInput.trim()
                                            if (key.isNotEmpty() && premiumManager.redeemLicenseKey(key)) {
                                                userType = premiumManager.getUserType()
                                                licenseInput = ""
                                                Toast.makeText(context, "Pro License Activated!", Toast.LENGTH_LONG).show()
                                            } else {
                                                Toast.makeText(context, "Invalid or expired license key", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text(
                                            text = "Activate",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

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

    if (showCommunityDialog) {
        AlertDialog(
            onDismissRequest = { if (!isSubmittingCommunity) showCommunityDialog = false },
            icon = { Icon(Icons.Outlined.VolunteerActivism, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("1-Year Community Access", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Your Username (${userName.ifBlank { "Guardian" }}) and App ID ($shortAppId) will be linked to your Community Access pass.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = communityEmail,
                        onValueChange = { communityEmail = it },
                        label = { Text("Your Email Address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = communityReason,
                        onValueChange = { communityReason = it },
                        label = { Text("Brief note (Student, seeker, financial need)") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isSubmittingCommunity,
                    shape = CircleShape,
                    onClick = {
                        val cleanEmail = communityEmail.trim()
                        if (cleanEmail.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                            Toast.makeText(context, "Please enter a valid email address", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        isSubmittingCommunity = true
                        val resolvedName = userName.trim().ifEmpty { "Guardian" }
                        val now = System.currentTimeMillis()
                        val oneYearMs = 365L * 24 * 60 * 60 * 1000L
                        loader.saveCompassionateAccessGrant(
                            appId = fullAppId,
                            userName = resolvedName,
                            email = cleanEmail,
                            grantedAt = now,
                            expiresAt = now + oneYearMs,
                            status = "approved"
                        )
                        userType = premiumManager.getUserType()
                        scope.launch(Dispatchers.IO) {
                            try {
                                val rest = SupabaseRest()
                                rest.registerCommunityAccess(
                                    userName = resolvedName,
                                    email = cleanEmail,
                                    appId = fullAppId,
                                    deviceIdentifier = fullAppId
                                )
                                rest.syncUserIdentityWithAppId(
                                    context = context,
                                    userName = resolvedName,
                                    goalMinutes = dailyGoalMinutes
                                )
                            } catch (_: Exception) {}
                            withContext(Dispatchers.Main) {
                                isSubmittingCommunity = false
                                showCommunityDialog = false
                                Toast.makeText(context, "1-Year Community Access Activated.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) {
                    Text(if (isSubmittingCommunity) "Activating..." else "Activate Free Pass")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSubmittingCommunity,
                    shape = CircleShape,
                    onClick = { showCommunityDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SummaryCheckRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = if (isWarning) Icons.Outlined.WarningAmber else Icons.Filled.CheckCircle,
            contentDescription = if (isWarning) "Action needed" else "Configured",
            tint = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SupportTierChip(
    modifier: Modifier = Modifier,
    title: String,
    price: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = price,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Preview(showBackground = true, name = "Step 3 PIN & Barriers")
@Composable
private fun OnboardingPinAndBarriersStepPreview() {
    AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(20.dp)) {
                OnboardingPinAndBarriersStep(
                    pinDraft = OnboardingPinDraft(
                        pin = "4829",
                        confirmPin = "4829",
                        cooldownMinutes = 15,
                        lockSettingsWithPin = true
                    ),
                    alreadyHasPin = false,
                    onUpdateDraft = {}
                )
            }
        }
    }
}
