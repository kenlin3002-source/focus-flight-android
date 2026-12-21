package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class AviationDatabase(
    val airports: List<Airport>,
    val airportByIata: Map<String, Airport>,
    val airlines: List<Airline>,
    val airlineByIata: Map<String, Airline>,
    val routes: Map<String, Map<String, RouteInfo>>,
    val navaids: List<Navaid>,
    val aircraftList: List<Aircraft>,
    val aircraftByCode: Map<String, Aircraft>,
    val airways: List<PublishedAirway>,
    val metroGroups: List<MetroGroup>,
    val metroByIata: Map<String, MetroGroup>,
    val routeEquipmentOverrides: Map<String, Map<String, List<String>>>,
    val realSchedules: Map<String, Map<String, List<ScheduleSlot>>>,
    val worldPolygons: List<List<Pair<Double, Double>>>,
    val availableAircraftAssets: Set<String>,
    val availableLogoPngAssets: Set<String>
)

class AviationRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cached: AviationDatabase? = null

    suspend fun loadDatabase(): AviationDatabase {
        cached?.let { return it }
        return withContext(Dispatchers.IO) {
            cached?.let { return@withContext it }

            val airports = parseAirports(readAsset("data/airports.json"))
            val airportByIata = airports.associateBy { it.iata }

            val airlines = parseAirlines(readAsset("data/airlines.json"))
            val airlineByIata = airlines.associateBy { it.iata }

            val routes = parseRoutes(readAsset("data/routes.json"))
            val navaids = parseNavaids(readAsset("data/navaids.json"))
            val aircraftList = parseAircraft(readAsset("data/aircraft.json"))
            val aircraftByCode = aircraftList.associateBy { it.code }
            val airways = parseAirways(readAsset("data/airways.json"))

            val schedObj = json.parseToJsonElement(readAsset("data/schedules.json")).jsonObject
            val metroGroups = parseMetroGroups(schedObj["metroGroups"]?.jsonArray)
            val metroByIata = buildMap {
                metroGroups.forEach { mg ->
                    mg.airports.forEach { code -> put(code, mg) }
                }
            }
            val equipOverrides = parseEquipOverrides(schedObj["routeEquipmentOverrides"]?.jsonObject)
            val realSchedules = parseRealSchedules(schedObj["realSchedules"]?.jsonObject)

            val worldPolygons = parseWorldMap(readAsset("data/world_map.json"))

            val aircraftFiles = runCatching {
                context.assets.list("aircraft")?.map { it.lowercase() }?.toSet() ?: emptySet()
            }.getOrDefault(emptySet())

            val logoFiles = runCatching {
                context.assets.list("logos")
                    ?.filter { it.endsWith(".png", ignoreCase = true) }
                    ?.map { it.substringBeforeLast('.').uppercase() }
                    ?.toSet() ?: emptySet()
            }.getOrDefault(emptySet())

            AviationDatabase(
                airports = airports,
                airportByIata = airportByIata,
                airlines = airlines,
                airlineByIata = airlineByIata,
                routes = routes,
                navaids = navaids,
                aircraftList = aircraftList,
                aircraftByCode = aircraftByCode,
                airways = airways,
                metroGroups = metroGroups,
                metroByIata = metroByIata,
                routeEquipmentOverrides = equipOverrides,
                realSchedules = realSchedules,
                worldPolygons = worldPolygons,
                availableAircraftAssets = aircraftFiles,
                availableLogoPngAssets = logoFiles
            ).also { cached = it }
        }
    }

    private fun readAsset(path: String): String =
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun parseAirports(raw: String): List<Airport> {
        val arr = json.parseToJsonElement(raw).jsonArray
        val result = ArrayList<Airport>(arr.size)
        for (el in arr) {
            val row = el.jsonArray
            if (row.size < 12) continue
            val sizeCode = row[11].jsonPrimitive.content.uppercase()
            val sizeInt = when (sizeCode) {
                "L", "3" -> 3
                "M", "2" -> 2
                else -> 1
            }
            result.add(
                Airport(
                    iata = row[0].jsonPrimitive.content,
                    name = row[1].jsonPrimitive.content,
                    city = row[2].jsonPrimitive.content,
                    country = row[3].jsonPrimitive.content,
                    iso = row[4].jsonPrimitive.content,
                    region = row[5].jsonPrimitive.content,
                    lat = row[6].jsonPrimitive.content.toDoubleOrNull() ?: 0.0,
                    lon = row[7].jsonPrimitive.content.toDoubleOrNull() ?: 0.0,
                    tzOffset = row[8].jsonPrimitive.content.toDoubleOrNull() ?: 0.0,
                    tzName = row[9].jsonPrimitive.content,
                    hubScore = row[10].jsonPrimitive.content.toIntOrNull() ?: 0,
                    size = sizeInt,
                    zh = if (row.size > 12) row[12].jsonPrimitive.content else ""
                )
            )
        }
        return result
    }

    private fun parseAirlines(raw: String): List<Airline> {
        val arr = json.parseToJsonElement(raw).jsonArray
        val result = ArrayList<Airline>(arr.size)
        for (el in arr) {
            val row = el.jsonArray
            if (row.size < 13) continue
            val fleet = row[8].jsonArray.map { it.jsonPrimitive.content }
            val intlRaw = row[9].jsonPrimitive
            val intl = intlRaw.content == "1" || intlRaw.content.equals("true", ignoreCase = true)
            result.add(
                Airline(
                    iata = row[0].jsonPrimitive.content,
                    icao = row[1].jsonPrimitive.content,
                    name = row[2].jsonPrimitive.content,
                    zh = row[3].jsonPrimitive.content,
                    iso = row[4].jsonPrimitive.content,
                    region = row[5].jsonPrimitive.content,
                    routeCount = row[6].jsonPrimitive.content.toIntOrNull() ?: 0,
                    color = row[7].jsonPrimitive.content,
                    fleet = fleet,
                    intlCapable = intl,
                    alliance = row[10].jsonPrimitive.content,
                    ticketPrefix = row[11].jsonPrimitive.content,
                    regPrefix = row[12].jsonPrimitive.content
                )
            )
        }
        return result
    }

    private fun parseRoutes(raw: String): Map<String, Map<String, RouteInfo>> {
        val root = json.parseToJsonElement(raw).jsonObject
        val out = HashMap<String, Map<String, RouteInfo>>(root.size)
        for ((orig, destsEl) in root) {
            val destsObj = destsEl.jsonObject
            val inner = HashMap<String, RouteInfo>(destsObj.size)
            for ((dest, tupleEl) in destsObj) {
                val tuple = tupleEl.jsonArray
                if (tuple.size < 2) continue
                val blockMin = tuple[0].jsonPrimitive.content.toIntOrNull() ?: 60
                val carriers = tuple[1].jsonArray.map { it.jsonPrimitive.content }
                inner[dest] = RouteInfo(blockMin = blockMin, carriers = carriers)
            }
            out[orig] = inner
        }
        return out
    }

    private fun parseNavaids(raw: String): List<Navaid> {
        val arr = json.parseToJsonElement(raw).jsonArray
        val result = ArrayList<Navaid>(arr.size)
        for (el in arr) {
            val row = el.jsonArray
            if (row.size < 6) continue
            result.add(
                Navaid(
                    ident = row[0].jsonPrimitive.content,
                    name = row[1].jsonPrimitive.content,
                    lat = row[2].jsonPrimitive.double,
                    lon = row[3].jsonPrimitive.double,
                    freq = row[4].jsonPrimitive.content,
                    iso = row[5].jsonPrimitive.content
                )
            )
        }
        return result
    }

    private fun parseAircraft(raw: String): List<Aircraft> {
        val arr = json.parseToJsonElement(raw).jsonArray
        return arr.map { el ->
            val o = el.jsonObject
            Aircraft(
                code = o["code"]!!.jsonPrimitive.content,
                name = o["name"]!!.jsonPrimitive.content,
                manufacturer = o["manufacturer"]?.jsonPrimitive?.content ?: "",
                category = o["category"]?.jsonPrimitive?.content ?: "narrowbody",
                categoryZh = o["categoryZh"]?.jsonPrimitive?.content ?: "",
                profileType = o["profileType"]?.jsonPrimitive?.content ?: "a320",
                lengthScale = o["lengthScale"]?.jsonPrimitive?.double ?: 0.92,
                hasWinglets = o["hasWinglets"]?.jsonPrimitive?.boolean ?: true,
                hasMask = o["hasMask"]?.jsonPrimitive?.boolean ?: false,
                enginesCount = o["enginesCount"]?.jsonPrimitive?.int ?: 2,
                isProp = o["isProp"]?.jsonPrimitive?.boolean ?: false,
                cruiseKmh = o["cruiseKmh"]?.jsonPrimitive?.int ?: 835,
                cruiseKts = o["cruiseKts"]?.jsonPrimitive?.int ?: 450,
                mach = o["mach"]?.jsonPrimitive?.double ?: 0.78,
                cruiseAltFt = o["cruiseAltFt"]?.jsonPrimitive?.int ?: 37000,
                maxRangeKm = o["maxRangeKm"]?.jsonPrimitive?.int ?: 6000,
                seats = o["seats"]?.jsonPrimitive?.content ?: "180",
                engines = o["engines"]?.jsonPrimitive?.content ?: "2× Turbofan",
                climbMin = o["climbMin"]?.jsonPrimitive?.int ?: 16,
                descentMin = o["descentMin"]?.jsonPrimitive?.int ?: 18,
                climbDistKm = o["climbDistKm"]?.jsonPrimitive?.int ?: 150,
                descentDistKm = o["descentDistKm"]?.jsonPrimitive?.int ?: 180
            )
        }
    }

    private fun parseAirways(raw: String): List<PublishedAirway> {
        val arr = json.parseToJsonElement(raw).jsonArray
        return arr.map { el ->
            val o = el.jsonObject
            val wpts = o["waypoints"]?.jsonArray?.map { wEl ->
                val w = wEl.jsonArray
                Waypoint(
                    ident = w[0].jsonPrimitive.content,
                    name = w[1].jsonPrimitive.content,
                    lat = w[2].jsonPrimitive.double,
                    lon = w[3].jsonPrimitive.double,
                    type = w[4].jsonPrimitive.content
                )
            } ?: emptyList()
            PublishedAirway(
                id = o["id"]!!.jsonPrimitive.content,
                name = o["name"]!!.jsonPrimitive.content,
                nameEn = o["nameEn"]?.jsonPrimitive?.content ?: o["name"]!!.jsonPrimitive.content,
                region = o["region"]?.jsonPrimitive?.content ?: "",
                type = o["type"]?.jsonPrimitive?.content ?: "ATS",
                windMin = o["windMin"]?.jsonPrimitive?.int ?: 0,
                desc = o["desc"]?.jsonPrimitive?.content ?: "",
                descEn = o["descEn"]?.jsonPrimitive?.content ?: "",
                waypoints = wpts
            )
        }
    }

    private fun parseMetroGroups(arr: JsonArray?): List<MetroGroup> {
        if (arr == null) return emptyList()
        return arr.map { el ->
            val o = el.jsonObject
            MetroGroup(
                cityZh = o["cityZh"]?.jsonPrimitive?.content ?: "",
                cityEn = o["cityEn"]?.jsonPrimitive?.content ?: "",
                airports = o["airports"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
            )
        }
    }

    private fun parseEquipOverrides(obj: JsonObject?): Map<String, Map<String, List<String>>> {
        if (obj == null) return emptyMap()
        return obj.mapValues { (_, carrierObj) ->
            carrierObj.jsonObject.mapValues { (_, listEl) ->
                listEl.jsonArray.map { it.jsonPrimitive.content }
            }
        }
    }

    private fun parseRealSchedules(obj: JsonObject?): Map<String, Map<String, List<ScheduleSlot>>> {
        if (obj == null) return emptyMap()
        return obj.mapValues { (_, carrierObj) ->
            carrierObj.jsonObject.mapValues { (_, slotsEl) ->
                slotsEl.jsonArray.map { sEl ->
                    val s = sEl.jsonObject
                    ScheduleSlot(
                        flightNumber = s["fn"]?.jsonPrimitive?.content ?: "",
                        dep = s["dep"]?.jsonPrimitive?.content ?: "08:30",
                        arr = "",
                        dayOffset = 0,
                        aircraftCode = s["ac"]?.jsonPrimitive?.content ?: "A320",
                        terminal = s["term"]?.jsonPrimitive?.content ?: "T1",
                        gate = s["gate"]?.jsonPrimitive?.content ?: "B4",
                        isReal = true
                    )
                }
            }
        }
    }

    private fun parseWorldMap(raw: String): List<List<Pair<Double, Double>>> {
        val arr = json.parseToJsonElement(raw).jsonArray
        val result = ArrayList<List<Pair<Double, Double>>>(arr.size)
        for (polyEl in arr) {
            val ring = polyEl.jsonArray
            val pts = ArrayList<Pair<Double, Double>>(ring.size)
            for (ptEl in ring) {
                val p = ptEl.jsonArray
                if (p.size >= 2) {
                    pts.add(p[0].jsonPrimitive.double to p[1].jsonPrimitive.double) // lon to lat
                }
            }
            if (pts.size >= 3) result.add(pts)
        }
        return result
    }
}
