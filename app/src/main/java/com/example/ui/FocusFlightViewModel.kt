package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt

enum class MainTab { DISPATCH, LOGBOOK, EXPLORE }
enum class ExploreSubView { HUB, GLOBE, AIRPORTS, WALLET, TAGS, SETTINGS }

data class FlightLogLine(
    val zuluTime: String,
    val message: String,
    val isAlert: Boolean = false
)

data class CloudAuthState(
    val isSignedIn: Boolean = false,
    val uid: String? = null,
    val email: String? = null,
    val displayName: String? = null,
    val isSyncing: Boolean = false,
    val lastSyncedLabel: String? = null
)

data class ActiveFlightState(
    val plans: List<FlightPlan>,
    val currentLegIndex: Int = 0,
    val elapsedSec: Int = 0,
    val totalWallTrackedSec: Int = 0,
    val isHolding: Boolean = false,
    val isDiverting: Boolean = false,
    val inTransit: Boolean = false,
    val transitRemainingSec: Int = 0,
    val telemetry: Telemetry,
    val logs: List<FlightLogLine> = emptyList(),
    val cabinAudioOn: Boolean = false,
    val cabinVolume: Float = 0.45f,
    val showDiversionSheet: Boolean = false,
    val diversionCandidates: List<DiversionCandidate> = emptyList(),
    val arrivalRecordPending: FlightLogRecord? = null,
    val pendingFocusScore: Int = 85
) {
    val activePlan: FlightPlan get() = plans[currentLegIndex.coerceIn(0, plans.lastIndex)]
}

data class DispatchUiState(
    val origin: Airport? = null,
    val dest: Airport? = null,
    val durationTargetMin: Int = 180,
    val featuredDests: List<FeaturedDest> = emptyList(),
    val itineraries: List<Itinerary> = emptyList(),
    val selectedItineraryIndex: Int = 0,
    val selectedLegIndex: Int = 0,
    val selectedCarrierCode: String? = null,
    val schedules: List<ScheduleSlot> = emptyList(),
    val selectedScheduleIndex: Int = 0,
    val availableAircraft: List<Aircraft> = emptyList(),
    val selectedAircraftCode: String? = null,
    val corridors: List<AirwayCorridor> = emptyList(),
    val selectedCorridorId: String? = null,
    val selectedSeat: String = "12A",
    val selectedTagId: String = "focus",
    val focusGoal: String = "",
    val showBoardingPassSheet: Boolean = false,
    val boardingPassPlans: List<FlightPlan> = emptyList(),
    val boardingPassLegIdx: Int = 0
)

data class FocusFlightUiState(
    val isLoadingDb: Boolean = true,
    val db: AviationDatabase? = null,
    val activeTab: MainTab = MainTab.DISPATCH,
    val exploreSubView: ExploreSubView = ExploreSubView.HUB,
    val account: PilotAccount = PilotAccount(),
    val logbook: List<FlightLogRecord> = emptyList(),
    val dispatch: DispatchUiState = DispatchUiState(),
    val activeFlight: ActiveFlightState? = null,
    val logbookPeriod: AnalyticsPeriod = AnalyticsPeriod.MONTH,
    val logbookOffset: Int = 0,
    val logbookSearch: String = "",
    val selectedTicketDetail: FlightLogRecord? = null,
    val cloudAuth: CloudAuthState = CloudAuthState(),
    val toastMessage: String? = null
) {
    val lang: AppLang get() = AppLang.fromCode(account.language)
    val isFlying: Boolean get() = activeFlight != null
}

