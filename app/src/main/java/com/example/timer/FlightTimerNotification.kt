package com.example.timer

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AviationEngine
import com.example.data.FlightLogRecord
import com.example.data.FlightPhase
import com.example.data.FlightPlan
import com.example.i18n.AppLang
import com.example.i18n.Strings
import kotlin.math.roundToInt

data class FlightNotificationSummary(
    val flightNumber: String,
    val originIata: String,
    val destIata: String,
    val phase: FlightPhase,
    val remainingSec: Int,
    val progressFraction: Float,
    val isHolding: Boolean = false,
    val isDiverting: Boolean = false,
    val inTransit: Boolean = false,
    val legIndex: Int = 0,
    val totalLegs: Int = 1,
    val seat: String = "31F",
    val lang: AppLang = AppLang.ZH_HANT,
    val executionState: FlightExecutionState = if (inTransit) FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS else FlightExecutionState.FLYING,
    val groundStopAirportIata: String = "",
    val groundStopIsTechStop: Boolean = false,
    val targetEndEpochMs: Long = 0L
) {
    val isActivelyCountingDown: Boolean
        get() = !isHolding &&
            executionState != FlightExecutionState.READY_FOR_BOARDING_IDLE &&
            targetEndEpochMs > 0L

    companion object {
        fun computeTargetEndEpochMs(
            snapshot: ActiveFlightSnapshot,
            projected: ProjectedFlightProgress
        ): Long {
            if (snapshot.isHolding ||
                projected.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE ||
                projected.finalLegArrived ||
                projected.alreadyPersistedArrival
            ) {
                return 0L
            }
            val totalRemainingFromAnchorSec =
                projected.deltaSecApplied.toLong() + projected.remainingDisplaySec.coerceAtLeast(0).toLong()
            return snapshot.anchorEpochMs + totalRemainingFromAnchorSec * 1_000L
        }

        fun from(
            snapshot: ActiveFlightSnapshot,
            projected: ProjectedFlightProgress
        ): FlightNotificationSummary {
            val plan = projected.activePlan
            return FlightNotificationSummary(
                flightNumber = plan.flightNumber,
                originIata = plan.origin.iata,
                destIata = plan.dest.iata,
                phase = projected.currentPhase,
                remainingSec = projected.remainingDisplaySec,
                progressFraction = projected.progressFraction,
                isHolding = snapshot.isHolding,
                isDiverting = snapshot.isDiverting,
                inTransit = projected.inTransit,
                legIndex = projected.currentLegIndex,
                totalLegs = snapshot.plans.size.coerceAtLeast(1),
                seat = plan.seat,
                lang = AppLang.fromCode(snapshot.languageCode),
                executionState = projected.executionState,
                groundStopAirportIata = projected.groundStopAirportIata,
                groundStopIsTechStop = projected.groundStopIsTechStop,
                targetEndEpochMs = computeTargetEndEpochMs(snapshot, projected)
            )
        }
    }
}

object FlightTimerNotification {
    const val CHANNEL_ONGOING = "flight_timer_ongoing"
    const val CHANNEL_ARRIVAL = "flight_timer_alerts"

    const val NOTIFICATION_ID_ONGOING = 3101
    const val NOTIFICATION_ID_ARRIVAL = 3102
    const val NOTIFICATION_ID_BOARDING_READY = 3103

