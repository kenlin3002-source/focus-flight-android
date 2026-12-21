package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.i18n.AppLang
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AviationAndAnalyticsTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `offline aviation database loads all bundled datasets cleanly`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        assertTrue("Expected >5000 airports, got ${db.airports.size}", db.airports.size >= 5000)
        assertTrue("Expected >500 airlines, got ${db.airlines.size}", db.airlines.size >= 500)
        assertTrue("Expected >3000 origin routes, got ${db.routes.size}", db.routes.size >= 3000)
        assertTrue("Expected >1500 navaids, got ${db.navaids.size}", db.navaids.size >= 1500)
        assertEquals(28, db.aircraftList.size)
        assertEquals(26, db.airways.size)
        assertTrue("Expected world coastlines", db.worldPolygons.size >= 200)
        assertNotNull(db.airportByIata["TPE"])
        assertNotNull(db.airportByIata["NRT"])
        assertNotNull(db.airlineByIata["BR"])
    }

    @Test
    fun `bilingual search, direct route, strict fleet, and connecting itineraries work`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        // Bilingual search
        val zhHits = AviationEngine.searchAirports(db, "台北")
        assertTrue(zhHits.any { it.iata == "TPE" || it.iata == "TSA" })
        val enHits = AviationEngine.searchAirports(db, "Tokyo")
        assertTrue(enHits.any { it.iata == "HND" || it.iata == "NRT" })

        // Direct route TPE -> NRT with real schedules
        val directItins = AviationEngine.findItineraries(db, "TPE", "NRT")
        assertTrue(directItins.isNotEmpty())
        assertEquals(0, directItins.first().stops)
        assertTrue("BR" in directItins.first().legs.first().carriers)

        val tpe = db.airportByIata["TPE"]!!
        val nrt = db.airportByIata["NRT"]!!
        val scheds = AviationEngine.getSchedulesForRoute(db, "BR", tpe, nrt, directItins.first().totalBlockMin)
        assertTrue(scheds.isNotEmpty())
        assertTrue(scheds.first().isReal)
        assertEquals("BR 198", scheds.first().flightNumber)

        // Strict fleet override: TSA -> KNH uses ATR 72-600 (AT76)
        val tsa = db.airportByIata["TSA"]!!
        val knh = db.airportByIata["KNH"]!!
        val kinmenFleet = AviationEngine.getAircraftForCarrierAndRoute(db, "B7", tsa, knh)
        assertEquals(listOf("AT76"), kinmenFleet.map { it.code })

        // Connecting itinerary when no nonstop exists (e.g. KNH -> NRT)
        val connItins = AviationEngine.findItineraries(db, "KNH", "NRT")
        assertTrue("Expected connecting itinerary from KNH to NRT", connItins.isNotEmpty())
        assertTrue(connItins.first().stops >= 1)

        // 10+ hr long-haul route (TPE -> JFK) exposes BOTH direct AND multiple 1-stop connecting options
        val longHaulItins = AviationEngine.findItineraries(db, "TPE", "JFK")
        assertTrue("Expected multiple itinerary choices for TPE -> JFK, got ${longHaulItins.size}", longHaulItins.size >= 3)
        assertTrue("Expected direct option on TPE -> JFK", longHaulItins.any { it.stops == 0 })
        val oneStopLongHaul = longHaulItins.filter { it.stops == 1 }
        assertTrue("Expected 1-stop connecting options on TPE -> JFK", oneStopLongHaul.isNotEmpty())
        // Connecting legs must preserve FULL operating carriers (not stripped down to only 1 shared carrier)
        assertTrue(
            "Expected connecting itineraries to preserve rich carrier choices",
            oneStopLongHaul.any { it.legs.first().carriers.size >= 2 || it.legs.last().carriers.size >= 2 }
        )

        // Featured destinations at 11h (660m) include real connecting options
        val longHaulFeats = AviationEngine.featuredDestinations(db, "TPE", 660, limit = 10)
        assertTrue("Expected featured destinations at 11h", longHaulFeats.isNotEmpty())
        assertTrue("Expected connecting destinations at 11h", longHaulFeats.any { it.isConnecting })
    }

    @Test
    fun `airway corridors, 1-to-1 telemetry physics, and emergency diversion compute accurately`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val tpe = db.airportByIata["TPE"]!!
        val nrt = db.airportByIata["NRT"]!!
        val br = db.airlineByIata["BR"]!!
        val ac = db.aircraftByCode["B78X"]!!

        val corridors = AviationEngine.planCorridors(db, tpe, nrt)
        assertTrue("Expected multiple airway corridors", corridors.size >= 2)
        val corr = corridors.first()
        assertTrue(corr.totalKm > 1800)
        assertEquals("TPE", corr.waypoints.first().ident)
        assertEquals("NRT", corr.waypoints.last().ident)
        assertTrue("Expected ICAO ATS route string", corr.atsRouteString.isNotBlank())

        val sched = AviationEngine.getSchedulesForRoute(db, "BR", tpe, nrt, 195).first()
        val plan = AviationEngine.buildFlightPlan(
            origin = tpe,
            dest = nrt,
            airline = br,
            aircraft = ac,
            schedule = sched,
            seat = "04K",
            corridor = corr,
            baseBlockMin = 195,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Deep engineering focus"
        )
        assertEquals("BUSINESS", plan.cabin)
        assertTrue("Expected non-blank boardingLocal", plan.boardingLocal.isNotBlank())
        assertTrue("Expected non-blank BCBP payload", plan.bcbpString.startsWith("M1"))

        // Verify all flight phases across timeline
        val tStart = AviationEngine.computeTelemetry(plan, 0)
        assertEquals(FlightPhase.BOARDING, tStart.phase)
        assertEquals(0, tStart.altitudeFt)

        val tCruise = AviationEngine.computeTelemetry(plan, plan.timeline.totalSec / 2)
        assertEquals(FlightPhase.CRUISE, tCruise.phase)
        assertTrue(tCruise.altitudeFt >= 30000)
        assertTrue(tCruise.groundSpeedKts >= 400)

        val tEnd = AviationEngine.computeTelemetry(plan, plan.timeline.totalSec)
        assertEquals(FlightPhase.ARRIVED, tEnd.phase)
        assertEquals(0, tEnd.remainingSec)

        // Verify emergency diversion nearest commercial airports at mid-flight
        val alternates = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = tCruise.lat,
            lon = tCruise.lon,
            excludeIatas = setOf("NRT"),
            cruiseKmh = ac.cruiseKmh
        )
        assertTrue(alternates.isNotEmpty())
        assertTrue(alternates.first().distKm > 0)
        assertTrue(alternates.first().etaMin >= 8)
        alternates.forEach { cand ->
            assertFalse(
                "Diversion candidate ${cand.airport.iata} must have outbound commercial routes",
                db.routes[cand.airport.iata].isNullOrEmpty()
            )
        }
    }

    @Test
    fun `diversion near Hsinchu excludes zero-route HSZ and displayCity stays clean`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        // Clean displayCity (never raw airport name like 台灣桃園國際機場 or bare country name 台灣)
        val tpe = db.airportByIata["TPE"]!!
        val pvg = db.airportByIata["PVG"]!!
        val hsz = db.airportByIata["HSZ"]!!
        assertEquals("台北", tpe.displayCity(AppLang.ZH_HANT))
        assertFalse(tpe.displayCity(AppLang.ZH_HANT).contains("桃園國際機場"))
        assertEquals("上海", pvg.displayCity(AppLang.ZH_HANT))
        assertNotEquals("台灣", hsz.displayCity(AppLang.ZH_HANT))

        // Diversion right next to HSZ airbase must NEVER pick HSZ (0 commercial routes)
        val taiwanDiverts = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = 24.818,
            lon = 120.939,
            excludeIatas = emptySet(),
            cruiseKmh = 840
        )
        assertTrue(taiwanDiverts.isNotEmpty())
        assertTrue("HSZ must never be offered for diversion", taiwanDiverts.none { it.airport.iata == "HSZ" })
        taiwanDiverts.forEach { cand ->
            assertFalse(
                "Diversion candidate ${cand.airport.iata} has no outbound routes",
                db.routes[cand.airport.iata].isNullOrEmpty()
            )
        }
    }

    @Test
    fun `analytics engine computes KPIs, score tiers, visited airports, and pilot rank`() {
        val nowIso = Instant.now().toString()
        val sample = listOf(
            FlightLogRecord(
                id = "fl_1",
                completedAtIso = nowIso,
                originIata = "TPE", originCity = "台北桃園", originCountry = "Taiwan",
                originLat = 25.0777, originLon = 121.2328,
                destIata = "NRT", destCity = "東京成田", destCountry = "Japan",
                destLat = 35.7647, destLon = 140.3864,
                airlineIata = "BR", airlineName = "EVA Air", flightNumber = "BR 198",
                aircraftCode = "B78X", aircraftName = "Boeing 787-10",
                blockDurationMin = 195, actualWallSec = 11700,
                distanceKm = 2180, distanceNm = 1177,
                tagId = "coding", tagLabel = "程式", focusScore = 94
            ),
            FlightLogRecord(
                id = "fl_2",
                completedAtIso = nowIso,
                originIata = "NRT", originCity = "東京成田", originCountry = "Japan",
                originLat = 35.7647, originLon = 140.3864,
                destIata = "SIN", destCity = "新加坡", destCountry = "Singapore",
                destLat = 1.3502, destLon = 103.9940,
                airlineIata = "SQ", airlineName = "Singapore Airlines", flightNumber = "SQ 637",
                aircraftCode = "A359", aircraftName = "Airbus A350-900",
                blockDurationMin = 420, actualWallSec = 25200,
                distanceKm = 5350, distanceNm = 2889,
                tagId = "study", tagLabel = "學習", focusScore = 82
            )
        )

        val bounds = AnalyticsEngine.getPeriodBounds(AnalyticsPeriod.MONTH, 0, AppLang.ZH_HANT)
        val filtered = AnalyticsEngine.filterByPeriod(sample, bounds)
        assertEquals(2, filtered.size)

        val kpis = AnalyticsEngine.computeKpis(filtered)
        assertEquals(2, kpis.flights)
        assertEquals(615, kpis.totalMinutes)
        assertEquals(7530, kpis.distanceKm)
        assertEquals(3, kpis.uniqueAirports)
        assertEquals(3, kpis.uniqueCountries)
        assertEquals(88, kpis.avgFocusScore)

        val visited = AnalyticsEngine.buildVisitedAirports(filtered)
        val nrtStat = visited.first { it.iata == "NRT" }
        assertEquals(2, nrtStat.visits)
        assertEquals(1, nrtStat.departures)
        assertEquals(1, nrtStat.arrivals)

        val rank = AnalyticsEngine.computePilotRank(kpis.totalHours)
        assertEquals(2, rank.level)
        assertEquals("二副", rank.title(AppLang.ZH_HANT))
        assertEquals("Second Officer", rank.title(AppLang.EN))
    }
}
