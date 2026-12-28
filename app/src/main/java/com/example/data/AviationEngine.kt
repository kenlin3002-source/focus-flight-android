package com.example.data

import com.example.i18n.AppLang
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.*

/**
 * Pure offline aviation physics, routing, schedules, airway corridors, and telemetry engine.
 * Full-parity Kotlin port of Focus Flight v3.2 (aviation.js, airways.js, aircraft-renderer.js).
 */
object AviationEngine {
    private const val EARTH_RADIUS_KM = 6371.0088
    private const val KM_TO_NM = 0.5399568

    const val PRIVATE_CHARTER_IATA = "PVT"
    const val PRIVATE_CHARTER_SEAT = "VIP"
    const val PRIVATE_RANGE_SAFETY_FACTOR = 0.92
    const val TECH_STOP_MIN_MIN = 30
    const val TECH_STOP_MAX_MIN = 45

    const val AIR_FORCE_IATA = "MIL"
    const val AIR_FORCE_SEAT_PILOT = "PILOT"
    const val AIR_FORCE_SEAT_AAR = "AAR"
    const val MISSION_TYPE_CIRCUMNAV = "CIRCUMNAV"
    const val MISSION_TYPE_CAP = "CAP"
    private const val MILITARY_RANGE_SAFETY_FACTOR = 0.92

    val PRIVATE_CHARTER_AIRLINE = Airline(
        iata = PRIVATE_CHARTER_IATA,
        icao = "PVT",
        name = "Private Charter",
        zh = "私人包機",
        iso = "",
        region = "GLOBAL",
        routeCount = 0,
        color = "#77C9DC",
        fleet = emptyList(),
        intlCapable = true,
        alliance = "",
        ticketPrefix = "000",
        regPrefix = "N"
    )

    val AIR_FORCE_AIRLINE = Airline(
        iata = AIR_FORCE_IATA,
        icao = "MIL",
        name = "Air Force",
        zh = "軍機任務",
        iso = "",
        region = "GLOBAL",
        routeCount = 0,
        color = "#9AA8B6",
        fleet = emptyList(),
        intlCapable = true,
        alliance = "",
        ticketPrefix = "001",
        regPrefix = "AF"
    )

    private val CURATED_MILITARY_CALLSIGNS: Map<String, String> = mapOf(
        "F16V" to "VIPER 01",
        "F15E" to "EAGLE 12",
        "F35A" to "GHOST 21",
        "F22" to "TALON 01",
        "EUFI" to "LANCER 04",
        "RFAL" to "VULCAN 07",
        "C130" to "HERKY 11",
        "A400" to "ATLAS 24",
        "C17" to "REACH 42",
        "C5M" to "HEAVY 05"
    )

    private val CURATED_PRIVATE_REGS: Map<String, String> = mapOf(
        "PC12" to "N120PC",
        "PC24" to "N240PC",
        "C208" to "N208CC",
        "C25C" to "N525CJ",
        "E55P" to "N300EP",
        "CL35" to "N350CL",
        "G650" to "N650GS",
        "G700" to "N700GS",
        "GL7T" to "N750GL"
    )

    private val LONG_RANGE_PRIVATE_PRIORITY = listOf("G650", "G700", "GL7T")

    private val FEATURED_HUBS = listOf(
        "TPE", "TSA", "KHH", "HND", "NRT", "KIX", "CTS", "ICN",
        "HKG", "SIN", "LHR", "JFK", "LAX", "AMS", "DXB", "SYD"
    )

    private val TAIWAN_GEMS = setOf("KNH", "MZG", "LZN", "TTT", "HUN", "KHH", "RMQ")

    private val CURATED_REGS: Map<String, List<String>> = mapOf(
        "B7" to listOf("B-17001", "B-17003", "B-17005", "B-17008", "B-17011", "B-17015"),
        "AE" to listOf("B-16851", "B-16852", "B-16855", "B-16857", "B-16859", "B-16860"),
        "DA" to listOf("B-55571", "B-55573", "B-55575", "B-55577"),
        "BR" to listOf("B-16701", "B-16722", "B-16736", "B-17801", "B-17806", "B-17881", "B-16206"),
        "CI" to listOf("B-18901", "B-18905", "B-18912", "B-18918", "B-18001", "B-18305", "B-18101"),
        "JX" to listOf("B-58501", "B-58503", "B-58505", "B-58301", "B-58201", "B-58208"),
        "IT" to listOf("B-50001", "B-50005", "B-50011", "B-50018", "B-50021"),
        "JL" to listOf("JA01XJ", "JA08XJ", "JA15XJ", "JA861J", "JA873J", "JA731J"),
        "NH" to listOf("JA801A", "JA812A", "JA873A", "JA891A", "JA788A", "JA381A"),
        "CX" to listOf("B-LRA", "B-LRG", "B-LXA", "B-KQA", "B-HNK", "B-LAA"),
        "SQ" to listOf("9V-SMA", "9V-SMF", "9V-SGA", "9V-SCA", "9V-SWI", "9V-SKU"),
        "EK" to listOf("A6-EEU", "A6-EUX", "A6-EQI", "A6-EGO", "A6-EXA")
    )

