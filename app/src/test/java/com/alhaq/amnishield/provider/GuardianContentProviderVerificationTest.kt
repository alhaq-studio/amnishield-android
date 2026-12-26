package com.alhaq.amnishield.provider

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.alhaq.amnishield.api.ApiAuthStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowPackageManager
import org.robolectric.shadows.ShadowSigningInfo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GuardianContentProviderVerificationTest {

    private lateinit var context: Context
    private lateinit var shadowPm: ShadowPackageManager
    private lateinit var provider: GuardianContentProvider

    private val ownSignature = Signature("1111111111111111")
    private val otherSignature = Signature("2222222222222222")

    @Suppress("DEPRECATION")
    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowPm = Shadows.shadowOf(context.packageManager)
        provider = GuardianContentProvider(context)
        ApiAuthStore.setApiEnabled(context, enabled = false)

        val selfInfo = context.packageManager.getPackageInfo(context.packageName, 0).apply {
            signatures = arrayOf(ownSignature)
        }
        shadowPm.installPackage(selfInfo)
        shadowPm.setPackagesForUid(Process.myUid(), context.packageName)
    }

    @Suppress("DEPRECATION")
    private fun installCaller(
        packageName: String,
        uid: Int,
        debuggable: Boolean,
        signature: Signature = otherSignature,
    ) {
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            this.uid = uid
            this.flags = if (debuggable) ApplicationInfo.FLAG_DEBUGGABLE else 0
        }
        val pkgInfo = PackageInfo().apply {
            this.packageName = packageName
            this.applicationInfo = appInfo
            this.signatures = arrayOf(signature)
            this.signingInfo = SigningInfo().also { si ->
                Shadow.extract<ShadowSigningInfo>(si).setSignatures(arrayOf(signature))
            }
        }
        shadowPm.installPackage(pkgInfo)
        shadowPm.setPackagesForUid(uid, packageName)
    }

    /**
     * Robolectric's ShadowApplicationPackageManager only shadows checkSignatures(String, String),
     * not checkSignatures(int, int). Bridge UID checks to package-name signature comparison.
     */
    private fun uidSignatureCheck(uid1: Int, uid2: Int): Int {
        val pm = context.packageManager
        val pkg1 = pm.getPackagesForUid(uid1)?.firstOrNull() ?: return PackageManager.SIGNATURE_UNKNOWN_PACKAGE
        val pkg2 = pm.getPackagesForUid(uid2)?.firstOrNull() ?: return PackageManager.SIGNATURE_UNKNOWN_PACKAGE
        return pm.checkSignatures(pkg1, pkg2)
    }

    @Test
    fun verifyCaller_sameUid_isAlwaysAuthorized() {
        assertTrue(provider.verifyCaller(context, Process.myUid(), isDebugBuild = false, ::uidSignatureCheck))
    }

    @Test
    fun verifyCaller_matchingSignature_allowedInReleaseBuild() {
        val callerUid = Process.myUid() + 99
        installCaller("com.alhaq.amniquest", callerUid, debuggable = false, signature = ownSignature)

        assertTrue(provider.verifyCaller(context, callerUid, isDebugBuild = false, ::uidSignatureCheck))
    }

    @Test
    fun verifyCaller_debuggableAmniQuest_allowedInDebugBuild_deniedInReleaseBuild() {
        val callerUid = Process.myUid() + 100
        installCaller("com.alhaq.amniquest", callerUid, debuggable = true)

        assertTrue(provider.verifyCaller(context, callerUid, isDebugBuild = true, ::uidSignatureCheck))
        assertFalse(provider.verifyCaller(context, callerUid, isDebugBuild = false, ::uidSignatureCheck))
    }

    @Test
    fun verifyCaller_nonDebuggableAmniQuest_deniedEvenInDebugBuildWithoutGrantOrSignature() {
        val callerUid = Process.myUid() + 101
        installCaller("com.alhaq.amniquest", callerUid, debuggable = false)

        assertFalse(provider.verifyCaller(context, callerUid, isDebugBuild = true, ::uidSignatureCheck))
        assertFalse(provider.verifyCaller(context, callerUid, isDebugBuild = false, ::uidSignatureCheck))
    }

    @Test
    fun verifyCaller_unknownDebuggableApp_deniedInDebugAndReleaseBuilds() {
        val callerUid = Process.myUid() + 102
        installCaller("com.untrusted.attacker", callerUid, debuggable = true)

        assertFalse(provider.verifyCaller(context, callerUid, isDebugBuild = true, ::uidSignatureCheck))
        assertFalse(provider.verifyCaller(context, callerUid, isDebugBuild = false, ::uidSignatureCheck))
    }

    @Test
    fun verifyCaller_explicitApiAuthStoreGrant_allowedInReleaseBuild() {
        val callerUid = Process.myUid() + 103
        installCaller("com.alhaq.amniquest", callerUid, debuggable = false)
        ApiAuthStore.setApiEnabled(context, enabled = true)
        ApiAuthStore.grant(context, "com.alhaq.amniquest")

        assertTrue(provider.verifyCaller(context, callerUid, isDebugBuild = false, ::uidSignatureCheck))
    }

    @Test
    fun verifyCaller_resignedGrantedPackage_deniedInReleaseBuild() {
        val callerUid = Process.myUid() + 104
        installCaller("com.alhaq.amniquest", callerUid, debuggable = false, signature = otherSignature)
        ApiAuthStore.setApiEnabled(context, enabled = true)
        ApiAuthStore.grant(context, "com.alhaq.amniquest")

        val attackerSignature = Signature("3333333333333333")
        installCaller("com.alhaq.amniquest", callerUid, debuggable = false, signature = attackerSignature)

        assertFalse(provider.verifyCaller(context, callerUid, isDebugBuild = false, ::uidSignatureCheck))
    }
}
