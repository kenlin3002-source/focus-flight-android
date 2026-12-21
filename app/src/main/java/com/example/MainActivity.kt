package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AviationEngine
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.MainTab
import com.example.ui.screens.CockpitScreen
import com.example.ui.screens.DispatchScreen
import com.example.ui.screens.ExploreHubScreen
import com.example.ui.screens.LogbookScreen
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            FocusFlightRoot()
        }
    }
}

@Composable
private fun FocusFlightRoot() {
    val context = LocalContext.current
    val vm: FocusFlightViewModel = viewModel(
        factory = FocusFlightViewModel.provideFactory(context)
    )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val themeId = remember(ui.account.themeId) { LiquidThemeId.fromId(ui.account.themeId) }

    FocusFlightTheme(themeId = themeId) {
        val palette = LocalLiquidPalette.current
        val snackbarHostState = remember { SnackbarHostState() }

        // Pending import mode for Android SAF OpenDocument
        var pendingImportReplace by remember { mutableStateOf(false) }

        val exportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                runCatching {
                    val payload = vm.buildExportBackupJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    }
                    vm.showToast(if (ui.lang == AppLang.EN) "Backup exported" else "已匯出完整備份 JSON")
                }.onFailure {
                    vm.showToast(if (ui.lang == AppLang.EN) "Export failed" else "匯出失敗")
                }
            }
        }

        val importLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    if (!raw.isNullOrBlank()) {
                        vm.importBackupJson(raw, replaceAll = pendingImportReplace)
                    }
                }.onFailure {
                    vm.showToast(if (ui.lang == AppLang.EN) "Could not read file" else "無法讀取備份檔案")
                }
            }
        }

        LaunchedEffect(ui.toastMessage) {
            val msg = ui.toastMessage
            if (!msg.isNullOrBlank()) {
                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                vm.clearToast()
            }
        }

        // Back from secondary tabs returns to Dispatch; during flight prevents accidental exit
        BackHandler(enabled = !ui.isFlying && ui.activeTab != MainTab.DISPATCH) {
            vm.selectTab(MainTab.DISPATCH)
        }

        val hasModalOverlay = ui.dispatch.showBoardingPassSheet ||
            ui.selectedTicketDetail != null ||
            ui.activeFlight?.showDiversionSheet == true ||
            ui.activeFlight?.arrivalRecordPending != null
        val backdropBlur by animateDpAsState(
            targetValue = if (hasModalOverlay) 22.dp else 0.dp,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "modalBackdropBlur"
        )

        CockpitBackdrop {
            Scaffold(
                modifier = if (backdropBlur > 0.5.dp) {
                    Modifier.blur(radius = backdropBlur, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                } else {
                    Modifier
                },
                containerColor = Color.Transparent,
                snackbarHost = {
                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = palette.sheetBg,
                            contentColor = palette.textPrimary,
                            shape = RoundedCornerShape(16.dp)
                        )
                    }
                },
                topBar = {
                    FocusTopBar(ui = ui, onBrandTap = { if (!ui.isFlying) vm.selectTab(MainTab.DISPATCH) })
                },
                bottomBar = {
                    if (!ui.isFlying) {
                        IosBottomTabBar(
                            activeTab = ui.activeTab,
                            logCount = ui.logbook.size,
                            lang = ui.lang,
                            onSelectTab = { vm.selectTab(it) }
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (ui.isLoadingDb) {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                            Text(
                                text = if (ui.lang == AppLang.EN) "Loading global aviation charts…" else "載入全球航路與機場資料庫…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    } else {
                        val constrainedModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)

                        if (ui.isFlying) {
                            CockpitScreen(ui = ui, vm = vm, modifier = constrainedModifier)
                        } else {
                            AnimatedContent(
                                targetState = ui.activeTab,
                                label = "mainTabTransition"
                            ) { tab ->
                                when (tab) {
                                    MainTab.DISPATCH -> DispatchScreen(ui = ui, vm = vm, modifier = constrainedModifier)
                                    MainTab.LOGBOOK -> LogbookScreen(ui = ui, vm = vm, modifier = constrainedModifier)
                                    MainTab.EXPLORE -> ExploreHubScreen(
                                        ui = ui,
                                        vm = vm,
                                        onExportJsonClick = {
                                            val stamp = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC).format(Instant.now())
                                            exportLauncher.launch("focus-flight-backup-$stamp.json")
                                        },
                                        onImportMergeClick = {
                                            pendingImportReplace = false
                                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        },
                                        onImportReplaceClick = {
                                            pendingImportReplace = true
                                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        },
                                        modifier = constrainedModifier
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusTopBar(
    ui: FocusFlightUiState,
    onBrandTap: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    var utcClock by remember { mutableStateOf(formatUtcNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            utcClock = formatUtcNow()
            delay(15_000L)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Brand badge
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBrandTap
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.focus_flight_icon),
                contentDescription = "Focus Flight",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Column {
                Text(
                    text = "FOCUS FLIGHT",
                    style = MaterialTheme.typography.labelLarge.copy(
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = palette.textPrimary
                )
                Text(
                    text = Strings.t(ui.lang, "brand.sub"),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = palette.textSecondary
                )
            }
        }

        // Dynamic-Island live flight pill when flying, else pilot airport + Zulu clock
        val af = ui.activeFlight
        if (af != null) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.glassBar)
                    .border(0.85.dp, palette.glassBorder, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (af.isHolding) palette.semanticAmber else palette.semanticGreen)
                )
                Text(
                    text = af.activePlan.flightNumber,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                Text("·", color = palette.textMuted)
                Text(
                    text = AviationEngine.formatHms(if (af.inTransit) af.transitRemainingSec else af.telemetry.remainingSec),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.textPrimary
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosBadgePill(
                    text = "✈ ${ui.account.currentAirport}",
                    color = palette.textPrimary,
                    background = Color.White.copy(alpha = 0.11f),
                    mono = true
                )
                IosBadgePill(
                    text = utcClock,
                    color = palette.textSecondary,
                    background = Color.White.copy(alpha = 0.08f),
                    mono = true
                )
            }
        }
    }
}

/**
 * Flowing Liquid Glass Floating Dock ("a tab bar that flows instead of slides"):
 * Compact centered floating refractive glass capsule where the active tab fluidly expands
 * into a bright warm-ivory pill with label while inactive tabs stay minimalist icon orbs.
 */
@Composable
private fun IosBottomTabBar(
    activeTab: MainTab,
    logCount: Int,
    lang: AppLang,
    onSelectTab: (MainTab) -> Unit
) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .wrapContentWidth()
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            palette.glassBar.copy(alpha = 0.88f),
                            palette.glassBar.copy(alpha = 0.96f)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.36f),
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.24f)
                        )
                    ),
                    shape = CircleShape
                )
                .padding(horizontal = 7.dp, vertical = 6.dp)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowingLiquidTabPill(
                icon = Icons.Rounded.Flight,
                label = Strings.t(lang, "nav.dispatch"),
                selected = activeTab == MainTab.DISPATCH,
                onClick = { onSelectTab(MainTab.DISPATCH) },
                modifier = Modifier.testTag("tab_dispatch")
            )
            FlowingLiquidTabPill(
                icon = Icons.Rounded.AutoStories,
                label = Strings.t(lang, "nav.logbook"),
                badgeCount = logCount.takeIf { it > 0 },
                selected = activeTab == MainTab.LOGBOOK,
                onClick = { onSelectTab(MainTab.LOGBOOK) },
                modifier = Modifier.testTag("tab_logbook")
            )
            FlowingLiquidTabPill(
                icon = Icons.Rounded.Explore,
                label = Strings.t(lang, "nav.explore"),
                selected = activeTab == MainTab.EXPLORE,
                onClick = { onSelectTab(MainTab.EXPLORE) },
                modifier = Modifier.testTag("tab_explore")
            )
        }
    }
}

@Composable
private fun FlowingLiquidTabPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeCount: Int? = null
) {
    val palette = LocalLiquidPalette.current
    val pillBg by animateColorAsState(
        targetValue = if (selected) palette.textPrimary else Color.Transparent,
        label = "flowPillBg"
    )
    val contentTint by animateColorAsState(
        targetValue = if (selected) palette.bgTop else palette.textSecondary,
        label = "flowPillTint"
    )

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 52.dp)
            .clip(CircleShape)
            .background(pillBg)
            .then(
                if (selected) Modifier.border(0.8.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                else Modifier
            )
            .iosPressClickable(onClick = onClick)
            .padding(horizontal = if (selected) 18.dp else 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentTint,
                modifier = Modifier.size(21.dp)
            )
            if (badgeCount != null && !selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-4).dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .padding(horizontal = 4.dp, vertical = 0.5.dp)
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else "$badgeCount",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.sp,
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.accentOnFill
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = selected,
            enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start),
            exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = contentTint,
                maxLines = 1
            )
        }
    }
}

private fun formatUtcNow(): String =
    DateTimeFormatter.ofPattern("HH:mm'Z'").withZone(ZoneOffset.UTC).format(Instant.now())
