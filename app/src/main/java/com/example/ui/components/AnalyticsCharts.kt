package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.FocusTagIcon
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import com.example.ui.theme.parseHexColor
import kotlin.math.max

/**
 * Interactive center-aligned bar chart with tap-to-inspect tooltip and dp-scaled crisp geometry.
 */
@Composable
fun PeriodBarChart(
    points: List<PeriodBarPoint>,
    emptyLabel: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val maxVal = points.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
    var selectedIdx by remember(points) { mutableStateOf<Int?>(null) }

    if (points.all { it.minutes == 0 }) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(116.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Optional tap inspection readout
        val sel = selectedIdx?.let { points.getOrNull(it) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = sel?.let { "${it.label} · ${AviationEngine.formatDurationCompact(it.minutes)} (${it.flights})" }
                    ?: AviationEngine.formatDurationCompact(maxVal),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.5.sp),
                color = if (sel != null) palette.accent else palette.textMuted
            )
            Text(
                text = AviationEngine.formatDurationCompact(points.sumOf { it.minutes }),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.SemiBold),
                color = palette.textSecondary
            )
        }
        Spacer(Modifier.height(4.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        val slotW = size.width.toFloat() / points.size.coerceAtLeast(1)
                        val idx = (offset.x / slotW).toInt().coerceIn(0, points.lastIndex)
                        selectedIdx = if (selectedIdx == idx) null else idx
                    }
                }
        ) {
            val count = points.size.coerceAtLeast(1)
            val dp1 = 1.dp.toPx()
            val slotW = size.width / count
            val barW = (slotW * 0.56f).coerceIn(dp1 * 6f, dp1 * 28f)
            val maxH = size.height - dp1 * 8f

            // Subtle midline & baseline
            drawLine(
                color = palette.divider,
                start = Offset(0f, size.height * 0.5f),
                end = Offset(size.width, size.height * 0.5f),
                strokeWidth = dp1 * 0.7f
            )
            drawLine(
                color = palette.divider,
                start = Offset(0f, size.height - dp1),
                end = Offset(size.width, size.height - dp1),
                strokeWidth = dp1 * 0.8f
            )

            points.forEachIndexed { idx, pt ->
                val ratio = (pt.minutes.toFloat() / maxVal).coerceIn(0f, 1f)
                val barH = if (pt.minutes > 0) max(dp1 * 6f, maxH * ratio) else dp1 * 3f
                val cx = slotW * (idx + 0.5f)
                val x = cx - barW / 2f
                val y = size.height - dp1 - barH
                val cr = (barW / 2f).coerceAtMost(dp1 * 8f)
                val isHighlighted = selectedIdx == null || selectedIdx == idx
                val alphaScale = if (isHighlighted) 1f else 0.35f

                drawRoundRect(
                    brush = if (pt.minutes > 0) {
                        Brush.verticalGradient(
                            listOf(
                                palette.accent.copy(alpha = 0.96f * alphaScale),
                                palette.sliderLow.copy(alpha = 0.72f * alphaScale)
                            )
                        )
                    } else {
                        Brush.verticalGradient(listOf(palette.tonalFill, palette.tonalFill))
                    },
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(cr, cr)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        // Strictly centered labels matching each bar slot
        Row(modifier = Modifier.fillMaxWidth()) {
            points.forEachIndexed { idx, pt ->
                Text(
                    text = pt.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                    color = if (selectedIdx == idx) palette.accent else palette.textMuted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun TimeOfDayBars(
    buckets: List<TimeOfDayBucket>,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val peakMinutes = buckets.maxOfOrNull { it.minutes } ?: 0
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        buckets.forEach { b ->
            val isPeak = b.minutes > 0 && b.minutes == peakMinutes
            val animShare by animateFloatAsState(
                targetValue = b.share.toFloat().coerceIn(0f, 1f),
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "todShare"
            )
            val pct = (b.share * 100).toInt()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = b.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPeak) palette.textPrimary else palette.textSecondary
                    )
                    Text(
                        text = "${b.minutes}m · $pct%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = if (isPeak) palette.accent else palette.textSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(palette.tonalFill)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animShare)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                if (isPeak) Brush.horizontalGradient(listOf(palette.accent, palette.accentSecondary))
                                else Brush.horizontalGradient(listOf(palette.sliderLow, palette.sliderMid))
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun CategoryDonutChart(
    items: List<CategoryBreakdownItem>,
    centerTitle: String,
    centerValue: String,
    emptyLabel: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    if (items.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(130.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        return
    }

    val ringColors = listOf(
        palette.accent,
        palette.accentSecondary,
        palette.sliderLow,
        palette.semanticAmber,
        palette.semanticGreen
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier.size(118.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 12.dp.toPx()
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
                var startAngle = -90f
                val gap = if (items.size > 1) 8f else 0f
                val totalShare = items.sumOf { it.share }.coerceAtLeast(1e-4)
                items.forEachIndexed { idx, item ->
                    val rawSweep = ((item.share / totalShare) * 360.0).toFloat()
                    val sweep = (rawSweep - gap).coerceAtLeast(3f)
                    val col = ringColors[idx % ringColors.size]
                    drawArc(
                        color = col,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    startAngle += rawSweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = centerValue,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                Text(
                    text = centerTitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = palette.textMuted
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items.forEachIndexed { idx, item ->
                val color = ringColors[idx % ringColors.size]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        FocusTagIcon(
                            tagId = item.tagId,
                            iconKey = item.icon,
                            tint = color,
                            size = 15.dp
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.textPrimary
                        )
                    }
                    val avgPart = item.avgScore?.let { " · $it" } ?: ""
                    Text(
                        text = "${item.minutes}m (${(item.share * 100).toInt()}%)$avgPart",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

/**
 * Smooth cubic Bezier spline focus score trend chart with Y-axis & X-axis labels.
 */
@Composable
fun FocusScoreTrendChart(
    tiers: List<ScoreTierBucket>,
    trend: List<ScoreTrendPoint>,
    emptyLabel: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    if (trend.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(104.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        return
    }

    val tierPaletteColors = listOf(
        palette.semanticGreen,
        palette.accentSecondary,
        palette.semanticAmber,
        palette.semanticRed
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Y-axis reference labels
            Column(
                modifier = Modifier
                    .width(26.dp)
                    .height(96.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("100", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.sp), color = palette.textMuted)
                Text("75", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.sp), color = palette.textMuted)
                Text("50", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.sp), color = palette.textMuted)
            }
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(96.dp)
            ) {
                val dp1 = 1.dp.toPx()
                val padV = dp1 * 8f
                val h = size.height - padV * 2f
                val w = size.width
                listOf(0.5f, 0.75f, 1.0f).forEach { lvl ->
                    val y = padV + h * (1f - lvl)
                    drawLine(
                        color = palette.divider,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = dp1 * 0.7f
                    )
                }
                val pts = trend.mapIndexed { idx, p ->
                    val x = if (trend.size == 1) w / 2f else (idx.toFloat() / (trend.size - 1)) * (w - dp1 * 12f) + dp1 * 6f
                    val y = padV + h * (1f - p.score / 100f)
                    Offset(x, y)
                }
                if (pts.size >= 2) {
                    val spline = Path().apply {
                        moveTo(pts.first().x, pts.first().y)
                        for (i in 0 until pts.lastIndex) {
                            val p0 = pts[i]
                            val p1 = pts[i + 1]
                            val midX = (p0.x + p1.x) / 2f
                            cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                        }
                    }
                    val fillPath = Path().apply {
                        addPath(spline)
                        lineTo(pts.last().x, size.height)
                        lineTo(pts.first().x, size.height)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            listOf(palette.accent.copy(alpha = 0.22f), Color.Transparent)
                        )
                    )
                    drawPath(
                        path = spline,
                        brush = Brush.horizontalGradient(listOf(palette.sliderLow, palette.accent)),
                        style = Stroke(width = dp1 * 2.2f, cap = StrokeCap.Round)
                    )
                }
                pts.forEachIndexed { idx, pt ->
                    val sc = trend[idx].score
                    val dotColor = when {
                        sc >= 90 -> palette.semanticGreen
                        sc >= 75 -> palette.accentSecondary
                        sc >= 50 -> palette.semanticAmber
                        else -> palette.semanticRed
                    }
                    drawCircle(dotColor.copy(alpha = 0.26f), radius = dp1 * 5.5f, center = pt)
                    drawCircle(dotColor, radius = dp1 * 2.8f, center = pt)
                }
            }
        }

        // X-axis date labels (first, middle, last)
        if (trend.size >= 2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 26.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(trend.first().label, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.5.sp), color = palette.textMuted)
                if (trend.size >= 3) {
                    Text(trend[trend.size / 2].label, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.5.sp), color = palette.textMuted)
                }
                Text(trend.last().label, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 9.5.sp), color = palette.textMuted)
            }
        }

        // Tier breakdown
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tiers.forEachIndexed { idx, t ->
                val c = tierPaletteColors.getOrElse(idx) { parseHexColor(t.color, palette.accent) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = t.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        modifier = Modifier.width(104.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(palette.tonalFill)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(t.share.toFloat().coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(c.copy(alpha = 0.88f))
                        )
                    }
                    Text(
                        text = "${t.count}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                        color = palette.textPrimary
                    )
                }
            }
        }
    }
}
