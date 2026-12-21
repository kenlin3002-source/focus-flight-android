package com.example.data

import com.example.i18n.AppLang
import kotlin.math.*

/**
 * Pure offline aviation physics, routing, schedules, airway corridors, and telemetry engine.
 * Faithful Kotlin port of Focus Flight's aviation.js, airways.js, and aircraft-renderer.js.
 */
object AviationEngine {
    private const val EARTH_RADIUS_KM = 6371.0
    private const val KM_TO_NM = 0.539957

    // ---------- Geodesic Mathematics ----------

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2.0 * EARTH_RADIUS_KM * asin(min(1.0, sqrt(a)))
    }

    fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun slerpLatLon(lat1: Double, lon1: Double, lat2: Double, lon2: Double, f: Double): Pair<Double, Double> {
        val t = f.coerceIn(0.0, 1.0)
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
        if (omega < 1e-6) return lat1 to lon1

        val sinO = sin(omega)
        val a = sin((1.0 - t) * omega) / sinO
        val b = sin(t * omega) / sinO

        val x = a * x1 + b * x2
        val y = a * y1 + b * y2
        val z = a * z1 + b * z2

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
        return abs(h.toInt())
    }

    // ---------- Bilingual Airport Search ----------

    fun searchAirports(db: AviationDatabase, query: String, limit: Int = 40): List<Airport> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            return db.airports.sortedByDescending { it.hubScore }.take(limit)
        }
        return db.airports.mapNotNull { ap ->
            val iataL = ap.iata.lowercase()
            val zhL = ap.zh.lowercase()
            val cityL = ap.city.lowercase()
            val nameL = ap.name.lowercase()
            val countryL = ap.country.lowercase()
            val score = when {
                iataL == q -> 10000 + ap.hubScore
                iataL.startsWith(q) -> 6000 + ap.hubScore
                zhL == q || cityL == q -> 5500 + ap.hubScore
                zhL.startsWith(q) || cityL.startsWith(q) -> 4000 + ap.hubScore
                zhL.contains(q) || cityL.contains(q) -> 2800 + ap.hubScore
                nameL.contains(q) -> 2000 + ap.hubScore
                countryL.contains(q) -> 1200 + ap.hubScore
                else -> -1
            }
            if (score > 0) ap to score else null
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    // ---------- Metro Sibling Airports ----------

    fun getMetroSiblings(db: AviationDatabase, iata: String): List<Airport> {
        val group = db.metroByIata[iata] ?: return emptyList()
        return group.airports.filter { it != iata }.mapNotNull { db.airportByIata[it] }
    }

    // ---------- Featured Destinations by Continuous Duration Slider ----------

    fun featuredDestinations(
        db: AviationDatabase,
        originIata: String,
        targetMinutes: Int,
        limit: Int = 12
    ): List<FeaturedDest> {
        val origin = db.airportByIata[originIata] ?: return emptyList()
        val window = max(20, (targetMinutes * 0.28).roundToInt())
        val minM = max(15, targetMinutes - window)
        val maxM = targetMinutes + window

        val candidates = ArrayList<FeaturedDest>()
        val seenDest = HashSet<String>()

        fun collectDirect(origAp: Airport, isSibling: Boolean) {
            val outMap = db.routes[origAp.iata] ?: return
            for ((destCode, route) in outMap) {
                if (destCode == originIata || destCode in seenDest) continue
                if (route.blockMin in minM..maxM) {
                    val destAp = db.airportByIata[destCode] ?: continue
                    val diff = abs(route.blockMin - targetMinutes)
                    val score = 1000.0 - diff * 8.0 + destAp.hubScore * 1.6 + route.carriers.size * 18.0 - (if (isSibling) 90.0 else 0.0)
                    candidates.add(
                        FeaturedDest(
                            origin = origAp,
                            dest = destAp,
                            blockMin = route.blockMin,
                            carriers = route.carriers,
                            isSiblingOrigin = isSibling,
                            isConnecting = false,
                            score = score
                        )
                    )
                    seenDest.add(destCode)
                }
            }
        }

        collectDirect(origin, false)
        getMetroSiblings(db, originIata).forEach { sib -> collectDirect(sib, true) }

        // Always include real 1-stop connecting destinations when target >= 7h (420m) or fewer than 7 direct matches
        if (candidates.size < 7 || targetMinutes >= 420) {
            val firstLegs = (db.routes[originIata] ?: emptyMap())
                .entries
                .mapNotNull { (hubCode, r) ->
                    val hub = db.airportByIata[hubCode] ?: return@mapNotNull null
                    if (hub.size >= 2 && r.blockMin < targetMinutes - 45) Triple(hub, r, hub.hubScore) else null
                }
                .sortedByDescending { it.third }
                .take(20)

            for ((hub, r1, _) in firstLegs) {
                val secondMap = db.routes[hub.iata] ?: continue
                for ((destCode, r2) in secondMap) {
                    if (destCode == originIata || destCode == hub.iata || destCode in seenDest) continue
                    val layover = computeLayoverMin(origin, hub, db.airportByIata[destCode] ?: continue, r1.carriers.any { it in r2.carriers })
                    val total = r1.blockMin + layover + r2.blockMin
                    if (total in minM..maxM) {
                        val destAp = db.airportByIata[destCode] ?: continue
                        val gcKm = max(1.0, haversineKm(origin.lat, origin.lon, destAp.lat, destAp.lon))
                        val legKm = haversineKm(origin.lat, origin.lon, hub.lat, hub.lon) + haversineKm(hub.lat, hub.lon, destAp.lat, destAp.lon)
                        if (legKm / gcKm > 1.65) continue
                        val diff = abs(total - targetMinutes)
                        val score = 740.0 - diff * 6.5 + destAp.hubScore * 1.4
                        candidates.add(
                            FeaturedDest(
                                origin = origin,
                                dest = destAp,
                                blockMin = total,
                                carriers = r1.carriers,
                                isSiblingOrigin = false,
                                isConnecting = true,
                                viaIata = hub.iata,
                                score = score
                            )
                        )
                        seenDest.add(destCode)
                    }
                }
            }
        }

        // Balance direct & connecting results when 10+ hr slider is used so connecting choices are always visible
        val sorted = candidates.sortedByDescending { it.score }
        if (targetMinutes >= 540) {
            val directs = sorted.filter { !it.isConnecting }.take(limit / 2)
            val conns = sorted.filter { it.isConnecting }.take(limit - directs.size)
            val merged = (directs + conns).sortedByDescending { it.score }
            if (merged.size >= limit) return merged.take(limit)
        }
        return sorted.take(limit)
    }

    // ---------- Direct, 1-Stop, & 2-Stop Real Itinerary Search ----------

    fun findItineraries(db: AviationDatabase, originIata: String, destIata: String): List<Itinerary> {
        val origin = db.airportByIata[originIata] ?: return emptyList()
        val dest = db.airportByIata[destIata] ?: return emptyList()
        if (originIata == destIata) return emptyList()

        val results = ArrayList<Itinerary>()

        // 1. Direct route
        val direct = db.routes[originIata]?.get(destIata)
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
        val outOrigin = db.routes[originIata] ?: emptyMap()

        // 2. Real 1-stop connecting itineraries (always included for medium/long-haul >= 1200 km or when no nonstop exists)
        val shouldIncludeOneStop = results.isEmpty() || gcKm >= 1200.0 || (direct?.blockMin ?: 0) >= 180
        if (shouldIncludeOneStop) {
            val oneStops = ArrayList<Pair<Itinerary, Double>>()
            for ((hubCode, r1) in outOrigin) {
                if (hubCode == destIata) continue
                val r2 = db.routes[hubCode]?.get(destIata) ?: continue
                if (r1.carriers.isEmpty() || r2.carriers.isEmpty()) continue
                val hub = db.airportByIata[hubCode] ?: continue
                val d1 = haversineKm(origin.lat, origin.lon, hub.lat, hub.lon)
                val d2 = haversineKm(hub.lat, hub.lon, dest.lat, dest.lon)
                val detour = (d1 + d2) / max(1.0, gcKm)
                if (detour > 1.72) continue

                val shared = r1.carriers.filter { it in r2.carriers }
                val sameCarrier = shared.isNotEmpty()
                val c1 = sortCarriers(db, if (sameCarrier) shared else r1.carriers, origin, hub)
                val c2 = sortCarriers(db, if (sameCarrier) shared else r2.carriers, hub, dest)
                val layover = computeLayoverMin(origin, hub, dest, sameCarrier)
                val totalBlock = r1.blockMin + layover + r2.blockMin
                val itin = Itinerary(
                    stops = 1,
                    legs = listOf(
                        ItineraryLeg(origin, hub, r1.blockMin, c1, c1.first()),
                        ItineraryLeg(hub, dest, r2.blockMin, c2, c2.first())
                    ),
                    layovers = listOf(layover),
                    totalBlockMin = totalBlock,
                    totalAirMin = r1.blockMin + r2.blockMin,
                    sameCarrier = sameCarrier,
                    viaIatas = listOf(hubCode)
                )
                val score = totalBlock + (detour - 1.0) * 180.0 - (if (sameCarrier) 55.0 else 0.0) - hub.hubScore * 0.45
                oneStops.add(itin to score)
            }

            val maxOneStops = if (results.isEmpty()) 6 else 4
            results.addAll(oneStops.sortedBy { it.second }.take(maxOneStops).map { it.first })
        }

        if (results.isNotEmpty()) {
            return results
        }

        // 3. 2-stop fallback via major hubs
        val topHubsFromOrigin = outOrigin.entries
            .mapNotNull { (code, r) -> db.airportByIata[code]?.let { Triple(it, r, it.hubScore) } }
            .sortedByDescending { it.third }
            .take(20)

        val twoStops = ArrayList<Pair<Itinerary, Double>>()
        for ((h1, r1, _) in topHubsFromOrigin) {
            val midMap = db.routes[h1.iata] ?: continue
            for ((h2Code, r2) in midMap) {
                if (h2Code == originIata || h2Code == destIata) continue
                val r3 = db.routes[h2Code]?.get(destIata) ?: continue
                val h2 = db.airportByIata[h2Code] ?: continue
                val totalDist = haversineKm(origin.lat, origin.lon, h1.lat, h1.lon) +
                    haversineKm(h1.lat, h1.lon, h2.lat, h2.lon) +
                    haversineKm(h2.lat, h2.lon, dest.lat, dest.lon)
                if (totalDist / max(1.0, gcKm) > 1.95) continue

                val c1 = sortCarriers(db, r1.carriers, origin, h1)
                val c2 = sortCarriers(db, r2.carriers, h1, h2)
                val c3 = sortCarriers(db, r3.carriers, h2, dest)
                val l1 = computeLayoverMin(origin, h1, h2, c1.first() == c2.first())
                val l2 = computeLayoverMin(h1, h2, dest, c2.first() == c3.first())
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
                    viaIatas = listOf(h1.iata, h2.iata)
                )
                twoStops.add(itin to totalBlock.toDouble())
                if (twoStops.size >= 18) break
            }
            if (twoStops.size >= 18) break
        }
        return twoStops.sortedBy { it.second }.take(4).map { it.first }
    }

    private fun computeLayoverMin(a: Airport, hub: Airport, b: Airport, sameCarrier: Boolean): Int {
        val isIntl = a.iso != hub.iso || hub.iso != b.iso
        val base = if (isIntl) 85 else 55
        return if (sameCarrier) base else base + 25
    }

    private fun sortCarriers(db: AviationDatabase, codes: List<String>, orig: Airport, dest: Airport): List<String> {
        return codes.distinct().sortedByDescending { code ->
            val al = db.airlineByIata[code]
            var s = al?.routeCount ?: 0
            if (al?.iso == orig.iso) s += 800
            if (al?.iso == dest.iso) s += 350
            if (code in setOf("BR", "CI", "JX", "JL", "NH", "SQ", "CX", "KE", "B7", "AE")) s += 400
            s
        }
    }

    // ---------- Strict Airline Fleet Filtering ----------

    fun getAircraftForCarrierAndRoute(
        db: AviationDatabase,
        airlineCode: String,
        origin: Airport,
        dest: Airport
    ): List<Aircraft> {
        val key = "${origin.iata}-${dest.iata}"
        val overrideCodes = db.routeEquipmentOverrides[key]?.get(airlineCode)
        if (!overrideCodes.isNullOrEmpty()) {
            val matched = overrideCodes.mapNotNull { db.aircraftByCode[it] }
            if (matched.isNotEmpty()) return matched
        }

        val distKm = haversineKm(origin.lat, origin.lon, dest.lat, dest.lon)
        val airline = db.airlineByIata[airlineCode]
        val fleet = (airline?.fleet ?: listOf("A320", "B738"))
            .mapNotNull { db.aircraftByCode[it] }
            .distinctBy { it.code }

        val capable = fleet.filter { it.maxRangeKm >= distKm * 1.12 }
            .ifEmpty { fleet.sortedByDescending { it.maxRangeKm }.take(2) }
            .ifEmpty { listOfNotNull(db.aircraftByCode["A320"]) }

        // Prefer appropriate category for route length
        val preferred = when {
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
        return preferred
    }

    // ---------- Real Schedules & Synthetic Fallback ----------

    fun getSchedulesForRoute(
        db: AviationDatabase,
        airlineCode: String,
        origin: Airport,
        dest: Airport,
        blockMin: Int
    ): List<ScheduleSlot> {
        val key = "${origin.iata}-${dest.iata}"
        val real = db.realSchedules[key]?.get(airlineCode)
        if (!real.isNullOrEmpty()) {
            return real.map { slot ->
                val (arr, dayOff) = computeArrivalLocal(slot.dep, blockMin, origin.tzOffset, dest.tzOffset)
                slot.copy(arr = arr, dayOffset = dayOff, isReal = true)
            }
        }

        // Deterministic realistic daily timetable based on route & airline hash
        val fleet = getAircraftForCarrierAndRoute(db, airlineCode, origin, dest)
        val primaryAc = fleet.firstOrNull()?.code ?: "A320"
        val secondaryAc = fleet.getOrNull(1)?.code ?: primaryAc
        val h = hashStr("$airlineCode-$key")
        val baseNum = 100 + (h % 790)
        val depMinutes = if (blockMin >= 420) {
            listOf(9 * 60 + 15 + (h % 40), 18 * 60 + 30 + (h % 45), 23 * 60 + 5 + (h % 35))
        } else {
            listOf(7 * 60 + 30 + (h % 55), 12 * 60 + 15 + (h % 50), 17 * 60 + 40 + (h % 45))
        }
        val term = if (origin.size >= 3) "T${(h % 2) + 1}" else "T1"
        val gateLetters = listOf("A", "B", "C", "D")
        return depMinutes.mapIndexed { idx, mins ->
            val depStr = formatMinutesOfDay(mins)
            val (arrStr, dayOff) = computeArrivalLocal(depStr, blockMin, origin.tzOffset, dest.tzOffset)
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
        val parts = depHhMm.split(":")
        val depMin = (parts.getOrNull(0)?.toIntOrNull() ?: 8) * 60 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
        val tzDiffMin = ((destTz - origTz) * 60.0).roundToInt()
        val total = depMin + blockMin + tzDiffMin
        val dayOffset = floor(total / 1440.0).toInt()
        val mod = ((total % 1440) + 1440) % 1440
        return formatMinutesOfDay(mod) to dayOffset
    }

    private fun formatMinutesOfDay(mins: Int): String {
        val m = ((mins % 1440) + 1440) % 1440
        val h = m / 60
        val mm = m % 60
        return "%02d:%02d".format(h, mm)
    }

    // ---------- Tail Registration & PNG Asset Mapping ----------

    fun generateTailRegistration(airline: Airline, aircraftCode: String, flightNumber: String): String {
        val prefix = airline.regPrefix.ifBlank { "N" }
        val h = hashStr("${airline.iata}-$aircraftCode-$flightNumber")
        return when {
            prefix.endsWith("-") -> {
                val digits = 10000 + (h % 89999)
                "$prefix${digits.toString().take(if (prefix == "B-") 5 else 4)}"
            }
            prefix == "JA" -> "JA${100 + (h % 890)}A"
            prefix == "N" -> "N${100 + (h % 890)}${('A' + (h % 24))}${('A' + ((h / 7) % 24))}"
            else -> "$prefix-${100 + (h % 890)}"
        }
    }

    fun generatePnr(seed: String): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        var h = hashStr(seed).toLong() + 98765L
        return buildString {
            repeat(6) {
                append(chars[(abs(h) % chars.length).toInt()])
                h = h * 31L + 17L
            }
        }
    }

    fun generateEtkt(airline: Airline, seed: String): String {
        val pfx = airline.ticketPrefix.ifBlank { "695" }
        val h = hashStr("ETKT-$seed")
        return "$pfx-${1000000000L + (h.toLong() * 7919L % 8999999999L)}"
    }

    fun aircraftAssetPath(db: AviationDatabase, aircraftCode: String): String? {
        val map = mapOf(
            "DHC6" to "dh8d.png", "AT46" to "at76.png", "AT76" to "at76.png", "DH8D" to "dh8d.png",
            "CRJ9" to "crj9.png", "E175" to "e190.png", "E190" to "e190.png", "BCS3" to "bcs3.png",
            "A319" to "a320.png", "A320" to "a320.png", "A321" to "a321.png",
            "B737" to "b738.png", "B738" to "b738.png", "B38M" to "b38m.png", "B752" to "b752.png",
            "B763" to "b763.png", "A332" to "a333.png", "A333" to "a333.png", "A339" to "a339.png",
            "B788" to "b789.png", "B789" to "b789.png", "B78X" to "b789.png",
            "A359" to "a359.png", "A35K" to "a359.png",
            "B772" to "b77w.png", "B77W" to "b77w.png", "B748" to "a388.png", "A388" to "a388.png"
        )
        val file = map[aircraftCode] ?: "${aircraftCode.lowercase()}.png"
        return if (file in db.availableAircraftAssets) "file:///android_asset/aircraft/$file" else null
    }

    fun airlineLogoAssetPath(db: AviationDatabase, airlineIata: String): String? {
        val code = airlineIata.uppercase()
        return if (code in db.availableLogoPngAssets) "file:///android_asset/logos/$code.png" else null
    }

    // ---------- Published ATS Airways & Real VOR Corridor Planning ----------

    fun planCorridors(db: AviationDatabase, origin: Airport, dest: Airport): List<AirwayCorridor> {
        val gcKm = max(10.0, haversineKm(origin.lat, origin.lon, dest.lat, dest.lon))
        val results = ArrayList<AirwayCorridor>()

        // 1. Match published ATS / Oceanic corridors
        for (aw in db.airways) {
            if (aw.waypoints.size < 2) continue
            val matched = extractAlignedWaypoints(origin, dest, aw.waypoints, gcKm)
            if (matched.size >= 2) {
                val built = buildCorridor(
                    id = aw.id,
                    code = aw.id,
                    name = aw.name,
                    nameEn = aw.nameEn,
                    type = aw.type,
                    desc = aw.desc,
                    descEn = aw.descEn,
                    windMin = aw.windMin,
                    origin = origin,
                    dest = dest,
                    midWaypoints = matched,
                    gcKm = gcKm
                )
                if (built.detourPct <= 24.0) {
                    results.add(built)
                }
            }
        }

        // 2. Real VOR-to-VOR radio navigation route
        val vorMid = selectVorChain(db.navaids, origin, dest, gcKm, lateralSign = 0)
        if (vorMid.isNotEmpty()) {
            results.add(
                buildCorridor(
                    id = "VOR-DIRECT",
                    code = "RNAV / VOR",
                    name = "RNAV 直飛主航路（經實測 VOR）",
                    nameEn = "RNAV Direct Trunk (Real VORs)",
                    type = "VOR",
                    desc = "沿途自動銜接真實 VOR/DME 無線電導航台之高效率直飛航路",
                    descEn = "Efficient direct RNAV corridor linking real en-route VOR/DME navaids.",
                    windMin = 0,
                    origin = origin,
                    dest = dest,
                    midWaypoints = vorMid,
                    gcKm = gcKm
                )
            )
        }

        // 3. Direct Great-Circle GPS RNAV route (always present as clean baseline)
        val gcMids = listOf(0.25, 0.5, 0.75).mapIndexed { idx, frac ->
            val (lat, lon) = slerpLatLon(origin.lat, origin.lon, dest.lat, dest.lon, frac)
            Waypoint(
                ident = "RNAV${idx + 1}",
                name = "GPS En-Route Fix",
                lat = lat,
                lon = lon,
                type = "WPT"
            )
        }
        results.add(
            buildCorridor(
                id = "GC-RNAV",
                code = "DCT RNAV",
                name = "大圓最短直飛航路 (DCT)",
                nameEn = "Great-Circle Direct (DCT)",
                type = "RNAV",
                desc = "衛星導航最短大圓直飛航線，無繞行距離",
                descEn = "Shortest satellite-guided great-circle direct track with zero detour.",
                windMin = 0,
                origin = origin,
                dest = dest,
                midWaypoints = gcMids,
                gcKm = gcKm
            )
        )

        // 4. Optional alternate weather-avoidance corridor if fewer than 3 options
        if (results.size < 3 && gcKm > 350) {
            val altMid = selectVorChain(db.navaids, origin, dest, gcKm, lateralSign = 1)
            if (altMid.isNotEmpty()) {
                results.add(
                    buildCorridor(
                        id = "ALT-NORTH",
                        code = "ALT RNAV",
                        name = "側翼備用航路（避讓雷雨／風切）",
                        nameEn = "Lateral Alternate (Weather Avoidance)",
                        type = "ALT",
                        desc = "略微偏離主軸的備用走廊，避開高空亂流與鋒面區",
                        descEn = "Slightly offset alternate corridor to bypass convective weather.",
                        windMin = 2,
                        origin = origin,
                        dest = dest,
                        midWaypoints = altMid,
                        gcKm = gcKm
                    )
                )
            }
        }

        return results.distinctBy { it.id }.take(4).mapIndexed { i, c -> c.copy(isDefault = i == 0) }
    }

    private fun extractAlignedWaypoints(
        origin: Airport,
        dest: Airport,
        wpts: List<Waypoint>,
        gcKm: Double
    ): List<Waypoint> {
        val maxLateralKm = min(650.0, max(160.0, gcKm * 0.22))
        // Score forward vs reverse order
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
            // Ensure strictly increasing progression from origin to dest
            val monotonic = ArrayList<Waypoint>()
            var lastFrac = 0.04
            for ((w, frac) in scored) {
                if (frac > lastFrac + 0.04 && frac < 0.96) {
                    monotonic.add(w)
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
        lateralSign: Int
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

        for (i in 1..targetCount) {
            val f = i.toDouble() / (targetCount + 1)
            val (lat0, lon0) = slerpLatLon(origin.lat, origin.lon, dest.lat, dest.lon, f)
            val offsetLat = if (lateralSign != 0) lat0 + lateralSign * min(2.2, gcKm / 1200.0) else lat0

            var best: Navaid? = null
            var bestDist = maxSearchKm
            for (nav in navaids) {
                if (nav.ident in used) continue
                if (abs(nav.lat - offsetLat) > 4.5) continue
                val d = haversineKm(offsetLat, lon0, nav.lat, nav.lon)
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
        gcKm: Double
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
            w.copy(cumKm = cumList[i], fraction = (cumList[i] / totalKm).coerceIn(0.0, 1.0))
        }
        val detourPct = max(0.0, ((totalKm - gcKm) / max(1.0, gcKm)) * 100.0)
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
            detourPct = detourPct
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
        layoverAfterMin: Int = 0
    ): FlightPlan {
        val adjBlockMin = max(15, baseBlockMin + corridor.windMin)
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
        val climbSec = min(aircraft.climbMin * 60, (airborneSec * 0.26).roundToInt())
        val descentSec = min(aircraft.descentMin * 60, (airborneSec * 0.28).roundToInt())
        val cruiseSec = max(60, airborneSec - climbSec - descentSec)

        val bEnd = boardingSec
        val toEnd = bEnd + taxiOutSec
        val tkEnd = toEnd + climbSec
        val crEnd = tkEnd + cruiseSec
        val dsEnd = crEnd + descentSec
        val tiEnd = totalSec

        val cabin = when (seat) {
            "01A" -> "FIRST CLASS"
            "04K" -> "BUSINESS"
            else -> "ECONOMY"
        }
        val seed = "${schedule.flightNumber}-${origin.iata}-${dest.iata}-$seat"
        val (arrStr, dayOff) = computeArrivalLocal(schedule.dep, adjBlockMin, origin.tzOffset, dest.tzOffset)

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
            pnr = generatePnr(seed),
            etkt = generateEtkt(airline, seed),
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
            layoverAfterMin = layoverAfterMin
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
        val cruiseKts = plan.aircraft.cruiseKts

        val phase: FlightPhase
        val altFt: Int
        val spdKts: Int
        val airProgress: Double

        when {
            clamped >= tl.totalSec -> {
                phase = FlightPhase.ARRIVED
                altFt = 0
                spdKts = 0
                airProgress = 1.0
            }
            clamped < tl.boardingEnd -> {
                phase = FlightPhase.BOARDING
                altFt = 0
                spdKts = 0
                airProgress = 0.0
            }
            clamped < tl.taxiOutEnd -> {
                phase = FlightPhase.TAXI_OUT
                altFt = 0
                val f = (clamped - tl.boardingEnd).toDouble() / max(1, tl.taxiOutEnd - tl.boardingEnd)
                spdKts = (12 + 14 * sin(f * PI)).roundToInt()
                airProgress = 0.0
            }
            clamped < tl.takeoffEnd -> {
                phase = FlightPhase.TAKEOFF
                val f = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.takeoffEnd - tl.taxiOutEnd)
                val eased = 1.0 - (1.0 - f).pow(2.1)
                altFt = (cruiseAlt * eased).roundToInt()
                spdKts = (155 + (cruiseKts - 155) * eased).roundToInt()
                airProgress = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.descentEnd - tl.taxiOutEnd)
            }
            clamped < tl.cruiseEnd -> {
                phase = FlightPhase.CRUISE
                altFt = cruiseAlt
                spdKts = cruiseKts
                airProgress = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.descentEnd - tl.taxiOutEnd)
            }
            clamped < tl.descentEnd -> {
                phase = FlightPhase.DESCENT
                val f = (clamped - tl.cruiseEnd).toDouble() / max(1, tl.descentEnd - tl.cruiseEnd)
                val eased = (1.0 - f).pow(1.6)
                altFt = (cruiseAlt * eased).roundToInt()
                spdKts = (140 + (cruiseKts - 140) * eased).roundToInt()
                airProgress = (clamped - tl.taxiOutEnd).toDouble() / max(1, tl.descentEnd - tl.taxiOutEnd)
            }
            else -> {
                phase = FlightPhase.TAXI_IN
                altFt = 0
                val f = (clamped - tl.descentEnd).toDouble() / max(1, tl.taxiInEnd - tl.descentEnd)
                spdKts = max(0, (32 * (1.0 - f)).roundToInt())
                airProgress = 1.0
            }
        }

        val (lat, lon, hdg, wptIdent) = interpolateCorridor(plan.corridor, airProgress)
        val flownKm = (plan.distanceKm * airProgress).roundToInt()
        val remKm = max(0, plan.distanceKm - flownKm)

        return Telemetry(
            phase = phase,
            progress = progress,
            airProgress = airProgress,
            lat = lat,
            lon = lon,
            altitudeFt = altFt,
            groundSpeedKts = spdKts,
            headingDeg = hdg,
            distanceFlownKm = flownKm,
            distanceRemKm = remKm,
            elapsedSec = clamped,
            remainingSec = remaining,
            currentWaypointIdent = wptIdent
        )
    }

    private data class PosSample(val lat: Double, val lon: Double, val hdg: Int, val nextWpt: String?)

    private fun interpolateCorridor(corridor: AirwayCorridor, f: Double): PosSample {
        val wpts = corridor.waypoints
        if (wpts.size < 2) return PosSample(0.0, 0.0, 0, null)
        val clamped = f.coerceIn(0.0, 1.0)
        for (i in 0 until wpts.size - 1) {
            val a = wpts[i]
            val b = wpts[i + 1]
            if (clamped <= b.fraction || i == wpts.size - 2) {
                val span = max(1e-6, b.fraction - a.fraction)
                val localF = ((clamped - a.fraction) / span).coerceIn(0.0, 1.0)
                val (lat, lon) = slerpLatLon(a.lat, a.lon, b.lat, b.lon, localF)
                val hdg = initialBearingDeg(lat, lon, b.lat, b.lon).roundToInt() % 360
                return PosSample(lat, lon, hdg, b.ident)
            }
        }
        val last = wpts.last()
        return PosSample(last.lat, last.lon, 0, last.ident)
    }

    // ---------- Emergency Diversion Nearest Commercial Airports ----------

    fun findNearestDiversionAirports(
        db: AviationDatabase,
        lat: Double,
        lon: Double,
        excludeIatas: Set<String>,
        cruiseKmh: Int = 820,
        limit: Int = 5
    ): List<DiversionCandidate> {
        val candidates = db.airports.mapNotNull { ap ->
            if (ap.iata in excludeIatas) return@mapNotNull null
            val outRoutes = db.routes[ap.iata]
            if (outRoutes.isNullOrEmpty()) return@mapNotNull null
            if (ap.size < 2 && outRoutes.size < 2) return@mapNotNull null
            val dKm = haversineKm(lat, lon, ap.lat, ap.lon)
            if (dKm > 2400.0) return@mapNotNull null
            val etaMin = max(8, ((dKm / max(320.0, cruiseKmh * 0.78)) * 60.0).roundToInt() + 8)
            val brg = initialBearingDeg(lat, lon, ap.lat, ap.lon).roundToInt() % 360
            DiversionCandidate(
                airport = ap,
                distKm = dKm.roundToInt(),
                distNm = (dKm * KM_TO_NM).roundToInt(),
                etaMin = etaMin,
                bearingDeg = brg
            )
        }.sortedBy { it.distKm }.take(limit)

        if (candidates.isNotEmpty()) return candidates
        return db.airports.filter { ap ->
            ap.iata !in excludeIatas && !db.routes[ap.iata].isNullOrEmpty()
        }
            .map { ap ->
                val dKm = haversineKm(lat, lon, ap.lat, ap.lon)
                DiversionCandidate(
                    airport = ap,
                    distKm = dKm.roundToInt(),
                    distNm = (dKm * KM_TO_NM).roundToInt(),
                    etaMin = max(12, ((dKm / 650.0) * 60.0).roundToInt() + 10),
                    bearingDeg = initialBearingDeg(lat, lon, ap.lat, ap.lon).roundToInt() % 360
                )
            }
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
