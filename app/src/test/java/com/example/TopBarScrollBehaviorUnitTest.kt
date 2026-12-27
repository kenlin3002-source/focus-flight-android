package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopBarScrollBehaviorUnitTest {

    @Test
    fun offsetClampsBetweenNegativeHeightAndZero() {
        val height = 120f
        assertEquals(-40f, computeNextTopBarOffsetPx(0f, -40f, height), 0.001f)
        assertEquals(-120f, computeNextTopBarOffsetPx(-40f, -200f, height), 0.001f)
        assertEquals(-70f, computeNextTopBarOffsetPx(-120f, 50f, height), 0.001f)
        assertEquals(0f, computeNextTopBarOffsetPx(-70f, 200f, height), 0.001f)
        assertEquals(0f, computeNextTopBarOffsetPx(-10f, -10f, 0f), 0.001f)
    }

    @Test
    fun collapseAlphaFadesSmoothlyToZeroBeforeFullCollapse() {
        val height = 100f
        assertEquals(1f, computeTopBarCollapseAlpha(0f, height), 0.001f)
        assertTrue(computeTopBarCollapseAlpha(-50f, height) in 0.35f..0.5f)
        assertEquals(0f, computeTopBarCollapseAlpha(-90f, height), 0.001f)
        assertEquals(0f, computeTopBarCollapseAlpha(-100f, height), 0.001f)
        assertEquals(1f, computeTopBarCollapseAlpha(-50f, 0f), 0.001f)
    }

    @Test
    fun topBarDisablesInteractionOnceMostlyCollapsed() {
        val height = 100f
        assertTrue(isTopBarInteractive(0f, height))
        assertTrue(isTopBarInteractive(-50f, height))
        assertTrue(isTopBarInteractive(-84f, height))
        assertFalse(isTopBarInteractive(-85f, height))
        assertFalse(isTopBarInteractive(-100f, height))
        assertTrue(isTopBarInteractive(-100f, 0f))
    }
}
