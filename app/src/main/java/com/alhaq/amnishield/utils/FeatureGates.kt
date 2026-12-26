package com.alhaq.amnishield.utils

/**
 * Runtime and compile-time feature gates (Path B: Offline + E2EE Cloud Rule Sync Only).
 *
 * All underlying Web Admin Console / Managed Portal sync code remains intact. Public builds
 * keep `ADMIN_PORTAL_PUBLIC_ENABLED = false` while allowing developer-preview accounts
 * (`profiles.is_developer_admin = true`) to unlock Admin Portal controls.
 *
 * See `FEATURE_GATES.md` and `docs/ADMIN_CONSOLE_PLAN.md`.
 */
object FeatureGates {
    const val ADMIN_PORTAL_PUBLIC_ENABLED: Boolean = false
    const val CLOUD_RULE_SYNC_ENABLED: Boolean = true

    fun isAdminPortalEnabled(isDeveloperAdmin: Boolean = false): Boolean =
        ADMIN_PORTAL_PUBLIC_ENABLED || isDeveloperAdmin
}
