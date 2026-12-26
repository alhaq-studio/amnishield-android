package com.alhaq.amnishield.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Primary top-level 4-tab destinations for AmniShield's single Compose navigation shell.
 */
enum class TopLevelDestination(
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val label: String,
    val contentDescription: String = label,
    val requiresBypassPin: Boolean = false
) {
    STATS(
        route = AppRoutes.STATS,
        selectedIcon = Icons.Filled.BarChart,
        unselectedIcon = Icons.Outlined.BarChart,
        label = "Insights"
    ),
    BLOCKS(
        route = AppRoutes.BLOCKS,
        selectedIcon = Icons.Filled.Shield,
        unselectedIcon = Icons.Outlined.Shield,
        label = "Shield"
    ),
    FOCUS(
        route = AppRoutes.FOCUS,
        selectedIcon = Icons.Filled.Timer,
        unselectedIcon = Icons.Outlined.Timer,
        label = "Focus"
    ),
    SETTINGS(
        route = AppRoutes.SETTINGS,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        label = "Settings",
        requiresBypassPin = true
    )
}

/**
 * Top-level and pushed sub-screen routes throughout the single Compose shell.
 */
object AppRoutes {
    const val STATS = "stats"
    const val BLOCKS = "blocks"
    const val FOCUS = "focus"
    const val SETTINGS = "settings"

    // Pushed sub-screens & managers
    const val PROFILE = "profile"
    const val CREATE_FOCUS_RULE = "create_focus_rule"
    const val FOCUS_CONFIG = "focus_config"
    const val REELS_METRICS = "reels_metrics"
    const val WEEKLY_REPORT = "weekly_report"
    const val DETAILED_USAGE = "detailed_usage"
    const val APP_BREAKDOWN = "app_breakdown/{packageName}"
    const val DIAGNOSTICS = "diagnostics"
    const val NOTIFICATIONS = "notifications"
    const val REMINDERS = "reminders"
    const val JOURNEY = "journey"
    const val ONBOARDING_PERMISSIONS = "onboarding_permissions"
    const val SETUP_MODE = "setup_mode"
    const val ACCESSIBILITY_GUIDE = "accessibility_guide"

    fun appBreakdown(packageName: String): String = "app_breakdown/$packageName"
}
