package com.example

import com.example.data.*
import com.example.i18n.AppLang
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/**
 * Pure JVM unit tests for AviationEngine & AviationModels covering:
 * - Empty datasets, empty carriers, division-by-zero, NaN / Infinity safety
 * - Antipodal slerp, dateline wrapping, offsetPoint termination, hashStr overflow
 * - Metro siblings, 1-stop / 2-stop routing, 10h+ slider balancing
 * - Strict fleet filtering, real & synthetic schedules, timezone/dateline arrival clocks
 * - Airway wind directionality, telemetry physics across all 7 phases, and emergency diversion boundaries
 */
class AviationEngineUnitTest {

    // ---------- Test Fixtures ----------

    private fun airport(
        iata: String,
        lat: Double,
        lon: Double,
        tzOffset: Double = 8.0,
        iso: String = "TW",
        hubScore: Int = 80,
        size: Int = 3,
        city: String = iata,
        zh: String = iata
    ) = Airport(
        iata = iata,
        name = "$city Intl",
        city = city,
        country = iso,
        iso = iso,
        region = "EA",
        lat = lat,
        lon = lon,
        tzOffset = tzOffset,
        tzName = "UTC",
        hubScore = hubScore,
        size = size,
        zh = zh
    )

    private fun airline(
        iata: String,
        iso: String = "TW",
        fleet: List<String> = listOf("A320", "B77W"),
        alliance: String = "",
        routeCount: Int = 50,
        regPrefix: String = "B-",
        ticketPrefix: String = "695"
    ) = Airline(
        iata = iata,
        icao = "${iata}A",
        name = "Air $iata",
        zh = "航空$iata",
        iso = iso,
        region = "EA",
        routeCount = routeCount,
        color = "#008855",
        fleet = fleet,
        intlCapable = true,
        alliance = alliance,
        ticketPrefix = ticketPrefix,
        regPrefix = regPrefix
    )

    private fun aircraft(
        code: String,
        category: String = "narrowbody",
        isProp: Boolean = false,
        cruiseKmh: Int = 835,
        cruiseKts: Int = 450,
        cruiseAltFt: Int = 37000,
        maxRangeKm: Int = 6000,
        climbMin: Int = 16,
        descentMin: Int = 18
    ) = Aircraft(
        code = code,
        name = "Aircraft $code",
        manufacturer = "Test",
        category = category,
        categoryZh = category,
        profileType = code.lowercase(),
        lengthScale = 1.0,
        hasWinglets = !isProp,
        hasMask = false,
        enginesCount = 2,
        isProp = isProp,
        cruiseKmh = cruiseKmh,
        cruiseKts = cruiseKts,
        mach = 0.78,
        cruiseAltFt = cruiseAltFt,
        maxRangeKm = maxRangeKm,
        seats = "180",
        engines = "2x Jet",
        climbMin = climbMin,
        descentMin = descentMin,
        climbDistKm = 150,
        descentDistKm = 180
    )

    private fun emptyDb() = AviationDatabase(
        airports = emptyList(),
        airportByIata = emptyMap(),
        airlines = emptyList(),
        airlineByIata = emptyMap(),
        routes = emptyMap(),
        navaids = emptyList(),
        aircraftList = emptyList(),
        aircraftByCode = emptyMap(),
        airways = emptyList(),
        metroGroups = emptyList(),
        metroByIata = emptyMap(),
        routeEquipmentOverrides = emptyMap(),
        realSchedules = emptyMap(),
        worldPolygons = emptyList(),
        availableAircraftAssets = emptySet(),
        availableLogoPngAssets = emptySet()
    )

    // ---------- 1. Geodesic Math, Antipodes, Dateline, NaN / Infinity ----------

