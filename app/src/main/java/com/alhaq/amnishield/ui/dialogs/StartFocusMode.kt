package com.alhaq.amnishield.ui.dialogs

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.blockers.FocusModeBlocker
import com.alhaq.amnishield.databinding.DialogFocusModeBinding
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.FocusTimerNotificationController
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Dialog that collects focus session duration and mode before starting the countdown.
 */
class StartFocusMode(
    savedPreferencesLoader: SavedPreferencesLoader,
    private val onPositiveButtonPressed: () -> Unit
) : BaseDialog(savedPreferencesLoader) {

    private data class PendingSession(
        val durationMillis: Long,
        val modeType: Int
    )

    private var deferredSession: PendingSession? = null

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val queued = deferredSession
        deferredSession = null
        val hostContext = context ?: return@registerForActivityResult

        if (isGranted && queued != null) {
            launchFocusSession(queued)
        } else if (!isGranted) {
            Toast.makeText(
                hostContext,
                hostContext.getString(R.string.notification_permission_required),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogFocusModeBinding.inflate(layoutInflater)
        binding.focusModeMinsPicker.minValue = MIN_SESSION_MINUTES
        binding.focusModeMinsPicker.setValue(DEFAULT_SESSION_MINUTES)

        var chosenMode = savedPreferencesLoader?.getFocusModeData()?.modeType
            ?: Constants.FOCUS_MODE_BLOCK_SELECTED
        applyModeSelection(binding, chosenMode)

        binding.modeType.setOnCheckedChangeListener { _, checkedId ->
            chosenMode = when (checkedId) {
                binding.blockAll.id -> Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED
                else -> Constants.FOCUS_MODE_BLOCK_SELECTED
            }
        }

        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .setPositiveButton(getString(R.string.start)) { _, _ ->
                val session = PendingSession(
                    durationMillis = binding.focusModeMinsPicker.getValue() * MILLIS_PER_MINUTE,
                    modeType = chosenMode
                )
                proceedIfNotificationsAllowed(session)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun applyModeSelection(binding: DialogFocusModeBinding, modeType: Int) {
        if (modeType == Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED) {
            binding.blockAll.isChecked = true
        } else {
            binding.blockSelected.isChecked = true
        }
    }

    private fun proceedIfNotificationsAllowed(session: PendingSession) {
        if (canPostNotifications()) {
            launchFocusSession(session)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            deferredSession = session
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            promptForNotificationSettings()
        }
    }

    private fun canPostNotifications(): Boolean {
        val host = requireContext()
        val channelEnabled = NotificationManagerCompat.from(host).areNotificationsEnabled()
        if (!channelEnabled) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            host,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun promptForNotificationSettings() {
        val host = requireContext()
        MaterialAlertDialogBuilder(host)
            .setTitle(R.string.notification_permission_title)
            .setMessage(R.string.notification_permission_rationale)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, host.packageName)
                }
                startActivity(settingsIntent)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun launchFocusSession(session: PendingSession) {
        val startedAt = System.currentTimeMillis()
        val endsAt = startedAt + session.durationMillis

        savedPreferencesLoader?.apply {
            saveFocusModeData(
                FocusModeBlocker.FocusModeData(
                    isTurnedOn = true,
                    endTime = endsAt,
                    modeType = session.modeType
                )
            )
            saveFocusSessionStartTime(startedAt, endsAt)
        }

        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)

        FocusTimerNotificationController(requireContext()).startSessionCountdown(
            durationMillis = session.durationMillis,
            onComplete = {
                savedPreferencesLoader?.stopFocusSession()
                sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
            }
        )
        onPositiveButtonPressed()
    }

    companion object {
        private const val MIN_SESSION_MINUTES = 2
        private const val DEFAULT_SESSION_MINUTES = 3
        private const val MILLIS_PER_MINUTE = 60_000L
    }
}
