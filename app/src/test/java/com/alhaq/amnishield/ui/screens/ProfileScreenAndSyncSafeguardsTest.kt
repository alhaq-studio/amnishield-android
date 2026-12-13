package com.alhaq.amnishield.ui.screens

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.data.sync.PolicySyncManager
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.data.sync.SyncCryptoEngine
import com.alhaq.amnishield.ui.components.CloudAccountSignInDialog
import com.alhaq.amnishield.ui.components.SyncHubSectionRow
import com.alhaq.amnishield.ui.components.VaultPassphraseDialog
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.security.AccountEmailLinkPolicy
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.ui.components.extractPairingPinFromQr
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ProfileScreenAndSyncSafeguardsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var loader: SavedPreferencesLoader

    @Before
    fun setUp() {
        context = composeRule.activity
        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("premium_state", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("founder_pass_state", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("security_auth_locks", Context.MODE_PRIVATE).edit().clear().commit()
        loader = SavedPreferencesLoader(context)
    }

    // -------------------------------------------------------------------------
    // Unit & Security Policy Tests
    // -------------------------------------------------------------------------

    @Test
    fun accountEmailLinkPolicy_blocksMismatchedGoogleEmail_whenAlreadySignedInWithEmail() {
        val decision = AccountEmailLinkPolicy.evaluateGoogleLink(
            existingEmail = "guardian@example.com",
            hasExistingEmailAccount = true,
            googleEmail = "other.user@gmail.com"
        )

        assertTrue(decision is AccountEmailLinkPolicy.GoogleLinkDecision.MismatchBlocked)
        val blocked = decision as AccountEmailLinkPolicy.GoogleLinkDecision.MismatchBlocked
        assertEquals("guardian@example.com", blocked.existingEmail)
        assertEquals("other.user@gmail.com", blocked.googleEmail)
        assertTrue(blocked.guidanceMessage.contains("sign out", ignoreCase = true))
        assertTrue(blocked.guidanceMessage.contains("other.user@gmail.com"))
    }

    @Test
    fun accountEmailLinkPolicy_allowsMatchingEmailCaseInsensitive_orWhenNoEmailLinked() {
        val sameEmail = AccountEmailLinkPolicy.evaluateGoogleLink(
            existingEmail = "Guardian@Example.com",
            hasExistingEmailAccount = true,
            googleEmail = "guardian@example.com"
        )
        assertEquals(AccountEmailLinkPolicy.GoogleLinkDecision.Allowed, sameEmail)

        val freshProfile = AccountEmailLinkPolicy.evaluateGoogleLink(
            existingEmail = null,
            hasExistingEmailAccount = false,
            googleEmail = "new.user@gmail.com"
        )
        assertEquals(AccountEmailLinkPolicy.GoogleLinkDecision.Allowed, freshProfile)
    }

    @Test
    fun accountEmailLinkPolicy_resolvesGlobalPinChallenge_whenGlobalMasterPinIsEnabled() {
        loader.setPinCode("4829")
        loader.setPinSecurityEnabled(true)
        loader.setBypassPinLockEnabled(true)

        val challenges = AccountEmailLinkPolicy.resolveGlobalSyncChallenges(context)
        assertTrue(
            "Expected GlobalPin challenge when Master PIN is enabled",
            challenges.any { it is BypassProtectionChallenge.GlobalPin }
        )
    }

    @Test
    fun premiumManager_hasActivePaidSubscription_distinguishesPaidFromFreeAndFounder() {
        val pm = PremiumManager.getInstance(context)
        assertFalse(pm.hasActivePaidSubscription())

        // Regular paid premium flag -> must block account deletion until cancelled
        loader.setPremiumUser(true)
        assertTrue(pm.hasActivePaidSubscription())

        // Founder Pass (early supporter gift) without paid subscription flag should not trigger recurring block
        loader.setPremiumUser(false)
        loader.grantFounderPass(supporterName = "Tester", optInPublic = false)
        assertTrue(pm.isFounderPassActive())
        assertFalse(pm.hasActivePaidSubscription())
    }

    @Test
    fun extractPairingPinFromQr_extractsFromDeepLinkUrlAndRawSixDigits() {
        assertEquals("482910", extractPairingPinFromQr("https://app.amnishield.com/pair?pin=482910"))
        assertEquals("193044", extractPairingPinFromQr("amnishield://pair?token=193044"))
        assertEquals("908172", extractPairingPinFromQr("908172"))
        assertEquals("", extractPairingPinFromQr("https://app.amnishield.com/no-pin"))
    }

    // -------------------------------------------------------------------------
    // ProfileScreen UI, Integration & Security Safeguard Tests
    // -------------------------------------------------------------------------

    @Test
    fun profileScreen_inLocalPrivateMode_graysOutAndLocksSyncHubAndPersonalCloudSync() {
        loader.setStandaloneMode()
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ProfileScreen(
                    state = AmniShieldState(userName = "Guardian", userEmail = ""),
                    viewModel = viewModel,
                    isGoogleSignedIn = false,
                    onGoogleSignIn = {},
                    onGoogleSignOut = {},
                    onBack = {}
                )
            }
        }

        // Scroll to Profile Mode / Sync Hub section
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("sync_hub_row_disabled"))
        composeRule.onNodeWithTag("sync_hub_row_disabled").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_hub_row_active").assertDoesNotExist()
        composeRule.onNodeWithText("Coming soon", substring = true, ignoreCase = true).assertDoesNotExist()

        // Personal cloud sync switch must be OFF and disabled in Local / Private mode
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("personal_cloud_sync_switch"))
        composeRule.onNodeWithTag("personal_cloud_sync_switch")
            .assertIsDisplayed()
            .assertIsOff()
            .assertIsNotEnabled()

        // Switch Profile Mode to Cloud Connected -> Sync Hub & Personal Cloud Sync unlock
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("profile_mode_cloud_btn"))
        composeRule.onNodeWithTag("profile_mode_cloud_btn").performClick()

        assertFalse(loader.isStandaloneMode())
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("sync_hub_row_active"))
        composeRule.onNodeWithTag("sync_hub_row_active").assertIsDisplayed()

        // Switching to Cloud Connected auto-expands Sync Hub showing E2EE vault and Pull/Push controls;
        // Web Admin Console link (`app.amnishield.com`) stays hidden for public users (Path B gate).
        composeRule.onNodeWithTag("open_sync_hub_web_btn").assertDoesNotExist()
        composeRule.onNodeWithText("app.amnishield.com", substring = true).assertDoesNotExist()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("unlock_e2ee_vault_btn"))
        composeRule.onNodeWithTag("unlock_e2ee_vault_btn").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("pull_remote_rules_btn"))
        composeRule.onNodeWithTag("pull_remote_rules_btn").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("push_local_rules_btn"))
        composeRule.onNodeWithTag("push_local_rules_btn").assertIsDisplayed()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("personal_cloud_sync_switch"))
        composeRule.onNodeWithTag("personal_cloud_sync_switch").assertIsEnabled()
    }

    @Test
    fun profileScreen_remoteRuleActions_requireWarningModalAndGlobalAntiBypassProtection() {
        loader.setPersonalCloudSyncEnabled(true)
        loader.setPinCode("4829")
        loader.setPinSecurityEnabled(true)
        loader.setBypassPinLockEnabled(true)
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ProfileScreen(
                    state = AmniShieldState(userName = "Guardian", userEmail = "guardian@example.com"),
                    viewModel = viewModel,
                    isGoogleSignedIn = true,
                    onGoogleSignIn = {},
                    onGoogleSignOut = {},
                    onBack = {}
                )
            }
        }

        // Expand Sync Hub and tap Pull / Force Apply remote rules
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("sync_hub_row_active"))
        composeRule.onNodeWithTag("sync_hub_row_active").performClick()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("pull_remote_rules_btn"))
        composeRule.onNodeWithTag("pull_remote_rules_btn").performClick()

        // Mandatory Force Apply vs Merge warning dialog appears
        composeRule.onNodeWithText("Pull & Apply Remote Rules?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_force_apply_remote_btn").assertIsDisplayed().performClick()

        // Global Anti-Bypass Protection intercepts before overwrite can execute (resolved asynchronously on Dispatchers.IO)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Global Anti-Bypass PIN", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onAllNodesWithText("Global Anti-Bypass PIN", substring = true)
            .onFirst()
            .assertIsDisplayed()
    }

    @Test
    fun profileScreen_deleteAccount_blocksActivePaidSubscription_andAllowsFreeUserWithRiskWarning() {
        loader.setPremiumUser(true)
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ProfileScreen(
                    state = AmniShieldState(
                        userName = "Guardian",
                        userEmail = "pro@example.com",
                        isPremiumUser = true
                    ),
                    viewModel = viewModel,
                    isGoogleSignedIn = true,
                    onGoogleSignIn = {},
                    onGoogleSignOut = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("delete_account_btn"))
        composeRule.onNodeWithTag("delete_account_btn").performClick()

        // Active paid subscription MUST block deletion and direct user to cancel first
        composeRule.onNodeWithTag("delete_blocked_paid_subscription").assertIsDisplayed()
        composeRule.onNodeWithTag("manage_cancel_subscription_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_account_btn").assertDoesNotExist()
    }

    @Test
    fun profileScreen_deleteAccount_forNonSubscribedUser_showsRiskWarningAndGlobalAntiBypassGate() {
        loader.setPremiumUser(false)
        loader.setPinCode("4829")
        loader.setPinSecurityEnabled(true)
        loader.setBypassPinLockEnabled(true)
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ProfileScreen(
                    state = AmniShieldState(
                        userName = "Guardian",
                        userEmail = "free@example.com",
                        isPremiumUser = false
                    ),
                    viewModel = viewModel,
                    isGoogleSignedIn = false,
                    onGoogleSignIn = {},
                    onGoogleSignOut = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("delete_account_btn"))
        composeRule.onNodeWithTag("delete_account_btn").performClick()

        composeRule.onNodeWithText("cannot be undone", substring = true, ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_account_btn").assertIsDisplayed().performClick()

        // Global Anti-Bypass Protection must gate final account purge (resolved asynchronously on Dispatchers.IO)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Global Anti-Bypass PIN", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onAllNodesWithText("Global Anti-Bypass PIN", substring = true)
            .onFirst()
            .assertIsDisplayed()
    }

    // -------------------------------------------------------------------------
    // SettingsScreen Direct Profile Mode Link & Local/Private Lockdown Tests
    // -------------------------------------------------------------------------

    @Test
    fun settingsScreen_hasDirectProfileModeLink_andDisablesCloudRowsInLocalPrivateMode() {
        loader.setStandaloneMode()
        var navigatedToProfile = false
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                SettingsScreen(
                    state = AmniShieldState(userName = "Guardian"),
                    viewModel = viewModel,
                    onNavigateToProfile = { navigatedToProfile = true },
                    onBackupRestore = {},
                    onReminders = {},
                    onShareCrashLogs = {},
                    onHelpFAQ = {},
                    onAbout = {},
                    onLanguage = {},
                    onSignOut = {},
                    onToggleWebFilter = {},
                    onToggleUsageLimit = {}
                )
            }
        }

        // Direct Profile Mode & Cloud Sync row navigates straight to Profile
        composeRule.onNodeWithTag("settings_profile_mode_row").assertIsDisplayed().performClick()
        assertTrue(navigatedToProfile)

        // Cloud Pull & Push rows must be disabled and grayed out in Local / Private mode
        composeRule.onNodeWithTag("settings_pull_remote_rules_row")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("settings_push_local_rules_row")
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test
    fun settingsScreen_inCloudMode_enablesPullAndPush_andOpensMandatoryWarningModal() {
        loader.setPersonalCloudSyncEnabled(true)
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                SettingsScreen(
                    state = AmniShieldState(userName = "Guardian", userEmail = "cloud@example.com"),
                    viewModel = viewModel,
                    onNavigateToProfile = {},
                    onBackupRestore = {},
                    onReminders = {},
                    onShareCrashLogs = {},
                    onHelpFAQ = {},
                    onAbout = {},
                    onLanguage = {},
                    onSignOut = {},
                    onToggleWebFilter = {},
                    onToggleUsageLimit = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_pull_remote_rules_row")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        composeRule.onNodeWithText("Pull & Apply Remote Rules?").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_force_apply_remote_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_merge_remote_btn").assertIsDisplayed()
    }

    @Test
    fun profileScreen_withoutCloudSession_showsSignInRequiredAndOpensCloudSignInDialog() {
        loader.setPersonalCloudSyncEnabled(true)
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ProfileScreen(
                    state = AmniShieldState(userName = "Guardian", userEmail = "guardian@example.com"),
                    viewModel = viewModel,
                    isGoogleSignedIn = true,
                    onGoogleSignIn = {},
                    onGoogleSignOut = {},
                    onBack = {}
                )
            }
        }

        // Expand Sync Hub
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("sync_hub_row_active"))
        composeRule.onNodeWithTag("sync_hub_row_active").performClick()

        // Without a valid SecureKeyStore session, Sync Hub must show "Sign in required" and the Cloud Sign-In CTA
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("cloud_sign_in_btn"))
        composeRule.onNodeWithText("Sign in required", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_sign_in_btn")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        // Clicking opens CloudAccountSignInDialog with Email Code (OTP) and Password modes
        composeRule.onNodeWithText("Email Code (OTP)").assertIsDisplayed()
        composeRule.onNodeWithText("Password").assertIsDisplayed()
    }

    @Test
    fun syncHubSectionRow_withCloudSession_showsAuthenticatedAndHidesSignInBtn() {
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                SyncHubSectionRow(
                    isLocalPrivateMode = false,
                    isExpanded = true,
                    onToggleExpanded = {},
                    operationModeLabel = "Cloud Connected",
                    isPairedWithConsole = false,
                    pairedDeviceId = null,
                    isVaultUnlocked = false,
                    formattedLastSynced = "Never",
                    hasPreSyncBackup = false,
                    formattedPreSyncBackupTime = "",
                    signedInEmail = "guardian@example.com",
                    isSyncActionInProgress = false,
                    onOpenSyncHubWeb = {},
                    onOpenVaultDialog = {},
                    onScanQr = {},
                    onEnterPin = {},
                    onSyncNow = {},
                    onUnlinkDevice = {},
                    onOpenPullRules = {},
                    onPushLocalRules = {},
                    onRestorePreSyncSnapshot = {},
                    hasCloudSession = true,
                    onOpenCloudSignInDialog = {}
                )
            }
        }

        composeRule.onNodeWithText("Authenticated").assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_sign_in_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("unlock_e2ee_vault_btn").assertIsEnabled()
        composeRule.onNodeWithTag("pull_remote_rules_btn").assertIsEnabled()
        composeRule.onNodeWithTag("push_local_rules_btn").assertIsEnabled()
    }

    @Test
    fun syncHubSectionRow_withoutCloudSession_showsSignInCtaAndKeepsRemoteRuleActionsAccessible() {
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                SyncHubSectionRow(
                    isLocalPrivateMode = false,
                    isExpanded = true,
                    onToggleExpanded = {},
                    operationModeLabel = "Cloud Sync",
                    isPairedWithConsole = false,
                    pairedDeviceId = null,
                    isVaultUnlocked = false,
                    formattedLastSynced = "Never synced",
                    hasPreSyncBackup = false,
                    formattedPreSyncBackupTime = "",
                    signedInEmail = "",
                    isSyncActionInProgress = false,
                    onOpenSyncHubWeb = {},
                    onOpenVaultDialog = {},
                    onScanQr = {},
                    onEnterPin = {},
                    onSyncNow = {},
                    onUnlinkDevice = {},
                    onOpenPullRules = {},
                    onPushLocalRules = {},
                    onRestorePreSyncSnapshot = {},
                    hasCloudSession = false,
                    onOpenCloudSignInDialog = {}
                )
            }
        }

        composeRule.onNodeWithTag("cloud_sign_in_btn").assertExists().assertIsEnabled()
        composeRule.onNodeWithTag("unlock_e2ee_vault_btn").assertExists().assertIsEnabled()
        composeRule.onNodeWithTag("pull_remote_rules_btn").assertExists().assertIsEnabled()
        composeRule.onNodeWithTag("push_local_rules_btn").assertExists().assertIsEnabled()
    }

    @Test
    fun supabaseRest_defaultAnonKey_isNonBlankAndSentInAuthRequests() {
        assertTrue(
            "SupabaseRest.ANON_KEY must never be blank when .env is absent",
            SupabaseRest.ANON_KEY.startsWith("eyJ")
        )
        val capturedKeys = mutableMapOf<String, String?>()
        val sessionJson = """{"access_token":"tok","refresh_token":"ref","expires_in":3600,"user":{"id":"u1","email":"test@example.com"}}"""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/auth/v1/otp") { exchange ->
            capturedKeys["otp"] = exchange.requestHeaders.getFirst("apikey")
            val bytes = "{}".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/auth/v1/signup") { exchange ->
            capturedKeys["signup"] = exchange.requestHeaders.getFirst("apikey")
            val bytes = sessionJson.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/auth/v1/token") { exchange ->
            capturedKeys["token"] = exchange.requestHeaders.getFirst("apikey")
            val bytes = sessionJson.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/auth/v1/verify") { exchange ->
            capturedKeys["verify"] = exchange.requestHeaders.getFirst("apikey")
            val bytes = sessionJson.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val rest = SupabaseRest(baseUrl = "http://127.0.0.1:${server.address.port}")
            rest.sendEmailOtp("test@example.com")
            rest.signUp("test@example.com", "secret123")
            rest.signIn("test@example.com", "secret123")
            rest.verifyOtp("test@example.com", "123456")
            assertEquals(SupabaseRest.ANON_KEY, capturedKeys["otp"])
            assertEquals(SupabaseRest.ANON_KEY, capturedKeys["signup"])
            assertEquals(SupabaseRest.ANON_KEY, capturedKeys["token"])
            assertEquals(SupabaseRest.ANON_KEY, capturedKeys["verify"])
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun syncHubSectionRow_displaysUnifiedScopePinQuotaLabels_andVaultHint() {
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SyncHubSectionRow(
                        isLocalPrivateMode = false,
                        isExpanded = true,
                        onToggleExpanded = {},
                        operationModeLabel = "Cloud Connected",
                        isPairedWithConsole = true,
                        pairedDeviceId = "dev-android-1",
                        isVaultUnlocked = false,
                        formattedLastSynced = "Just now",
                        hasPreSyncBackup = false,
                        formattedPreSyncBackupTime = "",
                        signedInEmail = "guardian@example.com",
                        isSyncActionInProgress = false,
                        onOpenSyncHubWeb = {},
                        onOpenVaultDialog = {},
                        onScanQr = {},
                        onEnterPin = {},
                        onSyncNow = {},
                        onUnlinkDevice = {},
                        onOpenPullRules = {},
                        onPushLocalRules = {},
                        onRestorePreSyncSnapshot = {},
                        hasCloudSession = true,
                        onOpenCloudSignInDialog = {},
                        policyScopeLabel = "Profile",
                        pinScopeLabel = "Device PIN",
                        appliedPolicyVersion = 42L,
                        maxDevicesLimit = 10,
                        deviceDisplayName = "Pixel 9"
                    )
                }
            }
        }

        composeRule.onNodeWithText("Pixel 9").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Profile").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Device PIN").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("#42").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Up to 10 devices").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("open_sync_hub_web_btn").assertDoesNotExist()
        composeRule.onNodeWithText("Open Sync Hub / Admin Console").assertDoesNotExist()
    }

    @Test
    fun syncHubSectionRow_whenAdminPortalEnabled_displaysWebHubLink() {
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SyncHubSectionRow(
                        isLocalPrivateMode = false,
                        isExpanded = true,
                        onToggleExpanded = {},
                        operationModeLabel = "Cloud Connected",
                        isPairedWithConsole = true,
                        pairedDeviceId = "dev-android-1",
                        isVaultUnlocked = false,
                        formattedLastSynced = "Just now",
                        hasPreSyncBackup = false,
                        formattedPreSyncBackupTime = "",
                        signedInEmail = "guardian@example.com",
                        isSyncActionInProgress = false,
                        onOpenSyncHubWeb = {},
                        onOpenVaultDialog = {},
                        onScanQr = {},
                        onEnterPin = {},
                        onSyncNow = {},
                        onUnlinkDevice = {},
                        onOpenPullRules = {},
                        onPushLocalRules = {},
                        onRestorePreSyncSnapshot = {},
                        hasCloudSession = true,
                        onOpenCloudSignInDialog = {},
                        policyScopeLabel = "Profile",
                        pinScopeLabel = "Device PIN",
                        appliedPolicyVersion = 42L,
                        maxDevicesLimit = 10,
                        deviceDisplayName = "Pixel 9",
                        adminPortalEnabled = true
                    )
                }
            }
        }

        composeRule.onNodeWithTag("open_sync_hub_web_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("AmniShield Sync Hub").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cloudAccountSignInDialog_compactPhoneAndLargeFont_rendersOtpAndPasswordChipsWithoutTruncation() {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.FontScale(1.5f) then
                    DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 640.dp))
            ) {
                AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
                    CloudAccountSignInDialog(
                        initialEmail = "guardian@example.com",
                        onDismiss = {},
                        onAuthenticated = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("cloud_auth_mode_otp").assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_auth_mode_password").assertIsDisplayed()
        composeRule.onNodeWithText("Email Code (OTP)").assertIsDisplayed()
        composeRule.onNodeWithText("Password").assertIsDisplayed()

        composeRule.onNodeWithTag("cloud_auth_mode_password").performClick()
        composeRule.onNodeWithText("Forgot password?").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Create an account").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Create an account").performClick()
        composeRule.onNodeWithText("Already have an account? Sign in").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun vaultPassphraseDialog_withoutCloudSession_compactLargeFont_scrollsAndShowsSignInCta() {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.FontScale(1.5f) then
                    DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 640.dp))
            ) {
                AmniShieldTheme(appTheme = AppTheme.FOUNDER_OBSIDIAN) {
                    VaultPassphraseDialog(
                        isVaultUnlocked = false,
                        isBusy = false,
                        errorMessage = null,
                        hasCloudSession = false,
                        onOpenSignIn = {},
                        onUnlock = {},
                        onDismiss = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("vault_sign_in_required_warning").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vault_passphrase_input").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("vault_sign_in_cta_btn").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun vaultPassphraseDialog_withoutCloudSession_warnsDisablesInputAndOpensSignIn() {
        var signInClicked = false
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
                VaultPassphraseDialog(
                    isVaultUnlocked = false,
                    isBusy = false,
                    errorMessage = null,
                    hasCloudSession = false,
                    onOpenSignIn = { signInClicked = true },
                    onUnlock = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("vault_sign_in_required_warning").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Cloud sign-in is required",
            substring = true
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("vault_passphrase_input").assertIsNotEnabled()
        composeRule.onNodeWithTag("vault_sign_in_cta_btn").assertIsDisplayed().assertIsEnabled().performClick()
        assertTrue(signInClicked)
    }

    @Test
    fun profileScreen_unlockVaultWithoutCloudSession_redirectsToCloudSignInDialog() {
        loader.setPersonalCloudSyncEnabled(true)
        val viewModel = AmniShieldViewModel().apply { bindPersistence(context, loader) }

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ProfileScreen(
                    state = AmniShieldState(userName = "Guardian", userEmail = "guardian@example.com"),
                    viewModel = viewModel,
                    isGoogleSignedIn = false,
                    onGoogleSignIn = {},
                    onGoogleSignOut = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("sync_hub_row_active"))
        composeRule.onNodeWithTag("sync_hub_row_active").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("unlock_e2ee_vault_btn"))
        composeRule.onNodeWithTag("unlock_e2ee_vault_btn").performClick()

        composeRule.onNodeWithTag("vault_sign_in_required_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("vault_passphrase_input").assertIsNotEnabled()
        composeRule.onNodeWithTag("vault_sign_in_cta_btn").performClick()

        composeRule.onNodeWithTag("cloud_auth_mode_otp").assertIsDisplayed()
        composeRule.onNodeWithTag("cloud_auth_mode_password").assertIsDisplayed()
    }

    @Test
    fun vaultPassphraseDialog_showsUnifiedTitleAndSupervisedHint() {
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                VaultPassphraseDialog(
                    isVaultUnlocked = false,
                    isBusy = false,
                    errorMessage = null,
                    onUnlock = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onAllNodesWithText("Sync Vault Passphrase")
            .onFirst()
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "Enter once during setup; do not share with the device user",
            substring = true
        ).assertIsDisplayed()
    }

    @Test
    fun policySync_pinScopeResolutionAndWebV3Parity_rejectsPlaintext() {
        val emptyPayload = JsonParser.parseString("{}").asJsonObject
        val sharedHash = PasswordHasher.hash("112233")
        val deviceHash = PasswordHasher.hash("445566")

        assertEquals(
            sharedHash,
            PolicySyncManager.resolveEffectivePinHash("shared", sharedHash, deviceHash, emptyPayload)
        )
        assertEquals(
            deviceHash,
            PolicySyncManager.resolveEffectivePinHash("device", sharedHash, deviceHash, emptyPayload)
        )
        assertNull(
            PolicySyncManager.resolveEffectivePinHash("shared", "1234", deviceHash, emptyPayload)
        )
        assertNull(
            PolicySyncManager.resolveEffectivePinHash("device", sharedHash, "9999", emptyPayload)
        )

        // Web v3$600000$<base64url-salt>$<base64url-hash> golden vector from Cross-Platform Pillar 3
        val webGoldenHash = "v3$600000\$CQgHBgUEAwIBAAsMDQ4PEA\$F4QiDn6Ok1XxhpZDjMNk5kLQsoPlmxCeUv0y8KKIz_U"
        assertTrue(PasswordHasher.verify("739182", webGoldenHash))
        assertFalse(PasswordHasher.verify("000000", webGoldenHash))
    }

    @Test
    fun policySync_explicitFocusModeNotOverwrittenByStrictMode_andDesktopAppsPassthrough() {
        val payloadJson = """
            {
              "schema_version": 2,
              "strict_mode": true,
              "focus_mode": {
                "strictness": 0,
                "allow_early_stop": true,
                "always_whitelisted_apps": ["com.android.dialer"]
              },
              "blocked_domains": ["example.com"],
              "blocked_keywords": ["casino"],
              "blocked_desktop_apps": ["steam.exe", "discord.exe"]
            }
        """.trimIndent()
        val payload = JsonParser.parseString(payloadJson).asJsonObject
        val summary = PolicySyncManager.applyPolicyPayload(context, payload, PolicySyncManager.ApplyMode.FORCE_REPLACE)

        assertTrue(summary.success)
        assertEquals(0, loader.getFocusModeStrictness())
        assertTrue(loader.isFocusModeEarlyStopAllowed())

        val exported = PolicySyncManager.exportLocalPolicyPayload(context)
        val desktopArr = exported.getAsJsonArray("blocked_desktop_apps")
        assertEquals(2, desktopArr.size())
        assertEquals("steam.exe", desktopArr[0].asString)
        assertEquals("discord.exe", desktopArr[1].asString)

        val appliedSummary = PolicySyncManager.buildAppliedSummary(exported, pinActive = true)
        assertEquals(1, appliedSummary.get("domains").asInt)
        assertEquals(1, appliedSummary.get("keywords").asInt)
        assertTrue(appliedSummary.get("pin_active").asBoolean)
    }

    @Test
    fun supabaseRest_fetchUserCloudPolicy_strictRecordKeyIsolation_noCleartextFallback() {
        val dek = SyncCryptoEngine.generateDek()
        val userId = "user-iso-1"
        val profilePayloadCipher = SyncCryptoEngine.encryptRecord(
            """{"schema_version":2,"blocked_domains":["profile-only.example"]}""",
            dek,
            userId,
            "profile:kid-a"
        )
        val globalPayloadCipher = SyncCryptoEngine.encryptRecord(
            """{"schema_version":2,"blocked_domains":["global-only.example"]}""",
            dek,
            userId,
            "global"
        )

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/v1/sync_records") { exchange ->
            val query = exchange.requestURI.rawQuery ?: ""
            val rowsJson = when {
                query.contains("profile%3Akid-a") -> {
                    """[{"namespace":"policy_v2","record_key":"profile:kid-a","ciphertext":"$profilePayloadCipher","version":120},{"namespace":"policy_v2","record_key":"global","ciphertext":"$globalPayloadCipher","version":999}]"""
                }
                else -> {
                    """[{"namespace":"policy_v2","record_key":"global","ciphertext":"plain:{\"blocked_domains\":[\"hacked.example\"]}","version":120}]"""
                }
            }
            val bytes = rowsJson.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val rest = SupabaseRest(baseUrl = "http://127.0.0.1:${server.address.port}", anonKey = "test-anon")
            val session = SupabaseRest.Session(accessToken = "jwt-iso", refreshToken = "rt-iso", userId = userId)

            val profileRes = rest.fetchUserCloudPolicy(
                session = session,
                preferredDeviceId = "dev-1",
                dekBytes = dek,
                policyScope = "profile",
                profileId = "kid-a"
            )
            assertEquals("profile-only.example", profileRes?.getAsJsonArray("blocked_domains")?.get(0)?.asString)

            // Locked vault returns null (zero cleartext devices.policy_payload fallback)
            assertNull(rest.fetchUserCloudPolicy(session, "dev-1", dekBytes = null, policyScope = "global"))

            // Plaintext `plain:{...}` sync_records row MUST be rejected
            assertNull(rest.fetchUserCloudPolicy(session, "dev-1", dekBytes = dek, policyScope = "global"))
        } finally {
            server.stop(0)
        }
    }
}
