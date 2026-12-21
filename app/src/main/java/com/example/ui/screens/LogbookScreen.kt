package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun LogbookScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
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
    val periodBars = remember(periodRecords, bounds, lang) {
        AnalyticsEngine.buildPeriodSeries(periodRecords, bounds, lang)
    }
    val todBuckets = remember(periodRecords, lang) {
        AnalyticsEngine.buildTimeOfDayBuckets(periodRecords, lang)
    }
    val categories = remember(periodRecords, lang) {
        AnalyticsEngine.buildCategoryBreakdown(periodRecords, lang)
    }
    val (scoreTiers, scoreTrend) = remember(periodRecords, lang) {
        AnalyticsEngine.buildScoreAnalysis(periodRecords, lang)
    }

    val filteredRecords = remember(periodRecords, ui.logbookSearch) {
        val q = ui.logbookSearch.trim().lowercase()
        if (q.isEmpty()) periodRecords
        else periodRecords.filter { r ->
            r.originIata.lowercase().contains(q) ||
                r.destIata.lowercase().contains(q) ||
                r.originCity.lowercase().contains(q) ||
                r.destCity.lowercase().contains(q) ||
                r.flightNumber.lowercase().contains(q) ||
                r.airlineName.lowercase().contains(q) ||
                r.tagLabel.lowercase().contains(q) ||
                r.focusGoal.lowercase().contains(q)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Period Segmented Control
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(Strings.t(lang, "logbook.kicker"), style = MaterialTheme.typography.labelSmall, color = palette.accent)
                    Text(Strings.t(lang, "logbook.title"), style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                }
                val rank = remember(ui.logbook) {
                    val totalHrs = ui.logbook.sumOf { it.blockDurationMin } / 60.0
                    AnalyticsEngine.computePilotRank(totalHrs)
                }
                IosBadgePill(
                    text = rank.title(lang),
                    color = palette.textPrimary,
                    background = Color.White.copy(alpha = 0.12f)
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

            // Period Date Navigation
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

        // Provit-Style Hero Summary Glass Card (Large Tabular Focus Metric + Multi-Segment Ring + 3 Inline Progress Bars)
        ProvitHeroSummaryCard(
            kpis = kpis,
            categories = categories,
            lang = lang
        )

        // Provit-Style Luminous Warm Gradient Focus Score Card (5-Segment Meter + High-Contrast Dark Ink)
        ProvitFocusScoreCard(
            avgScore = kpis.avgFocusScore,
            flightsCount = kpis.flights,
            lang = lang
        )

        if (periodRecords.isEmpty()) {
            IosGlassCard(contentPadding = PaddingValues(22.dp)) {
                Text(Strings.t(lang, "logbook.empty.title"), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                Spacer(Modifier.height(6.dp))
                Text(Strings.t(lang, "logbook.empty.sub"), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                Spacer(Modifier.height(14.dp))
                IosPrimaryButton(
                    text = Strings.t(lang, "logbook.empty.cta"),
                    onClick = { vm.selectTab(MainTab.DISPATCH) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            // Focus Rhythm + Time of Day
            IosGlassCard {
                Text(Strings.t(lang, "logbook.chart.rhythmTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                Spacer(Modifier.height(12.dp))
                PeriodBarChart(points = periodBars, emptyLabel = Strings.t(lang, "logbook.chart.noData"))
                Spacer(Modifier.height(14.dp))
                IosInsetDivider(0.dp)
                Spacer(Modifier.height(12.dp))
                Text(Strings.t(lang, "logbook.chart.tod"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                Spacer(Modifier.height(8.dp))
                TimeOfDayBars(buckets = todBuckets)
            }

            // Category Donut Chart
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

            // 0-100 Focus Score Trend & Tiers
            IosGlassCard {
                Text(Strings.t(lang, "logbook.chart.scoreTitle"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                Spacer(Modifier.height(12.dp))
                FocusScoreTrendChart(
                    tiers = scoreTiers,
                    trend = scoreTrend,
                    emptyLabel = Strings.t(lang, "logbook.kpi.scoreNone")
                )
            }

            // Route Network Map
            if (ui.db != null) {
                IosGlassCard {
                    Text(Strings.t(lang, "logbook.map.title"), style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    RadarMapCanvas(
                        worldPolygons = ui.db.worldPolygons,
                        logbookRoutes = periodRecords,
                        accentColor = palette.accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                    )
                }
            }

            // Searchable Flight Records List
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
                        unfocusedBorderColor = palette.glassBorder,
                        focusedContainerColor = palette.glassInput,
                        unfocusedContainerColor = palette.glassInput,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                filteredRecords.forEachIndexed { idx, rec ->
                    FlightRecordRow(
                        record = rec,
                        db = ui.db,
                        lang = lang,
                        onClick = { vm.openTicketDetail(rec) }
                    )
                    if (idx < filteredRecords.lastIndex) IosInsetDivider(50.dp)
                }
            }
        }
    }

    // Boarding Stub Detail Sheet (Edit 0-100 Score, Tag, Goal or Delete)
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
private fun ProvitHeroSummaryCard(
    kpis: LogbookKpis,
    categories: List<CategoryBreakdownItem>,
    lang: AppLang
) {
    val palette = LocalLiquidPalette.current
    IosGlassCard(
        elevated = true,
        cornerRadius = 28.dp,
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
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val heroNum = if (kpis.totalMinutes >= 60) {
                        "%.1f".format(kpis.totalHours)
                    } else {
                        "${kpis.totalMinutes}"
                    }
                    val heroUnit = if (kpis.totalMinutes >= 60) {
                        if (lang == AppLang.EN) "hrs" else "小時"
                    } else {
                        if (lang == AppLang.EN) "min" else "分鐘"
                    }
                    Text(
                        text = heroNum,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 40.sp,
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.textPrimary
                    )
                    Text(
                        text = heroUnit,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(bottom = 7.dp)
                    )
                }
                Text(
                    text = "${kpis.flights} ${Strings.t(lang, "logbook.kpi.flights")} · ${kpis.distanceNm} nm",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont),
                    color = palette.textMuted
                )
            }

            // Provit-inspired soft multi-segment circular gauge with frosted center orb
            Box(
                modifier = Modifier.size(76.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 7.dp.toPx()
                    val inset = strokeW / 2f
                    val arcSize = Size(size.width - strokeW, size.height - strokeW)
                    drawArc(
                        color = Color.White.copy(alpha = 0.10f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW)
                    )
                    if (categories.isNotEmpty()) {
                        var startAngle = -90f
                        val gap = if (categories.size > 1) 12f else 0f
                        categories.take(4).forEach { cat ->
                            val sweep = (cat.share * 360.0).toFloat().coerceAtLeast(10f)
                            drawArc(
                                color = parseHexColor(cat.color, palette.accent),
                                startAngle = startAngle,
                                sweepAngle = (sweep - gap).coerceAtLeast(4f),
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            startAngle += sweep
                        }
                    } else {
                        val ringColors = listOf(palette.sliderLow, palette.sliderMid, palette.sliderHigh)
                        ringColors.forEachIndexed { i, col ->
                            drawArc(
                                color = col.copy(alpha = 0.55f),
                                startAngle = -90f + i * 120f,
                                sweepAngle = 98f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${kpis.flights}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.textPrimary
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 3-column Provit-style horizontal mini metric bars
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ProvitMiniMetricBar(
                label = Strings.t(lang, "logbook.kpi.flights"),
                value = "${kpis.flights}",
                progress = (kpis.flights / 12f).coerceIn(0.08f, 1f),
                barColor = palette.sliderLow,
                modifier = Modifier.weight(1f)
            )
            ProvitMiniMetricBar(
                label = Strings.t(lang, "logbook.kpi.dist"),
                value = "${kpis.distanceKm} km",
                progress = (kpis.distanceKm / 10000f).coerceIn(0.08f, 1f),
                barColor = palette.sliderMid,
                modifier = Modifier.weight(1f)
            )
            ProvitMiniMetricBar(
                label = Strings.t(lang, "logbook.kpi.airports"),
                value = "${kpis.uniqueAirports}/${kpis.uniqueCountries}",
                progress = (kpis.uniqueAirports / 10f).coerceIn(0.08f, 1f),
                barColor = palette.sliderHigh,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ProvitMiniMetricBar(
    label: String,
    value: String,
    progress: Float,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = MonoFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            ),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
        if (lang == AppLang.EN) "READY TO FLY" else "尚無評分"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(palette.heroCardStart, palette.heroCardMid, palette.heroCardEnd),
                    start = Offset(0f, 0f),
                    end = Offset(900f, 450f)
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.22f))
                ),
                shape = RoundedCornerShape(28.dp)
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
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = ink.copy(alpha = 0.72f)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(ink)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (avgScore != null) "$avgScore / 100" else "-- / 100",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFont,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color(0xFFFAF8F4)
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
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = MonoFont,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    ),
                    color = ink
                )
                if (flightsCount > 0) {
                    Text(
                        text = "$flightsCount ${Strings.t(lang, "logbook.kpi.flights")}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = ink.copy(alpha = 0.66f),
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }

            // 5-segment Provit horizontal pill meter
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
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isPeak -> ink
                                    isLit -> ink.copy(alpha = 0.48f)
                                    else -> ink.copy(alpha = 0.16f)
                                }
                            )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (lang == AppLang.EN) "Distracted" else "分心",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = ink.copy(alpha = 0.58f)
                )
                Text(
                    text = if (lang == AppLang.EN) "Deep Flow" else "極度專注",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = ink.copy(alpha = 0.58f)
                )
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
        AirlineLogoBadge(record.airlineIata, record.airlineColor, db, size = 38.dp)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${record.originIata} → ${record.destIata}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                Text(
                    text = record.flightNumber,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.textSecondary
                )
                if (record.status == "diverted") {
                    IosBadgePill(Strings.t(lang, "logbook.diverted"), color = palette.semanticAmber)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                FocusTagIcon(
                    tagId = record.tagId,
                    iconKey = record.tagIcon,
                    tint = palette.textSecondary,
                    size = 13.dp
                )
                Text(
                    text = "${Strings.tagDisplayName(lang, record.tagId, record.tagLabel)} · ${AviationEngine.formatDurationCompact(record.blockDurationMin)} · ${record.distanceKm} km",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = palette.textMuted
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            val sc = record.focusScore
            IosBadgePill(
                text = sc?.toString() ?: "--",
                color = if (sc != null) palette.textPrimary else palette.textMuted,
                background = if (sc != null) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.06f),
                mono = true
            )
        }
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
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont),
                            color = palette.textPrimary
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = Strings.t(lang, "td.delete"), tint = palette.semanticRed)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Strings.t(lang, "td.scoreLabel"), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                IosBadgePill(
                    text = "$score · ${AnalyticsEngine.scoreTierLabel(score, lang)}",
                    color = palette.textPrimary,
                    background = palette.accentSoft,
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
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(if (isSel) palette.accentSoft else Color.White.copy(alpha = 0.06f))
                            .border(0.85.dp, if (isSel) palette.accent else palette.glassBorder, CircleShape)
                            .iosPressClickable { selectedTagId = t.id }
                            .padding(horizontal = 13.dp, vertical = 8.dp),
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

            OutlinedTextField(
                value = goal,
                onValueChange = { goal = it.take(180) },
                label = { Text(Strings.t(lang, "td.goalLabel")) },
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            )
        }
    }
}
