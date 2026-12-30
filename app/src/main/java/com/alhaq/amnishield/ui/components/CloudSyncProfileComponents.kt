package com.alhaq.amnishield.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.util.Patterns
import androidx.compose.ui.platform.LocalContext
import com.alhaq.amnishield.data.sync.PolicySyncManager
import com.alhaq.amnishield.data.sync.SecureKeyStore
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.utils.FeatureGates
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val AMNISHIELD_SYNC_HUB_URL = "https://app.amnishield.com"

/**
 * Extracts a 6-digit numeric pairing PIN from raw QR text or deep-link URLs
 * (`https://app.amnishield.com/pair?token=482910` or `amnishield://pair?pin=482910`).
 */
fun extractPairingPinFromQr(raw: String): String {
    val clean = raw.trim()
    if (clean.matches(Regex("^\\d{6}$"))) return clean
    val queryPin = Regex("[?&](?:pin|token|code)=(\\d{6})").find(clean)?.groupValues?.getOrNull(1)
    if (!queryPin.isNullOrBlank()) return queryPin
    return Regex("\\b(\\d{6})\\b").find(clean)?.groupValues?.getOrNull(1).orEmpty()
}

/**
 * Explicit Profile Mode selector (Local / Private vs Cloud Connected) styled to blend seamlessly
 * inside ProfileScreen's consolidated `SyncAndPassSection` tonal card.
 */
@Composable
fun ProfileModeSelectorRow(
    isLocalPrivateMode: Boolean,
    isConsoleManaged: Boolean,
    onSelectLocalPrivate: () -> Unit,
    onSelectCloudConnected: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Profile mode",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isLocalPrivateMode) {
                        "100% offline on-device. Cloud Sync & Sync Hub stay locked off."
                    } else if (isConsoleManaged) {
                        "Cloud Connected · Managed via Sync Hub"
                    } else {
                        "Cloud Connected · Multi-device E2EE sync available"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProfileModeChip(
                label = "Local / Private",
                icon = Icons.Outlined.CloudOff,
                selected = isLocalPrivateMode,
                onClick = { if (!isLocalPrivateMode) onSelectLocalPrivate() },
                testTag = "profile_mode_local_btn",
                modifier = Modifier.weight(1f)
            )
            ProfileModeChip(
                label = "Cloud Connected",
                icon = Icons.Outlined.CloudDone,
                selected = !isLocalPrivateMode,
                onClick = { if (isLocalPrivateMode) onSelectCloudConnected() },
                testTag = "profile_mode_cloud_btn",
                modifier = Modifier.weight(1f),
                showBeta = true
            )
        }
    }
}

@Composable
private fun ProfileModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    showBeta: Boolean = false
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .defaultMinSize(minHeight = 42.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showBeta) {
                BetaBadge()
            }
        }
    }
}

/**
 * Sync Hub row inside `SyncAndPassSection`.
 *
 * - In Local / Private mode: collapsed, non-clickable, grayed out (`surfaceContainer.copy(alpha = 0.6f)`).
 * - In Cloud Connected mode: expandable tonal panel with status, `app.amnishield.com` AmniShield Sync Hub link,
 *   E2EE vault unlock, QR/PIN pairing, Pull/Force Apply, Push, and Pre-Sync Snapshot restore.
 */
