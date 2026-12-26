package com.alhaq.amnishield.permissions

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.alhaq.amnishield.receivers.AdminReceiver
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.AccessibilityUtils

/**
 * Checks runtime privilege states and constructs Android Settings intents
 * required during onboarding and feature activation.
 */
class PermissionsManager(private val context: Context) {

    fun isAccessibilityServiceEnabled(): Boolean =
        AccessibilityUtils.isAccessibilityServiceEnabled(context, AmniShieldAccessibilityService::class.java)

    fun isDeviceAdminEnabled(): Boolean {
        val policyManager = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return policyManager.isAdminActive(ComponentName(context, AdminReceiver::class.java))
    }

    fun isDrawOverOtherAppsEnabled(): Boolean = Settings.canDrawOverlays(context)

    @Suppress("DEPRECATION")
    fun isUsageStatsPermissionGranted(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val opResult = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return opResult == AppOpsManager.MODE_ALLOWED
    }

    fun areNotificationsEnabled(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun getAccessibilityServiceIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun getDeviceAdminIntent(): Intent =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(context, AdminReceiver::class.java))
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, ADMIN_EXPLANATION)
        }

    fun getDrawOverOtherAppsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    fun getUsageStatsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    fun getNotificationPermissionIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    private companion object {
        private const val ADMIN_EXPLANATION = "Enable admin to enable anti uninstall."
    }
}
