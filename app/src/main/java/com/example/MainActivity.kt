package com.example

import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AviationEngine
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.timer.FlightExecutionState
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.MainTab
import com.example.ui.components.Seat31FLaunchOverlay
import com.example.ui.components.Seat31FLogoMark
import com.example.ui.components.Seat31FWordmark
import com.example.ui.components.isSystemAnimatorDisabled
import com.example.ui.components.mainContentExitAlpha
import com.example.ui.components.mainContentExitTranslationY
import com.example.ui.components.topBarLogoHandoffAlpha
import com.example.ui.screens.CockpitScreen
import com.example.ui.screens.DispatchScreen
import com.example.ui.screens.ExploreHubScreen
import com.example.ui.screens.LogbookScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.DeveloperAboutCard
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            FocusFlightRoot(activity = this)
        }
    }
}

@Composable
private fun FocusFlightRoot(activity: ComponentActivity? = null) {
    val context = LocalContext.current
    val vm: FocusFlightViewModel = viewModel(
        factory = FocusFlightViewModel.provideFactory(context)
    )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.onAppForegroundChanged(true)
                Lifecycle.Event.ON_STOP -> vm.onAppForegroundChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val themeId = remember(ui.account.themeId) { LiquidThemeId.fromId(ui.account.themeId) }
    val appearanceMode = remember(ui.account.appearanceMode) { AppearanceMode.fromId(ui.account.appearanceMode) }

    FocusFlightTheme(themeId = themeId, appearanceMode = appearanceMode) {
        val palette = LocalLiquidPalette.current
        val snackbarHostState = remember { SnackbarHostState() }
        var showLaunchSplash by remember { mutableStateOf(true) }
        val isReducedMotion = remember(context) { isSystemAnimatorDisabled(context) }
        val launchExitProgress = remember { Animatable(0f) }
        var topBarLogoBounds by remember { mutableStateOf<Rect?>(null) }

        // Keep system status/navigation bar icon contrast strictly matched to Dark/Light mode
        val useDarkChrome = palette.isDark || showLaunchSplash
        LaunchedEffect(activity, useDarkChrome) {
            activity?.enableEdgeToEdge(
                statusBarStyle = if (useDarkChrome) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                },
                navigationBarStyle = if (useDarkChrome) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
            )
        }

        var pendingImportReplace by remember { mutableStateOf(false) }
        val coroutineScope = rememberCoroutineScope()
        val latestLang by rememberUpdatedState(ui.lang)

        val exportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                coroutineScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val payload = vm.buildExportBackupJson()
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(payload.toByteArray(Charsets.UTF_8))
                            } ?: error("Cannot open output stream")
                        }
                    }
                    if (result.isSuccess) {
                        vm.showToast(if (latestLang == AppLang.EN) "Backup exported" else "已匯出備份")
                    } else {
                        vm.showToast(if (latestLang == AppLang.EN) "Export failed" else "匯出失敗")
                    }
                }
            }
        }

        val importLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                val replaceAll = pendingImportReplace
                coroutineScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(uri)
                                ?.bufferedReader(Charsets.UTF_8)
                                ?.use { it.readText() }
                        }
                    }
                    result.onSuccess { raw ->
                        if (!raw.isNullOrBlank()) {
                            vm.importBackupJson(raw, replaceAll = replaceAll)
                        }
                    }.onFailure {
                        vm.showToast(if (latestLang == AppLang.EN) "Could not read file" else "無法讀取檔案")
                    }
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

        BackHandler(enabled = !ui.shouldShowOnboarding && !ui.isFlying && ui.activeTab != MainTab.DISPATCH) {
            vm.selectTab(MainTab.DISPATCH)
        }

        val canBoardNow = !ui.shouldShowOnboarding &&
            !ui.isFlying &&
            ui.activeTab == MainTab.DISPATCH &&
            ui.dispatch.itineraries.isNotEmpty()

        var showAboutModal by remember { mutableStateOf(false) }
        val supportsHardwareBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val aboutBackdropBlur by animateDpAsState(
            targetValue = if (showAboutModal && supportsHardwareBlur) 34.dp else 0.dp,
            animationSpec = tween(durationMillis = 240),
            label = "aboutFullBackdropBlur"
        )

        CockpitBackdrop {
            Box(modifier = Modifier.fillMaxSize()) {
                // Entire app chrome (top bar, settings content, floating dock) blurs uniformly edge-to-edge.
                // Keep FocusTopBar at its true resting Y so boundsInRoot() is pixel-exact for Exit A hero flight,
                // while main content & floating dock rise smoothly via GPU graphicsLayer.
                val launchShiftPx = with(LocalDensity.current) { 24.dp.toPx() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (aboutBackdropBlur > 0.dp) {
                                Modifier.blur(aboutBackdropBlur, BlurredEdgeTreatment.Rectangle)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    if (ui.shouldShowOnboarding) {
                        OnboardingScreen(
                            ui = ui,
                            vm = vm,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (showLaunchSplash) {
                                        Modifier.graphicsLayer {
                                            val p = launchExitProgress.value
                                            alpha = mainContentExitAlpha(p, isReducedMotion)
                                            translationY = mainContentExitTranslationY(p, launchShiftPx, isReducedMotion)
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                        )
                    } else {
                        val density = LocalDensity.current
                        val statusBarTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        var topBarHeightPx by remember { mutableFloatStateOf(0f) }
                        val tabScrollOffsets = remember { mutableStateMapOf<String, Float>() }
                        val scrollScopeKey = if (ui.isFlying) {
                            "FLYING"
                        } else if (ui.activeTab == MainTab.EXPLORE) {
                            "EXPLORE_${ui.exploreSubView.name}"
                        } else {
                            ui.activeTab.name
                        }
                        val latestScrollScopeKey by rememberUpdatedState(scrollScopeKey)
                        val latestShowLaunchSplash by rememberUpdatedState(showLaunchSplash)
                        val topBarHeightDp = remember(topBarHeightPx, statusBarTopDp, density) {
                            if (topBarHeightPx > 0f) with(density) { topBarHeightPx.toDp() }
                            else statusBarTopDp + 52.dp
                        }
                        val topBarInteractive by remember {
                            derivedStateOf {
                                val offsetPx = computePinnedTopBarOffsetPx(
                                    contentScrollPx = tabScrollOffsets[latestScrollScopeKey] ?: 0f,
                                    topBarHeightPx = topBarHeightPx
                                )
                                isTopBarInteractive(offsetPx, topBarHeightPx)
                            }
                        }

                        // Reset scroll offset for transient subviews or cockpit mode,
                        // while preserving each main Keep-Alive tab's true scroll depth.
                        LaunchedEffect(ui.isFlying, ui.exploreSubView) {
                            if (ui.isFlying) {
                                tabScrollOffsets["FLYING"] = 0f
                            } else if (ui.exploreSubView != com.example.ui.ExploreSubView.HUB) {
                                tabScrollOffsets["EXPLORE_${ui.exploreSubView.name}"] = 0f
                            }
                        }

                        val topBarNestedScrollConnection = remember {
                            object : NestedScrollConnection {
                                override fun onPostScroll(
                                    consumed: Offset,
                                    available: Offset,
                                    source: NestedScrollSource
                                ): Offset {
                                    if (
                                        shouldTrackTopBarScroll(
                                            showLaunchSplash = latestShowLaunchSplash,
                                            topBarHeightPx = topBarHeightPx,
                                            consumedDeltaY = consumed.y,
                                            availableDeltaY = available.y
                                        )
                                    ) {
                                        val key = latestScrollScopeKey
                                        val cur = tabScrollOffsets[key] ?: 0f
                                        val next = computeNextContentScrollPx(
                                            currentScrollPx = cur,
                                            consumedDeltaY = consumed.y,
                                            availableDeltaY = available.y
                                        )
                                        if (next != cur) {
                                            tabScrollOffsets[key] = next
                                        }
                                    }
                                    return Offset.Zero
                                }
                            }
                        }

                        // Edge-to-edge full-screen content layer (flows smoothly behind collapsible top bar & floating dock!)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(topBarNestedScrollConnection)
                        ) {
                            CompositionLocalProvider(LocalFocusTopBarHeight provides topBarHeightDp) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(
                                            if (showLaunchSplash) {
                                                Modifier.graphicsLayer {
                                                    val p = launchExitProgress.value
                                                    alpha = mainContentExitAlpha(p, isReducedMotion)
                                                    translationY = mainContentExitTranslationY(p, launchShiftPx, isReducedMotion)
                                                }
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    if (ui.isLoadingDb) {
                                        // Native Seat31FLaunchOverlay covers initial chart loading seamlessly.
                                        Spacer(modifier = Modifier.fillMaxSize())
                                    } else {
                                        val constrainedModifier = Modifier
                                            .fillMaxSize()
                                            .widthIn(max = 720.dp)

                                        if (ui.isFlying) {
                                            CockpitScreen(ui = ui, vm = vm, modifier = constrainedModifier)
                                        } else {
                                            val visitedTabs = remember { mutableStateListOf(ui.activeTab) }
                                            LaunchedEffect(ui.activeTab) {
                                                if (ui.activeTab !in visitedTabs) {
                                                    visitedTabs.add(ui.activeTab)
                                                }
                                            }
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                visitedTabs.forEach { tab ->
                                                    key(tab) {
                                                        val isActive = tab == ui.activeTab
                                                        val latestIsActive = rememberUpdatedState(isActive)
                                                        val tabAlphaState = animateFloatAsState(
                                                            targetValue = if (isActive) 1f else 0f,
                                                            animationSpec = tween(durationMillis = 160),
                                                            label = "keepAliveTabAlpha_${tab.name}"
                                                        )
                                                        val isVisible by remember {
                                                            derivedStateOf {
                                                                latestIsActive.value || tabAlphaState.value > 0.001f
                                                            }
                                                        }
                                                        val frozenUi = remember { mutableStateOf(ui) }
                                                        if (isVisible) {
                                                            frozenUi.value = ui
                                                        }
                                                        val tabUi = frozenUi.value
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .zIndex(if (isActive) 1f else -1f)
                                                                .graphicsLayer { alpha = tabAlphaState.value }
                                                                .layout { measurable, constraints ->
                                                                    if (!isVisible) {
                                                                        layout(0, 0) {}
                                                                    } else {
                                                                        val placeable = measurable.measure(constraints)
                                                                        layout(placeable.width, placeable.height) {
                                                                            placeable.placeRelative(0, 0)
                                                                        }
                                                                    }
                                                                }
                                                                .then(
                                                                    if (!isActive) {
                                                                        Modifier
                                                                            .clearAndSetSemantics {}
                                                                            .pointerInput(Unit) {
                                                                                awaitPointerEventScope {
                                                                                    while (true) {
                                                                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                                                                        event.changes.forEach { it.consume() }
                                                                                    }
                                                                                }
                                                                            }
                                                                    } else {
                                                                        Modifier
                                                                    }
                                                                ),
                                                            contentAlignment = Alignment.TopCenter
                                                        ) {
                                                            when (tab) {
                                                                MainTab.DISPATCH -> DispatchScreen(
                                                                    ui = tabUi,
                                                                    vm = vm,
                                                                    isActiveTab = isActive,
                                                                    modifier = constrainedModifier
                                                                )
                                                                MainTab.LOGBOOK -> LogbookScreen(
                                                                    ui = tabUi,
                                                                    vm = vm,
                                                                    isActiveTab = isActive,
                                                                    modifier = constrainedModifier
                                                                )
                                                                MainTab.EXPLORE -> ExploreHubScreen(
                                                                    ui = tabUi,
                                                                    vm = vm,
                                                                    onExportJsonClick = {
                                                                        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC).format(Instant.now())
                                                                        exportLauncher.launch("seat31f-backup-$stamp.json")
                                                                    },
                                                                    onImportMergeClick = {
                                                                        pendingImportReplace = false
                                                                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                                                    },
                                                                    onImportReplaceClick = {
                                                                        pendingImportReplace = true
                                                                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                                                    },
                                                                    onOpenAboutClick = { showAboutModal = true },
                                                                    isActiveTab = isActive,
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

                            // Subtle top status-bar dissolve scrim as FocusTopBar collapses, keeping status icons legible
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(statusBarTopDp + 16.dp)
                                    .graphicsLayer {
                                        val offsetPx = computePinnedTopBarOffsetPx(
                                            contentScrollPx = tabScrollOffsets[latestScrollScopeKey] ?: 0f,
                                            topBarHeightPx = topBarHeightPx
                                        )
                                        alpha = if (topBarHeightPx > 0f) {
                                            (-offsetPx / topBarHeightPx).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                    }
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                palette.bgTop.copy(alpha = if (palette.isDark) 0.72f else 0.76f),
                                                palette.bgTop.copy(alpha = if (palette.isDark) 0.36f else 0.40f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )

                            FocusTopBar(
                                ui = ui,
                                onBrandTap = { if (!ui.isFlying) vm.selectTab(MainTab.DISPATCH) },
                                onBrandLogoPositioned = { topBarLogoBounds = it },
                                brandLogoAlphaProvider = {
                                    topBarLogoHandoffAlpha(
                                        isLaunchActive = showLaunchSplash,
                                        exitProgress = launchExitProgress.value,
                                        hasTargetBounds = topBarLogoBounds != null,
                                        isReducedMotion = isReducedMotion
                                    )
                                },
                                chromeAlphaProvider = {
                                    if (showLaunchSplash) mainContentExitAlpha(launchExitProgress.value, isReducedMotion) else 1f
                                },
                                brandTapEnabled = topBarInteractive,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .onSizeChanged { size ->
                                        if (size.height > 0) {
                                            topBarHeightPx = size.height.toFloat()
                                        }
                                    }
                                    .graphicsLayer {
                                        val offsetPx = computePinnedTopBarOffsetPx(
                                            contentScrollPx = tabScrollOffsets[latestScrollScopeKey] ?: 0f,
                                            topBarHeightPx = topBarHeightPx
                                        )
                                        translationY = offsetPx
                                        alpha = computeTopBarCollapseAlpha(offsetPx, topBarHeightPx)
                                    }
                            )
                        }

                        // Soft bottom dissolve scrim + Single-Row iOS 26 Liquid Glass Floating Dock
                        if (!ui.isFlying) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(106.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                palette.bgBottom.copy(alpha = if (palette.isDark) 0.72f else 0.76f),
                                                palette.bgBottom.copy(alpha = if (palette.isDark) 0.94f else 0.95f)
                                            )
                                        )
                                    )
                            )

                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .widthIn(max = DsSpacing.maxContentWidth)
                                    .navigationBarsPadding()
                                    .padding(horizontal = DsSpacing.screenGutter, vertical = DsSpacing.md)
                                    .then(
                                        if (showLaunchSplash) {
                                            Modifier.graphicsLayer {
                                                val p = launchExitProgress.value
                                                alpha = mainContentExitAlpha(p, isReducedMotion)
                                                translationY = mainContentExitTranslationY(p, launchShiftPx, isReducedMotion)
                                            }
                                        } else {
                                            Modifier
                                        }
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IosLiquidFloatingTabBar(
                                    activeTab = ui.activeTab,
                                    logCount = ui.logbook.size,
                                    lang = ui.lang,
                                    onSelectTab = { vm.selectTab(it) },
                                    modifier = Modifier.weight(1f)
                                )

                                AnimatedVisibility(
                                    visible = canBoardNow,
                                    enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.85f),
                                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.85f)
                                ) {
                                    // Decoupled iOS 26 Liquid Glass Action Orb (eliminates heavy double-stacked bottom bar!)
                                    Box(
                                        modifier = Modifier
                                            .size(58.dp)
                                            .shadow(
                                                elevation = if (palette.isDark) 8.dp else 10.dp,
                                                shape = CircleShape,
                                                ambientColor = palette.accent.copy(alpha = 0.35f),
                                                spotColor = palette.accent.copy(alpha = 0.35f)
                                            )
                                            .clip(CircleShape)
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(palette.fabStart, palette.fabMid, palette.fabEnd)
                                                )
                                            )
                                            .border(0.85.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                                            .iosPressClickable { vm.openBoardingPassSheet() }
                                            .testTag("dispatch_issue_bp_button"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ConfirmationNumber,
                                            contentDescription = Strings.t(ui.lang, "dispatch.preview.cta"),
                                            tint = palette.fabInk,
                                            modifier = Modifier.size(23.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Hoisted single TicketDetailSheet (prevents duplicate dialogs when Logbook & Explore are both kept alive)
                    val selectedTicket = ui.selectedTicketDetail
                    if (selectedTicket != null && !ui.isFlying) {
                        com.example.ui.screens.TicketDetailSheet(
                            record = selectedTicket,
                            tags = ui.account.tags,
                            lang = ui.lang,
                            db = ui.db,
                            onDismiss = { vm.dismissTicketDetail() },
                            onSave = { vm.updateFlightRecord(it) },
                            onDelete = { vm.deleteFlightRecord(selectedTicket.id) }
                        )
                    }

                    // Floating Snackbar neatly cleared above dock
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(
                                bottom = if (ui.isFlying || ui.shouldShowOnboarding) 16.dp else 86.dp,
                                start = 20.dp,
                                end = 20.dp
                            )
                    ) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = palette.sheetBg,
                            contentColor = palette.textPrimary,
                            shape = CircleShape
                        )
                    }
                }

                // Seamless edge-to-edge About overlay spanning behind status bar and gesture bar
                BackHandler(enabled = showAboutModal) {
                    showAboutModal = false
                }
                AnimatedVisibility(
                    visible = showAboutModal,
                    enter = fadeIn(tween(220)),
                    exit = fadeOut(tween(180))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                palette.bgTop.copy(
                                    alpha = when {
                                        supportsHardwareBlur && palette.isDark -> 0.46f
                                        supportsHardwareBlur -> 0.38f
                                        palette.isDark -> 0.90f
                                        else -> 0.85f
                                    }
                                )
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { showAboutModal = false }
                            )
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 84.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        DeveloperAboutCard(
                            lang = ui.lang,
                            modifier = Modifier.animateEnterExit(
                                enter = scaleIn(
                                    initialScale = 0.92f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                ),
                                exit = scaleOut(targetScale = 0.94f, animationSpec = tween(160))
                            )
                        )
                    }
                }

                // Native 60fps Mode 2 × Exit A launch overlay (unmounts completely after handoff)
                if (showLaunchSplash) {
                    Seat31FLaunchOverlay(
                        isLoadingDb = ui.isLoadingDb,
                        targetIconBoundsProvider = { if (ui.shouldShowOnboarding) null else topBarLogoBounds },
                        exitProgressAnimatable = launchExitProgress,
                        isReducedMotion = isReducedMotion,
                        onAnimationFinished = { showLaunchSplash = false }
                    )
                }
            }
        }
    }
}

@Composable
private fun FocusTopBar(
    ui: FocusFlightUiState,
    onBrandTap: () -> Unit,
    onBrandLogoPositioned: (Rect) -> Unit = {},
    brandLogoAlphaProvider: () -> Float = { 1f },
    chromeAlphaProvider: () -> Float = { 1f },
    brandTapEnabled: Boolean = true,
    modifier: Modifier = Modifier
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
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = DsSpacing.maxContentWidth)
            .statusBarsPadding()
            .padding(horizontal = DsSpacing.screenGutter, vertical = DsSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Minimalist Apple-style brand lockup (no redundant subtitle!)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    enabled = brandTapEnabled,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBrandTap
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Seat31FLogoMark(
                size = 32.dp,
                modifier = Modifier
                    .onGloballyPositioned { coords ->
                        val bounds = coords.boundsInRoot()
                        if (bounds.width > 0f && bounds.height > 0f) {
                            onBrandLogoPositioned(bounds)
                        }
                    }
                    .graphicsLayer {
                        alpha = brandLogoAlphaProvider()
                    }
            )
            Seat31FWordmark(
                fontSize = 17.sp,
                modifier = Modifier.graphicsLayer { alpha = chromeAlphaProvider() }
            )
        }

        // Dynamic-Island live flight pill when flying, else clean current station + Zulu clock
        val af = ui.activeFlight
        if (af != null) {
            val stopIata = af.groundStopAirportIata.ifBlank { af.activePlan.dest.iata }
            val dotColor = when {
                af.isHolding || af.executionState == FlightExecutionState.GROUND_STOP_DEPLANED_REST -> palette.semanticAmber
                af.executionState == FlightExecutionState.READY_FOR_BOARDING_IDLE -> palette.accent
                else -> palette.semanticGreen
            }
            val pillLabel = when (af.executionState) {
                FlightExecutionState.GROUND_STOP_DEPLANED_REST -> "${Strings.t(ui.lang, "groundStop.pill.rest")} · $stopIata"
                FlightExecutionState.READY_FOR_BOARDING_IDLE -> "${Strings.t(ui.lang, "groundStop.pill.ready")} · $stopIata"
                FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS -> stopIata
                FlightExecutionState.FLYING -> af.activePlan.flightNumber
            }
            val pillTime = when (af.executionState) {
                FlightExecutionState.READY_FOR_BOARDING_IDLE -> null
                FlightExecutionState.GROUND_STOP_ONBOARD_FOCUS,
                FlightExecutionState.GROUND_STOP_DEPLANED_REST -> AviationEngine.formatHms(af.groundStopRemainingSec)
                FlightExecutionState.FLYING -> AviationEngine.formatHms(af.telemetry.remainingSec)
            }
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(start = DsSpacing.sm)
                    .graphicsLayer { alpha = chromeAlphaProvider() }
                    .clip(CircleShape)
                    .background(palette.dockGlass)
                    .border(0.75.dp, palette.glassRimStart, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("topbar_live_flight_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = pillLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (pillTime != null) {
                    Text(
                        text = "·",
                        color = palette.textMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = pillTime,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(start = DsSpacing.sm)
                    .graphicsLayer { alpha = chromeAlphaProvider() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosBadgePill(
                    text = ui.account.currentAirport,
                    color = palette.textPrimary,
                    background = palette.tonalFill,
                    mono = true,
                    leading = { PlaneVectorIcon(tint = palette.accent, size = 12.dp, rotationDeg = 45f) }
                )
                IosBadgePill(
                    text = utcClock,
                    color = palette.textSecondary,
                    background = palette.tonalFill,
                    mono = true
                )
            }
        }
    }
}

/**
 * True iOS 26 Liquid Glass Floating Tab Bar:
 * - Translucent refractive capsule floating directly over edge-to-edge scrolling content
 * - Single shared spring-animated liquid indicator pill that glides smoothly between tabs
 * - Balanced 3-column geometry (zero awkward width jumping or opaque side borders)
 */
@Composable
internal fun IosLiquidFloatingTabBar(
    activeTab: MainTab,
    logCount: Int,
    lang: AppLang,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val density = LocalDensity.current
    var barWidthPx by remember { mutableIntStateOf(0) }

    val tabs = listOf(
        Triple(MainTab.DISPATCH, Icons.Rounded.Flight to Icons.Outlined.Flight, Strings.t(lang, "nav.dispatch")),
        Triple(MainTab.LOGBOOK, Icons.Rounded.AutoStories to Icons.Outlined.AutoStories, Strings.t(lang, "nav.logbook")),
        Triple(MainTab.EXPLORE, Icons.Rounded.Explore to Icons.Outlined.Explore, Strings.t(lang, "nav.explore"))
    )
    val selectedIdx = tabs.indexOfFirst { it.first == activeTab }.coerceAtLeast(0)
    val padPx = with(density) { 5.dp.toPx() }
    val slotWidthPx = ((barWidthPx - padPx * 2) / 3f).coerceAtLeast(0f)
    val slotWidthDp = with(density) { slotWidthPx.toDp() }
    val indicatorOffsetPx by animateFloatAsState(
        targetValue = slotWidthPx * selectedIdx,
        animationSpec = spring(
            dampingRatio = 0.76f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquidDockFlow"
    )

    Box(
        modifier = modifier
            .height(58.dp)
            .shadow(
                elevation = if (palette.isDark) 10.dp else 14.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.45f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.50f else 0.16f)
            )
            .clip(CircleShape)
            .background(palette.dockGlass)
            .border(
                width = 0.85.dp,
                brush = Brush.linearGradient(
                    listOf(palette.glassRimStart, palette.glassRimMid, palette.glassRimEnd)
                ),
                shape = CircleShape
            )
            .onSizeChanged { barWidthPx = it.width }
            .padding(5.dp)
    ) {
        // Flowing liquid lens indicator behind active tab
        if (slotWidthDp > 0.dp) {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = indicatorOffsetPx }
                    .width(slotWidthDp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(palette.dockIndicator)
                    .border(
                        width = 0.65.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                palette.glassRimStart.copy(alpha = if (palette.isDark) 0.55f else 0.90f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { (tab, icons, label) ->
                val isSelected = tab == activeTab
                val tint by animateColorAsState(
                    targetValue = if (isSelected) palette.accent else palette.textSecondary,
                    label = "dockItemTint"
                )
                val tag = when (tab) {
                    MainTab.DISPATCH -> "tab_dispatch"
                    MainTab.LOGBOOK -> "tab_logbook"
                    MainTab.EXPLORE -> "tab_explore"
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .iosPressClickable(scaleDown = 0.94f) { onSelectTab(tab) }
                        .testTag(tag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSelected) icons.first else icons.second,
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier.size(20.dp)
                        )
                        if (tab == MainTab.LOGBOOK && logCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 9.dp, y = (-3).dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                                    .padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = if (logCount > 99) "99+" else "$logCount",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontFamily = MonoFont,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = palette.accentOnFill
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = tint,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun formatUtcNow(): String =
    DateTimeFormatter.ofPattern("HH:mm'Z'").withZone(ZoneOffset.UTC).format(Instant.now())

internal fun shouldTrackTopBarScroll(
    showLaunchSplash: Boolean,
    topBarHeightPx: Float,
    consumedDeltaY: Float,
    availableDeltaY: Float
): Boolean = !showLaunchSplash && topBarHeightPx > 0f && (consumedDeltaY != 0f || availableDeltaY > 0f)

internal fun computeNextContentScrollPx(
    currentScrollPx: Float,
    consumedDeltaY: Float,
    availableDeltaY: Float
): Float {
    // Positive availableDeltaY means the scrollable container already hit the very top (overscroll),
    // so snap tracked scroll depth cleanly back to 0 so the header always reveals at top.
    if (availableDeltaY > 0f) return 0f
    return (currentScrollPx - consumedDeltaY).coerceAtLeast(0f)
}

internal fun computePinnedTopBarOffsetPx(
    contentScrollPx: Float,
    topBarHeightPx: Float
): Float {
    if (topBarHeightPx <= 0f) return 0f
    return (-contentScrollPx).coerceIn(-topBarHeightPx, 0f)
}

internal fun computeNextTopBarOffsetPx(
    currentOffsetPx: Float,
    consumedDeltaY: Float,
    topBarHeightPx: Float
): Float {
    if (topBarHeightPx <= 0f) return 0f
    return (currentOffsetPx + consumedDeltaY).coerceIn(-topBarHeightPx, 0f)
}

internal fun computeTopBarCollapseAlpha(
    offsetPx: Float,
    topBarHeightPx: Float
): Float {
    if (topBarHeightPx <= 0f) return 1f
    val collapseFraction = (-offsetPx / topBarHeightPx).coerceIn(0f, 1f)
    return (1f - collapseFraction * 1.15f).coerceIn(0f, 1f)
}

internal fun isTopBarInteractive(
    offsetPx: Float,
    topBarHeightPx: Float
): Boolean {
    if (topBarHeightPx <= 0f) return true
    return offsetPx > -topBarHeightPx * 0.85f
}
