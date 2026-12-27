package com.example

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.timer.*
import com.example.ui.FocusFlightViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.EOFException

/**
 * Verifies Issue #9: parallel layered startup loading (Tier 1 core vs Tier 2 deferred map/nav),
 * low-allocation [StreamingJsonReader] parsing integrity, graceful degradation before map ready,
 * concurrent single-flight safety, and ViewModel staged readiness transitions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AviationRepositoryStartupTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `tiered loading populates core first then merges deferred map layers cleanly`() = runTest {
        val repo = AviationRepository(context)
        assertFalse(repo.isCoreReady)
        assertFalse(repo.isMapReady)

        // Tier 1: Core dispatch-essential datasets
        val core = repo.loadCoreDatabase()
        assertTrue(repo.isCoreReady)
        assertFalse(repo.isMapReady)

        assertTrue("Expected >5000 airports", core.airports.size >= 5000)
        assertEquals(core.airports.size, core.airportByIata.size)
        assertTrue("Expected >500 airlines", core.airlines.size >= 500)
        assertTrue("Expected >3000 origin routes", core.routes.size >= 3000)
        assertEquals(55, core.aircraftList.size)
        assertEquals(55, core.aircraftByCode.size)
        assertTrue(core.metroGroups.isNotEmpty())
        assertTrue(core.routeEquipmentOverrides.isNotEmpty())
        assertTrue(core.realSchedules.isNotEmpty())
        assertTrue(core.availableAircraftAssets.isNotEmpty())
        assertTrue(core.availableLogoPngAssets.isNotEmpty())

        // Deferred layers must remain empty until Tier 2 runs
        assertTrue(core.worldPolygons.isEmpty())
        assertTrue(core.navaids.isEmpty())
        assertTrue(core.airways.isEmpty())

        // Tier 2: Deferred background map coastlines, navaids & published airways
        val full = repo.loadDeferredMapData(core)
        assertTrue(repo.isCoreReady)
        assertTrue(repo.isMapReady)
        assertTrue("Expected >= 200 world coastline rings", full.worldPolygons.size >= 200)
        assertTrue("Expected >= 1500 navaids", full.navaids.size >= 1500)
        assertEquals(35, full.airways.size)

        // Subsequent calls hit cache directly
        assertSame(full, repo.loadCoreDatabase())
        assertSame(full, repo.loadDeferredMapData())
        assertSame(full, repo.loadDatabase())
    }

    @Test
    fun `dispatch planning and corridor routing degrade safely before Tier 2 finishes`() = runTest {
        val repo = AviationRepository(context)
        val core = repo.loadCoreDatabase()

        val tpe = core.airportByIata["TPE"]!!
        val nrt = core.airportByIata["NRT"]!!
        val br = core.airlineByIata["BR"]!!
        val ac = core.aircraftByCode["B78X"]!!

        // Core-only itinerary search & featured destinations work immediately
        val itins = AviationEngine.findItineraries(core, "TPE", "NRT")
        assertTrue(itins.isNotEmpty())
        val featured = AviationEngine.featuredDestinations(core, "TPE", 180, limit = 8)
        assertTrue(featured.isNotEmpty())

        // Core-only corridor planning degrades gracefully to Great-Circle & ALT corridors (zero NPE)
        val coreCorridors = AviationEngine.planCorridors(core, tpe, nrt)
        assertTrue("Expected fallback corridors before Tier 2", coreCorridors.isNotEmpty())
        assertTrue(coreCorridors.any { it.id == "GC-RNAV" })
        assertTrue(coreCorridors.none { it.id == "M750-Y81" })

        val sched = AviationEngine.getSchedulesForRoute(core, "BR", tpe, nrt, 195).first()
        val plan = AviationEngine.buildFlightPlan(
            origin = tpe,
            dest = nrt,
            airline = br,
            aircraft = ac,
            schedule = sched,
            seat = "31F",
            corridor = coreCorridors.first(),
            baseBlockMin = 195,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Startup resilience test"
        )
        val tel = AviationEngine.computeTelemetry(plan, plan.timeline.totalSec / 2)
        assertEquals(FlightPhase.CRUISE, tel.phase)

        // Once Tier 2 finishes, published ATS airways & VOR corridors become available
        val full = repo.loadDeferredMapData(core)
        val fullCorridors = AviationEngine.planCorridors(full, tpe, nrt)
        assertTrue("Expected published M750-Y81 after Tier 2", fullCorridors.any { it.id == "M750-Y81" })
        assertTrue("Expected published A1-Y52 after Tier 2", fullCorridors.any { it.id == "A1-Y52" })

        // Verify VOR-DIRECT corridor uses loaded navaids on a domestic/regional route without 4 stitched airways
        val sfo = full.airportByIata["SFO"]!!
        val lax = full.airportByIata["LAX"]!!
        val vorCorridors = AviationEngine.planCorridors(full, sfo, lax)
        assertTrue("Expected VOR-DIRECT corridor from loaded navaids", vorCorridors.any { it.id == "VOR-DIRECT" })
    }

    @Test
    fun `concurrent callers share single-flight cached instances`() = runTest {
        val repo = AviationRepository(context)

        val coreResults = (1..6).map { async { repo.loadCoreDatabase() } }.awaitAll()
        val firstCore = coreResults.first()
        coreResults.forEach { assertSame(firstCore, it) }

        val fullResults = (1..6).map { async { repo.loadDatabase() } }.awaitAll()
        val firstFull = fullResults.first()
        fullResults.forEach { assertSame(firstFull, it) }
        assertTrue(repo.isMapReady)
    }

    @Test
    fun `streaming parser preserves UTF-8 names, fractional timezones, navaids, and routes`() = runTest {
        val db = AviationRepository(context).loadDatabase()

        // Multi-byte UTF-8 (Turkish diacritics + CJK)
        val ist = db.airportByIata["IST"]!!
        assertEquals("İstanbul Airport", ist.name)
        assertEquals("伊斯坦堡 土耳其", ist.zh)
        assertEquals(3, ist.size)

        // Negative longitude + fractional timezone offset
        val sfo = db.airportByIata["SFO"]!!
        assertTrue(sfo.lon < -120.0)
        val ktm = db.airportByIata["KTM"]!!
        assertEquals(5.75, ktm.tzOffset, 0.001)

        // Navaid numeric frequency string preservation
        val apu = db.navaids.firstOrNull { it.ident == "APU" }
        assertNotNull(apu)
        assertEquals("112.5", apu!!.freq)
        assertEquals("TW", apu.iso)

        // Multi-carrier routes & single-carrier compact lists
        val tpeNrt = db.routes["TPE"]?.get("NRT")
        assertNotNull(tpeNrt)
        assertTrue(tpeNrt!!.carriers.size >= 4)
        assertTrue("BR" in tpeNrt.carriers)

        // Aircraft & airway fields
        val a359 = db.aircraftByCode["A359"]!!
        assertTrue(a359.hasWinglets)
        assertTrue(a359.hasMask)
        assertEquals(0.85, a359.mach, 0.0001)

        val pacots = db.airways.firstOrNull { it.id == "PACOTS-T1" }
        assertNotNull(pacots)
        assertEquals(-22, pacots!!.windMin)
        assertTrue(pacots.waypoints.size >= 5)
    }

    @Test
    fun `StreamingJsonReader handles escapes, unicode, scientific notation, nulls, and unknown fields`() {
        val sample = """
            {
              "text": "Hello \"World\" \\ / \n\t \u4F60\u597D ✈️",
              "sci": 1.25e-2,
              "neg": -176.646,
              "intVal": 42,
              "nullVal": null,
              "skipObj": {"nested": [1, true, false, null, {"deep": "x"}]},
              "arr": ["TPE", "NRT", "TPE", "LAX"]
            }
        """.trimIndent()

        val shortCache = ShortAsciiStringCache(16)
        var text = ""
        var sci = 0.0
        var neg = 0.0
        var intVal = 0
        var nullStr = "not-empty"
        val items = ArrayList<String>()

        StreamingJsonReader(ByteArrayInputStream(sample.toByteArray(Charsets.UTF_8)), bufferSize = 32).use { r ->
            r.beginObject()
            var first = true
            while (r.hasNextObjectEntry(first)) {
                first = false
                when (r.nextName()) {
                    "text" -> text = r.nextStringSafe()
                    "sci" -> sci = r.nextDoubleSafe(0.0)
                    "neg" -> neg = r.nextDoubleSafe(0.0)
                    "intVal" -> intVal = r.nextIntSafe(0)
                    "nullVal" -> nullStr = r.nextStringSafe()
                    "arr" -> {
                        r.beginArray()
                        var f = true
                        while (r.hasNextArrayElement(f)) {
                            f = false
                            items.add(r.nextInternedStringSafe(shortCache))
                        }
                        r.endArray()
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }

        assertEquals("Hello \"World\" \\ / \n\t 你好 ✈️", text)
        assertEquals(0.0125, sci, 1e-9)
        assertEquals(-176.646, neg, 1e-9)
        assertEquals(42, intVal)
        assertEquals("", nullStr)
        assertEquals(listOf("TPE", "NRT", "TPE", "LAX"), items)
        assertSame("Expected interned short ASCII strings to share instance", items[0], items[2])
    }

    @Test
    fun `StreamingJsonReader interned fallback never leaks stale strBuf bytes`() {
        // First value forces strBuf to be populated with "ZZZ_STALE"; second value contains raw
        // control byte (0x09) inside a 3-byte ASCII token, which breaks out of the fast intern loop
        // and hits readQuotedStringBodyFrom's fast ISO-8859-1 path (without writing strBuf).
        val json = "[\"ZZZ_STALE\\\"X\", \"A\tB\", \"TPE\", \"\\u0054PE\", \"TPE\"]"
        val shortCache = ShortAsciiStringCache(16)
        val out = ArrayList<String>()

        StreamingJsonReader(ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)), bufferSize = 64).use { r ->
            r.beginArray()
            var first = true
            while (r.hasNextArrayElement(first)) {
                first = false
                out.add(r.nextInternedStringSafe(shortCache))
            }
            r.endArray()
        }

        assertEquals("ZZZ_STALE\"X", out[0])
        assertEquals("A\tB", out[1])
        assertEquals("TPE", out[2])
        assertEquals("TPE", out[3])
        assertSame("Escaped short ASCII token should reuse interned instance", out[2], out[3])
        assertSame("Repeated short ASCII token should reuse interned instance", out[2], out[4])

        // Also test short ASCII interning right across tiny buffer boundaries
        val boundaryJson = """["TPE","NRT","TPE"]"""
        val boundaryCache = ShortAsciiStringCache(16)
        val boundaryOut = ArrayList<String>()
        StreamingJsonReader(ByteArrayInputStream(boundaryJson.toByteArray(Charsets.UTF_8)), bufferSize = 5).use { r ->
            r.beginArray()
            var first = true
            while (r.hasNextArrayElement(first)) {
                first = false
                boundaryOut.add(r.nextInternedStringSafe(boundaryCache))
            }
            r.endArray()
        }
        assertEquals(listOf("TPE", "NRT", "TPE"), boundaryOut)
        assertSame(boundaryOut[0], boundaryOut[2])
    }

    @Test
    fun `StreamingJsonReader guards readIntDirect against Long wraparound overflow`() {
        // 18446744073709551658 == 2^64 + 42, which would wrap to 42 without overflow checking
        val json = """
            {
              "wrapTo42": 18446744073709551658,
              "hugeNeg": -99999999999999999999,
              "hugeDec": 18446744073709551658.5,
              "minInt": -2147483648,
              "maxInt": 2147483647,
              "overMax": 2147483648,
              "after": 77
            }
        """.trimIndent()

        val values = HashMap<String, Int>()
        StreamingJsonReader(ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)), bufferSize = 16).use { r ->
            r.beginObject()
            var first = true
            while (r.hasNextObjectEntry(first)) {
                first = false
                val k = r.nextName()
                values[k] = r.nextIntSafe(-1)
            }
            r.endObject()
        }

        assertEquals(-1, values["wrapTo42"])
        assertEquals(-1, values["hugeNeg"])
        assertEquals(-1, values["hugeDec"])
        assertEquals(Int.MIN_VALUE, values["minInt"])
        assertEquals(Int.MAX_VALUE, values["maxInt"])
        assertEquals(-1, values["overMax"])
        assertEquals(77, values["after"])
    }

    @Test
    fun `StreamingJsonReader throws EOFException on truncated escape or UTF-8 sequence`() {
        val truncatedPayloads = listOf(
            """{"a":"\u12""".toByteArray(Charsets.UTF_8),
            "{\"a\":\"abc\\".toByteArray(Charsets.UTF_8), // ends immediately after '\'
            byteArrayOf('{'.code.toByte(), '"'.code.toByte(), 'a'.code.toByte(), '"'.code.toByte(), ':'.code.toByte(), '"'.code.toByte(), 0xE4.toByte(), 0xB8.toByte()),
            byteArrayOf('{'.code.toByte(), '"'.code.toByte(), 'a'.code.toByte(), '"'.code.toByte(), ':'.code.toByte(), '"'.code.toByte(), 0xF0.toByte(), 0x9F.toByte(), 0x98.toByte())
        )

        for (payload in truncatedPayloads) {
            try {
                StreamingJsonReader(ByteArrayInputStream(payload), bufferSize = 16).use { r ->
                    r.beginObject()
                    if (r.hasNextObjectEntry(true)) {
                        r.nextName()
                        r.nextStringSafe()
                    }
                }
                fail("Expected EOFException for truncated JSON payload")
            } catch (_: EOFException) {
                // Expected
            }
        }
    }

    @Test
    fun `FocusFlightViewModel exposes core-ready then map-ready and upgrades corridors automatically`() = runBlocking {
        val roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val snapshotStore = ActiveFlightSnapshotStore(
            androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                produceFile = { java.io.File(context.cacheDir, "startup_vm_test_${System.nanoTime()}.preferences_pb") }
            )
        )
        val noOpService = object : FlightTimerServiceController {
            override fun startOrSync(summary: FlightNotificationSummary) = Unit
            override fun stop() = Unit
            override fun postArrivalNotificationIfBackgrounded(
                record: FlightLogRecord,
                lang: com.example.i18n.AppLang
            ) = Unit
            override fun cancelArrivalNotification() = Unit
        }
        val vm = FocusFlightViewModel(
            appContext = context,
            aviationRepo = AviationRepository(context),
            localDb = roomDb,
            profileStore = ProfilePreferencesStore(context),
            cloudRepo = CloudSyncRepository(context),
            audioEngine = CabinAudioEngine(),
            activeFlightStore = snapshotStore,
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
            assertTrue("Expected isCoreReady = true", vm.ui.value.isCoreReady)
            assertFalse("Expected isLoadingDb = false once core ready", vm.ui.value.isLoadingDb)
            assertNotNull(vm.ui.value.db)
            assertTrue(vm.ui.value.dispatch.itineraries.isNotEmpty())
            assertTrue(vm.ui.value.dispatch.corridors.isNotEmpty())

            while (!vm.ui.value.isMapReady && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Expected isMapReady = true after Tier 2 completes", vm.ui.value.isMapReady)
            val fullDb = vm.ui.value.db!!
            assertTrue(fullDb.worldPolygons.size >= 200)
            assertTrue(fullDb.navaids.size >= 1500)
            assertEquals(35, fullDb.airways.size)

            // Default TPE -> NRT dispatch corridors automatically upgraded with published ATS airway
            if (vm.ui.value.dispatch.origin?.iata == "TPE" && vm.ui.value.dispatch.dest?.iata == "NRT") {
                assertTrue(
                    "Expected upgraded corridors to include M750-Y81",
                    vm.ui.value.dispatch.corridors.any { it.id == "M750-Y81" }
                )
            }
        } finally {
            val clearMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
            clearMethod.isAccessible = true
            clearMethod.invoke(vm)
            roomDb.close()
        }
    }
}
