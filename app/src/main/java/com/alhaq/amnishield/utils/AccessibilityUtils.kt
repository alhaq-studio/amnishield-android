package com.alhaq.amnishield.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Recycles an [AccessibilityNodeInfo] on API < 33 where platform node pooling was active.
 * On API 33+, [AccessibilityNodeInfo.recycle] is a deprecated no-op managed by the GC.
 */
fun AccessibilityNodeInfo.recycleCompat() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        try {
            @Suppress("DEPRECATION")
            recycle()
        } catch (_: Exception) {
        }
    }
}

/**
 * Returns a copy of this [AccessibilityNodeInfo], using the copy constructor on API 30+
 * and the legacy [AccessibilityNodeInfo.obtain] factory on API 26-29.
 */
fun AccessibilityNodeInfo.obtainCopyCompat(): AccessibilityNodeInfo {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        AccessibilityNodeInfo(this)
    } else {
        @Suppress("DEPRECATION")
        AccessibilityNodeInfo.obtain(this)
    }
}

/**
 * Shared accessibility node search and traversal utilities.
 */
object AccessibilityUtils {

    /**
     * Safely finds an [AccessibilityNodeInfo] by view ID from [node], recycling all candidate matches
     * except the returned first match.
     * Note: Respects the Node Lifecycle Invariant - NEVER recycles the parent [node].
     */
    fun findElementById(node: AccessibilityNodeInfo?, id: String?): AccessibilityNodeInfo? {
        if (node == null || id.isNullOrEmpty()) return null
        return try {
            val matches = node.findAccessibilityNodeInfosByViewId(id)
            if (matches.isNullOrEmpty()) {
                null
            } else {
                for (i in 1 until matches.size) {
                    matches[i].recycleCompat()
                }
                matches[0]
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Resolves the default home launcher package name from [PackageManager].
     */
    fun getDefaultLauncherPackageName(packageManager: PackageManager): String? {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
            }
            val resolveInfo = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            resolveInfo?.activityInfo?.packageName
        } catch (e: Exception) {
            null
        }
    }
    /**
     * Check if a specific AccessibilityService is enabled in Android settings.
     */
    fun isAccessibilityServiceEnabled(
        context: Context,
        serviceClass: Class<out android.accessibilityservice.AccessibilityService>
    ): Boolean {
        val serviceName = android.content.ComponentName(context, serviceClass).flattenToString()
        val enabledServices = android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val isAccessibilityEnabled = android.provider.Settings.Secure.getInt(
            context.contentResolver,
            android.provider.Settings.Secure.ACCESSIBILITY_ENABLED,
            0
        )
        return isAccessibilityEnabled == 1 && enabledServices.contains(serviceName)
    }
}
