package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.timer.*
import com.example.ui.FocusFlightViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FlightTimerPersistenceTest {

    private lateinit var context: Context
    private lateinit var roomDb: FocusFlightDatabase
    private lateinit var tempDir: File
    private lateinit var dsScope: CoroutineScope

    private class FakeFlightClock(
        var epochMs: Long = 1_767_000_000_000L,
        var realtimeMs: Long = 500_000L,
        var boot: Int = 5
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
        var cancelArrivalCount = 0
        val postedBoardingReady = mutableListOf<Triple<FlightPlan, String, Boolean>>()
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
        tempDir = File(context.cacheDir, "timer_test_${UUID.randomUUID()}").apply { mkdirs() }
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

    private fun createIsolatedStore(name: String = "timer_${UUID.randomUUID()}.preferences_pb"): ActiveFlightSnapshotStore {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dsScope,
            produceFile = { File(tempDir, name) }
        )
        return ActiveFlightSnapshotStore(dataStore)
    }

    private fun sampleAirport(iata: String, city: String, lat: Double, lon: Double, tz: Double = 8.0) = Airport(
        iata = iata,
        name = "$city Intl",
        city = city,
        country = "Test",
        iso = "TW",
        region = "EA",
        lat = lat,
        lon = lon,
        tzOffset = tz,
        tzName = "UTC",
        hubScore = 90,
        size = 3,
        zh = city
    )

    private fun samplePlan(
        origin: Airport,
        dest: Airport,
        blockMin: Int,
        flightNumber: String = "BR 198",
        legIndex: Int = 0,
        totalLegs: Int = 1,
        layoverAfterMin: Int = 0
    ): FlightPlan {
        val airline = Airline(
            iata = "BR", icao = "EVA", name = "EVA Air", zh = "長榮航空",
            iso = "TW", region = "EA", routeCount = 100, color = "#008855",
            fleet = listOf("B789"), intlCapable = true, alliance = "Star Alliance",
            ticketPrefix = "695", regPrefix = "B-"
        )
        val aircraft = Aircraft(
            code = "B789", name = "Boeing 787-9", manufacturer = "Boeing",
            category = "widebody", categoryZh = "廣體", profileType = "b789",
            lengthScale = 1.0, hasWinglets = true, hasMask = false, enginesCount = 2,
            isProp = false, cruiseKmh = 905, cruiseKts = 488, mach = 0.85,
            cruiseAltFt = 39000, maxRangeKm = 14000, seats = "304", engines = "2x GEnx",
            climbMin = 18, descentMin = 20, climbDistKm = 180, descentDistKm = 200
        )
        val corridor = AirwayCorridor(
            id = "GC", code = "DCT", name = "直飛大圓", nameEn = "Great Circle",
            type = "GC", desc = "Direct", descEn = "Direct", windMin = 0,
            waypoints = listOf(
                Waypoint(origin.iata, origin.name, origin.lat, origin.lon, "DEP", 0.0, 0.0),
                Waypoint(dest.iata, dest.name, dest.lat, dest.lon, "ARR", 1800.0, 1.0)
            ),
            totalKm = 1800, totalNm = 972, greatCircleKm = 1800, detourPct = 0.0,
            isDefault = true, atsRouteString = "${origin.iata} DCT ${dest.iata}"
        )
        val sched = ScheduleSlot(flightNumber, "08:50", "13:15", 0, "B789", "T2", "C3", true)
        return AviationEngine.buildFlightPlan(
            origin = origin,
            dest = dest,
            airline = airline,
            aircraft = aircraft,
            schedule = sched,
            seat = "31F",
            corridor = corridor,
            baseBlockMin = blockMin,
            focusTag = PilotAccount.DefaultTags.first(),
            focusGoal = "Finish architecture spec",
            legIndex = legIndex,
            totalLegs = totalLegs,
            layoverAfterMin = layoverAfterMin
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

    @Test
    fun `snapshot JSON round-trip and DataStore persistence preserve full FlightPlan and flags`() {
        runBlocking {
        val store = createIsolatedStore()
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23, 8.0)
        val nrt = sampleAirport("NRT", "東京", 35.76, 140.39, 9.0)
        val plan = samplePlan(tpe, nrt, blockMin = 180)

        val snap = ActiveFlightSnapshot(
            sessionId = 1_767_000_000_000L,
            plans = listOf(plan),
            currentLegIndex = 0,
            baseElapsedSec = 420,
            baseTotalWallTrackedSec = 420,
            isHolding = true,
            isDiverting = false,
            inTransit = false,
            anchorEpochMs = 1_767_000_420_000L,
            anchorRealtimeMs = 920_000L,
            anchorBootCount = 3,
            cabinAudioOn = true,
            cabinVolume = 0.65f,
            chimeEnabled = false,
            goalCompleted = true,
            autoFollowPlane = true,
            logs = listOf(PersistedFlightLogLine("08:00Z", "Boarding complete.")),
            languageCode = "en"
        )

        store.saveSnapshot(snap)
        val loaded = store.getSnapshot()
        assertNotNull(loaded)
        assertEquals(snap, loaded)
        assertEquals("31F", loaded!!.plans.first().seat)
        assertEquals(plan.pnr, loaded.plans.first().pnr)
        assertEquals(plan.corridor.atsRouteString, loaded.plans.first().corridor.atsRouteString)

        // Notification prompt flag persists independently
        assertFalse(store.hasPromptedNotificationPermission())
        store.markNotificationPermissionPrompted()
        assertTrue(store.hasPromptedNotificationPermission())

        store.clearSnapshot()
        assertNull(store.getSnapshot())
        // Clearing flight snapshot must NOT reset notification prompted preference
        assertTrue(store.hasPromptedNotificationPermission())
        }
    }

    @Test
    fun `projection uses monotonic clock within same boot and falls back to wall clock across reboot`() {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23, 8.0)
        val nrt = sampleAirport("NRT", "東京", 35.76, 140.39, 9.0)
        val plan = samplePlan(tpe, nrt, blockMin = 60)

        val snap = ActiveFlightSnapshot(
            sessionId = 100L,
            plans = listOf(plan),
            anchorEpochMs = 1_700_000_000_000L,
            anchorRealtimeMs = 200_000L,
            anchorBootCount = 12
        )

        // Same boot: monotonic +15m, even if wall clock was manually shifted backward by 2 hours!
        val sameBootProj = FlightTimerEngine.project(
            snapshot = snap,
            nowEpochMs = snap.anchorEpochMs - 7_200_000L,
            nowRealtimeMs = snap.anchorRealtimeMs + 900_000L,
            currentBootCount = 12
        )!!
        assertTrue(sameBootProj.usedMonotonicClock)
        assertEquals(900, sameBootProj.elapsedSec)
        assertEquals(900, sameBootProj.totalWallTrackedSec)
        assertFalse(sameBootProj.finalLegArrived)

        // Reboot detected (bootCount incremented & elapsedRealtime reset): falls back to wall clock (+25m)
        val rebootProj = FlightTimerEngine.project(
            snapshot = snap,
            nowEpochMs = snap.anchorEpochMs + 1_500_000L,
            nowRealtimeMs = 15_000L,
            currentBootCount = 13
        )!!
        assertFalse(rebootProj.usedMonotonicClock)
        assertEquals(1500, rebootProj.elapsedSec)
        assertEquals(1500, rebootProj.totalWallTrackedSec)
        assertEquals(FlightPhase.CRUISE, rebootProj.currentPhase)
    }

    @Test
    fun `holding pattern freezes elapsed and wall time across arbitrary background intervals`() {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23)
        val nrt = sampleAirport("NRT", "東京", 35.76, 140.39)
        val plan = samplePlan(tpe, nrt, blockMin = 45)

        val snap = ActiveFlightSnapshot(
            sessionId = 200L,
            plans = listOf(plan),
            baseElapsedSec = 600,
            baseTotalWallTrackedSec = 600,
            isHolding = true,
            anchorEpochMs = 1_700_000_000_000L,
            anchorRealtimeMs = 100_000L,
            anchorBootCount = 4
        )

        val proj = FlightTimerEngine.project(
            snapshot = snap,
            nowEpochMs = snap.anchorEpochMs + 3_600_000L,
            nowRealtimeMs = snap.anchorRealtimeMs + 3_600_000L,
            currentBootCount = 4
        )!!
        assertEquals(0, proj.deltaSecApplied)
        assertEquals(600, proj.elapsedSec)
        assertEquals(600, proj.totalWallTrackedSec)
        assertFalse(proj.finalLegArrived)
    }

    @Test
    fun `multi-leg connecting flight rolls cleanly through layover, leg 2, and caps wall time at touchdown`() {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23, 8.0)
        val nrt = sampleAirport("NRT", "東京", 35.76, 140.39, 9.0)
        val sfo = sampleAirport("SFO", "舊金山", 37.62, -122.38, -8.0)

        // Leg 0: 30m (1800s) + 15m layover (900s), Leg 1: 30m (1800s) -> total 4500s
        val leg0 = samplePlan(tpe, nrt, blockMin = 30, flightNumber = "BR 198", legIndex = 0, totalLegs = 2, layoverAfterMin = 15)
        val leg1 = samplePlan(nrt, sfo, blockMin = 30, flightNumber = "NH 008", legIndex = 1, totalLegs = 2, layoverAfterMin = 0)
        val snap = ActiveFlightSnapshot(
            sessionId = 300L,
            plans = listOf(leg0, leg1),
            anchorEpochMs = 1_700_000_000_000L,
            anchorRealtimeMs = 50_000L,
            anchorBootCount = 2
        )

        // A. Reopened at +35m (2100s): Leg 0 arrived, 10m (600s) remaining in transit layover
        val duringLayover = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 2_100_000L, snap.anchorRealtimeMs + 2_100_000L, 2
        )!!
        assertEquals(1, duringLayover.completedIntermediateLegs.size)
        assertEquals(0, duringLayover.completedIntermediateLegs.first().legIndex)
        assertEquals(1800, duringLayover.completedIntermediateLegs.first().actualWallSec)
        assertTrue(duringLayover.inTransit)
        assertEquals(600, duringLayover.transitRemainingSec)
        assertEquals(FlightPhase.TRANSIT, duringLayover.currentPhase)
        assertFalse(duringLayover.finalLegArrived)

        // B. Reopened at +55m (3300s): Layover done, 10m (600s) into Leg 1
        val midLeg2 = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 3_300_000L, snap.anchorRealtimeMs + 3_300_000L, 2
        )!!
        assertEquals(1, midLeg2.completedIntermediateLegs.size)
        assertFalse(midLeg2.inTransit)
        assertEquals(1, midLeg2.currentLegIndex)
        assertEquals(600, midLeg2.elapsedSec)
        assertEquals(3300, midLeg2.totalWallTrackedSec)
        assertFalse(midLeg2.finalLegArrived)

        // C. Reopened 4 hours later (14400s): all legs completed, wall time capped at exact 4500s
        val hoursLater = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 14_400_000L, snap.anchorRealtimeMs + 14_400_000L, 2
        )!!
        assertEquals(1, hoursLater.completedIntermediateLegs.size)
        assertTrue(hoursLater.finalLegArrived)
        assertEquals(1, hoursLater.currentLegIndex)
        assertEquals(1800, hoursLater.elapsedSec)
        assertEquals(4500, hoursLater.totalWallTrackedSec)
        assertEquals(snap.anchorEpochMs + 4_500_000L, hoursLater.finalArrivedAtEpochMs)
    }

    @Test
    fun `diverting snapshot restores diversion progress and terminates on alternate touchdown`() {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23)
        val oka = sampleAirport("OKA", "那霸", 26.20, 127.65)
        val divertPlan = samplePlan(tpe, oka, blockMin = 20, flightNumber = "BR 198")

        val snap = ActiveFlightSnapshot(
            sessionId = 400L,
            plans = listOf(divertPlan),
            baseElapsedSec = 300,
            baseTotalWallTrackedSec = 1200,
            isDiverting = true,
            anchorEpochMs = 1_700_000_000_000L,
            anchorRealtimeMs = 80_000L,
            anchorBootCount = 9
        )

        val midDivert = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 600_000L, snap.anchorRealtimeMs + 600_000L, 9
        )!!
        assertEquals(900, midDivert.elapsedSec)
        assertEquals(1800, midDivert.totalWallTrackedSec)
        assertFalse(midDivert.finalLegArrived)

        val landedDivert = FlightTimerEngine.project(
            snap, snap.anchorEpochMs + 3_000_000L, snap.anchorRealtimeMs + 3_000_000L, 9
        )!!
        assertTrue(landedDivert.finalLegArrived)
        assertEquals(1200, landedDivert.elapsedSec)
        // Remaining 900s in divert plan added to prior 1200s = 2100s (capped!)
        assertEquals(2100, landedDivert.totalWallTrackedSec)
        assertTrue(landedDivert.completedIntermediateLegs.isEmpty())
    }

    @Test
    fun `ViewModel cold restart restores active flight, holding state, and idempotent offline landing`() {
        runBlocking {
        val store = createIsolatedStore()
        val clock = FakeFlightClock()
        val serviceCtrl = FakeServiceController()
        val profileStore = ProfilePreferencesStore(context)

        fun buildVm(): FocusFlightViewModel = FocusFlightViewModel(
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

        // 1. Start flight on ViewModel #1
        val vm1 = buildVm()
        waitUntil { !vm1.ui.value.isLoadingDb && vm1.ui.value.dispatch.itineraries.isNotEmpty() }
        vm1.openBoardingPassSheet()
        waitUntil { vm1.ui.value.dispatch.boardingPassPlans.isNotEmpty() }
        val expectedFlightNumber = vm1.ui.value.dispatch.boardingPassPlans.first().flightNumber
        val expectedDestIata = vm1.ui.value.dispatch.boardingPassPlans.first().dest.iata
        val totalLegSec = vm1.ui.value.dispatch.boardingPassPlans.first().timeline.totalSec

        vm1.boardAndDepart()
        waitUntil { store.getSnapshot() != null && serviceCtrl.startedSummaries.isNotEmpty() }
        assertTrue(vm1.ui.value.isFlying)

        // 2. Simulate OS kill of ViewModel #1 & 15 minutes elapsed offline
        val clearMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
        clearMethod.isAccessible = true
        clearMethod.invoke(vm1)

        clock.advanceSec(900L) // +15m
        val startsBeforeRestore = serviceCtrl.startedSummaries.size

        // 3. Cold launch ViewModel #2 -> must auto-restore at +15m & re-sync ForegroundService
        val vm2 = buildVm()
        waitUntil { !vm2.ui.value.isLoadingDb }
        val restored = vm2.ui.value.activeFlight
        assertNotNull("Expected active flight to be restored automatically", restored)
        assertEquals(expectedFlightNumber, restored!!.activePlan.flightNumber)
        assertTrue("Expected elapsedSec >= 900, got ${restored.elapsedSec}", restored.elapsedSec >= 900)
        assertTrue("Expected ForegroundService re-synced on restore", serviceCtrl.startedSummaries.size > startsBeforeRestore)

        // 4. Pause (Holding) -> kill ViewModel #2 -> advance 20m -> cold launch ViewModel #3
        vm2.toggleHoldingPattern()
        waitUntil { store.getSnapshot()?.isHolding == true }
        val pausedElapsed = store.getSnapshot()!!.baseElapsedSec
        clearMethod.invoke(vm2)

        clock.advanceSec(1_200L) // +20m while paused
        val vm3 = buildVm()
        waitUntil { !vm3.ui.value.isLoadingDb }
        val restoredHold = vm3.ui.value.activeFlight!!
        assertTrue("Holding state must persist across process restart", restoredHold.isHolding)
        assertEquals("Elapsed time must not advance while holding", pausedElapsed, restoredHold.elapsedSec)

        // 5. Resume -> kill ViewModel #3 -> advance past landing -> cold launch ViewModel #4
        vm3.toggleHoldingPattern()
        waitUntil { store.getSnapshot()?.isHolding == false }
        clearMethod.invoke(vm3)

        clock.advanceSec(totalLegSec.toLong() + 3_600L) // 1 hour after landing
        val vm4 = buildVm()
        waitUntil { !vm4.ui.value.isLoadingDb }
        val landedAf = vm4.ui.value.activeFlight!!
        val landedRecord = landedAf.arrivalRecordPending
        assertNotNull("Expected arrival certificate dialog state after offline touchdown", landedRecord)
        assertEquals(expectedDestIata, landedRecord!!.destIata)
        assertEquals("arrived", landedRecord.status)
        assertEquals("Offline landing must persist exactly 1 Room record", 1, roomDb.flightLogDao().getAll().size)

        // 6. Kill again while on arrival dialog -> recreate ViewModel #5 -> STILL exactly 1 Room record (idempotent!)
        clearMethod.invoke(vm4)
        val vm5 = buildVm()
        waitUntil { !vm5.ui.value.isLoadingDb }
        assertNotNull(vm5.ui.value.activeFlight?.arrivalRecordPending)
        assertEquals("Repeated restart on arrival dialog must not duplicate logs", 1, roomDb.flightLogDao().getAll().size)

        // 7. Confirm arrival -> snapshot cleared, activeFlight cleared, service stopped
        val stopsBeforeConfirm = serviceCtrl.stopCount
        vm5.confirmArrival(goToLogbook = false)
        waitUntil { store.getSnapshot() == null }
        assertFalse(vm5.ui.value.isFlying)
        assertTrue(serviceCtrl.stopCount > stopsBeforeConfirm)
        clearMethod.invoke(vm5)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `notification formatting covers bilingual states and FlightTimerService handles start and stop safely without permission`() {
        val cruiseSummary = FlightNotificationSummary(
            flightNumber = "BR 198",
            originIata = "TPE",
            destIata = "NRT",
            phase = FlightPhase.CRUISE,
            remainingSec = 3665,
            progressFraction = 0.45f,
            lang = AppLang.ZH_HANT
        )
        val (zhTitle, zhBody) = FlightTimerNotification.formatOngoingContent(cruiseSummary)
        assertEquals("BR 198 · TPE → NRT", zhTitle)
        assertTrue(zhBody.contains("高空巡航") && zhBody.contains("01:01:05"))

        val (enTitle, enBody) = FlightTimerNotification.formatOngoingContent(
            cruiseSummary.copy(isHolding = true, totalLegs = 2, legIndex = 0, lang = AppLang.EN)
        )
        assertEquals("BR 198 · TPE → NRT (1/2)", enTitle)
        assertTrue(enBody.contains("Paused") && enBody.contains("01:01:05"))

        val (_, divertBody) = FlightTimerNotification.formatOngoingContent(
            cruiseSummary.copy(isDiverting = true, phase = FlightPhase.DESCENT, lang = AppLang.ZH_HANT)
        )
        assertTrue(divertBody.contains("轉降中") && divertBody.contains("進場下降"))

        val (_, transitBody) = FlightTimerNotification.formatOngoingContent(
            cruiseSummary.copy(inTransit = true, phase = FlightPhase.TRANSIT, lang = AppLang.EN)
        )
        assertTrue(transitBody.contains("Layover") && transitBody.contains("NRT"))

        // Start & stop FlightTimerService in Robolectric without POST_NOTIFICATIONS granted -> zero crash
        val serviceController = Robolectric.buildService(FlightTimerService::class.java).create()
        val service = serviceController.get()
        val startIntent = Intent(context, FlightTimerService::class.java).apply {
            action = FlightTimerService.ACTION_START_OR_SYNC
            putExtra(FlightTimerService.EXTRA_FLIGHT_NUMBER, "BR 198")
            putExtra(FlightTimerService.EXTRA_ORIGIN_IATA, "TPE")
            putExtra(FlightTimerService.EXTRA_DEST_IATA, "NRT")
            putExtra(FlightTimerService.EXTRA_PHASE_CODE, FlightPhase.CRUISE.code)
            putExtra(FlightTimerService.EXTRA_REMAINING_SEC, 1800)
            putExtra(FlightTimerService.EXTRA_PROGRESS, 0.5f)
            putExtra(FlightTimerService.EXTRA_SEAT, "31F")
            putExtra(FlightTimerService.EXTRA_LANG_CODE, "zh-Hant")
        }
        val startResult = service.onStartCommand(startIntent, 0, 1)
        assertEquals(android.app.Service.START_STICKY, startResult)

        // Verify low-distraction ongoing channel & arrival channel were registered
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ongoingChannel = nm.getNotificationChannel(FlightTimerNotification.CHANNEL_ONGOING)
        val arrivalChannel = nm.getNotificationChannel(FlightTimerNotification.CHANNEL_ARRIVAL)
        assertNotNull(ongoingChannel)
        assertNotNull(arrivalChannel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, ongoingChannel.importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, arrivalChannel.importance)

        val stopIntent = Intent(context, FlightTimerService::class.java).apply {
            action = FlightTimerService.ACTION_STOP
        }
        val stopResult = service.onStartCommand(stopIntent, 0, 2)
        assertEquals(android.app.Service.START_NOT_STICKY, stopResult)
        serviceController.destroy()
    }
}
