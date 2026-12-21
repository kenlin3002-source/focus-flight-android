package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.ActiveFlightState
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.components.AirlineLogoBadge
import com.example.ui.components.RadarMapCanvas
import com.example.ui.theme.*
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CockpitScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    modifier: Modifier = Modifier
) {
    val db = ui.db ?: return
    val af = ui.activeFlight ?: return
    val plan = af.activePlan
    val tel = af.telemetry
    val lang = ui.lang
    val palette = LocalLiquidPalette.current

    val activeProgress = if (af.inTransit) af.transitProgress else tel.progress.toFloat().coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = activeProgress,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "cockpitProgress"
    )

    val liveEtaLocal = remember(tel.remainingSec, plan.dest.tzOffset) {
        val etaInstant = Instant.now().plusSeconds(tel.remainingSec.toLong())
        val offset = ZoneOffset.ofTotalSeconds((plan.dest.tzOffset * 3600).roundToInt())
        DateTimeFormatter.ofPattern("HH:mm").withZone(offset).format(etaInstant)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Radar Map Hero + Auto-Follow + Diversion Vector
        Box(modifier = Modifier.fillMaxWidth()) {
            RadarMapCanvas(
                worldPolygons = db.worldPolygons,
                corridors = listOf(plan.corridor),
                activeCorridorId = plan.corridor.id,
                telemetry = tel,
                diversionTarget = af.previewDivertTarget,
                autoFollow = af.autoFollowPlane,
                onToggleAutoFollow = { vm.toggleAutoFollowPlane() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(242.dp)
            )
            // Floating Phase Badge
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(Color(0xC60B0E14))
                    .border(0.65.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                af.isHolding -> palette.semanticAmber
                                af.isDiverting -> palette.semanticRed
                                else -> palette.semanticGreen
                            }
                        )
                )
                Text(
                    text = if (af.inTransit) FlightPhase.TRANSIT.label(lang) else tel.phase.label(lang),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }

        // 2. 7-Stage Visual Flight Phase Stepper (restored from Web!)
        FlightPhaseStepper(
            currentPhase = if (af.inTransit) FlightPhase.TRANSIT else tel.phase,
            lang = lang
        )

        // 3. Primary 1:1 Timer & Route Card
        IosGlassCard(elevated = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AirlineLogoBadge(plan.airline.iata, plan.airline.color, db, size = 36.dp)
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${plan.flightNumber} · ${plan.origin.iata} → ${plan.dest.iata}",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                                color = palette.textPrimary
                            )
                            if (plan.totalLegs > 1) {
                                IosBadgePill(
                                    text = "${plan.legIndex + 1}/${plan.totalLegs}",
                                    color = palette.accent,
                                    mono = true
                                )
                            }
                        }
                        Text(
                            text = "${plan.aircraft.name} · ${plan.tailRegistration} · ${plan.seat}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IosBadgePill(
                    text = if (af.isDiverting) Strings.t(lang, "inflight.modeDivert") else Strings.t(lang, "inflight.modeReal"),
                    color = if (af.isDiverting) palette.semanticRed else palette.accent
                )
            }

            Spacer(Modifier.height(14.dp))

            val kicker = when {
                af.isHolding -> Strings.t(lang, "inflight.holding")
                af.inTransit -> {
                    val nextFn = af.plans.getOrNull(af.currentLegIndex + 1)?.flightNumber ?: ""
                    Strings.t(lang, "inflight.transitKicker", mapOf("iata" to plan.dest.iata, "fn" to nextFn))
                }
                else -> Strings.t(lang, "inflight.timerKicker")
            }
            Text(
                text = kicker,
                style = MaterialTheme.typography.labelSmall,
                color = if (af.isHolding) palette.semanticAmber else palette.textMuted,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Text(
                text = AviationEngine.formatHms(if (af.inTransit) af.transitRemainingSec else tel.remainingSec),
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 48.sp),
                color = if (af.isHolding) palette.semanticAmber else palette.textPrimary,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = 4.dp)
                    .testTag("cockpit_timer_text")
            )

            // Smooth animated Liquid Glass Progress Bar (works for both Flight & Transit layover!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(palette.tonalFill)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(
                            if (af.isDiverting) {
                                Brush.horizontalGradient(listOf(palette.semanticRed, palette.semanticAmber))
                            } else {
                                Brush.horizontalGradient(listOf(palette.accent, palette.accentSecondary))
                            }
                        )
                )
            }
            Spacer(Modifier.height(7.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${Strings.t(lang, "inflight.elapsed")} ${AviationEngine.formatHms(tel.elapsedSec)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.textSecondary
                )
                Text(
                    text = "${tel.distanceFlownKm}/${plan.distanceKm} km · ${"%.1f".format(activeProgress * 100f)}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                Text(
                    text = "${Strings.t(lang, "inflight.eta")} $liveEtaLocal",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.accent
                )
            }

            // Interactive Focus Goal CheckBox (restored from Web!)
            if (plan.focusGoal.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                LiquidTonalSurface(
                    selected = af.goalCompleted,
                    accentColor = palette.semanticGreen,
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    onClick = { vm.toggleGoalCompleted() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Icon(
                            imageVector = if (af.goalCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (af.goalCompleted) palette.semanticGreen else palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = plan.focusGoal,
                            style = MaterialTheme.typography.bodySmall.copy(
                                textDecoration = if (af.goalCompleted) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            color = if (af.goalCompleted) palette.textMuted else palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 4. Four Dual-Unit Live Telemetry Gauges (restored ft/FL, km/h+kt, deg/NE, km/nm!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val flSub = if (tel.altitudeFt >= 1000) "FL%03d".format(tel.altitudeFt / 100) else "GND"
            val remNm = (tel.distanceRemKm * 0.539957).roundToInt()
            GaugeTile(
                label = Strings.t(lang, "inflight.gauge.alt"),
                value = "${tel.altitudeFt} ft",
                sub = flSub,
                modifier = Modifier.weight(1f)
            )
            GaugeTile(
                label = Strings.t(lang, "inflight.gauge.spd"),
                value = "${tel.groundSpeedKmh}",
                sub = "${tel.groundSpeedKts} kt",
                modifier = Modifier.weight(1f)
            )
            GaugeTile(
                label = Strings.t(lang, "inflight.gauge.hdg"),
                value = "%03d°".format(tel.headingDeg),
                sub = AviationEngine.compassDir(tel.headingDeg),
                modifier = Modifier.weight(1f)
            )
            GaugeTile(
                label = Strings.t(lang, "inflight.gauge.rem"),
                value = "${tel.distanceRemKm} km",
                sub = "$remNm nm",
                modifier = Modifier.weight(1f)
            )
        }

        // 5. Cabin Ambience + In-Flight Chime Control Card
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(Strings.t(lang, "inflight.audioTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Text(Strings.t(lang, "inflight.audioSub"), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidTonalSurface(
                        selected = af.chimeEnabled,
                        cornerRadius = 999.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        onClick = { vm.toggleInflightChime() },
                        modifier = Modifier.testTag("cockpit_chime_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (af.chimeEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = if (af.chimeEnabled) palette.accent else palette.textMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = Strings.t(lang, "inflight.chime"),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (af.chimeEnabled) palette.textPrimary else palette.textMuted
                            )
                        }
                    }
                    IosToggleSwitch(
                        checked = af.cabinAudioOn,
                        onCheckedChange = { vm.toggleCabinAudio() },
                        modifier = Modifier.testTag("cockpit_audio_switch")
                    )
                }
            }
            if (af.cabinAudioOn) {
                Spacer(Modifier.height(10.dp))
                LiquidGlassFatSlider(
                    value = af.cabinVolume,
                    valueRange = 0.05f..1f,
                    stepSize = 0.05f,
                    onValueChange = { vm.setCabinVolume(it) },
                    leadingLabel = if (lang == AppLang.EN) "Vol" else "音量",
                    trailingLabel = "${(af.cabinVolume * 100).roundToInt()}%",
                    tickCount = 5
                )
            }
        }

        // 6. Pause & Emergency Diversion Capsule Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (af.isHolding) {
                IosPrimaryButton(
                    text = Strings.t(lang, "inflight.resume"),
                    onClick = { vm.toggleHoldingPattern() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cockpit_pause_button"),
                    leading = { Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = palette.accentOnFill, modifier = Modifier.size(18.dp)) }
                )
            } else {
                IosSecondaryButton(
                    text = Strings.t(lang, "inflight.pause"),
                    onClick = { vm.toggleHoldingPattern() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cockpit_pause_button"),
                    leading = { Icon(Icons.Rounded.Pause, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(18.dp)) }
                )
            }
            IosPrimaryButton(
                text = Strings.t(lang, "inflight.divert"),
                onClick = { vm.openDiversionSheet() },
                containerColor = palette.semanticRed.copy(alpha = if (palette.isDark) 0.20f else 0.14f),
                contentColor = palette.semanticRed,
                modifier = Modifier
                    .weight(1f)
                    .testTag("cockpit_divert_button"),
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = palette.semanticRed,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }

        // 7. Flight Deck Log
        IosGlassCard {
            Text(
                text = Strings.t(lang, "inflight.logKicker"),
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            af.logs.take(8).forEachIndexed { idx, line ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = line.zuluTime,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = if (line.isAlert) palette.semanticAmber else palette.textMuted
                    )
                    Text(
                        text = line.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (line.isAlert) palette.semanticAmber else palette.textPrimary
                    )
                }
                if (idx < minOf(7, af.logs.lastIndex)) IosInsetDivider(0.dp)
            }
        }
    }

    // Emergency Diversion ModalBottomSheet
    if (af.showDiversionSheet) {
        DiversionBottomSheet(
            af = af,
            lang = lang,
            onPreviewCandidate = { vm.previewDiversionCandidate(it) },
            onDismiss = { vm.dismissDiversionSheet() },
            onSelectDivert = { cand, landNow -> vm.executeDiversion(cand, landNow) }
        )
    }

    // Arrival & Focus Score Certificate Dialog
    val pending = af.arrivalRecordPending
    if (pending != null) {
        ArrivalCertificateDialog(
            record = pending,
            score = af.pendingFocusScore,
            lang = lang,
            onScoreChange = { vm.updatePendingFocusScore(it) },
            onViewLogbook = { vm.confirmArrival(goToLogbook = true) },
            onNewFlight = { vm.confirmArrival(goToLogbook = false) }
        )
    }
}

@Composable
private fun FlightPhaseStepper(currentPhase: FlightPhase, lang: AppLang) {
    val palette = LocalLiquidPalette.current
    val stages = listOf(
        FlightPhase.BOARDING,
        FlightPhase.TAXI_OUT,
        FlightPhase.TAKEOFF,
        FlightPhase.CRUISE,
        FlightPhase.DESCENT,
        FlightPhase.TAXI_IN,
        FlightPhase.ARRIVED
    )
    val activeIdx = stages.indexOf(currentPhase).let { if (it < 0) 0 else it }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(palette.tonalFill)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        stages.forEachIndexed { idx, ph ->
            val passed = idx < activeIdx
            val current = idx == activeIdx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (current) 8.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                current -> palette.accent
                                passed -> palette.semanticGreen
                                else -> palette.textMuted.copy(alpha = 0.35f)
                            }
                        )
                )
                if (current) {
                    Text(
                        text = ph.label(lang),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun GaugeTile(label: String, value: String, sub: String, modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    IosGlassCard(
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 6.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = palette.textMuted,
                maxLines = 1
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary,
                maxLines = 1
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.5.sp),
                color = palette.accent,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiversionBottomSheet(
    af: ActiveFlightState,
    lang: AppLang,
    onPreviewCandidate: (Airport) -> Unit,
    onDismiss: () -> Unit,
    onSelectDivert: (DiversionCandidate, Boolean) -> Unit
) {
    val palette = LocalLiquidPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val latStr = "%.2f°%s".format(abs(af.telemetry.lat), if (af.telemetry.lat >= 0) "N" else "S")
    val lonStr = "%.2f°%s".format(abs(af.telemetry.lon), if (af.telemetry.lon >= 0) "E" else "W")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = if (palette.isDark) 0.56f else 0.34f),
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        IosGlassSheetSurface {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IosSheetGrabber()
                Text(Strings.t(lang, "divert.title"), style = MaterialTheme.typography.titleLarge, color = palette.semanticRed)
                Text(
                    text = "${Strings.t(lang, "divert.sub", mapOf("alt" to af.telemetry.altitudeFt))} · $latStr $lonStr",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                    color = palette.textSecondary
                )

                af.diversionCandidates.forEach { cand ->
                    val isPreview = af.previewDivertTarget?.iata == cand.airport.iata
                    LiquidTonalSurface(
                        selected = isPreview,
                        accentColor = palette.semanticRed,
                        cornerRadius = 20.dp,
                        contentPadding = PaddingValues(14.dp),
                        onClick = { onPreviewCandidate(cand.airport) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Text(
                                text = "${cand.airport.iata} · ${cand.airport.displayCity(lang)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${cand.distKm} km (${cand.distNm} nm) · HDG %03d° · ETA ${cand.etaMin}m".format(cand.bearingDeg),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = palette.textSecondary
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IosSecondaryButton(
                                    text = Strings.t(lang, "divert.reroute"),
                                    onClick = { onSelectDivert(cand, false) },
                                    textColor = palette.semanticAmber,
                                    modifier = Modifier.weight(1f)
                                )
                                IosPrimaryButton(
                                    text = Strings.t(lang, "divert.now"),
                                    onClick = { onSelectDivert(cand, true) },
                                    containerColor = palette.semanticRed,
                                    contentColor = Color.White,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Text(Strings.t(lang, "divert.note"), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(Strings.t(lang, "divert.cancel"), color = palette.accent)
                }
            }
        }
    }
}

@Composable
private fun ArrivalCertificateDialog(
    record: FlightLogRecord,
    score: Int,
    lang: AppLang,
    onScoreChange: (Int) -> Unit,
    onViewLogbook: () -> Unit,
    onNewFlight: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val isDiverted = record.status == "diverted"
    val carrierLabel = if (lang == AppLang.EN) record.airlineName else record.airlineZh.ifBlank { record.airlineName }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(palette.sheetBg)
                .border(0.85.dp, palette.glassRimStart, RoundedCornerShape(28.dp))
                .padding(20.dp)
        ) {
            Column {
                IosBadgePill(
                    text = if (isDiverted) "DIVERTED" else "ARRIVED",
                    color = if (isDiverted) palette.semanticAmber else palette.semanticGreen,
                    mono = true
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (isDiverted) {
                        Strings.t(lang, "arrival.titleDivert", mapOf("city" to record.destCity))
                    } else {
                        Strings.t(lang, "arrival.title", mapOf("city" to record.destCity))
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )
                Text(
                    text = if (isDiverted) {
                        Strings.t(lang, "arrival.subDivert", mapOf("fn" to record.flightNumber, "iata" to record.destIata))
                    } else {
                        Strings.t(lang, "arrival.sub", mapOf("fn" to record.flightNumber, "carrier" to carrierLabel))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )

                // Route hero strip
                Spacer(Modifier.height(12.dp))
                LiquidTonalSurface(
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(record.originIata, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont), color = palette.textPrimary)
                        PlaneVectorIcon(tint = palette.accent, size = 18.dp, rotationDeg = 90f)
                        Text(record.destIata, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont), color = palette.textPrimary)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CertStat(Strings.t(lang, "arrival.mDur"), AviationEngine.formatDurationCompact(record.blockDurationMin), Modifier.weight(1f))
                    CertStat(Strings.t(lang, "arrival.mDist"), "${record.distanceKm} km (${record.distanceNm} nm)", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CertStat(Strings.t(lang, "arrival.mAc"), "${record.aircraftName.substringAfter(' ')} · ${record.seat}", Modifier.weight(1f))
                    CertStat(Strings.t(lang, "arrival.mMode"), AviationEngine.formatHms(record.actualWallSec), Modifier.weight(1f))
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(Strings.t(lang, "arrival.scoreLabel"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    IosBadgePill(
                        text = "$score · ${AnalyticsEngine.scoreTierLabel(score, lang)}",
                        color = palette.accent,
                        mono = true
                    )
                }
                Spacer(Modifier.height(8.dp))
                LiquidGlassFatSlider(
                    value = score.toFloat(),
                    valueRange = 0f..100f,
                    stepSize = 1f,
                    onValueChange = { onScoreChange(it.roundToInt()) },
                    leadingLabel = "0",
                    trailingLabel = "$score / 100",
                    tickCount = 5,
                    modifier = Modifier.testTag("arrival_score_slider")
                )
                Spacer(Modifier.height(8.dp))
                // 4 Quick Score Chips (60 / 80 / 90 / 100 — restored from Web!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(60, 80, 90, 100).forEach { preset ->
                        LiquidTonalSurface(
                            selected = score == preset,
                            cornerRadius = 999.dp,
                            contentPadding = PaddingValues(vertical = 6.dp),
                            onClick = { onScoreChange(preset) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "$preset",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (score == preset) palette.accent else palette.textSecondary,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = Strings.t(lang, "arrival.locNote", mapOf("iata" to record.destIata, "city" to record.destCity)),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IosSecondaryButton(
                        text = Strings.t(lang, "arrival.viewLog"),
                        onClick = onViewLogbook,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("arrival_view_log_btn")
                    )
                    IosPrimaryButton(
                        text = Strings.t(lang, "arrival.newFlight"),
                        onClick = onNewFlight,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("arrival_new_flight_btn")
                    )
                }
            }
        }
    }
}

@Composable
private fun CertStat(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    LiquidTonalSurface(
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(10.dp),
        modifier = modifier
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = palette.textMuted)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