@Composable
fun SyncHubSectionRow(
    isLocalPrivateMode: Boolean,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    operationModeLabel: String,
    isPairedWithConsole: Boolean,
    pairedDeviceId: String?,
    isVaultUnlocked: Boolean,
    formattedLastSynced: String,
    hasPreSyncBackup: Boolean,
    formattedPreSyncBackupTime: String,
    signedInEmail: String,
    isSyncActionInProgress: Boolean,
    onOpenSyncHubWeb: () -> Unit,
    onOpenVaultDialog: () -> Unit,
    onScanQr: () -> Unit,
    onEnterPin: () -> Unit,
    onSyncNow: () -> Unit,
    onUnlinkDevice: () -> Unit,
    onOpenPullRules: () -> Unit,
    onPushLocalRules: () -> Unit,
    onRestorePreSyncSnapshot: () -> Unit,
    hasCloudSession: Boolean = false,
    onOpenCloudSignInDialog: () -> Unit = {},
    policyScopeLabel: String = "Shared",
    pinScopeLabel: String = "None",
    appliedPolicyVersion: Long = 0L,
    maxDevicesLimit: Int = PolicySyncManager.MAX_PAIRED_DEVICES,
    deviceDisplayName: String = pairedDeviceId?.take(12) ?: "Not paired",
    adminPortalEnabled: Boolean = FeatureGates.isAdminPortalEnabled(),
    onExportBackup: () -> Unit = {}
) {
    if (isLocalPrivateMode) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
                .padding(16.dp)
                .testTag("sync_hub_row_disabled"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Sync Hub",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = "Local only",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "Disabled in Local / Private mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "Disabled in Local / Private mode",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        return
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "sync_hub_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded)
                .padding(16.dp)
                .testTag("sync_hub_row_active"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Devices,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Sync Hub",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (isPairedWithConsole) {
                                Color(0xFF059669).copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Text(
                                text = operationModeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isPairedWithConsole) {
                                    Color(0xFF059669)
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isPairedWithConsole) {
                            "Device ${pairedDeviceId?.take(8) ?: "Linked"} · $formattedLastSynced"
                        } else {
                            "Pair devices, unlock E2EE vault, or sync rules"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse Sync Hub" else "Expand Sync Hub",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(chevronRotation)
            )
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Status summary strip
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SyncSummaryLine("Policy mode", operationModeLabel, MaterialTheme.colorScheme.onSurface)
                        SyncSummaryLine(
                            "Cloud session",
                            if (hasCloudSession) "Authenticated" else "Sign in required",
                            if (hasCloudSession) Color(0xFF059669) else MaterialTheme.colorScheme.error
                        )
                        SyncSummaryLine("Device name", deviceDisplayName, MaterialTheme.colorScheme.onSurface)
                        SyncSummaryLine("Policy scope", policyScopeLabel, MaterialTheme.colorScheme.onSurface)
                        SyncSummaryLine("PIN mode", pinScopeLabel, MaterialTheme.colorScheme.onSurface)
                        SyncSummaryLine(
                            "Applied version",
                            if (appliedPolicyVersion > 0L) "#$appliedPolicyVersion" else "Not applied",
                            MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SyncSummaryLine(
                            "Sync Vault Passphrase",
                            if (isVaultUnlocked) "Unlocked (AES-256-GCM)" else "Locked",
                            if (isVaultUnlocked) Color(0xFF059669) else MaterialTheme.colorScheme.error
                        )
                        SyncSummaryLine("Device quota", "Up to $maxDevicesLimit devices", MaterialTheme.colorScheme.onSurfaceVariant)
                        SyncSummaryLine("Last synced", formattedLastSynced, MaterialTheme.colorScheme.primary)
                    }
                }

                if (!hasCloudSession) {
                    Button(
                        onClick = onOpenCloudSignInDialog,
                        enabled = !isSyncActionInProgress,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("cloud_sign_in_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Login,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Sign in to Cloud Account",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Direct AmniShield Sync Hub Web Link removed from Profile UI per user directive
                // (underlying FeatureGates, URL, and onOpenSyncHubWeb scaffolding stay intact).
                @Suppress("UNUSED_VARIABLE")
                val portalGateReserved = adminPortalEnabled && signedInEmail.isNotEmpty() && onOpenSyncHubWeb.hashCode() != 0

                // E2EE Vault Unlock / Update
                OutlinedButton(
                    onClick = onOpenVaultDialog,
                    enabled = !isSyncActionInProgress,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 42.dp)
                        .testTag("unlock_e2ee_vault_btn")
                ) {
                    Icon(
                        imageVector = if (isVaultUnlocked) Icons.Outlined.EnhancedEncryption else Icons.Outlined.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isVaultUnlocked) "Update Sync Vault Passphrase" else "Unlock Sync Vault Passphrase",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Primary Sync / Pair / Unlink controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isPairedWithConsole) {
                        FilledTonalButton(
                            onClick = onSyncNow,
                            enabled = !isSyncActionInProgress,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .testTag("sync_now_btn")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sync now", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onUnlinkDevice,
                            enabled = !isSyncActionInProgress,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .testTag("unlink_device_btn")
                        ) {
                            Icon(
                                Icons.Default.LinkOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Unlink",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else if (hasCloudSession) {
                        FilledTonalButton(
                            onClick = onSyncNow,
                            enabled = !isSyncActionInProgress,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .testTag("sync_now_btn")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sync now", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                        if (hasPreSyncBackup) {
                            OutlinedButton(
                                onClick = onRestorePreSyncSnapshot,
                                enabled = !isSyncActionInProgress,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 42.dp)
                                    .testTag("restore_presync_snapshot_btn")
                            ) {
                                Icon(
                                    Icons.Default.Restore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Restore",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else if (adminPortalEnabled) {
                        FilledTonalButton(
                            onClick = onScanQr,
                            enabled = !isSyncActionInProgress,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .testTag("scan_qr_pair_btn")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan QR", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onEnterPin,
                            enabled = !isSyncActionInProgress,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .testTag("enter_pin_pair_btn")
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Enter PIN", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Remote Rules Pull / Push (only shown when signed in)
                if (hasCloudSession) {
                    Button(
                        onClick = onOpenPullRules,
                        enabled = !isSyncActionInProgress,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("pull_remote_rules_btn")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Pull / Force Apply remote rules",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedButton(
                        onClick = onPushLocalRules,
                        enabled = !isSyncActionInProgress,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("push_local_rules_btn")
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Push local rules to cloud",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!hasCloudSession) {
                    Text(
                        text = "Sign in above to unlock the E2EE Sync Vault, pair devices, or sync cloud rules.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (hasPreSyncBackup && (isPairedWithConsole || !hasCloudSession)) {
                    OutlinedButton(
                        onClick = onRestorePreSyncSnapshot,
                        enabled = !isSyncActionInProgress,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("restore_presync_snapshot_btn")
                    ) {
                        Icon(
                            Icons.Default.Restore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Restore pre-sync snapshot ($formattedPreSyncBackupTime)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncSummaryLine(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor
        )
    }
}

/**
 * Reusable mandatory user confirmation modal disclosing Force Apply (Overwrite Local)
 * vs Merge with Local Rules before applying remote cloud policies.
 */
@Composable
fun PullRemoteRulesWarningDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onForceApply: () -> Unit,
    onMergeApply: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = "Pull & Apply Remote Rules?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Pulling remote rules fetches the latest schedules, blocked apps, websites, keywords, and launch limits from your Cloud Account or Sync Hub.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Force Apply (Overwrite Local) replaces conflicting local rules with your remote policy. An automatic Pre-Sync Local Backup Snapshot is saved first so you can revert anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Merge with Local Rules combines remote rules with your existing local rules without removing local-only entries.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onForceApply,
                    enabled = !isBusy,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_force_apply_remote_btn")
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Force Apply (Overwrite Local)", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onMergeApply,
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("confirm_merge_remote_btn")
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Merge with Local Rules", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Dialog for entering a 6-digit pairing PIN from app.amnishield.com or scanning a QR code.
 */
@Composable
fun PairingPinDialog(
    pinInput: String,
    onPinInputChange: (String) -> Unit,
    isBusy: Boolean,
    statusMessage: String?,
    isSuccess: Boolean,
    onLaunchQrScanner: () -> Unit,
    onConnect: () -> Unit,
    onDismiss: () -> Unit,
    adminPortalEnabled: Boolean = FeatureGates.isAdminPortalEnabled()
) {
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.PhonelinkSetup,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Link with Sync Hub",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (adminPortalEnabled) {
                        "Enter the 6-digit pairing PIN from app.amnishield.com (signed in with the same email) or scan its QR code."
                    } else {
                        "Enter the 6-digit pairing PIN from your other AmniShield device (signed in with the same email) or scan its QR code."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { next ->
                        if (next.length <= 6 && next.all { it.isDigit() }) {
                            onPinInputChange(next)
                        }
                    },
                    label = { Text("6-Digit PIN") },
                    placeholder = { Text("482910") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        letterSpacing = 4.sp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_pin_input")
                )
                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSuccess) Color(0xFF059669) else MaterialTheme.colorScheme.error
                    )
                }
                OutlinedButton(
                    onClick = onLaunchQrScanner,
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan QR Code with Camera")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConnect,
                enabled = pinInput.length == 6 && !isBusy,
                shape = CircleShape
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("Connect")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Dialog for initializing or unlocking the user's Zero-Knowledge E2EE Sync Vault (PBKDF2 + AES-256-GCM).
 */
@Composable
fun VaultPassphraseDialog(
    isVaultUnlocked: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onUnlock: (String) -> Unit,
    onDismiss: () -> Unit,
    hasCloudSession: Boolean = true,
    onOpenSignIn: () -> Unit = {}
) {
    var passphrase by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.EnhancedEncryption,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (isVaultUnlocked) "Update Sync Vault Passphrase" else "Sync Vault Passphrase",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!hasCloudSession) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_sign_in_required_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Cloud sign-in is required before unlocking or setting up your Sync Vault Passphrase.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                Text(
                    text = "Enter once during setup; do not share with the device user. Your zero-knowledge encryption key is derived locally via PBKDF2-SHA256 (min. 8 characters) and never leaves your devices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Sync Vault Passphrase") },
                    singleLine = true,
                    enabled = hasCloudSession && !isBusy,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPassword = !showPassword },
                            enabled = hasCloudSession && !isBusy
                        ) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showPassword) "Hide passphrase" else "Show passphrase"
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_passphrase_input")
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            if (!hasCloudSession) {
                Button(
                    onClick = onOpenSignIn,
                    enabled = !isBusy,
                    shape = CircleShape,
                    modifier = Modifier.testTag("vault_sign_in_cta_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Login,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sign in to Cloud Account")
                }
            } else {
                Button(
                    onClick = { onUnlock(passphrase) },
                    enabled = passphrase.trim().length >= 8 && !isBusy,
                    shape = CircleShape
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("Unlock vault")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Confirmation dialog letting the user choose whether to push local rules to the
 * shared account-wide policy or save them as a custom override for this phone only.
 */
@Composable
fun PushLocalRulesTargetDialog(
    isConsoleManaged: Boolean,
    isBusy: Boolean,
    onPushShared: () -> Unit,
    onPushCustomDevice: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.CloudUpload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Choose Push Target",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Upload your encrypted rules to Sync Vault. Decide whether to update all shared devices or only this phone's custom policy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isConsoleManaged) {
                    Text(
                        text = "Supervised mode is active. Guardian verification is required before pushing changes.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Button(
                    onClick = onPushShared,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("push_target_shared_btn")
                ) {
                    Text("Push to Shared Policy (All Inheriting Devices)")
                }
                OutlinedButton(
                    onClick = onPushCustomDevice,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("push_target_device_btn")
                ) {
                    Text("Save as Custom Rules for This Phone")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Account deletion dialog enforcing GDPR Art. 17 & Google Play compliance:
 * 1) Never hard-blocks account deletion on active paid subscriptions; instead displays a prominent
 *    billing warning, a deep-link action to manage/cancel the subscription, an explicit acknowledgement
 *    checkbox, and typed "DELETE" confirmation before enabling permanent deletion.
 * 2) Shows a prominent permanent-risk warning + backup recommendation for all users.
 */
@Composable
fun AccountDeletionGuardDialog(
    hasActivePaidSubscription: Boolean,
    onManageSubscription: () -> Unit,
    onOpenDeletionPortal: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var acknowledgedSubscriptionRisk by remember(hasActivePaidSubscription) { mutableStateOf(false) }
    var confirmationText by remember(hasActivePaidSubscription) { mutableStateOf("") }
    val canConfirmDelete = !hasActivePaidSubscription || (
        acknowledgedSubscriptionRisk && confirmationText.trim().equals("DELETE", ignoreCase = true)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = "Delete account & purge data?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasActivePaidSubscription) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_paid_subscription_warning")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CreditCardOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Active Paid Subscription Detected",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Text(
                                text = "Deleting your account does not automatically cancel an active Google Play or Stripe subscription. To stop recurring charges, cancel your subscription in Google Play or your billing portal.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedButton(
                                onClick = onManageSubscription,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manage_cancel_subscription_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Manage / Cancel Subscription",
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "High-Risk Permanent Action",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "This permanently deletes your AmniShield cloud data, Zero-Knowledge E2EE vault, paired device links, synced rules, and local profile identity (display name, recovery email, motto, and photo). If your shared Al-Haq Account is used by other Al-Haq apps, it will be preserved for those apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "This action cannot be undone. Export a JSON backup first if you want to keep your local blocklists.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (hasActivePaidSubscription) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { acknowledgedSubscriptionRisk = !acknowledgedSubscriptionRisk }
                            .padding(vertical = 4.dp)
                            .testTag("acknowledge_subscription_not_cancelled_checkbox"),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = acknowledgedSubscriptionRisk,
                            onCheckedChange = { acknowledgedSubscriptionRisk = it }
                        )
                        Text(
                            text = "I understand deleting my account does not automatically cancel an active Google Play subscription",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                    }

                    OutlinedTextField(
                        value = confirmationText,
                        onValueChange = { confirmationText = it },
                        label = { Text("Type DELETE to confirm") },
                        placeholder = { Text("DELETE") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_account_confirmation_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                enabled = canConfirmDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = CircleShape,
                modifier = Modifier.testTag("confirm_delete_account_btn")
            ) {
                Text("Delete permanently")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onOpenDeletionPortal) {
                    Text("Portal")
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

/**
 * In-place Cloud Account Sign-In dialog inside Profile > Sync Hub.
 * Supports both Email + Password (Sign In / Create Account) and 6-8 digit Email OTP
 * so users who signed in via Google or OTP on Web/Onboarding can always establish
 * a live Supabase JWT session in `SecureKeyStore`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloudAccountSignInDialog(
    initialEmail: String,
    onDismiss: () -> Unit,
    onAuthenticated: (email: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var useOtpMode by remember { mutableStateOf(true) }
    var isCreateAccount by remember { mutableStateOf(false) }
    var emailInput by remember(initialEmail) { mutableStateOf(initialEmail.trim()) }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var otpSent by remember { mutableStateOf(false) }
    var pendingSignupConfirm by remember { mutableStateOf(false) }
    var otpCodeInput by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    fun persistAuthenticatedSession(session: SupabaseRest.Session, fallbackEmail: String) {
        val appCtx = context.applicationContext
        val resolvedEmail = session.email?.takeIf { it.isNotBlank() } ?: fallbackEmail
        runCatching { SecureKeyStore(appCtx).saveSession(session) }
        val loader = SavedPreferencesLoader(appCtx)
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
            errorMsg = "Enter a valid email address."
            return
        }
        isBusy = true
        errorMsg = null
        statusMsg = "Sending verification code..."
        scope.launch {
            var usedFallbackOtp = false
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val rest = SupabaseRest()
                    if (pendingSignupConfirm) {
                        runCatching { rest.resend(cleanEmail, "signup") }
                            .onFailure {
                                rest.sendEmailOtp(cleanEmail, createUser = true)
                                usedFallbackOtp = true
                            }
                    } else {
                        rest.sendEmailOtp(cleanEmail, createUser = true)
                    }
                }
            }
            isBusy = false
            result.onSuccess {
                otpSent = true
                if (usedFallbackOtp) {
                    pendingSignupConfirm = false
                }
                statusMsg = "Verification code sent to $cleanEmail."
            }.onFailure { err ->
                statusMsg = null
                errorMsg = err.message ?: "Failed to send verification code."
            }
        }
    }

    fun submitOtpOrPassword() {
        val cleanEmail = emailInput.trim().lowercase()
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            errorMsg = "Enter a valid email address."
            return
        }
        if (useOtpMode) {
            if (!otpSent) {
                sendOtpCode()
                return
            }
            val cleanCode = otpCodeInput.replace("\\s+".toRegex(), "").trim()
            if (cleanCode.length !in 6..8 || !cleanCode.all { it.isDigit() }) {
                errorMsg = "Enter the 6 to 8-digit code from your email."
                return
            }
            isBusy = true
            errorMsg = null
            statusMsg = "Verifying code..."
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val rest = SupabaseRest()
                        val verifyType = if (pendingSignupConfirm) "signup" else "email"
                        val session = rest.verifyOtp(cleanEmail, cleanCode, verifyType)
                        persistAuthenticatedSession(session, cleanEmail)
                        session.email?.takeIf { it.isNotBlank() } ?: cleanEmail
                    }
                }
                isBusy = false
                res.onSuccess { resolved -> onAuthenticated(resolved) }
                    .onFailure { err ->
                        statusMsg = null
                        errorMsg = err.message ?: "Invalid or expired verification code."
                    }
            }
        } else {
            if (passwordInput.length < 6) {
                errorMsg = "Password must be at least 6 characters."
                return
            }
            isBusy = true
            errorMsg = null
            statusMsg = if (isCreateAccount) "Creating account..." else "Signing in..."
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val rest = SupabaseRest()
                        val session = if (isCreateAccount) {
                            rest.signUp(cleanEmail, passwordInput)
                        } else {
                            rest.signIn(cleanEmail, passwordInput)
                        }
                        if (session != null) {
                            persistAuthenticatedSession(session, cleanEmail)
                            session.email?.takeIf { it.isNotBlank() } ?: cleanEmail
                        } else {
                            null
                        }
                    }
                }
                isBusy = false
                res.onSuccess { resolved ->
                    if (resolved != null) {
                        onAuthenticated(resolved)
                    } else {
                        pendingSignupConfirm = true
                        useOtpMode = true
                        otpSent = true
                        otpCodeInput = ""
                        passwordInput = ""
                        statusMsg = "Account created. Enter the confirmation code sent to $cleanEmail (or tap the link in your email)."
                    }
                }.onFailure { err ->
                    statusMsg = null
                    errorMsg = err.message ?: "Sign-in failed. Check your credentials."
                }
            }
        }
    }

    fun sendPasswordReset() {
        val cleanEmail = emailInput.trim().lowercase()
        if (cleanEmail.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            errorMsg = "Enter your email address above first."
            return
        }
        isBusy = true
        errorMsg = null
        statusMsg = "Sending password reset email..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { SupabaseRest().recover(cleanEmail) }
            }
            isBusy = false
            res.onSuccess {
                statusMsg = "Password reset email sent to $cleanEmail."
            }.onFailure { err ->
                statusMsg = null
                errorMsg = err.message ?: "Could not send password reset email."
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Outlined.CloudDone,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (!useOtpMode && isCreateAccount) "Create Cloud Account" else "Sign in to Cloud Sync",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CloudAuthModeChip(
                        label = "Email Code (OTP)",
                        selected = useOtpMode,
                        enabled = !isBusy,
                        testTag = "cloud_auth_mode_otp",
                        onClick = {
                            useOtpMode = true
                            errorMsg = null
                            if (!otpSent) statusMsg = null
                        }
                    )
                    CloudAuthModeChip(
                        label = "Password",
                        selected = !useOtpMode,
                        enabled = !isBusy,
                        testTag = "cloud_auth_mode_password",
                        onClick = {
                            useOtpMode = false
                            errorMsg = null
                            if (!otpSent) statusMsg = null
                        }
                    )
                }

                OutlinedTextField(
                    value = emailInput,
                    onValueChange = {
                        emailInput = it
                        errorMsg = null
                        if (otpSent) {
                            otpSent = false
                            pendingSignupConfirm = false
                            otpCodeInput = ""
                            statusMsg = null
                        }
                    },
                    label = { Text("Email address") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth()
                )

                if (useOtpMode) {
                    if (otpSent) {
                        OutlinedTextField(
                            value = otpCodeInput,
                            onValueChange = { otpCodeInput = it.filter(Char::isDigit).take(8); errorMsg = null },
                            label = { Text("6 to 8-digit code") },
                            singleLine = true,
                            enabled = !isBusy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { sendOtpCode() },
                                enabled = !isBusy,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text("Resend code", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it; errorMsg = null },
                        label = { Text("Password") },
                        singleLine = true,
                        enabled = !isBusy,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        TextButton(
                            onClick = {
                                isCreateAccount = !isCreateAccount
                                otpSent = false
                                pendingSignupConfirm = false
                                otpCodeInput = ""
                                errorMsg = null
                                statusMsg = null
                            },
                            enabled = !isBusy,
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text(
                                text = if (isCreateAccount) "Already have an account? Sign in" else "Create an account",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (!isCreateAccount) {
                            TextButton(
                                onClick = { sendPasswordReset() },
                                enabled = !isBusy,
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    text = "Forgot password?",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }

                if (!statusMsg.isNullOrBlank()) {
                    Text(
                        text = statusMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { submitOtpOrPassword() },
                enabled = !isBusy,
                shape = CircleShape
            ) {
                Text(
                    when {
                        useOtpMode && !otpSent -> "Send Code"
                        useOtpMode -> "Verify & Sign In"
                        isCreateAccount -> "Create Account"
                        else -> "Sign In"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun CloudAuthModeChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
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
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .semantics { this.selected = selected }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp)
                )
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
