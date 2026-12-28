package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.AviationDatabase
import com.example.data.AviationEngine
import com.example.data.FlightPlan
import com.example.data.OperationMode
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class BoardingPassHeaderFields(
    val headerTitle: String,
    val headerSubtitle: String,
    val centerFlightLabel: String,
    val seatValue: String,
    val isClosedLoop: Boolean,
    val boardingValue: String
)

/**
 * Pure helper mapping a [FlightPlan] to mode-specific Boarding Pass display labels
 * without altering ticket geometry or unified sheet height.
 */
internal fun buildBoardingPassHeaderFields(plan: FlightPlan, lang: AppLang): BoardingPassHeaderFields =
    when (plan.operationMode) {
        OperationMode.CHARTER_PRIVATE -> BoardingPassHeaderFields(
            headerTitle = Strings.t(lang, "bp.privateHeader"),
            headerSubtitle = Strings.t(lang, "bp.privateSub"),
            centerFlightLabel = plan.tailRegistration,
            seatValue = plan.seat,
            isClosedLoop = false,
            boardingValue = "NOW"
        )
        OperationMode.AIR_FORCE -> {
            val subKey = when {
                plan.missionType == AviationEngine.MISSION_TYPE_CAP -> "bp.airForceCapSub"
                plan.missionType == AviationEngine.MISSION_TYPE_CIRCUMNAV -> "bp.airForceLoopSub"
                plan.usesAar -> "bp.airForceAarSub"
                else -> "bp.airForceSub"
            }
            val seatVal = if (plan.seat == AviationEngine.AIR_FORCE_SEAT_AAR || (plan.usesAar && plan.aircraft.airRefuelCapable)) {
                AviationEngine.AIR_FORCE_SEAT_AAR
            } else {
                AviationEngine.AIR_FORCE_SEAT_PILOT
            }
            BoardingPassHeaderFields(
                headerTitle = plan.flightNumber,
                headerSubtitle = Strings.t(lang, subKey),
                centerFlightLabel = plan.flightNumber,
                seatValue = seatVal,
                isClosedLoop = plan.corridor.isClosedLoop,
                boardingValue = "NOW"
            )
        }
        OperationMode.COMMERCIAL -> BoardingPassHeaderFields(
            headerTitle = plan.airline.displayName(lang),
            headerSubtitle = plan.airline.alliance.ifBlank { plan.cabin },
            centerFlightLabel = plan.flightNumber,
            seatValue = plan.seat,
            isClosedLoop = false,
            boardingValue = plan.boardingLocal.ifBlank { plan.depLocal }
        )
    }

/**
 * Pure single-line itinerary summary shown inside the fixed-height strip above the ticket card.
 * Example (tech stop): `TPE → KEF · TECH STOP 35m → LHR`
 */
internal fun buildItineraryStripText(plans: List<FlightPlan>, lang: AppLang): String {
    if (plans.isEmpty()) return ""
    if (plans.size == 1) {
        val p = plans.first()
        val dur = AviationEngine.formatDurationCompact(p.blockMin)
        if (p.operationMode == OperationMode.AIR_FORCE && p.corridor.isClosedLoop) {
            val missionName = p.corridor.displayName(lang)
            val aarPart = if (p.usesAar) " · ${Strings.t(lang, "bp.strip.aar")}" else ""
            return "${p.origin.iata} ↻ $missionName$aarPart · $dur"
        }
        if (p.operationMode == OperationMode.AIR_FORCE && p.usesAar) {
            return "${p.origin.iata} → ${p.dest.iata} · ${Strings.t(lang, "bp.strip.aar")} · $dur"
        }
        val nonstop = Strings.t(lang, "bp.strip.nonstop")
        return "${p.origin.iata} → ${p.dest.iata} · $nonstop $dur"
    }
    val sb = StringBuilder()
    plans.forEachIndexed { idx, p ->
        if (idx == 0) sb.append(p.origin.iata)
        sb.append(" → ").append(p.dest.iata)
        if (idx < plans.lastIndex && p.layoverAfterMin > 0) {
            val dur = AviationEngine.formatDurationCompact(p.layoverAfterMin)
            val isTech = p.isTechStopLeg ||
                p.operationMode == OperationMode.CHARTER_PRIVATE ||
                p.operationMode == OperationMode.AIR_FORCE
            val stopLabel = Strings.t(
                lang,
                if (isTech) "bp.strip.techStop" else "bp.strip.layover",
                mapOf("dur" to dur)
            )
            sb.append(" · ").append(stopLabel)
        }
    }
    return sb.toString()
}

