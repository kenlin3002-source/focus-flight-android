package com.example.timer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.data.FlightLogRecord
import com.example.data.FlightPhase
import com.example.data.FlightPlan
import com.example.data.FocusFlightDatabase
import com.example.data.ProfilePreferencesStore
import com.example.data.toEntity
import com.example.i18n.AppLang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-level synchronization between [FlightTimerService] and [com.example.ui.FocusFlightViewModel]
 * so arrival finalization is strictly idempotent and never creates duplicate logbook entries.
 */
object FlightTimerCoordinator {
    val completionMutex = Mutex()
    val isViewModelActive = AtomicBoolean(false)
    val isAppInForeground = AtomicBoolean(true)
}

interface FlightTimerServiceController {
    fun startOrSync(summary: FlightNotificationSummary)
    fun stop()
    fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang)
    fun cancelArrivalNotification()
    fun postBoardingReadyNotificationIfBackgrounded(
        nextPlan: FlightPlan,
        stopIata: String,
        isTechStop: Boolean,
        lang: AppLang
    ) {}
    fun cancelBoardingReadyNotification() {}
}

class AndroidFlightTimerServiceController(private val context: Context) : FlightTimerServiceController {
    private val appContext = context.applicationContext

    override fun startOrSync(summary: FlightNotificationSummary) {
        val intent = Intent(appContext, FlightTimerService::class.java).apply {
            action = FlightTimerService.ACTION_START_OR_SYNC
            putExtra(FlightTimerService.EXTRA_FLIGHT_NUMBER, summary.flightNumber)
            putExtra(FlightTimerService.EXTRA_ORIGIN_IATA, summary.originIata)
            putExtra(FlightTimerService.EXTRA_DEST_IATA, summary.destIata)
            putExtra(FlightTimerService.EXTRA_PHASE_CODE, summary.phase.code)
            putExtra(FlightTimerService.EXTRA_REMAINING_SEC, summary.remainingSec)
            putExtra(FlightTimerService.EXTRA_PROGRESS, summary.progressFraction)
            putExtra(FlightTimerService.EXTRA_IS_HOLDING, summary.isHolding)
            putExtra(FlightTimerService.EXTRA_IS_DIVERTING, summary.isDiverting)
            putExtra(FlightTimerService.EXTRA_IN_TRANSIT, summary.inTransit)
            putExtra(FlightTimerService.EXTRA_LEG_INDEX, summary.legIndex)
            putExtra(FlightTimerService.EXTRA_TOTAL_LEGS, summary.totalLegs)
            putExtra(FlightTimerService.EXTRA_SEAT, summary.seat)
            putExtra(FlightTimerService.EXTRA_LANG_CODE, summary.lang.code)
            putExtra(FlightTimerService.EXTRA_EXECUTION_STATE, summary.executionState.name)
            putExtra(FlightTimerService.EXTRA_GROUND_STOP_IATA, summary.groundStopAirportIata)
            putExtra(FlightTimerService.EXTRA_GROUND_STOP_IS_TECH_STOP, summary.groundStopIsTechStop)
            putExtra(FlightTimerService.EXTRA_TARGET_END_EPOCH_MS, summary.targetEndEpochMs)
        }
        // Defensively catch ForegroundServiceStartNotAllowedException / OEM SecurityException
        // so foreground flight execution never crashes even if background FGS start is restricted.
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    override fun stop() {
        FlightTimerService.cancelWakeupAlarm(appContext)
        runCatching {
            appContext.stopService(Intent(appContext, FlightTimerService::class.java))
        }
    }

    override fun postArrivalNotificationIfBackgrounded(record: FlightLogRecord, lang: AppLang) {
        if (!FlightTimerCoordinator.isAppInForeground.get()) {
            FlightTimerNotification.postArrivalNotification(appContext, record, lang)
        }
    }

    override fun cancelArrivalNotification() {
        FlightTimerNotification.cancelArrivalNotification(appContext)
    }

    override fun postBoardingReadyNotificationIfBackgrounded(
        nextPlan: FlightPlan,
        stopIata: String,
        isTechStop: Boolean,
        lang: AppLang
    ) {
        if (!FlightTimerCoordinator.isAppInForeground.get()) {
            FlightTimerNotification.postBoardingReadyNotification(appContext, nextPlan, stopIata, isTechStop, lang)
        }
    }

    override fun cancelBoardingReadyNotification() {
        FlightTimerNotification.cancelBoardingReadyNotification(appContext)
    }
}

/**
 * Low-distraction ForegroundService keeping 1:1 focus flight timers alive across screen lock,
 * heavy multitasking, and OEM battery managers.
 *
 * - Reads anchor-based [ActiveFlightSnapshot] from DataStore as the Single Source of Truth.
 * - Updates ongoing notification with live flight number, phase sync, progress, and countdown.
 * - If the Activity/ViewModel was swiped away and the flight finishes in the background,
 *   idempotently records touchdown into Room + DataStore and posts an arrival notification.
 */
class FlightTimerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var snapshotStore: ActiveFlightSnapshotStore
    private lateinit var clock: FlightClock

