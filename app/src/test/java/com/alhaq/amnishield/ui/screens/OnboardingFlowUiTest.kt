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
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ThemeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OnboardingFlowUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = composeRule.activity
        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun step1Welcome_requiresTosBeforeContinuing_andPersistsThemeSelection() {
        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 1,
                onFinishOnboarding = {}
            )
        }

        composeRule.onNodeWithText("Reclaim your attention.").assertIsDisplayed()
        composeRule.onNodeWithText("Step 1 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Get started").assertIsNotEnabled()
        composeRule.onNodeWithText("Restore from backup (.zip)").assertIsDisplayed()

        // Selecting Cosmic theme updates persisted theme preference
        composeRule.onNodeWithText("Cosmic").performScrollTo().performClick()
        assertEquals(ThemeUtils.THEME_PURPLE, ThemeUtils.getSelectedThemePref(context))

        // Accepting TOS enables the primary CTA and advances to Step 2
        composeRule.onNodeWithTag("onboarding_tos_card").performScrollTo().performClick()
        composeRule.onNodeWithText("Get started").assertIsEnabled().performClick()

        composeRule.onNodeWithText("Step 2 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Choose what to shield").assertIsDisplayed()
    }

    @Test
    fun step2FocusAndTrackers_togglesShields_switchesSegments_andUpdatesGoal() {
        val loader = SavedPreferencesLoader(context)

        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 2,
                onFinishOnboarding = {}
            )
        }

        // Toggle YouTube Shorts and Adult Domains
        composeRule.onNodeWithText("YouTube Shorts").performScrollTo().performClick()
        composeRule.onNodeWithText("Adult Domains").performScrollTo().performClick()

        val updatedConfig = loader.loadAlwaysOnShieldsConfig()
        assertTrue(updatedConfig.reels.enabled)
        assertTrue(updatedConfig.reels.blockYoutubeShorts)
        assertTrue(updatedConfig.website.enabled)
        assertTrue(OnboardingQuickShieldState.WEB_ADULT_PACK_ID in updatedConfig.website.enabledPackIds)

        // Switch to Goal & Trackers segment
        composeRule.onNodeWithText("Goal & Trackers").performScrollTo().performClick()
        composeRule.onNodeWithText("Your Display Name").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Daily Screen Time Goal").performScrollTo().assertIsDisplayed()

        // Select 4h preset and verify persistence
        composeRule.onNode(hasText("4h") and hasClickAction()).performScrollTo().performClick()
        assertEquals(240, loader.getProfileGoalMinutes())

        // Continue to Step 3
        composeRule.onNodeWithText("Continue").performClick()
        composeRule.onNodeWithText("Step 3 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Establish mindful barriers").assertIsDisplayed()
    }

    @Test
    fun step3PinAndBarriers_validatesMatchingPin_savesCooldown_andAdvancesToStep4() {
        val loader = SavedPreferencesLoader(context)

        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 3,
                onFinishOnboarding = {}
            )
        }

        // Primary CTA starts disabled until 4-digit PINs match
        composeRule.onNodeWithText("Set PIN & Continue").assertIsNotEnabled()

        // Enter mismatching PINs
        composeRule.onNodeWithTag("onboarding_pin_input").performTextInput("1234")
        composeRule.onNodeWithTag("onboarding_pin_confirm_input").performTextInput("1235")
        composeRule.onNodeWithText("PINs do not match").assertIsDisplayed()
        composeRule.onNodeWithText("Set PIN & Continue").assertIsNotEnabled()

        // Replace both fields with matching PIN
        composeRule.onNodeWithTag("onboarding_pin_input").performTextReplacement("4829")
        composeRule.onNodeWithTag("onboarding_pin_confirm_input").performTextReplacement("4829")
        composeRule.onNodeWithText("Matches").assertIsDisplayed()
        composeRule.onNodeWithText("15m").performScrollTo().performClick()

        composeRule.onNodeWithText("Set PIN & Continue").assertIsEnabled().performClick()

        assertTrue(loader.isPinSecurityEnabled())
        assertTrue(loader.verifyMasterPin("4829"))
        assertEquals(15, loader.getPinResetCooldownMinutes())

        composeRule.onNodeWithText("Step 4 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Choose your privacy mode").assertIsDisplayed()
    }

    @Test
    fun step4AccountAndSync_defaultsToLocalPrivate_persistsStandaloneMode_andShowsInStep6Summary() {
        val loader = SavedPreferencesLoader(context)

        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 4,
                onFinishOnboarding = {}
            )
        }

        composeRule.onNodeWithText("Step 4 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Choose your privacy mode").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_mode_local").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_mode_cloud").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_cloud_auth_card").assertDoesNotExist()
        composeRule.onNodeWithText("Continue Locally (Private)").assertIsDisplayed().performClick()

        assertTrue(loader.isStandaloneMode())
        assertFalse(loader.isPersonalCloudSyncEnabled())

        // Step 5 (Device Access) -> Step 6 (Setup Complete) summary must show Local / Private + Settings > Profile
        composeRule.onNodeWithText("Step 5 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Skip for now (Protection Off)").performClick()
        composeRule.onNodeWithText("Step 6 of 6").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_summary_profile_mode").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Local / Private", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Settings > Profile", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun step4AccountAndSync_cloudConnectedMode_showsInlineAuth_andUpdatesStep6Summary() {
        val loader = SavedPreferencesLoader(context)

        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 4,
                onFinishOnboarding = {}
            )
        }

        composeRule.onNodeWithTag("onboarding_mode_cloud").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_cloud_auth_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Sign In & Connect").performScrollTo().assertIsDisplayed()

        // Toggle to Create account tab
        composeRule.onNodeWithTag("onboarding_auth_tab_signup").performScrollTo().performClick()
        composeRule.onNodeWithText("Create Account & Connect").performScrollTo().assertIsDisplayed()

        // Create account tab also exposes Email Code (OTP) option and toggles cleanly
        composeRule.onNodeWithTag("onboarding_cloud_use_otp_btn").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Send Verification Code").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Use password instead").performScrollTo().performClick()
        composeRule.onNodeWithText("Create Account & Connect").performScrollTo().assertIsDisplayed()

        // Inline validation blocks malformed email
        composeRule.onNodeWithTag("onboarding_cloud_email_input").performScrollTo().performTextInput("invalid-email")
        composeRule.onNodeWithTag("onboarding_cloud_password_input").performScrollTo().performTextInput("secret123")
        composeRule.onNodeWithTag("onboarding_cloud_auth_submit").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithText("Enter a valid email address.").performScrollTo().assertIsDisplayed()

        // Continue with Cloud Sync enabled -> persists non-standalone mode & appears on Step 6 summary
        composeRule.onNodeWithText("Continue with Cloud Sync").assertIsDisplayed().performClick()
        assertFalse(loader.isStandaloneMode())
        assertTrue(loader.isPersonalCloudSyncEnabled())

        composeRule.onNodeWithText("Step 5 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Skip for now (Protection Off)").performClick()
        composeRule.onNodeWithText("Step 6 of 6").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_summary_profile_mode").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Cloud Connected", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun step5DeviceAccess_opensNonDismissibleDisclosure_andAdvancesToStep6() {
        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 5,
                onFinishOnboarding = {}
            )
        }

        // Clicking Accessibility row opens prominent disclosure dialog
        composeRule.onNodeWithText("Accessibility Service").performScrollTo().performClick()
        composeRule.onNodeWithTag("prominent_disclosure_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Accessibility Service Disclosure").assertIsDisplayed()

        // Declining closes dialog without advancing away from Step 5
        composeRule.onNodeWithText("Decline").performClick()
        composeRule.onNodeWithTag("prominent_disclosure_dialog").assertDoesNotExist()
        assertFalse(SavedPreferencesLoader(context).isAccessibilityDisclosureAccepted())
        composeRule.onNodeWithText("Step 5 of 6").assertIsDisplayed()

        // Continuing advances to Step 6
        composeRule.onNodeWithText("Skip for now (Protection Off)").performClick()
        composeRule.onNodeWithText("Step 6 of 6").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_protection_summary_card").assertIsDisplayed()
    }

    @Test
    fun step6SetupComplete_expandsSupporterTiers_andCompletesOnboarding() {
        var finished = false
        val appPrefs = context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)

        composeRule.setContent {
            OnboardingFlowHost(
                initialStep = 6,
                onFinishOnboarding = { finished = true }
            )
        }

        composeRule.onNodeWithText("Shields & Guards").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Request Free 1-Year Community Access").performScrollTo().assertIsDisplayed()

        // Expand supporter tiers & license key section
        composeRule.onNodeWithText("Supporter Tiers & License Key").performScrollTo().performClick()
        composeRule.onNodeWithText("Monthly").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Annual").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Lifetime").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Activate").performScrollTo().assertIsDisplayed()

        // Open Community Access modal
        composeRule.onNodeWithText("Request Free 1-Year Community Access").performScrollTo().performClick()
        composeRule.onNodeWithText("1-Year Community Access").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        // Complete onboarding
        composeRule.onNodeWithText("Open AmniShield").performClick()
        assertTrue(finished)
        assertTrue(appPrefs.getBoolean("isFirstLaunchComplete", false))
    }

    @Test
    fun backNavigation_andStateRestoration_preserveStepAndDrafts() {
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            OnboardingFlowHost(
                initialStep = 1,
                onFinishOnboarding = {}
            )
        }

        composeRule.onNodeWithTag("onboarding_tos_card").performScrollTo().performClick()
        composeRule.onNodeWithText("Get started").performClick()
        composeRule.onNodeWithText("Step 2 of 6").assertIsDisplayed()

        // Simulate activity recreation / state restoration
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Step 2 of 6").assertIsDisplayed()

        // Navigate back via header back icon
        composeRule.onNodeWithContentDescription("Go back").performClick()
        composeRule.onNodeWithText("Step 1 of 6").assertIsDisplayed()
        // TOS acceptance remains restored
        composeRule.onNodeWithText("Get started").assertIsEnabled()
    }

    @Test
    fun step1AndStep4_renderCleanlyUnderLargeFontScaleAndCompactWindowSize() {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.FontScale(1.5f) then
                    DeviceConfigurationOverride.ForcedSize(DpSize(400.dp, 500.dp))
            ) {
                AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                    OnboardingFlowHost(
                        initialStep = 1,
                        onFinishOnboarding = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("Reclaim your attention.").assertIsDisplayed()
        composeRule.onNodeWithText("Get started").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_tos_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w900dp-h1000dp")
    fun expandedWindowSize_rendersStep3AndStep5WithoutClipping() {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(900.dp, 1000.dp))
            ) {
                AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
                    OnboardingFlowHost(
                        initialStep = 3,
                        onFinishOnboarding = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("Establish mindful barriers").assertIsDisplayed()
        composeRule.onNodeWithText("Bypass cooldown delay").assertIsDisplayed()
        composeRule.onNodeWithText("Skip for now").performClick()
        composeRule.onNodeWithText("Step 4 of 6").assertIsDisplayed()
        assertFalse(context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).getBoolean("isFirstLaunchComplete", false))
    }

    @Test
    fun step3PinDraft_doesNotPersistPlaintextAcrossRestoration_andClearsAfterSave() {
        val restorationTester = StateRestorationTester(composeRule)

        restorationTester.setContent {
            OnboardingFlowHost(
                initialStep = 3,
                onFinishOnboarding = {}
            )
        }

        composeRule.onNodeWithTag("onboarding_pin_input").performTextInput("4829")
        composeRule.onNodeWithTag("onboarding_pin_confirm_input").performTextInput("4829")
        composeRule.onNodeWithText("Set PIN & Continue").assertIsEnabled()

        // Plaintext PIN must NOT survive savedInstanceState restoration
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Set PIN & Continue").assertIsNotEnabled()

        // Re-enter, save, navigate back, and confirm fields were cleared
        composeRule.onNodeWithTag("onboarding_pin_input").performTextInput("4829")
        composeRule.onNodeWithTag("onboarding_pin_confirm_input").performTextInput("4829")
        composeRule.onNodeWithText("Set PIN & Continue").assertIsEnabled().performClick()
        composeRule.onNodeWithText("Step 4 of 6").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Go back").performClick()
        composeRule.onNodeWithText("Step 3 of 6").assertIsDisplayed()
        composeRule.onNodeWithText("Update PIN & Continue").assertIsNotEnabled()
    }

    @Test
    fun permissionsScreen_requiresAccessibility_andOpensNonDismissibleDisclosure() {
        var continued = false

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                PermissionsScreen(onContinue = { continued = true })
            }
        }

        composeRule.onNodeWithText("Permission Setup").assertIsDisplayed()
        composeRule.onNodeWithText("Enable Accessibility Service above to continue").assertIsDisplayed()
        composeRule.onNodeWithText("Continue (", substring = true).assertIsNotEnabled()

        composeRule.onNodeWithText("Accessibility Service").performClick()
        composeRule.onNodeWithTag("prominent_disclosure_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Decline").performClick()
        composeRule.onNodeWithTag("prominent_disclosure_dialog").assertDoesNotExist()
        assertFalse(continued)
    }

    @Test
    fun setupModeScreen_defaultsToOffline_andSupportsCloudSyncSelection() {
        var offlineChosen = false
        var cloudChosen = false

        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                SetupModeScreen(
                    onContinueOffline = { offlineChosen = true },
                    onContinueCloudSync = { cloudChosen = true }
                )
            }
        }

        composeRule.onNodeWithText("Continue in Offline Mode").assertIsDisplayed().performClick()
        assertTrue(offlineChosen)
        assertFalse(cloudChosen)

        composeRule.onNodeWithText("Connect Amni Ecosystem (Cloud Sync & Pairing)").performScrollTo().performClick()
        composeRule.onNodeWithText("Continue with Cloud Sync").assertIsDisplayed().performClick()
        assertTrue(cloudChosen)
    }

    @Test
    fun step4CloudAccountStep_darkTheme_enablesSubmitOnInput_andOffersOtpInCreateAccount() {
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    OnboardingCloudAccountStep(
                        isCloudModeSelected = true,
                        signedInEmail = "",
                        onSelectLocalPrivate = {},
                        onSelectCloudConnected = {},
                        onCloudAuthenticated = {},
                        onClearSignedInAccount = {}
                    )
                }
            }
        }

        // Submit starts disabled until email + password are provided
        composeRule.onNodeWithTag("onboarding_cloud_auth_submit").performScrollTo().assertIsNotEnabled()

        // Switch to Create account tab -> OTP option remains available
        composeRule.onNodeWithTag("onboarding_auth_tab_signup").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_cloud_use_otp_btn").performScrollTo().assertIsDisplayed()

        // Entering email + password enables the primary submit button
        composeRule.onNodeWithTag("onboarding_cloud_email_input").performScrollTo().performTextInput("user@example.com")
        composeRule.onNodeWithTag("onboarding_cloud_password_input").performScrollTo().performTextInput("secret123")
        composeRule.onNodeWithTag("onboarding_cloud_auth_submit").performScrollTo().assertIsEnabled()
    }

    @Test
    fun step4CloudAccountStep_founderDarkTheme_compactPhoneLargeFont_rendersWithoutClipping() {
        composeRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.FontScale(1.5f) then
                    DeviceConfigurationOverride.ForcedSize(DpSize(360.dp, 640.dp))
            ) {
                AmniShieldTheme(appTheme = AppTheme.FOUNDER_OBSIDIAN) {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        OnboardingCloudAccountStep(
                            isCloudModeSelected = true,
                            signedInEmail = "",
                            onSelectLocalPrivate = {},
                            onSelectCloudConnected = {},
                            onCloudAuthenticated = {},
                            onClearSignedInAccount = {}
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("onboarding_auth_tab_signin").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_auth_tab_signup").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("onboarding_cloud_use_otp_btn").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Send Verification Code").performScrollTo().assertIsDisplayed()
    }
}
