package com.alhaq.amnishield.trackers

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.alhaq.amnishield.CrashLogger
import com.alhaq.amnishield.blockers.WebsiteBlockerDetector
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/**
 * Dedicated tracker for monitoring browser website domain engagement.
 * Captures active browser domains from accessibility events passed by AmniShieldAccessibilityService,
 * attributes 2-second engagement intervals off the main thread on Dispatchers.IO,
 * and supports screen on/off power saving.
 */
class BrowserSessionTracker(
    private val service: AccessibilityService,
    private val savedPreferencesLoader: SavedPreferencesLoader,
    private val websiteBlockerDetector: WebsiteBlockerDetector,
    private val crashLogger: CrashLogger
) {
    private var isScreenOn = true
    private var isTrackingRunning = false
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var activeBrowserPackage: String? = null
    @Volatile
    private var activeDomain: String? = null

    private val flushLock = Any()
    private var pendingDomain: String? = null
    private var pendingUsageMs: Long = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val pollingRunnable = object : Runnable {
        override fun run() {
            if (!isScreenOn || !isTrackingRunning) return
            try {
                recordActiveBrowserSlice()
            } catch (e: Exception) {
                crashLogger.logNonFatalError("BrowserSessionTracker", "Error during browser usage recording", e)
            }
            if (isTrackingRunning && isScreenOn) {
                handler.postDelayed(this, 2000L)
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    handler.removeCallbacks(pollingRunnable)
                    flushPendingUsage()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    if (isTrackingRunning) {
                        handler.removeCallbacks(pollingRunnable)
                        handler.postDelayed(pollingRunnable, 2000L)
                    }
                }
            }
        }
    }

    fun start() {
        if (isTrackingRunning) return
        isTrackingRunning = true

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            service,
            screenReceiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )

        handler.removeCallbacks(pollingRunnable)
        handler.postDelayed(pollingRunnable, 2000L)
    }

    fun stop() {
        if (!isTrackingRunning) return
        isTrackingRunning = false
        activeBrowserPackage = null
        activeDomain = null
        handler.removeCallbacks(pollingRunnable)
        // Flush synchronously on stop before cancelling background jobs so trailing usage is never lost
        val domainToFlush: String?
        val msToFlush: Long
        synchronized(flushLock) {
            domainToFlush = pendingDomain
            msToFlush = pendingUsageMs
            pendingDomain = null
            pendingUsageMs = 0L
        }
        if (domainToFlush != null && msToFlush > 0L) {
            runCatching { savedPreferencesLoader.recordWebsiteUsage(domainToFlush, msToFlush) }
        }
        try {
            service.unregisterReceiver(screenReceiver)
        } catch (_: Exception) {}
        ioScope.coroutineContext.cancelChildren()
    }

    /**
     * Handles window and view events to capture active browser domains without polling Binder IPC.
     * Note: Adheres strictly to the Node Lifecycle Invariant - NEVER recycles [rootNode].
     */
    fun onAccessibilityEvent(event: AccessibilityEvent, rootNode: AccessibilityNodeInfo?) {
        if (!savedPreferencesLoader.isWebsiteUsageTrackingEnabled(true)) {
            activeBrowserPackage = null
            activeDomain = null
            return
        }

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isEmpty()) return

        if (WebsiteBlockerDetector.BROWSER_URL_BAR_IDS.containsKey(pkg)) {
            activeBrowserPackage = pkg
            val root = rootNode ?: return
            val domain = websiteBlockerDetector.extractCurrentDomain(root, pkg)
            if (domain != null) {
                val previousDomain = activeDomain
                activeDomain = domain
                if (previousDomain != null && domain != previousDomain) {
                    // Domain changed within the same tab or window: flush the previous site immediately
                    flushPendingUsage()
                    accumulateUsage(domain, 1000L)
                } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && previousDomain == null) {
                    accumulateUsage(domain, 1000L)
                }
            }
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val isTransientSystemWindow = pkg.equals("com.android.systemui", ignoreCase = true) ||
                pkg.equals("android", ignoreCase = true)
            if (!isTransientSystemWindow) {
                activeBrowserPackage = null
                activeDomain = null
                flushPendingUsage()
            }
        }
    }

    private fun recordActiveBrowserSlice() {
        if (!savedPreferencesLoader.isWebsiteUsageTrackingEnabled(true)) return
        val pkg = activeBrowserPackage ?: return
        if (!WebsiteBlockerDetector.BROWSER_URL_BAR_IDS.containsKey(pkg)) return
        val domain = activeDomain ?: return

        accumulateUsage(domain, 2000L)
    }

    private fun accumulateUsage(domain: String, deltaMs: Long) {
        val pendingFlushes = ArrayList<Pair<String, Long>>(2)
        synchronized(flushLock) {
            val prevDomain = pendingDomain
            if (prevDomain != null && prevDomain != domain && pendingUsageMs > 0L) {
                pendingFlushes.add(prevDomain to pendingUsageMs)
                pendingUsageMs = 0L
            }
            pendingDomain = domain
            pendingUsageMs += deltaMs
            if (pendingUsageMs >= FLUSH_THRESHOLD_MS) {
                pendingFlushes.add(domain to pendingUsageMs)
                pendingUsageMs = 0L
            }
        }
        if (pendingFlushes.isNotEmpty()) {
            ioScope.launch {
                for ((target, ms) in pendingFlushes) {
                    savedPreferencesLoader.recordWebsiteUsage(target, ms)
                }
            }
        }
    }

    fun flushPendingUsage() {
        val domainToFlush: String?
        val msToFlush: Long
        synchronized(flushLock) {
            domainToFlush = pendingDomain
            msToFlush = pendingUsageMs
            pendingDomain = null
            pendingUsageMs = 0L
        }
        if (domainToFlush != null && msToFlush > 0L) {
            ioScope.launch {
                savedPreferencesLoader.recordWebsiteUsage(domainToFlush, msToFlush)
            }
        }
    }

    companion object {
        private const val FLUSH_THRESHOLD_MS = 6_000L
    }
}
