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

    @Test
    fun pinnedTopBarStaysHiddenWhenScrollingUpMidPageAndRevealsOnlyNearTop() {
        val height = 100f
        // Scroll down 500px -> header fully hidden
        var scroll = computeNextContentScrollPx(0f, consumedDeltaY = -500f, availableDeltaY = 0f)
        assertEquals(500f, scroll, 0.001f)
        assertEquals(-100f, computePinnedTopBarOffsetPx(scroll, height), 0.001f)

        // Scroll back up 250px (still 250px below top) -> header MUST remain fully hidden
        scroll = computeNextContentScrollPx(scroll, consumedDeltaY = 250f, availableDeltaY = 0f)
        assertEquals(250f, scroll, 0.001f)
        assertEquals(-100f, computePinnedTopBarOffsetPx(scroll, height), 0.001f)

        // Scroll back up another 210px (40px from top) -> header reveals smoothly
        scroll = computeNextContentScrollPx(scroll, consumedDeltaY = 210f, availableDeltaY = 0f)
        assertEquals(40f, scroll, 0.001f)
        assertEquals(-40f, computePinnedTopBarOffsetPx(scroll, height), 0.001f)

        // Hit top overscroll -> snaps cleanly to 0 (fully visible)
        scroll = computeNextContentScrollPx(scroll, consumedDeltaY = 10f, availableDeltaY = 15f)
        assertEquals(0f, scroll, 0.001f)
        assertEquals(0f, computePinnedTopBarOffsetPx(scroll, height), 0.001f)
    }

    @Test
    fun shouldTrackScrollWheneverSplashDismissedAndHeightMeasured() {
        assertTrue(shouldTrackTopBarScroll(showLaunchSplash = false, topBarHeightPx = 120f, consumedDeltaY = -24f, availableDeltaY = 0f))
        assertTrue(shouldTrackTopBarScroll(showLaunchSplash = false, topBarHeightPx = 120f, consumedDeltaY = 0f, availableDeltaY = 12f))
        assertFalse(shouldTrackTopBarScroll(showLaunchSplash = true, topBarHeightPx = 120f, consumedDeltaY = -24f, availableDeltaY = 0f))
        assertFalse(shouldTrackTopBarScroll(showLaunchSplash = false, topBarHeightPx = 0f, consumedDeltaY = -24f, availableDeltaY = 0f))
        assertFalse(shouldTrackTopBarScroll(showLaunchSplash = false, topBarHeightPx = 120f, consumedDeltaY = 0f, availableDeltaY = 0f))
        assertFalse(shouldTrackTopBarScroll(showLaunchSplash = false, topBarHeightPx = 120f, consumedDeltaY = 0f, availableDeltaY = -12f))
    }
}
