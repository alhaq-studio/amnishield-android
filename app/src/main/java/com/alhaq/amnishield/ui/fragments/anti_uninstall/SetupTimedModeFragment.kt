package com.alhaq.amnishield.ui.fragments.anti_uninstall

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.databinding.DialogPermissionInfoBinding
import com.alhaq.amnishield.databinding.FragmentSetupTimedModeBinding
import com.alhaq.amnishield.permissions.PermissionsManager
import com.alhaq.amnishield.receivers.AdminReceiver
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar

/**
 * Configures date-bounded Anti-Uninstall protection once device admin is enabled.
 */
class SetupTimedModeFragment : Fragment() {

    private data class LockSelection(val formattedDate: String, val unlockEpochMs: Long)

    private var _binding: FragmentSetupTimedModeBinding? = null
    private val binding get() = _binding!!
    private var pendingSelection: LockSelection? = null

    private val adminResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val ctx = context ?: return@registerForActivityResult
        if (!PermissionsManager(ctx).isDeviceAdminEnabled()) {
            Toast.makeText(ctx, getString(R.string.device_admin_required), Toast.LENGTH_LONG).show()
            activity?.finish()
            return@registerForActivityResult
        }
        pendingSelection?.let(::persistTimedLock)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentSetupTimedModeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnBack.setOnClickListener {
            activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.calendarView.minDate = binding.calendarView.date
        binding.calendarView.setOnDateChangeListener { _, year, month, day ->
            pendingSelection = buildLockSelection(year, month, day)
        }
        val loader = SavedPreferencesLoader(requireContext().applicationContext)
        binding.txtSetupEmergencyCooldownValue.text = "${loader.getEmergencyAccessCooldownMinutes()} mins"
        binding.cardSetupEmergencyCooldown.setOnClickListener {
            showSetupCooldownDialog(loader)
        }
        binding.turnOnTimed.setOnClickListener { onConfirmDateClick() }
    }

    private fun showSetupCooldownDialog(loader: SavedPreferencesLoader) {
        val currentMins = loader.getEmergencyAccessCooldownMinutes()
        AntiUninstallCooldownDialog.show(
            context = requireContext(),
            title = getString(R.string.emergency_access_cooldown_title),
            subtitle = "Wait time before an early emergency override unlocks. Minimum: 2 minutes (5 minutes recommended).",
            selectedMinutes = currentMins,
            minAllowedMinutes = 2,
            onSelectMinutes = { mins ->
                loader.setEmergencyAccessCooldownMinutes(mins)
                binding.txtSetupEmergencyCooldownValue.text = "$mins mins"
            }
        )
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun buildLockSelection(year: Int, monthZeroBased: Int, day: Int): LockSelection {
        val endOfDay = Calendar.getInstance().apply {
            set(year, monthZeroBased, day, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return LockSelection(
            formattedDate = "${monthZeroBased + 1}/$day/$year",
            unlockEpochMs = endOfDay.timeInMillis,
        )
    }

    private fun isOverwriteBlocked(ctx: Context): Boolean {
        if (arguments?.getBoolean(SetupPasswordModeFragment.ARG_VERIFIED_MODE_CHANGE, false) == true) return false
        val antiPrefs = ctx.getSharedPreferences(PREFS_ANTI_UNINSTALL, Context.MODE_PRIVATE)
        val isActive = antiPrefs.getBoolean(KEY_ENABLED, false)
        return isActive && !SavedPreferencesLoader(ctx.applicationContext).isEmergencyWindowActive()
    }

    private fun onConfirmDateClick() {
        val ctx = requireContext()
        if (isOverwriteBlocked(ctx)) {
            Toast.makeText(
                ctx,
                "Active Anti-Uninstall protection must be disabled before changing mode or end date.",
                Toast.LENGTH_LONG
            ).show()
            parentFragmentManager.popBackStack()
            return
        }
        val chosen = pendingSelection
        if (chosen == null) {
            Toast.makeText(ctx, getString(R.string.please_select_a_date), Toast.LENGTH_SHORT).show()
            return
        }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(getString(R.string.alert))
            .setMessage(getString(R.string.are_you_sure_you_want_to_turn_on_anti_uninstall_there_is_no_turning_back))
            .setPositiveButton(getString(R.string.i_understand)) { _, _ -> ensureAdminThenPersist(chosen) }
            .setNegativeButton(getString(R.string.cancel)) { _, _ -> activity?.finish() }
            .show()
    }

    private fun ensureAdminThenPersist(selection: LockSelection) {
        val ctx = context ?: return
        if (PermissionsManager(ctx).isDeviceAdminEnabled()) {
            persistTimedLock(selection)
        } else {
            presentAdminExplanationDialog()
        }
    }

    private fun presentAdminExplanationDialog() {
        val ctx = requireContext()
        val sheetBinding = DialogPermissionInfoBinding.inflate(layoutInflater).apply {
            title.text = getString(R.string.enable_2, getString(R.string.anti_uninstall))
            desc.text = getString(R.string.device_admin_perm)
            point1.text = getString(R.string.prevent_uninstallation_attempts_until_a_set_condition_is_met)
            point2.visibility = View.GONE
            point3.visibility = View.GONE
            point4.visibility = View.GONE
            btnGuide.visibility = View.GONE
        }

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setView(sheetBinding.root)
            .setCancelable(false)
            .create()

        sheetBinding.btnReject.setOnClickListener {
            dialog.dismiss()
            activity?.finish()
        }
        sheetBinding.btnAccept.setOnClickListener {
            dialog.dismiss()
            launchAdminActivation()
        }
        dialog.show()
    }

    private fun launchAdminActivation() {
        val ctx = requireContext()
        val activationIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(ctx, AdminReceiver::class.java))
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.device_admin_perm))
        }
        adminResultLauncher.launch(activationIntent)
    }

    private fun persistTimedLock(selection: LockSelection) {
        val hostActivity = activity ?: return
        if (isOverwriteBlocked(hostActivity)) {
            Toast.makeText(
                hostActivity,
                "Active Anti-Uninstall protection must be disabled before changing mode or end date.",
                Toast.LENGTH_LONG
            ).show()
            parentFragmentManager.popBackStack()
            return
        }
        hostActivity.getSharedPreferences(PREFS_ANTI_UNINSTALL, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, true)
            .putBoolean(KEY_CONFIG_LOCKED, true)
            .putString(KEY_LEGACY_DATE, selection.formattedDate)
            .putLong(KEY_UNLOCK_EPOCH_MS, selection.unlockEpochMs)
            .putInt(KEY_MODE, Constants.ANTI_UNINSTALL_TIMED_MODE)
            .commit()

        val refresh = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL)
            .setPackage(hostActivity.packageName)
        hostActivity.sendBroadcast(refresh)
        hostActivity.finish()
    }

    private companion object {
        private const val PREFS_ANTI_UNINSTALL = "anti_uninstall"
        private const val KEY_ENABLED = "is_anti_uninstall_on"
        private const val KEY_CONFIG_LOCKED = "is_configuring_blocked"
        private const val KEY_LEGACY_DATE = "date"
        private const val KEY_UNLOCK_EPOCH_MS = "unlock_at_millis"
        private const val KEY_MODE = "mode"
    }
}