    private var observerJob: Job? = null
    private var tickerJob: Job? = null

    @Volatile
    private var latestSnapshot: ActiveFlightSnapshot? = null

    @Volatile
    private var hasReceivedInitialSnapshot = false

    @Volatile
    private var hasSeenActiveSnapshot = false

    @Volatile
    private var startedWithExplicitSummary = false

    @Volatile
    private var emptyGraceTicksRemaining = 0

    private var lastNotificationSignature: String? = null
    private var scheduledAlarmEpochMs: Long = 0L
    private var lastDivertingState: Boolean = false

    override fun onCreate() {
        super.onCreate()
        snapshotStore = ActiveFlightSnapshotStore(applicationContext)
        clock = SystemFlightClock(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }

        // Android 12–16 requires calling startForeground() synchronously inside onStartCommand().
        val initialSummary = intent?.let(::parseSummaryFromIntent)
            ?: latestSnapshot?.let { snap ->
                FlightTimerEngine.project(snap, clock)?.let { proj ->
                    FlightNotificationSummary.from(snap, proj)
                }
            }
        if (initialSummary != null) {
            startedWithExplicitSummary = true
            emptyGraceTicksRemaining = 2
            lastNotificationSignature = FlightTimerNotification.notificationSignature(initialSummary)
            syncWakeupAlarm(
                targetEndEpochMs = if (initialSummary.isActivelyCountingDown) initialSummary.targetEndEpochMs else 0L,
                isDiverting = initialSummary.isDiverting
            )
        }
        val initialNotification = if (initialSummary != null) {
            FlightTimerNotification.buildOngoingNotification(applicationContext, initialSummary)
        } else {
            FlightTimerNotification.buildBootstrapNotification(applicationContext)
        }
        startForegroundSafe(initialNotification)

        if (intent?.action == ACTION_ALARM_WAKEUP) {
            serviceScope.launch {
                val snap = snapshotStore.getSnapshot()
                if (snap == null || snap.arrivalRecordPending != null || snap.resolvedExecutionState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
                    stopForegroundAndSelf()
                } else {
                    latestSnapshot = snap
                    hasReceivedInitialSnapshot = true
                    hasSeenActiveSnapshot = true
                    refreshNotificationTick(snap)
                }
            }
        }

        ensureLoopsRunning()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        val snap = latestSnapshot
        if (snap == null ||
            snap.isHolding ||
            snap.arrivalRecordPending != null ||
            snap.resolvedExecutionState == FlightExecutionState.READY_FOR_BOARDING_IDLE
        ) {
            clearWakeupAlarm()
        }
        observerJob?.cancel()
        tickerJob?.cancel()
        serviceScope.cancel()
    }

