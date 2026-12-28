package com.example

import com.example.ui.theme.DsRadius
import com.example.ui.theme.DsSeats
import com.example.ui.theme.DsSpacing
import com.example.ui.theme.FocusTypography
import com.example.ui.theme.LiquidPalettes
import com.example.ui.theme.LiquidThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignSystemTokensTest {

    @Test
    fun spacingScaleStrictlyFollows4ptGrid() {
        val coreGrid = listOf(
            DsSpacing.xs,
            DsSpacing.sm,
            DsSpacing.md,
            DsSpacing.lg,
            DsSpacing.xl,
            DsSpacing.xxl,
            DsSpacing.screenGutter,
            DsSpacing.dockClearance,
            DsSpacing.cockpitClearance,
            DsSpacing.maxContentWidth,
            DsSpacing.minTouchTarget,
            DsSpacing.minChipHeight
        )
        for (dpVal in coreGrid) {
            assertEquals("Expected ${dpVal.value}dp to be a multiple of 4dp", 0f, dpVal.value % 4f, 0.0001f)
        }
        assertEquals(16f, DsSpacing.screenGutter.value, 0.0001f)
        assertEquals(104f, DsSpacing.dockClearance.value, 0.0001f)
        assertEquals(720f, DsSpacing.maxContentWidth.value, 0.0001f)
        assertEquals(48f, DsSpacing.minTouchTarget.value, 0.0001f)
        assertEquals(36f, DsSpacing.minChipHeight.value, 0.0001f)
    }

    @Test
    fun radiusScaleMatches6TierConstitution() {
        assertEquals(8f, DsRadius.xs.value, 0.0001f)
        assertEquals(12f, DsRadius.sm.value, 0.0001f)
        assertEquals(16f, DsRadius.md.value, 0.0001f)
        assertEquals(24f, DsRadius.lg.value, 0.0001f)
        assertEquals(28f, DsRadius.xl.value, 0.0001f)
        assertEquals(32f, DsRadius.sheet.value, 0.0001f)
        assertEquals(999f, DsRadius.pill.value, 0.0001f)
    }

    @Test
    fun allPalettesProvideSemanticTicketAndRadarTokens() {
        for (id in LiquidThemeId.entries) {
            for (isDark in listOf(true, false)) {
                val p = LiquidPalettes.of(id, isDark)
                assertTrue("${id.name}(dark=$isDark) ticketSurface must be opaque", p.ticketSurface.alpha > 0.9f)
                assertTrue("${id.name}(dark=$isDark) radarBadgeBg must be visible", p.radarBadgeBg.alpha > 0.7f)
            }
        }
    }

    @Test
    fun typographyEnforcesIntegerSpAndMinimumReadabilityFloor() {
        val styles = listOf(
            FocusTypography.displayLarge,
            FocusTypography.displayMedium,
            FocusTypography.headlineLarge,
            FocusTypography.headlineMedium,
            FocusTypography.headlineSmall,
            FocusTypography.titleLarge,
            FocusTypography.titleMedium,
            FocusTypography.titleSmall,
            FocusTypography.bodyLarge,
            FocusTypography.bodyMedium,
            FocusTypography.bodySmall,
            FocusTypography.labelLarge,
            FocusTypography.labelMedium,
            FocusTypography.labelSmall
        )
        for (style in styles) {
            val spVal = style.fontSize.value
            assertTrue("Font size ${spVal}sp must be >= 11sp", spVal >= 11f)
            assertEquals("Font size ${spVal}sp must be integer sp", 0f, spVal % 1f, 0.0001f)
            assertEquals("tnum", style.fontFeatureSettings)
        }
    }

    @Test
    fun canonicalSeatOrderAlwaysStartsWith31F() {
        assertEquals(listOf("31F", "01A", "04K", "12A", "24C"), DsSeats.canonicalOrder)
    }
}