    fun ensureChannels(context: Context, lang: AppLang = AppLang.ZH_HANT) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val ongoing = NotificationChannel(
            CHANNEL_ONGOING,
            Strings.t(lang, "notif.channel.ongoing"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = Strings.t(lang, "notif.channel.ongoingDesc")
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val arrival = NotificationChannel(
            CHANNEL_ARRIVAL,
            Strings.t(lang, "notif.channel.arrival"),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = Strings.t(lang, "notif.channel.arrivalDesc")
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(ongoing)
        nm.createNotificationChannel(arrival)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }
            .getOrDefault(true)
    }

    /**
     * Pure formatter for title & body text, directly unit-testable in JVM tests.
     */
    fun formatOngoingContent(summary: FlightNotificationSummary): Pair<String, String> {
        val legSuffix = if (summary.totalLegs > 1) " (${summary.legIndex + 1}/${summary.totalLegs})" else ""
        val title = "${summary.flightNumber} · ${summary.originIata} → ${summary.destIata}$legSuffix"
        val remStr = AviationEngine.formatHms(summary.remainingSec.coerceAtLeast(0))
        val phaseLabel = summary.phase.label(summary.lang)

        val stopIata = summary.groundStopAirportIata.ifBlank { summary.destIata }
        val text = when {
            summary.isHolding -> Strings.t(
                summary.lang,
                "notif.ongoing.paused",
                mapOf("rem" to remStr)
            )
            summary.executionState == FlightExecutionState.GROUND_STOP_DEPLANED_REST -> Strings.t(
                summary.lang,
                if (summary.groundStopIsTechStop) "notif.ongoing.techStopRest" else "notif.ongoing.layoverRest",
                mapOf("iata" to stopIata, "rem" to remStr)
            )
            summary.executionState == FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS || summary.inTransit -> Strings.t(
                summary.lang,
                if (summary.groundStopIsTechStop) "notif.ongoing.techStopFocus" else "notif.ongoing.transit",
                mapOf("iata" to stopIata, "rem" to remStr)
            )
            summary.isDiverting -> Strings.t(
                summary.lang,
                "notif.ongoing.diverting",
                mapOf("phase" to phaseLabel, "rem" to remStr)
            )
            else -> Strings.t(
                summary.lang,
                "notif.ongoing.remaining",
                mapOf("phase" to phaseLabel, "rem" to remStr)
            )
        }
        return title to text
    }

    private val CHRONOMETER_REM_SUFFIX_REGEX = Regex("""\s*·\s*(剩餘\s+\S+|\S+\s+left)$""")

    /**
     * Stable notification signature used to avoid 1-per-second NotificationManager.notify() IPC.
     * Excludes per-second [FlightNotificationSummary.remainingSec] when actively counting down,
     * relying on Android's native countdown chronometer anchored at [FlightNotificationSummary.targetEndEpochMs].
     */
    fun notificationSignature(summary: FlightNotificationSummary): String {
        val anchorPart = if (summary.isActivelyCountingDown) {
            "END:${summary.targetEndEpochMs}"
        } else {
            "HOLD:${summary.remainingSec}"
        }
        return "${summary.flightNumber}|${summary.originIata}|${summary.destIata}|${summary.phase.code}|" +
            "$anchorPart|${summary.isHolding}|${summary.isDiverting}|${summary.inTransit}|${summary.legIndex}|" +
            "${summary.totalLegs}|${summary.seat}|${summary.lang.code}|" +
            "${summary.executionState.name}|${summary.groundStopAirportIata}|${summary.groundStopIsTechStop}"
    }

    fun buildOngoingNotification(
        context: Context,
        summary: FlightNotificationSummary
    ): Notification {
        ensureChannels(context, summary.lang)
        val (title, fullText) = formatOngoingContent(summary)
        val useChronometer = summary.isActivelyCountingDown
        val displayText = if (useChronometer) {
            fullText.replace(CHRONOMETER_REM_SUFFIX_REGEX, "").ifBlank { fullText }
        } else {
            fullText
        }
        val progress = (summary.progressFraction * 1000f).roundToInt().coerceIn(0, 1000)

        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_notification_seat31f)
            .setContentTitle(title)
            .setContentText(displayText)
            .setSubText("SEAT ${summary.seat}")
            .setContentIntent(buildOpenAppPendingIntent(context))
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(1000, progress, false)

        if (useChronometer) {
            builder
                .setShowWhen(true)
                .setWhen(summary.targetEndEpochMs)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            builder
                .setShowWhen(false)
                .setUsesChronometer(false)
                .setChronometerCountDown(false)
        }

        return builder.build()
    }

    fun buildBootstrapNotification(context: Context, lang: AppLang = AppLang.ZH_HANT): Notification {
        ensureChannels(context, lang)
        return NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_notification_seat31f)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(Strings.t(lang, "notif.ongoing.preparing"))
            .setContentIntent(buildOpenAppPendingIntent(context))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun formatArrivalContent(record: FlightLogRecord, lang: AppLang): Pair<String, String> {
        val isDiverted = record.status == "diverted"
        val titleKey = if (isDiverted) "notif.arrival.titleDivert" else "notif.arrival.title"
        val title = Strings.t(
            lang,
            titleKey,
            mapOf("city" to record.destCity, "iata" to record.destIata)
        )
        val body = Strings.t(
            lang,
            "notif.arrival.body",
            mapOf("fn" to record.flightNumber)
        )
        return title to body
    }

    fun postArrivalNotification(context: Context, record: FlightLogRecord, lang: AppLang) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context, lang)
        val (title, body) = formatArrivalContent(record, lang)
        val notification = NotificationCompat.Builder(context, CHANNEL_ARRIVAL)
            .setSmallIcon(R.drawable.ic_notification_seat31f)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(buildOpenAppPendingIntent(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID_ARRIVAL, notification)
        }
    }

    fun cancelArrivalNotification(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID_ARRIVAL)
        }
    }

    fun formatBoardingReadyContent(
        nextPlan: FlightPlan,
        stopIata: String,
        isTechStop: Boolean,
        lang: AppLang
    ): Pair<String, String> {
        val title = Strings.t(
            lang,
            if (isTechStop) "notif.boarding.titleTech" else "notif.boarding.titleLayover",
            mapOf("iata" to stopIata)
        )
        val body = Strings.t(
            lang,
            "notif.boarding.body",
            mapOf(
                "fn" to nextPlan.flightNumber,
                "from" to nextPlan.origin.iata,
                "to" to nextPlan.dest.iata
            )
        )
        return title to body
    }

    fun postBoardingReadyNotification(
        context: Context,
        nextPlan: FlightPlan,
        stopIata: String,
        isTechStop: Boolean,
        lang: AppLang
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context, lang)
        val (title, body) = formatBoardingReadyContent(nextPlan, stopIata, isTechStop, lang)
        val notification = NotificationCompat.Builder(context, CHANNEL_ARRIVAL)
            .setSmallIcon(R.drawable.ic_notification_seat31f)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(buildOpenAppPendingIntent(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID_BOARDING_READY, notification)
        }
    }

    fun cancelBoardingReadyNotification(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID_BOARDING_READY)
        }
    }

    private fun buildOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_ONGOING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
