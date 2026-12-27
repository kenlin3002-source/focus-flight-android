package com.example

import android.app.AlarmManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.media.AudioManager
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServiceAudioAndNotificationTest {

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

    private class TrackingServiceController : FlightTimerServiceController {
        var stopCount = 0
        var cancelArrivalCount = 0
        var cancelBoardingReadyCount = 0

        override fun startOrSync(summary: FlightNotificationSummary) {}
        override fun stop() { stopCount += 1 }
        override fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang) {}
        override fun cancelArrivalNotification() { cancelArrivalCount += 1 }
        override fun cancelBoardingReadyNotification() { cancelBoardingReadyCount += 1 }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = File(context.cacheDir, "pr3_test_${UUID.randomUUID()}").apply { mkdirs() }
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

    private fun sampleAirport(iata: String, city: String, lat: Double, lon: Double) = Airport(
        iata = iata,
        name = "$city Intl",
        city = city,
        country = "Test",
        iso = "TW",
        region = "EA",
        lat = lat,
        lon = lon,
        tzOffset = 8.0,
        tzName = "UTC",
        hubScore = 90,
        size = 3,
        zh = city
    )

    private fun samplePlan(origin: Airport, dest: Airport, blockMin: Int = 120): FlightPlan {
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
        val sched = ScheduleSlot("BR 198", "08:50", "13:15", 0, "B789", "T2", "C3", true)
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
            focusGoal = "PR-3 verification"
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
    fun `notification signature stays stable across per-second ticks and changes on phase, hold, leg, or anchor shifts`() {
        val tpe = sampleAirport("TPE", "台北", 25.08, 121.23)
        val nrt = sampleAirport("NRT", "東京", 35.76, 140.39)
        val plan = samplePlan(tpe, nrt, blockMin = 120)

        val clock = FakeFlightClock(epochMs = 1_767_000_000_000L, realtimeMs = 500_000L, boot = 5)
        // Start well into CRUISE so 10 consecutive seconds stay in the same phase
        val cruiseStartSec = plan.timeline.totalSec / 2
        val snap = ActiveFlightSnapshot(
            sessionId = clock.epochMs,
            plans = listOf(plan),
            currentLegIndex = 0,
            baseElapsedSec = cruiseStartSec,
            baseTotalWallTrackedSec = cruiseStartSec,
            anchorEpochMs = clock.epochMs,
            anchorRealtimeMs = clock.realtimeMs,
            anchorBootCount = clock.boot
        )

        val firstProjected = FlightTimerEngine.project(snap, clock)!!
        val firstSummary = FlightNotificationSummary.from(snap, firstProjected)
        val firstSig = FlightTimerNotification.notificationSignature(firstSummary)
        assertTrue("Expected active countdown chronometer anchor", firstSummary.isActivelyCountingDown)
        assertTrue(firstSummary.targetEndEpochMs > clock.epochMs)

        // Advance 10 individual seconds: remainingSec changes every second, but signature MUST NOT change
        for (i in 1..10) {
            clock.advanceSec(1L)
            val tickProj = FlightTimerEngine.project(snap, clock)!!
            val tickSummary = FlightNotificationSummary.from(snap, tickProj)
            assertEquals(firstSummary.remainingSec - i, tickSummary.remainingSec)
            assertEquals(firstSummary.targetEndEpochMs, tickSummary.targetEndEpochMs)
            assertEquals(
                "Notification signature must stay identical across per-second tick #$i",
                firstSig,
                FlightTimerNotification.notificationSignature(tickSummary)
            )
        }

        // Verify native chronometer is enabled on ongoing notification when actively counting down
        val ongoingNotif = FlightTimerNotification.buildOngoingNotification(context, firstSummary)
        assertEquals(firstSummary.targetEndEpochMs, ongoingNotif.`when`)
        assertTrue(ongoingNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false))
        assertTrue(ongoingNotif.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false))

        // Phase change MUST change signature
        val descentSig = FlightTimerNotification.notificationSignature(
            firstSummary.copy(phase = FlightPhase.DESCENT)
        )
        assertNotEquals(firstSig, descentSig)

        // Holding (paused) MUST change signature and disable chronometer
        val pausedSummary = firstSummary.copy(isHolding = true, targetEndEpochMs = 0L)
        val pausedSig = FlightTimerNotification.notificationSignature(pausedSummary)
        assertNotEquals(firstSig, pausedSig)
        val pausedNotif = FlightTimerNotification.buildOngoingNotification(context, pausedSummary)
        assertFalse(pausedNotif.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false))

        // Execution state / leg / target-end anchor changes MUST change signature
        assertNotEquals(
            firstSig,
            FlightTimerNotification.notificationSignature(
                firstSummary.copy(executionState = FlightExecutionState.GROUND_STOP_DEPLANED_REST)
            )
        )
        assertNotEquals(
            firstSig,
            FlightTimerNotification.notificationSignature(firstSummary.copy(legIndex = 1, totalLegs = 2))
        )
        assertNotEquals(
            firstSig,
            FlightTimerNotification.notificationSignature(
                firstSummary.copy(targetEndEpochMs = firstSummary.targetEndEpochMs + 15_000L)
            )
        )
    }

    @Test
    fun `FlightTimerService schedules and cancels AlarmManager wakeup safely without exact alarm permission`() {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)

        val targetEpoch = System.currentTimeMillis() + 600_000L
        val serviceController = Robolectric.buildService(FlightTimerService::class.java).create()
        val service = serviceController.get()

        val startIntent = Intent(context, FlightTimerService::class.java).apply {
            action = FlightTimerService.ACTION_START_OR_SYNC
            putExtra(FlightTimerService.EXTRA_FLIGHT_NUMBER, "BR 198")
            putExtra(FlightTimerService.EXTRA_ORIGIN_IATA, "TPE")
            putExtra(FlightTimerService.EXTRA_DEST_IATA, "NRT")
            putExtra(FlightTimerService.EXTRA_PHASE_CODE, FlightPhase.CRUISE.code)
            putExtra(FlightTimerService.EXTRA_REMAINING_SEC, 600)
            putExtra(FlightTimerService.EXTRA_PROGRESS, 0.5f)
            putExtra(FlightTimerService.EXTRA_TARGET_END_EPOCH_MS, targetEpoch)
        }
        service.onStartCommand(startIntent, 0, 1)
        assertTrue(
            "Expected wakeup alarm scheduled for active countdown",
            shadowAlarm.scheduledAlarms.isNotEmpty()
        )
        @Suppress("DEPRECATION")
        assertEquals(targetEpoch, shadowAlarm.scheduledAlarms.last().triggerAtTime)

        // Stopping service must cancel wakeup alarm
        val stopIntent = Intent(context, FlightTimerService::class.java).apply {
            action = FlightTimerService.ACTION_STOP
        }
        service.onStartCommand(stopIntent, 0, 2)
        assertTrue(
            "Expected wakeup alarm cancelled on service stop",
            shadowAlarm.scheduledAlarms.isEmpty()
        )
        serviceController.destroy()
    }

    @Test
    fun `factoryResetLocalData cancels boarding-ready notification alongside arrival notification`() {
        runBlocking {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { File(tempDir, "reset_test_${UUID.randomUUID()}.preferences_pb") }
            )
            val serviceCtrl = TrackingServiceController()
            val vm = FocusFlightViewModel(
                appContext = context,
                aviationRepo = AviationRepository(context),
                localDb = roomDb,
                profileStore = ProfilePreferencesStore(context),
                cloudRepo = CloudSyncRepository(context),
                audioEngine = CabinAudioEngine(),
                activeFlightStore = ActiveFlightSnapshotStore(dataStore),
                serviceController = serviceCtrl,
                flightClock = FakeFlightClock()
            )
            waitUntil { !vm.ui.value.isLoadingDb }

            val beforeStop = serviceCtrl.stopCount
            val beforeArrivalCancel = serviceCtrl.cancelArrivalCount
            val beforeBoardingCancel = serviceCtrl.cancelBoardingReadyCount

            vm.factoryResetLocalData()
            waitUntil { serviceCtrl.cancelBoardingReadyCount > beforeBoardingCancel }

            assertTrue(serviceCtrl.stopCount > beforeStop)
            assertTrue(serviceCtrl.cancelArrivalCount > beforeArrivalCancel)
            assertTrue(serviceCtrl.cancelBoardingReadyCount > beforeBoardingCancel)

            val clearMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
            clearMethod.isAccessible = true
            clearMethod.invoke(vm)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `CabinAudioEngine handles AudioFocus duck and loss, ACTION_AUDIO_BECOMING_NOISY, chime cleanup, and scope cancel`() {
        val ambienceStarted = CountDownLatch(1)
        val ambienceStopped = CountDownLatch(1)
        val ambienceReleased = CountDownLatch(1)
        val chimeStarted = CountDownLatch(1)
        val chimeStopped = CountDownLatch(1)
        val chimeReleased = CountDownLatch(1)

        val engine = CabinAudioEngine(
            context = context,
            ambienceTrackFactory = {
                object : CabinAudioEngine.AudioTrackHandle {
                    override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int) {
                        Thread.sleep(10L)
                    }
                    override fun play() { ambienceStarted.countDown() }
                    override fun stop() { ambienceStopped.countDown() }
                    override fun release() { ambienceReleased.countDown() }
                }
            },
            chimeTrackFactory = { _, _ ->
                object : CabinAudioEngine.AudioTrackHandle {
                    override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int) {}
                    override fun play() { chimeStarted.countDown() }
                    override fun stop() { chimeStopped.countDown() }
                    override fun release() { chimeReleased.countDown() }
                }
            }
        )

        // 1. Start ambience -> acquires AudioFocus and registers ACTION_AUDIO_BECOMING_NOISY
        engine.startAmbience()
        assertTrue("Ambience track should start playing", ambienceStarted.await(3, TimeUnit.SECONDS))
        assertTrue(engine.isPlayingAmbience)
        assertTrue(engine.hasAudioFocus)
        assertTrue(engine.isNoisyReceiverRegistered)

        // 2. Transient duck -> ducks without stopping playback, regains cleanly
        engine.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(engine.isDuckingAmbience)
        assertTrue(engine.isPlayingAmbience)

        engine.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(engine.isDuckingAmbience)
        assertTrue(engine.isPlayingAmbience)

        // 3. Transient loss -> pauses ambience, keeps focus, resumes on AUDIOFOCUS_GAIN
        engine.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(engine.isPlayingAmbience)
        assertTrue(engine.hasAudioFocus)
        assertFalse(engine.isNoisyReceiverRegistered)

        engine.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(engine.isPlayingAmbience)
        assertTrue(engine.isNoisyReceiverRegistered)

        // 4. ACTION_AUDIO_BECOMING_NOISY broadcast -> auto-pauses and unregisters receiver
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Expected ambience paused on ACTION_AUDIO_BECOMING_NOISY", engine.isPlayingAmbience)
        assertFalse(engine.isNoisyReceiverRegistered)
        assertFalse(engine.hasAudioFocus)

        // 5. Chime cancellation -> track.stop() and track.release() MUST still execute in finally
        engine.playSeatbeltChime(doubleTone = true)
        assertTrue("Chime should start playing", chimeStarted.await(3, TimeUnit.SECONDS))

        // Cancel immediately via release() while chime delay is still active
        engine.release()
        assertTrue("Chime track.stop() must run on cancellation", chimeStopped.await(3, TimeUnit.SECONDS))
        assertTrue("Chime track.release() must run on cancellation", chimeReleased.await(3, TimeUnit.SECONDS))
        assertFalse("Internal CoroutineScope must be cancelled on release()", engine.isScopeActive)
        assertTrue("Ambience track.stop() must have been invoked", ambienceStopped.await(3, TimeUnit.SECONDS))
        assertTrue("Ambience track.release() must have been invoked", ambienceReleased.await(3, TimeUnit.SECONDS))
    }

    @Test
    fun `CabinAudioEngine releases chime AudioTrack even when play throws exception`() {
        val stopCount = AtomicInteger(0)
        val releaseLatch = CountDownLatch(1)

        val engine = CabinAudioEngine(
            context = null,
            ambienceTrackFactory = { error("unused") },
            chimeTrackFactory = { _, _ ->
                object : CabinAudioEngine.AudioTrackHandle {
                    override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int) {}
                    override fun play() { throw IllegalStateException("simulated audio device failure") }
                    override fun stop() { stopCount.incrementAndGet() }
                    override fun release() { releaseLatch.countDown() }
                }
            }
        )

        engine.playSeatbeltChime(doubleTone = false)
        assertTrue("Chime track.release() must run even if play() throws", releaseLatch.await(3, TimeUnit.SECONDS))
        assertEquals(1, stopCount.get())
        engine.release()
        assertFalse(engine.isScopeActive)
    }
}
