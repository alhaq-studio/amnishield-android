package com.alhaq.amnishield.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureGatesTest {

    @Test
    fun betaFeatureStages_matchExpectedPolicy() {
        assertEquals(ReleaseStage.BETA, FeatureGates.STAGE_ADVANCED)
        assertEquals(ReleaseStage.BETA, FeatureGates.STAGE_CLOUD_SYNC)
        assertEquals(ReleaseStage.BETA, FeatureGates.STAGE_ANTI_UNINSTALL)
        assertEquals(ReleaseStage.BETA, FeatureGates.STAGE_ANTI_BYPASS)
    }

    @Test
    fun isPreviewEnabled_requiresBothEligibilityAndLocalToggle() {
        assertFalse(FeatureGates.isPreviewEnabled(isSupporterEligible = false, localToggleEnabled = false))
        assertFalse(FeatureGates.isPreviewEnabled(isSupporterEligible = false, localToggleEnabled = true))
        assertFalse(FeatureGates.isPreviewEnabled(isSupporterEligible = true, localToggleEnabled = false))
        assertTrue(FeatureGates.isPreviewEnabled(isSupporterEligible = true, localToggleEnabled = true))
    }

    @Test
    fun adminPortalGate_remainsSeparateFromPreview() {
        assertFalse(FeatureGates.ADMIN_PORTAL_PUBLIC_ENABLED)
        assertFalse(FeatureGates.isAdminPortalEnabled(isDeveloperAdmin = false))
        assertTrue(FeatureGates.isAdminPortalEnabled(isDeveloperAdmin = true))
    }
}
