package com.example

import com.example.ui.components.buildGlobeCoastPolygons
import com.example.ui.components.buildLandPolygonBounds
import com.example.ui.components.projectGlobeUnitVector
import com.example.ui.components.selectVisibleLandShifts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class MapGlobeOptimizationTest {

    @Test
    fun `precomputed globe unit-sphere projection matches trigonometric formula within 1e-4`() {
        val samplePoints = listOf(
            121.23 to 25.08,   // Taipei
            139.78 to 35.55,   // Tokyo
            -0.46 to 51.47,    // London
            -122.38 to 37.62,  // San Francisco
            151.18 to -33.95   // Sydney
        )
        val polys = buildGlobeCoastPolygons(listOf(samplePoints))
        assertEquals(1, polys.size)
        val poly = polys.first()

        val lat0Rad = Math.toRadians(23.5)
        val lon0Rad = Math.toRadians(121.5)
        val sinLat0 = sin(lat0Rad)
        val cosLat0 = cos(lat0Rad)

        samplePoints.forEachIndexed { idx, (lonDeg, latDeg) ->
            val phi = Math.toRadians(latDeg)
            val lam = Math.toRadians(lonDeg) - lon0Rad
            val expectedZ = sinLat0 * sin(phi) + cosLat0 * cos(phi) * cos(lam)
            val expectedX = cos(phi) * sin(lam)
            val expectedY = cosLat0 * sin(phi) - sinLat0 * cos(phi) * cos(lam)

            val (actualX, actualY, actualZ) = projectGlobeUnitVector(
                poly.ux[idx], poly.uy[idx], poly.uz[idx],
                lat0Rad, lon0Rad
            )
            assertEquals("x mismatch at $idx", expectedX, actualX, 1e-4)
            assertEquals("y mismatch at $idx", expectedY, actualY, 1e-4)
            assertEquals("z mismatch at $idx", expectedZ, actualZ, 1e-4)
        }
    }

    @Test
    fun `globe bounding-cone culling never culls large continents spanning 90+ degrees`() {
        // Polygon spanning >180 deg along equator has half-angle > 90 deg (minDot <= 0)
        val wideContinent = listOf(
            -110.0 to 0.0,
            0.0 to 10.0,
            110.0 to 0.0,
            10.0 to -10.0
        )
        val polys = buildGlobeCoastPolygons(listOf(wideContinent))
        assertEquals(1, polys.size)
        assertTrue("Large continent cullThreshold must be <= -1.0", polys.first().cullThreshold <= -1.0)
    }

    @Test
    fun `radar land shift culling skips offscreen shifts and keeps dateline wraps`() {
        val taiwan = listOf(120.0 to 22.0, 122.0 to 22.0, 122.0 to 25.3, 120.0 to 25.3)
        val bounds = buildLandPolygonBounds(listOf(taiwan)).first()

        // Focused on East Asia at zoom 4: only shift 0.0 should be visible
        val eaShifts = selectVisibleLandShifts(bounds, centerLon = 121.0, centerLat = 24.0, zoom = 4f, aspectRatio = 0.6)
        assertEquals(listOf(0.0), eaShifts)

        // Focused on South America at zoom 4: Taiwan should be completely culled
        val saShifts = selectVisibleLandShifts(bounds, centerLon = -60.0, centerLat = -20.0, zoom = 4f, aspectRatio = 0.6)
        assertTrue(saShifts.isEmpty())

        // Focused near dateline (-175°) at zoom 2: +360 shift brings East Asia into unwrapped view
        val dlShifts = selectVisibleLandShifts(bounds, centerLon = -175.0, centerLat = 25.0, zoom = 2f, aspectRatio = 0.6)
        assertTrue("Expected -360.0 shift near western dateline, got $dlShifts", -360.0 in dlShifts)
    }
}
