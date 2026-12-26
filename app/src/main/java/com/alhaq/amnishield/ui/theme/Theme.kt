package com.alhaq.amnishield.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.alhaq.amnishield.ui.state.AppTheme

// 1. EMERALD CALM (Pearl Teal & Sage Option - Global Default)
private val EmeraldColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldPrimaryContainer,
    onPrimaryContainer = EmeraldOnPrimaryContainer,
    secondary = EmeraldSecondary,
    onSecondary = EmeraldOnSecondary,
    secondaryContainer = EmeraldSecondaryContainer,
    onSecondaryContainer = EmeraldOnSecondaryContainer,
    tertiary = EmeraldTertiary,
    onTertiary = EmeraldOnTertiary,
    tertiaryContainer = EmeraldTertiaryContainer,
    onTertiaryContainer = EmeraldOnTertiaryContainer,
    background = EmeraldBg,
    onBackground = EmeraldOnSurface,
    surface = EmeraldSurface,
    onSurface = EmeraldOnSurface,
    surfaceVariant = EmeraldSurfaceVariant,
    onSurfaceVariant = EmeraldTextMuted,
    surfaceContainerLowest = EmeraldSurfaceContainerLowest,
    surfaceContainerLow = EmeraldSurfaceContainerLow,
    surfaceContainer = EmeraldSurfaceContainer,
    surfaceContainerHigh = EmeraldSurfaceContainerHigh,
    surfaceContainerHighest = EmeraldSurfaceContainerHighest,
    outline = EmeraldOutline,
    outlineVariant = EmeraldOutlineVariant
)

// 1b. EMERALD DARK (Canonical Amni Dark Default)
private val EmeraldDarkColorScheme = darkColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = EmeraldDarkOnPrimary,
    primaryContainer = EmeraldDarkPrimaryContainer,
    onPrimaryContainer = EmeraldDarkOnPrimaryContainer,
    secondary = EmeraldDarkSecondary,
    onSecondary = EmeraldDarkOnSecondary,
    secondaryContainer = EmeraldDarkSecondaryContainer,
    onSecondaryContainer = EmeraldDarkOnSecondaryContainer,
    tertiary = EmeraldDarkTertiary,
    onTertiary = EmeraldDarkOnTertiary,
    tertiaryContainer = EmeraldDarkTertiaryContainer,
    onTertiaryContainer = EmeraldDarkOnTertiaryContainer,
    error = EmeraldDarkError,
    onError = EmeraldDarkOnError,
    errorContainer = EmeraldDarkErrorContainer,
    onErrorContainer = EmeraldDarkOnErrorContainer,
    background = EmeraldDarkBg,
    onBackground = EmeraldDarkOnSurface,
    surface = EmeraldDarkSurface,
    onSurface = EmeraldDarkOnSurface,
    surfaceVariant = EmeraldDarkSurfaceVariant,
    onSurfaceVariant = EmeraldDarkTextMuted,
    surfaceContainerLowest = EmeraldDarkSurfaceContainerLowest,
    surfaceContainerLow = EmeraldDarkSurfaceContainerLow,
    surfaceContainer = EmeraldDarkSurfaceContainer,
    surfaceContainerHigh = EmeraldDarkSurfaceContainerHigh,
    surfaceContainerHighest = EmeraldDarkSurfaceContainerHighest,
    outline = EmeraldDarkOutline,
    outlineVariant = EmeraldDarkOutlineVariant
)

// 2. SUNSET GLOW (Warm Sand & Terracotta Option)
private val SunsetColorScheme = lightColorScheme(
    primary = SunsetPrimary,
    onPrimary = SunsetOnPrimary,
    primaryContainer = SunsetPrimaryContainer,
    onPrimaryContainer = SunsetOnPrimaryContainer,
    secondary = SunsetSecondary,
    onSecondary = SunsetOnSecondary,
    secondaryContainer = SunsetSecondaryContainer,
    onSecondaryContainer = SunsetOnSecondaryContainer,
    tertiary = SunsetTertiary,
    onTertiary = SunsetOnTertiary,
    tertiaryContainer = SunsetTertiaryContainer,
    onTertiaryContainer = SunsetOnTertiaryContainer,
    background = SunsetBg,
    onBackground = SunsetOnSurface,
    surface = SunsetSurface,
    onSurface = SunsetOnSurface,
    surfaceVariant = SunsetSurfaceVariant,
    onSurfaceVariant = SunsetTextMuted,
    surfaceContainerLowest = SunsetSurfaceContainerLowest,
    surfaceContainerLow = SunsetSurfaceContainerLow,
    surfaceContainer = SunsetSurfaceContainer,
    surfaceContainerHigh = SunsetSurfaceContainerHigh,
    surfaceContainerHighest = SunsetSurfaceContainerHighest,
    outline = SunsetOutline,
    outlineVariant = SunsetOutlineVariant
)

