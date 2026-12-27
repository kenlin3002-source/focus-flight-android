package com.example

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.timer.*
import com.example.ui.FocusFlightViewModel
import com.example.ui.MainTab
import com.example.ui.components.buildItineraryStripText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LandingGroundStopTest {

    private lateinit var context: Context
    private lateinit var roomDb: FocusFlightDatabase
    private lateinit var tempDir: File
    private lateinit var dsScope: CoroutineScope

    private class FakeFlightClock(
        var epochMs: Long = 1_767_000_000_000L,
        var realtimeMs: Long = 500_000L,
        var boot: Int = 7
    ) : FlightClock {
        override fun nowEpochMs(): Long = epochMs
        override fun nowRealtimeMs(): Long = realtimeMs
        override fun bootCount(): Int = boot

        fun advanceSec(sec: Long) {
            epochMs += sec * 1_000L
            realtimeMs += sec * 1_000L
        }
    }

    private class FakeServiceController : FlightTimerServiceController {
        val startedSummaries = mutableListOf<FlightNotificationSummary>()
        var stopCount = 0
        val postedArrivals = mutableListOf<FlightLogRecord>()
        val postedBoardingReady = mutableListOf<Triple<FlightPlan, String, Boolean>>()
        var cancelArrivalCount = 0
        var cancelBoardingReadyCount = 0

        override fun startOrSync(summary: FlightNotificationSummary) {
            startedSummaries.add(summary)
        }

        override fun stop() {
            stopCount += 1
        }

        override fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang) {
            postedArrivals.add(record)
        }

        override fun cancelArrivalNotification() {
            cancelArrivalCount += 1
        }

        override fun postBoardingReadyNotificationIfBackgrounded(
            nextPlan: FlightPlan,
            stopIata: String,
            isTechStop: Boolean,
            lang: AppLang
        ) {
            postedBoardingReady.add(Triple(nextPlan, stopIata, isTechStop))
        }

        override fun cancelBoardingReadyNotification() {
            cancelBoardingReadyCount += 1
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = File(context.cacheDir, "ground_stop_test_${UUID.randomUUID()}").apply { mkdirs() }
        dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        FlightTimerCoordinator.isViewModelActive.set(false)
        FlightTimerCoordinator.isAppInForeground.set(true)
    }

    @After
    fun teardown() {
        roomDb.close()
        dsScope.cancel()
        tempDir.deleteRecursively()
    }

    private fun createIsolatedStore(name: String = "gs_${UUID.randomUUID()}.preferences_pb"): ActiveFlightSnapshotStore {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dsScope,
            produceFile = { File(tempDir, name) }
        )
        return ActiveFlightSnapshotStore(dataStore)
    }

    private fun buildVm(
        store: ActiveFlightSnapshotStore,
        clock: FakeFlightClock,
        serviceCtrl: FakeServiceController,
        profileStore: ProfilePreferencesStore = ProfilePreferencesStore(context)
    ): FocusFlightViewModel = FocusFlightViewModel(
        appContext = context,
        aviationRepo = AviationRepository(context),
        localDb = roomDb,
        profileStore = profileStore,
        cloudRepo = CloudSyncRepository(context),
        audioEngine = CabinAudioEngine(),
        activeFlightStore = store,
        serviceController = serviceCtrl,
        flightClock = clock
    )

    private fun clearVm(vm: FocusFlightViewModel) {
        val clearMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
        clearMethod.isAccessible = true
        clearMethod.invoke(vm)
    }

    private fun sampleAirport(iata: String, city: String, lat: Double, lon: Double, tz: Double = 0.0) = Airport(
        iata = iata,
        name = "$city Intl",
        city = city,
        country = "Test",
        iso = "IS",
        region = "EU",
        lat = lat,
        lon = lon,
        tzOffset = tz,
        tzName = "UTC",
        hubScore = 85,
        size = 3,
        zh = city
    )

    private fun samplePlan(
        origin: Airport,
        dest: Airport,
        blockMin: Int,
        flightNumber: String,
        legIndex: Int,
        totalLegs: Int,
        layoverAfterMin: Int,
        mode: OperationMode = OperationMode.COMMERCIAL,
        isTechStopLeg: Boolean = false
    ): FlightPlan {
        val airline = if (mode == OperationMode.CHARTER_PRIVATE) {
            AviationEngine.PRIVATE_CHARTER_AIRLINE
        } else {
            Airline(
                iata = "BR", icao = "EVA", name = "EVA Air", zh = "長榮航空",
                iso = "TW", region = "EA", routeCount = 100, color = "#008855",
                fleet = listOf("B789"), intlCapable = true, alliance = "Star Alliance",
                ticketPrefix = "695", regPrefix = "B-"
            )
        }
        val aircraft = Aircraft(
            code = if (mode == OperationMode.CHARTER_PRIVATE) "G650" else "B789",
            name = if (mode == OperationMode.CHARTER_PRIVATE) "Gulfstream G650ER" else "Boeing 787-9",
            manufacturer = "Test",
            category = if (mode == OperationMode.CHARTER_PRIVATE) "business" else "widebody",
            categoryZh = if (mode == OperationMode.CHARTER_PRIVATE) "商務機" else "廣體",
            profileType = "b789",
            lengthScale = 1.0, hasWinglets = true, hasMask = false, enginesCount = 2,
            isProp = false, cruiseKmh = 905, cruiseKts = 488, mach = 0.85,
            cruiseAltFt = 41000, maxRangeKm = 13890, seats = "16", engines = "2x BR725",
            climbMin = 18, descentMin = 20, climbDistKm = 180, descentDistKm = 200
        )
        val corridor = AirwayCorridor(
            id = "GC", code = "DCT", name = "直飛大圓", nameEn = "Great Circle",
            type = "GC", desc = "Direct", descEn = "Direct", windMin = 0,
            waypoints = listOf(
                Waypoint(origin.iata, origin.name, origin.lat, origin.lon, "DEP", 0.0, 0.0),
                Waypoint(dest.iata, dest.name, dest.lat, dest.lon, "ARR", 3500.0, 1.0)
            ),
            totalKm = 3500, totalNm = 1890, greatCircleKm = 3500, detourPct = 0.0,
            isDefault = true, atsRouteString = "${origin.iata} DCT ${dest.iata}"
        )
        val sched = ScheduleSlot(flightNumber, "09:00", "12:00", 0, aircraft.code, "T1", "A1", true)
        return AviationEngine.buildFlightPlan(
            origin = origin,
            dest = dest,
            airline = airline,
            aircraft = aircraft,
            schedule = sched,
            seat = if (mode == OperationMode.CHARTER_PRIVATE) AviationEngine.PRIVATE_CHARTER_SEAT else "31F",
            corridor = corridor,
            baseBlockMin = blockMin,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Verify dual-track ground stop",
            legIndex = legIndex,
            totalLegs = totalLegs,
            layoverAfterMin = layoverAfterMin,
            operationMode = mode,
            isTechStopLeg = isTechStopLeg
        )
    }

    private suspend fun waitUntil(timeoutMs: Long = 10_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            delay(25L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    private fun twoLegTechStopPlans(): List<FlightPlan> {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23, 8.0)
        val kef = sampleAirport("KEF", "雷克雅維克", 63.98, -22.61, 0.0)
        val lhr = sampleAirport("LHR", "倫敦", 51.47, -0.45, 0.0)
        return listOf(
            samplePlan(
                origin = tpe, dest = kef, blockMin = 30, flightNumber = "N650TW",
                legIndex = 0, totalLegs = 2, layoverAfterMin = 35,
                mode = OperationMode.CHARTER_PRIVATE, isTechStopLeg = true
            ),
            samplePlan(
                origin = kef, dest = lhr, blockMin = 30, flightNumber = "N650TW",
                legIndex = 1, totalLegs = 2, layoverAfterMin = 0,
                mode = OperationMode.CHARTER_PRIVATE, isTechStopLeg = false
            )
        )
    }

    @Test
    fun `in-flight state ignores ground stop actions and keeps diversion-only discipline`() = runBlocking {
        val store = createIsolatedStore()
        val clock = FakeFlightClock()
        val serviceCtrl = FakeServiceController()
        val plans = twoLegTechStopPlans()
        val snap = ActiveFlightSnapshot(
            sessionId = 9001L,
            plans = plans,
            currentLegIndex = 0,
            baseElapsedSec = 600,
            baseTotalWallTrackedSec = 600,
            anchorEpochMs = clock.epochMs,
            anchorRealtimeMs = clock.realtimeMs,
            anchorBootCount = clock.boot,
            executionState = FlightExecutionState.FLYING
        )
        store.saveSnapshot(snap)

        val vm = buildVm(store, clock, serviceCtrl)
        waitUntil { !vm.ui.value.isLoadingDb && vm.ui.value.activeFlight != null }
        assertEquals(FlightExecutionState.FLYING, vm.ui.value.activeFlight!!.executionState)

        // All ground stop actions must be strict no-ops while airborne
        vm.deplaneAndRest()
        vm.returnOnboardFromRest()
        vm.boardNextLegFromIdle()
        vm.leaveGroundStopAndChangePlan()
        delay(120L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val after = vm.ui.value.activeFlight!!
        assertEquals(FlightExecutionState.FLYING, after.executionState)
        assertFalse(after.inTransit)
        assertEquals(0, after.groundStopRemainingSec)
        assertNotNull(store.getSnapshot())
        clearVm(vm)
    }

    @Test
    fun `onboard ground stop counts refueling countdown toward focus and smoothly rolls into leg 2`() {
        val plans = twoLegTechStopPlans() // Leg 0: 1800s, KEF Tech Stop: 2100s, Leg 1: 1800s
        val snap = ActiveFlightSnapshot(
            sessionId = 9002L,
            plans = plans,
            anchorEpochMs = 1_700_000_000_000L,
            anchorRealtimeMs = 100_000L,
            anchorBootCount = 3
        )

        // +35m (2100s): Leg 0 arrived, 30m (1800s) left in KEF tech stop, 300s counted in focus!
        val duringStop = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 2_100_000L, snap.anchorRealtimeMs + 2_100_000L, 3
        )!!
        assertEquals(FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS, duringStop.executionState)
        assertTrue(duringStop.inTransit)
        assertEquals("KEF", duringStop.groundStopAirportIata)
        assertTrue(duringStop.groundStopIsTechStop)
        assertEquals(1800, duringStop.groundStopRemainingSec)
        assertEquals(2100, duringStop.groundStopTotalSec)
        assertEquals(2100, duringStop.totalWallTrackedSec)
        assertEquals(1, duringStop.completedIntermediateLegs.size)
        assertEquals(1800, duringStop.completedIntermediateLegs.first().actualWallSec)
        assertFalse(duringStop.groundStopReadyTriggered)
        assertFalse(duringStop.finalLegArrived)

        // +70m (4200s): 35m tech stop finished and smoothly pushed back 5m (300s) into Leg 1!
        val midLeg2 = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 4_200_000L, snap.anchorRealtimeMs + 4_200_000L, 3
        )!!
        assertEquals(FlightExecutionState.FLYING, midLeg2.executionState)
        assertFalse(midLeg2.inTransit)
        assertTrue(midLeg2.nextLegAutoBoarded)
        assertEquals(1, midLeg2.currentLegIndex)
        assertEquals(300, midLeg2.elapsedSec)
        assertEquals(4200, midLeg2.totalWallTrackedSec)
        assertFalse(midLeg2.finalLegArrived)
    }

    @Test
    fun `deplaned rest excludes rest time from focus, keeps timer running, parks idle without penalty, and allows pushback`() = runBlocking {
        val store = createIsolatedStore()
        val clock = FakeFlightClock()
        val serviceCtrl = FakeServiceController()
        val plans = twoLegTechStopPlans()

        // Start already landed at KEF in GROUND_STOP_ONBOARD_FOCUS (Leg 0 = 1800s done, 2100s tech stop)
        val initialSnap = ActiveFlightSnapshot(
            sessionId = 9003L,
            plans = plans,
            currentLegIndex = 0,
            baseElapsedSec = plans[0].timeline.totalSec,
            baseTotalWallTrackedSec = 1800,
            baseTransitRemainingSec = 2100,
            transitTotalSec = 2100,
            inTransit = true,
            anchorEpochMs = clock.epochMs,
            anchorRealtimeMs = clock.realtimeMs,
            anchorBootCount = clock.boot,
            executionState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS,
            baseGroundStopRemainingSec = 2100,
            groundStopTotalSec = 2100,
            groundStopAirportIata = "KEF",
            groundStopIsTechStop = true,
            languageCode = "zh-Hant"
        )
        store.saveSnapshot(initialSnap)

        val vm1 = buildVm(store, clock, serviceCtrl)
        waitUntil { !vm1.ui.value.isLoadingDb && vm1.ui.value.activeFlight != null }

        // Stay onboard 5 minutes -> counts toward focus (1800 -> 2100)
        clock.advanceSec(300L)
        vm1.deplaneAndRest()
        waitUntil { store.getSnapshot()?.executionState == FlightExecutionState.GROUND_STOP_DEPLANED_REST }

        val restStartAf = vm1.ui.value.activeFlight!!
        assertEquals(FlightExecutionState.GROUND_STOP_DEPLANED_REST, restStartAf.executionState)
        assertEquals(2100, restStartAf.totalWallTrackedSec)
        assertEquals(1800, restStartAf.groundStopRemainingSec)

        // Advance 10m while resting -> countdown ticks down (1800 -> 1200), focus time FROZEN at 2100!
        clock.advanceSec(600L)
        val midRestProj = FlightTimerEngine.project(store.getSnapshot()!!, clock)!!
        assertEquals(FlightExecutionState.GROUND_STOP_DEPLANED_REST, midRestProj.executionState)
        assertEquals(1200, midRestProj.groundStopRemainingSec)
        assertEquals(2100, midRestProj.totalWallTrackedSec)
        assertFalse(midRestProj.finalLegArrived)

        // Simulate app killed and backgrounded past the end of refueling (+2 hours!)
        clearVm(vm1)
        FlightTimerCoordinator.isAppInForeground.set(false)
        clock.advanceSec(7_200L)

        val vm2 = buildVm(store, clock, serviceCtrl)
        waitUntil { !vm2.ui.value.isLoadingDb && vm2.ui.value.activeFlight != null }
        val idleAf = vm2.ui.value.activeFlight!!
        assertEquals(FlightExecutionState.READY_FOR_BOARDING_IDLE, idleAf.executionState)
        assertEquals(0, idleAf.currentLegIndex)
        assertEquals(2100, idleAf.totalWallTrackedSec) // zero rest time added!
        assertEquals(0, idleAf.groundStopRemainingSec)
        assertFalse(idleAf.inTransit)
        assertNull(idleAf.arrivalRecordPending) // zero forced start, zero penalty!
        assertEquals("KEF", idleAf.groundStopAirportIata)
        assertEquals(1, serviceCtrl.postedBoardingReady.size)
        assertEquals("KEF", serviceCtrl.postedBoardingReady.first().second)
        assertTrue(serviceCtrl.postedBoardingReady.first().third)

        // Kill & reopen 3 hours later -> stays READY_FOR_BOARDING_IDLE and NEVER posts duplicate notification
        clearVm(vm2)
        clock.advanceSec(10_800L)
        val vm3 = buildVm(store, clock, serviceCtrl)
        waitUntil { !vm3.ui.value.isLoadingDb && vm3.ui.value.activeFlight != null }
        assertEquals(FlightExecutionState.READY_FOR_BOARDING_IDLE, vm3.ui.value.activeFlight!!.executionState)
        assertEquals(2100, vm3.ui.value.activeFlight!!.totalWallTrackedSec)
        assertEquals(1, serviceCtrl.postedBoardingReady.size)

        // User chooses to board next leg -> pushes back cleanly into Leg 1 preserving 2100s focus!
        FlightTimerCoordinator.isAppInForeground.set(true)
        vm3.boardNextLegFromIdle()
        waitUntil { store.getSnapshot()?.executionState == FlightExecutionState.FLYING }
        val leg2Af = vm3.ui.value.activeFlight!!
        assertEquals(1, leg2Af.currentLegIndex)
        assertEquals(0, leg2Af.elapsedSec)
        assertEquals(2100, leg2Af.totalWallTrackedSec)
        assertEquals(FlightExecutionState.FLYING, leg2Af.executionState)
        assertFalse(leg2Af.inTransit)
        clearVm(vm3)
    }

    @Test
    fun `return onboard from deplaned rest resumes focus counting for remaining ground stop`() = runBlocking {
        val store = createIsolatedStore()
        val clock = FakeFlightClock()
        val serviceCtrl = FakeServiceController()
        val plans = twoLegTechStopPlans()

        store.saveSnapshot(
            ActiveFlightSnapshot(
                sessionId = 9004L,
                plans = plans,
                currentLegIndex = 0,
                baseElapsedSec = plans[0].timeline.totalSec,
                baseTotalWallTrackedSec = 1800,
                baseTransitRemainingSec = 1800,
                transitTotalSec = 2100,
                inTransit = true,
                anchorEpochMs = clock.epochMs,
                anchorRealtimeMs = clock.realtimeMs,
                anchorBootCount = clock.boot,
                executionState = FlightExecutionState.GROUND_STOP_DEPLANED_REST,
                baseGroundStopRemainingSec = 1800,
                groundStopTotalSec = 2100,
                groundStopAirportIata = "KEF",
                groundStopIsTechStop = true
            )
        )

        val vm = buildVm(store, clock, serviceCtrl)
        waitUntil { !vm.ui.value.isLoadingDb && vm.ui.value.activeFlight != null }

        // Rest 10m -> countdown 1800 -> 1200, focus still 1800
        clock.advanceSec(600L)
        vm.returnOnboardFromRest()
        waitUntil { store.getSnapshot()?.executionState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS }

        assertEquals(1800, vm.ui.value.activeFlight!!.totalWallTrackedSec)
        assertEquals(1200, vm.ui.value.activeFlight!!.groundStopRemainingSec)

        // Stay onboard 5m -> focus resumes counting (1800 -> 2100)!
        clock.advanceSec(300L)
        val proj = FlightTimerEngine.project(store.getSnapshot()!!, clock)!!
        assertEquals(FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS, proj.executionState)
        assertEquals(900, proj.groundStopRemainingSec)
        assertEquals(2100, proj.totalWallTrackedSec)
        clearVm(vm)
    }

    @Test
    fun `leaving READY_FOR_BOARDING_IDLE guarantees leg 1 focus record is safely saved in Room before clearing snapshot`() = runBlocking {
        val store = createIsolatedStore()
        val clock = FakeFlightClock()
        val serviceCtrl = FakeServiceController()
        val plans = twoLegTechStopPlans()
        val profileStore = ProfilePreferencesStore(context)

        // Deliberately do NOT pre-insert Leg 0 into Room to prove leaveGroundStopAndChangePlan() is crash-safe
        store.saveSnapshot(
            ActiveFlightSnapshot(
                sessionId = 9005L,
                plans = plans,
                currentLegIndex = 0,
                baseElapsedSec = plans[0].timeline.totalSec,
                baseTotalWallTrackedSec = 2100, // 1800s flight + 300s onboard tech stop focus
                baseTransitRemainingSec = 0,
                transitTotalSec = 0,
                inTransit = false,
                anchorEpochMs = clock.epochMs,
                anchorRealtimeMs = clock.realtimeMs,
                anchorBootCount = clock.boot,
                executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                baseGroundStopRemainingSec = 0,
                groundStopTotalSec = 2100,
                groundStopAirportIata = "KEF",
                groundStopIsTechStop = true,
                boardingNotificationPosted = true
            )
        )

        val vm = buildVm(store, clock, serviceCtrl, profileStore)
        waitUntil { !vm.ui.value.isLoadingDb && vm.ui.value.activeFlight != null }
        assertEquals(0, roomDb.flightLogDao().getAll().size)

        vm.leaveGroundStopAndChangePlan()
        waitUntil { store.getSnapshot() == null && vm.ui.value.activeFlight == null }

        val logs = roomDb.flightLogDao().getAll()
        assertEquals("Leg 1 must be safely persisted before clearing snapshot", 1, logs.size)
        val leg0 = logs.first()
        assertEquals("fl_9005_l0", leg0.id)
        assertEquals("TPE", leg0.originIata)
        assertEquals("KEF", leg0.destIata)
        assertEquals("arrived", leg0.status)
        assertEquals(2100, leg0.actualWallSec)
        assertEquals(MainTab.DISPATCH, vm.ui.value.activeTab)
        assertEquals("KEF", profileStore.getAccount().currentAirport)
        assertTrue(profileStore.getAccount().locationLocked)
        clearVm(vm)
    }

    @Test
    fun `ActiveFlightSnapshot backward compatibility deserializes legacy JSON without ground stop fields and round-trips all 3 states`() {
        val store = createIsolatedStore()
        val plans = twoLegTechStopPlans()
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        // 1. Legacy JSON lacking all new #24 fields while inTransit = true
        val fullBase = ActiveFlightSnapshot(
            sessionId = 9006L,
            plans = plans,
            currentLegIndex = 0,
            baseElapsedSec = 1800,
            baseTotalWallTrackedSec = 1800,
            baseTransitRemainingSec = 1500,
            transitTotalSec = 2100,
            inTransit = true,
            anchorEpochMs = 1_700_000_000_000L,
            anchorRealtimeMs = 10_000L,
            anchorBootCount = 2
        )
        val encodedObj: JsonObject = json.parseToJsonElement(json.encodeToString(fullBase)).jsonObject
        val strippedLegacy = buildJsonObject {
            encodedObj.forEach { (k, v) ->
                if (k !in setOf(
                        "executionState",
                        "baseGroundStopRemainingSec",
                        "groundStopTotalSec",
                        "groundStopAirportIata",
                        "groundStopIsTechStop",
                        "boardingNotificationPosted"
                    )
                ) {
                    put(k, v)
                }
            }
        }
        val decodedLegacy = store.decodeSnapshotForTest(strippedLegacy.toString())
        assertNotNull("Legacy snapshot JSON must deserialize cleanly", decodedLegacy)
        assertEquals(FlightExecutionState.FLYING, decodedLegacy!!.executionState)
        assertEquals(FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS, decodedLegacy.resolvedExecutionState)

        val projectedLegacy = FlightTimerEngine.project(
            decodedLegacy, decodedLegacy.anchorEpochMs + 300_000L, decodedLegacy.anchorRealtimeMs + 300_000L, 2
        )!!
        assertEquals(FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS, projectedLegacy.executionState)
        assertEquals(1200, projectedLegacy.groundStopRemainingSec)
        assertEquals(2100, projectedLegacy.totalWallTrackedSec)
        assertEquals("KEF", projectedLegacy.groundStopAirportIata)
        assertTrue(projectedLegacy.groundStopIsTechStop)

        // 2. Round-trip all three ground-stop states explicitly
        listOf(
            FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS,
            FlightExecutionState.GROUND_STOP_DEPLANED_REST,
            FlightExecutionState.READY_FOR_BOARDING_IDLE
        ).forEach { state ->
            val snap = fullBase.copy(
                executionState = state,
                inTransit = state != FlightExecutionState.READY_FOR_BOARDING_IDLE,
                baseGroundStopRemainingSec = if (state == FlightExecutionState.READY_FOR_BOARDING_IDLE) 0 else 1500,
                groundStopTotalSec = if (state == FlightExecutionState.READY_FOR_BOARDING_IDLE) 0 else 2100,
                groundStopAirportIata = "KEF",
                groundStopIsTechStop = true,
                boardingNotificationPosted = state == FlightExecutionState.READY_FOR_BOARDING_IDLE
            )
            val rt = store.decodeSnapshotForTest(store.encodeSnapshotForTest(snap))
            assertEquals(snap, rt)
        }
    }

    @Test
    fun `unified boarding pass itinerary strip and ground stop notifications format cleanly`() {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23, 8.0)
        val hkg = sampleAirport("HKG", "香港", 22.31, 113.91, 8.0)
        val dxb = sampleAirport("DXB", "杜拜", 25.25, 55.36, 4.0)
        val lhr = sampleAirport("LHR", "倫敦", 51.47, -0.45, 0.0)

        val direct = listOf(samplePlan(tpe, lhr, 780, "BR 067", 0, 1, 0))
        assertEquals("TPE → LHR · 直飛 13h 00m", buildItineraryStripText(direct, AppLang.ZH_HANT))
        assertEquals("TPE → LHR · NONSTOP 13h 00m", buildItineraryStripText(direct, AppLang.EN))

        val techPlans = twoLegTechStopPlans()
        assertEquals("TPE → KEF · TECH STOP 35m → LHR", buildItineraryStripText(techPlans, AppLang.ZH_HANT))
        assertEquals("TPE → KEF · TECH STOP 35m → LHR", buildItineraryStripText(techPlans, AppLang.EN))

        val twoStop = listOf(
            samplePlan(tpe, hkg, 110, "BR 867", 0, 3, 65),
            samplePlan(hkg, dxb, 520, "EK 381", 1, 3, 80),
            samplePlan(dxb, lhr, 460, "EK 001", 2, 3, 0)
        )
        assertEquals("TPE → HKG · 轉機 1h 05m → DXB · 轉機 1h 20m → LHR", buildItineraryStripText(twoStop, AppLang.ZH_HANT))
        assertEquals("TPE → HKG · LAYOVER 1h 05m → DXB · LAYOVER 1h 20m → LHR", buildItineraryStripText(twoStop, AppLang.EN))

        // Ground-stop ongoing notification formatting
        val restSummary = FlightNotificationSummary(
            flightNumber = "N650TW",
            originIata = "TPE",
            destIata = "KEF",
            phase = FlightPhase.TRANSIT,
            remainingSec = 1500,
            progressFraction = 0.25f,
            inTransit = true,
            legIndex = 0,
            totalLegs = 2,
            lang = AppLang.ZH_HANT,
            executionState = FlightExecutionState.GROUND_STOP_DEPLANED_REST,
            groundStopAirportIata = "KEF",
            groundStopIsTechStop = true
        )
        val (_, restBodyZh) = FlightTimerNotification.formatOngoingContent(restSummary)
        assertTrue(restBodyZh.contains("KEF") && restBodyZh.contains("下機休息") && restBodyZh.contains("25:00"))

        val (_, focusBodyEn) = FlightTimerNotification.formatOngoingContent(
            restSummary.copy(
                executionState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS,
                lang = AppLang.EN
            )
        )
        assertTrue(focusBodyEn.contains("KEF") && focusBodyEn.contains("Tech Stop") && focusBodyEn.contains("25:00"))

        // Boarding ready notification formatting
        val (readyTitleZh, readyBodyZh) = FlightTimerNotification.formatBoardingReadyContent(
            nextPlan = techPlans[1], stopIata = "KEF", isTechStop = true, lang = AppLang.ZH_HANT
        )
        assertTrue(readyTitleZh.contains("KEF") && readyTitleZh.contains("技術加油"))
        assertTrue(readyBodyZh.contains("KEF → LHR") && readyBodyZh.contains("N650TW"))

        val (readyTitleEn, readyBodyEn) = FlightTimerNotification.formatBoardingReadyContent(
            nextPlan = techPlans[1], stopIata = "KEF", isTechStop = false, lang = AppLang.EN
        )
        assertTrue(readyTitleEn.contains("KEF") && readyTitleEn.contains("layover", ignoreCase = true))
        assertTrue(readyBodyEn.contains("KEF → LHR") && readyBodyEn.contains("no penalty"))
    }
}
