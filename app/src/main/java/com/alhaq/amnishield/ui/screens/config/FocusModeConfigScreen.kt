/**
 * ============================================================================
 * AmniShield UI - FocusModeConfigScreen (Material 3)
 * ============================================================================
 * Architecture: Central Configuration Hub for Global Focus Mode Settings
 * 
 * Responsibilities:
 * - Default Protection Strategy (Blacklist vs Strict Whitelist)
 * - Target Focus Apps Selection
 * - Global Whitelist / Always-Ignored Apps (Emergency & Essential tools)
 * - Session Strictness & Warning Screen Behavior (Mindful Pause vs Deep Focus Hard Lock)
 * - Home Widget & Quick Start Duration Presets (3 customizable presets)
 * - AutoFocus Schedules Navigation
 * ============================================================================
 */
package com.alhaq.amnishield.ui.screens.config

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.blockers.FocusModeBlocker
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.activity.SelectAppsActivity
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.components.bounceClick
import com.alhaq.amnishield.ui.screens.focus.FocusWebsitesSelectorCard
import com.alhaq.amnishield.ui.fragments.BlocksManagerFragment
import com.alhaq.amnishield.ui.widgets.QuickFocusWidgetProvider
import com.alhaq.amnishield.utils.SavedPreferencesLoader

