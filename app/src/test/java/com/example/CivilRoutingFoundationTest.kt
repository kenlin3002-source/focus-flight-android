package com.example

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.timer.*
import com.example.ui.FocusFlightViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/**
 * Tests for Issue #17 (Phase 1):
 * - 2h featured destination scoring favors target duration over mega-hub / carrier count
 * - Decoupled passport homeBase vs commercial departure hub (no silent overwrite of KBP)
 * - Global 5,467-airport displayCity(ZH_HANT) localization audit (CLT, RKV, SHJ, BWN, etc.)
 * - Boundary scenarios: PBH, RKV, KBP, HNL
 * - Real aircraft cruiseKmh detour time delta & corridor.totalKm range validation
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CivilRoutingFoundationTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun testAirport(
        iata: String,
        lat: Double,
        lon: Double,
        iso: String = "TW",
        country: String = "Taiwan",
        hubScore: Int = 50,
        size: Int = 3,
        city: String = iata,
        zh: String = ""
    ) = Airport(
        iata = iata,
        name = "$city Airport",
        city = city,
        country = country,
        iso = iso,
        region = "EA",
        lat = lat,
        lon = lon,
        tzOffset = 8.0,
        tzName = "UTC+8",
        hubScore = hubScore,
        size = size,
        zh = zh
    )

    private fun testAircraft(code: String, cruiseKmh: Int, maxRangeKm: Int, isProp: Boolean = false) = Aircraft(
        code = code,
        name = "Test $code",
        manufacturer = "Test",
        category = if (isProp) "turboprop" else "narrowbody",
        categoryZh = code,
        profileType = code.lowercase(),
        lengthScale = 1.0,
        hasWinglets = !isProp,
        hasMask = false,
        enginesCount = 2,
        isProp = isProp,
        cruiseKmh = cruiseKmh,
        cruiseKts = (cruiseKmh / 1.852).toInt(),
        mach = if (isProp) 0.42 else 0.80,
        cruiseAltFt = if (isProp) 22000 else 37000,
        maxRangeKm = maxRangeKm,
        seats = "150",
        engines = "2x Engine",
        climbMin = 15,
        descentMin = 15,
        climbDistKm = 120,
        descentDistKm = 150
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

    private val noOpService = object : FlightTimerServiceController {
        override fun startOrSync(summary: FlightNotificationSummary) = Unit
        override fun stop() = Unit
        override fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang) = Unit
        override fun cancelArrivalNotification() = Unit
    }

    @Test
    fun `featuredDestinations favors exact duration over hubScore and caps carrier bonus at 5`() {
        val origin = testAirport("ORG", 35.0, 0.0, iso = "GB", country = "United Kingdom", hubScore = 300)
        val exactSmall = testAirport("EXA", 36.0, 1.0, iso = "GB", country = "United Kingdom", hubScore = 30)
        val megaOff = testAirport("MGA", 37.0, 2.0, iso = "GB", country = "United Kingdom", hubScore = 900)
        val fiveCarriers = testAirport("C05", 38.0, 3.0, iso = "GB", country = "United Kingdom", hubScore = 100)
        val twentyCarriers = testAirport("C20", 39.0, 4.0, iso = "GB", country = "United Kingdom", hubScore = 100)

        val aps = listOf(origin, exactSmall, megaOff, fiveCarriers, twentyCarriers)
        val db = emptyDb().copy(
            airports = aps,
            airportByIata = aps.associateBy { it.iata },
            routes = mapOf(
                "ORG" to mapOf(
                    "EXA" to RouteInfo(120, listOf("A1")),
                    "MGA" to RouteInfo(140, (1..10).map { "C$it" }),
                    "C05" to RouteInfo(120, (1..5).map { "A$it" }),
                    "C20" to RouteInfo(120, (1..20).map { "B$it" })
                )
            )
        )

        val feats = AviationEngine.featuredDestinations(db, "ORG", 120, limit = 10)
        val byCode = feats.associateBy { it.dest.iata }

        assertTrue(
            "Exact 120m small airport must outrank 20m-off mega hub (${byCode["EXA"]!!.score} vs ${byCode["MGA"]!!.score})",
            byCode["EXA"]!!.score > byCode["MGA"]!!.score
        )
        assertEquals(
            "Carrier count bonus must be capped at 5 carriers",
            byCode["C05"]!!.score,
            byCode["C20"]!!.score,
            1e-6
        )
    }

    @Test
    fun `real dataset 2h recommendations favor tight duration and remain 100 percent real routes`() = runTest {
        val db = AviationRepository(context).loadCoreDatabase()

        val kef2h = AviationEngine.featuredDestinations(db, "KEF", 120, limit = 8)
        assertTrue(kef2h.isNotEmpty())
        assertEquals("KEF@120m should rank closer KUS (110m) first over EDI (140m)", "KUS", kef2h.first().dest.iata)
        kef2h.forEach { feat ->
            assertFalse(feat.isConnecting)
            assertNotNull("Route must exist in routes.json", db.routes[feat.origin.iata]?.get(feat.dest.iata))
        }

        val tpe2h = AviationEngine.featuredDestinations(db, "TPE", 120, limit = 8)
        assertEquals("HKG", tpe2h.first().dest.iata)
        val cjuIdx = tpe2h.indexOfFirst { it.dest.iata == "CJU" }
        val pvgIdx = tpe2h.indexOfFirst { it.dest.iata == "PVG" }
        assertTrue("Exact 120m CJU should rank ahead of 5m-off PVG", cjuIdx in 0 until pvgIdx)
        tpe2h.forEach { feat ->
            assertNotNull(db.routes[feat.origin.iata]?.get(feat.dest.iata))
        }
    }

    @Test
    fun `all 5467 airports have clean displayCity in ZH_HANT without country-country duplication`() = runTest {
        val db = AviationRepository(context).loadCoreDatabase()
        assertEquals(5467, db.airports.size)

        val cityStateIsos = setOf("HK", "SG", "MO", "MC", "GI", "VA")
        val knownCountryTokens = setOf(
            "台灣", "臺灣", "中國", "日本", "韓國", "美國", "英國", "法國", "德國",
            "澳洲", "加拿大", "泰國", "越南", "菲律賓", "印尼", "馬來西亞", "冰島", "阿聯酋", "阿拉伯聯合大公國"
        )

        for (ap in db.airports) {
            val cityZh = ap.displayCity(AppLang.ZH_HANT)
            val cityEn = ap.displayCity(AppLang.EN)
            val countryZh = OnboardingGeoCatalog.resolveCountryNameZh(ap.country, ap.iso)

            assertTrue("Blank ZH city for ${ap.iata}", cityZh.isNotBlank())
            assertTrue("Blank EN city for ${ap.iata}", cityEn.isNotBlank())

            val isCityState = ap.iso.uppercase() in cityStateIsos ||
                ap.city.trim().equals(ap.country.trim(), ignoreCase = true)

            if (!isCityState) {
                assertNotEquals(
                    "Airport ${ap.iata} (${ap.city}, ${ap.country}) must not leak countryZh '$countryZh'",
                    countryZh,
                    cityZh
                )
                assertFalse(
                    "Airport ${ap.iata} (${ap.city}, ${ap.country}) leaked known country token '$cityZh'",
                    cityZh in knownCountryTokens
                )
            }

            // Combined subtitle must never be "國名 · 國名"
            val subtitle = if (cityZh.equals(countryZh, ignoreCase = true)) cityZh else "$cityZh · $countryZh"
            assertFalse("Duplicate subtitle for ${ap.iata}: $subtitle", subtitle == "$countryZh · $countryZh")
        }

        // Spot checks
        assertEquals("Charlotte", db.airportByIata["CLT"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("Reykjavik", db.airportByIata["RKV"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("Sharjah", db.airportByIata["SHJ"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("Hsinchu", db.airportByIata["HSZ"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("Bandar Seri Begawan", db.airportByIata["BWN"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("台北", db.airportByIata["TPE"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("上海", db.airportByIata["PVG"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("杜拜", db.airportByIata["DXB"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("香港", db.airportByIata["HKG"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("新加坡", db.airportByIata["SIN"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("澳門", db.airportByIata["MFM"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("Paro", db.airportByIata["PBH"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("Kiev/Kyiv", db.airportByIata["KBP"]!!.displayCity(AppLang.ZH_HANT))
        assertEquals("檀香山", db.airportByIata["HNL"]!!.displayCity(AppLang.ZH_HANT))
    }

    @Test
    fun `PBH, RKV, KBP, and HNL boundaries behave honestly with zero fake routes`() = runTest {
        val db = AviationRepository(context).loadCoreDatabase()

        // PBH @ 120m: real direct flight DEL (140m) exists inside window
        assertTrue(AviationEngine.hasOutboundCommercialRoutes(db, "PBH"))
        val pbhWin = AviationEngine.inspectDirectWindow(db, "PBH", 120)
        assertTrue(pbhWin.hasDirectInWindow)
        val pbhFeats = AviationEngine.featuredDestinations(db, "PBH", 120, limit = 8)
        assertTrue(pbhFeats.any { it.dest.iata == "DEL" && !it.isConnecting })

        // RKV @ 120m: only domestic flights (<= 65m), honest closest fallback
        assertTrue(AviationEngine.hasOutboundCommercialRoutes(db, "RKV"))
        val rkvWin = AviationEngine.inspectDirectWindow(db, "RKV", 120)
        assertFalse(rkvWin.hasDirectInWindow)
        assertEquals("EGS", rkvWin.nearestShorterDirect?.dest?.iata)
        assertEquals(65, rkvWin.nearestShorterDirect?.blockMin)
        assertNull(rkvWin.nearestLongerDirect)
        val rkvFeats = AviationEngine.featuredDestinations(db, "RKV", 120, limit = 8)
        assertTrue(rkvFeats.isNotEmpty())
        assertEquals("EGS", rkvFeats.first().dest.iata)
        rkvFeats.forEach { feat ->
            assertTrue("Expected isClosestFallback for RKV@120m: $feat", feat.isClosestFallback)
            if (!feat.isConnecting) {
                assertNotNull(db.routes["RKV"]?.get(feat.dest.iata))
            } else {
                val via = feat.viaIata!!
                assertNotNull("Missing leg 1 RKV->$via", db.routes["RKV"]?.get(via))
                assertNotNull("Missing leg 2 $via->${feat.dest.iata}", db.routes[via]?.get(feat.dest.iata))
            }
        }

        // KBP: zero outbound commercial routes, nearest commercial hub found honestly
        assertFalse(AviationEngine.hasOutboundCommercialRoutes(db, "KBP"))
        val kbp = db.airportByIata["KBP"]!!
        val nearestToKbp = AviationEngine.findNearestCommercialHub(db, kbp)
        assertNotNull(nearestToKbp)
        assertTrue(nearestToKbp!!.distKm > 0)
        assertTrue(AviationEngine.hasOutboundCommercialRoutes(db, nearestToKbp.airport.iata))

        // HNL @ 120m: island geography — no nonstop in 2h window, honest short (JHM 60m) & long (CXI 200m) hints
        assertTrue(AviationEngine.hasOutboundCommercialRoutes(db, "HNL"))
        val hnlWin = AviationEngine.inspectDirectWindow(db, "HNL", 120)
        assertFalse(hnlWin.hasDirectInWindow)
        assertEquals("JHM", hnlWin.nearestShorterDirect?.dest?.iata)
        assertEquals(60, hnlWin.nearestShorterDirect?.blockMin)
        assertEquals("CXI", hnlWin.nearestLongerDirect?.dest?.iata)
        assertEquals(200, hnlWin.nearestLongerDirect?.blockMin)

        val hnlFeats = AviationEngine.featuredDestinations(db, "HNL", 120, limit = 8)
        hnlFeats.forEach { feat ->
            if (!feat.isConnecting) {
                assertNotNull(db.routes[feat.origin.iata]?.get(feat.dest.iata))
            } else {
                val via = feat.viaIata!!
                assertNotNull(db.routes[feat.origin.iata]?.get(via))
                assertNotNull(db.routes[via]?.get(feat.dest.iata))
            }
        }
    }

    @Test
    fun `corridor detour time delta and range check use actual aircraft cruiseKmh and corridor totalKm`() {
        val origin = testAirport("AAA", 25.0, 121.0, hubScore = 90)
        val dest = testAirport("BBB", 25.0, 126.0, hubScore = 90) // ~504 km east
        val detour = PublishedAirway(
            id = "DET-1",
            name = "Detour 1",
            nameEn = "Detour 1",
            region = "EA",
            type = "ATS",
            windMin = 0,
            desc = "North bend",
            descEn = "North bend",
            waypoints = listOf(
                Waypoint("W1", "W1", 26.2, 122.5, "WPT"),
                Waypoint("W2", "W2", 26.2, 124.5, "WPT")
            )
        )
        val db = emptyDb().copy(airways = listOf(detour))

        val propCorr = AviationEngine.planCorridors(db, origin, dest, cruiseKmh = 338).first { it.id == "DET-1" }
        val jetCorr = AviationEngine.planCorridors(db, origin, dest, cruiseKmh = 910).first { it.id == "DET-1" }
        assertTrue(
            "Slow turboprop (${propCorr.distDeltaMin}m) must take longer on detour than jet (${jetCorr.distDeltaMin}m)",
            propCorr.distDeltaMin > jetCorr.distDeltaMin
        )
        // Verify unclipped slow-prop detour math on a 250 km extra distance (250 / 338 * 60 = 44m > old 28m cap)
        assertEquals(44, AviationEngine.computeDetourDeltaMin(250.0, 338))
        assertEquals(16, AviationEngine.computeDetourDeltaMin(250.0, 910))

        // Range validation against actual corridor.totalKm vs great-circle distance
        val gcKm = AviationEngine.haversineKm(origin.lat, origin.lon, dest.lat, dest.lon)
        val shortRangeKm = (gcKm + 20.0).toInt()
        val longRangeKm = propCorr.totalKm + 200
        assertTrue("Short-range aircraft exceeds GC distance", shortRangeKm > gcKm)
        assertTrue("Short-range aircraft falls short of detour corridor totalKm", shortRangeKm < propCorr.totalKm)

        val shortAc = testAircraft("SRT", cruiseKmh = 830, maxRangeKm = shortRangeKm)
        val longAc = testAircraft("LNG", cruiseKmh = 890, maxRangeKm = longRangeKm)
        val carrier = Airline("XX", "XXX", "Test Air", "測試航空", "TW", "EA", 10, "#F2AD84", listOf("SRT", "LNG"), true, "", "999", "B-")
        val rangeDb = db.copy(
            airlines = listOf(carrier),
            airlineByIata = mapOf("XX" to carrier),
            aircraftList = listOf(shortAc, longAc),
            aircraftByCode = mapOf("SRT" to shortAc, "LNG" to longAc)
        )

        assertFalse(AviationEngine.isAircraftWithinCorridorRange(shortAc, propCorr))
        assertTrue(AviationEngine.isAircraftWithinCorridorRange(longAc, propCorr))

        val gcFleet = AviationEngine.getAircraftForCarrierAndRoute(rangeDb, "XX", origin, dest, routeDistanceKm = gcKm)
        val detourFleet = AviationEngine.getAircraftForCarrierAndRoute(rangeDb, "XX", origin, dest, routeDistanceKm = propCorr.totalKm.toDouble())
        assertTrue("SRT should be eligible on direct GC track", gcFleet.any { it.code == "SRT" })
        assertFalse("SRT must be excluded on longer detour corridor", detourFleet.any { it.code == "SRT" })
        assertEquals(listOf("LNG"), detourFleet.map { it.code })
    }

    @Test
    fun `ViewModel preserves zero-route KBP homeBase without silent overwrite and switches hub cleanly`() = runBlocking {
        val roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val profileFile = File(context.cacheDir, "kbp_profile_${UUID.randomUUID()}.preferences_pb")
        val snapFile = File(context.cacheDir, "kbp_snap_${UUID.randomUUID()}.preferences_pb")
        val profileDs = PreferenceDataStoreFactory.create(scope = dsScope) { profileFile }
        val snapDs = PreferenceDataStoreFactory.create(scope = dsScope) { snapFile }
        val profileStore = ProfilePreferencesStore(context, dataStoreOverride = profileDs)
        profileStore.saveAccount(PilotAccount(homeBase = "KBP", currentAirport = "KBP", locationLocked = true))
        profileStore.setOnboardingCompleted(true)

        val vm = FocusFlightViewModel(
            appContext = context,
            aviationRepo = AviationRepository(context),
            localDb = roomDb,
            profileStore = profileStore,
            cloudRepo = CloudSyncRepository(context),
            audioEngine = CabinAudioEngine(),
            activeFlightStore = ActiveFlightSnapshotStore(snapDs),
            serviceController = noOpService,
            flightClock = SystemFlightClock(context)
        )
        try {
            val deadline = System.currentTimeMillis() + 10_000L
            while (!vm.ui.value.isCoreReady && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(vm.ui.value.isCoreReady)

            // Passport homeBase and currentAirport MUST remain KBP (no silent overwrite)
            assertEquals("KBP", vm.ui.value.account.homeBase)
            assertEquals("KBP", vm.ui.value.account.currentAirport)
            assertEquals("KBP", profileStore.getAccount().homeBase)
            assertEquals("KBP", profileStore.getAccount().currentAirport)
            assertEquals("KBP", vm.ui.value.dispatch.origin?.iata)
            assertNull(vm.ui.value.dispatch.dest)
            assertTrue(vm.ui.value.dispatch.itineraries.isEmpty())

            // One-tap switch to nearest commercial hub changes departure only, never homeBase
            vm.switchDepartureToNearestHub()
            val switchDeadline = System.currentTimeMillis() + 5_000L
            while (vm.ui.value.dispatch.itineraries.isEmpty() && System.currentTimeMillis() < switchDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
            shadowOf(Looper.getMainLooper()).idle()
            val switchedOrigin = vm.ui.value.dispatch.origin
            assertNotNull(switchedOrigin)
            assertNotEquals("KBP", switchedOrigin!!.iata)
            assertTrue(AviationEngine.hasOutboundCommercialRoutes(vm.ui.value.db!!, switchedOrigin.iata))
            assertTrue(vm.ui.value.dispatch.itineraries.isNotEmpty())
            assertEquals("KBP", vm.ui.value.account.homeBase)
            assertEquals("KBP", vm.ui.value.account.currentAirport)
        } finally {
            val clearMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
            clearMethod.isAccessible = true
            clearMethod.invoke(vm)
            roomDb.close()
            dsScope.cancel()
            profileFile.delete()
            snapFile.delete()
        }
    }
}
