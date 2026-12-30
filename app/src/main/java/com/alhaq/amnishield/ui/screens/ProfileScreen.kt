package com.alhaq.amnishield.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Patterns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.core.net.toUri
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.data.sync.PolicySyncManager
import com.alhaq.amnishield.data.sync.RealtimeClient
import com.alhaq.amnishield.data.sync.SecureKeyStore
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.data.sync.SyncWorker
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.security.AccountEmailLinkPolicy
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.security.RestoreBypassProtectionResolver
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.components.AMNISHIELD_SYNC_HUB_URL
import com.alhaq.amnishield.ui.components.AccountDeletionGuardDialog
import com.alhaq.amnishield.ui.components.BackupScopeSelectionDialog
import com.alhaq.amnishield.ui.components.CloudAccountSignInDialog
import com.alhaq.amnishield.ui.components.EmailChangeVerificationDialog
import com.alhaq.amnishield.ui.components.PairingPinDialog
import com.alhaq.amnishield.ui.components.ProfileModeSelectorRow
import com.alhaq.amnishield.ui.components.PullRemoteRulesWarningDialog
import com.alhaq.amnishield.ui.components.PushLocalRulesTargetDialog
import com.alhaq.amnishield.ui.components.RestoreBypassChallengeDialog
import com.alhaq.amnishield.ui.components.SyncHubSectionRow
import com.alhaq.amnishield.ui.components.VaultPassphraseDialog
import com.alhaq.amnishield.ui.components.extractPairingPinFromQr
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.GuardianStatsEngine
import com.alhaq.amnishield.utils.ProfileBackupManager
import com.alhaq.amnishield.utils.FeatureGates
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class PresetAvatar(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val gradientColors: List<Color>
)

val PRESET_AVATARS = listOf(
    PresetAvatar("avatar_shield", "Shield Master", Icons.Default.Shield, listOf(Color(0xFF1E5F4B), Color(0xFF004735))),
    PresetAvatar("avatar_focus", "Zen Monk", Icons.Default.SelfImprovement, listOf(Color(0xFF8E24AA), Color(0xFF5E35B1))),
    PresetAvatar("avatar_cyber", "Cyber Guard", Icons.Default.Security, listOf(Color(0xFF00897B), Color(0xFF43A047))),
    PresetAvatar("avatar_serene", "Serene Soul", Icons.Default.Spa, listOf(Color(0xFF3949AB), Color(0xFF1E88E5))),
    PresetAvatar("avatar_gold", "Golden Sentry", Icons.Default.WorkspacePremium, listOf(Color(0xFFF4511E), Color(0xFFFB8C00))),
    PresetAvatar("avatar_sage", "Cosmic Mind", Icons.Default.AutoAwesome, listOf(Color(0xFFD81B60), Color(0xFF8E24AA)))
)

