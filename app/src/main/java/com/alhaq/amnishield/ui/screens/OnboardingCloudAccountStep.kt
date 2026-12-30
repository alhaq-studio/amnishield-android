package com.alhaq.amnishield.ui.screens

import android.util.Patterns
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.data.sync.PolicySyncManager
import com.alhaq.amnishield.data.sync.SecureKeyStore
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Clean minimalist Material 3 Step 4: Account & Sync (Privacy Mode Selection).
 *
 * Lets the user either:
 * - Stay in Local / Private mode (100% offline default; zero accounts or background sync), or
 * - Switch to Cloud Connected mode and directly sign in / create an AmniShield account inline.
 *
 * Users can switch anytime later in Settings > Profile.
 */
@Composable
fun OnboardingCloudAccountStep(
    isCloudModeSelected: Boolean,
    signedInEmail: String,
    onSelectLocalPrivate: () -> Unit,
    onSelectCloudConnected: () -> Unit,
    onCloudAuthenticated: (email: String) -> Unit,
    onClearSignedInAccount: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val loader = remember { SavedPreferencesLoader(context.applicationContext) }

    var isCreateAccountTab by rememberSaveable { mutableStateOf(false) }
    var useOtpMode by rememberSaveable { mutableStateOf(false) }
    var emailInput by rememberSaveable { mutableStateOf(signedInEmail) }
    var passwordInput by remember { mutableStateOf("") }
    var otpCodeInput by remember { mutableStateOf("") }
    var otpSent by rememberSaveable { mutableStateOf(false) }
    var pendingSignupConfirm by rememberSaveable { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var isAuthBusy by remember { mutableStateOf(false) }
    var authStatusMessage by remember { mutableStateOf<String?>(null) }
    var isAuthError by remember { mutableStateOf(false) }

    fun persistSessionAndNotify(appContext: android.content.Context, session: SupabaseRest.Session, fallbackEmail: String) {
        val resolvedEmail = session.email?.takeIf { it.isNotBlank() } ?: fallbackEmail
        runCatching { SecureKeyStore(appContext).saveSession(session) }
        loader.saveUserProfile(
            userId = session.userId,
            email = resolvedEmail,
            displayName = loader.getProfileName()
        )
        loader.setProfileEmail(resolvedEmail, verified = true)
        loader.setPersonalCloudSyncEnabled(true)
    }

    fun sendOtpCode() {
        val cleanEmail = emailInput.trim().lowercase()
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            isAuthError = true
            authStatusMessage = "Enter a valid email address."
            return
        }
        focusManager.clearFocus()
        isAuthBusy = true
        isAuthError = false
        authStatusMessage = "Sending verification code..."
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            try {
                val rest = SupabaseRest()
                var usedFallbackOtp = false
                if (pendingSignupConfirm) {
                    runCatching { rest.resend(cleanEmail, "signup") }
                        .onFailure {
                            rest.sendEmailOtp(cleanEmail, createUser = true)
                            usedFallbackOtp = true
                        }
                } else {
                    rest.sendEmailOtp(cleanEmail, createUser = true)
                }
                withContext(Dispatchers.Main) {
                    isAuthBusy = false
                    otpSent = true
                    if (usedFallbackOtp) {
                        pendingSignupConfirm = false
                    }
                    isAuthError = false
                    authStatusMessage = "Verification code sent to $cleanEmail."
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isAuthBusy = false
                    isAuthError = true
                    authStatusMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to send verification code."
                }
            }
        }
    }

    fun submitOtpVerification() {
        val cleanEmail = emailInput.trim().lowercase()
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            isAuthError = true
            authStatusMessage = "Enter a valid email address."
            return
        }
        val cleanCode = otpCodeInput.replace("\\s+".toRegex(), "").trim()
        if (cleanCode.length !in 6..8 || !cleanCode.all { it.isDigit() }) {
            isAuthError = true
            authStatusMessage = "Enter the 6 to 8-digit code from your email."
            return
        }
        focusManager.clearFocus()
        isAuthBusy = true
        isAuthError = false
        authStatusMessage = "Verifying code..."
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            try {
                val rest = SupabaseRest()
                val verifyType = if (pendingSignupConfirm) "signup" else "email"
                val session = rest.verifyOtp(cleanEmail, cleanCode, verifyType)
                val resolvedEmail = session.email?.takeIf { it.isNotBlank() } ?: cleanEmail
                persistSessionAndNotify(appContext, session, cleanEmail)
                withContext(Dispatchers.Main) {
                    isAuthBusy = false
                    passwordInput = ""
                    otpCodeInput = ""
                    otpSent = false
                    pendingSignupConfirm = false
                    useOtpMode = false
                    isAuthError = false
                    authStatusMessage = null
                    onCloudAuthenticated(resolvedEmail)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isAuthBusy = false
                    isAuthError = true
                    authStatusMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "Invalid or expired verification code."
                }
            }
        }
    }

    fun submitEmailAuth() {
        if (useOtpMode) {
            if (!otpSent) sendOtpCode() else submitOtpVerification()
            return
        }
        val cleanEmail = emailInput.trim().lowercase()
        val cleanPassword = passwordInput
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            isAuthError = true
            authStatusMessage = "Enter a valid email address."
            return
        }
        if (cleanPassword.length < 6) {
            isAuthError = true
            authStatusMessage = "Password must be at least 6 characters."
            return
        }

        focusManager.clearFocus()
        isAuthBusy = true
        isAuthError = false
        authStatusMessage = null

        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            try {
                val rest = SupabaseRest()
                val session = if (isCreateAccountTab) {
                    rest.signUp(cleanEmail, cleanPassword)
                } else {
                    rest.signIn(cleanEmail, cleanPassword)
                }

                if (session != null) {
                    val resolvedEmail = session.email?.takeIf { it.isNotBlank() } ?: cleanEmail
                    persistSessionAndNotify(appContext, session, cleanEmail)

                    withContext(Dispatchers.Main) {
                        isAuthBusy = false
                        passwordInput = ""
                        isAuthError = false
                        authStatusMessage = null
                        onCloudAuthenticated(resolvedEmail)
                    }
                } else {
                    // Supabase signUp succeeded with email confirmation required before session issuance.
                    loader.setProfileEmail(cleanEmail, verified = false)
                    loader.setPersonalCloudSyncEnabled(true)
                    withContext(Dispatchers.Main) {
                        isAuthBusy = false
                        passwordInput = ""
                        otpCodeInput = ""
                        pendingSignupConfirm = true
                        useOtpMode = true
                        otpSent = true
                        isAuthError = false
                        authStatusMessage = "Account created. Enter the confirmation code sent to $cleanEmail (or tap the link in your email)."
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isAuthBusy = false
                    isAuthError = true
                    authStatusMessage = e.message?.takeIf { it.isNotBlank() }
                        ?: "Authentication failed. Check your credentials and try again."
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("onboarding_step4_account_sync"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Left-aligned M3 Hero matching Steps 2, 3, 5, and 6
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isCloudModeSelected) Icons.Outlined.CloudDone else Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Choose your privacy mode",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Stay 100% offline on this device by default, or connect an AmniShield account for end-to-end encrypted sync.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 20.sp
            )
        }

        // Mode Selection Cards
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OnboardingPrivacyModeCard(
                icon = Icons.Outlined.CloudOff,
                title = "Local / Private",
                badgeLabel = "Default",
                subtitle = "100% offline. No account required and zero background network calls. Cloud Sync & Sync Hub stay locked off.",
                selected = !isCloudModeSelected,
                testTag = "onboarding_mode_local",
                onClick = onSelectLocalPrivate
            )

            OnboardingPrivacyModeCard(
                icon = Icons.Outlined.CloudDone,
                title = "Cloud Connected",
                badgeLabel = "Beta",
                subtitle = "Optional beta: sign in or create an account to sync blocklists, schedules, and Sync Hub pairing across devices.",
                selected = isCloudModeSelected,
                testTag = "onboarding_mode_cloud",
                onClick = onSelectCloudConnected
            )
        }

        // Inline Minimal Account Sign In / Create Account Card (shown when Cloud Connected selected)
        AnimatedVisibility(
            visible = isCloudModeSelected,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("onboarding_cloud_auth_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (signedInEmail.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_cloud_signed_in_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Connected as $signedInEmail",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Cloud Sync is enabled. You can manage Sync Hub devices anytime in Settings > Profile.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 16.sp
                                )
                            }
                        }

                        if (!authStatusMessage.isNullOrBlank()) {
                            Text(
                                text = authStatusMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        TextButton(
                            onClick = {
                                PolicySyncManager.clearSessionOnSignOut(context)
                                authStatusMessage = null
                                isAuthError = false
                                onClearSignedInAccount()
                            },
                            shape = CircleShape,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(
                                text = "Use a different account",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        // Segmented Sign In / Create Account selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OnboardingAuthModeChip(
                                label = "Sign in",
                                selected = !isCreateAccountTab,
                                testTag = "onboarding_auth_tab_signin",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    isCreateAccountTab = false
                                    useOtpMode = false
                                    otpSent = false
                                    pendingSignupConfirm = false
                                    otpCodeInput = ""
                                    authStatusMessage = null
                                    isAuthError = false
                                }
                            )
                            OnboardingAuthModeChip(
                                label = "Create account",
                                selected = isCreateAccountTab,
                                testTag = "onboarding_auth_tab_signup",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    isCreateAccountTab = true
                                    useOtpMode = false
                                    otpSent = false
                                    pendingSignupConfirm = false
                                    otpCodeInput = ""
                                    authStatusMessage = null
                                    isAuthError = false
                                }
                            )
                        }

                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = {
                                emailInput = it
                                if (otpSent) {
                                    otpSent = false
                                    pendingSignupConfirm = false
                                    otpCodeInput = ""
                                    authStatusMessage = null
                                }
                                if (isAuthError) {
                                    isAuthError = false
                                    authStatusMessage = null
                                }
                            },
                            label = { Text("Email address") },
                            placeholder = { Text("name@example.com") },
                            singleLine = true,
                            enabled = !isAuthBusy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_cloud_email_input")
                        )

                        if (useOtpMode) {
                            if (otpSent) {
                                OutlinedTextField(
                                    value = otpCodeInput,
                                    onValueChange = {
                                        otpCodeInput = it.filter(Char::isDigit).take(8)
                                        if (isAuthError) {
                                            isAuthError = false
                                            authStatusMessage = null
                                        }
                                    },
                                    label = { Text("6 to 8-digit code") },
                                    placeholder = { Text("123456") },
                                    singleLine = true,
                                    enabled = !isAuthBusy,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = { submitOtpVerification() }
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("onboarding_cloud_otp_input")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        useOtpMode = false
                                        otpSent = false
                                        pendingSignupConfirm = false
                                        otpCodeInput = ""
                                        authStatusMessage = null
                                        isAuthError = false
                                    },
                                    enabled = !isAuthBusy,
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        text = "Use password instead",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                if (otpSent) {
                                    TextButton(
                                        onClick = { sendOtpCode() },
                                        enabled = !isAuthBusy,
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = "Resend code",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = {
                                    passwordInput = it
                                    if (isAuthError) {
                                        isAuthError = false
                                        authStatusMessage = null
                                    }
                                },
                                label = { Text("Password") },
                                placeholder = { Text("At least 6 characters") },
                                singleLine = true,
                                enabled = !isAuthBusy,
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { submitEmailAuth() }
                                ),
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            imageVector = if (showPassword) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                            contentDescription = "Toggle password visibility",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_cloud_password_input")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        useOtpMode = true
                                        otpSent = false
                                        pendingSignupConfirm = false
                                        otpCodeInput = ""
                                        authStatusMessage = null
                                        isAuthError = false
                                    },
                                    enabled = !isAuthBusy,
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                    modifier = Modifier.testTag("onboarding_cloud_use_otp_btn")
                                ) {
                                    Text(
                                        text = if (isCreateAccountTab) {
                                            "Create account with Email Code (OTP)"
                                        } else {
                                            "Sign in with Email Code (OTP)"
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }

                        if (!authStatusMessage.isNullOrBlank()) {
                            Text(
                                text = authStatusMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (isAuthError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        }

                        val canSubmitAuth = when {
                            isAuthBusy -> false
                            useOtpMode && !otpSent -> emailInput.isNotBlank()
                            useOtpMode -> emailInput.isNotBlank() && otpCodeInput.length >= 6
                            else -> emailInput.isNotBlank() && passwordInput.isNotBlank()
                        }

                        Button(
                            onClick = ::submitEmailAuth,
                            enabled = canSubmitAuth,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_cloud_auth_submit")
                        ) {
                            if (isAuthBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = LocalContentColor.current
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Connecting...", fontWeight = FontWeight.SemiBold)
                            } else {
                                Icon(
                                    imageVector = if (isCreateAccountTab && !useOtpMode) Icons.Outlined.PersonAdd else Icons.AutoMirrored.Outlined.Login,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        useOtpMode && !otpSent -> "Send Verification Code"
                                        useOtpMode -> "Verify & Connect"
                                        isCreateAccountTab -> "Create Account & Connect"
                                        else -> "Sign In & Connect"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Text(
                            text = "Want to sign in or pair with Sync Hub later? Tap Continue below to enable Cloud Mode now.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }

        // Subtle footer info pill reminding the user this choice is always reversible
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "You can switch between Local / Private and Cloud Connected anytime in Settings > Profile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun OnboardingPrivacyModeCard(
    icon: ImageVector,
    title: String,
    badgeLabel: String,
    subtitle: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            Icon(
                imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = if (selected) "Selected" else "Not selected",
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun OnboardingAuthModeChip(
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .semantics { this.selected = selected }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Preview(showBackground = true, name = "Step 4 Account & Sync")
@Composable
private fun OnboardingCloudAccountStepPreview() {
    AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(20.dp)) {
                OnboardingCloudAccountStep(
                    isCloudModeSelected = true,
                    signedInEmail = "",
                    onSelectLocalPrivate = {},
                    onSelectCloudConnected = {},
                    onCloudAuthenticated = {},
                    onClearSignedInAccount = {}
                )
            }
        }
    }
}
