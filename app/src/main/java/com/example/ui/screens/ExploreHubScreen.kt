package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.components.AirlineLogoBadge
import com.example.ui.components.Globe3DCanvas
import com.example.ui.theme.*

@Composable
fun ExploreHubScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    onExportJsonClick: () -> Unit,
    onImportMergeClick: () -> Unit,
    onImportReplaceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = ui.lang
    val visited = remember(ui.logbook) { AnalyticsEngine.buildVisitedAirports(ui.logbook) }

    // System back returns from subviews to Explore Hub
    BackHandler(enabled = ui.exploreSubView != ExploreSubView.HUB) {
        vm.backFromExploreSubView()
    }

    when (ui.exploreSubView) {
        ExploreSubView.HUB -> ExploreBentoHub(ui, visited, vm, modifier)
        ExploreSubView.GLOBE -> ExploreGlobeSubView(ui, visited, vm, modifier)
        ExploreSubView.AIRPORTS -> ExploreAirportsSubView(ui, visited, vm, modifier)
        ExploreSubView.WALLET -> ExploreWalletSubView(ui, vm, modifier)
        ExploreSubView.TAGS -> ExploreTagsSubView(ui, vm, modifier)
        ExploreSubView.SETTINGS -> ExploreSettingsSubView(
            ui = ui,
            vm = vm,
            onExportJsonClick = onExportJsonClick,
            onImportMergeClick = onImportMergeClick,
            onImportReplaceClick = onImportReplaceClick,
            modifier = modifier
        )
    }

    val detail = ui.selectedTicketDetail
    if (detail != null) {
        TicketDetailSheet(
            record = detail,
            tags = ui.account.tags,
            lang = lang,
            db = ui.db,
            onDismiss = { vm.dismissTicketDetail() },
            onSave = { vm.updateFlightRecord(it) },
            onDelete = { vm.deleteFlightRecord(detail.id) }
        )
    }
}

