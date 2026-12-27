package com.example

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.CabinAudioEngine
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.timer.ActiveFlightSnapshotStore
import com.example.timer.FlightClock
import com.example.timer.FlightNotificationSummary
import com.example.timer.FlightTimerServiceController
import com.example.ui.FocusFlightViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
class CloudSyncAndPolishTest {

    private lateinit var context: Context
    private lateinit var roomDb: FocusFlightDatabase
    private lateinit var tempDir: File
    private lateinit var dsScope: CoroutineScope

    private class NoOpServiceController : FlightTimerServiceController {
        override fun startOrSync(summary: FlightNotificationSummary) = Unit
        override fun stop() = Unit
        override fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang) = Unit
        override fun cancelArrivalNotification() = Unit
        override fun postBoardingReadyNotificationIfBackgrounded(
            nextPlan: FlightPlan,
            stopIata: String,
            isTechStop: Boolean,
            lang: AppLang
        ) = Unit
        override fun cancelBoardingReadyNotification() = Unit
    }

    private class StaticClock : FlightClock {
        override fun nowEpochMs(): Long = 1_767_000_000_000L
        override fun nowRealtimeMs(): Long = 500_000L
        override fun bootCount(): Int = 1
    }

    private class FakeCloudSyncRepository(
        context: Context,
        var remoteAccount: PilotAccount? = null,
        var remoteFlights: MutableList<FlightLogRecord> = mutableListOf()
    ) : CloudSyncRepository(context) {
        val observedStream = MutableSharedFlow<List<FlightLogRecord>>(replay = 1)
        val deletedSingleIds = mutableListOf<String>()
        val deletedBatchIds = mutableListOf<List<String>>()
        var syncCallCount = 0

        override fun observeCloudFlights(uid: String): Flow<List<FlightLogRecord>> = observedStream

        override suspend fun deleteFlightLog(uid: String, flightId: String): Result<Unit> {
            deletedSingleIds.add(flightId)
            return Result.success(Unit)
        }

        override suspend fun deleteFlightLogsBatch(uid: String, flightIds: Collection<String>): Result<Unit> {
            deletedBatchIds.add(flightIds.toList())
            return Result.success(Unit)
        }

        override suspend fun syncBidirectional(
            uid: String,
            localAccount: PilotAccount,
            localFlights: List<FlightLogRecord>
        ): Result<Pair<PilotAccount, List<FlightLogRecord>>> {
            syncCallCount += 1
            val plan = CloudSyncPlanner.planFlightSync(
                localFlights = localFlights,
                cloudFlights = remoteFlights,
                tombstones = getDeletionTombstones()
            )
            // Simulate cloud returning an account with default theme/appearance (not stored in Firestore)
            val resolved = (remoteAccount ?: localAccount).copy(
                userId = uid,
                themeId = "noir",
                appearanceMode = "system"
            )
            return Result.success(resolved to plan.mergedFlights)
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        DeletionTombstoneStore(context).clearAllForTests()
        roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        tempDir = File(context.cacheDir, "cloud_polish_test_${UUID.randomUUID()}").apply { mkdirs() }
        dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun teardown() {
        DeletionTombstoneStore(context).clearAllForTests()
        roomDb.close()
        dsScope.cancel()
        tempDir.deleteRecursively()
    }

    private fun createProfileStore(): ProfilePreferencesStore {
        val ds = PreferenceDataStoreFactory.create(
            scope = dsScope,
            produceFile = { File(tempDir, "profile_${UUID.randomUUID()}.preferences_pb") }
        )
        return ProfilePreferencesStore(context, ds)
    }

    private fun createViewModel(
        profileStore: ProfilePreferencesStore,
        cloudRepo: CloudSyncRepository
    ): FocusFlightViewModel = FocusFlightViewModel(
        appContext = context,
        aviationRepo = AviationRepository(context),
        localDb = roomDb,
        profileStore = profileStore,
        cloudRepo = cloudRepo,
        audioEngine = CabinAudioEngine(),
        activeFlightStore = ActiveFlightSnapshotStore(context),
        serviceController = NoOpServiceController(),
        flightClock = StaticClock()
    )

    private fun sampleFlight(
        id: String,
        completedAtIso: String = "2026-03-10T10:00:00Z",
        origin: String = "TPE",
        dest: String = "NRT"
    ): FlightLogRecord = FlightLogRecord(
        id = id,
        completedAtIso = completedAtIso,
        originIata = origin,
        originCity = origin,
        originCountry = "Taiwan",
        originLat = 25.0777,
        originLon = 121.2328,
        destIata = dest,
        destCity = dest,
        destCountry = "Japan",
        destLat = 35.7647,
        destLon = 140.3864,
        airlineIata = "BR",
        airlineName = "EVA Air",
        airlineZh = "長榮航空",
        airlineColor = "#00A651",
        flightNumber = "BR 198",
        aircraftCode = "A359",
        aircraftName = "Airbus A350-900",
        seat = "31F",
        blockDurationMin = 180,
        actualWallSec = 10800,
        distanceKm = 2178,
        distanceNm = 1176,
        speedMode = "1:1",
        focusGoal = "Deep work",
        tagId = "focus",
        tagLabel = "專注",
        tagColor = "#0A84FF",
        tagIcon = "✦",
        focusScore = 95,
        status = "arrived"
    )

    private suspend fun waitUntil(
        timeoutMs: Long = 15_000L,
        predicate: suspend () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            delay(25)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private suspend fun drainMainAndIo(rounds: Int = 6) {
        repeat(rounds) {
            delay(40)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `syncCloudNow preserves local themeId and appearanceMode when merging cloud account`() = runBlocking {
        val profileStore = createProfileStore()
        profileStore.saveAccount(
            PilotAccount(
                displayName = "LOCAL PILOT",
                homeBase = "TPE",
                themeId = "horizon",
                appearanceMode = "light",
                defaultSeat = "31F"
            )
        )
        val cloudRepo = FakeCloudSyncRepository(
            context = context,
            remoteAccount = PilotAccount(
                displayName = "CLOUD PILOT",
                homeBase = "HND",
                themeId = "noir",
                appearanceMode = "system",
                defaultSeat = "31F"
            )
        )
        val vm = createViewModel(profileStore, cloudRepo)
        vm.attachAuthenticatedSessionForTest(uid = "uid-sync-theme", triggerSync = false)
        waitUntil { vm.ui.value.cloudAuth.uid == "uid-sync-theme" }

        vm.syncCloudNow()
        waitUntil {
            cloudRepo.syncCallCount == 1 &&
                !vm.ui.value.cloudAuth.isSyncing &&
                profileStore.getAccount().displayName == "CLOUD PILOT"
        }

        assertEquals(1, cloudRepo.syncCallCount)
        val saved = profileStore.getAccount()
        assertEquals("CLOUD PILOT", saved.displayName)
        assertEquals("HND", saved.homeBase)
        assertEquals("horizon", saved.themeId)
        assertEquals("light", saved.appearanceMode)
    }

    @Test
    fun `deleted record tombstone prevents resurrection on cloud merge and schedules cloud delete`() {
        val kept = sampleFlight("fl_keep", "2026-03-10T10:00:00Z")
        val deleted = sampleFlight("fl_deleted", "2026-03-10T09:00:00Z")
        val localOnly = sampleFlight("fl_local_new", "2026-03-11T12:00:00Z")

        val store = DeletionTombstoneStore(context)
        val tombstones = store.recordDeletion("fl_deleted", deletedAtEpochMs = 1_773_140_000_000L)

        val plan = CloudSyncPlanner.planFlightSync(
            localFlights = listOf(kept, localOnly),
            cloudFlights = listOf(kept, deleted),
            tombstones = tombstones
        )

        assertEquals(setOf("fl_keep", "fl_local_new"), plan.mergedFlights.map { it.id }.toSet())
        assertFalse(plan.mergedFlights.any { it.id == "fl_deleted" })
        assertEquals(listOf("fl_local_new"), plan.toUpload.map { it.id })
        assertEquals(listOf("fl_deleted"), plan.toDeleteFromCloudIds)
    }

    @Test
    fun `clearLocalLogbook and factoryResetLocalData tombstones prevent old cloud flights from resurrecting`() = runBlocking {
        val oldFlight1 = sampleFlight("fl_old_1", "2025-01-10T08:00:00Z")
        val oldFlight2 = sampleFlight("fl_old_2", "2025-02-15T08:00:00Z")
        val futureFlight = sampleFlight("fl_future", "2099-01-01T00:00:00Z")

        val profileStore = createProfileStore()
        val cloudRepo = FakeCloudSyncRepository(
            context = context,
            remoteFlights = mutableListOf(oldFlight1, oldFlight2, futureFlight)
        )
        roomDb.flightLogDao().upsertAll(listOf(oldFlight1.toEntity(), oldFlight2.toEntity()))

        val vm = createViewModel(profileStore, cloudRepo)
        vm.attachAuthenticatedSessionForTest(uid = "uid-clear-test", triggerSync = false)
        waitUntil { vm.ui.value.cloudAuth.uid == "uid-clear-test" }

        // Clear local logbook -> records tombstones + clearedBeforeEpochMs + triggers cloud batch delete
        vm.clearLocalLogbook()
        waitUntil { roomDb.flightLogDao().getAll().isEmpty() && cloudRepo.deletedBatchIds.isNotEmpty() }

        assertTrue(roomDb.flightLogDao().getAll().isEmpty())
        assertEquals(1, cloudRepo.deletedBatchIds.size)
        assertEquals(setOf("fl_old_1", "fl_old_2"), cloudRepo.deletedBatchIds.first().toSet())

        // Even if a stale cloud snapshot arrives with old flights, they must NOT resurrect
        cloudRepo.observedStream.emit(listOf(oldFlight1, oldFlight2))
        drainMainAndIo(6)
        assertTrue(roomDb.flightLogDao().getAll().isEmpty())

        // Subsequent bidirectional sync must not resurrect old flights, but still merges post-clear flights
        vm.syncCloudNow()
        waitUntil {
            cloudRepo.syncCallCount == 1 &&
                !vm.ui.value.cloudAuth.isSyncing &&
                roomDb.flightLogDao().getAll().map { it.id } == listOf("fl_future")
        }
        val afterSync = roomDb.flightLogDao().getAll().map { it.id }
        assertEquals(listOf("fl_future"), afterSync)

        // Now test factoryResetLocalData also tombstones remaining flights
        vm.factoryResetLocalData()
        waitUntil {
            roomDb.flightLogDao().getAll().isEmpty() &&
                cloudRepo.getDeletionTombstones().deletedFlightIds.containsKey("fl_future")
        }
        assertTrue(roomDb.flightLogDao().getAll().isEmpty())
        assertTrue(cloudRepo.getDeletionTombstones().deletedFlightIds.containsKey("fl_future"))

        // Stale snapshot with fl_future must not resurrect after factory reset
        cloudRepo.observedStream.emit(listOf(oldFlight1, futureFlight))
        drainMainAndIo(6)
        assertTrue(roomDb.flightLogDao().getAll().isEmpty())
    }

    @Test
    fun `batch chunking safely splits operations at 500 ops per WriteBatch`() {
        val ops = (1..1250).map { "op_$it" }
        val chunks = CloudSyncPlanner.chunkBatchOperations(ops)

        assertEquals(3, chunks.size)
        assertEquals(500, chunks[0].size)
        assertEquals(500, chunks[1].size)
        assertEquals(250, chunks[2].size)
        assertTrue(chunks.all { it.size <= MAX_FIRESTORE_BATCH_OPS })
    }

    @Test
    fun `handleFirestoreError redacts PII and payload in Release builds`() {
        val secretUid = "uid_super_secret_987654"
        val secretEmail = "captain.secret@example.com"
        val rawPath = "users/$secretUid/flights/fl_private_01"
        val sensitiveEx = IllegalStateException("Denied for $secretEmail ($secretUid) payload={secret:true}")

        val releasePayload = formatFirestoreErrorPayload(
            exception = sensitiveEx,
            operationType = OperationType.WRITE,
            path = rawPath,
            isDebug = false,
            userId = secretUid,
            email = secretEmail,
            emailVerified = true,
            isAnonymous = false
        )

        val releaseJson = JSONObject(releasePayload)
        assertFalse("Release payload must not leak userId", releasePayload.contains(secretUid))
        assertFalse("Release payload must not leak email", releasePayload.contains(secretEmail))
        assertFalse("Release payload must not leak authInfo", releasePayload.contains("authInfo"))
        assertFalse("Release payload must not leak raw exception message", releasePayload.contains("payload={secret:true}"))
        assertEquals("users/<redacted>/flights/fl_private_01", releaseJson.getString("path"))
        assertEquals("write", releaseJson.getString("operationType"))
        assertEquals("IllegalStateException", releaseJson.getString("errorType"))

        val debugPayload = formatFirestoreErrorPayload(
            exception = sensitiveEx,
            operationType = OperationType.WRITE,
            path = rawPath,
            isDebug = true,
            userId = secretUid,
            email = secretEmail
        )
        val debugJson = JSONObject(debugPayload)
        assertEquals(rawPath, debugJson.getString("path"))
        assertTrue("Debug payload keeps error message", debugJson.getString("error").contains("Denied"))
    }

    @Test
    fun `default seat is 31F across cloud models and about version uses dynamic BuildConfig VERSION_NAME`() {
        assertEquals("31F", DEFAULT_CLOUD_SEAT)
        assertEquals("31F", FirestoreUserAccount().defaultSeat)
        assertEquals("31F", FirestoreFlightLog().seat)

        val expectedVersion = "v${BuildConfig.VERSION_NAME}"
        assertTrue("VERSION_NAME should be non-blank", BuildConfig.VERSION_NAME.isNotBlank())
        assertEquals(expectedVersion, Strings.t(AppLang.ZH_HANT, "about.version"))
        assertEquals(expectedVersion, Strings.t(AppLang.EN, "about.version"))
    }
}
