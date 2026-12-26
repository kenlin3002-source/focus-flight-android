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
    val pendingFocusScore: Int = 85
) {
    val activePlanOrNull: FlightPlan?
        get() = plans.getOrNull(currentLegIndex.coerceIn(0, plans.lastIndex.coerceAtLeast(0)))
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
    val usedMonotonicClock: Boolean
) {
    val currentPhase: FlightPhase
        get() = if (inTransit) FlightPhase.TRANSIT else telemetry.phase

    val remainingDisplaySec: Int
        get() = if (inTransit) transitRemainingSec else telemetry.remainingSec

    val progressFraction: Float
        get() = if (inTransit) {
            if (transitTotalSec > 0) ((transitTotalSec - transitRemainingSec).toFloat() / transitTotalSec).coerceIn(0f, 1f) else 0f
        } else {
            telemetry.progress.toFloat().coerceIn(0f, 1f)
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
                usedMonotonicClock = false
            )
        }

        // Paused in holding pattern: time does not advance
        if (snapshot.isHolding) {
            val plan = snapshot.plans[safeStartLeg]
            val clampedElapsed = snapshot.baseElapsedSec.coerceIn(0, plan.timeline.totalSec)
            val tel = AviationEngine.computeTelemetry(plan, clampedElapsed)
            return ProjectedFlightProgress(
                currentLegIndex = safeStartLeg,
                activePlan = plan,
                elapsedSec = clampedElapsed,
                totalWallTrackedSec = snapshot.baseTotalWallTrackedSec.coerceAtLeast(0),
                inTransit = snapshot.inTransit,
                transitRemainingSec = snapshot.baseTransitRemainingSec.coerceAtLeast(0),
                transitTotalSec = snapshot.transitTotalSec.coerceAtLeast(0),
                telemetry = tel,
                completedIntermediateLegs = emptyList(),
                finalLegArrived = false,
                alreadyPersistedArrival = false,
                finalArrivedAtEpochMs = nowEpochMs,
                deltaSecApplied = 0,
                usedMonotonicClock = false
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
        var inTransit = snapshot.inTransit
        var transitRem = snapshot.baseTransitRemainingSec.coerceAtLeast(0)
        var transitTot = snapshot.transitTotalSec.coerceAtLeast(0)
        var wallTracked = snapshot.baseTotalWallTrackedSec.coerceAtLeast(0)
        var remainingDelta = totalDeltaSec
        var consumedSec = 0L

        val completedIntermediate = mutableListOf<CompletedLegProjection>()
        var finalArrived = false
        var finalArrivedAtEpochMs = nowEpochMs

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
            if (inTransit) {
                if (transitRem <= 0) {
                    inTransit = false
                    transitTot = 0
                    if (legIdx < snapshot.plans.lastIndex) {
                        legIdx += 1
                        elapsedSec = 0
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
                    inTransit = false
                    if (legIdx < snapshot.plans.lastIndex) {
                        legIdx += 1
                        elapsedSec = 0
                    } else {
                        finalArrived = true
                        finalArrivedAtEpochMs = timestampAtConsumed(consumedSec)
                    }
                }
            } else {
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
                        inTransit = true
                        transitRem = layoverSec
                        transitTot = layoverSec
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
                        inTransit = true
                        transitRem = layoverSec
                        transitTot = layoverSec
                    } else {
                        finalArrived = true
                        finalArrivedAtEpochMs = timestampAtConsumed(consumedSec)
                    }
                }
            }
        }

        val activePlan = snapshot.plans[legIdx]
        val safeElapsed = elapsedSec.coerceIn(0, activePlan.timeline.totalSec)
        val telemetry = AviationEngine.computeTelemetry(activePlan, safeElapsed)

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
            usedMonotonicClock = sameBoot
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
        pendingFocusScore: Int = snapshot.pendingFocusScore
    ): ActiveFlightSnapshot = snapshot.copy(
        currentLegIndex = projected.currentLegIndex,
        baseElapsedSec = projected.elapsedSec,
        baseTotalWallTrackedSec = projected.totalWallTrackedSec,
        baseTransitRemainingSec = projected.transitRemainingSec,
        transitTotalSec = projected.transitTotalSec,
        isHolding = isHolding,
        inTransit = projected.inTransit,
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
            status = status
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
