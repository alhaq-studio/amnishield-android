package com.alhaq.amnishield.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
                modifier = Modifier.weight(1f)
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
    modifier: Modifier = Modifier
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
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
    }
}

/**
 * Sync Hub row inside `SyncAndPassSection`.
 *
 * - In Local / Private mode: collapsed, non-clickable, grayed out (`surfaceContainer.copy(alpha = 0.6f)`).
 * - In Cloud Connected mode: expandable tonal panel with status, `app.amnishield.com` Admin Console link,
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
    onRestorePreSyncSnapshot: () -> Unit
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
                            "Paired device",
                            pairedDeviceId?.take(12) ?: "Not paired",
                            MaterialTheme.colorScheme.onSurface
                        )
                        SyncSummaryLine(
                            "E2EE sync vault",
                            if (isVaultUnlocked) "Unlocked (AES-256-GCM)" else "Locked",
                            if (isVaultUnlocked) Color(0xFF059669) else MaterialTheme.colorScheme.error
                        )
                        SyncSummaryLine("Last synced", formattedLastSynced, MaterialTheme.colorScheme.primary)
                    }
                }

                // Direct Sync Hub / Admin Console Web Link
                Surface(
                    onClick = onOpenSyncHubWeb,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_sync_hub_web_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Open Sync Hub / Admin Console",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (signedInEmail.isNotBlank()) {
                                    "Sign in at app.amnishield.com with $signedInEmail to manage devices and cloud rules."
                                } else {
                                    "Sign in at app.amnishield.com with the same email to manage devices and cloud rules."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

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
                        text = if (isVaultUnlocked) "Update E2EE vault passphrase" else "Unlock E2EE sync vault",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Pair / Unlink controls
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
                    } else {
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

                // Remote Rules Pull / Push / Snapshot Restore (anti-bypass protected)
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

                if (hasPreSyncBackup) {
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
 * Personal Cloud Sync switch row inside `SyncAndPassSection`.
 * Strictly OFF and grayed out whenever Local / Private mode is active.
 */
@Composable
fun PersonalCloudSyncRow(
    isLocalPrivateMode: Boolean,
    personalCloudSyncEnabled: Boolean,
    onTogglePersonalCloudSync: (Boolean) -> Unit
) {
    val active = !isLocalPrivateMode
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (!active) {
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
                } else {
                    Modifier.clickable { onTogglePersonalCloudSync(!personalCloudSyncEnabled) }
                }
            )
            .padding(16.dp)
            .testTag("personal_cloud_sync_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = "Personal cloud sync",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = when {
                    !active -> "Disabled in Local / Private mode"
                    personalCloudSyncEnabled -> "Syncing schedules, blocklists, and limits"
                    else -> "Paused · Toggle on to sync with your cloud account"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = active && personalCloudSyncEnabled,
            onCheckedChange = { if (active) onTogglePersonalCloudSync(it) },
            enabled = active,
            modifier = Modifier.testTag("personal_cloud_sync_switch")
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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    onDismiss: () -> Unit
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
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter the 6-digit pairing PIN from app.amnishield.com (signed in with the same email) or scan its QR code.",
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
    onDismiss: () -> Unit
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
                text = if (isVaultUnlocked) "Update E2EE Sync Vault" else "Unlock E2EE Sync Vault",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter your Zero-Knowledge Sync Passphrase (min. 8 characters). Your encryption key is derived locally via PBKDF2-SHA256 and never leaves your devices.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Sync passphrase") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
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
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Account deletion dialog enforcing:
 * 1) Strict block whenever the user holds an active paid subscription, directing them to cancel first.
 * 2) Prominent permanent-risk warning + backup recommendation when deletion is eligible.
 */
@Composable
fun AccountDeletionGuardDialog(
    hasActivePaidSubscription: Boolean,
    onManageSubscription: () -> Unit,
    onOpenDeletionPortal: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    if (hasActivePaidSubscription) {
        AlertDialog(
            onDismissRequest = onDismiss,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.CreditCardOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Cancel Subscription Before Deleting",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("delete_blocked_paid_subscription")
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Account deletion is blocked while you have an active paid AmniShield Pro subscription.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Deleting your account does not automatically stop recurring billing and could lock you out of managing your subscription. Please cancel your subscription first, wait for cancellation to complete, and then return here to delete your account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDismiss()
                        onManageSubscription()
                    },
                    shape = CircleShape,
                    modifier = Modifier.testTag("manage_cancel_subscription_btn")
                ) {
                    Text("Manage / Cancel Subscription")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        )
        return
    }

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
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            text = "This permanently deletes your AmniShield Cloud account, Zero-Knowledge E2EE vault, paired device links, synced rules, and local profile identity (display name, recovery email, motto, and photo).",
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
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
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
