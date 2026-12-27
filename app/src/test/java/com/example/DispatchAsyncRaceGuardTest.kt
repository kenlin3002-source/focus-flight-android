package com.example

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.timer.ActiveFlightSnapshotStore
import com.example.timer.FlightNotificationSummary
import com.example.timer.FlightTimerServiceController
import com.example.timer.SystemFlightClock
import com.example.ui.FocusFlightViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DispatchAsyncRaceGuardTest {

    private val noOpService = object : FlightTimerServiceController {
        override fun startOrSync(summary: FlightNotificationSummary) = Unit
        override fun stop() = Unit
        override fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang) = Unit
        override fun cancelArrivalNotification() = Unit
    }

    private suspend fun withTestViewModel(
        durationDebounceMs: Long = 60L,
        block: suspend (FocusFlightViewModel) -> Unit
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val profileFile = File(context.cacheDir, "race_profile_${UUID.randomUUID()}.preferences_pb")
        val snapFile = File(context.cacheDir, "race_snap_${UUID.randomUUID()}.preferences_pb")
        val profileDs = PreferenceDataStoreFactory.create(scope = dsScope) { profileFile }
        val snapDs = PreferenceDataStoreFactory.create(scope = dsScope) { snapFile }
        val profileStore = ProfilePreferencesStore(context, dataStoreOverride = profileDs)
        profileStore.saveAccount(PilotAccount(homeBase = "TPE", currentAirport = "TPE", locationLocked = false))
        profileStore.setOnboardingCompleted(true)

        val vm = FocusFlightViewModel(
            appContext = context,
            aviationRepo = AviationRepository(context),
            localDb = roomDb,
            profileStore = profileStore,
            cloudRepo = CloudSyncRepository(context),
            audioEngine = CabinAudioEngine(),
            activeFlightStore = ActiveFlightSnapshotStore(snapDs),
            serviceController = noOpService,
            flightClock = SystemFlightClock(context),
            computeDispatcher = Dispatchers.Default,
            durationDebounceMs = durationDebounceMs
        )
        try {
            val deadline = System.currentTimeMillis() + 10_000L
            while (!vm.ui.value.isCoreReady && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Expected ViewModel core DB ready", vm.ui.value.isCoreReady)
            block(vm)
        } finally {
            val clearMethod = androidx.lifecycle.ViewModel::class.java.getDeclaredMethod("onCleared")
            clearMethod.isAccessible = true
            clearMethod.invoke(vm)
            roomDb.close()
            dsScope.cancel()
            profileFile.delete()
            snapFile.delete()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            delay(15)
        }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
    }

    @Test
    fun `rapid setDurationTarget updates UI value immediately and applies only latest featured destinations`() = runBlocking {
        withTestViewModel(durationDebounceMs = 60L) { vm ->
            val db = vm.ui.value.db!!
            val orig = vm.ui.value.dispatch.origin!!
            assertEquals("TPE", orig.iata)

            // Simulate rapid 60fps slider dragging across many duration stops
            val sequence = listOf(45, 90, 150, 240, 360, 480, 720, 60)
            sequence.forEach { vm.setDurationTarget(it) }

            // UI duration value MUST update synchronously without waiting for debounce or background scan
            assertEquals(60, vm.ui.value.dispatch.durationTargetMin)

            val expected = AviationEngine.featuredDestinations(db, orig.iata, 60, limit = 12)
                .map { "${it.origin.iata}-${it.dest.iata}-${it.viaIata}" }

            waitUntil {
                vm.ui.value.dispatch.featuredDests.map { "${it.origin.iata}-${it.dest.iata}-${it.viaIata}" } == expected
            }

            // Hold briefly to ensure no stale in-flight computation overwrites the latest 60m result
            delay(150)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150))
            assertEquals(60, vm.ui.value.dispatch.durationTargetMin)
            assertEquals(
                expected,
                vm.ui.value.dispatch.featuredDests.map { "${it.origin.iata}-${it.dest.iata}-${it.viaIata}" }
            )
        }
    }

    @Test
    fun `rapid setDestination cancels stale route computations and applies only latest destination`() = runBlocking {
        withTestViewModel { vm ->
            val db = vm.ui.value.db!!
            val lax = db.airportByIata["LAX"]!!
            val lhr = db.airportByIata["LHR"]!!
            val sin = db.airportByIata["SIN"]!!
            val hkg = db.airportByIata["HKG"]!!

            // Fire multiple heavy route searches back-to-back
            vm.setDestination(lax)
            vm.setDestination(lhr)
            vm.setDestination(sin)
            vm.setDestination(hkg)

            // Destination state updates immediately
            assertEquals("HKG", vm.ui.value.dispatch.dest?.iata)

            waitUntil {
                val itins = vm.ui.value.dispatch.itineraries
                itins.isNotEmpty() && itins.all { it.legs.last().dest.iata == "HKG" }
            }

            // Wait briefly and verify no slower LAX/LHR/SIN scan landed afterwards
            delay(200)
            shadowOf(Looper.getMainLooper()).idle()

            val finalDispatch = vm.ui.value.dispatch
            assertEquals("HKG", finalDispatch.dest?.iata)
            assertTrue("Expected non-empty itineraries for TPE -> HKG", finalDispatch.itineraries.isNotEmpty())
            assertTrue(
                "All itineraries must end at latest destination HKG",
                finalDispatch.itineraries.all { it.legs.last().dest.iata == "HKG" }
            )
            assertTrue("Expected corridors computed for TPE -> HKG", finalDispatch.corridors.isNotEmpty())
        }
    }

    @Test
    fun `rapid operation mode switches only apply latest mode result`() = runBlocking {
        withTestViewModel { vm ->
            val db = vm.ui.value.db!!
            val nrt = db.airportByIata["NRT"]!!

            vm.setOperationMode(OperationMode.CHARTER_PRIVATE)
            vm.setOperationMode(OperationMode.AIR_FORCE)
            vm.setOperationMode(OperationMode.COMMERCIAL)
            vm.setDestination(nrt)

            assertEquals(OperationMode.COMMERCIAL, vm.ui.value.dispatch.operationMode)

            waitUntil {
                val d = vm.ui.value.dispatch
                d.operationMode == OperationMode.COMMERCIAL &&
                    d.itineraries.isNotEmpty() &&
                    d.itineraries.all { it.operationMode == OperationMode.COMMERCIAL && it.legs.last().dest.iata == "NRT" }
            }

            delay(200)
            shadowOf(Looper.getMainLooper()).idle()

            val finalDispatch = vm.ui.value.dispatch
            assertEquals(OperationMode.COMMERCIAL, finalDispatch.operationMode)
            assertNotEquals(AviationEngine.AIR_FORCE_IATA, finalDispatch.selectedCarrierCode)
            assertNotEquals(AviationEngine.PRIVATE_CHARTER_IATA, finalDispatch.selectedCarrierCode)
            assertTrue(finalDispatch.itineraries.all { it.legs.last().dest.iata == "NRT" })
        }
    }
}
