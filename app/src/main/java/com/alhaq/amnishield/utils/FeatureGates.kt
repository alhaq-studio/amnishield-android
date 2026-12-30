package com.alhaq.amnishield.utils

/**
 * Release maturity stages for features across the AmniShield ecosystem.
 *
 * - [STABLE]: Production-ready core features enabled for everyone.
 * - [BETA]: Available to users, labeled clearly as still stabilizing.
 * - [PREVIEW]: Unstable pre-beta in-app features wired into the binary behind a local
 *   switch. This is strictly a local feature-enabler — never online registration,
 *   enrollment, telemetry opt-in, or an automatic update channel.
 */
enum class ReleaseStage(val label: String) {
    STABLE("STABLE"),
    BETA("BETA"),
    PREVIEW("PREVIEW")
}

/**
 * Runtime and compile-time feature gates (Path B: Offline + E2EE Cloud Rule Sync Only).
 *
 * All underlying Web Admin Console / Managed Portal sync code remains intact. Public builds
 * keep `ADMIN_PORTAL_PUBLIC_ENABLED = false` while allowing developer-preview accounts
 * (`profiles.is_developer_admin = true`) to unlock Admin Portal controls.
 *
 * See `docs/FEATURE_GATES.md` and `docs/ADMIN_CONSOLE_PLAN.md`.
 */
object FeatureGates {
    const val ADMIN_PORTAL_PUBLIC_ENABLED: Boolean = false
    const val CLOUD_RULE_SYNC_ENABLED: Boolean = true

    // Feature-group release stages
    val STAGE_ADVANCED: ReleaseStage = ReleaseStage.BETA
    val STAGE_CLOUD_SYNC: ReleaseStage = ReleaseStage.BETA
    val STAGE_ANTI_UNINSTALL: ReleaseStage = ReleaseStage.BETA
    val STAGE_ANTI_BYPASS: ReleaseStage = ReleaseStage.BETA

    fun isAdminPortalEnabled(isDeveloperAdmin: Boolean = false): Boolean =
        ADMIN_PORTAL_PUBLIC_ENABLED || isDeveloperAdmin

    /**
     * Returns true only when the user holds an eligible supporter tier
     * (Paid Pro / valid ECDSA license, Verified Founder Pass, or Community/Compassionate Access)
     * AND has locally turned on Preview (Pre-Beta) features in Settings -> Advanced.
     */
    fun isPreviewEnabled(isSupporterEligible: Boolean, localToggleEnabled: Boolean): Boolean =
        isSupporterEligible && localToggleEnabled
}
