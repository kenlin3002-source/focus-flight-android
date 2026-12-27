package com.example.timer

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.AviationEngine
import com.example.data.FlightLogRecord
import com.example.data.FlightPhase
import com.example.data.FlightPlan
import com.example.data.OperationMode
import com.example.data.Telemetry
import com.example.i18n.AppLang
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.math.max

/**
 * Abstraction over system wall-clock, monotonic uptime clock, and device boot counter.
 * Enables drift-free same-boot timing (immune to NTP/timezone jumps) AND reboot-resilient
 * wall-clock fallback, while remaining 100% deterministic in JVM/Robolectric unit tests.
 */
interface FlightClock {
    fun nowEpochMs(): Long
    fun nowRealtimeMs(): Long
    fun bootCount(): Int
}

class SystemFlightClock(private val context: Context) : FlightClock {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
    override fun nowRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override fun bootCount(): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)
}

@Serializable
data class PersistedFlightLogLine(
    val zuluTime: String,
    val message: String,
    val isAlert: Boolean = false
)

/**
 * Execution state of an active flight session across commercial layovers,
 * private charter tech stops, and future military refueling stops.
 */
@Serializable
enum class FlightExecutionState {
    FLYING,
    GROUND_STOP_ONBOARD_FOCUS,
    GROUND_STOP_DEPLANED_REST,
    READY_FOR_BOARDING_IDLE
}

/**
 * Anchor-based active flight snapshot persisted to DataStore.
 * Because elapsed progress is projected mathematically from `(anchorEpochMs, anchorRealtimeMs, anchorBootCount)`,
 * we only write to disk on discrete flight state transitions rather than every second,
 * yet recover to the exact second after Doze, OEM process kills, Force Stop, or device reboots.
 */
@Serializable
data class ActiveFlightSnapshot(
    val schemaVersion: Int = 1,
    val sessionId: Long,
    val plans: List<FlightPlan>,
    val currentLegIndex: Int = 0,
    val baseElapsedSec: Int = 0,
    val baseTotalWallTrackedSec: Int = 0,
    val baseTransitRemainingSec: Int = 0,
    val transitTotalSec: Int = 0,
    val isHolding: Boolean = false,
    val isDiverting: Boolean = false,
    val inTransit: Boolean = false,
    val anchorEpochMs: Long,
    val anchorRealtimeMs: Long = -1L,
    val anchorBootCount: Int = -1,
    val cabinAudioOn: Boolean = false,
    val cabinVolume: Float = 0.42f,
    val chimeEnabled: Boolean = true,
    val goalCompleted: Boolean = false,
    val autoFollowPlane: Boolean = false,
    val logs: List<PersistedFlightLogLine> = emptyList(),
    val languageCode: String = "zh-Hant",
    val arrivalRecordPending: FlightLogRecord? = null,
    val pendingFocusScore: Int = 85,
    val executionState: FlightExecutionState = FlightExecutionState.FLYING,
    val baseGroundStopRemainingSec: Int = 0,
    val groundStopTotalSec: Int = 0,
    val groundStopAirportIata: String = "",
    val groundStopIsTechStop: Boolean = false,
    val boardingNotificationPosted: Boolean = false
) {
    val activePlanOrNull: FlightPlan?
        get() = plans.getOrNull(currentLegIndex.coerceIn(0, plans.lastIndex.coerceAtLeast(0)))

    val resolvedExecutionState: FlightExecutionState
        get() = if (executionState == FlightExecutionState.FLYING && inTransit) {
            FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS
        } else {
            executionState
        }
}

data class CompletedLegProjection(
    val legIndex: Int,
    val plan: FlightPlan,
    val actualWallSec: Int,
    val arrivedAtEpochMs: Long
)

