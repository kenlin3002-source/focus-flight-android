package com.example.data

import com.example.i18n.AppLang
import kotlinx.serialization.Serializable

enum class OperationMode(val id: String) {
    COMMERCIAL("commercial"),
    CHARTER_PRIVATE("charter_private"),
    AIR_FORCE("air_force");

    companion object {
        fun fromId(id: String?): OperationMode =
            entries.firstOrNull { it.id == id?.trim()?.lowercase() } ?: COMMERCIAL
    }
}

/**
 * Lightweight feature gate reserved for future license/Pro unlocks.
 * All operation modes are unlocked in Phase 2 & Phase 3.
 */
fun isOperationModeUnlocked(mode: OperationMode): Boolean = true

@Serializable
data class Airport(
    val iata: String,
    val name: String,
    val city: String,
    val country: String,
    val iso: String,
    val region: String,
    val lat: Double,
    val lon: Double,
    val tzOffset: Double,
    val tzName: String,
    val hubScore: Int,
    val size: Int, // 3 = large, 2 = medium, 1 = small
    val zh: String
) {
    fun displayCity(lang: AppLang): String {
        if (lang == AppLang.EN) return city.ifBlank { name }
        val countryZh = OnboardingGeoCatalog.resolveCountryNameZh(country, iso)
        return OnboardingGeoCatalog.resolveSafeCityZh(this, countryZh)
    }

    fun sizeBadge(): String = when {
        size >= 3 || hubScore >= 85 -> "HUB"
        size == 2 -> "INTL"
        else -> "REG"
    }

    fun tzLabel(): String {
        val safe = if (tzOffset.isFinite()) tzOffset else 0.0
        val totalMin = kotlin.math.round(safe * 60.0).toInt()
        val sign = if (totalMin >= 0) "+" else "-"
        val absMin = kotlin.math.abs(totalMin)
        val absH = absMin / 60
        val m = absMin % 60
        return if (m == 0) "UTC$sign$absH" else "UTC$sign$absH:%02d".format(m)
    }
}

@Serializable
data class Airline(
    val iata: String,
    val icao: String,
    val name: String,
    val zh: String,
    val iso: String,
    val region: String,
    val routeCount: Int,
    val color: String,
    val fleet: List<String>,
    val intlCapable: Boolean,
    val alliance: String,
    val ticketPrefix: String,
    val regPrefix: String
) {
    fun displayName(lang: AppLang): String =
        if (lang == AppLang.EN) name else zh.ifBlank { name }
}

@Serializable
data class Aircraft(
    val code: String,
    val name: String,
    val manufacturer: String,
    val category: String,
    val categoryZh: String,
    val profileType: String,
    val lengthScale: Double,
    val hasWinglets: Boolean,
    val hasMask: Boolean,
    val enginesCount: Int,
    val isProp: Boolean,
    val cruiseKmh: Int,
    val cruiseKts: Int,
    val mach: Double,
    val cruiseAltFt: Int,
    val maxRangeKm: Int,
    val seats: String,
    val engines: String,
    val climbMin: Int,
    val descentMin: Int,
    val climbDistKm: Int,
    val descentDistKm: Int,
    val operationRole: String = ROLE_COMMERCIAL,
    val minRunwaySize: Int = 2,
    val serviceCeilingFt: Int = 41000,
    val ferryRangeKm: Int? = null,
    val airRefuelCapable: Boolean = false
) {
    companion object {
        const val ROLE_COMMERCIAL = "commercial"
        const val ROLE_PRIVATE = "private"
        const val ROLE_MILITARY_FIGHTER = "military_fighter"
        const val ROLE_MILITARY_TRANSPORT = "military_transport"

        val ALL_ROLES: Set<String> = setOf(
            ROLE_COMMERCIAL,
            ROLE_PRIVATE,
            ROLE_MILITARY_FIGHTER,
            ROLE_MILITARY_TRANSPORT
        )
    }

    fun displayCategory(lang: AppLang): String = if (lang == AppLang.EN) {
        when (category.lowercase()) {
            "turboprop" -> "Regional Turboprop"
            "regional" -> "Regional Jet"
            "narrowbody" -> "Narrowbody"
            "widebody" -> "Widebody"
            "super" -> "Superjumbo"
            "cargo" -> "Widebody Freighter"
            "utility" -> "Utility / STOL Charter"
            "business" -> "Business Jet"
            "fighter" -> "Fighter Jet"
            "transport" -> "Military Airlifter"
            else -> category.replaceFirstChar { it.uppercase() }
        }
    } else categoryZh.ifBlank { category }
}

data class Navaid(
    val ident: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val freq: String,
    val iso: String
)

data class RouteInfo(
    val blockMin: Int,
    val carriers: List<String>
)

data class MetroGroup(
    val cityZh: String,
    val cityEn: String,
    val airports: List<String>
)

data class ScheduleSlot(
    val flightNumber: String,
    val dep: String,
    val arr: String,
    val dayOffset: Int,
    val aircraftCode: String,
    val terminal: String,
    val gate: String,
    val isReal: Boolean
)