class FocusFlightViewModel(
    private val appContext: Context,
    private val aviationRepo: AviationRepository,
    private val localDb: FocusFlightDatabase,
    private val profileStore: ProfilePreferencesStore,
    private val cloudRepo: CloudSyncRepository,
    private val audioEngine: CabinAudioEngine
) : ViewModel() {

    private val _ui = MutableStateFlow(FocusFlightUiState())
    val ui: StateFlow<FocusFlightUiState> = _ui.asStateFlow()

    private var flightTickerJob: Job? = null
    private var cloudObserveJob: Job? = null
    private var lastAnnouncedPhase: FlightPhase? = null
    private var lastAnnouncedWaypoint: String? = null

    init {
        // Observe local Room logbook immediately (offline-first)
        viewModelScope.launch {
            localDb.flightLogDao().observeAll().collect { entities ->
                val models = entities.map { it.toModel() }
                _ui.update { it.copy(logbook = models) }
            }
        }

        // Observe local DataStore account immediately
        viewModelScope.launch {
            profileStore.accountFlow.collect { acc ->
                _ui.update { st ->
                    val airportChanged = acc.currentAirport != st.account.currentAirport
                    val nextOrigin = if (airportChanged && st.db != null) {
                        st.db.airportByIata[acc.currentAirport] ?: st.dispatch.origin
                    } else st.dispatch.origin
                    st.copy(
                        account = acc,
                        dispatch = st.dispatch.copy(
                            origin = nextOrigin,
                            selectedSeat = st.dispatch.selectedSeat.ifBlank { acc.defaultSeat }
                        )
                    )
                }
            }
        }

        // Load bundled offline aviation database
        viewModelScope.launch {
            val db = aviationRepo.loadDatabase()
            var acc = profileStore.getAccount()
            var initialOriginIata = if (acc.locationLocked) acc.currentAirport else acc.homeBase
            // Safety recovery: if a previously diverted location has zero commercial routes (e.g. air base HSZ), relocate to nearest commercial hub or homeBase
            if (db.routes[initialOriginIata].isNullOrEmpty()) {
                val curAp = db.airportByIata[initialOriginIata]
                val nearest = curAp?.let {
                    AviationEngine.findNearestDiversionAirports(db, it.lat, it.lon, emptySet(), limit = 1).firstOrNull()?.airport
                }
                initialOriginIata = nearest?.iata ?: acc.homeBase
                if (acc.locationLocked && initialOriginIata != acc.currentAirport) {
                    acc = profileStore.updateAccount { it.copy(currentAirport = initialOriginIata) }
                }
            }
            val orig = db.airportByIata[initialOriginIata] ?: db.airportByIata["TPE"] ?: db.airports.first()
            val defaultDestCode = if (orig.iata == "TPE") "NRT" else {
                db.routes[orig.iata]?.keys
                    ?.mapNotNull { db.airportByIata[it] }
                    ?.maxByOrNull { it.hubScore }
                    ?.iata ?: "TPE"
            }
            val dest = db.airportByIata[defaultDestCode] ?: db.airportByIata["NRT"]

            _ui.update {
                it.copy(
                    isLoadingDb = false,
                    db = db,
                    account = acc,
                    dispatch = it.dispatch.copy(
                        origin = orig,
                        dest = dest,
                        selectedSeat = acc.defaultSeat,
                        selectedTagId = acc.tags.firstOrNull()?.id ?: "focus"
                    )
                )
            }
            refreshFeaturedDestinations()
            recomputeDispatchRoute()
        }

        // Check existing Firebase session (never prompts, never uses anonymous auth)
        val currentUser = Firebase.auth.currentUser
        if (currentUser != null && !currentUser.isAnonymous) {
            onAuthenticatedSession(currentUser.uid, currentUser.email, currentUser.displayName, triggerSync = true)
        }
    }

    // =========================================================================
    // Navigation & Global UI Actions
    // =========================================================================

    fun selectTab(tab: MainTab) {
        if (_ui.value.isFlying) return
        _ui.update {
            it.copy(
                activeTab = tab,
                exploreSubView = if (tab == MainTab.EXPLORE) ExploreSubView.HUB else it.exploreSubView
            )
        }
    }

    fun openExploreSubView(sub: ExploreSubView) {
        _ui.update { it.copy(activeTab = MainTab.EXPLORE, exploreSubView = sub) }
    }

    fun backFromExploreSubView() {
        _ui.update { it.copy(exploreSubView = ExploreSubView.HUB) }
    }

    fun showToast(msg: String) {
        _ui.update { it.copy(toastMessage = msg) }
    }

    fun clearToast() {
        _ui.update { it.copy(toastMessage = null) }
    }

    // =========================================================================
    // Dispatch Actions (Step 01 - 04)
    // =========================================================================

    fun setOrigin(airport: Airport, forceUnlockMetro: Boolean = false) {
        _ui.update { it.copy(dispatch = it.dispatch.copy(origin = airport)) }
        refreshFeaturedDestinations()
        recomputeDispatchRoute()
    }

    fun setDestination(airport: Airport, switchOrigin: Airport? = null) {
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    origin = switchOrigin ?: it.dispatch.origin,
                    dest = airport
                )
            )
        }
        if (switchOrigin != null) refreshFeaturedDestinations()
        recomputeDispatchRoute()
    }

    fun swapOriginAndDest() {
        val st = _ui.value
        val o = st.dispatch.origin ?: return
        val d = st.dispatch.dest ?: return
        _ui.update { it.copy(dispatch = it.dispatch.copy(origin = d, dest = o)) }
        refreshFeaturedDestinations()
        recomputeDispatchRoute()
    }

    fun setDurationTarget(minutes: Int) {
        val clamped = minutes.coerceIn(15, 1200)
        _ui.update { it.copy(dispatch = it.dispatch.copy(durationTargetMin = clamped)) }
        refreshFeaturedDestinations()
    }

    private fun refreshFeaturedDestinations() {
        val st = _ui.value
        val db = st.db ?: return
        val orig = st.dispatch.origin ?: return
        val featured = AviationEngine.featuredDestinations(db, orig.iata, st.dispatch.durationTargetMin, limit = 10)
        _ui.update { it.copy(dispatch = it.dispatch.copy(featuredDests = featured)) }
    }

    private fun recomputeDispatchRoute() {
        val st = _ui.value
        val db = st.db ?: return
        val orig = st.dispatch.origin ?: return
        val dest = st.dispatch.dest ?: return

        val itins = AviationEngine.findItineraries(db, orig.iata, dest.iata)
        val chosenItin = itins.firstOrNull()
        val leg = chosenItin?.legs?.firstOrNull()

        if (chosenItin == null || leg == null) {
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = emptyList(),
                        selectedItineraryIndex = 0,
                        selectedLegIndex = 0,
                        selectedCarrierCode = null,
                        schedules = emptyList(),
                        availableAircraft = emptyList(),
                        selectedAircraftCode = null,
                        corridors = emptyList(),
                        selectedCorridorId = null
                    )
                )
            }
            return
        }

        applyLegSelection(itins, 0, 0, leg.selectedCarrier)
    }

    fun selectItinerary(index: Int) {
        val itins = _ui.value.dispatch.itineraries
        val itin = itins.getOrNull(index) ?: return
        applyLegSelection(itins, index, 0, itin.legs.first().selectedCarrier)
    }

    fun selectLeg(legIndex: Int) {
        val d = _ui.value.dispatch
        val itin = d.itineraries.getOrNull(d.selectedItineraryIndex) ?: return
        val leg = itin.legs.getOrNull(legIndex) ?: return
        applyLegSelection(d.itineraries, d.selectedItineraryIndex, legIndex, leg.selectedCarrier)
    }

    fun selectCarrier(carrierCode: String) {
        val d = _ui.value.dispatch
        val itins = d.itineraries.toMutableList()
        val itin = itins.getOrNull(d.selectedItineraryIndex) ?: return
        val legs = itin.legs.toMutableList()
        val leg = legs.getOrNull(d.selectedLegIndex) ?: return
        legs[d.selectedLegIndex] = leg.copy(selectedCarrier = carrierCode)
        itins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        applyLegSelection(itins, d.selectedItineraryIndex, d.selectedLegIndex, carrierCode)
    }

    private fun applyLegSelection(
        itins: List<Itinerary>,
        itinIdx: Int,
        legIdx: Int,
        carrierCode: String
    ) {
        val db = _ui.value.db ?: return
        val itin = itins.getOrNull(itinIdx) ?: return
        val leg = itin.legs.getOrNull(legIdx) ?: return

        val schedules = AviationEngine.getSchedulesForRoute(db, carrierCode, leg.origin, leg.dest, leg.blockMin)
        val savedSchedIdx = leg.selectedSchedule?.let { saved ->
            schedules.indexOfFirst { it.flightNumber == saved.flightNumber && it.dep == saved.dep }
        }?.takeIf { it >= 0 } ?: 0
        val chosenSched = schedules.getOrNull(savedSchedIdx)
        val fleet = AviationEngine.getAircraftForCarrierAndRoute(db, carrierCode, leg.origin, leg.dest)
        val defaultAc = leg.selectedAircraftCode?.takeIf { code -> fleet.any { it.code == code } }
            ?: chosenSched?.aircraftCode?.takeIf { code -> fleet.any { it.code == code } }
            ?: fleet.firstOrNull()?.code
        val corridors = AviationEngine.planCorridors(db, leg.origin, leg.dest)

        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    itineraries = itins,
                    selectedItineraryIndex = itinIdx,
                    selectedLegIndex = legIdx,
                    selectedCarrierCode = carrierCode,
                    schedules = schedules,
                    selectedScheduleIndex = savedSchedIdx,
                    availableAircraft = fleet,
                    selectedAircraftCode = defaultAc,
                    corridors = corridors,
                    selectedCorridorId = corridors.firstOrNull()?.id
                )
            )
        }
    }

    fun selectSchedule(index: Int) {
        val d = _ui.value.dispatch
        val sched = d.schedules.getOrNull(index) ?: return
        val acCode = sched.aircraftCode.takeIf { code -> d.availableAircraft.any { it.code == code } }
            ?: d.selectedAircraftCode
        val updatedItins = d.itineraries.toMutableList()
        val itin = updatedItins.getOrNull(d.selectedItineraryIndex)
        if (itin != null && d.selectedLegIndex in itin.legs.indices) {
            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = legs[d.selectedLegIndex].copy(
                selectedSchedule = sched,
                selectedAircraftCode = acCode
            )
            updatedItins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        }
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    itineraries = updatedItins,
                    selectedScheduleIndex = index,
                    selectedAircraftCode = acCode
                )
            )
        }
    }

    fun selectAircraft(code: String) {
        val d = _ui.value.dispatch
        val updatedItins = d.itineraries.toMutableList()
        val itin = updatedItins.getOrNull(d.selectedItineraryIndex)
        if (itin != null && d.selectedLegIndex in itin.legs.indices) {
            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = legs[d.selectedLegIndex].copy(selectedAircraftCode = code)
            updatedItins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        }
        _ui.update { it.copy(dispatch = it.dispatch.copy(itineraries = updatedItins, selectedAircraftCode = code)) }
    }

    fun selectCorridor(id: String) {
        _ui.update { it.copy(dispatch = it.dispatch.copy(selectedCorridorId = id)) }
    }

    fun selectSeat(seat: String) {
        _ui.update { it.copy(dispatch = it.dispatch.copy(selectedSeat = seat)) }
    }

    fun selectTag(tagId: String) {
        _ui.update { it.copy(dispatch = it.dispatch.copy(selectedTagId = tagId)) }
    }

    fun updateFocusGoal(goal: String) {
        _ui.update { it.copy(dispatch = it.dispatch.copy(focusGoal = goal.take(180))) }
    }

    // =========================================================================
    // Boarding Pass & 1:1 Flight Cockpit Execution
    // =========================================================================

    fun openBoardingPassSheet() {
        val st = _ui.value
        val db = st.db ?: return
        val d = st.dispatch
        val itin = d.itineraries.getOrNull(d.selectedItineraryIndex) ?: return
        val tag = st.account.tags.firstOrNull { it.id == d.selectedTagId } ?: PilotAccount.DefaultTags.first()

        val plans = itin.legs.mapIndexed { idx, leg ->
            val carrierCode = if (idx == d.selectedLegIndex) d.selectedCarrierCode ?: leg.selectedCarrier else leg.selectedCarrier
            val airline = db.airlineByIata[carrierCode] ?: Airline(
                iata = carrierCode, icao = carrierCode, name = carrierCode, zh = carrierCode,
                iso = "", region = "", routeCount = 1, color = "#F4C58D", fleet = listOf("A320"),
                intlCapable = true, alliance = "", ticketPrefix = "695", regPrefix = "B-"
            )
            val schedList = if (idx == d.selectedLegIndex && d.schedules.isNotEmpty()) d.schedules
            else AviationEngine.getSchedulesForRoute(db, carrierCode, leg.origin, leg.dest, leg.blockMin)
            val sched = if (idx == d.selectedLegIndex) schedList.getOrElse(d.selectedScheduleIndex) { schedList.first() }
            else leg.selectedSchedule ?: schedList.first()

            val fleet = if (idx == d.selectedLegIndex && d.availableAircraft.isNotEmpty()) d.availableAircraft
            else AviationEngine.getAircraftForCarrierAndRoute(db, carrierCode, leg.origin, leg.dest)
            val acCode = if (idx == d.selectedLegIndex) d.selectedAircraftCode ?: sched.aircraftCode else leg.selectedAircraftCode ?: sched.aircraftCode
            val aircraft = fleet.firstOrNull { it.code == acCode } ?: db.aircraftByCode[acCode] ?: fleet.first()

            val corridors = if (idx == d.selectedLegIndex && d.corridors.isNotEmpty()) d.corridors
            else AviationEngine.planCorridors(db, leg.origin, leg.dest)
            val corr = if (idx == d.selectedLegIndex) corridors.firstOrNull { it.id == d.selectedCorridorId } ?: corridors.first()
            else corridors.first()

            AviationEngine.buildFlightPlan(
                origin = leg.origin,
                dest = leg.dest,
                airline = airline,
                aircraft = aircraft,
                schedule = sched,
                seat = d.selectedSeat,
                corridor = corr,
                baseBlockMin = leg.blockMin,
                focusTag = tag,
                focusGoal = d.focusGoal,
                legIndex = idx,
                totalLegs = itin.legs.size,
                layoverAfterMin = itin.layovers.getOrElse(idx) { 0 }
            )
        }

        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    showBoardingPassSheet = true,
                    boardingPassPlans = plans,
                    boardingPassLegIdx = 0
                )
            )
        }
    }

    fun dismissBoardingPassSheet() {
        _ui.update { it.copy(dispatch = it.dispatch.copy(showBoardingPassSheet = false)) }
    }

    fun selectBoardingPassLeg(idx: Int) {
        _ui.update { it.copy(dispatch = it.dispatch.copy(boardingPassLegIdx = idx)) }
    }

    fun toggleAutoCabinAudioPref(enabled: Boolean) {
        viewModelScope.launch {
            val updated = profileStore.updateAccount { it.copy(autoCabinAudio = enabled) }
            syncAccountIfSignedIn(updated)
        }
    }

    fun boardAndDepart() {
        val st = _ui.value
        val plans = st.dispatch.boardingPassPlans
        if (plans.isEmpty()) return
        val first = plans.first()
        val initTelemetry = AviationEngine.computeTelemetry(first, 0)
        val zulu = currentZulu()
        val lang = st.lang
        val welcomeMsg = if (lang == AppLang.EN) {
            "Boarding complete for ${first.flightNumber} (${first.origin.iata} → ${first.dest.iata}). Cabin crew prepare for departure."
        } else {
            "${first.flightNumber}（${first.origin.iata} → ${first.dest.iata}）登機完成，組員請就位準備離場。"
        }

        lastAnnouncedPhase = initTelemetry.phase
        lastAnnouncedWaypoint = null

        val shouldAudio = st.account.autoCabinAudio
        audioEngine.setPhase(initTelemetry.phase)
        if (st.account.chimeEnabled) audioEngine.playSeatbeltChime()
        if (shouldAudio) audioEngine.startAmbience()

        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(showBoardingPassSheet = false),
                activeFlight = ActiveFlightState(
                    plans = plans,
                    currentLegIndex = 0,
                    elapsedSec = 0,
                    totalWallTrackedSec = 0,
                    telemetry = initTelemetry,
                    logs = listOf(FlightLogLine(zulu, welcomeMsg)),
                    cabinAudioOn = shouldAudio,
                    cabinVolume = 0.45f
                )
            )
        }
        startFlightTicker()
    }

    private fun startFlightTicker() {
        flightTickerJob?.cancel()
        flightTickerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val st = _ui.value
                val af = st.activeFlight ?: break
                if (af.arrivalRecordPending != null) continue
                if (af.isHolding) continue

                if (af.inTransit) {
                    val nextRem = af.transitRemainingSec - 1
                    if (nextRem <= 0) {
                        val nextLegIdx = af.currentLegIndex + 1
                        val nextPlan = af.plans.getOrNull(nextLegIdx)
                        if (nextPlan != null) {
                            val t0 = AviationEngine.computeTelemetry(nextPlan, 0)
                            lastAnnouncedPhase = t0.phase
                            audioEngine.setPhase(t0.phase)
                            if (st.account.chimeEnabled) audioEngine.playSeatbeltChime()
                            val msg = if (st.lang == AppLang.EN) {
                                "Boarding connecting leg ${nextPlan.flightNumber} (${nextPlan.origin.iata} → ${nextPlan.dest.iata})."
                            } else {
                                "開始登機轉機航段 ${nextPlan.flightNumber}（${nextPlan.origin.iata} → ${nextPlan.dest.iata}）。"
                            }
                            _ui.update {
                                it.copy(
                                    activeFlight = af.copy(
                                        currentLegIndex = nextLegIdx,
                                        elapsedSec = 0,
                                        inTransit = false,
                                        transitRemainingSec = 0,
                                        telemetry = t0,
                                        logs = (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)
                                    )
                                )
                            }
                        }
                    } else {
                        _ui.update {
                            it.copy(
                                activeFlight = af.copy(
                                    transitRemainingSec = nextRem,
                                    totalWallTrackedSec = af.totalWallTrackedSec + 1
                                )
                            )
                        }
                    }
                    continue
                }

                val plan = af.activePlan
                val nextElapsed = af.elapsedSec + 1
                val tel = AviationEngine.computeTelemetry(plan, nextElapsed)
                val newLogs = af.logs.toMutableList()

                if (tel.phase != lastAnnouncedPhase) {
                    lastAnnouncedPhase = tel.phase
                    audioEngine.setPhase(tel.phase)
                    if (st.account.chimeEnabled && tel.phase in setOf(FlightPhase.TAKEOFF, FlightPhase.CRUISE, FlightPhase.DESCENT, FlightPhase.ARRIVED)) {
                        audioEngine.playSeatbeltChime()
                    }
                    val phaseMsg = buildPhaseAnnouncement(plan, tel.phase, st.lang)
                    newLogs.add(0, FlightLogLine(currentZulu(), phaseMsg))
                } else if (tel.currentWaypointIdent != null && tel.currentWaypointIdent != lastAnnouncedWaypoint && tel.phase == FlightPhase.CRUISE) {
                    lastAnnouncedWaypoint = tel.currentWaypointIdent
                    val wMsg = if (st.lang == AppLang.EN) {
                        "Passing fix ${tel.currentWaypointIdent} · FL${tel.altitudeFt / 100} · GS ${tel.groundSpeedKts} kts"
                    } else {
                        "通過航點 ${tel.currentWaypointIdent} · 高度 FL${tel.altitudeFt / 100} · 地速 ${tel.groundSpeedKts} kts"
                    }
                    newLogs.add(0, FlightLogLine(currentZulu(), wMsg))
                }

                if (nextElapsed >= plan.timeline.totalSec) {
                    handleLegArrived(af.copy(
                        elapsedSec = plan.timeline.totalSec,
                        totalWallTrackedSec = af.totalWallTrackedSec + 1,
                        telemetry = tel,
                        logs = newLogs.take(30)
                    ))
                } else {
                    _ui.update {
                        it.copy(
                            activeFlight = af.copy(
                                elapsedSec = nextElapsed,
                                totalWallTrackedSec = af.totalWallTrackedSec + 1,
                                telemetry = tel,
                                logs = newLogs.take(30)
                            )
                        )
                    }
                }
            }
        }
    }

    private fun handleLegArrived(af: ActiveFlightState) {
        val st = _ui.value
        val plan = af.activePlan
        // Check if more connecting legs remain
        if (!af.isDiverting && af.currentLegIndex < af.plans.lastIndex) {
            // Persist completed leg first
            val legRecord = createFlightRecord(plan, af.totalWallTrackedSec, status = "arrived")
            persistFlightRecordAndLockLocation(legRecord, plan.dest.iata)

            val layoverSec = max(60, plan.layoverAfterMin * 60)
            audioEngine.setPhase(FlightPhase.TRANSIT)
            val msg = if (st.lang == AppLang.EN) {
                "Landed at ${plan.dest.iata}. Entering transit layover (${plan.layoverAfterMin}m)."
            } else {
                "已降落 ${plan.dest.iata}，進入轉機候機（${plan.layoverAfterMin} 分鐘）。"
            }
            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        inTransit = true,
                        transitRemainingSec = layoverSec,
                        logs = (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)
                    )
                )
            }
            return
        }

        // Final arrival (or completed diversion)
        flightTickerJob?.cancel()
        audioEngine.stopAmbience()
        if (st.account.chimeEnabled) audioEngine.playSeatbeltChime()

        val finalRecord = createFlightRecord(
            plan = plan,
            actualWallSec = af.totalWallTrackedSec,
            status = if (af.isDiverting) "diverted" else "arrived"
        )
        _ui.update {
            it.copy(
                activeFlight = af.copy(
                    cabinAudioOn = false,
                    arrivalRecordPending = finalRecord,
                    pendingFocusScore = 88
                )
            )
        }
    }

    fun toggleHoldingPattern() {
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            val nextHold = !af.isHolding
            val msg = if (st.lang == AppLang.EN) {
                if (nextHold) "Entered holding pattern — timer paused." else "Exited holding pattern — resuming flight."
            } else {
                if (nextHold) "已進入盤旋等待航線，計時暫停。" else "解除盤旋等待，繼續航程。"
            }
            st.copy(
                activeFlight = af.copy(
                    isHolding = nextHold,
                    logs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = nextHold)) + af.logs).take(30)
                )
            )
        }
    }

    fun toggleCabinAudio() {
        val af = _ui.value.activeFlight ?: return
        val next = !af.cabinAudioOn
        if (next) {
            audioEngine.setVolume(af.cabinVolume)
            audioEngine.setPhase(af.telemetry.phase)
            audioEngine.startAmbience()
        } else {
            audioEngine.stopAmbience()
        }
        _ui.update { it.copy(activeFlight = af.copy(cabinAudioOn = next)) }
    }

    fun setCabinVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1f)
        audioEngine.setVolume(clamped)
        _ui.update { st ->
            st.copy(activeFlight = st.activeFlight?.copy(cabinVolume = clamped))
        }
    }

    fun playTestChime() {
        audioEngine.playSeatbeltChime()
    }

    fun openDiversionSheet() {
        val st = _ui.value
        val db = st.db ?: return
        val af = st.activeFlight ?: return
        val exclude = setOf(af.activePlan.dest.iata)
        val candidates = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = af.telemetry.lat,
            lon = af.telemetry.lon,
            excludeIatas = exclude,
            cruiseKmh = af.activePlan.aircraft.cruiseKmh,
            limit = 5
        )
        _ui.update {
            it.copy(
                activeFlight = af.copy(
                    showDiversionSheet = true,
                    diversionCandidates = candidates
                )
            )
        }
    }

    fun dismissDiversionSheet() {
        _ui.update { st ->
            st.copy(activeFlight = st.activeFlight?.copy(showDiversionSheet = false))
        }
    }

    fun executeDiversion(candidate: DiversionCandidate, landImmediately: Boolean) {
        val st = _ui.value
        val db = st.db ?: return
        val af = st.activeFlight ?: return
        val currentPlan = af.activePlan

        if (landImmediately) {
            flightTickerJob?.cancel()
            audioEngine.stopAmbience()
            val flownKm = max(10, af.telemetry.distanceFlownKm)
            val flownMin = max(1, (af.totalWallTrackedSec / 60.0).roundToInt())
            val rec = FlightLogRecord(
                id = "fl_${System.currentTimeMillis()}",
                completedAtIso = Instant.now().toString(),
                originIata = currentPlan.origin.iata,
                originCity = currentPlan.origin.displayCity(st.lang),
                originCountry = currentPlan.origin.country,
                originLat = currentPlan.origin.lat,
                originLon = currentPlan.origin.lon,
                destIata = candidate.airport.iata,
                destCity = candidate.airport.displayCity(st.lang),
                destCountry = candidate.airport.country,
                destLat = candidate.airport.lat,
                destLon = candidate.airport.lon,
                airlineIata = currentPlan.airline.iata,
                airlineName = currentPlan.airline.name,
                airlineZh = currentPlan.airline.zh,
                airlineColor = currentPlan.airline.color,
                flightNumber = currentPlan.flightNumber,
                aircraftCode = currentPlan.aircraft.code,
                aircraftName = currentPlan.aircraft.name,
                seat = currentPlan.seat,
                blockDurationMin = flownMin,
                actualWallSec = af.totalWallTrackedSec,
                distanceKm = flownKm,
                distanceNm = (flownKm * 0.539957).roundToInt(),
                speedMode = "1:1",
                focusGoal = currentPlan.focusGoal,
                tagId = currentPlan.focusTag.id,
                tagLabel = currentPlan.focusTag.name,
                tagColor = currentPlan.focusTag.color,
                tagIcon = currentPlan.focusTag.icon,
                focusScore = null,
                status = "diverted"
            )
            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        isDiverting = true,
                        showDiversionSheet = false,
                        cabinAudioOn = false,
                        arrivalRecordPending = rec,
                        pendingFocusScore = 70
                    )
                )
            }
            return
        }

        // Reroute in-flight toward alternate airport
        val virtualOrigin = currentPlan.origin.copy(
            lat = af.telemetry.lat,
            lon = af.telemetry.lon
        )
        val divertCorridor = AviationEngine.planCorridors(db, virtualOrigin, candidate.airport).first()
        val divertPlan = AviationEngine.buildFlightPlan(
            origin = currentPlan.origin,
            dest = candidate.airport,
            airline = currentPlan.airline,
            aircraft = currentPlan.aircraft,
            schedule = ScheduleSlot(
                flightNumber = currentPlan.flightNumber,
                dep = currentPlan.depLocal,
                arr = currentPlan.arrLocal,
                dayOffset = 0,
                aircraftCode = currentPlan.aircraft.code,
                terminal = currentPlan.terminal,
                gate = currentPlan.gate,
                isReal = false
            ),
            seat = currentPlan.seat,
            corridor = divertCorridor,
            baseBlockMin = candidate.etaMin,
            focusTag = currentPlan.focusTag,
            focusGoal = currentPlan.focusGoal
        )
        val t0 = AviationEngine.computeTelemetry(divertPlan, divertPlan.timeline.taxiOutEnd)
        val msg = if (st.lang == AppLang.EN) {
            "PAN-PAN: Diverting to ${candidate.airport.iata} (${candidate.airport.city}) · ETA ${candidate.etaMin}m"
        } else {
            "緊急轉降：已轉向備降機場 ${candidate.airport.iata}（${candidate.airport.displayCity(st.lang)}），預計 ${candidate.etaMin} 分鐘抵達。"
        }
        _ui.update {
            it.copy(
                activeFlight = af.copy(
                    plans = listOf(divertPlan),
                    currentLegIndex = 0,
                    elapsedSec = divertPlan.timeline.taxiOutEnd,
                    isDiverting = true,
                    isHolding = false,
                    showDiversionSheet = false,
                    telemetry = t0,
                    logs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = true)) + af.logs).take(30)
                )
            )
        }
    }

    fun updatePendingFocusScore(score: Int) {
        _ui.update { st ->
            st.copy(activeFlight = st.activeFlight?.copy(pendingFocusScore = score.coerceIn(0, 100)))
        }
    }

    fun confirmArrival(goToLogbook: Boolean) {
        val st = _ui.value
        val af = st.activeFlight ?: return
        val rec = af.arrivalRecordPending ?: return
        val scoredRecord = rec.copy(focusScore = af.pendingFocusScore)

        persistFlightRecordAndLockLocation(scoredRecord, scoredRecord.destIata)

        val db = st.db
        val landedAirport = db?.airportByIata?.get(scoredRecord.destIata)
        val nextDest = if (db != null && landedAirport != null) {
            db.routes[landedAirport.iata]?.keys
                ?.mapNotNull { db.airportByIata[it] }
                ?.maxByOrNull { it.hubScore }
                ?: db.airportByIata[st.account.homeBase]
        } else null

        _ui.update {
            it.copy(
                activeFlight = null,
                activeTab = if (goToLogbook) MainTab.LOGBOOK else MainTab.DISPATCH,
                dispatch = it.dispatch.copy(
                    origin = landedAirport ?: it.dispatch.origin,
                    dest = nextDest ?: it.dispatch.dest,
                    focusGoal = ""
                )
            )
        }
        refreshFeaturedDestinations()
        recomputeDispatchRoute()
    }

    private fun createFlightRecord(plan: FlightPlan, actualWallSec: Int, status: String): FlightLogRecord {
        val lang = _ui.value.lang
        return FlightLogRecord(
            id = "fl_${System.currentTimeMillis()}",
            completedAtIso = Instant.now().toString(),
            originIata = plan.origin.iata,
            originCity = plan.origin.displayCity(lang),
            originCountry = plan.origin.country,
            originLat = plan.origin.lat,
            originLon = plan.origin.lon,
            destIata = plan.dest.iata,
            destCity = plan.dest.displayCity(lang),
            destCountry = plan.dest.country,
            destLat = plan.dest.lat,
            destLon = plan.dest.lon,
            airlineIata = plan.airline.iata,
            airlineName = plan.airline.name,
            airlineZh = plan.airline.zh,
            airlineColor = plan.airline.color,
            flightNumber = plan.flightNumber,
            aircraftCode = plan.aircraft.code,
            aircraftName = plan.aircraft.name,
            seat = plan.seat,
            blockDurationMin = plan.blockMin,
            actualWallSec = actualWallSec,
            distanceKm = plan.distanceKm,
            distanceNm = plan.distanceNm,
            speedMode = "1:1",
            focusGoal = plan.focusGoal,
            tagId = plan.focusTag.id,
            tagLabel = plan.focusTag.name,
            tagColor = plan.focusTag.color,
            tagIcon = plan.focusTag.icon,
            focusScore = null,
            status = status
        )
    }

    private fun persistFlightRecordAndLockLocation(record: FlightLogRecord, landedIata: String) {
        viewModelScope.launch {
            localDb.flightLogDao().upsert(record.toEntity())
            val updatedAcc = profileStore.updateAccount {
                it.copy(currentAirport = landedIata, locationLocked = true)
            }
            val uid = _ui.value.cloudAuth.uid
            if (!uid.isNullOrBlank()) {
                cloudRepo.upsertFlightLog(uid, record)
                cloudRepo.upsertUserAccount(uid, updatedAcc)
            }
        }
    }

    // =========================================================================
    // Logbook & Ticket Stub Actions
    // =========================================================================

    fun setLogbookPeriod(period: AnalyticsPeriod) {
        _ui.update { it.copy(logbookPeriod = period, logbookOffset = 0) }
    }

    fun stepLogbookOffset(delta: Int) {
        _ui.update { st ->
            if (st.logbookPeriod == AnalyticsPeriod.ALL) st
            else st.copy(logbookOffset = (st.logbookOffset + delta).coerceAtMost(0))
        }
    }

    fun setLogbookSearch(q: String) {
        _ui.update { it.copy(logbookSearch = q) }
    }

    fun openTicketDetail(record: FlightLogRecord) {
        _ui.update { it.copy(selectedTicketDetail = record) }
    }

    fun dismissTicketDetail() {
        _ui.update { it.copy(selectedTicketDetail = null) }
    }

    fun updateFlightRecord(record: FlightLogRecord) {
        viewModelScope.launch {
            localDb.flightLogDao().upsert(record.toEntity())
            _ui.value.cloudAuth.uid?.let { uid ->
                cloudRepo.upsertFlightLog(uid, record)
            }
            _ui.update { it.copy(selectedTicketDetail = null) }
            showToast(if (_ui.value.lang == AppLang.EN) "Flight record updated" else "已更新飛航紀錄")
        }
    }

    fun deleteFlightRecord(id: String) {
        viewModelScope.launch {
            localDb.flightLogDao().deleteById(id)
            _ui.value.cloudAuth.uid?.let { uid ->
                cloudRepo.deleteFlightLog(uid, id)
            }
            _ui.update { it.copy(selectedTicketDetail = null) }
            showToast(if (_ui.value.lang == AppLang.EN) "Record deleted" else "已刪除飛航紀錄")
        }
    }

    // =========================================================================
    // Tags, Profile, Language & Backup Actions
    // =========================================================================

    fun addFocusTag(name: String, color: String, icon: String) {
        val clean = name.trim().take(24)
        if (clean.isEmpty()) return
        val newTag = FocusTag(
            id = "tag_${System.currentTimeMillis()}",
            name = clean,
            color = color,
            icon = icon
        )
        viewModelScope.launch {
            val updated = profileStore.updateAccount { acc ->
                acc.copy(tags = (acc.tags + newTag).take(30))
            }
            syncAccountIfSignedIn(updated)
            showToast(if (_ui.value.lang == AppLang.EN) "Tag created" else "已新增標籤")
        }
    }

    fun deleteFocusTag(tagId: String) {
        if (tagId in setOf("focus", "study", "coding", "read", "write", "work")) return
        viewModelScope.launch {
            val updated = profileStore.updateAccount { acc ->
                val remaining = acc.tags.filterNot { it.id == tagId }
                acc.copy(tags = remaining.ifEmpty { PilotAccount.DefaultTags })
            }
            syncAccountIfSignedIn(updated)
        }
    }

    fun saveProfileSettings(
        displayName: String,
        passengerName: String,
        homeBase: String,
        language: AppLang,
        autoAudio: Boolean,
        chimeEnabled: Boolean
    ) {
        val db = _ui.value.db
        val cleanBase = homeBase.trim().uppercase().take(3)
        val validBase = if (db == null || cleanBase in db.airportByIata) cleanBase else _ui.value.account.homeBase

        viewModelScope.launch {
            val updated = profileStore.updateAccount { acc ->
                acc.copy(
                    displayName = displayName.trim().ifBlank { "CAPT. PILOT" }.take(40),
                    passengerName = passengerName.trim().uppercase().ifBlank { "PILOT/FOCUS" }.take(40),
                    homeBase = validBase,
                    currentAirport = if (!acc.locationLocked) validBase else acc.currentAirport,
                    language = language.code,
                    autoCabinAudio = autoAudio,
                    chimeEnabled = chimeEnabled
                )
            }
            syncAccountIfSignedIn(updated)
            showToast(if (language == AppLang.EN) "Settings saved" else "設定已儲存")
        }
    }

    fun setLanguage(lang: AppLang) {
        viewModelScope.launch {
            val updated = profileStore.updateAccount { it.copy(language = lang.code) }
            syncAccountIfSignedIn(updated)
        }
    }

    fun setTheme(themeId: String) {
        viewModelScope.launch {
            profileStore.updateAccount { it.copy(themeId = themeId) }
        }
    }

    fun unlockLocationToHomeBase() {
        viewModelScope.launch {
            val updated = profileStore.updateAccount { acc ->
                acc.copy(locationLocked = false, currentAirport = acc.homeBase)
            }
            syncAccountIfSignedIn(updated)
            val db = _ui.value.db
            val baseAp = db?.airportByIata?.get(updated.homeBase)
            if (db != null && baseAp != null) {
                val curDest = _ui.value.dispatch.dest
                val nextDest = if (curDest == null || curDest.iata == baseAp.iata) {
                    db.routes[baseAp.iata]?.keys
                        ?.mapNotNull { db.airportByIata[it] }
                        ?.maxByOrNull { it.hubScore }
                        ?: db.airportByIata["NRT"]
                } else curDest
                _ui.update { it.copy(dispatch = it.dispatch.copy(origin = baseAp, dest = nextDest)) }
                refreshFeaturedDestinations()
                recomputeDispatchRoute()
            }
            showToast(if (_ui.value.lang == AppLang.EN) "Location reset to home base" else "已重設位置至主基地")
        }
    }

    fun clearLocalLogbook() {
        viewModelScope.launch {
            localDb.flightLogDao().clearAll()
            showToast(if (_ui.value.lang == AppLang.EN) "Local logbook cleared" else "已清空本機飛行日誌")
        }
    }

    fun buildExportBackupJson(): String {
        val st = _ui.value
        return BackupManager.exportJson(st.account, st.logbook)
    }

    fun importBackupJson(rawJson: String, replaceAll: Boolean) {
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.Default) {
                runCatching { BackupManager.parseBackupJson(rawJson) }
            }
            parsed.onFailure {
                showToast(if (_ui.value.lang == AppLang.EN) "Invalid backup JSON" else "備份檔案格式錯誤")
                return@launch
            }.onSuccess { (acc, records) ->
                if (replaceAll) {
                    localDb.flightLogDao().clearAll()
                    localDb.flightLogDao().upsertAll(records.map { it.toEntity() })
                    if (acc != null) profileStore.saveAccount(acc)
                } else {
                    val existing = localDb.flightLogDao().getAll().map { it.toModel() }
                    val (merged, added) = BackupManager.mergeDedupe(existing, records)
                    localDb.flightLogDao().upsertAll(merged.map { it.toEntity() })
                    if (acc != null) {
                        profileStore.updateAccount { cur ->
                            val mergedTags = (cur.tags + acc.tags).distinctBy { it.id }.take(30)
                            cur.copy(tags = mergedTags)
                        }
                    }
                    showToast(
                        if (_ui.value.lang == AppLang.EN) "Merged $added new flights"
                        else "已合併匯入 $added 筆新紀錄"
                    )
                    if (_ui.value.cloudAuth.isSignedIn) syncCloudNow()
                    return@launch
                }
                showToast(
                    if (_ui.value.lang == AppLang.EN) "Restored ${records.size} flights"
                    else "已覆蓋還原 ${records.size} 筆飛航紀錄"
                )
                if (_ui.value.cloudAuth.isSignedIn) syncCloudNow()
            }
        }
    }

    // =========================================================================
    // Optional Google Sign-In & Firestore Cloud Sync
    // =========================================================================

    fun signInWithGoogle(activityContext: Context) {
        viewModelScope.launch {
            _ui.update { it.copy(cloudAuth = it.cloudAuth.copy(isSyncing = true)) }
            val result = GoogleAuthHelper.signInInteractive(activityContext)
            result.onSuccess { user ->
                onAuthenticatedSession(user.uid, user.email, user.displayName, triggerSync = true)
            }.onFailure { err ->
                _ui.update { it.copy(cloudAuth = it.cloudAuth.copy(isSyncing = false)) }
                val cancelled = err is androidx.credentials.exceptions.GetCredentialCancellationException
                if (!cancelled) {
                    showToast(
                        if (_ui.value.lang == AppLang.EN) "Sign-in unavailable right now — offline mode stays active"
                        else "暫時無法完成 Google 登入，已維持本機離線模式"
                    )
                }
            }
        }
    }

    private fun onAuthenticatedSession(
        uid: String,
        email: String?,
        displayName: String?,
        triggerSync: Boolean
    ) {
        _ui.update {
            it.copy(
                cloudAuth = CloudAuthState(
                    isSignedIn = true,
                    uid = uid,
                    email = email,
                    displayName = displayName,
                    isSyncing = triggerSync
                )
            )
        }
        // Start observing cloud flights in real time
        cloudObserveJob?.cancel()
        cloudObserveJob = viewModelScope.launch {
            cloudRepo.observeCloudFlights(uid).collect { cloudList ->
                if (cloudList.isNotEmpty()) {
                    val localList = localDb.flightLogDao().getAll().map { it.toModel() }
                    val (merged, added) = BackupManager.mergeDedupe(localList, cloudList)
                    if (added > 0) {
                        localDb.flightLogDao().upsertAll(merged.map { it.toEntity() })
                    }
                }
            }
        }
        if (triggerSync) {
            syncCloudNow()
        }
    }

    fun syncCloudNow() {
        val uid = _ui.value.cloudAuth.uid ?: return
        viewModelScope.launch {
            _ui.update { it.copy(cloudAuth = it.cloudAuth.copy(isSyncing = true)) }
            val localAcc = profileStore.getAccount()
            val localFlights = localDb.flightLogDao().getAll().map { it.toModel() }
            val res = cloudRepo.syncBidirectional(uid, localAcc, localFlights)
            res.onSuccess { (resolvedAcc, mergedFlights) ->
                profileStore.saveAccount(resolvedAcc)
                localDb.flightLogDao().upsertAll(mergedFlights.map { it.toEntity() })
                _ui.update {
                    it.copy(
                        cloudAuth = it.cloudAuth.copy(
                            isSyncing = false,
                            lastSyncedLabel = currentZulu()
                        )
                    )
                }
                showToast(if (_ui.value.lang == AppLang.EN) "Cloud sync complete" else "雲端同步完成")
            }.onFailure {
                _ui.update { it.copy(cloudAuth = it.cloudAuth.copy(isSyncing = false)) }
                showToast(if (_ui.value.lang == AppLang.EN) "Sync deferred — local data is safe" else "雲端同步稍後重試，本機資料已妥善保存")
            }
        }
    }

    fun signOutToOfflineMode(context: Context) {
        viewModelScope.launch {
            cloudObserveJob?.cancel()
            cloudObserveJob = null
            GoogleAuthHelper.signOut(context)
            _ui.update { it.copy(cloudAuth = CloudAuthState()) }
            showToast(if (_ui.value.lang == AppLang.EN) "Switched to Offline Local Mode" else "已登出並切回純離線模式")
        }
    }

    private suspend fun syncAccountIfSignedIn(account: PilotAccount) {
        val uid = _ui.value.cloudAuth.uid ?: return
        cloudRepo.upsertUserAccount(uid, account)
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun currentZulu(): String =
        DateTimeFormatter.ofPattern("HH:mm'Z'").withZone(ZoneOffset.UTC).format(Instant.now())

    private fun buildPhaseAnnouncement(plan: FlightPlan, phase: FlightPhase, lang: AppLang): String {
        return if (lang == AppLang.EN) {
            when (phase) {
                FlightPhase.TAXI_OUT -> "Pushback complete. Taxiing to active runway at ${plan.origin.iata}."
                FlightPhase.TAKEOFF -> "Cleared for takeoff! Climbing to FL${plan.aircraft.cruiseAltFt / 100}."
                FlightPhase.CRUISE -> "Reached cruise altitude on airway ${plan.corridor.code}. Seatbelt sign off."
                FlightPhase.DESCENT -> "Top of descent. Commencing approach into ${plan.dest.iata}."
                FlightPhase.TAXI_IN -> "Touchdown at ${plan.dest.iata}! Taxiing to arrival gate."
                FlightPhase.ARRIVED -> "Engines shut down at gate. Welcome to ${plan.dest.city}."
                else -> phase.en
            }
        } else {
            when (phase) {
                FlightPhase.TAXI_OUT -> "後推完成，正滑行前往 ${plan.origin.iata} 起飛跑道。"
                FlightPhase.TAKEOFF -> "獲准起飛！正爬升至巡航高度 FL${plan.aircraft.cruiseAltFt / 100}。"
                FlightPhase.CRUISE -> "已達巡航高度並切入 ${plan.corridor.code} 航路，進入專注巡航。"
                FlightPhase.DESCENT -> "開始進場下降，準備飛往 ${plan.dest.iata} 降落。"
                FlightPhase.TAXI_IN -> "已平穩落地 ${plan.dest.iata}，正滑行前往停機坪。"
                FlightPhase.ARRIVED -> "已抵達停機門，歡迎來到 ${plan.dest.displayCity(lang)}。"
                else -> phase.zh
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        flightTickerJob?.cancel()
        cloudObserveJob?.cancel()
        audioEngine.release()
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appCtx = context.applicationContext
                    return FocusFlightViewModel(
                        appContext = appCtx,
                        aviationRepo = AviationRepository(appCtx),
                        localDb = FocusFlightDatabase.getInstance(appCtx),
                        profileStore = ProfilePreferencesStore(appCtx),
                        cloudRepo = CloudSyncRepository(appCtx),
                        audioEngine = CabinAudioEngine()
                    ) as T
                }
            }
    }
}
