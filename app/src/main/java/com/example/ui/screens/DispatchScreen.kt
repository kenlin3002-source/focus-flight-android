package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.core.content.ContextCompat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.ExploreSubView
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun DispatchScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    isActiveTab: Boolean = true,
    modifier: Modifier = Modifier
) {
    val db = ui.db ?: return
    val d = ui.dispatch
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    val context = LocalContext.current

    var searchMode by remember { mutableStateOf<String?>(null) }
    var showResetLocConfirm by remember { mutableStateOf(false) }
    var showNotifRationale by remember { mutableStateOf(false) }
    var showModeMenu by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Always proceed into the cockpit regardless of allow/deny — never block or crash foreground flight
        vm.boardAndDepart()
    }

    val isPrivate = d.operationMode == OperationMode.CHARTER_PRIVATE
    val isAirForce = d.operationMode == OperationMode.AIR_FORCE
    val selectedItin = d.itineraries.getOrNull(d.selectedItineraryIndex)
    val selectedLeg = selectedItin?.legs?.getOrNull(d.selectedLegIndex)
    val selectedAirline = when {
        isAirForce -> AviationEngine.AIR_FORCE_AIRLINE
        isPrivate -> AviationEngine.PRIVATE_CHARTER_AIRLINE
        else -> d.selectedCarrierCode?.let { db.airlineByIata[it] }
    }
    val selectedAircraft = d.selectedAircraftCode?.let { db.aircraftByCode[it] } ?: d.availableAircraft.firstOrNull()
    val selectedCorridor = d.corridors.firstOrNull { it.id == d.selectedCorridorId } ?: d.corridors.firstOrNull()
    val selectedSched = d.schedules.getOrNull(d.selectedScheduleIndex)
    val privateTailReg = remember(isPrivate, selectedAircraft?.code, d.origin?.iata, d.dest?.iata) {
        if (isPrivate && selectedAircraft != null) {
            AviationEngine.generatePrivateTailRegistration(
                selectedAircraft.code,
                d.origin?.iata.orEmpty(),
                d.dest?.iata.orEmpty()
            )
        } else null
    }
    val militaryCallsign = remember(isAirForce, selectedAircraft?.code, d.origin?.iata, d.dest?.iata) {
        if (isAirForce && selectedAircraft != null) {
            AviationEngine.generateMilitaryCallsign(
                selectedAircraft,
                d.origin?.iata.orEmpty(),
                d.dest?.iata.orEmpty()
            )
        } else null
    }
    val metroSiblings = remember(db, d.origin?.iata) {
        d.origin?.let { AviationEngine.getMetroSiblings(db, it.iata) } ?: emptyList()
    }
    val originHasRoutes = remember(db, d.origin?.iata) {
        d.origin?.let { AviationEngine.hasOutboundCommercialRoutes(db, it.iata) } ?: true
    }
    val nearestHub = remember(db, d.origin?.iata, originHasRoutes, isPrivate, isAirForce) {
        if (!isPrivate && !isAirForce && !originHasRoutes && d.origin != null) {
            AviationEngine.findNearestCommercialHub(db, d.origin)
        } else null
    }
    val directWindowInfo = remember(db, d.origin?.iata, d.durationTargetMin, originHasRoutes, isPrivate, isAirForce) {
        if (!isPrivate && !isAirForce && originHasRoutes && d.origin != null) {
            AviationEngine.inspectDirectWindow(db, d.origin.iata, d.durationTargetMin)
        } else null
    }
    val isOriginLocked = ui.account.locationLocked

    val dispatchListState = rememberLazyListState()

    LazyColumn(
        state = dispatchListState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = LocalFocusTopBarHeight.current + 4.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. ROUTE & DURATION PICKER
        item(key = "step1_route") {
        IosGlassCard {
            SectionHeader(
                title = Strings.t(lang, "dispatch.step1.title"),
                trailingBadge = when {
                    isAirForce -> Strings.t(lang, "dispatch.mode.airForceBadge")
                    isPrivate -> Strings.t(lang, "dispatch.mode.privateBadge")
                    else -> selectedLeg?.let {
                        Strings.t(lang, "dispatch.step1.carriers", mapOf("count" to it.carriers.size))
                    }
                }
            )
            Spacer(Modifier.height(12.dp))

            // Origin & Destination borderless tonal tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AirportPickerTile(
                    label = if (isOriginLocked) Strings.t(lang, "dispatch.locked.tag") else Strings.t(lang, "dispatch.from.label"),
                    airport = d.origin,
                    lang = lang,
                    locked = isOriginLocked,
                    onClick = { if (!isOriginLocked) searchMode = "origin" },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dispatch_origin_picker")
                )

                LiquidIconCircle(
                    icon = if (isOriginLocked) Icons.Rounded.Lock else Icons.Rounded.SwapHoriz,
                    size = 36.dp,
                    iconSize = 17.dp,
                    tint = if (isOriginLocked) palette.accent else palette.textPrimary,
                    contentDescription = "Swap airports",
                    modifier = Modifier
                        .iosPressClickable(enabled = !isOriginLocked) {
                            if (!isOriginLocked) vm.swapOriginAndDest()
                        }
                        .testTag("dispatch_swap_button")
                )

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

            // Locked station reset + Metro transfer pills (restores clean Web UX)
            if (isOriginLocked || (metroSiblings.isNotEmpty() && d.origin != null)) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (metroSiblings.isNotEmpty()) {
                        Text(
                            text = Strings.t(lang, "dispatch.metro.label"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                        metroSiblings.forEach { sib ->
                            LiquidTonalSurface(
                                cornerRadius = 999.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { vm.setOrigin(sib, forceUnlockMetro = true) }
                            ) {
                                Text(
                                    text = "${sib.iata} ${sib.displayCity(lang)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }
                    if (isOriginLocked) {
                        LiquidTonalSurface(
                            cornerRadius = 999.dp,
                            accentColor = palette.accent,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = { showResetLocConfirm = true }
                        ) {
                            Text(
                                text = Strings.t(lang, "dispatch.locked.reset"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent
                            )
                        }
                    }
                }
            }

            // Honest zero-route home base notice (decoupled from commercial departure hub; dual entry for #17 hub & #19 private charter)
            if (!isPrivate && !isAirForce && !originHasRoutes && d.origin != null) {
                Spacer(Modifier.height(10.dp))
                LiquidTonalSurface(
                    cornerRadius = 16.dp,
                    accentColor = palette.semanticAmber,
                    contentPadding = PaddingValues(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dispatch_zero_route_banner")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = Strings.t(lang, "dispatch.zeroRoute.title"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.semanticAmber
                        )
                        val bodyText = if (nearestHub != null) {
                            Strings.t(
                                lang,
                                "dispatch.zeroRoute.body",
                                mapOf(
                                    "base" to d.origin.iata,
                                    "hub" to nearestHub.airport.iata,
                                    "city" to nearestHub.airport.displayCity(lang),
                                    "dist" to nearestHub.distKm
                                )
                            )
                        } else {
                            Strings.t(
                                lang,
                                "dispatch.zeroRoute.bodyNoHub",
                                mapOf("base" to d.origin.iata)
                            )
                        }
                        Text(
                            text = bodyText,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (nearestHub != null) {
                                LiquidTonalSurface(
                                    selected = true,
                                    cornerRadius = 999.dp,
                                    accentColor = palette.accent,
                                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp),
                                    onClick = { vm.switchDepartureToNearestHub() },
                                    modifier = Modifier.testTag("dispatch_switch_nearest_hub_btn")
                                ) {
                                    Text(
                                        text = Strings.t(
                                            lang,
                                            "dispatch.zeroRoute.switchHub",
                                            mapOf(
                                                "hub" to nearestHub.airport.iata,
                                                "dist" to nearestHub.distKm
                                            )
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.accent
                                    )
                                }
                            }
                            LiquidTonalSurface(
                                selected = nearestHub == null,
                                cornerRadius = 999.dp,
                                accentColor = palette.accent,
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp),
                                onClick = { vm.setOperationMode(OperationMode.CHARTER_PRIVATE) },
                                modifier = Modifier.testTag("dispatch_switch_private_btn")
                            ) {
                                Text(
                                    text = Strings.t(lang, "dispatch.zeroRoute.switchPrivate"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (nearestHub == null) palette.accent else palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            IosInsetDivider(0.dp)
            Spacer(Modifier.height(14.dp))

            // Golden Focus non-linear duration slider + 7 streamlined presets + 120fps drag debounce
            var localDurationMin by remember { mutableIntStateOf(d.durationTargetMin) }
            var pendingCommitJob by remember { mutableStateOf<Job?>(null) }
            val durationScope = rememberCoroutineScope()
            LaunchedEffect(d.durationTargetMin) {
                if (pendingCommitJob?.isActive != true) {
                    localDurationMin = d.durationTargetMin
                }
            }
            val commitDuration: (Int) -> Unit = { targetMin ->
                pendingCommitJob?.cancel()
                pendingCommitJob = null
                localDurationMin = targetMin
                vm.setDurationTarget(targetMin)
            }

            val winRange = AviationEngine.durationWindowRange(localDurationMin)
            val minM = winRange.first
            val maxM = winRange.last
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    Text(
                        text = Strings.t(lang, "dispatch.duration.kicker"),
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary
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
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textMuted
                    )
                }
                IosBadgePill(
                    text = AviationEngine.formatDurationCompact(localDurationMin),
                    color = palette.accent,
                    mono = true
                )
            }

            Spacer(Modifier.height(DsSpacing.md))
            LiquidGlassFatSlider(
                value = localDurationMin.toFloat(),
                valueRange = GoldenFocusCurve.MIN_MINUTES.toFloat()..GoldenFocusCurve.MAX_MINUTES.toFloat(),
                stepSize = 0f,
                fractionToValue = { GoldenFocusCurve.fractionToMinutes(it).toFloat() },
                valueToFraction = { GoldenFocusCurve.minutesToFraction(it.roundToInt()) },
                onValueChange = { rawMin ->
                    val snapped = rawMin.roundToInt()
                    localDurationMin = snapped
                    pendingCommitJob?.cancel()
                    pendingCommitJob = durationScope.launch {
                        delay(140L)
                        vm.setDurationTarget(snapped)
                    }
                },
                onValueChangeFinished = {
                    pendingCommitJob?.cancel()
                    pendingCommitJob = null
                    if (localDurationMin != d.durationTargetMin) {
                        vm.setDurationTarget(localDurationMin)
                    }
                },
                tickCount = 12,
                modifier = Modifier.testTag("dispatch_duration_slider")
            )
            Spacer(Modifier.height(DsSpacing.xs))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                GoldenFocusCurve.scaleHints.forEach { hint ->
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textMuted.copy(alpha = 0.72f)
                    )
                }
            }
            Spacer(Modifier.height(DsSpacing.sm))

            // 7 Streamlined Quick-Jump Preset Stops (30m .. 20H)
            Row(
                modifier = Modifier
                    .dsFullBleedHorizontal()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = DsSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
            ) {
                GoldenFocusCurve.presetStops.forEach { (mins, label) ->
                    val active = localDurationMin == mins
                    LiquidTonalSurface(
                        selected = active,
                        cornerRadius = DsRadius.pill,
                        contentPadding = PaddingValues(horizontal = DsSpacing.md, vertical = DsSpacing.sm),
                        onClick = { commitDuration(mins) }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.SemiBold),
                            color = if (active) palette.accent else palette.textSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Honest island / sparse-window notice when no nonstop exists in target duration window
            if (directWindowInfo != null && !directWindowInfo.hasDirectInWindow &&
                (directWindowInfo.nearestShorterDirect != null || directWindowInfo.nearestLongerDirect != null)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("dispatch_no_direct_window_notice")
                ) {
                    Text(
                        text = Strings.t(lang, "dispatch.window.noDirect"),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier
                    .dsFullBleedHorizontal()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = DsSpacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        directWindowInfo.nearestShorterDirect?.let { shorter ->
                            LiquidTonalSurface(
                                cornerRadius = 999.dp,
                                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                                onClick = {
                                    commitDuration(shorter.blockMin)
                                    vm.setDestination(
                                        airport = shorter.dest,
                                        switchOrigin = if (shorter.isSiblingOrigin) shorter.origin else null
                                    )
                                }
                            ) {
                                Text(
                                    text = Strings.t(
                                        lang,
                                        "dispatch.window.short",
                                        mapOf(
                                            "iata" to shorter.dest.iata,
                                            "dur" to AviationEngine.formatDurationCompact(shorter.blockMin)
                                        )
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = palette.accent
                                )
                            }
                        }
                        directWindowInfo.nearestLongerDirect?.let { longer ->
                            LiquidTonalSurface(
                                cornerRadius = 999.dp,
                                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                                onClick = {
                                    commitDuration(longer.blockMin)
                                    vm.setDestination(
                                        airport = longer.dest,
                                        switchOrigin = if (longer.isSiblingOrigin) longer.origin else null
                                    )
                                }
                            ) {
                                Text(
                                    text = Strings.t(
                                        lang,
                                        "dispatch.window.long",
                                        mapOf(
                                            "iata" to longer.dest.iata,
                                            "dur" to AviationEngine.formatDurationCompact(longer.blockMin)
                                        )
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = palette.accent
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // Featured real destinations matching duration (+ authentic military missions in Air Force mode)
            if (d.featuredDests.isEmpty()) {
                if (isPrivate || isAirForce || originHasRoutes) {
                    Text(
                        text = Strings.t(lang, "dispatch.feat.empty"),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textMuted
                    )
                }
            } else {
                LazyRow(
                    modifier = Modifier.dsFullBleedHorizontal(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = DsSpacing.lg, vertical = 2.dp)
                ) {
                    items(d.featuredDests, key = { "${it.origin.iata}-${it.dest.iata}-${it.viaIata}-${it.missionType}" }) { feat ->
                        val isSelected = if (feat.isMilitaryMission) {
                            isAirForce && d.activeMissionType == feat.missionType
                        } else {
                            (!isAirForce || d.activeMissionType.isBlank()) &&
                                feat.dest.iata == d.dest?.iata && feat.origin.iata == d.origin?.iata
                        }
                        FeaturedDestCard(
                            feat = feat,
                            selected = isSelected,
                            lang = lang,
                            onClick = {
                                if (feat.isMilitaryMission) {
                                    vm.selectMilitaryMission(feat.missionType)
                                } else {
                                    vm.setDestination(
                                        airport = feat.dest,
                                        switchOrigin = if (feat.isSiblingOrigin) feat.origin else null
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
        }

        // 2. AIRLINE & SCHEDULE (COMMERCIAL) / PRIVATE CHARTER / AIR FORCE + LOW-KEY MODE DROPDOWN PILL
        item(key = "step2_airline") {
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        isAirForce -> Strings.t(lang, "dispatch.airForce.title")
                        isPrivate -> Strings.t(lang, "dispatch.private.title")
                        else -> Strings.t(lang, "dispatch.step2.title")
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    val activeModeLabel = when {
                        isAirForce -> Strings.t(lang, "dispatch.mode.airForce")
                        isPrivate -> Strings.t(lang, "dispatch.mode.private")
                        else -> Strings.t(lang, "dispatch.mode.commercial")
                    }
                    LiquidTonalSurface(
                        selected = isPrivate || isAirForce,
                        cornerRadius = 999.dp,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                        onClick = { showModeMenu = true },
                        modifier = Modifier.testTag("dispatch_mode_dropdown_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = activeModeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isPrivate || isAirForce) palette.accent else palette.textSecondary,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.ArrowDropDown,
                                contentDescription = null,
                                tint = if (isPrivate || isAirForce) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    DsFloatingMenu(
                        expanded = showModeMenu,
                        onDismissRequest = { showModeMenu = false }
                    ) {
                        DsFloatingMenuItem(
                            text = Strings.t(lang, "dispatch.mode.commercial"),
                            selected = !isPrivate && !isAirForce,
                            onClick = {
                                showModeMenu = false
                                vm.setOperationMode(OperationMode.COMMERCIAL)
                            },
                            modifier = Modifier.testTag("dispatch_mode_option_commercial")
                        )
                        DsFloatingMenuItem(
                            text = Strings.t(lang, "dispatch.mode.private"),
                            selected = isPrivate,
                            onClick = {
                                showModeMenu = false
                                vm.setOperationMode(OperationMode.CHARTER_PRIVATE)
                            },
                            modifier = Modifier.testTag("dispatch_mode_option_private")
                        )
                        DsFloatingMenuItem(
                            text = Strings.t(lang, "dispatch.mode.airForce"),
                            selected = isAirForce,
                            onClick = {
                                showModeMenu = false
                                vm.setOperationMode(OperationMode.AIR_FORCE)
                            },
                            modifier = Modifier.testTag("dispatch_mode_option_air_force")
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            if (isAirForce) {
                if (selectedItin == null || selectedLeg == null || selectedAircraft == null) {
                    Text(
                        text = Strings.t(lang, "dispatch.noRoute"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.semanticAmber
                    )
                } else {
                    val statusText = when {
                        selectedItin.rangeExceeded -> Strings.t(lang, "dispatch.airForce.rangeExceeded")
                        selectedItin.usesAar -> Strings.t(
                            lang,
                            "dispatch.airForce.aarTrack",
                            mapOf("count" to selectedItin.aarTankerCount.coerceAtLeast(1))
                        )
                        selectedItin.isTechStop -> Strings.t(
                            lang,
                            "dispatch.airForce.techStopCount",
                            mapOf("count" to selectedItin.viaIatas.size)
                        )
                        else -> Strings.t(
                            lang,
                            "dispatch.private.rangeMargin",
                            mapOf("km" to selectedItin.rangeMarginKm)
                        )
                    }
                    val statusColor = when {
                        selectedItin.rangeExceeded -> palette.semanticAmber
                        selectedItin.isTechStop || selectedItin.usesAar -> palette.accent
                        else -> palette.semanticGreen
                    }
                    val missionSub = when {
                        selectedItin.isMilitaryMission && selectedItin.missionType == AviationEngine.MISSION_TYPE_CAP ->
                            Strings.t(lang, "dispatch.airForce.missionCap")
                        selectedItin.isMilitaryMission ->
                            Strings.t(lang, "dispatch.airForce.missionLoop")
                        selectedItin.usesAar ->
                            Strings.t(lang, "dispatch.airForce.aarTrack", mapOf("count" to selectedItin.aarTankerCount.coerceAtLeast(1)))
                        selectedItin.isTechStop -> {
                            val viaLabel = selectedItin.viaIatas.joinToString(" · ")
                            val stopMin = selectedItin.layovers.sum()
                            "${Strings.t(lang, "dispatch.private.techStopChip", mapOf("via" to viaLabel))} · ${
                                Strings.t(lang, "dispatch.private.techStopMeta", mapOf("dur" to AviationEngine.formatDurationCompact(stopMin)))
                            }"
                        }
                        else -> Strings.t(lang, "dispatch.airForce.pointToPoint")
                    }
                    LiquidTonalSurface(
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dispatch_airforce_summary_card")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = militaryCallsign ?: selectedAircraft.code,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = missionSub,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IosBadgePill(
                                text = statusText,
                                color = statusColor,
                                mono = true
                            )
                        }
                    }

                    if (!selectedItin.isMilitaryMission &&
                        selectedAircraft.airRefuelCapable &&
                        (selectedItin.isTechStop || selectedItin.usesAar || selectedItin.rangeExceeded)
                    ) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            LiquidTonalSurface(
                                selected = !d.preferAar,
                                cornerRadius = 999.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { vm.setPreferAar(false) },
                                modifier = Modifier.testTag("dispatch_airforce_tech_toggle")
                            ) {
                                Text(
                                    text = Strings.t(lang, "dispatch.airForce.techToggle"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (!d.preferAar) palette.accent else palette.textSecondary
                                )
                            }
                            LiquidTonalSurface(
                                selected = d.preferAar,
                                cornerRadius = 999.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { vm.setPreferAar(true) },
                                modifier = Modifier.testTag("dispatch_airforce_aar_toggle")
                            ) {
                                Text(
                                    text = Strings.t(lang, "dispatch.airForce.aarToggle"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (d.preferAar) palette.accent else palette.textSecondary
                                )
                            }
                        }
                    }

                    if (selectedItin.isTechStop && selectedItin.legs.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        IosSegmentedControl(
                            options = selectedItin.legs.mapIndexed { idx, leg ->
                                idx to "${leg.origin.iata} → ${leg.dest.iata}"
                            },
                            selected = d.selectedLegIndex,
                            onSelect = { vm.selectLeg(it) }
                        )
                    }

                    if (selectedItin.rangeExceeded) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = Strings.t(lang, "dispatch.airForce.rangeExceededDetail"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.semanticAmber
                        )
                    }
                }
            } else if (isPrivate) {
                if (selectedItin == null || selectedLeg == null || selectedAircraft == null) {
                    Text(
                        text = Strings.t(lang, "dispatch.noRoute"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.semanticAmber
                    )
                } else {
                    val statusText = when {
                        selectedItin.rangeExceeded -> Strings.t(lang, "dispatch.private.rangeExceeded")
                        selectedItin.isTechStop -> Strings.t(
                            lang,
                            "dispatch.private.techStopCount",
                            mapOf("count" to selectedItin.viaIatas.size)
                        )
                        else -> Strings.t(
                            lang,
                            "dispatch.private.rangeMargin",
                            mapOf("km" to selectedItin.rangeMarginKm)
                        )
                    }
                    val statusColor = when {
                        selectedItin.rangeExceeded -> palette.semanticAmber
                        selectedItin.isTechStop -> palette.accent
                        else -> palette.semanticGreen
                    }
                    LiquidTonalSurface(
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dispatch_private_summary_card")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = privateTailReg ?: selectedAircraft.code,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (selectedItin.isTechStop) {
                                        val viaLabel = selectedItin.viaIatas.joinToString(" · ")
                                        val stopMin = selectedItin.layovers.sum()
                                        "${Strings.t(lang, "dispatch.private.techStopChip", mapOf("via" to viaLabel))} · ${
                                            Strings.t(lang, "dispatch.private.techStopMeta", mapOf("dur" to AviationEngine.formatDurationCompact(stopMin)))
                                        }"
                                    } else {
                                        Strings.t(lang, "dispatch.private.onDemand")
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IosBadgePill(
                                text = statusText,
                                color = statusColor,
                                mono = true
                            )
                        }
                    }

                    if (selectedItin.isTechStop && selectedItin.legs.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        IosSegmentedControl(
                            options = selectedItin.legs.mapIndexed { idx, leg ->
                                idx to "${leg.origin.iata} → ${leg.dest.iata}"
                            },
                            selected = d.selectedLegIndex,
                            onSelect = { vm.selectLeg(it) }
                        )
                    }

                    if (selectedItin.rangeExceeded) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = Strings.t(lang, "dispatch.private.rangeExceededDetail"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.semanticAmber
                        )
                    }
                }
            } else if (selectedItin == null || selectedLeg == null) {
                Text(
                    text = if (!originHasRoutes) Strings.t(lang, "dispatch.zeroRoute.step2")
                    else Strings.t(lang, "dispatch.noRoute"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.semanticAmber
                )
            } else {
                // Multi-itinerary selector (Direct + 1-stop + 2-stop with layover & alliance info)
                if (d.itineraries.size > 1 || selectedItin.stops > 0) {
                    LazyRow(
                    modifier = Modifier.dsFullBleedHorizontal(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = DsSpacing.lg)
                ) {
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
                                        when {
                                            itn.sameCarrier -> Strings.t(lang, "dispatch.conn.sameCarrier")
                                            itn.sharedAlliance.isNotBlank() -> itn.sharedAlliance.take(10)
                                            else -> "${itn.layovers.first()}m"
                                        }
                                    )
                                }
                            }
                            LiquidTonalSurface(
                                selected = active,
                                cornerRadius = 18.dp,
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp),
                                onClick = { vm.selectItinerary(idx) },
                                modifier = Modifier.testTag("dispatch_itin_chip_$idx")
                            ) {
                                Column {
                                    Text(
                                        text = titleText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (active) palette.accent else palette.textPrimary
                                    )
                                    Text(
                                        text = subMeta,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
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

                // Full operating carriers list with real logos & alliance tag
                LazyRow(
                    modifier = Modifier.dsFullBleedHorizontal(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = DsSpacing.lg)
                ) {
                    items(selectedLeg.carriers) { code ->
                        val al = db.airlineByIata[code]
                        val isSel = code == d.selectedCarrierCode
                        val accent = parseHexColor(al?.color, palette.accent)
                        LiquidTonalSurface(
                            selected = isSel,
                            accentColor = accent,
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                            onClick = { vm.selectCarrier(code) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AirlineLogoBadge(
                                    airlineIata = code,
                                    airlineColorHex = al?.color ?: "#F2AD84",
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
                                    val sub = buildString {
                                        append(code)
                                        if (!al?.alliance.isNullOrBlank()) append(" · ${al.alliance.substringBefore(' ')}")
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                        color = palette.textMuted
                                    )
                                }
                            }
                        }
                    }
                }

                // Real & synthetic timetable slots (supports +1 and -1 date line offsets)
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
                    LazyRow(
                    modifier = Modifier.dsFullBleedHorizontal(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = DsSpacing.lg)
                ) {
                        items(d.schedules.indices.toList()) { idx ->
                            val slot = d.schedules[idx]
                            val isSel = idx == d.selectedScheduleIndex
                            val dayMark = when {
                                slot.dayOffset > 0 -> "+${slot.dayOffset}"
                                slot.dayOffset < 0 -> "${slot.dayOffset}"
                                else -> ""
                            }
                            LiquidTonalSurface(
                                selected = isSel,
                                cornerRadius = 18.dp,
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp),
                                onClick = { vm.selectSchedule(idx) }
                            ) {
                                Column {
                                    Text(
                                        text = slot.flightNumber,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSel) palette.accent else palette.textPrimary
                                    )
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
                }

                // Seat selector
                Spacer(Modifier.height(14.dp))
                Text(
                    text = Strings.t(lang, "dispatch.seat.label"),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(DsSpacing.sm))
                Row(
                    modifier = Modifier
                    .dsFullBleedHorizontal()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = DsSpacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    DsSeats.canonicalOrder.forEach { seat ->
                        DsChip(
                            label = Strings.t(lang, "dispatch.seat.$seat"),
                            selected = d.selectedSeat == seat,
                            onClick = { vm.selectSeat(seat) }
                        )
                    }
                }
            }
        }
        }

        // 3. AIRCRAFT HANGAR, VISUAL FLEET PICKER, FOCUS TAG & GOAL
        if (selectedAircraft != null && selectedLeg != null) {
            item(key = "step3_aircraft") {
            val fleetList = when {
                isAirForce -> d.militaryFleet.ifEmpty { d.availableAircraft }
                isPrivate -> d.privateFleet.ifEmpty { d.availableAircraft }
                else -> d.availableAircraft
            }
            IosGlassCard {
                SectionHeader(
                    title = Strings.t(lang, "dispatch.step3.title"),
                    trailingBadge = when {
                        isAirForce -> Strings.t(lang, "dispatch.airForce.fleetHint")
                        isPrivate -> Strings.t(lang, "dispatch.private.fleetHint")
                        else -> Strings.t(lang, "dispatch.step3.hint")
                    }
                )
                Spacer(Modifier.height(12.dp))

                val tailReg = remember(isAirForce, militaryCallsign, isPrivate, privateTailReg, selectedAirline, selectedAircraft, selectedSched) {
                    if (isAirForce && militaryCallsign != null) {
                        militaryCallsign
                    } else if (isPrivate && privateTailReg != null) {
                        privateTailReg
                    } else if (selectedAirline != null) {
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
                    db = db,
                    lang = lang
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpecMiniTile(Strings.t(lang, "dispatch.spec.speed"), "${selectedAircraft.cruiseKmh}", "km/h", Modifier.weight(1f))
                    SpecMiniTile(Strings.t(lang, "dispatch.spec.mach"), "M${selectedAircraft.mach}", "${selectedAircraft.cruiseKts} kt", Modifier.weight(1f))
                    SpecMiniTile(Strings.t(lang, "dispatch.spec.alt"), "FL${selectedAircraft.cruiseAltFt / 100}", "${selectedAircraft.cruiseAltFt / 1000}k ft", Modifier.weight(1f))
                    SpecMiniTile(Strings.t(lang, "dispatch.spec.range"), "${selectedAircraft.maxRangeKm}", "km", Modifier.weight(1f))
                }

                // Visual Fleet Picker with mini transparent aircraft assets (runway- and ceiling-gated, zero modal spam)
                if (fleetList.size > 1) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = when {
                            isAirForce -> Strings.t(lang, "dispatch.airForce.fleetHint")
                            isPrivate -> Strings.t(lang, "dispatch.private.fleetHint")
                            else -> Strings.t(lang, "dispatch.fleet.label")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                    modifier = Modifier.dsFullBleedHorizontal(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = DsSpacing.lg)
                ) {
                        items(fleetList, key = { it.code }) { ac ->
                            val isSel = ac.code == selectedAircraft.code
                            val routeOrig = d.origin ?: selectedLeg.origin
                            val routeDest = d.dest ?: selectedLeg.dest
                            val runwayOk = (!isPrivate && !isAirForce) || AviationEngine.isAircraftRouteRunwayCompatible(ac, routeOrig, routeDest)
                            val ceilingOk = selectedCorridor == null || AviationEngine.isAircraftCeilingCompatible(ac, selectedCorridor)
                            val selectable = runwayOk && ceilingOk
                            val lockReason = when {
                                !runwayOk && ac.minRunwaySize >= 3 -> Strings.t(lang, "dispatch.private.runwayLarge")
                                !runwayOk -> Strings.t(lang, "dispatch.private.runwayMed")
                                !ceilingOk -> AviationEngine.formatCeilingRequirement(selectedCorridor.minCruiseAltFt, lang)
                                else -> null
                            }
                            val miniPng = remember(db, ac.code) { AviationEngine.aircraftAssetPath(db, ac.code) }
                            LiquidTonalSurface(
                                selected = isSel && selectable,
                                cornerRadius = 16.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                onClick = if (selectable) ({ vm.selectAircraft(ac.code) }) else null,
                                modifier = Modifier
                                    .alpha(if (selectable) 1f else 0.42f)
                                    .testTag("dispatch_fleet_chip_${ac.code}")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.widthIn(min = 112.dp)
                                ) {
                                    if (miniPng != null) {
                                        val miniRequest = remember(context, miniPng) {
                                            ImageRequest.Builder(context).data(miniPng).build()
                                        }
                                        AsyncImage(
                                            model = miniRequest,
                                            contentDescription = ac.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxWidth().height(26.dp)
                                        )
                                        Spacer(Modifier.height(4.dp))
                                    }
                                    Text(
                                        text = ac.code,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSel && selectable) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = lockReason ?: formatFleetChipSubtitle(ac.name),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                IosInsetDivider(0.dp)
                Spacer(Modifier.height(10.dp))

                // Monochrome Focus Tags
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
                    TextButton(
                        onClick = { vm.openExploreSubView(ExploreSubView.TAGS) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(Strings.t(lang, "dispatch.tag.manage"), color = palette.accent, fontSize = 12.sp)
                    }
                }
                LazyRow(
                    modifier = Modifier.dsFullBleedHorizontal(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = DsSpacing.lg)
                ) {
                    items(ui.account.tags, key = { it.id }) { tag ->
                        val isSel = tag.id == d.selectedTagId
                        LiquidTonalSurface(
                            selected = isSel,
                            cornerRadius = 999.dp,
                            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                            onClick = { vm.selectTag(tag.id) }
                        ) {
                            Row(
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
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (isSel) palette.textPrimary else palette.textSecondary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                FocusGoalInputField(
                    initialGoal = d.focusGoal,
                    lang = lang,
                    onCommitGoal = { vm.updateFocusGoal(it) }
                )
            }
            }
        }

        // 4. AIRWAY ROUTING, RADAR PREVIEW & CLEAN BLOCK TIME SUMMARY
        if (d.corridors.isNotEmpty() && selectedCorridor != null && selectedItin != null && selectedLeg != null) {
            item(key = "step4_airway_radar") {
            val hdg = remember(selectedLeg) {
                AviationEngine.initialBearingDeg(
                    selectedLeg.origin.lat, selectedLeg.origin.lon,
                    selectedLeg.dest.lat, selectedLeg.dest.lon
                ).roundToInt() % 360
            }
            IosGlassCard {
                SectionHeader(
                    title = Strings.t(lang, "dispatch.step4.title"),
                    trailingBadge = "${selectedCorridor.code} · HDG %03d°".format(hdg)
                )
                Spacer(Modifier.height(10.dp))

                RadarMapCanvas(
                    worldPolygons = db.worldPolygons,
                    corridors = d.corridors,
                    activeCorridorId = selectedCorridor.id,
                    allowSingleFingerPan = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(206.dp)
                )

                // Standard ICAO ATS route string strip
                if (selectedCorridor.atsRouteString.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    LiquidTonalSurface(
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = selectedCorridor.atsRouteString,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    d.corridors.forEach { corr ->
                        val isSel = corr.id == selectedCorridor.id
                        val delta = corr.totalTimeDeltaMin
                        val airspaceTagLabel = AviationEngine.formatAirspaceBadge(corr, lang)
                        val windStr = if (corr.isClosedLoop) {
                            airspaceTagLabel ?: "LOOP"
                        } else when {
                            delta < 0 -> Strings.t(lang, "dispatch.airway.tailwind", mapOf("delta" to delta))
                            delta > 0 -> Strings.t(lang, "dispatch.airway.headwind", mapOf("delta" to delta))
                            else -> Strings.t(lang, "dispatch.airway.calm")
                        }
                        LiquidTonalSurface(
                            selected = isSel,
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(13.dp),
                            onClick = { vm.selectCorridor(corr.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = corr.displayName(lang),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(DsSpacing.sm))
                                    IosBadgePill(
                                        text = windStr,
                                        color = if (corr.isClosedLoop) palette.accent else if (delta <= 0) palette.semanticGreen else palette.semanticAmber
                                    )
                                }
                                Spacer(Modifier.height(DsSpacing.xs))
                                val flSuffix = if (corr.minCruiseAltFt > 0) " · ${corr.minCruiseFlLabel}" else ""
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${corr.totalKm} km · ${corr.totalNm} nm · ${corr.waypoints.size} fixes$flSuffix",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!corr.isClosedLoop && airspaceTagLabel != null) {
                                        Spacer(Modifier.width(DsSpacing.sm))
                                        IosBadgePill(
                                            text = airspaceTagLabel,
                                            color = palette.textSecondary,
                                            background = palette.tonalFill,
                                            mono = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Inline flight summary & direct Boarding Pass CTA (clean, no double floating bar!)
                Spacer(Modifier.height(14.dp))
                IosInsetDivider(0.dp)
                Spacer(Modifier.height(14.dp))

                val totalMin = if (isPrivate || isAirForce) {
                    max(15, selectedItin.totalBlockMin)
                } else {
                    max(15, selectedItin.totalBlockMin + selectedCorridor.totalTimeDeltaMin)
                }
                val subText = if (selectedItin.legs.size == 1) {
                    val gnd = if (totalMin < 45) 8 else if (totalMin < 120) 14 else 18
                    Strings.t(lang, "dispatch.preview.subSingle", mapOf("air" to max(8, totalMin - gnd), "gnd" to gnd))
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = Strings.t(lang, "dispatch.preview.kicker"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textMuted
                        )
                        Text(
                            text = AviationEngine.formatDurationCompact(totalMin),
                            style = MaterialTheme.typography.headlineLarge.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                    if (isAirForce && militaryCallsign != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "OPS · $militaryCallsign",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (selectedItin.isMilitaryMission) {
                                    "↻ ${selectedItin.legs.first().origin.iata}"
                                } else {
                                    "${selectedItin.legs.first().origin.iata} → ${selectedItin.legs.last().dest.iata}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent
                            )
                            Text(
                                text = when {
                                    selectedItin.usesAar -> "AAR ×${selectedItin.aarTankerCount.coerceAtLeast(1)}"
                                    selectedItin.isTechStop -> Strings.t(
                                        lang,
                                        "dispatch.private.techStopMeta",
                                        mapOf("dur" to AviationEngine.formatDurationCompact(selectedItin.layovers.sum()))
                                    )
                                    else -> AviationEngine.AIR_FORCE_SEAT_PILOT
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textMuted
                            )
                        }
                    } else if (isPrivate && privateTailReg != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "FBO · $privateTailReg",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${selectedItin.legs.first().origin.iata} → ${selectedItin.legs.last().dest.iata}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent
                            )
                            Text(
                                text = if (selectedItin.isTechStop) {
                                    Strings.t(
                                        lang,
                                        "dispatch.private.techStopMeta",
                                        mapOf("dur" to AviationEngine.formatDurationCompact(selectedItin.layovers.sum()))
                                    )
                                } else {
                                    "On-Demand"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textMuted
                            )
                        }
                    } else if (selectedSched != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${selectedLeg.origin.iata} ${selectedSched.dep}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${selectedLeg.dest.iata} ${selectedSched.arr}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent
                            )
                            Text(
                                text = "${selectedLeg.origin.tzLabel()} → ${selectedLeg.dest.tzLabel()}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textMuted
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                val departBlocked = (isPrivate || isAirForce) && selectedItin.rangeExceeded
                IosPrimaryButton(
                    text = if (departBlocked) Strings.t(lang, "dispatch.private.blockedCta") else Strings.t(lang, "dispatch.preview.cta"),
                    enabled = !departBlocked,
                    onClick = { vm.openBoardingPassSheet() },
                    modifier = Modifier.fillMaxWidth(),
                    leading = { PlaneVectorIcon(tint = palette.accentOnFill, size = 16.dp, rotationDeg = 45f) }
                )
            }
            }
        }
    }

    // Reset Location Confirmation Dialog
    if (isActiveTab && showResetLocConfirm) {
        DsConfirmDialog(
            title = Strings.t(lang, "dispatch.locked.reset"),
            message = Strings.t(lang, "dispatch.locked.resetConfirm", mapOf("base" to ui.account.homeBase)),
            confirmText = Strings.t(lang, "common.confirm"),
            dismissText = Strings.t(lang, "common.cancel"),
            onConfirm = {
                vm.unlockLocationToHomeBase()
                showResetLocConfirm = false
            },
            onDismiss = { showResetLocConfirm = false }
        )
    }

    // Airport Search ModalBottomSheet
    if (isActiveTab && searchMode != null) {
        val isOrigin = searchMode == "origin"
        AirportSearchSheet(
            db = db,
            lang = lang,
            requireRoutes = isOrigin && !isPrivate && !isAirForce,
            excludeIata = if (isOrigin) d.dest?.iata else d.origin?.iata,
            title = if (isOrigin) Strings.t(lang, "dispatch.from.label") else Strings.t(lang, "dispatch.to.label"),
            onDismiss = { searchMode = null },
            onSelect = { ap ->
                if (isOrigin) vm.setOrigin(ap) else vm.setDestination(ap)
                searchMode = null
            }
        )
    }

    // Boarding Pass Preview Sheet
    if (isActiveTab && d.showBoardingPassSheet && d.boardingPassPlans.isNotEmpty()) {
        BoardingPassSheet(
            plans = d.boardingPassPlans,
            activeLegIdx = d.boardingPassLegIdx,
            onSelectLeg = { vm.selectBoardingPassLeg(it) },
            passengerName = ui.account.passengerName,
            onPassengerNameChange = { vm.updatePassengerNameInline(it) },
            autoAudio = ui.account.autoCabinAudio,
            onToggleAutoAudio = { vm.toggleAutoCabinAudioPref(it) },
            lang = lang,
            db = db,
            onDismiss = { vm.dismissBoardingPassSheet() },
            onDepart = {
                val shouldRequestNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !ui.hasPromptedNotificationPermission &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                if (shouldRequestNotif) {
                    showNotifRationale = true
                } else {
                    vm.boardAndDepart()
                }
            }
        )
    }

    // Polite Deferred Notification Permission Rationale (only before first departure on Android 13+)
    if (isActiveTab && showNotifRationale) {
        DsConfirmDialog(
            title = Strings.t(lang, "notif.rationale.title"),
            message = Strings.t(lang, "notif.rationale.body"),
            confirmText = Strings.t(lang, "notif.rationale.allow"),
            dismissText = Strings.t(lang, "notif.rationale.skip"),
            onConfirm = {
                showNotifRationale = false
                vm.markNotificationPermissionPrompted()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    vm.boardAndDepart()
                }
            },
            onDismiss = {
                showNotifRationale = false
                vm.markNotificationPermissionPrompted()
                vm.boardAndDepart()
            }
        )
    }
}

@Composable
private fun FocusGoalInputField(
    initialGoal: String,
    lang: AppLang,
    onCommitGoal: (String) -> Unit
) {
    val palette = LocalLiquidPalette.current
    var localGoal by remember { mutableStateOf(initialGoal) }
    var lastSyncedGoal by remember { mutableStateOf(initialGoal) }
    val latestOnCommit by rememberUpdatedState(onCommitGoal)

    // Sync external resets (e.g. factory reset or post-flight clear) without clobbering active typing
    LaunchedEffect(initialGoal) {
        if (initialGoal != lastSyncedGoal) {
            localGoal = initialGoal
            lastSyncedGoal = initialGoal
        }
    }

    // Debounce syncing local text to ViewModel so typing never recomposes the entire Dispatch screen
    LaunchedEffect(localGoal) {
        if (localGoal != lastSyncedGoal) {
            delay(180L)
            lastSyncedGoal = localGoal
            latestOnCommit(localGoal)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (localGoal != lastSyncedGoal) {
                lastSyncedGoal = localGoal
                latestOnCommit(localGoal)
            }
        }
    }

    OutlinedTextField(
        value = localGoal,
        onValueChange = { localGoal = it.take(80) },
        label = { Text(Strings.t(lang, "dispatch.goal.label")) },
        placeholder = {
            Text(
                Strings.t(lang, "dispatch.goal.placeholder"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = palette.accent,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = palette.tonalFill,
            unfocusedContainerColor = palette.tonalFill,
            focusedTextColor = palette.textPrimary,
            unfocusedTextColor = palette.textPrimary
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focusState ->
                if (!focusState.isFocused && localGoal != lastSyncedGoal) {
                    lastSyncedGoal = localGoal
                    latestOnCommit(localGoal)
                }
            }
            .testTag("dispatch_goal_input")
    )
}

@Composable
private fun SectionHeader(title: String, trailingBadge: String? = null) {
    val palette = LocalLiquidPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
        if (!trailingBadge.isNullOrBlank()) {
            IosBadgePill(
                text = trailingBadge,
                color = palette.textSecondary,
                background = palette.tonalFill,
                mono = true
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
    LiquidTonalSurface(
        selected = false,
        cornerRadius = DsRadius.md,
        onClick = if (locked) null else onClick,
        contentPadding = PaddingValues(DsSpacing.md),
        modifier = modifier
    ) {
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (locked) palette.accent else palette.textMuted
            )
            Text(
                text = airport?.iata ?: "---",
                style = MaterialTheme.typography.headlineLarge.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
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
}

internal fun formatFleetChipSubtitle(name: String): String =
    name.substringAfter(' ')
        .removeSuffix(" Dreamliner")
        .removeSuffix(" Super Hercules")
        .removeSuffix(" Super Galaxy")
        .removeSuffix(" Globemaster III")
        .removeSuffix(" Grand Caravan")
        .trim()

@Composable
private fun FeaturedDestCard(
    feat: FeaturedDest,
    selected: Boolean,
    lang: AppLang,
    onClick: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    LiquidTonalSurface(
        selected = selected,
        cornerRadius = DsRadius.md,
        contentPadding = PaddingValues(DsSpacing.md),
        onClick = onClick,
        modifier = Modifier.width(146.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (feat.isMilitaryMission) "↻ ${feat.origin.iata}" else feat.dest.iata,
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
                text = if (feat.isMilitaryMission) {
                    if (lang == AppLang.EN) feat.missionTitleEn else feat.missionTitleZh
                } else feat.dest.displayCity(lang),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = when {
                feat.isMilitaryMission && feat.usesAar -> Strings.t(lang, "dispatch.airForce.featAar")
                feat.isMilitaryMission && feat.missionType == AviationEngine.MISSION_TYPE_CAP -> "CAP Orbit"
                feat.isMilitaryMission -> Strings.t(lang, "dispatch.airForce.missionLoop")
                feat.isAirForce && feat.usesAar -> Strings.t(lang, "dispatch.airForce.featAar")
                feat.isAirForce && feat.techStopIata != null -> Strings.t(lang, "dispatch.private.featTech")
                feat.isAirForce -> Strings.t(lang, "dispatch.airForce.featDirect")
                feat.isPrivateCharter && feat.techStopIata != null -> Strings.t(lang, "dispatch.private.featTech")
                feat.isPrivateCharter -> Strings.t(lang, "dispatch.private.featDirect")
                feat.isClosestFallback -> Strings.t(lang, "dispatch.feat.closest")
                feat.isConnecting && feat.viaIata != null -> Strings.t(lang, "dispatch.feat.conn", mapOf("via" to feat.viaIata))
                feat.isSiblingOrigin -> Strings.t(lang, "dispatch.feat.sibTag", mapOf("iata" to feat.origin.iata))
                else -> Strings.t(lang, "dispatch.feat.direct", mapOf("count" to feat.carriers.size))
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (feat.isConnecting || feat.isMilitaryMission || feat.usesAar) palette.accent else palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SpecMiniTile(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    LiquidTonalSurface(
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = palette.textMuted,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                color = palette.textPrimary,
                maxLines = 1
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = palette.textMuted,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AirportSearchSheet(
    db: AviationDatabase,
    lang: AppLang,
    requireRoutes: Boolean,
    excludeIata: String?,
    title: String,
    onDismiss: () -> Unit,
    onSelect: (Airport) -> Unit
) {
    val palette = LocalLiquidPalette.current
    var query by remember { mutableStateOf("") }
    val results = remember(query, db, requireRoutes, excludeIata) {
        AviationEngine.searchAirports(db, query, limit = 50, requireRoutes = requireRoutes, excludeIata = excludeIata)
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                    .fillMaxHeight(0.82f)
                    .padding(horizontal = 16.dp)
            ) {
                IosSheetGrabber()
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
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = palette.tonalFill,
                        unfocusedContainerColor = palette.tonalFill,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("airport_search_input")
                )
                Spacer(Modifier.height(10.dp))
                if (results.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(Strings.t(lang, "dispatch.search.empty"), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                    }
                } else {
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
                                    .padding(horizontal = 8.dp, vertical = 11.dp),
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
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = ap.iata,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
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
                                IosBadgePill(
                                    text = ap.sizeBadge(),
                                    color = palette.textMuted,
                                    background = palette.tonalFill,
                                    mono = true
                                )
                            }
                            IosInsetDivider(64.dp)
                        }
                    }
                }
            }
        }
    }
}
