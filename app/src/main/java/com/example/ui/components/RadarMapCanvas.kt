package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AirwayCorridor
import com.example.data.AviationEngine
import com.example.data.FlightLogRecord
import com.example.data.Telemetry
import com.example.ui.theme.FocusColors
import com.example.ui.theme.MonoFont
import kotlin.math.*

/**
 * Interactive dark aviation radar map rendered in Jetpack Compose Canvas.
 * Supports:
 * - Dispatch preview (all candidate corridors + selected active corridor + VOR waypoints)
 * - In-flight live telemetry tracking (flown trail, remaining route, glowing aircraft heading icon)
 * - Logbook route network (all flown great-circle arcs + visited hubs)
 */
@Composable
fun RadarMapCanvas(
    worldPolygons: List<List<Pair<Double, Double>>>,
    modifier: Modifier = Modifier,
    corridors: List<AirwayCorridor> = emptyList(),
    activeCorridorId: String? = null,
    telemetry: Telemetry? = null,
    logbookRoutes: List<FlightLogRecord> = emptyList(),
    showControls: Boolean = true,
    accentColor: Color = FocusColors.Sky
) {
    val textMeasurer = rememberTextMeasurer()

    // Compute default bounding box from active corridor or logbook routes
    val defaultCenter = remember(corridors, activeCorridorId, logbookRoutes) {
        computeBounds(corridors.firstOrNull { it.id == activeCorridorId } ?: corridors.firstOrNull(), logbookRoutes)
    }

    var zoom by remember(defaultCenter) { mutableFloatStateOf(defaultCenter.zoom) }
    var centerLon by remember(defaultCenter) { mutableDoubleStateOf(defaultCenter.lon) }
    var centerLat by remember(defaultCenter) { mutableDoubleStateOf(defaultCenter.lat) }

    val activeCorridor = remember(corridors, activeCorridorId) {
        corridors.firstOrNull { it.id == activeCorridorId } ?: corridors.firstOrNull()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF0C182D), Color(0xFF060B15))
                )
            )
            .border(0.8.dp, FocusColors.BorderHairline, RoundedCornerShape(18.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(defaultCenter) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val newZoom = (zoom * gestureZoom).coerceIn(0.9f, 18f)
                        zoom = newZoom
                        val scale = (size.width / 360.0) * zoom
                        centerLon = wrapLon(centerLon - pan.x / scale)
                        centerLat = (centerLat + pan.y / (scale * 1.15)).coerceIn(-75.0, 75.0)
                    }
                }
        ) {
            val proj = RadarProjection(size.width, size.height, centerLon, centerLat, zoom)

            // 1. Subtle lat/lon radar graticule
            drawGraticule(proj)

            // 2. Natural Earth coastlines
            drawLandmasses(worldPolygons, proj)

            // 3. Logbook network routes (if in Logbook mode)
            if (logbookRoutes.isNotEmpty()) {
                drawLogbookNetwork(logbookRoutes, proj, textMeasurer)
            }

            // 4. Candidate & active airway corridors
            corridors.forEach { corr ->
                if (corr.id != activeCorridor?.id) {
                    drawCorridorPath(
                        corr = corr,
                        proj = proj,
                        color = FocusColors.TextMuted.copy(alpha = 0.42f),
                        strokeWidth = 1.6f,
                        dashed = true
                    )
                }
            }

            if (activeCorridor != null) {
                if (telemetry != null) {
                    // Split into flown solid glowing line & remaining dashed line
                    drawSplitCorridor(activeCorridor, telemetry, proj, accentColor)
                } else {
                    drawCorridorPath(
                        corr = activeCorridor,
                        proj = proj,
                        color = accentColor,
                        strokeWidth = 3.0f,
                        dashed = false
                    )
                }
                drawWaypointsAndEndpoints(activeCorridor, proj, textMeasurer, accentColor)
            }

            // 5. Live Aircraft marker
            if (telemetry != null) {
                val pt = proj.project(telemetry.lat, telemetry.lon)
                drawCircle(
                    color = accentColor.copy(alpha = 0.25f),
                    radius = 18f,
                    center = pt
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.50f),
                    radius = 9f,
                    center = pt
                )
                rotate(degrees = telemetry.headingDeg.toFloat(), pivot = pt) {
                    val plane = Path().apply {
                        moveTo(pt.x, pt.y - 10f)
                        lineTo(pt.x + 2.5f, pt.y - 2f)
                        lineTo(pt.x + 9f, pt.y + 2f)
                        lineTo(pt.x + 9f, pt.y + 4.5f)
                        lineTo(pt.x + 2.5f, pt.y + 2.5f)
                        lineTo(pt.x + 2f, pt.y + 7.5f)
                        lineTo(pt.x + 4.5f, pt.y + 9.5f)
                        lineTo(pt.x + 4.5f, pt.y + 11f)
                        lineTo(pt.x, pt.y + 9.5f)
                        lineTo(pt.x - 4.5f, pt.y + 11f)
                        lineTo(pt.x - 4.5f, pt.y + 9.5f)
                        lineTo(pt.x - 2f, pt.y + 7.5f)
                        lineTo(pt.x - 2.5f, pt.y + 2.5f)
                        lineTo(pt.x - 9f, pt.y + 4.5f)
                        lineTo(pt.x - 9f, pt.y + 2f)
                        lineTo(pt.x - 2.5f, pt.y - 2f)
                        close()
                    }
                    drawPath(plane, color = Color.White)
                }
            }
        }

        // Compact frosted map controls (all 48dp touch targets)
        if (showControls) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                MapControlButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Zoom in",
                    onClick = { zoom = (zoom * 1.38f).coerceAtMost(18f) }
                )
                MapControlButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Zoom out",
                    onClick = { zoom = (zoom / 1.38f).coerceAtLeast(0.9f) }
                )
                MapControlButton(
                    icon = Icons.Rounded.CenterFocusStrong,
                    contentDescription = "Fit route",
                    onClick = {
                        centerLon = defaultCenter.lon
                        centerLat = defaultCenter.lat
                        zoom = defaultCenter.zoom
                    }
                )
            }
        }

        if (activeCorridor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(Color(0xBB09101E))
                    .border(0.6.dp, FocusColors.BorderSubtle, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${activeCorridor.code} · ${activeCorridor.totalKm} km",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = FocusColors.Sky
                )
            }
        }
    }
}

