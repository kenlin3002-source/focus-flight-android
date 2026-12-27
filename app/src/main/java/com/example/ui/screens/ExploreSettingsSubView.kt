package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.max
import com.example.BuildConfig
import com.example.R
import com.example.data.AnalyticsEngine
import com.example.data.OnboardingGeoCatalog
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.components.Seat31FLogoMark
import com.example.ui.components.Seat31FWordmark
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreSettingsSubView(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    onExportJsonClick: () -> Unit,
    onImportMergeClick: () -> Unit,
    onImportReplaceClick: () -> Unit,
    onOpenAboutClick: () -> Unit = {},
    isActiveTab: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lang = ui.lang
    val acc = ui.account
    val cloud = ui.cloudAuth
    val palette = LocalLiquidPalette.current
    val currentTheme = LiquidThemeId.fromId(acc.themeId)
    val currentAppearance = AppearanceMode.fromId(acc.appearanceMode)

    var displayName by remember(acc.displayName) { mutableStateOf(acc.displayName) }
    var passengerName by remember(acc.passengerName) { mutableStateOf(acc.passengerName) }
    var homeBase by remember(acc.homeBase) { mutableStateOf(acc.homeBase) }
    var defaultSeat by remember(acc.defaultSeat) { mutableStateOf(acc.defaultSeat) }
    var autoAudio by remember(acc.autoCabinAudio) { mutableStateOf(acc.autoCabinAudio) }
    var chimeEnabled by remember(acc.chimeEnabled) { mutableStateOf(acc.chimeEnabled) }

    val geoCatalog = remember(ui.db) { ui.db?.let { OnboardingGeoCatalog.fromDatabase(it) } }
    var selectedCountryId by remember(geoCatalog) {
        mutableStateOf(geoCatalog?.countryForAirport(homeBase)?.id ?: "")
    }
    LaunchedEffect(geoCatalog, homeBase) {
        if (selectedCountryId.isBlank() && geoCatalog != null) {
            selectedCountryId = geoCatalog.countryForAirport(homeBase)?.id ?: ""
        }
    }
    val selectedCountry = remember(geoCatalog, selectedCountryId, homeBase) {
        geoCatalog?.byId?.get(selectedCountryId) ?: geoCatalog?.countryForAirport(homeBase)
    }

    var showCountrySheet by remember { mutableStateOf(false) }
    var showAirportSheet by remember { mutableStateOf(false) }
    var countryQuery by remember { mutableStateOf("") }
    var airportQuery by remember { mutableStateOf("") }

    var showResetLocConfirm by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showFactoryConfirm by remember { mutableStateOf(false) }

    val pilotRank = remember(ui.logbook) {
        AnalyticsEngine.computePilotRank(ui.logbook.sumOf { it.blockDurationMin } / 60.0)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = LocalFocusTopBarHeight.current + 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SubViewHeader(
            title = Strings.t(lang, "explore.settings.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )

        // 1. Appearance (Light / Dark / System) + 4 Harmonious Warm Themes
        IosGlassCard(elevated = true) {
            Text(Strings.t(lang, "settings.appearanceKicker"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Spacer(Modifier.height(10.dp))
            IosSegmentedControl(
                options = listOf(
                    AppearanceMode.SYSTEM to Strings.t(lang, "settings.modeSystem"),
                    AppearanceMode.DARK to Strings.t(lang, "settings.modeDark"),
                    AppearanceMode.LIGHT to Strings.t(lang, "settings.modeLight")
                ),
                selected = currentAppearance,
                onSelect = { vm.setAppearanceMode(it.id) },
                modifier = Modifier.testTag("settings_appearance_segmented")
            )

            Spacer(Modifier.height(16.dp))
            Text(Strings.t(lang, "settings.themeKicker"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Spacer(Modifier.height(10.dp))

            val themeItems = listOf(
                Triple(LiquidPalettes.of(LiquidThemeId.NOIR, palette.isDark), Strings.t(lang, "theme.noir"), Strings.t(lang, "theme.noirTag")),
                Triple(LiquidPalettes.of(LiquidThemeId.HORIZON, palette.isDark), Strings.t(lang, "theme.horizon"), null),
                Triple(LiquidPalettes.of(LiquidThemeId.TITANIUM, palette.isDark), Strings.t(lang, "theme.titanium"), null),
                Triple(LiquidPalettes.of(LiquidThemeId.BLUE_HOUR, palette.isDark), Strings.t(lang, "theme.blue_hour"), null)
            )
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                themeItems.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        rowItems.forEach { (themePal, label, badge) ->
                            ThemeOptionPill(
                                themePal = themePal,
                                label = label,
                                isSelected = themePal.id == currentTheme,
                                badge = badge,
                                onClick = { vm.setTheme(themePal.id.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_theme_${themePal.id.id}")
                            )
                        }
                    }
                }
            }
        }

        // 2. Language Switcher
        IosGlassCard {
            Text(Strings.t(lang, "settings.language"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            Spacer(Modifier.height(10.dp))
            IosSegmentedControl(
                options = listOf(
                    AppLang.ZH_HANT to "繁體中文",
                    AppLang.EN to "English"
                ),
                selected = lang,
                onSelect = { vm.setLanguage(it) },
                modifier = Modifier.testTag("settings_lang_segmented")
            )
        }

        // 3. Hybrid Offline / Google Sign-In Cloud Sync
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.t(lang, "settings.syncKicker"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                IosBadgePill(
                    text = if (cloud.isSignedIn) "CLOUD" else "LOCAL",
                    color = if (cloud.isSignedIn) palette.semanticGreen else palette.textSecondary,
                    background = palette.tonalFill,
                    mono = true
                )
            }
            Spacer(Modifier.height(8.dp))

            if (!cloud.isSignedIn) {
                Text(Strings.t(lang, "settings.offlineModeSub"), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                Spacer(Modifier.height(12.dp))
                IosPrimaryButton(
                    text = if (cloud.isSyncing) Strings.t(lang, "settings.syncing") else Strings.t(lang, "settings.signInGoogle"),
                    enabled = !cloud.isSyncing,
                    onClick = { vm.signInWithGoogle(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_google_signin_btn"),
                    leading = {
                        Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = palette.accentOnFill, modifier = Modifier.size(18.dp))
                    }
                )
            } else {
                Text(
                    text = cloud.displayName?.ifBlank { null } ?: Strings.t(lang, "settings.cloudModeTitle"),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary
                )
                if (!cloud.email.isNullOrBlank()) {
                    Text(cloud.email, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = palette.accent)
                }
                if (!cloud.lastSyncedLabel.isNullOrBlank()) {
                    Text(
                        "${Strings.t(lang, "settings.synced")} · ${cloud.lastSyncedLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.semanticGreen
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IosPrimaryButton(
                        text = if (cloud.isSyncing) Strings.t(lang, "settings.syncing") else Strings.t(lang, "settings.syncNow"),
                        enabled = !cloud.isSyncing,
                        onClick = { vm.syncCloudNow() },
                        modifier = Modifier.weight(1f).testTag("settings_sync_now_btn")
                    )
                    IosSecondaryButton(
                        text = Strings.t(lang, "settings.signOut"),
                        onClick = { vm.signOutToOfflineMode(context) },
                        modifier = Modifier.weight(1f).testTag("settings_signout_btn")
                    )
                }
            }
        }

        // 4. Pilot Profile, Home Base Quick Chips & Default Seat
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(Strings.t(lang, "settings.profileKicker"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Text(
                        text = "${acc.userId} · LV.${pilotRank.level} ${pilotRank.title(lang)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textMuted
                    )
                }
                IosBadgePill(text = "LV.${pilotRank.level}", color = palette.accent, mono = true)
            }
            Spacer(Modifier.height(12.dp))

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = palette.tonalFill,
                unfocusedContainerColor = palette.tonalFill,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            )

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(40) },
                label = { Text(Strings.t(lang, "settings.displayName")) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = passengerName,
                onValueChange = { passengerName = it.uppercase().take(28) },
                label = { Text(Strings.t(lang, "settings.paxName")) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            LiquidTonalSurface(
                selected = false,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                onClick = {
                    countryQuery = ""
                    showCountrySheet = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_country_selector")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Strings.t(lang, "settings.country"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = selectedCountry?.displayName(lang) ?: Strings.t(lang, "settings.selectCountry"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val homeBaseAp = ui.db?.airportByIata?.get(homeBase)
            LiquidTonalSurface(
                selected = false,
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                onClick = {
                    airportQuery = ""
                    showAirportSheet = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_homebase_selector")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Strings.t(lang, "settings.homeBase"),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (homeBaseAp != null) "$homeBase · ${homeBaseAp.displayCity(lang)}" else homeBase,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (acc.locationLocked && acc.currentAirport != acc.homeBase) {
                Text(
                    text = Strings.t(
                        lang,
                        "settings.homeBaseLockedHint",
                        mapOf("current" to acc.currentAirport)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    modifier = Modifier
                        .padding(start = 4.dp, top = 6.dp)
                        .testTag("settings_homebase_locked_hint")
                )
            }

            Spacer(Modifier.height(12.dp))
            Text(Strings.t(lang, "settings.defaultSeat"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                listOf("01A", "04K", "12A", "24C", "31F").forEach { seat ->
                    LiquidTonalSurface(
                        selected = defaultSeat == seat,
                        cornerRadius = 999.dp,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                        onClick = { defaultSeat = seat }
                    ) {
                        Text(
                            Strings.t(lang, "dispatch.seat.$seat"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (defaultSeat == seat) palette.accent else palette.textPrimary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.t(lang, "settings.autoAudio"), style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                IosToggleSwitch(checked = autoAudio, onCheckedChange = { autoAudio = it })
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.t(lang, "settings.chime"), style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                IosToggleSwitch(checked = chimeEnabled, onCheckedChange = { chimeEnabled = it })
            }
            Spacer(Modifier.height(14.dp))
            IosPrimaryButton(
                text = Strings.t(lang, "settings.saveBtn"),
                onClick = {
                    vm.saveProfileSettings(
                        displayName = displayName,
                        passengerName = passengerName,
                        homeBase = homeBase,
                        defaultSeat = defaultSeat,
                        language = lang,
                        autoAudio = autoAudio,
                        chimeEnabled = chimeEnabled
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_save_btn")
            )
        }

        // 5. Schema v2 Backup & Restore with Summary
        IosGroupedSection(
            title = "${Strings.t(lang, "settings.backupKicker")} · ${
                Strings.t(lang, "settings.backupSummary", mapOf("flights" to ui.logbook.size, "tags" to acc.tags.size))
            }"
        ) {
            SettingsActionRow(Icons.Rounded.CloudUpload, Strings.t(lang, "settings.exportBtn"), onExportJsonClick, Modifier.testTag("settings_export_json_btn"))
            IosInsetDivider(56.dp)
            SettingsActionRow(Icons.Rounded.CloudDownload, Strings.t(lang, "settings.importMergeBtn"), onImportMergeClick, Modifier.testTag("settings_import_merge_btn"))
            IosInsetDivider(56.dp)
            SettingsActionRow(Icons.Rounded.Restore, Strings.t(lang, "settings.importReplaceBtn"), onImportReplaceClick, Modifier.testTag("settings_import_replace_btn"))
        }

        // 6. Data Management & About
        IosGroupedSection(title = Strings.t(lang, "settings.dataKicker")) {
            SettingsActionRow(Icons.Rounded.MyLocation, Strings.t(lang, "settings.resetLocBtn"), { showResetLocConfirm = true }, Modifier.testTag("settings_reset_loc_btn"))
            IosInsetDivider(56.dp)
            SettingsActionRow(Icons.Rounded.DeleteOutline, Strings.t(lang, "settings.clearLogBtn"), { showClearConfirm = true }, iconTint = palette.semanticAmber)
            IosInsetDivider(56.dp)
            SettingsActionRow(Icons.Rounded.RestartAlt, Strings.t(lang, "settings.factoryResetBtn"), { showFactoryConfirm = true }, iconTint = palette.semanticRed)
            IosInsetDivider(56.dp)
            SettingsActionRow(Icons.Rounded.Info, Strings.t(lang, "settings.aboutRow"), onOpenAboutClick, Modifier.testTag("settings_about_row"), showChevron = true)
        }

        // 7. Debug-only Onboarding Reset & Preview Entry (compiled out of Release builds)
        if (BuildConfig.DEBUG) {
            IosGroupedSection(title = Strings.t(lang, "settings.devKicker")) {
                SettingsActionRow(
                    icon = Icons.Rounded.FlightTakeoff,
                    label = Strings.t(lang, "settings.devOnboardingPreview"),
                    onClick = { vm.resetOnboardingForPreview() },
                    modifier = Modifier.testTag("settings_dev_onboarding_preview_btn"),
                    iconTint = palette.accent,
                    showChevron = true
                )
            }
        }
    }

    if (isActiveTab && showResetLocConfirm) {
        AlertDialog(
            onDismissRequest = { showResetLocConfirm = false },
            containerColor = palette.sheetBg,
            title = { Text(Strings.t(lang, "settings.resetLocBtn"), color = palette.textPrimary) },
            text = { Text(Strings.t(lang, "dispatch.locked.resetConfirm", mapOf("base" to acc.homeBase)), color = palette.textSecondary) },
            confirmButton = {
                TextButton(onClick = { vm.unlockLocationToHomeBase(); showResetLocConfirm = false }) {
                    Text(Strings.t(lang, "common.confirm"), color = palette.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetLocConfirm = false }) { Text(Strings.t(lang, "common.cancel"), color = palette.textSecondary) }
            }
        )
    }

    if (isActiveTab && showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = palette.sheetBg,
            title = { Text(Strings.t(lang, "settings.clearLogBtn"), color = palette.textPrimary) },
            text = {
                Text(
                    if (lang == AppLang.EN) "Remove all locally stored flights?" else "確定清空本機所有飛行日誌？",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.clearLocalLogbook(); showClearConfirm = false }) {
                    Text(Strings.t(lang, "common.confirm"), color = palette.semanticRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text(Strings.t(lang, "common.cancel"), color = palette.accent) }
            }
        )
    }

    if (isActiveTab && showFactoryConfirm) {
        AlertDialog(
            onDismissRequest = { showFactoryConfirm = false },
            containerColor = palette.sheetBg,
            title = { Text(Strings.t(lang, "settings.factoryResetBtn"), color = palette.semanticRed) },
            text = { Text(Strings.t(lang, "settings.factoryResetConfirm"), color = palette.textSecondary) },
            confirmButton = {
                TextButton(onClick = { vm.factoryResetLocalData(); showFactoryConfirm = false }) {
                    Text(Strings.t(lang, "common.confirm"), color = palette.semanticRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFactoryConfirm = false }) { Text(Strings.t(lang, "common.cancel"), color = palette.accent) }
            }
        )
    }

    if (isActiveTab && showCountrySheet && geoCatalog != null) {
        val sheetFieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = palette.accent,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = palette.tonalFill,
            unfocusedContainerColor = palette.tonalFill,
            focusedTextColor = palette.textPrimary,
            unfocusedTextColor = palette.textPrimary
        )
        ModalBottomSheet(
            onDismissRequest = { showCountrySheet = false },
            containerColor = palette.sheetBg,
            contentColor = palette.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = Strings.t(lang, "settings.selectCountry"),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = countryQuery,
                    onValueChange = { countryQuery = it },
                    placeholder = { Text(Strings.t(lang, "settings.searchCountry")) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = sheetFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (lang == AppLang.EN) {
                        val list = geoCatalog.countriesSortedEn(countryQuery)
                        items(list, key = { it.id }) { country ->
                            val isSelected = country.id == selectedCountry?.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                    .iosPressClickable {
                                        selectedCountryId = country.id
                                        if (country.airports.none { it.iata.equals(homeBase, ignoreCase = true) }) {
                                            homeBase = country.airports.firstOrNull()?.iata ?: homeBase
                                        }
                                        showCountrySheet = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = country.displayName(lang),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isSelected) palette.accent else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    } else {
                        val sections = geoCatalog.countriesGroupedZh(countryQuery)
                        sections.forEach { section ->
                            item(key = "hdr_${section.regionLabel}") {
                                Text(
                                    text = section.regionLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textMuted,
                                    modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp)
                                )
                            }
                            items(section.countries, key = { it.id }) { country ->
                                val isSelected = country.id == selectedCountry?.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isSelected) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                        .iosPressClickable {
                                            selectedCountryId = country.id
                                            if (country.airports.none { it.iata.equals(homeBase, ignoreCase = true) }) {
                                                homeBase = country.airports.firstOrNull()?.iata ?: homeBase
                                            }
                                            showCountrySheet = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = country.displayName(lang),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = if (isSelected) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isActiveTab && showAirportSheet && geoCatalog != null && selectedCountry != null) {
        val sheetFieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = palette.accent,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = palette.tonalFill,
            unfocusedContainerColor = palette.tonalFill,
            focusedTextColor = palette.textPrimary,
            unfocusedTextColor = palette.textPrimary
        )
        val filteredAirports = remember(geoCatalog, selectedCountry, airportQuery) {
            geoCatalog.filterAirports(selectedCountry, airportQuery)
        }
        ModalBottomSheet(
            onDismissRequest = { showAirportSheet = false },
            containerColor = palette.sheetBg,
            contentColor = palette.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "${Strings.t(lang, "settings.selectHomeBase")} · ${selectedCountry.displayName(lang)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = airportQuery,
                    onValueChange = { airportQuery = it },
                    placeholder = { Text(Strings.t(lang, "settings.searchAirport")) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = sheetFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(filteredAirports, key = { it.iata }) { apt ->
                        val isSelected = apt.iata.equals(homeBase, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) palette.accent.copy(alpha = 0.14f) else Color.Transparent)
                                .iosPressClickable {
                                    homeBase = apt.iata
                                    showAirportSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = apt.iata,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = MonoFont,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isSelected) palette.accent else palette.textPrimary
                            )
                            Text(
                                text = apt.displayCity(lang),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isSelected) palette.accent else palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
internal fun DeveloperAboutCard(
    lang: AppLang,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val haptic = LocalHapticFeedback.current
    val maxTiltDeg = 8f
    val cardShape = RoundedCornerShape(28.dp)

    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var isInteracting by remember { mutableStateOf(false) }
    var targetTiltX by remember { mutableFloatStateOf(0f) }
    var targetTiltY by remember { mutableFloatStateOf(0f) }
    var targetGlowX by remember { mutableFloatStateOf(0.5f) }
    var targetGlowY by remember { mutableFloatStateOf(0.5f) }

    val tiltSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
    }
    val rotationX by animateFloatAsState(targetTiltX, tiltSpec, label = "aboutTiltX")
    val rotationY by animateFloatAsState(targetTiltY, tiltSpec, label = "aboutTiltY")
    val scale by animateFloatAsState(if (isInteracting) 1.02f else 1f, tiltSpec, label = "aboutScale")
    val glowX by animateFloatAsState(targetGlowX, tiltSpec, label = "aboutGlowX")
    val glowY by animateFloatAsState(targetGlowY, tiltSpec, label = "aboutGlowY")
    val glowAlpha by animateFloatAsState(
        targetValue = if (isInteracting) {
            if (palette.isDark) 0.16f else 0.28f
        } else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "aboutGlowAlpha"
    )

    fun updateTilt(pos: Offset) {
        if (cardSize.width == 0 || cardSize.height == 0) return
        val nx = ((pos.x / cardSize.width) * 2f - 1f).coerceIn(-1f, 1f)
        val ny = ((pos.y / cardSize.height) * 2f - 1f).coerceIn(-1f, 1f)
        targetTiltY = nx * maxTiltDeg
        targetTiltX = -ny * maxTiltDeg
        targetGlowX = (pos.x / cardSize.width).coerceIn(0f, 1f)
        targetGlowY = (pos.y / cardSize.height).coerceIn(0f, 1f)
    }

    // Opaque surface prevents settings text behind the dialog from bleeding through the card center.
    val surfaceTop = palette.sheetBg
    val surfaceBottom = if (palette.isDark) palette.bgTop else palette.bgMid
    val rimBrush = Brush.linearGradient(
        listOf(
            palette.glassRimStart,
            palette.glassRimMid,
            palette.glassRimEnd
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 284.dp)
            .onSizeChanged { cardSize = it }
            .graphicsLayer {
                this.rotationX = rotationX
                this.rotationY = rotationY
                this.scaleX = scale
                this.scaleY = scale
                cameraDistance = 12f * density
            }
            .shadow(
                elevation = if (palette.isDark) 24.dp else 18.dp,
                shape = cardShape,
                ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.55f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.65f else 0.20f)
            )
            .clip(cardShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(surfaceTop, surfaceBottom)
                )
            )
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (palette.isDark) 0.055f else 0.30f),
                        Color.Transparent
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(550f, 880f)
                )
            )
            .border(width = 0.85.dp, brush = rimBrush, shape = cardShape)
            .drawBehind {
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            palette.glassHighlight.copy(alpha = if (palette.isDark) 0.28f else 0.82f),
                            palette.glassHighlight.copy(alpha = if (palette.isDark) 0.08f else 0.25f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.10f, 1.dp.toPx()),
                    end = Offset(size.width * 0.88f, 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .drawWithContent {
                drawContent()
                if (glowAlpha > 0.001f) {
                    val center = Offset(size.width * glowX, size.height * glowY)
                    val radius = max(size.width, size.height) * 0.85f
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFFF7EE).copy(alpha = glowAlpha),
                                palette.accent.copy(alpha = glowAlpha * 0.25f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = radius
                        )
                    )
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isInteracting = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        updateTilt(down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.firstOrNull { it.pressed } ?: break
                            active.consume()
                            updateTilt(active.position)
                        }
                    } finally {
                        isInteracting = false
                        targetTiltX = 0f
                        targetTiltY = 0f
                        targetGlowX = 0.5f
                        targetGlowY = 0.5f
                    }
                }
            }
            .testTag("about_developer_card")
            .padding(horizontal = 24.dp, vertical = 32.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Seat31FLogoMark(size = 68.dp)
            Spacer(Modifier.height(16.dp))
            Seat31FWordmark(fontSize = 22.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                text = Strings.t(lang, "about.version"),
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
            Spacer(Modifier.height(22.dp))
            HorizontalDivider(
                thickness = 0.75.dp,
                color = palette.divider,
                modifier = Modifier.width(64.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = Strings.t(lang, "about.developer"),
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
            Spacer(Modifier.height(12.dp))
            EntingStudioLockup(
                label = Strings.t(lang, "settings.aboutDev")
            )
        }
    }
}

/**
 * Borderless horizontal lockup from enting_horizontal_dark.svg that blends directly
 * into the card surface across all warm Dark & Light themes.
 */
@Composable
private fun EntingStudioLockup(
    label: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current

    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.height(26.dp).aspectRatio(74f / 88f)) {
            Image(
                painter = painterResource(id = R.drawable.ic_enting_studio_mark),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(palette.textPrimary),
                modifier = Modifier.matchParentSize()
            )
            Image(
                painter = painterResource(id = R.drawable.ic_enting_studio_mark_accent),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(palette.accent),
                modifier = Modifier.matchParentSize()
            )
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(22.dp)
                .background(palette.textPrimary.copy(alpha = 0.18f))
        )
        Text(
            text = label.uppercase(),
            fontFamily = MonoFont,
            fontWeight = FontWeight.Medium,
            fontSize = 13.5.sp,
            letterSpacing = 0.22.em,
            color = palette.textPrimary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Preview(name = "About Modal - Dark", showBackground = true, widthDp = 390, heightDp = 640)
@Composable
private fun DeveloperAboutModalDarkPreview() {
    FocusFlightTheme(themeId = LiquidThemeId.NOIR, appearanceMode = AppearanceMode.DARK) {
        val palette = LocalLiquidPalette.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bgTop)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            DeveloperAboutCard(lang = AppLang.ZH_HANT)
        }
    }
}

@Preview(name = "About Modal - Light", showBackground = true, widthDp = 390, heightDp = 640)
@Composable
private fun DeveloperAboutModalLightPreview() {
    FocusFlightTheme(themeId = LiquidThemeId.NOIR, appearanceMode = AppearanceMode.LIGHT) {
        val palette = LocalLiquidPalette.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bgTop)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            DeveloperAboutCard(lang = AppLang.ZH_HANT)
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color? = null,
    showChevron: Boolean = false
) {
    val palette = LocalLiquidPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .iosPressClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LiquidIconCircle(icon = icon, size = 34.dp, iconSize = 18.dp, tint = iconTint ?: palette.textPrimary)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
        if (showChevron) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ThemeOptionPill(
    themePal: LiquidGlassPalette,
    label: String,
    isSelected: Boolean,
    badge: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    LiquidTonalSurface(
        selected = isSelected,
        accentColor = themePal.accent,
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
        onClick = onClick,
        modifier = modifier.heightIn(min = 54.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(themePal.swatchColors))
                    .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                color = palette.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (!badge.isNullOrBlank()) {
                IosBadgePill(text = badge, color = themePal.accent)
            }
        }
    }
}
