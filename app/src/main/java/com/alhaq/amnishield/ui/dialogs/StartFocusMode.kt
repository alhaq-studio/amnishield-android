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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.blockers.FocusModeBlocker
import com.alhaq.amnishield.databinding.DialogFocusModeBinding
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.NotificationTimerManager
import com.alhaq.amnishield.utils.SavedPreferencesLoader

class StartFocusMode(
    savedPreferencesLoader: SavedPreferencesLoader,
    private val onPositiveButtonPressed: () -> Unit
) : BaseDialog(savedPreferencesLoader) {

    private var pendingFocusDuration: Long? = null
    private var pendingFocusMode: Int? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val duration = pendingFocusDuration
            val mode = pendingFocusMode
            if (duration != null && mode != null && context != null) {
                startFocusModeSession(duration, mode)
            }
        } else {
            context?.let { ctx ->
                Toast.makeText(
                    ctx,
                    ctx.getString(R.string.notification_permission_required),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        pendingFocusDuration = null
        pendingFocusMode = null
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        // Inflate the custom dialog layout
        val dialogFocusModeBinding = DialogFocusModeBinding.inflate(layoutInflater)
        val previousData = savedPreferencesLoader?.getFocusModeData()
        dialogFocusModeBinding.focusModeMinsPicker.setValue(3)
        dialogFocusModeBinding.focusModeMinsPicker.minValue = 2

        var selectedMode = previousData?.modeType ?: Constants.FOCUS_MODE_BLOCK_SELECTED
        when (selectedMode) {
            Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED -> dialogFocusModeBinding.blockAll.isChecked = true
            else -> dialogFocusModeBinding.blockSelected.isChecked = true
        }

        dialogFocusModeBinding.modeType.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                dialogFocusModeBinding.blockAll.id -> selectedMode =
                    Constants.FOCUS_MODE_BLOCK_ALL_EX_SELECTED

                dialogFocusModeBinding.blockSelected.id -> selectedMode =
                    Constants.FOCUS_MODE_BLOCK_SELECTED
            }
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setView(dialogFocusModeBinding.root)
            .setPositiveButton(getString(R.string.start)) { _, _ ->
                val totalMillis = dialogFocusModeBinding.focusModeMinsPicker.getValue() * 60000L
                val mode = selectedMode
                if (ensureNotificationPermission(totalMillis, mode)) {
                    startFocusModeSession(totalMillis, mode)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun ensureNotificationPermission(duration: Long, mode: Int): Boolean {
        if (hasNotificationPermission()) {
            return true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingFocusDuration = duration
            pendingFocusMode = mode
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            showNotificationPermissionDialog()
        }
        return false
    }

    private fun hasNotificationPermission(): Boolean {
        val notificationsEnabled = NotificationManagerCompat.from(requireContext()).areNotificationsEnabled()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return notificationsEnabled
        }
        val postNotificationsGranted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        return notificationsEnabled && postNotificationsGranted
    }

    private fun showNotificationPermissionDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.notification_permission_title)
            .setMessage(R.string.notification_permission_rationale)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
                }
                startActivity(intent)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun startFocusModeSession(duration: Long, mode: Int) {
        val startTime = System.currentTimeMillis()
        val endTime = startTime + duration
        
        savedPreferencesLoader?.saveFocusModeData(
            FocusModeBlocker.FocusModeData(
                true,
                endTime,
                mode
            )
        )
        
        // Save focus session start time to track later
        savedPreferencesLoader?.saveFocusSessionStartTime(startTime, endTime)
        
        sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
        val timer = NotificationTimerManager(requireContext())
        timer.startTimer(
            totalMillis = duration,
            onFinishCallback = {
                savedPreferencesLoader?.stopFocusSession()
                sendRefreshRequest(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_FOCUS_MODE)
            }
        )
        onPositiveButtonPressed()
    }
}