@Composable
private fun MapControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color(0xC80C1526))
                .border(0.7.dp, FocusColors.BorderSubtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = FocusColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private data class MapBounds(val lon: Double, val lat: Double, val zoom: Float)

private fun computeBounds(corridor: AirwayCorridor?, routes: List<FlightLogRecord>): MapBounds {
    val pts = ArrayList<Pair<Double, Double>>() // lat, lon
    if (corridor != null) {
        corridor.waypoints.forEach { pts.add(it.lat to it.lon) }
    } else if (routes.isNotEmpty()) {
        routes.forEach {
            pts.add(it.originLat to it.originLon)
            pts.add(it.destLat to it.destLon)
        }
    }
    if (pts.isEmpty()) return MapBounds(121.5, 25.0, 2.4f)

    // Circular mean for longitude to handle Pacific crossings gracefully
    var sumSin = 0.0
    var sumCos = 0.0
    var minLat = 90.0
    var maxLat = -90.0
    for ((lat, lon) in pts) {
        val rad = Math.toRadians(lon)
        sumSin += sin(rad)
        sumCos += cos(rad)
        minLat = min(minLat, lat)
        maxLat = max(maxLat, lat)
    }
    val cLon = Math.toDegrees(atan2(sumSin, sumCos))
    val cLat = ((minLat + maxLat) / 2.0).coerceIn(-60.0, 65.0)

    var maxDLon = 8.0
    for ((_, lon) in pts) {
        var dl = abs(lon - cLon)
        if (dl > 180.0) dl = 360.0 - dl
        maxDLon = max(maxDLon, dl * 2.3)
    }
    val spanLat = max(6.0, (maxLat - minLat) * 2.2)
    val zoomX = (300.0 / maxDLon).toFloat()
    val zoomY = (140.0 / spanLat).toFloat()
    val zoom = min(zoomX, zoomY).coerceIn(1.05f, 11.0f)
    return MapBounds(cLon, cLat, zoom)
}

private fun wrapLon(lon: Double): Double {
    var l = lon
    while (l > 180.0) l -= 360.0
    while (l < -180.0) l += 360.0
    return l
}

private class RadarProjection(
    private val width: Float,
    private val height: Float,
    private val centerLon: Double,
    private val centerLat: Double,
    private val zoom: Float
) {
    private val scale = (width / 360.0) * zoom
    private val centerY = mercY(centerLat)

    fun project(lat: Double, lon: Double): Offset {
        var dLon = lon - centerLon
        while (dLon > 180.0) dLon -= 360.0
        while (dLon < -180.0) dLon += 360.0
        val x = (width * 0.5 + dLon * scale).toFloat()
        val y = (height * 0.5 - (mercY(lat) - centerY) * scale * (180.0 / PI)).toFloat()
        return Offset(x, y)
    }

    private fun mercY(lat: Double): Double {
        val clamped = lat.coerceIn(-80.0, 80.0)
        val rad = Math.toRadians(clamped)
        return ln(tan(PI / 4.0 + rad / 2.0))
    }
}

private fun DrawScope.drawGraticule(proj: RadarProjection) {
    val gridColor = Color.White.copy(alpha = 0.045f)
    for (lat in -60..60 step 30) {
        val p1 = proj.project(lat.toDouble(), -179.0)
        drawLine(gridColor, Offset(0f, p1.y), Offset(size.width, p1.y), strokeWidth = 1f)
    }
    for (lon in -180..180 step 30) {
        val p1 = proj.project(0.0, lon.toDouble())
        if (p1.x in -20f..(size.width + 20f)) {
            drawLine(gridColor, Offset(p1.x, 0f), Offset(p1.x, size.height), strokeWidth = 1f)
        }
    }
}

private fun DrawScope.drawLandmasses(
    polys: List<List<Pair<Double, Double>>>,
    proj: RadarProjection
) {
    val fill = Color(0xFF142238)
    val stroke = Color(0xFF284266)
    val path = Path()
    for (ring in polys) {
        path.reset()
        var started = false
        var prevX = 0f
        for ((lon, lat) in ring) {
            val pt = proj.project(lat, lon)
            if (!started) {
                path.moveTo(pt.x, pt.y)
                started = true
            } else {
                if (abs(pt.x - prevX) > size.width * 0.55f) {
                    path.moveTo(pt.x, pt.y)
                } else {
                    path.lineTo(pt.x, pt.y)
                }
            }
            prevX = pt.x
        }
        path.close()
        drawPath(path, color = fill)
        drawPath(path, color = stroke, style = Stroke(width = 0.85f))
    }
}

private fun DrawScope.drawCorridorPath(
    corr: AirwayCorridor,
    proj: RadarProjection,
    color: Color,
    strokeWidth: Float,
    dashed: Boolean
) {
    val wpts = corr.waypoints
    if (wpts.size < 2) return
    val path = Path()
    val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null

    var prevX = 0f
    var started = false
    for (i in 0 until wpts.size - 1) {
        val a = wpts[i]
        val b = wpts[i + 1]
        val samples = AviationEngine.sampleGreatCircle(a.lat, a.lon, b.lat, b.lon, 14)
        for ((lat, lon) in samples) {
            val pt = proj.project(lat, lon)
            if (!started || abs(pt.x - prevX) > size.width * 0.45f) {
                path.moveTo(pt.x, pt.y)
                started = true
            } else {
                path.lineTo(pt.x, pt.y)
            }
            prevX = pt.x
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, pathEffect = effect)
    )
}

private fun DrawScope.drawSplitCorridor(
    corr: AirwayCorridor,
    telemetry: Telemetry,
    proj: RadarProjection,
    accentColor: Color
) {
    val wpts = corr.waypoints
    if (wpts.size < 2) return
    val flownPath = Path()
    val remPath = Path()
    var prevFlownX = 0f
    var startedFlown = false
    var prevRemX = 0f
    var startedRem = false

    val steps = 48
    for (s in 0..steps) {
        val f = s.toDouble() / steps
        // Interpolate along corridor
        val (lat, lon) = sampleCorridorAt(corr, f)
        val pt = proj.project(lat, lon)
        if (f <= telemetry.airProgress + 0.005) {
            if (!startedFlown || abs(pt.x - prevFlownX) > size.width * 0.45f) {
                flownPath.moveTo(pt.x, pt.y)
                startedFlown = true
            } else {
                flownPath.lineTo(pt.x, pt.y)
            }
            prevFlownX = pt.x
        }
        if (f >= telemetry.airProgress - 0.005) {
            if (!startedRem || abs(pt.x - prevRemX) > size.width * 0.45f) {
                remPath.moveTo(pt.x, pt.y)
                startedRem = true
            } else {
                remPath.lineTo(pt.x, pt.y)
            }
            prevRemX = pt.x
        }
    }

    drawPath(
        path = remPath,
        color = FocusColors.Sky.copy(alpha = 0.40f),
        style = Stroke(
            width = 2.2f,
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))
        )
    )
    drawPath(
        path = flownPath,
        color = accentColor.copy(alpha = 0.35f),
        style = Stroke(width = 7f, cap = StrokeCap.Round)
    )
    drawPath(
        path = flownPath,
        color = accentColor,
        style = Stroke(width = 3.2f, cap = StrokeCap.Round)
    )
}