    @Test
    fun `haversine and bearing guard NaN, Infinity, identical points, and dateline crossing`() {
        assertEquals(0.0, AviationEngine.haversineKm(Double.NaN, 121.0, 35.0, 140.0), 0.0)
        assertEquals(0.0, AviationEngine.haversineKm(25.0, Double.POSITIVE_INFINITY, 35.0, 140.0), 0.0)
        assertEquals(0.0, AviationEngine.haversineKm(25.0, 121.0, 25.0, 121.0), 1e-6)

        // Crossing International Date Line (179E -> 179W at 35N is ~182 km, heading East ~90 deg)
        val crossDist = AviationEngine.haversineKm(35.0, 179.0, 35.0, -179.0)
        assertTrue("Expected ~182 km across dateline, got $crossDist", crossDist in 175.0..190.0)
        val crossBrg = AviationEngine.initialBearingDeg(35.0, 179.0, 35.0, -179.0)
        assertTrue("Expected eastward bearing near 90 deg, got $crossBrg", crossBrg in 85.0..95.0)

        // Non-finite bearing returns 0.0 instead of NaN
        assertEquals(0.0, AviationEngine.initialBearingDeg(Double.NaN, 0.0, 10.0, 10.0), 0.0)
        assertEquals(0.0, AviationEngine.initialBearingDeg(0.0, 0.0, Double.NEGATIVE_INFINITY, 10.0), 0.0)
    }

    @Test
    fun `slerpLatLon handles antipodal points and non-finite inputs without NaN`() {
        // Exact equatorial antipodes (0, 0) -> (0, 180)
        val midEq = AviationEngine.slerpLatLon(0.0, 0.0, 0.0, 180.0, 0.5)
        assertTrue("Antipodal lat must be finite", midEq.first.isFinite())
        assertTrue("Antipodal lon must be finite", midEq.second.isFinite())
        // Midpoint of antipodes should be ~10,007 km (quarter circumference) from start
        val halfCircumferenceKm = AviationEngine.haversineKm(0.0, 0.0, midEq.first, midEq.second)
        assertTrue("Expected ~10007 km at f=0.5, got $halfCircumferenceKm", halfCircumferenceKm in 9950.0..10060.0)

        // Polar antipodes (90, 0) -> (-90, 0)
        val midPole = AviationEngine.slerpLatLon(90.0, 0.0, -90.0, 0.0, 0.5)
        assertTrue(midPole.first.isFinite() && midPole.second.isFinite())
        assertEquals(0.0, midPole.first, 1.0)

        // Near-antipodal real pair (Taipei vs Paraguay)
        val samples = AviationEngine.sampleGreatCircle(25.08, 121.23, -25.08, -58.77, steps = 20)
        assertEquals(21, samples.size)
        samples.forEach { (lat, lon) ->
            assertTrue("lat must be finite: $lat", lat.isFinite() && lat in -90.0..90.0)
            assertTrue("lon must be finite: $lon", lon.isFinite() && lon in -180.0..180.0)
        }

        // Non-finite f or coordinates must never return NaN
        val badF = AviationEngine.slerpLatLon(25.0, 121.0, 35.0, 140.0, Double.NaN)
        assertTrue(badF.first.isFinite() && badF.second.isFinite())
        val badCoord = AviationEngine.slerpLatLon(Double.NaN, Double.POSITIVE_INFINITY, 35.0, 140.0, 0.5)
        assertTrue(badCoord.first.isFinite() && badCoord.second.isFinite())
    }

    @Test
    fun `offsetPoint terminates on infinite inputs and wraps longitude across dateline`() {
        val infRes = AviationEngine.offsetPoint(25.0, Double.POSITIVE_INFINITY, 90.0, 500.0)
        assertTrue(infRes.first.isFinite() && infRes.second.isFinite())

        val nanRes = AviationEngine.offsetPoint(Double.NaN, 121.0, Double.NaN, Double.POSITIVE_INFINITY)
        assertTrue(nanRes.first.isFinite() && nanRes.second.isFinite())

        // Offset eastward across +180 dateline wraps cleanly into (-180, 0)
        val wrapped = AviationEngine.offsetPoint(35.0, 179.0, 90.0, 300.0)
        assertTrue("Expected wrapped western longitude, got ${wrapped.second}", wrapped.second in -180.0..-170.0)
        assertTrue(wrapped.first in -82.0..82.0)
    }

    @Test
    fun `hashStr and generatePnr never produce negative indices or crash`() {
        val seeds = listOf("", "A", "TPE-NRT", "BR 198-TPE-NRT-01A", "long".repeat(500))
        for (s in seeds) {
            val h = AviationEngine.hashStr(s)
            assertTrue("hashStr must be non-negative for '$s', got $h", h >= 0)
            val pnr = AviationEngine.generatePnr(s)
            assertEquals(6, pnr.length)
        }
        assertEquals("N", AviationEngine.compassDir(0))
        assertEquals("N", AviationEngine.compassDir(360))
        assertEquals("W", AviationEngine.compassDir(-90))
    }

