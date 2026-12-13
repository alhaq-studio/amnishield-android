package com.alhaq.amnishield.ui.components

import android.app.Dialog
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.RuleFolder
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as ComposeDialog
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.utils.ProfileBackupManager.BackupScope
import com.alhaq.amnishield.utils.ThemeUtils

/**
 * Shared Backup Scope Selection dialog used identically across Settings, Profile, Sync Window, and MainActivity.
 * Lets the user choose between:
 *  1) All (Profile, Settings, Customizations, Rules & Stats)
 *  2) Rules & Schedules Only (shareable rule pack without personal profile or stats)
 *  3) Stats & History Only (shareable streaks, shield score & usage metrics)
 * Secret credentials, sync Vault Passphrases, PIN hashes, and auth tokens are always stripped.
 */
@Composable
fun BackupScopeSelectionDialog(
    onDismiss: () -> Unit,
    onSelectExportScope: (BackupScope) -> Unit,
    onSelectImport: (() -> Unit)? = null
) {
    ComposeDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("backup_scope_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (onSelectImport != null) "Backup & Restore" else "Choose Backup Scope",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Select what to export as a portable JSON file",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                BackupScopeOptionCard(
                    icon = Icons.Outlined.AllInclusive,
                    title = BackupScope.ALL.title,
                    subtitle = BackupScope.ALL.subtitle,
                    highlighted = true,
                    testTag = "backup_scope_all_btn",
                    onClick = { onSelectExportScope(BackupScope.ALL) }
                )

                BackupScopeOptionCard(
                    icon = Icons.Outlined.RuleFolder,
                    title = BackupScope.RULES_AND_SCHEDULES.title,
                    subtitle = BackupScope.RULES_AND_SCHEDULES.subtitle,
                    highlighted = false,
                    testTag = "backup_scope_rules_btn",
                    onClick = { onSelectExportScope(BackupScope.RULES_AND_SCHEDULES) }
                )

                BackupScopeOptionCard(
                    icon = Icons.Outlined.BarChart,
                    title = BackupScope.STATS_ONLY.title,
                    subtitle = BackupScope.STATS_ONLY.subtitle,
                    highlighted = false,
                    testTag = "backup_scope_stats_btn",
                    onClick = { onSelectExportScope(BackupScope.STATS_ONLY) }
                )

                Text(
                    text = "Security notice: Vault passphrases, account tokens, and PIN hashes are never exported.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (onSelectImport != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    OutlinedButton(
                        onClick = onSelectImport,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("backup_scope_import_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Upload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Import / Restore Backup (.json / .zip)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupScopeOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (highlighted) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highlighted) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Displays the unified [BackupScopeSelectionDialog] from any AppCompatActivity / Fragment host.
 */
fun showUnifiedBackupDialog(
    activity: ComponentActivity,
    includeImportOption: Boolean = true,
    onSelectExportScope: (BackupScope) -> Unit,
    onSelectImport: (() -> Unit)? = null
) {
    val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
    dialog.window?.let { window ->
        window.decorView.setViewTreeLifecycleOwner(activity)
        window.decorView.setViewTreeViewModelStoreOwner(activity)
        window.decorView.setViewTreeSavedStateRegistryOwner(activity)
    }
    val composeView = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            AmniShieldTheme(appTheme = ThemeUtils.resolveAppTheme(activity)) {
                BackupScopeSelectionDialog(
                    onDismiss = { dialog.dismiss() },
                    onSelectExportScope = { scope ->
                        dialog.dismiss()
                        onSelectExportScope(scope)
                    },
                    onSelectImport = if (includeImportOption && onSelectImport != null) {
                        {
                            dialog.dismiss()
                            onSelectImport()
                        }
                    } else null
                )
            }
        }
    }
    dialog.setContentView(composeView)
    dialog.show()
}