@Serializable
data class Waypoint(
    val ident: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val type: String, // DEP, ARR, VOR, WPT, NAT
    val cumKm: Double = 0.0,
    val fraction: Double = 0.0,
    val freq: String = ""
)

data class PublishedAirway(
    val id: String,
    val name: String,
    val nameEn: String,
    val region: String,
    val type: String,
    val windMin: Int,
    val desc: String,
    val descEn: String,
    val waypoints: List<Waypoint>,
    val minCruiseAltFt: Int = 0,
    val airspaceTag: String = AirwayCorridor.TAG_STANDARD
)

@Serializable
data class AirwayCorridor(
    val id: String,
    val code: String,
    val name: String,
    val nameEn: String,
    val type: String,
    val desc: String,
    val descEn: String,
    val windMin: Int,
    val waypoints: List<Waypoint>,
    val totalKm: Int,
    val totalNm: Int,
    val greatCircleKm: Int,
    val detourPct: Double,
    val isDefault: Boolean = false,
    val atsRouteString: String = "",
    val distDeltaMin: Int = 0,
    val minCruiseAltFt: Int = 0,
    val airspaceTag: String = TAG_STANDARD,
    val isClosedLoop: Boolean = false
) {
    companion object {
        const val TAG_STANDARD = "STANDARD"
        const val TAG_HIGH_TERRAIN = "HIGH_TERRAIN"
        const val TAG_RESTRICTED_ADVISORY = "RESTRICTED_ADVISORY"

        val VALID_AIRSPACE_TAGS: Set<String> = setOf(
            TAG_STANDARD,
            TAG_HIGH_TERRAIN,
            TAG_RESTRICTED_ADVISORY
        )

        fun normalizeAirspaceTag(raw: String?): String {
            val upper = raw?.trim()?.uppercase().orEmpty()
            return if (upper in VALID_AIRSPACE_TAGS) upper else TAG_STANDARD
        }
    }

    val totalTimeDeltaMin: Int get() = windMin + distDeltaMin
    val minCruiseFlLabel: String get() = if (minCruiseAltFt > 0) "FL${minCruiseAltFt / 100}" else ""
    fun displayName(lang: AppLang): String = if (lang == AppLang.EN) nameEn else name
    fun displayDesc(lang: AppLang): String = if (lang == AppLang.EN) descEn else desc
}

data class ItineraryLeg(
    val origin: Airport,
    val dest: Airport,
    val blockMin: Int,
    val carriers: List<String>,
    val selectedCarrier: String,
    val selectedSchedule: ScheduleSlot? = null,
    val selectedAircraftCode: String? = null,
    val selectedCorridorId: String? = null
)

data class Itinerary(
    val stops: Int,
    val legs: List<ItineraryLeg>,
    val layovers: List<Int>,
    val totalBlockMin: Int,
    val totalAirMin: Int,
    val sameCarrier: Boolean,
    val viaIatas: List<String>,
    val sharedAlliance: String = "",
    val operationMode: OperationMode = OperationMode.COMMERCIAL,
    val isTechStop: Boolean = false,
    val rangeExceeded: Boolean = false,
    val rangeMarginKm: Int = 0,
    val usesAar: Boolean = false,
    val aarTankerCount: Int = 0,
    val isMilitaryMission: Boolean = false,
    val missionLabel: String = "",
    val missionLabelEn: String = "",
    val missionType: String = ""
)

data class FeaturedDest(
    val origin: Airport,
    val dest: Airport,
    val blockMin: Int,
    val carriers: List<String>,
    val isSiblingOrigin: Boolean,
    val isConnecting: Boolean,
    val viaIata: String? = null,
    val score: Double = 0.0,
    val isClosestFallback: Boolean = false,
    val isPrivateCharter: Boolean = false,
    val techStopIata: String? = null,
    val isAirForce: Boolean = false,
    val isMilitaryMission: Boolean = false,
    val missionType: String = "",
    val missionTitleZh: String = "",
    val missionTitleEn: String = "",
    val usesAar: Boolean = false
)

data class DirectWindowRange(
    val hasDirectInWindow: Boolean,
    val nearestShorterDirect: FeaturedDest?,
    val nearestLongerDirect: FeaturedDest?
)

enum class FlightPhase(
    val code: String,
    val zh: String,
    val en: String
) {
    BOARDING("boarding", "登機準備", "Boarding"),
    TAXI_OUT("taxiOut", "離場滑行", "Taxi Out"),
    TAKEOFF("takeoff", "起飛爬升", "Climb"),
    CRUISE("cruise", "高空巡航", "Cruise"),
    DESCENT("descent", "進場下降", "Descent"),
    TAXI_IN("taxiIn", "落地滑行", "Taxi In"),
    ARRIVED("arrived", "抵達", "Arrived"),
    TRANSIT("transit", "轉機候機", "Transit");

    fun label(lang: AppLang): String = if (lang == AppLang.EN) en else zh
}

