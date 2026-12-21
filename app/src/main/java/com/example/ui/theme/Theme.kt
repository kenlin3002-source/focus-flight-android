package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

@Composable
fun FocusFlightTheme(
    themeId: LiquidThemeId = LiquidThemeId.HORIZON,
    appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearanceMode) {
        AppearanceMode.DARK -> true
        AppearanceMode.LIGHT -> false
        AppearanceMode.SYSTEM -> systemDark
    }
    val palette = remember(themeId, isDark) { LiquidPalettes.of(themeId, isDark) }
    val colorScheme = remember(palette) {
        if (palette.isDark) {
            darkColorScheme(
                primary = palette.accent,
                onPrimary = palette.accentOnFill,
                primaryContainer = palette.accentSoft,
                onPrimaryContainer = palette.textPrimary,
                secondary = palette.accentSecondary,
                onSecondary = palette.accentOnFill,
                secondaryContainer = palette.glassElevated,
                onSecondaryContainer = palette.textPrimary,
                tertiary = palette.semanticAmber,
                onTertiary = palette.accentOnFill,
                background = palette.bgTop,
                onBackground = palette.textPrimary,
                surface = palette.sheetBg,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.glassElevated,
                onSurfaceVariant = palette.textSecondary,
                outline = palette.glassBorder,
                outlineVariant = palette.divider,
                error = palette.semanticRed,
                onError = palette.accentOnFill
            )
        } else {
            lightColorScheme(
                primary = palette.accent,
                onPrimary = palette.accentOnFill,
                primaryContainer = palette.accentSoft,
                onPrimaryContainer = palette.textPrimary,
                secondary = palette.accentSecondary,
                onSecondary = palette.accentOnFill,
                secondaryContainer = palette.glassElevated,
                onSecondaryContainer = palette.textPrimary,
                tertiary = palette.semanticAmber,
                onTertiary = palette.accentOnFill,
                background = palette.bgTop,
                onBackground = palette.textPrimary,
                surface = palette.sheetBg,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.glassElevated,
                onSurfaceVariant = palette.textSecondary,
                outline = palette.glassBorder,
                outlineVariant = palette.divider,
                error = palette.semanticRed,
                onError = palette.accentOnFill
            )
        }
    }

    CompositionLocalProvider(LocalLiquidPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FocusTypography,
            content = content
        )
    }
}
