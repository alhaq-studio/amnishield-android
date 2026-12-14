package com.alhaq.amnishield.ui.activity

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alhaq.amnishield.AmniShield
import com.alhaq.amnishield.BuildConfig
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.alhaq.amnishield.data.AmniShieldAccount
import com.alhaq.amnishield.ui.components.AmniShieldFloatingDrawerSheet
import com.alhaq.amnishield.ui.components.DrawerDraftCatalog
import com.alhaq.amnishield.ui.components.DrawerDraftUiState
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.databinding.ActivityMainBinding
import com.alhaq.amnishield.databinding.DialogPermissionInfoBinding
import com.alhaq.amnishield.databinding.DialogRemoveAntiUninstallBinding
import com.alhaq.amnishield.receivers.AdminReceiver
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.fragments.BlocksManagerFragment
import com.alhaq.amnishield.ui.fragments.StatsFragment
import com.alhaq.amnishield.ui.fragments.SettingsFragment
import com.alhaq.amnishield.ui.fragments.AdvancedFragment
import com.alhaq.amnishield.ui.fragments.FocusFragment
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.fragments.installation.AccessibilityGuide
import com.alhaq.amnishield.ui.fragments.installation.WelcomeFragment
import com.alhaq.amnishield.utils.ErrorReportManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.PermissionGuideHelper
import com.alhaq.amnishield.utils.GoogleSignInHelper
import com.alhaq.amnishield.utils.ThemeUtils
import com.alhaq.amnishield.utils.UserFeedback
import com.alhaq.amnishield.utils.BillingClientWrapper
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.permissions.PermissionsManager
import com.alhaq.amnishield.security.AccountEmailLinkPolicy
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.security.RestoreBypassProtectionResolver
import com.alhaq.amnishield.ui.components.RestoreBypassChallengeDialog
import com.alhaq.amnishield.ui.components.showUnifiedBackupDialog
import com.alhaq.amnishield.utils.ProfileBackupManager
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Calendar

import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import com.alhaq.amnishield.ui.AmniShieldAdaptiveApp
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel


