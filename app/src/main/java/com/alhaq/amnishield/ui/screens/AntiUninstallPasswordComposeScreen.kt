package com.alhaq.amnishield.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.ui.theme.AmniShieldTheme

data class AntiUninstallPasswordUiState(
    val title: String,
    val message: String,
    val passwordMode: Boolean,
    val password: String = "",
    val passwordVisible: Boolean = false,
    val cancelLabel: String,
    val recoveryLabel: String,
    val error: String? = null,
    val recoveryStatus: String? = null,
    val actionsEnabled: Boolean = true
)

@Composable
fun AntiUninstallPasswordComposeScreen(
    state: AntiUninstallPasswordUiState,
    onPasswordChange: (String) -> Unit,
    onPasswordVisibilityChange: () -> Unit,
    onVerify: () -> Unit,
    onCancel: () -> Unit,
    onRecovery: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    com.alhaq.amnishield.ui.components.BetaBadge()
                    Spacer(Modifier.height(8.dp))
                    Text(state.title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text(state.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (state.passwordMode) {
                        Spacer(Modifier.height(24.dp))
                        OutlinedTextField(
                            value = state.password,
                            onValueChange = onPasswordChange,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Password") },
                            singleLine = true,
                            isError = state.error != null,
                            supportingText = state.error?.let { { Text(it) } },
                            visualTransformation = if (state.passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = onPasswordVisibilityChange) {
                                    Icon(if (state.passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = if (state.passwordVisible) "Hide password" else "Show password")
                                }
                            }
                        )
                    }
                    state.recoveryStatus?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(state.cancelLabel) }
                        if (state.passwordMode) Button(onClick = onVerify, enabled = state.actionsEnabled, modifier = Modifier.weight(1f)) { Text("Verify") }
                    }
                    TextButton(onClick = onRecovery, enabled = state.actionsEnabled, modifier = Modifier.padding(top = 8.dp)) { Text(state.recoveryLabel) }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AntiUninstallPasswordPreview() {
    AmniShieldTheme {
        AntiUninstallPasswordComposeScreen(
            AntiUninstallPasswordUiState("Password required", "Enter your password to continue to Settings.", true, cancelLabel = "Cancel", recoveryLabel = "Forgot password"),
            {}, {}, {}, {}, {}
        )
    }
}