    // ---------- 2. Empty Database & Boundary Inputs ----------

    @Test
    fun `empty database and invalid limits never crash across all engine entry points`() {
        val db = emptyDb()
        assertTrue(AviationEngine.searchAirports(db, "").isEmpty())
        assertTrue(AviationEngine.searchAirports(db, "TPE", limit = 0).isEmpty())
        assertTrue(AviationEngine.searchAirports(db, "TPE", limit = -5).isEmpty())
        assertTrue(AviationEngine.getMetroSiblings(db, "TPE").isEmpty())
        assertTrue(AviationEngine.featuredDestinations(db, "TPE", 120).isEmpty())
        assertTrue(AviationEngine.featuredDestinations(db, "TPE", 120, limit = -1).isEmpty())
        assertTrue(AviationEngine.findItineraries(db, "TPE", "NRT").isEmpty())
        assertTrue(AviationEngine.findItineraries(db, "TPE", "TPE").isEmpty())
        assertTrue(AviationEngine.findNearestDiversionAirports(db, 25.0, 121.0, emptySet()).isEmpty())
        assertTrue(AviationEngine.findNearestDiversionAirports(db, Double.NaN, 121.0, emptySet()).isEmpty())
        assertTrue(AviationEngine.findNearestDiversionAirports(db, 25.0, 121.0, emptySet(), limit = -3).isEmpty())

        val tpe = airport("TPE", 25.08, 121.23)
        val nrt = airport("NRT", 35.76, 140.39, tzOffset = 9.0, iso = "JP")
        assertTrue(AviationEngine.getAircraftForCarrierAndRoute(db, "BR", tpe, nrt).isEmpty())
        val corridors = AviationEngine.planCorridors(db, tpe, nrt)
        assertTrue("planCorridors must still produce great-circle fallback on empty DB", corridors.isNotEmpty())
        val scheds = AviationEngine.getSchedulesForRoute(db, "BR", tpe, nrt, 0)
        assertTrue(scheds.isNotEmpty())
    }

    // ---------- 3. Timezone, Fractional Offset & Cross-Dateline Arrival Clocks ----------

    @Test
    fun `computeArrivalLocal and tzLabel handle dateline crossings, fractional offsets, and NaN`() {
        // Cross dateline eastbound: TPE (UTC+8) 23:55 + 12h -> LAX (UTC-8) 19:55 same day (0)
        assertEquals("19:55" to 0, AviationEngine.computeArrivalLocal("23:55", 720, 8.0, -8.0))

        // Arrive yesterday: AKL (UTC+12) 08:00 + 5h -> PPT (UTC-10) 15:00 (-1)
        assertEquals("15:00" to -1, AviationEngine.computeArrivalLocal("08:00", 300, 12.0, -10.0))

        // Skip a full calendar day: LAX (UTC-8) 22:30 + 15h -> SYD (UTC+10) 07:30 (+2)
        assertEquals("07:30" to 2, AviationEngine.computeArrivalLocal("22:30", 900, -8.0, 10.0))

        // Fractional offsets: TPE (+8) 10:00 + 6h30m -> KTM (+5.75) 14:15 (0)
        assertEquals("14:15" to 0, AviationEngine.computeArrivalLocal("10:00", 390, 8.0, 5.75))

        // Non-finite timezones & malformed time strings never throw IllegalArgumentException
        val nanTz = AviationEngine.computeArrivalLocal("bad", -30, Double.NaN, Double.POSITIVE_INFINITY)
        assertEquals("08:00" to 0, nanTz)

        // Airport.tzLabel formatting for half/quarter/negative/NaN offsets
        assertEquals("UTC+8", airport("TPE", 0.0, 0.0, tzOffset = 8.0).tzLabel())
        assertEquals("UTC+5:30", airport("DEL", 0.0, 0.0, tzOffset = 5.5).tzLabel())
        assertEquals("UTC+5:45", airport("KTM", 0.0, 0.0, tzOffset = 5.75).tzLabel())
        assertEquals("UTC-3:30", airport("YYT", 0.0, 0.0, tzOffset = -3.5).tzLabel())
        assertEquals("UTC+0", airport("BAD", 0.0, 0.0, tzOffset = Double.NaN).tzLabel())
        assertEquals("UTC+5:30", airport("FLT", 0.0, 0.0, tzOffset = 5.4999999).tzLabel())
    }

