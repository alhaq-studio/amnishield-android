package com.alhaq.amnishield.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.data.datastore.AmniShieldDataStore
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.permissions.PermissionsManager
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.theme.CosmicPrimary
import com.alhaq.amnishield.ui.theme.EmeraldPrimary
import com.alhaq.amnishield.ui.theme.SunsetPrimary
import com.alhaq.amnishield.utils.ProfileBackupManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ThemeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val TOTAL_ONBOARDING_STEPS = 6

/**
 * Clean 6-Step Material 3 Jetpack Compose Onboarding Experience:
 * Step 1: Welcome, Hero, Theme Selector, Terms Consent & Backup Restore
 * Step 2: Focus & Trackers (Quick Shields + Display Name, Daily Goal & Usage Trackers)
 * Step 3: Rules & PIN (Optional 4-Digit Master PIN, Cooldown Delay & Settings Lock)
 * Step 4: Account & Sync (Local / Private Default vs Cloud Connected with Inline Sign-In / Sign-Up)
 * Step 5: Device Access (Essential Permissions + Play-Compliant Disclosures & Android 13+ Guide)
 * Step 6: Setup Complete (Configuration Summary, Community Access, Supporter Tiers & Launch)
 */
@Composable
fun OnboardingFlowHost(
    initialStep: Int = 1,
    onFinishOnboarding: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = remember { SavedPreferencesLoader(context) }
    val permManager = remember { PermissionsManager(context) }
    val powerManager = remember { context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager }
    val appPrefs = remember { context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE) }

    var themeMode by rememberSaveable { mutableStateOf(ThemeUtils.getSelectedThemePref(context)) }
    val resolvedAppTheme = remember(themeMode) {
        when (themeMode) {
            ThemeUtils.THEME_FOUNDER, "founder_obsidian" -> AppTheme.FOUNDER_OBSIDIAN
            ThemeUtils.THEME_SUNSET -> AppTheme.SUNSET_GLOW
            ThemeUtils.THEME_EMERALD -> AppTheme.EMERALD_CALM
            ThemeUtils.THEME_EMERALD_DARK -> AppTheme.EMERALD_DARK
            ThemeUtils.THEME_PURPLE, "cosmic" -> AppTheme.COSMIC_NIGHT
            else -> AppTheme.SYSTEM_DEFAULT
        }
    }

    var currentStep by rememberSaveable { mutableIntStateOf(initialStep.coerceIn(1, TOTAL_ONBOARDING_STEPS)) }

    // Step 1 State
    var tosAccepted by rememberSaveable { mutableStateOf(appPrefs.getBoolean("onboarding_tos_accepted", false)) }

    // Step 2 State: Quick Shields + Identity, Goal & Trackers
    var alwaysOnConfig by remember { mutableStateOf(loader.loadAlwaysOnShieldsConfig()) }
    var quickShieldState by remember {
        mutableStateOf(OnboardingQuickShieldState.fromConfig(alwaysOnConfig))
    }

    fun updateQuickShieldState(transform: (OnboardingQuickShieldState) -> OnboardingQuickShieldState) {
        val nextQuick = transform(quickShieldState)
        quickShieldState = nextQuick
        val updatedConfig = nextQuick.applyToConfig(alwaysOnConfig)
        alwaysOnConfig = updatedConfig
        loader.saveAlwaysOnShieldsConfig(updatedConfig, syncToEngines = true)
    }

    var userName by rememberSaveable { mutableStateOf(loader.getProfileName()) }
    var dailyGoalMinutes by rememberSaveable { mutableIntStateOf(loader.getProfileGoalMinutes()) }
    var appTrackerEnabled by rememberSaveable { mutableStateOf(loader.isAppUsageTrackingEnabled()) }
    var webTrackerEnabled by rememberSaveable { mutableStateOf(loader.isWebsiteUsageTrackingEnabled()) }
    var reelsTrackerEnabled by rememberSaveable { mutableStateOf(loader.isReelsTrackingEnabled()) }

    val fullAppId = remember { loader.getDeviceId() }
    val shortAppId = remember { loader.getShortAppId() }
    var syncStatusText by remember {
        mutableStateOf(if (loader.isStandaloneMode()) "Saved locally" else "Saved to App ID")
    }
    var syncJob by remember { mutableStateOf<Job?>(null) }

    fun triggerImmediateIdentitySync(
        newName: String = userName,
        newGoal: Int = dailyGoalMinutes
    ) {
        val cleanName = newName.trim().ifEmpty { "Guardian" }
        loader.setProfileName(cleanName)
        loader.setProfileGoalMinutes(newGoal)
        loader.markIdentitySynced(cleanName, fullAppId)

        if (loader.isStandaloneMode()) {
            syncJob?.cancel()
            syncStatusText = "Saved locally"
            return
        }

        syncStatusText = "Syncing..."
        syncJob?.cancel()
        val appContext = context.applicationContext
        syncJob = scope.launch(Dispatchers.IO) {
            delay(250L)
            val synced = runCatching {
                SupabaseRest().syncUserIdentityWithAppId(
                    context = appContext,
                    userName = cleanName,
                    goalMinutes = newGoal
                )
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                syncStatusText = if (synced) "Synced with App ID" else "Saved locally"
            }
        }
    }

    // Step 3 State: Mindful Barriers & Master PIN (never store plaintext PINs in savedInstanceState)
    var pinDraft by rememberSaveable(
        stateSaver = listSaver(
            save = { listOf(it.cooldownMinutes, it.lockSettingsWithPin) },
            restore = {
                OnboardingPinDraft(
                    pin = "",
                    confirmPin = "",
                    cooldownMinutes = it[0] as Int,
                    lockSettingsWithPin = it[1] as Boolean
                )
            }
        )
    ) {
        mutableStateOf(
            OnboardingPinDraft(
                cooldownMinutes = loader.getPinResetCooldownMinutes().coerceIn(2, 30),
                lockSettingsWithPin = if (loader.isPinSecurityEnabled()) loader.isBypassPinLockEnabled() else true
            )
        )
    }
    var isPinConfigured by rememberSaveable { mutableStateOf(loader.isPinSecurityEnabled()) }

    // Step 4 State: Account & Privacy Mode (Local / Private default vs Cloud Connected)
    var selectedCloudMode by rememberSaveable { mutableStateOf(!loader.isStandaloneMode()) }
    var cloudAccountEmail by rememberSaveable {
        mutableStateOf(
            loader.getProfileEmail().ifBlank {
                runCatching {
                    com.alhaq.amnishield.data.sync.SecureKeyStore(context.applicationContext).userEmail.orEmpty()
                }.getOrDefault("")
            }
        )
    }

    // Step 5 State: Permissions
    var isAccessibilityGranted by remember { mutableStateOf(permManager.isAccessibilityServiceEnabled()) }
    var isOverlayGranted by remember { mutableStateOf(permManager.isDrawOverOtherAppsEnabled()) }
    var isUsageGranted by remember { mutableStateOf(permManager.isUsageStatsPermissionGranted()) }
    var isBatteryGranted by remember { mutableStateOf(powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true) }
    var isNotifGranted by remember { mutableStateOf(permManager.areNotificationsEnabled()) }

    fun refreshPermissions() {
        isAccessibilityGranted = permManager.isAccessibilityServiceEnabled()
        isOverlayGranted = permManager.isDrawOverOtherAppsEnabled()
        isUsageGranted = permManager.isUsageStatsPermissionGranted()
        isBatteryGranted = powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        isNotifGranted = permManager.areNotificationsEnabled()
    }

    fun reloadStateAfterBackupRestore() {
        val restoredTheme = ThemeUtils.getSelectedThemePref(context)
        themeMode = restoredTheme
        ThemeUtils.setAppTheme(context, restoredTheme)
        alwaysOnConfig = loader.loadAlwaysOnShieldsConfig()
        quickShieldState = OnboardingQuickShieldState.fromConfig(alwaysOnConfig)
        userName = loader.getProfileName()
        dailyGoalMinutes = loader.getProfileGoalMinutes()
        appTrackerEnabled = loader.isAppUsageTrackingEnabled()
        webTrackerEnabled = loader.isWebsiteUsageTrackingEnabled()
        reelsTrackerEnabled = loader.isReelsTrackingEnabled()
        isPinConfigured = loader.isPinSecurityEnabled()
        pinDraft = OnboardingPinDraft(
            cooldownMinutes = loader.getPinResetCooldownMinutes().coerceIn(2, 30),
            lockSettingsWithPin = if (isPinConfigured) loader.isBypassPinLockEnabled() else true
        )
        selectedCloudMode = !loader.isStandaloneMode()
        cloudAccountEmail = loader.getProfileEmail()
        tosAccepted = true
        appPrefs.edit().putBoolean("onboarding_tos_accepted", true).apply()
        refreshPermissions()
        triggerImmediateIdentitySync(newName = userName, newGoal = dailyGoalMinutes)
        currentStep = 5
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    ProfileBackupManager.importBackupFromUri(context, uri)
                }
                if (result.success) {
                    Toast.makeText(
                        context,
                        "Backup restored. Review permissions to complete setup.",
                        Toast.LENGTH_SHORT
                    ).show()
                    reloadStateAfterBackupRestore()
                } else {
                    Toast.makeText(
                        context,
                        result.errorMessage ?: "Selected file is not a valid AmniShield backup.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun launchOnboardingBackupPicker() {
        restoreBackupLauncher.launch(arrayOf("application/json", "application/zip", "text/plain", "*/*"))
    }

    fun completeOnboardingAndLaunch() {
        val cleanName = userName.trim().ifEmpty { "Guardian" }
        val finalGoal = dailyGoalMinutes
        loader.setProfileName(cleanName)
        loader.setProfileGoalMinutes(finalGoal)
        loader.markIdentitySynced(cleanName, fullAppId)
        appPrefs.edit().putBoolean("isFirstLaunchComplete", true).apply()

        val appContext = context.applicationContext
        val isStandalone = loader.isStandaloneMode()
        syncJob?.cancel()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { AmniShieldDataStore.getInstance(appContext).setFirstLaunchComplete(true) }
            if (!isStandalone) {
                runCatching {
                    SupabaseRest().syncUserIdentityWithAppId(
                        context = appContext,
                        userName = cleanName,
                        goalMinutes = finalGoal
                    )
                }
            }
        }
        onFinishOnboarding()
    }

    DisposableEffect(Unit) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                refreshPermissions()
            }
        }
        val lifecycle = (context as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
        }
    }

    BackHandler(enabled = currentStep > 1) {
        currentStep = (currentStep - 1).coerceAtLeast(1)
    }

    AmniShieldTheme(appTheme = resolvedAppTheme) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                OnboardingTopHeader(
                    currentStep = currentStep,
                    totalSteps = TOTAL_ONBOARDING_STEPS,
                    onBack = { currentStep = (currentStep - 1).coerceAtLeast(1) }
                )
            },
            bottomBar = {
                OnboardingBottomActionBar(
                    currentStep = currentStep,
                    tosAccepted = tosAccepted,
                    pinMatches = pinDraft.isMatching(),
                    alreadyHasPin = isPinConfigured,
                    isCloudModeSelected = selectedCloudMode,
                    isAccessibilityGranted = isAccessibilityGranted,
                    onStep1Continue = {
                        appPrefs.edit().putBoolean("onboarding_tos_accepted", true).apply()
                        currentStep = 2
                    },
                    onStep1RestoreBackup = { launchOnboardingBackupPicker() },
                    onStep2Continue = {
                        triggerImmediateIdentitySync()
                        currentStep = 3
                    },
                    onStep3SavePinAndContinue = {
                        if (pinDraft.isMatching()) {
                            loader.setPinCode(pinDraft.pin)
                            loader.setPinSecurityEnabled(true)
                            loader.setBypassPinLockEnabled(pinDraft.lockSettingsWithPin)
                            loader.setPinResetCooldownMinutes(pinDraft.cooldownMinutes)
                            loader.setEmergencyAccessCooldownMinutes(pinDraft.cooldownMinutes)
                            isPinConfigured = true
                            pinDraft = pinDraft.copy(pin = "", confirmPin = "")
                            currentStep = 4
                        }
                    },
                    onStep3Skip = {
                        if (isPinConfigured) {
                            loader.setBypassPinLockEnabled(pinDraft.lockSettingsWithPin)
                            loader.setPinResetCooldownMinutes(pinDraft.cooldownMinutes)
                            loader.setEmergencyAccessCooldownMinutes(pinDraft.cooldownMinutes)
                        } else {
                            pinDraft = pinDraft.copy(
                                cooldownMinutes = loader.getPinResetCooldownMinutes().coerceIn(2, 30)
                            )
                        }
                        currentStep = 4
                    },
                    onStep4Continue = {
                        if (selectedCloudMode) {
                            loader.setPersonalCloudSyncEnabled(true)
                            syncStatusText = "Saved to App ID"
                        } else {
                            loader.setStandaloneMode()
                            syncStatusText = "Saved locally"
                        }
                        currentStep = 5
                    },
                    onStep4ContinueLocally = {
                        selectedCloudMode = false
                        loader.setStandaloneMode()
                        syncStatusText = "Saved locally"
                        currentStep = 5
                    },
                    onStep5Continue = {
                        if (isAccessibilityGranted) {
                            currentStep = 6
                        }
                    },
                    onStep6Launch = ::completeOnboardingAndLaunch
                )
            }
        ) { innerPadding ->
            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    if (targetState > initialState) {
                        (slideInHorizontally { width -> width / 3 } + fadeIn(tween(220)))
                            .togetherWith(slideOutHorizontally { width -> -width / 3 } + fadeOut(tween(180)))
                    } else {
                        (slideInHorizontally { width -> -width / 3 } + fadeIn(tween(220)))
                            .togetherWith(slideOutHorizontally { width -> width / 3 } + fadeOut(tween(180)))
                    }
                },
                label = "onboardingStepTransition",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) { step ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .imePadding(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        when (step) {
                            1 -> OnboardingWelcomeStep(
                                themeMode = themeMode,
                                onThemeModeChanged = { newMode ->
                                    themeMode = newMode
                                    ThemeUtils.setAppTheme(context, newMode)
                                },
                                tosAccepted = tosAccepted,
                                onTosAcceptedChanged = { accepted ->
                                    tosAccepted = accepted
                                    appPrefs.edit().putBoolean("onboarding_tos_accepted", accepted).apply()
                                }
                            )
                            2 -> OnboardingFocusAndProfileStep(
                                quickShieldState = quickShieldState,
                                onUpdateQuickShieldState = ::updateQuickShieldState,
                                userName = userName,
                                onUserNameChanged = { newName ->
                                    userName = newName
                                    triggerImmediateIdentitySync(newName = newName)
                                },
                                dailyGoalMinutes = dailyGoalMinutes,
                                onDailyGoalPreviewChanged = { previewGoal ->
                                    dailyGoalMinutes = previewGoal
                                },
                                onDailyGoalChanged = { newGoal ->
                                    dailyGoalMinutes = newGoal
                                    triggerImmediateIdentitySync(newGoal = newGoal)
                                },
                                shortAppId = shortAppId,
                                fullAppId = fullAppId,
                                syncStatusText = syncStatusText,
                                appTrackerEnabled = appTrackerEnabled,
                                onAppTrackerChanged = { enabled ->
                                    appTrackerEnabled = enabled
                                    loader.setAppUsageTrackingEnabled(enabled)
                                },
                                webTrackerEnabled = webTrackerEnabled,
                                onWebTrackerChanged = { enabled ->
                                    webTrackerEnabled = enabled
                                    loader.setWebsiteUsageTrackingEnabled(enabled)
                                },
                                reelsTrackerEnabled = reelsTrackerEnabled,
                                onReelsTrackerChanged = { enabled ->
                                    reelsTrackerEnabled = enabled
                                    loader.setReelsTrackingEnabled(enabled)
                                }
                            )
                            3 -> OnboardingPinAndBarriersStep(
                                pinDraft = pinDraft,
                                alreadyHasPin = isPinConfigured,
                                onUpdateDraft = { updater -> pinDraft = updater(pinDraft) }
                            )
                            4 -> OnboardingCloudAccountStep(
                                isCloudModeSelected = selectedCloudMode,
                                signedInEmail = cloudAccountEmail,
                                onSelectLocalPrivate = {
                                    selectedCloudMode = false
                                    loader.setStandaloneMode()
                                    syncStatusText = "Saved locally"
                                },
                                onSelectCloudConnected = {
                                    selectedCloudMode = true
                                },
                                onCloudAuthenticated = { email ->
                                    selectedCloudMode = true
                                    cloudAccountEmail = email
                                    loader.setPersonalCloudSyncEnabled(true)
                                    syncStatusText = "Saved to App ID"
                                },
                                onClearSignedInAccount = {
                                    cloudAccountEmail = ""
                                }
                            )
                            5 -> OnboardingPermissionsStep(
                                isAccessibilityGranted = isAccessibilityGranted,
                                isOverlayGranted = isOverlayGranted,
                                isUsageGranted = isUsageGranted,
                                isBatteryGranted = isBatteryGranted,
                                isNotifGranted = isNotifGranted,
                                onRefreshPermissions = ::refreshPermissions,
                                onRequestRestoreBackup = { launchOnboardingBackupPicker() }
                            )
                            6 -> OnboardingReadyAndSupportStep(
                                userName = userName,
                                dailyGoalMinutes = dailyGoalMinutes,
                                shortAppId = shortAppId,
                                fullAppId = fullAppId,
                                quickShieldSummary = quickShieldState.summaryText(),
                                isPinEnabled = isPinConfigured,
                                cooldownMinutes = pinDraft.cooldownMinutes,
                                appTrackerEnabled = appTrackerEnabled,
                                webTrackerEnabled = webTrackerEnabled,
                                reelsTrackerEnabled = reelsTrackerEnabled,
                                isAccessibilityGranted = isAccessibilityGranted,
                                isLocalPrivateMode = !selectedCloudMode,
                                cloudAccountEmail = cloudAccountEmail
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingTopHeader(
    currentStep: Int,
    totalSteps: Int,
    onBack: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val stepTitle = when (currentStep) {
                1 -> "AmniShield"
                2 -> "Focus & Trackers"
                3 -> "Rules & PIN"
                4 -> "Account & Sync"
                5 -> "Device Access"
                else -> "Setup Complete"
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (currentStep == 1) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                                    contentDescription = "AmniShield",
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .offset(x = (-10).dp)
                                    .size(48.dp)
                                    .testTag("onboarding_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Go back",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Text(
                            text = stepTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = if (currentStep > 1) Modifier.offset(x = (-10).dp) else Modifier
                        )
                    }

                    OnboardingStatusPill(
                        text = "Step $currentStep of $totalSteps"
                    )
                }

                // Segmented M3 progress indicator across all 5 steps
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (stepIdx in 1..totalSteps) {
                        val isFilled = stepIdx <= currentStep
                        val barColor = if (isFilled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(barColor)
                                .testTag("onboarding_progress_step_$stepIdx")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingBottomActionBar(
    currentStep: Int,
    tosAccepted: Boolean,
    pinMatches: Boolean,
    alreadyHasPin: Boolean,
    isCloudModeSelected: Boolean,
    isAccessibilityGranted: Boolean,
    onStep1Continue: () -> Unit,
    onStep1RestoreBackup: () -> Unit,
    onStep2Continue: () -> Unit,
    onStep3SavePinAndContinue: () -> Unit,
    onStep3Skip: () -> Unit,
    onStep4Continue: () -> Unit,
    onStep4ContinueLocally: () -> Unit,
    onStep5Continue: () -> Unit,
    onStep6Launch: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when (currentStep) {
                    1 -> {
                        Button(
                            onClick = onStep1Continue,
                            enabled = tosAccepted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_step1_continue"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Get started",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        TextButton(
                            onClick = onStep1RestoreBackup,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("onboarding_step1_restore_backup_button"),
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Restore from backup (.zip)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    2 -> {
                        Button(
                            onClick = onStep2Continue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_step2_continue"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Continue",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    3 -> {
                        Button(
                            onClick = onStep3SavePinAndContinue,
                            enabled = pinMatches,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_step3_save_pin"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = if (alreadyHasPin) "Update PIN & Continue" else "Set PIN & Continue",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        TextButton(
                            onClick = onStep3Skip,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("onboarding_step3_skip"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = if (alreadyHasPin) "Keep Existing PIN & Continue" else "Skip for now",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    4 -> {
                        Button(
                            onClick = onStep4Continue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_step4_continue"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = if (isCloudModeSelected) {
                                    "Continue with Cloud Sync"
                                } else {
                                    "Continue Locally (Private)"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (isCloudModeSelected) {
                            TextButton(
                                onClick = onStep4ContinueLocally,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("onboarding_step4_local_skip"),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "Continue locally instead",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    5 -> {
                        Button(
                            onClick = onStep5Continue,
                            enabled = isAccessibilityGranted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_step5_continue"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = if (isAccessibilityGranted) {
                                    "Continue & Shield Focus"
                                } else {
                                    "Enable Accessibility to Continue"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    else -> {
                        Button(
                            onClick = onStep6Launch,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_launch_button"),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "Open AmniShield",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ThemeOptionItem(
    val mode: String,
    val label: String,
    val swatchColor: Color? = null
)

@Composable
private fun OnboardingWelcomeStep(
    themeMode: String,
    onThemeModeChanged: (String) -> Unit,
    tosAccepted: Boolean,
    onTosAcceptedChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Hero section (left-aligned M3 editorial layout)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Reclaim your attention.",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.25).sp
                ),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Shield distracting apps and endless feeds with intentional pauses and 100% on-device privacy.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Your data stays strictly on this device",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Core Pillars (2-column M3 Tonal Cards, equal height)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OnboardingHighlightTile(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                icon = Icons.Outlined.Timer,
                title = "Intentional pauses",
                subtitle = "Calm breathing shields before scrolling."
            )
            OnboardingHighlightTile(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                icon = Icons.Outlined.Shield,
                title = "PIN & rules guard",
                subtitle = "Offline blocklists and cooldown locks."
            )
        }

        // Appearance Theme Selector (2x2 M3 Filter Chips)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Appearance",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            val themeOptions = listOf(
                ThemeOptionItem(mode = ThemeUtils.THEME_SYSTEM, label = "System"),
                ThemeOptionItem(mode = ThemeUtils.THEME_EMERALD, label = "Emerald", swatchColor = EmeraldPrimary),
                ThemeOptionItem(mode = ThemeUtils.THEME_PURPLE, label = "Cosmic", swatchColor = CosmicPrimary),
                ThemeOptionItem(mode = ThemeUtils.THEME_SUNSET, label = "Sunset", swatchColor = SunsetPrimary)
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                themeOptions.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { item ->
                            val isSelected = themeMode == item.mode
                            Surface(
                                onClick = { onThemeModeChanged(item.mode) },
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
                                    .testTag("onboarding_theme_${item.label}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (item.swatchColor == null) {
                                        Icon(
                                            imageVector = Icons.Outlined.Contrast,
                                            contentDescription = null,
                                            tint = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(item.swatchColor)
                                        )
                                    }
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Terms & Privacy Consent Card
        Surface(
            onClick = { onTosAcceptedChanged(!tosAccepted) },
            shape = RoundedCornerShape(16.dp),
            color = if (tosAccepted) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            border = if (tosAccepted) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
            } else {
                null
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("onboarding_tos_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = tosAccepted,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("onboarding_tos_checkbox")
                )
                Spacer(modifier = Modifier.width(4.dp))
                val linkStyle = TextLinkStyles(
                    style = SpanStyle(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = TextDecoration.Underline
                    )
                )
                val annotatedConsent = buildAnnotatedString {
                    append("I agree to the ")
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "terms",
                            styles = linkStyle,
                            linkInteractionListener = {
                                openExternalUrl(context, Constants.AMNISHIELD_TERMS_URL)
                            }
                        )
                    ) {
                        append("Terms of Service")
                    }
                    append(" and ")
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "privacy",
                            styles = linkStyle,
                            linkInteractionListener = {
                                openExternalUrl(context, Constants.AMNISHIELD_MOBILE_PRIVACY_URL)
                            }
                        )
                    ) {
                        append("Privacy Policy")
                    }
                    append(".")
                }
                Text(
                    text = annotatedConsent,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private enum class OnboardingStep2Section {
    QUICK_SHIELDS,
    PROFILE_AND_GOALS
}

@Composable
private fun OnboardingFocusAndProfileStep(
    quickShieldState: OnboardingQuickShieldState,
    onUpdateQuickShieldState: ((OnboardingQuickShieldState) -> OnboardingQuickShieldState) -> Unit,
    userName: String,
    onUserNameChanged: (String) -> Unit,
    dailyGoalMinutes: Int,
    onDailyGoalPreviewChanged: (Int) -> Unit,
    onDailyGoalChanged: (Int) -> Unit,
    shortAppId: String,
    fullAppId: String,
    syncStatusText: String,
    appTrackerEnabled: Boolean,
    onAppTrackerChanged: (Boolean) -> Unit,
    webTrackerEnabled: Boolean,
    onWebTrackerChanged: (Boolean) -> Unit,
    reelsTrackerEnabled: Boolean,
    onReelsTrackerChanged: (Boolean) -> Unit
) {
    var activeSection by rememberSaveable { mutableStateOf(OnboardingStep2Section.QUICK_SHIELDS) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section Header
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Choose what to shield",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Start with quiet always-on guards for short video and harmful sites.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
        }

        // Material 3 Segmented Button
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("onboarding_step2_segment_row")
        ) {
            val shieldCount = quickShieldState.activeShieldCount()
            SegmentedButton(
                selected = activeSection == OnboardingStep2Section.QUICK_SHIELDS,
                onClick = { activeSection = OnboardingStep2Section.QUICK_SHIELDS },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.testTag("onboarding_tab_quick_shields")
            ) {
                Text(
                    text = if (shieldCount > 0) "Quick Shields ($shieldCount)" else "Quick Shields",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SegmentedButton(
                selected = activeSection == OnboardingStep2Section.PROFILE_AND_GOALS,
                onClick = { activeSection = OnboardingStep2Section.PROFILE_AND_GOALS },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.testTag("onboarding_tab_profile_goals")
            ) {
                Text(
                    text = "Goal & Trackers",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        when (activeSection) {
            OnboardingStep2Section.QUICK_SHIELDS -> {
                // Group 1: Short-Video Guards List
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OnboardingCleanToggleRow(
                            icon = Icons.Outlined.SmartDisplay,
                            title = "YouTube Shorts",
                            subtitle = "Mutes and redirects endless Shorts",
                            checked = quickShieldState.blockYoutubeShorts,
                            testTag = "onboarding_shield_youtube_shorts",
                            onCheckedChange = { checked ->
                                onUpdateQuickShieldState { it.copy(blockYoutubeShorts = checked) }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        OnboardingCleanToggleRow(
                            icon = Icons.Outlined.PlayCircle,
                            title = "Instagram Reels",
                            subtitle = "Keeps feed and DMs without Reels",
                            checked = quickShieldState.blockInstagramReels,
                            testTag = "onboarding_shield_instagram_reels",
                            onCheckedChange = { checked ->
                                onUpdateQuickShieldState { it.copy(blockInstagramReels = checked) }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        OnboardingCleanToggleRow(
                            icon = Icons.Outlined.VideoLibrary,
                            title = "TikTok",
                            subtitle = "Interrupts vertical For You loops",
                            checked = quickShieldState.blockTikTok,
                            testTag = "onboarding_shield_tiktok",
                            onCheckedChange = { checked ->
                                onUpdateQuickShieldState { it.copy(blockTikTok = checked) }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        OnboardingCleanToggleRow(
                            icon = Icons.Outlined.Public,
                            title = "In-browser shorts",
                            subtitle = "Blocks web short-video feeds",
                            checked = quickShieldState.blockBrowserReels,
                            testTag = "onboarding_shield_browser_reels",
                            onCheckedChange = { checked ->
                                onUpdateQuickShieldState { it.copy(blockBrowserReels = checked) }
                            }
                        )
                    }
                }

                // Group 2: Offline Domain Guards List
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OnboardingCleanToggleRow(
                            icon = Icons.Outlined.Shield,
                            title = "Adult Domains",
                            subtitle = "17,500+ explicit sites filtered",
                            badge = "Offline",
                            checked = quickShieldState.blockAdultSites,
                            testTag = "onboarding_shield_adult_sites",
                            onCheckedChange = { checked ->
                                onUpdateQuickShieldState { it.copy(blockAdultSites = checked) }
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        OnboardingCleanToggleRow(
                            icon = Icons.Outlined.Casino,
                            title = "Gambling Domains",
                            subtitle = "278,000+ betting sites filtered",
                            badge = "Offline",
                            checked = quickShieldState.blockGamblingSites,
                            testTag = "onboarding_shield_gambling_sites",
                            onCheckedChange = { checked ->
                                onUpdateQuickShieldState { it.copy(blockGamblingSites = checked) }
                            }
                        )
                    }
                }
            }

            OnboardingStep2Section.PROFILE_AND_GOALS -> {
                OnboardingProfileGoalAndTrackersPanel(
                    userName = userName,
                    onUserNameChanged = onUserNameChanged,
                    dailyGoalMinutes = dailyGoalMinutes,
                    onDailyGoalPreviewChanged = onDailyGoalPreviewChanged,
                    onDailyGoalChanged = onDailyGoalChanged,
                    shortAppId = shortAppId,
                    fullAppId = fullAppId,
                    syncStatusText = syncStatusText,
                    appTrackerEnabled = appTrackerEnabled,
                    onAppTrackerChanged = onAppTrackerChanged,
                    webTrackerEnabled = webTrackerEnabled,
                    onWebTrackerChanged = onWebTrackerChanged,
                    reelsTrackerEnabled = reelsTrackerEnabled,
                    onReelsTrackerChanged = onReelsTrackerChanged
                )
            }
        }
    }
}

@Composable
private fun OnboardingProfileGoalAndTrackersPanel(
    userName: String,
    onUserNameChanged: (String) -> Unit,
    dailyGoalMinutes: Int,
    onDailyGoalPreviewChanged: (Int) -> Unit,
    onDailyGoalChanged: (Int) -> Unit,
    shortAppId: String,
    fullAppId: String,
    syncStatusText: String,
    appTrackerEnabled: Boolean,
    onAppTrackerChanged: (Boolean) -> Unit,
    webTrackerEnabled: Boolean,
    onWebTrackerChanged: (Boolean) -> Unit,
    reelsTrackerEnabled: Boolean,
    onReelsTrackerChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val effectiveDisplayName = userName.trim().ifEmpty { "Guardian" }
    var copiedJustNow by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Display Name & Device App ID
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Your Display Name",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = syncStatusText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Username",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = userName,
                        onValueChange = onUserNameChanged,
                        placeholder = { Text("Enter display name") },
                        supportingText = {
                            Text(
                                text = if (userName.isBlank()) {
                                    "Defaults to \"Guardian\" if left blank"
                                } else {
                                    "Active name: $effectiveDisplayName"
                                }
                            )
                        },
                        trailingIcon = {
                            if (userName.isNotEmpty()) {
                                IconButton(onClick = { onUserNameChanged("") }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear display name")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { focusManager.clearFocus() }
                        ),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_username_input")
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_app_id_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "App ID: $shortAppId",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Unique device ID for backup & license passes",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("AmniShield App ID", fullAppId))
                                copiedJustNow = true
                                scope.launch {
                                    delay(1500L)
                                    copiedJustNow = false
                                }
                                Toast.makeText(context, "App ID copied: $shortAppId", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("onboarding_copy_app_id_btn")
                        ) {
                            Icon(
                                imageVector = if (copiedJustNow) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                                contentDescription = "Copy App ID",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Daily Screen Time Goal
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            val goalDisplay = formatDailyGoalDuration(dailyGoalMinutes)
            val goalMood = resolveDailyGoalMood(dailyGoalMinutes)

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Text(
                            text = "Daily Screen Time Goal",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = goalMood,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { onDailyGoalChanged((dailyGoalMinutes - 15).coerceIn(30, 480)) }
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease 15m", modifier = Modifier.size(18.dp))
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = goalDisplay,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onDailyGoalChanged((dailyGoalMinutes + 15).coerceIn(30, 480)) }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Increase 15m", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Slider(
                    value = dailyGoalMinutes.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 15f).roundToInt() * 15).coerceIn(30, 480)
                        onDailyGoalPreviewChanged(snapped)
                    },
                    onValueChangeFinished = {
                        onDailyGoalChanged(dailyGoalMinutes)
                    },
                    valueRange = 30f..480f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_goal_slider")
                )

                val presets = listOf(60 to "1h", 120 to "2h", 180 to "3h", 240 to "4h", 360 to "6h")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { (minsPreset, label) ->
                        val isSelected = dailyGoalMinutes == minsPreset
                        Surface(
                            onClick = { onDailyGoalChanged(minsPreset) },
                            shape = CircleShape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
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
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Usage Trackers
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = "Usage Trackers",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Private on-device insights for Stats tab",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OnboardingCleanToggleRow(
                    icon = Icons.Outlined.Smartphone,
                    title = "App Usage Tracker",
                    subtitle = "Daily screen time & app launch metrics",
                    checked = appTrackerEnabled,
                    testTag = "onboarding_toggle_app_tracker",
                    onCheckedChange = onAppTrackerChanged
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                OnboardingCleanToggleRow(
                    icon = Icons.Outlined.Public,
                    title = "Website Usage Tracker",
                    subtitle = "Browser domain activity & trends",
                    checked = webTrackerEnabled,
                    testTag = "onboarding_toggle_web_tracker",
                    onCheckedChange = onWebTrackerChanged
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                OnboardingCleanToggleRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Reels & Shorts Counter",
                    subtitle = "Tracks short videos scrolled across feeds",
                    checked = reelsTrackerEnabled,
                    testTag = "onboarding_toggle_reels_tracker",
                    onCheckedChange = onReelsTrackerChanged
                )
            }
        }
    }
}

@Composable
internal fun OnboardingStatusPill(
    text: String,
    icon: ImageVector? = null,
    showDot: Boolean = false
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun OnboardingHighlightTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun OnboardingCleanToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    badge: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (checked) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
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
                if (badge != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Switch(
            checked = checked,
            onCheckedChange = null
        )
    }
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No browser application found", Toast.LENGTH_SHORT).show()
    }
}

@Preview(showBackground = true, name = "Step 1 Welcome - Light")
@Composable
private fun OnboardingWelcomeStepPreview() {
    AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(20.dp)) {
                OnboardingWelcomeStep(
                    themeMode = ThemeUtils.THEME_EMERALD,
                    onThemeModeChanged = {},
                    tosAccepted = true,
                    onTosAcceptedChanged = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Step 2 Focus Shields - Dark")
@Composable
private fun OnboardingFocusStepPreview() {
    AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(20.dp)) {
                OnboardingFocusAndProfileStep(
                    quickShieldState = OnboardingQuickShieldState(
                        blockYoutubeShorts = true,
                        blockInstagramReels = true,
                        blockAdultSites = true
                    ),
                    onUpdateQuickShieldState = {},
                    userName = "Guardian",
                    onUserNameChanged = {},
                    dailyGoalMinutes = 120,
                    onDailyGoalPreviewChanged = {},
                    onDailyGoalChanged = {},
                    shortAppId = "AMNI-8A4F",
                    fullAppId = "AMNI-8A4F-1234",
                    syncStatusText = "Synced with App ID",
                    appTrackerEnabled = true,
                    onAppTrackerChanged = {},
                    webTrackerEnabled = true,
                    onWebTrackerChanged = {},
                    reelsTrackerEnabled = true,
                    onReelsTrackerChanged = {}
                )
            }
        }
    }
}
