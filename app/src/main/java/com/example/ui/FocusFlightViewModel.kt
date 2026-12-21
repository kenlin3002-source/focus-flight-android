package com.example.ui

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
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
    val transitTotalSec: Int = 0,
    val telemetry: Telemetry,
    val logs: List<FlightLogLine> = emptyList(),
    val cabinAudioOn: Boolean = false,
    val cabinVolume: Float = 0.42f,
    val chimeEnabled: Boolean = true,
    val goalCompleted: Boolean = false,
    val autoFollowPlane: Boolean = false,
    val showDiversionSheet: Boolean = false,
    val diversionCandidates: List<DiversionCandidate> = emptyList(),
    val previewDivertTarget: Airport? = null,
    val arrivalRecordPending: FlightLogRecord? = null,
    val pendingFocusScore: Int = 85
) {
    val activePlan: FlightPlan get() = plans[currentLegIndex.coerceIn(0, plans.lastIndex)]
    val transitProgress: Float
        get() = if (transitTotalSec > 0) ((transitTotalSec - transitRemainingSec).toFloat() / transitTotalSec).coerceIn(0f, 1f) else 0f
}

data class DispatchUiState(
    val origin: Airport? = null,
    val dest: Airport? = null,
    val durationTargetMin: Int = 90,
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
    val logbookPeriod: AnalyticsPeriod = AnalyticsPeriod.WEEK,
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

    // Monotonic clock anchors to eliminate Doze/background timer drift
    private var lastTickRealtimeMs: Long = 0L
    private var fractionalMsCarry: Long = 0L

    init {
        viewModelScope.launch {
            localDb.flightLogDao().observeAll().collect { entities ->
                val models = entities.map { it.toModel() }
                _ui.update { it.copy(logbook = models) }
            }
        }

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

        viewModelScope.launch {
            val db = aviationRepo.loadDatabase()
            var acc = profileStore.getAccount()
            var initialOriginIata = if (acc.locationLocked) acc.currentAirport else acc.homeBase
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

        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
            if (currentUser != null && !currentUser.isAnonymous) {
                onAuthenticatedSession(currentUser.uid, currentUser.email, currentUser.displayName, triggerSync = true)
            }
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
    // Dispatch Actions (Full Web Mechanics: Location Lock + Multi-Leg Connecting)
    // =========================================================================

    fun setOrigin(airport: Airport, forceUnlockMetro: Boolean = false) {
        val st = _ui.value
        val acc = st.account
        // Respect web location-lock rule: when locked, only metro-sibling transfer is allowed
        if (acc.locationLocked && !forceUnlockMetro) {
            val siblings = st.db?.let { AviationEngine.getMetroSiblings(it, acc.currentAirport) } ?: emptyList()
            val isMetro = airport.iata == acc.currentAirport || siblings.any { it.iata == airport.iata }
            if (!isMetro) return
        }
        val nextDest = if (st.dispatch.dest?.iata == airport.iata) {
            st.db?.routes?.get(airport.iata)?.keys
                ?.mapNotNull { st.db.airportByIata[it] }
                ?.maxByOrNull { it.hubScore }
                ?: st.dispatch.dest
        } else st.dispatch.dest

        _ui.update { it.copy(dispatch = it.dispatch.copy(origin = airport, dest = nextDest)) }
        if (acc.locationLocked) {
            viewModelScope.launch {
                val updated = profileStore.updateAccount { it.copy(currentAirport = airport.iata) }
                syncAccountIfSignedIn(updated)
            }
        }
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
        if (switchOrigin != null) {
            if (_ui.value.account.locationLocked) {
                viewModelScope.launch {
                    val updated = profileStore.updateAccount { it.copy(currentAirport = switchOrigin.iata) }
                    syncAccountIfSignedIn(updated)
                }
            }
            refreshFeaturedDestinations()
        }
        recomputeDispatchRoute()
    }

    fun swapOriginAndDest() {
        val st = _ui.value
        if (st.account.locationLocked) return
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
        val featured = AviationEngine.featuredDestinations(db, orig.iata, st.dispatch.durationTargetMin, limit = 12)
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
        legs[d.selectedLegIndex] = leg.copy(selectedCarrier = carrierCode, selectedSchedule = null, selectedAircraftCode = null)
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
        val chosenCorrId = leg.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
            ?: corridors.firstOrNull()?.id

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
                    selectedCorridorId = chosenCorrId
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
        val d = _ui.value.dispatch
        val updatedItins = d.itineraries.toMutableList()
        val itin = updatedItins.getOrNull(d.selectedItineraryIndex)
        if (itin != null && d.selectedLegIndex in itin.legs.indices) {
            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = legs[d.selectedLegIndex].copy(selectedCorridorId = id)
            updatedItins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        }
        _ui.update { it.copy(dispatch = it.dispatch.copy(itineraries = updatedItins, selectedCorridorId = id)) }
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
    // Boarding Pass & Drift-Free 1:1 Flight Cockpit Execution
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
                iso = "", region = "", routeCount = 1, color = "#F2AD84", fleet = listOf("A320"),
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
            val targetCorrId = if (idx == d.selectedLegIndex) d.selectedCorridorId else leg.selectedCorridorId
            val corr = corridors.firstOrNull { it.id == targetCorrId } ?: corridors.first()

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

    fun updatePassengerNameInline(newName: String) {
        val cleaned = newName.uppercase().take(28)
        viewModelScope.launch {
            val updated = profileStore.updateAccount { it.copy(passengerName = cleaned.ifBlank { "PILOT/FOCUS" }) }
            syncAccountIfSignedIn(updated)
        }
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
            "${first.flightNumber} (${first.origin.iata} → ${first.dest.iata}) boarding complete."
        } else {
            "${first.flightNumber}（${first.origin.iata} → ${first.dest.iata}）登機完成，準備離場。"
        }

        lastAnnouncedPhase = initTelemetry.phase
        lastAnnouncedWaypoint = null

        val shouldAudio = st.account.autoCabinAudio
        audioEngine.setPhase(initTelemetry.phase)
        if (st.account.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)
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
                    cabinVolume = 0.42f,
                    chimeEnabled = st.account.chimeEnabled
                )
            )
        }
        startFlightTicker()
    }

    private fun startFlightTicker() {
        flightTickerJob?.cancel()
        lastTickRealtimeMs = SystemClock.elapsedRealtime()
        fractionalMsCarry = 0L

        flightTickerJob = viewModelScope.launch {
            while (true) {
                delay(250L)
                val nowMs = SystemClock.elapsedRealtime()
                val deltaMs = (nowMs - lastTickRealtimeMs).coerceAtLeast(0L)
                lastTickRealtimeMs = nowMs

                val st = _ui.value
                val af = st.activeFlight ?: break
                if (af.arrivalRecordPending != null || af.isHolding) {
                    fractionalMsCarry = 0L
                    continue
                }

                fractionalMsCarry += deltaMs
                val wholeSec = (fractionalMsCarry / 1000L).toInt()
                if (wholeSec <= 0) continue
                fractionalMsCarry %= 1000L

                if (af.inTransit) {
                    val nextRem = af.transitRemainingSec - wholeSec
                    if (nextRem <= 0) {
                        val nextLegIdx = af.currentLegIndex + 1
                        val nextPlan = af.plans.getOrNull(nextLegIdx)
                        if (nextPlan != null) {
                            val t0 = AviationEngine.computeTelemetry(nextPlan, 0)
                            lastAnnouncedPhase = t0.phase
                            lastAnnouncedWaypoint = null
                            audioEngine.setPhase(t0.phase)
                            if (af.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)
                            val msg = if (st.lang == AppLang.EN) {
                                "Boarding leg ${nextPlan.flightNumber} (${nextPlan.origin.iata} → ${nextPlan.dest.iata})."
                            } else {
                                "轉機登機 ${nextPlan.flightNumber}（${nextPlan.origin.iata} → ${nextPlan.dest.iata}）。"
                            }
                            _ui.update {
                                it.copy(
                                    activeFlight = af.copy(
                                        currentLegIndex = nextLegIdx,
                                        elapsedSec = 0,
                                        inTransit = false,
                                        transitRemainingSec = 0,
                                        transitTotalSec = 0,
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
                                    totalWallTrackedSec = af.totalWallTrackedSec + wholeSec
                                )
                            )
                        }
                    }
                    continue
                }

                val plan = af.activePlan
                val nextElapsed = af.elapsedSec + wholeSec
                val tel = AviationEngine.computeTelemetry(plan, nextElapsed)
                val newLogs = af.logs.toMutableList()

                if (tel.phase != lastAnnouncedPhase) {
                    lastAnnouncedPhase = tel.phase
                    audioEngine.setPhase(tel.phase)
                    if (af.chimeEnabled) {
                        when (tel.phase) {
                            FlightPhase.CRUISE, FlightPhase.DESCENT -> audioEngine.playSeatbeltChime(doubleTone = false)
                            FlightPhase.TAKEOFF, FlightPhase.ARRIVED -> audioEngine.playSeatbeltChime(doubleTone = true)
                            else -> Unit
                        }
                    }
                    val phaseMsg = buildPhaseAnnouncement(plan, tel.phase, st.lang)
                    newLogs.add(0, FlightLogLine(currentZulu(), phaseMsg))
                } else if (tel.passedWaypointIdent != null && tel.passedWaypointIdent != lastAnnouncedWaypoint && tel.phase == FlightPhase.CRUISE) {
                    lastAnnouncedWaypoint = tel.passedWaypointIdent
                    val nextFix = tel.currentWaypointIdent ?: plan.dest.iata
                    val wMsg = if (st.lang == AppLang.EN) {
                        "Passed ${tel.passedWaypointIdent} · Next $nextFix · FL${tel.altitudeFt / 100}"
                    } else {
                        "通過 ${tel.passedWaypointIdent} · 下一航點 $nextFix · FL${tel.altitudeFt / 100}"
                    }
                    newLogs.add(0, FlightLogLine(currentZulu(), wMsg))
                }

                if (nextElapsed >= plan.timeline.totalSec) {
                    handleLegArrived(
                        af.copy(
                            elapsedSec = plan.timeline.totalSec,
                            totalWallTrackedSec = af.totalWallTrackedSec + wholeSec,
                            telemetry = tel,
                            logs = newLogs.take(30)
                        )
                    )
                } else {
                    _ui.update {
                        it.copy(
                            activeFlight = af.copy(
                                elapsedSec = nextElapsed,
                                totalWallTrackedSec = af.totalWallTrackedSec + wholeSec,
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
        if (!af.isDiverting && af.currentLegIndex < af.plans.lastIndex) {
            val legRecord = createFlightRecord(plan, af.totalWallTrackedSec, status = "arrived")
            persistFlightRecordAndLockLocation(legRecord, plan.dest.iata)

            val layoverSec = max(60, plan.layoverAfterMin * 60)
            audioEngine.setPhase(FlightPhase.TRANSIT)
            val msg = if (st.lang == AppLang.EN) {
                "Arrived ${plan.dest.iata}. Transit layover (${plan.layoverAfterMin}m)."
            } else {
                "已降落 ${plan.dest.iata}，轉機候機 ${plan.layoverAfterMin} 分。"
            }
            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        inTransit = true,
                        transitRemainingSec = layoverSec,
                        transitTotalSec = layoverSec,
                        logs = (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)
                    )
                )
            }
            return
        }

        // Persist immediately on touchdown (matches Web — prevents data loss if killed on arrival dialog)
        flightTickerJob?.cancel()
        audioEngine.stopAmbience()
        if (af.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)

        val defaultScore = if (af.isDiverting) 65 else 85
        val finalRecord = createFlightRecord(
            plan = plan,
            actualWallSec = af.totalWallTrackedSec,
            status = if (af.isDiverting) "diverted" else "arrived",
            initialScore = defaultScore
        )
        persistFlightRecordAndLockLocation(finalRecord, finalRecord.destIata)

        _ui.update {
            it.copy(
                activeFlight = af.copy(
                    cabinAudioOn = false,
                    arrivalRecordPending = finalRecord,
                    pendingFocusScore = defaultScore
                )
            )
        }
    }

    fun toggleHoldingPattern() {
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            val nextHold = !af.isHolding
            val msg = if (st.lang == AppLang.EN) {
                if (nextHold) "Holding pattern — paused." else "Resuming flight."
            } else {
                if (nextHold) "進入等待航線，計時暫停。" else "恢復飛航。"
            }
            st.copy(
                activeFlight = af.copy(
                    isHolding = nextHold,
                    logs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = nextHold)) + af.logs).take(30)
                )
            )
        }
    }

    fun toggleGoalCompleted() {
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            st.copy(activeFlight = af.copy(goalCompleted = !af.goalCompleted))
        }
    }

    fun toggleAutoFollowPlane() {
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            st.copy(activeFlight = af.copy(autoFollowPlane = !af.autoFollowPlane))
        }
    }

    fun toggleInflightChime() {
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            st.copy(activeFlight = af.copy(chimeEnabled = !af.chimeEnabled))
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
        audioEngine.playSeatbeltChime(doubleTone = true)
    }

    fun openDiversionSheet() {
        val st = _ui.value
        val db = st.db ?: return
        val af = st.activeFlight ?: return
        val exclude = setOf(af.activePlan.dest.iata)
        val needLarge = !af.activePlan.aircraft.isProp && af.activePlan.aircraft.category != "regional"
        val candidates = AviationEngine.findNearestDiversionAirports(
            db = db,
            lat = af.telemetry.lat,
            lon = af.telemetry.lon,
            excludeIatas = exclude,
            cruiseKmh = af.activePlan.aircraft.cruiseKmh,
            limit = 5,
            needLargeRunway = needLarge
        )
        _ui.update {
            it.copy(
                activeFlight = af.copy(
                    showDiversionSheet = true,
                    diversionCandidates = candidates,
                    previewDivertTarget = candidates.firstOrNull()?.airport
                )
            )
        }
    }

    fun previewDiversionCandidate(airport: Airport) {
        _ui.update { st ->
            st.copy(activeFlight = st.activeFlight?.copy(previewDivertTarget = airport))
        }
    }

    fun dismissDiversionSheet() {
        _ui.update { st ->
            st.copy(activeFlight = st.activeFlight?.copy(showDiversionSheet = false, previewDivertTarget = null))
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
                flightNumber = "${currentPlan.flightNumber} (DIV)",
                aircraftCode = currentPlan.aircraft.code,
                aircraftName = currentPlan.aircraft.name,
                seat = currentPlan.seat,
                blockDurationMin = flownMin,
                actualWallSec = af.totalWallTrackedSec,
                distanceKm = flownKm,
                distanceNm = (flownKm * 0.539957).roundToInt(),
                speedMode = "緊急轉降",
                focusGoal = currentPlan.focusGoal,
                tagId = currentPlan.focusTag.id,
                tagLabel = currentPlan.focusTag.name,
                tagColor = currentPlan.focusTag.color,
                tagIcon = currentPlan.focusTag.icon,
                focusScore = 65,
                status = "diverted"
            )
            persistFlightRecordAndLockLocation(rec, rec.destIata)
            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        isDiverting = true,
                        showDiversionSheet = false,
                        previewDivertTarget = null,
                        cabinAudioOn = false,
                        arrivalRecordPending = rec,
                        pendingFocusScore = 65
                    )
                )
            }
            return
        }

        // Reroute in-flight toward alternate airport from current mid-air position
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
            "PAN-PAN: Diverting to ${candidate.airport.iata} · ETA ${candidate.etaMin}m"
        } else {
            "緊急轉降：轉向 ${candidate.airport.iata}（${candidate.airport.displayCity(st.lang)}），約 ${candidate.etaMin} 分抵達。"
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
                    previewDivertTarget = candidate.airport,
                    telemetry = t0,
                    logs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = true)) + af.logs).take(30)
                )
            )
        }
    }

    fun updatePendingFocusScore(score: Int) {
        val clamped = score.coerceIn(0, 100)
        val rec = _ui.value.activeFlight?.arrivalRecordPending
        _ui.update { st ->
            st.copy(
                activeFlight = st.activeFlight?.copy(
                    pendingFocusScore = clamped,
                    arrivalRecordPending = st.activeFlight.arrivalRecordPending?.copy(focusScore = clamped)
                )
            )
        }
        // Live-patch already persisted record
        if (rec != null) {
            val patched = rec.copy(focusScore = clamped)
            viewModelScope.launch {
                localDb.flightLogDao().upsert(patched.toEntity())
                _ui.value.cloudAuth.uid?.let { uid -> cloudRepo.upsertFlightLog(uid, patched) }
            }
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

    private fun createFlightRecord(
        plan: FlightPlan,
        actualWallSec: Int,
        status: String,
        initialScore: Int? = null
    ): FlightLogRecord {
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
            focusScore = initialScore,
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
            _ui.value.cloudAuth.uid?.let { uid -> cloudRepo.upsertFlightLog(uid, record) }
            _ui.update { it.copy(selectedTicketDetail = null) }
            showToast(if (_ui.value.lang == AppLang.EN) "Updated" else "已更新")
        }
    }

    fun deleteFlightRecord(id: String) {
        viewModelScope.launch {
            localDb.flightLogDao().deleteById(id)
            _ui.value.cloudAuth.uid?.let { uid -> cloudRepo.deleteFlightLog(uid, id) }
            _ui.update { it.copy(selectedTicketDetail = null) }
            showToast(if (_ui.value.lang == AppLang.EN) "Deleted" else "已刪除")
        }
    }

    // =========================================================================
    // Tags, Profile, Appearance, Theme & Backup Actions
    // =========================================================================

    fun addFocusTag(name: String, color: String, icon: String) {
        val clean = name.trim().take(24)
        if (clean.isEmpty()) return
        val existing = _ui.value.account.tags
        if (existing.any { it.name.equals(clean, ignoreCase = true) }) {
            showToast(Strings.t(_ui.value.lang, "tags.errDup"))
            return
        }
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
            showToast(if (_ui.value.lang == AppLang.EN) "Tag added" else "已新增標籤")
        }
    }

    fun deleteFocusTag(tagId: String) {
        if (_ui.value.account.tags.size <= 1) return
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
        defaultSeat: String = _ui.value.account.defaultSeat,
        language: AppLang,
        autoAudio: Boolean,
        chimeEnabled: Boolean
    ) {
        val db = _ui.value.db
        val cleanBase = homeBase.trim().uppercase().take(3)
        val validBase = if (db == null || cleanBase in db.airportByIata) cleanBase else _ui.value.account.homeBase
        val cabin = when (defaultSeat) {
            "01A" -> "FIRST CLASS"
            "04K" -> "BUSINESS"
            else -> "ECONOMY"
        }

        viewModelScope.launch {
            val updated = profileStore.updateAccount { acc ->
                acc.copy(
                    displayName = displayName.trim().ifBlank { "專注機長" }.take(40),
                    passengerName = passengerName.trim().uppercase().ifBlank { "PILOT/FOCUS" }.take(40),
                    homeBase = validBase,
                    currentAirport = if (!acc.locationLocked) validBase else acc.currentAirport,
                    defaultSeat = defaultSeat,
                    defaultCabin = cabin,
                    language = language.code,
                    autoCabinAudio = autoAudio,
                    chimeEnabled = chimeEnabled
                )
            }
            syncAccountIfSignedIn(updated)
            showToast(Strings.t(language, "settings.saved"))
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

    fun setAppearanceMode(modeId: String) {
        viewModelScope.launch {
            profileStore.updateAccount { it.copy(appearanceMode = modeId) }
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
            showToast(if (_ui.value.lang == AppLang.EN) "Location reset" else "已重設位置")
        }
    }

    fun clearLocalLogbook() {
        viewModelScope.launch {
            localDb.flightLogDao().clearAll()
            showToast(if (_ui.value.lang == AppLang.EN) "Logbook cleared" else "已清空日誌")
        }
    }

    fun factoryResetLocalData() {
        viewModelScope.launch {
            localDb.flightLogDao().clearAll()
            val fresh = PilotAccount(language = _ui.value.account.language)
            profileStore.saveAccount(fresh)
            val db = _ui.value.db
            val tpe = db?.airportByIata?.get("TPE")
            val nrt = db?.airportByIata?.get("NRT")
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        origin = tpe ?: it.dispatch.origin,
                        dest = nrt ?: it.dispatch.dest,
                        selectedSeat = fresh.defaultSeat,
                        selectedTagId = fresh.tags.first().id,
                        focusGoal = ""
                    )
                )
            }
            refreshFeaturedDestinations()
            recomputeDispatchRoute()
            showToast(if (_ui.value.lang == AppLang.EN) "All local data reset" else "已重設全部資料")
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
                        if (_ui.value.lang == AppLang.EN) "Merged $added flights"
                        else "已合併 $added 筆紀錄"
                    )
                    if (_ui.value.cloudAuth.isSignedIn) syncCloudNow()
                    return@launch
                }
                showToast(
                    if (_ui.value.lang == AppLang.EN) "Restored ${records.size} flights"
                    else "已還原 ${records.size} 筆紀錄"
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
                        if (_ui.value.lang == AppLang.EN) "Sign-in unavailable — offline mode active"
                        else "暫時無法登入 Google，維持離線模式"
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
                showToast(Strings.t(_ui.value.lang, "settings.synced"))
            }.onFailure {
                _ui.update { it.copy(cloudAuth = it.cloudAuth.copy(isSyncing = false)) }
                showToast(if (_ui.value.lang == AppLang.EN) "Sync deferred" else "同步稍後重試")
            }
        }
    }

    fun signOutToOfflineMode(context: Context) {
        viewModelScope.launch {
            cloudObserveJob?.cancel()
            cloudObserveJob = null
            GoogleAuthHelper.signOut(context)
            _ui.update { it.copy(cloudAuth = CloudAuthState()) }
            showToast(if (_ui.value.lang == AppLang.EN) "Signed out" else "已登出")
        }
    }

    private suspend fun syncAccountIfSignedIn(account: PilotAccount) {
        val uid = _ui.value.cloudAuth.uid ?: return
        cloudRepo.upsertUserAccount(uid, account)
    }

    private fun currentZulu(): String =
        DateTimeFormatter.ofPattern("HH:mm'Z'").withZone(ZoneOffset.UTC).format(Instant.now())

    private fun buildPhaseAnnouncement(plan: FlightPlan, phase: FlightPhase, lang: AppLang): String {
        return if (lang == AppLang.EN) {
            when (phase) {
                FlightPhase.TAXI_OUT -> "Taxiing to runway at ${plan.origin.iata}."
                FlightPhase.TAKEOFF -> "Cleared for takeoff. Climbing to FL${plan.aircraft.cruiseAltFt / 100}."
                FlightPhase.CRUISE -> "Cruising on ${plan.corridor.code}."
                FlightPhase.DESCENT -> "Descending toward ${plan.dest.iata}."
                FlightPhase.TAXI_IN -> "Touchdown at ${plan.dest.iata}."
                FlightPhase.ARRIVED -> "Arrived at ${plan.dest.city}."
                else -> phase.en
            }
        } else {
            when (phase) {
                FlightPhase.TAXI_OUT -> "正滑行前往 ${plan.origin.iata} 跑道。"
                FlightPhase.TAKEOFF -> "起飛爬升至 FL${plan.aircraft.cruiseAltFt / 100}。"
                FlightPhase.CRUISE -> "抵達巡航高度，切入 ${plan.corridor.code}。"
                FlightPhase.DESCENT -> "開始下降，準備進場 ${plan.dest.iata}。"
                FlightPhase.TAXI_IN -> "已降落 ${plan.dest.iata}，滑行進停機坪。"
                FlightPhase.ARRIVED -> "抵達 ${plan.dest.displayCity(lang)}。"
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
