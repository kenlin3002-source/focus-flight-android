package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Issue #18: expanded 55-aircraft fleet model (legacy 28 commercial + Batch A/B/C),
 * StreamingJsonReader backward compatibility, strict commercial isolation, runway compatibility
 * filtering, role lookup helpers, and WebP-first progressive asset fallback.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FleetExpansionModelTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val legacy28Codes = setOf(
        "DHC6", "AT46", "AT76", "DH8D", "CRJ9", "E175", "E190", "BCS3",
        "A319", "A320", "A321", "B737", "B738", "B38M", "B752", "B763",
        "A332", "A333", "A339", "B788", "B789", "B78X", "A359", "A35K",
        "B772", "B77W", "B748", "A388"
    )

    private val batchACommercialCodes = setOf(
        "A321XLR", "B779", "A338", "B744", "A346", "B77F", "E195", "C919"
    )

    private val batchBPrivateCodes = setOf(
        "PC12", "PC24", "C208", "C25C", "E55P", "CL35", "G650", "G700", "GL7T"
    )

    private val batchCFighterCodes = setOf(
        "F16V", "F15E", "F35A", "F22", "EUFI", "RFAL"
    )

    private val batchCTransportCodes = setOf(
        "C130", "A400", "C17", "C5M"
    )

    private fun testAirport(iata: String, size: Int, lat: Double = 25.0, lon: Double = 121.0) = Airport(
        iata = iata,
        name = "Airport $iata",
        city = iata,
        country = "Test",
        iso = "TW",
        region = "EA",
        lat = lat,
        lon = lon,
        tzOffset = 8.0,
        tzName = "Asia/Taipei",
        hubScore = size * 30,
        size = size,
        zh = iata
    )

    @Test
    fun `all 28 legacy plus Batch A B C aircraft load with valid physical specs`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val expectedAll = legacy28Codes + batchACommercialCodes + batchBPrivateCodes +
            batchCFighterCodes + batchCTransportCodes

        assertEquals(55, expectedAll.size)
        assertEquals(55, db.aircraftList.size)
        assertEquals(55, db.aircraftByCode.size)
        assertEquals(expectedAll, db.aircraftByCode.keys)

        // Check every aircraft satisfies physical invariants
        for (ac in db.aircraftList) {
            assertTrue("Invalid role on ${ac.code}: ${ac.operationRole}", ac.operationRole in Aircraft.ALL_ROLES)
            assertTrue("cruiseKmh must be > 0 for ${ac.code}", ac.cruiseKmh > 0)
            assertTrue("cruiseKts must be > 0 for ${ac.code}", ac.cruiseKts > 0)
            assertTrue("mach must be > 0 for ${ac.code}", ac.mach > 0.0)
            assertTrue("maxRangeKm must be > 0 for ${ac.code}", ac.maxRangeKm > 0)
            assertTrue("minRunwaySize must be in 1..3 for ${ac.code}", ac.minRunwaySize in 1..3)
            assertTrue(
                "serviceCeilingFt (${ac.serviceCeilingFt}) must be >= cruiseAltFt (${ac.cruiseAltFt}) for ${ac.code}",
                ac.serviceCeilingFt >= ac.cruiseAltFt
            )
            ac.ferryRangeKm?.let { ferry ->
                assertTrue(
                    "ferryRangeKm ($ferry) must be >= maxRangeKm (${ac.maxRangeKm}) for ${ac.code}",
                    ferry >= ac.maxRangeKm
                )
            }
            assertTrue("climbMin must be > 0 for ${ac.code}", ac.climbMin > 0)
            assertTrue("descentMin must be > 0 for ${ac.code}", ac.descentMin > 0)
        }

        // Role partitioning matches specification exactly
        assertEquals(
            legacy28Codes + batchACommercialCodes,
            AviationEngine.getAircraftByRole(db, setOf(Aircraft.ROLE_COMMERCIAL)).map { it.code }.toSet()
        )
        assertEquals(
            batchBPrivateCodes,
            AviationEngine.getAircraftByRole(db, setOf(Aircraft.ROLE_PRIVATE)).map { it.code }.toSet()
        )
        assertEquals(
            batchCFighterCodes,
            AviationEngine.getAircraftByRole(db, setOf(Aircraft.ROLE_MILITARY_FIGHTER)).map { it.code }.toSet()
        )
        assertEquals(
            batchCTransportCodes,
            AviationEngine.getAircraftByRole(db, setOf(Aircraft.ROLE_MILITARY_TRANSPORT)).map { it.code }.toSet()
        )
        assertEquals(
            batchCFighterCodes + batchCTransportCodes,
            AviationEngine.getAircraftByRole(
                db,
                setOf("MILITARY_FIGHTER", " military_transport ")
            ).map { it.code }.toSet()
        )
        assertTrue(AviationEngine.getAircraftByRole(db, emptySet()).isEmpty())

        // Key real-world benchmark assertions
        assertEquals(1, db.aircraftByCode["DHC6"]!!.minRunwaySize)
        assertEquals(1, db.aircraftByCode["AT46"]!!.minRunwaySize)
        assertEquals(1, db.aircraftByCode["AT76"]!!.minRunwaySize)
        assertEquals(3, db.aircraftByCode["A388"]!!.minRunwaySize)
        assertEquals(3, db.aircraftByCode["B748"]!!.minRunwaySize)
        assertEquals(8700, db.aircraftByCode["A321XLR"]!!.maxRangeKm)
        assertEquals(51000, db.aircraftByCode["G650"]!!.serviceCeilingFt)
        assertEquals(51000, db.aircraftByCode["G700"]!!.serviceCeilingFt)
        assertEquals(51000, db.aircraftByCode["GL7T"]!!.serviceCeilingFt)
        assertTrue(db.aircraftByCode["F22"]!!.mach >= 1.5)
        batchCFighterCodes.forEach { code ->
            val fighter = db.aircraftByCode[code]!!
            assertTrue("$code must support air refueling", fighter.airRefuelCapable)
            assertNotNull("$code must specify ferryRangeKm", fighter.ferryRangeKm)
        }
        assertEquals(1, db.aircraftByCode["C130"]!!.minRunwaySize)
        assertEquals(1, db.aircraftByCode["A400"]!!.minRunwaySize)
        assertEquals(1, db.aircraftByCode["C17"]!!.minRunwaySize)
        assertEquals(3, db.aircraftByCode["C5M"]!!.minRunwaySize)
    }

    @Test
    fun `legacy FlightLogRecord JSON and Aircraft JSON without new fields remain backwards compatible`() {
        val json = Json { ignoreUnknownKeys = true }

        // Old Aircraft JSON without operationRole / minRunwaySize / serviceCeilingFt / ferryRangeKm / airRefuelCapable
        val oldAircraftJson = """
            {"code":"A320","name":"Airbus A320neo","manufacturer":"Airbus","category":"narrowbody","categoryZh":"窄體客機","profileType":"a320","lengthScale":0.91,"hasWinglets":true,"hasMask":false,"enginesCount":2,"isProp":false,"cruiseKmh":833,"cruiseKts":450,"mach":0.78,"cruiseAltFt":37000,"maxRangeKm":6300,"seats":"165–186","engines":"2× LEAP-1A","climbMin":16,"descentMin":18,"climbDistKm":150,"descentDistKm":185}
        """.trimIndent()
        val decodedAc = json.decodeFromString<Aircraft>(oldAircraftJson)
        assertEquals(Aircraft.ROLE_COMMERCIAL, decodedAc.operationRole)
        assertEquals(2, decodedAc.minRunwaySize)
        assertEquals(41000, decodedAc.serviceCeilingFt)
        assertNull(decodedAc.ferryRangeKm)
        assertFalse(decodedAc.airRefuelCapable)

        // Old FlightLogRecord JSON round-trips untouched
        val legacyLogJson = """
            {"id":"log-1","completedAtIso":"2026-12-01T08:00:00Z","originIata":"TPE","originCity":"Taipei","originLat":25.08,"originLon":121.23,"destIata":"NRT","destCity":"Tokyo","destLat":35.76,"destLon":140.39,"airlineIata":"BR","airlineName":"EVA Air","flightNumber":"BR 198","aircraftCode":"B78X","aircraftName":"Boeing 787-10 Dreamliner","blockDurationMin":195,"actualWallSec":11700,"distanceKm":2150,"distanceNm":1161}
        """.trimIndent()
        val log = json.decodeFromString<FlightLogRecord>(legacyLogJson)
        assertEquals("B78X", log.aircraftCode)
        assertTrue(json.encodeToString(log).contains("BR 198"))
    }

    @Test
    fun `getAircraftForCarrierAndRoute strictly excludes private and military aircraft`() = runTest {
        val baseDb = AviationRepository(context).loadDatabase()
        val tpe = baseDb.airportByIata["TPE"]!!
        val nrt = baseDb.airportByIata["NRT"]!!

        // Inject rogue private/military codes into both airline fleet and route override
        val pollutedCarrier = Airline(
            iata = "ZZ", icao = "ZZZ", name = "Test Air", zh = "測試航空",
            iso = "TW", region = "EA", routeCount = 10, color = "#F2AD84",
            fleet = listOf("G650", "F16V", "C130", "A320"),
            intlCapable = true, alliance = "", ticketPrefix = "999", regPrefix = "B-"
        )
        val pureNonCommercialCarrier = Airline(
            iata = "QQ", icao = "QQQ", name = "Private Ops", zh = "包機測試",
            iso = "TW", region = "EA", routeCount = 1, color = "#77C9DC",
            fleet = listOf("PC12", "F22", "C17"),
            intlCapable = true, alliance = "", ticketPrefix = "888", regPrefix = "N"
        )
        val pollutedDb = baseDb.copy(
            airlines = baseDb.airlines + pollutedCarrier + pureNonCommercialCarrier,
            airlineByIata = baseDb.airlineByIata + mapOf(
                "ZZ" to pollutedCarrier,
                "QQ" to pureNonCommercialCarrier
            ),
            routeEquipmentOverrides = baseDb.routeEquipmentOverrides + mapOf(
                "TPE-NRT" to mapOf(
                    "ZZ" to listOf("F22", "G700", "C5M"),
                    "QQ" to listOf("PC24", "F35A")
                )
            )
        )

        val zzFleet = AviationEngine.getAircraftForCarrierAndRoute(pollutedDb, "ZZ", tpe, nrt)
        assertTrue("Expected non-empty commercial fleet fallback", zzFleet.isNotEmpty())
        assertTrue(zzFleet.all { it.operationRole == Aircraft.ROLE_COMMERCIAL })
        assertEquals(listOf("A320"), zzFleet.map { it.code })

        val qqFleet = AviationEngine.getAircraftForCarrierAndRoute(pollutedDb, "QQ", tpe, nrt)
        assertTrue("Expected commercial fallback even when airline fleet has only non-commercial types", qqFleet.isNotEmpty())
        assertTrue(qqFleet.all { it.operationRole == Aircraft.ROLE_COMMERCIAL })

        // Verify mixed override retains only commercial entries
        val mixedOverrideDb = pollutedDb.copy(
            routeEquipmentOverrides = baseDb.routeEquipmentOverrides + mapOf(
                "TPE-NRT" to mapOf("ZZ" to listOf("F16V", "A321XLR", "G650"))
            )
        )
        assertEquals(
            listOf("A321XLR"),
            AviationEngine.getAircraftForCarrierAndRoute(mixedOverrideDb, "ZZ", tpe, nrt).map { it.code }
        )
    }

    @Test
    fun `runway compatibility accepts STOL aircraft on size 1 and blocks super heavy aircraft`() = runTest {
        val db = AviationRepository(context).loadDatabase()
        val smallStrip = testAirport("ST1", size = 1)
        val mediumAp = testAirport("MD2", size = 2)
        val hubAp = testAirport("HB3", size = 3)

        val pc12 = db.aircraftByCode["PC12"]!!
        val c130 = db.aircraftByCode["C130"]!!
        val c17 = db.aircraftByCode["C17"]!!
        val g650 = db.aircraftByCode["G650"]!!
        val f16v = db.aircraftByCode["F16V"]!!
        val a388 = db.aircraftByCode["A388"]!!
        val c5m = db.aircraftByCode["C5M"]!!

        // STOL aircraft allowed on all runways (1, 2, 3)
        for (stol in listOf(pc12, c130, c17)) {
            assertTrue("${stol.code} must operate on size 1", AviationEngine.isAircraftRunwayCompatible(stol, smallStrip))
            assertTrue("${stol.code} must operate between size 1 and 3", AviationEngine.isAircraftRouteRunwayCompatible(stol, smallStrip, hubAp))
        }

        // Medium runway aircraft blocked from size 1, allowed on size 2 & 3
        for (med in listOf(g650, f16v)) {
            assertFalse("${med.code} must be blocked on size 1", AviationEngine.isAircraftRunwayCompatible(med, smallStrip))
            assertTrue("${med.code} must operate on size 2", AviationEngine.isAircraftRunwayCompatible(med, mediumAp))
            assertFalse("${med.code} route size 1->2 must be blocked", AviationEngine.isAircraftRouteRunwayCompatible(med, smallStrip, mediumAp))
        }

        // Super-heavy aircraft blocked from size 1 & 2, allowed only on size 3
        for (heavy in listOf(a388, c5m)) {
            assertFalse("${heavy.code} must be blocked on size 1", AviationEngine.isAircraftRunwayCompatible(heavy, smallStrip))
            assertFalse("${heavy.code} must be blocked on size 2", AviationEngine.isAircraftRunwayCompatible(heavy, mediumAp))
            assertTrue("${heavy.code} must operate on size 3", AviationEngine.isAircraftRunwayCompatible(heavy, hubAp))
            assertFalse("${heavy.code} route size 3->2 must be blocked", AviationEngine.isAircraftRouteRunwayCompatible(heavy, hubAp, mediumAp))
            assertTrue("${heavy.code} route size 3->3 must pass", AviationEngine.isAircraftRouteRunwayCompatible(heavy, hubAp, hubAp))
        }
    }

    @Test
    fun `webp takes precedence over png and every fleet aircraft resolves to valid fallback asset`() = runTest {
        val baseDb = AviationRepository(context).loadDatabase()

        // Repository stem resolver prioritizes .webp over .png and ignores non-image files
        val resolvedSet = AviationRepository.resolvePreferredAircraftAssets(
            listOf("a359.png", "A359.WEBP", "b789.png", "readme.txt", "g650.webp")
        )
        assertEquals(setOf("a359.webp", "b789.png", "g650.webp"), resolvedSet)

        // Direct hot-swap .webp wins over both same-stem .png and fallback alias; role directory beats root
        val syntheticWebpSet = setOf(
            "a359.webp", "commercial/a359.webp",
            "commercial/b748.webp",
            "f16v.webp",
            "g650.png", "private/g650.webp"
        )
        val webpDb = baseDb.copy(availableAircraftAssets = syntheticWebpSet)
        assertEquals("file:///android_asset/aircraft/commercial/a359.webp", AviationEngine.aircraftAssetPath(webpDb, "A359"))
        assertEquals("file:///android_asset/aircraft/commercial/b748.webp", AviationEngine.aircraftAssetPath(webpDb, "B748"))
        assertEquals("file:///android_asset/aircraft/f16v.webp", AviationEngine.aircraftAssetPath(webpDb, "F16V"))
        assertEquals("file:///android_asset/aircraft/private/g650.webp", AviationEngine.aircraftAssetPath(webpDb, "g650"))

        val roleDirFighterDb = baseDb.copy(
            availableAircraftAssets = syntheticWebpSet + "military/fighter/f16v.webp"
        )
        assertEquals(
            "file:///android_asset/aircraft/military/fighter/f16v.webp",
            AviationEngine.aircraftAssetPath(roleDirFighterDb, "F16V")
        )

        // Part 1 (29) + Part 2 (23) = 52 categorized WebPs are bundled and resolve directly to their own asset
        val expectedPart1Webps = mapOf(
            // Commercial (18)
            "A320" to "commercial/a320.webp",
            "A321" to "commercial/a321.webp",
            "A333" to "commercial/a333.webp",
            "A339" to "commercial/a339.webp",
            "A359" to "commercial/a359.webp",
            "A388" to "commercial/a388.webp",
            "AT76" to "commercial/at76.webp",
            "B38M" to "commercial/b38m.webp",
            "B738" to "commercial/b738.webp",
            "B748" to "commercial/b748.webp",
            "B752" to "commercial/b752.webp",
            "B763" to "commercial/b763.webp",
            "B77W" to "commercial/b77w.webp",
            "B789" to "commercial/b789.webp",
            "BCS3" to "commercial/bcs3.webp",
            "CRJ9" to "commercial/crj9.webp",
            "DH8D" to "commercial/dh8d.webp",
            "E190" to "commercial/e190.webp",
            // Private (9 — 9/9 complete)
            "C208" to "private/c208.webp",
            "C25C" to "private/c25c.webp",
            "CL35" to "private/cl35.webp",
            "E55P" to "private/e55p.webp",
            "G650" to "private/g650.webp",
            "G700" to "private/g700.webp",
            "GL7T" to "private/gl7t.webp",
            "PC12" to "private/pc12.webp",
            "PC24" to "private/pc24.webp",
            // Military Fighter (2)
            "F22" to "military/fighter/f22.webp",
            "F35A" to "military/fighter/f35a.webp"
        )
        val expectedPart2Webps = mapOf(
            // Military Fighter (4 -> 6/6 complete)
            "EUFI" to "military/fighter/eufi.webp",
            "F15E" to "military/fighter/f15e.webp",
            "F16V" to "military/fighter/f16v.webp",
            "RFAL" to "military/fighter/rfal.webp",
            // Military Transport (4 -> 4/4 complete)
            "A400" to "military/transport/a400.webp",
            "C130" to "military/transport/c130.webp",
            "C17" to "military/transport/c17.webp",
            "C5M" to "military/transport/c5m.webp",
            // Commercial (15 -> 33/36; remaining 3 B78X/A35K/B772 reserved for Issue #40)
            "A319" to "commercial/a319.webp",
            "A321XLR" to "commercial/a321xlr.webp",
            "A332" to "commercial/a332.webp",
            "A338" to "commercial/a338.webp",
            "A346" to "commercial/a346.webp",
            "AT46" to "commercial/at46.webp",
            "B737" to "commercial/b737.webp",
            "B744" to "commercial/b744.webp",
            "B779" to "commercial/b779.webp",
            "B77F" to "commercial/b77f.webp",
            "B788" to "commercial/b788.webp",
            "C919" to "commercial/c919.webp",
            "DHC6" to "commercial/dhc6.webp",
            "E175" to "commercial/e175.webp",
            "E195" to "commercial/e195.webp"
        )
        assertEquals(29, expectedPart1Webps.size)
        assertEquals(23, expectedPart2Webps.size)
        val expectedBundledWebps = expectedPart1Webps + expectedPart2Webps
        assertEquals(52, expectedBundledWebps.size)
        assertEquals(expectedBundledWebps.values.toSet(), baseDb.availableAircraftAssets)
        for ((code, expectedRelPath) in expectedBundledWebps) {
            assertEquals(
                "file:///android_asset/aircraft/$expectedRelPath",
                AviationEngine.aircraftAssetPath(baseDb, code)
            )
        }

        // Remaining 3 Part 3 aircraft safely fall back to existing commercial WebPs
        assertEquals("file:///android_asset/aircraft/commercial/b789.webp", AviationEngine.aircraftAssetPath(baseDb, "B78X"))
        assertEquals("file:///android_asset/aircraft/commercial/a359.webp", AviationEngine.aircraftAssetPath(baseDb, "A35K"))
        assertEquals("file:///android_asset/aircraft/commercial/b77w.webp", AviationEngine.aircraftAssetPath(baseDb, "B772"))

        // Every single one of the 55 aircraft (52 bundled + 3 Part 3 fallback) safely resolves to an existing bundled asset
        for (ac in baseDb.aircraftList) {
            val path = AviationEngine.aircraftAssetPath(baseDb, ac.code)
            assertNotNull("Expected non-null asset fallback for ${ac.code}", path)
            val relPath = path!!.removePrefix("file:///android_asset/aircraft/")
            assertTrue("Resolved asset $relPath missing from availableAircraftAssets for ${ac.code}", relPath in baseDb.availableAircraftAssets)
        }

        // Completely unknown code not in DB still returns null safely
        assertNull(AviationEngine.aircraftAssetPath(baseDb, "NONEXISTENT99"))
    }
}
