package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

@Composable
fun FocusFlightTheme(
    themeId: LiquidThemeId = LiquidThemeId.AURORA,
    content: @Composable () -> Unit
) {
    val palette = remember(themeId) { LiquidPalettes.of(themeId) }
    val colorScheme = remember(palette) {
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
            outlineVariant = palette.glassHighlight,
            error = palette.semanticRed,
            onError = palette.accentOnFill
        )
    }

    CompositionLocalProvider(LocalLiquidPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FocusTypography,
            content = content
        )
    }
}
