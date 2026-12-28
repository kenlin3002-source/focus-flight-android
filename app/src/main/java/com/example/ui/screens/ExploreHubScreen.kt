package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.example.ui.components.AirlineLogoBadge
import com.example.ui.components.Globe3DCanvas
import com.example.ui.components.RadarMapCanvas
import com.example.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun ExploreHubScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    onExportJsonClick: () -> Unit,
    onImportMergeClick: () -> Unit,
    onImportReplaceClick: () -> Unit,
    onOpenAboutClick: () -> Unit = {},
    isActiveTab: Boolean = true,
    modifier: Modifier = Modifier
) {
    val lang = ui.lang
    val visited = remember(ui.logbook) { AnalyticsEngine.buildVisitedAirports(ui.logbook) }

    BackHandler(enabled = isActiveTab && ui.exploreSubView != ExploreSubView.HUB) {
        vm.backFromExploreSubView()
    }

    // Smooth iOS push/pop transition between Explore Hub & SubViews
    AnimatedContent(
        targetState = ui.exploreSubView,
        transitionSpec = {
            if (targetState != ExploreSubView.HUB && initialState == ExploreSubView.HUB) {
                (slideInHorizontally(tween(240)) { it / 4 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it / 6 } + fadeOut(tween(150)))
            } else {
                (slideInHorizontally(tween(240)) { -it / 4 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(200)) { it / 6 } + fadeOut(tween(150)))
            }
        },
        label = "exploreSubTransition"
    ) { sub ->
        when (sub) {
            ExploreSubView.HUB -> ExploreBentoHub(ui, visited, vm, isActiveTab && ui.exploreSubView == ExploreSubView.HUB, modifier)
            ExploreSubView.GLOBE -> ExploreGlobeSubView(ui, visited, vm, isActiveTab && ui.exploreSubView == ExploreSubView.GLOBE, modifier)
            ExploreSubView.AIRPORTS -> ExploreAirportsSubView(ui, visited, vm, modifier)
            ExploreSubView.WALLET -> ExploreWalletSubView(ui, vm, modifier)
            ExploreSubView.TAGS -> ExploreTagsSubView(ui, vm, modifier)
            ExploreSubView.SETTINGS -> ExploreSettingsSubView(
                ui = ui,
                vm = vm,
                onExportJsonClick = onExportJsonClick,
                onImportMergeClick = onImportMergeClick,
                onImportReplaceClick = onImportReplaceClick,
                onOpenAboutClick = onOpenAboutClick,
                isActiveTab = isActiveTab,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun ExploreBentoHub(
    ui: FocusFlightUiState,
    visited: List<VisitedAirportStat>,
    vm: FocusFlightViewModel,
    isGlobeActive: Boolean,
    modifier: Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    val latestFlight = ui.logbook.firstOrNull()

    LazyColumn(
        state = rememberLazyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = LocalFocusTopBarHeight.current + 4.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "explore_hub_content") {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        Text(Strings.t(lang, "explore.title"), style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)

        // 1. Hero Live 3D Globe Card
        IosGlassCard(
            modifier = Modifier
                .iosPressClickable { vm.openExploreSubView(ExploreSubView.GLOBE) }
                .testTag("explore_globe_card"),
            contentPadding = PaddingValues(14.dp)
        ) {
            if (ui.db != null) {
                Globe3DCanvas(
                    worldPolygons = ui.db.worldPolygons,
                    flights = ui.logbook,
                    visitedAirports = visited,
                    interactive = false,
                    showControls = false,
                    isActive = isGlobeActive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(174.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(Strings.t(lang, "explore.globe.title"), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(
                        text = if (ui.logbook.isEmpty()) Strings.t(lang, "explore.globe.subEmpty")
                        else Strings.t(lang, "explore.globe.sub", mapOf("airports" to visited.size, "flights" to ui.logbook.size)),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted)
            }
        }

        // 2. Signature 2-Column Bento Row (Web-Craft: latest/A359 deco Airports Card + Live Chips Tags Card)
        val decoCode = latestFlight?.aircraftCode ?: "A359"
        val decoAssetPath = remember(ui.db, decoCode) {
            ui.db?.let { db ->
                AviationEngine.aircraftAssetPath(db, decoCode)
                    ?: AviationEngine.aircraftAssetPath(db, "A359")
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IosGlassCard(
                modifier = Modifier
                    .weight(1f)
                    .height(164.dp)
                    .iosPressClickable { vm.openExploreSubView(ExploreSubView.AIRPORTS) }
                    .testTag("explore_airports_card"),
                contentPadding = PaddingValues(15.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (decoAssetPath != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(decoAssetPath)
                                .build(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .width(104.dp)
                                .height(42.dp)
                                .offset(x = 12.dp, y = (-4).dp)
                                .alpha(if (palette.isDark) 0.55f else 0.72f)
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            Strings.t(lang, "explore.airports.title"),
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "${visited.size}",
                                    style = MaterialTheme.typography.displayMedium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = Strings.t(lang, "explore.airports.sub"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textMuted
                                )
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted)
                        }
                    }
                }
            }

            IosGlassCard(
                modifier = Modifier
                    .weight(1f)
                    .height(164.dp)
                    .iosPressClickable { vm.openExploreSubView(ExploreSubView.TAGS) }
                    .testTag("explore_tags_card"),
                contentPadding = PaddingValues(15.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Live monochrome tag icon chips preview
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ui.account.tags.take(3).forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(palette.tonalFill),
                                contentAlignment = Alignment.Center
                            ) {
                                FocusTagIcon(tagId = tag.id, iconKey = tag.icon, tint = palette.accent, size = 15.dp)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text(Strings.t(lang, "explore.tags.title"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                            Text(
                                Strings.t(lang, "explore.tags.sub", mapOf("count" to ui.account.tags.size)),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted)
                    }
                }
            }
        }

        // 3. Boarding Pass Wallet Bento Card with Peeking Mini Ticket (restored from Web!)
        IosGlassCard(
            modifier = Modifier
                .iosPressClickable { vm.openExploreSubView(ExploreSubView.WALLET) }
                .testTag("explore_wallet_card"),
            contentPadding = PaddingValues(15.dp)
        ) {
            if (latestFlight != null) {
                LiquidTonalSurface(
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(latestFlight.originIata, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold), color = palette.textPrimary)
                            PlaneVectorIcon(tint = palette.accent, size = 14.dp, rotationDeg = 90f)
                            Text(latestFlight.destIata, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold), color = palette.textPrimary)
                        }
                        Text(
                            text = "${latestFlight.flightNumber} · ${AviationEngine.formatDurationCompact(latestFlight.blockDurationMin)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = palette.textSecondary
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LiquidIconCircle(icon = Icons.Rounded.ConfirmationNumber, size = 40.dp, iconSize = 19.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(Strings.t(lang, "explore.wallet.title"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Text(
                        text = if (ui.logbook.isEmpty()) Strings.t(lang, "explore.wallet.subEmpty")
                        else Strings.t(lang, "explore.wallet.count", mapOf("count" to ui.logbook.size)),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted)
            }
        }

        // 4. Settings Entry Card
        IosGlassCard(
            modifier = Modifier
                .iosPressClickable { vm.openExploreSubView(ExploreSubView.SETTINGS) }
                .testTag("explore_settings_card"),
            contentPadding = PaddingValues(15.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LiquidIconCircle(icon = Icons.Rounded.Settings, size = 40.dp, iconSize = 19.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(Strings.t(lang, "explore.settings.title"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Text(
                        text = buildString {
                            append(Strings.t(lang, "explore.settings.sub", mapOf("name" to ui.account.displayName, "base" to ui.account.homeBase)))
                            if (ui.cloudAuth.isSignedIn) append(" · Cloud")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted)
            }
        }
        }
        }
    }
}

@Composable
fun SubViewHeader(
    title: String,
    backLabel: String,
    onBack: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = DsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
    ) {
        // Custom flush-left back control aligned exactly to the 16dp screen gutter (no TextButton horizontal inset)
        Row(
            modifier = Modifier
                .heightIn(min = DsSpacing.minTouchTarget)
                .clip(CircleShape)
                .iosPressClickable(onClick = onBack)
                .padding(end = DsSpacing.sm)
                .testTag("explore_subview_back_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBackIos,
                contentDescription = backLabel,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = backLabel,
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ExploreGlobeSubView(
    ui: FocusFlightUiState,
    visited: List<VisitedAirportStat>,
    vm: FocusFlightViewModel,
    isGlobeActive: Boolean,
    modifier: Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    val routeCount = remember(ui.logbook) {
        ui.logbook.map { if (it.originIata < it.destIata) "${it.originIata}-${it.destIata}" else "${it.destIata}-${it.originIata}" }.toSet().size
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = LocalFocusTopBarHeight.current + 4.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SubViewHeader(
            title = Strings.t(lang, "explore.globe.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )
        if (ui.db != null) {
            Globe3DCanvas(
                worldPolygons = ui.db.worldPolygons,
                flights = ui.logbook,
                visitedAirports = visited,
                interactive = true,
                showControls = true,
                isActive = isGlobeActive,
                hudStatsText = Strings.t(lang, "globe.stats", mapOf("airports" to visited.size, "routes" to routeCount)),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun ExploreAirportsSubView(
    ui: FocusFlightUiState,
    visited: List<VisitedAirportStat>,
    vm: FocusFlightViewModel,
    modifier: Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    var sortMode by remember { mutableStateOf("newest") }
    var search by remember { mutableStateOf("") }
    var focusedIata by remember { mutableStateOf<String?>(null) }

    val list = remember(visited, sortMode, search, ui.db) {
        val q = search.trim().lowercase()
        val filtered = if (q.isEmpty()) visited else visited.filter { ap ->
            val ref = ui.db?.airportByIata?.get(ap.iata)
            ap.iata.lowercase().contains(q) ||
                ap.city.lowercase().contains(q) ||
                ap.country.lowercase().contains(q) ||
                (ref?.zh?.lowercase()?.contains(q) == true) ||
                (ref?.name?.lowercase()?.contains(q) == true)
        }
        when (sortMode) {
            "oldest" -> filtered.sortedBy { it.firstVisitMs }
            "most" -> filtered.sortedByDescending { it.visits }
            else -> filtered.sortedByDescending { it.lastVisitMs }
        }
    }
    val dateFmt = remember { DateTimeFormatter.ofPattern("yy/MM/dd").withZone(ZoneId.systemDefault()) }

    LazyColumn(
        state = rememberLazyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = LocalFocusTopBarHeight.current + 4.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "airports_header") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SubViewHeader(
            title = "${Strings.t(lang, "explore.airports.title")} (${visited.size})",
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )

        // Restored 2D Visited Airports World Dot Map (tap row below to focus!)
        if (ui.db != null) {
            IosGlassCard(contentPadding = PaddingValues(12.dp)) {
                RadarMapCanvas(
                    worldPolygons = ui.db.worldPolygons,
                    visitedAirports = visited,
                    focusedAirportIata = focusedIata,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                )
            }
        }

        IosSegmentedControl(
            options = listOf(
                "newest" to Strings.t(lang, "airports.sortNewest"),
                "oldest" to Strings.t(lang, "airports.sortOldest"),
                "most" to Strings.t(lang, "airports.sortMost")
            ),
            selected = sortMode,
            onSelect = { sortMode = it }
        )
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text(Strings.t(lang, "airports.search")) },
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
            modifier = Modifier.fillMaxWidth()
        )
        }
        }

        if (visited.isEmpty()) {
            item(key = "airports_empty") {
            IosGlassCard {
                Text(Strings.t(lang, "airports.empty"), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            }
        } else if (list.isEmpty()) {
            item(key = "airports_nomatch") {
            IosGlassCard {
                Text(Strings.t(lang, "airports.noMatch"), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
            }
            }
        } else {
            items(list, key = { it.iata }) { ap ->
                val lastStr = remember(ap.lastVisitMs) { dateFmt.format(Instant.ofEpochMilli(ap.lastVisitMs)) }
                val isFocused = focusedIata == ap.iata
                IosGlassCard(
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isFocused) palette.accentSoft else Color.Transparent)
                            .iosPressClickable { focusedIata = ap.iata }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IosBadgePill(ap.iata, color = palette.accent, mono = true)
                            Column {
                                Text(ap.city, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                Text("${ap.country} · $lastStr", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                            }
                        }
                        Text(
                            text = "${ap.visits}× (${ap.departures}↑ ${ap.arrivals}↓)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreWalletSubView(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    modifier: Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    var filterTag by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val dateFmt = remember { DateTimeFormatter.ofPattern("yyyy/MM/dd").withZone(ZoneId.systemDefault()) }

    val tickets = remember(ui.logbook, filterTag, search) {
        val q = search.trim().lowercase()
        ui.logbook.filter { r ->
            (filterTag == null || r.tagId == filterTag) &&
                (q.isEmpty() || r.originIata.lowercase().contains(q) || r.destIata.lowercase().contains(q) ||
                    r.flightNumber.lowercase().contains(q) || r.focusGoal.lowercase().contains(q) ||
                    r.originCity.lowercase().contains(q) || r.destCity.lowercase().contains(q))
        }
    }

    LazyColumn(
        state = rememberLazyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = LocalFocusTopBarHeight.current + 4.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "wallet_header") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SubViewHeader(
            title = Strings.t(lang, "explore.wallet.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text(Strings.t(lang, "tickets.search")) },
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
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WalletTagChip(label = Strings.t(lang, "tickets.allTags"), selected = filterTag == null) { filterTag = null }
            ui.account.tags.forEach { t ->
                WalletTagChip(
                    label = Strings.tagDisplayName(lang, t.id, t.name),
                    selected = filterTag == t.id,
                    tagId = t.id,
                    iconKey = t.icon
                ) { filterTag = t.id }
            }
        }
        }
        }

        if (tickets.isEmpty()) {
            item(key = "wallet_empty") {
            IosGlassCard {
                Text(Strings.t(lang, "tickets.empty"), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            }
        } else {
            items(tickets, key = { it.id }) { rec ->
                val dateLabel = remember(rec.completedAtIso) {
                    runCatching { dateFmt.format(Instant.ofEpochMilli(AnalyticsEngine.parseEpochMs(rec.completedAtIso))) }
                        .getOrDefault(rec.completedAtIso.take(10))
                }
                IosGlassCard(
                    modifier = Modifier.iosPressClickable { vm.openTicketDetail(rec) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AirlineLogoBadge(rec.airlineIata, rec.airlineColor, ui.db, size = 32.dp)
                            Column {
                                Text(rec.flightNumber, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                                Text(dateLabel, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = palette.textMuted)
                            }
                        }
                        IosBadgePill(
                            text = if (rec.status == "diverted") Strings.t(lang, "tickets.diverted") else Strings.t(lang, "tickets.landed"),
                            color = if (rec.status == "diverted") palette.semanticAmber else palette.semanticGreen
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(rec.originIata, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont), color = palette.textPrimary)
                            Text(rec.originCity, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PlaneVectorIcon(tint = palette.accent, size = 16.dp, rotationDeg = 90f)
                            Text(
                                text = "${AviationEngine.formatDurationCompact(rec.blockDurationMin)} · ${rec.distanceKm} km",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                                color = palette.textMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(rec.destIata, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont), color = palette.textPrimary)
                            Text(rec.destCity, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            FocusTagIcon(tagId = rec.tagId, iconKey = rec.tagIcon, tint = palette.textSecondary, size = 14.dp)
                            Text(
                                "${Strings.tagDisplayName(lang, rec.tagId, rec.tagLabel)} · ${rec.seat}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                        Text(
                            text = rec.focusScore?.let { Strings.t(lang, "tickets.scoreFmt", mapOf("score" to it)) }
                                ?: Strings.t(lang, "tickets.unrated"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = palette.accent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletTagChip(
    label: String,
    selected: Boolean,
    tagId: String? = null,
    iconKey: String? = null,
    onClick: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    LiquidTonalSurface(
        selected = selected,
        cornerRadius = 999.dp,
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (tagId != null && iconKey != null) {
                FocusTagIcon(
                    tagId = tagId,
                    iconKey = iconKey,
                    tint = if (selected) palette.accent else palette.textSecondary,
                    size = 14.dp
                )
            }
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) palette.textPrimary else palette.textSecondary)
        }
    }
}

@Composable
private fun ExploreTagsSubView(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    modifier: Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    var tagName by remember { mutableStateOf("") }
    var selectedIcon by remember { mutableStateOf("target") }
    val icons = listOf(
        "target", "school", "code", "menu_book", "edit_note",
        "work", "palette", "headphones", "brain", "run", "music", "coffee"
    )

    LazyColumn(
        state = rememberLazyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = LocalFocusTopBarHeight.current + 4.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "tags_content") {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        SubViewHeader(
            title = Strings.t(lang, "explore.tags.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )

        IosGlassCard {
            Text(Strings.t(lang, "tags.createTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = tagName,
                onValueChange = { tagName = it.take(24) },
                placeholder = { Text(Strings.t(lang, "tags.namePlaceholder")) },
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
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                icons.forEach { ic ->
                    val isSel = selectedIcon == ic
                    LiquidTonalSurface(
                        selected = isSel,
                        cornerRadius = 999.dp,
                        contentPadding = PaddingValues(10.dp),
                        onClick = { selectedIcon = ic }
                    ) {
                        FocusTagIcon(
                            tagId = "",
                            iconKey = ic,
                            tint = if (isSel) palette.accent else palette.textPrimary,
                            size = 18.dp
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            IosPrimaryButton(
                text = Strings.t(lang, "tags.addBtn"),
                enabled = tagName.isNotBlank(),
                onClick = {
                    vm.addFocusTag(tagName, "#F2AD84", selectedIcon)
                    tagName = ""
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        IosGroupedSection(title = Strings.t(lang, "tags.statsTitle")) {
            ui.account.tags.forEachIndexed { idx, tag ->
                val tagFlights = ui.logbook.filter { it.tagId == tag.id }
                val totalMin = tagFlights.sumOf { it.blockDurationMin }
                val rated = tagFlights.mapNotNull { it.focusScore }
                val avgStr = if (rated.isNotEmpty()) " · ${rated.average().roundToInt()}" else ""
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.tonalFill),
                            contentAlignment = Alignment.Center
                        ) {
                            FocusTagIcon(tagId = tag.id, iconKey = tag.icon, tint = palette.accent, size = 18.dp)
                        }
                        Column {
                            Text(Strings.tagDisplayName(lang, tag.id, tag.name), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                            Text(
                                text = Strings.t(
                                    lang,
                                    "tags.flightsFmt",
                                    mapOf("count" to tagFlights.size, "dur" to AviationEngine.formatDurationCompact(totalMin))
                                ) + avgStr,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                    if (ui.account.tags.size > 1) {
                        IconButton(onClick = { vm.deleteFocusTag(tag.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = palette.semanticRed)
                        }
                    }
                }
                if (idx < ui.account.tags.lastIndex) IosInsetDivider(56.dp)
            }
        }
        }
        }
    }
}
