package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.timer.*
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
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
    val pendingFocusScore: Int = 85,
    val executionState: FlightExecutionState = if (inTransit) FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS else FlightExecutionState.FLYING,
    val groundStopAirportIata: String = "",
    val groundStopIsTechStop: Boolean = false,
    val boardingNotificationPosted: Boolean = false
) {
    val activePlan: FlightPlan get() = plans[currentLegIndex.coerceIn(0, plans.lastIndex)]
    val nextLegPlan: FlightPlan? get() = plans.getOrNull(currentLegIndex + 1)
    val groundStopRemainingSec: Int get() = transitRemainingSec
    val groundStopTotalSec: Int get() = transitTotalSec
    val isInGroundStop: Boolean get() = executionState != FlightExecutionState.FLYING
    val transitProgress: Float
        get() = if (transitTotalSec > 0) ((transitTotalSec - transitRemainingSec).toFloat() / transitTotalSec).coerceIn(0f, 1f) else 0f
}

data class DispatchUiState(
    val operationMode: OperationMode = OperationMode.COMMERCIAL,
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
    val privateFleet: List<Aircraft> = emptyList(),
    val privateAircraftPinned: Boolean = false,
    val militaryFleet: List<Aircraft> = emptyList(),
    val militaryAircraftPinned: Boolean = false,
    val activeMissionType: String = "",
    val preferAar: Boolean = false,
    val selectedAircraftCode: String? = null,
    val corridors: List<AirwayCorridor> = emptyList(),
    val selectedCorridorId: String? = null,
    val selectedSeat: String = "31F",
    val selectedTagId: String = "focus",
    val focusGoal: String = "",
    val showBoardingPassSheet: Boolean = false,
    val boardingPassPlans: List<FlightPlan> = emptyList(),
    val boardingPassLegIdx: Int = 0
)

data class FocusFlightUiState(
    val isLoadingDb: Boolean = true,
    val isCoreReady: Boolean = false,
    val isMapReady: Boolean = false,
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
    val hasPromptedNotificationPermission: Boolean = false,
    val hasCompletedOnboarding: Boolean = true,
    val isOnboardingAuthBusy: Boolean = false,
    val toastMessage: String? = null
) {
    val lang: AppLang get() = AppLang.fromCode(account.language)
    val isFlying: Boolean get() = activeFlight != null
    val shouldShowOnboarding: Boolean get() = !isLoadingDb && !hasCompletedOnboarding && !isFlying
}