private fun sampleCorridorAt(corr: AirwayCorridor, f: Double): Pair<Double, Double> {
    val wpts = corr.waypoints
    val clamped = f.coerceIn(0.0, 1.0)
    for (i in 0 until wpts.size - 1) {
        val a = wpts[i]
        val b = wpts[i + 1]
        if (clamped <= b.fraction || i == wpts.size - 2) {
            val span = max(1e-6, b.fraction - a.fraction)
            val local = ((clamped - a.fraction) / span).coerceIn(0.0, 1.0)
            return AviationEngine.slerpLatLon(a.lat, a.lon, b.lat, b.lon, local)
        }
    }
    return wpts.last().lat to wpts.last().lon
}

private fun DrawScope.drawWaypointsAndEndpoints(
    corr: AirwayCorridor,
    proj: RadarProjection,
    textMeasurer: TextMeasurer,
    accentColor: Color
) {
    val labelStyle = TextStyle(
        color = Color.White,
        fontSize = 10.sp,
        fontFamily = MonoFont,
        fontWeight = FontWeight.Bold
    )
    val wptStyle = TextStyle(
        color = FocusColors.TextSecondary,
        fontSize = 8.5.sp,
        fontFamily = MonoFont
    )

    corr.waypoints.forEachIndexed { idx, w ->
        val pt = proj.project(w.lat, w.lon)
        if (pt.x < -30f || pt.x > size.width + 30f || pt.y < -30f || pt.y > size.height + 30f) return@forEachIndexed
        val isEnd = idx == 0 || idx == corr.waypoints.lastIndex
        if (isEnd) {
            val c = if (idx == 0) FocusColors.Green else accentColor
            drawCircle(c.copy(alpha = 0.28f), radius = 11f, center = pt)
            drawCircle(c, radius = 4.8f, center = pt)
            val measured = textMeasurer.measure(w.ident, style = labelStyle)
            val tx = (pt.x - measured.size.width / 2f).coerceIn(4f, size.width - measured.size.width - 4f)
            val ty = (pt.y - 20f).coerceIn(4f, size.height - measured.size.height - 4f)
            drawText(measured, topLeft = Offset(tx, ty))
        } else {
            // Small diamond waypoint marker
            val d = Path().apply {
                moveTo(pt.x, pt.y - 4f)
                lineTo(pt.x + 4f, pt.y)
                lineTo(pt.x, pt.y + 4f)
                lineTo(pt.x - 4f, pt.y)
                close()
            }
            drawPath(d, color = FocusColors.Amber.copy(alpha = 0.85f))
            if (corr.waypoints.size <= 7) {
                val measured = textMeasurer.measure(w.ident, style = wptStyle)
                if (pt.x + 6f + measured.size.width < size.width && pt.y - 6f > 0f) {
                    drawText(measured, topLeft = Offset(pt.x + 6f, pt.y - 6f))
                }
            }
        }
    }
}