@Serializable
data class PhaseTimeline(
    val boardingEnd: Int,
    val taxiOutEnd: Int,
    val takeoffEnd: Int,
    val cruiseEnd: Int,
    val descentEnd: Int,
    val taxiInEnd: Int,
    val totalSec: Int
)

data class Telemetry(
    val phase: FlightPhase,
    val progress: Double,
    val airProgress: Double,
    val lat: Double,
    val lon: Double,
    val altitudeFt: Int,
    val groundSpeedKts: Int,
    val headingDeg: Int,
    val distanceFlownKm: Int,
    val distanceRemKm: Int,
    val elapsedSec: Int,
    val remainingSec: Int,
    val currentWaypointIdent: String? = null,
    val passedWaypointIdent: String? = null,
    val groundSpeedKmh: Int = (groundSpeedKts * 1.852).toInt(),
    val distToNextKm: Int = 0
)

@Serializable
data class FlightPlan(
    val origin: Airport,
    val dest: Airport,
    val airline: Airline,
    val aircraft: Aircraft,
    val flightNumber: String,
    val depLocal: String,
    val arrLocal: String,
    val dayOffset: Int,
    val terminal: String,
    val gate: String,
    val seat: String,
    val cabin: String,
    val tailRegistration: String,
    val pnr: String,
    val etkt: String,
    val corridor: AirwayCorridor,
    val distanceKm: Int,
    val distanceNm: Int,
    val blockMin: Int,
    val airMin: Int,
    val groundMin: Int,
    val timeline: PhaseTimeline,
    val focusTag: FocusTag,
    val focusGoal: String,
    val legIndex: Int = 0,
    val totalLegs: Int = 1,
    val layoverAfterMin: Int = 0,
    val boardingLocal: String = "",
    val closesLocal: String = "",
    val zone: String = "Z2",
    val seq: String = "014",
    val baggage: String = "2PC · 23KG",
    val bcbpString: String = "",
    val operationMode: OperationMode = OperationMode.COMMERCIAL,
    val isTechStopLeg: Boolean = false,
    val usesAar: Boolean = false,
    val missionType: String = ""
)

data class DiversionCandidate(
    val airport: Airport,
    val distKm: Int,
    val distNm: Int,
    val etaMin: Int,
    val bearingDeg: Int
)

@Serializable
data class FocusTag(
    val id: String,
    val name: String,
    val color: String,
    val icon: String
)

@Serializable
data class PilotAccount(
    val userId: String = "FF-LOCAL-001",
    val displayName: String = "專注機長",
    val passengerName: String = "PILOT/FOCUS",
    val homeBase: String = "TPE",
    val avatarIcon: String = "target",
    val avatarColor: String = "#F2AD84",
    val currentAirport: String = "TPE",
    val locationLocked: Boolean = false,
    val defaultSeat: String = "31F",
    val defaultCabin: String = "ECONOMY",
    val autoCabinAudio: Boolean = true,
    val chimeEnabled: Boolean = true,
    val language: String = "zh-Hant",
    val themeId: String = "noir",
    val appearanceMode: String = "system",
    val tags: List<FocusTag> = DefaultTags
) {
    companion object {
        val DefaultTags = listOf(
            FocusTag("focus", "專注", "#F2AD84", "target"),
            FocusTag("study", "學習", "#77C9DC", "school"),
            FocusTag("coding", "程式", "#94DCA6", "code"),
            FocusTag("read", "閱讀", "#E9CFAF", "menu_book"),
            FocusTag("write", "寫作", "#E69B88", "edit_note"),
            FocusTag("work", "工作", "#C8B8DF", "work")
        )
    }
}

@Serializable
data class FlightLogRecord(
    val id: String,
    val completedAtIso: String,
    val originIata: String,
    val originCity: String,
    val originCountry: String = "",
    val originLat: Double,
    val originLon: Double,
    val destIata: String,
    val destCity: String,
    val destCountry: String = "",
    val destLat: Double,
    val destLon: Double,
    val airlineIata: String,
    val airlineName: String,
    val airlineZh: String = "",
    val airlineColor: String = "#F2AD84",
    val flightNumber: String,
    val aircraftCode: String,
    val aircraftName: String,
    val seat: String = "31F",
    val blockDurationMin: Int,
    val actualWallSec: Int,
    val distanceKm: Int,
    val distanceNm: Int,
    val speedMode: String = "1:1",
    val focusGoal: String = "",
    val tagId: String = "focus",
    val tagLabel: String = "專注",
    val tagColor: String = "#F2AD84",
    val tagIcon: String = "target",
    val focusScore: Int? = null,
    val status: String = "arrived",
    val operationMode: String = OperationMode.COMMERCIAL.id
)

data class PilotRank(
    val level: Int,
    val minHours: Double,
    val nextHours: Double?,
    val titleZh: String,
    val titleEn: String,
    val progress: Double
) {
    fun title(lang: AppLang): String = if (lang == AppLang.EN) titleEn else titleZh
}
