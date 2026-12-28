package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.i18n.AppLang
import com.example.timer.FlightTimerEngine
import com.example.ui.components.buildBoardingPassHeaderFields
import com.example.ui.components.buildItineraryStripText
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Automated verification suite for Issue #20 (Phase 3):
 * - High-terrain & special real airways (Hindu Kush, Tibetan Plateau L888 vs bypass, Caspian/Caucasus, Polar Routes)
 * - Ceiling gating (`serviceCeilingFt >= minCruiseAltFt`) & low-saturation airspace tags
 * - OperationMode.AIR_FORCE physical range/speed recommendations, Tech Stop & AAR tanker tracks
 * - Independent closed-loop / Racetrack mission trajectory generator (strictly decoupled from planCorridors)
 * - Boarding pass AIR_FORCE callsign, PILOT/AAR seat field, and Firestore rules schema compliance
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HighTerrainAndMilitaryModeTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `airways json parses new high-terrain bypass caucasus and polar corridors with safe defaults`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        assertEquals(35, db.airways.size)

        val byId = db.airways.associateBy { it.id }

        // Enhanced L888 + South Himalayan Bypass G452
        val l888 = byId["L888"]!!
        assertEquals(32000, l888.minCruiseAltFt)
        assertEquals(AirwayCorridor.TAG_HIGH_TERRAIN, l888.airspaceTag)
        assertTrue(l888.waypoints.any { it.ident == "LXA" })

        val g452 = byId["G452"]!!
        assertEquals(0, g452.minCruiseAltFt)
        assertEquals(AirwayCorridor.TAG_STANDARD, g452.airspaceTag)

        // Hindu Kush / Kabul FIR corridors
        val m875 = byId["M875"]!!
        assertEquals(31000, m875.minCruiseAltFt)
        assertEquals(AirwayCorridor.TAG_HIGH_TERRAIN, m875.airspaceTag)
        assertTrue(m875.waypoints.any { it.ident == "KBL" })

        val p500 = byId["P500"]!!
        assertEquals(32000, p500.minCruiseAltFt)
        assertEquals(AirwayCorridor.TAG_RESTRICTED_ADVISORY, p500.airspaceTag)
        assertTrue(p500.waypoints.any { it.ident == "KBL" })

        // Karakoram, Caspian/Caucasus & Polar Routes
        assertEquals(AirwayCorridor.TAG_HIGH_TERRAIN, byId["B466"]!!.airspaceTag)
        assertEquals(AirwayCorridor.TAG_STANDARD, byId["N644"]!!.airspaceTag)
        assertEquals(AirwayCorridor.TAG_STANDARD, byId["L750"]!!.airspaceTag)
        listOf("POLAR-1", "POLAR-2", "POLAR-3").forEach { polarId ->
            val polar = byId[polarId]
            assertNotNull("Expected $polarId in airways.json", polar)
            assertEquals("POLAR", polar!!.region)
            assertEquals(29000, polar.minCruiseAltFt)
            assertEquals(AirwayCorridor.TAG_STANDARD, polar.airspaceTag)
        }

        // Legacy corridors retain backward-compatible defaults
        listOf("M750", "A1", "NAT-C").forEach { legacyId ->
            val legacy = byId[legacyId]!!
            assertEquals(0, legacy.minCruiseAltFt)
            assertEquals(AirwayCorridor.TAG_STANDARD, legacy.airspaceTag)
        }

        // Normalization & model defaults
        assertEquals(AirwayCorridor.TAG_STANDARD, AirwayCorridor.normalizeAirspaceTag(null))
        assertEquals(AirwayCorridor.TAG_STANDARD, AirwayCorridor.normalizeAirspaceTag("INVALID_TAG"))
        assertEquals(AirwayCorridor.TAG_HIGH_TERRAIN, AirwayCorridor.normalizeAirspaceTag("high_terrain"))
        assertEquals(
            AirwayCorridor.TAG_RESTRICTED_ADVISORY,
            AirwayCorridor.normalizeAirspaceTag("RESTRICTED_ADVISORY")
        )

        val defaultCorridor = AirwayCorridor(
            id = "TEST", code = "TEST", name = "Test", nameEn = "Test",
            type = "ATS", desc = "", descEn = "", windMin = 0,
            waypoints = emptyList(), totalKm = 100, totalNm = 54,
            greatCircleKm = 100, detourPct = 0.0
        )
        assertEquals(0, defaultCorridor.minCruiseAltFt)
        assertEquals(AirwayCorridor.TAG_STANDARD, defaultCorridor.airspaceTag)
        assertFalse(defaultCorridor.isClosedLoop)
    }

    @Test
    fun `planCorridors prioritizes safe bypass for commercial and surfaces high-terrain and polar corridors`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val dxb = db.airportByIata["DXB"]!!
        val urc = db.airportByIata["URC"]!!
        val ctu = db.airportByIata["CTU"]!!
        val del = db.airportByIata["DEL"]!!
        val jfk = db.airportByIata["JFK"]!!
        val pek = db.airportByIata["PEK"]!!
        val ord = db.airportByIata["ORD"]!!
        val lax = db.airportByIata["LAX"]!!
        val icn = db.airportByIata["ICN"]!!

        // Commercial DXB -> URC must surface P500 / Hindu Kush advisory while never putting advisory before STANDARD if one exists
        val dxbUrcComm = AviationEngine.planCorridors(db, dxb, urc, operationMode = OperationMode.COMMERCIAL)
        assertTrue(dxbUrcComm.isNotEmpty())
        assertTrue(
            "Expected P500 on DXB->URC, got ${dxbUrcComm.map { it.id }}",
            dxbUrcComm.any { it.id == "P500" }
        )
        val firstStandardIdx = dxbUrcComm.indexOfFirst { it.airspaceTag == AirwayCorridor.TAG_STANDARD }
        val firstAdvisoryIdx = dxbUrcComm.indexOfFirst { it.airspaceTag != AirwayCorridor.TAG_STANDARD }
        if (firstStandardIdx >= 0 && firstAdvisoryIdx >= 0) {
            assertTrue(
                "Commercial default must rank STANDARD ahead of advisory corridor: ${dxbUrcComm.map { "${it.id}:${it.airspaceTag}" }}",
                firstStandardIdx < firstAdvisoryIdx
            )
        }

        // Military DXB -> URC allows tactical P500 directly
        val dxbUrcMil = AviationEngine.planCorridors(db, dxb, urc, cruiseKmh = 956, operationMode = OperationMode.AIR_FORCE)
        assertTrue(dxbUrcMil.any { it.id == "P500" && it.minCruiseAltFt == 32000 })

        // CTU -> DEL exposes Tibetan Plateau L888
        val ctuDel = AviationEngine.planCorridors(db, ctu, del, operationMode = OperationMode.COMMERCIAL)
        assertTrue("Expected L888 on CTU->DEL, got ${ctuDel.map { it.id }}", ctuDel.any { it.id == "L888" })
        val l888Corr = ctuDel.first { it.id == "L888" }
        assertEquals(AirwayCorridor.TAG_HIGH_TERRAIN, l888Corr.airspaceTag)
        assertEquals(32000, l888Corr.minCruiseAltFt)

        // Polar routes match iconic cross-Arctic pairings
        assertTrue(
            "Expected POLAR-1 on JFK->PEK",
            AviationEngine.planCorridors(db, jfk, pek).any { it.id == "POLAR-1" }
        )
        assertTrue(
            "Expected POLAR-2 on ORD->DEL",
            AviationEngine.planCorridors(db, ord, del).any { it.id == "POLAR-2" }
        )
        assertTrue(
            "Expected POLAR-3 on LAX->ICN",
            AviationEngine.planCorridors(db, lax, icn).any { it.id == "POLAR-3" }
        )
    }

    @Test
    fun `ceiling threshold locks low-ceiling aircraft with localized hints and calm badges`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val l888Corr = AirwayCorridor(
            id = "L888", code = "L888", name = "L888", nameEn = "L888",
            type = "ATS", desc = "", descEn = "", windMin = 0,
            waypoints = emptyList(), totalKm = 3200, totalNm = 1728,
            greatCircleKm = 2900, detourPct = 10.3, distDeltaMin = 28,
            minCruiseAltFt = 32000, airspaceTag = AirwayCorridor.TAG_HIGH_TERRAIN
        )

        // Insufficient ceiling aircraft locked
        listOf("DHC6", "AT76", "DH8D", "PC12", "C208", "C130").forEach { code ->
            val ac = db.aircraftByCode[code]!!
            assertFalse("$code (${ac.serviceCeilingFt} ft) must be locked on FL320 corridor", AviationEngine.isAircraftCeilingCompatible(ac, l888Corr))
        }

        // Sufficient ceiling aircraft unlocked
        listOf("A359", "G650", "F16V", "F22", "A400", "C17").forEach { code ->
            val ac = db.aircraftByCode[code]!!
            assertTrue("$code (${ac.serviceCeilingFt} ft) must be allowed on FL320 corridor", AviationEngine.isAircraftCeilingCompatible(ac, l888Corr))
        }

        // Localized lock hint & calm low-saturation badge
        assertEquals("需 FL320", AviationEngine.formatCeilingRequirement(32000, AppLang.ZH_HANT))
        assertEquals("Req FL320", AviationEngine.formatCeilingRequirement(32000, AppLang.EN))
        assertEquals("HIGH TERRAIN · +28m", AviationEngine.formatAirspaceBadge(l888Corr, AppLang.EN))

        val stdCorr = l888Corr.copy(airspaceTag = AirwayCorridor.TAG_STANDARD, minCruiseAltFt = 0)
        assertNull(AviationEngine.formatAirspaceBadge(stdCorr, AppLang.EN))
    }

    @Test
    fun `AIR_FORCE mode recommends physical destinations interleaved with missions and handles tech stop or AAR`() = runTest {
        assertEquals(OperationMode.AIR_FORCE, OperationMode.fromId("air_force"))
        assertEquals(OperationMode.AIR_FORCE, OperationMode.fromId("AIR_FORCE"))
        assertTrue(isOperationModeUnlocked(OperationMode.AIR_FORCE))

        val db = AviationRepository(context).loadDatabase()
        val tsa = db.airportByIata["TSA"]!!
        val sin = db.airportByIata["SIN"]!!
        val dxb = db.airportByIata["DXB"]!!
        val f16v = db.aircraftByCode["F16V"]!!
        val c130 = db.aircraftByCode["C130"]!!
        val c17 = db.aircraftByCode["C17"]!!

        // TSA 1h with F-16V recommends real Japanese airfields AND interleaves Taiwan loop + CAP missions
        val feats = AviationEngine.featuredDestinationsMilitary(db, "TSA", f16v, targetMinutes = 60, limit = 12)
        assertTrue(feats.isNotEmpty())
        val realDests = feats.filter { !it.isMilitaryMission }
        val missions = feats.filter { it.isMilitaryMission }
        assertTrue(
            "Expected Japanese destination within 1h for F-16V from TSA, got ${realDests.map { "${it.dest.iata}(${it.dest.iso}:${it.blockMin}m)" }}",
            realDests.any { it.dest.iso == "JP" }
        )
        assertTrue("Expected CIRCUMNAV mission interleaved", missions.any { it.missionType == AviationEngine.MISSION_TYPE_CIRCUMNAV && it.missionTitleZh == "環台巡航" })
        assertTrue("Expected CAP mission interleaved", missions.any { it.missionType == AviationEngine.MISSION_TYPE_CAP })

        // Austere strip compatibility: C-130J & C-17 allowed on size == 1, F-16V blocked
        val smallStrip = db.airports.first { it.size == 1 }
        assertFalse(AviationEngine.isAircraftRouteRunwayCompatible(f16v, smallStrip, tsa))
        assertTrue(AviationEngine.isAircraftRouteRunwayCompatible(c130, smallStrip, tsa))
        assertTrue(AviationEngine.isAircraftRouteRunwayCompatible(c17, smallStrip, tsa))
        assertNull(AviationEngine.planMilitaryItinerary(db, smallStrip, tsa, f16v))
        assertNotNull(AviationEngine.planMilitaryItinerary(db, smallStrip, tsa, c130))

        // Over-range F-16V sortie (TSA -> DXB, ~6,560 km > ferry 4,220 km * 0.92 = 3,882 km)
        val techItin = AviationEngine.planMilitaryItinerary(db, tsa, dxb, f16v, preferAar = false)
        assertNotNull(techItin)
        assertFalse(techItin!!.rangeExceeded)
        assertTrue("Expected base tech stop when preferAar = false", techItin.isTechStop)
        assertFalse(techItin.usesAar)
        assertTrue(techItin.stops in 1..2)
        assertTrue(techItin.layovers.all { it in 30..45 })
        assertEquals(AviationEngine.AIR_FORCE_SEAT_PILOT, AviationEngine.militarySeatValue(f16v, techItin.usesAar))

        // Same sortie with preferAar = true yields nonstop AAR tanker track
        val aarItin = AviationEngine.planMilitaryItinerary(db, tsa, dxb, f16v, preferAar = true)
        assertNotNull(aarItin)
        assertFalse(aarItin!!.rangeExceeded)
        assertEquals(0, aarItin.stops)
        assertTrue(aarItin.usesAar)
        assertTrue(aarItin.aarTankerCount >= 1)
        assertEquals(AviationEngine.AIR_FORCE_SEAT_AAR, AviationEngine.militarySeatValue(f16v, aarItin.usesAar))

        // Non-AAR capable C-130J never reports AAR even if preferAar = true
        val c130Long = AviationEngine.planMilitaryItinerary(db, tsa, sin, c130, preferAar = true)
        assertNotNull(c130Long)
        assertFalse(c130Long!!.usesAar)
        assertEquals(AviationEngine.AIR_FORCE_SEAT_PILOT, AviationEngine.militarySeatValue(c130, c130Long.usesAar))
    }

    @Test
    fun `independent closed-loop and racetrack mission generator never routes origin equal dest into planCorridors`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val tsa = db.airportByIata["TSA"]!!
        val hnd = db.airportByIata["HND"]!!
        val f16v = db.aircraftByCode["F16V"]!!

        // Point-to-point planner strictly rejects origin == dest
        assertNull(AviationEngine.planMilitaryItinerary(db, tsa, tsa, f16v))

        // Taiwan closed-loop perimeter mission
        val twLoop = AviationEngine.buildMilitaryMissionCorridor(tsa, AviationEngine.MISSION_TYPE_CIRCUMNAV, 90, f16v)
        assertTrue(twLoop.isClosedLoop)
        assertEquals("MISSION", twLoop.type)
        assertEquals(0, twLoop.greatCircleKm)
        assertEquals("TSA", twLoop.waypoints.first().ident)
        assertEquals("TSA", twLoop.waypoints.last().ident)
        assertTrue(twLoop.waypoints.size >= 8)
        assertTrue(twLoop.totalKm > 500)
        assertEquals(0.0, twLoop.waypoints.first().fraction, 1e-6)
        assertEquals(1.0, twLoop.waypoints.last().fraction, 1e-6)
        for (i in 1 until twLoop.waypoints.size) {
            assertTrue(twLoop.waypoints[i].fraction >= twLoop.waypoints[i - 1].fraction)
        }

        // CAP Racetrack orbit mission
        val capOrbit = AviationEngine.buildMilitaryMissionCorridor(tsa, AviationEngine.MISSION_TYPE_CAP, 75, f16v)
        assertTrue(capOrbit.isClosedLoop)
        assertTrue(capOrbit.id.startsWith("MISSION-CAP-"))
        assertEquals("TSA", capOrbit.waypoints.first().ident)
        assertEquals("TSA", capOrbit.waypoints.last().ident)
        assertTrue(capOrbit.waypoints.any { it.ident == "IP" })
        assertTrue(capOrbit.waypoints.any { it.ident == "EG" })

        // Non-Taiwan perimeter loop also valid
        val jpLoop = AviationEngine.buildMilitaryMissionCorridor(hnd, AviationEngine.MISSION_TYPE_CIRCUMNAV, 60, f16v)
        assertTrue(jpLoop.isClosedLoop)
        assertEquals("HND", jpLoop.waypoints.first().ident)
        assertEquals("HND", jpLoop.waypoints.last().ident)

        // Full mission itinerary + telemetry physics across all phases
        val itin = AviationEngine.planMilitaryMissionItinerary(tsa, f16v, AviationEngine.MISSION_TYPE_CAP, 75)
        assertTrue(itin.isMilitaryMission)
        assertEquals(OperationMode.AIR_FORCE, itin.operationMode)
        val plan = AviationEngine.buildFlightPlan(
            origin = tsa,
            dest = tsa,
            airline = AviationEngine.AIR_FORCE_AIRLINE,
            aircraft = f16v,
            schedule = itin.legs.single().selectedSchedule!!,
            seat = AviationEngine.AIR_FORCE_SEAT_PILOT,
            corridor = capOrbit,
            baseBlockMin = itin.totalBlockMin,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "CAP patrol focus",
            operationMode = OperationMode.AIR_FORCE,
            missionType = AviationEngine.MISSION_TYPE_CAP
        )
        listOf(0.0, 0.25, 0.5, 0.75, 1.0).forEach { frac ->
            val t = AviationEngine.computeTelemetry(plan, (plan.timeline.totalSec * frac).toInt())
            assertTrue(t.lat.isFinite() && t.lon.isFinite())
        }
    }

    @Test
    fun `boarding pass AIR_FORCE header callsign seat fields and firestore record constraints are valid`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val tsa = db.airportByIata["TSA"]!!
        val okA = db.airportByIata["OKA"]!!
        val f16v = db.aircraftByCode["F16V"]!!
        val c17 = db.aircraftByCode["C17"]!!

        // 1. Fighter pilot sortie -> VIPER 01 / PILOT
        val f16Corr = AviationEngine.planCorridors(db, tsa, okA, cruiseKmh = f16v.cruiseKmh, operationMode = OperationMode.AIR_FORCE).first()
        val f16Plan = AviationEngine.buildFlightPlan(
            origin = tsa,
            dest = okA,
            airline = AviationEngine.AIR_FORCE_AIRLINE,
            aircraft = f16v,
            schedule = AviationEngine.buildMilitaryScheduleSlot(tsa, okA, f16v, 60, "VIPER 01"),
            seat = AviationEngine.AIR_FORCE_SEAT_PILOT,
            corridor = f16Corr,
            baseBlockMin = 60,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Tactical sprint",
            operationMode = OperationMode.AIR_FORCE
        )
        val f16Fields = buildBoardingPassHeaderFields(f16Plan, AppLang.EN)
        assertEquals("VIPER 01", f16Fields.headerTitle)
        assertEquals("VIPER 01", f16Fields.centerFlightLabel)
        assertEquals("PILOT", f16Fields.seatValue)
        assertEquals("NOW", f16Fields.boardingValue)
        assertFalse(f16Fields.isClosedLoop)

        // 2. Strategic airlifter AAR -> REACH 42 / AAR
        val c17Plan = f16Plan.copy(
            aircraft = c17,
            flightNumber = "REACH 42",
            seat = AviationEngine.AIR_FORCE_SEAT_AAR,
            usesAar = true
        )
        val c17Fields = buildBoardingPassHeaderFields(c17Plan, AppLang.ZH_HANT)
        assertEquals("REACH 42", c17Fields.headerTitle)
        assertEquals("REACH 42", c17Fields.centerFlightLabel)
        assertEquals("AAR", c17Fields.seatValue)
        assertTrue(buildItineraryStripText(listOf(c17Plan), AppLang.EN).contains("AAR"))

        // 3. Closed-loop Taiwan mission strip text
        val loopCorr = AviationEngine.buildMilitaryMissionCorridor(tsa, AviationEngine.MISSION_TYPE_CIRCUMNAV, 90, f16v)
        val loopPlan = f16Plan.copy(dest = tsa, corridor = loopCorr, missionType = AviationEngine.MISSION_TYPE_CIRCUMNAV)
        val loopStripZh = buildItineraryStripText(listOf(loopPlan), AppLang.ZH_HANT)
        assertTrue("Expected loop marker in strip: $loopStripZh", loopStripZh.contains("↻") && loopStripZh.contains("環台巡航"))
        assertTrue(buildBoardingPassHeaderFields(loopPlan, AppLang.ZH_HANT).isClosedLoop)

        // 4. Firestore rules compatibility
        val rec = FlightTimerEngine.buildFlightRecord(
            sessionId = 1766826000001L,
            legIndex = 0,
            plan = c17Plan,
            actualWallSec = c17Plan.blockMin * 60,
            status = "arrived",
            lang = AppLang.ZH_HANT,
            completedAtEpochMs = 1766826000001L,
            initialScore = 92
        )
        assertEquals("MIL", rec.airlineIata)
        assertTrue(rec.airlineIata.length <= 4)
        assertEquals("AAR", rec.seat)
        assertTrue(rec.seat.length in 1..6)
        assertTrue(rec.flightNumber.length in 1..24)
        assertTrue(rec.originIata.matches(Regex("^[A-Z]{3}$")))
        assertTrue(rec.destIata.matches(Regex("^[A-Z]{3}$")))
        assertTrue(rec.blockDurationMin in 1..3000)
        assertTrue(rec.distanceKm in 0..45000)
        assertTrue(rec.status in setOf("arrived", "diverted"))
    }

    @Test
    fun `military sorties and closed-loop missions use real local departure ETA and BOARD NOW`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val tsa = db.airportByIata["TSA"]!! // UTC+8
        val dxb = db.airportByIata["DXB"]!! // UTC+4
        val f16v = db.aircraftByCode["F16V"]!!
        val fixedNow = Instant.parse("2026-12-28T07:43:00Z") // 15:43 TSA local

        // 1. Direct/AAR military sortie departs at real local time 15:43
        val aarItin = AviationEngine.planMilitaryItinerary(db, tsa, dxb, f16v, preferAar = true, nowInstant = fixedNow)!!
        val aarSched = aarItin.legs.single().selectedSchedule!!
        assertEquals("15:43", aarSched.dep)
        val (aarArr, aarDayOff) = AviationEngine.computeArrivalLocal("15:43", aarItin.totalBlockMin, tsa.tzOffset, dxb.tzOffset)
        assertEquals(aarArr, aarSched.arr)
        assertEquals(aarDayOff, aarSched.dayOffset)

        // 2. Tech-stop military sortie chains leg departure from previous arrival + turnaround
        val techItin = AviationEngine.planMilitaryItinerary(db, tsa, dxb, f16v, preferAar = false, nowInstant = fixedNow)!!
        assertTrue(techItin.isTechStop)
        assertEquals("15:43", techItin.legs.first().selectedSchedule!!.dep)
        for (i in 0 until techItin.legs.lastIndex) {
            val prevArr = techItin.legs[i].selectedSchedule!!.arr
            val expectedNextDep = AviationEngine.shiftHhMm(prevArr, techItin.layovers[i])
            assertEquals(expectedNextDep, techItin.legs[i + 1].selectedSchedule!!.dep)
        }

        // 3. Closed-loop military mission departs at real local time 15:43
        val missionItin = AviationEngine.planMilitaryMissionItinerary(
            tsa, f16v, AviationEngine.MISSION_TYPE_CIRCUMNAV, 90, nowInstant = fixedNow
        )
        val missionSched = missionItin.legs.single().selectedSchedule!!
        assertEquals("15:43", missionSched.dep)
        val (mArr, mDayOff) = AviationEngine.computeArrivalLocal("15:43", missionItin.totalBlockMin, tsa.tzOffset, tsa.tzOffset)
        assertEquals(mArr, missionSched.arr)
        assertEquals(mDayOff, missionSched.dayOffset)
    }
}
