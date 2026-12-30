package com.alhaq.amnishield.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.alhaq.amnishield.AmniShield
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.activity.SelectAppsActivity
import com.alhaq.amnishield.ui.components.PinPromptDialog
import com.alhaq.amnishield.ui.navigation.AppRoutes
import com.alhaq.amnishield.ui.navigation.TopLevelDestination
import com.alhaq.amnishield.ui.screens.AccessibilityGuideScreen
import com.alhaq.amnishield.ui.screens.AppUsageBreakdownScreen
import com.alhaq.amnishield.ui.screens.BlocksManagerAdaptiveScreen
import com.alhaq.amnishield.ui.screens.CreateFocusModeRuleScreen
import com.alhaq.amnishield.ui.screens.DetailedUsageScreen
import com.alhaq.amnishield.ui.screens.FocusAppItem
import com.alhaq.amnishield.ui.screens.FocusScreen
import com.alhaq.amnishield.ui.screens.JourneyAndFoundersScreen
import com.alhaq.amnishield.ui.screens.NotificationsInboxScreen
import com.alhaq.amnishield.ui.screens.PermissionsScreen
import com.alhaq.amnishield.ui.screens.ProfileScreen
import com.alhaq.amnishield.ui.screens.ReelsMetricsScreen
import com.alhaq.amnishield.ui.screens.RemindersScreen
import com.alhaq.amnishield.ui.screens.SettingsScreen
import com.alhaq.amnishield.ui.screens.SetupModeScreen
import com.alhaq.amnishield.ui.screens.StatsAdaptiveScreen
import com.alhaq.amnishield.ui.screens.WeeklyUsageReportScreen
import com.alhaq.amnishield.ui.screens.config.FocusModeConfigScreen
import com.alhaq.amnishield.ui.screens.diagnostics.DiagnosticsScreen
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.state.ScheduleRule
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.FocusSchedulePersistenceHelper
import com.alhaq.amnishield.utils.NotificationHelper
import com.alhaq.amnishield.utils.ReelsStatsManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmniShieldAdaptiveApp(
    viewModel: AmniShieldViewModel,
    state: AmniShieldState,
    navController: NavHostController = rememberNavController(),
    pendingNavigationRoute: String? = null,
    onNavigationRouteConsumed: () -> Unit = {},
    pendingExpandNotificationId: Long = -1L,
    onExpandNotificationIdConsumed: () -> Unit = {},
    isGoogleSignedIn: Boolean = false,
    onGoogleSignIn: () -> Unit = {},
    onGoogleSignOut: () -> Unit = {},
    onVerifiedSignOut: () -> Unit = onGoogleSignOut,
    onOpenAccessibilitySettings: () -> Unit = {},
    onStartFocusMode: (Int, Int, Set<String>) -> Unit = { _, _, _ -> },
    onStopFocusMode: () -> Unit = {},
    onBackupRestore: () -> Unit = {},
    onShareCrashLogs: () -> Unit = {},
    onHelpFAQ: () -> Unit = {},
    onAbout: () -> Unit = {},
    onLanguage: () -> Unit = {},
    onOpenPremium: () -> Unit = {},
    onOpenRoadmap: () -> Unit = {},
    onOpenSupportHub: () -> Unit = {},
    onOpenWebsite: () -> Unit = {},
    onOpenGithub: () -> Unit = {},
    onSendFeedback: () -> Unit = {},
    onOpenOtherProjects: () -> Unit = {},
    onOpenAntiUninstall: () -> Unit = {},
    onOpenAllAppsUsage: (String?) -> Unit = {},
    onOpenFeatureConfig: (String, Boolean) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val loader = remember { SavedPreferencesLoader(appContext) }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isTopLevelRoute = TopLevelDestination.entries.any { it.route == currentRoute } || currentRoute == null

    var isBlocksNestedSubScreenActive by rememberSaveable { mutableStateOf(false) }
    var pendingProtectedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var editingFocusScheduleRule by remember { mutableStateOf<ScheduleRule?>(null) }
    var focusSchedules by remember {
        mutableStateOf(FocusSchedulePersistenceHelper.loadFocusSchedules(loader))
    }
    var installedFocusApps by remember { mutableStateOf<List<FocusAppItem>>(emptyList()) }
    var focusConfigVersion by remember { mutableIntStateOf(0) }
    var activeExpandNotificationId by remember { mutableLongStateOf(pendingExpandNotificationId) }
    var lastNotifiedPinResetTs by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(currentRoute, state.isPinProtectionEnabled) {
        while (loader.isPinResetCooldownActive()) {
            delay(1000L)
        }
        val requestedAt = loader.getPinResetRequestedTimestamp()
        if (requestedAt > 0L && loader.isPinResetReady() && lastNotifiedPinResetTs != requestedAt) {
            lastNotifiedPinResetTs = requestedAt
            NotificationHelper.getInstance(appContext).showPinResetReadyNotification()
        }
    }

    LaunchedEffect(pendingExpandNotificationId) {
        if (pendingExpandNotificationId != -1L) {
            activeExpandNotificationId = pendingExpandNotificationId
            onExpandNotificationIdConsumed()
        }
    }

    LaunchedEffect(Unit) {
        installedFocusApps = withContext(Dispatchers.IO) {
            FocusSchedulePersistenceHelper.loadInstalledFocusApps(appContext)
        }
    }

    val focusTargetAppsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val selectedApps = result.data?.getStringArrayListExtra("SELECTED_APPS")
            if (selectedApps != null) {
                loader.saveFocusModeSelectedApps(selectedApps)
                appContext.sendBroadcast(
                    Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE).apply {
                        setPackage(appContext.packageName)
                    }
                )
                focusConfigVersion++
            }
        }
    }

    val alwaysWhitelistAppsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val selectedApps = result.data?.getStringArrayListExtra("SELECTED_APPS")
            if (selectedApps != null) {
                loader.saveAlwaysWhitelistedApps(selectedApps)
                appContext.sendBroadcast(
                    Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE).apply {
                        setPackage(appContext.packageName)
                    }
                )
                focusConfigVersion++
            }
        }
    }

    val runWithBypassPinIfNeeded: (() -> Unit) -> Unit = { action ->
        val pinEnabled = loader.isPinSecurityEnabled() && loader.isBypassPinLockEnabled()
        val pinCode = loader.getPinCode()
        if (pinEnabled && pinCode.isNotEmpty() && !AmniShield.isBypassSessionActive()) {
            pendingProtectedAction = action
        } else {
            action()
        }
    }

    val navigateToTopLevelTab: (TopLevelDestination) -> Unit = { destination ->
        if (currentRoute != destination.route) {
            val performTabNav = {
                isBlocksNestedSubScreenActive = false
                navController.navigate(destination.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
            if (destination.requiresBypassPin) {
                runWithBypassPinIfNeeded(performTabNav)
            } else {
                performTabNav()
            }
        }
    }

    val routeRequiresBypassPin: (String) -> Boolean = { route ->
        when (route) {
            TopLevelDestination.SETTINGS.route,
            AppRoutes.FOCUS_CONFIG,
            AppRoutes.CREATE_FOCUS_RULE -> true
            else -> false
        }
    }

    val navigateToTargetRoute: (String) -> Unit = { route ->
        val matchingTopLevel = TopLevelDestination.entries.find { it.route == route }
        if (matchingTopLevel != null) {
            navigateToTopLevelTab(matchingTopLevel)
        } else {
            val performRouteNav = {
                isBlocksNestedSubScreenActive = false
                navController.navigate(route) {
                    launchSingleTop = true
                }
            }
            if (routeRequiresBypassPin(route)) {
                runWithBypassPinIfNeeded(performRouteNav)
            } else {
                performRouteNav()
            }
        }
    }

    LaunchedEffect(pendingNavigationRoute) {
        val target = pendingNavigationRoute
        if (!target.isNullOrBlank()) {
            navigateToTargetRoute(target)
            onNavigationRouteConsumed()
        }
    }

    val showBottomNavigation = isTopLevelRoute && !isBlocksNestedSubScreenActive
    val navLayoutType = if (showBottomNavigation) {
        NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
    } else {
        NavigationSuiteType.None
    }

    if (pendingProtectedAction != null) {
        PinPromptDialog(
            correctPin = loader.getPinCode(),
            title = "PIN Security",
            subtitle = "Enter your 4-digit PIN to modify protection or settings",
            onDismiss = { pendingProtectedAction = null },
            onPinSuccess = {
                val action = pendingProtectedAction
                pendingProtectedAction = null
                AmniShield.unlockBypassSession()
                action?.invoke()
            },
            onPinResetCompleted = { newPin ->
                val action = pendingProtectedAction
                pendingProtectedAction = null
                loader.setPinCode(newPin)
                AmniShield.unlockBypassSession()
                action?.invoke()
            }
        )
    }

    NavigationSuiteScaffold(
        layoutType = navLayoutType,
        navigationSuiteItems = {
            TopLevelDestination.entries.forEach { destination ->
                val isSelected = currentRoute == destination.route
                item(
                    icon = {
                        Icon(
                            imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = destination.contentDescription
                        )
                    },
                    label = {
                        Text(
                            text = destination.label,
                            maxLines = 1
                        )
                    },
                    selected = isSelected,
                    onClick = { navigateToTopLevelTab(destination) }
                )
            }
        }
    ) {
        NavHost(
            navController = navController,
            startDestination = TopLevelDestination.STATS.route,
            modifier = Modifier.fillMaxSize()
        ) {
            composable(TopLevelDestination.STATS.route) {
                isBlocksNestedSubScreenActive = false
                StatsAdaptiveScreen(
                    state = state,
                    viewModel = viewModel,
                    onOpenNotifications = { navController.navigate(AppRoutes.NOTIFICATIONS) },
                    onOpenProfile = { navController.navigate(AppRoutes.PROFILE) },
                    onOpenReelsMetrics = { navController.navigate(AppRoutes.REELS_METRICS) },
                    onOpenWeeklyReport = { navController.navigate(AppRoutes.WEEKLY_REPORT) },
                    onOpenDetailedUsage = { targetPackage ->
                        if (!targetPackage.isNullOrBlank()) {
                            navController.navigate(AppRoutes.appBreakdown(targetPackage))
                        } else {
                            navController.navigate(AppRoutes.DETAILED_USAGE)
                        }
                    }
                )
            }

            composable(TopLevelDestination.BLOCKS.route) {
                BlocksManagerAdaptiveScreen(
                    state = state,
                    viewModel = viewModel,
                    onNavigateToPremium = onOpenPremium,
                    onSubScreenChanged = { isNested ->
                        isBlocksNestedSubScreenActive = isNested
                    },
                    onBack = {
                        isBlocksNestedSubScreenActive = false
                        navigateToTopLevelTab(TopLevelDestination.STATS)
                    }
                )
            }

            composable(TopLevelDestination.FOCUS.route) {
                isBlocksNestedSubScreenActive = false
                val focusData = remember(state.isFocusModeActive, focusConfigVersion, currentRoute) {
                    loader.getFocusModeData()
                }
                val selectedFocusApps = remember(focusConfigVersion, currentRoute) {
                    loader.getFocusModeSelectedApps().toSet()
                }
                FocusScreen(
                    isServiceEnabled = state.isMainServiceEnabled,
                    isFocusModeActive = state.isFocusModeActive || focusData.isTurnedOn,
                    focusModeEndTime = focusData.endTime,
                    installedApps = installedFocusApps,
                    preSelectedApps = selectedFocusApps,
                    defaultMode = focusData.modeType,
                    onStartFocusSession = { duration, mode, selectedApps ->
                        onStartFocusMode(duration, mode, selectedApps)
                    },
                    onStopFocusSession = onStopFocusMode,
                    onOpenFocusConfig = {
                        runWithBypassPinIfNeeded {
                            navController.navigate(AppRoutes.FOCUS_CONFIG)
                        }
                    },
                    onConfigureSchedules = {
                        runWithBypassPinIfNeeded {
                            editingFocusScheduleRule = null
                            navController.navigate(AppRoutes.CREATE_FOCUS_RULE)
                        }
                    },
                    onEnableService = onOpenAccessibilitySettings,
                    focusSchedules = focusSchedules,
                    onCreateFocusSchedule = {
                        runWithBypassPinIfNeeded {
                            editingFocusScheduleRule = null
                            navController.navigate(AppRoutes.CREATE_FOCUS_RULE)
                        }
                    },
                    onEditFocusSchedule = { rule ->
                        runWithBypassPinIfNeeded {
                            editingFocusScheduleRule = rule
                            navController.navigate(AppRoutes.CREATE_FOCUS_RULE)
                        }
                    },
                    onToggleFocusSchedule = { id, enabled ->
                        runWithBypassPinIfNeeded {
                            focusSchedules = FocusSchedulePersistenceHelper.toggleFocusScheduleRule(
                                context = appContext,
                                loader = loader,
                                id = id,
                                enabled = enabled
                            )
                        }
                    },
                    onDeleteFocusSchedule = { id ->
                        runWithBypassPinIfNeeded {
                            focusSchedules = FocusSchedulePersistenceHelper.deleteFocusScheduleRule(
                                context = appContext,
                                loader = loader,
                                id = id
                            )
                        }
                    }
                )
            }

            composable(TopLevelDestination.SETTINGS.route) {
                isBlocksNestedSubScreenActive = false
                SettingsScreen(
                    state = state,
                    viewModel = viewModel,
                    onNavigateToProfile = { navController.navigate(AppRoutes.PROFILE) },
                    onBackupRestore = onBackupRestore,
                    onReminders = { navController.navigate(AppRoutes.REMINDERS) },
                    onShareCrashLogs = onShareCrashLogs,
                    onDiagnostics = { navController.navigate(AppRoutes.DIAGNOSTICS) },
                    onHelpFAQ = onHelpFAQ,
                    onAbout = onAbout,
                    onLanguage = onLanguage,
                    onSignOut = onVerifiedSignOut,
                    onToggleUsageLimit = { enabled ->
                        loader.setUsageTrackerFeatureEnabled(enabled)
                        loader.setAppUsageTrackingEnabled(enabled)
                        viewModel.loadState(
                            viewModel.state.value.copy(
                                isUsageLimitEnabled = enabled,
                                isAppUsageTrackingEnabled = enabled,
                                isUsageTrackerEnabled = enabled
                            )
                        )
                    },
                    onToggleAppUsageTracking = { enabled ->
                        loader.setAppUsageTrackingEnabled(enabled)
                        loader.setUsageTrackerFeatureEnabled(enabled)
                        viewModel.loadState(
                            viewModel.state.value.copy(
                                isAppUsageTrackingEnabled = enabled,
                                isUsageTrackerEnabled = enabled,
                                isUsageLimitEnabled = enabled
                            )
                        )
                    },
                    onToggleWebsiteUsageTracking = { enabled ->
                        loader.setWebsiteUsageTrackingEnabled(enabled)
                        viewModel.loadState(
                            viewModel.state.value.copy(isWebsiteUsageTrackingEnabled = enabled)
                        )
                    },
                    onToggleReelsTracking = { enabled ->
                        loader.setReelsTrackingEnabled(enabled)
                        viewModel.loadState(
                            viewModel.state.value.copy(isReelsTrackingEnabled = enabled)
                        )
                    },
                    onUpdatePinResetCooldown = { mins ->
                        loader.setPinResetCooldownMinutes(mins)
                        viewModel.updatePinResetCooldown(mins)
                    },
                    onUpdateEmergencyCooldown = { mins ->
                        loader.setEmergencyAccessCooldownMinutes(mins)
                        viewModel.updateEmergencyAccessCooldown(mins)
                    },
                    showTopAppBar = false,
                    onBack = { navController.popBackStack() },
                    onNavigateToJourney = { navController.navigate(AppRoutes.JOURNEY) },
                    onNavigateToAntiUninstall = {
                        runWithBypassPinIfNeeded { onOpenAntiUninstall() }
                    },
                    onTogglePinSecurity = { enabled, pin ->
                        loader.setPinSecurityEnabled(enabled)
                        loader.setPinCode(pin)
                        if (!enabled) {
                            loader.setAppLockEnabled(false)
                            loader.setBypassPinLockEnabled(false)
                            AmniShield.lockSession()
                        } else {
                            AmniShield.unlockBypassSession()
                        }
                        val current = viewModel.state.value
                        viewModel.updateProfile(
                            name = current.userName,
                            email = current.userEmail,
                            bio = current.userBio,
                            goalMinutes = current.userGoalMinutes,
                            profileType = current.focusProfileType,
                            pinEnabled = enabled,
                            pin = pin
                        )
                        viewModel.updatePinSettings(
                            appLock = if (enabled) loader.isAppLockEnabled() else false,
                            bypassLock = if (enabled) loader.isBypassPinLockEnabled() else false
                        )
                    },
                    onToggleAppLock = { enabled ->
                        loader.setAppLockEnabled(enabled)
                        viewModel.updatePinSettings(
                            appLock = enabled,
                            bypassLock = viewModel.state.value.isBypassPinLockEnabled
                        )
                    },
                    onToggleBypassPinLock = { enabled ->
                        loader.setBypassPinLockEnabled(enabled)
                        viewModel.updatePinSettings(
                            appLock = viewModel.state.value.isAppLockEnabled,
                            bypassLock = enabled
                        )
                    },
                    onNavigateToPremium = onOpenPremium,
                    onNavigateToRoadmap = onOpenRoadmap,
                    onNavigateToSupport = onOpenSupportHub
                )
            }

            composable(AppRoutes.PROFILE) {
                ProfileScreen(
                    state = state,
                    viewModel = viewModel,
                    isGoogleSignedIn = isGoogleSignedIn,
                    onGoogleSignIn = onGoogleSignIn,
                    onGoogleSignOut = onVerifiedSignOut,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = {
                        if (!navController.popBackStack(TopLevelDestination.SETTINGS.route, inclusive = false)) {
                            navController.navigate(TopLevelDestination.SETTINGS.route) {
                                popUpTo(TopLevelDestination.STATS.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = false
                            }
                        }
                    },
                    onAbout = onAbout,
                    showTopAppBar = true
                )
            }

            composable(AppRoutes.NOTIFICATIONS) {
                NotificationsInboxScreen(
                    initialExpandedItemId = activeExpandNotificationId,
                    onNavigateBack = {
                        activeExpandNotificationId = -1L
                        navController.popBackStack()
                    },
                    onOpenSmartReminders = { navController.navigate(AppRoutes.REMINDERS) },
                    onQuickActionNavigate = { actionTarget ->
                        when (actionTarget.uppercase()) {
                            "OPEN_REMINDERS" -> navController.navigate(AppRoutes.REMINDERS)
                            "OPEN_BLOCKERS" -> navigateToTopLevelTab(TopLevelDestination.BLOCKS)
                            "OPEN_FOCUS", "OPEN_STREAK" -> navigateToTopLevelTab(TopLevelDestination.FOCUS)
                            else -> navigateToTopLevelTab(TopLevelDestination.STATS)
                        }
                    }
                )
            }

            composable(AppRoutes.REMINDERS) {
                RemindersScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onOpenInbox = { expandId ->
                        activeExpandNotificationId = expandId
                        navController.navigate(AppRoutes.NOTIFICATIONS)
                    }
                )
            }

            composable(AppRoutes.REELS_METRICS) {
                val reelsStatsManager = remember { ReelsStatsManager.getInstance(appContext) }
                var summary by remember { mutableStateOf(reelsStatsManager.getFullMetricsSummary()) }
                val isBlockerEnabled = remember(state.isReelsBlockerEnabled) {
                    state.isReelsBlockerEnabled ||
                        appContext.getSharedPreferences("reel_blocker", Context.MODE_PRIVATE)
                            .getBoolean("is_enabled", false)
                }
                val reelsLimit = remember {
                    val reelsCfg = loader.loadAlwaysOnShieldsConfig().reels
                    if (reelsCfg.enabled && reelsCfg.limitMode == com.alhaq.amnishield.data.blockers.ReelsLimitMode.LIMIT_BY_COUNT) {
                        reelsCfg.dailyReelLimit
                    } else {
                        0
                    }
                }
                ReelsMetricsScreen(
                    summary = summary,
                    dailyLimit = reelsLimit,
                    isBlockerEnabled = isBlockerEnabled,
                    onBack = { navController.popBackStack() },
                    onRefresh = { summary = reelsStatsManager.getFullMetricsSummary() },
                    onConfigureRules = { navigateToTopLevelTab(TopLevelDestination.BLOCKS) }
                )
            }

            composable(AppRoutes.WEEKLY_REPORT) {
                WeeklyUsageReportScreen(
                    savedPreferencesLoader = loader,
                    onBack = { navController.popBackStack() },
                    onOpenAppBreakdown = { pkg ->
                        navController.navigate(AppRoutes.appBreakdown(pkg))
                    }
                )
            }

            composable(AppRoutes.DETAILED_USAGE) {
                DetailedUsageScreen(
                    onBack = { navController.popBackStack() },
                    onOpenAppBreakdown = { pkg ->
                        navController.navigate(AppRoutes.appBreakdown(pkg))
                    },
                    onOpenWeeklyReport = {
                        navController.navigate(AppRoutes.WEEKLY_REPORT)
                    }
                )
            }

            composable(AppRoutes.APP_BREAKDOWN) { backStackEntry ->
                val pkg = backStackEntry.arguments?.getString("packageName").orEmpty()
                AppUsageBreakdownScreen(
                    packageName = pkg,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(AppRoutes.DIAGNOSTICS) {
                DiagnosticsScreen(
                    onBack = { navController.popBackStack() }
                )
            }

            composable(AppRoutes.JOURNEY) {
                JourneyAndFoundersScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToProfile = { navController.navigate(AppRoutes.PROFILE) }
                )
            }

            composable(AppRoutes.FOCUS_CONFIG) {
                key(focusConfigVersion) {
                    FocusModeConfigScreen(
                        isServiceEnabled = state.isMainServiceEnabled,
                        onEnableServiceClick = onOpenAccessibilitySettings,
                        onBack = { navController.popBackStack() },
                        onOpenGeneralSettings = {
                            navController.navigate(TopLevelDestination.SETTINGS.route) {
                                popUpTo(TopLevelDestination.STATS.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        onSelectAppsClick = {
                            val selectIntent = Intent(context, SelectAppsActivity::class.java).apply {
                                putStringArrayListExtra(
                                    "PRE_SELECTED_APPS",
                                    ArrayList(loader.getFocusModeSelectedApps())
                                )
                            }
                            focusTargetAppsLauncher.launch(selectIntent)
                        },
                        onSelectAlwaysWhitelistedClick = {
                            val selectIntent = Intent(context, SelectAppsActivity::class.java).apply {
                                putStringArrayListExtra(
                                    "PRE_SELECTED_APPS",
                                    ArrayList(loader.getAlwaysWhitelistedApps())
                                )
                            }
                            alwaysWhitelistAppsLauncher.launch(selectIntent)
                        }
                    )
                }
            }

            composable(AppRoutes.CREATE_FOCUS_RULE) {
                CreateFocusModeRuleScreen(
                    state = state,
                    editingRule = editingFocusScheduleRule,
                    onSaveRule = { savedRule ->
                        focusSchedules = FocusSchedulePersistenceHelper.saveFocusScheduleRule(
                            context = appContext,
                            loader = loader,
                            rule = savedRule
                        )
                        editingFocusScheduleRule = null
                        navController.popBackStack()
                    },
                    onBack = {
                        editingFocusScheduleRule = null
                        navController.popBackStack()
                    },
                    onDeleteRule = { ruleId ->
                        focusSchedules = FocusSchedulePersistenceHelper.deleteFocusScheduleRule(
                            context = appContext,
                            loader = loader,
                            id = ruleId
                        )
                        editingFocusScheduleRule = null
                        navController.popBackStack()
                    },
                    onNavigateToPremium = onOpenPremium,
                    onOpenFocusConfig = {
                        runWithBypassPinIfNeeded {
                            navController.navigate(AppRoutes.FOCUS_CONFIG)
                        }
                    }
                )
            }

            composable(AppRoutes.ONBOARDING_PERMISSIONS) {
                PermissionsScreen(
                    onContinue = {
                        if (!loader.isAccountModeChosen()) {
                            navController.navigate(AppRoutes.SETUP_MODE)
                        } else {
                            navController.navigate(AppRoutes.ACCESSIBILITY_GUIDE)
                        }
                    },
                    onRestoreBackup = onBackupRestore
                )
            }

            composable(AppRoutes.SETUP_MODE) {
                SetupModeScreen(
                    onContinueOffline = {
                        loader.setStandaloneMode()
                        navController.navigate(AppRoutes.ACCESSIBILITY_GUIDE)
                    },
                    onContinueCloudSync = {
                        loader.setPersonalCloudSyncEnabled(true)
                        runCatching {
                            com.alhaq.amnishield.data.sync.SyncWorker.schedule(appContext)
                        }
                        navController.navigate(AppRoutes.ACCESSIBILITY_GUIDE)
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(AppRoutes.ACCESSIBILITY_GUIDE) {
                AccessibilityGuideScreen(
                    onBack = { navController.popBackStack() },
                    onFinish = { navController.popBackStack(TopLevelDestination.BLOCKS.route, inclusive = false) }
                )
            }
        }
    }
}