    // ---------- 4. 2-Stop Empty Carriers, Short-Haul Detour & Same-Carrier Alignment ----------

    @Test
    fun `findItineraries survives empty carriers on 2-stop legs and aligns shared carriers on 1-stop`() {
        val a = airport("AAA", 25.0, 121.0, iso = "TW", hubScore = 70)
        val h1 = airport("HH1", 26.0, 122.0, iso = "TW", hubScore = 90)
        val h2 = airport("HH2", 27.0, 123.0, iso = "JP", hubScore = 85)
        val h3 = airport("HH3", 27.5, 123.5, iso = "JP", hubScore = 80)
        val b = airport("BBB", 28.0, 124.0, iso = "JP", hubScore = 75)

        val alTw = airline("TW", iso = "TW", alliance = "Star", routeCount = 100)
        val alJp = airline("JP", iso = "JP", alliance = "Star", routeCount = 100)

        // HH2->BBB has empty carriers (must be skipped without throwing NoSuchElementException);
        // HH3->BBB has valid carriers so AAA->HH1->HH3->BBB succeeds cleanly.
        val db = emptyDb().copy(
            airports = listOf(a, h1, h2, h3, b),
            airportByIata = listOf(a, h1, h2, h3, b).associateBy { it.iata },
            airlines = listOf(alTw, alJp),
            airlineByIata = listOf(alTw, alJp).associateBy { it.iata },
            routes = mapOf(
                "AAA" to mapOf("HH1" to RouteInfo(60, listOf("TW"))),
                "HH1" to mapOf(
                    "HH2" to RouteInfo(70, listOf("TW")),
                    "HH3" to RouteInfo(80, listOf("TW", "JP"))
                ),
                "HH2" to mapOf("BBB" to RouteInfo(60, emptyList())),
                "HH3" to mapOf("BBB" to RouteInfo(65, listOf("JP")))
            )
        )

        val twoStop = AviationEngine.findItineraries(db, "AAA", "BBB")
        assertEquals(1, twoStop.size)
        assertEquals(2, twoStop.first().stops)
        assertEquals(listOf("HH1", "HH3"), twoStop.first().viaIatas)
        assertEquals("Star", twoStop.first().sharedAlliance)

        // 1-stop shared carrier alignment: both legs should default to the same shared airline
        val dbOneStop = db.copy(
            routes = mapOf(
                "AAA" to mapOf("HH1" to RouteInfo(60, listOf("TW", "JP"))),
                "HH1" to mapOf("BBB" to RouteInfo(90, listOf("TW", "JP")))
            )
        )
        val oneStop = AviationEngine.findItineraries(dbOneStop, "AAA", "BBB")
        assertEquals(1, oneStop.size)
        assertTrue(oneStop.first().sameCarrier)
        assertEquals(
            "When sameCarrier is true, leg 2 default carrier must match leg 1",
            oneStop.first().legs[0].selectedCarrier,
            oneStop.first().legs[1].selectedCarrier
        )

        // 2-stop 3-leg shared alliance set intersection: legs 1 & 2 share Star + SkyTeam, leg 3 only has SkyTeam
        val alSky1 = airline("S1", iso = "TW", alliance = "SkyTeam", routeCount = 90)
        val alSky2 = airline("S2", iso = "JP", alliance = "SkyTeam", routeCount = 90)
        val dbMultiAlliance = db.copy(
            airlines = listOf(alTw, alJp, alSky1, alSky2),
            airlineByIata = listOf(alTw, alJp, alSky1, alSky2).associateBy { it.iata },
            routes = mapOf(
                "AAA" to mapOf("HH1" to RouteInfo(60, listOf("TW", "S1"))),
                "HH1" to mapOf("HH3" to RouteInfo(80, listOf("TW", "S1"))),
                "HH3" to mapOf("BBB" to RouteInfo(65, listOf("S2")))
            )
        )
        val multiAllianceTwoStop = AviationEngine.findItineraries(dbMultiAlliance, "AAA", "BBB")
        assertEquals(1, multiAllianceTwoStop.size)
        assertEquals("SkyTeam", multiAllianceTwoStop.first().sharedAlliance)
    }

