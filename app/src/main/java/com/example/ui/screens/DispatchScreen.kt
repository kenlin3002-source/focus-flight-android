package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.ExploreSubView
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun DispatchScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    modifier: Modifier = Modifier
) {
    val db = ui.db ?: return
    val d = ui.dispatch
    val lang = ui.lang
    val palette = LocalLiquidPalette.current

    var searchMode by remember { mutableStateOf<String?>(null) } // "origin" or "dest"

    val selectedItin = d.itineraries.getOrNull(d.selectedItineraryIndex)
    val selectedLeg = selectedItin?.legs?.getOrNull(d.selectedLegIndex)
    val selectedAirline = d.selectedCarrierCode?.let { db.airlineByIata[it] }
    val selectedAircraft = d.selectedAircraftCode?.let { db.aircraftByCode[it] } ?: d.availableAircraft.firstOrNull()
    val selectedCorridor = d.corridors.firstOrNull { it.id == d.selectedCorridorId } ?: d.corridors.firstOrNull()
    val selectedSched = d.schedules.getOrNull(d.selectedScheduleIndex)
    val metroSiblings = remember(db, d.origin?.iata) {
        d.origin?.let { AviationEngine.getMetroSiblings(db, it.iata) } ?: emptyList()
    }

    val searchBlur by animateDpAsState(
        targetValue = if (searchMode != null) 18.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dispatchSearchBlur"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (searchBlur > 0.5.dp) Modifier.blur(searchBlur, BlurredEdgeTreatment.Unbounded)
                else Modifier
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // STEP 01 · ROUTE
            IosGlassCard {
                StepHeader(
                    kicker = Strings.t(lang, "dispatch.step1.kicker"),
                    title = Strings.t(lang, "dispatch.step1.title"),
                    trailingBadge = selectedLeg?.let {
                        Strings.t(lang, "dispatch.step1.carriers", mapOf("count" to it.carriers.size))
                    }
                )
                Spacer(Modifier.height(12.dp))

                // Origin & Destination Airport Selectors
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AirportPickerTile(
                        label = Strings.t(lang, "dispatch.from.label"),
                        airport = d.origin,
                        lang = lang,
                        locked = false,
                        onClick = { searchMode = "origin" },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dispatch_origin_picker")
                    )

                    IconButton(
                        onClick = { vm.swapOriginAndDest() },
                        modifier = Modifier.testTag("dispatch_swap_button")
                    ) {
                        LiquidIconCircle(
                            icon = Icons.Rounded.SwapHoriz,
                            size = 38.dp,
                            iconSize = 18.dp,
                            tint = palette.textPrimary,
                            contentDescription = "Swap airports"
                        )
                    }

                    AirportPickerTile(
                        label = Strings.t(lang, "dispatch.to.label"),
                        airport = d.dest,
                        lang = lang,
                        locked = false,
                        onClick = { searchMode = "dest" },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dispatch_dest_picker")
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Natural current station hint (no lock UI or reset button on Dispatch — reset lives in Settings)
                Text(
                    text = if (ui.account.locationLocked) {
                        Strings.t(
                            lang,
                            "dispatch.staying.hint",
                            mapOf("iata" to ui.account.currentAirport)
                        )
                    } else {
                        Strings.t(lang, "dispatch.from.firstHint")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )

                // Metro transfer pills (e.g., TPE <-> TSA, HND <-> NRT)
                if (metroSiblings.isNotEmpty() && d.origin != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = Strings.t(lang, "dispatch.metro.label"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        metroSiblings.forEach { sib ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(0.75.dp, palette.glassBorder, CircleShape)
                                    .iosPressClickable { vm.setOrigin(sib) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "${sib.iata} ${sib.displayCity(lang)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                IosInsetDivider(0.dp)
                Spacer(Modifier.height(14.dp))

                // Continuous 15m - 1200m Codex-Style Fat Tactile Focus Duration Slider
                val win = max(18, (d.durationTargetMin * 0.28).roundToInt())
                val minM = max(15, d.durationTargetMin - win)
                val maxM = d.durationTargetMin + win
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Strings.t(lang, "dispatch.duration.kicker"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Text(
                            text = Strings.t(
                                lang,
                                "dispatch.duration.desc",
                                mapOf(
                                    "min" to AviationEngine.formatDurationCompact(minM),
                                    "max" to AviationEngine.formatDurationCompact(maxM)
                                )
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted
                        )
                    }
                    IosBadgePill(
                        text = AviationEngine.formatDurationCompact(d.durationTargetMin),
                        color = palette.textPrimary,
                        background = palette.accentSoft,
                        mono = true
                    )
                }

                Spacer(Modifier.height(10.dp))
                LiquidGlassFatSlider(
                    value = d.durationTargetMin.toFloat(),
                    valueRange = 15f..1200f,
                    stepSize = 15f,
                    onValueChange = { vm.setDurationTarget(it.roundToInt()) },
                    leadingLabel = if (lang == AppLang.EN) "15m" else "15分",
                    trailingLabel = AviationEngine.formatDurationCompact(d.durationTargetMin),
                    tickCount = 8,
                    modifier = Modifier.testTag("dispatch_duration_slider")
                )
                Spacer(Modifier.height(10.dp))

                // Featured real destinations matching duration
                if (d.featuredDests.isEmpty()) {
                    Text(
                        text = Strings.t(lang, "dispatch.feat.empty"),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(d.featuredDests, key = { "${it.origin.iata}-${it.dest.iata}" }) { feat ->
                            val isSelected = feat.dest.iata == d.dest?.iata && feat.origin.iata == d.origin?.iata
                            FeaturedDestCard(
                                feat = feat,
                                selected = isSelected,
                                lang = lang,
                                onClick = {
                                    vm.setDestination(
                                        airport = feat.dest,
                                        switchOrigin = if (feat.isSiblingOrigin) feat.origin else null
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // STEP 02 · AIRLINE, CONNECTING ITINERARIES & SCHEDULE
            IosGlassCard {
                val matchBadge = when {
                    selectedItin == null -> Strings.t(lang, "dispatch.match.none")
                    selectedItin.stops == 0 -> Strings.t(
                        lang,
                        "dispatch.match.direct",
                        mapOf("count" to selectedItin.legs.first().carriers.size)
                    )
                    else -> Strings.t(lang, "dispatch.match.conn", mapOf("stops" to selectedItin.stops))
                }
                StepHeader(
                    kicker = Strings.t(lang, "dispatch.step2.kicker"),
                    title = Strings.t(lang, "dispatch.step2.title"),
                    trailingBadge = matchBadge
                )
                Spacer(Modifier.height(12.dp))

                if (selectedItin == null || selectedLeg == null) {
                    Text(
                        text = Strings.t(lang, "dispatch.noRoute"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.semanticAmber
                    )
                } else {
                    // Multi-itinerary selector (always visible whenever direct + 1-stop / connecting choices exist)
                    if (d.itineraries.size > 1 || selectedItin.stops > 0) {
                        Text(
                            text = Strings.t(lang, "dispatch.conn.alert"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.accent
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(d.itineraries.indices.toList()) { idx ->
                                val itn = d.itineraries[idx]
                                val active = idx == d.selectedItineraryIndex
                                val titleText = if (itn.stops == 0) {
                                    Strings.t(lang, "dispatch.conn.directChip")
                                } else {
                                    "VIA ${itn.viaIatas.joinToString(" · ")}"
                                }
                                val subMeta = buildString {
                                    append(AviationEngine.formatDurationCompact(itn.totalBlockMin))
                                    if (itn.stops > 0 && itn.layovers.isNotEmpty()) {
                                        append(" · ")
                                        append(
                                            if (itn.sameCarrier) Strings.t(lang, "dispatch.conn.sameCarrier")
                                            else "${itn.layovers.first()}m"
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (active) palette.accentSoft else Color.White.copy(alpha = 0.07f))
                                        .border(
                                            0.95.dp,
                                            if (active) palette.accent else palette.glassBorder,
                                            RoundedCornerShape(20.dp)
                                        )
                                        .iosPressClickable { vm.selectItinerary(idx) }
                                        .padding(horizontal = 14.dp, vertical = 9.dp)
                                        .testTag("dispatch_itin_chip_$idx")
                                ) {
                                    Column {
                                        Text(
                                            text = titleText,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (active) palette.accent else palette.textPrimary
                                        )
                                        Text(
                                            text = subMeta,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                            color = palette.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                        if (selectedItin.legs.size > 1) {
                            Spacer(Modifier.height(10.dp))
                            IosSegmentedControl(
                                options = selectedItin.legs.mapIndexed { idx, leg ->
                                    idx to "${leg.origin.iata} → ${leg.dest.iata}"
                                },
                                selected = d.selectedLegIndex,
                                onSelect = { vm.selectLeg(it) }
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    // Carrier chips with real AirlineLogoBadge
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(selectedLeg.carriers) { code ->
                            val al = db.airlineByIata[code]
                            val isSel = code == d.selectedCarrierCode
                            val accent = parseHexColor(al?.color, palette.accent)
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(if (isSel) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                                    .border(
                                        1.dp,
                                        if (isSel) accent.copy(alpha = 0.85f) else palette.glassBorder,
                                        RoundedCornerShape(20.dp)
                                    )
                                    .iosPressClickable { vm.selectCarrier(code) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AirlineLogoBadge(
                                    airlineIata = code,
                                    airlineColorHex = al?.color ?: "#7EE0C6",
                                    db = db,
                                    size = 30.dp
                                )
                                Column {
                                    Text(
                                        text = al?.displayName(lang) ?: code,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                        color = palette.textPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = code,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    // Schedules list
                    if (d.schedules.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Strings.t(lang, "dispatch.schedule.label"),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            Text(
                                text = if (d.schedules.first().isReal) Strings.t(lang, "dispatch.schedule.real")
                                else Strings.t(lang, "dispatch.schedule.est"),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(d.schedules.indices.toList()) { idx ->
                                val slot = d.schedules[idx]
                                val isSel = idx == d.selectedScheduleIndex
                                Column(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                                        .border(
                                            0.9.dp,
                                            if (isSel) palette.accent else palette.glassBorder,
                                            RoundedCornerShape(20.dp)
                                        )
                                        .iosPressClickable { vm.selectSchedule(idx) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = slot.flightNumber,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSel) palette.accent else palette.textPrimary
                                    )
                                    val dayMark = if (slot.dayOffset > 0) "+${slot.dayOffset}" else ""
                                    Text(
                                        text = "${slot.dep} → ${slot.arr}$dayMark",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                                        color = palette.textSecondary
                                    )
                                    Text(
                                        text = "${slot.aircraftCode} · ${slot.terminal}/${slot.gate}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = palette.textMuted
                                    )
                                }
                            }
                        }
                    }

                    // Seat selector
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = Strings.t(lang, "dispatch.seat.label"),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    val seatKeys = listOf("01A", "04K", "12A", "24C", "31F")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        seatKeys.forEach { seat ->
                            val isSel = d.selectedSeat == seat
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                                    .border(
                                        0.85.dp,
                                        if (isSel) palette.accent else palette.glassBorder,
                                        CircleShape
                                    )
                                    .iosPressClickable { vm.selectSeat(seat) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = Strings.t(lang, "dispatch.seat.$seat"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) palette.accent else palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            // STEP 03 · AIRCRAFT, FOCUS TAG & GOAL
            if (selectedAircraft != null && selectedLeg != null) {
                IosGlassCard {
                    StepHeader(
                        kicker = Strings.t(lang, "dispatch.step3.kicker"),
                        title = Strings.t(lang, "dispatch.step3.title"),
                        trailingBadge = Strings.t(lang, "dispatch.step3.hint")
                    )
                    Spacer(Modifier.height(12.dp))

                    val tailReg = remember(selectedAirline, selectedAircraft, selectedSched) {
                        if (selectedAirline != null) {
                            AviationEngine.generateTailRegistration(
                                selectedAirline,
                                selectedAircraft.code,
                                selectedSched?.flightNumber ?: "${selectedAirline.iata} 101"
                            )
                        } else "B-18901"
                    }
                    AircraftProfileCard(
                        aircraft = selectedAircraft,
                        airline = selectedAirline,
                        tailReg = tailReg,
                        db = db
                    )
                    Spacer(Modifier.height(10.dp))

                    // 4 Aircraft Specs row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SpecMiniTile(Strings.t(lang, "dispatch.spec.speed"), "${selectedAircraft.cruiseKmh} km/h", Modifier.weight(1f))
                        SpecMiniTile(Strings.t(lang, "dispatch.spec.mach"), "M${selectedAircraft.mach}", Modifier.weight(1f))
                        SpecMiniTile(Strings.t(lang, "dispatch.spec.alt"), "FL${selectedAircraft.cruiseAltFt / 100}", Modifier.weight(1f))
                        SpecMiniTile(Strings.t(lang, "dispatch.spec.range"), "${selectedAircraft.maxRangeKm} km", Modifier.weight(1f))
                    }

                    // Active Fleet selector
                    if (d.availableAircraft.size > 1) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = Strings.t(lang, "dispatch.fleet.label"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(d.availableAircraft, key = { it.code }) { ac ->
                                val isSel = ac.code == selectedAircraft.code
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                                        .border(
                                            0.85.dp,
                                            if (isSel) palette.accent else palette.glassBorder,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .iosPressClickable { vm.selectAircraft(ac.code) }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = "${ac.code} · ${ac.name.substringAfter(' ')}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = if (isSel) palette.accent else palette.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    IosInsetDivider(0.dp)
                    Spacer(Modifier.height(12.dp))

                    // Focus Tag chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = Strings.t(lang, "dispatch.tag.label"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        TextButton(onClick = { vm.openExploreSubView(ExploreSubView.TAGS) }) {
                            Text(Strings.t(lang, "dispatch.tag.manage"), color = palette.accent, fontSize = 12.sp)
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ui.account.tags, key = { it.id }) { tag ->
                            val isSel = tag.id == d.selectedTagId
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                                    .border(0.9.dp, if (isSel) palette.accent else palette.glassBorder, CircleShape)
                                    .iosPressClickable { vm.selectTag(tag.id) }
                                    .padding(horizontal = 13.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FocusTagIcon(
                                    tagId = tag.id,
                                    iconKey = tag.icon,
                                    tint = if (isSel) palette.accent else palette.textSecondary,
                                    size = 15.dp
                                )
                                Text(
                                    text = Strings.tagDisplayName(lang, tag.id, tag.name),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) palette.textPrimary else palette.textSecondary
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = d.focusGoal,
                        onValueChange = { vm.updateFocusGoal(it) },
                        label = { Text(Strings.t(lang, "dispatch.goal.label")) },
                        placeholder = { Text(Strings.t(lang, "dispatch.goal.placeholder"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.glassBorder,
                            focusedContainerColor = palette.glassInput,
                            unfocusedContainerColor = palette.glassInput,
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dispatch_goal_input")
                    )
                }
            }

            // STEP 04 · AIRWAY CORRIDORS & LIVE RADAR PREVIEW
            if (d.corridors.isNotEmpty() && selectedCorridor != null) {
                IosGlassCard {
                    StepHeader(
                        kicker = Strings.t(lang, "dispatch.step4.kicker"),
                        title = Strings.t(lang, "dispatch.step4.title"),
                        trailingBadge = selectedCorridor.code
                    )
                    Spacer(Modifier.height(10.dp))

                    RadarMapCanvas(
                        worldPolygons = db.worldPolygons,
                        corridors = d.corridors,
                        activeCorridorId = selectedCorridor.id,
                        accentColor = palette.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                    )

                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        d.corridors.forEach { corr ->
                            val isSel = corr.id == selectedCorridor.id
                            val windStr = when {
                                corr.windMin < 0 -> Strings.t(lang, "dispatch.airway.tailwind", mapOf("delta" to corr.windMin))
                                corr.windMin > 0 -> Strings.t(lang, "dispatch.airway.headwind", mapOf("delta" to corr.windMin))
                                else -> Strings.t(lang, "dispatch.airway.calm")
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                                    .border(
                                        0.9.dp,
                                        if (isSel) palette.accent else palette.glassBorder,
                                        RoundedCornerShape(22.dp)
                                    )
                                    .iosPressClickable { vm.selectCorridor(corr.id) }
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = corr.displayName(lang),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IosBadgePill(
                                        text = windStr,
                                        color = if (corr.windMin <= 0) palette.semanticGreen else palette.semanticAmber
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = corr.displayDesc(lang),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                    maxLines = 2
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = corr.waypoints.joinToString(" → ") { it.ident },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                    color = palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Floating Liquid Glass Action Bar (Block time preview + Issue Boarding Pass)
        if (selectedItin != null) {
            val windDelta = selectedCorridor?.windMin ?: 0
            val totalMin = max(15, selectedItin.totalBlockMin + windDelta)
            val subText = if (selectedItin.legs.size == 1) {
                val gnd = if (totalMin < 45) 8 else if (totalMin < 120) 14 else 18
                Strings.t(
                    lang,
                    "dispatch.preview.subSingle",
                    mapOf("total" to totalMin, "air" to max(8, totalMin - gnd), "gnd" to gnd)
                )
            } else {
                Strings.t(
                    lang,
                    "dispatch.preview.subMulti",
                    mapOf(
                        "legs" to selectedItin.legs.size,
                        "fly" to AviationEngine.formatDurationCompact(selectedItin.totalAirMin),
                        "lay" to AviationEngine.formatDurationCompact(selectedItin.layovers.sum())
                    )
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                palette.glassBar.copy(alpha = 0.90f),
                                palette.glassBar.copy(alpha = 0.97f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.40f),
                                Color.White.copy(alpha = 0.12f),
                                Color.White.copy(alpha = 0.24f)
                            )
                        ),
                        shape = RoundedCornerShape(30.dp)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${Strings.t(lang, "dispatch.preview.kicker")} · ${AviationEngine.formatDurationCompact(totalMin)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.accent
                        )
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    IosPrimaryButton(
                        text = Strings.t(lang, "dispatch.preview.cta"),
                        onClick = { vm.openBoardingPassSheet() },
                        modifier = Modifier.testTag("dispatch_issue_bp_button")
                    )
                }
            }
        }
    }

    // Airport Search ModalBottomSheet
    if (searchMode != null) {
        AirportSearchSheet(
            db = db,
            lang = lang,
            title = if (searchMode == "origin") Strings.t(lang, "dispatch.from.label") else Strings.t(lang, "dispatch.to.label"),
            onDismiss = { searchMode = null },
            onSelect = { ap ->
                if (searchMode == "origin") vm.setOrigin(ap) else vm.setDestination(ap)
                searchMode = null
            }
        )
    }

    // Boarding Pass Preview Sheet
    if (d.showBoardingPassSheet && d.boardingPassPlans.isNotEmpty()) {
        BoardingPassSheet(
            plans = d.boardingPassPlans,
            activeLegIdx = d.boardingPassLegIdx,
            onSelectLeg = { vm.selectBoardingPassLeg(it) },
            passengerName = ui.account.passengerName,
            autoAudio = ui.account.autoCabinAudio,
            onToggleAutoAudio = { vm.toggleAutoCabinAudioPref(it) },
            lang = lang,
            db = db,
            onDismiss = { vm.dismissBoardingPassSheet() },
            onDepart = { vm.boardAndDepart() }
        )
    }
}

@Composable
private fun StepHeader(kicker: String, title: String, trailingBadge: String? = null) {
    val palette = LocalLiquidPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = kicker, style = MaterialTheme.typography.labelSmall, color = palette.accent)
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
        }
        if (!trailingBadge.isNullOrBlank()) {
            IosBadgePill(
                text = trailingBadge,
                color = palette.textPrimary,
                background = Color.White.copy(alpha = 0.10f)
            )
        }
    }
}

@Composable
private fun AirportPickerTile(
    label: String,
    airport: Airport?,
    lang: AppLang,
    locked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(palette.glassInput)
            .border(
                0.9.dp,
                if (locked) palette.semanticAmber.copy(alpha = 0.48f) else palette.glassBorder,
                RoundedCornerShape(22.dp)
            )
            .iosPressClickable(enabled = !locked, onClick = onClick)
            .padding(14.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textMuted
        )
        Text(
            text = airport?.iata ?: "---",
            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
            color = palette.textPrimary
        )
        Text(
            text = airport?.displayCity(lang) ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FeaturedDestCard(
    feat: FeaturedDest,
    selected: Boolean,
    lang: AppLang,
    onClick: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (selected) palette.accentSoft else Color.White.copy(alpha = 0.07f))
            .border(
                1.dp,
                if (selected) palette.accent else palette.glassBorder,
                RoundedCornerShape(22.dp)
            )
            .iosPressClickable(onClick = onClick)
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = feat.dest.iata,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                color = if (selected) palette.accent else palette.textPrimary
            )
            Text(
                text = AviationEngine.formatDurationCompact(feat.blockMin),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                color = palette.textSecondary
            )
        }
        Text(
            text = feat.dest.displayCity(lang),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val meta = when {
            feat.isConnecting && feat.viaIata != null -> Strings.t(lang, "dispatch.feat.conn", mapOf("via" to feat.viaIata))
            feat.isSiblingOrigin -> Strings.t(lang, "dispatch.feat.sibTag", mapOf("iata" to feat.origin.iata))
            else -> Strings.t(lang, "dispatch.feat.direct", mapOf("count" to feat.carriers.size))
        }
        Text(
            text = meta,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (feat.isConnecting) palette.accent else palette.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun SpecMiniTile(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(0.7.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = palette.textMuted,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
            color = palette.textPrimary,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AirportSearchSheet(
    db: AviationDatabase,
    lang: AppLang,
    title: String,
    onDismiss: () -> Unit,
    onSelect: (Airport) -> Unit
) {
    val palette = LocalLiquidPalette.current
    var query by remember { mutableStateOf("") }
    val results = remember(query, db) { AviationEngine.searchAirports(db, query, limit = 50) }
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
                .fillMaxHeight(0.82f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(Strings.t(lang, "dispatch.search.placeholder")) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.textSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.glassBorder,
                    focusedContainerColor = palette.glassInput,
                    unfocusedContainerColor = palette.glassInput,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("airport_search_input")
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(results, key = { it.iata }) { ap ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .iosPressClickable { onSelect(ap) }
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accentSoft)
                                    .border(0.65.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ap.iata,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent
                                )
                            }
                            Column {
                                Text(
                                    text = ap.displayCity(lang),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ap.name} · ${ap.country}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = ap.iso,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = palette.textMuted
                        )
                    }
                    IosInsetDivider(66.dp)
                }
            }
        }
    }
}
