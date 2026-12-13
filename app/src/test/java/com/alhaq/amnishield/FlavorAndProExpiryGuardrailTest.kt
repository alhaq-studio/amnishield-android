package com.alhaq.amnishield

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import com.alhaq.amnishield.data.sync.PolicySyncManager
import com.google.gson.JsonParser
import org.robolectric.Shadows
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.alhaq.amnishield.data.blockers.ShieldLockConfig
import com.alhaq.amnishield.data.blockers.ShieldLockMode
import com.alhaq.amnishield.data.blockers.ShieldType
import com.alhaq.amnishield.premium.LicensePayload
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.security.AuthResolver
import com.alhaq.amnishield.security.AuthResult
import com.alhaq.amnishield.security.ShieldAuthTarget
import com.alhaq.amnishield.ui.components.ShieldLockSelectorDialog
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.gson.Gson
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class FlavorAndProExpiryGuardrailTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var loader: SavedPreferencesLoader

    @Before
    fun setUp() {
        context = composeRule.activity
        context.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("premium_state", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("security_auth_locks", Context.MODE_PRIVATE).edit().clear().commit()
        loader = SavedPreferencesLoader(context)
    }

    @Test
    fun expiredProStatus_allowsUnlockingAndDowngradingActiveProShieldsWithoutTrappingUser() {
        // Simulate an expired ECDSA Pro license on device
        val expiredLicense = signTestEcdsaLicense(
            LicensePayload(
                email = "expired-pro@amnishield.com",
                type = "annual",
                expires = System.currentTimeMillis() - 86_400_000L,
                version = 1
            )
        )
        loader.setPremiumUser(false)
        loader.saveLicenseKey("expired-pro@amnishield.com", expiredLicense)
        val pm = PremiumManager(context)
        assertFalse("Expired ECDSA license must not grant Pro status", pm.isLicenseKeyValid())
        assertFalse(pm.isPremium())

        // User previously configured a Pro CUSTOM_PIN lock while Pro was active
        val auth = AuthResolver(
            injectedSecurityPrefs = InMemorySharedPreferences(),
            injectedAntiUninstallPrefs = InMemorySharedPreferences()
        )
        val (pinHash, pinSalt) = auth.createRulePin("6420")
        val activeCustomPinLock = ShieldLockConfig(
            mode = ShieldLockMode.CUSTOM_PIN,
            customPinHash = pinHash,
            customPinSalt = pinSalt
        )

        // 1. AuthResolver must still resolve & verify the active CUSTOM_PIN challenge when Pro is expired
        val challenge = auth.resolveShieldChallenge(activeCustomPinLock)
        assertTrue(challenge is ShieldAuthTarget.RequireCustomPin)
        assertEquals(AuthResult.Success, auth.verifyShieldPin(challenge, "6420"))

        // 2. ShieldLockSelectorDialog must allow downgrading from active CUSTOM_PIN to NONE without paywall trap
        var savedConfig: ShieldLockConfig? = null
        var navigatedToPaywall = false
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
                ShieldLockSelectorDialog(
                    shieldType = ShieldType.REELS,
                    currentConfig = activeCustomPinLock,
                    isPremiumUser = false,
                    hasGlobalPin = false,
                    onDismiss = {},
                    onNavigateToPremium = { navigatedToPaywall = true },
                    onSaveLockConfig = { savedConfig = it }
                )
            }
        }

        composeRule.onNodeWithTag("shield_lock_selector_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("No Lock").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_shield_lock_button").performScrollTo().performClick()

        assertFalse("Downgrading active Pro lock to No Lock must never trap user on paywall", navigatedToPaywall)
        assertNotNull(savedConfig)
        assertEquals(ShieldLockMode.NONE, savedConfig!!.mode)
    }

    @Test
    fun expiredProStatus_gatesSelectingNewProLockMode_whileKeepingExistingQrUnlockable() {
        val activeQrLock = ShieldLockConfig(
            mode = ShieldLockMode.QR_CODE,
            registeredQrValue = "AMNI-KITCHEN-QR-99"
        )
        val auth = AuthResolver(
            injectedSecurityPrefs = InMemorySharedPreferences(),
            injectedAntiUninstallPrefs = InMemorySharedPreferences()
        )
        val qrTarget = auth.resolveShieldChallenge(activeQrLock)
        assertTrue(qrTarget is ShieldAuthTarget.RequireQr)
        assertEquals("AMNI-KITCHEN-QR-99", (qrTarget as ShieldAuthTarget.RequireQr).expectedValue)

        // Selecting a NEW Pro mode (CUSTOM_PIN) when Pro is expired and current mode is NONE must navigate to paywall
        var navigatedToPaywall = false
        var savedConfig: ShieldLockConfig? = null
        composeRule.setContent {
            AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
                ShieldLockSelectorDialog(
                    shieldType = ShieldType.WEBSITE,
                    currentConfig = ShieldLockConfig(mode = ShieldLockMode.NONE),
                    isPremiumUser = false,
                    hasGlobalPin = false,
                    onDismiss = {},
                    onNavigateToPremium = { navigatedToPaywall = true },
                    onSaveLockConfig = { savedConfig = it }
                )
            }
        }

        composeRule.onNodeWithText("Custom Shield PIN").performScrollTo().performClick()
        assertTrue("Enabling a new Pro lock while expired must route to Pro upgrade", navigatedToPaywall)
        assertNull(savedConfig)
    }

    @Test
    fun flavorSourceSets_containNoViewModels_noCrossFlavorDuplicates_andZeroFirebaseInMainOrFdroid() {
        val srcRoot = listOf(File("src"), File("app/src")).first { it.exists() && it.isDirectory }
        val viewModelFileRegex = Regex("""(ViewModel|ViewVM|VM)\.kt$""", RegexOption.IGNORE_CASE)
        val viewModelClassRegex = Regex("""\bclass\s+[A-Za-z0-9_]+[^{]*:\s*[^{]*\b(?:Android)?ViewModel\b""")
        val allowedBridgeSuffixes = listOf("Module.kt", "Bridge.kt", "Flavor.kt", "Wrapper.kt", "Provider.kt", "Helper.kt")
        val allowedBridgeFiles = setOf(
            "LicenseFlavorModule.kt",
            "FlavorConfig.kt",
            "BillingBridge.kt",
            "BillingModule.kt",
            "FlavorModule.kt",
            "BillingClientWrapper.kt",
            "GoogleSignInHelper.kt",
            "PlaystoreSyncProvider.kt",
            "FdroidSyncProvider.kt"
        )

        val flavorNonBridgeFiles = mutableMapOf<String, MutableSet<String>>()
        for (flavor in listOf("fdroid", "playstore", "universal")) {
            val flavorDir = File(srcRoot, "$flavor/java")
            if (!flavorDir.exists()) continue
            val nonBridges = mutableSetOf<String>()
            flavorDir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val name = file.name
                    assertFalse(
                        "ViewModel file must not exist in flavor '$flavor': ${file.path}",
                        viewModelFileRegex.containsMatchIn(name)
                    )
                    val content = file.readText(Charsets.UTF_8)
                    assertFalse(
                        "ViewModel subclass must not exist in flavor '$flavor': ${file.path}",
                        viewModelClassRegex.containsMatchIn(content)
                    )
                    if (flavor == "fdroid") {
                        assertFalse(
                            "F-Droid flavor must not reference Firebase Messaging: ${file.path}",
                            content.contains("com.google.firebase")
                        )
                    }
                    if (name !in allowedBridgeFiles && allowedBridgeSuffixes.none { name.endsWith(it) }) {
                        nonBridges.add(name)
                    }
                }
            flavorNonBridgeFiles[flavor] = nonBridges
        }

        val playstoreFiles = flavorNonBridgeFiles["playstore"].orEmpty()
        val fdroidFiles = flavorNonBridgeFiles["fdroid"].orEmpty()
        val duplicateNonBridges = playstoreFiles.intersect(fdroidFiles)
        assertTrue(
            "No duplicate non-bridge Kotlin files may exist across playstore and fdroid: $duplicateNonBridges",
            duplicateNonBridges.isEmpty()
        )

        // Verify src/main contains no Firebase references (Play Services / FCM stay isolated to src/playstore)
        val mainDir = File(srcRoot, "main/java")
        assertTrue(mainDir.exists())
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val content = file.readText(Charsets.UTF_8)
                assertFalse(
                    "src/main must remain flavor-neutral with zero Firebase imports: ${file.path}",
                    content.contains("com.google.firebase")
                )
            }
    }

    @Test
    fun collectInstalledLaunchableAppsJson_excludesSelf_sortsAlphabetically_andCapsAt400Entries() {
        val shadowPm = Shadows.shadowOf(context.packageManager)
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val selfPkg = context.packageName
        for (i in 1..410) {
            val pkg = if (i == 1) selfPkg else "com.vendor.app${411 - i}"
            val label = if (i == 1) "AmniShield" else "App ${String.format("%03d", 411 - i)}"
            val ri = ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = pkg
                    name = "$pkg.MainActivity"
                }
                nonLocalizedLabel = label
            }
            shadowPm.addResolveInfoForIntent(launcherIntent, ri)
        }

        val json = PolicySyncManager.collectInstalledLaunchableAppsJson(context)
        val arr = JsonParser.parseString(json).asJsonArray

        assertEquals("Inventory must cap at 400 launchable apps", 400, arr.size())
        assertFalse("Self package must be excluded", arr.any { it.asJsonObject.get("pkg").asString == selfPkg })
        assertEquals("App 001", arr[0].asJsonObject.get("name").asString)
        assertTrue(arr[0].asJsonObject.has("pkg"))
        assertEquals(2, arr[0].asJsonObject.entrySet().size)
    }

    private fun signTestEcdsaLicense(payload: LicensePayload): String {
        val privateKeyBase64 = "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCADPX9tuEQ27m1lup+nj/tar6XV7sqbp3IHCWE/7Yh1qQ=="
        val payloadJson = Gson().toJson(payload)
        val payloadBase64 = Base64.getEncoder().encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val sig = Signature.getInstance("SHA256withECDSA")
        val privateKey = KeyFactory.getInstance("EC")
            .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKeyBase64)))
        sig.initSign(privateKey)
        sig.update(Base64.getDecoder().decode(payloadBase64))
        val sigBase64 = Base64.getEncoder().encodeToString(sig.sign())
        return "$payloadBase64.$sigBase64"
    }
}