/**
 * Full-fidelity iOS Liquid Glass e-Boarding Pass Sheet:
 * - High-opacity frosted glass sheet (ZERO underlying text bleed!)
 * - Unified fixed visual height across direct, 1–2 stop layovers, and tech stops via a
 *   fixed-height single-line itinerary strip positioned above the perforated ticket card.
 * - Editable passenger name, Date, Timezones, Distance, Boarding/Closes/Zone/Seq,
 *   Mini Aircraft + ATC Route, Baggage & Focus Goal Remarks, 2D PDF417 + BCBP, and Tear-off Stub QR Code.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardingPassSheet(
    plans: List<FlightPlan>,
    activeLegIdx: Int,
    onSelectLeg: (Int) -> Unit,
    passengerName: String,
    onPassengerNameChange: (String) -> Unit,
    autoAudio: Boolean,
    onToggleAutoAudio: (Boolean) -> Unit,
    lang: AppLang,
    db: AviationDatabase?,
    onDismiss: () -> Unit,
    onDepart: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val plan = plans.getOrElse(activeLegIdx) { plans.firstOrNull() } ?: return
    val airlineAccent = remember(plan.airline.color, palette) {
        parseHexColor(plan.airline.color, palette.accent)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var paxEdit by remember(passengerName) { mutableStateOf(passengerName.ifBlank { "PILOT/FOCUS" }) }
    val todayLabel = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)).uppercase()
    }
    val bpFields = remember(plan, lang) { buildBoardingPassHeaderFields(plan, lang) }
    val aircraftImgPath = remember(db, plan.aircraft.code) {
        db?.let { AviationEngine.aircraftAssetPath(it, plan.aircraft.code) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = if (palette.isDark) 0.58f else 0.36f),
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                IosSheetGrabber()

                // Fixed-height single-line itinerary strip above the ticket card:
                // guarantees identical sheet & card height across nonstop, 1–2 stop layovers, and tech stops.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(palette.tonalFill)
                        .border(
                            0.65.dp,
                            palette.glassRimStart.copy(alpha = if (palette.isDark) 0.24f else 0.55f),
                            CircleShape
                        )
                        .padding(horizontal = 10.dp)
                        .testTag("bp_itinerary_strip"),
                    contentAlignment = Alignment.Center
                ) {
                    if (plans.size == 1) {
                        Text(
                            text = buildItineraryStripText(plans, lang),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFont,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp
                            ),
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            plans.forEachIndexed { idx, legPlan ->
                                val isActiveLeg = idx == activeLegIdx
                                val legLabel = if (idx == 0) {
                                    "${legPlan.origin.iata} → ${legPlan.dest.iata}"
                                } else {
                                    "→ ${legPlan.dest.iata}"
                                }
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isActiveLeg) palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.16f)
                                            else Color.Transparent
                                        )
                                        .iosPressClickable { onSelectLeg(idx) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("bp_leg_chip_$idx"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = legLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = MonoFont,
                                            fontWeight = if (isActiveLeg) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isActiveLeg) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (idx < plans.lastIndex && legPlan.layoverAfterMin > 0) {
                                    val isTech = legPlan.isTechStopLeg ||
                                        legPlan.operationMode == OperationMode.CHARTER_PRIVATE ||
                                        legPlan.operationMode == OperationMode.AIR_FORCE
                                    val stopText = Strings.t(
                                        lang,
                                        if (isTech) "bp.strip.techStop" else "bp.strip.layover",
                                        mapOf("dur" to AviationEngine.formatDurationCompact(legPlan.layoverAfterMin))
                                    )
                                    Text(
                                        text = "· $stopText",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = MonoFont,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = palette.accent,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = if (idx == 0) Modifier.testTag("bp_stop_pill") else Modifier
                                    )
                                }
                            }
                        }
                    }
                }

                // Crisp e-Boarding Pass Ticket with genuine transparent punched notches
                val ticketShape = RoundedCornerShape(DsRadius.lg)
                val ticketSurface = palette.ticketSurface
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .clip(ticketShape)
                        .background(ticketSurface)
                        .border(0.85.dp, palette.glassRimStart.copy(alpha = if (palette.isDark) 0.35f else 0.7f), ticketShape)
                ) {
                    // Header livery band
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(airlineAccent.copy(alpha = if (palette.isDark) 0.28f else 0.14f), Color.Transparent)
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            AirlineLogoBadge(
                                airlineIata = plan.airline.iata,
                                airlineColorHex = plan.airline.color,
                                db = db,
                                size = 36.dp
                            )
                            Column {
                                Text(
                                    text = bpFields.headerTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("bp_header_title")
                                )
                                Text(
                                    text = bpFields.headerSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IosBadgePill(
                            text = plan.cabin,
                            color = palette.textPrimary,
                            background = palette.tonalFill,
                            mono = true
                        )
                    }

                    // Route hero row (ORIG -> DEST)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = plan.origin.iata,
                                style = MaterialTheme.typography.displayMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = plan.origin.displayCity(lang),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${plan.depLocal} ${plan.origin.tzLabel()}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = palette.accent
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = bpFields.centerFlightLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = palette.textPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(Modifier.width(22.dp).height(1.dp).background(palette.divider))
                                if (bpFields.isClosedLoop) {
                                    Text(
                                        text = "↻",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        ),
                                        color = palette.accent
                                    )
                                } else {
                                    PlaneVectorIcon(tint = palette.accent, size = 15.dp, rotationDeg = 90f)
                                }
                                Box(Modifier.width(22.dp).height(1.dp).background(palette.divider))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${AviationEngine.formatDurationCompact(plan.blockMin)} · ${plan.distanceKm} km",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textSecondary
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = plan.dest.iata,
                                style = MaterialTheme.typography.displayMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = plan.dest.displayCity(lang),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dayTag = when {
                                plan.dayOffset > 0 -> " +${plan.dayOffset}"
                                plan.dayOffset < 0 -> " ${plan.dayOffset}"
                                else -> ""
                            }
                            Text(
                                text = "${plan.arrLocal}$dayTag ${plan.dest.tzLabel()}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = palette.textPrimary
                            )
                        }
                    }

                    // Editable Passenger Name + Date row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "PASSENGER",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = palette.textMuted
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                            BasicTextField(
                                value = paxEdit,
                                onValueChange = {
                                    paxEdit = it.uppercase().take(28)
                                    onPassengerNameChange(paxEdit)
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                ),
                                cursorBrush = SolidColor(palette.accent)
                            )
                        }
                        BpField("DATE", todayLabel, alignEnd = true)
                    }

                    // Gate, Boarding, Closes, Zone/Seq, Seat Grid
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        BpField("TERM / GATE", "${plan.terminal} · ${plan.gate}")
                        BpField("BOARD", bpFields.boardingValue, highlight = palette.accent)
                        BpField("ZONE / SEQ", "${plan.zone} · ${plan.seq}")
                        BpField("SEAT", bpFields.seatValue, highlight = palette.accent, alignEnd = true)
                    }

                    // Mini aircraft + ATC route + Baggage / Focus Goal strip
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.tonalFill)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (aircraftImgPath != null) {
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current).data(aircraftImgPath).build(),
                                    contentDescription = plan.aircraft.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.width(64.dp).height(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${plan.aircraft.name} · ${plan.tailRegistration}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = plan.corridor.atsRouteString.ifBlank {
                                        plan.corridor.waypoints.joinToString(" ") { it.ident }
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 16.dp)
                                .testTag("bp_focus_goal_row"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "STATUS CONFIRMED · ${plan.baggage}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textMuted,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = plan.focusGoal.ifBlank { " " },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (plan.focusGoal.isNotBlank()) palette.accent else Color.Transparent,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 8.dp)
                            )
                        }
                    }

                    // Perforated tear-off divider with genuine punched transparent notches
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val notchR = 11.dp.toPx()
                            drawLine(
                                color = palette.divider,
                                start = Offset(notchR + 6f, size.height / 2f),
                                end = Offset(size.width - notchR - 6f, size.height / 2f),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                            drawCircle(Color.Transparent, radius = notchR, center = Offset(0f, size.height / 2f), blendMode = BlendMode.Clear)
                            drawCircle(Color.Transparent, radius = notchR, center = Offset(size.width, size.height / 2f), blendMode = BlendMode.Clear)
                        }
                    }

                    // Stub metadata + 2D PDF417 barcode + Deterministic QR Code
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                BpField("PNR", plan.pnr)
                                BpField("E-TKT", plan.etkt)
                            }
                            // 2D multi-row PDF417-style barcode
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFFAF9F6))
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                val seed = remember(plan.pnr, plan.etkt) { AviationEngine.hashStr("${plan.pnr}-${plan.etkt}") }
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val rows = 4
                                    val rowH = size.height / rows
                                    var h = seed.toLong() + 31337L
                                    for (r in 0 until rows) {
                                        var x = 0f
                                        while (x < size.width - 2f) {
                                            h = (h * 1103515245L + 12345L) and 0x7FFFFFFFL
                                            val w = (((h % 3) + 1f) * 1.3.dp.toPx())
                                            if (((h shr 4) % 5) != 0L) {
                                                drawRect(
                                                    color = Color(0xFF14161A),
                                                    topLeft = Offset(x, r * rowH + 0.5f),
                                                    size = Size(w.coerceAtMost(size.width - x), rowH - 1f)
                                                )
                                            }
                                            x += w + 1.2.dp.toPx()
                                        }
                                    }
                                }
                            }
                            Text(
                                text = plan.bcbpString.ifBlank { " " },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Deterministic 2D QR Code Stub
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFFAF9F6))
                                .padding(6.dp)
                        ) {
                            val qrSeed = remember(plan.etkt, plan.pnr) { AviationEngine.hashStr("QR-${plan.pnr}-${plan.etkt}") }
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val grid = 15
                                val cell = size.width / grid
                                fun finder(ox: Int, oy: Int) {
                                    for (y in 0..4) for (x in 0..4) {
                                        val border = x == 0 || y == 0 || x == 4 || y == 4
                                        val center = x == 2 && y == 2
                                        if (border || center) {
                                            drawRect(
                                                color = Color(0xFF14161A),
                                                topLeft = Offset((ox + x) * cell, (oy + y) * cell),
                                                size = Size(cell, cell)
                                            )
                                        }
                                    }
                                }
                                finder(0, 0)
                                finder(grid - 5, 0)
                                finder(0, grid - 5)
                                var h = qrSeed.toLong() + 991L
                                for (y in 0 until grid) {
                                    for (x in 0 until grid) {
                                        val inFinder = (x < 6 && y < 6) || (x >= grid - 6 && y < 6) || (x < 6 && y >= grid - 6)
                                        if (!inFinder) {
                                            h = (h * 1664525L + 1013904223L) and 0x7FFFFFFFL
                                            if (((h shr 8) and 1L) == 1L) {
                                                drawRect(
                                                    color = Color(0xFF14161A),
                                                    topLeft = Offset(x * cell, y * cell),
                                                    size = Size(cell, cell)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Clean single-row cabin audio preference (no bloated explanation card!)
                LiquidTonalSurface(
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = Strings.t(lang, "bp.autoAudio"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IosToggleSwitch(
                            checked = autoAudio,
                            onCheckedChange = onToggleAutoAudio,
                            modifier = Modifier.testTag("bp_auto_audio_switch")
                        )
                    }
                }

                // Cohesive capsule CTA row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IosSecondaryButton(
                        text = Strings.t(lang, "bp.back"),
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.36f)
                            .testTag("bp_back_button")
                    )
                    IosPrimaryButton(
                        text = Strings.t(lang, "bp.depart"),
                        onClick = onDepart,
                        modifier = Modifier
                            .weight(0.64f)
                            .testTag("bp_depart_button"),
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.FlightTakeoff,
                                contentDescription = null,
                                tint = palette.accentOnFill,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BpField(label: String, value: String, highlight: Color? = null, alignEnd: Boolean = false) {
    val palette = LocalLiquidPalette.current
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = palette.textMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
            color = highlight ?: palette.textPrimary,
            maxLines = 1
        )
    }
}
