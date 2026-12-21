package com.alhaq.amnishield.api

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.Window
import android.widget.Button
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.alhaq.amnishield.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Interactive authorization prompt for external apps requesting access to the
 * AmniShield bound API. Rejects obscured input to defend against overlay tapjacking.
 */
class ApiPermissionActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hardenWindow(window)

        val caller = resolveVerifiedCaller()
        if (caller == null) {
            finishWithResult(Activity.RESULT_CANCELED)
            return
        }

        if (ApiAuthStore.isAnyGranted(this, arrayOf(caller))) {
            finishWithResult(Activity.RESULT_OK)
            return
        }

        showGrantDialog(caller)
    }

    private fun resolveVerifiedCaller(): String? =
        callingPackage?.takeIf { it.isNotBlank() }

    private fun showGrantDialog(callerPackage: String) {
        val displayLabel = loadSanitizedLabel(callerPackage)
        val alertDialog = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.api_permission_title))
            .setMessage(getString(R.string.api_permission_message, displayLabel))
            .setCancelable(false)
            .setPositiveButton(R.string.api_permission_allow) { _, _ ->
                ApiAuthStore.setApiEnabled(this, true)
                ApiAuthStore.grant(this, callerPackage)
                finishWithResult(Activity.RESULT_OK)
            }
            .setNegativeButton(R.string.api_permission_deny) { _, _ ->
                finishWithResult(Activity.RESULT_CANCELED)
            }
            .setOnCancelListener {
                finishWithResult(Activity.RESULT_CANCELED)
            }
            .create()

        alertDialog.setOnShowListener {
            hardenWindow(alertDialog.window)
            alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)?.installObscuredTouchBlock()
        }
        alertDialog.show()
    }

    private fun finishWithResult(resultCode: Int) {
        setResult(resultCode)
        finish()
    }

    private fun hardenWindow(targetWindow: Window?) {
        targetWindow ?: return
        targetWindow.decorView.filterTouchesWhenObscured = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            targetWindow.setHideOverlayWindows(true)
        }
    }

    private fun Button.installObscuredTouchBlock() {
        filterTouchesWhenObscured = true
        setOnTouchListener { _, event ->
            val fullyObscured = (event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED) != 0
            val partiallyObscured = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0
            fullyObscured || partiallyObscured
        }
    }

    private fun loadSanitizedLabel(packageName: String): String {
        val resolved = runCatching {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        }.getOrDefault(packageName)

        return resolved
            .filterNot { it.isISOControl() }
            .trim()
            .take(MAX_LABEL_LENGTH)
            .ifEmpty { packageName }
    }

    private companion object {
        private const val MAX_LABEL_LENGTH = 100
    }
}