private data class PendingGuardedAction(
    val title: String,
    val subtitle: String,
    val challenges: List<BypassProtectionChallenge>,
    val onAuthorized: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: AmniShieldState,
    viewModel: AmniShieldViewModel,
    isGoogleSignedIn: Boolean,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onBack: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onAbout: () -> Unit = {},
    showTopAppBar: Boolean = true,
    hasCloudSessionOverride: Boolean? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val preferencesLoader = remember(context) { SavedPreferencesLoader(context.applicationContext) }
    val premiumManager = remember(context) { PremiumManager.getInstance(context.applicationContext) }

    // Synchronized profile form state
    var isEditingDetails by remember { mutableStateOf(false) }
    var name by remember(state.userName) { mutableStateOf(state.userName.ifBlank { "Guardian" }) }
    var email by remember(state.userEmail) { mutableStateOf(state.userEmail) }
    var bio by remember(state.userBio) { mutableStateOf(state.userBio) }
    var goalMinutes by remember(state.userGoalMinutes) { mutableIntStateOf(state.userGoalMinutes.coerceIn(30, 480)) }

    // Snapshot for Cancel restoration
    var editSnapshotName by remember { mutableStateOf(name) }
    var editSnapshotEmail by remember { mutableStateOf(email) }
    var editSnapshotBio by remember { mutableStateOf(bio) }
    var saveFeedbackActive by remember { mutableStateOf(false) }

    // Email verification tracking
    var savedVerifiedEmail by remember(state.userEmail) {
        mutableStateOf(preferencesLoader.getProfileEmail())
    }
    var isCurrentEmailVerified by remember(savedVerifiedEmail) {
        mutableStateOf(preferencesLoader.isProfileEmailVerified(savedVerifiedEmail))
    }
    val usernamePrefs = remember { context.getSharedPreferences("profile_prefs", Context.MODE_PRIVATE) }
    var username by remember { mutableStateOf(usernamePrefs.getString("username", "").orEmpty()) }
    var showEmailVerificationDialog by remember { mutableStateOf(false) }
    var pendingSaveAfterEmailVerification by remember { mutableStateOf(false) }

    // Premium & Founder state
    var isPremiumActive by remember(state.isPremiumUser) { mutableStateOf(premiumManager.isPremium()) }
    var isFounderActive by remember(state.isFounderPassActive) { mutableStateOf(premiumManager.isFounderPassActive()) }
    var hasActivePaidSubscription by remember(state.isPremiumUser) {
        mutableStateOf(premiumManager.hasActivePaidSubscription())
    }
    val founderName = remember(state.founderSupporterName) { preferencesLoader.getFounderSupporterName() }
    var isPassExpanded by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var licenseInput by remember { mutableStateOf("") }
    var licenseErrorMsg by remember { mutableStateOf<String?>(null) }

    // Cloud Sync V2 & Profile Mode State
    var isLocalPrivateMode by remember { mutableStateOf(preferencesLoader.isStandaloneMode()) }
    var isPairedWithConsole by remember {
        mutableStateOf(
            preferencesLoader.isConsoleManaged() ||
                !preferencesLoader.getPairedDeviceId().isNullOrBlank() ||
                context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                    .getBoolean("is_paired_with_console", false)
        )
    }
    var isConsoleManaged by remember { mutableStateOf(preferencesLoader.isConsoleManaged()) }
    var isDeveloperAdmin by remember { mutableStateOf(preferencesLoader.isDeveloperAdmin()) }
    val adminPortalEnabled = FeatureGates.isAdminPortalEnabled(isDeveloperAdmin)
    var pairedDeviceId by remember { mutableStateOf(preferencesLoader.getPairedDeviceId()) }
    var isVaultUnlocked by remember {
        mutableStateOf(
            runCatching { !SecureKeyStore(context.applicationContext).dekB64.isNullOrBlank() }.getOrDefault(false)
        )
    }
    var hasCloudSession by remember(hasCloudSessionOverride) {
        mutableStateOf(
            hasCloudSessionOverride ?: runCatching {
                val keys = SecureKeyStore(context.applicationContext)
                !keys.accessToken.isNullOrBlank() || !keys.refreshToken.isNullOrBlank()
            }.getOrDefault(false)
        )
    }
    var showCloudSignInDialog by remember { mutableStateOf(false) }
    var showCloudConsentDialog by remember { mutableStateOf(false) }
    val cloudConsentPrefs = remember { context.getSharedPreferences("amnishield_cloud_consent", Context.MODE_PRIVATE) }
    var lastSyncTimestamp by remember { mutableLongStateOf(preferencesLoader.getLastPolicySyncTimestamp()) }
    var hasPreSyncBackup by remember { mutableStateOf(preferencesLoader.hasPreSyncRuleSnapshot()) }
    var preSyncBackupTimestamp by remember { mutableLongStateOf(preferencesLoader.getPreSyncRuleSnapshotTimestamp()) }
    var isSyncHubExpanded by remember { mutableStateOf(false) }
    var isSyncActionInProgress by remember { mutableStateOf(false) }
    var showPairingDialog by remember { mutableStateOf(false) }
    var pairingPinInput by remember { mutableStateOf("") }
    var isPairingInProgress by remember { mutableStateOf(false) }
    var pairingStatusMsg by remember { mutableStateOf<String?>(null) }
    var isPairingSuccess by remember { mutableStateOf(false) }
    var showPullRemoteRulesDialog by remember { mutableStateOf(false) }
    var showPushTargetDialog by remember { mutableStateOf(false) }
    var showVaultPassphraseDialog by remember { mutableStateOf(false) }
    var isVaultUnlocking by remember { mutableStateOf(false) }
    var vaultErrorMsg by remember { mutableStateOf<String?>(null) }
    var cloudPolicyScopeLabel by remember { mutableStateOf("Shared") }
    var cloudPinScopeLabel by remember { mutableStateOf("None") }
    var cloudAppliedPolicyVersion by remember { mutableLongStateOf(0L) }
    var cloudMaxDevices by remember { mutableIntStateOf(PolicySyncManager.MAX_PAIRED_DEVICES) }
    var cloudDeviceDisplayName by remember { mutableStateOf("This Phone") }

    // Copy App ID feedback
    val shortAppId = remember(preferencesLoader) { preferencesLoader.getShortAppId() }
    var appIdCopied by remember { mutableStateOf(false) }

    // Sheets & Dialogs
    var showAvatarPickerSheet by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var showBackupScopeDialog by remember { mutableStateOf(false) }
    var pendingExportScope by remember { mutableStateOf(ProfileBackupManager.BackupScope.ALL) }
    var isBackupBusy by remember { mutableStateOf(false) }
    var pendingGuardedAction by remember { mutableStateOf<PendingGuardedAction?>(null) }

    fun refreshCloudSyncState() {
        isLocalPrivateMode = preferencesLoader.isStandaloneMode()
        isConsoleManaged = preferencesLoader.isConsoleManaged()
        isDeveloperAdmin = preferencesLoader.isDeveloperAdmin()
        pairedDeviceId = preferencesLoader.getPairedDeviceId()
        isPairedWithConsole = isConsoleManaged ||
            !pairedDeviceId.isNullOrBlank() ||
            context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                .getBoolean("is_paired_with_console", false)
        isVaultUnlocked = runCatching {
            !SecureKeyStore(context.applicationContext).dekB64.isNullOrBlank()
        }.getOrDefault(false)
        hasCloudSession = hasCloudSessionOverride ?: runCatching {
            val keys = SecureKeyStore(context.applicationContext)
            !keys.accessToken.isNullOrBlank() || !keys.refreshToken.isNullOrBlank()
        }.getOrDefault(false)
        lastSyncTimestamp = preferencesLoader.getLastPolicySyncTimestamp()
        hasPreSyncBackup = preferencesLoader.hasPreSyncRuleSnapshot()
        preSyncBackupTimestamp = preferencesLoader.getPreSyncRuleSnapshotTimestamp()
        val syncPrefs = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        val rawScope = syncPrefs.getString("cloud_policy_scope", "global") ?: "global"
        cloudPolicyScopeLabel = when (rawScope) {
            "custom" -> "Custom"
            "profile" -> "Profile"
            else -> "Shared"
        }
        val rawPinScope = syncPrefs.getString("cloud_pin_scope", "none") ?: "none"
        cloudPinScopeLabel = when (rawPinScope) {
            "shared" -> "Shared PIN"
            "device" -> "Device PIN"
            else -> "None"
        }
        cloudAppliedPolicyVersion = syncPrefs.getLong("cloud_applied_policy_version", 0L)
        cloudMaxDevices = syncPrefs.getInt(
            "cloud_max_devices",
            PolicySyncManager.getMaxDevicesForPlan(isPremiumActive)
        )
        cloudDeviceDisplayName = runCatching { preferencesLoader.getDeviceLabel() }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: pairedDeviceId?.take(12)
            ?: "This Phone"
        if (isLocalPrivateMode) {
            isSyncHubExpanded = false
        }
    }

    val operationModeLabel = remember(isLocalPrivateMode, isConsoleManaged, isPairedWithConsole) {
        when {
            isLocalPrivateMode -> "Local / Private"
            isConsoleManaged -> "Console Managed"
            isPairedWithConsole -> "Cloud Sync"
            else -> "Cloud Sync Only"
        }
    }

    val formattedLastSynced = remember(lastSyncTimestamp, hasCloudSession, cloudAppliedPolicyVersion, isPairedWithConsole) {
        val hasRealSync = lastSyncTimestamp > 0L && (hasCloudSession || cloudAppliedPolicyVersion > 0L || isPairedWithConsole)
        if (hasRealSync) {
            SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault()).format(Date(lastSyncTimestamp))
        } else {
            "Never synced"
        }
    }

    val formattedPreSyncBackupTime = remember(preSyncBackupTimestamp) {
        if (preSyncBackupTimestamp > 0L) {
            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(preSyncBackupTimestamp))
        } else {
            "Snapshot"
        }
    }

    // Dynamic Guardian Level & Rank
    val streak = state.focusStreakDays
    val score = state.focusShieldScore
    val guardianLevel = remember(streak, score) {
        ((streak / 3) + (score / 15) + 1).coerceAtLeast(1)
    }
    val guardianRank = remember(guardianLevel) {
        when {
            guardianLevel >= 15 -> "Zen Grandmaster"
            guardianLevel >= 10 -> "Shield Sentinel"
            guardianLevel >= 5 -> "Mindful Guardian"
            else -> "Apprentice Guardian"
        }
    }

    // Hydrate fresh profile & sync state when entering screen
    LaunchedEffect(Unit) {
        viewModel.refreshProfileFromStorage(context)
        isPremiumActive = premiumManager.isPremium()
        isFounderActive = premiumManager.isFounderPassActive()
        hasActivePaidSubscription = premiumManager.hasActivePaidSubscription()
        savedVerifiedEmail = preferencesLoader.getProfileEmail()
        isCurrentEmailVerified = preferencesLoader.isProfileEmailVerified(savedVerifiedEmail)
        refreshCloudSyncState()
    }

    LaunchedEffect(isGoogleSignedIn, state.userEmail, savedVerifiedEmail) {
        refreshCloudSyncState()
    }

    fun runWithGlobalAntiBypass(
        actionTitle: String,
        actionSubtitle: String,
        useFullRestoreResolverOnly: Boolean = false,
        onAuthorized: () -> Unit
    ) {
        coroutineScope.launch {
            val challenges = withContext(Dispatchers.IO) {
                if (useFullRestoreResolverOnly) {
                    RestoreBypassProtectionResolver.resolveRequiredChallenges(context)
                } else {
                    AccountEmailLinkPolicy.resolveGlobalSyncChallenges(context)
                }
            }
            if (challenges.isEmpty()) {
                onAuthorized()
            } else {
                pendingGuardedAction = PendingGuardedAction(
                    title = actionTitle,
                    subtitle = actionSubtitle,
                    challenges = challenges,
                    onAuthorized = onAuthorized
                )
            }
        }
    }

    fun claimPairingPinNow(pin: String) {
        isPairingInProgress = true
        pairingStatusMsg = "Linking device with PIN: $pin..."
        val deviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
        coroutineScope.launch(Dispatchers.IO) {
            val rest = SupabaseRest()
            val activeSession = PolicySyncManager.resolveActiveSession(context, rest)
            val currentUserId = activeSession?.userId ?: preferencesLoader.getUserId()
            val currentDeviceId = runCatching {
                SecureKeyStore(context.applicationContext).deviceId
            }.getOrDefault(preferencesLoader.getDeviceId())
            val localPayload = PolicySyncManager.exportLocalPolicyPayload(context)
            val result = rest.claimPairingToken(
                token = pin,
                deviceName = deviceName,
                platform = "android",
                claimingUserId = currentUserId,
                currentDeviceId = currentDeviceId,
                claimerPolicyPayload = localPayload,
                accessToken = activeSession?.accessToken
            )
            withContext(Dispatchers.Main) {
                isPairingInProgress = false
                if (result.success) {
                    isPairingSuccess = true
                    pairingStatusMsg = "Linked to Sync Hub successfully."
                    if (result.isManaged) {
                        preferencesLoader.setConsoleManaged(true, result.deviceId, result.ownerId)
                    } else {
                        preferencesLoader.setPairedPersonalSync(result.deviceId, result.ownerId)
                    }
                    if (result.policyPayload != null) {
                        preferencesLoader.saveCachedPolicyPayload(result.policyPayload.toString())
                        PolicySyncManager.applyPolicyPayload(
                            context,
                            result.policyPayload,
                            PolicySyncManager.ApplyMode.MERGE
                        )
                    }
                    context.sendBroadcast(
                        Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_UNIFIED_FEATURE_SCHEDULES)
                            .setPackage(context.packageName)
                    )
                    context.sendBroadcast(
                        Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_WEBSITE_BLOCKER)
                            .setPackage(context.packageName)
                    )
                    runCatching { SyncWorker.schedule(context) }
                    refreshCloudSyncState()
                    viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                    launch(Dispatchers.IO) {
                        PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
                        withContext(Dispatchers.Main) {
                            refreshCloudSyncState()
                            viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                        }
                    }
                    delay(900L)
                    showPairingDialog = false
                    snackbarHostState.showSnackbar("Device linked to Sync Hub")
                } else {
                    isPairingSuccess = false
                    pairingStatusMsg = result.message.ifBlank { "Unable to link device with this PIN." }
                }
            }
        }
    }

    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { scanResult ->
        val rawContents = scanResult.contents
        if (!rawContents.isNullOrBlank()) {
            val extractedPin = extractPairingPinFromQr(rawContents)
            if (extractedPin.isNotBlank()) {
                pairingPinInput = extractedPin
                isPairingSuccess = false
                showPairingDialog = true
                claimPairingPinNow(extractedPin)
            } else {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Could not find a valid 6-digit pairing PIN in QR code")
                }
            }
        }
    }

    fun launchQrScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(
                if (adminPortalEnabled) {
                    "Align QR code from app.amnishield.com inside the frame"
                } else {
                    "Align pairing QR code from your other AmniShield device inside the frame"
                }
            )
            setBeepEnabled(true)
            setBarcodeImageEnabled(false)
            setOrientationLocked(true)
        }
        qrScanLauncher.launch(options)
    }

    // Decode custom profile image off the main thread
    val profileBitmap by produceState<ImageBitmap?>(initialValue = null, state.profileImageUri) {
        value = withContext(Dispatchers.IO) {
            state.profileImageUri?.let { path ->
                runCatching {
                    val file = File(path)
                    if (file.exists()) {
                        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                    } else {
                        context.contentResolver.openInputStream(path.toUri())?.use { stream ->
                            BitmapFactory.decodeStream(stream)?.asImageBitmap()
                        }
                    }
                }.getOrNull()
            }
        }
    }

    fun persistGoalImmediately(newGoalMinutes: Int) {
        val clamped = newGoalMinutes.coerceIn(30, 480)
        goalMinutes = clamped
        val tierLabel = preferencesLoader.resolveGoalTierLabel(clamped)
        preferencesLoader.setProfileGoalMinutes(clamped)
        viewModel.updateProfile(
            name = name.trim().ifBlank { "Guardian" },
            email = savedVerifiedEmail,
            bio = bio.trim(),
            goalMinutes = clamped,
            profileType = tierLabel,
            pinEnabled = state.isPinProtectionEnabled,
            pin = state.profilePin,
            imageUri = state.profileImageUri,
            avatarId = state.profileAvatarId
        )
        coroutineScope.launch(Dispatchers.IO) {
            val stats = runCatching { GuardianStatsEngine.computeGuardianStats(context.applicationContext) }.getOrNull()
            if (!preferencesLoader.isStandaloneMode()) {
                runCatching {
                    SupabaseRest().syncUserIdentityWithAppId(
                        context = context.applicationContext,
                        userName = name.trim().ifBlank { "Guardian" },
                        goalMinutes = clamped,
                        avatarId = state.profileAvatarId,
                        imageUri = state.profileImageUri,
                        bio = bio.trim(),
                        email = savedVerifiedEmail
                    )
                }
            }
            if (stats != null) {
                withContext(Dispatchers.Main) {
                    viewModel.updateGuardianStats(
                        streakDays = stats.focusStreakDays,
                        shieldScore = stats.focusShieldScore,
                        threatsBlocked = stats.totalThreatsBlocked
                    )
                }
            }
        }
    }

    fun persistProfileDetails(committedEmail: String, emailVerified: Boolean) {
        val cleanName = name.trim().ifBlank { "Guardian" }
        val cleanBio = bio.trim()
        val cleanEmail = committedEmail.trim().lowercase()
        val tierLabel = preferencesLoader.resolveGoalTierLabel(goalMinutes)

        name = cleanName
        bio = cleanBio
        email = cleanEmail
        savedVerifiedEmail = cleanEmail
        isCurrentEmailVerified = emailVerified && cleanEmail.isNotBlank()

        preferencesLoader.setProfileName(cleanName)
        preferencesLoader.setProfileBio(cleanBio)
        preferencesLoader.setProfileEmail(cleanEmail, verified = emailVerified && cleanEmail.isNotBlank())
        preferencesLoader.setProfileGoalMinutes(goalMinutes)
        preferencesLoader.setProfileType(tierLabel)

        viewModel.updateProfile(
            name = cleanName,
            email = cleanEmail,
            bio = cleanBio,
            goalMinutes = goalMinutes,
            profileType = tierLabel,
            pinEnabled = state.isPinProtectionEnabled,
            pin = state.profilePin,
            imageUri = state.profileImageUri,
            avatarId = state.profileAvatarId
        )

        editSnapshotName = cleanName
        editSnapshotEmail = cleanEmail
        editSnapshotBio = cleanBio
        saveFeedbackActive = true

        coroutineScope.launch {
            var usernameSyncError: String? = null
            if (!preferencesLoader.isStandaloneMode()) {
                val cleanUsername = username.trim().lowercase()
                if (cleanUsername.isNotEmpty()) {
                    val usernameResult = withContext(Dispatchers.IO) {
                        val rest = SupabaseRest()
                        val activeSession = PolicySyncManager.resolveActiveSession(context.applicationContext, rest)
                        if (activeSession != null) {
                            rest.updateProfileUsername(activeSession, cleanUsername)
                        } else {
                            null
                        }
                    }
                    when (usernameResult) {
                        is SupabaseRest.UsernameUpdateResult.Success -> {
                            username = usernameResult.username
                            usernamePrefs.edit().putString("username", usernameResult.username).apply()
                        }
                        is SupabaseRest.UsernameUpdateResult.Error -> {
                            usernameSyncError = usernameResult.message
                        }
                        null -> Unit
                    }
                }
                launch(Dispatchers.IO) {
                    runCatching {
                        SupabaseRest().syncUserIdentityWithAppId(
                            context = context.applicationContext,
                            userName = cleanName,
                            goalMinutes = goalMinutes,
                            avatarId = state.profileAvatarId,
                            imageUri = state.profileImageUri,
                            bio = cleanBio,
                            email = cleanEmail
                        )
                    }
                }
            }
            delay(500L)
            saveFeedbackActive = false
            if (usernameSyncError != null) {
                snackbarHostState.showSnackbar(usernameSyncError)
            } else {
                isEditingDetails = false
                snackbarHostState.showSnackbar("Profile changes saved")
            }
        }
    }

    fun persistSelectedPhoto(uri: Uri) {
        coroutineScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
                        BitmapFactory.decodeStream(input)
                    } ?: return@runCatching null

                    val maxDim = max(decoded.width, decoded.height)
                    val scaled = if (maxDim > 512) {
                        val scale = 512f / maxDim.toFloat()
                        decoded.scale(
                            width = (decoded.width * scale).toInt().coerceAtLeast(1),
                            height = (decoded.height * scale).toInt().coerceAtLeast(1),
                            filter = true
                        )
                    } else {
                        decoded
                    }

                    val destDir = File(context.filesDir, "profile_pictures").apply { mkdirs() }
                    destDir.listFiles { file ->
                        file.name.startsWith("profile_photo") && file.name.endsWith(".jpg")
                    }?.forEach { oldFile -> runCatching { oldFile.delete() } }

                    val destFile = File(destDir, "profile_photo_${System.currentTimeMillis()}.jpg")
                    destFile.outputStream().use { output ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 85, output)
                    }
                    if (scaled !== decoded) scaled.recycle()
                    decoded.recycle()
                    destFile.absolutePath
                }.getOrNull()
            }
            if (savedPath != null) {
                preferencesLoader.setProfileAvatarId("custom_photo")
                preferencesLoader.setProfileImageUri(savedPath)
                viewModel.updateProfilePicture(imageUri = savedPath, avatarId = "custom_photo")
                showAvatarPickerSheet = false
                if (!preferencesLoader.isStandaloneMode()) {
                    launch(Dispatchers.IO) {
                        runCatching {
                            SupabaseRest().syncUserIdentityWithAppId(
                                context = context.applicationContext,
                                userName = name.trim().ifBlank { "Guardian" },
                                avatarId = "custom_photo",
                                imageUri = savedPath
                            )
                        }
                    }
                }
                snackbarHostState.showSnackbar("Profile photo updated")
            } else {
                snackbarHostState.showSnackbar("Could not save selected photo")
            }
        }
    }

    // Photo picker & fallback gallery launcher
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) persistSelectedPhoto(uri)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) persistSelectedPhoto(uri)
    }

    // Export JSON Backup launcher
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            isBackupBusy = true
            val scopeToExport = pendingExportScope
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    ProfileBackupManager.exportBackupToUri(context, uri, scopeToExport)
                }
                isBackupBusy = false
                result.onSuccess {
                    snackbarHostState.showSnackbar("Backup exported successfully")
                }.onFailure { err ->
                    snackbarHostState.showSnackbar("Export failed: ${err.message ?: "Unknown error"}")
                }
            }
        }
    }

    // Import JSON/ZIP Backup launcher
    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isBackupBusy = true
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    ProfileBackupManager.importBackupFromUri(context, uri)
                }
                isBackupBusy = false
                if (result.success) {
                    viewModel.refreshProfileFromStorage(context)
                    name = preferencesLoader.getProfileName()
                    email = preferencesLoader.getProfileEmail()
                    savedVerifiedEmail = email
                    isCurrentEmailVerified = preferencesLoader.isProfileEmailVerified(email)
                    bio = preferencesLoader.getProfileBio()
                    goalMinutes = preferencesLoader.getProfileGoalMinutes().coerceIn(30, 480)
                    isEditingDetails = false
                    refreshCloudSyncState()
                    val summary = buildString {
                        append("Backup restored")
                        if (result.restoredRuleCount > 0) {
                            append(" (${result.restoredRuleCount} rules)")
                        }
                    }
                    snackbarHostState.showSnackbar(summary)
                } else {
                    snackbarHostState.showSnackbar(result.errorMessage ?: "Failed to restore backup")
                }
            }
        }
    }

    fun startImportFlow() {
        runWithGlobalAntiBypass(
            actionTitle = "Verify Bypass Protection",
            actionSubtitle = "Your device has active protection locks. Verify them before importing backup data.",
            useFullRestoreResolverOnly = true
        ) {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "application/zip", "*/*"))
        }
    }

    val tierBadgeLabel = when {
        isFounderActive -> "Founder"
        isPremiumActive -> "Pro"
        else -> "Free"
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            if (showTopAppBar) {
                TopAppBar(
                    title = {
                        Text(
                            text = "Profile & Identity",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Go back"
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Settings"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp)
            ) {
                // 1. HERO IDENTITY BLOCK
                item {
                    HeroIdentitySection(
                        displayName = name.trim().ifBlank { "Guardian" },
                        tierBadgeLabel = tierBadgeLabel,
                        guardianLevel = guardianLevel,
                        guardianRank = guardianRank,
                        shortAppId = shortAppId,
                        appIdCopied = appIdCopied,
                        profileBitmap = profileBitmap,
                        avatarId = state.profileAvatarId,
                        isFounderBadgeVisible = isFounderActive || preferencesLoader.isFounderBadgeUnlocked(),
                        streakDays = state.focusStreakDays,
                        shieldScore = state.focusShieldScore,
                        filteredHits = state.totalThreatsBlocked,
                        onAvatarClick = { showAvatarPickerSheet = true },
                        onCopyAppId = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("AmniShield App ID", preferencesLoader.getDeviceId())
                            )
                            appIdCopied = true
                            coroutineScope.launch {
                                delay(1_500L)
                                appIdCopied = false
                            }
                        }
                    )
                }

                // 1b. PROFILE MODE (STANDALONE TOP CARD — LOCAL / PRIVATE VS CLOUD CONNECTED)
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ProfileModeSelectorRow(
                            isLocalPrivateMode = isLocalPrivateMode,
                            isConsoleManaged = isConsoleManaged,
                            onSelectLocalPrivate = {
                                runWithGlobalAntiBypass(
                                    actionTitle = "Switch to Local / Private Mode",
                                    actionSubtitle = "Verify active protections before disabling Cloud Sync and disconnecting background sync."
                                ) {
                                    preferencesLoader.setStandaloneMode()
                                    runCatching { SyncWorker.cancel(context) }
                                    RealtimeClient.disconnectAll()
                                    if (state.syncRulesEnabled) {
                                        viewModel.toggleSyncRules()
                                    }
                                    refreshCloudSyncState()
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("Switched to Local / Private mode (100% offline)")
                                    }
                                }
                            },
                            onSelectCloudConnected = {
                                if (!cloudConsentPrefs.getBoolean("accepted", false)) {
                                    showCloudConsentDialog = true
                                } else {
                                    runWithGlobalAntiBypass(
                                        actionTitle = "Switch to Cloud Connected Mode",
                                        actionSubtitle = "Verify active protections before enabling Cloud Sync."
                                    ) {
                                        preferencesLoader.setPersonalCloudSyncEnabled(true)
                                        runCatching { SyncWorker.schedule(context) }
                                        if (!state.syncRulesEnabled) {
                                            viewModel.toggleSyncRules()
                                        }
                                        refreshCloudSyncState()
                                        isSyncHubExpanded = true
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Cloud Connected mode enabled")
                                        }
                                    }
                                }
                            }
                        )
                    }
                }

                // 2. DAILY SCREEN TIME GOAL (SYNCED WITH ONBOARDING & STATS)
                item {
                    DailyScreenTimeGoalSection(
                        goalMinutes = goalMinutes,
                        tierLabel = preferencesLoader.resolveGoalTierLabel(goalMinutes),
                        onGoalPreviewChanged = { preview -> goalMinutes = preview },
                        onGoalCommitted = { committed -> persistGoalImmediately(committed) }
                    )
                }

                // 3. PERSONAL DETAILS (READ-ONLY -> EDIT MODE WITH EMAIL CODE VERIFICATION)
                item {
                    PersonalDetailsSection(
                        isEditing = isEditingDetails,
                        isLocalPrivateMode = isLocalPrivateMode,
                        displayName = name,
                        onDisplayNameChange = { name = it },
                        username = username,
                        onUsernameChange = { updated ->
                            username = updated.trim().lowercase()
                            usernamePrefs.edit().putString("username", username).apply()
                        },
                        email = email,
                        savedEmail = savedVerifiedEmail,
                        isEmailVerified = isCurrentEmailVerified,
                        onEmailChange = { email = it },
                        motto = bio,
                        onMottoChange = { bio = it },
                        onToggleEdit = {
                            if (isEditingDetails) {
                                name = editSnapshotName
                                email = editSnapshotEmail
                                bio = editSnapshotBio
                                isEditingDetails = false
                            } else {
                                editSnapshotName = name
                                editSnapshotEmail = savedVerifiedEmail
                                editSnapshotBio = bio
                                email = savedVerifiedEmail
                                isEditingDetails = true
                            }
                        },
                        onRequestEmailVerification = {
                            if (!hasCloudSession) {
                                showCloudSignInDialog = true
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Sign in or create an account first to verify a recovery email")
                                }
                            } else {
                                pendingSaveAfterEmailVerification = false
                                showEmailVerificationDialog = true
                            }
                        },
                        saveFeedbackActive = saveFeedbackActive,
                        onSaveChanges = {
                            val trimmedEmail = email.trim().lowercase()
                            val emailChanged = trimmedEmail != savedVerifiedEmail.trim().lowercase()

                            if (emailChanged && trimmedEmail.isNotBlank()) {
                                if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("Enter a valid recovery email address")
                                    }
                                    return@PersonalDetailsSection
                                }
                                if (!hasCloudSession) {
                                    showCloudSignInDialog = true
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("Sign in or create an account first to verify a recovery email")
                                    }
                                    return@PersonalDetailsSection
                                }
                                pendingSaveAfterEmailVerification = true
                                showEmailVerificationDialog = true
                            } else {
                                persistProfileDetails(
                                    committedEmail = savedVerifiedEmail,
                                    emailVerified = isCurrentEmailVerified
                                )
                            }
                        }
                    )
                }

                // 4. SYNC & PASS (CONSOLIDATED TONAL CARD WITH LOCAL/PRIVATE VS CLOUD CONNECTED)
                item {
                    SyncAndPassSection(
                        isPremiumActive = isPremiumActive,
                        isFounderActive = isFounderActive,
                        founderName = founderName,
                        isPassExpanded = isPassExpanded,
                        onTogglePassExpanded = { isPassExpanded = !isPassExpanded },
                        onRedeemKey = {
                            licenseInput = ""
                            licenseErrorMsg = null
                            showLicenseDialog = true
                        },
                        onManagePass = { openUrl(context, "https://amnishield.com/#pricing") },
                        isGoogleSignedIn = isGoogleSignedIn,
                        googleEmail = if (isGoogleSignedIn) savedVerifiedEmail.ifBlank { state.userEmail } else "",
                        onGoogleAction = {
                            if (isGoogleSignedIn) {
                                runWithGlobalAntiBypass(
                                    actionTitle = "Verify Before Signing Out",
                                    actionSubtitle = "Verify active protections before signing out of your cloud account."
                                ) {
                                    onGoogleSignOut()
                                }
                            } else {
                                onGoogleSignIn()
                            }
                        },
                        isLocalPrivateMode = isLocalPrivateMode,
                        isConsoleManaged = isConsoleManaged,
                        onSelectLocalPrivate = {
                            runWithGlobalAntiBypass(
                                actionTitle = "Switch to Local / Private Mode",
                                actionSubtitle = "Verify active protections before disabling Cloud Sync and disconnecting background sync."
                            ) {
                                preferencesLoader.setStandaloneMode()
                                runCatching { SyncWorker.cancel(context) }
                                RealtimeClient.disconnectAll()
                                if (state.syncRulesEnabled) {
                                    viewModel.toggleSyncRules()
                                }
                                refreshCloudSyncState()
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Switched to Local / Private mode (100% offline)")
                                }
                            }
                        },
                        onSelectCloudConnected = {
                            if (!cloudConsentPrefs.getBoolean("accepted", false)) {
                                showCloudConsentDialog = true
                            } else {
                                preferencesLoader.setPersonalCloudSyncEnabled(true)
                                runCatching { SyncWorker.schedule(context) }
                                if (!state.syncRulesEnabled) {
                                    viewModel.toggleSyncRules()
                                }
                                refreshCloudSyncState()
                                isSyncHubExpanded = true
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Cloud Connected mode enabled")
                                }
                            }
                        },
                        isSyncHubExpanded = isSyncHubExpanded,
                        onToggleSyncHubExpanded = { isSyncHubExpanded = !isSyncHubExpanded },
                        operationModeLabel = operationModeLabel,
                        isPairedWithConsole = isPairedWithConsole,
                        pairedDeviceId = pairedDeviceId,
                        isVaultUnlocked = isVaultUnlocked,
                        formattedLastSynced = formattedLastSynced,
                        hasPreSyncBackup = hasPreSyncBackup,
                        formattedPreSyncBackupTime = formattedPreSyncBackupTime,
                        signedInEmail = savedVerifiedEmail.ifBlank { state.userEmail },
                        isSyncActionInProgress = isSyncActionInProgress,
                        onOpenSyncHubWeb = { openUrl(context, AMNISHIELD_SYNC_HUB_URL) },
                        onOpenVaultDialog = {
                            if (isVaultUnlocked) {
                                runWithGlobalAntiBypass(
                                    actionTitle = "Verify Before Updating Vault Passphrase",
                                    actionSubtitle = "Verify active protections before changing your Sync Vault Passphrase."
                                ) {
                                    vaultErrorMsg = null
                                    showVaultPassphraseDialog = true
                                }
                            } else {
                                vaultErrorMsg = null
                                showVaultPassphraseDialog = true
                            }
                        },
                        hasCloudSession = hasCloudSession,
                        onOpenCloudSignInDialog = { showCloudSignInDialog = true },
                        policyScopeLabel = cloudPolicyScopeLabel,
                        pinScopeLabel = cloudPinScopeLabel,
                        appliedPolicyVersion = cloudAppliedPolicyVersion,
                        maxDevicesLimit = cloudMaxDevices,
                        deviceDisplayName = cloudDeviceDisplayName,
                        adminPortalEnabled = adminPortalEnabled,
                        onScanQr = { launchQrScanner() },
                        onEnterPin = {
                            pairingPinInput = ""
                            pairingStatusMsg = null
                            isPairingSuccess = false
                            showPairingDialog = true
                        },
                        onSyncNow = {
                            isSyncActionInProgress = true
                            coroutineScope.launch(Dispatchers.IO) {
                                val summary = PolicySyncManager.syncBidirectional(context)
                                withContext(Dispatchers.Main) {
                                    isSyncActionInProgress = false
                                    refreshCloudSyncState()
                                    viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                                    val totalUnified = maxOf(summary.unifiedRulesCount, preferencesLoader.loadUnifiedBlockRules().size)
                                    val msg = if (summary.success) {
                                        summary.message.ifBlank {
                                            "Synced $totalUnified all-in-one, ${summary.schedulesCount} schedules, ${summary.appsCount} apps, ${summary.websitesCount} domains, ${summary.keywordsCount} keywords"
                                        }
                                    } else {
                                        summary.message.ifBlank { "Sync offline. Cached policy active." }
                                    }
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        },
                        onUnlinkDevice = {
                            runWithGlobalAntiBypass(
                                actionTitle = "Verify Before Unlinking Device",
                                actionSubtitle = "Verify active protections before unlinking this device from Sync Hub."
                            ) {
                                preferencesLoader.setConsoleManaged(false)
                                context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit()
                                    .putBoolean("is_paired_with_console", false)
                                    .remove("paired_device_id")
                                    .apply()
                                refreshCloudSyncState()
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Device unlinked from Sync Hub")
                                }
                            }
                        },
                        onOpenPullRules = { showPullRemoteRulesDialog = true },
                        onPushLocalRules = { showPushTargetDialog = true },
                        onRestorePreSyncSnapshot = {
                            runWithGlobalAntiBypass(
                                actionTitle = "Verify Before Restoring Snapshot",
                                actionSubtitle = "Verify your Global Anti-Bypass Protection before restoring the pre-sync rule snapshot."
                            ) {
                                val restored = PolicySyncManager.restorePreSyncSnapshot(context)
                                refreshCloudSyncState()
                                viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (restored) "Restored pre-sync local snapshot ($formattedPreSyncBackupTime)"
                                        else "Could not restore pre-sync local backup"
                                    )
                                }
                            }
                        },
                        onExportBackup = { showBackupScopeDialog = true }
                    )
                }

                // 5. DATA & PRIVACY (SEAMLESS EXPORT & BYPASS-PROTECTED IMPORT)
                item {
                    DataAndPrivacySection(
                        isBusy = isBackupBusy,
                        onExportData = { showBackupScopeDialog = true },
                        onImportData = { startImportFlow() },
                        onPrivacyPolicy = { openUrl(context, Constants.PRIVACY_POLICY_URL) },
                        onDeleteAccount = {
                            hasActivePaidSubscription = premiumManager.hasActivePaidSubscription()
                            showDeleteAccountDialog = true
                        }
                    )
                }

                // 6. ABOUT & INFO
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onAbout)
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(
                                        text = "About & Info",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "App version, mission & open source links",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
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
    }

    // BACKEND 2-STEP EMAIL VERIFICATION DIALOG
    if (showEmailVerificationDialog) {
        val candidateEmail = if (savedVerifiedEmail.isBlank()) email.trim() else ""
        EmailChangeVerificationDialog(
            currentEmail = savedVerifiedEmail,
            initialCandidateEmail = candidateEmail,
            onDismiss = {
                showEmailVerificationDialog = false
                pendingSaveAfterEmailVerification = false
            },
            onEmailVerified = { verifiedNewEmail ->
                showEmailVerificationDialog = false
                email = verifiedNewEmail
                savedVerifiedEmail = verifiedNewEmail
                isCurrentEmailVerified = true
                preferencesLoader.setProfileEmail(verifiedNewEmail, verified = true)

                if (pendingSaveAfterEmailVerification) {
                    pendingSaveAfterEmailVerification = false
                    persistProfileDetails(
                        committedEmail = verifiedNewEmail,
                        emailVerified = true
                    )
                } else {
                    editSnapshotEmail = verifiedNewEmail
                    viewModel.updateProfile(
                        name = name.trim().ifBlank { "Guardian" },
                        email = verifiedNewEmail,
                        bio = bio.trim(),
                        goalMinutes = goalMinutes,
                        profileType = preferencesLoader.resolveGoalTierLabel(goalMinutes),
                        pinEnabled = state.isPinProtectionEnabled,
                        pin = state.profilePin,
                        imageUri = state.profileImageUri,
                        avatarId = state.profileAvatarId
                    )
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Recovery email verified and updated")
                    }
                }
            }
        )
    }

    // GLOBAL ANTI-BYPASS PROTECTION CHALLENGE DIALOG (Import, Sync Overrides, Unlink, Delete)
    val guarded = pendingGuardedAction
    if (guarded != null) {
        RestoreBypassChallengeDialog(
            challenges = guarded.challenges,
            actionTitle = guarded.title,
            actionSubtitle = guarded.subtitle,
            onDismiss = { pendingGuardedAction = null },
            onAllChallengesPassed = {
                val callback = guarded.onAuthorized
                pendingGuardedAction = null
                callback()
            }
        )
    }

    if (showBackupScopeDialog) {
        BackupScopeSelectionDialog(
            onDismiss = { showBackupScopeDialog = false },
            onSelectExportScope = { scope ->
                showBackupScopeDialog = false
                pendingExportScope = scope
                exportBackupLauncher.launch(ProfileBackupManager.createBackupFileName(scope))
            }
        )
    }

    // MODAL BOTTOM SHEET FOR CHANGING PROFILE PICTURE / AVATAR
    if (showAvatarPickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAvatarPickerSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Text(
                    text = "Profile Picture & Avatar",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    onClick = {
                        try {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        } catch (_: Exception) {
                            galleryLauncher.launch("image/*")
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = "Upload photo",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Column {
                            Text(
                                text = "Upload photo from device",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Choose a picture from your gallery",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Guardian avatars",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(PRESET_AVATARS) { avatar ->
                            val isSelected = state.profileAvatarId == avatar.id && state.profileImageUri == null
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        preferencesLoader.setProfileImageUri(null)
                                        preferencesLoader.setProfileAvatarId(avatar.id)
                                        viewModel.updateProfilePicture(imageUri = null, avatarId = avatar.id)
                                        showAvatarPickerSheet = false
                                        if (!preferencesLoader.isStandaloneMode()) {
                                            coroutineScope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    SupabaseRest().syncUserIdentityWithAppId(
                                                        context = context.applicationContext,
                                                        userName = name.trim().ifBlank { "Guardian" },
                                                        avatarId = avatar.id,
                                                        imageUri = ""
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    .padding(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(avatar.gradientColors))
                                        .border(
                                            width = if (isSelected) 3.dp else 0.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = avatar.icon,
                                        contentDescription = avatar.name,
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = avatar.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                if (state.profileImageUri != null || state.profileAvatarId != "avatar_shield") {
                    TextButton(
                        onClick = {
                            preferencesLoader.setProfileImageUri(null)
                            preferencesLoader.setProfileAvatarId("avatar_shield")
                            viewModel.updateProfilePicture(imageUri = null, avatarId = "avatar_shield")
                            showAvatarPickerSheet = false
                            if (!preferencesLoader.isStandaloneMode()) {
                                coroutineScope.launch(Dispatchers.IO) {
                                    runCatching {
                                        SupabaseRest().syncUserIdentityWithAppId(
                                            context = context.applicationContext,
                                            userName = name.trim().ifBlank { "Guardian" },
                                            avatarId = "avatar_shield",
                                            imageUri = ""
                                        )
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Reset avatar",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Reset to default avatar",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    // FIRST-TIME CLOUD CONNECTED DISCLOSURE DIALOG
    if (showCloudConsentDialog) {
        AlertDialog(
            onDismissRequest = { showCloudConsentDialog = false },
            title = {
                Text(
                    text = "Enable Cloud Connected Mode?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "What syncs (end-to-end encrypted on your device before upload):\n" +
                        "• Your blocking rules, schedules, and focus settings\n\n" +
                        "What stays 100% on this device:\n" +
                        "• App usage stats, browsing history, and screen content\n\n" +
                        "You can switch back to Local / Private mode (100% offline) anytime.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        cloudConsentPrefs.edit().putBoolean("accepted", true).apply()
                        showCloudConsentDialog = false
                        runWithGlobalAntiBypass(
                            actionTitle = "Switch to Cloud Connected Mode",
                            actionSubtitle = "Verify active protections before enabling Cloud Sync."
                        ) {
                            preferencesLoader.setPersonalCloudSyncEnabled(true)
                            runCatching { SyncWorker.schedule(context) }
                            if (!state.syncRulesEnabled) {
                                viewModel.toggleSyncRules()
                            }
                            refreshCloudSyncState()
                            isSyncHubExpanded = true
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar("Cloud Connected mode enabled")
                            }
                        }
                    }
                ) {
                    Text("Enable Cloud Mode")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloudConsentDialog = false }) {
                    Text("Stay Local")
                }
            }
        )
    }

    // REDEEM SUPPORTER LICENSE KEY DIALOG
    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "Activate Supporter Pass",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Paste your cryptographic license key. Verification runs 100% offline on-device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = licenseInput,
                        onValueChange = {
                            licenseInput = it
                            licenseErrorMsg = null
                        },
                        label = { Text("License key") },
                        placeholder = { Text("Paste Base64 license key...") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        trailingIcon = {
                            IconButton(onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clipData = clipboard?.primaryClip
                                if (clipData != null && clipData.itemCount > 0) {
                                    licenseInput = clipData.getItemAt(0).text?.toString() ?: ""
                                    licenseErrorMsg = null
                                }
                            }) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste from clipboard")
                            }
                        }
                    )
                    if (licenseErrorMsg != null) {
                        Text(
                            text = licenseErrorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = licenseInput.trim()
                        if (trimmed.isNotBlank()) {
                            val success = premiumManager.redeemLicenseKey(trimmed)
                            if (success) {
                                isPremiumActive = true
                                hasActivePaidSubscription = premiumManager.hasActivePaidSubscription()
                                viewModel.refreshProfileFromStorage(context)
                                showLicenseDialog = false
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Supporter Pass activated")
                                }
                            } else {
                                licenseErrorMsg = "Invalid or expired license signature. Please verify your key."
                            }
                        }
                    },
                    enabled = licenseInput.isNotBlank(),
                    shape = CircleShape
                ) {
                    Text("Verify & activate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLicenseDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // PAIRING 6-DIGIT PIN DIALOG
    if (showPairingDialog && adminPortalEnabled) {
        PairingPinDialog(
            pinInput = pairingPinInput,
            onPinInputChange = { pairingPinInput = it },
            isBusy = isPairingInProgress,
            statusMessage = pairingStatusMsg,
            isSuccess = isPairingSuccess,
            onLaunchQrScanner = {
                showPairingDialog = false
                launchQrScanner()
            },
            onConnect = {
                if (pairingPinInput.length == 6) {
                    claimPairingPinNow(pairingPinInput)
                }
            },
            onDismiss = { showPairingDialog = false },
            adminPortalEnabled = adminPortalEnabled
        )
    }

    // E2EE SYNC VAULT PASSPHRASE DIALOG
    if (showPushTargetDialog) {
        fun executePushWithTarget(target: PolicySyncManager.PushTarget) {
            showPushTargetDialog = false
            isSyncActionInProgress = true
            coroutineScope.launch(Dispatchers.IO) {
                val ok = PolicySyncManager.pushLocalPolicyToCloud(context, target)
                withContext(Dispatchers.Main) {
                    isSyncActionInProgress = false
                    refreshCloudSyncState()
                    viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                    snackbarHostState.showSnackbar(
                        if (ok) {
                            if (target == PolicySyncManager.PushTarget.DEVICE_CUSTOM) {
                                "Saved custom rules for this phone to Cloud Sync Hub"
                            } else {
                                "Pushed rules to Shared Policy on Cloud Sync Hub"
                            }
                        } else {
                            "Unable to push rules. Sign in or unlock Sync Vault Passphrase first."
                        }
                    )
                }
            }
        }
        PushLocalRulesTargetDialog(
            isConsoleManaged = isConsoleManaged,
            isBusy = isSyncActionInProgress,
            onPushShared = { executePushWithTarget(PolicySyncManager.PushTarget.SHARED_GLOBAL) },
            onPushCustomDevice = { executePushWithTarget(PolicySyncManager.PushTarget.DEVICE_CUSTOM) },
            onDismiss = { showPushTargetDialog = false }
        )
    }

    if (showVaultPassphraseDialog) {
        VaultPassphraseDialog(
            isVaultUnlocked = isVaultUnlocked,
            isBusy = isVaultUnlocking,
            errorMessage = vaultErrorMsg,
            hasCloudSession = hasCloudSession,
            onOpenSignIn = {
                showVaultPassphraseDialog = false
                showCloudSignInDialog = true
            },
            onUnlock = { passphrase ->
                isVaultUnlocking = true
                vaultErrorMsg = null
                coroutineScope.launch(Dispatchers.IO) {
                    val ok = PolicySyncManager.initializeOrUnlockVault(context, passphrase)
                    withContext(Dispatchers.Main) {
                        isVaultUnlocking = false
                        if (ok) {
                            refreshCloudSyncState()
                            showVaultPassphraseDialog = false
                            snackbarHostState.showSnackbar("Zero-Knowledge E2EE Sync Vault unlocked")
                        } else {
                            vaultErrorMsg = "Could not unlock vault. Check your passphrase or sign in first."
                        }
                    }
                }
            },
            onDismiss = { showVaultPassphraseDialog = false }
        )
    }

    // CLOUD ACCOUNT SIGN-IN DIALOG (PASSWORD OR EMAIL OTP)
    if (showCloudSignInDialog) {
        CloudAccountSignInDialog(
            initialEmail = savedVerifiedEmail.ifBlank { state.userEmail },
            onDismiss = { showCloudSignInDialog = false },
            onAuthenticated = { resolvedEmail ->
                savedVerifiedEmail = resolvedEmail
                isCurrentEmailVerified = true
                if (!isEditingDetails) {
                    email = resolvedEmail
                }
                showCloudSignInDialog = false
                refreshCloudSyncState()
                viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        val rest = SupabaseRest()
                        val sess = PolicySyncManager.resolveActiveSession(context, rest)
                        val prof = if (sess != null) runCatching { rest.fetchProfile(sess) }.getOrNull() else null
                        if (prof != null) {
                            preferencesLoader.setDeveloperAdmin(prof.isDeveloperAdmin)
                        }
                    }
                    refreshCloudSyncState()
                    snackbarHostState.showSnackbar("Signed in to Cloud Sync as $resolvedEmail")
                }
            }
        )
    }

    // MANDATORY USER WARNING DIALOG FOR PULL / FORCE APPLY REMOTE RULES (PROTECTED BY GLOBAL ANTI-BYPASS)
    if (showPullRemoteRulesDialog) {
        PullRemoteRulesWarningDialog(
            isBusy = isSyncActionInProgress,
            onDismiss = { showPullRemoteRulesDialog = false },
            onForceApply = {
                showPullRemoteRulesDialog = false
                runWithGlobalAntiBypass(
                    actionTitle = "Verify Before Force Apply",
                    actionSubtitle = "Verify your Global Anti-Bypass Protection before overwriting local rules with remote cloud rules."
                ) {
                    isSyncActionInProgress = true
                    coroutineScope.launch(Dispatchers.IO) {
                        val summary = PolicySyncManager.forcePullAndApply(
                            context,
                            PolicySyncManager.ApplyMode.FORCE_REPLACE
                        )
                        withContext(Dispatchers.Main) {
                            isSyncActionInProgress = false
                            refreshCloudSyncState()
                            viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                            val msg = if (summary.success) {
                                "Force Applied remote rules (${summary.schedulesCount} schedules, ${summary.unifiedRulesCount} all-in-one, ${summary.appsCount} apps, ${summary.websitesCount} domains, ${summary.keywordsCount} keywords). Snapshot saved."
                            } else {
                                summary.message.ifBlank { "Unable to pull remote rules. Sign in or pair first." }
                            }
                            snackbarHostState.showSnackbar(msg)
                        }
                    }
                }
            },
            onMergeApply = {
                showPullRemoteRulesDialog = false
                isSyncActionInProgress = true
                coroutineScope.launch(Dispatchers.IO) {
                    val summary = PolicySyncManager.syncNow(context, PolicySyncManager.ApplyMode.MERGE)
                    withContext(Dispatchers.Main) {
                        isSyncActionInProgress = false
                        refreshCloudSyncState()
                        viewModel.bindPersistence(context.applicationContext, preferencesLoader)
                        val totalUnified = maxOf(summary.unifiedRulesCount, preferencesLoader.loadUnifiedBlockRules().size)
                        val msg = if (summary.success) {
                            "Merged remote rules ($totalUnified all-in-one, ${summary.schedulesCount} schedules, ${summary.appsCount} apps, ${summary.websitesCount} domains, ${summary.keywordsCount} keywords)."
                        } else {
                            summary.message.ifBlank { "Unable to merge remote rules. Sign in or pair first." }
                        }
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }
        )
    }

    // DELETE ACCOUNT & PURGE DATA GUARD DIALOG (Paid Subscription Block + Risk Warning + Global Anti-Bypass)
    if (showDeleteAccountDialog) {
        AccountDeletionGuardDialog(
            hasActivePaidSubscription = hasActivePaidSubscription,
            onManageSubscription = {
                val manageUrl = if (BuildConfig.IS_PLAYSTORE) {
                    "https://play.google.com/store/account/subscriptions"
                } else {
                    AMNISHIELD_SYNC_HUB_URL
                }
                openUrl(context, manageUrl)
            },
            onOpenDeletionPortal = {
                runWithGlobalAntiBypass(
                    actionTitle = "Verify Before Opening Deletion Portal",
                    actionSubtitle = "Verify your Global Anti-Bypass Protection before opening the account deletion portal."
                ) {
                    openUrl(context, Constants.DATA_DELETION_URL)
                }
            },
            onConfirmDelete = {
                showDeleteAccountDialog = false
                runWithGlobalAntiBypass(
                    actionTitle = "Verify Before Deleting Account",
                    actionSubtitle = "Verify your Global Anti-Bypass Protection before permanently deleting your account and purging local data."
                ) {
                    coroutineScope.launch(Dispatchers.IO) {
                        val rest = SupabaseRest()
                        val activeSession = PolicySyncManager.resolveActiveSession(context, rest)
                        val cloudDeleted = if (activeSession != null) {
                            runCatching { rest.deleteAccount(activeSession) }.getOrDefault(false)
                        } else {
                            false
                        }
                        PolicySyncManager.clearSessionOnSignOut(context)
                        preferencesLoader.setProfileName("Guardian")
                        preferencesLoader.setProfileEmail("", verified = false)
                        preferencesLoader.setProfileBio("")
                        preferencesLoader.setProfileImageUri(null)
                        preferencesLoader.setProfileAvatarId("avatar_shield")
                        preferencesLoader.setConsoleManaged(false)
                        preferencesLoader.setStandaloneMode()
                        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit()
                            .putBoolean("is_paired_with_console", false)
                            .remove("paired_device_id")
                            .apply()

                        withContext(Dispatchers.Main) {
                            name = "Guardian"
                            email = ""
                            savedVerifiedEmail = ""
                            isCurrentEmailVerified = false
                            bio = ""
                            isEditingDetails = false
                            refreshCloudSyncState()
                            viewModel.refreshProfileFromStorage(context)
                            onGoogleSignOut()
                            val msg = if (cloudDeleted) {
                                "Cloud account and local profile permanently deleted"
                            } else {
                                "Local profile purged and account unlinked"
                            }
                            snackbarHostState.showSnackbar(msg)
                        }
                    }
                }
            },
            onDismiss = { showDeleteAccountDialog = false }
        )
    }
}

@Composable
private fun HeroIdentitySection(
    displayName: String,
    tierBadgeLabel: String = "Free",
    guardianLevel: Int,
    guardianRank: String,
    shortAppId: String,
    appIdCopied: Boolean,
    profileBitmap: ImageBitmap?,
    avatarId: String,
    isFounderBadgeVisible: Boolean,
    streakDays: Int,
    shieldScore: Int,
    filteredHits: Int,
    onAvatarClick: () -> Unit,
    onCopyAppId: () -> Unit
) {
    val selectedPreset = remember(avatarId) {
        PRESET_AVATARS.find { it.id == avatarId }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Avatar circle (80.dp) with camera edit indicator
        Box(
            modifier = Modifier
                .size(84.dp)
                .clickable(onClick = onAvatarClick)
                .testTag("profile_avatar_button"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                when {
                    profileBitmap != null -> {
                        Image(
                            bitmap = profileBitmap,
                            contentDescription = "Profile photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    avatarId == "avatar_shield" -> {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "Shield avatar",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                    selectedPreset != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.linearGradient(selectedPreset.gradientColors)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = selectedPreset.icon,
                                contentDescription = selectedPreset.name,
                                tint = Color.White,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                    else -> {
                        Text(
                            text = displayName.take(2).uppercase(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoCamera,
                    contentDescription = "Change profile photo",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("hero_display_name")
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = tierBadgeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = "Level $guardianLevel · $guardianRank",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        if (isFounderBadgeVisible) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WorkspacePremium,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Verified Founder",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // App ID copy pill
        Surface(
            onClick = onCopyAppId,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.testTag("copy_app_id_btn")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Fingerprint,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = shortAppId,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = if (appIdCopied) Icons.Default.Check else Icons.Outlined.ContentCopy,
                    contentDescription = if (appIdCopied) "Copied" else "Copy App ID",
                    tint = if (appIdCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        // Unified 3-column Tonal Stats Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfileStatTile(
                value = "$streakDays ${if (streakDays == 1) "day" else "days"}",
                label = "Focus streak",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            ProfileStatTile(
                value = "$shieldScore%",
                label = "Shield score",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            ProfileStatTile(
                value = "$filteredHits",
                label = "Filtered hits",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun ProfileStatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DailyScreenTimeGoalSection(
    goalMinutes: Int,
    tierLabel: String,
    onGoalPreviewChanged: (Int) -> Unit,
    onGoalCommitted: (Int) -> Unit
) {
    val formattedGoal = remember(goalMinutes) { formatProfileGoalDuration(goalMinutes) }
    val presets = remember { listOf(60 to "1h", 120 to "2h", 180 to "3h", 240 to "4h", 360 to "6h") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Daily screen time goal",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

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
                            text = tierLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { onGoalCommitted((goalMinutes - 15).coerceIn(30, 480)) },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("goal_decrement_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Remove,
                                contentDescription = "Decrease daily goal",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = formattedGoal,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .testTag("goal_value_pill")
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { onGoalCommitted((goalMinutes + 15).coerceIn(30, 480)) },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("goal_increment_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Increase daily goal",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Slider(
                    value = goalMinutes.toFloat().coerceIn(30f, 480f),
                    onValueChange = { raw ->
                        val snapped = ((raw / 15f).roundToInt() * 15).coerceIn(30, 480)
                        onGoalPreviewChanged(snapped)
                    },
                    onValueChangeFinished = {
                        onGoalCommitted(goalMinutes)
                    },
                    valueRange = 30f..480f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_goal_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { (mins, label) ->
                        val isSelected = goalMinutes == mins
                        Surface(
                            onClick = { onGoalCommitted(mins) },
                            shape = CircleShape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = if (isSelected) {
                                BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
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
    }
}

@Composable
private fun PersonalDetailsSection(
    isEditing: Boolean,
    isLocalPrivateMode: Boolean = false,
    displayName: String,
    onDisplayNameChange: (String) -> Unit,
    username: String = "",
    onUsernameChange: (String) -> Unit = {},
    email: String,
    savedEmail: String,
    isEmailVerified: Boolean,
    onEmailChange: (String) -> Unit,
    motto: String,
    onMottoChange: (String) -> Unit,
    onToggleEdit: () -> Unit,
    onRequestEmailVerification: () -> Unit,
    saveFeedbackActive: Boolean = false,
    onSaveChanges: () -> Unit = {}
) {
    val hasExistingEmail = savedEmail.isNotBlank()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Personal details",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextButton(
                onClick = onToggleEdit,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("edit_personal_details_btn")
            ) {
                Icon(
                    imageVector = if (isEditing) Icons.Default.Close else Icons.Outlined.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (isEditing) "Cancel" else "Edit",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ProfileDetailField(
                    label = "Display name",
                    value = displayName,
                    onValueChange = onDisplayNameChange,
                    icon = Icons.Outlined.Person,
                    placeholder = "Guardian",
                    readOnly = !isEditing,
                    testTag = "profile_display_name_input"
                )

                if (!isLocalPrivateMode) {
                    ProfileDetailField(
                        label = "Username",
                        value = username,
                        onValueChange = onUsernameChange,
                        icon = Icons.Outlined.AlternateEmail,
                        placeholder = if (isEditing) "Choose a handle" else "No username set",
                        readOnly = !isEditing,
                        testTag = "profile_username_input"
                    )
                }

                if (!isLocalPrivateMode) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Recovery email",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isEmailVerified && savedEmail.isNotBlank()) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = "Verified",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }

                            if (isEditing) {
                                Surface(
                                    onClick = onRequestEmailVerification,
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.testTag("change_or_verify_email_btn")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (hasExistingEmail) Icons.Outlined.VerifiedUser else Icons.Outlined.MarkEmailRead,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (hasExistingEmail) "Verify to change" else "Verify with code",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        ProfileDetailFieldBox(
                            value = email,
                            onValueChange = onEmailChange,
                            icon = Icons.Outlined.Mail,
                            placeholder = if (isEditing) "name@domain.com" else "Not set",
                            readOnly = !isEditing || hasExistingEmail,
                            showEditingSurface = isEditing && !hasExistingEmail,
                            keyboardType = KeyboardType.Email,
                            onLockedClick = if (isEditing && hasExistingEmail) onRequestEmailVerification else null,
                            testTag = "profile_email_input"
                        )

                        if (isEditing && hasExistingEmail) {
                            Text(
                                text = "Requires a verification code sent to your current email before editing, then a second code to confirm your new email.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = isEditing,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Button(
                        onClick = onSaveChanges,
                        enabled = !saveFeedbackActive,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("save_profile_changes_btn")
                    ) {
                        Text(
                            text = if (saveFeedbackActive) "Changes saved" else "Save changes",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileDetailField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    icon: ImageVector,
    placeholder: String,
    readOnly: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    testTag: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ProfileDetailFieldBox(
            value = value,
            onValueChange = onValueChange,
            icon = icon,
            placeholder = placeholder,
            readOnly = readOnly,
            showEditingSurface = !readOnly,
            keyboardType = keyboardType,
            onLockedClick = null,
            testTag = testTag
        )
    }
}

@Composable
private fun ProfileDetailFieldBox(
    value: String,
    onValueChange: (String) -> Unit,
    icon: ImageVector,
    placeholder: String,
    readOnly: Boolean,
    showEditingSurface: Boolean,
    keyboardType: KeyboardType,
    onLockedClick: (() -> Unit)?,
    testTag: String
) {
    var isFocused by remember { mutableStateOf(false) }

    val containerColor = if (showEditingSurface) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val borderColor = when {
        showEditingSurface && isFocused -> MaterialTheme.colorScheme.primary
        showEditingSurface -> MaterialTheme.colorScheme.outlineVariant
        onLockedClick != null -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        else -> Color.Transparent
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onLockedClick != null) {
                    Modifier.clickable(onClick = onLockedClick)
                } else {
                    Modifier
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    readOnly = readOnly,
                    enabled = !readOnly,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = keyboardType,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                        .testTag(testTag)
                )
            }
            if (onLockedClick != null) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = "Verify email to edit",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SyncAndPassSection(
    isPremiumActive: Boolean,
    isFounderActive: Boolean,
    founderName: String,
    isPassExpanded: Boolean,
    onTogglePassExpanded: () -> Unit,
    onRedeemKey: () -> Unit,
    onManagePass: () -> Unit,
    isGoogleSignedIn: Boolean,
    googleEmail: String,
    onGoogleAction: () -> Unit,
    isLocalPrivateMode: Boolean,
    isConsoleManaged: Boolean,
    onSelectLocalPrivate: () -> Unit,
    onSelectCloudConnected: () -> Unit,
    isSyncHubExpanded: Boolean,
    onToggleSyncHubExpanded: () -> Unit,
    operationModeLabel: String,
    isPairedWithConsole: Boolean,
    pairedDeviceId: String?,
    isVaultUnlocked: Boolean,
    formattedLastSynced: String,
    hasPreSyncBackup: Boolean,
    formattedPreSyncBackupTime: String,
    signedInEmail: String,
    isSyncActionInProgress: Boolean,
    onOpenSyncHubWeb: () -> Unit,
    onOpenVaultDialog: () -> Unit,
    onScanQr: () -> Unit,
    onEnterPin: () -> Unit,
    onSyncNow: () -> Unit,
    onUnlinkDevice: () -> Unit,
    onOpenPullRules: () -> Unit,
    onPushLocalRules: () -> Unit,
    onRestorePreSyncSnapshot: () -> Unit,
    hasCloudSession: Boolean = false,
    onOpenCloudSignInDialog: () -> Unit = {},
    policyScopeLabel: String = "Shared",
    pinScopeLabel: String = "None",
    appliedPolicyVersion: Long = 0L,
    maxDevicesLimit: Int = PolicySyncManager.MAX_PAIRED_DEVICES,
    deviceDisplayName: String = "This Phone",
    adminPortalEnabled: Boolean = FeatureGates.isAdminPortalEnabled(),
    onExportBackup: () -> Unit = {}
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isPassExpanded) 180f else 0f,
        label = "supporter_pass_chevron"
    )

    val passSubtitle = when {
        isFounderActive -> "Founder Pass · ${founderName.ifBlank { "Active" }}"
        isPremiumActive -> "Active · Verified on-device"
        else -> "Community Edition · Free & open-source"
    }
    val passDescription = when {
        isFounderActive -> "Your Founder Pass is verified on-device, unlocking custom locks, anti-uninstall defense, and the Founder Obsidian theme."
        isPremiumActive -> "Offline ECDSA license verified. On-device Pro locks and Zero-Knowledge Cloud Sync are unlocked."
        else -> "AmniShield core blockers are free forever. Optional Supporter Passes fund independent privacy engineering and unlock Pro locks & Cloud Sync."
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Sync & pass",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            com.alhaq.amnishield.ui.components.BetaBadge()
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Supporter Pass (Expandable)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onTogglePassExpanded)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WorkspacePremium,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Supporter Pass",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = passSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isPremiumActive || isFounderActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        Icon(
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = if (isPassExpanded) "Collapse" else "Expand",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.rotate(chevronRotation)
                        )
                    }

                    AnimatedVisibility(visible = isPassExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = passDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!(isPremiumActive || isFounderActive)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = onRedeemKey,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 42.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Key,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Redeem key",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = onManagePass,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 42.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Get pass",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Google Account Row (Play Store only — hidden in F-Droid FOSS builds)
                if (com.alhaq.amnishield.BuildConfig.IS_PLAYSTORE) {
                    SectionCardDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.padding(end = 8.dp)) {
                                Text(
                                    text = "Google Account",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isGoogleSignedIn) {
                                        googleEmail.ifBlank { "Linked" }
                                    } else {
                                        "Not linked"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = onGoogleAction,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                        ) {
                            Text(
                                text = if (isGoogleSignedIn) "Sign out" else "Link",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // 4. Sync Hub (Grayed out in Local / Private mode; Active expandable in Cloud Connected mode)
                SyncHubSectionRow(
                    isLocalPrivateMode = isLocalPrivateMode,
                    isExpanded = isSyncHubExpanded,
                    onToggleExpanded = onToggleSyncHubExpanded,
                    operationModeLabel = operationModeLabel,
                    isPairedWithConsole = isPairedWithConsole,
                    pairedDeviceId = pairedDeviceId,
                    isVaultUnlocked = isVaultUnlocked,
                    formattedLastSynced = formattedLastSynced,
                    hasPreSyncBackup = hasPreSyncBackup,
                    formattedPreSyncBackupTime = formattedPreSyncBackupTime,
                    signedInEmail = signedInEmail,
                    isSyncActionInProgress = isSyncActionInProgress,
                    onOpenSyncHubWeb = onOpenSyncHubWeb,
                    onOpenVaultDialog = onOpenVaultDialog,
                    onScanQr = onScanQr,
                    onEnterPin = onEnterPin,
                    onSyncNow = onSyncNow,
                    onUnlinkDevice = onUnlinkDevice,
                    onOpenPullRules = onOpenPullRules,
                    onPushLocalRules = onPushLocalRules,
                    onRestorePreSyncSnapshot = onRestorePreSyncSnapshot,
                    hasCloudSession = hasCloudSession,
                    onOpenCloudSignInDialog = onOpenCloudSignInDialog,
                    policyScopeLabel = policyScopeLabel,
                    pinScopeLabel = pinScopeLabel,
                    appliedPolicyVersion = appliedPolicyVersion,
                    onExportBackup = onExportBackup,
                    maxDevicesLimit = maxDevicesLimit,
                    deviceDisplayName = deviceDisplayName,
                    adminPortalEnabled = adminPortalEnabled
                )
            }
        }
    }
}

@Composable
private fun DataAndPrivacySection(
    isBusy: Boolean,
    onExportData: () -> Unit,
    onImportData: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Data & privacy",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                DataPrivacyRow(
                    icon = Icons.Outlined.Download,
                    iconTint = MaterialTheme.colorScheme.primary,
                    title = "Export data (JSON)",
                    titleColor = MaterialTheme.colorScheme.onSurface,
                    subtitle = "Rules, telemetry, and profile snapshot",
                    trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    trailingTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !isBusy,
                    onClick = onExportData,
                    testTag = "export_json_btn"
                )

                SectionCardDivider()

                DataPrivacyRow(
                    icon = Icons.Outlined.Upload,
                    iconTint = MaterialTheme.colorScheme.primary,
                    title = "Import data (JSON)",
                    titleColor = MaterialTheme.colorScheme.onSurface,
                    subtitle = "Restore rules, schedules, telemetry, and profile",
                    trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    trailingTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !isBusy,
                    onClick = onImportData,
                    testTag = "import_json_btn"
                )

                SectionCardDivider()

                DataPrivacyRow(
                    icon = Icons.Outlined.Policy,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    title = "Privacy policy",
                    titleColor = MaterialTheme.colorScheme.onSurface,
                    subtitle = null,
                    trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                    trailingTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = true,
                    onClick = onPrivacyPolicy,
                    testTag = "privacy_policy_btn"
                )

                SectionCardDivider()

                DataPrivacyRow(
                    icon = Icons.Outlined.DeleteOutline,
                    iconTint = MaterialTheme.colorScheme.error,
                    title = "Delete account & purge data",
                    titleColor = MaterialTheme.colorScheme.error,
                    subtitle = "Permanently delete cloud account and wipe local profile",
                    trailingIcon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    trailingTint = MaterialTheme.colorScheme.error,
                    enabled = !isBusy,
                    onClick = onDeleteAccount,
                    testTag = "delete_account_btn"
                )
            }
        }
    }
}

@Composable
private fun DataPrivacyRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    titleColor: Color,
    subtitle: String?,
    trailingIcon: ImageVector,
    trailingTint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = trailingTint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SectionCardDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
}

private fun formatProfileGoalDuration(minutes: Int): String {
    val safe = minutes.coerceAtLeast(15)
    val hrs = safe / 60
    val rem = safe % 60
    return when {
        hrs == 0 -> "${rem}m"
        rem == 0 -> "${hrs}h"
        else -> "${hrs}h ${rem}m"
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
    }
}

@Preview(showBackground = true, name = "Profile & Identity - Emerald Light")
@Composable
private fun ProfileScreenLightPreview() {
    AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                HeroIdentitySection(
                    displayName = "Guardian",
                    guardianLevel = 4,
                    guardianRank = "Apprentice Guardian",
                    shortAppId = "AMNI-ANDR-41EA",
                    appIdCopied = false,
                    profileBitmap = null,
                    avatarId = "avatar_shield",
                    isFounderBadgeVisible = false,
                    streakDays = 1,
                    shieldScore = 50,
                    filteredHits = 326,
                    onAvatarClick = {},
                    onCopyAppId = {}
                )
                DailyScreenTimeGoalSection(
                    goalMinutes = 180,
                    tierLabel = "Balanced Digital Life",
                    onGoalPreviewChanged = {},
                    onGoalCommitted = {}
                )
                PersonalDetailsSection(
                    isEditing = false,
                    displayName = "Guardian",
                    onDisplayNameChange = {},
                    email = "",
                    savedEmail = "",
                    isEmailVerified = false,
                    onEmailChange = {},
                    motto = "",
                    onMottoChange = {},
                    onToggleEdit = {},
                    onRequestEmailVerification = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Profile & Identity - Cosmic Dark")
@Composable
private fun ProfileScreenDarkPreview() {
    AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                SyncAndPassSection(
                    isPremiumActive = true,
                    isFounderActive = false,
                    founderName = "",
                    isPassExpanded = true,
                    onTogglePassExpanded = {},
                    onRedeemKey = {},
                    onManagePass = {},
                    isGoogleSignedIn = false,
                    googleEmail = "",
                    onGoogleAction = {},
                    isLocalPrivateMode = false,
                    isConsoleManaged = false,
                    onSelectLocalPrivate = {},
                    onSelectCloudConnected = {},
                    isSyncHubExpanded = true,
                    onToggleSyncHubExpanded = {},
                    operationModeLabel = "Cloud Sync",
                    isPairedWithConsole = false,
                    pairedDeviceId = null,
                    isVaultUnlocked = false,
                    formattedLastSynced = "Never synced",
                    hasPreSyncBackup = false,
                    formattedPreSyncBackupTime = "",
                    signedInEmail = "user@amnishield.com",
                    isSyncActionInProgress = false,
                    onOpenSyncHubWeb = {},
                    onOpenVaultDialog = {},
                    onScanQr = {},
                    onEnterPin = {},
                    onSyncNow = {},
                    onUnlinkDevice = {},
                    onOpenPullRules = {},
                    onPushLocalRules = {},
                    onRestorePreSyncSnapshot = {}
                )
                DataAndPrivacySection(
                    isBusy = false,
                    onExportData = {},
                    onImportData = {},
                    onPrivacyPolicy = {},
                    onDeleteAccount = {}
                )
            }
        }
    }
}
