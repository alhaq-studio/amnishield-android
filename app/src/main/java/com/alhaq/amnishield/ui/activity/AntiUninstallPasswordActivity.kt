package com.alhaq.amnishield.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.services.AmniShieldAccessibilityService
import com.alhaq.amnishield.ui.screens.AntiUninstallPasswordComposeScreen
import com.alhaq.amnishield.ui.screens.AntiUninstallPasswordUiState
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.PasswordHasher
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import com.alhaq.amnishield.utils.ThemeUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar
import kotlin.math.ceil

class AntiUninstallPasswordActivity : AppCompatActivity() {
    private var savedPassword: String? = null
    private var antiUninstallMode: Int = -1
    private var recoveryTimer: CountDownTimer? = null
    private var password by mutableStateOf("")
    private var passwordVisible by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var title by mutableStateOf("")
    private var message by mutableStateOf("")
    private var recoveryStatus by mutableStateOf<String?>(null)
    private var actionsEnabled by mutableStateOf(true)
    private var passwordMode by mutableStateOf(true)
    private var recoveryLabel by mutableStateOf("")

    companion object {
        private const val KEY_RECOVERY_UNLOCK_AT = "recovery_unlock_at"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_MILLIS = 2 * 60 * 1000L
    }

    private val loader by lazy { SavedPreferencesLoader(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtils.applyTheme(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = forceExitToHome()
        })
        val prefs = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE)
        savedPassword = prefs.getString("password", null)
        antiUninstallMode = prefs.getInt("mode", -1)
        when (antiUninstallMode) {
            Constants.ANTI_UNINSTALL_PASSWORD_MODE -> {
                passwordMode = true
                title = getString(R.string.anti_uninstall_password_required)
                message = getString(R.string.enter_password_to_proceed_settings)
                recoveryLabel = getString(R.string.forgot_pin)
            }
            Constants.ANTI_UNINSTALL_TIMED_MODE -> setupTimedMode()
            else -> { forceExitToHome(); return }
        }
        setContent {
            AmniShieldTheme {
                AntiUninstallPasswordComposeScreen(
                    state = AntiUninstallPasswordUiState(
                        title = title,
                        message = message,
                        passwordMode = passwordMode,
                        password = password,
                        passwordVisible = passwordVisible,
                        cancelLabel = if (passwordMode) getString(android.R.string.cancel) else getString(R.string.ok),
                        recoveryLabel = recoveryLabel,
                        error = error,
                        recoveryStatus = recoveryStatus,
                        actionsEnabled = actionsEnabled
                    ),
                    onPasswordChange = { password = it; error = null },
                    onPasswordVisibilityChange = { passwordVisible = !passwordVisible },
                    onVerify = ::verifyPassword,
                    onCancel = ::forceExitToHome,
                    onRecovery = ::requestRecovery
                )
            }
        }
        updateLockoutUiState()
        maybeResumeRecoveryCountdown()
    }

    private fun verifyPassword() {
        val lockoutRemaining = getLockoutRemainingMillis()
        if (lockoutRemaining > 0L) {
            val remainingSeconds = (lockoutRemaining / 1000L).toInt().coerceAtLeast(1)
            Toast.makeText(this, getString(R.string.anti_uninstall_too_many_attempts, remainingSeconds), Toast.LENGTH_SHORT).show()
            return
        }
        if (PasswordHasher.verify(password, savedPassword)) {
            if (PasswordHasher.isPlainText(savedPassword)) {
                val upgraded = PasswordHasher.hash(password)
                getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().putString("password", upgraded).apply()
                savedPassword = upgraded
            }
            password = ""
            clearRecoveryTimerState()
            clearAttemptState()
            sendPasswordVerifiedBroadcast()
            finish()
        } else {
            val attemptsLeft = registerFailedAttempt()
            error = if (attemptsLeft > 0) getString(R.string.anti_uninstall_attempts_remaining, attemptsLeft) else getString(R.string.incorrect_password)
            password = ""
        }
    }

    private fun setupTimedMode() {
        passwordMode = false
        title = getString(R.string.anti_uninstall_timed_mode_active)
        val prefs = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE)
        val unlockAt = prefs.getLong("unlock_at_millis", 0L)
        val date = prefs.getString("date", null)
        val target = if (unlockAt > 0L) unlockAt else if (date != null) runCatching {
            val parts = date.split("/")
            Calendar.getInstance().apply {
                set(parts[2].toInt(), parts[0].toInt() - 1, parts[1].toInt(), 23, 59, 59)
                set(Calendar.MILLISECOND, 999)
            }.timeInMillis
        }.getOrDefault(0L) else 0L
        val remaining = target - System.currentTimeMillis()
        if (target > 0L && remaining <= 0L) {
            prefs.edit().putBoolean("is_anti_uninstall_on", false).remove("unlock_at_millis").apply()
            sendBroadcast(Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL).setPackage(packageName))
            Toast.makeText(this, getString(R.string.anti_uninstall_timed_mode_expired), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val days = if (remaining > 0L) ceil(remaining / (1000.0 * 60 * 60 * 24)).toInt().coerceAtLeast(1) else 1
        message = getString(R.string.anti_uninstall_timed_mode_days_remaining, days)
        recoveryLabel = getString(R.string.emergency_turn_off)
    }

    private fun requestRecovery() {
        if (passwordMode) {
            val remaining = getLockoutRemainingMillis()
            if (remaining > 0L) {
                Toast.makeText(this, getString(R.string.anti_uninstall_too_many_attempts, (remaining / 1000L).toInt().coerceAtLeast(1)), Toast.LENGTH_SHORT).show()
                return
            }
        }
        val isReset = passwordMode
        val cooldown = if (isReset) {
            loader.getAntiUninstallPasswordResetCooldownMinutes()
        } else {
            loader.getEmergencyAccessCooldownMinutes()
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (isReset) "Reset Anti-Uninstall Password" else getString(R.string.emergency_access_mode))
            .setMessage(if (isReset) "Initiating Password Reset will start a mandatory $cooldown-minute cooldown. Protection remains 100% active until the countdown finishes." else "Initiating Emergency Access will start a mandatory $cooldown-minute cooldown. Protection remains 100% active during the countdown. Once the timer finishes, a 10-minute temporary unlock window will be granted.")
            .setPositiveButton("Start $cooldown-Min Cooldown") { _, _ ->
                if (isReset) {
                    loader.requestAntiUninstallPasswordReset()
                } else {
                    loader.requestEmergencyOverride()
                }
                val unlockAt = System.currentTimeMillis() + cooldown * 60 * 1000L
                getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().putLong(KEY_RECOVERY_UNLOCK_AT, unlockAt).apply()
                beginRecoveryCountdown(unlockAt, isReset)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun forceExitToHome() {
        startActivity(Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        })
        finish()
    }

    private fun maybeResumeRecoveryCountdown() {
        val unlockAt = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).getLong(KEY_RECOVERY_UNLOCK_AT, 0L)
        if (unlockAt > 0L) beginRecoveryCountdown(unlockAt, antiUninstallMode == Constants.ANTI_UNINSTALL_PASSWORD_MODE)
    }

    private fun beginRecoveryCountdown(unlockAt: Long, isPasswordReset: Boolean) {
        recoveryTimer?.cancel()
        val remaining = unlockAt - System.currentTimeMillis()
        if (remaining <= 0L) { onRecoveryReady(isPasswordReset); return }
        actionsEnabled = false
        recoveryTimer = object : CountDownTimer(remaining, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val total = millisUntilFinished / 1000L
                val minutes = (total / 60).toInt()
                val seconds = (total % 60).toInt()
                recoveryStatus = if (isPasswordReset) getString(R.string.password_reset_in_progress_countdown, minutes, seconds) else getString(R.string.emergency_override_active_countdown, minutes, seconds)
            }
            override fun onFinish() = onRecoveryReady(isPasswordReset)
        }.start()
    }

    private fun onRecoveryReady(isPasswordReset: Boolean) {
        clearRecoveryTimerState()
        clearAttemptState()
        if (isPasswordReset) {
            loader.clearAntiUninstallPasswordResetRequest()
        } else {
            loader.clearEmergencyOverrideRequest()
        }
        loader.activateEmergencyWindow()
        if (!isPasswordReset) {
            getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().putBoolean("is_anti_uninstall_on", false).remove("unlock_at_millis").remove("date").apply()
            sendBroadcast(Intent(AmniShieldAccessibilityService.INTENT_ACTION_REFRESH_ANTI_UNINSTALL).setPackage(packageName))
            Toast.makeText(this, "Emergency Override complete. Protection disabled.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Password Reset Complete. Protection unlocked.", Toast.LENGTH_LONG).show()
            sendPasswordVerifiedBroadcast()
        }
        finish()
    }

    private fun clearRecoveryTimerState() {
        recoveryTimer?.cancel()
        recoveryTimer = null
        getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().remove(KEY_RECOVERY_UNLOCK_AT).apply()
    }

    private fun sendPasswordVerifiedBroadcast() {
        sendBroadcast(Intent(AmniShieldAccessibilityService.INTENT_ACTION_PASSWORD_VERIFIED).setPackage(packageName))
    }

    private fun getLockoutRemainingMillis(): Long {
        val until = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).getLong(KEY_LOCKOUT_UNTIL, 0L)
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    private fun registerFailedAttempt(): Int {
        val prefs = getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE)
        val failed = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        if (failed >= MAX_FAILED_ATTEMPTS) {
            prefs.edit().putInt(KEY_FAILED_ATTEMPTS, 0).putLong(KEY_LOCKOUT_UNTIL, System.currentTimeMillis() + LOCKOUT_MILLIS).apply()
            updateLockoutUiState()
            return 0
        }
        prefs.edit().putInt(KEY_FAILED_ATTEMPTS, failed).apply()
        return (MAX_FAILED_ATTEMPTS - failed).coerceAtLeast(0)
    }

    private fun clearAttemptState() {
        getSharedPreferences("anti_uninstall", Context.MODE_PRIVATE).edit().remove(KEY_FAILED_ATTEMPTS).remove(KEY_LOCKOUT_UNTIL).apply()
        updateLockoutUiState()
    }

    private fun updateLockoutUiState() {
        actionsEnabled = getLockoutRemainingMillis() <= 0L
    }

    override fun onDestroy() {
        password = ""
        recoveryTimer?.cancel()
        recoveryTimer = null
        super.onDestroy()
    }
}