private fun DrawScope.drawLogbookNetwork(
    routes: List<FlightLogRecord>,
    proj: RadarProjection,
    textMeasurer: TextMeasurer
) {
    val labelStyle = TextStyle(
        color = FocusColors.TextPrimary,
        fontSize = 9.sp,
        fontFamily = MonoFont,
        fontWeight = FontWeight.SemiBold
    )
    val airports = LinkedHashMap<String, Pair<Double, Double>>()
    for (r in routes) {
        airports[r.originIata] = r.originLat to r.originLon
        airports[r.destIata] = r.destLat to r.destLon
        val samples = AviationEngine.sampleGreatCircle(r.originLat, r.originLon, r.destLat, r.destLon, 22)
        val path = Path()
        var started = false
        var prevX = 0f
        for ((lat, lon) in samples) {
            val pt = proj.project(lat, lon)
            if (!started || abs(pt.x - prevX) > size.width * 0.45f) {
                path.moveTo(pt.x, pt.y)
                started = true
            } else {
                path.lineTo(pt.x, pt.y)
            }
            prevX = pt.x
        }
        drawPath(
            path = path,
            color = FocusColors.Sky.copy(alpha = 0.65f),
            style = Stroke(width = 2.0f, cap = StrokeCap.Round)
        )
    }

    airports.entries.take(24).forEach { (iata, pos) ->
        val pt = proj.project(pos.first, pos.second)
        drawCircle(FocusColors.Amber.copy(alpha = 0.28f), radius = 8f, center = pt)
        drawCircle(FocusColors.Amber, radius = 3.5f, center = pt)
        val measured = textMeasurer.measure(iata, style = labelStyle)
        val tx = (pt.x - measured.size.width / 2f).coerceIn(2f, size.width - measured.size.width - 2f)
        val ty = (pt.y - 16f).coerceIn(2f, size.height - measured.size.height - 2f)
        drawText(measured, topLeft = Offset(tx, ty))
    }
}
