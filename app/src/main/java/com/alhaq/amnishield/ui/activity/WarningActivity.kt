package com.alhaq.amnishield.ui.activity

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.databinding.DialogWarningOverlayBinding
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ThemeUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class WarningActivity : AppCompatActivity() {

    private data class WarningContext(
        val screenMode: Int,
        val isSimpleMode: Boolean,
        val isFocusMode: Boolean,
        val isAppBlocker: Boolean,
        val isKeywordBlocker: Boolean,
        val isViewBlocker: Boolean,
        val isReelWarning: Boolean,
        val shouldGoHomeOnCancel: Boolean,
        val isCancelableDialog: Boolean,
        val title: String,
        val message: String,
        val cancelLabel: String,
        val delaySeconds: Int,
        val proceedDisabled: Boolean,
        val allowDynamicInterval: Boolean,
        val customCloseDelaySecs: Int,
        val defaultMinutes: Int,
    )

    private var countdownTimer: CountDownTimer? = null
    private var warningDialog: AlertDialog? = null
    private var viewBinding: DialogWarningOverlayBinding? = null
    private var pendingMillis: Long = 0L
    private var countdownCompleted: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtils.applyTheme(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = SavedPreferencesLoader(this)
        val ctx = buildWarningContext(prefs)
        val binding = DialogWarningOverlayBinding.inflate(layoutInflater)
        viewBinding = binding

        val initialMinutes = savedInstanceState?.getInt(STATE_SELECTED_MINS, ctx.defaultMinutes)
            ?: ctx.defaultMinutes
        binding.minsPicker.minValue = MIN_COOLDOWN_MINUTES
        binding.minsPicker.setValue(initialMinutes)
        binding.warningTitle.text = ctx.title
        binding.warningMsg.text = ctx.message
        binding.btnCancel.text = ctx.cancelLabel

        val defaultMillis = (ctx.delaySeconds * 1_000L).coerceAtLeast(0L)
        pendingMillis = savedInstanceState?.getLong(STATE_REMAINING_MILLIS, defaultMillis) ?: defaultMillis
        countdownCompleted = savedInstanceState?.getBoolean(STATE_TIMER_FINISHED, false) ?: false

        configureActionControls(binding, ctx)
        attachWireHandlers(binding, ctx)

        warningDialog = MaterialAlertDialogBuilder(this)
            .setView(binding.root)
            .setCancelable(ctx.isCancelableDialog && ctx.customCloseDelaySecs <= 0)
            .setOnCancelListener {
                if (ctx.isViewBlocker || ctx.isAppBlocker || ctx.isFocusMode) {
                    navigateHome()
                }
                finish()
            }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_REMAINING_MILLIS, pendingMillis)
        outState.putBoolean(STATE_TIMER_FINISHED, countdownCompleted)
        viewBinding?.minsPicker?.let { picker ->
            outState.putInt(STATE_SELECTED_MINS, picker.getValue())
        }
    }

    override fun onDestroy() {
        countdownTimer?.cancel()
        countdownTimer = null
        warningDialog?.dismiss()
        warningDialog = null
        viewBinding = null
        super.onDestroy()
    }

    private fun buildWarningContext(prefs: SavedPreferencesLoader): WarningContext {
        val screenMode = intent.getIntExtra("mode", 0)
        val isFocus = screenMode == Constants.WARNING_SCREEN_MODE_FOCUS_MODE
        val isApp = screenMode == Constants.WARNING_SCREEN_MODE_APP_BLOCKER
        val isKeyword = screenMode == Constants.WARNING_SCREEN_MODE_KEYWORD_BLOCKER
        val isView = screenMode == Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER
        val isReel = intent.getBooleanExtra("is_reel_blocker", false)
        val forceHome = intent.getBooleanExtra("is_press_home", false)
        val simpleMode = prefs.getEnforcementMode() == SIMPLE_ENFORCEMENT_MODE

        val config = when (screenMode) {
            Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER -> prefs.loadViewBlockerWarningInfo()
            Constants.WARNING_SCREEN_MODE_KEYWORD_BLOCKER -> prefs.loadKeywordBlockerWarningInfo()
            Constants.WARNING_SCREEN_MODE_FOCUS_MODE -> prefs.loadFocusModeWarningInfo()
            else -> prefs.loadAppBlockerWarningInfo()
        }

        val featureName = intent.getStringExtra("blocked_by_feature") ?: when {
            isFocus -> "Focus Mode"
            isKeyword -> "Keyword Blocker"
            isReel -> "Reels Blocker"
            else -> "App Blocker"
        }

        val customMessage = intent.getStringExtra("custom_warning_message")?.trim().orEmpty()
        val customCloseDelay = intent.getIntExtra("custom_close_delay_seconds", -1)
        val delaySecs = if (customCloseDelay >= 0) customCloseDelay else config.proceedDelayInSecs
        val defaultMins = (config.timeInterval / 60_000).coerceAtLeast(MIN_COOLDOWN_MINUTES)

        val titleText = when {
            simpleMode -> "Access Blocked"
            isFocus -> "Focus Session Active"
            intent.hasExtra("custom_warning_title") -> intent.getStringExtra("custom_warning_title").orEmpty()
            isApp -> getString(R.string.warning_title_app_blocker)
            isKeyword -> "Keyword Blocked"
            isView && !isReel -> "Website Blocked"
            else -> getString(R.string.warning_title_reels_blocker)
        }

        val bodyText = if (simpleMode) {
            customMessage.ifEmpty {
                "This content has been blocked permanently under Simple Mode by the $featureName feature."
            }
        } else {
            val fallback = when {
                isFocus -> "This app is restricted during your active Focus Session."
                isApp -> getString(R.string.warning_default_message_app)
                isKeyword -> "Content containing a blocked keyword was detected."
                isView && !isReel -> "Access to this website is restricted."
                else -> getString(R.string.warning_default_message_reels)
            }
            val rawBody = customMessage.ifEmpty { config.message.trim() }.ifEmpty { fallback }
            if (featureName.isNotBlank() && !rawBody.contains(featureName, ignoreCase = true)) {
                "$rawBody\n\n$featureName"
            } else {
                rawBody
            }
        }

        val goHomeOnCancel = simpleMode || isApp || forceHome || isFocus || isView
        val cancelText = when {
            simpleMode -> "Go Home"
            isFocus -> "Return Home"
            isApp || forceHome || isView -> getString(R.string.warning_cancel_go_home)
            else -> getString(R.string.warning_cancel_stay_safe)
        }

        val cancelable = when {
            simpleMode -> false
            isFocus -> true
            else -> !isApp || forceHome
        }

        return WarningContext(
            screenMode = screenMode,
            isSimpleMode = simpleMode,
            isFocusMode = isFocus,
            isAppBlocker = isApp,
            isKeywordBlocker = isKeyword,
            isViewBlocker = isView,
            isReelWarning = isReel,
            shouldGoHomeOnCancel = goHomeOnCancel,
            isCancelableDialog = cancelable,
            title = titleText,
            message = bodyText,
            cancelLabel = cancelText,
            delaySeconds = delaySecs,
            proceedDisabled = config.isProceedDisabled,
            allowDynamicInterval = config.isDynamicIntervalSettingAllowed,
            customCloseDelaySecs = customCloseDelay,
            defaultMinutes = defaultMins,
        )
    }

    private fun configureActionControls(binding: DialogWarningOverlayBinding, ctx: WarningContext) {
        if (ctx.isSimpleMode || ctx.isFocusMode) {
            binding.btnProceed.visibility = View.GONE
            binding.proceedSeconds.visibility = View.GONE
            binding.minsPicker.visibility = View.GONE
            return
        }

        val closeDelayOnly = ctx.proceedDisabled || ctx.customCloseDelaySecs >= 0
        if (closeDelayOnly) {
            binding.btnProceed.visibility = View.GONE
            if (ctx.delaySeconds > 0 && !countdownCompleted && pendingMillis > 0L) {
                binding.proceedSeconds.visibility = View.VISIBLE
                binding.btnCancel.isEnabled = false
                startCountdown(
                    onTickUpdate = { remainingMs ->
                        val secs = (remainingMs / 1_000L).coerceAtLeast(1L)
                        binding.proceedSeconds.text = "Closing available in ${secs}s..."
                    },
                    onComplete = {
                        binding.proceedSeconds.visibility = View.GONE
                        binding.btnCancel.isEnabled = true
                    },
                )
            } else {
                markCountdownDone()
                binding.proceedSeconds.visibility = View.GONE
                binding.btnCancel.isEnabled = true
            }
            return
        }

        if (countdownCompleted || pendingMillis <= 0L) {
            markCountdownDone()
            revealProceedButton(binding, ctx.allowDynamicInterval)
        } else {
            binding.proceedSeconds.text = getString(R.string.proceed_in, pendingMillis / 1_000L)
            startCountdown(
                onTickUpdate = { remainingMs ->
                    binding.proceedSeconds.text = getString(R.string.proceed_in, remainingMs / 1_000L)
                },
                onComplete = {
                    revealProceedButton(binding, ctx.allowDynamicInterval)
                },
            )
        }
    }

    private fun revealProceedButton(binding: DialogWarningOverlayBinding, showIntervalPicker: Boolean) {
        binding.btnProceed.isEnabled = true
        binding.btnProceed.setText(R.string.proceed)
        binding.proceedSeconds.visibility = View.GONE
        if (showIntervalPicker) {
            binding.minsPicker.visibility = View.VISIBLE
        }
    }

    private fun startCountdown(onTickUpdate: (Long) -> Unit, onComplete: () -> Unit) {
        countdownTimer?.cancel()
        countdownTimer = object : CountDownTimer(pendingMillis, COUNTDOWN_TICK_MS) {
            override fun onTick(millisUntilFinished: Long) {
                pendingMillis = millisUntilFinished
                onTickUpdate(millisUntilFinished)
            }

            override fun onFinish() {
                markCountdownDone()
                onComplete()
            }
        }.start()
    }

    private fun markCountdownDone() {
        pendingMillis = 0L
        countdownCompleted = true
    }

    private fun attachWireHandlers(binding: DialogWarningOverlayBinding, ctx: WarningContext) {
        binding.btnCancel.setOnClickListener {
            if (ctx.shouldGoHomeOnCancel) {
                navigateHome()
            }
            warningDialog?.dismiss()
            finish()
        }

        binding.btnProceed.setOnClickListener {
            val targetId = intent.getStringExtra("result_id")
            val cooldownMinutes = binding.minsPicker.getValue()
            if (targetId != null) {
                val refreshAction = when (ctx.screenMode) {
                    Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER -> if (ctx.isReelWarning) {
                        AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_REEL_BLOCKER_COOLDOWN
                    } else {
                        AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_VIEW_BLOCKER_COOLDOWN
                    }
                    Constants.WARNING_SCREEN_MODE_APP_BLOCKER ->
                        AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_APP_BLOCKER_COOLDOWN
                    Constants.WARNING_SCREEN_MODE_KEYWORD_BLOCKER ->
                        AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_KEYWORD_BLOCKER_COOLDOWN
                    else -> null
                }
                if (refreshAction != null) {
                    dispatchCooldownRefresh(targetId, refreshAction, cooldownMinutes)
                }
                if (ctx.isAppBlocker) {
                    packageManager.getLaunchIntentForPackage(targetId)?.let(::startActivity)
                }
            }
            warningDialog?.dismiss()
            finishAffinity()
        }
    }

    private fun navigateHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
    }

    private fun dispatchCooldownRefresh(targetId: String, action: String, minutes: Int) {
        val refreshIntent = Intent(action).apply {
            setPackage(packageName)
            putExtra("result_id", targetId)
            putExtra("selected_time", minutes * 60_000)
        }
        sendBroadcast(refreshIntent)
    }

    companion object {
        private const val STATE_REMAINING_MILLIS = "key_remaining_proceed_millis"
        private const val STATE_TIMER_FINISHED = "key_proceed_timer_finished"
        private const val STATE_SELECTED_MINS = "key_selected_mins_value"
        private const val SIMPLE_ENFORCEMENT_MODE = "SIMPLE"
        private const val MIN_COOLDOWN_MINUTES = 2
        private const val COUNTDOWN_TICK_MS = 1_000L
    }
}
