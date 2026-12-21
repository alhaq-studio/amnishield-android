package com.alhaq.amnishield.ui.activity

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.dialogs.StartFocusMode
import com.alhaq.amnishield.utils.AccessibilityDisclosureDialog
import com.alhaq.amnishield.utils.AccessibilityUtils
import com.alhaq.amnishield.utils.SavedPreferencesLoader

/**
 * Trampoline entry point invoked from launcher shortcuts to start a Focus session
 * or route the user through accessibility disclosure and setup when inactive.
 */
class ShortcutActivity : AppCompatActivity() {

    private lateinit var preferencesLoader: SavedPreferencesLoader

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        preferencesLoader = SavedPreferencesLoader(this)

        if (preferencesLoader.getFocusModeData().isTurnedOn) {
            Toast.makeText(this, "Focus Mode is already active", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        if (!AccessibilityUtils.isAccessibilityServiceEnabled(this, AmniShieldAccessibilityService::class.java)) {
            promptForAccessibilitySetup()
            return
        }

        launchFocusSessionSheet()
    }

    private fun promptForAccessibilitySetup() {
        AccessibilityDisclosureDialog.show(
            context = this,
            onAgree = {
                launchAccessibilitySettings(AmniShieldAccessibilityService::class.java)
                finish()
            },
            onDecline = {
                finish()
            },
        )
    }

    private fun launchAccessibilitySettings(serviceClass: Class<*>) {
        val componentKey = ComponentName(this, serviceClass).flattenToString()
        val targetedIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            putExtra(EXTRA_FRAGMENT_ARGS_KEY, componentKey)
        }
        runCatching { startActivity(targetedIntent) }
            .onFailure { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    }

    private fun launchFocusSessionSheet() {
        StartFocusMode(
            savedPreferencesLoader = preferencesLoader,
            onPositiveButtonPressed = { finish() },
        ).show(supportFragmentManager, DIALOG_TAG)
    }

    private companion object {
        private const val DIALOG_TAG = "start_focus_mode_from_shortcut"
        private const val EXTRA_FRAGMENT_ARGS_KEY = ":settings:fragment_args_key"
    }
}
