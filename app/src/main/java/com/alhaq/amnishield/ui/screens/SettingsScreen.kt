package com.alhaq.amnishield.ui.screens

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.security.AccountEmailLinkPolicy
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.components.AmniShieldToggleButton
import com.alhaq.amnishield.ui.components.BetaBadge
import com.alhaq.amnishield.ui.components.CooldownSelectionDialog
import com.alhaq.amnishield.ui.components.PinPromptDialog
import com.alhaq.amnishield.ui.components.PreviewBadge
import com.alhaq.amnishield.ui.components.ResetPinChooserDialog
import com.alhaq.amnishield.ui.components.RestoreBypassChallengeDialog
import com.alhaq.amnishield.ui.components.bounceClick
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.utils.FeatureGates

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: AmniShieldState,
    viewModel: AmniShieldViewModel,
    onNavigateToProfile: () -> Unit,
    onBackupRestore: () -> Unit,
    onReminders: () -> Unit,
    onShareCrashLogs: () -> Unit,
    onDiagnostics: () -> Unit = {},
    onHelpFAQ: () -> Unit,
    onAbout: () -> Unit,
    onLanguage: () -> Unit,
    onSignOut: () -> Unit,
    onToggleUsageLimit: (Boolean) -> Unit = {},
    onToggleAppUsageTracking: (Boolean) -> Unit = {},
    onToggleWebsiteUsageTracking: (Boolean) -> Unit = {},
    onToggleReelsTracking: (Boolean) -> Unit = {},
    onUpdatePinResetCooldown: (Int) -> Unit = {},
    onUpdateEmergencyCooldown: (Int) -> Unit = {},
    showTopAppBar: Boolean = false,
    onBack: () -> Unit = {},
    onNavigateToJourney: (() -> Unit)? = null,
    onNavigateToAntiUninstall: () -> Unit = {},
    onTogglePinSecurity: (Boolean, String) -> Unit = { _, _ -> },
    onToggleAppLock: (Boolean) -> Unit = {},
    onToggleBypassPinLock: (Boolean) -> Unit = {},
    onNavigateToPremium: () -> Unit = {},
    onNavigateToRoadmap: () -> Unit = {},
    onNavigateToSupport: () -> Unit = {}
) {
    val context = LocalContext.current
    val preferencesLoader = remember { com.alhaq.amnishield.utils.SavedPreferencesLoader(context.applicationContext) }
    val isFounderThemeUnlocked = remember { preferencesLoader.isFounderThemeUnlocked() }
    var showPinCooldownDialog by remember { mutableStateOf(false) }
    var isWidgetsExpanded by remember { mutableStateOf(false) }
    var isAdvancedExpanded by remember { mutableStateOf(false) }
    val premiumManager = remember { PremiumManager(context.applicationContext) }
    val isPreviewEligible = remember(
        state.isPremiumUser,
        state.isFounderPassActive,
        premiumManager.isCompassionateAccessActive()
    ) {
        premiumManager.isPremium()
    }
    var isPreviewFeaturesEnabled by remember {
        mutableStateOf(preferencesLoader.isPreviewFeaturesEnabled())
    }
    var appLockMode by remember { mutableStateOf(preferencesLoader.getAppLockMode()) }
    var showAppLockPinSetupDialog by remember { mutableStateOf(false) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showPinVerifyDialog by remember { mutableStateOf(false) }
    var showPinResetChooserDialog by remember { mutableStateOf(false) }
    var showPinChangeDialog by remember { mutableStateOf(false) }
    var showPinResetDialog by remember { mutableStateOf(false) }
    var pinResetRequestedAt by remember { mutableLongStateOf(preferencesLoader.getPinResetRequestedTimestamp()) }
    var pinResetRemainingMs by remember { mutableLongStateOf(preferencesLoader.getPinResetRemainingMillis()) }
    var pendingChallengeTitle by remember { mutableStateOf("Verify Bypass Protection") }
    var pendingChallengeSubtitle by remember {
        mutableStateOf("Complete your active protection check before importing backup data.")
    }
    var pendingSyncChallenges by remember { mutableStateOf<List<BypassProtectionChallenge>?>(null) }
    var pendingProtectedSyncAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(pinResetRequestedAt, showPinResetDialog, showPinCooldownDialog) {
        pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
        pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
        while (preferencesLoader.isPinResetCooldownActive()) {
            kotlinx.coroutines.delay(1000L)
            pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
            pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
        }
        pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
        pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
    }

    fun runWithGlobalBypassProtection(
        actionTitle: String = "Verify Bypass Protection",
        actionSubtitle: String = "Complete your active protection check before importing backup data.",
        action: () -> Unit
    ) {
        val challenges = AccountEmailLinkPolicy.resolveGlobalSyncChallenges(context)
        if (challenges.isNotEmpty()) {
            pendingChallengeTitle = actionTitle
            pendingChallengeSubtitle = actionSubtitle
            pendingProtectedSyncAction = action
            pendingSyncChallenges = challenges
        } else {
            action()
        }
    }

    pendingSyncChallenges?.let { activeChallenges ->
        RestoreBypassChallengeDialog(
            challenges = activeChallenges,
            actionTitle = pendingChallengeTitle,
            actionSubtitle = pendingChallengeSubtitle,
            onDismiss = {
                pendingSyncChallenges = null
                pendingProtectedSyncAction = null
            },
            onAllChallengesPassed = {
                val action = pendingProtectedSyncAction
                pendingSyncChallenges = null
                pendingProtectedSyncAction = null
                action?.invoke()
            }
        )
    }

    if (showPinCooldownDialog) {
        val isPinCountdownActive = preferencesLoader.isPinResetCooldownActive()
        CooldownSelectionDialog(
            title = "PIN Reset Cooldown",
            subtitle = "Enforce a waiting delay before a forgotten PIN can be reset. Minimum: 2 minutes (5 minutes recommended).",
            selectedMinutes = state.pinResetCooldownMinutes,
            minAllowedMinutes = if (isPinCountdownActive) state.pinResetCooldownMinutes else 2,
            lockReason = if (isPinCountdownActive) {
                "A PIN reset countdown is active. You cannot lower this cooldown until it finishes or is cancelled."
            } else null,
            onDismiss = { showPinCooldownDialog = false },
            onSelectMinutes = { mins ->
                if (preferencesLoader.isPinResetCooldownActive() && mins < state.pinResetCooldownMinutes) {
                    Toast.makeText(
                        context,
                        "Cannot lower cooldown while a PIN reset countdown is active.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@CooldownSelectionDialog
                }
                showPinCooldownDialog = false
                onUpdatePinResetCooldown(mins)
                pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
            }
        )
    }

    if (showAppLockPinSetupDialog) {
        PinPromptDialog(
            isSettingUp = true,
            title = "Set App Launch PIN",
            subtitle = "Choose a separate 4-digit PIN used only to open AmniShield",
            onDismiss = { showAppLockPinSetupDialog = false },
            onPinSuccess = { appPin ->
                showAppLockPinSetupDialog = false
                preferencesLoader.setAppLockCustomPin(appPin)
                preferencesLoader.setAppLockMode(SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN)
                appLockMode = SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN
                onToggleAppLock(true)
            }
        )
    }

    if (showPinSetupDialog) {
        PinPromptDialog(
            isSettingUp = true,
            title = "Setup Global Anti-Bypass PIN",
            subtitle = "Protects Settings, Always-On Shields (Global PIN), and Anti-Uninstall",
            onDismiss = { showPinSetupDialog = false },
            onPinSuccess = { pin ->
                showPinSetupDialog = false
                preferencesLoader.saveGlobalAntiBypassPin(pin, linkAntiUninstall = true)
                onTogglePinSecurity(true, pin)
            }
        )
    }

    if (showPinVerifyDialog) {
        PinPromptDialog(
            correctPin = state.profilePin,
            title = "Verify Existing PIN",
            subtitle = "Enter current PIN to disable PIN security",
            allowForgotPin = true,
            onDismiss = { showPinVerifyDialog = false },
            onPinSuccess = {
                showPinVerifyDialog = false
                onTogglePinSecurity(false, "")
            },
            onPinResetCompleted = { newPin ->
                showPinVerifyDialog = false
                onTogglePinSecurity(true, newPin)
            }
        )
    }

    if (showPinResetChooserDialog) {
        ResetPinChooserDialog(
            cooldownMinutes = state.pinResetCooldownMinutes,
            onDismiss = { showPinResetChooserDialog = false },
            onStartForgottenPinReset = {
                preferencesLoader.requestPinReset()
                pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
                pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
                showPinResetChooserDialog = false
                showPinResetDialog = true
            },
            onChangeKnownPin = {
                showPinResetChooserDialog = false
                showPinChangeDialog = true
            }
        )
    }

    if (showPinChangeDialog) {
        PinPromptDialog(
            correctPin = state.profilePin,
            title = "Verify Current PIN",
            subtitle = "Enter your current PIN to choose a new one",
            allowForgotPin = false,
            switchToSetupAfterVerify = true,
            onDismiss = { showPinChangeDialog = false },
            onPinSuccess = { newPin ->
                showPinChangeDialog = false
                onTogglePinSecurity(true, newPin)
            },
            onPinResetCompleted = { newPin ->
                showPinChangeDialog = false
                onTogglePinSecurity(true, newPin)
            }
        )
    }

    if (showPinResetDialog) {
        PinPromptDialog(
            correctPin = state.profilePin,
            title = "Reset Security PIN",
            subtitle = "Delayed PIN reset sequence",
            allowForgotPin = false,
            onDismiss = {
                showPinResetDialog = false
                pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
                pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
            },
            onPinSuccess = { newPin ->
                showPinResetDialog = false
                pinResetRequestedAt = 0L
                pinResetRemainingMs = 0L
                onTogglePinSecurity(true, newPin)
            },
            onPinResetCompleted = { newPin ->
                showPinResetDialog = false
                pinResetRequestedAt = 0L
                pinResetRemainingMs = 0L
                onTogglePinSecurity(true, newPin)
            },
            onResetCancelled = {
                showPinResetDialog = false
                pinResetRequestedAt = 0L
                pinResetRemainingMs = 0L
            }
        )
    }

    Scaffold(
        contentWindowInsets = if (showTopAppBar) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
        topBar = {
            if (showTopAppBar) {
                TopAppBar(
                    title = { Text("Settings", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_lazy_column")
                .padding(paddingValues)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp)
        ) {
            if (!showTopAppBar) {
                item {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // USER PROFILE & ACCOUNT
            item {
                Text(
                    text = "PROFILE & ACCOUNT",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bounceClick { onNavigateToProfile() }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val settingsProfileBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                                initialValue = null,
                                state.profileImageUri
                            ) {
                                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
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
                            val selectedPreset = remember(state.profileAvatarId) {
                                PRESET_AVATARS.find { it.id == state.profileAvatarId }
                            }

                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                val decodedBitmap = settingsProfileBitmap
                                if (decodedBitmap != null) {
                                    androidx.compose.foundation.Image(
                                        bitmap = decodedBitmap,
                                        contentDescription = "Profile photo",
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else if (selectedPreset != null) {
                                    Icon(
                                        imageVector = selectedPreset.icon,
                                        contentDescription = selectedPreset.name,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                } else {
                                    Text(
                                        text = state.userName.take(2).uppercase().ifBlank { "G" },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.userName.ifBlank { "Guardian" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = state.userBio.ifBlank {
                                        state.userEmail.ifBlank { "Tap to manage profile & identity" }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }

                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Edit Profile",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // Integrated Sign Out Action
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bounceClick { runWithGlobalBypassProtection { onSignOut() } }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                        contentDescription = "Sign Out",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(16.dp))

                                Column {
                                    Text(
                                        text = "Sign Out",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "Sign out of your active account",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // APPEARANCE
            item {
                Text(
                    text = "APPEARANCE",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        // Custom Theme Selection row
                        var expandedThemeMenu by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bounceClick { expandedThemeMenu = true }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Palette,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }

                                Spacer(modifier = Modifier.width(16.dp))

                                Column {
                                    Text(
                                        "App Theme",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val themePref = com.alhaq.amnishield.utils.ThemeUtils.getSelectedThemePref(context)
                                    val isSystemDark = com.alhaq.amnishield.utils.ThemeUtils.isSystemInDarkMode(context)
                                    Text(
                                        text = when (themePref) {
                                            com.alhaq.amnishield.utils.ThemeUtils.THEME_FOUNDER, "founder_obsidian" -> "Founder Obsidian (Champagne Gold • Prestige)"
                                            com.alhaq.amnishield.utils.ThemeUtils.THEME_PURPLE -> "Cosmic Night (Deep Violet • Dark)"
                                            com.alhaq.amnishield.utils.ThemeUtils.THEME_EMERALD -> "Emerald Calm (Pearl Teal • Light)"
                                            com.alhaq.amnishield.utils.ThemeUtils.THEME_EMERALD_DARK -> "Emerald Dark (Deep Forest • Dark)"
                                            com.alhaq.amnishield.utils.ThemeUtils.THEME_SUNSET -> "Sunset Glow (Warm Sand • Light)"
                                            else -> "System Default (Auto: ${if (isSystemDark) "Emerald Dark" else "Emerald Calm"})"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Selection popup Menu drop-down option
                            Box {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                DropdownMenu(
                                    expanded = expandedThemeMenu,
                                    onDismissRequest = { expandedThemeMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("System Default (Auto Detect • Default)") },
                                        onClick = {
                                            viewModel.updateTheme(AppTheme.SYSTEM_DEFAULT)
                                            val prefs = context.getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE)
                                            prefs.edit().putString("theme_style", com.alhaq.amnishield.utils.ThemeUtils.THEME_SYSTEM).apply()
                                            expandedThemeMenu = false
                                            (context as? android.app.Activity)?.recreate()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Emerald Calm (Pearl Teal • Light)") },
                                        onClick = {
                                            viewModel.updateTheme(AppTheme.EMERALD_CALM)
                                            val prefs = context.getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE)
                                            prefs.edit().putString("theme_style", com.alhaq.amnishield.utils.ThemeUtils.THEME_EMERALD).apply()
                                            expandedThemeMenu = false
                                            (context as? android.app.Activity)?.recreate()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Emerald Dark (Deep Forest • Dark)") },
                                        onClick = {
                                            viewModel.updateTheme(AppTheme.EMERALD_DARK)
                                            val prefs = context.getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE)
                                            prefs.edit().putString("theme_style", com.alhaq.amnishield.utils.ThemeUtils.THEME_EMERALD_DARK).apply()
                                            expandedThemeMenu = false
                                            (context as? android.app.Activity)?.recreate()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Cosmic Night (Deep Violet • Optional)") },
                                        onClick = {
                                            viewModel.updateTheme(AppTheme.COSMIC_NIGHT)
                                            val prefs = context.getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE)
                                            prefs.edit().putString("theme_style", com.alhaq.amnishield.utils.ThemeUtils.THEME_PURPLE).apply()
                                            expandedThemeMenu = false
                                            (context as? android.app.Activity)?.recreate()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Sunset Glow (Warm Sand • Light)") },
                                        onClick = {
                                            viewModel.updateTheme(AppTheme.SUNSET_GLOW)
                                            val prefs = context.getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE)
                                            prefs.edit().putString("theme_style", com.alhaq.amnishield.utils.ThemeUtils.THEME_SUNSET).apply()
                                            expandedThemeMenu = false
                                            (context as? android.app.Activity)?.recreate()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("Founder Obsidian (Gold • Prestige)")
                                                if (!isFounderThemeUnlocked) {
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Icon(
                                                        imageVector = Icons.Default.Lock,
                                                        contentDescription = "Locked",
                                                        modifier = Modifier.size(14.dp),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        },
                                        onClick = {
                                            if (isFounderThemeUnlocked) {
                                                viewModel.updateTheme(AppTheme.FOUNDER_OBSIDIAN)
                                                val prefs = context.getSharedPreferences("theme_prefs", android.content.Context.MODE_PRIVATE)
                                                prefs.edit().putString("theme_style", com.alhaq.amnishield.utils.ThemeUtils.THEME_FOUNDER).apply()
                                                expandedThemeMenu = false
                                                (context as? android.app.Activity)?.recreate()
                                            } else {
                                                expandedThemeMenu = false
                                                android.widget.Toast.makeText(context, "Founder Obsidian is exclusive to Founding Supporters.", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .bounceClick { onLanguage() }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.width(16.dp))

                                Text(
                                    "Language",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "Change",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // FEATURES
            item {
                Text(
                    text = "FEATURES",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        // Feature Toggle: App Usage Tracker
                        SettingsToggleRow(
                            icon = Icons.Default.BarChart,
                            title = "App Usage Tracker",
                            checked = state.isAppUsageTrackingEnabled,
                            onCheckedChange = { onToggleAppUsageTracking(it) }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // Feature Toggle: Website Usage Tracker
                        SettingsToggleRow(
                            icon = Icons.Default.Language,
                            title = "Website Usage Tracker",
                            checked = state.isWebsiteUsageTrackingEnabled,
                            onCheckedChange = { onToggleWebsiteUsageTracking(it) }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // Feature Toggle: Reels Doom-Scroll Tracker
                        val trackerPrefsLoader = remember { SavedPreferencesLoader(context.applicationContext) }
                        var overlayCounterEnabled by remember { mutableStateOf(trackerPrefsLoader.isReelsOverlayCounterEnabled()) }
                        var overlayDisplayMode by remember { mutableIntStateOf(trackerPrefsLoader.getOverlayCounterDisplayMode()) }
                        var overlayTargetApps by remember { mutableStateOf(trackerPrefsLoader.getReelsOverlayApps()) }
                        val overlayAppsLauncher = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.StartActivityForResult()
                        ) { result ->
                            if (result.resultCode == Activity.RESULT_OK) {
                                val selected = result.data?.getStringArrayListExtra("SELECTED_APPS")?.toSet() ?: emptySet()
                                overlayTargetApps = selected
                                trackerPrefsLoader.setReelsOverlayApps(selected)
                                context.applicationContext.sendBroadcast(
                                    Intent(com.alhaq.amnishield.services.AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER).apply {
                                        setPackage(context.packageName)
                                    }
                                )
                            }
                        }

                        SettingsToggleRow(
                            icon = Icons.Default.PlayCircle,
                            title = "Reels & Shorts Tracker",
                            checked = state.isReelsTrackingEnabled,
                            onCheckedChange = { onToggleReelsTracking(it) }
                        )

                        if (state.isReelsTrackingEnabled) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )

                            SettingsToggleRow(
                                icon = Icons.Outlined.Layers,
                                title = "Floating Reels Counter Overlay",
                                checked = overlayCounterEnabled,
                                onCheckedChange = { enabled ->
                                    overlayCounterEnabled = enabled
                                    trackerPrefsLoader.setReelsOverlayCounterEnabled(enabled)
                                    context.applicationContext.sendBroadcast(
                                        Intent(com.alhaq.amnishield.services.AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER).apply {
                                            setPackage(context.packageName)
                                        }
                                    )
                                }
                            )

                            if (overlayCounterEnabled) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Counter Badge Format",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val modes = listOf(
                                            SavedPreferencesLoader.OVERLAY_MODE_BOTH to "Both",
                                            SavedPreferencesLoader.OVERLAY_MODE_COUNT to "Count",
                                            SavedPreferencesLoader.OVERLAY_MODE_TIME to "Time"
                                        )
                                        modes.forEach { (modeVal, modeLabel) ->
                                            FilterChip(
                                                selected = overlayDisplayMode == modeVal,
                                                onClick = {
                                                    overlayDisplayMode = modeVal
                                                    trackerPrefsLoader.setOverlayCounterDisplayMode(modeVal)
                                                },
                                                label = { Text(modeLabel) }
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val pickIntent = Intent(context, com.alhaq.amnishield.ui.activity.SelectAppsActivity::class.java).apply {
                                                putStringArrayListExtra("PRE_SELECTED_APPS", ArrayList(overlayTargetApps))
                                            }
                                            overlayAppsLauncher.launch(pickIntent)
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Overlay Target Apps (${overlayTargetApps.size})")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // SECURITY & ANTI-BYPASS
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "SECURITY & ANTI-BYPASS",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.sp
                    )
                    BetaBadge()
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        SettingsNavigationRow(
                            icon = Icons.Outlined.AdminPanelSettings,
                            title = "Anti-Uninstall Protection",
                            subtitle = if (state.isAntiUninstallEnabled) {
                                "Active — Device Admin uninstall defense enabled"
                            } else {
                                "Inactive — prevent app removal during blocks"
                            },
                            badge = { BetaBadge() },
                            onClick = onNavigateToAntiUninstall
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        val isSettingsLockOn = state.isBypassPinLockEnabled || preferencesLoader.isBypassPinLockEnabled()
                        val appLockBaseSubtitle = when (appLockMode) {
                            SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN -> "Unlocks app with separate App Launch PIN"
                            SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN -> "Unlocks app with Global Anti-Bypass PIN"
                            else -> "Unlocks app with Device Lock / Biometrics"
                        }
                        SettingsToggleRow(
                            icon = Icons.Outlined.AppShortcut,
                            title = "App Lock",
                            subtitle = if (isSettingsLockOn) {
                                "$appLockBaseSubtitle · Protected by Settings Lock"
                            } else {
                                appLockBaseSubtitle
                            },
                            switchTestTag = "settings_app_lock_switch",
                            checked = state.isAppLockEnabled,
                            onCheckedChange = { enabled ->
                                if (!enabled && (preferencesLoader.isBypassPinLockEnabled() || state.isBypassPinLockEnabled)) {
                                    runWithGlobalBypassProtection(
                                        actionTitle = "Verify Bypass Protection",
                                        actionSubtitle = "Complete your active protection check before turning off App Lock."
                                    ) {
                                        onToggleAppLock(false)
                                    }
                                } else {
                                    onToggleAppLock(enabled)
                                }
                            }
                        )

                        if (state.isAppLockEnabled) {
                            var appLockModeMenuExpanded by remember { mutableStateOf(false) }
                            val modeOptions = remember(state.isPinProtectionEnabled) {
                                buildList {
                                    add(SavedPreferencesLoader.APP_LOCK_MODE_DEVICE to "Device Lock")
                                    add(SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN to "App PIN")
                                    if (state.isPinProtectionEnabled) {
                                        add(SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN to "Global PIN")
                                    }
                                }
                            }
                            LaunchedEffect(state.isPinProtectionEnabled, appLockMode) {
                                if (!state.isPinProtectionEnabled && appLockMode == SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN) {
                                    preferencesLoader.setAppLockMode(SavedPreferencesLoader.APP_LOCK_MODE_DEVICE)
                                    appLockMode = SavedPreferencesLoader.APP_LOCK_MODE_DEVICE
                                }
                            }
                            val currentModeLabel = modeOptions.firstOrNull { it.first == appLockMode }?.second ?: "Device Lock"

                            HorizontalDivider(
                                modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 56.dp, end = 16.dp, bottom = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .testTag("settings_app_lock_mode_dropdown")
                                        .clickable { appLockModeMenuExpanded = true }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Unlock Method",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = currentModeLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Icon(
                                            imageVector = Icons.Default.ArrowDropDown,
                                            contentDescription = "Choose App Lock unlock method",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                DropdownMenu(
                                    expanded = appLockModeMenuExpanded,
                                    onDismissRequest = { appLockModeMenuExpanded = false }
                                ) {
                                    modeOptions.forEach { (modeKey, label) ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = label,
                                                    fontWeight = if (appLockMode == modeKey) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = {
                                                if (appLockMode == modeKey) {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            },
                                            onClick = {
                                                appLockModeMenuExpanded = false
                                                val applyModeChange = {
                                                    if (modeKey == SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN &&
                                                        preferencesLoader.getAppLockCustomPin().isEmpty()
                                                    ) {
                                                        showAppLockPinSetupDialog = true
                                                    } else if (modeKey == SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN &&
                                                        !state.isPinProtectionEnabled &&
                                                        preferencesLoader.getPinCode().isEmpty()
                                                    ) {
                                                        showPinSetupDialog = true
                                                    } else {
                                                        preferencesLoader.setAppLockMode(modeKey)
                                                        appLockMode = modeKey
                                                    }
                                                }
                                                if (modeKey != appLockMode && (preferencesLoader.isBypassPinLockEnabled() || state.isBypassPinLockEnabled)) {
                                                    runWithGlobalBypassProtection(
                                                        actionTitle = "Verify Bypass Protection",
                                                        actionSubtitle = "Complete your active protection check before changing App Lock mode."
                                                    ) {
                                                        applyModeChange()
                                                    }
                                                } else {
                                                    applyModeChange()
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        SettingsToggleRow(
                            icon = Icons.Outlined.Lock,
                            title = "Global Anti-Bypass PIN",
                            subtitle = "Master PIN for cooldowns, resets, sign-out & protection overrides",
                            badge = { BetaBadge() },
                            checked = state.isPinProtectionEnabled,
                            onCheckedChange = { checked ->
                                if (checked) showPinSetupDialog = true else showPinVerifyDialog = true
                            }
                        )

                        if (state.isPinProtectionEnabled) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )

                            SettingsToggleRow(
                                icon = Icons.Outlined.Security,
                                title = "Require PIN for Settings & Protection",
                                subtitle = "Require Global PIN for Settings, App Lock, blockers & Anti-Uninstall",
                                badge = { BetaBadge() },
                                switchTestTag = "settings_lock_settings_switch",
                                checked = state.isBypassPinLockEnabled,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        onToggleBypassPinLock(true)
                                    } else {
                                        runWithGlobalBypassProtection(
                                            actionTitle = "Verify Bypass Protection",
                                            actionSubtitle = "Complete your active protection check before turning off Require PIN for Settings & Protection."
                                        ) {
                                            onToggleBypassPinLock(false)
                                        }
                                    }
                                }
                            )

                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )

                            val isPinResetPending = pinResetRequestedAt > 0L && pinResetRemainingMs > 0L
                            val isPinResetReady = pinResetRequestedAt > 0L && pinResetRemainingMs <= 0L
                            val resetSubtitle = when {
                                isPinResetReady -> "Reset ready — tap to set your new PIN"
                                isPinResetPending -> {
                                    val secs = (pinResetRemainingMs / 1000L).coerceAtLeast(0L)
                                    "Reset pending — %02d:%02d remaining".format((secs / 60).toInt(), (secs % 60).toInt())
                                }
                                else -> "Start delayed reset or change your known PIN"
                            }

                            SettingsNavigationRow(
                                icon = Icons.Outlined.LockReset,
                                title = "Reset Global PIN",
                                subtitle = resetSubtitle,
                                onClick = {
                                    pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
                                    pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
                                    if (preferencesLoader.isPinResetReady() || preferencesLoader.isPinResetCooldownActive()) {
                                        showPinResetDialog = true
                                    } else {
                                        showPinResetChooserDialog = true
                                    }
                                }
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )

                        // PIN Reset Cooldown
                        val isPinCooldownLocked = pinResetRequestedAt > 0L && pinResetRemainingMs > 0L
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runWithGlobalBypassProtection(
                                        actionTitle = "Verify Bypass Protection",
                                        actionSubtitle = "Complete your active protection check before changing the PIN reset cooldown."
                                    ) {
                                        pinResetRequestedAt = preferencesLoader.getPinResetRequestedTimestamp()
                                        pinResetRemainingMs = preferencesLoader.getPinResetRemainingMillis()
                                        showPinCooldownDialog = true
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = Color(0xFF6366F1),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "PIN Reset Cooldown",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isPinCooldownLocked) {
                                        "Countdown active — lowering locked until reset completes"
                                    } else {
                                        "Minimum delay before forgotten PIN can be reset"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${state.pinResetCooldownMinutes} mins",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // HOME SCREEN WIDGETS
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isWidgetsExpanded = !isWidgetsExpanded }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Widgets,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = "Home Screen Widgets",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "4 widgets available to pin",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (isWidgetsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isWidgetsExpanded) "Collapse widgets" else "Expand widgets",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        androidx.compose.animation.AnimatedVisibility(visible = isWidgetsExpanded) {
                            Column(
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                WidgetPinRow(
                                    icon = Icons.Outlined.BarChart,
                                    title = "Screen Time & Usage Widget",
                                    description = "Track total screen time and top 3 used apps in real-time.",
                                    onPin = { pinWidgetToHomeScreen(context, "com.alhaq.amnishield.ui.widgets.ScreentimeWidgetProvider") }
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                WidgetPinRow(
                                    icon = Icons.Outlined.Movie,
                                    title = "Reels & Shorts Metrics Widget",
                                    description = "Monitor daily Reels scrolled count, usage limit progress, and blocker status.",
                                    onPin = { pinWidgetToHomeScreen(context, "com.alhaq.amnishield.ui.widgets.ReelsMetricsWidgetProvider") }
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                WidgetPinRow(
                                    icon = Icons.Outlined.Timer,
                                    title = "Quick Focus Space Widget",
                                    description = "Start instant Quick Focus sessions with customized duration presets directly from your Home screen.",
                                    onPin = { pinWidgetToHomeScreen(context, "com.alhaq.amnishield.ui.widgets.QuickFocusWidgetProvider") }
                                )

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                WidgetPinRow(
                                    icon = Icons.Outlined.SelfImprovement,
                                    title = "Mindful Breathing Space Widget",
                                    description = "Launches full-screen AmniSpace breathing directly from your home screen.",
                                    onPin = { pinWidgetToHomeScreen(context, "com.alhaq.amnishield.ui.widgets.BreathingWidgetProvider") }
                                )

                                // Widget Breathing Duration Selector
                                val prefsLoader = remember { SavedPreferencesLoader(context) }
                                var widgetDurationMins by remember { mutableIntStateOf(prefsLoader.getBreathingWidgetDurationMinutes()) }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, bottom = 4.dp)
                                ) {
                                    Text(
                                        text = "Widget Session Duration: ${widgetDurationMins} min",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(1, 2, 3, 5).forEach { mins ->
                                            val isSelected = widgetDurationMins == mins
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    widgetDurationMins = mins
                                                    prefsLoader.setBreathingWidgetDurationMinutes(mins)
                                                },
                                                label = { Text("${mins}m", fontSize = 12.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                                                shape = RoundedCornerShape(8.dp),
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // GENERAL
            item {
                Text(
                    text = "GENERAL",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        SettingsNavigationRow(icon = Icons.Outlined.CloudUpload, title = "Backup & Restore", onClick = onBackupRestore)
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Notifications,
                            title = "Notifications & Reminders",
                            subtitle = "Daily reports, doomscroll alerts, wellbeing tips",
                            onClick = onReminders
                        )
                    }
                }
            }

            // PRIVACY & DATA RIGHTS
            item {
                Text(
                    text = "PRIVACY & DATA RIGHTS",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Shield,
                            title = "Privacy Policy",
                            subtitle = "UK GDPR, zero-telemetry disclosure, and rights",
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Constants.PRIVACY_POLICY_URL)))
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToProfile() }
                                .padding(16.dp)
                                .testTag("settings_account_deletion_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteSweep,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Account & Data Deletion",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Manage protected account erasure in Profile",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Open Profile for account deletion",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // ADVANCED
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isAdvancedExpanded = !isAdvancedExpanded }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Advanced",
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        BetaBadge()
                                    }
                                    Text(
                                        text = "Smart insights, preview features & diagnostics",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (isAdvancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isAdvancedExpanded) "Collapse advanced settings" else "Expand advanced settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        androidx.compose.animation.AnimatedVisibility(visible = isAdvancedExpanded) {
                            Column {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val next = !state.smartRecommendationsEnabled
                                            preferencesLoader.setSmartRecommendationsEnabled(next)
                                            viewModel.toggleSmartRecommendations()
                                        }
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.AutoAwesome,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "Smart focus insights",
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                BetaBadge()
                                            }
                                            Text(
                                                text = "On-device pattern suggestions",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = state.smartRecommendationsEnabled,
                                        onCheckedChange = {
                                            val next = !state.smartRecommendationsEnabled
                                            preferencesLoader.setSmartRecommendationsEnabled(next)
                                            viewModel.toggleSmartRecommendations()
                                        }
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (isPreviewEligible) {
                                                Modifier.clickable {
                                                    val next = !isPreviewFeaturesEnabled
                                                    preferencesLoader.setPreviewFeaturesEnabled(next)
                                                    isPreviewFeaturesEnabled = next
                                                }
                                            } else {
                                                Modifier.semantics { disabled() }
                                            }
                                        )
                                        .padding(16.dp)
                                        .testTag("settings_preview_features_row"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (isPreviewEligible) {
                                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isPreviewEligible) Icons.Outlined.Science else Icons.Outlined.Lock,
                                                contentDescription = null,
                                                tint = if (isPreviewEligible) {
                                                    MaterialTheme.colorScheme.secondary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                                },
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(16.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "Preview features",
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium,
                                                    color = if (isPreviewEligible) {
                                                        MaterialTheme.colorScheme.onSurface
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                                PreviewBadge()
                                            }
                                            Text(
                                                text = if (isPreviewEligible) {
                                                    "Locally enable unstable pre-beta features. Not an online opt-in or auto-update."
                                                } else {
                                                    "Requires Pro, Verified Founder, or Community Access to enable local pre-beta features."
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = FeatureGates.isPreviewEnabled(isPreviewEligible, isPreviewFeaturesEnabled),
                                        enabled = isPreviewEligible,
                                        onCheckedChange = { next ->
                                            preferencesLoader.setPreviewFeaturesEnabled(next)
                                            isPreviewFeaturesEnabled = next
                                        },
                                        modifier = Modifier.testTag("settings_preview_features_switch")
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                                SettingsNavigationRow(
                                    icon = Icons.Outlined.Terminal,
                                    title = "Diagnostics & Logs",
                                    subtitle = "View and inspect real-time system logs",
                                    badge = { BetaBadge() },
                                    onClick = onDiagnostics
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                                SettingsNavigationRow(
                                    icon = Icons.Outlined.BugReport,
                                    title = "Share Crash Logs",
                                    subtitle = "Export and share sanitized diagnostic logs",
                                    badge = { BetaBadge() },
                                    onClick = onShareCrashLogs
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                )
                                SettingsNavigationRow(
                                    icon = Icons.Outlined.Feedback,
                                    title = "Report Beta / Preview Issue",
                                    subtitle = "Open GitHub issue templates for Beta & Preview feedback",
                                    onClick = {
                                        try {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("${Constants.GITHUB_REPO_URL}/issues/new/choose")
                                                )
                                            )
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // HELP & SUPPORT
            item {
                Text(
                    text = "HELP & SUPPORT",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        SettingsNavigationRow(
                            icon = Icons.AutoMirrored.Outlined.HelpOutline,
                            title = "Help & FAQ",
                            subtitle = "Frequently asked questions & documentation",
                            onClick = onHelpFAQ
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        SettingsNavigationRow(
                            icon = Icons.Outlined.AutoAwesome,
                            title = "Supporter Pass & Pro Plans",
                            subtitle = "Optional cross-device sync & supporter benefits",
                            onClick = onNavigateToPremium
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        SettingsNavigationRow(
                            icon = Icons.Outlined.FavoriteBorder,
                            title = "Support Amni Initiative",
                            subtitle = "Community support and open-source backing",
                            onClick = onNavigateToSupport
                        )
                    }
                }
            }

            // ABOUT & INFO
            item {
                Text(
                    text = "ABOUT & INFO",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column {
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Info,
                            title = "About AmniShield",
                            subtitle = "App version, mission & open source links",
                            onClick = onAbout
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        SettingsNavigationRow(
                            icon = Icons.Outlined.WorkspacePremium,
                            title = "Our Journey & Founders",
                            subtitle = "Mission narrative and Founding Supporters Wall",
                            onClick = {
                                if (onNavigateToJourney != null) {
                                    onNavigateToJourney()
                                } else {
                                    val intent = android.content.Intent(context, com.alhaq.amnishield.ui.activity.FragmentActivity::class.java).apply {
                                        putExtra("feature_type", "journey")
                                    }
                                    context.startActivity(intent)
                                }
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                        )
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Map,
                            title = "Roadmap & Vision",
                            subtitle = "Upcoming milestones and ecosystem plans",
                            onClick = onNavigateToRoadmap
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun SettingsToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    badge: (@Composable () -> Unit)? = null,
    switchTestTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    badge?.invoke()
                }
                if (subtitle != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        AmniShieldToggleButton(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier
        )
    }
}

@Composable
fun SettingsNavigationRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    testTag: String? = null,
    badge: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(
                if (enabled) {
                    Modifier.bounceClick { onClick() }
                } else {
                    Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
                        .semantics { disabled() }
                }
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (enabled) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    },
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    badge?.invoke()
                }
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.78f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Icon(
            imageVector = if (enabled) Icons.Default.ChevronRight else Icons.Outlined.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.6f),
            modifier = if (enabled) Modifier else Modifier.size(18.dp)
        )
    }
}

@Composable
fun WidgetPinRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    onPin: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        IconButton(onClick = onPin) {
            Icon(
                imageVector = Icons.Default.AddCircleOutline,
                contentDescription = "Pin Widget",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun pinWidgetToHomeScreen(context: Context, providerClassName: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, providerClassName)
        if (appWidgetManager.isRequestPinAppWidgetSupported) {
            appWidgetManager.requestPinAppWidget(provider, null, null)
        } else {
            Toast.makeText(context, "Launcher does not support widget pinning", Toast.LENGTH_SHORT).show()
        }
    } else {
        Toast.makeText(context, "Feature requires Android 8.0+", Toast.LENGTH_SHORT).show()
    }
}
