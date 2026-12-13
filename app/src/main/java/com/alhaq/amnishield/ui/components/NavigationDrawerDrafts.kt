package com.alhaq.amnishield.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolunteerActivism
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.ui.state.AppTheme
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import kotlinx.coroutines.launch

/**
 * Shared UI model for the burger-toggled Compose navigation drawer drafts.
 */
data class DrawerDraftUiState(
    val userName: String = "Habib Al-Haq",
    val userEmail: String = "habib@amnishield.com",
    val isSignedIn: Boolean = true,
    val isPremium: Boolean = true,
    val isFounder: Boolean = false,
    val isProtectionActive: Boolean = true,
    val activeShieldsCount: Int = 4,
    val isCloudConnected: Boolean = true,
    val isVaultUnlocked: Boolean = true,
    val syncedDevicesLabel: String = "2 / 10 Devices",
    val activeRulesCount: Int = 14,
    val selectedItemId: String = "blocks",
    val appVersion: String = "0.4.1"
)

data class DrawerNavEntry(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val badge: String? = null
)

object DrawerDraftCatalog {
    const val ID_BLOCKS = "blocks"
    const val ID_PROFILE = "profile"
    const val ID_SUPPORTER_PASS = "premium"
    const val ID_ADVANCED = "advanced"
    const val ID_ROADMAP = "roadmap"
    const val ID_SUPPORT = "donate"
    const val ID_SETTINGS = "settings"
    const val ID_WEBSITE = "website"
    const val ID_GITHUB = "github"
    const val ID_STAR = "star_github"
    const val ID_FEEDBACK = "feedback"
    const val ID_OTHER_PROJECTS = "other_projects"
    const val ID_SIGN_OUT = "sign_out"

    val accountEntries = listOf(
        DrawerNavEntry(ID_PROFILE, "Profile & Cloud Sync", Icons.Outlined.Person),
        DrawerNavEntry(ID_SUPPORTER_PASS, "Supporter Pass", Icons.Outlined.WorkspacePremium, badge = "Pro")
    )

    val protectionEntries = listOf(
        DrawerNavEntry(ID_BLOCKS, "Blocks & Shields", Icons.Outlined.Shield),
        DrawerNavEntry(ID_ADVANCED, "Advanced Protections", Icons.Outlined.Tune),
        DrawerNavEntry(ID_ROADMAP, "Roadmap", Icons.Outlined.TaskAlt),
        DrawerNavEntry(ID_SUPPORT, "Support Hub", Icons.Outlined.VolunteerActivism),
        DrawerNavEntry(ID_SETTINGS, "Settings", Icons.Outlined.Settings)
    )

    val communityEntries = listOf(
        DrawerNavEntry(ID_WEBSITE, "Website", Icons.Outlined.Public),
        DrawerNavEntry(ID_GITHUB, "GitHub", Icons.Outlined.Code),
        DrawerNavEntry(ID_STAR, "Star on GitHub", Icons.Outlined.StarOutline),
        DrawerNavEntry(ID_FEEDBACK, "Send Feedback", Icons.Outlined.Feedback),
        DrawerNavEntry(ID_OTHER_PROJECTS, "Other Projects", Icons.Outlined.Apps)
    )
}

private fun initialsFor(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "AS"
        parts.size == 1 -> parts.first().take(2).uppercase()
        else -> "${parts.first().first()}${parts.last().first()}".uppercase()
    }
}

