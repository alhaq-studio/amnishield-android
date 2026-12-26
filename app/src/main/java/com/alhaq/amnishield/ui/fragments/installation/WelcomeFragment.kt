package com.alhaq.amnishield.ui.fragments.installation

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import com.alhaq.amnishield.ui.activity.MainActivity
import com.alhaq.amnishield.ui.screens.OnboardingFlowHost

/**
 * Fragment container mounting [OnboardingFlowHost] for first-launch setup and consent.
 */
class WelcomeFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            OnboardingFlowHost(
                initialStep = INITIAL_ONBOARDING_STEP,
                onFinishOnboarding = ::recordCompletionAndLaunchHome,
            )
        }
    }

    private fun recordCompletionAndLaunchHome() {
        val hostContext = context ?: return
        hostContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FIRST_LAUNCH_COMPLETE, true)
            .apply()

        val launchMain = Intent(hostContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(launchMain)
        activity?.finish()
    }

    companion object {
        const val FRAGMENT_ID = "welcome_fragment"
        private const val INITIAL_ONBOARDING_STEP = 1
        private const val PREFS_NAME = "AppPreferences"
        private const val KEY_FIRST_LAUNCH_COMPLETE = "isFirstLaunchComplete"
    }
}