private const val TAG = "FocusModeConfigScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusModeConfigScreen(
    isServiceEnabled: Boolean,
    onEnableServiceClick: () -> Unit,
    onBack: () -> Unit,
    onSelectAppsClick: () -> Unit,
    onSelectAlwaysWhitelistedClick: () -> Unit,
    onOpenGeneralSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val loader = remember { SavedPreferencesLoader(context) }

    var selectedAppsCount by remember { mutableStateOf(loader.getFocusModeSelectedApps().size) }
    var alwaysWhitelistedCount by remember { mutableStateOf(loader.getAlwaysWhitelistedApps().size) }
    var focusModeType by remember {
        val initialMode = loader.getFocusModeData().modeType
        mutableStateOf(if (initialMode == Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED) Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED else Constants.FOCUS_MODE_BLOCK_SELECTED)
    }

    var strictnessMode by remember { mutableStateOf(loader.getFocusModeStrictness()) }
    var allowEarlyStop by remember { mutableStateOf(loader.isFocusModeEarlyStopAllowed()) }
    var interceptionStyle by remember { mutableStateOf(loader.getFocusModeInterceptionStyle()) }
    var amnispaceAppsCount by remember { mutableStateOf(loader.getAmniSpaceEssentialApps().size) }

    val initialPresets = remember { loader.getQuickFocusDurationPresets() }
    var preset1 by remember { mutableIntStateOf(initialPresets.first) }
    var preset2 by remember { mutableIntStateOf(initialPresets.second) }
    var preset3 by remember { mutableIntStateOf(initialPresets.third) }

    var showPresetDialog by remember { mutableStateOf(false) }
    var showWarningMessageDialog by remember { mutableStateOf(false) }
    var warningMessageInput by remember { mutableStateOf(loader.loadFocusModeWarningInfo().message) }

    val autoFocusRulesCount = remember {
        loader.loadAppBlockerScheduleRules()
            .filter {
                it.packageName.equals("FOCUS_MODE", ignoreCase = true) ||
                it.packageName.equals("focus_mode", ignoreCase = true)
            }
            .map { it.groupId ?: it.id }
            .distinct()
            .size
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Focus Settings",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = onOpenGeneralSettings,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isServiceEnabled) {
                ServiceRequiredCard(onEnableClick = onEnableServiceClick)
            }

            // =========================================================================
            // PROTECTION MODE
            // =========================================================================
            ConfigSectionLabel("PROTECTION MODE")
            TonalConfigCard {
                val isBlockSelected = focusModeType == Constants.FOCUS_MODE_BLOCK_SELECTED
                CompactRadioRow(
                    title = "Block Selected",
                    description = "Block only chosen distracting apps",
                    selected = isBlockSelected,
                    onClick = {
                        focusModeType = Constants.FOCUS_MODE_BLOCK_SELECTED
                        val existingData = loader.getFocusModeData()
                        loader.saveFocusModeData(existingData.copy(modeType = Constants.FOCUS_MODE_BLOCK_SELECTED))
                        broadcastFocusRefresh(context)
                    }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                )
                val isBlockAllExcept = focusModeType == Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED
                CompactRadioRow(
                    title = "Strict Whitelist",
                    description = "Block everything except allowed apps",
                    selected = isBlockAllExcept,
                    onClick = {
                        focusModeType = Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED
                        val existingData = loader.getFocusModeData()
                        loader.saveFocusModeData(existingData.copy(modeType = Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED))
                        broadcastFocusRefresh(context)
                    }
                )
            }

            // =========================================================================
            // TARGETS & PRESETS
            // =========================================================================
            ConfigSectionLabel("TARGETS & PRESETS")
            TonalConfigCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (focusModeType == Constants.FOCUS_MODE_BLOCK_SELECTED) "Distracting Apps" else "Allowed Apps",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$selectedAppsCount app" + (if (selectedAppsCount != 1) "s" else "") + " selected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        FilledTonalButton(
                            onClick = onSelectAppsClick,
                            modifier = Modifier.bounceClick(),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val configuredWebsites = remember {
                        mutableStateListOf<String>().apply {
                            addAll(loader.getFocusModeSelectedWebsites())
                        }
                    }
                    FocusWebsitesSelectorCard(
                        focusModeType = focusModeType,
                        websites = configuredWebsites,
                        onAddWebsite = { domain ->
                            configuredWebsites.add(domain)
                            loader.saveFocusModeSelectedWebsites(configuredWebsites.toList())
                            context.sendBroadcast(
                                Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
                                    .setPackage(context.packageName)
                            )
                        },
                        onRemoveWebsite = { domain ->
                            configuredWebsites.remove(domain)
                            loader.saveFocusModeSelectedWebsites(configuredWebsites.toList())
                            context.sendBroadcast(
                                Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
                                    .setPackage(context.packageName)
                            )
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Quick-Focus Presets",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = { showPresetDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("Customize", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PresetBadge("1", preset1, Modifier.weight(1f))
                        PresetBadge("2", preset2, Modifier.weight(1f))
                        PresetBadge("3", preset3, Modifier.weight(1f))
                    }
                }
            }

            // =========================================================================
            // INTERCEPTION STYLE
            // =========================================================================
            ConfigSectionLabel("INTERCEPTION STYLE")
            TonalConfigCard {
                CompactRadioRow(
                    title = "Focus Space Workspace",
                    description = "Distraction-free overlay with countdown",
                    selected = interceptionStyle == Constants.FOCUS_INTERCEPTION_STYLE_WORKSPACE,
                    onClick = {
                        interceptionStyle = Constants.FOCUS_INTERCEPTION_STYLE_WORKSPACE
                        loader.setFocusModeInterceptionStyle(Constants.FOCUS_INTERCEPTION_STYLE_WORKSPACE)
                    }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                )
                CompactRadioRow(
                    title = "Warning Dialog",
                    description = "Popup reminder with remaining time",
                    selected = interceptionStyle == Constants.FOCUS_INTERCEPTION_STYLE_DIALOG,
                    onClick = {
                        interceptionStyle = Constants.FOCUS_INTERCEPTION_STYLE_DIALOG
                        loader.setFocusModeInterceptionStyle(Constants.FOCUS_INTERCEPTION_STYLE_DIALOG)
                    }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                )
                CompactRadioRow(
                    title = "Silent Exit",
                    description = "Closes blocked app with no overlay",
                    selected = interceptionStyle == Constants.FOCUS_INTERCEPTION_STYLE_SILENT,
                    onClick = {
                        interceptionStyle = Constants.FOCUS_INTERCEPTION_STYLE_SILENT
                        loader.setFocusModeInterceptionStyle(Constants.FOCUS_INTERCEPTION_STYLE_SILENT)
                    }
                )

                if (interceptionStyle == Constants.FOCUS_INTERCEPTION_STYLE_WORKSPACE) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                    CompactActionRow(
                        icon = Icons.Outlined.Apps,
                        title = "Workspace Apps",
                        subtitle = "$amnispaceAppsCount essential tools",
                        onClick = onSelectAlwaysWhitelistedClick
                    )
                }

                if (interceptionStyle == Constants.FOCUS_INTERCEPTION_STYLE_DIALOG) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                    CompactActionRow(
                        icon = Icons.Outlined.EditNote,
                        title = "Warning Message",
                        subtitle = warningMessageInput,
                        onClick = { showWarningMessageDialog = true }
                    )
                }
            }

            // =========================================================================
            // ENFORCEMENT & SAFETY
            // =========================================================================
            ConfigSectionLabel("ENFORCEMENT")
            TonalConfigCard {
                CompactActionRow(
                    icon = Icons.Outlined.VerifiedUser,
                    title = "Always-Whitelisted Apps",
                    subtitle = "$alwaysWhitelistedCount emergency & essential apps",
                    onClick = onSelectAlwaysWhitelistedClick
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Strict Enforcement",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (strictnessMode == FocusModeBlocker.STRICTNESS_HARD_LOCK) "Instant exit on blocked app" else "Standard reminder",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = strictnessMode == FocusModeBlocker.STRICTNESS_HARD_LOCK,
                        onCheckedChange = { checked ->
                            strictnessMode = if (checked) FocusModeBlocker.STRICTNESS_HARD_LOCK else FocusModeBlocker.STRICTNESS_MINDFUL_PAUSE
                            loader.setFocusModeStrictness(strictnessMode)
                            broadcastFocusRefresh(context)
                        }
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Early Stop",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (allowEarlyStop) "Can stop session before timer ends" else "Locked until timer expires",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = allowEarlyStop,
                        onCheckedChange = { checked ->
                            allowEarlyStop = checked
                            loader.setFocusModeEarlyStopAllowed(checked)
                        }
                    )
                }
            }

            // =========================================================================
            // SCHEDULES
            // =========================================================================
            ConfigSectionLabel("SCHEDULES")
            TonalConfigCard {
                CompactActionRow(
                    icon = Icons.Outlined.CalendarMonth,
                    title = "Automated Schedules",
                    subtitle = "$autoFocusRulesCount schedule" + if (autoFocusRulesCount != 1) "s" else "",
                    onClick = {
                        val intent = Intent(context, FragmentActivity::class.java).apply {
                            putExtra("fragment", BlocksManagerFragment.FRAGMENT_ID)
                            putExtra("filter_type", "Focus Mode")
                        }
                        context.startActivity(intent)
                    }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Presets Customization Dialog
    if (showPresetDialog) {
        var tempP1 by remember { mutableIntStateOf(preset1) }
        var tempP2 by remember { mutableIntStateOf(preset2) }
        var tempP3 by remember { mutableIntStateOf(preset3) }

        AlertDialog(
            onDismissRequest = { showPresetDialog = false },
            title = { Text("Customize Focus Presets", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    PresetSliderRow(label = "Preset 1", minutes = tempP1, onValueChange = { tempP1 = it })
                    PresetSliderRow(label = "Preset 2", minutes = tempP2, onValueChange = { tempP2 = it })
                    PresetSliderRow(label = "Preset 3", minutes = tempP3, onValueChange = { tempP3 = it })
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        preset1 = tempP1
                        preset2 = tempP2
                        preset3 = tempP3
                        loader.saveQuickFocusDurationPresets(tempP1, tempP2, tempP3)
                        showPresetDialog = false
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPresetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Focus Warning Dialog Message Customization Dialog
    if (showWarningMessageDialog) {
        var tempMsg by remember { mutableStateOf(warningMessageInput) }

        AlertDialog(
            onDismissRequest = { showWarningMessageDialog = false },
            title = { Text("Focus Warning Message", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Customize the message shown when a restricted app is blocked during a focus session.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = tempMsg,
                        onValueChange = { tempMsg = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Reminder Message") },
                        placeholder = { Text("This app is restricted during your active Focus Session.") },
                        shape = RoundedCornerShape(12.dp),
                        maxLines = 4
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = tempMsg.trim().ifEmpty { "This app is restricted during your active Focus Session." }
                        warningMessageInput = trimmed
                        loader.saveFocusModeWarningInfo(loader.loadFocusModeWarningInfo().copy(message = trimmed))
                        showWarningMessageDialog = false
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWarningMessageDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ConfigSectionLabel(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 0.8.sp,
        modifier = modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun TonalConfigCard(
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun CompactRadioRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick
        )
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CompactActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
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
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PresetBadge(
    label: String,
    minutes: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${minutes}m",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun PresetSliderRow(
    label: String,
    minutes: Int,
    onValueChange: (Int) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text("${minutes} mins", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = minutes.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = 5f..120f,
            steps = 22
        )
    }
}

@Composable
private fun ServiceRequiredCard(onEnableClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .bounceClick()
                .clickable { onEnableClick() }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Accessibility Service Disabled", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                Text("Tap to enable AmniShield Accessibility Service to enforce Focus Mode.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f))
            }
        }
    }
}

private fun broadcastFocusRefresh(context: Context) {
    val intent = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE).apply {
        setPackage(context.packageName)
    }
    context.sendBroadcast(intent)
}
