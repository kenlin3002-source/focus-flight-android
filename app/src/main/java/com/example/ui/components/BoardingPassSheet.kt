package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AviationDatabase
import com.example.data.AviationEngine
import com.example.data.FlightPlan
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardingPassSheet(
    plans: List<FlightPlan>,
    activeLegIdx: Int,
    onSelectLeg: (Int) -> Unit,
    passengerName: String,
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = 0.44f),
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
    ) {
        val sheetShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            palette.sheetBg.copy(alpha = 0.56f),
                            palette.sheetBg.copy(alpha = 0.72f),
                            palette.sheetBg.copy(alpha = 0.84f)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.44f),
                            Color.White.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    ),
                    shape = sheetShape
                )
                .drawBehind {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.34f),
                                Color.White.copy(alpha = 0.16f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(size.width * 0.10f, 1.4f),
                        end = Offset(size.width * 0.90f, 1.4f),
                        strokeWidth = 1.8f
                    )
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                IosSheetGrabber()

                // Multi-leg switcher if connecting itinerary
                if (plans.size > 1) {
                    IosSegmentedControl(
                        options = plans.mapIndexed { idx, p ->
                            idx to Strings.t(
                                lang,
                                "bp.legTab",
                                mapOf("num" to (idx + 1), "from" to p.origin.iata, "to" to p.dest.iata)
                            )
                        },
                        selected = activeLegIdx,
                        onSelect = onSelectLeg
                    )
                }

                // Translucent Frosted Liquid Glass Airline e-Boarding Pass card (transparent glass corners & punched notches)
                val ticketShape = RoundedCornerShape(28.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .clip(ticketShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    palette.sheetBg.copy(alpha = 0.68f),
                                    palette.sheetBg.copy(alpha = 0.78f)
                                )
                            )
                        )
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.16f),
                                    Color.White.copy(alpha = 0.06f),
                                    Color.White.copy(alpha = 0.11f)
                                ),
                                start = Offset(0f, 0f),
                                end = Offset(700f, 950f)
                            )
                        )
                        .border(
                            width = 1.1.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.54f),
                                    airlineAccent.copy(alpha = 0.34f),
                                    Color.White.copy(alpha = 0.16f),
                                    Color.White.copy(alpha = 0.36f)
                                )
                            ),
                            shape = ticketShape
                        )
                        .drawBehind {
                            // Luminous specular glass reflection along top ticket rim
                            drawLine(
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.42f),
                                        Color.White.copy(alpha = 0.14f),
                                        Color.Transparent
                                    )
                                ),
                                start = Offset(size.width * 0.08f, 1.5f),
                                end = Offset(size.width * 0.92f, 1.5f),
                                strokeWidth = 1.8f
                            )
                        }
                ) {
                    // Header livery band
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(airlineAccent.copy(alpha = 0.22f), Color.Transparent)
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
                            size = 38.dp
                        )
                        Column {
                            Text(
                                text = plan.airline.displayName(lang),
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = plan.airline.alliance.ifBlank { Strings.t(lang, "bp.title") },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                    IosBadgePill(
                        text = plan.cabin,
                        color = palette.textPrimary,
                        background = Color.White.copy(alpha = 0.14f),
                        mono = true
                    )
                }

                // Route hero row (ORIG -> DEST) — clean city names matching website
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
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
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = plan.depLocal,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
                            color = palette.accent
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = plan.flightNumber,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "─── ✈ ───",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Text(
                            text = AviationEngine.formatDurationCompact(plan.blockMin),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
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
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(2.dp))
                        val dayTag = if (plan.dayOffset > 0) " +${plan.dayOffset}" else ""
                        Text(
                            text = "${plan.arrLocal}$dayTag",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
                            color = palette.textPrimary
                        )
                    }
                }

                // Info Grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BpField("PASSENGER", passengerName.ifBlank { "PILOT/FOCUS" })
                    BpField("TERM / GATE", "${plan.terminal} · ${plan.gate}")
                    BpField("SEAT", plan.seat, highlight = palette.accent)
                    BpField("AIRCRAFT", plan.aircraft.code)
                }

                // Perforated tear-off divider with genuine transparent punched-out glass notches
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val notchR = 11.dp.toPx()
                        drawLine(
                            color = Color.White.copy(alpha = 0.26f),
                            start = Offset(notchR + 6f, size.height / 2f),
                            end = Offset(size.width - notchR - 6f, size.height / 2f),
                            strokeWidth = 1.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                        // Punch true transparent semicircle cutouts from the glass card edges
                        drawCircle(
                            color = Color.Transparent,
                            radius = notchR,
                            center = Offset(0f, size.height / 2f),
                            blendMode = BlendMode.Clear
                        )
                        drawCircle(
                            color = Color.Transparent,
                            radius = notchR,
                            center = Offset(size.width, size.height / 2f),
                            blendMode = BlendMode.Clear
                        )
                    }
                }

                // Stub metadata + PDF417-style deterministic barcode
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        BpField("PNR", plan.pnr)
                        BpField("E-TKT", plan.etkt)
                        BpField("REG", plan.tailRegistration)
                    }

                    // Barcode strip
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.94f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        val seed = remember(plan.pnr, plan.etkt) { AviationEngine.hashStr("${plan.pnr}-${plan.etkt}") }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            var x = 0f
                            var h = seed.toLong() + 12345L
                            while (x < size.width - 4f) {
                                h = (h * 1103515245L + 12345L) and 0x7FFFFFFFL
                                val w = ((h % 4) + 1.5f).toFloat() * 1.4f
                                val drawBar = ((h shr 4) % 3) != 0L
                                if (drawBar) {
                                    drawRect(
                                        color = Color(0xFF0A1018),
                                        topLeft = Offset(x, 0f),
                                        size = Size(w.coerceAtMost(size.width - x), size.height)
                                    )
                                }
                                x += w + 2.2f
                            }
                        }
                    }
                }
            }

            // 1:1 Real-time notice + Auto Audio iOS Toggle (frosted focus block)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(palette.sheetBg.copy(alpha = 0.66f))
            ) {
                IosGlassCard(
                    cornerRadius = 26.dp,
                    elevated = true,
                    contentPadding = PaddingValues(15.dp)
                ) {
                    Text(
                        text = Strings.t(lang, "bp.realBadgeTitle"),
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = Strings.t(lang, "bp.realBadgeSub"),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    IosInsetDivider(0.dp)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = Strings.t(lang, "bp.autoAudio"),
                            style = MaterialTheme.typography.bodyMedium,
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
            }

            // Primary Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(0.38f)
                        .heightIn(min = 50.dp)
                        .testTag("bp_back_button"),
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White.copy(alpha = 0.08f)
                    ),
                    border = BorderStroke(0.9.dp, Color.White.copy(alpha = 0.26f))
                ) {
                    Text(Strings.t(lang, "bp.back"), color = palette.textPrimary)
                }
                IosPrimaryButton(
                    text = Strings.t(lang, "bp.depart"),
                    onClick = onDepart,
                    containerColor = palette.accent,
                    contentColor = palette.accentOnFill,
                    modifier = Modifier
                        .weight(0.62f)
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
private fun BpField(label: String, value: String, highlight: Color? = null) {
    val palette = LocalLiquidPalette.current
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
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
