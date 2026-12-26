package com.alhaq.amnishield.ui.navigation

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.Fragment
import com.alhaq.amnishield.ui.fragments.BlocksManagerFragment
import com.alhaq.amnishield.ui.fragments.anti_uninstall.ChooseModeFragment
import com.alhaq.amnishield.ui.fragments.anti_uninstall.SetupPasswordModeFragment
import com.alhaq.amnishield.ui.fragments.anti_uninstall.SetupTimedModeFragment
import com.alhaq.amnishield.ui.fragments.features.PremiumFeaturesFragment
import com.alhaq.amnishield.ui.fragments.features.RoadmapFragment
import com.alhaq.amnishield.ui.fragments.installation.WelcomeFragment
import com.alhaq.amnishield.ui.fragments.usage.AllAppsUsageFragment

/**
 * Type-safe sealed navigation contract for legacy Fragment sub-screens still hosted by
 * [com.alhaq.amnishield.ui.activity.FragmentActivity] (onboarding, anti-uninstall,
 * Play Billing plans, roadmap, all-apps usage breakdown, and prefilled block manager).
 */
sealed class FragmentDestination(val key: String) {
    abstract fun createFragment(): Fragment
    open val requiresBypassPin: Boolean = false

    data class AppBlockerSchedules(val filterType: String = "App Blocker") : FragmentDestination("app_blocker_schedules") {
        override fun createFragment(): Fragment = BlocksManagerFragment().apply {
            arguments = Bundle().apply {
                putString("filter_type", filterType)
            }
        }
        override val requiresBypassPin: Boolean = true
    }

    data class BlocksManager(
        val filterType: String? = null,
        val action: String? = null,
        val prefillTarget: String? = null,
        val prefillApp: String? = null,
        val prefillWebsite: String? = null,
        val presetKeyword: String? = null,
        val initialTab: String? = null
    ) : FragmentDestination(BlocksManagerFragment.FRAGMENT_ID) {
        override fun createFragment(): Fragment = BlocksManagerFragment().apply {
            val args = Bundle().apply {
                filterType?.let { putString("filter_type", it) }
                action?.let { putString("action", it) }
                prefillTarget?.let { putString("prefill_target", it) }
                prefillApp?.let { putString("prefill_app", it) }
                prefillWebsite?.let { putString("prefill_website", it) }
                presetKeyword?.let { putString("preset_keyword", it) }
                initialTab?.let { putString("initial_tab", it) }
            }
            if (!args.isEmpty) {
                arguments = args
            }
        }
        override val requiresBypassPin: Boolean = true
    }

    data object AntiUninstall : FragmentDestination("anti_uninstall") {
        override fun createFragment(): Fragment = ChooseModeFragment()
        override val requiresBypassPin: Boolean = true
    }

    data object SetupPasswordMode : FragmentDestination("setup_password_mode") {
        override fun createFragment(): Fragment = SetupPasswordModeFragment()
        override val requiresBypassPin: Boolean = true
    }

    data object SetupTimedMode : FragmentDestination("setup_timed_mode") {
        override fun createFragment(): Fragment = SetupTimedModeFragment()
        override val requiresBypassPin: Boolean = true
    }

    data object PremiumFeatures : FragmentDestination("premium_features") {
        override fun createFragment(): Fragment = PremiumFeaturesFragment()
    }

    data object Roadmap : FragmentDestination("roadmap") {
        override fun createFragment(): Fragment = RoadmapFragment()
    }

    data object AllAppsUsage : FragmentDestination(AllAppsUsageFragment.FRAGMENT_ID) {
        override fun createFragment(): Fragment = AllAppsUsageFragment()
    }

    data object ManageLaunchLimits : FragmentDestination("manage_launch_limits") {
        override fun createFragment(): Fragment = BlocksManagerFragment().apply {
            arguments = Bundle().apply {
                putString("filter_type", "Limits")
            }
        }
        override val requiresBypassPin: Boolean = true
    }

    data object Welcome : FragmentDestination(WelcomeFragment.FRAGMENT_ID) {
        override fun createFragment(): Fragment = WelcomeFragment()
    }

    companion object {
        const val EXTRA_DESTINATION_KEY = "extra_destination_key"
        const val EXTRA_FEATURE_TYPE = "feature_type"
        const val EXTRA_FRAGMENT = "fragment"

        fun fromKey(key: String?, filterType: String? = null): FragmentDestination? {
            if (key.isNullOrBlank()) return null
            return when (key) {
                "app_blocker_schedules" -> AppBlockerSchedules(filterType ?: "App Blocker")
                BlocksManagerFragment.FRAGMENT_ID -> BlocksManager(filterType)
                "anti_uninstall", ChooseModeFragment.FRAGMENT_ID -> AntiUninstall
                "setup_password_mode" -> SetupPasswordMode
                "setup_timed_mode" -> SetupTimedMode
                "additional_features", "premium_features", PremiumFeaturesFragment.FRAGMENT_ID -> PremiumFeatures
                "roadmap" -> Roadmap
                "all_apps_usage", AllAppsUsageFragment.FRAGMENT_ID -> AllAppsUsage
                "manage_launch_limits" -> ManageLaunchLimits
                "welcome", WelcomeFragment.FRAGMENT_ID -> Welcome
                else -> null
            }
        }

        fun fromIntent(intent: Intent?): FragmentDestination? {
            if (intent == null) return null
            val filterType = intent.getStringExtra("filter_type")

            fun enrichBlocksDestination(dest: FragmentDestination?): FragmentDestination? {
                return if (dest is BlocksManager) {
                    dest.copy(
                        filterType = filterType ?: dest.filterType,
                        action = intent.getStringExtra("action"),
                        prefillTarget = intent.getStringExtra("prefill_target"),
                        prefillApp = intent.getStringExtra("prefill_app"),
                        prefillWebsite = intent.getStringExtra("prefill_website"),
                        presetKeyword = intent.getStringExtra("preset_keyword"),
                        initialTab = intent.getStringExtra("initial_tab")
                    )
                } else {
                    dest
                }
            }

            val explicitKey = intent.getStringExtra(EXTRA_DESTINATION_KEY)
            fromKey(explicitKey, filterType)?.let { return enrichBlocksDestination(it) }

            val featureType = intent.getStringExtra(EXTRA_FEATURE_TYPE)
            fromKey(featureType, filterType)?.let { return enrichBlocksDestination(it) }

            val fragmentKey = intent.getStringExtra(EXTRA_FRAGMENT)
            fromKey(fragmentKey, filterType)?.let { return enrichBlocksDestination(it) }

            return null
        }
    }
}
