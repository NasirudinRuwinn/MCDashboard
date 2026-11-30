package com.nsr.evdashboard.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Active [ThemeConfig] for dashboard components (Requirement 10.1). Defaults to
 * [ThemePalettes.Default] so previews and tests work without [DashboardTheme].
 *
 * Static local: a theme change recomposes the whole tree once, which is cheaper than tracking
 * reads in every component for a value that changes rarely.
 */
val LocalThemeConfig = staticCompositionLocalOf { ThemePalettes.Default }

/**
 * Applies [config] to all content: provides [LocalThemeConfig] and a Material 3 [ColorScheme]
 * derived from it so stock Material components (Settings_Screen, dialogs) match the theme.
 *
 * Pass `ThemeManager.themeConfig` collected as state; a new value re-themes every screen without
 * restarting the app (Requirement 10.5).
 */
@Composable
fun DashboardTheme(
    config: ThemeConfig,
    content: @Composable () -> Unit,
) {
    val colorScheme = remember(config) { config.toColorScheme() }
    CompositionLocalProvider(LocalThemeConfig provides config) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}

/** Maps a [ThemeConfig] to a Material 3 [ColorScheme] (dark for Night, light for Day). */
fun ThemeConfig.toColorScheme(): ColorScheme =
    if (isDark) {
        darkColorScheme(
            primary = accentPrimary,
            onPrimary = background,
            secondary = accentSecondary,
            onSecondary = background,
            tertiary = accentGradient.lastOrNull() ?: accentSecondary,
            onTertiary = background,
            background = background,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = textSecondary,
            outline = textSecondary,
            error = warning,
            onError = background,
        )
    } else {
        lightColorScheme(
            primary = accentPrimary,
            onPrimary = background,
            secondary = accentSecondary,
            onSecondary = background,
            tertiary = accentGradient.lastOrNull() ?: accentSecondary,
            onTertiary = background,
            background = background,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = textSecondary,
            outline = textSecondary,
            error = warning,
            onError = background,
        )
    }
