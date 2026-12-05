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
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.security.RestoreBypassProtectionResolver
import com.alhaq.amnishield.ui.components.EmailChangeVerificationDialog
import com.alhaq.amnishield.ui.components.RestoreBypassChallengeDialog
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.GuardianStatsEngine
import com.alhaq.amnishield.utils.ProfileBackupManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: AmniShieldState,
    viewModel: AmniShieldViewModel,
    isGoogleSignedIn: Boolean,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onBack: () -> Unit = {},
    showTopAppBar: Boolean = true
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
    var showEmailVerificationDialog by remember { mutableStateOf(false) }
    var pendingSaveAfterEmailVerification by remember { mutableStateOf(false) }

    // Premium & Founder state
    var isPremiumActive by remember(state.isPremiumUser) { mutableStateOf(premiumManager.isPremium()) }
    var isFounderActive by remember(state.isFounderPassActive) { mutableStateOf(premiumManager.isFounderPassActive()) }
    val founderName = remember(state.founderSupporterName) { preferencesLoader.getFounderSupporterName() }
    var isPassExpanded by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var licenseInput by remember { mutableStateOf("") }
    var licenseErrorMsg by remember { mutableStateOf<String?>(null) }

    // Copy App ID feedback
    val shortAppId = remember(preferencesLoader) { preferencesLoader.getShortAppId() }
    var appIdCopied by remember { mutableStateOf(false) }

    // Sheets & Dialogs
    var showAvatarPickerSheet by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var isBackupBusy by remember { mutableStateOf(false) }
    var pendingRestoreChallenges by remember { mutableStateOf<List<BypassProtectionChallenge>?>(null) }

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

    // Hydrate fresh profile state when entering screen
    LaunchedEffect(Unit) {
        viewModel.refreshProfileFromStorage(context)
        isPremiumActive = premiumManager.isPremium()
        isFounderActive = premiumManager.isFounderPassActive()
        savedVerifiedEmail = preferencesLoader.getProfileEmail()
        isCurrentEmailVerified = preferencesLoader.isProfileEmailVerified(savedVerifiedEmail)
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
            delay(700L)
            saveFeedbackActive = false
            isEditingDetails = false
            snackbarHostState.showSnackbar("Profile changes saved")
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
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    ProfileBackupManager.exportBackupToUri(context, uri)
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
        coroutineScope.launch {
            val requiredChallenges = withContext(Dispatchers.IO) {
                RestoreBypassProtectionResolver.resolveRequiredChallenges(context)
            }
            if (requiredChallenges.isEmpty()) {
                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "application/zip", "*/*"))
            } else {
                pendingRestoreChallenges = requiredChallenges
            }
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
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.padding(end = 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = tierBadgeLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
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
                        displayName = name,
                        onDisplayNameChange = { name = it },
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
                            pendingSaveAfterEmailVerification = false
                            showEmailVerificationDialog = true
                        }
                    )
                }

                // 4. SYNC & PASS (CONSOLIDATED TONAL CARD)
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
                            if (isGoogleSignedIn) onGoogleSignOut() else onGoogleSignIn()
                        },
                        smartInsightsEnabled = state.smartRecommendationsEnabled,
                        onToggleSmartInsights = {
                            val next = !state.smartRecommendationsEnabled
                            preferencesLoader.setSmartRecommendationsEnabled(next)
                            viewModel.toggleSmartRecommendations()
                        }
                    )
                }

                // 5. DATA & PRIVACY (SEAMLESS EXPORT & BYPASS-PROTECTED IMPORT)
                item {
                    DataAndPrivacySection(
                        isBusy = isBackupBusy,
                        onExportData = {
                            exportBackupLauncher.launch(ProfileBackupManager.createBackupFileName())
                        },
                        onImportData = { startImportFlow() },
                        onPrivacyPolicy = { openUrl(context, Constants.PRIVACY_POLICY_URL) },
                        onDeleteAccount = { showDeleteAccountDialog = true }
                    )
                }

                // 6. BOTTOM PRIMARY SAVE ACTION (VISIBLE ONLY IN EDIT MODE)
                item {
                    AnimatedVisibility(
                        visible = isEditingDetails,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Button(
                            onClick = {
                                val trimmedEmail = email.trim().lowercase()
                                val emailChanged = trimmedEmail != savedVerifiedEmail.trim().lowercase()

                                if (emailChanged && trimmedEmail.isNotBlank()) {
                                    if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Enter a valid recovery email address")
                                        }
                                        return@Button
                                    }
                                    // Require backend OTP code verification before committing new email
                                    pendingSaveAfterEmailVerification = true
                                    showEmailVerificationDialog = true
                                } else {
                                    persistProfileDetails(
                                        committedEmail = savedVerifiedEmail,
                                        emailVerified = isCurrentEmailVerified
                                    )
                                }
                            },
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

    // BYPASS PROTECTION CHALLENGE DIALOG FOR RESTORE / IMPORT
    val activeChallenges = pendingRestoreChallenges
    if (activeChallenges != null) {
        RestoreBypassChallengeDialog(
            challenges = activeChallenges,
            actionTitle = "Verify Bypass Protection",
            actionSubtitle = "Your device has active protection locks. Verify them before importing backup data.",
            onDismiss = { pendingRestoreChallenges = null },
            onAllChallengesPassed = {
                pendingRestoreChallenges = null
                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "application/zip", "*/*"))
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

    // DELETE ACCOUNT & PURGE DATA CONFIRMATION DIALOG
    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Delete account & purge data?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "This will unlink cloud sync tokens, wipe your local display name, recovery email, motto, and custom profile photo, and sign you out.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "For full cloud database removal, open the Deletion Portal or contact support@alhaq.uk.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAccountDialog = false
                        preferencesLoader.setProfileName("Guardian")
                        preferencesLoader.setProfileEmail("", verified = false)
                        preferencesLoader.setProfileBio("")
                        preferencesLoader.setProfileImageUri(null)
                        preferencesLoader.setProfileAvatarId("avatar_shield")
                        preferencesLoader.setConsoleManaged(false)
                        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit()
                            .putBoolean("is_paired_with_console", false)
                            .remove("paired_device_id")
                            .apply()

                        name = "Guardian"
                        email = ""
                        savedVerifiedEmail = ""
                        isCurrentEmailVerified = false
                        bio = ""
                        isEditingDetails = false

                        viewModel.refreshProfileFromStorage(context)
                        onGoogleSignOut()
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Local profile purged and account unlinked")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = CircleShape
                ) {
                    Text("Purge & unlink")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { openUrl(context, Constants.DATA_DELETION_URL) }) {
                        Text("Portal")
                    }
                    TextButton(onClick = { showDeleteAccountDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

@Composable
private fun HeroIdentitySection(
    displayName: String,
    guardianLevel: Int,
    guardianRank: String,
    shortAppId: String,
    appIdCopied: Boolean,
    profileBitmap: androidx.compose.ui.graphics.ImageBitmap?,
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

            // Compact camera badge at bottom-end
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
            Text(
                text = displayName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("hero_display_name")
            )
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
    displayName: String,
    onDisplayNameChange: (String) -> Unit,
    email: String,
    savedEmail: String,
    isEmailVerified: Boolean,
    onEmailChange: (String) -> Unit,
    motto: String,
    onMottoChange: (String) -> Unit,
    onToggleEdit: () -> Unit,
    onRequestEmailVerification: () -> Unit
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
                // Display Name
                ProfileDetailField(
                    label = "Display name",
                    value = displayName,
                    onValueChange = onDisplayNameChange,
                    icon = Icons.Outlined.Person,
                    placeholder = "Guardian",
                    readOnly = !isEditing,
                    testTag = "profile_display_name_input"
                )

                // Recovery Email (with backend verification gate when editing)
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

                    // Existing email is read-only until current email OTP is verified in dialog;
                    // if no email is set, user can type directly and verify before saving.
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

                // Focus Motto / Note
                ProfileDetailField(
                    label = "Focus motto",
                    value = motto,
                    onValueChange = onMottoChange,
                    icon = Icons.Outlined.EditNote,
                    placeholder = if (isEditing) "Write a calm intention..." else "No motto set",
                    readOnly = !isEditing,
                    testTag = "profile_motto_input"
                )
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
    smartInsightsEnabled: Boolean,
    onToggleSmartInsights: () -> Unit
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
        isPremiumActive -> "Offline ECDSA license verified. On-device Pro locks are unlocked, and Cloud Sync will be included when launched."
        else -> "AmniShield core blockers are free forever. Optional Supporter Passes fund independent privacy engineering and unlock Pro locks."
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Sync & pass",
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
                // Supporter Pass (Expandable)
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
                                        text = if (isPremiumActive || isFounderActive) "Manage pass" else "Get pass",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                SectionCardDivider()

                // Google Account Row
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

                SectionCardDivider()

                // Sync Hub (Disabled / Coming Soon)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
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
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Devices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Sync Hub",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                ComingSoonPill()
                            }
                            Text(
                                text = "Unavailable in local-only mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "Unavailable",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                SectionCardDivider()

                // Personal Cloud Sync (Disabled / Coming Soon)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Personal cloud sync",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ComingSoonPill()
                        }
                        Text(
                            text = "Unavailable in local-only mode",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = false,
                        onCheckedChange = null,
                        enabled = false
                    )
                }

                SectionCardDivider()

                // Smart Focus Insights (Active On-Device Switch)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleSmartInsights)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = "Smart focus insights",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "On-device pattern suggestions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = smartInsightsEnabled,
                        onCheckedChange = { onToggleSmartInsights() }
                    )
                }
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
                    subtitle = "Unlink cloud sync and wipe local profile",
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
private fun ComingSoonPill() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Text(
            text = "Coming soon",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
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
                    smartInsightsEnabled = true,
                    onToggleSmartInsights = {}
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
