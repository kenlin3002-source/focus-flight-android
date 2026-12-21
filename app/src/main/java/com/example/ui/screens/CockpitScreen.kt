package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Radar Map Hero
        Box(modifier = Modifier.fillMaxWidth()) {
            RadarMapCanvas(
                worldPolygons = db.worldPolygons,
                corridors = listOf(plan.corridor),
                activeCorridorId = plan.corridor.id,
                telemetry = tel,
                accentColor = palette.accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(248.dp)
            )
            // Floating Flight Phase Pill
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(palette.glassBar)
                    .border(0.85.dp, palette.glassBorder, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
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
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textPrimary
                )
            }
        }

        // Primary 1:1 Timer & Route Card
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
                    AirlineLogoBadge(plan.airline.iata, plan.airline.color, db, size = 34.dp)
                    Column {
                        Text(
                            text = "${plan.flightNumber} · ${plan.origin.iata} → ${plan.dest.iata}",
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "${plan.aircraft.name} · ${plan.seat}",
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
                color = if (af.isHolding) palette.semanticAmber else palette.textSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Text(
                text = AviationEngine.formatHms(if (af.inTransit) af.transitRemainingSec else tel.remainingSec),
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 46.sp),
                color = if (af.isHolding) palette.semanticAmber else palette.textPrimary,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = 4.dp)
                    .testTag("cockpit_timer_text")
            )

            // Sleek Liquid Glass Progress Bar
            val pct = (tel.progress * 100.0).roundToInt().coerceIn(0, 100)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(tel.progress.toFloat().coerceIn(0f, 1f))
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
            Spacer(Modifier.height(6.dp))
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
                    text = "$pct%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.textPrimary
                )
            }

            if (plan.focusGoal.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FocusTagIcon(
                        tagId = plan.focusTag.id,
                        iconKey = plan.focusTag.icon,
                        tint = palette.accent,
                        size = 16.dp
                    )
                    Text(
                        text = plan.focusGoal,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 4 Live Telemetry Gauges — Unified crisp monochrome white numerals (no clashing rainbow!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GaugeTile(Strings.t(lang, "inflight.gauge.alt"), "${tel.altitudeFt} ft", Modifier.weight(1f))
            GaugeTile(Strings.t(lang, "inflight.gauge.spd"), "${tel.groundSpeedKts} kt", Modifier.weight(1f))
            GaugeTile(Strings.t(lang, "inflight.gauge.hdg"), "%03d°".format(tel.headingDeg), Modifier.weight(1f))
            GaugeTile(Strings.t(lang, "inflight.gauge.rem"), "${tel.distanceRemKm} km", Modifier.weight(1f))
        }

        // Cabin Ambience & Seatbelt Chime Card
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(Strings.t(lang, "inflight.audioTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Text(Strings.t(lang, "inflight.audioSub"), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { vm.playTestChime() },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = CircleShape,
                        border = BorderStroke(0.75.dp, palette.glassBorder),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("cockpit_chime_button")
                    ) {
                        Icon(
                            Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = palette.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(Strings.t(lang, "inflight.chime"), fontSize = 12.sp, color = palette.textPrimary)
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
                    leadingLabel = if (lang == AppLang.EN) "Volume" else "音量",
                    trailingLabel = "${(af.cabinVolume * 100).roundToInt()}%",
                    tickCount = 5
                )
            }
        }

        // Holding Pattern Pause & Emergency Diversion Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IosPrimaryButton(
                text = if (af.isHolding) Strings.t(lang, "inflight.resume") else Strings.t(lang, "inflight.pause"),
                onClick = { vm.toggleHoldingPattern() },
                containerColor = if (af.isHolding) palette.accent else Color.White.copy(alpha = 0.14f),
                contentColor = if (af.isHolding) palette.accentOnFill else palette.textPrimary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("cockpit_pause_button"),
                leading = {
                    Icon(
                        imageVector = if (af.isHolding) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = null,
                        tint = if (af.isHolding) palette.accentOnFill else palette.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
            IosPrimaryButton(
                text = Strings.t(lang, "inflight.divert"),
                onClick = { vm.openDiversionSheet() },
                containerColor = palette.semanticRed.copy(alpha = 0.18f),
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

        // Flight Deck Log
        IosGlassCard {
            Text(
                text = Strings.t(lang, "inflight.logKicker"),
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent
            )
            Spacer(Modifier.height(8.dp))
            af.logs.take(8).forEachIndexed { idx, line ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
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
            onDismiss = { vm.dismissDiversionSheet() },
            onSelectDivert = { cand, landNow -> vm.executeDiversion(cand, landNow) }
        )
    }

    // Arrival & 0-100 Focus Score Certificate Dialog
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
private fun GaugeTile(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(palette.glassElevated, palette.glassSurface)
                )
            )
            .border(0.85.dp, palette.glassBorder, RoundedCornerShape(22.dp))
            .padding(vertical = 13.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = palette.textSecondary,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = MonoFont,
                fontWeight = FontWeight.Bold
            ),
            color = palette.textPrimary,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiversionBottomSheet(
    af: ActiveFlightState,
    lang: AppLang,
    onDismiss: () -> Unit,
    onSelectDivert: (DiversionCandidate, Boolean) -> Unit
) {
    val palette = LocalLiquidPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.sheetBg,
        dragHandle = { IosSheetGrabber() },
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(Strings.t(lang, "divert.title"), style = MaterialTheme.typography.titleLarge, color = palette.semanticRed)
            Text(
                text = Strings.t(lang, "divert.sub", mapOf("alt" to af.telemetry.altitudeFt)),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )

            af.diversionCandidates.forEach { cand ->
                IosGlassCard(contentPadding = PaddingValues(13.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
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
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSelectDivert(cand, false) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.85.dp, palette.semanticAmber.copy(alpha = 0.7f))
                        ) {
                            Text(Strings.t(lang, "divert.reroute"), color = palette.semanticAmber, fontSize = 13.sp)
                        }
                        Button(
                            onClick = { onSelectDivert(cand, true) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.semanticRed)
                        ) {
                            Text(Strings.t(lang, "divert.now"), color = Color(0xFF1A0807), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
            }

            Text(Strings.t(lang, "divert.note"), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(Strings.t(lang, "divert.cancel"), color = palette.accent)
            }
            Spacer(Modifier.height(8.dp))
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
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(palette.sheetBg)
                .border(
                    1.dp,
                    if (isDiverted) palette.semanticAmber.copy(alpha = 0.55f) else palette.accent.copy(alpha = 0.55f),
                    RoundedCornerShape(26.dp)
                )
                .padding(20.dp)
        ) {
            Column {
                Text(
                    text = if (isDiverted) {
                        Strings.t(lang, "arrival.titleDivert", mapOf("city" to record.destCity, "iata" to record.destIata))
                    } else {
                        Strings.t(lang, "arrival.title", mapOf("city" to record.destCity))
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (isDiverted) {
                        Strings.t(lang, "arrival.subDivert", mapOf("fn" to record.flightNumber))
                    } else {
                        Strings.t(lang, "arrival.sub", mapOf("fn" to record.flightNumber, "carrier" to record.airlineName))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )

                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CertStat(Strings.t(lang, "arrival.mDur"), AviationEngine.formatDurationCompact(record.blockDurationMin), Modifier.weight(1f))
                    CertStat(Strings.t(lang, "arrival.mDist"), "${record.distanceKm} km", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CertStat(Strings.t(lang, "arrival.mAc"), "${record.aircraftCode} · ${record.seat}", Modifier.weight(1f))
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
                        color = palette.textPrimary,
                        background = palette.accentSoft,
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

                Spacer(Modifier.height(10.dp))
                Text(
                    text = Strings.t(lang, "arrival.locNote", mapOf("iata" to record.destIata, "city" to record.destCity)),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.accent
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onViewLogbook,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("arrival_view_log_btn"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(0.85.dp, palette.glassBorder)
                    ) {
                        Text(Strings.t(lang, "arrival.viewLog"), color = palette.textPrimary, fontSize = 13.sp)
                    }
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
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.65.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = palette.textMuted)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
    }
}
