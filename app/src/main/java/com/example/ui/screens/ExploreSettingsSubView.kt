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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.theme.*

@Composable
fun ExploreSettingsSubView(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    onExportJsonClick: () -> Unit,
    onImportMergeClick: () -> Unit,
    onImportReplaceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lang = ui.lang
    val acc = ui.account
    val cloud = ui.cloudAuth
    val palette = LocalLiquidPalette.current
    val currentTheme = LiquidThemeId.fromId(acc.themeId)

    var displayName by remember(acc.displayName) { mutableStateOf(acc.displayName) }
    var passengerName by remember(acc.passengerName) { mutableStateOf(acc.passengerName) }
    var homeBase by remember(acc.homeBase) { mutableStateOf(acc.homeBase) }
    var autoAudio by remember(acc.autoCabinAudio) { mutableStateOf(acc.autoCabinAudio) }
    var chimeEnabled by remember(acc.chimeEnabled) { mutableStateOf(acc.chimeEnabled) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showAboutModal by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SubViewHeader(
            title = Strings.t(lang, "explore.settings.title"),
            backLabel = Strings.t(lang, "explore.back"),
            onBack = { vm.backFromExploreSubView() }
        )

        // 1. 5 Warm Liquid Glass Themes (Warm Emerald, Warm Obsidian, Dusk Blend, Sunset Amber, Logo Horizon)
        IosGlassCard(elevated = true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidIconCircle(icon = Icons.Rounded.Palette, size = 34.dp, iconSize = 18.dp)
                Text(
                    text = Strings.t(lang, "settings.themeKicker"),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary
                )
            }
            Spacer(Modifier.height(14.dp))

            val pairThemes = listOf(
                LiquidPalettes.Aurora to Strings.t(lang, "theme.aurora"),
                LiquidPalettes.Obsidian to Strings.t(lang, "theme.obsidian"),
                LiquidPalettes.Prism to Strings.t(lang, "theme.prism"),
                LiquidPalettes.Amber to Strings.t(lang, "theme.amber")
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                pairThemes.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { (themePal, label) ->
                            ThemeOptionPill(
                                themePal = themePal,
                                label = label,
                                isSelected = themePal.id == currentTheme,
                                badge = null,
                                onClick = { vm.setTheme(themePal.id.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_theme_${themePal.id.id}")
                            )
                        }
                    }
                }

                // 5th Theme: Signature Warm Logo Horizon
                ThemeOptionPill(
                    themePal = LiquidPalettes.Horizon,
                    label = Strings.t(lang, "theme.horizon"),
                    isSelected = LiquidThemeId.HORIZON == currentTheme,
                    badge = Strings.t(lang, "theme.horizonTag"),
                    onClick = { vm.setTheme(LiquidThemeId.HORIZON.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_theme_horizon")
                )
            }
        }

        // 2. Language Switcher (Traditional Chinese / English)
        IosGlassCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidIconCircle(icon = Icons.Rounded.Language, size = 34.dp, iconSize = 18.dp)
                Text(Strings.t(lang, "settings.language"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            }
            Spacer(Modifier.height(12.dp))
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

        // 3. Hybrid Offline / Optional Google Sign-In & Cloud Sync Card
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LiquidIconCircle(icon = Icons.Rounded.CloudSync, size = 34.dp, iconSize = 18.dp)
                    Text(
                        text = Strings.t(lang, "settings.syncKicker"),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                }
                IosBadgePill(
                    text = if (cloud.isSignedIn) "CLOUD SYNC" else "OFFLINE",
                    color = if (cloud.isSignedIn) palette.semanticGreen else palette.textPrimary,
                    background = Color.White.copy(alpha = 0.11f),
                    mono = true
                )
            }
            Spacer(Modifier.height(10.dp))

            if (!cloud.isSignedIn) {
                Text(
                    text = Strings.t(lang, "settings.offlineModeTitle"),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Strings.t(lang, "settings.offlineModeSub"),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(14.dp))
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
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                if (!cloud.email.isNullOrBlank()) {
                    Text(
                        text = cloud.email,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.accent
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Strings.t(lang, "settings.cloudModeSub"),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                if (!cloud.lastSyncedLabel.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${Strings.t(lang, "settings.synced")} · ${cloud.lastSyncedLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.semanticGreen
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IosPrimaryButton(
                        text = if (cloud.isSyncing) Strings.t(lang, "settings.syncing") else Strings.t(lang, "settings.syncNow"),
                        enabled = !cloud.isSyncing,
                        onClick = { vm.syncCloudNow() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_sync_now_btn")
                    )
                    OutlinedButton(
                        onClick = { vm.signOutToOfflineMode(context) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("settings_signout_btn"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(0.85.dp, palette.glassBorder)
                    ) {
                        Text(Strings.t(lang, "settings.signOut"), color = palette.textPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        // 4. Pilot Profile & Preferences
        IosGlassCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidIconCircle(icon = Icons.Rounded.Person, size = 34.dp, iconSize = 18.dp)
                Text(Strings.t(lang, "settings.profileKicker"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
            }
            Spacer(Modifier.height(12.dp))

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.glassBorder,
                focusedContainerColor = palette.glassInput,
                unfocusedContainerColor = palette.glassInput,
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
                onValueChange = { passengerName = it.take(40) },
                label = { Text(Strings.t(lang, "settings.paxName")) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = homeBase,
                onValueChange = { homeBase = it.uppercase().filter { ch -> ch in 'A'..'Z' }.take(3) },
                label = { Text(Strings.t(lang, "settings.homeBase")) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.t(lang, "settings.autoAudio"), style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                IosToggleSwitch(checked = autoAudio, onCheckedChange = { autoAudio = it })
            }
            Spacer(Modifier.height(8.dp))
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

        // 5. Schema v2 Local JSON Backup & Restore (Monochrome glass rows matching easymoneysniper)
        IosGroupedSection(title = Strings.t(lang, "settings.backupKicker")) {
            SettingsActionRow(
                icon = Icons.Rounded.CloudUpload,
                label = Strings.t(lang, "settings.exportBtn"),
                onClick = onExportJsonClick,
                modifier = Modifier.testTag("settings_export_json_btn")
            )
            IosInsetDivider(58.dp)
            SettingsActionRow(
                icon = Icons.Rounded.CloudDownload,
                label = Strings.t(lang, "settings.importMergeBtn"),
                onClick = onImportMergeClick,
                modifier = Modifier.testTag("settings_import_merge_btn")
            )
            IosInsetDivider(58.dp)
            SettingsActionRow(
                icon = Icons.Rounded.Restore,
                label = Strings.t(lang, "settings.importReplaceBtn"),
                onClick = onImportReplaceClick,
                modifier = Modifier.testTag("settings_import_replace_btn")
            )
        }

        // 6. Data Management & About Developer Card Trigger
        IosGroupedSection(title = Strings.t(lang, "settings.dataKicker")) {
            SettingsActionRow(
                icon = Icons.Rounded.MyLocation,
                label = Strings.t(lang, "settings.resetLocBtn"),
                onClick = { vm.unlockLocationToHomeBase() },
                modifier = Modifier.testTag("settings_reset_loc_btn")
            )
            IosInsetDivider(58.dp)
            SettingsActionRow(
                icon = Icons.Rounded.DeleteOutline,
                iconTint = palette.semanticRed,
                label = Strings.t(lang, "settings.clearLogBtn"),
                onClick = { showClearConfirm = true }
            )
            IosInsetDivider(58.dp)
            SettingsActionRow(
                icon = Icons.Rounded.Info,
                label = Strings.t(lang, "settings.aboutRow"),
                showChevron = true,
                onClick = { showAboutModal = true },
                modifier = Modifier.testTag("settings_about_row")
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = palette.sheetBg,
            title = { Text(Strings.t(lang, "settings.clearLogBtn"), color = palette.textPrimary) },
            text = {
                Text(
                    if (lang == AppLang.EN) "This removes all locally stored flight records on this device."
                    else "這將清除本機所有飛行日誌紀錄（雲端或備份檔案不受影響）。",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearLocalLogbook()
                    showClearConfirm = false
                }) {
                    Text(if (lang == AppLang.EN) "Clear" else "確認清空", color = palette.semanticRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(if (lang == AppLang.EN) "Cancel" else "取消", color = palette.accent)
                }
            }
        )
    }

    // Floating iOS Liquid Glass Developer Card Modal (matching easymoneysniper Screenshot #3)
    if (showAboutModal) {
        DeveloperAboutModal(
            lang = lang,
            onDismiss = { showAboutModal = false }
        )
    }
}

@Composable
private fun DeveloperAboutModal(
    lang: AppLang,
    onDismiss: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            palette.bgTop.copy(alpha = 0.96f),
                            palette.bgMid.copy(alpha = 0.96f),
                            palette.bgBottom.copy(alpha = 0.96f)
                        )
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(20.dp)
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .testTag("about_modal_close_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = if (lang == AppLang.EN) "Close" else "關閉",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }

            IosGlassCard(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 320.dp)
                    .testTag("about_developer_card"),
                cornerRadius = 28.dp,
                elevated = true,
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 34.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = palette.textPrimary,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Focus Flight",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        ),
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = Strings.t(lang, "about.version"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(26.dp))
                    Text(
                        text = Strings.t(lang, "about.developer"),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textMuted
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = Strings.t(lang, "settings.aboutDev"),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary
                    )
                }
            }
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
            .heightIn(min = 56.dp)
            .iosPressClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LiquidIconCircle(
            icon = icon,
            size = 34.dp,
            iconSize = 18.dp,
            tint = iconTint ?: palette.textPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(20.dp)
            )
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
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                if (isSelected) Color.White.copy(alpha = 0.16f)
                else Color.White.copy(alpha = 0.06f)
            )
            .border(
                width = if (isSelected) 1.3.dp else 0.85.dp,
                brush = if (isSelected) {
                    Brush.linearGradient(
                        listOf(
                            themePal.accent.copy(alpha = 0.90f),
                            Color.White.copy(alpha = 0.45f)
                        )
                    )
                } else {
                    Brush.linearGradient(listOf(palette.glassBorder, palette.glassBorder.copy(alpha = 0.4f)))
                },
                shape = RoundedCornerShape(22.dp)
            )
            .iosPressClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(themePal.swatchColors))
                .border(1.1.dp, Color.White.copy(alpha = 0.50f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = palette.textPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        if (!badge.isNullOrBlank()) {
            IosBadgePill(
                text = badge,
                color = themePal.accent,
                background = themePal.accent.copy(alpha = 0.16f)
            )
        }
    }
}
