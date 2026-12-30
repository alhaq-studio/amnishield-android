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
import com.alhaq.amnishield.databinding.FragmentSetupPasswordModeBinding
import com.alhaq.amnishield.permissions.PermissionsManager
import com.alhaq.amnishield.receivers.AdminReceiver
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Configures password-protected Anti-Uninstall lock after confirming device admin activation.
 * Stores only a salted hash produced by [PasswordHasher].
 */
class SetupPasswordModeFragment : Fragment() {

    private var _binding: FragmentSetupPasswordModeBinding? = null
    private val binding get() = _binding!!

    private val adminResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val ctx = context ?: return@registerForActivityResult
        if (PermissionsManager(ctx).isDeviceAdminEnabled()) {
            persistPasswordLock()
        } else {
            Toast.makeText(ctx, getString(R.string.device_admin_required), Toast.LENGTH_LONG).show()
            activity?.finish()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentSetupPasswordModeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnBack.setOnClickListener {
            activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.btnNextPass.setOnClickListener { onConfirmPasswordClick() }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun isOverwriteBlocked(ctx: Context): Boolean {
        if (arguments?.getBoolean(ARG_VERIFIED_MODE_CHANGE, false) == true) return false
        val antiPrefs = ctx.getSharedPreferences(PREFS_ANTI_UNINSTALL, Context.MODE_PRIVATE)
        val isActive = antiPrefs.getBoolean(KEY_ENABLED, false)
        return isActive && !SavedPreferencesLoader(ctx.applicationContext).isEmergencyWindowActive()
    }

    private fun onConfirmPasswordClick() {
        val ctx = requireContext()
        if (isOverwriteBlocked(ctx)) {
            Toast.makeText(
                ctx,
                "Active Anti-Uninstall protection must be disabled before changing mode or password.",
                Toast.LENGTH_LONG
            ).show()
            parentFragmentManager.popBackStack()
            return
        }
        val candidate = binding.password.text?.toString().orEmpty()
        val validationError = when {
            candidate.isEmpty() -> R.string.please_enter_a_password
            candidate.length < MIN_PASSWORD_LENGTH -> R.string.password_must_be_at_least_4_characters
            else -> null
        }
        if (validationError != null) {
            Toast.makeText(ctx, getString(validationError), Toast.LENGTH_SHORT).show()
            return
        }

        MaterialAlertDialogBuilder(ctx)
            .setTitle(getString(R.string.alert))
            .setMessage(getString(R.string.are_you_sure_you_want_to_turn_on_anti_uninstall_there_is_no_turning_back))
            .setPositiveButton(getString(R.string.i_understand)) { _, _ -> ensureAdminThenPersist() }
            .setNegativeButton(getString(R.string.cancel)) { _, _ -> activity?.finish() }
            .show()
    }

    private fun ensureAdminThenPersist() {
        val ctx = context ?: return
        if (PermissionsManager(ctx).isDeviceAdminEnabled()) {
            persistPasswordLock()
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

    private fun persistPasswordLock() {
        val hostActivity = activity ?: return
        if (isOverwriteBlocked(hostActivity)) {
            Toast.makeText(
                hostActivity,
                "Active Anti-Uninstall protection must be disabled before changing mode or password.",
                Toast.LENGTH_LONG
            ).show()
            parentFragmentManager.popBackStack()
            return
        }
        val passwordBinding = _binding ?: return
        val hashedSecret = PasswordHasher.hash(passwordBinding.password.text?.toString().orEmpty())

        hostActivity.getSharedPreferences(PREFS_ANTI_UNINSTALL, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, true)
            .putBoolean(KEY_CONFIG_LOCKED, true)
            .putString(KEY_PASSWORD_HASH, hashedSecret)
            .putInt(KEY_MODE, Constants.ANTI_UNINSTALL_PASSWORD_MODE)
            .commit()

        val refresh = Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL)
            .setPackage(hostActivity.packageName)
        hostActivity.sendBroadcast(refresh)
        hostActivity.finish()
    }

    companion object {
        const val ARG_VERIFIED_MODE_CHANGE = "verified_mode_change"
        private const val MIN_PASSWORD_LENGTH = 4
        private const val PREFS_ANTI_UNINSTALL = "anti_uninstall"
        private const val KEY_ENABLED = "is_anti_uninstall_on"
        private const val KEY_CONFIG_LOCKED = "is_configuring_blocked"
        private const val KEY_PASSWORD_HASH = "password"
        private const val KEY_MODE = "mode"
    }
}