@Composable
private fun ExploreBentoHub(
    ui: FocusFlightUiState,
    visited: List<VisitedAirportStat>,
    vm: FocusFlightViewModel,
    modifier: Modifier
) {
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
        Column {
            Text(Strings.t(lang, "explore.kicker"), style = MaterialTheme.typography.labelSmall, color = palette.accent)
            Text(Strings.t(lang, "explore.title"), style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
        }

        // Hero Live Mini 3D Globe Card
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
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
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textSecondary)
            }
        }

        // 2-column Bento row with cohesive monochrome LiquidIconCircle medallions
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BentoTile(
                icon = Icons.Rounded.Public,
                title = Strings.t(lang, "explore.airports.title"),
                sub = "${visited.size} · ${Strings.t(lang, "explore.airports.sub")}",
                onClick = { vm.openExploreSubView(ExploreSubView.AIRPORTS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("explore_airports_card")
            )
            BentoTile(
                icon = Icons.Rounded.LocalOffer,
                title = Strings.t(lang, "explore.tags.title"),
                sub = Strings.t(lang, "explore.tags.sub", mapOf("count" to ui.account.tags.size)),
                onClick = { vm.openExploreSubView(ExploreSubView.TAGS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("explore_tags_card")
            )
        }

        // Boarding Pass Wallet Card
        BentoWideRow(
            icon = Icons.Rounded.ConfirmationNumber,
            title = Strings.t(lang, "explore.wallet.title"),
            sub = if (ui.logbook.isEmpty()) Strings.t(lang, "explore.wallet.subEmpty")
            else Strings.t(lang, "explore.wallet.count", mapOf("count" to ui.logbook.size)),
            onClick = { vm.openExploreSubView(ExploreSubView.WALLET) },
            modifier = Modifier.testTag("explore_wallet_card")
        )

        // Settings + Hybrid Offline / Google Sync Entry Card
        BentoWideRow(
            icon = Icons.Rounded.Settings,
            title = Strings.t(lang, "explore.settings.title"),
            sub = buildString {
                append(Strings.t(lang, "explore.settings.sub", mapOf("name" to ui.account.displayName, "base" to ui.account.homeBase)))
                append(" · ")
                append(if (ui.cloudAuth.isSignedIn) "Google Cloud" else if (lang == AppLang.EN) "Offline" else "純離線")
            },
            onClick = { vm.openExploreSubView(ExploreSubView.SETTINGS) },
            modifier = Modifier.testTag("explore_settings_card")
        )
    }
}

@Composable
private fun BentoTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    sub: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    IosGlassCard(
        modifier = modifier.iosPressClickable(onClick = onClick),
        contentPadding = PaddingValues(15.dp)
    ) {
        LiquidIconCircle(icon = icon, size = 40.dp, iconSize = 20.dp)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
        Spacer(Modifier.height(2.dp))
        Text(sub, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BentoWideRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    sub: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    IosGlassCard(
        modifier = modifier.iosPressClickable(onClick = onClick),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LiquidIconCircle(icon = icon, size = 42.dp, iconSize = 20.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textSecondary)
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
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onBack,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("explore_subview_back_btn")
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBackIos,
                contentDescription = backLabel,
                tint = palette.textPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(backLabel, color = palette.textPrimary, fontSize = 14.sp)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ExploreGlobeSubView(
    ui: FocusFlightUiState,
    visited: List<VisitedAirportStat>,
    vm: FocusFlightViewModel,
    modifier: Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
        Text(
            text = Strings.t(lang, "globe.hint"),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 12.dp)
        )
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

    val list = remember(visited, sortMode, search) {
        val q = search.trim().lowercase()
        val filtered = if (q.isEmpty()) visited else visited.filter {
            it.iata.lowercase().contains(q) || it.city.lowercase().contains(q) || it.country.lowercase().contains(q)
        }
        when (sortMode) {
            "oldest" -> filtered.sortedBy { it.firstVisitMs }
            "most" -> filtered.sortedByDescending { it.visits }
            else -> filtered.sortedByDescending { it.lastVisitMs }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SubViewHeader(
            title = Strings.t(lang, "explore.airports.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )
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
                unfocusedBorderColor = palette.glassBorder,
                focusedContainerColor = palette.glassInput,
                unfocusedContainerColor = palette.glassInput,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            ),
            modifier = Modifier.fillMaxWidth()
        )

        if (list.isEmpty()) {
            IosGlassCard {
                Text(Strings.t(lang, "airports.empty"), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        } else {
            IosGroupedSection {
                list.forEachIndexed { idx, ap ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IosBadgePill(
                                ap.iata,
                                color = palette.textPrimary,
                                background = palette.accentSoft,
                                mono = true
                            )
                            Column {
                                Text(ap.city, style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                Text(ap.country, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                            }
                        }
                        Text(
                            text = "${ap.visits}× (${ap.departures}↑ ${ap.arrivals}↓)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = palette.textSecondary
                        )
                    }
                    if (idx < list.lastIndex) IosInsetDivider(14.dp)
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
    val tickets = remember(ui.logbook, filterTag) {
        if (filterTag == null) ui.logbook else ui.logbook.filter { it.tagId == filterTag }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SubViewHeader(
            title = Strings.t(lang, "explore.wallet.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WalletTagChip(
                label = Strings.t(lang, "tickets.allTags"),
                selected = filterTag == null
            ) { filterTag = null }
            ui.account.tags.forEach { t ->
                WalletTagChip(
                    label = Strings.tagDisplayName(lang, t.id, t.name),
                    selected = filterTag == t.id,
                    tagId = t.id,
                    iconKey = t.icon
                ) { filterTag = t.id }
            }
        }

        if (tickets.isEmpty()) {
            IosGlassCard {
                Text(Strings.t(lang, "tickets.empty"), style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
        } else {
            tickets.forEach { rec ->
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
                            Text(rec.flightNumber, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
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
                            Text(rec.originIata, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold), color = palette.textPrimary)
                            Text(rec.originCity, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                        Text("─── ✈ ───", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        Column(horizontalAlignment = Alignment.End) {
                            Text(rec.destIata, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold), color = palette.textPrimary)
                            Text(rec.destCity, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            FocusTagIcon(
                                tagId = rec.tagId,
                                iconKey = rec.tagIcon,
                                tint = palette.textSecondary,
                                size = 14.dp
                            )
                            Text(
                                "${Strings.tagDisplayName(lang, rec.tagId, rec.tagLabel)} · ${rec.seat}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                        }
                        Text(
                            text = rec.focusScore?.let { "Score $it/100" } ?: Strings.t(lang, "tickets.unrated"),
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
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(if (selected) palette.accentSoft else Color.White.copy(alpha = 0.06f))
            .border(0.85.dp, if (selected) palette.accent else palette.glassBorder, CircleShape)
            .iosPressClickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (tagId != null && iconKey != null) {
            FocusTagIcon(
                tagId = tagId,
                iconKey = iconKey,
                tint = if (selected) palette.accent else palette.textSecondary,
                size = 14.dp
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.textPrimary else palette.textSecondary
        )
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
    var selectedColor by remember { mutableStateOf("#9EE0A8") }
    var selectedIcon by remember { mutableStateOf("auto_awesome") }
    val softColors = listOf("#9EE0A8", "#F3BE91", "#D9B6E5", "#96D6DF", "#F5D28C", "#EF9A8E")
    val icons = listOf(
        "auto_awesome", "school", "code", "menu_book", "edit_note",
        "work", "target", "palette", "run", "music", "headphones", "coffee"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 28.dp),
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
                    unfocusedBorderColor = palette.glassBorder,
                    focusedContainerColor = palette.glassInput,
                    unfocusedContainerColor = palette.glassInput,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                softColors.forEach { hex ->
                    val c = parseHexColor(hex)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(if (selectedColor == hex) 2.5.dp else 0.dp, Color.White, CircleShape)
                            .iosPressClickable { selectedColor = hex }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                icons.forEach { ic ->
                    val isSel = selectedIcon == ic
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                            .border(0.9.dp, if (isSel) palette.accent else palette.glassBorder, CircleShape)
                            .iosPressClickable { selectedIcon = ic },
                        contentAlignment = Alignment.Center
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
                    vm.addFocusTag(tagName, selectedColor, selectedIcon)
                    tagName = ""
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        IosGroupedSection(title = Strings.t(lang, "tags.statsTitle")) {
            val builtIn = setOf("focus", "study", "coding", "read", "write", "work")
            ui.account.tags.forEachIndexed { idx, tag ->
                val tagFlights = ui.logbook.filter { it.tagId == tag.id }
                val totalMin = tagFlights.sumOf { it.blockDurationMin }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.20f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            FocusTagIcon(
                                tagId = tag.id,
                                iconKey = tag.icon,
                                tint = palette.textPrimary,
                                size = 18.dp
                            )
                        }
                        Column {
                            Text(Strings.tagDisplayName(lang, tag.id, tag.name), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                            Text("${tagFlights.size} flights · ${AviationEngine.formatDurationCompact(totalMin)}", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                    if (tag.id !in builtIn) {
                        IconButton(onClick = { vm.deleteFocusTag(tag.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete tag", tint = palette.semanticRed)
                        }
                    }
                }
                if (idx < ui.account.tags.lastIndex) IosInsetDivider(56.dp)
            }
        }
    }
}