    private fun startForegroundSafe(notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(
                this,
                FlightTimerNotification.NOTIFICATION_ID_ONGOING,
                notification,
                fgsType
            )
        }.onFailure {
            // Even if an OEM rejects startForeground under denied permissions, never crash the app.
            stopSelf()
        }
    }

    private fun ensureLoopsRunning() {
        if (observerJob == null || observerJob?.isActive != true) {
            observerJob = serviceScope.launch {
                snapshotStore.snapshotFlow.collect { snapshot ->
                    latestSnapshot = snapshot
                    hasReceivedInitialSnapshot = true
                    if (snapshot != null && snapshot.arrivalRecordPending == null && snapshot.resolvedExecutionState != FlightExecutionState.READY_FOR_BOARDING_IDLE) {
                        hasSeenActiveSnapshot = true
                        emptyGraceTicksRemaining = 0
                        refreshNotificationTick(snapshot)
                    } else if (hasSeenActiveSnapshot || !startedWithExplicitSummary || snapshot?.arrivalRecordPending != null || snapshot?.resolvedExecutionState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
                        stopForegroundAndSelf()
                    }
                }
            }
        }

        if (tickerJob == null || tickerJob?.isActive != true) {
            tickerJob = serviceScope.launch {
                while (isActive) {
                    delay(1_000L)
                    if (!hasReceivedInitialSnapshot) continue
                    val snap = latestSnapshot
                    if (snap == null || snap.arrivalRecordPending != null || snap.resolvedExecutionState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
                        if (snap == null && !hasSeenActiveSnapshot && emptyGraceTicksRemaining > 0) {
                            emptyGraceTicksRemaining -= 1
                            continue
                        }
                        stopForegroundAndSelf()
                        break
                    }
                    refreshNotificationTick(snap)
                }
            }
        }
    }

    private suspend fun refreshNotificationTick(snapshot: ActiveFlightSnapshot) {
        val projected = FlightTimerEngine.project(snapshot, clock) ?: run {
            stopForegroundAndSelf()
            return
        }

        if (projected.alreadyPersistedArrival) {
            stopForegroundAndSelf()
            return
        }

        if (projected.completedIntermediateLegs.isNotEmpty() || projected.finalLegArrived || projected.groundStopReadyTriggered) {
            handleBackgroundProgressionIfNeeded()
            return
        }

        if (projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
            stopForegroundAndSelf()
            return
        }

        val summary = FlightNotificationSummary.from(snapshot, projected)
        syncWakeupAlarm(
            targetEndEpochMs = if (summary.isActivelyCountingDown) summary.targetEndEpochMs else 0L,
            isDiverting = summary.isDiverting
        )

        val sig = FlightTimerNotification.notificationSignature(summary)
        if (sig != lastNotificationSignature) {
            lastNotificationSignature = sig
            val notif = FlightTimerNotification.buildOngoingNotification(applicationContext, summary)
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(FlightTimerNotification.NOTIFICATION_ID_ONGOING, notif)
            }
        }
    }

    /**
     * When the Activity/ViewModel is dead (e.g. swiped from Recents) or frozen during Doze,
     * the ForegroundService itself guarantees intermediate/final landings are persisted safely
     * into Room + DataStore and triggers the arrival notification.
     */
    private suspend fun handleBackgroundProgressionIfNeeded() {
        if (FlightTimerCoordinator.isViewModelActive.get()) {
            // Give active ViewModel ticker brief priority so audio chimes & cloud sync run smoothly
            delay(1_500L)
        }

        var arrivedRecordToNotify: Pair<FlightLogRecord, AppLang>? = null
        var boardingReadyToNotify: Triple<FlightPlan, Pair<String, Boolean>, AppLang>? = null
        var shouldStop = false

        FlightTimerCoordinator.completionMutex.withLock {
            val freshSnapshot = snapshotStore.getSnapshot() ?: run {
                shouldStop = true
                return@withLock
            }
            if (freshSnapshot.arrivalRecordPending != null) {
                shouldStop = true
                return@withLock
            }

            val projected = FlightTimerEngine.project(freshSnapshot, clock) ?: run {
                shouldStop = true
                return@withLock
            }
            if (projected.completedIntermediateLegs.isEmpty() &&
                !projected.finalLegArrived &&
                !projected.groundStopReadyTriggered &&
                projected.executionState != FlightExecutionState.READY_FOR_BOARDING_IDLE
            ) {
                return@withLock
            }

            val lang = AppLang.fromCode(freshSnapshot.languageCode)
            val dao = FocusFlightDatabase.getInstance(applicationContext).flightLogDao()
            val profileStore = ProfilePreferencesStore(applicationContext)

            for (leg in projected.completedIntermediateLegs) {
                val rec = FlightTimerEngine.buildFlightRecord(
                    sessionId = freshSnapshot.sessionId,
                    legIndex = leg.legIndex,
                    plan = leg.plan,
                    actualWallSec = leg.actualWallSec,
                    status = "arrived",
                    lang = lang,
                    completedAtEpochMs = leg.arrivedAtEpochMs
                )
                dao.upsert(rec.toEntity())
                profileStore.updateAccount { it.copy(currentAirport = leg.plan.dest.iata, locationLocked = true) }
            }

            if (projected.finalLegArrived) {
                val defaultScore = if (freshSnapshot.isDiverting) 65 else 85
                val finalRec = FlightTimerEngine.buildFlightRecord(
                    sessionId = freshSnapshot.sessionId,
                    legIndex = projected.currentLegIndex,
                    plan = projected.activePlan,
                    actualWallSec = projected.totalWallTrackedSec,
                    status = if (freshSnapshot.isDiverting) "diverted" else "arrived",
                    lang = lang,
                    completedAtEpochMs = projected.finalArrivedAtEpochMs,
                    initialScore = defaultScore
                )
                dao.upsert(finalRec.toEntity())
                profileStore.updateAccount { it.copy(currentAirport = finalRec.destIata, locationLocked = true) }

                val completedSnapshot = FlightTimerEngine.reanchor(
                    snapshot = freshSnapshot,
                    projected = projected,
                    clock = clock,
                    isHolding = false,
                    arrivalRecordPending = finalRec,
                    pendingFocusScore = defaultScore
                )
                snapshotStore.saveSnapshot(completedSnapshot)
                arrivedRecordToNotify = finalRec to lang
                shouldStop = true
            } else if (projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE) {
                val shouldPost = !freshSnapshot.boardingNotificationPosted
                val idleSnapshot = FlightTimerEngine.reanchor(
                    snapshot = freshSnapshot,
                    projected = projected,
                    clock = clock,
                    isHolding = false,
                    executionState = FlightExecutionState.READY_FOR_BOARDING_IDLE,
                    boardingNotificationPosted = true
                )
                snapshotStore.saveSnapshot(idleSnapshot)
                if (shouldPost) {
                    val nextPlan = freshSnapshot.plans.getOrNull(projected.currentLegIndex + 1) ?: projected.activePlan
                    val stopIata = projected.groundStopAirportIata.ifBlank { projected.activePlan.dest.iata }
                    boardingReadyToNotify = Triple(nextPlan, stopIata to projected.groundStopIsTechStop, lang)
                }
                shouldStop = true
            } else {
                // Intermediate leg transitioned into onboard ground stop or next leg
                val updatedSnapshot = FlightTimerEngine.reanchor(
                    snapshot = freshSnapshot,
                    projected = projected,
                    clock = clock
                )
                snapshotStore.saveSnapshot(updatedSnapshot)
            }
        }

        arrivedRecordToNotify?.let { (rec, lang) ->
            if (!FlightTimerCoordinator.isAppInForeground.get()) {
                FlightTimerNotification.postArrivalNotification(applicationContext, rec, lang)
            }
        }
        boardingReadyToNotify?.let { (nextPlan, stopInfo, lang) ->
            if (!FlightTimerCoordinator.isAppInForeground.get()) {
                FlightTimerNotification.postBoardingReadyNotification(
                    applicationContext,
                    nextPlan,
                    stopInfo.first,
                    stopInfo.second,
                    lang
                )
            }
        }
        if (shouldStop) {
            stopForegroundAndSelf()
        }
    }

    private fun syncWakeupAlarm(targetEndEpochMs: Long, isDiverting: Boolean) {
        if (isDiverting != lastDivertingState) {
            lastDivertingState = isDiverting
            // Cancel prior alarm immediately on divert state transition before scheduling any new target
            clearWakeupAlarm()
        }
        if (targetEndEpochMs <= 0L) {
            clearWakeupAlarm()
            return
        }
        if (scheduledAlarmEpochMs != targetEndEpochMs) {
            scheduledAlarmEpochMs = targetEndEpochMs
            scheduleWakeupAlarm(applicationContext, targetEndEpochMs)
        }
    }

    private fun clearWakeupAlarm() {
        if (scheduledAlarmEpochMs != 0L) {
            scheduledAlarmEpochMs = 0L
        }
        cancelWakeupAlarm(applicationContext)
    }

    private fun stopForegroundAndSelf() {
        clearWakeupAlarm()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun parseSummaryFromIntent(intent: Intent): FlightNotificationSummary? {
        val fn = intent.getStringExtra(EXTRA_FLIGHT_NUMBER) ?: return null
        val orig = intent.getStringExtra(EXTRA_ORIGIN_IATA) ?: return null
        val dest = intent.getStringExtra(EXTRA_DEST_IATA) ?: return null
        val phaseCode = intent.getStringExtra(EXTRA_PHASE_CODE)
        val phase = FlightPhase.entries.firstOrNull { it.code == phaseCode } ?: FlightPhase.BOARDING
        val inTransit = intent.getBooleanExtra(EXTRA_IN_TRANSIT, false)
        val execStateName = intent.getStringExtra(EXTRA_EXECUTION_STATE)
        val execState = execStateName?.let { name ->
            FlightExecutionState.entries.firstOrNull { it.name == name }
        } ?: if (inTransit) FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS else FlightExecutionState.FLYING
        return FlightNotificationSummary(
            flightNumber = fn,
            originIata = orig,
            destIata = dest,
            phase = phase,
            remainingSec = intent.getIntExtra(EXTRA_REMAINING_SEC, 0),
            progressFraction = intent.getFloatExtra(EXTRA_PROGRESS, 0f),
            isHolding = intent.getBooleanExtra(EXTRA_IS_HOLDING, false),
            isDiverting = intent.getBooleanExtra(EXTRA_IS_DIVERTING, false),
            inTransit = inTransit,
            legIndex = intent.getIntExtra(EXTRA_LEG_INDEX, 0),
            totalLegs = intent.getIntExtra(EXTRA_TOTAL_LEGS, 1),
            seat = intent.getStringExtra(EXTRA_SEAT) ?: "31F",
            lang = AppLang.fromCode(intent.getStringExtra(EXTRA_LANG_CODE)),
            executionState = execState,
            groundStopAirportIata = intent.getStringExtra(EXTRA_GROUND_STOP_IATA) ?: "",
            groundStopIsTechStop = intent.getBooleanExtra(EXTRA_GROUND_STOP_IS_TECH_STOP, false),
            targetEndEpochMs = intent.getLongExtra(EXTRA_TARGET_END_EPOCH_MS, 0L)
        )
    }

    companion object {
        const val ACTION_START_OR_SYNC = "com.example.timer.ACTION_START_OR_SYNC"
        const val ACTION_STOP = "com.example.timer.ACTION_STOP"
        const val ACTION_ALARM_WAKEUP = "com.example.timer.ACTION_ALARM_WAKEUP"

        const val REQUEST_CODE_WAKEUP_ALARM = 3199

        const val EXTRA_FLIGHT_NUMBER = "extra_flight_number"
        const val EXTRA_ORIGIN_IATA = "extra_origin_iata"
        const val EXTRA_DEST_IATA = "extra_dest_iata"
        const val EXTRA_PHASE_CODE = "extra_phase_code"
        const val EXTRA_REMAINING_SEC = "extra_remaining_sec"
        const val EXTRA_PROGRESS = "extra_progress"
        const val EXTRA_IS_HOLDING = "extra_is_holding"
        const val EXTRA_IS_DIVERTING = "extra_is_diverting"
        const val EXTRA_IN_TRANSIT = "extra_in_transit"
        const val EXTRA_LEG_INDEX = "extra_leg_index"
        const val EXTRA_TOTAL_LEGS = "extra_total_legs"
        const val EXTRA_SEAT = "extra_seat"
        const val EXTRA_LANG_CODE = "extra_lang_code"
        const val EXTRA_EXECUTION_STATE = "extra_execution_state"
        const val EXTRA_GROUND_STOP_IATA = "extra_ground_stop_iata"
        const val EXTRA_GROUND_STOP_IS_TECH_STOP = "extra_ground_stop_is_tech_stop"
        const val EXTRA_TARGET_END_EPOCH_MS = "extra_target_end_epoch_ms"

        internal fun buildWakeupPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, FlightTimerService::class.java).apply {
                action = ACTION_ALARM_WAKEUP
            }
            return PendingIntent.getForegroundService(
                context.applicationContext,
                REQUEST_CODE_WAKEUP_ALARM,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        internal fun scheduleWakeupAlarm(context: Context, triggerAtEpochMs: Long) {
            if (triggerAtEpochMs <= 0L) return
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pendingIntent = buildWakeupPendingIntent(context)
            runCatching {
                val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    alarmManager.canScheduleExactAlarms()
                } else {
                    true
                }
                if (canExact) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtEpochMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtEpochMs,
                        pendingIntent
                    )
                }
            }.onFailure {
                // Fallback if OEM throws SecurityException despite canScheduleExactAlarms()
                runCatching {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtEpochMs,
                        pendingIntent
                    )
                }
            }
        }

        internal fun cancelWakeupAlarm(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pendingIntent = buildWakeupPendingIntent(context)
            runCatching {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }
}
