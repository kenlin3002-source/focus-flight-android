package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integration tests against the real bundled global dataset (5,467 airports / 58,666 routes)
 * verifying web-parity fixes, metro siblings, long-haul connections, jet-stream airways, and diversion safety.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AviationEngineRealDatasetAuditTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `short-haul domestic 1-stop connections match web parity (LZN-KNH and HUN-TTT)`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        val lznToKnh = AviationEngine.findItineraries(db, "LZN", "KNH")
        assertTrue("Expected real 1-stop connections for LZN -> KNH", lznToKnh.isNotEmpty())
        assertTrue(lznToKnh.all { it.stops == 1 })
        assertTrue(
            "Expected TSA or RMQ or MZG as connecting hub for LZN -> KNH",
            lznToKnh.any { it.viaIatas.first() in setOf("TSA", "RMQ", "MZG", "KHH") }
        )

        val hunToTtt = AviationEngine.findItineraries(db, "HUN", "TTT")
        assertTrue("Expected real 1-stop connection via TSA for HUN -> TTT", hunToTtt.isNotEmpty())
        assertEquals("TSA", hunToTtt.first().viaIatas.first())
    }

    @Test
    fun `metro siblings resolve bidirectionally and case-insensitively across global hubs`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        assertEquals(listOf("TSA"), AviationEngine.getMetroSiblings(db, "TPE").map { it.iata })
        assertEquals(listOf("TPE"), AviationEngine.getMetroSiblings(db, "tsa").map { it.iata })
        assertEquals(listOf("NRT"), AviationEngine.getMetroSiblings(db, "HND").map { it.iata })

        val londonSibs = AviationEngine.getMetroSiblings(db, "LHR").map { it.iata }.toSet()
        assertTrue(londonSibs.containsAll(setOf("LGW", "STN", "LCY", "LTN")))
        assertFalse("LHR must not include itself as sibling", "LHR" in londonSibs)

        val nycSibs = AviationEngine.getMetroSiblings(db, "JFK").map { it.iata }.toSet()
        assertTrue(nycSibs.containsAll(setOf("EWR", "LGA")))
    }

    @Test
    fun `long-haul 10h+ slider balancing, regional 10h fallback, and strict long-haul fleet filtering work`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        // 12h slider from TPE fills full limit with balanced direct + connecting options
        val tpe12h = AviationEngine.featuredDestinations(db, "TPE", 720, limit = 10)
        assertEquals(10, tpe12h.size)
        assertTrue("Expected direct flights at 12h from TPE", tpe12h.any { !it.isConnecting })
        assertTrue("Expected connecting flights at 12h from TPE", tpe12h.any { it.isConnecting })
        assertEquals(tpe12h.size, tpe12h.map { it.dest.iata }.distinct().size)

        // Regional island airport KNH at 10h slider does not return empty and surfaces connecting fallback
        val knh10h = AviationEngine.featuredDestinations(db, "KNH", 600, limit = 8)
        assertTrue("Expected destinations from KNH at 10h", knh10h.isNotEmpty())
        assertEquals(knh10h.size, knh10h.map { it.dest.iata }.distinct().size)

        // Strict active fleet filtering on real long-haul routes
        val tpe = db.airportByIata["TPE"]!!
        val lax = db.airportByIata["LAX"]!!
        val dxb = db.airportByIata["DXB"]!!
        assertEquals(listOf("A359"), AviationEngine.getAircraftForCarrierAndRoute(db, "JX", tpe, lax).map { it.code })
        assertEquals(listOf("A388", "B77W"), AviationEngine.getAircraftForCarrierAndRoute(db, "EK", tpe, dxb).map { it.code })
    }

    @Test
    fun `real dataset airways respect east-west jet stream direction and isolate domestic TW airways`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val tpe = db.airportByIata["TPE"]!!
        val sfo = db.airportByIata["SFO"]!!
        val hkg = db.airportByIata["HKG"]!!
        val jfk = db.airportByIata["JFK"]!!
        val lhr = db.airportByIata["LHR"]!!

        // Transpacific PACOTS-T1: eastbound tailwind (< 0) vs westbound headwind (> 0)
        val pacEast = AviationEngine.planCorridors(db, tpe, sfo).firstOrNull { it.id == "PACOTS-T1" }
        val pacWest = AviationEngine.planCorridors(db, sfo, tpe).firstOrNull { it.id == "PACOTS-T1" }
        assertNotNull(pacEast)
        assertNotNull(pacWest)
        assertTrue("TPE->SFO PACOTS-T1 must be tailwind (<0), got ${pacEast!!.windMin}", pacEast.windMin < 0)
        assertTrue("SFO->TPE PACOTS-T1 must be headwind (>0), got ${pacWest!!.windMin}", pacWest.windMin > 0)

        // Transatlantic NAT-C: JFK->LHR eastbound tailwind vs LHR->JFK westbound headwind
        val natEast = AviationEngine.planCorridors(db, jfk, lhr).firstOrNull { it.type == "NAT" }
        val natWest = AviationEngine.planCorridors(db, lhr, jfk).firstOrNull { it.type == "NAT" }
        assertNotNull(natEast)
        assertNotNull(natWest)
        assertTrue(natEast!!.windMin < 0)
        assertTrue(natWest!!.windMin > 0)

        // TPE -> HKG international must not match domestic Taiwan W6/W4/W2 airways
        val tpeHkgCorridors = AviationEngine.planCorridors(db, tpe, hkg)
        assertTrue(tpeHkgCorridors.none { it.id in setOf("W6", "W4", "W2") })
    }

    @Test
    fun `real dataset mid-ocean emergency diversion respects large runway requirement and active routes`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        // Remote South Pacific point (-35, -130) > 2400 km from major continental hubs
        val oceanDiverts = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = -35.0,
            lon = -130.0,
            excludeIatas = setOf("SYD"),
            cruiseKmh = 905,
            limit = 5,
            needLargeRunway = true
        )
        assertTrue("Mid-ocean diversion must still find commercial alternates", oceanDiverts.isNotEmpty())
        assertTrue(oceanDiverts.none { it.airport.iata == "SYD" })
        oceanDiverts.forEach { cand ->
            assertTrue("Expected large/medium runway hub (size >= 2), got ${cand.airport.iata} size=${cand.airport.size}", cand.airport.size >= 2)
            assertFalse("Diversion hub ${cand.airport.iata} must have outbound routes", db.routes[cand.airport.iata].isNullOrEmpty())
            assertTrue(cand.etaMin >= 12)
        }
    }
}
