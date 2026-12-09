package com.alhaq.amnishield.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.data.blockers.OverrideChallengeValidator
import com.alhaq.amnishield.data.sync.SecureKeyStore
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.security.AuthResolver
import com.alhaq.amnishield.security.AuthResult
import com.alhaq.amnishield.security.BypassProtectionChallenge
import com.alhaq.amnishield.security.ShieldAuthTarget
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EmailVerificationStage {
    VERIFY_CURRENT_EMAIL,
    ENTER_NEW_EMAIL,
    VERIFY_NEW_EMAIL
}

/**
 * Backend-connected 2-step email verification dialog.
 *
 * - If [currentEmail] is already set:
 *   1) Sends and verifies a 6-digit OTP code via Supabase backend for [currentEmail] BEFORE allowing edit.
 *   2) Lets the user enter the new email address and sends a 6-digit OTP code to it.
 *   3) Verifies the new email code via Supabase backend and commits the verified address.
 * - If [currentEmail] is blank:
 *   Starts directly at entering/sending/verifying the new email with a backend OTP code.
 */
@Composable
fun EmailChangeVerificationDialog(
    currentEmail: String,
    initialCandidateEmail: String = "",
    onDismiss: () -> Unit,
    onEmailVerified: (verifiedEmail: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val supabase = remember { SupabaseRest() }

    val cleanCurrent = remember(currentEmail) { currentEmail.trim().lowercase() }
    val requiresCurrentVerification = cleanCurrent.isNotBlank()

    var stage by remember(cleanCurrent) {
        mutableStateOf(
            if (requiresCurrentVerification) {
                EmailVerificationStage.VERIFY_CURRENT_EMAIL
            } else {
                EmailVerificationStage.ENTER_NEW_EMAIL
            }
        )
    }

    var currentCodeSent by remember { mutableStateOf(false) }
    var currentCodeInput by remember { mutableStateOf("") }
    var newEmailInput by remember(initialCandidateEmail) {
        mutableStateOf(initialCandidateEmail.trim())
    }
    var newCodeInput by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var resendCooldownSecs by remember { mutableIntStateOf(0) }
    var verifiedSession by remember { mutableStateOf<SupabaseRest.Session?>(null) }
    var usedNativeEmailChange by remember { mutableStateOf(false) }

    LaunchedEffect(resendCooldownSecs) {
        if (resendCooldownSecs > 0) {
            delay(1_000L)
            resendCooldownSecs -= 1
        }
    }

    fun isValidEmailAddress(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.isNotEmpty() && Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()
    }

    fun isUserNotFoundOtpError(err: Throwable): Boolean {
        val msg = err.message?.lowercase().orEmpty()
        return msg.contains("signups not allowed") ||
            msg.contains("user not found") ||
            msg.contains("not found") ||
            (err is SupabaseRest.AuthHttpException && err.code == 422)
    }

    fun sendCodeToCurrentEmail() {
        if (isBusy) return
        isBusy = true
        errorMessage = null
        statusMessage = "Sending verification code..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    try {
                        supabase.sendEmailOtp(cleanCurrent, createUser = false)
                    } catch (err: Exception) {
                        val hasExistingSession = !SecureKeyStore(context.applicationContext)
                            .refreshToken
                            .isNullOrBlank()
                        if (!hasExistingSession && isUserNotFoundOtpError(err)) {
                            supabase.sendEmailOtp(cleanCurrent, createUser = true)
                        } else {
                            throw err
                        }
                    }
                }
            }
            isBusy = false
            result.onSuccess {
                currentCodeSent = true
                resendCooldownSecs = 60
                statusMessage = "Verification code sent to $cleanCurrent."
            }.onFailure { err ->
                statusMessage = null
                errorMessage = err.message ?: "Failed to send verification code. Check your internet connection."
            }
        }
    }

    fun verifyCurrentEmailCode() {
        val cleanCode = currentCodeInput.replace("\\s+".toRegex(), "").trim()
        if (cleanCode.length !in 6..8 || !cleanCode.all { it.isDigit() }) {
            errorMessage = "Enter the 6 to 8-digit code from your email."
            return
        }
        if (isBusy) return
        isBusy = true
        errorMessage = null
        statusMessage = "Verifying current email..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { supabase.verifyOtp(cleanCurrent, cleanCode, "email") }
            }
            isBusy = false
            result.onSuccess { session ->
                verifiedSession = session
                runCatching {
                    val keys = SecureKeyStore(context.applicationContext)
                    if (keys.refreshToken.isNullOrBlank()) {
                        keys.accessToken = session.accessToken
                        keys.refreshToken = session.refreshToken
                    }
                }
                currentCodeInput = ""
                resendCooldownSecs = 0
                statusMessage = "Current email verified. You can now enter your new email."
                errorMessage = null
                stage = EmailVerificationStage.ENTER_NEW_EMAIL
            }.onFailure { err ->
                statusMessage = null
                errorMessage = err.message ?: "Invalid or expired verification code."
            }
        }
    }

    fun sendCodeToNewEmail() {
        val candidate = newEmailInput.trim().lowercase()
        if (!isValidEmailAddress(candidate)) {
            errorMessage = "Enter a valid email address."
            return
        }
        if (requiresCurrentVerification && candidate == cleanCurrent) {
            errorMessage = "Enter a different email address from your current email."
            return
        }
        if (isBusy) return
        isBusy = true
        errorMessage = null
        statusMessage = "Sending verification code..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val keys = SecureKeyStore(context.applicationContext)
                    val storedSession = keys.refreshToken?.takeIf { it.isNotBlank() }?.let { refresh ->
                        runCatching {
                            supabase.refresh(refresh).also { refreshed ->
                                keys.accessToken = refreshed.accessToken
                                keys.refreshToken = refreshed.refreshToken
                            }
                        }.getOrNull()
                    }
                    val activeSession = storedSession ?: verifiedSession
                    if (activeSession != null) {
                        verifiedSession = activeSession
                        supabase.requestEmailChange(activeSession, candidate)
                        true
                    } else {
                        supabase.sendEmailOtp(candidate, createUser = true)
                        false
                    }
                }
            }
            isBusy = false
            result.onSuccess { nativeChange ->
                usedNativeEmailChange = nativeChange
                newEmailInput = candidate
                newCodeInput = ""
                resendCooldownSecs = 60
                statusMessage = "Verification code sent to $candidate."
                errorMessage = null
                stage = EmailVerificationStage.VERIFY_NEW_EMAIL
            }.onFailure { err ->
                statusMessage = null
                errorMessage = err.message ?: "Failed to send verification code to new email."
            }
        }
    }

    fun verifyNewEmailCode() {
        val candidate = newEmailInput.trim().lowercase()
        val cleanCode = newCodeInput.replace("\\s+".toRegex(), "").trim()
        if (cleanCode.length !in 6..8 || !cleanCode.all { it.isDigit() }) {
            errorMessage = "Enter the 6 to 8-digit code sent to $candidate."
            return
        }
        if (isBusy) return
        isBusy = true
        errorMessage = null
        statusMessage = "Verifying new email..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val newSession = if (usedNativeEmailChange) {
                        supabase.verifyEmailChangeOtp(candidate, cleanCode)
                    } else {
                        supabase.verifyOtp(candidate, cleanCode, "email")
                    }
                    val keys = SecureKeyStore(context.applicationContext)
                    keys.accessToken = newSession.accessToken
                    keys.refreshToken = newSession.refreshToken
                    val profileUpdated = runCatching {
                        supabase.updateProfileEmail(newSession, candidate)
                    }.getOrDefault(false)
                    if (!profileUpdated) {
                        android.util.Log.w(
                            "EmailChangeVerificationDialog",
                            "Failed to update profiles.email for user ${newSession.userId}"
                        )
                    }
                    candidate
                }
            }
            isBusy = false
            result.onSuccess { verified ->
                onEmailVerified(verified)
            }.onFailure { err ->
                statusMessage = null
                errorMessage = err.message ?: "Invalid or expired verification code."
            }
        }
    }

    val stepBadge = when {
        requiresCurrentVerification && stage == EmailVerificationStage.VERIFY_CURRENT_EMAIL -> "Step 1 of 2"
        requiresCurrentVerification -> "Step 2 of 2"
        else -> "Email Verification"
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = when (stage) {
                    EmailVerificationStage.VERIFY_CURRENT_EMAIL -> Icons.Outlined.MarkEmailRead
                    EmailVerificationStage.ENTER_NEW_EMAIL -> Icons.Outlined.Mail
                    EmailVerificationStage.VERIFY_NEW_EMAIL -> Icons.Outlined.VerifiedUser
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = stepBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when (stage) {
                        EmailVerificationStage.VERIFY_CURRENT_EMAIL -> "Verify Current Email"
                        EmailVerificationStage.ENTER_NEW_EMAIL -> if (requiresCurrentVerification) "Enter New Email" else "Verify Recovery Email"
                        EmailVerificationStage.VERIFY_NEW_EMAIL -> "Verify New Email"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (stage) {
                    EmailVerificationStage.VERIFY_CURRENT_EMAIL -> {
                        Text(
                            text = "Before editing your recovery email, verify ownership of $cleanCurrent with a one-time code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!currentCodeSent) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Mail,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = cleanCurrent,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = currentCodeInput,
                                onValueChange = { next ->
                                    if (next.length <= 8 && next.all { it.isDigit() }) {
                                        currentCodeInput = next
                                        errorMessage = null
                                    }
                                },
                                label = { Text("6-digit verification code") },
                                placeholder = { Text("123456") },
                                singleLine = true,
                                enabled = !isBusy,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = { verifyCurrentEmailCode() }),
                                isError = errorMessage != null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("verify_current_email_code_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = { sendCodeToCurrentEmail() },
                                    enabled = !isBusy && resendCooldownSecs == 0
                                ) {
                                    Text(
                                        text = if (resendCooldownSecs > 0) {
                                            "Resend in ${resendCooldownSecs}s"
                                        } else {
                                            "Resend code"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    EmailVerificationStage.ENTER_NEW_EMAIL -> {
                        Text(
                            text = if (requiresCurrentVerification) {
                                "Current email confirmed. Enter your new recovery email to receive a verification code."
                            } else {
                                "Enter your recovery email address. We will send a 6-digit code to verify it before saving."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = newEmailInput,
                            onValueChange = {
                                newEmailInput = it
                                errorMessage = null
                            },
                            label = { Text("New recovery email") },
                            placeholder = { Text("name@domain.com") },
                            singleLine = true,
                            enabled = !isBusy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { sendCodeToNewEmail() }),
                            isError = errorMessage != null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_email_input")
                        )
                    }

                    EmailVerificationStage.VERIFY_NEW_EMAIL -> {
                        Text(
                            text = "Enter the verification code sent to $newEmailInput to confirm and save your new recovery email.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = newCodeInput,
                            onValueChange = { next ->
                                if (next.length <= 8 && next.all { it.isDigit() }) {
                                    newCodeInput = next
                                    errorMessage = null
                                }
                            },
                            label = { Text("6-digit verification code") },
                            placeholder = { Text("123456") },
                            singleLine = true,
                            enabled = !isBusy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { verifyNewEmailCode() }),
                            isError = errorMessage != null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("verify_new_email_code_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    stage = EmailVerificationStage.ENTER_NEW_EMAIL
                                    errorMessage = null
                                    statusMessage = null
                                },
                                enabled = !isBusy
                            ) {
                                Text("Change email")
                            }
                            TextButton(
                                onClick = { sendCodeToNewEmail() },
                                enabled = !isBusy && resendCooldownSecs == 0
                            ) {
                                Text(
                                    text = if (resendCooldownSecs > 0) {
                                        "Resend in ${resendCooldownSecs}s"
                                    } else {
                                        "Resend code"
                                    }
                                )
                            }
                        }
                    }
                }

                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = statusMessage ?: "Connecting to backend...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (statusMessage != null && errorMessage == null) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            when (stage) {
                EmailVerificationStage.VERIFY_CURRENT_EMAIL -> {
                    if (!currentCodeSent) {
                        Button(
                            onClick = { sendCodeToCurrentEmail() },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("send_current_email_code_btn")
                        ) {
                            Text("Send code")
                        }
                    } else {
                        Button(
                            onClick = { verifyCurrentEmailCode() },
                            enabled = !isBusy && currentCodeInput.length >= 6,
                            modifier = Modifier.testTag("verify_current_email_btn")
                        ) {
                            Text("Verify code")
                        }
                    }
                }

                EmailVerificationStage.ENTER_NEW_EMAIL -> {
                    Button(
                        onClick = { sendCodeToNewEmail() },
                        enabled = !isBusy && newEmailInput.isNotBlank(),
                        modifier = Modifier.testTag("send_new_email_code_btn")
                    ) {
                        Text("Send code")
                    }
                }

                EmailVerificationStage.VERIFY_NEW_EMAIL -> {
                    Button(
                        onClick = { verifyNewEmailCode() },
                        enabled = !isBusy && newCodeInput.length >= 6,
                        modifier = Modifier.testTag("verify_new_email_btn")
                    ) {
                        Text("Verify & save")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy
            ) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Multi-factor bypass protection challenge dialog enforced before restoring or importing backup data.
 * Supports Global PIN, Custom Shield/Rule PIN, QR Code, NFC Tag, Type-Over-Text, and monotonic Delay.
 */
@Composable
fun RestoreBypassChallengeDialog(
    challenges: List<BypassProtectionChallenge>,
    actionTitle: String = "Verify Bypass Protection",
    actionSubtitle: String = "Complete your active protection check before importing backup data.",
    onDismiss: () -> Unit,
    onAllChallengesPassed: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    val authResolver = remember { AuthResolver.getInstance(context) }

    LaunchedEffect(challenges) {
        if (challenges.isEmpty()) {
            onAllChallengesPassed()
        }
    }
    if (challenges.isEmpty()) return

    var stepIndex by remember(challenges) { mutableIntStateOf(0) }
    val currentChallenge = challenges.getOrElse(stepIndex) {
        LaunchedEffect(Unit) { onAllChallengesPassed() }
        return
    }

    var pinInput by remember(stepIndex) { mutableStateOf("") }
    var pinVisible by remember(stepIndex) { mutableStateOf(false) }
    var typedInput by remember(stepIndex) { mutableStateOf("") }
    var qrMatched by remember(stepIndex) { mutableStateOf(false) }
    var nfcMatched by remember(stepIndex) { mutableStateOf(false) }
    var errorMessage by remember(stepIndex) { mutableStateOf<String?>(null) }

    var lockoutRemainingMs by remember(stepIndex) {
        mutableLongStateOf(authResolver.getLockoutRemainingMillis())
    }

    val delayDurationSecs = (currentChallenge as? BypassProtectionChallenge.Delay)?.delaySeconds ?: 0
    val delayDeadlineMs = rememberSaveable(stepIndex, delayDurationSecs) {
        if (delayDurationSecs > 0) SystemClock.elapsedRealtime() + delayDurationSecs * 1_000L else 0L
    }
    var remainingDelaySecs by remember(stepIndex, delayDeadlineMs) {
        val rem = (delayDeadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        mutableIntStateOf(((rem + 999L) / 1_000L).toInt())
    }

    LaunchedEffect(currentChallenge, delayDeadlineMs) {
        if (currentChallenge is BypassProtectionChallenge.Delay) {
            while (true) {
                val remMs = (delayDeadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                remainingDelaySecs = ((remMs + 999L) / 1_000L).toInt()
                if (remMs <= 0L) break
                delay(250L)
            }
        }
    }

    LaunchedEffect(lockoutRemainingMs) {
        if (lockoutRemainingMs > 0L) {
            delay(1_000L)
            lockoutRemainingMs = authResolver.getLockoutRemainingMillis()
        }
    }

    fun advanceOrFinish() {
        if (stepIndex + 1 < challenges.size) {
            stepIndex += 1
        } else {
            onAllChallengesPassed()
        }
    }

    // NFC reader hook for NfcTag challenges
    val nfcAdapter = remember { runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull() }
    val isNfcAvailable = nfcAdapter != null
    val isNfcEnabled = nfcAdapter?.isEnabled == true

    DisposableEffect(currentChallenge) {
        val activity = context as? Activity
        if (currentChallenge is BypassProtectionChallenge.NfcTag &&
            activity != null &&
            nfcAdapter != null &&
            nfcAdapter.isEnabled
        ) {
            val callback = NfcAdapter.ReaderCallback { tag ->
                val tagHex = tag.id?.joinToString("") { "%02X".format(it) }.orEmpty()
                val expected = OverrideChallengeValidator.sanitizeNfcTagIdHex(currentChallenge.expectedTagHex)
                activity.runOnUiThread {
                    if (expected == OverrideChallengeValidator.ANY_NFC_TAG || expected == tagHex) {
                        nfcMatched = true
                        errorMessage = null
                    } else {
                        errorMessage = "Scanned NFC tag ($tagHex) does not match the registered tag."
                    }
                }
            }
            runCatching {
                nfcAdapter.enableReaderMode(
                    activity,
                    callback,
                    NfcAdapter.FLAG_READER_NFC_A or
                        NfcAdapter.FLAG_READER_NFC_B or
                        NfcAdapter.FLAG_READER_NFC_F or
                        NfcAdapter.FLAG_READER_NFC_V,
                    Bundle.EMPTY
                )
            }
        }
        onDispose {
            if (currentChallenge is BypassProtectionChallenge.NfcTag && activity != null && nfcAdapter != null) {
                runCatching { nfcAdapter.disableReaderMode(activity) }
            }
        }
    }

    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim()
        if (!contents.isNullOrBlank() && currentChallenge is BypassProtectionChallenge.QrCode) {
            if (contents == currentChallenge.expectedValue.trim()) {
                qrMatched = true
                errorMessage = null
                advanceOrFinish()
            } else {
                errorMessage = "Scanned QR/barcode does not match your registered unlock key."
            }
        }
    }

    val typeOverEval = remember(typedInput, currentChallenge) {
        if (currentChallenge is BypassProtectionChallenge.TypeOverText) {
            OverrideChallengeValidator.evaluateTypeOverText(
                typedRaw = typedInput,
                targetRaw = currentChallenge.passage
            )
        } else {
            null
        }
    }

    fun submitPin() {
        val target = when (currentChallenge) {
            is BypassProtectionChallenge.GlobalPin -> ShieldAuthTarget.RequireGlobalPin(currentChallenge.storedHash)
            is BypassProtectionChallenge.CustomPin -> ShieldAuthTarget.RequireCustomPin(currentChallenge.hash, currentChallenge.salt)
            else -> return
        }
        when (val result = authResolver.verifyShieldPin(target, pinInput)) {
            is AuthResult.Success -> advanceOrFinish()
            is AuthResult.InvalidPin -> {
                pinInput = ""
                if (result.isLockedOut) {
                    lockoutRemainingMs = result.lockoutRemainingMillis
                    errorMessage = "Too many failed attempts. Locked temporarily."
                } else {
                    errorMessage = "Incorrect PIN (${result.attemptsRemaining} attempts left)."
                }
            }
            is AuthResult.LockedOut -> {
                lockoutRemainingMs = result.remainingMillis
                errorMessage = "Locked temporarily due to failed attempts."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = when (currentChallenge) {
                    is BypassProtectionChallenge.GlobalPin,
                    is BypassProtectionChallenge.CustomPin -> Icons.Outlined.Lock
                    is BypassProtectionChallenge.QrCode -> Icons.Outlined.QrCodeScanner
                    is BypassProtectionChallenge.NfcTag -> Icons.Outlined.Nfc
                    is BypassProtectionChallenge.TypeOverText -> Icons.Outlined.Keyboard
                    is BypassProtectionChallenge.Delay -> Icons.Outlined.Timer
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (challenges.size > 1) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "Check ${stepIndex + 1} of ${challenges.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                Text(
                    text = actionTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = actionSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Active guard: ${currentChallenge.sourceLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                when (currentChallenge) {
                    is BypassProtectionChallenge.GlobalPin,
                    is BypassProtectionChallenge.CustomPin -> {
                        if (lockoutRemainingMs > 0L) {
                            val secs = ((lockoutRemainingMs + 999L) / 1000L).toInt()
                            Text(
                                text = "Too many failed attempts. Try again in ${secs}s.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            val label = if (currentChallenge is BypassProtectionChallenge.GlobalPin) {
                                "Enter Global Anti-Bypass PIN"
                            } else {
                                "Enter Custom Lock PIN"
                            }
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = { next ->
                                    if (next.length <= 12) {
                                        pinInput = next
                                        errorMessage = null
                                    }
                                },
                                label = { Text(label) },
                                singleLine = true,
                                visualTransformation = if (pinVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = {
                                    if (pinInput.isNotEmpty()) submitPin()
                                }),
                                trailingIcon = {
                                    IconButton(onClick = { pinVisible = !pinVisible }) {
                                        Icon(
                                            imageVector = if (pinVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = "Toggle PIN visibility"
                                        )
                                    }
                                },
                                isError = errorMessage != null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("restore_bypass_pin_input")
                            )
                        }
                    }

                    is BypassProtectionChallenge.QrCode -> {
                        Text(
                            text = "Scan your registered QR code or barcode to authorize importing backup data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                val opts = ScanOptions().apply {
                                    setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
                                    setPrompt("Scan registered QR / Barcode to unlock restore")
                                    setBeepEnabled(false)
                                    setOrientationLocked(false)
                                }
                                qrScanLauncher.launch(opts)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("restore_bypass_qr_btn")
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (qrMatched) "QR Verified" else "Scan Unlock QR / Barcode")
                        }
                    }

                    is BypassProtectionChallenge.NfcTag -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (nfcMatched) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                1.dp,
                                if (nfcMatched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (nfcMatched) Icons.Default.CheckCircle else Icons.Outlined.Nfc,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Text(
                                    text = when {
                                        nfcMatched -> "NFC Tag Verified"
                                        !isNfcAvailable -> "NFC hardware unavailable on this device"
                                        !isNfcEnabled -> "NFC is currently turned off"
                                        else -> "Hold your registered NFC tag near the back of your device"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                if (isNfcAvailable && !isNfcEnabled) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                                            }
                                        },
                                        shape = CircleShape
                                    ) {
                                        Text("Open NFC Settings")
                                    }
                                }
                            }
                        }
                    }

                    is BypassProtectionChallenge.TypeOverText -> {
                        val targetPassage = OverrideChallengeValidator.normalizeOverrideText(currentChallenge.passage)
                        Text(
                            text = "Type the following passage accurately (pasting is disabled):",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = targetPassage,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        OutlinedTextField(
                            value = typedInput,
                            onValueChange = { next ->
                                if (!OverrideChallengeValidator.isPasteAttempt(typedInput, next)) {
                                    typedInput = next
                                    errorMessage = null
                                } else {
                                    coroutineScope.launch {
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("", "")))
                                    }
                                    errorMessage = "Pasting is disabled. Type the passage character by character."
                                }
                            },
                            placeholder = { Text("Type passage here...") },
                            minLines = 2,
                            isError = typeOverEval?.firstMismatchIndex != null,
                            supportingText = {
                                if (typeOverEval != null) {
                                    when {
                                        typeOverEval.isComplete -> Text(
                                            text = "Passage matched (${typeOverEval.targetLength}/${typeOverEval.targetLength}).",
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        typeOverEval.firstMismatchIndex != null -> Text(
                                            text = "Mismatch at character ${typeOverEval.firstMismatchIndex + 1}.",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        else -> Text(
                                            text = "${typeOverEval.matchedChars} / ${typeOverEval.targetLength} characters matched",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                capitalization = KeyboardCapitalization.None,
                                keyboardType = KeyboardType.Ascii
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("restore_bypass_typeover_input")
                        )
                    }

                    is BypassProtectionChallenge.Delay -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (remainingDelaySecs > 0) "${remainingDelaySecs}s" else "Ready",
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (remainingDelaySecs > 0) {
                                    "Pause and confirm you want to overwrite local data with a backup."
                                } else {
                                    "Countdown complete. Tap Continue below."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            when (currentChallenge) {
                is BypassProtectionChallenge.GlobalPin,
                is BypassProtectionChallenge.CustomPin -> {
                    if (lockoutRemainingMs <= 0L) {
                        Button(
                            onClick = { submitPin() },
                            enabled = pinInput.isNotEmpty(),
                            modifier = Modifier.testTag("restore_bypass_confirm_btn")
                        ) {
                            Text(if (stepIndex + 1 < challenges.size) "Next" else "Verify & Continue")
                        }
                    }
                }
                is BypassProtectionChallenge.NfcTag -> {
                    Button(
                        onClick = { advanceOrFinish() },
                        enabled = nfcMatched,
                        modifier = Modifier.testTag("restore_bypass_nfc_confirm_btn")
                    ) {
                        Text(if (stepIndex + 1 < challenges.size) "Next" else "Continue")
                    }
                }
                is BypassProtectionChallenge.TypeOverText -> {
                    Button(
                        onClick = { advanceOrFinish() },
                        enabled = typeOverEval?.isComplete == true,
                        modifier = Modifier.testTag("restore_bypass_typeover_confirm_btn")
                    ) {
                        Text(if (stepIndex + 1 < challenges.size) "Next" else "Continue")
                    }
                }
                is BypassProtectionChallenge.Delay -> {
                    Button(
                        onClick = { advanceOrFinish() },
                        enabled = remainingDelaySecs <= 0,
                        modifier = Modifier.testTag("restore_bypass_delay_confirm_btn")
                    ) {
                        Text(
                            if (remainingDelaySecs > 0) "Wait ${remainingDelaySecs}s"
                            else if (stepIndex + 1 < challenges.size) "Next"
                            else "Continue"
                        )
                    }
                }
                is BypassProtectionChallenge.QrCode -> {
                    if (qrMatched) {
                        Button(onClick = { advanceOrFinish() }) {
                            Text("Continue")
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