data class ProjectedFlightProgress(
    val currentLegIndex: Int,
    val activePlan: FlightPlan,
    val elapsedSec: Int,
    val totalWallTrackedSec: Int,
    val inTransit: Boolean,
    val transitRemainingSec: Int,
    val transitTotalSec: Int,
    val telemetry: Telemetry,
    val completedIntermediateLegs: List<CompletedLegProjection>,
    val finalLegArrived: Boolean,
    val alreadyPersistedArrival: Boolean,
    val finalArrivedAtEpochMs: Long,
    val deltaSecApplied: Int,
    val usedMonotonicClock: Boolean,
    val executionState: FlightExecutionState = if (inTransit) FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS else FlightExecutionState.FLYING,
    val groundStopRemainingSec: Int = transitRemainingSec,
    val groundStopTotalSec: Int = transitTotalSec,
    val groundStopAirportIata: String = "",
    val groundStopIsTechStop: Boolean = false,
    val groundStopReadyTriggered: Boolean = false,
    val nextLegAutoBoarded: Boolean = false
) {
    val currentPhase: FlightPhase
        get() = when {
            executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE -> FlightPhase.BOARDING
            inTransit -> FlightPhase.TRANSIT
            else -> telemetry.phase
        }

    val remainingDisplaySec: Int
        get() = when {
            executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE -> 0
            inTransit -> transitRemainingSec
            else -> telemetry.remainingSec
        }

    val progressFraction: Float
        get() = when {
            executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE -> 1f
            inTransit -> if (transitTotalSec > 0) ((transitTotalSec - transitRemainingSec).toFloat() / transitTotalSec).coerceIn(0f, 1f) else 0f
            else -> telemetry.progress.toFloat().coerceIn(0f, 1f)
        }
}

object FlightTimerEngine {

