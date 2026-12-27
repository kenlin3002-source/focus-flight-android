package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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

    @Volatile
    private var cachedCore: AviationDatabase? = null

    @Volatile
    private var cachedFull: AviationDatabase? = null

    private val coreMutex = Mutex()
    private val deferredMutex = Mutex()

    /** True once Tier 1 (dispatch-essential) data is ready for interaction. */
    val isCoreReady: Boolean
        get() = cachedCore != null || cachedFull != null

    /** True once Tier 2 (world coastlines, VOR/DME navaids, published airways) is merged. */
    val isMapReady: Boolean
        get() = cachedFull != null

    /**
     * Tier 1 (Critical path): Loads dispatch-essential datasets in parallel using low-allocation
     * [StreamingJsonReader] without building intermediate `JsonElement` DOM AST trees.
     *
     * Deferred map layers (`worldPolygons`, `navaids`, `airways`) default to empty until
     * [loadDeferredMapData] completes (or already populated if the full database is cached).
     */
    suspend fun loadCoreDatabase(): AviationDatabase {
        cachedFull?.let { return it }
        cachedCore?.let { return it }
        return coreMutex.withLock {
            cachedFull?.let { return@withLock it }
            cachedCore?.let { return@withLock it }

            withContext(Dispatchers.IO) {
                coroutineScope {
                    val routesDeferred = async { parseRoutesStream() }
                    val airportsDeferred = async { parseAirportsStream() }
                    val airlinesDeferred = async { parseAirlinesStream() }
                    val schedulesDeferred = async { parseSchedulesStream() }
                    val aircraftDeferred = async { parseAircraftStream() }
                    val assetsDeferred = async { listBundledVisualAssets() }

                    val (airports, airportByIata) = airportsDeferred.await()
                    val (airlines, airlineByIata) = airlinesDeferred.await()
                    val (aircraftList, aircraftByCode) = aircraftDeferred.await()
                    val schedules = schedulesDeferred.await()
                    val routes = routesDeferred.await()
                    val (aircraftFiles, logoFiles) = assetsDeferred.await()

                    AviationDatabase(
                        airports = airports,
                        airportByIata = airportByIata,
                        airlines = airlines,
                        airlineByIata = airlineByIata,
                        routes = routes,
                        navaids = emptyList(),
                        aircraftList = aircraftList,
                        aircraftByCode = aircraftByCode,
                        airways = emptyList(),
                        metroGroups = schedules.metroGroups,
                        metroByIata = schedules.metroByIata,
                        routeEquipmentOverrides = schedules.routeEquipmentOverrides,
                        realSchedules = schedules.realSchedules,
                        worldPolygons = emptyList(),
                        availableAircraftAssets = aircraftFiles,
                        availableLogoPngAssets = logoFiles
                    ).also { cachedCore = it }
                }
            }
        }
    }

    /**
     * Tier 2 (Deferred background): Loads `world_map.json`, `navaids.json`, and `airways.json`
     * in parallel via [StreamingJsonReader] and merges them into the cached [AviationDatabase].
     */
    suspend fun loadDeferredMapData(base: AviationDatabase? = null): AviationDatabase {
        cachedFull?.let { return it }
        val core = base ?: loadCoreDatabase()
        return deferredMutex.withLock {
            cachedFull?.let { return@withLock it }

            withContext(Dispatchers.IO) {
                coroutineScope {
                    val worldDeferred = async { parseWorldMapStream() }
                    val navaidsDeferred = async { parseNavaidsStream() }
                    val airwaysDeferred = async { parseAirwaysStream() }

                    core.copy(
                        navaids = navaidsDeferred.await(),
                        airways = airwaysDeferred.await(),
                        worldPolygons = worldDeferred.await()
                    ).also { full ->
                        cachedCore = full
                        cachedFull = full
                    }
                }
            }
        }
    }

    /**
     * Backwards-compatible full database loader returning all Tier 1 + Tier 2 datasets.
     */
    suspend fun loadDatabase(): AviationDatabase {
        cachedFull?.let { return it }
        val core = loadCoreDatabase()
        return loadDeferredMapData(core)
    }

    private fun listBundledVisualAssets(): Pair<Set<String>, Set<String>> {
        val rawAircraftFiles = collectRelativeAssetFiles("aircraft", prefix = "")
        val aircraftFiles = resolvePreferredAircraftAssets(rawAircraftFiles)

        val logoFiles = runCatching {
            context.assets.list("logos")
                ?.filter { it.endsWith(".png", ignoreCase = true) }
                ?.map { it.substringBeforeLast('.').uppercase() }
                ?.toSet() ?: emptySet()
        }.getOrDefault(emptySet())

        return aircraftFiles to logoFiles
    }

    private fun collectRelativeAssetFiles(assetRoot: String, prefix: String): List<String> {
        val dirPath = if (prefix.isEmpty()) assetRoot else "$assetRoot/$prefix"
        val entries = runCatching { context.assets.list(dirPath)?.toList() ?: emptyList() }
            .getOrDefault(emptyList())
        if (entries.isEmpty()) return emptyList()

        val found = ArrayList<String>(entries.size)
        for (entry in entries) {
            val rel = if (prefix.isEmpty()) entry else "$prefix/$entry"
            val lower = entry.lowercase()
            if (lower.endsWith(".webp") || lower.endsWith(".png")) {
                found.add(rel)
            } else if (!lower.contains('.')) {
                found.addAll(collectRelativeAssetFiles(assetRoot, rel))
            }
        }
        return found
    }

    internal companion object {
        val KNOWN_AIRCRAFT_ASSET_DIRS: List<String> = listOf(
            "commercial",
            "private",
            "military/fighter",
            "military/transport"
        )

        /**
         * Scans aircraft filenames or categorized relative paths (`.webp` / `.png`) under
         * `assets/aircraft/` and keeps `.webp` when both extensions exist for the same
         * directory + stem, preserving backward compatibility with legacy root-level PNGs.
         */
        fun resolvePreferredAircraftAssets(entries: Iterable<String>): Set<String> {
            val preferredByDirAndStem = LinkedHashMap<String, String>()
            for (raw in entries) {
                val normalized = raw.trim()
                    .replace('\\', '/')
                    .removePrefix("./")
                    .removePrefix("/")
                    .lowercase()
                if (normalized.isEmpty()) continue
                val isWebp = normalized.endsWith(".webp")
                val isPng = normalized.endsWith(".png")
                if (!isWebp && !isPng) continue
                val dir = if ('/' in normalized) normalized.substringBeforeLast('/') else ""
                val fileName = normalized.substringAfterLast('/')
                val stem = fileName.substringBeforeLast('.')
                if (stem.isEmpty()) continue
                val key = "$dir/$stem"
                val existing = preferredByDirAndStem[key]
                if (existing == null || (isWebp && !existing.endsWith(".webp"))) {
                    preferredByDirAndStem[key] = normalized
                }
            }
            return preferredByDirAndStem.values.toSet()
        }
    }

    private inline fun <T> withStreamReader(
        path: String,
        bufferBytes: Int = 16 * 1024,
        block: (StreamingJsonReader) -> T
    ): T {
        return context.assets.open(path).use { rawStream ->
            StreamingJsonReader(rawStream, bufferBytes).use(block)
        }
    }

    private fun parseAirportsStream(): Pair<List<Airport>, Map<String, Airport>> =
        withStreamReader("data/airports.json", bufferBytes = 32 * 1024) { reader ->
            val result = ArrayList<Airport>(5600)
            val byIata = HashMap<String, Airport>(8192)
            val shortCache = ShortAsciiStringCache(512)
            val longPool = HashMap<String, String>(1024)

            reader.beginArray()
            var firstRow = true
            while (reader.hasNextArrayElement(firstRow)) {
                firstRow = false
                reader.beginArray()
                var idx = 0
                var firstCol = true
                var iata = ""
                var name = ""
                var city = ""
                var country = ""
                var iso = ""
                var region = ""
                var lat = 0.0
                var lon = 0.0
                var tzOffset = 0.0
                var tzName = ""
                var hubScore = 0
                var sizeCode = ""
                var zh = ""

                while (reader.hasNextArrayElement(firstCol)) {
                    firstCol = false
                    when (idx) {
                        0 -> iata = reader.nextStringSafe()
                        1 -> name = reader.nextStringSafe()
                        2 -> city = reader.nextStringSafe()
                        3 -> country = reader.nextInternedStringSafe(shortCache, longPool)
                        4 -> iso = reader.nextInternedStringSafe(shortCache, longPool)
                        5 -> region = reader.nextInternedStringSafe(shortCache, longPool)
                        6 -> lat = reader.nextDoubleSafe(0.0)
                        7 -> lon = reader.nextDoubleSafe(0.0)
                        8 -> tzOffset = reader.nextDoubleSafe(0.0)
                        9 -> tzName = reader.nextInternedStringSafe(shortCache, longPool)
                        10 -> hubScore = reader.nextIntSafe(0)
                        11 -> sizeCode = reader.nextInternedStringSafe(shortCache)
                        12 -> zh = reader.nextStringSafe()
                        else -> reader.skipValue()
                    }
                    idx++
                }
                reader.endArray()
                if (idx < 12) continue

                val sizeInt = when {
                    sizeCode.equals("L", ignoreCase = true) || sizeCode == "3" -> 3
                    sizeCode.equals("M", ignoreCase = true) || sizeCode == "2" -> 2
                    else -> 1
                }
                val airport = Airport(
                    iata = iata,
                    name = name,
                    city = city,
                    country = country,
                    iso = iso,
                    region = region,
                    lat = lat,
                    lon = lon,
                    tzOffset = tzOffset,
                    tzName = tzName,
                    hubScore = hubScore,
                    size = sizeInt,
                    zh = zh
                )
                result.add(airport)
                byIata[iata] = airport
            }
            reader.endArray()
            result to byIata
        }

    private fun parseAirlinesStream(): Pair<List<Airline>, Map<String, Airline>> =
        withStreamReader("data/airlines.json", bufferBytes = 16 * 1024) { reader ->
            val result = ArrayList<Airline>(640)
            val byIata = HashMap<String, Airline>(1024)
            val shortCache = ShortAsciiStringCache(256)
            val longPool = HashMap<String, String>(128)

            reader.beginArray()
            var firstRow = true
            while (reader.hasNextArrayElement(firstRow)) {
                firstRow = false
                reader.beginArray()
                var idx = 0
                var firstCol = true
                var iata = ""
                var icao = ""
                var name = ""
                var zh = ""
                var iso = ""
                var region = ""
                var routeCount = 0
                var color = ""
                var fleet: List<String> = emptyList()
                var intl = false
                var alliance = ""
                var ticketPrefix = ""
                var regPrefix = ""

                while (reader.hasNextArrayElement(firstCol)) {
                    firstCol = false
                    when (idx) {
                        0 -> iata = reader.nextStringSafe()
                        1 -> icao = reader.nextStringSafe()
                        2 -> name = reader.nextStringSafe()
                        3 -> zh = reader.nextStringSafe()
                        4 -> iso = reader.nextInternedStringSafe(shortCache, longPool)
                        5 -> region = reader.nextInternedStringSafe(shortCache, longPool)
                        6 -> routeCount = reader.nextIntSafe(0)
                        7 -> color = reader.nextStringSafe()
                        8 -> fleet = readCompactStringList(reader, shortCache, longPool)
                        9 -> intl = reader.nextIntlFlag()
                        10 -> alliance = reader.nextInternedStringSafe(shortCache, longPool)
                        11 -> ticketPrefix = reader.nextStringSafe()
                        12 -> regPrefix = reader.nextStringSafe()
                        else -> reader.skipValue()
                    }
                    idx++
                }
                reader.endArray()
                if (idx < 13) continue

                val airline = Airline(
                    iata = iata,
                    icao = icao,
                    name = name,
                    zh = zh,
                    iso = iso,
                    region = region,
                    routeCount = routeCount,
                    color = color,
                    fleet = fleet,
                    intlCapable = intl,
                    alliance = alliance,
                    ticketPrefix = ticketPrefix,
                    regPrefix = regPrefix
                )
                result.add(airline)
                byIata[iata] = airline
            }
            reader.endArray()
            result to byIata
        }

    private fun parseRoutesStream(): Map<String, Map<String, RouteInfo>> =
        withStreamReader("data/routes.json", bufferBytes = 32 * 1024) { reader ->
            val out = HashMap<String, Map<String, RouteInfo>>(5120)
            val iataCache = ShortAsciiStringCache(8192)
            val carrierCache = ShortAsciiStringCache(1024)

            reader.beginObject()
            var firstOrig = true
            while (reader.hasNextObjectEntry(firstOrig)) {
                firstOrig = false
                val orig = reader.nextNameInterned(iataCache)
                val inner = HashMap<String, RouteInfo>(8)
                reader.beginObject()
                var firstDest = true
                while (reader.hasNextObjectEntry(firstDest)) {
                    firstDest = false
                    val dest = reader.nextNameInterned(iataCache)
                    reader.beginArray()
                    var valid = false
                    var blockMin = 60
                    var carriers: List<String> = emptyList()
                    if (reader.hasNextArrayElement(true)) {
                        blockMin = reader.nextIntSafe(60)
                        if (reader.hasNextArrayElement(false)) {
                            carriers = readCompactStringList(reader, carrierCache, null)
                            valid = true
                            while (reader.hasNextArrayElement(false)) {
                                reader.skipValue()
                            }
                        }
                    }
                    reader.endArray()
                    if (valid) {
                        inner[dest] = RouteInfo(blockMin = blockMin, carriers = carriers)
                    }
                }
                reader.endObject()
                out[orig] = inner
            }
            reader.endObject()
            out
        }

    private fun parseNavaidsStream(): List<Navaid> =
        withStreamReader("data/navaids.json", bufferBytes = 16 * 1024) { reader ->
            val result = ArrayList<Navaid>(2048)
            val isoCache = ShortAsciiStringCache(256)

            reader.beginArray()
            var firstRow = true
            while (reader.hasNextArrayElement(firstRow)) {
                firstRow = false
                reader.beginArray()
                var idx = 0
                var firstCol = true
                var ident = ""
                var name = ""
                var lat = 0.0
                var lon = 0.0
                var freq = ""
                var iso = ""

                while (reader.hasNextArrayElement(firstCol)) {
                    firstCol = false
                    when (idx) {
                        0 -> ident = reader.nextStringSafe()
                        1 -> name = reader.nextStringSafe()
                        2 -> lat = reader.nextDoubleSafe(0.0)
                        3 -> lon = reader.nextDoubleSafe(0.0)
                        4 -> freq = reader.nextStringSafe()
                        5 -> iso = reader.nextInternedStringSafe(isoCache)
                        else -> reader.skipValue()
                    }
                    idx++
                }
                reader.endArray()
                if (idx < 6) continue

                result.add(
                    Navaid(
                        ident = ident,
                        name = name,
                        lat = lat,
                        lon = lon,
                        freq = freq,
                        iso = iso
                    )
                )
            }
            reader.endArray()
            result
        }

    private fun parseAircraftStream(): Pair<List<Aircraft>, Map<String, Aircraft>> =
        withStreamReader("data/aircraft.json", bufferBytes = 16 * 1024) { reader ->
            val result = ArrayList<Aircraft>(64)
            val byCode = HashMap<String, Aircraft>(128)

            reader.beginArray()
            var firstRow = true
            while (reader.hasNextArrayElement(firstRow)) {
                firstRow = false
                var code = ""
                var name = ""
                var manufacturer = ""
                var category = "narrowbody"
                var categoryZh = ""
                var profileType = "a320"
                var lengthScale = 0.92
                var hasWinglets = true
                var hasMask = false
                var enginesCount = 2
                var isProp = false
                var cruiseKmh = 835
                var cruiseKts = 450
                var mach = 0.78
                var cruiseAltFt = 37000
                var maxRangeKm = 6000
                var seats = "180"
                var engines = "2× Turbofan"
                var climbMin = 16
                var descentMin = 18
                var climbDistKm = 150
                var descentDistKm = 180
                var operationRole = Aircraft.ROLE_COMMERCIAL
                var minRunwaySize = 2
                var serviceCeilingFt = 41000
                var ferryRangeKm: Int? = null
                var airRefuelCapable = false

                reader.beginObject()
                var firstKey = true
                while (reader.hasNextObjectEntry(firstKey)) {
                    firstKey = false
                    when (reader.nextName()) {
                        "code" -> code = reader.nextStringSafe()
                        "name" -> name = reader.nextStringSafe()
                        "manufacturer" -> manufacturer = reader.nextStringSafe()
                        "category" -> category = reader.nextStringSafe()
                        "categoryZh" -> categoryZh = reader.nextStringSafe()
                        "profileType" -> profileType = reader.nextStringSafe()
                        "lengthScale" -> lengthScale = reader.nextDoubleSafe(0.92)
                        "hasWinglets" -> hasWinglets = reader.nextBooleanSafe(true)
                        "hasMask" -> hasMask = reader.nextBooleanSafe(false)
                        "enginesCount" -> enginesCount = reader.nextIntSafe(2)
                        "isProp" -> isProp = reader.nextBooleanSafe(false)
                        "cruiseKmh" -> cruiseKmh = reader.nextIntSafe(835)
                        "cruiseKts" -> cruiseKts = reader.nextIntSafe(450)
                        "mach" -> mach = reader.nextDoubleSafe(0.78)
                        "cruiseAltFt" -> cruiseAltFt = reader.nextIntSafe(37000)
                        "maxRangeKm" -> maxRangeKm = reader.nextIntSafe(6000)
                        "seats" -> seats = reader.nextStringSafe()
                        "engines" -> engines = reader.nextStringSafe()
                        "climbMin" -> climbMin = reader.nextIntSafe(16)
                        "descentMin" -> descentMin = reader.nextIntSafe(18)
                        "climbDistKm" -> climbDistKm = reader.nextIntSafe(150)
                        "descentDistKm" -> descentDistKm = reader.nextIntSafe(180)
                        "operationRole" -> operationRole = reader.nextStringSafe().trim().ifBlank { Aircraft.ROLE_COMMERCIAL }
                        "minRunwaySize" -> minRunwaySize = reader.nextIntSafe(2).coerceIn(1, 3)
                        "serviceCeilingFt" -> serviceCeilingFt = reader.nextIntSafe(41000)
                        "ferryRangeKm" -> ferryRangeKm = if (reader.nextNullIfPresent()) null else reader.nextIntSafe(0).takeIf { it > 0 }
                        "airRefuelCapable" -> airRefuelCapable = reader.nextBooleanSafe(false)
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                val ac = Aircraft(
                    code = code,
                    name = name,
                    manufacturer = manufacturer,
                    category = category,
                    categoryZh = categoryZh,
                    profileType = profileType,
                    lengthScale = lengthScale,
                    hasWinglets = hasWinglets,
                    hasMask = hasMask,
                    enginesCount = enginesCount,
                    isProp = isProp,
                    cruiseKmh = cruiseKmh,
                    cruiseKts = cruiseKts,
                    mach = mach,
                    cruiseAltFt = cruiseAltFt,
                    maxRangeKm = maxRangeKm,
                    seats = seats,
                    engines = engines,
                    climbMin = climbMin,
                    descentMin = descentMin,
                    climbDistKm = climbDistKm,
                    descentDistKm = descentDistKm,
                    operationRole = operationRole,
                    minRunwaySize = minRunwaySize,
                    serviceCeilingFt = serviceCeilingFt,
                    ferryRangeKm = ferryRangeKm,
                    airRefuelCapable = airRefuelCapable
                )
                result.add(ac)
                byCode[code] = ac
            }
            reader.endArray()
            result to byCode
        }

    private fun parseAirwaysStream(): List<PublishedAirway> =
        withStreamReader("data/airways.json", bufferBytes = 16 * 1024) { reader ->
            val result = ArrayList<PublishedAirway>(48)

            reader.beginArray()
            var firstRow = true
            while (reader.hasNextArrayElement(firstRow)) {
                firstRow = false
                var id = ""
                var name = ""
                var nameEn: String? = null
                var region = ""
                var type = "ATS"
                var windMin = 0
                var desc = ""
                var descEn = ""
                var minCruiseAltFt = 0
                var airspaceTag = AirwayCorridor.TAG_STANDARD
                var waypoints: List<Waypoint> = emptyList()

                reader.beginObject()
                var firstKey = true
                while (reader.hasNextObjectEntry(firstKey)) {
                    firstKey = false
                    when (reader.nextName()) {
                        "id" -> id = reader.nextStringSafe()
                        "name" -> name = reader.nextStringSafe()
                        "nameEn" -> nameEn = reader.nextStringSafe()
                        "region" -> region = reader.nextStringSafe()
                        "type" -> type = reader.nextStringSafe()
                        "windMin" -> windMin = reader.nextIntSafe(0)
                        "desc" -> desc = reader.nextStringSafe()
                        "descEn" -> descEn = reader.nextStringSafe()
                        "minCruiseAltFt" -> minCruiseAltFt = reader.nextIntSafe(0).coerceAtLeast(0)
                        "airspaceTag" -> airspaceTag = AirwayCorridor.normalizeAirspaceTag(reader.nextStringSafe())
                        "waypoints" -> {
                            val wpts = ArrayList<Waypoint>(8)
                            reader.beginArray()
                            var firstWpt = true
                            while (reader.hasNextArrayElement(firstWpt)) {
                                firstWpt = false
                                reader.beginArray()
                                var idx = 0
                                var firstCol = true
                                var wIdent = ""
                                var wName = ""
                                var wLat = 0.0
                                var wLon = 0.0
                                var wType = ""
                                while (reader.hasNextArrayElement(firstCol)) {
                                    firstCol = false
                                    when (idx) {
                                        0 -> wIdent = reader.nextStringSafe()
                                        1 -> wName = reader.nextStringSafe()
                                        2 -> wLat = reader.nextDoubleSafe(0.0)
                                        3 -> wLon = reader.nextDoubleSafe(0.0)
                                        4 -> wType = reader.nextStringSafe()
                                        else -> reader.skipValue()
                                    }
                                    idx++
                                }
                                reader.endArray()
                                if (idx >= 5) {
                                    wpts.add(
                                        Waypoint(
                                            ident = wIdent,
                                            name = wName,
                                            lat = wLat,
                                            lon = wLon,
                                            type = wType
                                        )
                                    )
                                }
                            }
                            reader.endArray()
                            waypoints = wpts
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                result.add(
                    PublishedAirway(
                        id = id,
                        name = name,
                        nameEn = nameEn ?: name,
                        region = region,
                        type = type,
                        windMin = windMin,
                        desc = desc,
                        descEn = descEn,
                        waypoints = waypoints,
                        minCruiseAltFt = minCruiseAltFt,
                        airspaceTag = airspaceTag
                    )
                )
            }
            reader.endArray()
            result
        }

    private data class ParsedSchedules(
        val metroGroups: List<MetroGroup>,
        val metroByIata: Map<String, MetroGroup>,
        val routeEquipmentOverrides: Map<String, Map<String, List<String>>>,
        val realSchedules: Map<String, Map<String, List<ScheduleSlot>>>
    )

    private fun parseSchedulesStream(): ParsedSchedules =
        withStreamReader("data/schedules.json", bufferBytes = 16 * 1024) { reader ->
            var metroGroups: List<MetroGroup> = emptyList()
            var equipOverrides: Map<String, Map<String, List<String>>> = emptyMap()
            var realSchedules: Map<String, Map<String, List<ScheduleSlot>>> = emptyMap()
            val shortCache = ShortAsciiStringCache(128)

            reader.beginObject()
            var firstKey = true
            while (reader.hasNextObjectEntry(firstKey)) {
                firstKey = false
                when (reader.nextName()) {
                    "metroGroups" -> metroGroups = readMetroGroups(reader, shortCache)
                    "routeEquipmentOverrides" -> equipOverrides = readEquipOverrides(reader, shortCache)
                    "realSchedules" -> realSchedules = readRealSchedules(reader, shortCache)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            val metroByIata = HashMap<String, MetroGroup>(metroGroups.size * 3)
            for (mg in metroGroups) {
                for (code in mg.airports) {
                    metroByIata[code] = mg
                }
            }

            ParsedSchedules(
                metroGroups = metroGroups,
                metroByIata = metroByIata,
                routeEquipmentOverrides = equipOverrides,
                realSchedules = realSchedules
            )
        }

    private fun readMetroGroups(
        reader: StreamingJsonReader,
        shortCache: ShortAsciiStringCache
    ): List<MetroGroup> {
        if (reader.nextNullIfPresent()) return emptyList()
        val list = ArrayList<MetroGroup>(24)
        reader.beginArray()
        var first = true
        while (reader.hasNextArrayElement(first)) {
            first = false
            var cityZh = ""
            var cityEn = ""
            var airports: List<String> = emptyList()
            reader.beginObject()
            var firstKey = true
            while (reader.hasNextObjectEntry(firstKey)) {
                firstKey = false
                when (reader.nextName()) {
                    "cityZh" -> cityZh = reader.nextStringSafe()
                    "cityEn" -> cityEn = reader.nextStringSafe()
                    "airports" -> airports = readCompactStringList(reader, shortCache, null)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            list.add(MetroGroup(cityZh = cityZh, cityEn = cityEn, airports = airports))
        }
        reader.endArray()
        return list
    }

    private fun readEquipOverrides(
        reader: StreamingJsonReader,
        shortCache: ShortAsciiStringCache
    ): Map<String, Map<String, List<String>>> {
        if (reader.nextNullIfPresent()) return emptyMap()
        val out = LinkedHashMap<String, Map<String, List<String>>>(64)
        reader.beginObject()
        var firstRoute = true
        while (reader.hasNextObjectEntry(firstRoute)) {
            firstRoute = false
            val routeKey = reader.nextName()
            val carriersMap = LinkedHashMap<String, List<String>>(4)
            reader.beginObject()
            var firstCarrier = true
            while (reader.hasNextObjectEntry(firstCarrier)) {
                firstCarrier = false
                val carrier = reader.nextNameInterned(shortCache)
                carriersMap[carrier] = readCompactStringList(reader, shortCache, null)
            }
            reader.endObject()
            out[routeKey] = carriersMap
        }
        reader.endObject()
        return out
    }

    private fun readRealSchedules(
        reader: StreamingJsonReader,
        shortCache: ShortAsciiStringCache
    ): Map<String, Map<String, List<ScheduleSlot>>> {
        if (reader.nextNullIfPresent()) return emptyMap()
        val out = LinkedHashMap<String, Map<String, List<ScheduleSlot>>>(32)
        reader.beginObject()
        var firstRoute = true
        while (reader.hasNextObjectEntry(firstRoute)) {
            firstRoute = false
            val routeKey = reader.nextName()
            val carriersMap = LinkedHashMap<String, List<ScheduleSlot>>(4)
            reader.beginObject()
            var firstCarrier = true
            while (reader.hasNextObjectEntry(firstCarrier)) {
                firstCarrier = false
                val carrier = reader.nextNameInterned(shortCache)
                val slots = ArrayList<ScheduleSlot>(4)
                reader.beginArray()
                var firstSlot = true
                while (reader.hasNextArrayElement(firstSlot)) {
                    firstSlot = false
                    var fn = ""
                    var dep = "08:30"
                    var ac = "A320"
                    var term = "T1"
                    var gate = "B4"
                    reader.beginObject()
                    var firstField = true
                    while (reader.hasNextObjectEntry(firstField)) {
                        firstField = false
                        when (reader.nextName()) {
                            "fn" -> fn = reader.nextStringSafe()
                            "dep" -> dep = reader.nextStringSafe()
                            "ac" -> ac = reader.nextInternedStringSafe(shortCache)
                            "term" -> term = reader.nextInternedStringSafe(shortCache)
                            "gate" -> gate = reader.nextStringSafe()
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    slots.add(
                        ScheduleSlot(
                            flightNumber = fn,
                            dep = dep,
                            arr = "",
                            dayOffset = 0,
                            aircraftCode = ac,
                            terminal = term,
                            gate = gate,
                            isReal = true
                        )
                    )
                }
                reader.endArray()
                carriersMap[carrier] = slots
            }
            reader.endObject()
            out[routeKey] = carriersMap
        }
        reader.endObject()
        return out
    }

    private fun parseWorldMapStream(): List<List<Pair<Double, Double>>> =
        withStreamReader("data/world_map.json", bufferBytes = 32 * 1024) { reader ->
            val result = ArrayList<List<Pair<Double, Double>>>(320)
            reader.beginArray()
            var firstPoly = true
            while (reader.hasNextArrayElement(firstPoly)) {
                firstPoly = false
                val pts = ArrayList<Pair<Double, Double>>(32)
                reader.beginArray()
                var firstPt = true
                while (reader.hasNextArrayElement(firstPt)) {
                    firstPt = false
                    reader.beginArray()
                    if (reader.hasNextArrayElement(true)) {
                        val lon = reader.nextDoubleSafe(0.0)
                        if (reader.hasNextArrayElement(false)) {
                            val lat = reader.nextDoubleSafe(0.0)
                            pts.add(lon to lat)
                            while (reader.hasNextArrayElement(false)) {
                                reader.skipValue()
                            }
                        }
                    }
                    reader.endArray()
                }
                reader.endArray()
                if (pts.size >= 3) result.add(pts)
            }
            reader.endArray()
            result
        }

    private fun readCompactStringList(
        reader: StreamingJsonReader,
        shortCache: ShortAsciiStringCache,
        fallbackPool: HashMap<String, String>?
    ): List<String> {
        if (reader.nextNullIfPresent()) return emptyList()
        var first: String? = null
        var list: ArrayList<String>? = null
        reader.beginArray()
        var isFirst = true
        while (reader.hasNextArrayElement(isFirst)) {
            isFirst = false
            val s = reader.nextInternedStringSafe(shortCache, fallbackPool)
            if (first == null) {
                first = s
            } else {
                if (list == null) {
                    list = ArrayList<String>(4).apply { add(first) }
                }
                list.add(s)
            }
        }
        reader.endArray()
        return when {
            list != null -> list
            first != null -> listOf(first)
            else -> emptyList()
        }
    }
}
