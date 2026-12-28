package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.MainTab
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private data class LogbookHeavyAnalytics(
    val periodBars: List<PeriodBarPoint> = emptyList(),
    val todBuckets: List<TimeOfDayBucket> = emptyList(),
    val categories: List<CategoryBreakdownItem> = emptyList(),
    val scoreTiers: List<ScoreTierBucket> = emptyList(),
    val scoreTrend: List<ScoreTrendPoint> = emptyList(),
    val filteredRecords: List<FlightLogRecord> = emptyList(),
    val ready: Boolean = false
)

@Composable
fun LogbookScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    isActiveTab: Boolean = true,
    modifier: Modifier = Modifier
) {
    val lang = ui.lang
    val palette = LocalLiquidPalette.current
    val bounds = remember(ui.logbookPeriod, ui.logbookOffset, lang) {
        AnalyticsEngine.getPeriodBounds(ui.logbookPeriod, ui.logbookOffset, lang)
    }
    val periodRecords = remember(ui.logbook, bounds) {
        AnalyticsEngine.filterByPeriod(ui.logbook, bounds)
    }
    val kpis = remember(periodRecords) { AnalyticsEngine.computeKpis(periodRecords) }

    // Defer heavy Canvas charts & aggregations off frame 1 without ever flashing empty state
    var heavyReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        heavyReady = true
    }

    val heavyAnalytics by produceState(
        initialValue = LogbookHeavyAnalytics(filteredRecords = periodRecords, ready = false),
        key1 = heavyReady,
        key2 = periodRecords,
        key3 = Triple(bounds, lang, ui.logbookSearch to ui.account.tags)
    ) {
        if (!heavyReady) return@produceState
        val computed = withContext(Dispatchers.Default) {
            val bars = AnalyticsEngine.buildPeriodSeries(periodRecords, bounds, lang)
            val tod = AnalyticsEngine.buildTimeOfDayBuckets(periodRecords, lang)
            val cats = AnalyticsEngine.buildCategoryBreakdown(periodRecords, lang, ui.account.tags)
            val (tiers, trend) = AnalyticsEngine.buildScoreAnalysis(periodRecords, lang)
            val q = ui.logbookSearch.trim().lowercase()
            val filtered = if (q.isEmpty()) periodRecords
            else periodRecords.filter { r ->
                r.originIata.lowercase().contains(q) ||
                    r.destIata.lowercase().contains(q) ||
                    r.originCity.lowercase().contains(q) ||
                    r.destCity.lowercase().contains(q) ||
                    r.flightNumber.lowercase().contains(q) ||
                    r.airlineName.lowercase().contains(q) ||
                    r.airlineZh.lowercase().contains(q) ||
                    r.aircraftName.lowercase().contains(q) ||
                    r.tagLabel.lowercase().contains(q) ||
                    r.focusGoal.lowercase().contains(q)
            }
            LogbookHeavyAnalytics(
                periodBars = bars,
                todBuckets = tod,
                categories = cats,
                scoreTiers = tiers,
                scoreTrend = trend,
                filteredRecords = filtered,
                ready = true
            )
        }
        value = computed
    }

    val periodBars = heavyAnalytics.periodBars
    val todBuckets = heavyAnalytics.todBuckets
    val categories = heavyAnalytics.categories
    val scoreTiers = heavyAnalytics.scoreTiers
    val scoreTrend = heavyAnalytics.scoreTrend
    val filteredRecords = heavyAnalytics.filteredRecords
    val showEmptyState = ui.logbook.isEmpty() || (heavyReady && heavyAnalytics.ready && periodRecords.isEmpty())
    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = LocalFocusTopBarHeight.current + 4.dp,
            bottom = 104.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "logbook_header") {
        // Header + Period Segmented Control
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.t(lang, "logbook.title"), style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                val rank = remember(ui.logbook) {
                    val totalHrs = ui.logbook.sumOf { it.blockDurationMin } / 60.0
                    AnalyticsEngine.computePilotRank(totalHrs)
                }
                IosBadgePill(
                    text = "LV.${rank.level} · ${rank.title(lang)}",
                    color = palette.accent,
                    mono = true
                )
            }

            IosSegmentedControl(
                options = listOf(
                    AnalyticsPeriod.WEEK to Strings.t(lang, "logbook.period.week"),
                    AnalyticsPeriod.MONTH to Strings.t(lang, "logbook.period.month"),
                    AnalyticsPeriod.YEAR to Strings.t(lang, "logbook.period.year"),
                    AnalyticsPeriod.ALL to Strings.t(lang, "logbook.period.all")
                ),
                selected = ui.logbookPeriod,
                onSelect = { vm.setLogbookPeriod(it) },
                modifier = Modifier.testTag("logbook_period_segmented")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { vm.stepLogbookOffset(-1) },
                    enabled = ui.logbookPeriod != AnalyticsPeriod.ALL
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Previous period",
                        tint = if (ui.logbookPeriod != AnalyticsPeriod.ALL) palette.textPrimary else palette.textMuted
                    )
                }
                Text(
                    text = bounds.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFont),
                    color = palette.textPrimary
                )
                IconButton(
                    onClick = { vm.stepLogbookOffset(1) },
                    enabled = ui.logbookPeriod != AnalyticsPeriod.ALL && ui.logbookOffset < 0
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Next period",
                        tint = if (ui.logbookPeriod != AnalyticsPeriod.ALL && ui.logbookOffset < 0) palette.textPrimary else palette.textMuted
                    )
                }
            }
        }
        }

        item(key = "logbook_hero") {
            ProvitHeroSummaryCard(kpis = kpis, categories = categories, lang = lang)
        }

        item(key = "logbook_kpis") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosGlassCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(15.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(Strings.t(lang, "logbook.kpi.airports"), style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${kpis.uniqueAirports} / ${kpis.uniqueCountries}",
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont),
                        color = palette.textPrimary
                    )
                    Text(
                        text = Strings.t(lang, "logbook.kpi.airlines", mapOf("count" to kpis.uniqueAirlines)),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
                IosGlassCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(15.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(Strings.t(lang, "logbook.kpi.dist"), style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
                    ) {
                        Text(
                            text = "%,d".format(Locale.US, kpis.distanceKm),
                            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont),
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "km",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = palette.textSecondary,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    Text(
                        text = "${"%,d".format(Locale.US, kpis.distanceNm)} nm",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textSecondary
                    )
                }
            }
        }

        item(key = "logbook_score_card") {
            ProvitFocusScoreCard(
                avgScore = kpis.avgFocusScore,
                flightsCount = kpis.flights,
                lang = lang
            )
        }

        if (showEmptyState) {
            item(key = "logbook_empty") {
                IosGlassCard(contentPadding = PaddingValues(22.dp)) {
                    Text(Strings.t(lang, "logbook.empty.title"), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(Strings.t(lang, "logbook.empty.sub"), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    Spacer(Modifier.height(14.dp))
                    IosPrimaryButton(
                        text = Strings.t(lang, "logbook.empty.cta"),
                        onClick = { vm.selectTab(MainTab.DISPATCH) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else if (heavyReady && heavyAnalytics.ready) {
            item(key = "logbook_rhythm") {
                IosGlassCard {
                    Text(Strings.t(lang, "logbook.chart.rhythmTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    PeriodBarChart(points = periodBars, emptyLabel = Strings.t(lang, "logbook.chart.noData"))
                    Spacer(Modifier.height(14.dp))
                    IosInsetDivider(0.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(Strings.t(lang, "logbook.chart.tod"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    TimeOfDayBars(buckets = todBuckets)
                }
            }

            item(key = "logbook_categories") {
                IosGlassCard {
                    Text(Strings.t(lang, "logbook.chart.catTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Spacer(Modifier.height(12.dp))
                    CategoryDonutChart(
                        items = categories,
                        centerTitle = Strings.t(lang, "logbook.chart.totalFocus"),
                        centerValue = AviationEngine.formatDurationCompact(kpis.totalMinutes),
                        emptyLabel = Strings.t(lang, "logbook.chart.noData")
                    )
                }
            }

            item(key = "logbook_score_trend") {
                IosGlassCard {
                    Text(Strings.t(lang, "logbook.chart.scoreTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Spacer(Modifier.height(12.dp))
                    FocusScoreTrendChart(
                        tiers = scoreTiers,
                        trend = scoreTrend,
                        emptyLabel = Strings.t(lang, "logbook.kpi.scoreNone")
                    )
                }
            }

            if (ui.db != null) {
                item(key = "logbook_map") {
                    IosGlassCard {
                        Text(Strings.t(lang, "logbook.map.title"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Spacer(Modifier.height(10.dp))
                        RadarMapCanvas(
                            worldPolygons = ui.db.worldPolygons,
                            logbookRoutes = periodRecords,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(206.dp)
                        )
                    }
                }
            }

            item(key = "logbook_search_header") {
                IosGlassCard {
                    Text(Strings.t(lang, "logbook.list.title"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = ui.logbookSearch,
                        onValueChange = { vm.setLogbookSearch(it) },
                        placeholder = { Text(Strings.t(lang, "logbook.list.search"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    if (filteredRecords.isEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = Strings.t(lang, "logbook.list.noMatch"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
            }

            itemsIndexed(filteredRecords, key = { _, rec -> rec.id }) { _, rec ->
                IosGlassCard(
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    FlightRecordRow(
                        record = rec,
                        db = ui.db,
                        lang = lang,
                        onClick = { vm.openTicketDetail(rec) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProvitHeroSummaryCard(
    kpis: LogbookKpis,
    categories: List<CategoryBreakdownItem>,
    lang: AppLang
) {
    val palette = LocalLiquidPalette.current
    val ringColors = listOf(palette.accent, palette.accentSecondary, palette.sliderLow, palette.semanticAmber)

    IosGlassCard(
        elevated = true,
        cornerRadius = 26.dp,
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = Strings.t(lang, "logbook.chart.totalFocus"),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val heroNum = if (kpis.totalMinutes >= 60) "%.1f".format(kpis.totalHours) else "${kpis.totalMinutes}"
                    val heroUnit = if (kpis.totalMinutes >= 60) {
                        if (lang == AppLang.EN) "hrs" else "小時"
                    } else {
                        if (lang == AppLang.EN) "min" else "分鐘"
                    }
                    Text(
                        text = heroNum,
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 42.sp),
                        color = palette.textPrimary
                    )
                    Text(
                        text = heroUnit,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                val trackedSub = if (kpis.totalWallSec > 0) " · ${AviationEngine.formatHms(kpis.totalWallSec)}" else ""
                Text(
                    text = "${kpis.flights} ${Strings.t(lang, "logbook.kpi.flights")}$trackedSub",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                    color = palette.textMuted
                )
            }

            Box(
                modifier = Modifier.size(72.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 6.5.dp.toPx()
                    val inset = strokeW / 2f
                    val arcSize = Size(size.width - strokeW, size.height - strokeW)
                    drawArc(
                        color = palette.tonalFill,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW)
                    )
                    if (categories.isNotEmpty()) {
                        var startAngle = -90f
                        val gap = if (categories.size > 1) 10f else 0f
                        val totalShare = categories.take(4).sumOf { it.share }.coerceAtLeast(1e-4)
                        categories.take(4).forEachIndexed { i, cat ->
                            val raw = ((cat.share / totalShare) * 360.0).toFloat()
                            drawArc(
                                color = ringColors[i % ringColors.size],
                                startAngle = startAngle,
                                sweepAngle = (raw - gap).coerceAtLeast(4f),
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            startAngle += raw
                        }
                    } else {
                        listOf(palette.sliderLow, palette.accent, palette.accentSecondary).forEachIndexed { i, col ->
                            drawArc(
                                color = col.copy(alpha = 0.55f),
                                startAngle = -90f + i * 120f,
                                sweepAngle = 96f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                    }
                }
                Text(
                    text = "${kpis.flights}",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
            }
        }
    }
}

@Composable
private fun ProvitFocusScoreCard(
    avgScore: Int?,
    flightsCount: Int,
    lang: AppLang
) {
    val palette = LocalLiquidPalette.current
    val ink = palette.heroCardInk
    val scoreVal = avgScore ?: 0
    val filledSegments = if (avgScore == null) 0 else ((scoreVal / 20.0).roundToInt()).coerceIn(1, 5)
    val tierTitle = if (avgScore != null) {
        AnalyticsEngine.scoreTierLabel(avgScore, lang).uppercase()
    } else {
        Strings.t(lang, "logbook.kpi.scoreNone")
    }

    val cardShape = RoundedCornerShape(26.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(palette.heroCardStart, palette.heroCardMid, palette.heroCardEnd),
                    start = Offset(0f, 0f),
                    end = Offset(900f, 450f)
                )
            )
            .then(
                if (palette.heroCardBorder != Color.Transparent) {
                    Modifier.border(0.85.dp, palette.heroCardBorder, cardShape)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = Strings.t(lang, "logbook.kpi.score").uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold),
                    color = ink.copy(alpha = 0.72f)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.heroCardBadgeBg)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (avgScore != null) "$avgScore / 100" else "-- / 100",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                        color = palette.heroCardBadgeInk
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = tierTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = ink
                )
                if (flightsCount > 0) {
                    Text(
                        text = "$flightsCount ${Strings.t(lang, "logbook.kpi.flights")}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = ink.copy(alpha = 0.65f),
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }

            val barPeakColor = if (palette.isDark && palette.heroCardBorder != Color.Transparent) palette.accent else ink
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (seg in 1..5) {
                    val isLit = seg <= filledSegments
                    val isPeak = seg == filledSegments && filledSegments > 0
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isPeak -> barPeakColor
                                    isLit -> barPeakColor.copy(alpha = 0.48f)
                                    else -> ink.copy(alpha = 0.16f)
                                }
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun FlightRecordRow(
    record: FlightLogRecord,
    db: AviationDatabase?,
    lang: AppLang,
    onClick: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val opMode = remember(record.operationMode, record.airlineIata) {
        val parsed = OperationMode.fromId(record.operationMode)
        if (parsed == OperationMode.COMMERCIAL && record.airlineIata.equals(AviationEngine.PRIVATE_CHARTER_IATA, ignoreCase = true)) {
            OperationMode.CHARTER_PRIVATE
        } else if (parsed == OperationMode.COMMERCIAL && record.airlineIata.equals(AviationEngine.AIR_FORCE_IATA, ignoreCase = true)) {
            OperationMode.AIR_FORCE
        } else {
            parsed
        }
    }
    val modeLabelKey = when (opMode) {
        OperationMode.COMMERCIAL -> "logbook.mode.commercial"
        OperationMode.CHARTER_PRIVATE -> "logbook.mode.private"
        OperationMode.AIR_FORCE -> "logbook.mode.airForce"
    }
    val modeTint = when (opMode) {
        OperationMode.COMMERCIAL -> palette.textSecondary
        OperationMode.CHARTER_PRIVATE -> palette.accent
        OperationMode.AIR_FORCE -> palette.semanticAmber
    }
    val dateLabel = remember(record.completedAtIso) {
        runCatching {
            Instant.ofEpochMilli(AnalyticsEngine.parseEpochMs(record.completedAtIso))
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"))
        }.getOrDefault(record.completedAtIso.take(10))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .iosPressClickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AirlineLogoBadge(record.airlineIata, record.airlineColor, db, size = 36.dp)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${record.originIata} → ${record.destIata}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = record.flightNumber,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(palette.tonalFill)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("logbook_mode_badge_${record.id}")
                ) {
                    Text(
                        text = Strings.t(lang, modeLabelKey),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = modeTint,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                FocusTagIcon(tagId = record.tagId, iconKey = record.tagIcon, tint = palette.textSecondary, size = 13.dp)
                Text(
                    text = "${Strings.tagDisplayName(lang, record.tagId, record.tagLabel)} · ${AviationEngine.formatDurationCompact(record.blockDurationMin)} · ${record.distanceKm} km",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (record.focusGoal.isNotBlank()) {
                Text(
                    text = record.focusGoal,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
            ) {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = palette.textMuted,
                    maxLines = 1,
                    softWrap = false
                )
                if (record.status == "diverted") {
                    IosBadgePill(
                        text = Strings.t(lang, "logbook.diverted"),
                        color = palette.semanticAmber
                    )
                }
            }
        }
        val sc = record.focusScore
        IosBadgePill(
            text = sc?.toString() ?: "--",
            color = if (sc != null) palette.textPrimary else palette.textMuted,
            background = palette.tonalFill,
            mono = true
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketDetailSheet(
    record: FlightLogRecord,
    tags: List<FocusTag>,
    lang: AppLang,
    db: AviationDatabase?,
    onDismiss: () -> Unit,
    onSave: (FlightLogRecord) -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    var score by remember(record.id) { mutableIntStateOf(record.focusScore ?: 85) }
    var selectedTagId by remember(record.id) { mutableStateOf(record.tagId) }
    var goal by remember(record.id) { mutableStateOf(record.focusGoal) }
    var confirmDelete by remember { mutableStateOf(false) }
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosSheetGrabber()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AirlineLogoBadge(record.airlineIata, record.airlineColor, db, size = 36.dp)
                        Column {
                            Text(Strings.t(lang, "td.kicker"), style = MaterialTheme.typography.labelSmall, color = palette.accent)
                            Text(
                                "${record.originIata} → ${record.destIata} · ${record.flightNumber}",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                                color = palette.textPrimary
                            )
                        }
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = Strings.t(lang, "td.delete"), tint = palette.semanticRed)
                    }
                }

                // 4 Metadata Tiles (restored from Web Ticket Detail!)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailMetaTile(Strings.t(lang, "arrival.mDur"), AviationEngine.formatDurationCompact(record.blockDurationMin), Modifier.weight(1f))
                    DetailMetaTile(Strings.t(lang, "arrival.mDist"), "${record.distanceKm} km", Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailMetaTile(Strings.t(lang, "arrival.mAc"), "${record.aircraftCode} · ${record.seat}", Modifier.weight(1f))
                    DetailMetaTile(Strings.t(lang, "arrival.mMode"), AviationEngine.formatHms(record.actualWallSec), Modifier.weight(1f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(Strings.t(lang, "td.scoreLabel"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    IosBadgePill(
                        text = "$score · ${AnalyticsEngine.scoreTierLabel(score, lang)}",
                        color = palette.accent,
                        mono = true
                    )
                }
                LiquidGlassFatSlider(
                    value = score.toFloat(),
                    valueRange = 0f..100f,
                    stepSize = 1f,
                    onValueChange = { score = it.roundToInt() },
                    leadingLabel = "0",
                    trailingLabel = "$score / 100",
                    tickCount = 5
                )

                Text(Strings.t(lang, "td.tagLabel"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tags.forEach { t ->
                        val isSel = t.id == selectedTagId
                        LiquidTonalSurface(
                            selected = isSel,
                            cornerRadius = 999.dp,
                            contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                            onClick = { selectedTagId = t.id }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FocusTagIcon(
                                    tagId = t.id,
                                    iconKey = t.icon,
                                    tint = if (isSel) palette.accent else palette.textSecondary,
                                    size = 14.dp
                                )
                                Text(
                                    Strings.tagDisplayName(lang, t.id, t.name),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) palette.textPrimary else palette.textSecondary
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it.take(180) },
                    label = { Text(Strings.t(lang, "td.goalLabel")) },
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

                IosPrimaryButton(
                    text = Strings.t(lang, "td.save"),
                    onClick = {
                        val chosenTag = tags.firstOrNull { it.id == selectedTagId }
                        onSave(
                            record.copy(
                                focusScore = score,
                                focusGoal = goal,
                                tagId = chosenTag?.id ?: record.tagId,
                                tagLabel = chosenTag?.name ?: record.tagLabel,
                                tagColor = chosenTag?.color ?: record.tagColor,
                                tagIcon = chosenTag?.icon ?: record.tagIcon
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (confirmDelete) {
        DsConfirmDialog(
            title = Strings.t(lang, "td.delete"),
            message = Strings.t(lang, "td.deleteConfirm"),
            confirmText = Strings.t(lang, "td.delete"),
            dismissText = Strings.t(lang, "common.cancel"),
            isDestructive = true,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
private fun DetailMetaTile(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    LiquidTonalSurface(
        cornerRadius = DsRadius.sm,
        contentPadding = PaddingValues(DsSpacing.md),
        modifier = modifier
    ) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = palette.textMuted)
            Spacer(Modifier.height(DsSpacing.xs))
            Text(value, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
        }
    }
}
