package com.example.data

import com.example.i18n.AppLang
import kotlinx.serialization.Serializable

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
        val tokens = zh.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return city.ifBlank { name }
        val first = tokens.first()
        val countryOnlyTokens = setOf("台灣", "臺灣", "中國", "日本", "韓國", "美國", "英國", "法國", "德國", "澳洲", "加拿大", "泰國", "越南", "菲律賓", "印尼", "馬來西亞")
        return if (tokens.size == 1 && first in countryOnlyTokens && city.isNotBlank()) {
            city
        } else {
            first
        }
    }
}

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
    val descentDistKm: Int
)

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
    val waypoints: List<Waypoint>
)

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
    val isDefault: Boolean = false
) {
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
    val selectedAircraftCode: String? = null
)

data class Itinerary(
    val stops: Int,
    val legs: List<ItineraryLeg>,
    val layovers: List<Int>, // minutes between legs
    val totalBlockMin: Int,
    val totalAirMin: Int,
    val sameCarrier: Boolean,
    val viaIatas: List<String>
)

data class FeaturedDest(
    val origin: Airport,
    val dest: Airport,
    val blockMin: Int,
    val carriers: List<String>,
    val isSiblingOrigin: Boolean,
    val isConnecting: Boolean,
    val viaIata: String? = null,
    val score: Double = 0.0
)

enum class FlightPhase(
    val code: String,
    val zh: String,
    val en: String
) {
    BOARDING("boarding", "登機準備", "Boarding"),
    TAXI_OUT("taxiOut", "離場滑行", "Taxi Out"),
    TAKEOFF("takeoff", "起飛爬升", "Takeoff & Climb"),
    CRUISE("cruise", "巡航平飛", "Cruise"),
    DESCENT("descent", "進場下降", "Descent & Approach"),
    TAXI_IN("taxiIn", "降落滑行", "Landing & Taxi In"),
    ARRIVED("arrived", "安全抵達", "Arrived"),
    TRANSIT("transit", "轉機候機", "Transit Layover");

    fun label(lang: AppLang): String = if (lang == AppLang.EN) en else zh
}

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
    val progress: Double, // 0..1 of total block time
    val airProgress: Double, // 0..1 of airborne path
    val lat: Double,
    val lon: Double,
    val altitudeFt: Int,
    val groundSpeedKts: Int,
    val headingDeg: Int,
    val distanceFlownKm: Int,
    val distanceRemKm: Int,
    val elapsedSec: Int,
    val remainingSec: Int,
    val currentWaypointIdent: String? = null
)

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
    val layoverAfterMin: Int = 0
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
    val userId: String = "local-pilot",
    val displayName: String = "CAPT. PILOT",
    val passengerName: String = "PILOT/FOCUS",
    val homeBase: String = "TPE",
    val avatarIcon: String = "✈",
    val avatarColor: String = "#0A84FF",
    val currentAirport: String = "TPE",
    val locationLocked: Boolean = false,
    val defaultSeat: String = "12A",
    val defaultCabin: String = "ECONOMY",
    val autoCabinAudio: Boolean = true,
    val chimeEnabled: Boolean = true,
    val language: String = "zh-Hant",
    val themeId: String = "aurora",
    val tags: List<FocusTag> = DefaultTags
) {
    companion object {
        val DefaultTags = listOf(
            FocusTag("focus", "專注", "#9EE0A8", "auto_awesome"),
            FocusTag("study", "學習", "#F3BE91", "school"),
            FocusTag("coding", "程式", "#94D2DE", "code"),
            FocusTag("read", "閱讀", "#E7C98A", "menu_book"),
            FocusTag("write", "寫作", "#D9B6E5", "edit_note"),
            FocusTag("work", "工作", "#EFB19A", "work")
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
    val airlineColor: String = "#0A84FF",
    val flightNumber: String,
    val aircraftCode: String,
    val aircraftName: String,
    val seat: String = "12A",
    val blockDurationMin: Int,
    val actualWallSec: Int,
    val distanceKm: Int,
    val distanceNm: Int,
    val speedMode: String = "1:1",
    val focusGoal: String = "",
    val tagId: String = "focus",
    val tagLabel: String = "專注",
    val tagColor: String = "#0A84FF",
    val tagIcon: String = "✦",
    val focusScore: Int? = null,
    val status: String = "arrived" // "arrived" or "diverted"
)

data class PilotRank(
    val minHours: Double,
    val nextHours: Double?,
    val titleZh: String,
    val titleEn: String,
    val progress: Double
) {
    fun title(lang: AppLang): String = if (lang == AppLang.EN) titleEn else titleZh
}