    // ---------- 5. Featured Destinations: 8h+ Slot Backfill & Sibling Fallback Dedup ----------

    @Test
    fun `featuredDestinations backfills unused connecting slots at 8h+ and deduplicates sibling fallbacks`() {
        val orig = airport("ORG", 25.0, 121.0, hubScore = 95)
        val sib = airport("SIB", 25.1, 121.5, hubScore = 70)
        val directs = (1..8).map { i ->
            airport("D0$i", 40.0 + i, -120.0 + i, tzOffset = -8.0, iso = "US", hubScore = 90 - i)
        }
        val hub = airport("HUB", 35.0, 140.0, tzOffset = 9.0, iso = "JP", hubScore = 95, size = 3)
        val connDest = airport("CN1", 45.0, -110.0, tzOffset = -7.0, iso = "US", hubScore = 88)

        val metro = MetroGroup("TestCity", "TestCity", listOf("ORG", "SIB"))
        val origRoutes = buildMap<String, RouteInfo> {
            directs.forEach { d -> put(d.iata, RouteInfo(600, listOf("BR"))) }
            put("HUB", RouteInfo(180, listOf("BR")))
        }
        val sibRoutes = mapOf("D01" to RouteInfo(610, listOf("BR")), "EMPTY" to RouteInfo(600, emptyList()))
        val hubRoutes = mapOf("CN1" to RouteInfo(340, listOf("BR")))

        val allAps = listOf(orig, sib, hub, connDest) + directs
        val db = emptyDb().copy(
            airports = allAps,
            airportByIata = allAps.associateBy { it.iata },
            routes = mapOf("ORG" to origRoutes, "SIB" to sibRoutes, "HUB" to hubRoutes),
            metroGroups = listOf(metro),
            metroByIata = mapOf("ORG" to metro, "SIB" to metro)
        )

        // At 10h (600m) with limit=8: 8 directs + only 1 connecting -> must return ALL 8 slots (7 directs + 1 conn), NOT 5!
        val feats = AviationEngine.featuredDestinations(db, "ORG", 600, limit = 8)
        assertEquals("Should fill full limit when directs can backfill unused conn quota", 8, feats.size)
        assertEquals(1, feats.count { it.isConnecting })
        assertEquals(7, feats.count { !it.isConnecting })

        // Closest fallback (target=30m, none in window) must not duplicate D01 from both ORG and SIB
        val fallback = AviationEngine.featuredDestinations(db, "ORG", 30, limit = 8)
        assertTrue(fallback.all { it.isClosestFallback })
        assertEquals(
            "Fallback destinations must be deduplicated across metro siblings",
            fallback.size,
            fallback.map { it.dest.iata }.distinct().size
        )
    }

    // ---------- 6. Strict Fleet & Airway Wind Polarity ----------

    @Test
    fun `getAircraftForCarrierAndRoute filters range and handles empty airline fleet`() {
        val prop = aircraft("AT76", category = "turboprop", isProp = true, maxRangeKm = 1500, cruiseKts = 275)
        val narrow = aircraft("A320", category = "narrowbody", maxRangeKm = 6300)
        val wide = aircraft("B77W", category = "widebody", maxRangeKm = 13600)

        val emptyFleetCarrier = airline("EM", fleet = emptyList())
        val mixedCarrier = airline("MX", fleet = listOf("AT76", "A320", "B77W"))
        val tpe = airport("TPE", 25.08, 121.23)
        val lax = airport("LAX", 33.94, -118.41, tzOffset = -8.0, iso = "US")

        val db = emptyDb().copy(
            airlines = listOf(emptyFleetCarrier, mixedCarrier),
            airlineByIata = mapOf("EM" to emptyFleetCarrier, "MX" to mixedCarrier),
            aircraftList = listOf(prop, narrow, wide),
            aircraftByCode = mapOf("AT76" to prop, "A320" to narrow, "B77W" to wide)
        )

        // Transpacific (~10,900 km): only B77W is in range for MX
        val longHaul = AviationEngine.getAircraftForCarrierAndRoute(db, "MX", tpe, lax)
        assertEquals(listOf("B77W"), longHaul.map { it.code })

        // Airline with empty fleet falls back cleanly to A320 instead of crashing or returning empty
        val fallbackFleet = AviationEngine.getAircraftForCarrierAndRoute(db, "EM", tpe, lax)
        assertEquals(listOf("A320"), fallbackFleet.map { it.code })
    }