    // ---------- Geodesic Mathematics ----------

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) return 0.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2))
            .coerceIn(0.0, 1.0)
        return 2.0 * EARTH_RADIUS_KM * asin(sqrt(a))
    }

    fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) return 0.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        val deg = (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
        return if (deg.isFinite()) deg else 0.0
    }

    fun compassDir(deg: Int): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg % 360) + 360) % 360 + 22) / 45 % 8
        return dirs[idx]
    }

    fun offsetPoint(latDeg: Double, lonDeg: Double, bearingDeg: Double, distKm: Double): Pair<Double, Double> {
        if (!latDeg.isFinite() || !lonDeg.isFinite() || !bearingDeg.isFinite() || !distKm.isFinite()) {
            val safeLat = if (latDeg.isFinite()) latDeg.coerceIn(-82.0, 82.0) else 0.0
            val safeLon = if (lonDeg.isFinite()) normalizeLon(lonDeg) else 0.0
            return safeLat to safeLon
        }
        val ang = distKm / EARTH_RADIUS_KM
        val p1 = Math.toRadians(latDeg)
        val l1 = Math.toRadians(lonDeg)
        val brg = Math.toRadians(bearingDeg)
        val sinP2 = sin(p1) * cos(ang) + cos(p1) * sin(ang) * cos(brg)
        val p2 = asin(sinP2.coerceIn(-1.0, 1.0))
        val l2 = l1 + atan2(sin(brg) * sin(ang) * cos(p1), cos(ang) - sin(p1) * sin(p2))
        val lonOut = normalizeLon(Math.toDegrees(l2))
        return Math.toDegrees(p2).coerceIn(-82.0, 82.0) to lonOut
    }

    private fun normalizeLon(lonDeg: Double): Double {
        if (!lonDeg.isFinite()) return 0.0
        val wrapped = ((lonDeg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return if (wrapped == -180.0 && lonDeg > 0.0) 180.0 else wrapped
    }

    private fun isEastbound(origin: Airport, dest: Airport): Boolean {
        if (!origin.lon.isFinite() || !dest.lon.isFinite()) return true
        val delta = (((dest.lon - origin.lon + 540.0) % 360.0 + 360.0) % 360.0) - 180.0
        return delta >= 0.0
    }

    fun slerpLatLon(lat1: Double, lon1: Double, lat2: Double, lon2: Double, f: Double): Pair<Double, Double> {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite() || !f.isFinite()) {
            val safeLat = if (lat1.isFinite()) lat1.coerceIn(-90.0, 90.0) else 0.0
            val safeLon = if (lon1.isFinite()) normalizeLon(lon1) else 0.0
            return safeLat to safeLon
        }
        val t = f.coerceIn(0.0, 1.0)
        if (t <= 0.0) return lat1 to normalizeLon(lon1)
        if (t >= 1.0) return lat2 to normalizeLon(lon2)

        val p1 = Math.toRadians(lat1)
        val l1 = Math.toRadians(lon1)
        val p2 = Math.toRadians(lat2)
        val l2 = Math.toRadians(lon2)

        val x1 = cos(p1) * cos(l1)
        val y1 = cos(p1) * sin(l1)
        val z1 = sin(p1)

        val x2 = cos(p2) * cos(l2)
        val y2 = cos(p2) * sin(l2)
        val z2 = sin(p2)

        val dot = (x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0)
        val omega = acos(dot)
        if (omega < 1e-6) return lat1 to normalizeLon(lon1)

        val x: Double
        val y: Double
        val z: Double
        if (omega > PI - 1e-6) {
            // Antipodal points: pick a deterministic unit vector orthogonal to v1 and rotate by t * PI
            val (rx, ry, rz) = if (abs(z1) < 0.9) Triple(0.0, 0.0, 1.0) else Triple(1.0, 0.0, 0.0)
            val ux0 = y1 * rz - z1 * ry
            val uy0 = z1 * rx - x1 * rz
            val uz0 = x1 * ry - y1 * rx
            val uLen = sqrt(ux0 * ux0 + uy0 * uy0 + uz0 * uz0).coerceAtLeast(1e-9)
            val ux = ux0 / uLen
            val uy = uy0 / uLen
            val uz = uz0 / uLen
            val cosA = cos(t * PI)
            val sinA = sin(t * PI)
            x = cosA * x1 + sinA * ux
            y = cosA * y1 + sinA * uy
            z = cosA * z1 + sinA * uz
        } else {
            val sinO = sin(omega)
            val a = sin((1.0 - t) * omega) / sinO
            val b = sin(t * omega) / sinO
            x = a * x1 + b * x2
            y = a * y1 + b * y2
            z = a * z1 + b * z2
        }

        val lat = Math.toDegrees(atan2(z, sqrt(x * x + y * y)))
        val lon = Math.toDegrees(atan2(y, x))
        return lat to lon
    }

    fun sampleGreatCircle(lat1: Double, lon1: Double, lat2: Double, lon2: Double, steps: Int = 36): List<Pair<Double, Double>> {
        val n = max(2, steps)
        return (0..n).map { i -> slerpLatLon(lat1, lon1, lat2, lon2, i.toDouble() / n) }
    }

    fun hashStr(str: String): Int {
        var h = 2166136261L
        for (ch in str) {
            h = h xor ch.code.toLong()
            h = (h * 16777619L) and 0xFFFFFFFFL
        }
        val v = h.toInt()
        return if (v == Int.MIN_VALUE) 0 else abs(v)
    }

    // ---------- Bilingual Global Airport Search ----------

    fun searchAirports(
        db: AviationDatabase,
        query: String,
        limit: Int = 40,
        requireRoutes: Boolean = false,
        excludeIata: String? = null
    ): List<Airport> {
        if (limit <= 0) return emptyList()
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            val curated = FEATURED_HUBS.mapNotNull { db.airportByIata[it] }
                .filter { ap ->
                    ap.iata != excludeIata && (!requireRoutes || !db.routes[ap.iata].isNullOrEmpty())
                }
            if (curated.size >= limit) return curated.take(limit)
            val seen = curated.map { it.iata }.toHashSet()
            val extra = db.airports.asSequence()
                .filter { ap ->
                    ap.iata != excludeIata && ap.iata !in seen && (!requireRoutes || !db.routes[ap.iata].isNullOrEmpty())
                }
                .sortedByDescending { it.hubScore }
                .take(limit - curated.size)
                .toList()
            return curated + extra
        }

        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        return db.airports.mapNotNull { ap ->
            if (ap.iata == excludeIata) return@mapNotNull null
            if (requireRoutes && db.routes[ap.iata].isNullOrEmpty()) return@mapNotNull null
            val iataL = ap.iata.lowercase()
            val zhL = ap.zh.lowercase()
            val cityL = ap.city.lowercase()
            val nameL = ap.name.lowercase()
            val countryL = ap.country.lowercase()
            val hay = "$iataL $cityL $nameL $countryL $zhL"
            if (!tokens.all { hay.contains(it) }) return@mapNotNull null

            var score = ap.hubScore
            when {
                iataL == q -> score += 100000
                iataL.startsWith(q) -> score += 15000
            }
            when {
                cityL == q || zhL.split(" ").any { it == q } -> score += 12000
                cityL.startsWith(q) || zhL.contains(q) -> score += 5000
            }
            if (nameL.contains(q)) score += 2000
            if (countryL.startsWith(q)) score += 1800
            ap to score
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    // ---------- Metro Sibling Airports ----------

    fun getMetroSiblings(db: AviationDatabase, iata: String): List<Airport> {
        val code = iata.trim().uppercase()
        val group = db.metroByIata[code] ?: return emptyList()
        return group.airports.distinct().filter { it != code }.mapNotNull { db.airportByIata[it] }
    }

    // ---------- Featured Destinations by Continuous Duration Slider ----------

    fun durationWindowRange(targetMinutes: Int): IntRange {
        val safeTarget = targetMinutes.coerceIn(15, 1440)
        val window = max(22, min(125, (safeTarget * 0.24).roundToInt()))
        return max(15, safeTarget - window)..(safeTarget + window)
    }

    fun hasOutboundCommercialRoutes(db: AviationDatabase, iata: String): Boolean {
        val out = db.routes[iata.trim().uppercase()] ?: return false
        return out.values.any { it.carriers.isNotEmpty() }
    }

    fun findNearestCommercialHub(db: AviationDatabase, origin: Airport): DiversionCandidate? =
        findNearestDiversionAirports(
            db = db,
            lat = origin.lat,
            lon = origin.lon,
            excludeIatas = setOf(origin.iata),
            limit = 1,
            needLargeRunway = false
        ).firstOrNull()

    fun inspectDirectWindow(
        db: AviationDatabase,
        originIata: String,
        targetMinutes: Int
    ): DirectWindowRange {
        val origCode = originIata.trim().uppercase()
        val origin = db.airportByIata[origCode]
            ?: return DirectWindowRange(false, null, null)
        val windowRange = durationWindowRange(targetMinutes)
        var hasInWindow = false
        var bestShorter: FeaturedDest? = null
        var bestLonger: FeaturedDest? = null

        fun scan(origAp: Airport, isSibling: Boolean) {
            val outMap = db.routes[origAp.iata] ?: return
            for ((destCode, route) in outMap) {
                if (destCode == origCode || destCode == origAp.iata) continue
                if (route.carriers.isEmpty()) continue
                val destAp = db.airportByIata[destCode] ?: continue
                if (route.blockMin in windowRange) {
                    hasInWindow = true
                } else if (route.blockMin < windowRange.first) {
                    val prev = bestShorter
                    if (prev == null ||
                        route.blockMin > prev.blockMin ||
                        (route.blockMin == prev.blockMin && !isSibling && prev.isSiblingOrigin) ||
                        (route.blockMin == prev.blockMin && isSibling == prev.isSiblingOrigin && destAp.hubScore > prev.dest.hubScore)
                    ) {
                        bestShorter = FeaturedDest(
                            origin = origAp,
                            dest = destAp,
                            blockMin = route.blockMin,
                            carriers = route.carriers,
                            isSiblingOrigin = isSibling,
                            isConnecting = false,
                            isClosestFallback = true
                        )
                    }
                } else {
                    val prev = bestLonger
                    if (prev == null ||
                        route.blockMin < prev.blockMin ||
                        (route.blockMin == prev.blockMin && !isSibling && prev.isSiblingOrigin) ||
                        (route.blockMin == prev.blockMin && isSibling == prev.isSiblingOrigin && destAp.hubScore > prev.dest.hubScore)
                    ) {
                        bestLonger = FeaturedDest(
                            origin = origAp,
                            dest = destAp,
                            blockMin = route.blockMin,
                            carriers = route.carriers,
                            isSiblingOrigin = isSibling,
                            isConnecting = false,
                            isClosestFallback = true
                        )
                    }
                }
            }
        }

        scan(origin, false)
        getMetroSiblings(db, origCode).forEach { sib -> scan(sib, true) }

        return DirectWindowRange(
            hasDirectInWindow = hasInWindow,
            nearestShorterDirect = if (hasInWindow) null else bestShorter,
            nearestLongerDirect = if (hasInWindow) null else bestLonger
        )
    }

    fun featuredDestinations(
        db: AviationDatabase,
        originIata: String,
        targetMinutes: Int,
        limit: Int = 12
    ): List<FeaturedDest> {
        if (limit <= 0) return emptyList()
        val origCode = originIata.trim().uppercase()
        val origin = db.airportByIata[origCode] ?: return emptyList()
        val safeTarget = targetMinutes.coerceIn(15, 1440)
        val windowRange = durationWindowRange(safeTarget)
        val minM = windowRange.first
        val maxM = windowRange.last

        val directInWindow = LinkedHashMap<String, FeaturedDest>()
        val directFallbackByDest = LinkedHashMap<String, FeaturedDest>()

        fun collectDirect(origAp: Airport, isSibling: Boolean) {
            val outMap = db.routes[origAp.iata] ?: return
            for ((destCode, route) in outMap) {
                if (destCode == origCode || destCode == origAp.iata) continue
                if (route.carriers.isEmpty()) continue
                val destAp = db.airportByIata[destCode] ?: continue
                val diff = abs(route.blockMin - safeTarget)
                val twBoost = if (origAp.iso == "TW" && destCode in TAIWAN_GEMS) 65.0 else 0.0
                val carrierBonus = min(route.carriers.size, 5) * 6.0
                val score = 1000.0 - diff * 12.0 + destAp.hubScore * 0.12 + carrierBonus + twBoost - (if (isSibling) 85.0 else 0.0)
                val item = FeaturedDest(
                    origin = origAp,
                    dest = destAp,
                    blockMin = route.blockMin,
                    carriers = route.carriers,
                    isSiblingOrigin = isSibling,
                    isConnecting = false,
                    score = score
                )
                val prevFallback = directFallbackByDest[destCode]
                if (prevFallback == null ||
                    diff < abs(prevFallback.blockMin - safeTarget) ||
                    (diff == abs(prevFallback.blockMin - safeTarget) && item.score > prevFallback.score)
                ) {
                    directFallbackByDest[destCode] = item
                }
                if (route.blockMin in minM..maxM) {
                    val prevWin = directInWindow[destCode]
                    if (prevWin == null || item.score > prevWin.score) {
                        directInWindow[destCode] = item
                    }
                }
            }
        }

        collectDirect(origin, false)
        getMetroSiblings(db, origCode).forEach { sib -> collectDirect(sib, true) }

        val candidates = ArrayList<FeaturedDest>(directInWindow.values)
        val bestConnInWindow = LinkedHashMap<String, FeaturedDest>()
        val bestConnFallback = LinkedHashMap<String, FeaturedDest>()

        // Include real 1-stop connecting destinations when target >= 5h (300m) or fewer than 8 direct matches
        if (candidates.size < 8 || safeTarget >= 300) {
            val firstLegs = (db.routes[origCode] ?: emptyMap())
                .entries
                .mapNotNull { (hubCode, r) ->
                    if (r.carriers.isEmpty()) return@mapNotNull null
                    val hub = db.airportByIata[hubCode] ?: return@mapNotNull null
                    if (hub.size >= 2 && r.blockMin < safeTarget - 40) Triple(hub, r, hub.hubScore) else null
                }
                .sortedByDescending { it.third }
                .take(24)

            for ((hub, r1, _) in firstLegs) {
                val secondMap = db.routes[hub.iata] ?: continue
                for ((destCode, r2) in secondMap) {
                    if (destCode == origCode || destCode == hub.iata || destCode in directInWindow) continue
                    if (r2.carriers.isEmpty()) continue
                    val destAp = db.airportByIata[destCode] ?: continue
                    val shared = r1.carriers.filter { it in r2.carriers }
                    val shareCarrier = shared.isNotEmpty()
                    val layover = computeLayoverMin(origin, hub, destAp, shareCarrier)
                    val total = r1.blockMin + layover + r2.blockMin
                    val gcKm = max(1.0, haversineKm(origin.lat, origin.lon, destAp.lat, destAp.lon))
                    val legKm = haversineKm(origin.lat, origin.lon, hub.lat, hub.lon) + haversineKm(hub.lat, hub.lon, destAp.lat, destAp.lon)
                    if (legKm > max(gcKm * 1.65, gcKm + 650.0)) continue

                    val diff = abs(total - safeTarget)
                    val score = 760.0 - diff * 10.0 + destAp.hubScore * 0.12 + (if (shareCarrier) 30.0 else 0.0)
                    val carriers = if (shareCarrier) shared + r1.carriers.filterNot { it in shared } else r1.carriers
                    val item = FeaturedDest(
                        origin = origin,
                        dest = destAp,
                        blockMin = total,
                        carriers = carriers,
                        isSiblingOrigin = false,
                        isConnecting = true,
                        viaIata = hub.iata,
                        score = score
                    )
                    val prevFb = bestConnFallback[destCode]
                    if (prevFb == null || diff < abs(prevFb.blockMin - safeTarget) ||
                        (diff == abs(prevFb.blockMin - safeTarget) && score > prevFb.score)
                    ) {
                        bestConnFallback[destCode] = item
                    }
                    if (total in minM..maxM) {
                        val prev = bestConnInWindow[destCode]
                        if (prev == null || score > prev.score) {
                            bestConnInWindow[destCode] = item
                        }
                    }
                }
            }
            candidates.addAll(bestConnInWindow.values)
        }

        // Balance direct & connecting results when 8h+ (480m+) slider is used without wasting unused slots
        val sorted = candidates.sortedByDescending { it.score }
        if (sorted.isNotEmpty()) {
            if (safeTarget >= 480 && limit >= 2) {
                val allDirects = sorted.filter { !it.isConnecting }
                val allConns = sorted.filter { it.isConnecting }
                val connQuota = min(allConns.size, limit / 2)
                val chosenDirects = allDirects.take(limit - connQuota)
                val chosenConns = allConns.take(limit - chosenDirects.size)
                val merged = (chosenDirects + chosenConns).sortedByDescending { it.score }
                if (merged.isNotEmpty()) return merged.take(limit)
            }
            return sorted.take(limit)
        }

        // Closest-available fallback (deduplicated across siblings + 1-stop supplement for long-haul from regional stations)
        val fallbackPool = LinkedHashMap<String, FeaturedDest>(directFallbackByDest)
        for ((destCode, connItem) in bestConnFallback) {
            if (destCode !in fallbackPool) {
                fallbackPool[destCode] = connItem
            }
        }
        return fallbackPool.values
            .sortedWith(
                compareBy<FeaturedDest> { abs(it.blockMin - safeTarget) }
                    .thenBy { if (it.isConnecting) 1 else 0 }
                    .thenByDescending { it.score }
            )
            .take(min(limit, 8))
            .map { it.copy(isClosestFallback = true) }
    }

    // ---------- Direct, 1-Stop & 2-Stop Real Itinerary Search (Full Carriers + Alliance) ----------

    fun findItineraries(db: AviationDatabase, originIata: String, destIata: String): List<Itinerary> {
        val origCode = originIata.trim().uppercase()
        val destCode = destIata.trim().uppercase()
        val origin = db.airportByIata[origCode] ?: return emptyList()
        val dest = db.airportByIata[destCode] ?: return emptyList()
        if (origCode == destCode) return emptyList()

        val results = ArrayList<Itinerary>()

        // 1. Direct route
        val direct = db.routes[origCode]?.get(destCode)
        if (direct != null && direct.carriers.isNotEmpty()) {
            val sortedCarriers = sortCarriers(db, direct.carriers, origin, dest)
            val leg = ItineraryLeg(
                origin = origin,
                dest = dest,
                blockMin = direct.blockMin,
                carriers = sortedCarriers,
                selectedCarrier = sortedCarriers.first()
            )
            results.add(
                Itinerary(
                    stops = 0,
                    legs = listOf(leg),
                    layovers = emptyList(),
                    totalBlockMin = direct.blockMin,
                    totalAirMin = direct.blockMin,
                    sameCarrier = true,
                    viaIatas = emptyList()
                )
            )
        }

        val gcKm = haversineKm(origin.lat, origin.lon, dest.lat, dest.lon)
        val outOrigin = db.routes[origCode] ?: emptyMap()

        // 2. Real 1-stop connecting itineraries (included whenever no direct OR medium/long-haul >= 1200km / 180m)
        val shouldIncludeOneStop = results.isEmpty() || gcKm >= 1200.0 || (direct?.blockMin ?: 0) >= 180
        if (shouldIncludeOneStop) {
            val maxTotalKm1 = max(gcKm * 1.75, gcKm + 650.0)
            val oneStops = ArrayList<Pair<Itinerary, Double>>()
            for ((hubCode, r1) in outOrigin) {
                if (hubCode == origCode || hubCode == destCode) continue
                val r2 = db.routes[hubCode]?.get(destCode) ?: continue
                if (r1.carriers.isEmpty() || r2.carriers.isEmpty()) continue
                val hub = db.airportByIata[hubCode] ?: continue
                val d1 = haversineKm(origin.lat, origin.lon, hub.lat, hub.lon)
                val d2 = haversineKm(hub.lat, hub.lon, dest.lat, dest.lon)
                if (d1 + d2 > maxTotalKm1) continue
                val detour = (d1 + d2) / max(1.0, gcKm)

                val shared = r1.carriers.filter { it in r2.carriers }
                val sameCarrier = shared.isNotEmpty()
                val alliance = findSharedAlliance(db, r1.carriers, r2.carriers)

                // Keep ALL real operating carriers selectable on each leg; align default carrier on both legs when shared
                val c1All = sortCarriers(db, r1.carriers, origin, hub, preferredFirst = shared)
                val leg2Preferred = if (sameCarrier && c1All.first() in shared) listOf(c1All.first()) else shared
                val c2All = sortCarriers(db, r2.carriers, hub, dest, preferredFirst = leg2Preferred)

                val layover = computeLayoverMin(origin, hub, dest, sameCarrier)
                val totalBlock = r1.blockMin + layover + r2.blockMin
                val itin = Itinerary(
                    stops = 1,
                    legs = listOf(
                        ItineraryLeg(origin, hub, r1.blockMin, c1All, c1All.first()),
                        ItineraryLeg(hub, dest, r2.blockMin, c2All, c2All.first())
                    ),
                    layovers = listOf(layover),
                    totalBlockMin = totalBlock,
                    totalAirMin = r1.blockMin + r2.blockMin,
                    sameCarrier = sameCarrier,
                    viaIatas = listOf(hubCode),
                    sharedAlliance = alliance
                )
                val allianceBonus = if (alliance.isNotBlank()) 25.0 else 0.0
                val score = totalBlock + (detour - 1.0) * 180.0 - (if (sameCarrier) 58.0 else 0.0) - allianceBonus - hub.hubScore * 0.45
                oneStops.add(itin to score)
            }

            val maxOneStops = if (results.isEmpty()) 6 else 4
            results.addAll(oneStops.sortedBy { it.second }.take(maxOneStops).map { it.first })
        }

        if (results.isNotEmpty()) {
            return results
        }

        // 3. 2-stop fallback via major hubs
        val maxTotalKm2 = max(gcKm * 1.98, gcKm + 1100.0)
        val topHubsFromOrigin = outOrigin.entries
            .mapNotNull { (code, r) ->
                if (code == origCode || code == destCode || r.carriers.isEmpty()) return@mapNotNull null
                db.airportByIata[code]?.let { Triple(it, r, it.hubScore) }
            }
            .sortedByDescending { it.third }
            .take(24)

        val twoStops = ArrayList<Pair<Itinerary, Double>>()
        for ((h1, r1, _) in topHubsFromOrigin) {
            val midMap = db.routes[h1.iata] ?: continue
            val d1 = haversineKm(origin.lat, origin.lon, h1.lat, h1.lon)
            if (d1 > maxTotalKm2 * 0.78) continue

            val secondHops = midMap.entries
                .mapNotNull { (h2Code, r2) ->
                    if (h2Code == origCode || h2Code == destCode || h2Code == h1.iata || r2.carriers.isEmpty()) {
                        return@mapNotNull null
                    }
                    val r3 = db.routes[h2Code]?.get(destCode) ?: return@mapNotNull null
                    if (r3.carriers.isEmpty()) return@mapNotNull null
                    val h2 = db.airportByIata[h2Code] ?: return@mapNotNull null
                    Triple(h2, r2, r3)
                }
                .sortedByDescending { it.first.hubScore }
                .take(8)

            for ((h2, r2, r3) in secondHops) {
                val totalDist = d1 +
                    haversineKm(h1.lat, h1.lon, h2.lat, h2.lon) +
                    haversineKm(h2.lat, h2.lon, dest.lat, dest.lon)
                if (totalDist > maxTotalKm2) continue

                val shared12 = r1.carriers.filter { it in r2.carriers }
                val shared23 = r2.carriers.filter { it in r3.carriers }
                val c1 = sortCarriers(db, r1.carriers, origin, h1, preferredFirst = shared12)
                val c2 = sortCarriers(db, r2.carriers, h1, h2, preferredFirst = (shared12 + shared23).distinct())
                val c3 = sortCarriers(db, r3.carriers, h2, dest, preferredFirst = shared23)
                val l1 = computeLayoverMin(origin, h1, h2, shared12.isNotEmpty())
                val l2 = computeLayoverMin(h1, h2, dest, shared23.isNotEmpty())
                val totalBlock = r1.blockMin + l1 + r2.blockMin + l2 + r3.blockMin
                val itin = Itinerary(
                    stops = 2,
                    legs = listOf(
                        ItineraryLeg(origin, h1, r1.blockMin, c1, c1.first()),
                        ItineraryLeg(h1, h2, r2.blockMin, c2, c2.first()),
                        ItineraryLeg(h2, dest, r3.blockMin, c3, c3.first())
                    ),
                    layovers = listOf(l1, l2),
                    totalBlockMin = totalBlock,
                    totalAirMin = r1.blockMin + r2.blockMin + r3.blockMin,
                    sameCarrier = (c1.first() == c2.first() && c2.first() == c3.first()),
                    viaIatas = listOf(h1.iata, h2.iata),
                    sharedAlliance = findSharedAlliance(db, c1, c2, c3)
                )
                val score = totalBlock - min(50.0, (h1.hubScore + h2.hubScore) * 0.04)
                twoStops.add(itin to score)
            }
        }
        return twoStops.sortedBy { it.second }.distinctBy { it.first.viaIatas }.take(5).map { it.first }
    }

    private fun findSharedAlliance(db: AviationDatabase, c1: List<String>, c2: List<String>): String {
        val set1 = c1.mapNotNull { db.airlineByIata[it]?.alliance?.takeIf { a -> a.isNotBlank() } }.toSet()
        for (code in c2) {
            val a = db.airlineByIata[code]?.alliance
            if (!a.isNullOrBlank() && a in set1) return a
        }
        return ""
    }

    private fun findSharedAlliance(
        db: AviationDatabase,
        c1: List<String>,
        c2: List<String>,
        c3: List<String>
    ): String {
        fun alliancesOf(codes: List<String>): Set<String> =
            codes.mapNotNullTo(LinkedHashSet()) { code ->
                db.airlineByIata[code]?.alliance?.takeIf { it.isNotBlank() }
            }
        val set2 = alliancesOf(c2)
        val set3 = alliancesOf(c3)
        for (code in c1) {
            val alliance = db.airlineByIata[code]?.alliance
            if (!alliance.isNullOrBlank() && alliance in set2 && alliance in set3) {
                return alliance
            }
        }
        return ""
    }

    private fun computeLayoverMin(orig: Airport, hub: Airport, dest: Airport, sameCarrier: Boolean): Int {
        val leg1Intl = orig.iso != hub.iso
        val leg2Intl = hub.iso != dest.iso
        val h = hashStr("${orig.iata}-${hub.iata}-${dest.iata}")
        return when {
            !leg1Intl && !leg2Intl -> if (sameCarrier) 50 + (h % 16) else 65 + (h % 16)
            leg1Intl && leg2Intl -> if (sameCarrier) 80 + (h % 25) else 105 + (h % 25)
            else -> if (sameCarrier) 75 + (h % 20) else 95 + (h % 20)
        }
    }

    private fun sortCarriers(
        db: AviationDatabase,
        codes: List<String>,
        orig: Airport,
        dest: Airport,
        preferredFirst: List<String> = emptyList()
    ): List<String> {
        val prefSet = preferredFirst.toSet()
        return codes.distinct().sortedByDescending { code ->
            val al = db.airlineByIata[code]
            var s = al?.routeCount ?: 0
            if (code in prefSet) s += 5000
            if (al?.iso == orig.iso) s += 800
            if (al?.iso == dest.iso) s += 350
            if (code in setOf("BR", "CI", "JX", "JL", "NH", "SQ", "CX", "KE", "B7", "AE")) s += 400
            s
        }
    }

    // ---------- Strict Airline Fleet Filtering & Role/Runway Compatibility ----------

    fun isAircraftRunwayCompatible(aircraft: Aircraft, airport: Airport): Boolean =
        airport.size >= aircraft.minRunwaySize

    fun isAircraftRouteRunwayCompatible(aircraft: Aircraft, origin: Airport, dest: Airport): Boolean =
        isAircraftRunwayCompatible(aircraft, origin) && isAircraftRunwayCompatible(aircraft, dest)

    fun getAircraftByRole(db: AviationDatabase, roles: Set<String>): List<Aircraft> {
        if (roles.isEmpty()) return emptyList()
        val normalized = roles.mapTo(HashSet(roles.size)) { it.trim().lowercase() }
        return db.aircraftList.filter { it.operationRole.lowercase() in normalized }
    }

    fun isAircraftWithinCorridorRange(aircraft: Aircraft, corridor: AirwayCorridor): Boolean =
        corridor.totalKm <= aircraft.maxRangeKm

    fun isAircraftCeilingCompatible(aircraft: Aircraft, minCruiseAltFt: Int): Boolean =
        minCruiseAltFt <= 0 || aircraft.serviceCeilingFt >= minCruiseAltFt

    fun isAircraftCeilingCompatible(aircraft: Aircraft, corridor: AirwayCorridor): Boolean =
        isAircraftCeilingCompatible(aircraft, corridor.minCruiseAltFt)

    fun formatCeilingRequirement(minCruiseAltFt: Int, lang: AppLang): String {
        val fl = (minCruiseAltFt / 100).coerceAtLeast(1)
        return if (lang == AppLang.EN) "Req FL$fl" else "需 FL$fl"
    }

    fun formatAirspaceBadge(corridor: AirwayCorridor, lang: AppLang): String? {
        if (corridor.isClosedLoop) {
            return if (corridor.id.startsWith("MISSION-CAP")) {
                if (lang == AppLang.EN) "RACETRACK" else "Racetrack"
            } else {
                if (lang == AppLang.EN) "CLOSED LOOP" else "閉合航線"
            }
        }
        val tagLabel = when (corridor.airspaceTag) {
            AirwayCorridor.TAG_HIGH_TERRAIN -> "HIGH TERRAIN"
            AirwayCorridor.TAG_RESTRICTED_ADVISORY -> "RESTRICTED"
            else -> return null
        }
        val delta = corridor.totalTimeDeltaMin
        val suffix = when {
            delta > 0 -> "+${delta}m"
            corridor.minCruiseAltFt > 0 -> corridor.minCruiseFlLabel
            delta < 0 -> "${delta}m"
            else -> ""
        }
        return if (suffix.isNotEmpty()) "$tagLabel · $suffix" else tagLabel
    }

    fun effectiveMaxRangeKm(aircraft: Aircraft, safetyFactor: Double = PRIVATE_RANGE_SAFETY_FACTOR): Int {
        val safeFactor = if (safetyFactor.isFinite()) safetyFactor.coerceIn(0.5, 1.0) else PRIVATE_RANGE_SAFETY_FACTOR
        return max(1, (aircraft.maxRangeKm * safeFactor).roundToInt())
    }

    fun getPrivateFleet(db: AviationDatabase): List<Aircraft> =
        getAircraftByRole(db, setOf(Aircraft.ROLE_PRIVATE))

    fun getMilitaryFleet(db: AviationDatabase): List<Aircraft> =
        getAircraftByRole(db, setOf(Aircraft.ROLE_MILITARY_FIGHTER, Aircraft.ROLE_MILITARY_TRANSPORT))

    fun isMilitaryAircraft(aircraft: Aircraft): Boolean =
        aircraft.operationRole == Aircraft.ROLE_MILITARY_FIGHTER ||
            aircraft.operationRole == Aircraft.ROLE_MILITARY_TRANSPORT

    fun effectiveMilitaryRangeKm(aircraft: Aircraft, safetyFactor: Double = MILITARY_RANGE_SAFETY_FACTOR): Int {
        val baseKm = aircraft.ferryRangeKm?.takeIf { it > 0 } ?: aircraft.maxRangeKm
        val safeFactor = if (safetyFactor.isFinite()) safetyFactor.coerceIn(0.5, 1.0) else MILITARY_RANGE_SAFETY_FACTOR
        return max(1, (baseKm * safeFactor).roundToInt())
    }

    fun militarySeatValue(aircraft: Aircraft, usesAar: Boolean): String =
        if (usesAar && aircraft.airRefuelCapable) AIR_FORCE_SEAT_AAR else AIR_FORCE_SEAT_PILOT

    fun generateMilitaryCallsign(aircraft: Aircraft, originIata: String = "", destIata: String = ""): String {
        val code = aircraft.code.trim().uppercase()
        CURATED_MILITARY_CALLSIGNS[code]?.let { return it }
        val pool = if (aircraft.operationRole == Aircraft.ROLE_MILITARY_FIGHTER) {
            listOf("VIPER", "EAGLE", "GHOST", "LANCER")
        } else {
            listOf("REACH", "ATLAS", "HERKY", "HEAVY")
        }
        val h = hashStr("MIL-$code-$originIata-$destIata")
        return "${pool[h % pool.size]} %02d".format(1 + (h % 89))
    }

    fun computeMilitaryBlockMin(distanceKm: Double, aircraft: Aircraft): Int {
        val safeDist = if (distanceKm.isFinite()) max(15.0, distanceKm) else 15.0
        val cruiseKmh = if (aircraft.cruiseKmh > 0) aircraft.cruiseKmh.toDouble() else 900.0
        val groundMin = if (aircraft.operationRole == Aircraft.ROLE_MILITARY_FIGHTER) 10 else 16
        val climbAdjMin = if (aircraft.operationRole == Aircraft.ROLE_MILITARY_FIGHTER) 5 else 10
        val airMin = ((safeDist / cruiseKmh) * 60.0 + climbAdjMin).roundToInt()
        return max(15, airMin + groundMin)
    }

    fun buildMilitaryScheduleSlot(
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        blockMin: Int,
        callsign: String,
        depHhMm: String? = null,
        nowInstant: Instant = Instant.now()
    ): ScheduleSlot {
        val safeBlockMin = max(15, blockMin)
        val resolvedDep = depHhMm?.takeIf { it.isNotBlank() } ?: currentLocalHhMm(origin.tzOffset, nowInstant)
        val (arrStr, dayOff) = computeArrivalLocal(resolvedDep, safeBlockMin, origin.tzOffset, dest.tzOffset)
        return ScheduleSlot(
            flightNumber = callsign.take(24),
            dep = resolvedDep,
            arr = arrStr,
            dayOffset = dayOff,
            aircraftCode = aircraft.code,
            terminal = "OPS",
            gate = "PAD",
            isReal = false
        )
    }

    fun recommendMilitaryAircraft(
        db: AviationDatabase,
        origin: Airport,
        dest: Airport,
        preferredCode: String? = null
    ): Aircraft? {
        val fleet = getMilitaryFleet(db)
        if (fleet.isEmpty()) return null
        val compatible = fleet.filter { isAircraftRouteRunwayCompatible(it, origin, dest) }
        if (compatible.isEmpty()) return null

        val pref = preferredCode?.trim()?.uppercase()
        if (!pref.isNullOrBlank()) {
            compatible.firstOrNull { it.code == pref }?.let { return it }
        }
        if (origin.size == 1 || dest.size == 1) {
            for (code in listOf("C130", "A400", "C17")) {
                compatible.firstOrNull { it.code == code }?.let { return it }
            }
        }
        return compatible.firstOrNull { it.code == "F16V" }
            ?: compatible.firstOrNull { it.code == "F15E" }
            ?: compatible.firstOrNull { it.code == "C17" }
            ?: compatible.first()
    }

    fun generatePrivateTailRegistration(aircraftCode: String, originIata: String = "", destIata: String = ""): String {
        val code = aircraftCode.trim().uppercase()
        CURATED_PRIVATE_REGS[code]?.let { return it }
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val h = hashStr("PVT-$code-$originIata-$destIata")
        return "N${100 + (h % 899)}${letters[h % letters.length]}${letters[(h / 7) % letters.length]}"
    }

    fun computeCharterBlockMin(distanceKm: Double, aircraft: Aircraft): Int {
        val safeDist = if (distanceKm.isFinite()) max(10.0, distanceKm) else 10.0
        val cruiseKmh = if (aircraft.cruiseKmh > 0) aircraft.cruiseKmh.toDouble() else 820.0
        val groundMin = when {
            safeDist < 250.0 -> 10
            safeDist < 1200.0 -> 14
            else -> 18
        }
        val airMin = ((safeDist / cruiseKmh) * 60.0 + 10.0).roundToInt()
        return max(15, airMin + groundMin)
    }

    fun buildPrivateScheduleSlot(
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        blockMin: Int,
        tailReg: String,
        depHhMm: String? = null,
        nowInstant: Instant = Instant.now()
    ): ScheduleSlot {
        val safeBlockMin = max(15, blockMin)
        val resolvedDep = depHhMm?.takeIf { it.isNotBlank() } ?: currentLocalHhMm(origin.tzOffset, nowInstant)
        val (arrStr, dayOff) = computeArrivalLocal(resolvedDep, safeBlockMin, origin.tzOffset, dest.tzOffset)
        return ScheduleSlot(
            flightNumber = tailReg.take(24),
            dep = resolvedDep,
            arr = arrStr,
            dayOffset = dayOff,
            aircraftCode = aircraft.code,
            terminal = "FBO",
            gate = "PVT",
            isReal = false
        )
    }

    fun recommendPrivateAircraft(
        db: AviationDatabase,
        origin: Airport,
        dest: Airport,
        preferredCode: String? = null,
        corridorTotalKm: Int? = null
    ): Aircraft? {
        val fleet = getPrivateFleet(db)
        if (fleet.isEmpty()) return null
        val compatible = fleet.filter { isAircraftRouteRunwayCompatible(it, origin, dest) }
        if (compatible.isEmpty()) return null

        val pref = preferredCode?.trim()?.uppercase()
        if (!pref.isNullOrBlank()) {
            compatible.firstOrNull { it.code == pref }?.let { return it }
        }

        val distKm = corridorTotalKm?.takeIf { it > 0 }?.toDouble()
            ?: haversineKm(origin.lat, origin.lon, dest.lat, dest.lon)
        val nonstopCapable = compatible.filter { distKm <= effectiveMaxRangeKm(it) }

        if (nonstopCapable.isNotEmpty()) {
            if (distKm >= 5500.0) {
                for (code in LONG_RANGE_PRIVATE_PRIORITY) {
                    nonstopCapable.firstOrNull { it.code == code }?.let { return it }
                }
                return nonstopCapable.maxByOrNull { it.maxRangeKm }
            }
            if (distKm >= 2600.0) {
                for (code in listOf("CL35", "G650", "G700", "GL7T", "C25C", "PC24", "E55P")) {
                    nonstopCapable.firstOrNull { it.code == code }?.let { return it }
                }
            }
            if (origin.size == 1 || dest.size == 1) {
                for (code in listOf("PC24", "E55P", "C25C", "PC12", "C208")) {
                    nonstopCapable.firstOrNull { it.code == code }?.let { return it }
                }
            }
            return nonstopCapable.firstOrNull { it.code == "CL35" }
                ?: nonstopCapable.firstOrNull { it.code == "PC24" }
                ?: nonstopCapable.firstOrNull { it.code == "G650" }
                ?: nonstopCapable.minByOrNull { it.maxRangeKm }
        }

        // Ultra-long route exceeding compatible fleet: prefer longest-range jet to minimize tech stops
        for (code in LONG_RANGE_PRIVATE_PRIORITY) {
            compatible.firstOrNull { it.code == code }?.let { return it }
        }
        return compatible.maxByOrNull { it.maxRangeKm }
    }

    /**
     * Global destination discovery for Private Charter based purely on real aircraft cruise speed
     * and runway size compatibility across all airports in the dataset (no Scenic Loop).
     */
    fun featuredDestinationsPrivate(
        db: AviationDatabase,
        originIata: String,
        aircraft: Aircraft,
        targetMinutes: Int,
        limit: Int = 12
    ): List<FeaturedDest> {
        if (limit <= 0) return emptyList()
        val origCode = originIata.trim().uppercase()
        val origin = db.airportByIata[origCode] ?: return emptyList()
        if (!isAircraftRunwayCompatible(aircraft, origin)) return emptyList()

        val safeTarget = targetMinutes.coerceIn(15, 1440)
        val windowRange = durationWindowRange(safeTarget)
        val safeRangeKm = effectiveMaxRangeKm(aircraft).toDouble()

        val inWindow = ArrayList<FeaturedDest>()
        val fallbacks = ArrayList<FeaturedDest>()

        for (ap in db.airports) {
            if (ap.iata == origCode) continue
            if (!isAircraftRunwayCompatible(aircraft, ap)) continue
            val distKm = haversineKm(origin.lat, origin.lon, ap.lat, ap.lon)
            if (distKm < 25.0) continue

            val needsTechStop = distKm > safeRangeKm
            val estBlockMin = computeCharterBlockMin(distKm, aircraft) + if (needsTechStop) 38 else 0
            val diff = abs(estBlockMin - safeTarget)
            val rangePenalty = if (needsTechStop) 220.0 else 0.0
            val foreignVariety = if (ap.iso != origin.iso && safeTarget >= 90) 20.0 else 0.0
            val score = 1000.0 - diff * 10.0 + ap.hubScore * 0.65 + foreignVariety - rangePenalty

            val item = FeaturedDest(
                origin = origin,
                dest = ap,
                blockMin = estBlockMin,
                carriers = listOf(PRIVATE_CHARTER_IATA),
                isSiblingOrigin = false,
                isConnecting = needsTechStop,
                viaIata = null,
                score = score,
                isClosestFallback = false,
                isPrivateCharter = true,
                techStopIata = if (needsTechStop) "TECH" else null
            )
            if (estBlockMin in windowRange) {
                inWindow.add(item)
            } else {
                fallbacks.add(item)
            }
        }

        val primaryPool = if (inWindow.isNotEmpty()) {
            inWindow.sortedByDescending { it.score }
        } else {
            fallbacks.sortedWith(
                compareBy<FeaturedDest> { abs(it.blockMin - safeTarget) }
                    .thenBy { if (it.isConnecting) 1 else 0 }
                    .thenByDescending { it.score }
            ).map { it.copy(isClosestFallback = true) }
        }

        // Balance country/region diversity so hubs from one dense region don't crowd out the entire row
        val chosen = ArrayList<FeaturedDest>(limit)
        val perIsoCount = HashMap<String, Int>()
        val overflow = ArrayList<FeaturedDest>()
        for (cand in primaryPool) {
            if (chosen.size >= limit) break
            val isoKey = cand.dest.iso.ifBlank { cand.dest.iata }
            val count = perIsoCount[isoKey] ?: 0
            if (count < 2) {
                chosen.add(cand)
                perIsoCount[isoKey] = count + 1
            } else {
                overflow.add(cand)
            }
        }
        for (extra in overflow) {
            if (chosen.size >= limit) break
            chosen.add(extra)
        }
        return chosen
    }

    private fun computeTechStopDurationMin(seed: String): Int {
        val span = TECH_STOP_MAX_MIN - TECH_STOP_MIN_MIN + 1
        return TECH_STOP_MIN_MIN + (hashStr("TECHSTOP-$seed") % span)
    }

    private fun buildTechStopFilterBox(origin: Airport, dest: Airport, padDeg: Double): Triple<Double, Double, Boolean> {
        var minLat = min(origin.lat, dest.lat)
        var maxLat = max(origin.lat, dest.lat)
        var crossesPolar = maxLat > 65.0 || minLat < -65.0
        for (i in 1..7) {
            val (lat, _) = slerpLatLon(origin.lat, origin.lon, dest.lat, dest.lon, i / 8.0)
            if (lat < minLat) minLat = lat
            if (lat > maxLat) maxLat = lat
            if (abs(lat) > 65.0) crossesPolar = true
        }
        return Triple(
            (minLat - padDeg).coerceAtLeast(-90.0),
            (maxLat + padDeg).coerceAtMost(90.0),
            crossesPolar
        )
    }

    private fun buildCharterLeg(
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        corridor: AirwayCorridor,
        tailReg: String,
        depHhMm: String
    ): Pair<ItineraryLeg, Int> {
        val baseBlockMin = computeCharterBlockMin(corridor.greatCircleKm.toDouble(), aircraft)
        val totalLegMin = (baseBlockMin.toLong() + corridor.windMin + corridor.distDeltaMin)
            .coerceIn(15L, 3000L).toInt()
        val slot = buildPrivateScheduleSlot(origin, dest, aircraft, totalLegMin, tailReg, depHhMm)
        val leg = ItineraryLeg(
            origin = origin,
            dest = dest,
            blockMin = baseBlockMin,
            carriers = listOf(PRIVATE_CHARTER_IATA),
            selectedCarrier = PRIVATE_CHARTER_IATA,
            selectedSchedule = slot,
            selectedAircraftCode = aircraft.code,
            selectedCorridorId = corridor.id
        )
        return leg to totalLegMin
    }

    private fun buildMilitaryLeg(
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        corridor: AirwayCorridor,
        callsign: String,
        depHhMm: String,
        extraRendezvousMin: Int = 0
    ): Pair<ItineraryLeg, Int> {
        val refDistKm = if (corridor.isClosedLoop) corridor.totalKm.toDouble() else corridor.greatCircleKm.toDouble()
        val baseBlockMin = computeMilitaryBlockMin(refDistKm, aircraft) + extraRendezvousMin
        val totalLegMin = if (corridor.isClosedLoop) {
            baseBlockMin.coerceIn(15, 3000)
        } else {
            (baseBlockMin.toLong() + corridor.windMin + corridor.distDeltaMin)
                .coerceIn(15L, 3000L).toInt()
        }
        val slot = buildMilitaryScheduleSlot(origin, dest, aircraft, totalLegMin, callsign, depHhMm)
        val leg = ItineraryLeg(
            origin = origin,
            dest = dest,
            blockMin = baseBlockMin,
            carriers = listOf(AIR_FORCE_IATA),
            selectedCarrier = AIR_FORCE_IATA,
            selectedSchedule = slot,
            selectedAircraftCode = aircraft.code,
            selectedCorridorId = corridor.id
        )
        return leg to totalLegMin
    }

    private fun findTechStopItinerary(
        db: AviationDatabase,
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        safeRangeKm: Double,
        operationMode: OperationMode,
        nowInstant: Instant = Instant.now(),
        legBuilder: (Airport, Airport, AirwayCorridor, String) -> Pair<ItineraryLeg, Int>
    ): Itinerary? {
        val dep1Local = currentLocalHhMm(origin.tzOffset, nowInstant)
        val gcKm = max(10.0, haversineKm(origin.lat, origin.lon, dest.lat, dest.lon))
        val latPad = (safeRangeKm / 111.0).coerceIn(10.0, 48.0)
        val (latLo, latHi, crossesPolar) = buildTechStopFilterBox(origin, dest, latPad)
        val compatibleAirports = db.airports.filter { ap ->
            ap.iata != origin.iata &&
                ap.iata != dest.iata &&
                isAircraftRunwayCompatible(aircraft, ap) &&
                (crossesPolar || ap.lat in latLo..latHi)
        }

        // 1. Attempt single Tech Stop along the great-circle corridor
        val maxTotal1 = max(gcKm * 1.48, gcKm + 1400.0)
        val singleCandidates = compatibleAirports.mapNotNull { stop ->
            val d1 = haversineKm(origin.lat, origin.lon, stop.lat, stop.lon)
            if (d1 < 80.0 || d1 > safeRangeKm) return@mapNotNull null
            val d2 = haversineKm(stop.lat, stop.lon, dest.lat, dest.lon)
            if (d2 < 80.0 || d2 > safeRangeKm) return@mapNotNull null
            if (d1 + d2 > maxTotal1) return@mapNotNull null
            val detour = (d1 + d2) - gcKm
            val imbalance = abs(d1 - d2)
            val score = detour * 1.4 + imbalance * 0.12 - stop.hubScore * 5.0 - stop.size * 60.0
            Triple(stop, d1 + d2, score)
        }.sortedBy { it.third }.take(14)

        var bestOneStop: Itinerary? = null
        var bestOneStopScore = Double.MAX_VALUE
        for ((stop, _, prelimScore) in singleCandidates) {
            val c1 = planCorridors(db, origin, stop, cruiseKmh = aircraft.cruiseKmh, operationMode = operationMode)
                .minByOrNull { it.totalKm } ?: continue
            if (c1.totalKm > safeRangeKm) continue
            val c2 = planCorridors(db, stop, dest, cruiseKmh = aircraft.cruiseKmh, operationMode = operationMode)
                .minByOrNull { it.totalKm } ?: continue
            if (c2.totalKm > safeRangeKm) continue

            val stopMin = computeTechStopDurationMin("${origin.iata}-${stop.iata}-${dest.iata}")
            val (leg1, leg1Min) = legBuilder(origin, stop, c1, dep1Local)
            val dep2Local = shiftHhMm(leg1.selectedSchedule?.arr ?: dep1Local, stopMin)
            val (leg2, leg2Min) = legBuilder(stop, dest, c2, dep2Local)
            val margin = min(safeRangeKm - c1.totalKm, safeRangeKm - c2.totalKm).roundToInt()
            val totalDetour = (c1.totalKm + c2.totalKm) - gcKm
            val finalScore = totalDetour * 1.3 + prelimScore * 0.2
            if (finalScore < bestOneStopScore) {
                bestOneStopScore = finalScore
                bestOneStop = Itinerary(
                    stops = 1,
                    legs = listOf(leg1, leg2),
                    layovers = listOf(stopMin),
                    totalBlockMin = leg1Min + stopMin + leg2Min,
                    totalAirMin = leg1Min + leg2Min,
                    sameCarrier = true,
                    viaIatas = listOf(stop.iata),
                    sharedAlliance = "",
                    operationMode = operationMode,
                    isTechStop = true,
                    rangeExceeded = false,
                    rangeMarginKm = margin
                )
            }
        }
        if (bestOneStop != null) return bestOneStop

        // 2. Attempt two Tech Stops
        val maxTotal2 = max(gcKm * 1.72, gcKm + 2200.0)
        val fullRangePool = if (compatibleAirports.size < 200) {
            db.airports.filter { ap ->
                ap.iata != origin.iata && ap.iata != dest.iata && isAircraftRunwayCompatible(aircraft, ap)
            }
        } else compatibleAirports

        val firstStopPool = fullRangePool.mapNotNull { s1 ->
            val d1 = haversineKm(origin.lat, origin.lon, s1.lat, s1.lon)
            if (d1 < 150.0 || d1 > safeRangeKm * 0.96) return@mapNotNull null
            val rem = haversineKm(s1.lat, s1.lon, dest.lat, dest.lon)
            if (rem >= gcKm * 0.96 || rem > safeRangeKm * 1.92) return@mapNotNull null
            val progressScore = (gcKm - rem) - max(0.0, (d1 + rem) - gcKm) * 1.2 + s1.hubScore * 4.5 + s1.size * 50.0
            Triple(s1, d1, progressScore)
        }.sortedByDescending { it.third }.take(18)

        var bestTwoStop: Itinerary? = null
        var bestTwoStopScore = Double.MAX_VALUE
        for ((s1, d1, _) in firstStopPool) {
            val s2Candidates = fullRangePool.mapNotNull { s2 ->
                if (s2.iata == s1.iata) return@mapNotNull null
                val d2 = haversineKm(s1.lat, s1.lon, s2.lat, s2.lon)
                if (d2 < 150.0 || d2 > safeRangeKm * 0.96) return@mapNotNull null
                val d3 = haversineKm(s2.lat, s2.lon, dest.lat, dest.lon)
                if (d3 < 150.0 || d3 > safeRangeKm * 0.96) return@mapNotNull null
                val sumD = d1 + d2 + d3
                if (sumD > maxTotal2) return@mapNotNull null
                val score = (sumD - gcKm) * 1.5 - s2.hubScore * 3.5 - s2.size * 40.0
                Triple(s2, sumD, score)
            }.sortedBy { it.third }.take(6)

            for ((s2, _, _) in s2Candidates) {
                val c1 = planCorridors(db, origin, s1, cruiseKmh = aircraft.cruiseKmh, operationMode = operationMode)
                    .minByOrNull { it.totalKm } ?: continue
                if (c1.totalKm > safeRangeKm) continue
                val c2 = planCorridors(db, s1, s2, cruiseKmh = aircraft.cruiseKmh, operationMode = operationMode)
                    .minByOrNull { it.totalKm } ?: continue
                if (c2.totalKm > safeRangeKm) continue
                val c3 = planCorridors(db, s2, dest, cruiseKmh = aircraft.cruiseKmh, operationMode = operationMode)
                    .minByOrNull { it.totalKm } ?: continue
                if (c3.totalKm > safeRangeKm) continue

                val detour = (c1.totalKm + c2.totalKm + c3.totalKm) - gcKm
                val score = detour - (s1.hubScore + s2.hubScore) * 1.8
                if (score >= bestTwoStopScore) continue

                val t1 = computeTechStopDurationMin("${origin.iata}-${s1.iata}-${s2.iata}")
                val t2 = computeTechStopDurationMin("${s1.iata}-${s2.iata}-${dest.iata}")
                val (leg1, m1) = legBuilder(origin, s1, c1, dep1Local)
                val dep2 = shiftHhMm(leg1.selectedSchedule?.arr ?: dep1Local, t1)
                val (leg2, m2) = legBuilder(s1, s2, c2, dep2)
                val dep3 = shiftHhMm(leg2.selectedSchedule?.arr ?: dep2, t2)
                val (leg3, m3) = legBuilder(s2, dest, c3, dep3)
                val margin = minOf(safeRangeKm - c1.totalKm, safeRangeKm - c2.totalKm, safeRangeKm - c3.totalKm).roundToInt()

                bestTwoStopScore = score
                bestTwoStop = Itinerary(
                    stops = 2,
                    legs = listOf(leg1, leg2, leg3),
                    layovers = listOf(t1, t2),
                    totalBlockMin = m1 + t1 + m2 + t2 + m3,
                    totalAirMin = m1 + m2 + m3,
                    sameCarrier = true,
                    viaIatas = listOf(s1.iata, s2.iata),
                    sharedAlliance = "",
                    operationMode = operationMode,
                    isTechStop = true,
                    rangeExceeded = false,
                    rangeMarginKm = margin
                )
            }
        }
        return bestTwoStop
    }

    /**
     * Plans a point-to-point Private Charter itinerary between any two runway-compatible airports
     * using real ATS/VOR/great-circle corridors. Automatically computes 1- or 2-stop Tech Stop
     * refueling airports (30-45m ground turnaround) when the direct corridor exceeds the aircraft's
     * safe fuel range (`maxRangeKm * 0.92`).
     *
     * Returns null only if origin/dest are identical or runway-incompatible with [aircraft].
     */
    fun planPrivateCharterItinerary(
        db: AviationDatabase,
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        preferredCorridorId: String? = null,
        nowInstant: Instant = Instant.now()
    ): Itinerary? {
        if (origin.iata == dest.iata) return null
        if (!isAircraftRouteRunwayCompatible(aircraft, origin, dest)) return null

        val depLocal = currentLocalHhMm(origin.tzOffset, nowInstant)
        val safeRangeKm = effectiveMaxRangeKm(aircraft).toDouble()
        val tailReg = generatePrivateTailRegistration(aircraft.code, origin.iata, dest.iata)
        val directCorridors = planCorridors(db, origin, dest, cruiseKmh = aircraft.cruiseKmh, operationMode = OperationMode.CHARTER_PRIVATE)
        val directCorridor = preferredCorridorId?.let { id ->
            directCorridors.firstOrNull { it.id == id }
        } ?: directCorridors.firstOrNull() ?: return null

        if (directCorridor.totalKm <= safeRangeKm) {
            val (leg, legTotalMin) = buildCharterLeg(origin, dest, aircraft, directCorridor, tailReg, depLocal)
            return Itinerary(
                stops = 0,
                legs = listOf(leg),
                layovers = emptyList(),
                totalBlockMin = legTotalMin,
                totalAirMin = legTotalMin,
                sameCarrier = true,
                viaIatas = emptyList(),
                sharedAlliance = "",
                operationMode = OperationMode.CHARTER_PRIVATE,
                isTechStop = false,
                rangeExceeded = false,
                rangeMarginKm = (safeRangeKm - directCorridor.totalKm).roundToInt()
            )
        }

        findTechStopItinerary(
            db = db,
            origin = origin,
            dest = dest,
            aircraft = aircraft,
            safeRangeKm = safeRangeKm,
            operationMode = OperationMode.CHARTER_PRIVATE,
            nowInstant = nowInstant,
            legBuilder = { o, d, corr, dep -> buildCharterLeg(o, d, aircraft, corr, tailReg, dep) }
        )?.let { return it }

        // Honest range-exceeded fallback when no 1- or 2-stop refueling chain exists
        val (leg, legTotalMin) = buildCharterLeg(origin, dest, aircraft, directCorridor, tailReg, depLocal)
        return Itinerary(
            stops = 0,
            legs = listOf(leg),
            layovers = emptyList(),
            totalBlockMin = legTotalMin,
            totalAirMin = legTotalMin,
            sameCarrier = true,
            viaIatas = emptyList(),
            sharedAlliance = "",
            operationMode = OperationMode.CHARTER_PRIVATE,
            isTechStop = false,
            rangeExceeded = true,
            rangeMarginKm = (safeRangeKm - directCorridor.totalKm).roundToInt()
        )
    }

    /**
     * Global destination discovery for Military Air Force mode based on actual fighter/transport
     * cruise speed & runway gating, interleaved with authentic closed-loop/racetrack missions
     * (e.g., Taiwan perimeter patrol, CAP orbit).
     */
    fun featuredDestinationsMilitary(
        db: AviationDatabase,
        originIata: String,
        aircraft: Aircraft,
        targetMinutes: Int,
        limit: Int = 12
    ): List<FeaturedDest> {
        if (limit <= 0) return emptyList()
        val origCode = originIata.trim().uppercase()
        val origin = db.airportByIata[origCode] ?: return emptyList()
        if (!isAircraftRunwayCompatible(aircraft, origin)) return emptyList()

        val safeTarget = targetMinutes.coerceIn(15, 1440)
        val windowRange = durationWindowRange(safeTarget)
        val safeRangeKm = effectiveMilitaryRangeKm(aircraft).toDouble()

        val inWindow = ArrayList<FeaturedDest>()
        val fallbacks = ArrayList<FeaturedDest>()

        for (ap in db.airports) {
            if (ap.iata == origCode) continue
            if (!isAircraftRunwayCompatible(aircraft, ap)) continue
            val distKm = haversineKm(origin.lat, origin.lon, ap.lat, ap.lon)
            if (distKm < 60.0) continue

            val needsRefuel = distKm > safeRangeKm
            val estBlockMin = computeMilitaryBlockMin(distKm, aircraft) +
                if (needsRefuel) {
                    if (aircraft.airRefuelCapable) 8 else 38
                } else 0
            val diff = abs(estBlockMin - safeTarget)
            val rangePenalty = if (needsRefuel) (if (aircraft.airRefuelCapable) 70.0 else 220.0) else 0.0
            val foreignVariety = if (ap.iso != origin.iso && safeTarget >= 45) 35.0 else 0.0
            val score = 1000.0 - diff * 10.0 + ap.hubScore * 0.65 + foreignVariety - rangePenalty

            val item = FeaturedDest(
                origin = origin,
                dest = ap,
                blockMin = estBlockMin,
                carriers = listOf(AIR_FORCE_IATA),
                isSiblingOrigin = false,
                isConnecting = needsRefuel && !aircraft.airRefuelCapable,
                viaIata = null,
                score = score,
                isClosestFallback = false,
                isPrivateCharter = false,
                techStopIata = if (needsRefuel) (if (aircraft.airRefuelCapable) "AAR" else "TECH") else null,
                isAirForce = true,
                isMilitaryMission = false,
                usesAar = needsRefuel && aircraft.airRefuelCapable
            )
            if (estBlockMin in windowRange) {
                inWindow.add(item)
            } else {
                fallbacks.add(item)
            }
        }

        val primaryPool = if (inWindow.isNotEmpty()) {
            inWindow.sortedByDescending { it.score }
        } else {
            fallbacks.sortedWith(
                compareBy<FeaturedDest> { abs(it.blockMin - safeTarget) }
                    .thenBy { if (it.isConnecting) 1 else 0 }
                    .thenByDescending { it.score }
            ).map { it.copy(isClosestFallback = true) }
        }

        // Balance country diversity so real reachable airfields span neighboring regions (e.g. TW -> JP/KR)
        val missions = buildMilitaryMissionSuggestions(origin, aircraft, safeTarget, limit)
        val realQuota = (limit - missions.size).coerceAtLeast(1)
        val chosenReal = ArrayList<FeaturedDest>(realQuota)
        val perIsoCount = HashMap<String, Int>()
        val overflow = ArrayList<FeaturedDest>()
        for (cand in primaryPool) {
            if (chosenReal.size >= realQuota) break
            val isoKey = cand.dest.iso.ifBlank { cand.dest.iata }
            val count = perIsoCount[isoKey] ?: 0
            if (count < 2) {
                chosenReal.add(cand)
                perIsoCount[isoKey] = count + 1
            } else {
                overflow.add(cand)
            }
        }
        for (extra in overflow) {
            if (chosenReal.size >= realQuota) break
            chosenReal.add(extra)
        }

        if (missions.isEmpty()) return chosenReal.take(limit)

        // Interleave missions cleanly alongside real physical destinations (slot 2 & slot 5)
        val merged = chosenReal.toMutableList()
        missions.forEachIndexed { idx, m ->
            val insertAt = min(merged.size, if (idx == 0) 2 else 5)
            merged.add(insertAt, m)
        }
        return merged.take(limit)
    }

    private fun buildMilitaryMissionSuggestions(
        origin: Airport,
        aircraft: Aircraft,
        targetMinutes: Int,
        limit: Int
    ): List<FeaturedDest> {
        if (limit < 4) return emptyList()
        val isTw = origin.iso == "TW"
        val out = ArrayList<FeaturedDest>(2)
        val safeRangeKm = effectiveMilitaryRangeKm(aircraft).toDouble()

        val circumCorr = buildMilitaryMissionCorridor(origin, MISSION_TYPE_CIRCUMNAV, targetMinutes, aircraft)
        val circumBlockMin = computeMilitaryBlockMin(circumCorr.totalKm.toDouble(), aircraft)
        val circumAar = circumCorr.totalKm > safeRangeKm && aircraft.airRefuelCapable
        out.add(
            FeaturedDest(
                origin = origin,
                dest = origin,
                blockMin = circumBlockMin,
                carriers = listOf(AIR_FORCE_IATA),
                isSiblingOrigin = false,
                isConnecting = false,
                score = 880.0,
                isAirForce = true,
                isMilitaryMission = true,
                missionType = MISSION_TYPE_CIRCUMNAV,
                missionTitleZh = if (isTw) "環台巡航" else "區域巡航",
                missionTitleEn = if (isTw) "Taiwan Loop" else "Perimeter Patrol",
                usesAar = circumAar,
                techStopIata = if (circumAar) "AAR" else null
            )
        )

        if (limit >= 6) {
            val capCorr = buildMilitaryMissionCorridor(origin, MISSION_TYPE_CAP, targetMinutes, aircraft)
            val capBlockMin = computeMilitaryBlockMin(capCorr.totalKm.toDouble(), aircraft)
            val capAar = capCorr.totalKm > safeRangeKm && aircraft.airRefuelCapable
            out.add(
                FeaturedDest(
                    origin = origin,
                    dest = origin,
                    blockMin = capBlockMin,
                    carriers = listOf(AIR_FORCE_IATA),
                    isSiblingOrigin = false,
                    isConnecting = false,
                    score = 860.0,
                    isAirForce = true,
                    isMilitaryMission = true,
                    missionType = MISSION_TYPE_CAP,
                    missionTitleZh = "空域戰鬥巡邏",
                    missionTitleEn = "CAP Orbit",
                    usesAar = capAar,
                    techStopIata = if (capAar) "AAR" else null
                )
            )
        }
        return out
    }

    /**
     * Standalone closed-loop / Racetrack trajectory generator for military patrol missions.
     * HARD INVARIANT: Never calls [planCorridors] and never feeds `origin == dest` into ATS routing.
     */
    fun buildMilitaryMissionCorridor(
        origin: Airport,
        missionType: String,
        targetMinutes: Int,
        aircraft: Aircraft
    ): AirwayCorridor {
        val normalizedType = if (missionType.trim().uppercase() == MISSION_TYPE_CAP) {
            MISSION_TYPE_CAP
        } else {
            MISSION_TYPE_CIRCUMNAV
        }
        val safeMin = targetMinutes.coerceIn(25, 480)
        val cruiseKmh = if (aircraft.cruiseKmh > 0) aircraft.cruiseKmh.toDouble() else 950.0
        val airHours = max(0.25, (safeMin - 15) / 60.0)
        val desiredKm = (cruiseKmh * airHours).coerceIn(140.0, 4800.0)

        val midWaypoints: List<Waypoint>
        val code: String
        val nameZh: String
        val nameEn: String
        val descZh: String
        val descEn: String
        val routeToken: String

        if (normalizedType == MISSION_TYPE_CAP) {
            val baseBrg = if (origin.iso == "TW") 62.0 else (hashStr("CAP-${origin.iata}") % 360).toDouble()
            val transitKm = (desiredKm * 0.14).coerceIn(32.0, 180.0)
            val loopBudgetKm = (desiredKm - 2.0 * transitKm).coerceIn(120.0, 3200.0)
            val legLenKm = (loopBudgetKm * 0.28).coerceIn(35.0, 420.0)
            val turnRadiusKm = ((loopBudgetKm - 2.0 * legLenKm) / (2.0 * PI)).coerceIn(18.0, 160.0)

            val ipLatLon = offsetPoint(origin.lat, origin.lon, baseBrg, transitKm)
            val centerA = offsetPoint(ipLatLon.first, ipLatLon.second, (baseBrg + 90.0) % 360.0, turnRadiusKm)
            val centerB = offsetPoint(centerA.first, centerA.second, baseBrg, legLenKm)
            val wpts = ArrayList<Waypoint>(16)
            wpts.add(Waypoint("IP", "Ingress Point", ipLatLon.first, ipLatLon.second, "WPT"))

            // First straightaway outbound
            val legOutEnd = offsetPoint(ipLatLon.first, ipLatLon.second, baseBrg, legLenKm)
            wpts.add(Waypoint("CAP-1", "CAP Anchor North", legOutEnd.first, legOutEnd.second, "WPT"))

            // Semicircle turn around centerB (180 deg)
            for (k in 1..4) {
                val ang = baseBrg - 90.0 + (k * 45.0)
                val (lat, lon) = offsetPoint(centerB.first, centerB.second, (ang + 360.0) % 360.0, turnRadiusKm)
                wpts.add(Waypoint("TRN-B$k", "Orbit Turn", lat, lon, "WPT"))
            }

            // Second straightaway inbound (tanker/anchor leg)
            val legInStart = offsetPoint(centerB.first, centerB.second, (baseBrg + 90.0) % 360.0, turnRadiusKm)
            wpts.add(Waypoint("AAR-TK", "Orbit Anchor", legInStart.first, legInStart.second, "WPT"))
            val legInEnd = offsetPoint(centerA.first, centerA.second, (baseBrg + 90.0) % 360.0, turnRadiusKm)
            wpts.add(Waypoint("CAP-2", "CAP Anchor South", legInEnd.first, legInEnd.second, "WPT"))

            // Semicircle turn around centerA back toward egress
            for (k in 1..3) {
                val ang = baseBrg + 90.0 + (k * 45.0)
                val (lat, lon) = offsetPoint(centerA.first, centerA.second, (ang + 360.0) % 360.0, turnRadiusKm)
                wpts.add(Waypoint("TRN-A$k", "Orbit Turn", lat, lon, "WPT"))
            }
            wpts.add(Waypoint("EG", "Egress Point", ipLatLon.first, ipLatLon.second, "WPT"))

            midWaypoints = wpts
            code = "CAP ORBIT"
            nameZh = "空域戰鬥巡邏 (Racetrack)"
            nameEn = "Combat Air Patrol (Racetrack)"
            descZh = "獨立 Racetrack 閉合待命軌道任務"
            descEn = "Dedicated closed racetrack patrol orbit"
            routeToken = "CAP-ORBIT"
        } else {
            if (origin.iso == "TW") {
                val ring = listOf(
                    Waypoint("NE-CAP", "Northeast Coastal Fix", 25.38, 122.02, "WPT"),
                    Waypoint("E-ADIZ", "East Coast Offshore", 23.98, 121.92, "WPT"),
                    Waypoint("SE-FIX", "Southeast Offshore", 22.66, 121.65, "WPT"),
                    Waypoint("S-GATE", "South Strait Gate", 21.68, 120.85, "WPT"),
                    Waypoint("SW-CAP", "Southwest Offshore", 22.42, 119.95, "WPT"),
                    Waypoint("STR-W", "Penghu Strait West", 23.62, 119.35, "WPT"),
                    Waypoint("NW-FIX", "Northwest Coastal Fix", 24.92, 120.68, "WPT")
                )
                val startIdx = ring.indices.minByOrNull { i ->
                    haversineKm(origin.lat, origin.lon, ring[i].lat, ring[i].lon)
                } ?: 0
                val ordered = ring.drop(startIdx) + ring.take(startIdx)
                // Gently expand offshore ring only when target duration significantly exceeds base Taiwan loop (~1,000 km)
                val basePerimeterKm = 1040.0
                val expandKm = ((desiredKm - basePerimeterKm) / (2.0 * PI)).coerceIn(0.0, 260.0)
                midWaypoints = if (expandKm > 25.0) {
                    val centerLat = 23.75
                    val centerLon = 120.95
                    ordered.map { w ->
                        val brg = initialBearingDeg(centerLat, centerLon, w.lat, w.lon)
                        val dist = haversineKm(centerLat, centerLon, w.lat, w.lon) + expandKm
                        val (lat, lon) = offsetPoint(centerLat, centerLon, brg, dist)
                        w.copy(lat = lat, lon = lon)
                    }
                } else ordered
                code = "TW-LOOP"
                nameZh = "環台巡航任務"
                nameEn = "Taiwan Perimeter Patrol"
                descZh = "環繞台灣本島外海之獨立閉合巡航軌跡"
                descEn = "Closed coastal patrol loop around Taiwan"
                routeToken = "TW-PERIMETER"
            } else {
                val radiusKm = (desiredKm / (2.0 * PI * 1.12)).coerceIn(32.0, 520.0)
                val centerBrg = (hashStr("LOOP-${origin.iata}") % 360).toDouble()
                val center = offsetPoint(origin.lat, origin.lon, centerBrg, radiusKm)
                val startAngle = (centerBrg + 180.0) % 360.0
                midWaypoints = (1..7).map { k ->
                    val ang = (startAngle + k * 45.0) % 360.0
                    val aspect = if (k % 2 == 0) 1.0 else 1.18
                    val (lat, lon) = offsetPoint(center.first, center.second, ang, radiusKm * aspect)
                    Waypoint("LP-%02d".format(k), "Perimeter Fix $k", lat, lon, "WPT")
                }
                code = "PATROL"
                nameZh = "區域巡航任務"
                nameEn = "Area Perimeter Patrol"
                descZh = "以基地為起終點之獨立閉合巡航航線"
                descEn = "Closed perimeter patrol loop returning to base"
                routeToken = "PERIMETER"
            }
        }

        val raw = buildList {
            add(Waypoint(origin.iata, origin.city, origin.lat, origin.lon, "DEP"))
            addAll(midWaypoints)
            add(Waypoint(origin.iata, origin.city, origin.lat, origin.lon, "ARR"))
        }
        var cum = 0.0
        val cumList = DoubleArray(raw.size)
        for (i in 1 until raw.size) {
            cum += haversineKm(raw[i - 1].lat, raw[i - 1].lon, raw[i].lat, raw[i].lon)
            cumList[i] = cum
        }
        val totalKm = max(1.0, cum)
        val withFrac = raw.mapIndexed { i, w ->
            val frac = if (i == raw.lastIndex) 1.0 else (cumList[i] / totalKm).coerceIn(0.0, 1.0)
            w.copy(cumKm = cumList[i], fraction = frac)
        }
        return AirwayCorridor(
            id = "MISSION-$normalizedType-${origin.iata}",
            code = code,
            name = nameZh,
            nameEn = nameEn,
            type = "MISSION",
            desc = descZh,
            descEn = descEn,
            windMin = 0,
            waypoints = withFrac,
            totalKm = totalKm.roundToInt(),
            totalNm = (totalKm * KM_TO_NM).roundToInt(),
            greatCircleKm = 0,
            detourPct = 0.0,
            isDefault = true,
            atsRouteString = "${origin.iata} DCT $routeToken DCT ${origin.iata}",
            distDeltaMin = 0,
            minCruiseAltFt = 0,
            airspaceTag = AirwayCorridor.TAG_STANDARD,
            isClosedLoop = true
        )
    }

    /**
     * Plans a standalone closed-loop or CAP racetrack military mission returning to [origin].
     * HARD INVARIANT: Uses [buildMilitaryMissionCorridor] and NEVER calls [planCorridors].
     */
    fun planMilitaryMissionItinerary(
        origin: Airport,
        aircraft: Aircraft,
        missionType: String,
        targetMinutes: Int,
        preferAar: Boolean = false,
        nowInstant: Instant = Instant.now()
    ): Itinerary {
        val depLocal = currentLocalHhMm(origin.tzOffset, nowInstant)
        val corridor = buildMilitaryMissionCorridor(origin, missionType, targetMinutes, aircraft)
        val callsign = generateMilitaryCallsign(aircraft, origin.iata, origin.iata)
        val safeRangeKm = effectiveMilitaryRangeKm(aircraft).toDouble()
        val needsAar = corridor.totalKm > safeRangeKm && aircraft.airRefuelCapable
        val activeAar = needsAar || (preferAar && aircraft.airRefuelCapable && corridor.totalKm > safeRangeKm * 0.75)
        val tankerCount = if (activeAar) {
            ceil((corridor.totalKm - safeRangeKm * 0.7).coerceAtLeast(100.0) / max(1200.0, safeRangeKm * 0.65)).toInt().coerceAtLeast(1)
        } else 0
        val (leg, legTotalMin) = buildMilitaryLeg(
            origin = origin,
            dest = origin,
            aircraft = aircraft,
            corridor = corridor,
            callsign = callsign,
            depHhMm = depLocal,
            extraRendezvousMin = tankerCount * 6
        )
        val margin = if (activeAar) {
            (safeRangeKm * (tankerCount + 1) - corridor.totalKm).roundToInt()
        } else {
            (safeRangeKm - corridor.totalKm).roundToInt()
        }
        return Itinerary(
            stops = 0,
            legs = listOf(leg),
            layovers = emptyList(),
            totalBlockMin = legTotalMin,
            totalAirMin = legTotalMin,
            sameCarrier = true,
            viaIatas = emptyList(),
            sharedAlliance = "",
            operationMode = OperationMode.AIR_FORCE,
            isTechStop = false,
            rangeExceeded = !activeAar && corridor.totalKm > safeRangeKm,
            rangeMarginKm = margin,
            usesAar = activeAar,
            aarTankerCount = tankerCount,
            isMilitaryMission = true,
            missionLabel = corridor.name,
            missionLabelEn = corridor.nameEn,
            missionType = if (missionType.trim().uppercase() == MISSION_TYPE_CAP) MISSION_TYPE_CAP else MISSION_TYPE_CIRCUMNAV
        )
    }

    /**
     * Plans a point-to-point Military Air Force sortie between any two runway-compatible airports.
     * Supports base Tech Stop refueling (default, integrating with #24 ground-stop rest flow) or
     * nonstop AAR tanker tracks for `airRefuelCapable` aircraft.
     *
     * Returns null when `origin == dest` (missions must use [planMilitaryMissionItinerary])
     * or when either runway is incompatible with [aircraft].
     */
    fun planMilitaryItinerary(
        db: AviationDatabase,
        origin: Airport,
        dest: Airport,
        aircraft: Aircraft,
        preferAar: Boolean = false,
        preferredCorridorId: String? = null,
        nowInstant: Instant = Instant.now()
    ): Itinerary? {
        if (origin.iata == dest.iata) return null
        if (!isAircraftRouteRunwayCompatible(aircraft, origin, dest)) return null

        val depLocal = currentLocalHhMm(origin.tzOffset, nowInstant)
        val safeRangeKm = effectiveMilitaryRangeKm(aircraft).toDouble()
        val callsign = generateMilitaryCallsign(aircraft, origin.iata, dest.iata)
        val directCorridors = planCorridors(
            db = db,
            origin = origin,
            dest = dest,
            cruiseKmh = aircraft.cruiseKmh,
            operationMode = OperationMode.AIR_FORCE
        )
        val directCorridor = preferredCorridorId?.let { id ->
            directCorridors.firstOrNull { it.id == id }
        } ?: directCorridors.firstOrNull() ?: return null

        if (directCorridor.totalKm <= safeRangeKm) {
            val (leg, legTotalMin) = buildMilitaryLeg(origin, dest, aircraft, directCorridor, callsign, depLocal)
            return Itinerary(
                stops = 0,
                legs = listOf(leg),
                layovers = emptyList(),
                totalBlockMin = legTotalMin,
                totalAirMin = legTotalMin,
                sameCarrier = true,
                viaIatas = emptyList(),
                sharedAlliance = "",
                operationMode = OperationMode.AIR_FORCE,
                isTechStop = false,
                rangeExceeded = false,
                rangeMarginKm = (safeRangeKm - directCorridor.totalKm).roundToInt()
            )
        }

        if (preferAar && aircraft.airRefuelCapable) {
            val tankerCount = ceil((directCorridor.totalKm - safeRangeKm) / max(1500.0, safeRangeKm * 0.72))
                .toInt().coerceAtLeast(1)
            val (leg, legTotalMin) = buildMilitaryLeg(
                origin = origin,
                dest = dest,
                aircraft = aircraft,
                corridor = directCorridor,
                callsign = callsign,
                depHhMm = depLocal,
                extraRendezvousMin = tankerCount * 8
            )
            return Itinerary(
                stops = 0,
                legs = listOf(leg),
                layovers = emptyList(),
                totalBlockMin = legTotalMin,
                totalAirMin = legTotalMin,
                sameCarrier = true,
                viaIatas = emptyList(),
                sharedAlliance = "",
                operationMode = OperationMode.AIR_FORCE,
                isTechStop = false,
                rangeExceeded = false,
                rangeMarginKm = (safeRangeKm * (tankerCount + 1) - directCorridor.totalKm).roundToInt(),
                usesAar = true,
                aarTankerCount = tankerCount
            )
        }

        findTechStopItinerary(
            db = db,
            origin = origin,
            dest = dest,
            aircraft = aircraft,
            safeRangeKm = safeRangeKm,
            operationMode = OperationMode.AIR_FORCE,
            nowInstant = nowInstant,
            legBuilder = { o, d, corr, dep -> buildMilitaryLeg(o, d, aircraft, corr, callsign, dep) }
        )?.let { return it }

        // Honest range-exceeded fallback (user may toggle AAR if airRefuelCapable)
        val (leg, legTotalMin) = buildMilitaryLeg(origin, dest, aircraft, directCorridor, callsign, depLocal)
        return Itinerary(
            stops = 0,
            legs = listOf(leg),
            layovers = emptyList(),
            totalBlockMin = legTotalMin,
            totalAirMin = legTotalMin,
            sameCarrier = true,
            viaIatas = emptyList(),
            sharedAlliance = "",
            operationMode = OperationMode.AIR_FORCE,
            isTechStop = false,
            rangeExceeded = true,
            rangeMarginKm = (safeRangeKm - directCorridor.totalKm).roundToInt()
        )
    }

    fun computeDetourDeltaMin(extraKm: Double, cruiseKmh: Int): Int {
        val safeCruiseKmh = if (cruiseKmh > 0) cruiseKmh.toDouble() else 820.0
        return ((max(0.0, extraKm) / safeCruiseKmh) * 60.0).roundToInt().coerceIn(0, 120)
    }

    fun getAircraftForCarrierAndRoute(
        db: AviationDatabase,
        airlineCode: String,
        origin: Airport,
        dest: Airport,
        routeDistanceKm: Double? = null
    ): List<Aircraft> {
        val key = "${origin.iata}-${dest.iata}"
        val overrideCodes = db.routeEquipmentOverrides[key]?.get(airlineCode)
        if (!overrideCodes.isNullOrEmpty()) {
            val matched = overrideCodes
                .mapNotNull { db.aircraftByCode[it] }
                .filter { it.operationRole == Aircraft.ROLE_COMMERCIAL }
                .distinctBy { it.code }
            if (matched.isNotEmpty()) return matched
        }

        val gcKm = haversineKm(origin.lat, origin.lon, dest.lat, dest.lon)
        val distKm = routeDistanceKm?.takeIf { it.isFinite() && it > 0.0 } ?: gcKm
        val airline = db.airlineByIata[airlineCode]
        val fleet = (airline?.fleet?.takeIf { it.isNotEmpty() } ?: listOf("A320", "B738"))
            .mapNotNull { db.aircraftByCode[it] }
            .filter { it.operationRole == Aircraft.ROLE_COMMERCIAL }
            .distinctBy { it.code }

        val capable = fleet.filter { it.maxRangeKm >= distKm }
            .ifEmpty { fleet.sortedByDescending { it.maxRangeKm }.take(2) }
            .ifEmpty {
                listOfNotNull(
                    db.aircraftByCode["A320"]?.takeIf { it.operationRole == Aircraft.ROLE_COMMERCIAL }
                        ?: db.aircraftList.firstOrNull { it.operationRole == Aircraft.ROLE_COMMERCIAL }
                )
            }

        return when {
            distKm < 500 -> capable.sortedBy { if (it.isProp) 0 else if (it.category == "regional") 1 else 2 }
            distKm < 2600 -> capable.sortedBy {
                when (it.category) {
                    "narrowbody" -> 0
                    "widebody" -> 1
                    "regional" -> 2
                    else -> 3
                }
            }
            else -> capable.sortedBy {
                when (it.category) {
                    "widebody" -> 0
                    "super" -> 1
                    else -> 2
                }
            }
        }
    }

    // ---------- Real Schedules & E/W Parity Synthetic Timetable ----------

    fun getSchedulesForRoute(
        db: AviationDatabase,
        airlineCode: String,
        origin: Airport,
        dest: Airport,
        blockMin: Int
    ): List<ScheduleSlot> {
        val safeBlockMin = max(1, blockMin)
        val fleet = getAircraftForCarrierAndRoute(db, airlineCode, origin, dest)
        val primaryAc = fleet.firstOrNull()?.code ?: "A320"

        val key = "${origin.iata}-${dest.iata}"
        val real = db.realSchedules[key]?.get(airlineCode)
        if (!real.isNullOrEmpty()) {
            return real.map { slot ->
                val (arr, dayOff) = computeArrivalLocal(slot.dep, safeBlockMin, origin.tzOffset, dest.tzOffset)
                val validAc = if (slot.aircraftCode in db.aircraftByCode) slot.aircraftCode else primaryAc
                slot.copy(arr = arr, dayOffset = dayOff, aircraftCode = validAc, isReal = true)
            }
        }

        val secondaryAc = fleet.getOrNull(1)?.code ?: primaryAc
        val h = hashStr("$airlineCode-$key")
        val brg = initialBearingDeg(origin.lat, origin.lon, dest.lat, dest.lon)
        val eastbound = brg < 180.0

        val rawBase = when (airlineCode) {
            "B7" -> 8600 + (h % 580)
            "AE" -> 360 + (h % 420)
            "FR", "WN", "U2" -> 1200 + (h % 3500)
            else -> if (safeBlockMin >= 420) 2 + (h % 96) else 100 + (h % 780)
        }
        val baseNum = if ((rawBase % 2 == 0) == eastbound) rawBase else rawBase + 1

        val depMinutes = if (safeBlockMin >= 420) {
            listOf(9 * 60 + 15 + (h % 40), 17 * 60 + 45 + (h % 45), 23 * 60 + 5 + (h % 35))
        } else {
            listOf(
                7 * 60 + 20 + (h % 45),
                11 * 60 + 10 + (h % 50),
                15 * 60 + 25 + (h % 45),
                19 * 60 + 35 + (h % 45)
            )
        }
        val term = if (origin.size >= 3) "T${(h % 2) + 1}" else "T1"
        val gateLetters = listOf("A", "B", "C", "D")
        return depMinutes.mapIndexed { idx, mins ->
            val depStr = formatMinutesOfDay(mins)
            val (arrStr, dayOff) = computeArrivalLocal(depStr, safeBlockMin, origin.tzOffset, dest.tzOffset)
            val fn = "$airlineCode ${baseNum + idx * 2}"
            val gate = "${gateLetters[(h + idx) % gateLetters.size]}${1 + ((h + idx * 3) % 14)}"
            ScheduleSlot(
                flightNumber = fn,
                dep = depStr,
                arr = arrStr,
                dayOffset = dayOff,
                aircraftCode = if (idx == 1) secondaryAc else primaryAc,
                terminal = term,
                gate = gate,
                isReal = false
            )
        }
    }

    fun computeArrivalLocal(depHhMm: String, blockMin: Int, origTz: Double, destTz: Double): Pair<String, Int> {
        val parts = depHhMm.trim().split(":")
        val depHour = (parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 8).coerceIn(0, 23)
        val depMinute = (parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0).coerceIn(0, 59)
        val depMin = depHour * 60 + depMinute
        val safeOrigTz = if (origTz.isFinite()) origTz else 0.0
        val safeDestTz = if (destTz.isFinite()) destTz else 0.0
        val tzDiffMin = ((safeDestTz - safeOrigTz) * 60.0).roundToInt()
        val total = depMin + max(0, blockMin) + tzDiffMin
        val dayOffset = floor(total / 1440.0).toInt()
        val mod = ((total % 1440) + 1440) % 1440
        return formatMinutesOfDay(mod) to dayOffset
    }

    fun currentLocalHhMm(tzOffsetHours: Double, nowInstant: Instant = Instant.now()): String {
        val safeTz = if (tzOffsetHours.isFinite()) tzOffsetHours else 0.0
        val offsetSeconds = (safeTz * 3600.0).roundToInt().coerceIn(-18 * 3600, 18 * 3600)
        val offset = ZoneOffset.ofTotalSeconds(offsetSeconds)
        val localTime = nowInstant.atOffset(offset).toLocalTime()
        return "%02d:%02d".format(localTime.hour, localTime.minute)
    }

    fun shiftHhMm(hhmm: String, deltaMin: Int): String {
        val parts = hhmm.trim().split(":")
        val h = (parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 8).coerceIn(0, 23)
        val m = (parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0).coerceIn(0, 59)
        return formatMinutesOfDay(h * 60 + m + deltaMin)
    }

    private fun formatMinutesOfDay(mins: Int): String {
        val m = ((mins % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    // ---------- Curated Tail Registrations & Asset Mapping ----------

    fun generateTailRegistration(airline: Airline, aircraftCode: String, flightNumber: String): String {
        if (airline.iata.equals(PRIVATE_CHARTER_IATA, ignoreCase = true) ||
            airline.iata.equals(AIR_FORCE_IATA, ignoreCase = true)
        ) {
            val cleaned = flightNumber.trim().uppercase()
            return if (cleaned.isNotEmpty() && cleaned.length in 3..12) {
                cleaned
            } else if (airline.iata.equals(AIR_FORCE_IATA, ignoreCase = true)) {
                "AF-${aircraftCode.trim().uppercase()}"
            } else {
                generatePrivateTailRegistration(aircraftCode)
            }
        }
        val h = hashStr("${airline.iata}-$aircraftCode-$flightNumber")
        val pool = CURATED_REGS[airline.iata.uppercase()]
        if (!pool.isNullOrEmpty()) {
            return pool[h % pool.size]
        }
        val prefix = airline.regPrefix.ifBlank { "N" }
        val letters = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        fun threeLetters(seed: Int): String = buildString {
            var v = seed
            repeat(3) {
                append(letters[abs(v) % letters.length])
                v = v / 7 + 13
            }
        }
        return when {
            prefix == "HL" -> "HL${7200 + (h % 1300)}"
            prefix == "JA" -> "JA${100 + (h % 890)}${letters[h % letters.length]}"
            prefix == "N" -> "N${100 + (h % 890)}${letters[h % letters.length]}${letters[(h / 7) % letters.length]}"
            prefix == "B-" -> "B-${10000 + (h % 89999)}"
            prefix.endsWith("-") -> "$prefix${threeLetters(h)}"
            else -> "$prefix-${100 + (h % 890)}"
        }
    }

    fun generatePnr(seed: String): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        var h = hashStr(seed).toLong() + 98765L
        return buildString {
            repeat(6) {
                val idx = Math.floorMod(h, chars.length.toLong()).toInt()
                append(chars[idx])
                h = h * 31L + 17L
            }
        }
    }

    fun generateEtkt(airline: Airline, seed: String): String {
        val pfx = airline.ticketPrefix.ifBlank { "695" }
        val h = hashStr("ETKT-$seed")
        return "$pfx-${1000000000L + (h.toLong() * 7919L % 8999999999L)}"
    }

    private val AIRCRAFT_FALLBACK_STEMS: Map<String, List<String>> = mapOf(
        // Existing civil fleet aliases
        "DHC6" to listOf("dh8d"),
        "AT46" to listOf("at76"),
        "AT76" to listOf("at76"),
        "DH8D" to listOf("dh8d"),
        "CRJ9" to listOf("crj9"),
        "E175" to listOf("e190"),
        "E190" to listOf("e190"),
        "BCS3" to listOf("bcs3"),
        "A319" to listOf("a320"),
        "A320" to listOf("a320"),
        "A321" to listOf("a321"),
        "B737" to listOf("b738"),
        "B738" to listOf("b738"),
        "B38M" to listOf("b38m"),
        "B752" to listOf("b752"),
        "B763" to listOf("b763"),
        "A332" to listOf("a333"),
        "A333" to listOf("a333"),
        "A339" to listOf("a339"),
        "B788" to listOf("b789"),
        "B789" to listOf("b789"),
        "B78X" to listOf("b789"),
        "A359" to listOf("a359"),
        "A35K" to listOf("a359"),
        "B772" to listOf("b77w"),
        "B77W" to listOf("b77w"),
        "B748" to listOf("a388"),
        "A388" to listOf("a388"),
        // Batch A: commercial expansion
        "A321XLR" to listOf("a321", "a320"),
        "B779" to listOf("b77w", "b789"),
        "A338" to listOf("a339", "a333"),
        "B744" to listOf("b748", "a388"),
        "A346" to listOf("a333", "a359"),
        "B77F" to listOf("b77w", "b763"),
        "E195" to listOf("e190", "bcs3"),
        "C919" to listOf("a320", "b38m"),
        // Batch B: private business & STOL charter
        "PC12" to listOf("dh8d", "at76"),
        "C208" to listOf("dh8d", "at76"),
        "PC24" to listOf("crj9", "e190"),
        "C25C" to listOf("crj9", "e190"),
        "E55P" to listOf("crj9", "e190"),
        "CL35" to listOf("crj9", "bcs3"),
        "G650" to listOf("crj9", "bcs3"),
        "G700" to listOf("crj9", "bcs3"),
        "GL7T" to listOf("crj9", "bcs3"),
        // Batch C: military fighters & transports
        "F16V" to listOf("crj9", "e190"),
        "F15E" to listOf("crj9", "e190"),
        "F35A" to listOf("crj9", "e190"),
        "F22" to listOf("crj9", "e190"),
        "EUFI" to listOf("crj9", "e190"),
        "RFAL" to listOf("crj9", "e190"),
        "C130" to listOf("at76", "dh8d"),
        "A400" to listOf("at76", "dh8d"),
        "C17" to listOf("b763", "a333"),
        "C5M" to listOf("a388", "b77w")
    )

    fun aircraftAssetPath(db: AviationDatabase, aircraftCode: String): String? {
        val normalized = aircraftCode.trim().uppercase()
        if (normalized.isEmpty()) return null
        val ownStem = normalized.lowercase()

        val candidates = buildList {
            // 1. Exact aircraft code always wins for zero-code WebP/PNG hot-swap
            add(ownStem)
            // 2. Explicit same-family / same-class fallback chain
            AIRCRAFT_FALLBACK_STEMS[normalized]?.forEach { stem ->
                if (stem !in this) add(stem)
            }
            // 3. Role-based safety net for future aircraft added to db
            val ac = db.aircraftByCode[normalized]
            if (ac != null) {
                val roleDefaults = when {
                    ac.operationRole == Aircraft.ROLE_MILITARY_FIGHTER -> listOf("crj9", "e190")
                    ac.operationRole == Aircraft.ROLE_MILITARY_TRANSPORT && ac.isProp -> listOf("at76", "dh8d")
                    ac.operationRole == Aircraft.ROLE_MILITARY_TRANSPORT && ac.enginesCount >= 4 -> listOf("a388", "b763")
                    ac.operationRole == Aircraft.ROLE_MILITARY_TRANSPORT -> listOf("b763", "a333")
                    ac.operationRole == Aircraft.ROLE_PRIVATE && ac.isProp -> listOf("dh8d", "at76")
                    ac.operationRole == Aircraft.ROLE_PRIVATE -> listOf("crj9", "bcs3")
                    ac.isProp -> listOf("at76", "dh8d")
                    ac.category == "super" -> listOf("a388", "b77w")
                    ac.category == "widebody" -> listOf("a359", "b789", "a333")
                    ac.category == "regional" -> listOf("e190", "crj9")
                    else -> listOf("a320", "b738")
                }
                roleDefaults.forEach { if (it !in this) add(it) }
            }
        }

        val extraDirs = db.availableAircraftAssets.asSequence()
            .filter { '/' in it }
            .map { it.substringBeforeLast('/') }
            .distinct()
            .sorted()
            .toList()

        for (stem in candidates) {
            val ac = db.aircraftByCode[normalized]
            val roleDir = when (ac?.operationRole) {
                Aircraft.ROLE_COMMERCIAL -> "commercial"
                Aircraft.ROLE_PRIVATE -> "private"
                Aircraft.ROLE_MILITARY_FIGHTER -> "military/fighter"
                Aircraft.ROLE_MILITARY_TRANSPORT -> "military/transport"
                else -> null
            }
            val dirOrder = buildList {
                if (roleDir != null) add(roleDir)
                AviationRepository.KNOWN_AIRCRAFT_ASSET_DIRS.forEach { if (it !in this) add(it) }
                extraDirs.forEach { if (it !in this) add(it) }
                add("") // Legacy root assets/aircraft/<stem>.(webp|png)
            }
            // Priority: .webp > .png; within same extension: role dir > other categorized dir > root
            for (ext in listOf("webp", "png")) {
                for (dir in dirOrder) {
                    val rel = if (dir.isEmpty()) "$stem.$ext" else "$dir/$stem.$ext"
                    if (rel in db.availableAircraftAssets) {
                        return "file:///android_asset/aircraft/$rel"
                    }
                }
            }
        }
        return null
    }

    fun airlineLogoAssetPath(db: AviationDatabase, airlineIata: String): String? {
        val code = airlineIata.uppercase()
        return if (code in db.availableLogoPngAssets) "file:///android_asset/logos/$code.png" else null
    }

    fun airlineLogoCdnUrl(airlineIata: String): String =
        "https://www.gstatic.com/flights/airline_logos/70px/${airlineIata.uppercase()}.png"

    // ---------- Published ATS Airways, Iconic Stitched Combos & Real VOR Corridors ----------

    fun planCorridors(
        db: AviationDatabase,
        origin: Airport,
        dest: Airport,
        cruiseKmh: Int = 820,
        operationMode: OperationMode = OperationMode.COMMERCIAL
    ): List<AirwayCorridor> {
        val gcKm = max(10.0, haversineKm(origin.lat, origin.lon, dest.lat, dest.lon))
        val mainBrg = initialBearingDeg(origin.lat, origin.lon, dest.lat, dest.lon)
        val results = ArrayList<AirwayCorridor>()

        // 0. Iconic published multi-airway stitched corridors (TW <-> JP & TW Strait)
        val eastbound = isEastbound(origin, dest)
        val isTwJp = (origin.iso == "TW" && dest.iso == "JP") || (origin.iso == "JP" && dest.iso == "TW")
        if (isTwJp && gcKm > 600) {
            val m750 = db.airways.firstOrNull { it.id == "M750" }
            val y81 = db.airways.firstOrNull { it.id == "Y81" }
            if (m750 != null && y81 != null) {
                val combined = extractAlignedWaypoints(origin, dest, m750.waypoints + y81.waypoints, gcKm)
                if (combined.size >= 2) {
                    results.add(
                        buildCorridor(
                            id = "M750-Y81",
                            code = "M750 / Y81",
                            name = "東海幹線 M750 / Y81",
                            nameEn = "East China Trunk M750 / Y81",
                            type = "ATS",
                            desc = if (eastbound) "順噴射氣流高速幹線" else "台日主幹線標準航路",
                            descEn = if (eastbound) "Jet-stream assisted trunk airway" else "Primary TW–JP trunk corridor",
                            windMin = if (eastbound) -8 else 6,
                            origin = origin,
                            dest = dest,
                            midWaypoints = combined,
                            gcKm = gcKm,
                            cruiseKmh = cruiseKmh
                        )
                    )
                }
            }
            val a1 = db.airways.firstOrNull { it.id == "A1" }
            val y52 = db.airways.firstOrNull { it.id == "Y52" }
            if (a1 != null && y52 != null) {
                val combined = extractAlignedWaypoints(origin, dest, a1.waypoints + y52.waypoints, gcKm)
                if (combined.size >= 2) {
                    results.add(
                        buildCorridor(
                            id = "A1-Y52",
                            code = "A1 / Y52",
                            name = "太平洋側翼 A1 / Y52",
                            nameEn = "Pacific Coastal A1 / Y52",
                            type = "ATS",
                            desc = "南側平穩氣流備選走廊",
                            descEn = "Southern smooth-air coastal corridor",
                            windMin = if (eastbound) -2 else 2,
                            origin = origin,
                            dest = dest,
                            midWaypoints = combined,
                            gcKm = gcKm,
                            cruiseKmh = cruiseKmh
                        )
                    )
                }
            }
        }

        // 1. Match published ATS / Oceanic corridors (rank by oceanic relevance & route coverage so long-haul keeps PACOTS/NAT)
        val matchedPublished = ArrayList<Pair<AirwayCorridor, Double>>()
        for (aw in db.airways) {
            if (aw.waypoints.size < 2) continue
            // Avoid matching short domestic TW airways onto international routes
            if (aw.region == "TW" && gcKm > 600.0) continue
            val matched = extractAlignedWaypoints(origin, dest, aw.waypoints, gcKm)
            if (matched.size >= 2) {
                val segSpanKm = haversineKm(
                    matched.first().lat, matched.first().lon,
                    matched.last().lat, matched.last().lon
                )
                // On long-haul/transoceanic flights, ignore tiny local FIR fragments that cover <12% of the route
                if (gcKm > 3000.0 && segSpanKm < gcKm * 0.12) continue

                val directionalWind = when {
                    aw.type == "NAT" -> if (eastbound) aw.windMin else abs((aw.windMin * 0.7).roundToInt())
                    aw.windMin < 0 && !eastbound -> abs((aw.windMin * 0.7).roundToInt())
                    else -> aw.windMin
                }
                val built = buildCorridor(
                    id = aw.id,
                    code = aw.id,
                    name = aw.name,
                    nameEn = aw.nameEn,
                    type = aw.type,
                    desc = aw.desc,
                    descEn = aw.descEn,
                    windMin = directionalWind,
                    origin = origin,
                    dest = dest,
                    midWaypoints = matched,
                    gcKm = gcKm,
                    cruiseKmh = cruiseKmh,
                    minCruiseAltFt = aw.minCruiseAltFt,
                    airspaceTag = aw.airspaceTag
                )
                if (built.detourPct <= 24.0) {
                    val coverageRatio = (segSpanKm / gcKm).coerceIn(0.0, 1.0)
                    val natBoost = if (aw.type == "NAT" && gcKm > 3000.0) 1.5 else 0.0
                    val rankScore = natBoost + coverageRatio * 2.0 - (built.detourPct / 100.0)
                    matchedPublished.add(built to rankScore)
                }
            }
        }
        val sortedPublished = if (operationMode == OperationMode.AIR_FORCE) {
            matchedPublished.sortedByDescending { it.second }.take(3).map { it.first }
        } else {
            val std = matchedPublished.filter { it.first.airspaceTag == AirwayCorridor.TAG_STANDARD }
                .sortedByDescending { it.second }
                .map { it.first }
            val advisory = matchedPublished.filter { it.first.airspaceTag != AirwayCorridor.TAG_STANDARD }
                .sortedByDescending { it.second }
                .map { it.first }
            // Commercial/Private default to safe STANDARD bypass while surfacing at least 1 high-terrain/advisory shortcut for comparison
            when {
                std.isNotEmpty() && advisory.isNotEmpty() -> (std.take(2) + advisory.take(1))
                std.isNotEmpty() -> std.take(3)
                else -> advisory.take(3)
            }
        }
        results.addAll(sortedPublished)

        // 2. Real VOR-to-VOR radio navigation trunk
        val vorMid = selectVorChain(db.navaids, origin, dest, gcKm, mainBrg, lateralOffsetKm = 0.0)
        if (vorMid.isNotEmpty()) {
            results.add(
                buildCorridor(
                    id = "VOR-DIRECT",
                    code = "VOR / RNAV",
                    name = "RNAV 直飛主航路",
                    nameEn = "RNAV Direct (VOR)",
                    type = "VOR",
                    desc = "銜接沿途實測 VOR/DME 導航台",
                    descEn = "Direct corridor linking real VOR/DME fixes",
                    windMin = 0,
                    origin = origin,
                    dest = dest,
                    midWaypoints = vorMid,
                    gcKm = gcKm,
                    cruiseKmh = cruiseKmh
                )
            )
        }

        // 3. Direct Great-Circle GPS / Oceanic NAT route
        val gcMids = buildGreatCircleFixes(origin, dest, gcKm)
        results.add(
            buildCorridor(
                id = "GC-RNAV",
                code = if (gcKm > 3500) "NAT / DCT" else "DCT RNAV",
                name = "大圓最短直飛 (DCT)",
                nameEn = "Great-Circle Direct",
                type = "RNAV",
                desc = "最短大圓直飛航線",
                descEn = "Shortest great-circle track",
                windMin = 0,
                origin = origin,
                dest = dest,
                midWaypoints = gcMids,
                gcKm = gcKm,
                cruiseKmh = cruiseKmh
            )
        )

        // 4. Perpendicular spherical offset alternates (ALT-1 Jet Stream & ALT-2 Smooth Air)
        if (results.size < 3 && gcKm > 350) {
            val offsetDist = min(240.0, max(75.0, gcKm * 0.085))
            val alt1 = selectVorChain(db.navaids, origin, dest, gcKm, mainBrg, lateralOffsetKm = offsetDist)
                .ifEmpty { buildOffsetFixes(origin, dest, mainBrg + 90.0, offsetDist, gcKm) }
            val eastbound = mainBrg < 180.0
            results.add(
                buildCorridor(
                    id = "ALT-1",
                    code = "ALT-1",
                    name = if (eastbound) "高速氣流北線" else "北側備用航路",
                    nameEn = if (eastbound) "Jet Stream North" else "Northern Alternate",
                    type = "ALT",
                    desc = if (eastbound) "借道高空噴射氣流縮短飛時" else "北側偏移避讓鋒面亂流",
                    descEn = if (eastbound) "Upper-level tailwind offset" else "Northern weather-avoidance offset",
                    windMin = if (eastbound) -5 else 3,
                    origin = origin,
                    dest = dest,
                    midWaypoints = alt1,
                    gcKm = gcKm,
                    cruiseKmh = cruiseKmh
                )
            )
        }
        if (results.size < 3 && gcKm > 700) {
            val offsetDist = min(220.0, max(70.0, gcKm * 0.075))
            val alt2 = selectVorChain(db.navaids, origin, dest, gcKm, mainBrg, lateralOffsetKm = -offsetDist)
                .ifEmpty { buildOffsetFixes(origin, dest, mainBrg - 90.0, offsetDist, gcKm) }
            results.add(
                buildCorridor(
                    id = "ALT-2",
                    code = "ALT-2",
                    name = "南側平穩航路",
                    nameEn = "Southern Smooth Track",
                    type = "ALT",
                    desc = "南側平穩氣流走廊",
                    descEn = "Southern smooth-air corridor",
                    windMin = 2,
                    origin = origin,
                    dest = dest,
                    midWaypoints = alt2,
                    gcKm = gcKm,
                    cruiseKmh = cruiseKmh
                )
            )
        }

        val ordered = if (operationMode == OperationMode.AIR_FORCE) {
            results.distinctBy { it.id }.take(4)
        } else {
            val distinct = results.distinctBy { it.id }
            val std = distinct.filter { it.airspaceTag == AirwayCorridor.TAG_STANDARD }
            val adv = distinct.filter { it.airspaceTag != AirwayCorridor.TAG_STANDARD }
            (std + adv).take(4)
        }
        return ordered.mapIndexed { i, c -> c.copy(isDefault = i == 0) }
    }

    private fun formatOceanicFix(lat: Double, lon: Double): String {
        val latD = abs(lat).roundToInt()
        val lonD = abs(lon).roundToInt()
        val ns = if (lat >= 0) "N" else "S"
        val ew = if (lon >= 0) "E" else "W"
        return "%02d%s%03d%s".format(latD, ns, lonD, ew)
    }

    private fun buildGreatCircleFixes(origin: Airport, dest: Airport, gcKm: Double): List<Waypoint> {
        val fracs = if (gcKm > 4000) listOf(0.2, 0.4, 0.6, 0.8) else listOf(0.25, 0.5, 0.75)
        val oceanic = gcKm > 2800
        return fracs.mapIndexed { idx, frac ->
            val (lat, lon) = slerpLatLon(origin.lat, origin.lon, dest.lat, dest.lon, frac)
            Waypoint(
                ident = if (oceanic) formatOceanicFix(lat, lon) else "RNAV${idx + 1}",
                name = if (oceanic) "Oceanic Fix" else "RNAV Fix",
                lat = lat,
                lon = lon,
                type = if (oceanic) "NAT" else "WPT"
            )
        }
    }

    private fun buildOffsetFixes(
        origin: Airport,
        dest: Airport,
        perpBrg: Double,
        maxOffsetKm: Double,
        gcKm: Double
    ): List<Waypoint> {
        val fracs = listOf(0.25, 0.5, 0.75)
        val oceanic = gcKm > 2800
        return fracs.mapIndexed { idx, frac ->
            val (lat0, lon0) = slerpLatLon(origin.lat, origin.lon, dest.lat, dest.lon, frac)
            val bell = sin(frac * PI)
            val (lat, lon) = offsetPoint(lat0, lon0, perpBrg, maxOffsetKm * bell)
            Waypoint(
                ident = if (oceanic) formatOceanicFix(lat, lon) else "ALT${idx + 1}",
                name = "Alternate Fix",
                lat = lat,
                lon = lon,
                type = if (oceanic) "NAT" else "WPT"
            )
        }
    }

    private fun extractAlignedWaypoints(
        origin: Airport,
        dest: Airport,
        wpts: List<Waypoint>,
        gcKm: Double
    ): List<Waypoint> {
        val maxLateralKm = min(650.0, max(160.0, gcKm * 0.22))
        fun filterOrdered(list: List<Waypoint>): List<Waypoint> {
            val scored = list.mapNotNull { w ->
                val dO = haversineKm(origin.lat, origin.lon, w.lat, w.lon)
                val dD = haversineKm(w.lat, w.lon, dest.lat, dest.lon)
                if (dO < 30.0 || dD < 30.0) return@mapNotNull null
                val detour = (dO + dD) - gcKm
                if (detour <= maxLateralKm * 0.7 && dO < gcKm * 0.96 && dD < gcKm * 0.96) {
                    w to (dO / gcKm)
                } else null
            }
            if (scored.size < 2) return emptyList()
            val monotonic = ArrayList<Waypoint>()
            var lastFrac = 0.04
            val used = HashSet<String>()
            for ((w, frac) in scored) {
                if (w.ident !in used && frac > lastFrac + 0.04 && frac < 0.96) {
                    monotonic.add(w)
                    used.add(w.ident)
                    lastFrac = frac
                }
            }
            return monotonic
        }
        val fwd = filterOrdered(wpts)
        val rev = filterOrdered(wpts.reversed())
        return if (fwd.size >= rev.size) fwd else rev
    }

    private fun selectVorChain(
        navaids: List<Navaid>,
        origin: Airport,
        dest: Airport,
        gcKm: Double,
        mainBrg: Double,
        lateralOffsetKm: Double
    ): List<Waypoint> {
        val targetCount = when {
            gcKm < 450 -> 2
            gcKm < 1500 -> 3
            gcKm < 4500 -> 4
            else -> 5
        }
        val maxSearchKm = min(380.0, max(120.0, gcKm * 0.16))
        val chosen = ArrayList<Waypoint>()
        val used = HashSet<String>()
        val perpBrg = if (lateralOffsetKm >= 0) (mainBrg + 90.0) % 360.0 else (mainBrg + 270.0) % 360.0

        for (i in 1..targetCount) {
            val f = i.toDouble() / (targetCount + 1)
            val (lat0, lon0) = slerpLatLon(origin.lat, origin.lon, dest.lat, dest.lon, f)
            val (tLat, tLon) = if (abs(lateralOffsetKm) > 1.0) {
                offsetPoint(lat0, lon0, perpBrg, abs(lateralOffsetKm) * sin(f * PI))
            } else {
                lat0 to lon0
            }

            var best: Navaid? = null
            var bestDist = maxSearchKm
            for (nav in navaids) {
                if (nav.ident in used) continue
                if (abs(nav.lat - tLat) > 4.5) continue
                val d = haversineKm(tLat, tLon, nav.lat, nav.lon)
                if (d < bestDist) {
                    bestDist = d
                    best = nav
                }
            }
            if (best != null) {
                used.add(best.ident)
                chosen.add(
                    Waypoint(
                        ident = best.ident,
                        name = best.name,
                        lat = best.lat,
                        lon = best.lon,
                        type = "VOR",
                        freq = best.freq
                    )
                )
            }
        }
        return chosen
    }

    private fun buildCorridor(
        id: String,
        code: String,
        name: String,
        nameEn: String,
        type: String,
        desc: String,
        descEn: String,
        windMin: Int,
        origin: Airport,
        dest: Airport,
        midWaypoints: List<Waypoint>,
        gcKm: Double,
        cruiseKmh: Int = 820,
        minCruiseAltFt: Int = 0,
        airspaceTag: String = AirwayCorridor.TAG_STANDARD
    ): AirwayCorridor {
        val raw = buildList {
            add(Waypoint(origin.iata, origin.city, origin.lat, origin.lon, "DEP"))
            addAll(midWaypoints)
            add(Waypoint(dest.iata, dest.city, dest.lat, dest.lon, "ARR"))
        }
        var cum = 0.0
        val cumList = DoubleArray(raw.size)
        for (i in 1 until raw.size) {
            cum += haversineKm(raw[i - 1].lat, raw[i - 1].lon, raw[i].lat, raw[i].lon)
            cumList[i] = cum
        }
        val totalKm = max(1.0, cum)
        val withFrac = raw.mapIndexed { i, w ->
            val frac = if (i == raw.lastIndex) 1.0 else (cumList[i] / totalKm).coerceIn(0.0, 1.0)
            w.copy(cumKm = cumList[i], fraction = frac)
        }
        val detourPct = max(0.0, ((totalKm - gcKm) / max(1.0, gcKm)) * 100.0)
        val extraKm = max(0.0, totalKm - gcKm)
        val distDeltaMin = computeDetourDeltaMin(extraKm, cruiseKmh)

        // Build standard ICAO ATS route string
        val ats = buildString {
            append(origin.iata)
            if (midWaypoints.isNotEmpty()) {
                append(" DCT ")
                append(midWaypoints.first().ident)
                if (midWaypoints.size > 1) {
                    val airwayCode = code.substringBefore(' ').substringBefore('/').ifBlank { "DCT" }
                    append(" $airwayCode ")
                    append(midWaypoints.drop(1).joinToString(" ") { it.ident })
                }
            }
            append(" DCT ")
            append(dest.iata)
        }

        return AirwayCorridor(
            id = id,
            code = code,
            name = name,
            nameEn = nameEn,
            type = type,
            desc = desc,
            descEn = descEn,
            windMin = windMin,
            waypoints = withFrac,
            totalKm = totalKm.roundToInt(),
            totalNm = (totalKm * KM_TO_NM).roundToInt(),
            greatCircleKm = gcKm.roundToInt(),
            detourPct = detourPct,
            atsRouteString = ats,
            distDeltaMin = distDeltaMin,
            minCruiseAltFt = minCruiseAltFt.coerceAtLeast(0),
            airspaceTag = AirwayCorridor.normalizeAirspaceTag(airspaceTag),
            isClosedLoop = false
        )
    }

    // ---------- Multi-Phase Flight Plan & 1:1 Telemetry Physics ----------

    fun buildFlightPlan(
        origin: Airport,
        dest: Airport,
        airline: Airline,
        aircraft: Aircraft,
        schedule: ScheduleSlot,
        seat: String,
        corridor: AirwayCorridor,
        baseBlockMin: Int,
        focusTag: FocusTag,
        focusGoal: String,
        legIndex: Int = 0,
        totalLegs: Int = 1,
        layoverAfterMin: Int = 0,
        operationMode: OperationMode = OperationMode.COMMERCIAL,
        isTechStopLeg: Boolean = false,
        usesAar: Boolean = false,
        missionType: String = ""
    ): FlightPlan {
        val adjBlockMin = (baseBlockMin.toLong() + corridor.windMin + corridor.distDeltaMin).coerceIn(15L, 3000L).toInt()
        val groundMin = when {
            adjBlockMin < 45 -> 8
            adjBlockMin < 120 -> 14
            else -> 18
        }
        val airMin = max(8, adjBlockMin - groundMin)
        val totalSec = adjBlockMin * 60

        val boardingSec = min(120, max(30, (totalSec * 0.03).roundToInt()))
        val taxiOutSec = max(60, ((groundMin * 0.55) * 60).roundToInt()).coerceAtMost(totalSec / 6)
        val taxiInSec = max(60, ((groundMin * 0.45) * 60).roundToInt()).coerceAtMost(totalSec / 6)
        val airborneSec = max(180, totalSec - boardingSec - taxiOutSec - taxiInSec)
        val climbSec = min(max(0, aircraft.climbMin) * 60, (airborneSec * 0.26).roundToInt())
        val descentSec = min(max(0, aircraft.descentMin) * 60, (airborneSec * 0.28).roundToInt())
        val cruiseSec = max(60, airborneSec - climbSec - descentSec)

        val bEnd = boardingSec
        val toEnd = bEnd + taxiOutSec
        val tkEnd = toEnd + climbSec
        val crEnd = tkEnd + cruiseSec
        val dsEnd = crEnd + descentSec
        val tiEnd = totalSec

        val cabin = when {
            operationMode == OperationMode.AIR_FORCE -> if (usesAar) "AAR · TAC" else "AIR FORCE"
            operationMode == OperationMode.CHARTER_PRIVATE -> "PRIVATE"
            seat == "01A" -> "FIRST CLASS"
            seat == "04K" -> "BUSINESS"
            else -> "ECONOMY"
        }
        val zone = when {
            operationMode == OperationMode.AIR_FORCE -> "OPS"
            operationMode == OperationMode.CHARTER_PRIVATE -> "FBO"
            seat == "01A" -> "Z1"
            seat == "04K" -> "Z1"
            seat == "12A" -> "Z2"
            else -> "Z3"
        }
        val baggage = when {
            operationMode == OperationMode.AIR_FORCE -> if (usesAar) "AAR · TACTICAL" else "TACTICAL"
            operationMode == OperationMode.CHARTER_PRIVATE || seat == "01A" || seat == "04K" -> "2PC · 32KG"
            else -> "2PC · 23KG"
        }
        val seed = "${schedule.flightNumber}-${origin.iata}-${dest.iata}-$seat"
        val h = hashStr(seed)
        val seq = "%03d".format(1 + (h % 199))
        val pnr = generatePnr(seed)
        val etkt = generateEtkt(airline, seed)
        val (arrStr, dayOff) = computeArrivalLocal(schedule.dep, adjBlockMin, origin.tzOffset, dest.tzOffset)
        val boardingLocal = shiftHhMm(schedule.dep, -35)
        val closesLocal = shiftHhMm(schedule.dep, -15)
        val fnDigits = schedule.flightNumber.filter { it.isDigit() }.padStart(4, '0').take(4)
        val bcbp = "M1PILOT/FOCUS         E$pnr ${origin.iata}${dest.iata}${airline.iata.padEnd(3)}$fnDigits ${seat.padStart(4, '0')}$seq"

        return FlightPlan(
            origin = origin,
            dest = dest,
            airline = airline,
            aircraft = aircraft,
            flightNumber = schedule.flightNumber,
            depLocal = schedule.dep,
            arrLocal = arrStr,
            dayOffset = dayOff,
            terminal = schedule.terminal,
            gate = schedule.gate,
            seat = seat,
            cabin = cabin,
            tailRegistration = generateTailRegistration(airline, aircraft.code, schedule.flightNumber),
            pnr = pnr,
            etkt = etkt,
            corridor = corridor,
            distanceKm = corridor.totalKm,
            distanceNm = corridor.totalNm,
            blockMin = adjBlockMin,
            airMin = airMin,
            groundMin = groundMin,
            timeline = PhaseTimeline(bEnd, toEnd, tkEnd, crEnd, dsEnd, tiEnd, totalSec),
            focusTag = focusTag,
            focusGoal = focusGoal,
            legIndex = legIndex,
            totalLegs = totalLegs,
            layoverAfterMin = layoverAfterMin,
            boardingLocal = boardingLocal,
            closesLocal = closesLocal,
            zone = zone,
            seq = seq,
            baggage = baggage,
            bcbpString = bcbp,
            operationMode = operationMode,
            isTechStopLeg = isTechStopLeg,
            usesAar = usesAar,
            missionType = missionType
        )
    }

    fun computeTelemetry(plan: FlightPlan, elapsedSec: Int): Telemetry {
        val tl = plan.timeline
        val clamped = elapsedSec.coerceIn(0, tl.totalSec)
        val remaining = max(0, tl.totalSec - clamped)
        val progress = if (tl.totalSec > 0) clamped.toDouble() / tl.totalSec else 1.0

        val cruiseAlt = min(
            plan.aircraft.cruiseAltFt,
            when {
                plan.distanceKm < 250 -> 18000
                plan.distanceKm < 600 -> 28000
                plan.distanceKm < 1100 -> 34000
                else -> plan.aircraft.cruiseAltFt
            }
        )
        val cruiseKts = max(60, plan.aircraft.cruiseKts)
        val climbBaseKts = min(155, (cruiseKts * 0.65).roundToInt())
        val descentBaseKts = min(140, (cruiseKts * 0.60).roundToInt())

        val phase: FlightPhase
        val altFt: Int
        val spdKts: Int
        val rawAirProgress: Double

        when {
            clamped >= tl.totalSec -> {
                phase = FlightPhase.ARRIVED; altFt = 0; spdKts = 0; rawAirProgress = 1.0
            }
            clamped < tl.boardingEnd -> {
                phase = FlightPhase.BOARDING; altFt = 0; spdKts = 0; rawAirProgress = 0.0
            }
            clamped < tl.taxiOutEnd -> {
                phase = FlightPhase.TAXI_OUT; altFt = 0
                val f = (clamped - tl.boardingEnd).toDouble() / max(1, tl.taxiOutEnd - tl.boardingEnd)
                spdKts = (12 + 14 * sin(f * PI)).roundToInt()
                rawAirProgress = 0.0
            }
            clamped < tl.takeoffEnd -> {
                phase = FlightPhase.TAKEOFF
                val f = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.takeoffEnd - tl.taxiOutEnd)
                val eased = 1.0 - (1.0 - f).pow(2.1)
                altFt = (cruiseAlt * eased).roundToInt()
                spdKts = (climbBaseKts + (cruiseKts - climbBaseKts) * eased).roundToInt()
                rawAirProgress = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.descentEnd - tl.taxiOutEnd)
            }
            clamped < tl.cruiseEnd -> {
                phase = FlightPhase.CRUISE; altFt = cruiseAlt; spdKts = cruiseKts
                rawAirProgress = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.descentEnd - tl.taxiOutEnd)
            }
            clamped < tl.descentEnd -> {
                phase = FlightPhase.DESCENT
                val f = (clamped - tl.cruiseEnd).toDouble() / max(1, tl.descentEnd - tl.cruiseEnd)
                val eased = (1.0 - f).pow(1.6)
                altFt = (cruiseAlt * eased).roundToInt()
                spdKts = (descentBaseKts + (cruiseKts - descentBaseKts) * eased).roundToInt()
                rawAirProgress = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.descentEnd - tl.taxiOutEnd)
            }
            else -> {
                phase = FlightPhase.TAXI_IN; altFt = 0
                val f = (clamped - tl.descentEnd).toDouble() / max(1, tl.taxiInEnd - tl.descentEnd)
                spdKts = max(0, (32 * (1.0 - f)).roundToInt())
                rawAirProgress = 1.0
            }
        }

        val airProgress = rawAirProgress.coerceIn(0.0, 1.0)
        val sample = interpolateCorridor(plan.corridor, airProgress)
        val flownKm = (plan.distanceKm * airProgress).roundToInt()
        val remKm = max(0, plan.distanceKm - flownKm)

        return Telemetry(
            phase = phase,
            progress = progress,
            airProgress = airProgress,
            lat = sample.lat,
            lon = sample.lon,
            altitudeFt = altFt,
            groundSpeedKts = spdKts,
            headingDeg = sample.hdg,
            distanceFlownKm = flownKm,
            distanceRemKm = remKm,
            elapsedSec = clamped,
            remainingSec = remaining,
            currentWaypointIdent = sample.nextWpt,
            passedWaypointIdent = sample.passedWpt,
            groundSpeedKmh = (spdKts * 1.852).roundToInt(),
            distToNextKm = sample.distToNextKm
        )
    }

    private data class PosSample(
        val lat: Double,
        val lon: Double,
        val hdg: Int,
        val nextWpt: String?,
        val passedWpt: String?,
        val distToNextKm: Int
    )

    private fun interpolateCorridor(corridor: AirwayCorridor, f: Double): PosSample {
        val wpts = corridor.waypoints
        if (wpts.isEmpty()) return PosSample(0.0, 0.0, 0, null, null, 0)
        if (wpts.size == 1) return PosSample(wpts[0].lat, wpts[0].lon, 0, wpts[0].ident, null, 0)
        val clamped = if (f.isFinite()) f.coerceIn(0.0, 1.0) else 0.0
        for (i in 0 until wpts.size - 1) {
            val a = wpts[i]
            val b = wpts[i + 1]
            if (clamped <= b.fraction || i == wpts.size - 2) {
                val span = max(1e-6, b.fraction - a.fraction)
                val localF = ((clamped - a.fraction) / span).coerceIn(0.0, 1.0)
                val (lat, lon) = slerpLatLon(a.lat, a.lon, b.lat, b.lon, localF)
                val hdgRaw = if (localF >= 0.9999) {
                    (initialBearingDeg(b.lat, b.lon, a.lat, a.lon) + 180.0) % 360.0
                } else {
                    initialBearingDeg(lat, lon, b.lat, b.lon)
                }
                val hdg = hdgRaw.roundToInt() % 360
                val distNext = haversineKm(lat, lon, b.lat, b.lon).roundToInt()
                val passed = if (i > 0 && a.type != "DEP") a.ident else null
                return PosSample(lat, lon, hdg, b.ident, passed, distNext)
            }
        }
        val prev = wpts[wpts.size - 2]
        val last = wpts.last()
        val finalHdg = ((initialBearingDeg(last.lat, last.lon, prev.lat, prev.lon) + 180.0) % 360.0).roundToInt() % 360
        return PosSample(last.lat, last.lon, finalHdg, last.ident, null, 0)
    }

    // ---------- Emergency Diversion Nearest Commercial Airports ----------

    fun findNearestDiversionAirports(
        db: AviationDatabase,
        lat: Double,
        lon: Double,
        excludeIatas: Set<String>,
        cruiseKmh: Int = 820,
        limit: Int = 5,
        needLargeRunway: Boolean = false
    ): List<DiversionCandidate> {
        if (limit <= 0 || !lat.isFinite() || !lon.isFinite()) return emptyList()
        val divertSpeedKmh = max(320.0, cruiseKmh * 0.78)
        val excludeUpper = excludeIatas.map { it.trim().uppercase() }.toSet()

        fun hasActiveOutbound(iata: String): Boolean {
            val out = db.routes[iata] ?: return false
            return out.values.any { it.carriers.isNotEmpty() }
        }

        fun toCandidate(ap: Airport, dKm: Double, minEta: Int, extraApproachMin: Int): DiversionCandidate =
            DiversionCandidate(
                airport = ap,
                distKm = dKm.roundToInt(),
                distNm = (dKm * KM_TO_NM).roundToInt(),
                etaMin = max(minEta, ((dKm / divertSpeedKmh) * 60.0).roundToInt() + extraApproachMin),
                bearingDeg = initialBearingDeg(lat, lon, ap.lat, ap.lon).roundToInt() % 360
            )

        val candidates = db.airports.mapNotNull { ap ->
            if (ap.iata in excludeUpper) return@mapNotNull null
            val outRoutes = db.routes[ap.iata]
            if (outRoutes.isNullOrEmpty() || outRoutes.values.none { it.carriers.isNotEmpty() }) return@mapNotNull null
            if (needLargeRunway && ap.size < 2) return@mapNotNull null
            if (ap.size < 2 && outRoutes.size < 2) return@mapNotNull null
            val dKm = haversineKm(lat, lon, ap.lat, ap.lon)
            if (dKm > 2400.0) return@mapNotNull null
            toCandidate(ap, dKm, minEta = 8, extraApproachMin = 8)
        }.sortedBy { it.distKm }.take(limit)

        if (candidates.isNotEmpty()) return candidates

        // Mid-ocean / sparse-region fallback: respect large-runway requirement first before relaxing
        val activeFallbackPool = db.airports.filter { ap ->
            ap.iata !in excludeUpper && hasActiveOutbound(ap.iata)
        }
        val preferredPool = if (needLargeRunway) {
            activeFallbackPool.filter { it.size >= 2 }.ifEmpty { activeFallbackPool }
        } else {
            activeFallbackPool
        }
        return preferredPool
            .map { ap -> toCandidate(ap, haversineKm(lat, lon, ap.lat, ap.lon), minEta = 12, extraApproachMin = 10) }
            .sortedBy { it.distKm }
            .take(limit)
    }

    // ---------- Duration & Time Formatting ----------

    fun formatDuration(minutes: Int, lang: AppLang): String {
        val m = max(0, minutes)
        val h = m / 60
        val mm = m % 60
        return if (lang == AppLang.EN) {
            if (h > 0) "${h}h ${mm}m" else "${mm}m"
        } else {
            if (h > 0) "${h} 小時 ${mm} 分" else "${mm} 分"
        }
    }

    fun formatDurationCompact(minutes: Int): String {
        val m = max(0, minutes)
        val h = m / 60
        val mm = m % 60
        return if (h > 0) "${h}h %02dm".format(mm) else "${mm}m"
    }

    fun formatHms(totalSeconds: Int): String {
        val s = max(0, totalSeconds)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return "%02d:%02d:%02d".format(h, m, sec)
    }
}
