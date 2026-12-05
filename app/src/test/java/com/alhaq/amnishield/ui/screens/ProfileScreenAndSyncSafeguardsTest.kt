package com.alhaq.amnishield.ui.screens

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.test.performScrollToNode
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.security.AccountEmailLinkPolicy
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.ui.components.extractPairingPinFromQr
import com.alhaq.amnishield.ui.state.AmniShieldState
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.SavedPreferencesLoader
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

        // Switching to Cloud Connected auto-expands Sync Hub showing web console link (same email), E2EE vault, and Pull/Push controls
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("open_sync_hub_web_btn"))
        composeRule.onNodeWithTag("open_sync_hub_web_btn").assertIsDisplayed()
        composeRule.onNodeWithText("app.amnishield.com", substring = true).assertIsDisplayed()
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
}