@Composable
private fun MonogramAvatar(
    name: String,
    sizeDp: Int = 44,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initialsFor(name),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = contentColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmniShieldDrawerBackdropScaffold(
    draftBadge: String,
    isProtectionActive: Boolean,
    onOpenDrawer: () -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = "Open navigation menu"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "AmniShield",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = draftBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    Surface(
                        shape = CircleShape,
                        color = if (isProtectionActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isProtectionActive) "Active" else "Paused",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Always-On Shields",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Accessibility node guard, website domain filter, and keyword shield are running.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Blocked Today",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "14 active rules enforcing focus",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    label: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = CircleShape,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Draft A: Calm Sanctuary — Material 3 Editorial Sheet.
 * Airy navigation capsules, monochrome status pills, generous spacing, pinned footer.
 */
@Composable
fun CalmSanctuaryDrawer(
    uiState: DrawerDraftUiState,
    initialDrawerValue: DrawerValue = DrawerValue.Open,
    onSelectDestination: (String) -> Unit = {},
    onSignOutClick: () -> Unit = {}
) {
    val drawerState = rememberDrawerState(initialValue = initialDrawerValue)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.width(308.dp)
            ) {
                Column(modifier = Modifier.fillMaxHeight()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MonogramAvatar(name = uiState.userName, sizeDp = 46)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = uiState.userName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = uiState.userEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                label = if (uiState.isProtectionActive) "Protection On" else "Paused",
                                icon = Icons.Rounded.Shield,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            StatusPill(
                                label = if (uiState.isCloudConnected) "E2EE Sync" else "Offline",
                                icon = if (uiState.isCloudConnected) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp)
                    ) {
                        DrawerSectionLabel("Account & Sync")
                        DrawerDraftCatalog.accountEntries.forEach { entry ->
                            EditorialDrawerItem(
                                entry = entry,
                                selected = uiState.selectedItemId == entry.id,
                                onClick = {
                                    onSelectDestination(entry.id)
                                    scope.launch { drawerState.close() }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        DrawerSectionLabel("Protection & Tools")
                        DrawerDraftCatalog.protectionEntries.forEach { entry ->
                            EditorialDrawerItem(
                                entry = entry,
                                selected = uiState.selectedItemId == entry.id,
                                onClick = {
                                    onSelectDestination(entry.id)
                                    scope.launch { drawerState.close() }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        DrawerSectionLabel("Community")
                        DrawerDraftCatalog.communityEntries.forEach { entry ->
                            EditorialDrawerItem(
                                entry = entry,
                                selected = uiState.selectedItemId == entry.id,
                                onClick = {
                                    onSelectDestination(entry.id)
                                    scope.launch { drawerState.close() }
                                }
                            )
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "AmniShield v${uiState.appVersion}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (uiState.isSignedIn) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        onSignOutClick()
                                        scope.launch { drawerState.close() }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                                        contentDescription = "Sign out",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Sign Out",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        AmniShieldDrawerBackdropScaffold(
            draftBadge = "Draft A · Calm Sanctuary",
            isProtectionActive = uiState.isProtectionActive,
            onOpenDrawer = { scope.launch { drawerState.open() } }
        )
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
    )
}

@Composable
private fun EditorialDrawerItem(
    entry: DrawerNavEntry,
    selected: Boolean,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        label = {
            Text(
                text = entry.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        selected = selected,
        onClick = onClick,
        icon = {
            Icon(
                imageVector = entry.icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
        },
        badge = entry.badge?.let { badgeLabel ->
            {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        },
        shape = RoundedCornerShape(50),
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
            unselectedContainerColor = Color.Transparent,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 1.dp)
            .height(44.dp)
    )
}

/**
 * Production Floating Card Drawer Sheet styled strictly with AmniShield's
 * Material 3 calm tonal surfaces (`surface` / `surfaceContainerLow` / `surfaceContainer`),
 * `16.dp`–`24.dp` rounded corners, zero drop-shadow, hairline `outlineVariant` borders,
 * squircle icon badges, and dynamic theme palette (`Emerald Calm`, `Sunset Glow`,
 * `Cosmic Night`, `Founder Obsidian`).
 */
@Composable
fun AmniShieldFloatingDrawerSheet(
    uiState: DrawerDraftUiState,
    onSelectDestination: (String) -> Unit,
    onAuthActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, surfaceBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            // Hero identity & active shields card (matches BlocksScreen / ProfileScreen style)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, surfaceBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onSelectDestination(DrawerDraftCatalog.ID_PROFILE) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        if (uiState.isSignedIn) {
                            Text(
                                text = initialsFor(uiState.userName),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = uiState.userName.ifBlank { "Guest User" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (uiState.isPremium || uiState.isFounder) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                            ) {
                                Text(
                                    text = when {
                                        uiState.isFounder -> "Founder"
                                        uiState.isPremium -> "Pro"
                                        else -> "Free"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (uiState.isPremium || uiState.isFounder) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        val syncStatus = when {
                            uiState.isVaultUnlocked -> "Vault Ready"
                            uiState.isCloudConnected -> "Cloud Sync"
                            else -> "Local Mode"
                        }
                        Text(
                            text = "${uiState.activeShieldsCount} Active Shields · $syncStatus",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.isProtectionActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2x2 Quick Action Bento Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile(
                        title = "Profile",
                        subtitle = if (uiState.isSignedIn) "Account" else "Sign In",
                        icon = Icons.Outlined.Person,
                        selected = uiState.selectedItemId == DrawerDraftCatalog.ID_PROFILE,
                        onClick = { onSelectDestination(DrawerDraftCatalog.ID_PROFILE) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickTile(
                        title = "Supporter",
                        subtitle = when {
                            uiState.isFounder -> "Founder"
                            uiState.isPremium -> "Pro Active"
                            else -> "Upgrade"
                        },
                        icon = Icons.Outlined.WorkspacePremium,
                        selected = uiState.selectedItemId == DrawerDraftCatalog.ID_SUPPORTER_PASS,
                        onClick = { onSelectDestination(DrawerDraftCatalog.ID_SUPPORTER_PASS) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile(
                        title = "Advanced",
                        subtitle = "All Guards",
                        icon = Icons.Outlined.Tune,
                        selected = uiState.selectedItemId == DrawerDraftCatalog.ID_ADVANCED,
                        onClick = { onSelectDestination(DrawerDraftCatalog.ID_ADVANCED) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickTile(
                        title = "Settings",
                        subtitle = "Lock & App",
                        icon = Icons.Outlined.Settings,
                        selected = uiState.selectedItemId == DrawerDraftCatalog.ID_SETTINGS,
                        onClick = { onSelectDestination(DrawerDraftCatalog.ID_SETTINGS) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Workspace",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                val secondaryItems = listOf(
                    DrawerNavEntry(DrawerDraftCatalog.ID_BLOCKS, "Blocks & Shields", Icons.Outlined.Shield),
                    DrawerNavEntry(DrawerDraftCatalog.ID_ROADMAP, "Product Roadmap", Icons.Outlined.TaskAlt),
                    DrawerNavEntry(DrawerDraftCatalog.ID_SUPPORT, "Support Hub & Donate", Icons.Outlined.VolunteerActivism)
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, surfaceBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        secondaryItems.forEachIndexed { idx, entry ->
                            val selected = uiState.selectedItemId == entry.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.secondaryContainer
                                        else Color.Transparent
                                    )
                                    .clickable { onSelectDestination(entry.id) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceContainer
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = entry.icon,
                                        contentDescription = null,
                                        tint = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (idx < secondaryItems.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Community 5-icon dock
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    val dockItems = listOf(
                        Triple(DrawerDraftCatalog.ID_WEBSITE, "Web", Icons.Outlined.Public),
                        Triple(DrawerDraftCatalog.ID_GITHUB, "Code", Icons.Outlined.Code),
                        Triple(DrawerDraftCatalog.ID_STAR, "Star", Icons.Outlined.StarOutline),
                        Triple(DrawerDraftCatalog.ID_FEEDBACK, "Share", Icons.Outlined.Feedback),
                        Triple(DrawerDraftCatalog.ID_OTHER_PROJECTS, "Apps", Icons.Outlined.Apps)
                    )
                    dockItems.forEach { (id, label, icon) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectDestination(id) }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "v${uiState.appVersion} · Zero-Knowledge",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (uiState.isSignedIn) {
                    FilledTonalButton(
                        onClick = onAuthActionClick,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Sign Out",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Text(
                        text = "On-Device",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * Draft B: Floating Card — Detached floating pill sidebar styled with AmniShield's theme.
 */
@Composable
fun FloatingCardDrawer(
    uiState: DrawerDraftUiState,
    initialDrawerValue: DrawerValue = DrawerValue.Open,
    onSelectDestination: (String) -> Unit = {},
    onSignOutClick: () -> Unit = {}
) {
    val drawerState = rememberDrawerState(initialValue = initialDrawerValue)
    val scope = rememberCoroutineScope()

    val triggerNav: (String) -> Unit = { id ->
        onSelectDestination(id)
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerShape = RoundedCornerShape(0.dp),
                drawerContainerColor = Color.Transparent,
                drawerTonalElevation = 0.dp,
                modifier = Modifier
                    .width(316.dp)
                    .padding(start = 12.dp, top = 16.dp, bottom = 16.dp)
            ) {
                AmniShieldFloatingDrawerSheet(
                    uiState = uiState,
                    onSelectDestination = triggerNav,
                    onAuthActionClick = {
                        onSignOutClick()
                        scope.launch { drawerState.close() }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    ) {
        AmniShieldDrawerBackdropScaffold(
            draftBadge = "Draft B · Floating Card",
            isProtectionActive = uiState.isProtectionActive,
            onOpenDrawer = { scope.launch { drawerState.open() } }
        )
    }
}

@Composable
private fun QuickTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            }
        ),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Draft C: Command Bento — Modular Telemetry & Utility Cards.
 * Structured bento cards surfacing rules/devices/vault state, Supporter CTA, and link chips.
 */
@Composable
fun CommandBentoDrawer(
    uiState: DrawerDraftUiState,
    initialDrawerValue: DrawerValue = DrawerValue.Open,
    onSelectDestination: (String) -> Unit = {},
    onSignOutClick: () -> Unit = {}
) {
    val drawerState = rememberDrawerState(initialValue = initialDrawerValue)
    val scope = rememberCoroutineScope()

    val triggerNav: (String) -> Unit = { id ->
        onSelectDestination(id)
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.width(316.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Telemetry & Account Bento Card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MonogramAvatar(name = uiState.userName, sizeDp = 40)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = uiState.userName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = uiState.userEmail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BentoMetricChip(
                                    label = "Rules",
                                    value = "${uiState.activeRulesCount}",
                                    modifier = Modifier.weight(1f)
                                )
                                BentoMetricChip(
                                    label = "Devices",
                                    value = uiState.syncedDevicesLabel.substringBefore(" Device"),
                                    modifier = Modifier.weight(1f)
                                )
                                BentoMetricChip(
                                    label = "Vault",
                                    value = if (uiState.isVaultUnlocked) "Ready" else "Locked",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Supporter Pass Callout Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { triggerNav(DrawerDraftCatalog.ID_SUPPORTER_PASS) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WorkspacePremium,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (uiState.isPremium) "Supporter Pass Active" else "Unlock Supporter Pass",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = if (uiState.isPremium) "10-Device E2EE Sync Enabled" else "Sync up to 10 devices with E2EE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Workspace Modular Card
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(6.dp)) {
                                val workspaceEntries = listOf(
                                    DrawerNavEntry(DrawerDraftCatalog.ID_BLOCKS, "Blocks & Shields", Icons.Outlined.Shield),
                                    DrawerNavEntry(DrawerDraftCatalog.ID_PROFILE, "Profile & Sync Hub", Icons.Outlined.Person),
                                    DrawerNavEntry(DrawerDraftCatalog.ID_ADVANCED, "Advanced Protections", Icons.Outlined.Tune),
                                    DrawerNavEntry(DrawerDraftCatalog.ID_SETTINGS, "Settings & PIN Lock", Icons.Outlined.Lock),
                                    DrawerNavEntry(DrawerDraftCatalog.ID_ROADMAP, "Roadmap", Icons.Outlined.TaskAlt),
                                    DrawerNavEntry(DrawerDraftCatalog.ID_SUPPORT, "Support Hub", Icons.Outlined.VolunteerActivism)
                                )
                                workspaceEntries.forEachIndexed { idx, entry ->
                                    val selected = uiState.selectedItemId == entry.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                                else Color.Transparent
                                            )
                                            .clickable { triggerNav(entry.id) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = entry.icon,
                                            contentDescription = null,
                                            tint = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Text(
                                            text = entry.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (idx < workspaceEntries.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Open Source & Links 2-Column Pill Chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "OPEN SOURCE & LINKS",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LinkPillChip("Website", Icons.Outlined.Public, Modifier.weight(1f)) {
                                    triggerNav(DrawerDraftCatalog.ID_WEBSITE)
                                }
                                LinkPillChip("GitHub", Icons.Outlined.Code, Modifier.weight(1f)) {
                                    triggerNav(DrawerDraftCatalog.ID_GITHUB)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LinkPillChip("Star Repo", Icons.Outlined.StarOutline, Modifier.weight(1f)) {
                                    triggerNav(DrawerDraftCatalog.ID_STAR)
                                }
                                LinkPillChip("Feedback", Icons.Outlined.Feedback, Modifier.weight(1f)) {
                                    triggerNav(DrawerDraftCatalog.ID_FEEDBACK)
                                }
                            }
                            LinkPillChip("Other Al-Haq Apps", Icons.Outlined.Apps, Modifier.fillMaxWidth()) {
                                triggerNav(DrawerDraftCatalog.ID_OTHER_PROJECTS)
                            }
                        }
                    }

                    // Bottom utility strip
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "AmniShield v${uiState.appVersion}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (uiState.isSignedIn) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onSignOutClick()
                                            scope.launch { drawerState.close() }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                                        contentDescription = "Sign out",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Sign Out",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        AmniShieldDrawerBackdropScaffold(
            draftBadge = "Draft C · Command Bento",
            isProtectionActive = uiState.isProtectionActive,
            onOpenDrawer = { scope.launch { drawerState.open() } }
        )
    }
}

@Composable
private fun BentoMetricChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LinkPillChip(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Previews (Light: Emerald Calm & Dark: Cosmic Night)
// ---------------------------------------------------------------------------

@Preview(name = "Light - Emerald Calm", widthDp = 412, heightDp = 915, showBackground = true)
@Preview(
    name = "Dark - Cosmic Night",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun DraftA_CalmSanctuaryDrawerPreview() {
    AmniShieldTheme(appTheme = AppTheme.SYSTEM_DEFAULT) {
        CalmSanctuaryDrawer(uiState = DrawerDraftUiState())
    }
}

@Preview(name = "Emerald Calm", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun DraftB_EmeraldCalmPreview() {
    AmniShieldTheme(appTheme = AppTheme.EMERALD_CALM) {
        FloatingCardDrawer(uiState = DrawerDraftUiState())
    }
}

@Preview(name = "Sunset Glow", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
fun DraftB_SunsetGlowPreview() {
    AmniShieldTheme(appTheme = AppTheme.SUNSET_GLOW) {
        FloatingCardDrawer(uiState = DrawerDraftUiState())
    }
}

@Preview(
    name = "Cosmic Night",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun DraftB_CosmicNightPreview() {
    AmniShieldTheme(appTheme = AppTheme.COSMIC_NIGHT) {
        FloatingCardDrawer(uiState = DrawerDraftUiState())
    }
}

@Preview(
    name = "Founder Obsidian",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun DraftB_FounderObsidianPreview() {
    AmniShieldTheme(appTheme = AppTheme.FOUNDER_OBSIDIAN) {
        FloatingCardDrawer(uiState = DrawerDraftUiState(isFounder = true))
    }
}

@Preview(name = "Light - Emerald Calm", widthDp = 412, heightDp = 915, showBackground = true)
@Preview(
    name = "Dark - Cosmic Night",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun DraftB_FloatingCardDrawerPreview() {
    AmniShieldTheme(appTheme = AppTheme.SYSTEM_DEFAULT) {
        FloatingCardDrawer(uiState = DrawerDraftUiState())
    }
}

@Preview(name = "Light - Emerald Calm", widthDp = 412, heightDp = 915, showBackground = true)
@Preview(
    name = "Dark - Cosmic Night",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
fun DraftC_CommandBentoDrawerPreview() {
    AmniShieldTheme(appTheme = AppTheme.SYSTEM_DEFAULT) {
        CommandBentoDrawer(uiState = DrawerDraftUiState())
    }
}