    @Test
    fun `planCorridors flips oceanic wind direction westbound and excludes domestic TW airways on intl routes`() {
        val tpe = airport("TPE", 25.08, 121.23, iso = "TW")
        val sfo = airport("SFO", 37.62, -122.38, tzOffset = -8.0, iso = "US")
        val hkg = airport("HKG", 22.31, 113.92, tzOffset = 8.0, iso = "HK")

        val pacots = PublishedAirway(
            id = "PACOTS-T1",
            name = "PACOTS T1",
            nameEn = "PACOTS T1",
            region = "PAC",
            type = "NAT",
            windMin = -22,
            desc = "Eastbound jet",
            descEn = "Eastbound jet",
            waypoints = listOf(
                Waypoint("38N150E", "Fix1", 38.0, 150.0, "NAT"),
                Waypoint("46N180E", "Fix2", 46.0, 180.0, "NAT"),
                Waypoint("45N160W", "Fix3", 45.0, -160.0, "NAT")
            )
        )
        val twDomestic = PublishedAirway(
            id = "W6",
            name = "W6 Domestic",
            nameEn = "W6 Domestic",
            region = "TW",
            type = "ATS",
            windMin = 0,
            desc = "Domestic",
            descEn = "Domestic",
            waypoints = listOf(
                Waypoint("HLG", "Houlong", 24.64, 120.78, "VOR"),
                Waypoint("MKG", "Magong", 23.56, 119.63, "VOR")
            )
        )
        val db = emptyDb().copy(airways = listOf(pacots, twDomestic))

        val eastCorr = AviationEngine.planCorridors(db, tpe, sfo).firstOrNull { it.id == "PACOTS-T1" }
        val westCorr = AviationEngine.planCorridors(db, sfo, tpe).firstOrNull { it.id == "PACOTS-T1" }
        assertNotNull("Expected PACOTS-T1 eastbound", eastCorr)
        assertNotNull("Expected PACOTS-T1 westbound", westCorr)
        assertTrue("Eastbound PACOTS should have negative tailwind windMin", eastCorr!!.windMin < 0)
        assertTrue("Westbound PACOTS must flip to positive headwind windMin", westCorr!!.windMin > 0)

        // TPE -> HKG (> 600km international) must NOT match region="TW" domestic W6
        val hkgCorridors = AviationEngine.planCorridors(db, tpe, hkg)
        assertTrue("Domestic TW airway W6 must not match international TPE->HKG", hkgCorridors.none { it.id == "W6" })

        // Identical coordinates (divert-to-origin edge case) must still produce valid corridor with final fraction == 1.0
        val zeroDist = AviationEngine.planCorridors(db, tpe, tpe)
        assertTrue(zeroDist.isNotEmpty())
        assertEquals(1.0, zeroDist.first().waypoints.last().fraction, 1e-6)
    }

    // ---------- 7. Telemetry Physics, Slow Prop Speed Monotonicity & Arrival Heading ----------

