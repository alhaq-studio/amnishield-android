package com.alhaq.amnishield.ui

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import com.alhaq.amnishield.data.sync.SecureKeyStore
import com.alhaq.amnishield.ui.components.AmniShieldFloatingDrawerSheet
import com.alhaq.amnishield.ui.components.DrawerDraftCatalog
import com.alhaq.amnishield.ui.components.DrawerDraftUiState
import com.alhaq.amnishield.ui.navigation.AppRoutes
import com.alhaq.amnishield.ui.navigation.TopLevelDestination
import com.alhaq.amnishield.ui.screens.*
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.ReelsStatsManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmniShieldAdaptiveApp(
    viewModel: AmniShieldViewModel,
    state: AmniShieldState,
    navController: NavHostController = rememberNavController(),
    isGoogleSignedIn: Boolean = false,
    onGoogleSignIn: () -> Unit = {},
    onGoogleSignOut: () -> Unit = {},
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
    onOpenOtherProjects: () -> Unit = {}
) {
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val isTopLevelRoute = TopLevelDestination.entries.any { it.route == currentRoute } || currentRoute == null

    val loader = remember { SavedPreferencesLoader(context.applicationContext) }
    val selectedDrawerId = when (currentRoute) {
        TopLevelDestination.PROFILE.route -> DrawerDraftCatalog.ID_PROFILE
        TopLevelDestination.SETTINGS.route -> DrawerDraftCatalog.ID_SETTINGS
        AppRoutes.ADVANCED_SETTINGS -> DrawerDraftCatalog.ID_ADVANCED
        else -> DrawerDraftCatalog.ID_BLOCKS
    }
    val isVaultUnlocked = remember(currentRoute, state.userEmail) {
        runCatching { !SecureKeyStore(context.applicationContext).dekB64.isNullOrBlank() }.getOrDefault(false)
    }
    val activeShieldsCount = remember(currentRoute, state.isMainServiceEnabled) {
        runCatching { loader.loadAlwaysOnShieldsConfig().activeShieldTypes().size }.getOrDefault(0)
    }
    val appVersionName = remember {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)?.versionName
        }.getOrNull() ?: "0.4.1"
    }
    val drawerUiState = DrawerDraftUiState(
        userName = state.userName.ifBlank { "Guest User" },
        userEmail = state.userEmail.ifBlank { "Not signed in" },
        isSignedIn = isGoogleSignedIn || state.userEmail.isNotBlank(),
        isPremium = state.isPremiumUser,
        isFounder = state.isFounderPassActive,
        isProtectionActive = state.isMainServiceEnabled,
        activeShieldsCount = activeShieldsCount,
        isCloudConnected = !loader.isStandaloneMode(),
        isVaultUnlocked = isVaultUnlocked,
        selectedItemId = selectedDrawerId,
        appVersion = appVersionName
    )

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = isTopLevelRoute,
        drawerContent = {
            ModalDrawerSheet(
                drawerShape = RoundedCornerShape(0.dp),
                drawerContainerColor = Color.Transparent,
                drawerTonalElevation = 0.dp,
                modifier = Modifier
                    .width(328.dp)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
            ) {
                AmniShieldFloatingDrawerSheet(
                    uiState = drawerUiState,
                    onSelectDestination = { destId ->
                        coroutineScope.launch { drawerState.close() }
                        when (destId) {
                            DrawerDraftCatalog.ID_BLOCKS -> navigateTopLevel(TopLevelDestination.BLOCKS.route)
                            DrawerDraftCatalog.ID_PROFILE -> navigateTopLevel(TopLevelDestination.PROFILE.route)
                            DrawerDraftCatalog.ID_SETTINGS -> navigateTopLevel(TopLevelDestination.SETTINGS.route)
                            DrawerDraftCatalog.ID_ADVANCED -> navController.navigate(AppRoutes.ADVANCED_SETTINGS)
                            DrawerDraftCatalog.ID_SUPPORTER_PASS -> onOpenPremium()
                            DrawerDraftCatalog.ID_ROADMAP -> onOpenRoadmap()
                            DrawerDraftCatalog.ID_SUPPORT -> onOpenSupportHub()
                            DrawerDraftCatalog.ID_WEBSITE -> onOpenWebsite()
                            DrawerDraftCatalog.ID_GITHUB, DrawerDraftCatalog.ID_STAR -> onOpenGithub()
                            DrawerDraftCatalog.ID_FEEDBACK -> onSendFeedback()
                            DrawerDraftCatalog.ID_OTHER_PROJECTS -> onOpenOtherProjects()
                        }
                    },
                    onAuthActionClick = {
                        coroutineScope.launch { drawerState.close() }
                        if (drawerUiState.isSignedIn) onGoogleSignOut() else onGoogleSignIn()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    ) {
        // Top-level adaptive scaffold
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                TopLevelDestination.entries.forEach { destination ->
                    val isSelected = currentRoute == destination.route
                    item(
                        selected = isSelected,
                        onClick = {
                            if (!isSelected) {
                                navigateTopLevel(destination.route)
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                                contentDescription = destination.label
                            )
                        },
                        label = { Text(destination.label) }
                    )
                }
            }
        ) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    if (isTopLevelRoute) {
                        val activeLabel = TopLevelDestination.entries
                            .firstOrNull { it.route == currentRoute }?.label ?: "AmniShield"
                        TopAppBar(
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = "Open navigation menu"
                                    )
                                }
                            },
                            title = {
                                Text(
                                    text = if (activeLabel == "Shield") "AmniShield" else activeLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            actions = {
                                Surface(
                                    shape = CircleShape,
                                    color = if (state.isMainServiceEnabled) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    modifier = Modifier.padding(end = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (state.isMainServiceEnabled) "Active" else "Paused",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = TopLevelDestination.BLOCKS.route,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    enterTransition = { fadeIn() + slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start) },
                    exitTransition = { fadeOut() + slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start) },
                    popEnterTransition = { fadeIn() + slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End) },
                    popExitTransition = { fadeOut() + slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End) }
                ) {
            // 1. Shield (Blocks) Main
            composable(TopLevelDestination.BLOCKS.route) {
                BlocksManagerAdaptiveScreen(
                    state = state,
                    viewModel = viewModel
                )
            }

            // 2. Focus Mode
            composable(TopLevelDestination.FOCUS.route) {
                val loader = remember { com.alhaq.amnishield.utils.SavedPreferencesLoader(context) }
                val focusData = remember(state.isFocusModeActive) { loader.getFocusModeData() }
                val preSelected = remember(state.isFocusModeActive) { loader.getFocusModeSelectedApps().toSet() }
                FocusScreen(
                    isServiceEnabled = state.isMainServiceEnabled,
                    isFocusModeActive = state.isFocusModeActive || focusData.isTurnedOn,
                    focusModeEndTime = focusData.endTime,
                    installedApps = emptyList(),
                    preSelectedApps = preSelected,
                    defaultMode = focusData.modeType,
                    onStartFocusSession = onStartFocusMode,
                    onStopFocusSession = onStopFocusMode,
                    onOpenFocusConfig = { navController.navigate(AppRoutes.CREATE_FOCUS_RULE) },
                    onConfigureSchedules = { navController.navigate(AppRoutes.CREATE_FOCUS_RULE) },
                    onEnableService = onOpenAccessibilitySettings,
                    focusSchedules = state.scheduleRules.filter { it.targetBlockerType == "Focus Mode" },
                    onCreateFocusSchedule = { navController.navigate(AppRoutes.CREATE_FOCUS_RULE) }
                )
            }

            // 3. Stats & Insights (Adaptive Multi-Pane)
            composable(TopLevelDestination.STATS.route) {
                StatsAdaptiveScreen(
                    state = state,
                    viewModel = viewModel
                )
            }

            // 4. Settings
            composable(TopLevelDestination.SETTINGS.route) {
                val loader = remember { com.alhaq.amnishield.utils.SavedPreferencesLoader(context) }
                SettingsScreen(
                    state = state,
                    viewModel = viewModel,
                    onNavigateToProfile = { navController.navigate(TopLevelDestination.PROFILE.route) },
                    onBackupRestore = onBackupRestore,
                    onReminders = { navController.navigate(AppRoutes.REMINDERS) },
                    onShareCrashLogs = onShareCrashLogs,
                    onDiagnostics = { navController.navigate(AppRoutes.ADVANCED_SETTINGS) },
                    onHelpFAQ = onHelpFAQ,
                    onAbout = onAbout,
                    onLanguage = onLanguage,
                    onSignOut = onGoogleSignOut,
                    onToggleWebFilter = { viewModel.toggleWebFilter() },
                    onToggleUsageLimit = { viewModel.toggleUsageLimit() },
                    onToggleAppUsageTracking = { enabled ->
                        loader.setAppUsageTrackingEnabled(enabled)
                        loader.setUsageTrackerFeatureEnabled(enabled)
                        viewModel.setAppUsageTrackingEnabled(enabled)
                    },
                    onToggleWebsiteUsageTracking = { enabled ->
                        loader.setWebsiteUsageTrackingEnabled(enabled)
                        viewModel.setWebsiteUsageTrackingEnabled(enabled)
                    },
                    onToggleReelsTracking = { enabled ->
                        loader.setReelsTrackingEnabled(enabled)
                        viewModel.setReelsTrackingEnabled(enabled)
                    },
                    onUpdatePinResetCooldown = { mins ->
                        loader.setPinResetCooldownMinutes(mins)
                        viewModel.updatePinResetCooldown(mins)
                    },
                    onUpdateEmergencyCooldown = { mins ->
                        loader.setEmergencyAccessCooldownMinutes(mins)
                        viewModel.updateEmergencyAccessCooldown(mins)
                    },
                    showTopAppBar = false
                )
            }

            // 5. Profile & Cloud Sync
            composable(TopLevelDestination.PROFILE.route) {
                ProfileScreen(
                    state = state,
                    viewModel = viewModel,
                    isGoogleSignedIn = isGoogleSignedIn,
                    onGoogleSignIn = onGoogleSignIn,
                    onGoogleSignOut = onGoogleSignOut,
                    onBack = { navController.popBackStack() }
                )
            }

            // Sub-destinations
            composable(AppRoutes.CREATE_FOCUS_RULE) {
                CreateFocusModeRuleScreen(
                    state = state,
                    onSaveRule = { rule ->
                        viewModel.addScheduleRule(rule)
                        navController.popBackStack()
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(AppRoutes.ADVANCED_SETTINGS) {
                AdvancedScreen(
                    state = state,
                    onNavigateToAppBlocker = { navController.navigate(TopLevelDestination.BLOCKS.route) },
                    onNavigateToKeywordBlocker = { navController.navigate(TopLevelDestination.BLOCKS.route) },
                    onNavigateToWebBlocker = { navController.navigate(TopLevelDestination.BLOCKS.route) },
                    onNavigateToReelsBlocker = { navController.navigate(TopLevelDestination.BLOCKS.route) },
                    onNavigateToAntiUninstall = {},
                    onNavigateToUsageTracker = { navController.navigate(TopLevelDestination.STATS.route) },
                    onNavigateToPremium = { navController.navigate(TopLevelDestination.PROFILE.route) },
                    onTogglePinSecurity = { enabled, pin -> viewModel.updatePinSettings(enabled, false) },
                    onToggleAppLock = { enabled -> viewModel.updatePinSettings(enabled, state.isBypassPinLockEnabled) }
                )
            }

            composable(AppRoutes.REELS_METRICS) {
                val reelsStatsManager = remember { ReelsStatsManager.getInstance(context) }
                val summary = remember { reelsStatsManager.getFullMetricsSummary() }
                ReelsMetricsScreen(
                    summary = summary,
                    dailyLimit = 50,
                    isBlockerEnabled = state.isReelsBlockerEnabled,
                    onBack = { navController.popBackStack() },
                    onRefresh = {},
                    onConfigureRules = { navController.navigate(TopLevelDestination.BLOCKS.route) }
                )
            }

            composable(AppRoutes.ONBOARDING_PERMISSIONS) {
                PermissionsScreen(
                    onContinue = {
                        val preferencesLoader = com.alhaq.amnishield.utils.SavedPreferencesLoader(context)
                        if (!preferencesLoader.isAccountModeChosen()) {
                            navController.navigate(AppRoutes.SETUP_MODE)
                        } else {
                            navController.navigate(AppRoutes.ACCESSIBILITY_GUIDE)
                        }
                    },
                    onRestoreBackup = onBackupRestore
                )
            }

            composable(AppRoutes.SETUP_MODE) {
                val preferencesLoader = remember { com.alhaq.amnishield.utils.SavedPreferencesLoader(context) }
                SetupModeScreen(
                    onContinueOffline = {
                        preferencesLoader.setStandaloneMode()
                        navController.navigate(AppRoutes.ACCESSIBILITY_GUIDE)
                    },
                    onContinueCloudSync = {
                        preferencesLoader.setPersonalCloudSyncEnabled(true)
                        runCatching {
                            com.alhaq.amnishield.data.sync.SyncWorker.schedule(context)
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

            composable(AppRoutes.REMINDERS) {
                RemindersScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }
            }
        }
    }
}
