package com.example

import com.example.ui.theme.GoldenFocusCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoldenFocusCurveUnitTest {

    @Test
    fun `anchor points map accurately in both directions`() {
        val anchors = listOf(
            0.00f to 15,
            0.33f to 90,
            0.66f to 240,
            0.85f to 600,
            1.00f to 1200
        )
        for ((expectedFrac, expectedMins) in anchors) {
            assertEquals(expectedMins, GoldenFocusCurve.fractionToMinutes(expectedFrac))
            assertEquals(expectedFrac, GoldenFocusCurve.minutesToFraction(expectedMins), 1e-4f)
        }
    }

    @Test
    fun `adaptive step sizes snap properly across all four bands`() {
        assertEquals(5, GoldenFocusCurve.stepForMinutes(15f))
        assertEquals(5, GoldenFocusCurve.stepForMinutes(120f))
        assertEquals(10, GoldenFocusCurve.stepForMinutes(121f))
        assertEquals(10, GoldenFocusCurve.stepForMinutes(300f))
        assertEquals(15, GoldenFocusCurve.stepForMinutes(301f))
        assertEquals(15, GoldenFocusCurve.stepForMinutes(600f))
        assertEquals(30, GoldenFocusCurve.stepForMinutes(601f))
        assertEquals(30, GoldenFocusCurve.stepForMinutes(1200f))
    }

    @Test
    fun `all 7 preset stops round-trip exactly`() {
        val expectedLabels = listOf("30m", "1H", "2H", "4H", "8H", "12H", "20H")
        val expectedMinutes = listOf(30, 60, 120, 240, 480, 720, 1200)
        assertEquals(7, GoldenFocusCurve.presetStops.size)
        assertEquals(expectedMinutes, GoldenFocusCurve.presetStops.map { it.first })
        assertEquals(expectedLabels, GoldenFocusCurve.presetStops.map { it.second })

        for ((mins, _) in GoldenFocusCurve.presetStops) {
            val frac = GoldenFocusCurve.minutesToFraction(mins)
            assertTrue("Fraction $frac out of [0,1] for ${mins}m", frac in 0f..1f)
            assertEquals(mins, GoldenFocusCurve.fractionToMinutes(frac))
        }
    }

    @Test
    fun `curve is monotonic non-decreasing and clamps out-of-range inputs`() {
        assertEquals(15, GoldenFocusCurve.fractionToMinutes(-0.5f))
        assertEquals(1200, GoldenFocusCurve.fractionToMinutes(1.5f))
        assertEquals(0f, GoldenFocusCurve.minutesToFraction(0), 1e-5f)
        assertEquals(1f, GoldenFocusCurve.minutesToFraction(2400), 1e-5f)

        var prevMins = GoldenFocusCurve.fractionToMinutes(0f)
        for (i in 1..1000) {
            val f = i / 1000f
            val curMins = GoldenFocusCurve.fractionToMinutes(f)
            assertTrue("Curve decreased at f=$f: $prevMins -> $curMins", curMins >= prevMins)
            prevMins = curMins
        }

        var prevFrac = GoldenFocusCurve.minutesToFraction(15)
        for (m in 16..1200) {
            val curFrac = GoldenFocusCurve.minutesToFraction(m)
            assertTrue("Inverse curve decreased at m=$m: $prevFrac -> $curFrac", curFrac >= prevFrac)
            prevFrac = curFrac
        }
    }

    @Test
    fun `every band-aligned minute value round-trips cleanly`() {
        val validStops = buildList {
            for (m in 15..120 step 5) add(m)
            for (m in 130..300 step 10) add(m)
            for (m in 315..600 step 15) add(m)
            for (m in 630..1200 step 30) add(m)
        }
        for (m in validStops) {
            assertEquals(
                "Round-trip mismatch for ${m}m",
                m,
                GoldenFocusCurve.fractionToMinutes(GoldenFocusCurve.minutesToFraction(m))
            )
        }
    }
}
