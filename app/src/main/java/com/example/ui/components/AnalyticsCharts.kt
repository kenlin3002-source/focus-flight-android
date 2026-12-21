package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CategoryBreakdownItem
import com.example.data.PeriodBarPoint
import com.example.data.ScoreTierBucket
import com.example.data.ScoreTrendPoint
import com.example.data.TimeOfDayBucket
import com.example.ui.theme.FocusTagIcon
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import com.example.ui.theme.parseHexColor
import kotlin.math.max

@Composable
fun PeriodBarChart(
    points: List<PeriodBarPoint>,
    emptyLabel: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val maxVal = points.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
    if (points.all { it.minutes == 0 }) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(120.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp)
        ) {
            val count = points.size.coerceAtLeast(1)
            val gap = 10f
            val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(8f)
            val maxH = size.height - 12f

            drawLine(
                color = Color.White.copy(alpha = 0.14f),
                start = Offset(0f, size.height - 2f),
                end = Offset(size.width, size.height - 2f),
                strokeWidth = 1f
            )

            points.forEachIndexed { idx, pt ->
                val ratio = (pt.minutes.toFloat() / maxVal).coerceIn(0f, 1f)
                val barH = if (pt.minutes > 0) max(10f, maxH * ratio) else 4f
                val x = idx * (barW + gap)
                val y = size.height - 2f - barH
                val cr = (barW / 2f).coerceAtMost(14f)
                drawRoundRect(
                    brush = if (pt.minutes > 0) {
                        Brush.verticalGradient(listOf(palette.sliderMid, palette.sliderLow.copy(alpha = 0.80f)))
                    } else {
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.06f)))
                    },
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(cr, cr)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            points.forEach { pt ->
                Text(
                    text = pt.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                    color = palette.textSecondary,
                    maxLines = 1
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
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        buckets.forEach { b ->
            val pct = (b.share * 100).toInt()
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(b.label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    Text(
                        text = "${b.minutes}m · $pct%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.11f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(b.share.toFloat().coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(listOf(palette.sliderLow, palette.sliderMid))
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
                .height(140.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        return
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier.size(124.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 14.dp.toPx()
                val inset = strokeW / 2f
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                drawArc(
                    color = Color.White.copy(alpha = 0.08f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeW)
                )
                var startAngle = -90f
                val gap = if (items.size > 1) 12f else 0f
                items.forEach { item ->
                    val sweep = (item.share * 360.0).toFloat().coerceAtLeast(8f)
                    drawArc(
                        color = parseHexColor(item.color, palette.accent),
                        startAngle = startAngle,
                        sweepAngle = (sweep - gap).coerceAtLeast(4f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    startAngle += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = centerValue,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont),
                    color = palette.textPrimary
                )
                Text(
                    text = centerTitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = palette.textSecondary
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items.take(5).forEach { item ->
                val color = parseHexColor(item.color, palette.accent)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        FocusTagIcon(
                            tagId = item.tagId,
                            iconKey = item.icon,
                            tint = color,
                            size = 15.dp
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary
                        )
                    }
                    Text(
                        text = "${item.minutes}m (${(item.share * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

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
                .height(110.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(emptyLabel, style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
        }
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
        ) {
            val h = size.height - 14f
            val w = size.width
            listOf(0.5f, 0.8f).forEach { lvl ->
                val y = h * (1f - lvl) + 6f
                drawLine(
                    color = Color.White.copy(alpha = 0.14f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f
                )
            }
            val pts = trend.mapIndexed { idx, p ->
                val x = if (trend.size == 1) w / 2f else (idx.toFloat() / (trend.size - 1)) * (w - 16f) + 8f
                val y = h * (1f - p.score / 100f) + 6f
                Offset(x, y)
            }
            if (pts.size >= 2) {
                val fillPath = Path().apply {
                    moveTo(pts.first().x, size.height)
                    lineTo(pts.first().x, pts.first().y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                    lineTo(pts.last().x, size.height)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        listOf(palette.accent.copy(alpha = 0.24f), Color.Transparent)
                    )
                )
                val linePath = Path().apply {
                    moveTo(pts.first().x, pts.first().y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                }
                drawPath(
                    path = linePath,
                    brush = Brush.horizontalGradient(listOf(palette.sliderLow, palette.sliderMid, palette.sliderHigh)),
                    style = Stroke(width = 2.8f, cap = StrokeCap.Round)
                )
            }
            pts.forEachIndexed { idx, pt ->
                val sc = trend[idx].score
                val dotColor = when {
                    sc >= 90 -> palette.accent
                    sc >= 75 -> palette.accentSecondary
                    sc >= 50 -> palette.semanticAmber
                    else -> palette.semanticRed
                }
                drawCircle(dotColor.copy(alpha = 0.28f), radius = 8f, center = pt)
                drawCircle(dotColor, radius = 4f, center = pt)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tiers.forEach { t ->
                val c = parseHexColor(t.color, palette.accent)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = t.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        modifier = Modifier.width(120.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(t.share.toFloat().coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(c.copy(alpha = 0.85f))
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