    /**
     * Deterministically projects [snapshot] forward to the instant `(nowEpochMs, nowRealtimeMs, currentBootCount)`.
     * Never mutates [snapshot] and never alters [AviationEngine] physics formulas.
     */
    fun project(
        snapshot: ActiveFlightSnapshot,
        nowEpochMs: Long,
        nowRealtimeMs: Long,
        currentBootCount: Int
    ): ProjectedFlightProgress? {
        if (snapshot.plans.isEmpty()) return null

        val safeStartLeg = snapshot.currentLegIndex.coerceIn(0, snapshot.plans.lastIndex)
        val initialExecState = snapshot.resolvedExecutionState
        val initialStopIata = snapshot.groundStopAirportIata.ifBlank {
            if (initialExecState != FlightExecutionState.FLYING) snapshot.plans[safeStartLeg].dest.iata else ""
        }
        val initialStopIsTech = if (snapshot.groundStopAirportIata.isBlank() && initialExecState != FlightExecutionState.FLYING) {
            val startPlan = snapshot.plans[safeStartLeg]
            startPlan.isTechStopLeg || startPlan.operationMode == OperationMode.CHARTER_PRIVATE || startPlan.operationMode == OperationMode.AIR_FORCE
        } else {
            snapshot.groundStopIsTechStop
        }
        val initialStopRem = if (initialExecState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS || initialExecState == FlightExecutionState.GROUND_STOP_DEPLANED_REST) {
            if (snapshot.baseGroundStopRemainingSec > 0) snapshot.baseGroundStopRemainingSec else snapshot.baseTransitRemainingSec
        } else {
            0
        }.coerceAtLeast(0)
        val initialStopTot = if (initialExecState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS || initialExecState == FlightExecutionState.GROUND_STOP_DEPLANED_REST) {
            if (snapshot.groundStopTotalSec > 0) snapshot.groundStopTotalSec else snapshot.transitTotalSec
        } else {
            0
        }.coerceAtLeast(0)

        // Already landed and awaiting arrival rating confirmation
        if (snapshot.arrivalRecordPending != null) {
            val plan = snapshot.plans[safeStartLeg]
            val clampedElapsed = snapshot.baseElapsedSec.coerceIn(0, plan.timeline.totalSec)
            val tel = AviationEngine.computeTelemetry(plan, clampedElapsed)
            return ProjectedFlightProgress(
                currentLegIndex = safeStartLeg,
                activePlan = plan,
                elapsedSec = clampedElapsed,
                totalWallTrackedSec = snapshot.baseTotalWallTrackedSec.coerceAtLeast(0),
                inTransit = false,
                transitRemainingSec = 0,
                transitTotalSec = 0,
                telemetry = tel,
                completedIntermediateLegs = emptyList(),
                finalLegArrived = true,
                alreadyPersistedArrival = true,
                finalArrivedAtEpochMs = snapshot.anchorEpochMs,
                deltaSecApplied = 0,
                usedMonotonicClock = false,
                executionState = FlightExecutionState.FLYING,
                groundStopRemainingSec = 0,
                groundStopTotalSec = 0,
                groundStopAirportIata = "",
                groundStopIsTechStop = false
            )
        }

        // Parked idle at gate after deplaned rest countdown completed:
        // zero focus time advances, zero forced departure, zero penalty.
        if (initialExecState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
            val plan = snapshot.plans[safeStartLeg]
            val clampedElapsed = plan.timeline.totalSec.coerceAtLeast(0)
            val tel = AviationEngine.computeTelemetry(plan, clampedElapsed)
            return ProjectedFlightProgress(
                currentLegIndex = safeStartLeg,
                activePlan = plan,
                elapsedSec = clampedElapsed,
                totalWallTrackedSec = snapshot.baseTotalWallTrackedSec.coerceAtLeast(0),
                inTransit = false,
                transitRemainingSec = 0,
                transitTotalSec = 0,
                telemetry = tel,
                completedIntermediateLegs = emptyList(),
                finalLegArrived = false,
                alreadyPersistedArrival = false,
                finalArrivedAtEpochMs = nowEpochMs,
                deltaSecApplied = 0,
                usedMonotonicClock = false,
                executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                groundStopRemainingSec = 0,
                groundStopTotalSec = 0,
                groundStopAirportIata = initialStopIata.ifBlank { plan.dest.iata },
                groundStopIsTechStop = initialStopIsTech
            )
        }

        // Paused in holding pattern: time does not advance
        if (snapshot.isHolding) {
            val plan = snapshot.plans[safeStartLeg]
            val clampedElapsed = snapshot.baseElapsedSec.coerceIn(0, plan.timeline.totalSec)
            val tel = AviationEngine.computeTelemetry(plan, clampedElapsed)
            val holdingInTransit = initialExecState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS ||
                initialExecState == FlightExecutionState.GROUND_STOP_DEPLANED_REST
            return ProjectedFlightProgress(
                currentLegIndex = safeStartLeg,
                activePlan = plan,
                elapsedSec = clampedElapsed,
                totalWallTrackedSec = snapshot.baseTotalWallTrackedSec.coerceAtLeast(0),
                inTransit = holdingInTransit,
                transitRemainingSec = initialStopRem,
                transitTotalSec = initialStopTot,
                telemetry = tel,
                completedIntermediateLegs = emptyList(),
                finalLegArrived = false,
                alreadyPersistedArrival = false,
                finalArrivedAtEpochMs = nowEpochMs,
                deltaSecApplied = 0,
                usedMonotonicClock = false,
                executionState = initialExecState,
                groundStopRemainingSec = initialStopRem,
                groundStopTotalSec = initialStopTot,
                groundStopAirportIata = initialStopIata,
                groundStopIsTechStop = initialStopIsTech
            )
        }

        // Choose monotonic clock when guaranteed to be inside the same boot session;
        // otherwise safely fall back to wall-clock difference across device reboots.
        val sameBoot = snapshot.anchorBootCount >= 0 &&
            currentBootCount >= 0 &&
            snapshot.anchorBootCount == currentBootCount &&
            snapshot.anchorRealtimeMs >= 0L &&
            nowRealtimeMs >= snapshot.anchorRealtimeMs

        val deltaMs = if (sameBoot) {
            (nowRealtimeMs - snapshot.anchorRealtimeMs).coerceAtLeast(0L)
        } else {
            (nowEpochMs - snapshot.anchorEpochMs).coerceAtLeast(0L)
        }
        val totalDeltaSec = (deltaMs / 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(0)

        var legIdx = safeStartLeg
        var elapsedSec = snapshot.baseElapsedSec.coerceAtLeast(0)
        var execState = initialExecState
        var transitRem = initialStopRem
        var transitTot = initialStopTot
        var stopAirport = initialStopIata
        var stopIsTech = initialStopIsTech
        var wallTracked = snapshot.baseTotalWallTrackedSec.coerceAtLeast(0)
        var remainingDelta = totalDeltaSec
        var consumedSec = 0L

        val completedIntermediate = mutableListOf<CompletedLegProjection>()
        var finalArrived = false
        var finalArrivedAtEpochMs = nowEpochMs
        var groundStopReadyTriggered = false
        var nextLegAutoBoarded = false

        fun timestampAtConsumed(consumed: Long): Long {
            val estimated = snapshot.anchorEpochMs + consumed * 1000L
            return if (nowEpochMs >= snapshot.anchorEpochMs) {
                minOf(nowEpochMs, estimated)
            } else {
                nowEpochMs
            }
        }

        // Guard against snapshot already positioned at or past leg completion
        while (!finalArrived) {
            when (execState) {
                FlightExecutionState.READY_FOR_BOARDING_IDLE -> break

                FlightExecutionState.GROUND_STOP_DEPLANED_REST -> {
                    // Rest countdown runs independently; NEVER adds rest seconds to wallTracked
                    // and NEVER forces next leg to start automatically.
                    if (transitRem <= 0) {
                        transitRem = 0
                        transitTot = 0
                        execState = FlightExecutionState.READY_FOR_BOARDING_IDLE
                        groundStopReadyTriggered = true
                        break
                    }
                    if (remainingDelta <= 0) break
                    if (remainingDelta < transitRem) {
                        transitRem -= remainingDelta
                        consumedSec += remainingDelta
                        remainingDelta = 0
                        break
                    } else {
                        remainingDelta -= transitRem
                        consumedSec += transitRem
                        transitRem = 0
                        transitTot = 0
                        execState = FlightExecutionState.READY_FOR_BOARDING_IDLE
                        groundStopReadyTriggered = true
                        break
                    }
                }

                FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS -> {
                    if (transitRem <= 0) {
                        transitRem = 0
                        transitTot = 0
                        stopAirport = ""
                        stopIsTech = false
                        execState = FlightExecutionState.FLYING
                        if (legIdx < snapshot.plans.lastIndex) {
                            legIdx += 1
                            elapsedSec = 0
                            nextLegAutoBoarded = true
                        } else {
                            finalArrived = true
                            finalArrivedAtEpochMs = timestampAtConsumed(consumedSec)
                        }
                        continue
                    }
                    if (remainingDelta <= 0) break
                    if (remainingDelta < transitRem) {
                        transitRem -= remainingDelta
                        wallTracked += remainingDelta
                        consumedSec += remainingDelta
                        remainingDelta = 0
                        break
                    } else {
                        remainingDelta -= transitRem
                        wallTracked += transitRem
                        consumedSec += transitRem
                        transitRem = 0
                        transitTot = 0
                        stopAirport = ""
                        stopIsTech = false
                        execState = FlightExecutionState.FLYING
                        if (legIdx < snapshot.plans.lastIndex) {
                            legIdx += 1
                            elapsedSec = 0
                            nextLegAutoBoarded = true
                        } else {
                            finalArrived = true
                            finalArrivedAtEpochMs = timestampAtConsumed(consumedSec)
                        }
                    }
                }

                FlightExecutionState.FLYING -> {
                    val plan = snapshot.plans[legIdx]
                    val legTotal = plan.timeline.totalSec.coerceAtLeast(1)
                    val secLeft = (legTotal - elapsedSec).coerceAtLeast(0)

                    if (secLeft == 0) {
                        if (!snapshot.isDiverting && legIdx < snapshot.plans.lastIndex) {
                            completedIntermediate.add(
                                CompletedLegProjection(
                                    legIndex = legIdx,
                                    plan = plan,
                                    actualWallSec = wallTracked,
                                    arrivedAtEpochMs = timestampAtConsumed(consumedSec)
                                )
                            )
                            val layoverSec = max(60, plan.layoverAfterMin * 60)
                            execState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS
                            transitRem = layoverSec
                            transitTot = layoverSec
                            stopAirport = plan.dest.iata
                            stopIsTech = plan.isTechStopLeg || plan.operationMode == OperationMode.CHARTER_PRIVATE || plan.operationMode == OperationMode.AIR_FORCE
                            continue
                        } else {
                            elapsedSec = legTotal
                            finalArrived = true
                            finalArrivedAtEpochMs = timestampAtConsumed(consumedSec)
                            break
                        }
                    }

                    if (remainingDelta <= 0) break

                    if (remainingDelta < secLeft) {
                        elapsedSec += remainingDelta
                        wallTracked += remainingDelta
                        consumedSec += remainingDelta
                        remainingDelta = 0
                        break
                    } else {
                        remainingDelta -= secLeft
                        wallTracked += secLeft
                        consumedSec += secLeft
                        elapsedSec = legTotal

                        if (!snapshot.isDiverting && legIdx < snapshot.plans.lastIndex) {
                            completedIntermediate.add(
                                CompletedLegProjection(
                                    legIndex = legIdx,
                                    plan = plan,
                                    actualWallSec = wallTracked,
                                    arrivedAtEpochMs = timestampAtConsumed(consumedSec)
                                )
                            )
                            val layoverSec = max(60, plan.layoverAfterMin * 60)
                            execState = FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS
                            transitRem = layoverSec
                            transitTot = layoverSec
                            stopAirport = plan.dest.iata
                            stopIsTech = plan.isTechStopLeg || plan.operationMode == OperationMode.CHARTER_PRIVATE || plan.operationMode == OperationMode.AIR_FORCE
                        } else {
                            finalArrived = true
                            finalArrivedAtEpochMs = timestampAtConsumed(consumedSec)
                        }
                    }
                }
            }
        }

        val activePlan = snapshot.plans[legIdx]
        val safeElapsed = elapsedSec.coerceIn(0, activePlan.timeline.totalSec)
        val telemetry = AviationEngine.computeTelemetry(activePlan, safeElapsed)
        val inTransit = execState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS ||
            execState == FlightExecutionState.GROUND_STOP_DEPLANED_REST

        return ProjectedFlightProgress(
            currentLegIndex = legIdx,
            activePlan = activePlan,
            elapsedSec = safeElapsed,
            totalWallTrackedSec = wallTracked,
            inTransit = inTransit,
            transitRemainingSec = transitRem,
            transitTotalSec = transitTot,
            telemetry = telemetry,
            completedIntermediateLegs = completedIntermediate,
            finalLegArrived = finalArrived,
            alreadyPersistedArrival = false,
            finalArrivedAtEpochMs = finalArrivedAtEpochMs,
            deltaSecApplied = totalDeltaSec,
            usedMonotonicClock = sameBoot,
            executionState = execState,
            groundStopRemainingSec = transitRem,
            groundStopTotalSec = transitTot,
            groundStopAirportIata = stopAirport,
            groundStopIsTechStop = stopIsTech,
            groundStopReadyTriggered = groundStopReadyTriggered,
            nextLegAutoBoarded = nextLegAutoBoarded
        )
    }

    fun project(snapshot: ActiveFlightSnapshot, clock: FlightClock): ProjectedFlightProgress? =
        project(
            snapshot = snapshot,
            nowEpochMs = clock.nowEpochMs(),
            nowRealtimeMs = clock.nowRealtimeMs(),
            currentBootCount = clock.bootCount()
        )

    /**
     * Re-anchors [snapshot] at the exact projected counters and current clock reading,
     * used on discrete transitions (holding toggle, leg rollover, diversion, arrival).
     */
    fun reanchor(
        snapshot: ActiveFlightSnapshot,
        projected: ProjectedFlightProgress,
        clock: FlightClock,
        isHolding: Boolean = snapshot.isHolding,
        logs: List<PersistedFlightLogLine> = snapshot.logs,
        arrivalRecordPending: FlightLogRecord? = snapshot.arrivalRecordPending,
        pendingFocusScore: Int = snapshot.pendingFocusScore,
        executionState: FlightExecutionState = projected.executionState,
        boardingNotificationPosted: Boolean = snapshot.boardingNotificationPosted
    ): ActiveFlightSnapshot = snapshot.copy(
        currentLegIndex = projected.currentLegIndex,
        baseElapsedSec = projected.elapsedSec,
        baseTotalWallTrackedSec = projected.totalWallTrackedSec,
        baseTransitRemainingSec = projected.transitRemainingSec,
        transitTotalSec = projected.transitTotalSec,
        isHolding = isHolding,
        inTransit = executionState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS ||
            executionState == FlightExecutionState.GROUND_STOP_DEPLANED_REST,
        executionState = executionState,
        baseGroundStopRemainingSec = projected.groundStopRemainingSec,
        groundStopTotalSec = projected.groundStopTotalSec,
        groundStopAirportIata = projected.groundStopAirportIata,
        groundStopIsTechStop = projected.groundStopIsTechStop,
        boardingNotificationPosted = boardingNotificationPosted,
        anchorEpochMs = clock.nowEpochMs(),
        anchorRealtimeMs = clock.nowRealtimeMs(),
        anchorBootCount = clock.bootCount(),
        logs = logs.take(30),
        arrivalRecordPending = arrivalRecordPending,
        pendingFocusScore = pendingFocusScore
    )

    /**
     * Deterministic ID ensures idempotent Room upsert with zero duplicates even if both
     * ForegroundService and ViewModel observe touchdown or process restarts on the arrival dialog.
     */
    fun deterministicRecordId(sessionId: Long, legIndex: Int, isDiverting: Boolean): String =
        if (isDiverting) "fl_${sessionId}_div" else "fl_${sessionId}_l${legIndex}"

    fun buildFlightRecord(
        sessionId: Long,
        legIndex: Int,
        plan: FlightPlan,
        actualWallSec: Int,
        status: String,
        lang: AppLang,
        completedAtEpochMs: Long,
        initialScore: Int? = null
    ): FlightLogRecord {
        val isDiverting = status == "diverted"
        return FlightLogRecord(
            id = deterministicRecordId(sessionId, legIndex, isDiverting),
            completedAtIso = Instant.ofEpochMilli(completedAtEpochMs).toString(),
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
            actualWallSec = actualWallSec.coerceAtLeast(0),
            distanceKm = plan.distanceKm,
            distanceNm = plan.distanceNm,
            speedMode = "1:1",
            focusGoal = plan.focusGoal,
            tagId = plan.focusTag.id,
            tagLabel = plan.focusTag.name,
            tagColor = plan.focusTag.color,
            tagIcon = plan.focusTag.icon,
            focusScore = initialScore,
            status = status,
            operationMode = plan.operationMode.id
        )
    }
}

private val Context.flightTimerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "focus_flight_active_timer_v1"
)