class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var googleSignInHelper: GoogleSignInHelper
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var drawerToggle: ActionBarDrawerToggle
    private val drawerUiState = mutableStateOf(DrawerDraftUiState())

    private val isGoogleSignedInState = mutableStateOf(false)
    private var appliedXmlThemeResId: Int = 0
    private var appliedAppTheme: AppTheme? = null
    private var pendingExportScope: ProfileBackupManager.BackupScope = ProfileBackupManager.BackupScope.ALL

    private val backupExportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val scopeToExport = pendingExportScope
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                ProfileBackupManager.exportBackupToUri(applicationContext, uri, scopeToExport)
            }
            if (result.isSuccess) {
                Toast.makeText(this@MainActivity, "Backup exported successfully.", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(
                    this@MainActivity,
                    "Backup failed: ${result.exceptionOrNull()?.message ?: "Unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private val restoreFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                ProfileBackupManager.importBackupFromUri(applicationContext, uri)
            }
            if (result.success) {
                adaptiveViewModel.refreshProfileFromStorage(applicationContext)
                syncAdaptiveProfileState()
                Toast.makeText(
                    this@MainActivity,
                    "Restored ${result.restoredRuleCount} block rules and profile settings.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    this@MainActivity,
                    result.errorMessage ?: "Restore failed.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val account = googleSignInHelper.handleSignInResult(result.data)
            if (account != null) {
                val linkDecision = AccountEmailLinkPolicy.evaluateGoogleLinkForContext(
                    this,
                    account.email
                )
                if (linkDecision is AccountEmailLinkPolicy.GoogleLinkDecision.MismatchBlocked) {
                    googleSignInHelper.signOut {}
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Account Email Mismatch")
                        .setMessage(linkDecision.guidanceMessage)
                        .setPositiveButton("OK", null)
                        .show()
                    return@registerForActivityResult
                }

                val existingName = savedPreferencesLoader.getProfileName()
                if ((existingName.isBlank() || existingName == "Guardian") && !account.displayName.isNullOrBlank()) {
                    savedPreferencesLoader.setProfileName(account.displayName)
                }
                if (!account.email.isNullOrBlank()) {
                    savedPreferencesLoader.setProfileEmail(account.email, verified = true)
                }
                getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit()
                    .putBoolean("is_google_signed_in", true)
                    .apply()
                isGoogleSignedInState.value = true
                syncAdaptiveProfileState()
                if (::binding.isInitialized) {
                    updateNavigationHeader(account)
                }
                Toast.makeText(this, getString(R.string.signed_in_as, account.email), Toast.LENGTH_SHORT).show()
                syncAccountWithBackend(account)
            } else {
                Toast.makeText(this, "Sign in failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun syncAccountWithBackend(account: com.alhaq.amnishield.data.AmniShieldAccount) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val rest = com.alhaq.amnishield.data.sync.SupabaseRest()
                var profile: com.alhaq.amnishield.data.sync.SupabaseRest.UserProfile? = null

                var activeAccessToken: String? = null
                var cloudAuthError = false
                if (!account.idToken.isNullOrBlank()) {
                    try {
                        val session = rest.signInWithGoogleIdToken(account.idToken)
                        if (session != null) {
                            activeAccessToken = session.accessToken
                            runCatching {
                                com.alhaq.amnishield.data.sync.SecureKeyStore(this@MainActivity).saveSession(session)
                            }.onFailure { err ->
                                android.util.Log.e("MainActivity", "Failed to store session in SecureKeyStore", err)
                            }
                            val resolvedEmail = session.email ?: account.email.orEmpty()
                            savedPreferencesLoader.saveUserProfile(
                                session.userId,
                                resolvedEmail,
                                account.displayName
                            )
                            if (resolvedEmail.isNotBlank()) {
                                savedPreferencesLoader.setProfileEmail(resolvedEmail, verified = true)
                            }
                            savedPreferencesLoader.setPersonalCloudSyncEnabled(true)
                            profile = rest.fetchProfile(session)
                            withContext(Dispatchers.Main) {
                                syncAdaptiveProfileState()
                            }
                        } else {
                            cloudAuthError = true
                        }
                    } catch (e: Exception) {
                        cloudAuthError = true
                        android.util.Log.w("MainActivity", "Supabase id_token exchange failed, falling back to email query", e)
                    }
                } else {
                    cloudAuthError = true
                }

                if (cloudAuthError && activeAccessToken == null) {
                    val hasExisting = com.alhaq.amnishield.data.sync.PolicySyncManager
                        .resolveActiveSession(this@MainActivity, rest) != null
                    if (!hasExisting) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                this@MainActivity,
                                "Google linked locally, but Cloud Sync sign-in failed. Sign in with Email OTP in Sync Hub.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                if (profile == null && !account.email.isNullOrBlank()) {
                    try {
                        val fallbackToken = activeAccessToken ?: com.alhaq.amnishield.data.sync.PolicySyncManager
                            .resolveActiveSession(this@MainActivity, rest)?.accessToken
                        profile = rest.fetchProfileByEmail(account.email, fallbackToken)
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Fetch profile by email failed", e)
                    }
                }

                if (profile != null) {
                    val key = profile.licenseKey
                    if (!key.isNullOrBlank()) {
                        val activated = premiumManager.redeemLicenseKey(key)
                        if (activated) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(this@MainActivity, "Pro License Synced and Activated from Account!", Toast.LENGTH_LONG).show()
                            }
                        }
                    } else if (profile.isPremium) {
                        premiumManager.updatePremiumStatus(true)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "AmniShield Pro Status Synced!", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Background account sync error", e)
            }
        }
    }
    
    private lateinit var selectPinnedAppsLauncher: ActivityResultLauncher<Intent>

    private lateinit var selectBlockedAppsLauncher: ActivityResultLauncher<Intent>

    private lateinit var selectFocusModeUnblockedAppsLauncher: ActivityResultLauncher<Intent>

    private lateinit var selectOverlayAppsLauncher: ActivityResultLauncher<Intent>

    private lateinit var selectBlockedKeywords: ActivityResultLauncher<Intent>

    private lateinit var addCheatHoursActivity: ActivityResultLauncher<Intent>

    private lateinit var addAutoFocusHoursActivity: ActivityResultLauncher<Intent>

    private lateinit var deviceCredentialLauncher: ActivityResultLauncher<Intent>


    private val adaptiveViewModel by lazy {
        AmniShieldViewModel().apply {
            bindPersistence(this@MainActivity, savedPreferencesLoader)
        }
    }
    private val savedPreferencesLoader = SavedPreferencesLoader(this)
    private val premiumManager by lazy { PremiumManager.getInstance(this) }
    private lateinit var options: ActivityOptionsCompat

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                // Permission granted, show notifications
                Toast.makeText(this, "Notification permission granted", Toast.LENGTH_SHORT).show()

//                makeStartFocusModeDialog()
            } else {
                // Permission denied
                Toast.makeText(this, "Notification permission denied", Toast.LENGTH_SHORT).show()

            }
        }
    private fun syncAdaptiveProfileState() {
        val account = if (::googleSignInHelper.isInitialized) {
            runCatching { googleSignInHelper.getLastSignedInAccount() }.getOrNull()
        } else null
        val prefs = getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        val googleDisplayName = account?.displayName
        val googleEmail = account?.email
        if (prefs.getString("profile_name", null).isNullOrBlank() && !googleDisplayName.isNullOrBlank()) {
            savedPreferencesLoader.setProfileName(googleDisplayName)
        }
        if (savedPreferencesLoader.getProfileEmail().isBlank() && !googleEmail.isNullOrBlank()) {
            savedPreferencesLoader.setProfileEmail(googleEmail, verified = true)
        }
        val name = savedPreferencesLoader.getProfileName()
        val email = savedPreferencesLoader.getProfileEmail()
        val bio = savedPreferencesLoader.getProfileBio()
        val profileType = savedPreferencesLoader.getProfileType()
        val imageUri = savedPreferencesLoader.getProfileImageUri()
        val avatarId = savedPreferencesLoader.getProfileAvatarId()
        val goalMinutes = savedPreferencesLoader.getProfileGoalMinutes()
        val smartRecs = savedPreferencesLoader.isSmartRecommendationsEnabled()
        val pinEnabled = prefs.getBoolean("profile_pin_enabled", savedPreferencesLoader.isPinSecurityEnabled())
        val pin = prefs.getString("profile_pin", savedPreferencesLoader.getPinCode()) ?: ""

        isGoogleSignedInState.value =
            (::googleSignInHelper.isInitialized && runCatching { googleSignInHelper.isSignedIn() }.getOrDefault(false)) ||
            prefs.getBoolean("is_google_signed_in", false)

        adaptiveViewModel.bindPersistence(this@MainActivity, savedPreferencesLoader)
        val guardianStats = runCatching {
            com.alhaq.amnishield.utils.GuardianStatsEngine.computeGuardianStats(applicationContext)
        }.getOrNull()
        if (guardianStats != null) {
            adaptiveViewModel.updateGuardianStats(
                streakDays = guardianStats.focusStreakDays,
                shieldScore = guardianStats.focusShieldScore,
                threatsBlocked = guardianStats.totalThreatsBlocked
            )
        }
        adaptiveViewModel.updateProfile(
            name = name,
            email = email,
            bio = bio,
            goalMinutes = goalMinutes,
            profileType = profileType,
            pinEnabled = pinEnabled,
            pin = pin,
            imageUri = imageUri,
            avatarId = avatarId
        )
        val focusData = savedPreferencesLoader.getFocusModeData()
        val isServiceOn = PermissionsManager(this).isAccessibilityServiceEnabled()
        val isPremium = premiumManager.isPremium()
        val isFounder = premiumManager.isFounderPassActive()
        adaptiveViewModel.loadState(
            adaptiveViewModel.state.value.copy(
                isMainServiceEnabled = isServiceOn,
                isFocusModeActive = focusData.isTurnedOn,
                isWebFilterEnabled = savedPreferencesLoader.isWebsiteBlockerEnabled(),
                isUsageLimitEnabled = savedPreferencesLoader.isUsageTrackerFeatureEnabled(),
                isAppUsageTrackingEnabled = savedPreferencesLoader.isAppUsageTrackingEnabled(),
                isWebsiteUsageTrackingEnabled = savedPreferencesLoader.isWebsiteUsageTrackingEnabled(),
                isReelsTrackingEnabled = savedPreferencesLoader.isReelsTrackingEnabled(),
                pinResetCooldownMinutes = savedPreferencesLoader.getPinResetCooldownMinutes(),
                emergencyAccessCooldownMinutes = savedPreferencesLoader.getEmergencyAccessCooldownMinutes(),
                isPremiumUser = isPremium,
                isFounderPassActive = isFounder,
                founderSupporterName = savedPreferencesLoader.getFounderSupporterName(),
                smartRecommendationsEnabled = smartRecs,
                isAdvancedMode = true
            )
        )
        drawerUiState.value = buildDrawerUiState(account = account)
    }

    private fun startAdaptiveFocusSession(durationMinutes: Int, mode: Int, selectedApps: Set<String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val durationMillis = durationMinutes.coerceAtLeast(1) * 60_000L
        val startTime = System.currentTimeMillis()
        val endTime = startTime + durationMillis

        savedPreferencesLoader.saveFocusModeSelectedApps(selectedApps.toList())
        savedPreferencesLoader.saveFocusModeData(
            com.alhaq.amnishield.blockers.FocusModeBlocker.FocusModeData(
                isTurnedOn = true,
                endTime = endTime,
                modeType = mode,
                selectedApps = HashSet(selectedApps)
            )
        )
        savedPreferencesLoader.saveFocusSessionStartTime(startTime, endTime)
        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)

        val timer = com.alhaq.amnishield.utils.NotificationTimerManager(this)
        timer.startTimer(
            totalMillis = durationMillis,
            onFinishCallback = {
                stopAdaptiveFocusSession()
            }
        )
        adaptiveViewModel.loadState(adaptiveViewModel.state.value.copy(isFocusModeActive = true))

        if (savedPreferencesLoader.getFocusModeInterceptionStyle() == Constants.FOCUS_INTERCEPTION_STYLE_WORKSPACE) {
            val workspaceIntent = Intent(this, AmniSpaceActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(Constants.AMNISPACE_EXTRA_MODE, Constants.AMNISPACE_MODE_FOCUS_LAUNCHER)
                putExtra(Constants.AMNISPACE_EXTRA_TRIGGER_REASON, "Focus Session Active")
            }
            startActivity(workspaceIntent)
        }
    }

    private fun stopAdaptiveFocusSession() {
        savedPreferencesLoader.stopFocusSession()
        val timer = com.alhaq.amnishield.utils.NotificationTimerManager(this)
        timer.stopTimer()
        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
        adaptiveViewModel.loadState(adaptiveViewModel.state.value.copy(isFocusModeActive = false))
    }

    private fun showBackupRestoreDialog() {
        showUnifiedBackupDialog(
            activity = this,
            includeImportOption = true,
            onSelectExportScope = { scope ->
                pendingExportScope = scope
                backupExportLauncher.launch(ProfileBackupManager.createBackupFileName(scope))
            },
            onSelectImport = {
                val requiredChallenges = RestoreBypassProtectionResolver.resolveRequiredChallenges(this)
                runWithGlobalAntiBypass(
                    actionTitle = "Verify Before Restoring Backup",
                    actionSubtitle = "Verify your active bypass protections before restoring backup data.",
                    explicitChallenges = requiredChallenges
                ) {
                    restoreFileLauncher.launch(
                        arrayOf("application/json", "application/zip", "text/plain", "*/*")
                    )
                }
            }
        )
    }

    fun mountAdaptiveComposeShell() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        syncAdaptiveProfileState()
        setContent {
            val state by adaptiveViewModel.state.collectAsState()
            val isGoogleSignedIn by isGoogleSignedInState
            var showAccessibilityDisclosure by remember { mutableStateOf(false) }
            AmniShieldTheme(appTheme = state.currentTheme) {
                AmniShieldAdaptiveApp(
                    viewModel = adaptiveViewModel,
                    state = state,
                    isGoogleSignedIn = isGoogleSignedIn,
                    onGoogleSignIn = { signInWithGoogle() },
                    onGoogleSignOut = { signOut() },
                    onVerifiedSignOut = { confirmAndPerformSignOut() },
                    onOpenAccessibilitySettings = {
                        if (com.alhaq.amnishield.utils.AccessibilityUtils.isAccessibilityServiceEnabled(
                                this@MainActivity,
                                AmniShieldAccessibilityService::class.java
                            )
                        ) {
                            com.alhaq.amnishield.utils.AccessibilityDisclosureDialog.openAccessibilitySettings(
                                this@MainActivity
                            )
                        } else {
                            showAccessibilityDisclosure = true
                        }
                    },
                    onStartFocusMode = { durationMinutes, mode, selectedApps ->
                        startAdaptiveFocusSession(durationMinutes, mode, selectedApps)
                    },
                    onStopFocusMode = {
                        stopAdaptiveFocusSession()
                    },
                    onBackupRestore = {
                        showBackupRestoreDialog()
                    },
                    onShareCrashLogs = {
                        shareCrashLog(this@MainActivity)
                    },
                    onHelpFAQ = {
                        showFAQDialog()
                    },
                    onAbout = {
                        showAboutDialog()
                    },
                    onOpenPremium = {
                        openPremiumScreen()
                    },
                    onOpenRoadmap = {
                        val intent = Intent(this@MainActivity, FragmentActivity::class.java).apply {
                            putExtra("feature_type", "roadmap")
                        }
                        startActivity(intent)
                    },
                    onOpenSupportHub = {
                        showSupportOptionsDialog()
                    },
                    onOpenWebsite = {
                        openUrl(Constants.AMNISHIELD_WEBSITE_URL)
                    },
                    onOpenGithub = {
                        openUrl(Constants.GITHUB_REPO_URL)
                    },
                    onSendFeedback = {
                        showFeedbackDialog()
                    },
                    onOpenOtherProjects = {
                        openUrl(Constants.ALHAQ_STUDIO_URL)
                    }
                )
                if (showAccessibilityDisclosure) {
                    com.alhaq.amnishield.utils.AccessibilityDisclosureComposableDialog(
                        onAgree = {
                            showAccessibilityDisclosure = false
                            com.alhaq.amnishield.utils.AccessibilityDisclosureDialog.openAccessibilitySettings(
                                this@MainActivity
                            )
                        },
                        onDecline = {
                            showAccessibilityDisclosure = false
                        }
                    )
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            ThemeUtils.applyTheme(this)
            appliedXmlThemeResId = ThemeUtils.resolveTheme(this)
            appliedAppTheme = ThemeUtils.resolveAppTheme(this)
        } catch (e: Throwable) {
            android.util.Log.e("MainActivity", "ThemeUtils.applyTheme failed", e)
        }
        super.onCreate(savedInstanceState)
        
        enableEdgeToEdge()

        try {
            googleSignInHelper = GoogleSignInHelper(this)
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Failed to initialize GoogleSignInHelper", e)
        }
        options = ActivityOptionsCompat.makeCustomAnimation(this, R.anim.fade_in, R.anim.fade_out)
        setupActivityLaunchers()

        if (savedPreferencesLoader.isAdaptiveShellEnabled() || intent?.getBooleanExtra("EXTRA_USE_ADAPTIVE_SHELL", false) == true) {
            try {
                initializeNotificationChannels()
                restorePremiumPurchases()
                scheduleDailyReportsIfPremium()
                if (!savedPreferencesLoader.isStandaloneMode()) {
                    com.alhaq.amnishield.data.sync.SyncWorker.schedule(this)
                    lifecycleScope.launch(Dispatchers.IO) {
                        com.alhaq.amnishield.data.sync.PolicySyncManager.syncNow(this@MainActivity)
                    }
                }
            } catch (e: Throwable) {
                android.util.Log.w("MainActivity", "Adaptive shell background init warning", e)
            }
            mountAdaptiveComposeShell()
            handleDeepLink(intent)
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)

        // Proper edge-to-edge inset handling for Android 15+
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, windowInsets ->
            val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeInsets = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            
            // Apply padding to prevent content from being hidden by system bars
            v.setPadding(
                systemBars.left,
                systemBars.top, // Add top padding to account for status bar
                systemBars.right,
                maxOf(systemBars.bottom, imeInsets.bottom) // Handle keyboard
            )
            
            // Consume insets to prevent further propagation
            WindowInsetsCompat.CONSUMED
        }

        // Initialize helpers
        try {
            googleSignInHelper = GoogleSignInHelper(this)
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Failed to initialize GoogleSignInHelper", e)
        }
        drawerLayout = binding.drawerLayout

        // Modern back-press handling: prefer OnBackPressedDispatcher over the
        // deprecated Activity.onBackPressed override. Closes the navigation
        // drawer when open, pops fragment backstack, otherwise falls back to system default.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START)
                } else if (supportFragmentManager.backStackEntryCount > 0) {
                    supportFragmentManager.popBackStack()
                } else if (binding.mainViewPager.currentItem != 0) {
                    binding.mainViewPager.setCurrentItem(0, true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        // Initialize notification channels
        try {
            initializeNotificationChannels()
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Failed to initialize notification channels", e)
        }
        
        // Restore premium purchases automatically on app start
        try {
            restorePremiumPurchases()
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Failed to restore premium purchases", e)
        }
        
        // Schedule daily reports for premium users
        scheduleDailyReportsIfPremium()

        // Cloud sync engine (PolicyPayload v2.1 bidirectional sync when not in Standalone Mode)
        try {
            if (!savedPreferencesLoader.isStandaloneMode()) {
                com.alhaq.amnishield.data.sync.SyncWorker.schedule(this)
                lifecycleScope.launch(Dispatchers.IO) {
                    com.alhaq.amnishield.data.sync.PolicySyncManager.syncNow(this@MainActivity)
                }
            }
        } catch (e: Throwable) {
            android.util.Log.w("MainActivity", "Failed to check cloud sync state", e)
        }

        // Setup navigation drawer
        setupNavigationDrawer()

        options = ActivityOptionsCompat.makeCustomAnimation(this, R.anim.fade_in, R.anim.fade_out)
        setupActivityLaunchers()
        setupFragmentNavigation(savedInstanceState)

        if (!isFirstLaunchComplete()) {
            val intent = Intent(this, FragmentActivity::class.java)
            intent.putExtra("fragment", WelcomeFragment.FRAGMENT_ID)
            startActivity(intent, options.toBundle())
            finish()
            return
        }
        showDonationDialog()
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        val scheme = data.scheme?.lowercase().orEmpty()
        val host = data.host?.lowercase().orEmpty()
        val path = data.path?.lowercase().orEmpty()

        val isAmnScheme = scheme == "amnishield" || scheme == "amnishield"
        val isWebActivation = (scheme == "https" || scheme == "http") &&
                (host.contains("amnishield.com") || host.contains("amnishield.com") || host.contains("amnishield.org")) &&
                (path.contains("activate") || path.contains("license") || path.contains("auth") || path.contains("verify") || path.contains("pair") || host == "pair" || data.getQueryParameter("key") != null || data.getQueryParameter("token") != null || data.getQueryParameter("code") != null || data.getQueryParameter("pin") != null)

        if (isAmnScheme || isWebActivation) {
            val isPairRequest = host == "pair" || host == "sync" || path.contains("pair") || path.contains("sync") || (data.getQueryParameter("owner") != null && data.getQueryParameter("token") != null) || data.getQueryParameter("pin") != null
            val pairPin = data.getQueryParameter("pin")
                ?: data.getQueryParameter("token")
                ?: data.getQueryParameter("code")

            // 0. Ephemeral Device Pairing via Web Console QR Code or PIN Link
            if (isPairRequest && !pairPin.isNullOrBlank() && com.alhaq.amnishield.utils.FeatureGates.isAdminPortalEnabled(savedPreferencesLoader.isDeveloperAdmin())) {
                val deviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                Toast.makeText(this, "Linking device with PIN: $pairPin...", Toast.LENGTH_SHORT).show()
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val rest = com.alhaq.amnishield.data.sync.SupabaseRest()
                        val activeSession = com.alhaq.amnishield.data.sync.PolicySyncManager.resolveActiveSession(this@MainActivity, rest)
                        val currentUserId = activeSession?.userId ?: savedPreferencesLoader.getUserId()
                        val currentDeviceId = runCatching {
                            com.alhaq.amnishield.data.sync.SecureKeyStore(this@MainActivity).deviceId
                        }.getOrDefault(savedPreferencesLoader.getDeviceId())
                        val localPayload = com.alhaq.amnishield.data.sync.PolicySyncManager.exportLocalPolicyPayload(this@MainActivity)
                        val result = rest.claimPairingToken(
                            token = pairPin,
                            deviceName = deviceName,
                            platform = "android",
                            claimingUserId = currentUserId,
                            currentDeviceId = currentDeviceId,
                            claimerPolicyPayload = localPayload,
                            accessToken = activeSession?.accessToken
                        )
                        if (result.success) {
                            if (result.isManaged) {
                                savedPreferencesLoader.setConsoleManaged(true, result.deviceId, result.ownerId)
                            } else {
                                savedPreferencesLoader.setPairedPersonalSync(result.deviceId, result.ownerId)
                            }
                            if (result.policyPayload != null) {
                                savedPreferencesLoader.saveCachedPolicyPayload(result.policyPayload.toString())
                                com.alhaq.amnishield.data.sync.PolicySyncManager.applyPolicyPayload(
                                    this@MainActivity,
                                    result.policyPayload
                                )
                            }
                            com.alhaq.amnishield.data.sync.PolicySyncManager.syncNow(this@MainActivity)
                        }
                        withContext(Dispatchers.Main) {
                            if (result.success) {
                                syncAdaptiveProfileState()
                                Toast.makeText(this@MainActivity, "Device Linked to Cloud Sync Hub!", Toast.LENGTH_LONG).show()
                                showDevicePairingSuccessDialog(pairPin, deviceName, result.isManaged)
                                if (::binding.isInitialized) {
                                    binding.bottomNavigation.selectedItemId = binding.bottomNavigation.selectedItemId
                                }
                            } else {
                                Toast.makeText(this@MainActivity, "Pairing Failed: ${result.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Pairing error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                return
            }

            val key = data.getQueryParameter("key")
                ?: data.getQueryParameter("license")
                ?: data.getQueryParameter("license_key")

            val token = data.getQueryParameter("token")
                ?: data.getQueryParameter("code")

            val email = data.getQueryParameter("email")
            val accessToken = data.getQueryParameter("access_token")

            // 1. Direct ECDSA Signed License Key Redemption
            if (!key.isNullOrBlank()) {
                val payload = com.alhaq.amnishield.premium.LicenseValidator.verifyLicense(key)
                if (payload != null) {
                    val activated = premiumManager.redeemLicenseKey(key)
                    if (activated) {
                        Toast.makeText(this, "AmniShield Pro License Activated!", Toast.LENGTH_LONG).show()
                        showProActivationSuccessDialog(payload)
                        binding.bottomNavigation.selectedItemId = binding.bottomNavigation.selectedItemId
                    }
                } else {
                    Toast.makeText(this, "Invalid or expired license key.", Toast.LENGTH_LONG).show()
                }
            }
            // 2. OTP 6-Digit Code / Token + Email Verification via Supabase
            else if (!token.isNullOrBlank() && !email.isNullOrBlank()) {
                Toast.makeText(this, "Verifying code for $email...", Toast.LENGTH_SHORT).show()
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val rest = com.alhaq.amnishield.data.sync.SupabaseRest()
                        val session = rest.verifyOtp(email, token, "email")
                        runCatching {
                            com.alhaq.amnishield.data.sync.SecureKeyStore(this@MainActivity).saveSession(session)
                        }.onFailure { err ->
                            android.util.Log.e("MainActivity", "Failed to save OTP session to SecureKeyStore", err)
                        }
                        savedPreferencesLoader.saveUserProfile(
                            session.userId,
                            session.email ?: email
                        )
                        val profile = rest.fetchProfile(session)
                        withContext(Dispatchers.Main) {
                            if (profile != null && !profile.licenseKey.isNullOrBlank()) {
                                if (premiumManager.redeemLicenseKey(profile.licenseKey)) {
                                    val verifiedPayload = com.alhaq.amnishield.premium.LicenseValidator.verifyLicense(profile.licenseKey)
                                    if (verifiedPayload != null) {
                                        showProActivationSuccessDialog(verifiedPayload)
                                    } else {
                                        Toast.makeText(this@MainActivity, "AmniShield Pro Activated!", Toast.LENGTH_LONG).show()
                                    }
                                    binding.bottomNavigation.selectedItemId = binding.bottomNavigation.selectedItemId
                                }
                            } else if (profile?.isPremium == true) {
                                premiumManager.updatePremiumStatus(true)
                                Toast.makeText(this@MainActivity, "AmniShield Pro Activated!", Toast.LENGTH_LONG).show()
                                binding.bottomNavigation.selectedItemId = binding.bottomNavigation.selectedItemId
                            } else {
                                Toast.makeText(this@MainActivity, "Account verified! No active Pro license found for $email.", Toast.LENGTH_LONG).show()
                            }
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(this@MainActivity, "Verification failed: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            // 3. Direct Access Token / Session
            else if (!accessToken.isNullOrBlank()) {
                val refreshToken = data.getQueryParameter("refresh_token") ?: ""
                val userId = data.getQueryParameter("user_id") ?: ""
                val userEmail = data.getQueryParameter("email")
                val session = com.alhaq.amnishield.data.sync.SupabaseRest.Session(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    userId = userId,
                    email = userEmail,
                    expiresAt = System.currentTimeMillis() + 3600_000L
                )
                runCatching {
                    com.alhaq.amnishield.data.sync.SecureKeyStore(this@MainActivity).saveSession(session)
                }.onFailure { err ->
                    android.util.Log.e("MainActivity", "Failed to save deep-link session to SecureKeyStore", err)
                }
                if (userId.isNotBlank() || !userEmail.isNullOrBlank()) {
                    savedPreferencesLoader.saveUserProfile(
                        userId,
                        userEmail.orEmpty()
                    )
                }
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val rest = com.alhaq.amnishield.data.sync.SupabaseRest()
                        val profile = rest.fetchProfile(session)
                        withContext(Dispatchers.Main) {
                            if (profile != null && !profile.licenseKey.isNullOrBlank()) {
                                premiumManager.redeemLicenseKey(profile.licenseKey)
                                Toast.makeText(this@MainActivity, "AmniShield Pro Activated!", Toast.LENGTH_LONG).show()
                                binding.bottomNavigation.selectedItemId = binding.bottomNavigation.selectedItemId
                            }
                        }
                    } catch (e: Exception) {
                        // ignore or log
                    }
                }
            }
        }
    }

    private fun showProActivationSuccessDialog(payload: com.alhaq.amnishield.premium.LicensePayload) {
        val expiryDate = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(java.util.Date(payload.expires))
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Pro License Activated!")
            .setMessage("Welcome to AmniShield Pro!\n\n- Account: ${payload.email}\n- Plan: ${payload.type.replaceFirstChar { it.uppercase() }}\n- Valid Until: $expiryDate\n\nAll premium security features, advanced rules, cross-device cloud sync, and tamper protections are now fully unlocked on this device.")
            .setPositiveButton("Continue", null)
            .show()
    }

    private fun showDevicePairingSuccessDialog(pin: String, deviceName: String, isManaged: Boolean) {
        val modeText = if (isManaged) "Protected Sync Mode" else "Personal Focus Mode"
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Device Linked Successfully")
            .setMessage("Your device is now securely connected to the AmniShield Cloud Sync Hub.\n\n• Device: $deviceName\n• Pairing Token: $pin\n• Mode: $modeText\n\nRules, blocklists, and schedules configured in your account will now automatically sync to this device.")
            .setPositiveButton("Awesome", null)
            .show()
    }
    
    private fun updateToolbarTitleForTab(tabId: Int) {
        val title = when (tabId) {
            R.id.navigation_stats -> "Usage & Stats"
            R.id.navigation_blocks -> "Blocks & Rules"
            R.id.navigation_focus -> "Quick Focus"
            R.id.navigation_advanced -> "Advanced Protection"
            else -> getString(R.string.app_name)
        }
        binding.toolbar.title = title
        supportActionBar?.title = title
    }

    private fun resolveTabFromIntent(intent: Intent?, defaultTab: Int): Int {
        if (intent == null) return defaultTab
        val explicitTab = intent.getIntExtra("start_tab", -1)
        if (explicitTab != -1) return explicitTab
        return when (intent.getStringExtra("navigate_to")?.lowercase()) {
            "blocks", "blockers" -> R.id.navigation_blocks
            "focus", "streak" -> R.id.navigation_focus
            "advanced" -> R.id.navigation_advanced
            "stats" -> R.id.navigation_stats
            else -> defaultTab
        }
    }

    private fun positionToTabId(position: Int): Int = when (position) {
        0 -> R.id.navigation_stats
        1 -> R.id.navigation_blocks
        2 -> R.id.navigation_focus
        3 -> R.id.navigation_advanced
        else -> R.id.navigation_stats
    }

    private fun tabIdToPosition(tabId: Int): Int = when (tabId) {
        R.id.navigation_stats -> 0
        R.id.navigation_blocks -> 1
        R.id.navigation_focus -> 2
        R.id.navigation_advanced -> 3
        else -> 0
    }

    private inner class MainPagerAdapter(activity: AppCompatActivity) : androidx.viewpager2.adapter.FragmentStateAdapter(activity) {
        override fun getItemCount(): Int = 4

        override fun createFragment(position: Int): androidx.fragment.app.Fragment {
            return when (position) {
                0 -> StatsFragment()
                1 -> BlocksManagerFragment()
                2 -> FocusFragment()
                3 -> AdvancedFragment()
                else -> StatsFragment()
            }
        }
    }

    private fun setupFragmentNavigation(savedInstanceState: Bundle?) {
        binding.mainViewPager.adapter = MainPagerAdapter(this)
        binding.mainViewPager.offscreenPageLimit = 1

        val startTab = if (savedInstanceState == null) {
            resolveTabFromIntent(intent, R.id.navigation_stats)
        } else {
            binding.bottomNavigation.selectedItemId
        }
        val startPos = tabIdToPosition(startTab)
        binding.mainViewPager.setCurrentItem(startPos, false)
        binding.bottomNavigation.menu.findItem(startTab)?.isChecked = true
        updateToolbarTitleForTab(startTab)

        binding.mainViewPager.registerOnPageChangeCallback(object : androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                val tabId = positionToTabId(position)
                if (binding.bottomNavigation.selectedItemId != tabId) {
                    binding.bottomNavigation.menu.findItem(tabId)?.isChecked = true
                }
                updateToolbarTitleForTab(tabId)
            }
        })

        supportFragmentManager.addOnBackStackChangedListener {
            val isBackStackEmpty = supportFragmentManager.backStackEntryCount == 0
            if (isBackStackEmpty) {
                binding.navHostFragment.visibility = View.GONE
                binding.mainViewPager.visibility = View.VISIBLE
            } else {
                binding.mainViewPager.visibility = View.GONE
                binding.navHostFragment.visibility = View.VISIBLE
            }
            if (::drawerToggle.isInitialized) {
                drawerToggle.isDrawerIndicatorEnabled = isBackStackEmpty
                supportActionBar?.setDisplayHomeAsUpEnabled(!isBackStackEmpty)
                if (isBackStackEmpty) {
                    drawerToggle.syncState()
                    updateToolbarTitleForTab(positionToTabId(binding.mainViewPager.currentItem))
                } else {
                    val currentFrag = supportFragmentManager.findFragmentById(R.id.nav_host_fragment)
                    if (currentFrag is SettingsFragment) {
                        setToolbarTitle("Settings")
                    }
                }
            }
        }

        binding.bottomNavigation.setOnItemSelectedListener { item ->
            if (supportFragmentManager.backStackEntryCount > 0) {
                supportFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
            }
            val targetPos = tabIdToPosition(item.itemId)
            if (binding.mainViewPager.currentItem != targetPos) {
                binding.mainViewPager.setCurrentItem(targetPos, true)
            }
            updateToolbarTitleForTab(item.itemId)
            true
        }
    }

    fun selectTab(tabId: Int) {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
        val targetPos = tabIdToPosition(tabId)
        binding.bottomNavigation.menu.findItem(tabId)?.isChecked = true
        if (binding.mainViewPager.currentItem != targetPos) {
            binding.mainViewPager.setCurrentItem(targetPos, true)
        }
        updateToolbarTitleForTab(tabId)
    }

    fun getSelectedTabId(): Int = binding.bottomNavigation.selectedItemId

    fun setBottomNavVisible(visible: Boolean) {
        binding.bottomNavigation.visibility = if (visible) View.VISIBLE else View.GONE
        binding.mainViewPager.isUserInputEnabled = visible
    }

    fun setToolbarVisible(visible: Boolean) {
        binding.toolbar.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setToolbarTitle(title: CharSequence) {
        binding.toolbar.title = title
        supportActionBar?.title = title
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val resolvedTab = resolveTabFromIntent(intent, -1)
        if (resolvedTab != -1) {
            selectTab(resolvedTab)
        }
        handleDeepLink(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
    }
    
    override fun onResume() {
        super.onResume()
        val desiredTheme = ThemeUtils.resolveTheme(this)
        val desiredAppTheme = ThemeUtils.resolveAppTheme(this)
        if ((appliedXmlThemeResId != 0 && desiredTheme != appliedXmlThemeResId) ||
            (appliedAppTheme != null && desiredAppTheme != appliedAppTheme)
        ) {
            adaptiveViewModel.updateTheme(desiredAppTheme)
            recreate()
            return
        }
        getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
            .edit()
            .putLong("last_app_open_time", System.currentTimeMillis())
            .apply()
        if (::binding.isInitialized) {
            updateToolbarTitleForTab(binding.bottomNavigation.selectedItemId)
            val activeDrawerId = when (binding.bottomNavigation.selectedItemId) {
                R.id.navigation_advanced -> DrawerDraftCatalog.ID_ADVANCED
                else -> DrawerDraftCatalog.ID_BLOCKS
            }
            drawerUiState.value = buildDrawerUiState(selectedItemId = activeDrawerId)
        }
        syncAdaptiveProfileState()
        checkAppLock()
        // Permissions will now be handled by PermissionsBottomSheet on first launch, 
        // or user can access them through settings if needed.
        // checkPermissions() // Removed old permission check
        maybeShowPremiumReminder()
    }

    override fun onCreateOptionsMenu(menu: android.view.Menu?): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (::drawerToggle.isInitialized && drawerToggle.onOptionsItemSelected(item)) {
            return true
        }
        return when (item.itemId) {
            R.id.action_notifications -> {
                // Bell icon opens the in-app notification inbox.
                // Reminder/notification preferences live under Settings → Reminders.
                val intent = Intent(this, NotificationsActivity::class.java)
                val options = ActivityOptionsCompat.makeCustomAnimation(
                    this,
                    R.anim.fade_in,
                    R.anim.fade_out
                )
                startActivity(intent, options.toBundle())
                true
            }
            R.id.action_settings -> {
                openSettingsScreen()
                true
            }
            R.id.action_faq -> {
                showFAQDialog()
                true
            }
            R.id.action_feedback -> {
                showFeedbackDialog()
                true
            }
            R.id.action_about -> {
                showAboutDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun setupActivityLaunchers() {

        deviceCredentialLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                AmniShield.isAppUnlocked = true
            } else {
                finish()
            }
        }

        selectPinnedAppsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val selectedApps = result.data?.getStringArrayListExtra("SELECTED_APPS")
                selectedApps?.let {
                    savedPreferencesLoader.savePinned(it.toSet())
                }
            }
        }

        selectBlockedAppsLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    val selectedApps = result.data?.getStringArrayListExtra("SELECTED_APPS")
                    selectedApps?.let {
                        savedPreferencesLoader.saveBlockedApps(it.toSet())
                        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
                    }
                }
            }


        selectFocusModeUnblockedAppsLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    val selectedApps = result.data?.getStringArrayListExtra("SELECTED_APPS")
                    selectedApps?.let {
                        savedPreferencesLoader.saveFocusModeSelectedApps(selectedApps)
                        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
                    }
                }
            }

        selectOverlayAppsLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    val selectedApps = result.data?.getStringArrayListExtra("SELECTED_APPS")
                    selectedApps?.let {
                        savedPreferencesLoader.setOverlayApps(it.toSet())
                    }
                }
            }

        selectBlockedKeywords =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    val blockedKeywords = result.data?.getStringArrayListExtra("SELECTED_KEYWORDS")
                    blockedKeywords?.let {
                        savedPreferencesLoader.saveBlockedKeywords(it.toSet())
                        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_BLOCKED_KEYWORD_LIST)
                    }
                }
            }

        addCheatHoursActivity =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
                sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER)
            }

        addAutoFocusHoursActivity =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
                sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
            }
    }

    // OLD: setupClickListeners removed - UI moved to fragments
    /*
    private fun setupClickListeners() {
        // click listeners for configuration options
        binding.selectPinnedApps.setOnClickListener {
            val intent = Intent(this, SelectAppsActivity::class.java)
            intent.putStringArrayListExtra(
                "PRE_SELECTED_APPS",
                ArrayList(savedPreferencesLoader.loadPinnedApps())
            )

            selectPinnedAppsLauncher.launch(intent, options)

        }
        binding.selectBlockedApps.setOnClickListener {
            val intent = Intent(this, SelectAppsActivity::class.java)
            intent.putStringArrayListExtra(
                "PRE_SELECTED_APPS",
                ArrayList(savedPreferencesLoader.loadBlockedApps())
            )
            selectBlockedAppsLauncher.launch(intent, options)
        }
        binding.selectBlockedKeywords.setOnClickListener {
            val intent = Intent(this, ManageKeywordsActivity::class.java)
            intent.putStringArrayListExtra(
                "PRE_SAVED_KEYWORDS",
                ArrayList(savedPreferencesLoader.loadBlockedKeywords())
            )
            selectBlockedKeywords.launch(intent, options)
        }


        binding.appBlockerSelectCheatHours.setOnClickListener {
            val intent = Intent(this, TimedActionActivity::class.java)
            intent.putExtra("selected_mode", TimedActionActivity.MODE_APP_BLOCKER_CHEAT_HOURS)
            addCheatHoursActivity.launch(intent, options)
        }
        binding.btnConfigAppblockerWarning.setOnClickListener {
            TweakAppBlockerWarning(savedPreferencesLoader).show(
                supportFragmentManager,
                "tweak_app_blocker_warning"
            )
        }
        binding.btnConfigViewblockerWarning.setOnClickListener {
            TweakViewBlockerWarning(savedPreferencesLoader).show(
                supportFragmentManager,
                "tweak_view_blocker_warning"
            )
        }
        binding.btnConfigViewblockerCheatHours.setOnClickListener {
            TweakViewBlockerCheatHours(savedPreferencesLoader).show(
                supportFragmentManager,
                "tweak_view_blocker_cheat_hours"
            )
        }
        binding.btnConfigTracker.setOnClickListener{
            TweakUsageTracker(savedPreferencesLoader).show(
                supportFragmentManager,
                "tweak_usage_tracker"
            )
        }
        binding.btnUnlockAntiUninstall.setOnClickListener {
            makeRemoveAntiUninstallDialog()
        }
        binding.btnManagePreinstalledKeywords.setOnClickListener {
            TweakKeywordPack().show(supportFragmentManager, "tweak_keyword_pack")
        }
        binding.btnManageKeywordBlocker.setOnClickListener {
            TweakKeywordBlocker(savedPreferencesLoader).show(
                supportFragmentManager,
                "tweak_keyword_blocker"
            )
        }
        binding.selectAppUsageStats.setOnClickListener {
            val intent = Intent(this, FragmentActivity::class.java)
            intent.putExtra("fragment", AllAppsUsageFragment.FRAGMENT_ID)
            startActivity(intent, options.toBundle())
        }

        binding.selectReelUsageStats.setOnClickListener {
            val intent = Intent(this, UsageMetricsActivity::class.java)
            startActivity(intent, options.toBundle())
        }
        binding.btnSelectAppsToShowOverlay.setOnClickListener {
            val intent = Intent(this, SelectAppsActivity::class.java)
            intent.putStringArrayListExtra(
                "PRE_SELECTED_APPS",
                ArrayList(savedPreferencesLoader.getOverlayApps())
            )
            selectOverlayAppsLauncher.launch(intent, options)
        }
        binding.selectFocusBlockedApps.setOnClickListener {
            val intent = Intent(this, SelectAppsActivity::class.java)
            intent.putStringArrayListExtra(
                "PRE_SELECTED_APPS",
                ArrayList(savedPreferencesLoader.getFocusModeSelectedApps())
            )
            selectFocusModeUnblockedAppsLauncher.launch(intent, options)
        }
        binding.autoFocus.setOnClickListener {
            val intent = Intent(this, TimedActionActivity::class.java)
            intent.putExtra("selected_mode", TimedActionActivity.MODE_AUTO_FOCUS)
            addAutoFocusHoursActivity.launch(intent, options)
        }


        binding.startFocusMode.setOnClickListener {

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ActivityCompat.checkSelfPermission(
                        this, Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS,options)
                    return@setOnClickListener
                }
            }


            createFocusModeShortcut()

            StartFocusMode(savedPreferencesLoader, onPositiveButtonPressed = {
                binding.selectFocusBlockedApps.isEnabled = false
                binding.startFocusMode.isEnabled = false

            }).show(
                supportFragmentManager,
                "start_focus_mode"
            )

        }

        // listeners for turn on/ off buttons
        binding.antiUninstallCardChip.setOnClickListener {
            if (!isDeviceAdminOn) {
                makeDeviceAdminPermissionDialog()
            } else {
                if (binding.antiUninstallWarning.visibility == View.GONE) {
                    val intent = Intent(this, FragmentActivity::class.java)
                    intent.putExtra("fragment", ChooseModeFragment.FRAGMENT_ID)
                    startActivity(intent, options.toBundle())
                } else {
                    makeAccessibilityInfoDialog(
                        "AmniShield",
                        AmniShieldAccessibilityService::class.java
                    )
                }
            }
        }

        // Monochrome feature removed - Shizuku dependency removed

        binding.keywordBlockerStatusChip.setOnClickListener {
            makeAccessibilityInfoDialog("Keyword Blocker", KeywordBlockerService::class.java)
        }
        binding.focusModeStatusChip.setOnClickListener {
            makeAccessibilityInfoDialog("App Blocker", AppBlockerService::class.java)
        }
        binding.appBlockerStatusChip.setOnClickListener {
            makeAccessibilityInfoDialog("App Blocker", AppBlockerService::class.java)
        }
        binding.viewBlockerStatusChip.setOnClickListener {
            makeAccessibilityInfoDialog("View Blocker", ViewBlockerService::class.java)
        }
        binding.usageTrackerStatusChip.setOnClickListener {
            if (!isDisplayOverOtherAppsOn) {
                makeDrawOverOtherAppsDialog()
            } else {
                makeAccessibilityInfoDialog("Usage Tracker", UsageTrackingService::class.java)
            }
        }

        // socials click listeners
        binding.btnDiscord.setOnClickListener {
            openUrl("https://discord.gg/zXz7pGVJY")
        }

        binding.btnTelegram.setOnClickListener {
            openUrl("https://t.me/amnishield")
        }
        binding.btnGithub.setOnClickListener {
            openUrl(Constants.AMNISHIELD_WEBSITE_URL)
        }
        binding.btnInstagram.setOnClickListener {
            openUrl("https://www.instagram.com/alhaqinitiative")
        }
        binding.btnDonate.setOnClickListener {
            openUrl("https://alhaq.uk/support.html")
        }

        binding.btnCredits.setOnClickListener {
            openUrl(Constants.PRIVACY_POLICY_URL)
        }
        binding.btnBackup.setOnClickListener {
            showBackupRestoreDialog()
        }
        binding.helpReelBlocker.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.about_view_blocker))
                .setMessage(getString(R.string.this_option_has_the_ability_to_block_youtube_shorts_and_instagram_reels_while_allowing_access_to_other_app_features))
                .setPositiveButton(getString(R.string.ok), null)
                .show()
        }
        binding.btnShareErrors.setOnClickListener {
            shareCrashLog(this)
        }

        // Card click listeners - make feature cards expandable/collapsible
        binding.focusModeCard.setOnClickListener {
            // Toggle visibility of focus mode configuration buttons
            val buttonsVisible = binding.selectFocusBlockedApps.visibility == View.VISIBLE
            binding.selectFocusBlockedApps.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.autoFocus.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.startFocusMode.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
        }

        binding.appBlockerCard.setOnClickListener {
            // Toggle visibility of app blocker configuration buttons
            val buttonsVisible = binding.selectBlockedApps.visibility == View.VISIBLE
            binding.selectBlockedApps.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.appBlockerSelectCheatHours.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.btnConfigAppblockerWarning.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
        }

        binding.viewBlockerCard.setOnClickListener {
            // Toggle visibility of view blocker configuration buttons
            val buttonsVisible = binding.btnConfigViewblockerWarning.visibility == View.VISIBLE
            binding.btnConfigViewblockerWarning.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.btnConfigViewblockerCheatHours.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
        }

        binding.keywordBlockerCard.setOnClickListener {
            // Toggle visibility of keyword blocker configuration buttons
            val buttonsVisible = binding.selectBlockedKeywords.visibility == View.VISIBLE
            binding.selectBlockedKeywords.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.btnManagePreinstalledKeywords.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
            binding.btnManageKeywordBlocker.visibility = if (buttonsVisible) View.GONE else View.VISIBLE
        }

        binding.usageTrackerCard.setOnClickListener {
            // Navigate to AllAppsUsageFragment which shows usage stats with diagram
            val intent = Intent(this, FragmentActivity::class.java)
            intent.putExtra("fragment", "all_app_usage")
            val options = ActivityOptionsCompat.makeCustomAnimation(
                this,
                R.anim.fade_in,
                R.anim.fade_out
            )
            startActivity(intent, options.toBundle())
        }

        binding.antiUninstallCard.setOnClickListener {
            // Show/hide anti-uninstall unlock button
            val buttonVisible = binding.btnUnlockAntiUninstall.visibility == View.VISIBLE
            binding.btnUnlockAntiUninstall.visibility = if (buttonVisible) View.GONE else View.VISIBLE
        }
    }
    */ // END setupClickListeners - commented out

    private fun openUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        try {
            startActivity(intent, options.toBundle())
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No application found to open the link", Toast.LENGTH_SHORT).show()
        }
    }