// 3. COSMIC NIGHT (Deep Violet Tech Option - High Contrast Dark Mode)
private val CosmicColorScheme = darkColorScheme(
    primary = CosmicPrimary,
    onPrimary = CosmicOnPrimary,
    primaryContainer = CosmicPrimaryContainer,
    onPrimaryContainer = CosmicOnPrimaryContainer,
    secondary = CosmicSecondary,
    onSecondary = CosmicOnSecondary,
    secondaryContainer = CosmicSecondaryContainer,
    onSecondaryContainer = CosmicOnSecondaryContainer,
    tertiary = CosmicTertiary,
    onTertiary = CosmicOnTertiary,
    tertiaryContainer = CosmicTertiaryContainer,
    onTertiaryContainer = CosmicOnTertiaryContainer,
    error = CosmicError,
    onError = CosmicOnError,
    errorContainer = CosmicErrorContainer,
    onErrorContainer = CosmicOnErrorContainer,
    background = CosmicBg,
    onBackground = CosmicOnSurface,
    surface = CosmicSurface,
    onSurface = CosmicOnSurface,
    surfaceVariant = CosmicSurfaceVariant,
    onSurfaceVariant = CosmicTextMuted,
    surfaceContainerLowest = CosmicSurfaceContainerLowest,
    surfaceContainerLow = CosmicSurfaceContainerLow,
    surfaceContainer = CosmicSurfaceContainer,
    surfaceContainerHigh = CosmicSurfaceContainerHigh,
    surfaceContainerHighest = CosmicSurfaceContainerHighest,
    outline = CosmicOutline,
    outlineVariant = CosmicOutlineVariant
)

// 4. FOUNDER OBSIDIAN GOLD (Prestige Dark Theme - Founder Early Adopters)
private val FounderColorScheme = darkColorScheme(
    primary = FounderPrimary,
    onPrimary = FounderOnPrimary,
    primaryContainer = FounderPrimaryContainer,
    onPrimaryContainer = FounderOnPrimaryContainer,
    secondary = FounderSecondary,
    onSecondary = FounderOnSecondary,
    secondaryContainer = FounderSecondaryContainer,
    onSecondaryContainer = FounderOnSecondaryContainer,
    tertiary = FounderTertiary,
    onTertiary = FounderOnTertiary,
    tertiaryContainer = FounderTertiaryContainer,
    onTertiaryContainer = FounderOnTertiaryContainer,
    error = FounderError,
    onError = FounderOnError,
    errorContainer = FounderErrorContainer,
    onErrorContainer = FounderOnErrorContainer,
    background = FounderBg,
    onBackground = FounderOnSurface,
    surface = FounderSurface,
    onSurface = FounderOnSurface,
    surfaceVariant = FounderSurfaceVariant,
    onSurfaceVariant = FounderTextMuted,
    surfaceContainerLowest = FounderSurfaceContainerLowest,
    surfaceContainerLow = FounderSurfaceContainerLow,
    surfaceContainer = FounderSurfaceContainer,
    surfaceContainerHigh = FounderSurfaceContainerHigh,
    surfaceContainerHighest = FounderSurfaceContainerHighest,
    outline = FounderOutline,
    outlineVariant = FounderOutlineVariant
)

@Composable
fun AmniShieldTheme(
    appTheme: AppTheme = AppTheme.SYSTEM_DEFAULT,
    content: @Composable () -> Unit
) {
    val isSystemDark = isSystemInDarkTheme()
    val effectiveTheme = when (appTheme) {
        AppTheme.SYSTEM_DEFAULT -> if (isSystemDark) AppTheme.EMERALD_DARK else AppTheme.EMERALD_CALM
        else -> appTheme
    }

    val colorScheme = when (effectiveTheme) {
        AppTheme.EMERALD_CALM -> EmeraldColorScheme
        AppTheme.EMERALD_DARK -> EmeraldDarkColorScheme
        AppTheme.SUNSET_GLOW -> SunsetColorScheme
        AppTheme.COSMIC_NIGHT -> CosmicColorScheme
        AppTheme.FOUNDER_OBSIDIAN -> FounderColorScheme
        AppTheme.SYSTEM_DEFAULT -> if (isSystemDark) EmeraldDarkColorScheme else EmeraldColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                val isDarkTheme = effectiveTheme == AppTheme.EMERALD_DARK ||
                    effectiveTheme == AppTheme.COSMIC_NIGHT ||
                    effectiveTheme == AppTheme.FOUNDER_OBSIDIAN
                insetsController.isAppearanceLightStatusBars = !isDarkTheme
                insetsController.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