class ActiveFlightSnapshotStore internal constructor(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.applicationContext.flightTimerDataStore)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val snapshotKey = stringPreferencesKey("active_flight_snapshot_json")
    private val notifPromptedKey = booleanPreferencesKey("notif_permission_prompted_v1")

    val snapshotFlow: Flow<ActiveFlightSnapshot?> = dataStore.data.map { prefs ->
        val raw = prefs[snapshotKey]
        if (raw.isNullOrBlank()) {
            null
        } else {
            runCatching { json.decodeFromString<ActiveFlightSnapshot>(raw) }
                .getOrNull()
                ?.takeIf { it.plans.isNotEmpty() }
        }
    }

    val notificationPromptedFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[notifPromptedKey] ?: false
    }

    suspend fun getSnapshot(): ActiveFlightSnapshot? = snapshotFlow.first()

    suspend fun saveSnapshot(snapshot: ActiveFlightSnapshot) {
        dataStore.edit { prefs ->
            prefs[snapshotKey] = json.encodeToString(snapshot)
        }
    }

    suspend fun clearSnapshot() {
        dataStore.edit { prefs ->
            prefs.remove(snapshotKey)
        }
    }

    suspend fun hasPromptedNotificationPermission(): Boolean = notificationPromptedFlow.first()

    suspend fun markNotificationPermissionPrompted() {
        dataStore.edit { prefs ->
            prefs[notifPromptedKey] = true
        }
    }

    fun encodeSnapshotForTest(snapshot: ActiveFlightSnapshot): String = json.encodeToString(snapshot)

    fun decodeSnapshotForTest(raw: String): ActiveFlightSnapshot? =
        runCatching { json.decodeFromString<ActiveFlightSnapshot>(raw) }.getOrNull()
}
