package com.alhaq.amnishield.blockers

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import com.alhaq.amnishield.Constants
import java.util.concurrent.ConcurrentHashMap

/**
 * Detects browser applications that lack a supported address-bar selector
 * so keyword filtering can block unsupported browsers when enabled.
 */
class UnsupportedBrowserGuard(
    private val service: AccessibilityService
) : BaseBlocker() {

    private val classificationCache = ConcurrentHashMap<String, Boolean>()

    @Volatile
    var isEnabled: Boolean = false

    fun shouldBlockEvent(event: AccessibilityEvent): Boolean {
        if (!isEnabled) return false
        val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return false
        val cached = classificationCache[pkg]
        if (cached != null) return cached

        val isUnsupported = canHandleWebLinks(pkg) && !KeywordBlocker.URL_BAR_ID_LIST.containsKey(pkg)
        classificationCache[pkg] = isUnsupported
        return isUnsupported
    }

    fun clearCache() {
        classificationCache.clear()
    }

    private fun canHandleWebLinks(packageName: String): Boolean {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse(Constants.AMNISHIELD_WEBSITE_URL)).apply {
            `package` = packageName
        }
        val pm = service.packageManager
        val handlers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                probe,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return handlers.isNotEmpty()
    }
}