//    private fun checkPermissions() { // Removed old permission check
//        isDisplayOverOtherAppsOn = Settings.canDrawOverlays(this)
//        lifecycleScope.launch {
//            withContext(Dispatchers.IO) {
//                isGeneralSettingsOn = isAccessibilityServiceEnabled(AmniShieldAccessibilityService::class.java)
//            }
//
//            val devicePolicyManager =
//                getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
//            val componentName = ComponentName(applicationContext, AdminReceiver::class.java)
//            isDeviceAdminOn = devicePolicyManager.isAdminActive(componentName)
//
//            val antiUninstallInfo = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE)
//            isAntiUninstallOn = antiUninstallInfo.getBoolean("is_anti_uninstall_on", false)
//
//            withContext(Dispatchers.Main) {
//                notifyHomeFragment()
//            }
//        }
//    }




    // setupShizukuFeatures removed - Shizuku dependency removed

    private fun showDonationDialog() {
        val sharedPreferences = getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        val firstDate = sharedPreferences.getString("first_date", null)
        if (firstDate == null) {
            // Store the current date as a string representation
            val currentDateString = LocalDate.now().toString()
            sharedPreferences.edit().putString("first_date", currentDateString).apply()
        }

        if (!(sharedPreferences.getBoolean("is_donation_alerted", false))) {
            // Parse the stored date string back to LocalDate
            val storedFirstDate = firstDate?.let { LocalDate.parse(it) } ?: LocalDate.now()
            val daysPassed = ChronoUnit.DAYS.between(storedFirstDate, LocalDate.now())

            if (daysPassed > 5L) {
                sharedPreferences.edit().putBoolean("is_donation_alerted", true).apply()
                val donationHtml = if (BuildConfig.IS_PLAYSTORE) {
                    """
                        Thank you for using AmniShield!<br/><br/>
                        My name is Habibur Rahman, founder of <a href="${Constants.ALHAQ_STUDIO_URL}"><b>Al-Haq Studio</b></a>. I'm dedicated to building open-source digital wellbeing tools to help maintain a healthy, balanced digital lifestyle.<br/><br/>
                        AmniShield is <b>100% open-source, free, and ad-free</b>. If you find it beneficial, you can support our mission:<br/>
                        • <a href="${Constants.GITHUB_REPO_URL}"><b>Star our repository on GitHub</b></a><br/>
                        • Share AmniShield with friends and community<br/>
                        • Join our community on Telegram or Discord<br/>
                        • Upgrade to the Supporter Pass in App Settings<br/><br/>
                        Website: <a href="${Constants.AMNISHIELD_WEBSITE_URL}"><b>amnishield.com</b></a><br/>
                        GitHub: <a href="${Constants.GITHUB_REPO_URL}"><b>github.com/alhaq-studio/amnishield-android</b></a><br/><br/>
                        Your support helps keep AmniShield accessible for everyone worldwide. JazakAllahu Khairan!
                    """.trimIndent()
                } else {
                    """
                        Thank you for using AmniShield!<br/><br/>
                        My name is Habibur Rahman, founder of <a href="${Constants.ALHAQ_STUDIO_URL}"><b>Al-Haq Studio</b></a>. I'm a student dedicated to building open-source digital wellbeing tools to help maintain a healthy, balanced digital lifestyle.<br/><br/>
                        AmniShield is <b>100% open-source, free, and ad-free</b>. If you find it beneficial, please consider supporting ongoing development:<br/>
                        • <a href="${Constants.ALHAQ_INITIATIVE_DONATE_URL}"><b>Al-Haq Central Funding Hub</b></a><br/>
                        • <a href="${Constants.GITHUB_SPONSORS_INITIATIVE_URL}"><b>GitHub Sponsors (Initiative)</b></a><br/>
                        • <a href="${Constants.GITHUB_SPONSORS_PERSONAL_URL}"><b>GitHub Sponsors (Developer)</b></a><br/>
                        • <a href="${Constants.KOFI_URL}"><b>Ko-fi</b></a> • <a href="${Constants.BUY_ME_A_COFFEE_URL}"><b>Buy Me a Coffee</b></a> • <a href="${Constants.PATREON_URL}"><b>Patreon</b></a><br/>
                        • <a href="${Constants.GITHUB_REPO_URL}"><b>Star us on GitHub</b></a><br/><br/>
                        Website: <a href="${Constants.AMNISHIELD_WEBSITE_URL}"><b>amnishield.com</b></a><br/>
                        GitHub: <a href="${Constants.GITHUB_REPO_URL}"><b>github.com/alhaq-studio/amnishield-android</b></a><br/><br/>
                        Your support helps keep AmniShield free and accessible for everyone worldwide. JazakAllahu Khairan!
                    """.trimIndent()
                }

                val donationMsgView = android.widget.TextView(this).apply {
                    text = androidx.core.text.HtmlCompat.fromHtml(donationHtml, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)
                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                    setPadding(64, 32, 64, 24)
                    textSize = 14f
                    setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.WHITE))
                    setLinkTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, android.graphics.Color.parseColor("#7C4DFF")))
                }

                val donationContainer = androidx.core.widget.NestedScrollView(this).apply {
                    addView(donationMsgView)
                }

                MaterialAlertDialogBuilder(this)
                    .setTitle("Support AmniShield Development")
                    .setView(donationContainer)
                    .setNegativeButton(R.string.close) { dialog, _ ->
                        dialog.dismiss()
                    }
                    .setPositiveButton("Support Options") { dialog, _ ->
                        showSupportOptionsDialog()
                        dialog.dismiss()
                    }
                    .setNeutralButton("Visit Website") { _, _ ->
                        openUrl(Constants.AMNISHIELD_WEBSITE_URL)
                    }
                    .setCancelable(false)
                    .show()
            }
        }
    }
    
    fun showSupportOptionsDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_support_hub, null)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.support_dialog_title)
            .setView(dialogView)
            .setNegativeButton(R.string.close, null)
            .create()

        if (BuildConfig.IS_PLAYSTORE) {
            dialogView.findViewById<View>(R.id.card_initiative_hub)?.visibility = View.GONE
            dialogView.findViewById<View>(R.id.card_sponsors_initiative)?.visibility = View.GONE
            dialogView.findViewById<View>(R.id.card_sponsors_developer)?.visibility = View.GONE
            dialogView.findViewById<View>(R.id.card_kofi)?.visibility = View.GONE
            dialogView.findViewById<View>(R.id.card_buymeacoffee)?.visibility = View.GONE
            dialogView.findViewById<View>(R.id.card_patreon)?.visibility = View.GONE
            dialogView.findViewById<android.widget.TextView>(R.id.tv_support_intro)?.text = "AmniShield is built and maintained as a public good by Al-Haq Studio under the Al-Haq Initiative. 100% free core, zero tracking, no ads. You can support our work by starring us on GitHub or getting a Supporter Pass:"
        }

        dialogView.findViewById<View>(R.id.card_initiative_hub)?.setOnClickListener {
            openUrl(Constants.ALHAQ_INITIATIVE_DONATE_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_sponsors_initiative)?.setOnClickListener {
            openUrl(Constants.GITHUB_SPONSORS_INITIATIVE_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_sponsors_developer)?.setOnClickListener {
            openUrl(Constants.GITHUB_SPONSORS_PERSONAL_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_kofi)?.setOnClickListener {
            openUrl(Constants.KOFI_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_buymeacoffee)?.setOnClickListener {
            openUrl(Constants.BUY_ME_A_COFFEE_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_patreon)?.setOnClickListener {
            openUrl(Constants.PATREON_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_studio_site)?.setOnClickListener {
            openUrl(Constants.ALHAQ_STUDIO_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_amnishield_website)?.setOnClickListener {
            openUrl(Constants.AMNISHIELD_WEBSITE_URL)
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.card_pro_pass)?.setOnClickListener {
            val intent = Intent(this, FragmentActivity::class.java).apply {
                putExtra("feature_type", "premium_features")
            }
            startActivity(intent)
            dialog.dismiss()
        }

        dialog.show()
    }
    
    private fun isFirstLaunchComplete(): Boolean {
        val sharedPreferences = getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        return sharedPreferences.getBoolean("isFirstLaunchComplete", false)
    }

    private fun setFirstLaunchComplete(complete: Boolean) {
        val sharedPreferences = getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        sharedPreferences.edit().putBoolean("isFirstLaunchComplete", complete).apply()
    }

    fun shareCrashLog(context: Context) {
        try {
            val crashLogger = com.alhaq.amnishield.CrashLogger.getInstance(context)
            val exportFile = crashLogger.getExportLogFile()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                exportFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "AmniShield Diagnostic Logs")
                putExtra(Intent.EXTRA_TEXT, "Attached are the AmniShield diagnostic system & crash logs.")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("Diagnostic Logs", uri)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Diagnostic Logs"))
        } catch (e: Exception) {
            Toast.makeText(context, "Failed to share logs: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    private fun sendRefreshRequest(action: String) {
        val intent = Intent(action).setPackage(packageName)
        sendBroadcast(intent)
    }



    private fun createFocusModeShortcut() {

        val sp = getSharedPreferences("shortcuts",Context.MODE_PRIVATE)
        if(sp.getBoolean("focus_mode",false)){
            return
        }
        val intent = Intent(this, ShortcutActivity::class.java).apply {
            action = Intent.ACTION_CREATE_SHORTCUT
        }
        val shortcutInfo = ShortcutInfoCompat.Builder(this, "amnishield_focus_mode")
            .setShortLabel(getString(R.string.focus_mode))
            .setLongLabel(getString(R.string.focus_mode))
            .setIntent(intent)
            .setIcon(IconCompat.createWithResource(this, R.drawable.ic_focus_mode))
            .build()


        val supported = ShortcutManagerCompat.isRequestPinShortcutSupported(this)
        val dynamicShortcuts = ShortcutManagerCompat.getDynamicShortcuts(this)

        if(supported){
            if(dynamicShortcuts.contains(shortcutInfo)){
                return
            }
        }
        MaterialAlertDialogBuilder(this).apply {
            setTitle("Add Focus Mode to Home Screen")
            setMessage("Would you like to add Focus Mode to your home screen for quick access?")
            setPositiveButton("Ok") { dialog, _ ->
                sp.edit().putBoolean("focus_mode",true).apply()
                val pinnedShortcutCallbackIntent = Intent("example.intent.action.SHORTCUT_CREATED")

                val successCallback = PendingIntent.getBroadcast(
                    this@MainActivity,
                    1000,
                    pinnedShortcutCallbackIntent,
                    FLAG_IMMUTABLE
                )

                ShortcutManagerCompat.requestPinShortcut(
                    this@MainActivity,
                    shortcutInfo,
                    successCallback.intentSender
                )

            }
            setNegativeButton("Cancel", { _,_ ->
                sp.edit().putBoolean("focus_mode",false).apply()
            })
            show()
        }

    }

    @SuppressLint("ApplySharedPref")
    private fun makeRemoveAntiUninstallDialog() {
        val antiUninstallInfo = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE)
        val mode = antiUninstallInfo.getInt("mode", -1)
        when (mode) {

            Constants.ANTI_UNINSTALL_TIMED_MODE -> {
                val unlockAtMillis = antiUninstallInfo.getLong("unlock_at_millis", 0L)
                val targetUnlockMillis = if (unlockAtMillis > 0L) {
                    unlockAtMillis
                } else {
                    val dateString = antiUninstallInfo.getString("date", null)
                    if (dateString != null) {
                        try {
                            val parts = dateString.split("/")
                            val cal = Calendar.getInstance().apply {
                                set(parts[2].toInt(), parts[0].toInt() - 1, parts[1].toInt(), 23, 59, 59)
                                set(Calendar.MILLISECOND, 999)
                            }
                            cal.timeInMillis
                        } catch (e: Exception) {
                            0L
                        }
                    } else {
                        0L
                    }
                }

                val remainingMillis = targetUnlockMillis - System.currentTimeMillis()
                if (targetUnlockMillis > 0L && remainingMillis <= 0L) {
                    Snackbar.make(
                        binding.root,
                        getString(R.string.anti_uninstall_removed),
                        Snackbar.LENGTH_SHORT
                    ).show()
                    antiUninstallInfo.edit()
                        .putBoolean("is_anti_uninstall_on", false)
                        .remove("unlock_at_millis")
                        .remove("date")
                        .commit()
                    sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL)
                } else {
                    val daysDiff = if (remainingMillis > 0L) {
                        kotlin.math.ceil(remainingMillis / (1000.0 * 60.0 * 60.0 * 24.0)).toInt().coerceAtLeast(1)
                    } else {
                        1
                    }

                    MaterialAlertDialogBuilder(this)
                        .setTitle(getString(R.string.failed))
                        .setMessage(getString(R.string.remaining_time_anti_uninstall, daysDiff))
                        .setPositiveButton("Ok", null)
                        .show()
                }
            }

            Constants.ANTI_UNINSTALL_PASSWORD_MODE -> {
                val dialogRemoveAntiUninstall =
                    DialogRemoveAntiUninstallBinding.inflate(layoutInflater)
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.remove_anti_uninstall))
                    .setView(dialogRemoveAntiUninstall.root)
                    .setPositiveButton(R.string.remove) { _, _ ->
                        val entered = dialogRemoveAntiUninstall.password.text.toString()
                        val stored = antiUninstallInfo.getString("password", null)
                        if (com.alhaq.amnishield.utils.PasswordHasher.verify(entered, stored)) {
                            // Upgrade legacy plaintext on the way out (defense in depth: even
                            // though we are removing protection, leave no plaintext behind).
                            if (com.alhaq.amnishield.utils.PasswordHasher.isPlainText(stored)) {
                                antiUninstallInfo.edit()
                                    .putString(
                                        "password",
                                        com.alhaq.amnishield.utils.PasswordHasher.hash(entered)
                                    )
                                    .apply()
                            }
                            antiUninstallInfo.edit().putBoolean("is_anti_uninstall_on", false)
                                .commit()
                            sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL)

                            Snackbar.make(
                                binding.root,
                                "Anti Uninstall removed",
                                Snackbar.LENGTH_SHORT
                            ).show()
                        } else {
                            Snackbar.make(
                                binding.root,
                                getString(R.string.incorrect_password_please_try_again),
                                Snackbar.LENGTH_SHORT
                            )
                                .setAction(getString(R.string.retry)) {
                                    makeRemoveAntiUninstallDialog()
                                }
                                .show()
                        }
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        }

    }

    data class WarningData(
        val message: String = "You can setup a custom message to appear here!",
        val timeInterval: Int = 120000, // default cooldown period
        val isDynamicIntervalSettingAllowed: Boolean = false,
        val isProceedDisabled: Boolean = false,
        val isWarningDialogHidden: Boolean = false, // perform back/home action directly without showing warning screen
        val proceedDelayInSecs: Int = 15
    )

    private fun showAboutDialog() {
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "Unknown"
        }
        val aboutHtml = """
            <b>AmniShield v$versionName</b><br/><br/>
            A comprehensive digital wellbeing app designed to help you maintain focus, develop healthy digital habits, and protect yourself from distracting content.<br/><br/>
            <b>Free Core Features:</b><br/>
            • App Blocker - Block apps with schedules &amp; custom controls<br/>
            • Reel Blocker - Limit endless scrolling on Reels, Shorts, and TikTok<br/>
            • Keyword &amp; Website Blocker - Block inappropriate content &amp; sites<br/>
            • Focus Mode - Time-boxed app restrictions with timer<br/>
            • Launch Limits - Restrict daily app launch frequencies<br/>
            • Notifications &amp; Statistics - Activity reports &amp; productivity trends<br/><br/>
            <b>Pro Security:</b><br/>
            • Anti-Uninstall Protection - Device Admin protection<br/>
            • 4-Digit Security PIN &amp; App Lock - Master PIN lock for settings<br/>
            • Bypass PIN Lock - Require PIN to edit active blocks<br/><br/>
            <b>Privacy First:</b> 100% local processing, zero tracking<br/><br/>
            <b>Website:</b> <a href="${Constants.AMNISHIELD_WEBSITE_URL}">amnishield.com</a><br/>
            <b>Source Code:</b> <a href="${Constants.GITHUB_REPO_URL}">github.com/alhaq-studio/amnishield-android</a><br/>
            <a href="${Constants.GITHUB_REPO_URL}">Star us on GitHub to show your support!</a><br/><br/>
            <b>Community:</b><br/>
            • <a href="${Constants.TELEGRAM_URL}">Telegram: t.me/amnishield</a><br/>
            • <a href="${Constants.DISCORD_URL}">Discord: discord.gg/zXz7pGVJY</a><br/><br/>
            ${if (BuildConfig.IS_PLAYSTORE) """
            <b>Supporter Pass:</b><br/>
            • Upgrade in Settings to support open source development<br/><br/>
            """.trimIndent() else """
            <b>Support Development:</b><br/>
            • <a href="${Constants.ALHAQ_INITIATIVE_DONATE_URL}">Al-Haq Central Funding Hub</a><br/>
            • <a href="${Constants.GITHUB_SPONSORS_INITIATIVE_URL}">GitHub Sponsors (Initiative)</a><br/>
            • <a href="${Constants.GITHUB_SPONSORS_PERSONAL_URL}">GitHub Sponsors (Developer)</a><br/>
            • <a href="${Constants.KOFI_URL}">Ko-fi</a> • <a href="${Constants.BUY_ME_A_COFFEE_URL}">Buy Me a Coffee</a> • <a href="${Constants.PATREON_URL}">Patreon</a><br/><br/>
            """.trimIndent()}
            Built under: <a href="${Constants.ALHAQ_STUDIO_URL}">Al-Haq Studio</a><br/>
            Free Access Program: <a href="${Constants.ALHAQ_INITIATIVE_URL}">Al-Haq Initiative</a><br/>
            <b>100% Open Source • No Ads • No Tracking • Privacy First</b>
        """.trimIndent()

        val messageView = android.widget.TextView(this).apply {
            text = androidx.core.text.HtmlCompat.fromHtml(aboutHtml, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
            setPadding(64, 32, 64, 24)
            textSize = 14f
            setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.WHITE))
            setLinkTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, android.graphics.Color.parseColor("#7C4DFF")))
        }

        val scrollContainer = androidx.core.widget.NestedScrollView(this).apply {
            addView(messageView)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.about))
            .setView(scrollContainer)
            .setPositiveButton("Support Hub") { _, _ ->
                showSupportOptionsDialog()
            }
            .setNeutralButton("GitHub") { _, _ ->
                openUrl(Constants.GITHUB_REPO_URL)
            }
            .setNegativeButton(getString(R.string.close), null)
            .show()
    }

    private fun setupNavigationDrawer() {
        drawerLayout.drawerElevation = 0f
        drawerLayout.setScrimColor(android.graphics.Color.argb(96, 0, 0, 0))

        drawerToggle = ActionBarDrawerToggle(
            this,
            drawerLayout,
            binding.toolbar,
            R.string.navigation_drawer_open,
            R.string.navigation_drawer_close
        )
        drawerToggle.setToolbarNavigationClickListener {
            if (supportFragmentManager.backStackEntryCount > 0) {
                supportFragmentManager.popBackStack()
            }
        }
        drawerLayout.addDrawerListener(drawerToggle)
        drawerToggle.syncState()
        drawerToggle.drawerArrowDrawable.color =
            com.google.android.material.color.MaterialColors.getColor(
                binding.toolbar,
                com.google.android.material.R.attr.colorOnSurface
            )

        val account = if (::googleSignInHelper.isInitialized) {
            runCatching { googleSignInHelper.getLastSignedInAccount() }.getOrNull()
        } else null
        updateNavigationHeader(account)

        adaptiveViewModel.updateTheme(ThemeUtils.resolveAppTheme(this))
        binding.navComposeDrawer.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.navComposeDrawer.setContent {
            val adaptiveState by adaptiveViewModel.state.collectAsState()
            val currentDrawerState by drawerUiState
            val resolvedDrawerTheme = if (adaptiveState.currentTheme == AppTheme.SYSTEM_DEFAULT) {
                ThemeUtils.resolveAppTheme(this@MainActivity)
            } else {
                adaptiveState.currentTheme
            }
            AmniShieldTheme(appTheme = resolvedDrawerTheme) {
                AmniShieldFloatingDrawerSheet(
                    uiState = currentDrawerState,
                    onSelectDestination = { destId ->
                        handleDrawerDestination(destId)
                    },
                    onAuthActionClick = {
                        drawerLayout.closeDrawer(GravityCompat.START)
                        if (currentDrawerState.isSignedIn) {
                            signOut()
                        } else {
                            signInWithGoogle()
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
                )
            }
        }
    }

    private fun handleDrawerDestination(destId: String) {
        when (destId) {
            DrawerDraftCatalog.ID_PROFILE -> openProfileScreen()
            DrawerDraftCatalog.ID_SUPPORTER_PASS -> openPremiumScreen()
            DrawerDraftCatalog.ID_BLOCKS -> selectTab(R.id.navigation_blocks)
            DrawerDraftCatalog.ID_ROADMAP -> {
                val intent = Intent(this, FragmentActivity::class.java).apply {
                    putExtra("feature_type", "roadmap")
                }
                startActivity(intent)
            }
            DrawerDraftCatalog.ID_SUPPORT -> showSupportOptionsDialog()
            DrawerDraftCatalog.ID_ADVANCED -> selectTab(R.id.navigation_advanced)
            DrawerDraftCatalog.ID_SETTINGS -> openSettingsScreen()
            DrawerDraftCatalog.ID_WEBSITE -> openUrl(Constants.AMNISHIELD_WEBSITE_URL)
            DrawerDraftCatalog.ID_GITHUB, DrawerDraftCatalog.ID_STAR -> openUrl(Constants.GITHUB_REPO_URL)
            DrawerDraftCatalog.ID_FEEDBACK -> showFeedbackDialog()
            DrawerDraftCatalog.ID_OTHER_PROJECTS -> openUrl(Constants.ALHAQ_STUDIO_URL)
        }
        if (::drawerLayout.isInitialized) {
            drawerLayout.closeDrawer(GravityCompat.START)
        }
    }

    private fun buildDrawerUiState(
        account: AmniShieldAccount? = null,
        selectedItemId: String = drawerUiState.value.selectedItemId
    ): DrawerDraftUiState {
        val resolvedAccount = account ?: if (::googleSignInHelper.isInitialized) {
            runCatching { googleSignInHelper.getLastSignedInAccount() }.getOrNull()
        } else null
        val savedName = savedPreferencesLoader.getProfileName()
        val savedEmail = savedPreferencesLoader.getProfileEmail()
        val displayName = savedName.ifBlank {
            resolvedAccount?.displayName
                ?: resolvedAccount?.email?.substringBefore("@")
                ?: getString(R.string.guest_user)
        }
        val email = savedEmail.ifBlank {
            resolvedAccount?.email ?: getString(R.string.not_signed_in)
        }
        val keyStore = runCatching { com.alhaq.amnishield.data.sync.SecureKeyStore(applicationContext) }.getOrNull()
        val hasCloudSession = keyStore != null &&
            (!keyStore.accessToken.isNullOrBlank() || !keyStore.refreshToken.isNullOrBlank())
        val isSignedIn = isGoogleSignedInState.value || resolvedAccount != null || hasCloudSession
        val activeShields = runCatching {
            savedPreferencesLoader.loadAlwaysOnShieldsConfig().activeShieldTypes().size
        }.getOrDefault(0)
        val isProtectionActive = runCatching {
            PermissionsManager(this).isAccessibilityServiceEnabled()
        }.getOrDefault(false)

        return DrawerDraftUiState(
            userName = displayName,
            userEmail = email,
            isSignedIn = isSignedIn,
            isPremium = premiumManager.isPremium(),
            isFounder = premiumManager.isFounderPassActive(),
            isProtectionActive = isProtectionActive,
            activeShieldsCount = activeShields,
            isCloudConnected = !savedPreferencesLoader.isStandaloneMode(),
            isVaultUnlocked = !keyStore?.dekB64.isNullOrBlank(),
            selectedItemId = selectedItemId,
            appVersion = BuildConfig.VERSION_NAME
        )
    }

    private fun openSettingsScreen() {
        val loader = savedPreferencesLoader
        val pinEnabled = loader.isPinSecurityEnabled()
        val pinCode = loader.getPinCode()

        val needsPin = pinEnabled && pinCode.isNotEmpty() && !AmniShield.isBypassSessionActive()

        if (needsPin) {
            showBypassPinDialog(pinCode, onCancel = {
                selectTab(R.id.navigation_stats)
            }) {
                binding.mainViewPager.visibility = View.GONE
                binding.navHostFragment.visibility = View.VISIBLE
                supportFragmentManager.beginTransaction()
                    .setCustomAnimations(R.anim.fade_in, R.anim.fade_out, R.anim.fade_in, R.anim.fade_out)
                    .replace(R.id.nav_host_fragment, SettingsFragment())
                    .addToBackStack("settings")
                    .commit()
                setToolbarTitle("Settings")
            }
        } else {
            binding.mainViewPager.visibility = View.GONE
            binding.navHostFragment.visibility = View.VISIBLE
            supportFragmentManager.beginTransaction()
                .setCustomAnimations(R.anim.fade_in, R.anim.fade_out, R.anim.fade_in, R.anim.fade_out)
                .replace(R.id.nav_host_fragment, SettingsFragment())
                .addToBackStack("settings")
                .commit()
            setToolbarTitle("Settings")
        }
    }

    private fun showBypassPinDialog(correctPinCode: String, onCancel: () -> Unit, onSuccess: () -> Unit) {
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        
        dialog.window?.let { window ->
            window.decorView.setViewTreeLifecycleOwner(this)
            window.decorView.setViewTreeViewModelStoreOwner(this)
            window.decorView.setViewTreeSavedStateRegistryOwner(this)
        }

        val composeView = androidx.compose.ui.platform.ComposeView(this).apply {
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AmniShieldTheme(appTheme = ThemeUtils.resolveAppTheme(this@MainActivity)) {
                    com.alhaq.amnishield.ui.components.PinPromptContent(
                        correctPin = correctPinCode,
                        title = "Settings Locked",
                        subtitle = "Enter your 4-digit PIN to modify blocker settings",
                        allowForgotPin = true,
                        onDismiss = {
                            dialog.dismiss()
                            onCancel()
                        },
                        onPinSuccess = {
                            AmniShield.unlockBypassSession()
                            dialog.dismiss()
                            onSuccess()
                        },
                        onPinResetCompleted = {
                            AmniShield.unlockBypassSession()
                            dialog.dismiss()
                            onSuccess()
                        }
                    )
                }
            }
        }
        
        dialog.setContentView(composeView)
        dialog.setCancelable(false)
        dialog.show()
    }
    
    private fun updateNavigationHeader(account: AmniShieldAccount?) {
        drawerUiState.value = buildDrawerUiState(account = account)
    }

    /**
     * Automatically restore premium purchases on app start.
     * This ensures premium status persists across:
     * - App restarts
     * - Device reboots  
     * - App reinstalls
     * - Device changes
     * Works for both real purchases and test purchases (License Test accounts)
     */
    private fun restorePremiumPurchases() {
        val billingWrapper = BillingClientWrapper(this)
        billingWrapper.startConnection {
            billingWrapper.queryPurchases { purchases: List<String> ->
                // Check Founder Pass pre-registration reward first
                if (purchases.contains(com.alhaq.amnishield.premium.PremiumProducts.PRODUCT_FOUNDER_PASS)) {
                    savedPreferencesLoader.setFounderEligible(true)
                    if (!savedPreferencesLoader.isFounderPassClaimed()) {
                        runOnUiThread {
                            showFounderClaimDialog(billingWrapper)
                        }
                    }
                }

                // If not currently premium, restore regular subscriptions or lifetime pass
                if (!premiumManager.isPremium()) {
                    val regularPurchases = purchases.filter { it != com.alhaq.amnishield.premium.PremiumProducts.PRODUCT_FOUNDER_PASS }
                    if (regularPurchases.isNotEmpty()) {
                        // User has active purchases - restore premium status
                        premiumManager.updatePremiumStatus(true)
                        android.util.Log.d("MainActivity", "Premium status restored from purchases")
                    }
                }
            }
        }
    }

    private fun showFounderClaimDialog(billingWrapper: BillingClientWrapper? = null) {
        if (isFinishing || isDestroyed) return
        if (savedPreferencesLoader.isFounderPassClaimed()) return

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val composeView = androidx.compose.ui.platform.ComposeView(this).apply {
            setContent {
                val activeTheme = com.alhaq.amnishield.utils.ThemeUtils.resolveAppTheme(this@MainActivity)
                com.alhaq.amnishield.ui.theme.AmniShieldTheme(appTheme = activeTheme) {
                    com.alhaq.amnishield.ui.components.FounderClaimBottomSheet(
                        onConfirm = { handle, optIn ->
                            savedPreferencesLoader.grantFounderPass(
                                supporterName = handle,
                                optInPublic = optIn,
                                durationDays = 90
                            )
                            billingWrapper?.acknowledgeFounderPass { success ->
                                android.util.Log.d("MainActivity", "Founder pass acknowledged: $success")
                            }
                            dialog.dismiss()
                            recreate()
                        },
                        onDismiss = {
                            dialog.dismiss()
                        }
                    )
                }
            }
        }
        dialog.setContentView(composeView)
        dialog.show()
    }

    private fun maybeShowPremiumReminder() {
        if (!premiumManager.isPremium() && premiumManager.shouldShowReminder()) {
            premiumManager.markReminderShown()
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.premium_reminder_title))
                .setMessage(getString(R.string.premium_reminder_message))
                .setPositiveButton(R.string.premium_view_plans) { _, _ ->
                    openPremiumScreen()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun openPremiumScreen() {
        val intent = Intent(this, FragmentActivity::class.java).apply {
            putExtra("feature_type", "premium_features")
        }
        startActivity(intent)
    }

    private fun signInWithGoogle() {
        val signInIntent = googleSignInHelper.getSignInIntent()
        googleSignInLauncher.launch(signInIntent)
    }
    
    private fun runWithGlobalAntiBypass(
        actionTitle: String,
        actionSubtitle: String,
        explicitChallenges: List<BypassProtectionChallenge>? = null,
        onAllowed: () -> Unit
    ) {
        lifecycleScope.launch {
            val challenges = explicitChallenges ?: withContext(Dispatchers.IO) {
                AccountEmailLinkPolicy.resolveGlobalSyncChallenges(this@MainActivity)
            }
            if (challenges.isEmpty()) {
                onAllowed()
                return@launch
            }
            val dialog = android.app.Dialog(this@MainActivity, android.R.style.Theme_Translucent_NoTitleBar)
            dialog.window?.let { window ->
                window.decorView.setViewTreeLifecycleOwner(this@MainActivity)
                window.decorView.setViewTreeViewModelStoreOwner(this@MainActivity)
                window.decorView.setViewTreeSavedStateRegistryOwner(this@MainActivity)
            }
            val composeView = androidx.compose.ui.platform.ComposeView(this@MainActivity).apply {
                setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    AmniShieldTheme(appTheme = ThemeUtils.resolveAppTheme(this@MainActivity)) {
                        RestoreBypassChallengeDialog(
                            challenges = challenges,
                            actionTitle = actionTitle,
                            actionSubtitle = actionSubtitle,
                            onDismiss = { dialog.dismiss() },
                            onAllChallengesPassed = {
                                dialog.dismiss()
                                onAllowed()
                            }
                        )
                    }
                }
            }
            dialog.setContentView(composeView)
            dialog.show()
        }
    }

    private fun signOut() {
        runWithGlobalAntiBypass(
            actionTitle = "Verify Before Signing Out",
            actionSubtitle = "Verify your active bypass protections before signing out of your cloud account."
        ) {
            confirmAndPerformSignOut()
        }
    }

    private fun confirmAndPerformSignOut() {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.sign_out))
            .setMessage(getString(R.string.sign_out_confirmation))
            .setPositiveButton(getString(R.string.sign_out)) { _, _ ->
                googleSignInHelper.signOut {
                    com.alhaq.amnishield.data.sync.PolicySyncManager.clearSessionOnSignOut(this@MainActivity)
                    getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit()
                        .putBoolean("is_google_signed_in", false)
                        .apply()
                    isGoogleSignedInState.value = false
                    syncAdaptiveProfileState()
                    if (::binding.isInitialized) {
                        updateNavigationHeader(null)
                    }
                    Toast.makeText(this, "Signed out successfully", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
    
    private fun openProfileScreen() {
        val intent = Intent(this, FragmentActivity::class.java)
        intent.putExtra("fragment", "profile")
        startActivity(intent)
    }
    
    private fun showFAQDialog() {
        val faqItems = arrayOf(
            "How do I enable accessibility services?" to "Go to Settings → Accessibility → AmniShield, then enable the required services. This is needed for all blocking features to work.",
            "What is the Notifications bell icon?" to "The bell icon shows your notification inbox with blocking alerts, daily reports, reminders, and achievements. Tap it to view your notification history.",
            "How does Reel Blocker work?" to "Reel Blocker detects and blocks endless scrolling on Instagram Reels, YouTube Shorts, and TikTok videos, helping you maintain focus.",
            "Why do my blocked apps/keywords disappear?" to "Make sure accessibility services stay enabled. Some system optimizations may disable them. You can check status in Settings.",
            "Can I export my settings?" to "Yes! Go to Settings → Backup &amp; Restore to export/import your configuration.",
            "What is Focus Mode?" to "Focus Mode lets you time-box app restrictions (e.g., block gaming apps for 2 hours). It tracks your focus sessions and shows productivity insights.",
            "How do I disable Anti-Uninstall protection?" to "Go to Settings → Anti-Uninstall, enter your password, and tap Disable. You can then uninstall AmniShield normally.",
            "Is AmniShield really privacy-focused?" to "Yes! All text analysis, keyword detection, and content blocking happens locally on your device. We never send your data to servers.",
            "Is AmniShield open source?" to "Yes! AmniShield is 100% open-source. You can view the full source code, report issues, and contribute on our GitHub repository:<br/><br/><a href=\"${Constants.GITHUB_REPO_URL}\"><b>github.com/alhaq-studio/amnishield-android</b></a><br/><br/>Please consider starring the repository to support us!",
            "Where can I find the source code?" to "AmniShield's source code is publicly available on GitHub:<br/><br/><a href=\"${Constants.GITHUB_REPO_URL}\"><b>github.com/alhaq-studio/amnishield-android</b></a><br/><br/>You can also explore our other open-source projects at <a href=\"${Constants.ALHAQ_STUDIO_URL}\"><b>alhaq.uk</b></a>",
            "How can I support AmniShield?" to if (BuildConfig.IS_PLAYSTORE) {
                "You can support AmniShield development by:<br/><br/>• <a href=\"${Constants.GITHUB_REPO_URL}\"><b>Starring us on GitHub</b></a><br/>• Sharing AmniShield with friends and community<br/>• Joining our <a href=\"${Constants.TELEGRAM_URL}\"><b>Telegram</b></a> or <a href=\"${Constants.DISCORD_URL}\"><b>Discord</b></a><br/>• Upgrading to the Supporter Pass in App Settings"
            } else {
                "There are many ways to support AmniShield development:<br/><br/>• <a href=\"${Constants.ALHAQ_INITIATIVE_DONATE_URL}\"><b>Al-Haq Central Funding Hub</b></a><br/>• <a href=\"${Constants.GITHUB_SPONSORS_INITIATIVE_URL}\"><b>GitHub Sponsors (Initiative)</b></a><br/>• <a href=\"${Constants.GITHUB_SPONSORS_PERSONAL_URL}\"><b>GitHub Sponsors (Developer)</b></a><br/>• <a href=\"${Constants.KOFI_URL}\"><b>Ko-fi</b></a><br/>• <a href=\"${Constants.BUY_ME_A_COFFEE_URL}\"><b>Buy Me a Coffee</b></a><br/>• <a href=\"${Constants.PATREON_URL}\"><b>Patreon</b></a><br/><br/>You can also <a href=\"${Constants.GITHUB_REPO_URL}\"><b>star us on GitHub</b></a> and share AmniShield with others!"
            }
        )
        
        val questions = faqItems.map { it.first }.toTypedArray()
        
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.faq))
            .setItems(questions) { _, which ->
                val question = faqItems[which].first
                val answer = faqItems[which].second
                
                val messageView = android.widget.TextView(this).apply {
                    text = androidx.core.text.HtmlCompat.fromHtml(answer, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY)
                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                    setPadding(64, 32, 64, 24)
                    textSize = 15f
                    setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.WHITE))
                    setLinkTextColor(com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, android.graphics.Color.parseColor("#7C4DFF")))
                }
                
                val builder = MaterialAlertDialogBuilder(this)
                    .setTitle(question)
                    .setView(messageView)
                    .setNegativeButton(getString(R.string.ok), null)
                
                if (question.contains("support", ignoreCase = true)) {
                    builder.setPositiveButton("Support Options") { _, _ ->
                        showSupportOptionsDialog()
                    }
                } else if (question.contains("source code", ignoreCase = true) || question.contains("open source", ignoreCase = true)) {
                    builder.setPositiveButton("Open GitHub") { _, _ ->
                        openUrl(Constants.GITHUB_REPO_URL)
                    }
                }
                
                builder.show()
            }
            .setNeutralButton("GitHub") { _, _ ->
                openUrl(Constants.GITHUB_REPO_URL)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
    
    private fun showFeedbackDialog() {
        val options = arrayOf(
            getString(R.string.feedback_option_email),
            getString(R.string.feedback_option_github),
            getString(R.string.feedback_option_playstore),
            getString(R.string.feedback_option_community)
        )

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.send_feedback))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showEmailFeedbackInput()
                    1 -> openUrl("${Constants.GITHUB_REPO_URL}/issues/new/choose")
                    2 -> openPlayStoreListing()
                    3 -> openUrl(Constants.DISCORD_URL)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showEmailFeedbackInput() {
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.feedback_hint)
            minLines = 4
            maxLines = 8
            setPadding(64, 32, 64, 32)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.send_feedback))
            .setView(input)
            .setPositiveButton(getString(R.string.send_feedback)) { _, _ ->
                val feedbackText = input.text.toString()
                if (feedbackText.isNotBlank()) {
                    sendFeedbackEmail(feedbackText)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun openPlayStoreListing() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.alhaq.deenshield")))
        } catch (e: ActivityNotFoundException) {
            openUrl("https://play.google.com/apps/testing/com.alhaq.deenshield")
        }
    }
    
    private fun sendFeedbackEmail(feedback: String) {
        val account = googleSignInHelper.getLastSignedInAccount()
        val userEmail = account?.email
        val userName = account?.displayName ?: "Anonymous"
        val errorManager = ErrorReportManager.getInstance(this)

        errorManager.saveFeedback(
            UserFeedback(
                category = "General",
                message = feedback,
                rating = 3,
                email = userEmail,
                deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}"
            )
        )

        val emailBody = buildString {
            append("From: ")
            append(userName)
            append("\n")
            append("Device type or model: ")
            append("${Build.MANUFACTURER} ${Build.MODEL}")
            append("\n")
            append("Issue or Feedback:\n")
            append(feedback)
        }

        val attachmentFile = errorManager.createBundledReportFile(prefixText = emailBody)
        if (attachmentFile == null) {
            Toast.makeText(this, getString(R.string.feedback_error), Toast.LENGTH_SHORT).show()
            return
        }
        val attachmentUri = FileProvider.getUriForFile(
            this,
            "$packageName.provider",
            attachmentFile
        )

        val emailIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_EMAIL, arrayOf<String>(Constants.SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.feedback_subject))
            putExtra(Intent.EXTRA_TEXT, emailBody)
            putExtra(Intent.EXTRA_CC, SUPPORT_CC_ADDRESSES)
            putExtra(Intent.EXTRA_STREAM, attachmentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }

        try {
            startActivity(Intent.createChooser(emailIntent, getString(R.string.send_feedback)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.feedback_error), Toast.LENGTH_SHORT).show()
        }
    }

    // onBackPressed override removed; handled by OnBackPressedDispatcher in onCreate.

    private fun initializeNotificationChannels() {
        com.alhaq.amnishield.utils.NotificationHelper.getInstance(this)
    }
    
    private fun scheduleDailyReportsIfPremium() {
        // Daily report notifications will be implemented in future update with WorkManager
        // For now, users can manually access reports from the Reports tab
    }



    private fun checkAppLock() {
        val appLockEnabled = savedPreferencesLoader.isAppLockEnabled()
        if (!appLockEnabled || AmniShield.isAppUnlocked) return

        when (savedPreferencesLoader.getAppLockMode()) {
            SavedPreferencesLoader.APP_LOCK_MODE_APP_PIN -> {
                val appPin = savedPreferencesLoader.getAppLockCustomPin()
                if (appPin.isNotEmpty()) {
                    showPinLockFullscreenDialog(appPin, allowForgotPin = false)
                } else {
                    launchDeviceCredentialOrUnlock()
                }
            }
            SavedPreferencesLoader.APP_LOCK_MODE_GLOBAL_PIN -> {
                val globalPin = savedPreferencesLoader.getPinCode()
                if (globalPin.isNotEmpty()) {
                    showPinLockFullscreenDialog(globalPin, allowForgotPin = true)
                } else {
                    launchDeviceCredentialOrUnlock()
                }
            }
            else -> {
                launchDeviceCredentialOrUnlock()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchDeviceCredentialOrUnlock() {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        if (keyguardManager == null || !keyguardManager.isDeviceSecure) {
            AmniShield.isAppUnlocked = true
            return
        }
        val credIntent = keyguardManager.createConfirmDeviceCredentialIntent(
            "Unlock AmniShield",
            "Verify your identity to access AmniShield"
        )
        if (credIntent != null) {
            runCatching { deviceCredentialLauncher.launch(credIntent) }
                .onFailure { AmniShield.isAppUnlocked = true }
        } else {
            AmniShield.isAppUnlocked = true
        }
    }

    private fun showPinLockFullscreenDialog(
        correctPinCode: String,
        allowForgotPin: Boolean = true
    ) {
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        
        dialog.window?.let { window ->
            window.decorView.setViewTreeLifecycleOwner(this)
            window.decorView.setViewTreeViewModelStoreOwner(this)
            window.decorView.setViewTreeSavedStateRegistryOwner(this)
        }

        val composeView = androidx.compose.ui.platform.ComposeView(this).apply {
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AmniShieldTheme(appTheme = ThemeUtils.resolveAppTheme(this@MainActivity)) {
                    com.alhaq.amnishield.ui.components.PinPromptContent(
                        correctPin = correctPinCode,
                        title = "AmniShield Locked",
                        subtitle = "Enter your 4-digit PIN to access the app",
                        allowForgotPin = allowForgotPin,
                        onDismiss = {
                            dialog.dismiss()
                            finish()
                        },
                        onPinSuccess = {
                            AmniShield.isAppUnlocked = true
                            dialog.dismiss()
                        },
                        onPinResetCompleted = {
                            AmniShield.isAppUnlocked = true
                            dialog.dismiss()
                        }
                    )
                }
            }
        }
        
        dialog.setContentView(composeView)
        dialog.setCancelable(false)
        dialog.show()
    }

    private companion object {

        private val SUPPORT_CC_ADDRESSES = arrayOf(
            "support@alhaq.uk",
            "alhaq.dst@gmail.com"
        )
    }
}
