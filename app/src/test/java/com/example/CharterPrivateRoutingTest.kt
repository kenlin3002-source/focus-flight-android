package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.timer.FlightTimerEngine
import com.example.i18n.AppLang
import com.example.ui.components.buildBoardingPassHeaderFields
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integration and unit tests for Issue #19 (Phase 2):
 * - OperationMode separation & isOperationModeUnlocked hook
 * - Private Charter full-airport routing via real ATS/VOR corridors (no Scenic Loop)
 * - Runway size gating (size == 1 strips vs G650/G700/PC12/PC24/C208)
 * - Automated 1- or 2-stop Tech Stop refueling (30-45m, corridor distance within safe range)
 * - Duration-based global private destination discovery (KBP / HNL / TPE)
 * - Firestore rules length/schema compatibility for generated FlightLogRecord
 * - Categorized aircraft asset scanning (.webp > .png, role dir > root legacy compatibility)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CharterPrivateRoutingTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `operation mode unlock hook defaults to true and id parsing falls back safely`() {
        OperationMode.entries.forEach { mode ->
            assertTrue("Expected $mode unlocked in Phase 2", isOperationModeUnlocked(mode))
        }
        assertEquals(OperationMode.COMMERCIAL, OperationMode.fromId("commercial"))
        assertEquals(OperationMode.CHARTER_PRIVATE, OperationMode.fromId("CHARTER_PRIVATE"))
        assertEquals(OperationMode.COMMERCIAL, OperationMode.fromId("unknown_mode"))
        assertEquals(OperationMode.COMMERCIAL, OperationMode.fromId(null))
    }

    @Test
    fun `commercial and private modes stay strictly isolated with zero fake commercial routes or scenic loops`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val kbp = db.airportByIata["KBP"]!!
        val tpe = db.airportByIata["TPE"]!!
        val g650 = db.aircraftByCode["G650"]!!
        val pc24 = db.aircraftByCode["PC24"]!!

        // Commercial mode: KBP has zero scheduled routes and must never inject fake charter itineraries
        assertFalse(AviationEngine.hasOutboundCommercialRoutes(db, "KBP"))
        assertTrue(AviationEngine.findItineraries(db, "KBP", "LHR").isEmpty())
        assertTrue(AviationEngine.featuredDestinations(db, "KBP", 120).isEmpty())

        // Commercial searchAirports(requireRoutes = true) excludes KBP, while requireRoutes = false includes all 5,467
        assertFalse(AviationEngine.searchAirports(db, "KBP", requireRoutes = true).any { it.iata == "KBP" })
        assertTrue(AviationEngine.searchAirports(db, "KBP", requireRoutes = false).any { it.iata == "KBP" })
        assertEquals(5467, db.airports.size)

        // Private Charter: no Scenic Loop (origin == dest rejected in both planner and featured list)
        assertNull(AviationEngine.planPrivateCharterItinerary(db, tpe, tpe, g650))
        assertNull(AviationEngine.planPrivateCharterItinerary(db, kbp, kbp, pc24))
        val kbpPrivate = AviationEngine.featuredDestinationsPrivate(db, "KBP", pc24, targetMinutes = 90, limit = 12)
        assertTrue(kbpPrivate.isNotEmpty())
        assertTrue(kbpPrivate.none { it.dest.iata == "KBP" })
    }

    @Test
    fun `private flights from and to KBP use real ATS or VOR corridors and produce firestore-compliant FlightLogRecord`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val kbp = db.airportByIata["KBP"]!!
        val lhr = db.airportByIata["LHR"]!!
        val g700 = db.aircraftByCode["G700"]!!

        // Outbound from zero-route KBP -> LHR
        val outbound = AviationEngine.planPrivateCharterItinerary(db, kbp, lhr, g700)
        assertNotNull(outbound)
        assertEquals(OperationMode.CHARTER_PRIVATE, outbound!!.operationMode)
        assertFalse(outbound.rangeExceeded)
        assertEquals(0, outbound.stops)
        assertTrue(outbound.rangeMarginKm > 0)

        val outLeg = outbound.legs.single()
        val outCorr = AviationEngine.planCorridors(db, kbp, lhr, cruiseKmh = g700.cruiseKmh)
            .first { it.id == outLeg.selectedCorridorId }
        assertTrue("Expected real waypoints (>= 4 fixes), got ${outCorr.waypoints.size}", outCorr.waypoints.size >= 4)
        assertTrue(outCorr.atsRouteString.contains("KBP") && outCorr.atsRouteString.contains("LHR"))

        // Inbound LHR -> zero-route KBP
        val inbound = AviationEngine.planPrivateCharterItinerary(db, lhr, kbp, g700)
        assertNotNull(inbound)
        assertFalse(inbound!!.rangeExceeded)
        val inLeg = inbound.legs.single()
        val inCorr = AviationEngine.planCorridors(db, lhr, kbp, cruiseKmh = g700.cruiseKmh)
            .first { it.id == inLeg.selectedCorridorId }
        assertTrue("Expected real waypoints on LHR -> KBP", inCorr.waypoints.size >= 4)

        // Build FlightPlan & FlightLogRecord and verify against firestore.rules constraints
        val tailReg = AviationEngine.generatePrivateTailRegistration(g700.code, kbp.iata, lhr.iata)
        assertEquals("N700GS", tailReg)
        val plan = AviationEngine.buildFlightPlan(
            origin = kbp,
            dest = lhr,
            airline = AviationEngine.PRIVATE_CHARTER_AIRLINE,
            aircraft = g700,
            schedule = outLeg.selectedSchedule!!,
            seat = AviationEngine.PRIVATE_CHARTER_SEAT,
            corridor = outCorr,
            baseBlockMin = outLeg.blockMin,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Verify private charter",
            operationMode = OperationMode.CHARTER_PRIVATE
        )
        assertEquals("PRIVATE", plan.cabin)
        assertEquals(tailReg, plan.tailRegistration)
        assertEquals(tailReg, plan.flightNumber)

        val record = FlightTimerEngine.buildFlightRecord(
            sessionId = 1766826000000L,
            legIndex = 0,
            plan = plan,
            actualWallSec = plan.blockMin * 60,
            status = "arrived",
            lang = AppLang.ZH_HANT,
            completedAtEpochMs = 1766826000000L,
            initialScore = 90
        )

        // Exact firestore.rules field validations
        assertEquals("PVT", record.airlineIata)
        assertTrue(record.airlineIata.length <= 4)
        assertTrue(record.airlineName.length in 1..80)
        assertTrue(record.airlineZh.length <= 80)
        assertTrue(record.airlineColor.length in 4..16)
        assertEquals("VIP", record.seat)
        assertTrue(record.seat.length in 1..6)
        assertTrue(record.flightNumber.length in 1..24)
        assertTrue(record.aircraftCode.length <= 12)
        assertTrue(record.aircraftName.length in 1..80)
        assertTrue(record.originIata.matches(Regex("^[A-Z]{3}$")))
        assertTrue(record.destIata.matches(Regex("^[A-Z]{3}$")))
        assertTrue(record.blockDurationMin in 1..3000)
        assertTrue(record.actualWallSec in 0..200000)
        assertTrue(record.distanceKm in 0..45000)
        assertTrue(record.distanceNm in 0..25000)
        assertTrue(record.status in setOf("arrived", "diverted"))
    }

    @Test
    fun `runway restrictions block G650 and G700 on size 1 strips while allowing PC12 PC24 and C208`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val smallStrip = db.airports.first { it.size == 1 }
        val tpe = db.airportByIata["TPE"]!!

        val g650 = db.aircraftByCode["G650"]!!
        val g700 = db.aircraftByCode["G700"]!!
        val pc12 = db.aircraftByCode["PC12"]!!
        val pc24 = db.aircraftByCode["PC24"]!!
        val c208 = db.aircraftByCode["C208"]!!

        assertNull("G650 must be blocked from size==1 strip ${smallStrip.iata}", AviationEngine.planPrivateCharterItinerary(db, smallStrip, tpe, g650))
        assertNull("G700 must be blocked from size==1 strip ${smallStrip.iata}", AviationEngine.planPrivateCharterItinerary(db, tpe, smallStrip, g700))

        listOf(pc12, pc24, c208).forEach { stol ->
            assertTrue("${stol.code} must be compatible with size==1 strip", AviationEngine.isAircraftRouteRunwayCompatible(stol, smallStrip, tpe))
            val itin = AviationEngine.planPrivateCharterItinerary(db, smallStrip, tpe, stol)
            assertNotNull("Expected legal plan for ${stol.code} from ${smallStrip.iata} -> TPE", itin)
        }

        // Auto-recommendation on size==1 route picks a runway-compatible aircraft (never G650/G700)
        val recommended = AviationEngine.recommendPrivateAircraft(db, smallStrip, tpe)
        assertNotNull(recommended)
        assertTrue(recommended!!.minRunwaySize <= smallStrip.size)
        assertFalse(recommended.code in setOf("G650", "G700", "GL7T"))

        // Auto-recommendation on ultra-long-haul TPE -> LAX picks long-range flagship
        val lax = db.airportByIata["LAX"]!!
        val longRec = AviationEngine.recommendPrivateAircraft(db, tpe, lax)
        assertNotNull(longRec)
        assertTrue("Expected G650/G700/GL7T for TPE->LAX, got ${longRec!!.code}", longRec.code in setOf("G650", "G700", "GL7T"))
    }

    @Test
    fun `short and medium private jets trigger legal tech stops on transoceanic routes`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val lhr = db.airportByIata["LHR"]!!
        val jfk = db.airportByIata["JFK"]!!
        val lax = db.airportByIata["LAX"]!!
        val tpe = db.airportByIata["TPE"]!!

        // 1. Medium jet CL35 on LAX -> LHR (~8,760 km) must trigger legal Tech Stop (1 or 2 stops)
        val cl35 = db.aircraftByCode["CL35"]!!
        val cl35Safe = AviationEngine.effectiveMaxRangeKm(cl35)
        val cl35Itin = AviationEngine.planPrivateCharterItinerary(db, lax, lhr, cl35)
        assertNotNull(cl35Itin)
        assertFalse("Expected feasible tech stop itinerary for CL35 LAX->LHR", cl35Itin!!.rangeExceeded)
        assertTrue("Expected Tech Stop flag for CL35 LAX->LHR", cl35Itin.isTechStop)
        assertTrue("Expected 1..2 stops, got ${cl35Itin.stops}", cl35Itin.stops in 1..2)
        assertEquals(cl35Itin.stops, cl35Itin.layovers.size)
        assertTrue("Tech stop durations must be 30..45m, got ${cl35Itin.layovers}", cl35Itin.layovers.all { it in 30..45 })
        for (leg in cl35Itin.legs) {
            assertTrue(AviationEngine.isAircraftRouteRunwayCompatible(cl35, leg.origin, leg.dest))
            val corr = AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = cl35.cruiseKmh)
                .first { it.id == leg.selectedCorridorId }
            assertTrue(
                "Leg ${leg.origin.iata}->${leg.dest.iata} (${corr.totalKm} km) exceeds CL35 safe range ($cl35Safe km)",
                corr.totalKm <= cl35Safe
            )
        }

        // 2. Light jet C25C on LHR -> JFK (~5,540 km) must trigger legal Tech Stop chain (e.g. KEF/YYR/YQX/SNN)
        val c25c = db.aircraftByCode["C25C"]!!
        val c25cSafe = AviationEngine.effectiveMaxRangeKm(c25c)
        val c25cItin = AviationEngine.planPrivateCharterItinerary(db, lhr, jfk, c25c)
        assertNotNull(c25cItin)
        assertFalse("Expected feasible tech stop itinerary for C25C LHR->JFK", c25cItin!!.rangeExceeded)
        assertTrue(c25cItin.isTechStop)
        assertTrue(c25cItin.stops in 1..2)
        assertTrue(c25cItin.layovers.all { it in 30..45 })
        for (leg in c25cItin.legs) {
            assertTrue(AviationEngine.isAircraftRouteRunwayCompatible(c25c, leg.origin, leg.dest))
            val corr = AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = c25c.cruiseKmh)
                .first { it.id == leg.selectedCorridorId }
            assertTrue(
                "Leg ${leg.origin.iata}->${leg.dest.iata} (${corr.totalKm} km) exceeds C25C safe range ($c25cSafe km)",
                corr.totalKm <= c25cSafe
            )
        }

        // 3. Very short-range C208 on impossible oceanic gap TPE -> LAX honestly reports rangeExceeded
        val c208 = db.aircraftByCode["C208"]!!
        val c208Itin = AviationEngine.planPrivateCharterItinerary(db, tpe, lax, c208)
        assertNotNull(c208Itin)
        assertTrue("Expected honest rangeExceeded for C208 TPE->LAX", c208Itin!!.rangeExceeded)
        assertTrue(c208Itin.rangeMarginKm < 0)
    }

    @Test
    fun `featuredDestinationsPrivate returns valid reachable destinations for KBP HNL and TPE`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val pc12 = db.aircraftByCode["PC12"]!!
        val c208 = db.aircraftByCode["C208"]!!
        val g650 = db.aircraftByCode["G650"]!!

        val cases = listOf(
            Triple("KBP", pc12, 120),
            Triple("HNL", c208, 60),
            Triple("HNL", c208, 240),
            Triple("TPE", g650, 360)
        )
        for ((originCode, ac, targetMin) in cases) {
            val results = AviationEngine.featuredDestinationsPrivate(db, originCode, ac, targetMin, limit = 10)
            assertTrue("Expected private featured results for $originCode/${ac.code}/${targetMin}m", results.isNotEmpty())
            assertEquals(results.size, results.map { it.dest.iata }.distinct().size)
            for (feat in results) {
                assertNotEquals("Must never return Scenic Loop to $originCode", originCode, feat.dest.iata)
                assertTrue(feat.isPrivateCharter)
                assertTrue(
                    "Dest ${feat.dest.iata} (size=${feat.dest.size}) incompatible with ${ac.code} (min=${ac.minRunwaySize})",
                    AviationEngine.isAircraftRunwayCompatible(ac, feat.dest)
                )
                assertTrue("Duration must be >= 15m", feat.blockMin >= 15)
            }
        }
    }

    @Test
    fun `categorized aircraft directory scanning loads all 55 webps with zero pngs`() = runTest {
        val baseDb = AviationRepository(context).loadDatabase()

        // All 55 Part 1 (29) + Part 2 (23) + Part 3 (3) categorized WebPs are present and zero PNGs remain
        val expectedBundledWebps = setOf(
            // Commercial (36/36 complete)
            "commercial/a319.webp", "commercial/a320.webp", "commercial/a321.webp",
            "commercial/a321xlr.webp", "commercial/a332.webp", "commercial/a333.webp",
            "commercial/a338.webp", "commercial/a339.webp", "commercial/a346.webp",
            "commercial/a359.webp", "commercial/a35k.webp", "commercial/a388.webp",
            "commercial/at46.webp", "commercial/at76.webp", "commercial/b38m.webp",
            "commercial/b737.webp", "commercial/b738.webp", "commercial/b744.webp",
            "commercial/b748.webp", "commercial/b752.webp", "commercial/b763.webp",
            "commercial/b772.webp", "commercial/b779.webp", "commercial/b77f.webp",
            "commercial/b77w.webp", "commercial/b788.webp", "commercial/b789.webp",
            "commercial/b78x.webp", "commercial/bcs3.webp", "commercial/c919.webp",
            "commercial/crj9.webp", "commercial/dh8d.webp", "commercial/dhc6.webp",
            "commercial/e175.webp", "commercial/e190.webp", "commercial/e195.webp",
            // Private (9/9 complete)
            "private/c208.webp", "private/c25c.webp", "private/cl35.webp",
            "private/e55p.webp", "private/g650.webp", "private/g700.webp",
            "private/gl7t.webp", "private/pc12.webp", "private/pc24.webp",
            // Military Fighter (6/6 complete)
            "military/fighter/eufi.webp", "military/fighter/f15e.webp", "military/fighter/f16v.webp",
            "military/fighter/f22.webp", "military/fighter/f35a.webp", "military/fighter/rfal.webp",
            // Military Transport (4/4 complete)
            "military/transport/a400.webp", "military/transport/c130.webp",
            "military/transport/c17.webp", "military/transport/c5m.webp"
        )
        assertEquals(55, expectedBundledWebps.size)
        assertEquals(expectedBundledWebps, baseDb.availableAircraftAssets)
        assertTrue(
            "Expected zero legacy root PNGs in assets/aircraft/",
            baseDb.availableAircraftAssets.none { '/' !in it && it.endsWith(".png", ignoreCase = true) }
        )
        assertTrue(
            "Expected zero PNG assets remaining in assets/aircraft/",
            baseDb.availableAircraftAssets.none { it.endsWith(".png", ignoreCase = true) }
        )

        val syntheticLegacyRootPngs = listOf(
            "a320.png", "a321.png", "a333.png", "a339.png", "a359.png", "a388.png",
            "at76.png", "b38m.png", "b738.png", "b752.png", "b763.png", "b77w.png",
            "b789.png", "bcs3.png", "crj9.png", "dh8d.png", "e190.png"
        )

        // Resolver handles mixed categorized directories + legacy root + case normalization + non-images
        val mixedResolved = AviationRepository.resolvePreferredAircraftAssets(
            listOf(
                "a359.png",
                "commercial/a359.png",
                "commercial/A359.WEBP",
                "private/g700.png",
                "private/g700.webp",
                "military/fighter/f16v.webp",
                "military/transport/c17.png",
                "military/transport/readme.txt",
                "commercial/g700.webp"
            )
        )
        assertTrue("commercial/a359.webp" in mixedResolved)
        assertFalse("commercial/a359.png" in mixedResolved)
        assertTrue("a359.png" in mixedResolved) // kept separately in root for legacy compat
        assertTrue("private/g700.webp" in mixedResolved)
        assertFalse("private/g700.png" in mixedResolved)
        assertTrue("military/fighter/f16v.webp" in mixedResolved)
        assertTrue("military/transport/c17.png" in mixedResolved)
        assertFalse("military/transport/readme.txt" in mixedResolved)

        val catDb = baseDb.copy(availableAircraftAssets = mixedResolved + syntheticLegacyRootPngs)

        // Priority 1: .webp in role-matching dir beats root .png and other dir .png
        assertEquals("file:///android_asset/aircraft/commercial/a359.webp", AviationEngine.aircraftAssetPath(catDb, "A359"))
        // Priority 2: role-matching dir wins when both commercial/ and private/ have g700.webp
        assertEquals("file:///android_asset/aircraft/private/g700.webp", AviationEngine.aircraftAssetPath(catDb, "G700"))
        assertEquals("file:///android_asset/aircraft/military/fighter/f16v.webp", AviationEngine.aircraftAssetPath(catDb, "F16V"))
        assertEquals("file:///android_asset/aircraft/military/transport/c17.png", AviationEngine.aircraftAssetPath(catDb, "C17"))

        // Role dir .png beats root .png when no .webp exists
        val pngDirDb = baseDb.copy(availableAircraftAssets = setOf("a320.png", "commercial/a320.png"))
        assertEquals("file:///android_asset/aircraft/commercial/a320.png", AviationEngine.aircraftAssetPath(pngDirDb, "A320"))

        // Root .webp still beats categorized .png (extension priority .webp > .png)
        val rootWebpDb = baseDb.copy(availableAircraftAssets = setOf("a320.webp", "commercial/a320.png"))
        assertEquals("file:///android_asset/aircraft/a320.webp", AviationEngine.aircraftAssetPath(rootWebpDb, "A320"))

        // Cross-directory fallback: G650 falls back to commercial/crj9.webp when no g650 asset exists
        val fallbackDb = baseDb.copy(availableAircraftAssets = setOf("commercial/crj9.webp"))
        assertEquals("file:///android_asset/aircraft/commercial/crj9.webp", AviationEngine.aircraftAssetPath(fallbackDb, "G650"))

        // Categorized Part 1 WebP + fallback chain remains valid for every single bundled aircraft
        for (ac in baseDb.aircraftList) {
            val path = AviationEngine.aircraftAssetPath(baseDb, ac.code)
            assertNotNull("Missing asset fallback for ${ac.code}", path)
            assertTrue(path!!.startsWith("file:///android_asset/aircraft/"))
            assertTrue(path.endsWith(".webp"))
            val relPath = path.removePrefix("file:///android_asset/aircraft/")
            assertTrue("Resolved asset $relPath missing from availableAircraftAssets for ${ac.code}", relPath in baseDb.availableAircraftAssets)
        }
    }

    @Test
    fun `private charter computes real local departure ETA tech stop chain and BOARD NOW`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val tpe = db.airportByIata["TPE"]!! // UTC+8
        val lax = db.airportByIata["LAX"]!! // UTC-8
        val lhr = db.airportByIata["LHR"]!! // UTC+0
        val g650 = db.aircraftByCode["G650"]!!
        val cl35 = db.aircraftByCode["CL35"]!!

        // 2026-12-28T07:43:00Z -> 15:43 in TPE (UTC+8), 07:43 in LHR (UTC+0), 23:43 prev day in LAX (UTC-8)
        val fixedNow = Instant.parse("2026-12-28T07:43:00Z")
        assertEquals("15:43", AviationEngine.currentLocalHhMm(tpe.tzOffset, fixedNow))
        assertEquals("07:43", AviationEngine.currentLocalHhMm(lhr.tzOffset, fixedNow))
        assertEquals("23:43", AviationEngine.currentLocalHhMm(lax.tzOffset, fixedNow))
        assertEquals("07:43", AviationEngine.currentLocalHhMm(Double.NaN, fixedNow))

        // Direct charter from TPE -> LAX uses 15:43 local departure + real ETA & dayOffset
        val directItin = AviationEngine.planPrivateCharterItinerary(db, tpe, lax, g650, nowInstant = fixedNow)!!
        val directSched = directItin.legs.single().selectedSchedule!!
        assertEquals("15:43", directSched.dep)
        val (expectedArr, expectedDayOff) = AviationEngine.computeArrivalLocal(
            "15:43", directItin.totalBlockMin, tpe.tzOffset, lax.tzOffset
        )
        assertEquals(expectedArr, directSched.arr)
        assertEquals(expectedDayOff, directSched.dayOffset)

        // Direct buildPrivateScheduleSlot without depHhMm also uses real local time
        val directSlot = AviationEngine.buildPrivateScheduleSlot(tpe, lax, g650, 720, "N650GS", nowInstant = fixedNow)
        assertEquals("15:43", directSlot.dep)
        val (slotArr, slotDayOff) = AviationEngine.computeArrivalLocal("15:43", 720, tpe.tzOffset, lax.tzOffset)
        assertEquals(slotArr, directSlot.arr)
        assertEquals(slotDayOff, directSlot.dayOffset)

        // Multi-leg tech stop (CL35 LAX -> LHR): leg 1 departs real LAX local time (23:43),
        // subsequent legs chain strictly from previous leg arrival + layover ground turnaround
        val techItin = AviationEngine.planPrivateCharterItinerary(db, lax, lhr, cl35, nowInstant = fixedNow)!!
        assertTrue(techItin.isTechStop)
        assertEquals("23:43", techItin.legs.first().selectedSchedule!!.dep)
        for (i in 0 until techItin.legs.lastIndex) {
            val prevArr = techItin.legs[i].selectedSchedule!!.arr
            val expectedNextDep = AviationEngine.shiftHhMm(prevArr, techItin.layovers[i])
            assertEquals(expectedNextDep, techItin.legs[i + 1].selectedSchedule!!.dep)
        }

        // Boarding pass BOARD field displays NOW for private charter
        val corr = AviationEngine.planCorridors(db, tpe, lax, cruiseKmh = g650.cruiseKmh, operationMode = OperationMode.CHARTER_PRIVATE)
            .first { it.id == directItin.legs.single().selectedCorridorId }
        val pvtPlan = AviationEngine.buildFlightPlan(
            origin = tpe,
            dest = lax,
            airline = AviationEngine.PRIVATE_CHARTER_AIRLINE,
            aircraft = g650,
            schedule = directSched,
            seat = AviationEngine.PRIVATE_CHARTER_SEAT,
            corridor = corr,
            baseBlockMin = directItin.legs.single().blockMin,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Focus sprint",
            operationMode = OperationMode.CHARTER_PRIVATE
        )
        assertEquals("NOW", buildBoardingPassHeaderFields(pvtPlan, AppLang.ZH_HANT).boardingValue)
        assertEquals("NOW", buildBoardingPassHeaderFields(pvtPlan, AppLang.EN).boardingValue)

        // Commercial flight preserves scheduled boardingLocal
        val commPlan = pvtPlan.copy(
            operationMode = OperationMode.COMMERCIAL,
            boardingLocal = "15:08"
        )
        assertEquals("15:08", buildBoardingPassHeaderFields(commPlan, AppLang.ZH_HANT).boardingValue)
    }
}
