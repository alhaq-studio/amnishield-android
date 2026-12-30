package com.alhaq.amnishield.ui.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.alhaq.amnishield.databinding.OverlayUsageStatBinding
import com.alhaq.amnishield.utils.SavedPreferencesLoader

/**
 * Coordinates the lifecycle and layout of the floating short-form video session pill.
 * Uses TYPE_ACCESSIBILITY_OVERLAY when hosted by an [AccessibilityService], otherwise
 * falls back to application overlay window placement.
 */
class UsageStatOverlayManager(private val context: Context) {

    var binding: OverlayUsageStatBinding? = null
    var isOverlayVisible: Boolean = false
        private set
    var reelsScrolledThisSession: Int = 0
    var sessionWatchSeconds: Long = 0L

    private val mainThread = Handler(Looper.getMainLooper())
    private var attachedWindow: WindowManager? = null
    private var activeRootView: View? = null
    private var activeParams: LayoutParams? = null
    private var anchorGravity: Int = Gravity.TOP or Gravity.END
    private var configReceiverRegistered: Boolean = false

    private val orientationListener = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_CONFIGURATION_CHANGED) return
            postToMain { repositionIfVisible(insets = null) }
        }
    }

    @SuppressLint("InlinedApi")
    fun startDisplaying(
        positionGravity: Int = Gravity.TOP or Gravity.END,
        initialCount: Int = 0,
        initialWatchTimeSeconds: Long = 0L,
        mode: Int = SavedPreferencesLoader.OVERLAY_MODE_BOTH,
    ) {
        reelsScrolledThisSession = initialCount
        sessionWatchSeconds = initialWatchTimeSeconds
        anchorGravity = positionGravity

        postToMain {
            if (activeRootView != null && isOverlayVisible) {
                binding?.let { renderMetrics(it, reelsScrolledThisSession, sessionWatchSeconds, mode) }
                return@postToMain
            }
            attachOverlayWindow(mode)
        }
    }

    fun updateCounter(
        reelsCount: Int,
        watchTimeSeconds: Long,
        mode: Int = SavedPreferencesLoader.OVERLAY_MODE_BOTH,
    ) {
        reelsScrolledThisSession = reelsCount
        sessionWatchSeconds = watchTimeSeconds
        postToMain {
            binding?.let { renderMetrics(it, reelsCount, watchTimeSeconds, mode) }
        }
    }

    fun removeOverlay() {
        postToMain {
            unregisterConfigReceiver()
            detachOverlayWindow()
            resetSessionState()
        }
    }

    private fun attachOverlayWindow(mode: Int) {
        val inflated = runCatching {
            OverlayUsageStatBinding.inflate(LayoutInflater.from(context))
        }.getOrElse { err ->
            Log.e(TAG, "Failed inflating usage stat overlay layout", err)
            return
        }

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val windowType = resolveOverlayWindowType()
        val layoutParams = createWindowParams(windowType)
        updateWindowOffsets(inflated.root, layoutParams, insets = null)

        ViewCompat.setOnApplyWindowInsetsListener(inflated.root) { view, insets ->
            val params = activeParams
            if (params != null && isOverlayVisible) {
                val oldX = params.x
                val oldY = params.y
                updateWindowOffsets(view, params, insets)
                if (oldX != params.x || oldY != params.y) {
                    runCatching { wm.updateViewLayout(view, params) }
                }
            }
            insets
        }

        runCatching {
            wm.addView(inflated.root, layoutParams)
        }.onSuccess {
            attachedWindow = wm
            activeRootView = inflated.root
            activeParams = layoutParams
            binding = inflated
            isOverlayVisible = true
            renderMetrics(inflated, reelsScrolledThisSession, sessionWatchSeconds, mode)
            registerConfigReceiver()
            Log.d(TAG, "Usage stat overlay attached (windowType=$windowType)")
        }.onFailure { err ->
            Log.e(TAG, "Unable to attach usage stat overlay", err)
            resetSessionState()
        }
    }

    private fun detachOverlayWindow() {
        val root = activeRootView
        val wm = attachedWindow
        if (root != null && wm != null) {
            runCatching {
                wm.removeView(root)
                Log.d(TAG, "Usage stat overlay detached")
            }.onFailure { err ->
                Log.e(TAG, "Error detaching usage stat overlay", err)
            }
        }
    }

    private fun resetSessionState() {
        attachedWindow = null
        activeRootView = null
        activeParams = null
        binding = null
        isOverlayVisible = false
        reelsScrolledThisSession = 0
        sessionWatchSeconds = 0L
    }

    private fun registerConfigReceiver() {
        if (configReceiverRegistered) return
        val registered = runCatching {
            ContextCompat.registerReceiver(
                context,
                orientationListener,
                IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        configReceiverRegistered = registered
    }

    private fun unregisterConfigReceiver() {
        if (!configReceiverRegistered) return
        runCatching { context.unregisterReceiver(orientationListener) }
        configReceiverRegistered = false
    }

    private fun repositionIfVisible(insets: WindowInsetsCompat?) {
        val root = activeRootView ?: return
        val params = activeParams ?: return
        updateWindowOffsets(root, params, insets)
        runCatching {
            attachedWindow?.updateViewLayout(root, params)
        }.onFailure { err ->
            Log.w(TAG, "Overlay reposition failed", err)
        }
    }

    private fun resolveOverlayWindowType(): Int =
        if (context is AccessibilityService) {
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            LayoutParams.TYPE_APPLICATION_OVERLAY
        }

    private fun createWindowParams(windowType: Int): LayoutParams = LayoutParams(
        LayoutParams.WRAP_CONTENT,
        LayoutParams.WRAP_CONTENT,
        windowType,
        LayoutParams.FLAG_NOT_FOCUSABLE or
            LayoutParams.FLAG_NOT_TOUCHABLE or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun updateWindowOffsets(
        view: View,
        params: LayoutParams,
        insets: WindowInsetsCompat?,
    ) {
        val density = context.resources.displayMetrics.density
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val safeBounds = (insets ?: ViewCompat.getRootWindowInsets(view))
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val horizontalCutout = maxOf(safeBounds?.left ?: 0, safeBounds?.right ?: 0)
        val topInset = safeBounds?.top ?: 0

        val baseX = (16f * density).toInt()
        val baseY = ((if (landscape) 24f else 72f) * density).toInt()

        params.gravity = anchorGravity
        params.x = baseX + horizontalCutout
        params.y = maxOf(baseY, topInset + (12f * density).toInt())
    }

    private fun renderMetrics(
        viewBinding: OverlayUsageStatBinding,
        reelsCount: Int,
        watchTimeSeconds: Long,
        mode: Int,
    ) {
        val countLabel = if (reelsCount == 1) "1 Reel" else "${reelsCount.coerceAtLeast(0)} Reels"
        val elapsedLabel = formatElapsed(watchTimeSeconds)

        val showCount = mode != SavedPreferencesLoader.OVERLAY_MODE_TIME
        val showTime = mode != SavedPreferencesLoader.OVERLAY_MODE_COUNT
        viewBinding.overlayCounterText.visibility = if (showCount) View.VISIBLE else View.GONE
        viewBinding.overlayDivider.visibility = if (showCount && showTime) View.VISIBLE else View.GONE
        viewBinding.timeElapsedTxt.visibility = if (showTime) View.VISIBLE else View.GONE

        if (showCount) viewBinding.overlayCounterText.text = countLabel
        if (showTime) viewBinding.timeElapsedTxt.text = elapsedLabel

        val palette = resolveThresholdPalette(reelsCount, watchTimeSeconds)
        viewBinding.overlayCounterText.setTextColor(palette.textColor)
        viewBinding.overlayIcon.setColorFilter(palette.accentColor)
    }

    private fun formatElapsed(totalSeconds: Long): String {
        val safeSeconds = totalSeconds.coerceAtLeast(0L)
        val hrs = safeSeconds / 3600L
        val mins = (safeSeconds % 3600L) / 60L
        val secs = safeSeconds % 60L
        return if (hrs > 0L) {
            String.format("%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }

    private fun resolveThresholdPalette(reelsCount: Int, watchTimeSeconds: Long): ThresholdPalette =
        when {
            reelsCount >= CRITICAL_REELS || watchTimeSeconds >= CRITICAL_SECONDS ->
                ThresholdPalette(COLOR_CRITICAL_ACCENT, COLOR_CRITICAL_TEXT)
            reelsCount >= WARNING_REELS || watchTimeSeconds >= WARNING_SECONDS ->
                ThresholdPalette(COLOR_WARNING_ACCENT, COLOR_WARNING_TEXT)
            else ->
                ThresholdPalette(COLOR_MILD_ACCENT, COLOR_MILD_TEXT)
        }

    private fun postToMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainThread.post(action)
        }
    }

    private data class ThresholdPalette(val accentColor: Int, val textColor: Int)

    private companion object {
        private const val TAG = "UsageStatOverlayManager"
        private const val CRITICAL_REELS = 15
        private const val CRITICAL_SECONDS = 600L
        private const val WARNING_REELS = 6
        private const val WARNING_SECONDS = 180L

        private val COLOR_CRITICAL_ACCENT = Color.parseColor("#FF5252")
        private val COLOR_CRITICAL_TEXT = Color.parseColor("#FF8A80")
        private val COLOR_WARNING_ACCENT = Color.parseColor("#FFB300")
        private val COLOR_WARNING_TEXT = Color.parseColor("#FFE082")
        private val COLOR_MILD_ACCENT = Color.parseColor("#00E5FF")
        private val COLOR_MILD_TEXT = Color.parseColor("#FFFFFF")
    }
}