class FocusFlightViewModel(
    private val appContext: Context,
    private val aviationRepo: AviationRepository,
    private val localDb: FocusFlightDatabase,
    private val profileStore: ProfilePreferencesStore,
    private val cloudRepo: CloudSyncRepository,
    private val audioEngine: CabinAudioEngine,
    private val activeFlightStore: ActiveFlightSnapshotStore = ActiveFlightSnapshotStore(appContext),
    private val serviceController: FlightTimerServiceController = AndroidFlightTimerServiceController(appContext),
    private val flightClock: FlightClock = SystemFlightClock(appContext),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val durationDebounceMs: Long = 80L
) : ViewModel() {

    private val _ui = MutableStateFlow(FocusFlightUiState())
    val ui: StateFlow<FocusFlightUiState> = _ui.asStateFlow()

    private var flightTickerJob: Job? = null
    private var cloudObserveJob: Job? = null
    private var featuredDestsJob: Job? = null
    private var dispatchRouteJob: Job? = null
    private val featuredDestsGen = AtomicLong(0L)
    private val dispatchRouteGen = AtomicLong(0L)
    private var lastAnnouncedPhase: FlightPhase? = null
    private var lastAnnouncedWaypoint: String? = null

    private val snapshotWriteMutex = Mutex()

    @Volatile
    private var currentSnapshot: ActiveFlightSnapshot? = null

    init {
        FlightTimerCoordinator.isViewModelActive.set(true)

        viewModelScope.launch {
            activeFlightStore.notificationPromptedFlow.collect { prompted ->
                _ui.update { it.copy(hasPromptedNotificationPermission = prompted) }
            }
        }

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
            // Tier 1: Critical dispatch-essential data loaded in parallel via streaming parser
            val coreDb = aviationRepo.loadCoreDatabase()
            var acc = profileStore.getAccount()
            val promptedNotif = activeFlightStore.hasPromptedNotificationPermission()
            val savedSnapshot = activeFlightStore.getSnapshot()
            val restoredFlight = savedSnapshot?.let { restoreFlightFromSnapshot(it, acc) }
            if (restoredFlight != null) {
                acc = profileStore.getAccount()
            }

            // Determine onboarding completion status without interrupting upgrading existing users.
            val persistedOnboarding = profileStore.getOnboardingCompletedOrNull()
            val onboardingDone = when (persistedOnboarding) {
                true -> true
                false -> false
                null -> {
                    val existingLogs = localDb.flightLogDao().getAll()
                    val existingAccount = profileStore.hasSavedAccount()
                    val inferredDone = existingLogs.isNotEmpty() || existingAccount || restoredFlight != null
                    profileStore.setOnboardingCompleted(inferredDone)
                    inferredDone
                }
            }

            // Preserve passport homeBase and currentAirport faithfully (never silently overwrite zero-route bases)
            val initialOriginIata = if (acc.locationLocked) acc.currentAirport else acc.homeBase
            val orig = coreDb.airportByIata[initialOriginIata]
                ?: coreDb.airportByIata[acc.homeBase]
                ?: coreDb.airportByIata["TPE"]
                ?: coreDb.airports.first()
            val defaultDestCode = if (orig.iata == "TPE") "NRT" else {
                coreDb.routes[orig.iata]?.keys
                    ?.mapNotNull { coreDb.airportByIata[it] }
                    ?.maxByOrNull { it.hubScore }
                    ?.iata
            }
            val dest = defaultDestCode?.let { coreDb.airportByIata[it] }
            val mapAlreadyReady = aviationRepo.isMapReady

            val initialDispatch = withContext(computeDispatcher) {
                val privateFleet = AviationEngine.getPrivateFleet(coreDb)
                val militaryFleet = AviationEngine.getMilitaryFleet(coreDb)
                val seed = _ui.value.dispatch.copy(
                    origin = orig,
                    dest = dest,
                    privateFleet = privateFleet,
                    militaryFleet = militaryFleet,
                    selectedSeat = acc.defaultSeat,
                    selectedTagId = acc.tags.firstOrNull()?.id ?: "focus"
                )
                val featured = computeFeaturedDestinations(
                    db = coreDb,
                    orig = orig,
                    mode = seed.operationMode,
                    durationTargetMin = seed.durationTargetMin,
                    selectedAircraftCode = seed.selectedAircraftCode,
                    privateFleet = privateFleet,
                    militaryFleet = militaryFleet
                )
                val routed = if (dest != null) {
                    applyComputedDispatchRoute(seed, computeDispatchRoute(coreDb, seed))
                } else {
                    seed
                }
                routed.copy(featuredDests = featured)
            }

            _ui.update {
                it.copy(
                    isLoadingDb = false,
                    isCoreReady = true,
                    isMapReady = mapAlreadyReady,
                    db = coreDb,
                    account = acc,
                    activeFlight = restoredFlight ?: it.activeFlight,
                    hasPromptedNotificationPermission = promptedNotif,
                    hasCompletedOnboarding = onboardingDone,
                    dispatch = initialDispatch
                )
            }
            if (restoredFlight != null &&
                restoredFlight.arrivalRecordPending == null &&
                restoredFlight.executionState != FlightExecutionState.READY_FOR_BOARDING_IDLE
            ) {
                startFlightTicker()
            }

            // Tier 2: Deferred background map coastlines, navaids & published airways
            if (!mapAlreadyReady) {
                launch {
                    val fullDb = aviationRepo.loadDeferredMapData(coreDb)
                    applyDeferredMapData(fullDb)
                }
            }
        }

        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
            if (currentUser != null && !currentUser.isAnonymous) {
                onAuthenticatedSession(currentUser.uid, currentUser.email, currentUser.displayName, triggerSync = true)
            }
        }
    }

    private suspend fun applyDeferredMapData(fullDb: AviationDatabase) {
        val snapshotDispatch = _ui.value.dispatch
        val snapshotLeg = snapshotDispatch.let { d ->
            d.itineraries.getOrNull(d.selectedItineraryIndex)?.legs?.getOrNull(d.selectedLegIndex)
        }
        val snapshotCruiseKmh = snapshotDispatch.selectedAircraftCode
            ?.let { fullDb.aircraftByCode[it]?.cruiseKmh }
            ?: 820
        val precomputedCorridors = snapshotLeg?.let { leg ->
            if (snapshotDispatch.operationMode == OperationMode.AIR_FORCE && snapshotDispatch.activeMissionType.isNotBlank()) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    AviationEngine.planCorridors(
                        fullDb, leg.origin, leg.dest,
                        cruiseKmh = snapshotCruiseKmh,
                        operationMode = snapshotDispatch.operationMode
                    )
                }
            }
        }
        _ui.update { st ->
            val d = st.dispatch
            val leg = d.itineraries.getOrNull(d.selectedItineraryIndex)?.legs?.getOrNull(d.selectedLegIndex)
            if (leg != null) {
                if (d.operationMode == OperationMode.AIR_FORCE) {
                    if (d.activeMissionType.isNotBlank() && d.origin != null) {
                        st.copy(
                            db = fullDb,
                            isMapReady = true,
                            dispatch = d.copy(militaryFleet = AviationEngine.getMilitaryFleet(fullDb))
                        )
                    } else {
                        val activeAc = d.selectedAircraftCode?.let { fullDb.aircraftByCode[it] }
                            ?: d.militaryFleet.firstOrNull()
                        if (d.origin != null && d.dest != null && activeAc != null) {
                            val updatedItin = AviationEngine.planMilitaryItinerary(
                                fullDb, d.origin, d.dest, activeAc,
                                preferAar = d.preferAar,
                                preferredCorridorId = d.selectedCorridorId
                            )
                            if (updatedItin != null) {
                                val activeLegIdx = d.selectedLegIndex.coerceIn(0, updatedItin.legs.lastIndex)
                                val activeLeg = updatedItin.legs[activeLegIdx]
                                val upgradedCorridors = AviationEngine.planCorridors(
                                    fullDb, activeLeg.origin, activeLeg.dest,
                                    cruiseKmh = activeAc.cruiseKmh,
                                    operationMode = OperationMode.AIR_FORCE
                                )
                                val corrId = activeLeg.selectedCorridorId?.takeIf { id -> upgradedCorridors.any { it.id == id } }
                                    ?: upgradedCorridors.firstOrNull()?.id
                                st.copy(
                                    db = fullDb,
                                    isMapReady = true,
                                    dispatch = d.copy(
                                        itineraries = listOf(updatedItin),
                                        selectedLegIndex = activeLegIdx,
                                        corridors = upgradedCorridors,
                                        selectedCorridorId = corrId,
                                        militaryFleet = AviationEngine.getMilitaryFleet(fullDb)
                                    )
                                )
                            } else {
                                st.copy(db = fullDb, isMapReady = true)
                            }
                        } else {
                            st.copy(db = fullDb, isMapReady = true)
                        }
                    }
                } else if (d.operationMode == OperationMode.CHARTER_PRIVATE) {
                    val activeAc = d.selectedAircraftCode?.let { fullDb.aircraftByCode[it] }
                        ?: d.privateFleet.firstOrNull()
                    if (d.origin != null && d.dest != null && activeAc != null) {
                        val updatedItin = AviationEngine.planPrivateCharterItinerary(
                            fullDb, d.origin, d.dest, activeAc,
                            preferredCorridorId = d.selectedCorridorId
                        )
                        if (updatedItin != null) {
                            val activeLegIdx = d.selectedLegIndex.coerceIn(0, updatedItin.legs.lastIndex)
                            val activeLeg = updatedItin.legs[activeLegIdx]
                            val upgradedCorridors = AviationEngine.planCorridors(
                                fullDb, activeLeg.origin, activeLeg.dest,
                                cruiseKmh = activeAc.cruiseKmh,
                                operationMode = OperationMode.CHARTER_PRIVATE
                            )
                            val corrId = activeLeg.selectedCorridorId?.takeIf { id -> upgradedCorridors.any { it.id == id } }
                                ?: upgradedCorridors.firstOrNull()?.id
                            st.copy(
                                db = fullDb,
                                isMapReady = true,
                                dispatch = d.copy(
                                    itineraries = listOf(updatedItin),
                                    selectedLegIndex = activeLegIdx,
                                    corridors = upgradedCorridors,
                                    selectedCorridorId = corrId,
                                    privateFleet = AviationEngine.getPrivateFleet(fullDb)
                                )
                            )
                        } else {
                            st.copy(db = fullDb, isMapReady = true)
                        }
                    } else {
                        st.copy(db = fullDb, isMapReady = true)
                    }
                } else {
                    val activeCruiseKmh = d.selectedAircraftCode
                        ?.let { fullDb.aircraftByCode[it]?.cruiseKmh }
                        ?: 820
                    val upgradedCorridors = if (
                        precomputedCorridors != null &&
                        leg.origin.iata == snapshotLeg.origin.iata &&
                        leg.dest.iata == snapshotLeg.dest.iata &&
                        activeCruiseKmh == snapshotCruiseKmh
                    ) {
                        precomputedCorridors
                    } else {
                        AviationEngine.planCorridors(
                            fullDb, leg.origin, leg.dest,
                            cruiseKmh = activeCruiseKmh,
                            operationMode = OperationMode.COMMERCIAL
                        )
                    }
                    val chosenCorrId = leg.selectedCorridorId?.takeIf { id ->
                        upgradedCorridors.any { it.id == id }
                    } ?: upgradedCorridors.firstOrNull()?.id
                    val chosenCorr = upgradedCorridors.firstOrNull { it.id == chosenCorrId }
                    val carrierCode = d.selectedCarrierCode ?: leg.selectedCarrier
                    val updatedFleet = AviationEngine.getAircraftForCarrierAndRoute(
                        fullDb, carrierCode, leg.origin, leg.dest,
                        routeDistanceKm = chosenCorr?.totalKm?.toDouble()
                    )
                    val nextAc = d.selectedAircraftCode?.takeIf { code -> updatedFleet.any { it.code == code } }
                        ?: updatedFleet.firstOrNull()?.code
                    st.copy(
                        db = fullDb,
                        isMapReady = true,
                        dispatch = d.copy(
                            availableAircraft = updatedFleet,
                            selectedAircraftCode = nextAc,
                            corridors = upgradedCorridors,
                            selectedCorridorId = chosenCorrId
                        )
                    )
                }
            } else {
                st.copy(db = fullDb, isMapReady = true)
            }
        }
    }

    fun markNotificationPermissionPrompted() {
        _ui.update { it.copy(hasPromptedNotificationPermission = true) }
        viewModelScope.launch {
            activeFlightStore.markNotificationPermissionPrompted()
        }
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        FlightTimerCoordinator.isAppInForeground.set(inForeground)
        if (inForeground) {
            serviceController.cancelArrivalNotification()
            serviceController.cancelBoardingReadyNotification()
            if (currentSnapshot != null) {
                viewModelScope.launch {
                    reconcileFromExternalChanges()
                    processFlightTick()
                }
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

    fun setOperationMode(mode: OperationMode) {
        if (!isOperationModeUnlocked(mode)) return
        val st = _ui.value
        val db = st.db ?: return
        if (st.dispatch.operationMode == mode) return
        val orig = st.dispatch.origin
        val privateFleet = st.dispatch.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
        val militaryFleet = st.dispatch.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
        val nextDest = when {
            mode == OperationMode.CHARTER_PRIVATE && orig != null &&
                (st.dispatch.dest == null || st.dispatch.dest.iata == orig.iata) -> {
                val starterAc = privateFleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, orig) }
                starterAc?.let {
                    AviationEngine.featuredDestinationsPrivate(db, orig.iata, it, st.dispatch.durationTargetMin, limit = 1)
                        .firstOrNull()?.dest
                }
            }
            mode == OperationMode.AIR_FORCE && orig != null &&
                (st.dispatch.dest == null || st.dispatch.dest.iata == orig.iata) -> {
                val starterAc = AviationEngine.recommendMilitaryAircraft(db, orig, orig)
                    ?: militaryFleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, orig) }
                starterAc?.let {
                    AviationEngine.featuredDestinationsMilitary(db, orig.iata, it, st.dispatch.durationTargetMin, limit = 6)
                        .firstOrNull { f -> !f.isMilitaryMission }?.dest
                }
            }
            mode == OperationMode.COMMERCIAL && orig != null && st.dispatch.dest?.iata == orig.iata -> {
                db.routes[orig.iata]?.keys
                    ?.mapNotNull { db.airportByIata[it] }
                    ?.maxByOrNull { it.hubScore }
            }
            else -> st.dispatch.dest
        }
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    operationMode = mode,
                    dest = nextDest,
                    privateFleet = privateFleet,
                    privateAircraftPinned = false,
                    militaryFleet = militaryFleet,
                    militaryAircraftPinned = false,
                    activeMissionType = "",
                    preferAar = false
                )
            )
        }
        recomputeDispatchRoute()
        refreshFeaturedDestinations()
    }

    fun setPreferAar(preferAar: Boolean) {
        val d = _ui.value.dispatch
        if (d.operationMode != OperationMode.AIR_FORCE) return
        if (d.preferAar == preferAar) return
        _ui.update { it.copy(dispatch = it.dispatch.copy(preferAar = preferAar)) }
        recomputeDispatchRoute()
    }

    fun selectMilitaryMission(missionType: String) {
        val st = _ui.value
        val orig = st.dispatch.origin ?: return
        if (st.dispatch.operationMode != OperationMode.AIR_FORCE) return
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    dest = orig,
                    activeMissionType = missionType
                )
            )
        }
        recomputeDispatchRoute()
    }

    fun setOrigin(airport: Airport, forceUnlockMetro: Boolean = false) {
        val st = _ui.value
        val acc = st.account
        // Respect web location-lock rule: when locked, only metro-sibling transfer is allowed
        if (acc.locationLocked && !forceUnlockMetro) {
            val siblings = st.db?.let { AviationEngine.getMetroSiblings(it, acc.currentAirport) } ?: emptyList()
            val isMetro = airport.iata == acc.currentAirport || siblings.any { it.iata == airport.iata }
            if (!isMetro) return
        }
        val activeMission = st.dispatch.activeMissionType
        val nextDest = if (st.dispatch.operationMode == OperationMode.AIR_FORCE && activeMission.isNotBlank()) {
            airport
        } else if (st.dispatch.dest?.iata == airport.iata) {
            if (st.dispatch.operationMode == OperationMode.CHARTER_PRIVATE && st.db != null) {
                val fleet = st.dispatch.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(st.db) }
                val compatible = fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, airport) }
                compatible?.let {
                    AviationEngine.featuredDestinationsPrivate(st.db, airport.iata, it, st.dispatch.durationTargetMin, limit = 1)
                        .firstOrNull()?.dest
                } ?: st.dispatch.dest
            } else if (st.dispatch.operationMode == OperationMode.AIR_FORCE && st.db != null) {
                val fleet = st.dispatch.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(st.db) }
                val compatible = fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, airport) }
                compatible?.let {
                    AviationEngine.featuredDestinationsMilitary(st.db, airport.iata, it, st.dispatch.durationTargetMin, limit = 6)
                        .firstOrNull { f -> !f.isMilitaryMission }?.dest
                } ?: st.dispatch.dest
            } else {
                st.db?.routes?.get(airport.iata)?.keys
                    ?.mapNotNull { st.db.airportByIata[it] }
                    ?.maxByOrNull { it.hubScore }
                    ?: st.dispatch.dest
            }
        } else st.dispatch.dest

        _ui.update { it.copy(dispatch = it.dispatch.copy(origin = airport, dest = nextDest)) }
        if (acc.locationLocked) {
            viewModelScope.launch {
                val updated = profileStore.updateAccount { it.copy(currentAirport = airport.iata) }
                syncAccountIfSignedIn(updated)
            }
        }
        recomputeDispatchRoute()
        refreshFeaturedDestinations()
    }

    fun setDestination(airport: Airport, switchOrigin: Airport? = null) {
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    origin = switchOrigin ?: it.dispatch.origin,
                    dest = airport,
                    activeMissionType = ""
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

    fun switchDepartureToNearestHub() {
        val st = _ui.value
        val db = st.db ?: return
        val orig = st.dispatch.origin ?: return
        val nearest = AviationEngine.findNearestCommercialHub(db, orig)?.airport ?: return
        val nextDest = db.routes[nearest.iata]?.keys
            ?.mapNotNull { db.airportByIata[it] }
            ?.maxByOrNull { it.hubScore }
            ?: st.dispatch.dest?.takeIf { it.iata != nearest.iata }
        // Decoupled from account.homeBase: never silently overwrite passport homeBase
        _ui.update { it.copy(dispatch = it.dispatch.copy(origin = nearest, dest = nextDest)) }
        refreshFeaturedDestinations()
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
        refreshFeaturedDestinations(debounceMs = durationDebounceMs)
        if (_ui.value.dispatch.operationMode == OperationMode.AIR_FORCE &&
            _ui.value.dispatch.activeMissionType.isNotBlank()
        ) {
            recomputeDispatchRoute(debounceMs = durationDebounceMs)
        }
    }

    private fun refreshFeaturedDestinations(debounceMs: Long = 0L) {
        val gen = featuredDestsGen.incrementAndGet()
        featuredDestsJob?.cancel()
        featuredDestsJob = viewModelScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            if (featuredDestsGen.get() != gen) return@launch
            val st = _ui.value
            val db = st.db ?: return@launch
            val d = st.dispatch
            val orig = d.origin ?: return@launch
            val mode = d.operationMode
            val durationMin = d.durationTargetMin
            val selectedAcCode = d.selectedAircraftCode
            val privateFleetSnapshot = d.privateFleet
            val militaryFleetSnapshot = d.militaryFleet

            val featured = withContext(computeDispatcher) {
                computeFeaturedDestinations(
                    db = db,
                    orig = orig,
                    mode = mode,
                    durationTargetMin = durationMin,
                    selectedAircraftCode = selectedAcCode,
                    privateFleet = privateFleetSnapshot,
                    militaryFleet = militaryFleetSnapshot
                )
            }

            if (featuredDestsGen.get() != gen) return@launch
            _ui.update { cur ->
                val cd = cur.dispatch
                if (featuredDestsGen.get() != gen ||
                    cd.origin?.iata != orig.iata ||
                    cd.operationMode != mode ||
                    cd.durationTargetMin != durationMin
                ) {
                    cur
                } else {
                    cur.copy(dispatch = cd.copy(featuredDests = featured))
                }
            }
        }
    }

    private fun computeFeaturedDestinations(
        db: AviationDatabase,
        orig: Airport,
        mode: OperationMode,
        durationTargetMin: Int,
        selectedAircraftCode: String?,
        privateFleet: List<Aircraft>,
        militaryFleet: List<Aircraft>
    ): List<FeaturedDest> = when (mode) {
        OperationMode.CHARTER_PRIVATE -> {
            val fleet = privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
            val activeAc = selectedAircraftCode
                ?.let { code -> fleet.firstOrNull { it.code == code } }
                ?.takeIf { AviationEngine.isAircraftRunwayCompatible(it, orig) }
                ?: fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, orig) }
            if (activeAc != null) {
                AviationEngine.featuredDestinationsPrivate(db, orig.iata, activeAc, durationTargetMin, limit = 12)
            } else emptyList()
        }
        OperationMode.AIR_FORCE -> {
            val fleet = militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
            val activeAc = selectedAircraftCode
                ?.let { code -> fleet.firstOrNull { it.code == code } }
                ?.takeIf { AviationEngine.isAircraftRunwayCompatible(it, orig) }
                ?: AviationEngine.recommendMilitaryAircraft(db, orig, orig)
                ?: fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, orig) }
            if (activeAc != null) {
                AviationEngine.featuredDestinationsMilitary(db, orig.iata, activeAc, durationTargetMin, limit = 12)
            } else emptyList()
        }
        OperationMode.COMMERCIAL -> {
            AviationEngine.featuredDestinations(db, orig.iata, durationTargetMin, limit = 12)
        }
    }

    private data class ComputedDispatchRoute(
        val destOverride: Airport? = null,
        val itineraries: List<Itinerary> = emptyList(),
        val selectedItineraryIndex: Int = 0,
        val selectedLegIndex: Int = 0,
        val selectedCarrierCode: String? = null,
        val schedules: List<ScheduleSlot> = emptyList(),
        val selectedScheduleIndex: Int = 0,
        val availableAircraft: List<Aircraft> = emptyList(),
        val privateFleet: List<Aircraft>? = null,
        val privateAircraftPinned: Boolean? = null,
        val militaryFleet: List<Aircraft>? = null,
        val militaryAircraftPinned: Boolean? = null,
        val selectedAircraftCode: String? = null,
        val corridors: List<AirwayCorridor> = emptyList(),
        val selectedCorridorId: String? = null
    )

    private fun applyComputedDispatchRoute(
        current: DispatchUiState,
        computed: ComputedDispatchRoute
    ): DispatchUiState = current.copy(
        dest = computed.destOverride ?: current.dest,
        itineraries = computed.itineraries,
        selectedItineraryIndex = computed.selectedItineraryIndex,
        selectedLegIndex = computed.selectedLegIndex,
        selectedCarrierCode = computed.selectedCarrierCode,
        schedules = computed.schedules,
        selectedScheduleIndex = computed.selectedScheduleIndex,
        availableAircraft = computed.availableAircraft,
        privateFleet = computed.privateFleet ?: current.privateFleet,
        privateAircraftPinned = computed.privateAircraftPinned ?: current.privateAircraftPinned,
        militaryFleet = computed.militaryFleet ?: current.militaryFleet,
        militaryAircraftPinned = computed.militaryAircraftPinned ?: current.militaryAircraftPinned,
        selectedAircraftCode = computed.selectedAircraftCode,
        corridors = computed.corridors,
        selectedCorridorId = computed.selectedCorridorId
    )

    private fun computeDispatchRoute(
        db: AviationDatabase,
        d: DispatchUiState
    ): ComputedDispatchRoute {
        val orig = d.origin ?: return ComputedDispatchRoute()
        val dest = d.dest ?: return ComputedDispatchRoute()

        if (d.operationMode == OperationMode.AIR_FORCE) {
            val militaryFleet = d.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
            val pinnedCode = if (d.militaryAircraftPinned) d.selectedAircraftCode else null
            val missionType = d.activeMissionType
            if (missionType.isNotBlank()) {
                val chosenAc = AviationEngine.recommendMilitaryAircraft(db, orig, orig, preferredCode = pinnedCode)
                val keptPinned = d.militaryAircraftPinned && chosenAc?.code == pinnedCode
                if (chosenAc == null) {
                    return ComputedDispatchRoute(
                        selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                        availableAircraft = militaryFleet,
                        militaryFleet = militaryFleet,
                        militaryAircraftPinned = false
                    )
                }
                val missionCorr = AviationEngine.buildMilitaryMissionCorridor(
                    origin = orig,
                    missionType = missionType,
                    targetMinutes = d.durationTargetMin,
                    aircraft = chosenAc
                )
                val itin = AviationEngine.planMilitaryMissionItinerary(
                    origin = orig,
                    aircraft = chosenAc,
                    missionType = missionType,
                    targetMinutes = d.durationTargetMin,
                    preferAar = d.preferAar
                )
                val schedules = itin.legs.firstOrNull()?.selectedSchedule?.let { listOf(it) } ?: emptyList()
                return ComputedDispatchRoute(
                    destOverride = orig,
                    itineraries = listOf(itin),
                    selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                    schedules = schedules,
                    availableAircraft = militaryFleet,
                    militaryFleet = militaryFleet,
                    militaryAircraftPinned = keptPinned,
                    selectedAircraftCode = chosenAc.code,
                    corridors = listOf(missionCorr),
                    selectedCorridorId = missionCorr.id
                )
            }

            val chosenAc = AviationEngine.recommendMilitaryAircraft(db, orig, dest, preferredCode = pinnedCode)
            val keptPinned = d.militaryAircraftPinned && chosenAc?.code == pinnedCode
            if (chosenAc == null) {
                return ComputedDispatchRoute(
                    selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                    availableAircraft = militaryFleet,
                    militaryFleet = militaryFleet,
                    militaryAircraftPinned = false
                )
            }
            val itin = AviationEngine.planMilitaryItinerary(
                db = db,
                origin = orig,
                dest = dest,
                aircraft = chosenAc,
                preferAar = d.preferAar
            )
            val firstLeg = itin?.legs?.firstOrNull()
            val corridors = if (firstLeg != null) {
                AviationEngine.planCorridors(
                    db, firstLeg.origin, firstLeg.dest,
                    cruiseKmh = chosenAc.cruiseKmh,
                    operationMode = OperationMode.AIR_FORCE
                )
            } else emptyList()
            val corrId = firstLeg?.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
                ?: corridors.firstOrNull()?.id
            val schedules = firstLeg?.selectedSchedule?.let { listOf(it) } ?: emptyList()
            return ComputedDispatchRoute(
                itineraries = listOfNotNull(itin),
                selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                schedules = schedules,
                availableAircraft = militaryFleet,
                militaryFleet = militaryFleet,
                militaryAircraftPinned = keptPinned,
                selectedAircraftCode = chosenAc.code,
                corridors = corridors,
                selectedCorridorId = corrId
            )
        }

        if (d.operationMode == OperationMode.CHARTER_PRIVATE) {
            val privateFleet = d.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
            val pinnedCode = if (d.privateAircraftPinned) d.selectedAircraftCode else null
            val chosenAc = AviationEngine.recommendPrivateAircraft(db, orig, dest, preferredCode = pinnedCode)
            val keptPinned = d.privateAircraftPinned && chosenAc?.code == pinnedCode
            if (chosenAc == null) {
                return ComputedDispatchRoute(
                    selectedCarrierCode = AviationEngine.PRIVATE_CHARTER_IATA,
                    availableAircraft = privateFleet,
                    privateFleet = privateFleet,
                    privateAircraftPinned = false
                )
            }
            val itin = AviationEngine.planPrivateCharterItinerary(db, orig, dest, chosenAc)
            val firstLeg = itin?.legs?.firstOrNull()
            val corridors = if (firstLeg != null) {
                AviationEngine.planCorridors(db, firstLeg.origin, firstLeg.dest, cruiseKmh = chosenAc.cruiseKmh)
            } else emptyList()
            val corrId = firstLeg?.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
                ?: corridors.firstOrNull()?.id
            val schedules = firstLeg?.selectedSchedule?.let { listOf(it) } ?: emptyList()
            return ComputedDispatchRoute(
                itineraries = listOfNotNull(itin),
                selectedCarrierCode = AviationEngine.PRIVATE_CHARTER_IATA,
                schedules = schedules,
                availableAircraft = privateFleet,
                privateFleet = privateFleet,
                privateAircraftPinned = keptPinned,
                selectedAircraftCode = chosenAc.code,
                corridors = corridors,
                selectedCorridorId = corrId
            )
        }

        val itins = AviationEngine.findItineraries(db, orig.iata, dest.iata)
        val chosenItin = itins.firstOrNull()
        val leg = chosenItin?.legs?.firstOrNull()
        if (chosenItin == null || leg == null) {
            return ComputedDispatchRoute()
        }

        val carrierCode = leg.selectedCarrier
        val savedCruiseKmh = leg.selectedAircraftCode?.let { db.aircraftByCode[it]?.cruiseKmh } ?: 820
        val initialCorridors = AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = savedCruiseKmh)
        val initialCorrId = leg.selectedCorridorId?.takeIf { id -> initialCorridors.any { it.id == id } }
            ?: initialCorridors.firstOrNull()?.id
        val initialCorr = initialCorridors.firstOrNull { it.id == initialCorrId }

        val schedules = AviationEngine.getSchedulesForRoute(db, carrierCode, leg.origin, leg.dest, leg.blockMin)
        val savedSchedIdx = leg.selectedSchedule?.let { saved ->
            schedules.indexOfFirst { it.flightNumber == saved.flightNumber && it.dep == saved.dep }
        }?.takeIf { it >= 0 } ?: 0
        val chosenSched = schedules.getOrNull(savedSchedIdx)
        val fleet = AviationEngine.getAircraftForCarrierAndRoute(
            db, carrierCode, leg.origin, leg.dest,
            routeDistanceKm = initialCorr?.totalKm?.toDouble()
        )
        val defaultAc = leg.selectedAircraftCode?.takeIf { code -> fleet.any { it.code == code } }
            ?: chosenSched?.aircraftCode?.takeIf { code -> fleet.any { it.code == code } }
            ?: fleet.firstOrNull()?.code
        val resolvedCruiseKmh = defaultAc?.let { code -> fleet.firstOrNull { it.code == code }?.cruiseKmh } ?: 820
        val corridors = if (resolvedCruiseKmh != savedCruiseKmh) {
            AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = resolvedCruiseKmh)
        } else initialCorridors
        val chosenCorrId = initialCorrId?.takeIf { id -> corridors.any { it.id == id } }
            ?: corridors.firstOrNull()?.id

        return ComputedDispatchRoute(
            itineraries = itins,
            selectedItineraryIndex = 0,
            selectedLegIndex = 0,
            selectedCarrierCode = carrierCode,
            schedules = schedules,
            selectedScheduleIndex = savedSchedIdx,
            availableAircraft = fleet,
            selectedAircraftCode = defaultAc,
            corridors = corridors,
            selectedCorridorId = chosenCorrId
        )
    }

    private fun recomputeDispatchRoute(debounceMs: Long = 0L) {
        val gen = dispatchRouteGen.incrementAndGet()
        dispatchRouteJob?.cancel()
        dispatchRouteJob = viewModelScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            if (dispatchRouteGen.get() != gen) return@launch
            val st = _ui.value
            val db = st.db ?: return@launch
            val snapshot = st.dispatch
            val orig = snapshot.origin ?: return@launch
            val dest = snapshot.dest ?: return@launch

            val computed = withContext(computeDispatcher) {
                computeDispatchRoute(db, snapshot)
            }

            if (dispatchRouteGen.get() != gen) return@launch
            _ui.update { cur ->
                val cd = cur.dispatch
                val durationMatches = snapshot.activeMissionType.isBlank() ||
                    cd.durationTargetMin == snapshot.durationTargetMin
                if (dispatchRouteGen.get() != gen ||
                    cd.origin?.iata != orig.iata ||
                    cd.dest?.iata != dest.iata ||
                    cd.operationMode != snapshot.operationMode ||
                    cd.activeMissionType != snapshot.activeMissionType ||
                    cd.preferAar != snapshot.preferAar ||
                    !durationMatches
                ) {
                    cur
                } else {
                    cur.copy(dispatch = applyComputedDispatchRoute(cd, computed))
                }
            }
        }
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
        val d = _ui.value.dispatch
        val itin = itins.getOrNull(itinIdx) ?: return
        val leg = itin.legs.getOrNull(legIdx) ?: return

        if (itin.operationMode == OperationMode.AIR_FORCE || d.operationMode == OperationMode.AIR_FORCE) {
            val militaryFleet = d.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
            val acCode = leg.selectedAircraftCode ?: d.selectedAircraftCode
            val aircraft = acCode?.let { db.aircraftByCode[it] } ?: militaryFleet.firstOrNull() ?: return
            val corridors = if (itin.isMilitaryMission) {
                listOf(
                    AviationEngine.buildMilitaryMissionCorridor(
                        origin = leg.origin,
                        missionType = itin.missionType,
                        targetMinutes = d.durationTargetMin,
                        aircraft = aircraft
                    )
                )
            } else {
                AviationEngine.planCorridors(
                    db, leg.origin, leg.dest,
                    cruiseKmh = aircraft.cruiseKmh,
                    operationMode = OperationMode.AIR_FORCE
                )
            }
            val corrId = leg.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
                ?: corridors.firstOrNull()?.id
            val schedules = leg.selectedSchedule?.let { listOf(it) } ?: emptyList()
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = itins,
                        selectedItineraryIndex = itinIdx,
                        selectedLegIndex = legIdx,
                        selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                        schedules = schedules,
                        selectedScheduleIndex = 0,
                        availableAircraft = militaryFleet,
                        militaryFleet = militaryFleet,
                        selectedAircraftCode = aircraft.code,
                        corridors = corridors,
                        selectedCorridorId = corrId
                    )
                )
            }
            return
        }

        if (itin.operationMode == OperationMode.CHARTER_PRIVATE || d.operationMode == OperationMode.CHARTER_PRIVATE) {
            val privateFleet = d.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
            val acCode = leg.selectedAircraftCode ?: d.selectedAircraftCode
            val aircraft = acCode?.let { db.aircraftByCode[it] } ?: privateFleet.firstOrNull() ?: return
            val corridors = AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = aircraft.cruiseKmh)
            val corrId = leg.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
                ?: corridors.firstOrNull()?.id
            val schedules = leg.selectedSchedule?.let { listOf(it) } ?: emptyList()
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = itins,
                        selectedItineraryIndex = itinIdx,
                        selectedLegIndex = legIdx,
                        selectedCarrierCode = AviationEngine.PRIVATE_CHARTER_IATA,
                        schedules = schedules,
                        selectedScheduleIndex = 0,
                        availableAircraft = privateFleet,
                        privateFleet = privateFleet,
                        selectedAircraftCode = aircraft.code,
                        corridors = corridors,
                        selectedCorridorId = corrId
                    )
                )
            }
            return
        }

        val savedCruiseKmh = leg.selectedAircraftCode?.let { db.aircraftByCode[it]?.cruiseKmh } ?: 820
        val initialCorridors = AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = savedCruiseKmh)
        val initialCorrId = leg.selectedCorridorId?.takeIf { id -> initialCorridors.any { it.id == id } }
            ?: initialCorridors.firstOrNull()?.id
        val initialCorr = initialCorridors.firstOrNull { it.id == initialCorrId }

        val schedules = AviationEngine.getSchedulesForRoute(db, carrierCode, leg.origin, leg.dest, leg.blockMin)
        val savedSchedIdx = leg.selectedSchedule?.let { saved ->
            schedules.indexOfFirst { it.flightNumber == saved.flightNumber && it.dep == saved.dep }
        }?.takeIf { it >= 0 } ?: 0
        val chosenSched = schedules.getOrNull(savedSchedIdx)
        val fleet = AviationEngine.getAircraftForCarrierAndRoute(
            db, carrierCode, leg.origin, leg.dest,
            routeDistanceKm = initialCorr?.totalKm?.toDouble()
        )
        val defaultAc = leg.selectedAircraftCode?.takeIf { code -> fleet.any { it.code == code } }
            ?: chosenSched?.aircraftCode?.takeIf { code -> fleet.any { it.code == code } }
            ?: fleet.firstOrNull()?.code
        val resolvedCruiseKmh = defaultAc?.let { code -> fleet.firstOrNull { it.code == code }?.cruiseKmh } ?: 820
        val corridors = if (resolvedCruiseKmh != savedCruiseKmh) {
            AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = resolvedCruiseKmh)
        } else initialCorridors
        val chosenCorrId = initialCorrId?.takeIf { id -> corridors.any { it.id == id } }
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
        val db = _ui.value.db
        val d = _ui.value.dispatch
        val sched = d.schedules.getOrNull(index) ?: return
        val prevAc = d.selectedAircraftCode
        val acCode = sched.aircraftCode.takeIf { code -> d.availableAircraft.any { it.code == code } }
            ?: prevAc
        val updatedItins = d.itineraries.toMutableList()
        val itin = updatedItins.getOrNull(d.selectedItineraryIndex)
        val leg = itin?.legs?.getOrNull(d.selectedLegIndex)
        val updatedCorridors = if (db != null && leg != null && acCode != null && acCode != prevAc) {
            val cruise = db.aircraftByCode[acCode]?.cruiseKmh ?: 820
            AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = cruise)
        } else d.corridors
        val chosenCorrId = d.selectedCorridorId?.takeIf { cid -> updatedCorridors.any { it.id == cid } }
            ?: updatedCorridors.firstOrNull()?.id
        if (itin != null && leg != null && d.selectedLegIndex in itin.legs.indices) {
            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = leg.copy(
                selectedSchedule = sched,
                selectedAircraftCode = acCode,
                selectedCorridorId = chosenCorrId
            )
            updatedItins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        }
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    itineraries = updatedItins,
                    selectedScheduleIndex = index,
                    selectedAircraftCode = acCode,
                    corridors = updatedCorridors,
                    selectedCorridorId = chosenCorrId
                )
            )
        }
    }

    fun selectAircraft(code: String) {
        val db = _ui.value.db
        val d = _ui.value.dispatch
        if (d.operationMode == OperationMode.AIR_FORCE && db != null) {
            val orig = d.origin ?: return
            val ac = db.aircraftByCode[code]?.takeIf { AviationEngine.isMilitaryAircraft(it) } ?: return
            val militaryFleet = d.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
            if (d.activeMissionType.isNotBlank()) {
                if (!AviationEngine.isAircraftRunwayCompatible(ac, orig)) return
                val corr = AviationEngine.buildMilitaryMissionCorridor(orig, d.activeMissionType, d.durationTargetMin, ac)
                val itin = AviationEngine.planMilitaryMissionItinerary(orig, ac, d.activeMissionType, d.durationTargetMin, d.preferAar)
                val schedules = itin.legs.firstOrNull()?.selectedSchedule?.let { listOf(it) } ?: emptyList()
                _ui.update {
                    it.copy(
                        dispatch = it.dispatch.copy(
                            itineraries = listOf(itin),
                            selectedItineraryIndex = 0,
                            selectedLegIndex = 0,
                            selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                            schedules = schedules,
                            selectedScheduleIndex = 0,
                            availableAircraft = militaryFleet,
                            militaryFleet = militaryFleet,
                            militaryAircraftPinned = true,
                            selectedAircraftCode = ac.code,
                            corridors = listOf(corr),
                            selectedCorridorId = corr.id
                        )
                    )
                }
                refreshFeaturedDestinations()
                return
            }
            val dest = d.dest ?: return
            if (!AviationEngine.isAircraftRouteRunwayCompatible(ac, orig, dest)) return
            val itin = AviationEngine.planMilitaryItinerary(db, orig, dest, ac, preferAar = d.preferAar)
            val firstLeg = itin?.legs?.firstOrNull()
            val corridors = if (firstLeg != null) {
                AviationEngine.planCorridors(
                    db, firstLeg.origin, firstLeg.dest,
                    cruiseKmh = ac.cruiseKmh,
                    operationMode = OperationMode.AIR_FORCE
                )
            } else emptyList()
            val corrId = firstLeg?.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
                ?: corridors.firstOrNull()?.id
            val schedules = firstLeg?.selectedSchedule?.let { listOf(it) } ?: emptyList()
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = listOfNotNull(itin),
                        selectedItineraryIndex = 0,
                        selectedLegIndex = 0,
                        selectedCarrierCode = AviationEngine.AIR_FORCE_IATA,
                        schedules = schedules,
                        selectedScheduleIndex = 0,
                        availableAircraft = militaryFleet,
                        militaryFleet = militaryFleet,
                        militaryAircraftPinned = true,
                        selectedAircraftCode = ac.code,
                        corridors = corridors,
                        selectedCorridorId = corrId
                    )
                )
            }
            refreshFeaturedDestinations()
            return
        }
        if (d.operationMode == OperationMode.CHARTER_PRIVATE && db != null) {
            val orig = d.origin ?: return
            val dest = d.dest ?: return
            val ac = db.aircraftByCode[code]?.takeIf { it.operationRole == Aircraft.ROLE_PRIVATE } ?: return
            if (!AviationEngine.isAircraftRouteRunwayCompatible(ac, orig, dest)) return
            val privateFleet = d.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
            val itin = AviationEngine.planPrivateCharterItinerary(db, orig, dest, ac)
            val firstLeg = itin?.legs?.firstOrNull()
            val corridors = if (firstLeg != null) {
                AviationEngine.planCorridors(db, firstLeg.origin, firstLeg.dest, cruiseKmh = ac.cruiseKmh)
            } else emptyList()
            val corrId = firstLeg?.selectedCorridorId?.takeIf { id -> corridors.any { it.id == id } }
                ?: corridors.firstOrNull()?.id
            val schedules = firstLeg?.selectedSchedule?.let { listOf(it) } ?: emptyList()
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = listOfNotNull(itin),
                        selectedItineraryIndex = 0,
                        selectedLegIndex = 0,
                        selectedCarrierCode = AviationEngine.PRIVATE_CHARTER_IATA,
                        schedules = schedules,
                        selectedScheduleIndex = 0,
                        availableAircraft = privateFleet,
                        privateFleet = privateFleet,
                        privateAircraftPinned = true,
                        selectedAircraftCode = ac.code,
                        corridors = corridors,
                        selectedCorridorId = corrId
                    )
                )
            }
            refreshFeaturedDestinations()
            return
        }
        val updatedItins = d.itineraries.toMutableList()
        val itin = updatedItins.getOrNull(d.selectedItineraryIndex)
        val leg = itin?.legs?.getOrNull(d.selectedLegIndex)
        val updatedCorridors = if (db != null && leg != null) {
            val cruise = d.availableAircraft.firstOrNull { it.code == code }?.cruiseKmh
                ?: db.aircraftByCode[code]?.cruiseKmh
                ?: 820
            AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = cruise)
        } else d.corridors
        val chosenCorrId = d.selectedCorridorId?.takeIf { cid -> updatedCorridors.any { it.id == cid } }
            ?: updatedCorridors.firstOrNull()?.id
        if (itin != null && leg != null && d.selectedLegIndex in itin.legs.indices) {
            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = leg.copy(
                selectedAircraftCode = code,
                selectedCorridorId = chosenCorrId
            )
            updatedItins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        }
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    itineraries = updatedItins,
                    selectedAircraftCode = code,
                    corridors = updatedCorridors,
                    selectedCorridorId = chosenCorrId
                )
            )
        }
    }

    fun selectCorridor(id: String) {
        val db = _ui.value.db
        val d = _ui.value.dispatch
        if (d.operationMode == OperationMode.AIR_FORCE && db != null) {
            if (d.activeMissionType.isNotBlank()) return
            val updatedItins = d.itineraries.toMutableList()
            val itin = updatedItins.getOrNull(d.selectedItineraryIndex) ?: return
            val leg = itin.legs.getOrNull(d.selectedLegIndex) ?: return
            val targetCorr = d.corridors.firstOrNull { it.id == id } ?: return
            val currentAc = d.selectedAircraftCode?.let { db.aircraftByCode[it] } ?: return
            val compatibleAc = if (AviationEngine.isAircraftCeilingCompatible(currentAc, targetCorr)) {
                currentAc
            } else {
                val orig = d.origin ?: leg.origin
                val dest = d.dest ?: leg.dest
                d.militaryFleet.firstOrNull {
                    AviationEngine.isAircraftRouteRunwayCompatible(it, orig, dest) &&
                        AviationEngine.isAircraftCeilingCompatible(it, targetCorr)
                } ?: currentAc
            }
            val safeRange = AviationEngine.effectiveMilitaryRangeKm(compatibleAc)

            if (itin.stops == 0 && d.origin != null && d.dest != null) {
                val replanned = AviationEngine.planMilitaryItinerary(
                    db = db,
                    origin = d.origin,
                    dest = d.dest,
                    aircraft = compatibleAc,
                    preferAar = d.preferAar,
                    preferredCorridorId = id
                )
                if (replanned != null) {
                    val activeLeg = replanned.legs.firstOrNull()
                    val corridors = if (activeLeg != null) {
                        AviationEngine.planCorridors(
                            db, activeLeg.origin, activeLeg.dest,
                            cruiseKmh = compatibleAc.cruiseKmh,
                            operationMode = OperationMode.AIR_FORCE
                        )
                    } else d.corridors
                    val corrId = activeLeg?.selectedCorridorId ?: id
                    _ui.update {
                        it.copy(
                            dispatch = it.dispatch.copy(
                                itineraries = listOf(replanned),
                                selectedItineraryIndex = 0,
                                selectedLegIndex = 0,
                                selectedAircraftCode = compatibleAc.code,
                                schedules = activeLeg?.selectedSchedule?.let { listOf(it) } ?: emptyList(),
                                corridors = corridors,
                                selectedCorridorId = corrId
                            )
                        )
                    }
                    return
                }
            }

            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = leg.copy(selectedCorridorId = id, selectedAircraftCode = compatibleAc.code)
            val legMargins = legs.mapIndexed { idx, l ->
                val distKm = if (idx == d.selectedLegIndex) {
                    targetCorr.totalKm
                } else {
                    val pool = AviationEngine.planCorridors(
                        db, l.origin, l.dest,
                        cruiseKmh = compatibleAc.cruiseKmh,
                        operationMode = OperationMode.AIR_FORCE
                    )
                    (pool.firstOrNull { it.id == l.selectedCorridorId } ?: pool.firstOrNull())?.totalKm ?: 0
                }
                safeRange - distKm
            }
            val updatedMargin = legMargins.minOrNull() ?: (safeRange - targetCorr.totalKm)
            updatedItins[d.selectedItineraryIndex] = itin.copy(
                legs = legs,
                rangeMarginKm = updatedMargin,
                rangeExceeded = updatedMargin < 0
            )
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = updatedItins,
                        selectedAircraftCode = compatibleAc.code,
                        selectedCorridorId = id
                    )
                )
            }
            return
        }
        if (d.operationMode == OperationMode.CHARTER_PRIVATE && db != null) {
            val updatedItins = d.itineraries.toMutableList()
            val itin = updatedItins.getOrNull(d.selectedItineraryIndex) ?: return
            val leg = itin.legs.getOrNull(d.selectedLegIndex) ?: return
            val targetCorr = d.corridors.firstOrNull { it.id == id } ?: return
            val ac = d.selectedAircraftCode?.let { db.aircraftByCode[it] } ?: return
            val safeRange = AviationEngine.effectiveMaxRangeKm(ac)

            if (itin.stops == 0 && d.origin != null && d.dest != null) {
                val replanned = AviationEngine.planPrivateCharterItinerary(
                    db, d.origin, d.dest, ac, preferredCorridorId = id
                )
                if (replanned != null) {
                    val activeLeg = replanned.legs.firstOrNull()
                    val corridors = if (activeLeg != null) {
                        AviationEngine.planCorridors(db, activeLeg.origin, activeLeg.dest, cruiseKmh = ac.cruiseKmh)
                    } else d.corridors
                    val corrId = activeLeg?.selectedCorridorId ?: id
                    _ui.update {
                        it.copy(
                            dispatch = it.dispatch.copy(
                                itineraries = listOf(replanned),
                                selectedItineraryIndex = 0,
                                selectedLegIndex = 0,
                                schedules = activeLeg?.selectedSchedule?.let { listOf(it) } ?: emptyList(),
                                corridors = corridors,
                                selectedCorridorId = corrId
                            )
                        )
                    }
                    return
                }
            }

            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = leg.copy(selectedCorridorId = id)
            val legMargins = legs.mapIndexed { idx, l ->
                val distKm = if (idx == d.selectedLegIndex) {
                    targetCorr.totalKm
                } else {
                    val pool = AviationEngine.planCorridors(db, l.origin, l.dest, cruiseKmh = ac.cruiseKmh)
                    (pool.firstOrNull { it.id == l.selectedCorridorId } ?: pool.firstOrNull())?.totalKm ?: 0
                }
                safeRange - distKm
            }
            val updatedMargin = legMargins.minOrNull() ?: (safeRange - targetCorr.totalKm)
            updatedItins[d.selectedItineraryIndex] = itin.copy(
                legs = legs,
                rangeMarginKm = updatedMargin,
                rangeExceeded = updatedMargin < 0
            )
            _ui.update {
                it.copy(
                    dispatch = it.dispatch.copy(
                        itineraries = updatedItins,
                        selectedCorridorId = id
                    )
                )
            }
            return
        }
        val updatedItins = d.itineraries.toMutableList()
        val itin = updatedItins.getOrNull(d.selectedItineraryIndex)
        val leg = itin?.legs?.getOrNull(d.selectedLegIndex)
        val targetCorr = d.corridors.firstOrNull { it.id == id }
        val carrierCode = d.selectedCarrierCode ?: leg?.selectedCarrier

        val fleet = if (db != null && leg != null && carrierCode != null && targetCorr != null) {
            AviationEngine.getAircraftForCarrierAndRoute(
                db, carrierCode, leg.origin, leg.dest,
                routeDistanceKm = targetCorr.totalKm.toDouble()
            )
        } else d.availableAircraft
        val prevAc = d.selectedAircraftCode
        val ceilingCompatibleFleet = if (targetCorr != null && targetCorr.minCruiseAltFt > 0) {
            fleet.filter { AviationEngine.isAircraftCeilingCompatible(it, targetCorr) }
        } else fleet
        val nextAc = prevAc?.takeIf { code ->
            fleet.any { it.code == code } &&
                (ceilingCompatibleFleet.isEmpty() || ceilingCompatibleFleet.any { it.code == code })
        } ?: ceilingCompatibleFleet.firstOrNull()?.code ?: fleet.firstOrNull()?.code
        val prevCruise = prevAc?.let { db?.aircraftByCode?.get(it)?.cruiseKmh }
        val nextCruise = nextAc?.let { code -> fleet.firstOrNull { it.code == code }?.cruiseKmh }
        val updatedCorridors = if (db != null && leg != null && nextCruise != null && nextCruise != prevCruise) {
            AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = nextCruise)
        } else d.corridors
        val chosenCorrId = id.takeIf { cid -> updatedCorridors.any { it.id == cid } } ?: updatedCorridors.firstOrNull()?.id

        if (itin != null && leg != null && d.selectedLegIndex in itin.legs.indices) {
            val legs = itin.legs.toMutableList()
            legs[d.selectedLegIndex] = leg.copy(
                selectedCorridorId = chosenCorrId,
                selectedAircraftCode = nextAc
            )
            updatedItins[d.selectedItineraryIndex] = itin.copy(legs = legs)
        }
        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(
                    itineraries = updatedItins,
                    availableAircraft = fleet,
                    selectedAircraftCode = nextAc,
                    corridors = updatedCorridors,
                    selectedCorridorId = chosenCorrId
                )
            )
        }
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
        if (itin.rangeExceeded) return
        val tag = st.account.tags.firstOrNull { it.id == d.selectedTagId } ?: PilotAccount.DefaultTags.first()
        val isPrivate = d.operationMode == OperationMode.CHARTER_PRIVATE || itin.operationMode == OperationMode.CHARTER_PRIVATE
        val isAirForce = d.operationMode == OperationMode.AIR_FORCE || itin.operationMode == OperationMode.AIR_FORCE

        val plans = itin.legs.mapIndexed { idx, leg ->
            if (isAirForce) {
                val acCode = leg.selectedAircraftCode ?: d.selectedAircraftCode ?: "F16V"
                val aircraft = db.aircraftByCode[acCode] ?: AviationEngine.getMilitaryFleet(db).first()
                val callsign = AviationEngine.generateMilitaryCallsign(
                    aircraft,
                    itin.legs.first().origin.iata,
                    itin.legs.last().dest.iata
                )
                val corr = if (itin.isMilitaryMission) {
                    d.corridors.firstOrNull { it.isClosedLoop }
                        ?: AviationEngine.buildMilitaryMissionCorridor(
                            origin = leg.origin,
                            missionType = itin.missionType,
                            targetMinutes = d.durationTargetMin,
                            aircraft = aircraft
                        )
                } else {
                    val corrPool = if (idx == d.selectedLegIndex && d.corridors.isNotEmpty()) d.corridors
                    else AviationEngine.planCorridors(
                        db, leg.origin, leg.dest,
                        cruiseKmh = aircraft.cruiseKmh,
                        operationMode = OperationMode.AIR_FORCE
                    )
                    val targetCorrId = if (idx == d.selectedLegIndex) d.selectedCorridorId else leg.selectedCorridorId
                    corrPool.firstOrNull { it.id == targetCorrId } ?: corrPool.first()
                }
                val sched = leg.selectedSchedule ?: AviationEngine.buildMilitaryScheduleSlot(
                    leg.origin, leg.dest, aircraft, leg.blockMin, callsign
                )
                val isTechLeg = itin.isTechStop && idx < itin.legs.lastIndex
                val seatValue = AviationEngine.militarySeatValue(aircraft, itin.usesAar)
                AviationEngine.buildFlightPlan(
                    origin = leg.origin,
                    dest = leg.dest,
                    airline = AviationEngine.AIR_FORCE_AIRLINE,
                    aircraft = aircraft,
                    schedule = sched.copy(flightNumber = callsign),
                    seat = seatValue,
                    corridor = corr,
                    baseBlockMin = leg.blockMin,
                    focusTag = tag,
                    focusGoal = d.focusGoal,
                    legIndex = idx,
                    totalLegs = itin.legs.size,
                    layoverAfterMin = itin.layovers.getOrElse(idx) { 0 },
                    operationMode = OperationMode.AIR_FORCE,
                    isTechStopLeg = isTechLeg,
                    usesAar = itin.usesAar,
                    missionType = itin.missionType
                )
            } else if (isPrivate) {
                val acCode = leg.selectedAircraftCode ?: d.selectedAircraftCode ?: "G650"
                val aircraft = db.aircraftByCode[acCode] ?: AviationEngine.getPrivateFleet(db).first()
                val tailReg = AviationEngine.generatePrivateTailRegistration(
                    aircraft.code,
                    itin.legs.first().origin.iata,
                    itin.legs.last().dest.iata
                )
                val corrPool = if (idx == d.selectedLegIndex && d.corridors.isNotEmpty()) d.corridors
                else AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = aircraft.cruiseKmh)
                val targetCorrId = if (idx == d.selectedLegIndex) d.selectedCorridorId else leg.selectedCorridorId
                val corr = corrPool.firstOrNull { it.id == targetCorrId } ?: corrPool.first()
                val sched = leg.selectedSchedule ?: AviationEngine.buildPrivateScheduleSlot(
                    leg.origin, leg.dest, aircraft, leg.blockMin, tailReg
                )
                val isTechLeg = itin.isTechStop && idx < itin.legs.lastIndex
                AviationEngine.buildFlightPlan(
                    origin = leg.origin,
                    dest = leg.dest,
                    airline = AviationEngine.PRIVATE_CHARTER_AIRLINE,
                    aircraft = aircraft,
                    schedule = sched.copy(flightNumber = tailReg),
                    seat = AviationEngine.PRIVATE_CHARTER_SEAT,
                    corridor = corr,
                    baseBlockMin = leg.blockMin,
                    focusTag = tag,
                    focusGoal = d.focusGoal,
                    legIndex = idx,
                    totalLegs = itin.legs.size,
                    layoverAfterMin = itin.layovers.getOrElse(idx) { 0 },
                    operationMode = OperationMode.CHARTER_PRIVATE,
                    isTechStopLeg = isTechLeg
                )
            } else {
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

                val initialCorridors = if (idx == d.selectedLegIndex && d.corridors.isNotEmpty()) d.corridors
                else AviationEngine.planCorridors(db, leg.origin, leg.dest)
                val targetCorrId = if (idx == d.selectedLegIndex) d.selectedCorridorId else leg.selectedCorridorId
                val initialCorr = initialCorridors.firstOrNull { it.id == targetCorrId } ?: initialCorridors.first()

                val fleet = if (idx == d.selectedLegIndex && d.availableAircraft.isNotEmpty()) d.availableAircraft
                else AviationEngine.getAircraftForCarrierAndRoute(
                    db, carrierCode, leg.origin, leg.dest,
                    routeDistanceKm = initialCorr.totalKm.toDouble()
                )
                val acCode = if (idx == d.selectedLegIndex) d.selectedAircraftCode ?: sched.aircraftCode else leg.selectedAircraftCode ?: sched.aircraftCode
                val aircraft = fleet.firstOrNull { it.code == acCode }
                    ?: fleet.firstOrNull()
                    ?: db.aircraftByCode[acCode]!!

                val corr = if (idx == d.selectedLegIndex && d.corridors.isNotEmpty()) {
                    initialCorr
                } else {
                    val recomputed = AviationEngine.planCorridors(db, leg.origin, leg.dest, cruiseKmh = aircraft.cruiseKmh)
                    recomputed.firstOrNull { it.id == initialCorr.id } ?: recomputed.first()
                }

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

        val nowEpoch = flightClock.nowEpochMs()
        val initialLogs = listOf(FlightLogLine(zulu, welcomeMsg))
        val snapshot = ActiveFlightSnapshot(
            sessionId = nowEpoch,
            plans = plans,
            currentLegIndex = 0,
            baseElapsedSec = 0,
            baseTotalWallTrackedSec = 0,
            baseTransitRemainingSec = 0,
            transitTotalSec = 0,
            isHolding = false,
            isDiverting = false,
            inTransit = false,
            anchorEpochMs = nowEpoch,
            anchorRealtimeMs = flightClock.nowRealtimeMs(),
            anchorBootCount = flightClock.bootCount(),
            cabinAudioOn = shouldAudio,
            cabinVolume = 0.42f,
            chimeEnabled = st.account.chimeEnabled,
            goalCompleted = false,
            autoFollowPlane = false,
            logs = initialLogs.toPersisted(),
            languageCode = lang.code,
            arrivalRecordPending = null,
            pendingFocusScore = 85,
            executionState = FlightExecutionState.FLYING,
            baseGroundStopRemainingSec = 0,
            groundStopTotalSec = 0,
            groundStopAirportIata = "",
            groundStopIsTechStop = false,
            boardingNotificationPosted = false
        )
        setAndPersistSnapshot(
            snapshot = snapshot,
            onPersisted = {
                serviceController.cancelArrivalNotification()
                serviceController.cancelBoardingReadyNotification()
                serviceController.startOrSync(
                    FlightNotificationSummary(
                        flightNumber = first.flightNumber,
                        originIata = first.origin.iata,
                        destIata = first.dest.iata,
                        phase = initTelemetry.phase,
                        remainingSec = initTelemetry.remainingSec,
                        progressFraction = initTelemetry.progress.toFloat().coerceIn(0f, 1f),
                        isHolding = false,
                        isDiverting = false,
                        inTransit = false,
                        legIndex = 0,
                        totalLegs = plans.size,
                        seat = first.seat,
                        lang = lang,
                        executionState = FlightExecutionState.FLYING
                    )
                )
            }
        )

        _ui.update {
            it.copy(
                dispatch = it.dispatch.copy(showBoardingPassSheet = false),
                activeFlight = ActiveFlightState(
                    plans = plans,
                    currentLegIndex = 0,
                    elapsedSec = 0,
                    totalWallTrackedSec = 0,
                    telemetry = initTelemetry,
                    logs = initialLogs,
                    cabinAudioOn = shouldAudio,
                    cabinVolume = 0.42f,
                    chimeEnabled = st.account.chimeEnabled
                )
            )
        }
        startFlightTicker()
    }

    private suspend fun restoreFlightFromSnapshot(
        savedSnapshot: ActiveFlightSnapshot,
        account: PilotAccount
    ): ActiveFlightState? {
        val projected = FlightTimerEngine.project(savedSnapshot, flightClock) ?: run {
            activeFlightStore.clearSnapshot()
            serviceController.stop()
            return null
        }

        val lang = AppLang.fromCode(account.language)
        val restoredLogs = savedSnapshot.logs.toUiLogs().toMutableList()
        lastAnnouncedPhase = projected.telemetry.phase
        lastAnnouncedWaypoint = projected.telemetry.passedWaypointIdent

        // Case 1: Already landed & recorded before process death (awaiting focus-score confirmation)
        if (savedSnapshot.arrivalRecordPending != null) {
            currentSnapshot = savedSnapshot
            serviceController.stop()
            serviceController.cancelArrivalNotification()
            return ActiveFlightState(
                plans = savedSnapshot.plans,
                currentLegIndex = projected.currentLegIndex,
                elapsedSec = projected.elapsedSec,
                totalWallTrackedSec = projected.totalWallTrackedSec,
                isHolding = false,
                isDiverting = savedSnapshot.isDiverting,
                inTransit = false,
                transitRemainingSec = 0,
                transitTotalSec = 0,
                telemetry = projected.telemetry,
                logs = restoredLogs.take(30),
                cabinAudioOn = false,
                cabinVolume = savedSnapshot.cabinVolume,
                chimeEnabled = savedSnapshot.chimeEnabled,
                goalCompleted = savedSnapshot.goalCompleted,
                autoFollowPlane = savedSnapshot.autoFollowPlane,
                arrivalRecordPending = savedSnapshot.arrivalRecordPending,
                pendingFocusScore = savedSnapshot.pendingFocusScore
            )
        }

        // Case 2: Flight completed while app was terminated — persist idempotently & show arrival dialog
        if (projected.finalLegArrived) {
            var completedRecord: FlightLogRecord? = null
            var defaultScore = if (savedSnapshot.isDiverting) 65 else 85

            FlightTimerCoordinator.completionMutex.withLock {
                val latestOnDisk = activeFlightStore.getSnapshot()
                if (latestOnDisk?.arrivalRecordPending != null) {
                    currentSnapshot = latestOnDisk
                    completedRecord = latestOnDisk.arrivalRecordPending
                    defaultScore = latestOnDisk.pendingFocusScore
                    return@withLock
                }

                for (leg in projected.completedIntermediateLegs) {
                    val rec = FlightTimerEngine.buildFlightRecord(
                        sessionId = savedSnapshot.sessionId,
                        legIndex = leg.legIndex,
                        plan = leg.plan,
                        actualWallSec = leg.actualWallSec,
                        status = "arrived",
                        lang = lang,
                        completedAtEpochMs = leg.arrivedAtEpochMs
                    )
                    persistFlightRecordAndLockLocationSync(rec, leg.plan.dest.iata)
                }

                val finalRec = FlightTimerEngine.buildFlightRecord(
                    sessionId = savedSnapshot.sessionId,
                    legIndex = projected.currentLegIndex,
                    plan = projected.activePlan,
                    actualWallSec = projected.totalWallTrackedSec,
                    status = if (savedSnapshot.isDiverting) "diverted" else "arrived",
                    lang = lang,
                    completedAtEpochMs = projected.finalArrivedAtEpochMs,
                    initialScore = defaultScore
                )
                persistFlightRecordAndLockLocationSync(finalRec, finalRec.destIata)
                restoredLogs.add(0, FlightLogLine(currentZulu(), buildPhaseAnnouncement(projected.activePlan, FlightPhase.ARRIVED, lang)))

                val completedSnapshot = FlightTimerEngine.reanchor(
                    snapshot = savedSnapshot.copy(cabinAudioOn = false, languageCode = lang.code),
                    projected = projected,
                    clock = flightClock,
                    isHolding = false,
                    logs = restoredLogs.take(30).toPersisted(),
                    arrivalRecordPending = finalRec,
                    pendingFocusScore = defaultScore
                )
                currentSnapshot = completedSnapshot
                activeFlightStore.saveSnapshot(completedSnapshot)
                completedRecord = finalRec
            }

            serviceController.stop()
            serviceController.cancelArrivalNotification()

            return ActiveFlightState(
                plans = savedSnapshot.plans,
                currentLegIndex = projected.currentLegIndex,
                elapsedSec = projected.elapsedSec,
                totalWallTrackedSec = projected.totalWallTrackedSec,
                isHolding = false,
                isDiverting = savedSnapshot.isDiverting,
                inTransit = false,
                transitRemainingSec = 0,
                transitTotalSec = 0,
                telemetry = projected.telemetry,
                logs = restoredLogs.take(30),
                cabinAudioOn = false,
                cabinVolume = savedSnapshot.cabinVolume,
                chimeEnabled = savedSnapshot.chimeEnabled,
                goalCompleted = savedSnapshot.goalCompleted,
                autoFollowPlane = savedSnapshot.autoFollowPlane,
                arrivalRecordPending = completedRecord,
                pendingFocusScore = defaultScore
            )
        }

        // Case 3: Still flying / holding / ground stop / ready-for-boarding idle
        for (leg in projected.completedIntermediateLegs) {
            val rec = FlightTimerEngine.buildFlightRecord(
                sessionId = savedSnapshot.sessionId,
                legIndex = leg.legIndex,
                plan = leg.plan,
                actualWallSec = leg.actualWallSec,
                status = "arrived",
                lang = lang,
                completedAtEpochMs = leg.arrivedAtEpochMs
            )
            persistFlightRecordAndLockLocationSync(rec, leg.plan.dest.iata)
        }

        // Case 3a: Deplaned rest countdown completed -> parked idle at gate (no forced start, no penalty)
        if (projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
            val stopIata = projected.groundStopAirportIata.ifBlank { projected.activePlan.dest.iata }
            if (projected.groundStopReadyTriggered) {
                val readyLog = Strings.t(lang, "groundStop.log.ready", mapOf("iata" to stopIata))
                if (restoredLogs.firstOrNull()?.message != readyLog) {
                    restoredLogs.add(0, FlightLogLine(currentZulu(), readyLog))
                }
            }
            val shouldPostNotif = projected.groundStopReadyTriggered && !savedSnapshot.boardingNotificationPosted
            val idleSnapshot = FlightTimerEngine.reanchor(
                snapshot = savedSnapshot.copy(languageCode = lang.code, cabinAudioOn = false),
                projected = projected,
                clock = flightClock,
                isHolding = false,
                logs = restoredLogs.take(30).toPersisted(),
                executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                boardingNotificationPosted = true
            )
            currentSnapshot = idleSnapshot
            activeFlightStore.saveSnapshot(idleSnapshot)
            serviceController.stop()
            serviceController.cancelArrivalNotification()
            if (shouldPostNotif) {
                val nextPlan = idleSnapshot.plans.getOrNull(projected.currentLegIndex + 1) ?: projected.activePlan
                serviceController.postBoardingReadyNotificationIfBackgrounded(
                    nextPlan, stopIata, projected.groundStopIsTechStop, lang
                )
            } else {
                serviceController.cancelBoardingReadyNotification()
            }
            return ActiveFlightState(
                plans = idleSnapshot.plans,
                currentLegIndex = projected.currentLegIndex,
                elapsedSec = projected.elapsedSec,
                totalWallTrackedSec = projected.totalWallTrackedSec,
                isHolding = false,
                isDiverting = idleSnapshot.isDiverting,
                inTransit = false,
                transitRemainingSec = 0,
                transitTotalSec = 0,
                telemetry = projected.telemetry,
                logs = restoredLogs.take(30),
                cabinAudioOn = false,
                cabinVolume = idleSnapshot.cabinVolume,
                chimeEnabled = idleSnapshot.chimeEnabled,
                goalCompleted = idleSnapshot.goalCompleted,
                autoFollowPlane = idleSnapshot.autoFollowPlane,
                executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                groundStopAirportIata = stopIata,
                groundStopIsTechStop = projected.groundStopIsTechStop,
                boardingNotificationPosted = true
            )
        }

        val restoredNotice = Strings.t(lang, "inflight.restored")
        if (restoredLogs.firstOrNull()?.message != restoredNotice) {
            restoredLogs.add(0, FlightLogLine(currentZulu(), restoredNotice))
        }

        val stateRolledOver = projected.completedIntermediateLegs.isNotEmpty() ||
            projected.currentLegIndex != savedSnapshot.currentLegIndex ||
            projected.inTransit != savedSnapshot.inTransit ||
            projected.executionState != savedSnapshot.executionState

        val effectiveSnapshot = if (stateRolledOver) {
            FlightTimerEngine.reanchor(
                snapshot = savedSnapshot.copy(languageCode = lang.code),
                projected = projected,
                clock = flightClock,
                logs = restoredLogs.take(30).toPersisted()
            ).also {
                currentSnapshot = it
                activeFlightStore.saveSnapshot(it)
            }
        } else {
            // Preserve exact original takeoff anchor so repeated kills never lose sub-second precision
            savedSnapshot.copy(
                languageCode = lang.code,
                logs = restoredLogs.take(30).toPersisted()
            ).also {
                currentSnapshot = it
                if (it != savedSnapshot) {
                    activeFlightStore.saveSnapshot(it)
                }
            }
        }

        audioEngine.setVolume(effectiveSnapshot.cabinVolume)
        audioEngine.setPhase(projected.currentPhase)
        if (effectiveSnapshot.cabinAudioOn &&
            !effectiveSnapshot.isHolding &&
            projected.executionState != FlightExecutionState.GROUND_STOP_DEPLANED_REST
        ) {
            audioEngine.startAmbience()
        }

        serviceController.cancelArrivalNotification()
        serviceController.cancelBoardingReadyNotification()
        serviceController.startOrSync(FlightNotificationSummary.from(effectiveSnapshot, projected))

        return ActiveFlightState(
            plans = effectiveSnapshot.plans,
            currentLegIndex = projected.currentLegIndex,
            elapsedSec = projected.elapsedSec,
            totalWallTrackedSec = projected.totalWallTrackedSec,
            isHolding = effectiveSnapshot.isHolding,
            isDiverting = effectiveSnapshot.isDiverting,
            inTransit = projected.inTransit,
            transitRemainingSec = projected.transitRemainingSec,
            transitTotalSec = projected.transitTotalSec,
            telemetry = projected.telemetry,
            logs = restoredLogs.take(30),
            cabinAudioOn = effectiveSnapshot.cabinAudioOn,
            cabinVolume = effectiveSnapshot.cabinVolume,
            chimeEnabled = effectiveSnapshot.chimeEnabled,
            goalCompleted = effectiveSnapshot.goalCompleted,
            autoFollowPlane = effectiveSnapshot.autoFollowPlane,
            executionState = projected.executionState,
            groundStopAirportIata = projected.groundStopAirportIata,
            groundStopIsTechStop = projected.groundStopIsTechStop,
            boardingNotificationPosted = effectiveSnapshot.boardingNotificationPosted
        )
    }

    private suspend fun reconcileFromExternalChanges() {
        val diskSnapshot = activeFlightStore.getSnapshot() ?: return
        val local = currentSnapshot
        if (diskSnapshot.arrivalRecordPending != null && local?.arrivalRecordPending == null) {
            val projected = FlightTimerEngine.project(diskSnapshot, flightClock) ?: return
            currentSnapshot = diskSnapshot
            flightTickerJob?.cancel()
            audioEngine.stopAmbience()
            serviceController.stop()
            _ui.update { st ->
                val af = st.activeFlight ?: return@update st
                st.copy(
                    activeFlight = af.copy(
                        currentLegIndex = projected.currentLegIndex,
                        elapsedSec = projected.elapsedSec,
                        totalWallTrackedSec = projected.totalWallTrackedSec,
                        inTransit = false,
                        transitRemainingSec = 0,
                        transitTotalSec = 0,
                        telemetry = projected.telemetry,
                        cabinAudioOn = false,
                        arrivalRecordPending = diskSnapshot.arrivalRecordPending,
                        pendingFocusScore = diskSnapshot.pendingFocusScore,
                        executionState = FlightExecutionState.FLYING,
                        groundStopAirportIata = "",
                        groundStopIsTechStop = false,
                        boardingNotificationPosted = false
                    )
                )
            }
        } else if (diskSnapshot.resolvedExecutionState == FlightExecutionState.READY_FOR_BOARDING_IDLE &&
            local?.resolvedExecutionState != FlightExecutionState.READY_FOR_BOARDING_IDLE
        ) {
            val projected = FlightTimerEngine.project(diskSnapshot, flightClock) ?: return
            currentSnapshot = diskSnapshot
            flightTickerJob?.cancel()
            audioEngine.stopAmbience()
            serviceController.stop()
            _ui.update { st ->
                val af = st.activeFlight ?: return@update st
                st.copy(
                    activeFlight = af.copy(
                        currentLegIndex = projected.currentLegIndex,
                        elapsedSec = projected.elapsedSec,
                        totalWallTrackedSec = projected.totalWallTrackedSec,
                        inTransit = false,
                        transitRemainingSec = 0,
                        transitTotalSec = 0,
                        telemetry = projected.telemetry,
                        logs = diskSnapshot.logs.toUiLogs().take(30),
                        executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                        groundStopAirportIata = projected.groundStopAirportIata,
                        groundStopIsTechStop = projected.groundStopIsTechStop,
                        boardingNotificationPosted = diskSnapshot.boardingNotificationPosted
                    )
                )
            }
        }
    }

    private fun startFlightTicker() {
        flightTickerJob?.cancel()
        flightTickerJob = viewModelScope.launch {
            while (true) {
                delay(250L)
                processFlightTick()
                val af = _ui.value.activeFlight
                if (af == null ||
                    af.arrivalRecordPending != null ||
                    af.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE
                ) break
            }
        }
    }

    private suspend fun processFlightTick() {
        val snap = currentSnapshot ?: return
        val st = _ui.value
        val af = st.activeFlight ?: return
        if (af.arrivalRecordPending != null ||
            af.isHolding ||
            snap.isHolding ||
            af.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE
        ) return

        val projected = FlightTimerEngine.project(snap, flightClock) ?: return
        if (projected.alreadyPersistedArrival) return

        // Handle intermediate leg arrivals and/or final touchdown (idempotently via shared Mutex)
        if (projected.completedIntermediateLegs.isNotEmpty() || projected.finalLegArrived) {
            handleProjectedArrivals(snap, af, projected, st.lang)
            return
        }

        // Handle deplaned rest countdown finishing -> park quietly in READY_FOR_BOARDING_IDLE
        if (projected.groundStopReadyTriggered ||
            projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE
        ) {
            transitionToReadyForBoardingIdle(snap, af, projected, st.lang)
            return
        }

        // Handle onboard ground stop finishing and smoothly pushing back into the next leg
        if (af.inTransit &&
            af.executionState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS &&
            !projected.inTransit &&
            projected.executionState == FlightExecutionState.FLYING
        ) {
            val nextPlan = projected.activePlan
            lastAnnouncedPhase = projected.telemetry.phase
            lastAnnouncedWaypoint = null
            audioEngine.setPhase(projected.telemetry.phase)
            if (af.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)

            val msg = Strings.t(
                st.lang,
                "groundStop.log.nextLeg",
                mapOf("fn" to nextPlan.flightNumber, "from" to nextPlan.origin.iata, "to" to nextPlan.dest.iata)
            )
            val updatedLogs = (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)
            val reanchored = FlightTimerEngine.reanchor(
                snapshot = snap,
                projected = projected,
                clock = flightClock,
                logs = updatedLogs.toPersisted(),
                executionState = FlightExecutionState.FLYING,
                boardingNotificationPosted = false
            )
            setAndPersistSnapshot(
                snapshot = reanchored,
                onPersisted = {
                    serviceController.startOrSync(FlightNotificationSummary.from(reanchored, projected))
                }
            )

            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        currentLegIndex = projected.currentLegIndex,
                        elapsedSec = projected.elapsedSec,
                        totalWallTrackedSec = projected.totalWallTrackedSec,
                        inTransit = false,
                        transitRemainingSec = 0,
                        transitTotalSec = 0,
                        telemetry = projected.telemetry,
                        logs = updatedLogs,
                        executionState = FlightExecutionState.FLYING,
                        groundStopAirportIata = "",
                        groundStopIsTechStop = false,
                        boardingNotificationPosted = false
                    )
                )
            }
            return
        }

        val newLogs = af.logs.toMutableList()
        var phaseChanged = false
        var logsUpdated = false

        if (!projected.inTransit) {
            val plan = projected.activePlan
            val tel = projected.telemetry
            if (tel.phase != lastAnnouncedPhase) {
                lastAnnouncedPhase = tel.phase
                phaseChanged = true
                logsUpdated = true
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
                logsUpdated = true
                val nextFix = tel.currentWaypointIdent ?: plan.dest.iata
                val wMsg = if (st.lang == AppLang.EN) {
                    "Passed ${tel.passedWaypointIdent} · Next $nextFix · FL${tel.altitudeFt / 100}"
                } else {
                    "通過 ${tel.passedWaypointIdent} · 下一航點 $nextFix · FL${tel.altitudeFt / 100}"
                }
                newLogs.add(0, FlightLogLine(currentZulu(), wMsg))
            }
        }

        val trimmedLogs = newLogs.take(30)
        if (logsUpdated) {
            val updatedSnap = snap.copy(logs = trimmedLogs.toPersisted())
            setAndPersistSnapshot(
                snapshot = updatedSnap,
                onPersisted = if (phaseChanged) {
                    { serviceController.startOrSync(FlightNotificationSummary.from(updatedSnap, projected)) }
                } else null
            )
        }

        val uiChanged = projected.elapsedSec != af.elapsedSec ||
            projected.totalWallTrackedSec != af.totalWallTrackedSec ||
            projected.transitRemainingSec != af.transitRemainingSec ||
            projected.currentLegIndex != af.currentLegIndex ||
            projected.inTransit != af.inTransit ||
            projected.executionState != af.executionState ||
            logsUpdated

        if (uiChanged) {
            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        currentLegIndex = projected.currentLegIndex,
                        elapsedSec = projected.elapsedSec,
                        totalWallTrackedSec = projected.totalWallTrackedSec,
                        inTransit = projected.inTransit,
                        transitRemainingSec = projected.transitRemainingSec,
                        transitTotalSec = projected.transitTotalSec,
                        telemetry = projected.telemetry,
                        logs = trimmedLogs,
                        executionState = projected.executionState,
                        groundStopAirportIata = projected.groundStopAirportIata,
                        groundStopIsTechStop = projected.groundStopIsTechStop
                    )
                )
            }
        }
    }

    private suspend fun transitionToReadyForBoardingIdle(
        snap: ActiveFlightSnapshot,
        af: ActiveFlightState,
        projected: ProjectedFlightProgress,
        lang: AppLang
    ) {
        FlightTimerCoordinator.completionMutex.withLock {
            val stopIata = projected.groundStopAirportIata.ifBlank { projected.activePlan.dest.iata }
            val nextPlan = snap.plans.getOrNull(projected.currentLegIndex + 1) ?: projected.activePlan
            val shouldNotify = !snap.boardingNotificationPosted
            val msg = Strings.t(lang, "groundStop.log.ready", mapOf("iata" to stopIata))
            val updatedLogs = if (af.logs.firstOrNull()?.message == msg) af.logs
            else (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)

            flightTickerJob?.cancel()
            audioEngine.stopAmbience()
            if (shouldNotify && af.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)

            val idleSnapshot = FlightTimerEngine.reanchor(
                snapshot = snap.copy(cabinAudioOn = false),
                projected = projected,
                clock = flightClock,
                isHolding = false,
                logs = updatedLogs.toPersisted(),
                executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                boardingNotificationPosted = true
            )
            currentSnapshot = idleSnapshot
            activeFlightStore.saveSnapshot(idleSnapshot)
            serviceController.stop()
            if (shouldNotify) {
                serviceController.postBoardingReadyNotificationIfBackgrounded(
                    nextPlan = nextPlan,
                    stopIata = stopIata,
                    isTechStop = projected.groundStopIsTechStop,
                    lang = lang
                )
            }

            _ui.update {
                it.copy(
                    toastMessage = if (shouldNotify) {
                        Strings.t(lang, "groundStop.toast.ready", mapOf("iata" to stopIata))
                    } else it.toastMessage,
                    activeFlight = af.copy(
                        currentLegIndex = projected.currentLegIndex,
                        elapsedSec = projected.elapsedSec,
                        totalWallTrackedSec = projected.totalWallTrackedSec,
                        inTransit = false,
                        transitRemainingSec = 0,
                        transitTotalSec = 0,
                        telemetry = projected.telemetry,
                        logs = updatedLogs,
                        cabinAudioOn = false,
                        executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                        groundStopAirportIata = stopIata,
                        groundStopIsTechStop = projected.groundStopIsTechStop,
                        boardingNotificationPosted = true
                    )
                )
            }
        }
    }

    private suspend fun handleProjectedArrivals(
        snap: ActiveFlightSnapshot,
        af: ActiveFlightState,
        projected: ProjectedFlightProgress,
        lang: AppLang
    ) {
        FlightTimerCoordinator.completionMutex.withLock {
            val diskSnap = activeFlightStore.getSnapshot()
            if (diskSnap?.arrivalRecordPending != null) {
                currentSnapshot = diskSnap
                flightTickerJob?.cancel()
                audioEngine.stopAmbience()
                serviceController.stop()
                _ui.update { st ->
                    val cur = st.activeFlight ?: return@update st
                    st.copy(
                        activeFlight = cur.copy(
                            currentLegIndex = projected.currentLegIndex,
                            elapsedSec = projected.elapsedSec,
                            totalWallTrackedSec = projected.totalWallTrackedSec,
                            inTransit = false,
                            transitRemainingSec = 0,
                            transitTotalSec = 0,
                            telemetry = projected.telemetry,
                            cabinAudioOn = false,
                            arrivalRecordPending = diskSnap.arrivalRecordPending,
                            pendingFocusScore = diskSnap.pendingFocusScore
                        )
                    )
                }
                return
            }

            val updatedLogs = af.logs.toMutableList()
            for (leg in projected.completedIntermediateLegs) {
                val legRecord = FlightTimerEngine.buildFlightRecord(
                    sessionId = snap.sessionId,
                    legIndex = leg.legIndex,
                    plan = leg.plan,
                    actualWallSec = leg.actualWallSec,
                    status = "arrived",
                    lang = lang,
                    completedAtEpochMs = leg.arrivedAtEpochMs
                )
                persistFlightRecordAndLockLocationSync(legRecord, leg.plan.dest.iata)
                val isTech = leg.plan.isTechStopLeg ||
                    leg.plan.operationMode == OperationMode.CHARTER_PRIVATE ||
                    leg.plan.operationMode == OperationMode.AIR_FORCE
                val msg = Strings.t(
                    lang,
                    if (isTech) "groundStop.log.enteredTech" else "groundStop.log.enteredLayover",
                    mapOf(
                        "iata" to leg.plan.dest.iata,
                        "dur" to AviationEngine.formatDurationCompact(leg.plan.layoverAfterMin)
                    )
                )
                updatedLogs.add(0, FlightLogLine(currentZulu(), msg))
            }

            if (projected.finalLegArrived) {
                flightTickerJob?.cancel()
                audioEngine.stopAmbience()
                if (af.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)

                val defaultScore = if (af.isDiverting) 65 else 85
                val finalRecord = FlightTimerEngine.buildFlightRecord(
                    sessionId = snap.sessionId,
                    legIndex = projected.currentLegIndex,
                    plan = projected.activePlan,
                    actualWallSec = projected.totalWallTrackedSec,
                    status = if (af.isDiverting) "diverted" else "arrived",
                    lang = lang,
                    completedAtEpochMs = projected.finalArrivedAtEpochMs,
                    initialScore = defaultScore
                )
                persistFlightRecordAndLockLocationSync(finalRecord, finalRecord.destIata)
                updatedLogs.add(0, FlightLogLine(currentZulu(), buildPhaseAnnouncement(projected.activePlan, FlightPhase.ARRIVED, lang)))

                val trimmedLogs = updatedLogs.take(30)
                val completedSnapshot = FlightTimerEngine.reanchor(
                    snapshot = snap.copy(cabinAudioOn = false),
                    projected = projected,
                    clock = flightClock,
                    isHolding = false,
                    logs = trimmedLogs.toPersisted(),
                    arrivalRecordPending = finalRecord,
                    pendingFocusScore = defaultScore
                )
                currentSnapshot = completedSnapshot
                activeFlightStore.saveSnapshot(completedSnapshot)
                serviceController.stop()
                serviceController.postArrivalNotificationIfBackgrounded(finalRecord, lang)

                _ui.update {
                    it.copy(
                        activeFlight = af.copy(
                            currentLegIndex = projected.currentLegIndex,
                            elapsedSec = projected.elapsedSec,
                            totalWallTrackedSec = projected.totalWallTrackedSec,
                            inTransit = false,
                            transitRemainingSec = 0,
                            transitTotalSec = 0,
                            telemetry = projected.telemetry,
                            logs = trimmedLogs,
                            cabinAudioOn = false,
                            arrivalRecordPending = finalRecord,
                            pendingFocusScore = defaultScore
                        )
                    )
                }
                return
            }

            // Still continuing in ground stop or on the next leg after intermediate arrival
            audioEngine.setPhase(projected.currentPhase)
            lastAnnouncedPhase = projected.telemetry.phase
            lastAnnouncedWaypoint = null
            if (!projected.inTransit && af.chimeEnabled) {
                audioEngine.playSeatbeltChime(doubleTone = true)
            }
            val trimmedLogs = updatedLogs.take(30)
            val reanchored = FlightTimerEngine.reanchor(
                snapshot = snap,
                projected = projected,
                clock = flightClock,
                logs = trimmedLogs.toPersisted()
            )
            currentSnapshot = reanchored
            activeFlightStore.saveSnapshot(reanchored)
            serviceController.startOrSync(FlightNotificationSummary.from(reanchored, projected))

            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        currentLegIndex = projected.currentLegIndex,
                        elapsedSec = projected.elapsedSec,
                        totalWallTrackedSec = projected.totalWallTrackedSec,
                        inTransit = projected.inTransit,
                        transitRemainingSec = projected.transitRemainingSec,
                        transitTotalSec = projected.transitTotalSec,
                        telemetry = projected.telemetry,
                        logs = trimmedLogs,
                        executionState = projected.executionState,
                        groundStopAirportIata = projected.groundStopAirportIata,
                        groundStopIsTechStop = projected.groundStopIsTechStop,
                        boardingNotificationPosted = reanchored.boardingNotificationPosted
                    )
                )
            }
        }
    }

    fun deplaneAndRest() {
        val st = _ui.value
        val af = st.activeFlight ?: return
        val snap = currentSnapshot ?: return
        if (af.arrivalRecordPending != null || af.executionState != FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS) return

        val projected = FlightTimerEngine.project(snap, flightClock) ?: return
        if (projected.executionState == FlightExecutionState.FLYING) {
            viewModelScope.launch { processFlightTick() }
            return
        }
        if (projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE || projected.groundStopRemainingSec <= 0) {
            viewModelScope.launch { transitionToReadyForBoardingIdle(snap, af, projected, st.lang) }
            return
        }

        val stopIata = projected.groundStopAirportIata.ifBlank { projected.activePlan.dest.iata }
        val msg = Strings.t(st.lang, "groundStop.log.deplaned", mapOf("iata" to stopIata))
        val updatedLogs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = true)) + af.logs).take(30)

        audioEngine.stopAmbience()
        val reanchored = FlightTimerEngine.reanchor(
            snapshot = snap.copy(cabinAudioOn = false),
            projected = projected,
            clock = flightClock,
            isHolding = false,
            logs = updatedLogs.toPersisted(),
            executionState = FlightExecutionState.GROUND_STOP_DEPLANED_REST,
            boardingNotificationPosted = false
        )
        setAndPersistSnapshot(
            snapshot = reanchored,
            onPersisted = {
                serviceController.startOrSync(
                    FlightNotificationSummary.from(
                        reanchored,
                        projected.copy(executionState = FlightExecutionState.GROUND_STOP_DEPLANED_REST)
                    )
                )
            }
        )

        _ui.update { cur ->
            val curAf = cur.activeFlight ?: return@update cur
            cur.copy(
                activeFlight = curAf.copy(
                    elapsedSec = projected.elapsedSec,
                    totalWallTrackedSec = projected.totalWallTrackedSec,
                    inTransit = true,
                    transitRemainingSec = projected.groundStopRemainingSec,
                    transitTotalSec = projected.groundStopTotalSec,
                    telemetry = projected.telemetry,
                    cabinAudioOn = false,
                    logs = updatedLogs,
                    executionState = FlightExecutionState.GROUND_STOP_DEPLANED_REST,
                    groundStopAirportIata = stopIata,
                    groundStopIsTechStop = projected.groundStopIsTechStop,
                    boardingNotificationPosted = false
                )
            )
        }
    }

    fun returnOnboardFromRest() {
        val st = _ui.value
        val af = st.activeFlight ?: return
        val snap = currentSnapshot ?: return
        if (af.arrivalRecordPending != null || af.executionState != FlightExecutionState.GROUND_STOP_DEPLANED_REST) return

        val projected = FlightTimerEngine.project(snap, flightClock) ?: return
        if (projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE ||
            projected.groundStopReadyTriggered ||
            projected.groundStopRemainingSec <= 0
        ) {
            viewModelScope.launch { transitionToReadyForBoardingIdle(snap, af, projected, st.lang) }
            return
        }

        val msg = Strings.t(st.lang, "groundStop.log.returned")
        val updatedLogs = (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)
        val reanchored = FlightTimerEngine.reanchor(
            snapshot = snap,
            projected = projected,
            clock = flightClock,
            isHolding = false,
            logs = updatedLogs.toPersisted(),
            executionState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS,
            boardingNotificationPosted = false
        )
        setAndPersistSnapshot(
            snapshot = reanchored,
            onPersisted = {
                serviceController.cancelBoardingReadyNotification()
                serviceController.startOrSync(
                    FlightNotificationSummary.from(
                        reanchored,
                        projected.copy(executionState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS)
                    )
                )
            }
        )

        _ui.update { cur ->
            val curAf = cur.activeFlight ?: return@update cur
            cur.copy(
                activeFlight = curAf.copy(
                    elapsedSec = projected.elapsedSec,
                    totalWallTrackedSec = projected.totalWallTrackedSec,
                    inTransit = true,
                    transitRemainingSec = projected.groundStopRemainingSec,
                    transitTotalSec = projected.groundStopTotalSec,
                    telemetry = projected.telemetry,
                    logs = updatedLogs,
                    executionState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS,
                    groundStopAirportIata = projected.groundStopAirportIata.ifBlank { projected.activePlan.dest.iata },
                    groundStopIsTechStop = projected.groundStopIsTechStop,
                    boardingNotificationPosted = false
                )
            )
        }
    }

    fun boardNextLegFromIdle() {
        val st = _ui.value
        val af = st.activeFlight ?: return
        val snap = currentSnapshot ?: return
        if (af.executionState != FlightExecutionState.READY_FOR_BOARDING_IDLE) return
        val nextIdx = snap.currentLegIndex + 1
        if (nextIdx !in snap.plans.indices) {
            leaveGroundStopAndChangePlan()
            return
        }

        val nextPlan = snap.plans[nextIdx]
        val initTel = AviationEngine.computeTelemetry(nextPlan, 0)
        lastAnnouncedPhase = initTel.phase
        lastAnnouncedWaypoint = null
        audioEngine.setPhase(initTel.phase)
        if (af.chimeEnabled) audioEngine.playSeatbeltChime(doubleTone = true)

        val shouldAudio = st.account.autoCabinAudio
        if (shouldAudio) {
            audioEngine.setVolume(af.cabinVolume)
            audioEngine.startAmbience()
        }

        val msg = Strings.t(
            st.lang,
            "groundStop.log.nextLeg",
            mapOf("fn" to nextPlan.flightNumber, "from" to nextPlan.origin.iata, "to" to nextPlan.dest.iata)
        )
        val updatedLogs = (listOf(FlightLogLine(currentZulu(), msg)) + af.logs).take(30)

        val nextSnapshot = snap.copy(
            currentLegIndex = nextIdx,
            baseElapsedSec = 0,
            baseTotalWallTrackedSec = af.totalWallTrackedSec,
            baseTransitRemainingSec = 0,
            transitTotalSec = 0,
            isHolding = false,
            inTransit = false,
            executionState = FlightExecutionState.FLYING,
            baseGroundStopRemainingSec = 0,
            groundStopTotalSec = 0,
            groundStopAirportIata = "",
            groundStopIsTechStop = false,
            boardingNotificationPosted = false,
            cabinAudioOn = shouldAudio,
            anchorEpochMs = flightClock.nowEpochMs(),
            anchorRealtimeMs = flightClock.nowRealtimeMs(),
            anchorBootCount = flightClock.bootCount(),
            logs = updatedLogs.toPersisted()
        )
        setAndPersistSnapshot(
            snapshot = nextSnapshot,
            onPersisted = {
                serviceController.cancelBoardingReadyNotification()
                serviceController.startOrSync(
                    FlightNotificationSummary(
                        flightNumber = nextPlan.flightNumber,
                        originIata = nextPlan.origin.iata,
                        destIata = nextPlan.dest.iata,
                        phase = initTel.phase,
                        remainingSec = initTel.remainingSec,
                        progressFraction = initTel.progress.toFloat().coerceIn(0f, 1f),
                        isHolding = false,
                        isDiverting = false,
                        inTransit = false,
                        legIndex = nextIdx,
                        totalLegs = nextSnapshot.plans.size,
                        seat = nextPlan.seat,
                        lang = st.lang,
                        executionState = FlightExecutionState.FLYING
                    )
                )
            }
        )

        _ui.update { cur ->
            val curAf = cur.activeFlight ?: return@update cur
            cur.copy(
                activeFlight = curAf.copy(
                    currentLegIndex = nextIdx,
                    elapsedSec = 0,
                    isHolding = false,
                    inTransit = false,
                    transitRemainingSec = 0,
                    transitTotalSec = 0,
                    telemetry = initTel,
                    cabinAudioOn = shouldAudio,
                    logs = updatedLogs,
                    executionState = FlightExecutionState.FLYING,
                    groundStopAirportIata = "",
                    groundStopIsTechStop = false,
                    boardingNotificationPosted = false
                )
            )
        }
        startFlightTicker()
    }

    /**
     * Safely exits from [FlightExecutionState.READY_FOR_BOARDING_IDLE] so the user can change
     * aircraft, plan a new flight, or wrap up their session.
     * Guarantees every completed preceding leg is persisted in Room BEFORE clearing the snapshot.
     */
    fun leaveGroundStopAndChangePlan() {
        val st = _ui.value
        val af = st.activeFlight ?: return
        if (af.executionState != FlightExecutionState.READY_FOR_BOARDING_IDLE) return
        val lang = st.lang

        flightTickerJob?.cancel()
        audioEngine.stopAmbience()
        serviceController.stop()
        serviceController.cancelArrivalNotification()
        serviceController.cancelBoardingReadyNotification()

        viewModelScope.launch {
            val snap = currentSnapshot ?: activeFlightStore.getSnapshot()
            val stopIata = af.groundStopAirportIata.ifBlank { af.activePlan.dest.iata }

            FlightTimerCoordinator.completionMutex.withLock {
                if (snap != null && snap.plans.isNotEmpty()) {
                    val lastCompletedIdx = snap.currentLegIndex.coerceIn(0, snap.plans.lastIndex)
                    val existingById = localDb.flightLogDao().getAll().associateBy { it.id }
                    for (idx in 0..lastCompletedIdx) {
                        val legPlan = snap.plans[idx]
                        val recId = FlightTimerEngine.deterministicRecordId(snap.sessionId, idx, isDiverting = false)
                        val existing = existingById[recId]
                        if (existing == null) {
                            val recordedWall = if (idx == lastCompletedIdx) {
                                max(legPlan.timeline.totalSec, af.totalWallTrackedSec)
                            } else {
                                legPlan.timeline.totalSec
                            }
                            val rec = FlightTimerEngine.buildFlightRecord(
                                sessionId = snap.sessionId,
                                legIndex = idx,
                                plan = legPlan,
                                actualWallSec = recordedWall,
                                status = "arrived",
                                lang = lang,
                                completedAtEpochMs = flightClock.nowEpochMs()
                            )
                            persistFlightRecordAndLockLocationSync(rec, legPlan.dest.iata)
                        } else if (idx == lastCompletedIdx && af.totalWallTrackedSec > existing.actualWallSec) {
                            val updated = existing.toModel().copy(actualWallSec = af.totalWallTrackedSec)
                            persistFlightRecordAndLockLocationSync(updated, legPlan.dest.iata)
                        }
                    }
                    profileStore.updateAccount { it.copy(currentAirport = stopIata, locationLocked = true) }
                }

                currentSnapshot = null
                activeFlightStore.clearSnapshot()
            }

            val db = _ui.value.db
            val stationedAirport = db?.airportByIata?.get(stopIata)
            val nextDest = if (db != null && stationedAirport != null) {
                if (_ui.value.dispatch.operationMode == OperationMode.CHARTER_PRIVATE) {
                    val fleet = _ui.value.dispatch.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
                    val compatAc = fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, stationedAirport) }
                    compatAc?.let {
                        AviationEngine.featuredDestinationsPrivate(db, stationedAirport.iata, it, _ui.value.dispatch.durationTargetMin, limit = 1)
                            .firstOrNull()?.dest
                    }
                } else if (_ui.value.dispatch.operationMode == OperationMode.AIR_FORCE) {
                    val fleet = _ui.value.dispatch.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
                    val compatAc = fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, stationedAirport) }
                    compatAc?.let {
                        AviationEngine.featuredDestinationsMilitary(db, stationedAirport.iata, it, _ui.value.dispatch.durationTargetMin, limit = 6)
                            .firstOrNull { f -> !f.isMilitaryMission }?.dest
                    }
                } else {
                    db.routes[stationedAirport.iata]?.keys
                        ?.mapNotNull { db.airportByIata[it] }
                        ?.maxByOrNull { it.hubScore }
                }
            } else null

            _ui.update {
                it.copy(
                    activeFlight = null,
                    activeTab = MainTab.DISPATCH,
                    dispatch = it.dispatch.copy(
                        origin = stationedAirport ?: it.dispatch.origin,
                        dest = nextDest ?: it.dispatch.dest,
                        focusGoal = ""
                    )
                )
            }
            refreshFeaturedDestinations()
            recomputeDispatchRoute()
        }
    }

    fun toggleHoldingPattern() {
        val st = _ui.value
        val af = st.activeFlight ?: return
        if (af.arrivalRecordPending != null || af.executionState != FlightExecutionState.FLYING) return
        val snap = currentSnapshot
        val projected = snap?.let { FlightTimerEngine.project(it, flightClock) }

        val nextHold = !af.isHolding
        val msg = if (st.lang == AppLang.EN) {
            if (nextHold) "Holding pattern — paused." else "Resuming flight."
        } else {
            if (nextHold) "進入等待航線，計時暫停。" else "恢復飛航。"
        }
        val updatedLogs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = nextHold)) + af.logs).take(30)

        if (snap != null && projected != null) {
            val reanchored = FlightTimerEngine.reanchor(
                snapshot = snap,
                projected = projected,
                clock = flightClock,
                isHolding = nextHold,
                logs = updatedLogs.toPersisted()
            )
            setAndPersistSnapshot(
                snapshot = reanchored,
                onPersisted = {
                    serviceController.startOrSync(FlightNotificationSummary.from(reanchored, projected))
                }
            )
        }

        _ui.update { cur ->
            val curAf = cur.activeFlight ?: return@update cur
            cur.copy(
                activeFlight = curAf.copy(
                    elapsedSec = projected?.elapsedSec ?: curAf.elapsedSec,
                    totalWallTrackedSec = projected?.totalWallTrackedSec ?: curAf.totalWallTrackedSec,
                    transitRemainingSec = projected?.transitRemainingSec ?: curAf.transitRemainingSec,
                    telemetry = projected?.telemetry ?: curAf.telemetry,
                    isHolding = nextHold,
                    logs = updatedLogs
                )
            )
        }
    }

    fun toggleGoalCompleted() {
        val nextGoalDone = !(_ui.value.activeFlight?.goalCompleted ?: return)
        currentSnapshot?.let { setAndPersistSnapshot(it.copy(goalCompleted = nextGoalDone)) }
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            st.copy(activeFlight = af.copy(goalCompleted = nextGoalDone))
        }
    }

    fun toggleAutoFollowPlane() {
        val nextFollow = !(_ui.value.activeFlight?.autoFollowPlane ?: return)
        currentSnapshot?.let { setAndPersistSnapshot(it.copy(autoFollowPlane = nextFollow)) }
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            st.copy(activeFlight = af.copy(autoFollowPlane = nextFollow))
        }
    }

    fun toggleInflightChime() {
        val nextChime = !(_ui.value.activeFlight?.chimeEnabled ?: return)
        currentSnapshot?.let { setAndPersistSnapshot(it.copy(chimeEnabled = nextChime)) }
        _ui.update { st ->
            val af = st.activeFlight ?: return@update st
            st.copy(activeFlight = af.copy(chimeEnabled = nextChime))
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
        currentSnapshot?.let { setAndPersistSnapshot(it.copy(cabinAudioOn = next)) }
        _ui.update { it.copy(activeFlight = af.copy(cabinAudioOn = next)) }
    }

    fun setCabinVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1f)
        audioEngine.setVolume(clamped)
        currentSnapshot?.let { setAndPersistSnapshot(it.copy(cabinVolume = clamped)) }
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
        val snap = currentSnapshot
        val projected = snap?.let { FlightTimerEngine.project(it, flightClock) }
        val trackedWallSec = projected?.totalWallTrackedSec ?: af.totalWallTrackedSec
        val sessionId = snap?.sessionId ?: flightClock.nowEpochMs()

        if (landImmediately) {
            flightTickerJob?.cancel()
            audioEngine.stopAmbience()
            serviceController.stop()
            val flownKm = max(10, (projected?.telemetry ?: af.telemetry).distanceFlownKm)
            val flownMin = max(1, (trackedWallSec / 60.0).roundToInt())
            val rec = FlightLogRecord(
                id = FlightTimerEngine.deterministicRecordId(sessionId, af.currentLegIndex, isDiverting = true),
                completedAtIso = Instant.ofEpochMilli(flightClock.nowEpochMs()).toString(),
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
                actualWallSec = trackedWallSec,
                distanceKm = flownKm,
                distanceNm = (flownKm * 0.539957).roundToInt(),
                speedMode = "緊急轉降",
                focusGoal = currentPlan.focusGoal,
                tagId = currentPlan.focusTag.id,
                tagLabel = currentPlan.focusTag.name,
                tagColor = currentPlan.focusTag.color,
                tagIcon = currentPlan.focusTag.icon,
                focusScore = 65,
                status = "diverted",
                operationMode = currentPlan.operationMode.id
            )
            persistFlightRecordAndLockLocation(rec, rec.destIata)
            if (snap != null && projected != null) {
                setAndPersistSnapshot(
                    FlightTimerEngine.reanchor(
                        snapshot = snap.copy(isDiverting = true, cabinAudioOn = false),
                        projected = projected,
                        clock = flightClock,
                        isHolding = false,
                        arrivalRecordPending = rec,
                        pendingFocusScore = 65
                    )
                )
            }
            _ui.update {
                it.copy(
                    activeFlight = af.copy(
                        totalWallTrackedSec = trackedWallSec,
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
        val curTel = projected?.telemetry ?: af.telemetry
        val virtualOrigin = currentPlan.origin.copy(
            lat = curTel.lat,
            lon = curTel.lon
        )
        val divertCorridor = AviationEngine.planCorridors(
            db, virtualOrigin, candidate.airport,
            cruiseKmh = currentPlan.aircraft.cruiseKmh
        ).first()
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
            focusGoal = currentPlan.focusGoal,
            operationMode = currentPlan.operationMode
        )
        val t0 = AviationEngine.computeTelemetry(divertPlan, divertPlan.timeline.taxiOutEnd)
        lastAnnouncedPhase = t0.phase
        lastAnnouncedWaypoint = null
        val msg = if (st.lang == AppLang.EN) {
            "PAN-PAN: Diverting to ${candidate.airport.iata} · ETA ${candidate.etaMin}m"
        } else {
            "緊急轉降：轉向 ${candidate.airport.iata}（${candidate.airport.displayCity(st.lang)}），約 ${candidate.etaMin} 分抵達。"
        }
        val updatedLogs = (listOf(FlightLogLine(currentZulu(), msg, isAlert = true)) + af.logs).take(30)

        val divertSnapshot = ActiveFlightSnapshot(
            sessionId = sessionId,
            plans = listOf(divertPlan),
            currentLegIndex = 0,
            baseElapsedSec = divertPlan.timeline.taxiOutEnd,
            baseTotalWallTrackedSec = trackedWallSec,
            baseTransitRemainingSec = 0,
            transitTotalSec = 0,
            isHolding = false,
            isDiverting = true,
            inTransit = false,
            anchorEpochMs = flightClock.nowEpochMs(),
            anchorRealtimeMs = flightClock.nowRealtimeMs(),
            anchorBootCount = flightClock.bootCount(),
            cabinAudioOn = af.cabinAudioOn,
            cabinVolume = af.cabinVolume,
            chimeEnabled = af.chimeEnabled,
            goalCompleted = af.goalCompleted,
            autoFollowPlane = af.autoFollowPlane,
            logs = updatedLogs.toPersisted(),
            languageCode = st.lang.code,
            arrivalRecordPending = null,
            pendingFocusScore = 65
        )
        setAndPersistSnapshot(
            snapshot = divertSnapshot,
            onPersisted = {
                serviceController.startOrSync(
                    FlightNotificationSummary(
                        flightNumber = divertPlan.flightNumber,
                        originIata = divertPlan.origin.iata,
                        destIata = divertPlan.dest.iata,
                        phase = t0.phase,
                        remainingSec = t0.remainingSec,
                        progressFraction = t0.progress.toFloat().coerceIn(0f, 1f),
                        isHolding = false,
                        isDiverting = true,
                        inTransit = false,
                        legIndex = 0,
                        totalLegs = 1,
                        seat = divertPlan.seat,
                        lang = st.lang
                    )
                )
            }
        )

        _ui.update {
            it.copy(
                activeFlight = af.copy(
                    plans = listOf(divertPlan),
                    currentLegIndex = 0,
                    elapsedSec = divertPlan.timeline.taxiOutEnd,
                    totalWallTrackedSec = trackedWallSec,
                    isDiverting = true,
                    isHolding = false,
                    inTransit = false,
                    transitRemainingSec = 0,
                    transitTotalSec = 0,
                    showDiversionSheet = false,
                    previewDivertTarget = candidate.airport,
                    telemetry = t0,
                    logs = updatedLogs,
                    executionState = FlightExecutionState.FLYING,
                    groundStopAirportIata = "",
                    groundStopIsTechStop = false,
                    boardingNotificationPosted = false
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
        // Live-patch already persisted record and pending snapshot
        if (rec != null) {
            val patched = rec.copy(focusScore = clamped)
            currentSnapshot?.let { snap ->
                setAndPersistSnapshot(
                    snap.copy(
                        arrivalRecordPending = patched,
                        pendingFocusScore = clamped
                    )
                )
            }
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

        flightTickerJob?.cancel()
        setAndPersistSnapshot(null)
        serviceController.stop()
        serviceController.cancelArrivalNotification()
        serviceController.cancelBoardingReadyNotification()
        persistFlightRecordAndLockLocation(scoredRecord, scoredRecord.destIata)

        val db = st.db
        val landedAirport = db?.airportByIata?.get(scoredRecord.destIata)
        val nextDest = if (db != null && landedAirport != null) {
            if (st.dispatch.operationMode == OperationMode.CHARTER_PRIVATE) {
                val fleet = st.dispatch.privateFleet.ifEmpty { AviationEngine.getPrivateFleet(db) }
                val compatAc = fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, landedAirport) }
                compatAc?.let {
                    AviationEngine.featuredDestinationsPrivate(db, landedAirport.iata, it, st.dispatch.durationTargetMin, limit = 1)
                        .firstOrNull()?.dest
                }
            } else if (st.dispatch.operationMode == OperationMode.AIR_FORCE) {
                val fleet = st.dispatch.militaryFleet.ifEmpty { AviationEngine.getMilitaryFleet(db) }
                val compatAc = fleet.firstOrNull { AviationEngine.isAircraftRunwayCompatible(it, landedAirport) }
                compatAc?.let {
                    AviationEngine.featuredDestinationsMilitary(db, landedAirport.iata, it, st.dispatch.durationTargetMin, limit = 6)
                        .firstOrNull { f -> !f.isMilitaryMission }?.dest
                }
            } else {
                db.routes[landedAirport.iata]?.keys
                    ?.mapNotNull { db.airportByIata[it] }
                    ?.maxByOrNull { it.hubScore }
            }
        } else null

        _ui.update {
            it.copy(
                activeFlight = null,
                activeTab = if (goToLogbook) MainTab.LOGBOOK else MainTab.DISPATCH,
                dispatch = it.dispatch.copy(
                    origin = landedAirport ?: it.dispatch.origin,
                    dest = nextDest ?: it.dispatch.dest,
                    activeMissionType = "",
                    focusGoal = ""
                )
            )
        }
        refreshFeaturedDestinations()
        recomputeDispatchRoute()
    }

    private suspend fun persistFlightRecordAndLockLocationSync(record: FlightLogRecord, landedIata: String) {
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

    private fun persistFlightRecordAndLockLocation(record: FlightLogRecord, landedIata: String) {
        viewModelScope.launch {
            persistFlightRecordAndLockLocationSync(record, landedIata)
        }
    }

    private fun setAndPersistSnapshot(
        snapshot: ActiveFlightSnapshot?,
        onPersisted: (() -> Unit)? = null
    ) {
        currentSnapshot = snapshot
        viewModelScope.launch {
            snapshotWriteMutex.withLock {
                val latest = currentSnapshot
                if (latest == null) {
                    activeFlightStore.clearSnapshot()
                } else {
                    activeFlightStore.saveSnapshot(latest)
                }
            }
            onPersisted?.invoke()
        }
    }

    private fun List<FlightLogLine>.toPersisted(): List<PersistedFlightLogLine> =
        map { PersistedFlightLogLine(it.zuluTime, it.message, it.isAlert) }

    private fun List<PersistedFlightLogLine>.toUiLogs(): List<FlightLogLine> =
        map { FlightLogLine(it.zuluTime, it.message, it.isAlert) }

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
            cloudRepo.recordFlightDeletion(id)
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
            if (_ui.value.hasCompletedOnboarding) {
                syncAccountIfSignedIn(updated)
            }
            currentSnapshot?.let { snap ->
                val updatedSnap = snap.copy(languageCode = lang.code)
                setAndPersistSnapshot(
                    snapshot = updatedSnap,
                    onPersisted = if (updatedSnap.arrivalRecordPending == null) {
                        {
                            FlightTimerEngine.project(updatedSnap, flightClock)?.let { projected ->
                                serviceController.startOrSync(FlightNotificationSummary.from(updatedSnap, projected))
                            }
                        }
                    } else null
                )
            }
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
            val existingIds = localDb.flightLogDao().getAll().map { it.id }
            cloudRepo.recordLogbookCleared(existingIds)
            localDb.flightLogDao().clearAll()
            _ui.value.cloudAuth.uid?.let { uid ->
                if (existingIds.isNotEmpty()) {
                    cloudRepo.deleteFlightLogsBatch(uid, existingIds)
                }
            }
            showToast(if (_ui.value.lang == AppLang.EN) "Logbook cleared" else "已清空日誌")
        }
    }

    fun factoryResetLocalData() {
        viewModelScope.launch {
            flightTickerJob?.cancel()
            audioEngine.stopAmbience()
            currentSnapshot = null
            activeFlightStore.clearSnapshot()
            serviceController.stop()
            serviceController.cancelArrivalNotification()
            serviceController.cancelBoardingReadyNotification()
            val existingIds = localDb.flightLogDao().getAll().map { it.id }
            cloudRepo.recordLogbookCleared(existingIds)
            localDb.flightLogDao().clearAll()
            _ui.value.cloudAuth.uid?.let { uid ->
                if (existingIds.isNotEmpty()) {
                    cloudRepo.deleteFlightLogsBatch(uid, existingIds)
                }
            }
            val fresh = PilotAccount(language = _ui.value.account.language)
            profileStore.saveAccount(fresh)
            val db = _ui.value.db
            val tpe = db?.airportByIata?.get("TPE")
            val nrt = db?.airportByIata?.get("NRT")
            _ui.update {
                it.copy(
                    activeFlight = null,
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
    // 3-Step Seat 31F Onboarding (Issue #15)
    // =========================================================================

    fun resetOnboardingForPreview() {
        viewModelScope.launch {
            profileStore.setOnboardingCompleted(false)
            _ui.update {
                it.copy(
                    hasCompletedOnboarding = false,
                    exploreSubView = ExploreSubView.HUB
                )
            }
        }
    }

    fun signInForOnboarding(
        activityContext: Context,
        onNewAccountReady: (suggestedPassengerName: String) -> Unit
    ) {
        if (_ui.value.isOnboardingAuthBusy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    isOnboardingAuthBusy = true,
                    cloudAuth = it.cloudAuth.copy(isSyncing = true)
                )
            }
            val result = GoogleAuthHelper.signInInteractive(activityContext)
            result.onSuccess { user ->
                val hasCloudData = cloudRepo.hasExistingCloudData(user.uid).getOrDefault(false)
                if (hasCloudData) {
                    // Returning cloud user: restore profile + logbook and skip Step 2 & 3 directly.
                    onAuthenticatedSession(user.uid, user.email, user.displayName, triggerSync = false)
                    val localAcc = profileStore.getAccount()
                    val localFlights = localDb.flightLogDao().getAll().map { it.toModel() }
                    val syncRes = cloudRepo.syncBidirectional(user.uid, localAcc, localFlights)
                    syncRes.onSuccess { (resolvedAcc, mergedFlights) ->
                        val preserved = resolvedAcc.copy(
                            themeId = localAcc.themeId,
                            appearanceMode = localAcc.appearanceMode
                        )
                        profileStore.saveAccount(preserved)
                        localDb.flightLogDao().upsertAll(mergedFlights.map { it.toEntity() })
                        profileStore.setOnboardingCompleted(true)
                        applyAccountToDispatch(preserved)
                        _ui.update {
                            it.copy(
                                hasCompletedOnboarding = true,
                                isOnboardingAuthBusy = false,
                                cloudAuth = it.cloudAuth.copy(
                                    isSyncing = false,
                                    lastSyncedLabel = currentZulu()
                                )
                            )
                        }
                        showToast(Strings.t(AppLang.fromCode(preserved.language), "settings.synced"))
                    }.onFailure {
                        // Sync failed temporarily; allow user to continue through Step 2 with prefilled name
                        _ui.update {
                            it.copy(
                                isOnboardingAuthBusy = false,
                                cloudAuth = it.cloudAuth.copy(isSyncing = false)
                            )
                        }
                        onNewAccountReady(OnboardingGeoCatalog.formatBoardingPassName(user.displayName))
                    }
                } else {
                    // Brand-new Google user: attach read-only session, defer Firestore write until Step 3 completion.
                    onAuthenticatedSession(user.uid, user.email, user.displayName, triggerSync = false)
                    _ui.update {
                        it.copy(
                            isOnboardingAuthBusy = false,
                            cloudAuth = it.cloudAuth.copy(isSyncing = false)
                        )
                    }
                    onNewAccountReady(OnboardingGeoCatalog.formatBoardingPassName(user.displayName))
                }
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        isOnboardingAuthBusy = false,
                        cloudAuth = it.cloudAuth.copy(isSyncing = false)
                    )
                }
                val cancelled = err is androidx.credentials.exceptions.GetCredentialCancellationException
                if (!cancelled) {
                    showToast(Strings.t(_ui.value.lang, "onboarding.googleUnavailable"))
                }
            }
        }
    }

    fun completeOnboarding(
        passengerName: String,
        homeBaseIata: String,
        themeId: String,
        defaultSeat: String,
        autoCabinAudio: Boolean,
        chimeEnabled: Boolean,
        language: AppLang
    ) {
        val db = _ui.value.db
        val cleanBase = homeBaseIata.trim().uppercase().take(3)
        val validBase = if (db == null || cleanBase in db.airportByIata) cleanBase else _ui.value.account.homeBase
        val cleanSeat = defaultSeat.trim().uppercase().ifBlank { "31F" }
        val cabin = when (cleanSeat) {
            "01A" -> "FIRST CLASS"
            "04K" -> "BUSINESS"
            else -> "ECONOMY"
        }
        val cleanPax = passengerName.trim().uppercase().ifBlank { "PILOT/31F" }.take(40)
        val fallbackDisplay = _ui.value.cloudAuth.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: cleanPax

        viewModelScope.launch {
            val updated = profileStore.updateAccount { acc ->
                acc.copy(
                    displayName = fallbackDisplay.take(40),
                    passengerName = cleanPax,
                    homeBase = validBase,
                    currentAirport = validBase,
                    locationLocked = false,
                    defaultSeat = cleanSeat,
                    defaultCabin = cabin,
                    themeId = themeId,
                    autoCabinAudio = autoCabinAudio,
                    chimeEnabled = chimeEnabled,
                    language = language.code
                )
            }
            profileStore.setOnboardingCompleted(true)
            applyAccountToDispatch(updated)
            _ui.update { it.copy(hasCompletedOnboarding = true) }
            syncAccountIfSignedIn(updated)
        }
    }

    private fun applyAccountToDispatch(acc: PilotAccount) {
        val db = _ui.value.db ?: return
        val originCode = if (acc.locationLocked) acc.currentAirport else acc.homeBase
        val orig = db.airportByIata[originCode]
            ?: db.airportByIata[acc.homeBase]
            ?: db.airportByIata["TPE"]
            ?: db.airports.firstOrNull()
        val destCode = if (orig?.iata == "TPE") "NRT" else {
            orig?.let { o ->
                db.routes[o.iata]?.keys
                    ?.mapNotNull { db.airportByIata[it] }
                    ?.maxByOrNull { it.hubScore }
                    ?.iata
            }
        }
        val dest = destCode?.let { db.airportByIata[it] }?.takeIf { it.iata != orig?.iata }

        _ui.update {
            it.copy(
                account = acc,
                dispatch = it.dispatch.copy(
                    origin = orig ?: it.dispatch.origin,
                    dest = dest ?: it.dispatch.dest,
                    selectedSeat = acc.defaultSeat
                )
            )
        }
        refreshFeaturedDestinations()
        recomputeDispatchRoute()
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
                val survivingCloud = cloudRepo.filterSurvivingFlights(cloudList)
                if (survivingCloud.isNotEmpty()) {
                    val localList = localDb.flightLogDao().getAll().map { it.toModel() }
                    val (merged, added) = BackupManager.mergeDedupe(localList, survivingCloud)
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

    internal fun attachAuthenticatedSessionForTest(
        uid: String,
        email: String? = null,
        displayName: String? = null,
        triggerSync: Boolean = false
    ) {
        onAuthenticatedSession(uid, email, displayName, triggerSync)
    }

    fun syncCloudNow() {
        val uid = _ui.value.cloudAuth.uid ?: return
        viewModelScope.launch {
            _ui.update { it.copy(cloudAuth = it.cloudAuth.copy(isSyncing = true)) }
            val localAcc = profileStore.getAccount()
            val localFlights = localDb.flightLogDao().getAll().map { it.toModel() }
            val res = cloudRepo.syncBidirectional(uid, localAcc, localFlights)
            res.onSuccess { (resolvedAcc, mergedFlights) ->
                val preserved = resolvedAcc.copy(
                    themeId = localAcc.themeId,
                    appearanceMode = localAcc.appearanceMode
                )
                profileStore.saveAccount(preserved)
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
        FlightTimerCoordinator.isViewModelActive.set(false)
        flightTickerJob?.cancel()
        cloudObserveJob?.cancel()
        featuredDestsJob?.cancel()
        dispatchRouteJob?.cancel()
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
                        audioEngine = CabinAudioEngine(appCtx),
                        activeFlightStore = ActiveFlightSnapshotStore(appCtx),
                        serviceController = AndroidFlightTimerServiceController(appCtx),
                        flightClock = SystemFlightClock(appCtx)
                    ) as T
                }
            }
    }
}