    @Test
    fun `telemetry preserves final approach heading at arrival and keeps slow aircraft climb speed monotonic`() {
        val origin = airport("AAA", 25.0, 121.0)
        val dest = airport("BBB", 25.0, 124.0) // Due East (~90 deg)
        val slowProp = aircraft(
            code = "C172",
            category = "turboprop",
            isProp = true,
            cruiseKmh = 222,
            cruiseKts = 120,
            cruiseAltFt = 10000,
            climbMin = -5, // Negative climbMin must be safely clamped to 0
            descentMin = 8
        )
        val al = airline("GA", fleet = listOf("C172"))
        val corridor = AviationEngine.planCorridors(emptyDb(), origin, dest).first()
        val sched = ScheduleSlot("GA 101", "08:00", "09:00", 0, "C172", "T1", "A1", false)
        val plan = AviationEngine.buildFlightPlan(
            origin = origin,
            dest = dest,
            airline = al,
            aircraft = slowProp.copy(climbMin = 6),
            schedule = sched,
            seat = "12A",
            corridor = corridor,
            baseBlockMin = 60,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = ""
        )

        // Check takeoff speed starts BELOW cruise speed (120 kts) and accelerates monotonically
        val tTakeoffStart = AviationEngine.computeTelemetry(plan, plan.timeline.taxiOutEnd + 1)
        val tTakeoffEnd = AviationEngine.computeTelemetry(plan, plan.timeline.takeoffEnd - 1)
        assertEquals(FlightPhase.TAKEOFF, tTakeoffStart.phase)
        assertTrue(
            "Slow aircraft climb speed should increase (${tTakeoffStart.groundSpeedKts} -> ${tTakeoffEnd.groundSpeedKts})",
            tTakeoffStart.groundSpeedKts <= tTakeoffEnd.groundSpeedKts && tTakeoffEnd.groundSpeedKts <= 120
        )

        // Check arrived heading stays East (~90 deg) instead of snapping to 0 deg North
        val tArrived = AviationEngine.computeTelemetry(plan, plan.timeline.totalSec)
        assertEquals(FlightPhase.ARRIVED, tArrived.phase)
        assertTrue(
            "Expected arrival heading near 90 deg East, got ${tArrived.headingDeg}",
            abs(tArrived.headingDeg - 90) <= 5
        )

        // Check negative climbMin/descentMin doesn't invert timeline
        val safePlan = AviationEngine.buildFlightPlan(
            origin = origin,
            dest = dest,
            airline = al,
            aircraft = slowProp,
            schedule = sched,
            seat = "01A",
            corridor = corridor,
            baseBlockMin = 5, // Below 15m -> clamped to 15m
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = ""
        )
        assertEquals(15, safePlan.blockMin)
        assertEquals("FIRST CLASS", safePlan.cabin)
        assertTrue(safePlan.timeline.taxiOutEnd <= safePlan.timeline.takeoffEnd)
        assertTrue(safePlan.timeline.takeoffEnd <= safePlan.timeline.cruiseEnd)
        assertTrue(safePlan.timeline.cruiseEnd <= safePlan.timeline.descentEnd)
        assertTrue(safePlan.timeline.descentEnd <= safePlan.timeline.taxiInEnd)
    }

    // ---------- 8. Emergency Diversion Mid-Ocean Large-Runway Safety ----------

    @Test
    fun `diversion mid-ocean fallback prioritizes large runway hubs over closer tiny airstrips`() {
        // Plane in mid-ocean at (0, 0); both airports are > 2400 km away so fallback triggers
        val tinyStrip = airport("TNY", 0.0, 25.0, size = 1, hubScore = 10)   // ~2780 km
        val majorHub = airport("MAJ", 0.0, 30.0, size = 3, hubScore = 95)    // ~3335 km
        val deadBase = airport("DED", 0.0, 22.0, size = 3, hubScore = 50)    // ~2445 km, empty carriers!

        val db = emptyDb().copy(
            airports = listOf(tinyStrip, majorHub, deadBase),
            airportByIata = mapOf("TNY" to tinyStrip, "MAJ" to majorHub, "DED" to deadBase),
            routes = mapOf(
                "TNY" to mapOf("MAJ" to RouteInfo(90, listOf("GA"))),
                "MAJ" to mapOf("TNY" to RouteInfo(90, listOf("BR"))),
                "DED" to mapOf("MAJ" to RouteInfo(90, emptyList()))
            )
        )

        val largePlaneDiverts = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = 0.0,
            lon = 0.0,
            excludeIatas = emptySet(),
            cruiseKmh = 900,
            limit = 3,
            needLargeRunway = true
        )
        assertEquals(listOf("MAJ"), largePlaneDiverts.map { it.airport.iata })

        val smallPlaneDiverts = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = 0.0,
            lon = 0.0,
            excludeIatas = emptySet(),
            cruiseKmh = 500,
            limit = 3,
            needLargeRunway = false
        )
        assertEquals(listOf("TNY", "MAJ"), smallPlaneDiverts.map { it.airport.iata })
        assertTrue("Airport with only empty-carrier routes must be excluded", smallPlaneDiverts.none { it.airport.iata == "DED" })
    }
}
