package com.alhaq.amnishield.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.alhaq.amnishield.ui.theme.AmniShieldTheme

data class CrashRecoveryUiState(
    val crashMessage: String,
    val feedback: String,
    val name: String,
    val email: String,
    val shareLogs: Boolean = true
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrashRecoveryComposeScreen(
    state: CrashRecoveryUiState,
    onFeedbackChange: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onShareLogsChange: (Boolean) -> Unit,
    onContinue: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { TopAppBar(title = { Text("Crash Report") }) },
        bottomBar = {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(onClick = onContinue) { Text("Continue without sending") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onSend) { Text("Send Feedback") }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = "Crash warning",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .size(40.dp)
                    .align(Alignment.CenterHorizontally)
            )
            Text("Oops! We encountered an issue", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text("AmniShield crashed unexpectedly. We've saved diagnostic information.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("What happened:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(state.crashMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(top = 4.dp).then(Modifier))
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("Help us improve", style = MaterialTheme.typography.titleMedium)
            Text("Tell us what you were doing when this happened (optional)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(state.feedback, { onFeedbackChange(it.take(500)) }, modifier = Modifier.fillMaxWidth().height(140.dp), label = { Text("What were you doing when the crash occurred?") }, minLines = 4, maxLines = 6, supportingText = { Text("${state.feedback.length}/500") })
            Text("Category: Bug Report", modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            OutlinedTextField(state.name, onNameChange, modifier = Modifier.fillMaxWidth(), label = { Text("Your name (optional, otherwise Anonymous)") }, singleLine = true)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(state.email, onEmailChange, modifier = Modifier.fillMaxWidth(), label = { Text("Your email (optional, for follow-up)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), singleLine = true)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Checkbox(checked = state.shareLogs, onCheckedChange = onShareLogsChange)
                Text("Also open share screen with this feedback and the saved crash logs", modifier = Modifier.padding(top = 12.dp))
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Privacy Notice", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("Your crash data is stored locally. We never send it without your permission.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer, fontStyle = FontStyle.Italic)
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CrashRecoveryPreview() {
    AmniShieldTheme {
        CrashRecoveryComposeScreen(CrashRecoveryUiState("Error: sample diagnostic message", "", "", ""), {}, {}, {}, {}, {}, {})
    }
}
