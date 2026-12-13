package com.alhaq.amnishield.ui.activity

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.ui.screens.CrashRecoveryComposeScreen
import com.alhaq.amnishield.ui.screens.CrashRecoveryUiState
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.ErrorReportManager
import com.alhaq.amnishield.utils.ThemeUtils
import com.alhaq.amnishield.utils.UserFeedback

class CrashRecoveryActivity : AppCompatActivity() {
    companion object {
        private val SUPPORT_CC_ADDRESSES = arrayOf("support@alhaq.uk", "alhaq.dst@gmail.com")
    }

    private lateinit var errorManager: ErrorReportManager
    private var crashStackTrace: String = ""
    private var feedback by mutableStateOf("")
    private var senderName by mutableStateOf("")
    private var userEmail by mutableStateOf("")
    private var shouldShareWithLogs by mutableStateOf(true)
    private var crashMessage by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtils.applyTheme(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        errorManager = ErrorReportManager.getInstance(this)
        crashStackTrace = intent.getStringExtra("crash_stacktrace") ?: ""
        crashMessage = intent.getStringExtra("crash_message")?.takeIf(String::isNotEmpty)?.let { "Error: $it" } ?: ""
        setContent {
            AmniShieldTheme {
                CrashRecoveryComposeScreen(
                    state = CrashRecoveryUiState(crashMessage, feedback, senderName, userEmail, shouldShareWithLogs),
                    onFeedbackChange = { feedback = it },
                    onNameChange = { senderName = it },
                    onEmailChange = { userEmail = it },
                    onShareLogsChange = { shouldShareWithLogs = it },
                    onContinue = ::returnToMainActivity,
                    onSend = ::submitFeedback
                )
            }
        }
    }

    private fun submitFeedback() {
        val feedbackText = feedback.trim()
        val name = senderName.trim()
        val email = userEmail.trim()
        if (feedbackText.isEmpty()) {
            Toast.makeText(this, "Please provide some feedback", Toast.LENGTH_SHORT).show()
            return
        }
        val item = UserFeedback(
            category = "Crash",
            message = feedbackText,
            rating = 2,
            email = email.takeIf(String::isNotEmpty),
            stackTrace = crashStackTrace,
            deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}"
        )
        if (errorManager.saveFeedback(item)) {
            Log.d("CrashRecovery", "Feedback submitted")
            if (shouldShareWithLogs) {
                openShareChooser(feedbackText, name, "${Build.MANUFACTURER} ${Build.MODEL}")
                Toast.makeText(this, "Feedback saved. Review and send the bundled report if you want to share it.", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "Thank you for your feedback. It will help us improve AmniShield.", Toast.LENGTH_LONG).show()
            }
            returnToMainActivity()
        } else {
            Toast.makeText(this, "Failed to save feedback. Please try again.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openShareChooser(feedbackText: String, senderName: String, deviceModel: String) {
        val emailBody = buildString {
            append("From: "); append(senderName.ifBlank { "Anonymous" }); append("\n")
            append("Device type or model: "); append(deviceModel); append("\n")
            append("Issue or Feedback:\n"); append(feedbackText)
        }
        val attachmentFile = errorManager.createBundledReportFile(prefixText = emailBody)
            ?: run { Toast.makeText(this, "Failed to prepare bundled report", Toast.LENGTH_SHORT).show(); return }
        val attachmentUri: Uri = FileProvider.getUriForFile(this, "$packageName.provider", attachmentFile)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(Constants.SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, "AmniShield Error Report")
            putExtra(Intent.EXTRA_TEXT, emailBody)
            putExtra(Intent.EXTRA_CC, SUPPORT_CC_ADDRESSES.filter { !TextUtils.isEmpty(it) }.toTypedArray())
            putExtra(Intent.EXTRA_STREAM, attachmentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }
        try {
            startActivity(Intent.createChooser(shareIntent, "Share crash report via..."))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app available to share", Toast.LENGTH_SHORT).show()
        }
    }

    private fun returnToMainActivity() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        })
        finish()
    }
}
