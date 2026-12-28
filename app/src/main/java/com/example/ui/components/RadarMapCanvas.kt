package com.example.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import kotlin.math.*

/**
 * Theme-integrated dark aviation radar map (supports Dispatch preview, In-Flight HUD + Auto-Follow +
 * Diversion vector, Logbook route network, and Visited Airports dot map).
 */
@Composable
fun RadarMapCanvas(
    worldPolygons: List<List<Pair<Double, Double>>>,
    modifier: Modifier = Modifier,
    corridors: List<AirwayCorridor> = emptyList(),
    activeCorridorId: String? = null,
    telemetry: Telemetry? = null,
    logbookRoutes: List<FlightLogRecord> = emptyList(),
    visitedAirports: List<VisitedAirportStat> = emptyList(),
    focusedAirportIata: String? = null,
    diversionTarget: Airport? = null,
    autoFollow: Boolean = false,
    onToggleAutoFollow: (() -> Unit)? = null,
    showControls: Boolean = true,
    allowSingleFingerPan: Boolean = true,
    accentColor: Color? = null
) {
    val palette = LocalLiquidPalette.current
    val accent = accentColor ?: palette.accent
    val textMeasurer = rememberTextMeasurer()

    val activeCorridor = remember(corridors, activeCorridorId) {
        corridors.firstOrNull { it.id == activeCorridorId } ?: corridors.firstOrNull()
    }

    var canvasWidthPx by remember { mutableFloatStateOf(0f) }
    var canvasHeightPx by remember { mutableFloatStateOf(0f) }
    val aspectRatio = if (canvasWidthPx > 1f && canvasHeightPx > 1f) {
        (canvasHeightPx / canvasWidthPx).toDouble().coerceIn(0.35, 1.5)
    } else 0.56

    val defaultCenter = remember(corridors, activeCorridorId, logbookRoutes, visitedAirports, aspectRatio) {
        computeBounds(activeCorridor, logbookRoutes, visitedAirports, aspectRatio)
    }

    var zoom by remember(defaultCenter) { mutableFloatStateOf(defaultCenter.zoom) }
    var centerLon by remember(defaultCenter) { mutableDoubleStateOf(defaultCenter.lon) }
    var centerLat by remember(defaultCenter) { mutableDoubleStateOf(defaultCenter.lat) }

    fun applyClampedViewport(nextLon: Double, nextLat: Double, nextZoom: Float) {
        val minZoom = minZoomForAspect(aspectRatio)
        val clampedZoom = nextZoom.coerceIn(minZoom, 18f)
        zoom = clampedZoom
        centerLon = wrapLon(nextLon)
        centerLat = clampCenterLat(nextLat, clampedZoom, aspectRatio)
    }

    // Focus selected visited airport when tapped
    LaunchedEffect(focusedAirportIata, visitedAirports) {
        val target = focusedAirportIata?.let { code -> visitedAirports.firstOrNull { it.iata == code } }
        if (target != null) {
            applyClampedViewport(target.lon, target.lat, max(zoom, 3.2f))
        }
    }

    // Auto-follow live aircraft camera
    LaunchedEffect(autoFollow, telemetry?.lat, telemetry?.lon) {
        if (autoFollow && telemetry != null) {
            applyClampedViewport(telemetry.lon, telemetry.lat, if (zoom < 3.6f) 4.2f else zoom)
        }
    }

    // Precompute polygon bounding boxes once per polygon list
    val landBounds = remember(worldPolygons) {
        buildLandPolygonBounds(worldPolygons)
    }

    // Cache projected per-polygon landmass Paths keyed on viewport so flight telemetry ticks
    // do zero polygon projection work.
    val cachedLandPaths = remember(landBounds, centerLon, centerLat, zoom, canvasWidthPx, canvasHeightPx) {
        if (canvasWidthPx <= 1f || canvasHeightPx <= 1f || landBounds.isEmpty()) {
            emptyList()
        } else {
            buildVisibleLandPaths(
                bounds = landBounds,
                proj = RadarProjection(canvasWidthPx, canvasHeightPx, centerLon, centerLat, zoom)
            )
        }
    }

    // Subtle live radar ping pulse ONLY when flying (zero idle infinite animation when telemetry == null)
    val (pulseRadius, pulseAlpha) = rememberRadarPulse(active = telemetry != null)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.radialGradient(
                    listOf(palette.mapOceanTop, palette.mapOceanBottom)
                )
            )
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { sz ->
                    canvasWidthPx = sz.width.toFloat()
                    canvasHeightPx = sz.height.toFloat()
                }
                .pointerInput(defaultCenter, allowSingleFingerPan, aspectRatio) {
                    fun applyGesture(pan: Offset, gestureZoom: Float) {
                        val minZoom = minZoomForAspect(aspectRatio)
                        val newZoom = (zoom * gestureZoom).coerceIn(minZoom, 18f)
                        val scale = (size.width / 360.0) * newZoom
                        val nextLon = wrapLon(centerLon - pan.x / scale)
                        val nextMercY = mercYDeg(centerLat) + (pan.y / scale)
                        val nextLat = clampCenterLat(invMercYDeg(nextMercY), newZoom, aspectRatio)
                        zoom = newZoom
                        centerLon = nextLon
                        centerLat = nextLat
                    }
                    if (allowSingleFingerPan) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            applyGesture(pan, gestureZoom)
                        }
                    } else {
                        // In scrollable containers (e.g. DispatchScreen), only intercept 2-finger pinch/pan
                        // so 1-finger vertical scrolling never accidentally drags the map away.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2) {
                                    val zoomChange = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    if (zoomChange != 1f || pan != Offset.Zero) {
                                        applyGesture(pan, zoomChange)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                }
        ) {
            val dp1 = 1.dp.toPx()
            val proj = RadarProjection(size.width, size.height, centerLon, centerLat, zoom)

            // 1. Subtle radar graticule
            drawGraticule(proj, palette.mapGrid, dp1)

            // 2. Natural Earth coastlines (pre-culled & viewport-cached per-polygon paths)
            val landStrokeStyle = Stroke(width = dp1 * 0.7f)
            for (landPath in cachedLandPaths) {
                drawPath(landPath, color = palette.mapLandFill)
                drawPath(landPath, color = palette.mapLandStroke, style = landStrokeStyle)
            }

            // 3. Logbook network routes
            if (logbookRoutes.isNotEmpty()) {
                drawLogbookNetwork(logbookRoutes, proj, textMeasurer, accent, palette.semanticRed, dp1)
            }

            // 4. Visited Airports Dot Map mode
            if (visitedAirports.isNotEmpty() && activeCorridor == null) {
                drawVisitedAirportDots(
                    airports = visitedAirports,
                    focusedIata = focusedAirportIata,
                    proj = proj,
                    textMeasurer = textMeasurer,
                    accent = accent,
                    highlight = palette.semanticAmber,
                    dp1 = dp1
                )
            }

            // 5. Alternate & Active airway corridors
            corridors.forEach { corr ->
                if (corr.id != activeCorridor?.id) {
                    drawCorridorPath(
                        corr = corr,
                        proj = proj,
                        color = Color.White.copy(alpha = 0.28f),
                        strokeWidth = dp1 * 1.2f,
                        dashed = true
                    )
                }
            }

            if (activeCorridor != null) {
                if (telemetry != null) {
                    drawSplitCorridor(activeCorridor, telemetry, proj, accent, dp1)
                } else {
                    drawCorridorPath(
                        corr = activeCorridor,
                        proj = proj,
                        color = accent,
                        strokeWidth = dp1 * 2.2f,
                        dashed = false
                    )
                }
                drawWaypointsAndEndpoints(activeCorridor, proj, textMeasurer, accent, palette.accentSecondary, dp1)
            }

            // 6. Emergency diversion vector preview (crimson dashed arc)
            if (telemetry != null && diversionTarget != null) {
                val divPts = AviationEngine.sampleGreatCircle(
                    telemetry.lat, telemetry.lon,
                    diversionTarget.lat, diversionTarget.lon,
                    28
                )
                val p = Path()
                var prev: Offset? = null
                divPts.forEach { (lat, lon) ->
                    val cur = proj.project(lat, lon)
                    if (prev == null || abs(cur.x - prev!!.x) > size.width * 0.45f) p.moveTo(cur.x, cur.y)
                    else p.lineTo(cur.x, cur.y)
                    prev = cur
                }
                drawPath(
                    path = p,
                    color = palette.semanticRed,
                    style = Stroke(
                        width = dp1 * 2.0f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dp1 * 6f, dp1 * 4f))
                    )
                )
                val dstPt = proj.project(diversionTarget.lat, diversionTarget.lon)
                drawCircle(palette.semanticRed.copy(alpha = 0.28f), radius = dp1 * 8f, center = dstPt)
                drawCircle(palette.semanticRed, radius = dp1 * 3.8f, center = dstPt)
            }

            // 7. Live Aircraft marker with pulsing radar ring
            if (telemetry != null) {
                val pt = proj.project(telemetry.lat, telemetry.lon)
                drawCircle(
                    color = accent.copy(alpha = pulseAlpha),
                    radius = dp1 * pulseRadius,
                    center = pt,
                    style = Stroke(width = dp1 * 1.4f)
                )
                drawCircle(color = accent.copy(alpha = 0.30f), radius = dp1 * 9f, center = pt)
                rotate(degrees = telemetry.headingDeg.toFloat(), pivot = pt) {
                    val s = dp1 * 0.85f
                    val plane = Path().apply {
                        moveTo(pt.x, pt.y - 10f * s)
                        lineTo(pt.x + 2.4f * s, pt.y - 2f * s)
                        lineTo(pt.x + 9f * s, pt.y + 2f * s)
                        lineTo(pt.x + 9f * s, pt.y + 4.4f * s)
                        lineTo(pt.x + 2.4f * s, pt.y + 2.4f * s)
                        lineTo(pt.x + 2f * s, pt.y + 7.4f * s)
                        lineTo(pt.x + 4.4f * s, pt.y + 9.4f * s)
                        lineTo(pt.x + 4.4f * s, pt.y + 11f * s)
                        lineTo(pt.x, pt.y + 9.4f * s)
                        lineTo(pt.x - 4.4f * s, pt.y + 11f * s)
                        lineTo(pt.x - 4.4f * s, pt.y + 9.4f * s)
                        lineTo(pt.x - 2f * s, pt.y + 7.4f * s)
                        lineTo(pt.x - 2.4f * s, pt.y + 2.4f * s)
                        lineTo(pt.x - 9f * s, pt.y + 4.4f * s)
                        lineTo(pt.x - 9f * s, pt.y + 2f * s)
                        lineTo(pt.x - 2.4f * s, pt.y - 2f * s)
                        close()
                    }
                    drawPath(plane, color = Color.White)
                }
            }
        }

        // Compact frosted map controls
        if (showControls) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                MapControlButton(Icons.Rounded.Add, "Zoom in") {
                    applyClampedViewport(centerLon, centerLat, zoom * 1.38f)
                }
                MapControlButton(Icons.Rounded.Remove, "Zoom out") {
                    applyClampedViewport(centerLon, centerLat, zoom / 1.38f)
                }
                MapControlButton(Icons.Rounded.CenterFocusStrong, "Fit") {
                    applyClampedViewport(defaultCenter.lon, defaultCenter.lat, defaultCenter.zoom)
                }
                if (onToggleAutoFollow != null) {
                    MapControlButton(
                        icon = Icons.Rounded.NearMe,
                        contentDescription = "Follow",
                        active = autoFollow,
                        activeColor = accent,
                        onClick = onToggleAutoFollow
                    )
                }
            }
        }

        // In-flight live coordinates + next fix HUD OR dispatch corridor code pill
        if (telemetry != null) {
            val latStr = "%.2f°%s".format(abs(telemetry.lat), if (telemetry.lat >= 0) "N" else "S")
            val lonStr = "%.2f°%s".format(abs(telemetry.lon), if (telemetry.lon >= 0) "E" else "W")
            val wptPart = telemetry.currentWaypointIdent?.let { " · NEXT $it" } ?: ""
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(Color(0xC20B0E14))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "$latStr $lonStr$wptPart",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                    color = Color.White.copy(alpha = 0.90f)
                )
            }
        } else if (activeCorridor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(Color(0xC20B0E14))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${activeCorridor.code} · ${activeCorridor.totalKm} km · ${activeCorridor.totalNm} nm",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontSize = 10.sp),
                    color = accent
                )
            }
        }
    }
}

@Composable
private fun MapControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean = false,
    activeColor: Color = Color.White,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (active) activeColor.copy(alpha = 0.25f) else Color(0xC40D1017))
                .border(0.65.dp, if (active) activeColor else Color.White.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) activeColor else Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private data class MapViewport(val lon: Double, val lat: Double, val zoom: Float)

private class RadarProjection(
    val width: Float,
    val height: Float,
    val centerLon: Double,
    val centerLat: Double,
    val zoom: Float
) {
    private val scale = (width / 360.0) * zoom
    private val centerMercY = mercY(centerLat)

    fun project(lat: Double, lon: Double): Offset {
        var dLon = lon - centerLon
        while (dLon > 180.0) dLon -= 360.0
        while (dLon < -180.0) dLon += 360.0
        val x = width * 0.5 + dLon * scale
        val y = height * 0.5 - (mercY(lat) - centerMercY) * scale
        return Offset(x.toFloat(), y.toFloat())
    }

    fun projectRaw(lat: Double, lonWithShift: Double): Offset {
        val x = width * 0.5 + (lonWithShift - centerLon) * scale
        val y = height * 0.5 - (mercY(lat) - centerMercY) * scale
        return Offset(x.toFloat(), y.toFloat())
    }

    private fun mercY(latDeg: Double): Double = mercYDeg(latDeg)
}

private fun mercYDeg(latDeg: Double): Double {
    val clamped = latDeg.coerceIn(-80.0, 80.0)
    val rad = Math.toRadians(clamped)
    return Math.toDegrees(ln(tan(PI / 4.0 + rad / 2.0)))
}

private fun invMercYDeg(my: Double): Double {
    val rad = Math.toRadians(my)
    return Math.toDegrees(2.0 * atan(exp(rad)) - PI / 2.0)
}

private const val MAX_MERC_LAT = 80.0
private val MAX_WORLD_MERC_Y: Double = mercYDeg(MAX_MERC_LAT)

private fun minZoomForAspect(aspectRatio: Double): Float {
    // Ensure the rendered world map (-80°..+80° lat) always covers the full canvas height and width
    val minForHeight = (aspectRatio * 360.0) / (2.0 * MAX_WORLD_MERC_Y)
    return max(1.0f, minForHeight.toFloat())
}

private fun clampCenterLat(latDeg: Double, zoom: Float, aspectRatio: Double): Double {
    val safeZoom = zoom.coerceAtLeast(1.0f).toDouble()
    val halfVisibleMercY = (aspectRatio * 180.0) / safeZoom
    val maxCenterMercY = (MAX_WORLD_MERC_Y - halfVisibleMercY).coerceAtLeast(0.0)
    val clampedMercY = mercYDeg(latDeg).coerceIn(-maxCenterMercY, maxCenterMercY)
    return invMercYDeg(clampedMercY)
}

/**
 * Computes the minimal-span bounding arc (center longitude & angular width in degrees)
 * across the 360° circle, handling date-line crossings and closed loops of any radius
 * without bias from uneven waypoint density.
 */
private fun computeMinimalLonArc(lons: List<Double>): Pair<Double, Double> {
    if (lons.isEmpty()) return 121.5 to 20.0
    val normalized = lons.map { ((it % 360.0) + 360.0) % 360.0 }.sorted()
    if (normalized.size == 1) return wrapLon(normalized.first()) to 0.0

    var largestGap = -1.0
    var gapStartIdx = 0
    for (i in 0 until normalized.size - 1) {
        val gap = normalized[i + 1] - normalized[i]
        if (gap > largestGap) {
            largestGap = gap
            gapStartIdx = i
        }
    }
    val wrapGap = (normalized.first() + 360.0) - normalized.last()
    val arcStart: Double
    val arcSpan: Double
    if (wrapGap >= largestGap) {
        arcStart = normalized.first()
        arcSpan = normalized.last() - normalized.first()
    } else {
        arcStart = normalized[gapStartIdx + 1]
        arcSpan = 360.0 - largestGap
    }
    val center = wrapLon(arcStart + arcSpan / 2.0)
    return center to arcSpan
}

private fun computeBounds(
    corridor: AirwayCorridor?,
    logs: List<FlightLogRecord>,
    visited: List<VisitedAirportStat>,
    aspectRatio: Double = 0.56
): MapViewport {
    val lats = ArrayList<Double>()
    val lons = ArrayList<Double>()
    corridor?.waypoints?.forEach { lats.add(it.lat); lons.add(it.lon) }
    if (lats.isEmpty()) {
        logs.forEach {
            lats.add(it.originLat); lons.add(it.originLon)
            lats.add(it.destLat); lons.add(it.destLon)
        }
    }
    if (lats.isEmpty()) {
        visited.forEach { lats.add(it.lat); lons.add(it.lon) }
    }
    if (lats.isEmpty()) return MapViewport(121.5, 25.0, 2.2f)

    val minLat = lats.min()
    val maxLat = lats.max()
    val minMerc = mercYDeg(minLat)
    val maxMerc = mercYDeg(maxLat)
    val (cLon, rawLonSpan) = computeMinimalLonArc(lons)

    val minLonSpan = if (corridor?.isClosedLoop == true) 2.8 else 12.0
    val minMercSpan = if (corridor?.isClosedLoop == true) 2.8 else 10.0
    val lonSpan = max(minLonSpan, rawLonSpan)
    val mercSpan = max(minMercSpan, maxMerc - minMerc)

    // Exact zoom fitting both longitude width (74% of canvas width) and Mercator-Y height (68% of canvas height)
    val zoomForLon = (360.0 * 0.74) / lonSpan
    val zoomForLat = (360.0 * aspectRatio * 0.68) / mercSpan
    val minZoom = minZoomForAspect(aspectRatio)
    val maxZoom = if (corridor?.isClosedLoop == true) 12.0f else 7.5f
    val z = min(zoomForLon, zoomForLat).toFloat().coerceIn(minZoom, maxZoom)
    val cLat = clampCenterLat(invMercYDeg((minMerc + maxMerc) / 2.0), z, aspectRatio)
    return MapViewport(cLon, cLat, z)
}

private fun wrapLon(lon: Double): Double {
    var x = lon
    while (x > 180.0) x -= 360.0
    while (x < -180.0) x += 360.0
    return x
}

private fun DrawScope.drawGraticule(proj: RadarProjection, gridColor: Color, dp1: Float) {
    for (lat in -60..60 step 30) {
        val y = proj.project(lat.toDouble(), proj.centerLon).y
        if (y in 0f..size.height) {
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = dp1 * 0.6f)
        }
    }
    for (lon in -180..180 step 30) {
        val x = proj.project(proj.centerLat, lon.toDouble()).x
        if (x in 0f..size.width) {
            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = dp1 * 0.6f)
        }
    }
}

@Composable
private fun rememberRadarPulse(active: Boolean): Pair<Float, Float> {
    if (!active) return 8f to 0f
    val infiniteTransition = rememberInfiniteTransition(label = "radarPulse")
    val pulseRadius by infiniteTransition.animateFloat(
        initialValue = 8f,
        targetValue = 22f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseR"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.50f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseA"
    )
    return pulseRadius to pulseAlpha
}

internal data class LandPolygonBounds(
    val poly: List<Pair<Double, Double>>,
    val minLon: Double,
    val maxLon: Double,
    val minLat: Double,
    val maxLat: Double
)

internal fun buildLandPolygonBounds(
    worldPolygons: List<List<Pair<Double, Double>>>
): List<LandPolygonBounds> {
    if (worldPolygons.isEmpty()) return emptyList()
    val out = ArrayList<LandPolygonBounds>(worldPolygons.size)
    for (poly in worldPolygons) {
        if (poly.size < 3) continue
        var minLon = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        for ((lon, lat) in poly) {
            if (lon < minLon) minLon = lon
            if (lon > maxLon) maxLon = lon
            if (lat < minLat) minLat = lat
            if (lat > maxLat) maxLat = lat
        }
        out.add(LandPolygonBounds(poly, minLon, maxLon, minLat, maxLat))
    }
    return out
}

internal fun selectVisibleLandShifts(
    bounds: LandPolygonBounds,
    centerLon: Double,
    centerLat: Double,
    zoom: Float,
    aspectRatio: Double
): List<Double> {
    val safeZoom = zoom.coerceAtLeast(1.0f).toDouble()
    val halfLonSpan = 180.0 / safeZoom + 12.0
    val visMinLon = centerLon - halfLonSpan
    val visMaxLon = centerLon + halfLonSpan

    val halfMercY = (aspectRatio * 180.0) / safeZoom + 12.0
    val centerMy = mercYDeg(centerLat)
    val visMinLat = invMercYDeg((centerMy - halfMercY).coerceAtLeast(-MAX_WORLD_MERC_Y)) - 4.0
    val visMaxLat = invMercYDeg((centerMy + halfMercY).coerceAtMost(MAX_WORLD_MERC_Y)) + 4.0

    if (bounds.maxLat < visMinLat || bounds.minLat > visMaxLat) return emptyList()

    val shifts = ArrayList<Double>(2)
    for (shift in doubleArrayOf(-360.0, 0.0, 360.0)) {
        if (bounds.maxLon + shift >= visMinLon && bounds.minLon + shift <= visMaxLon) {
            shifts.add(shift)
        }
    }
    return shifts
}

private fun buildVisibleLandPaths(
    bounds: List<LandPolygonBounds>,
    proj: RadarProjection
): List<Path> {
    val aspectRatio = (proj.height / proj.width.coerceAtLeast(1f)).toDouble().coerceIn(0.35, 1.5)
    val paths = ArrayList<Path>(bounds.size)
    for (item in bounds) {
        val shifts = selectVisibleLandShifts(item, proj.centerLon, proj.centerLat, proj.zoom, aspectRatio)
        if (shifts.isEmpty()) continue
        for (shift in shifts) {
            val path = Path().apply { fillType = PathFillType.NonZero }
            var anyVisible = false
            item.poly.forEachIndexed { idx, (lon, lat) ->
                val pt = proj.projectRaw(lat, lon + shift)
                if (pt.x in -proj.width..proj.width * 2f && pt.y in -proj.height..proj.height * 2f) {
                    anyVisible = true
                }
                if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            if (anyVisible) {
                path.close()
                paths.add(path)
            }
        }
    }
    return paths
}

private fun DrawScope.drawCorridorPath(
    corr: AirwayCorridor,
    proj: RadarProjection,
    color: Color,
    strokeWidth: Float,
    dashed: Boolean
) {
    val pts = corr.waypoints
    if (pts.size < 2) return
    val path = Path()
    var prev: Offset? = null
    for (i in 0 until pts.size - 1) {
        val a = pts[i]
        val b = pts[i + 1]
        val samples = AviationEngine.sampleGreatCircle(a.lat, a.lon, b.lat, b.lon, 14)
        samples.forEach { (lat, lon) ->
            val cur = proj.project(lat, lon)
            if (prev == null || abs(cur.x - prev!!.x) > size.width * 0.45f) path.moveTo(cur.x, cur.y)
            else path.lineTo(cur.x, cur.y)
            prev = cur
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 10f)) else null
        )
    )
}

private fun DrawScope.drawSplitCorridor(
    corr: AirwayCorridor,
    tel: Telemetry,
    proj: RadarProjection,
    accent: Color,
    dp1: Float
) {
    val pts = corr.waypoints
    if (pts.size < 2) return
    val flownPath = Path()
    val remPath = Path()
    var prevFlown: Offset? = null
    var prevRem: Offset? = null

    for (i in 0 until pts.size - 1) {
        val a = pts[i]
        val b = pts[i + 1]
        val samples = AviationEngine.sampleGreatCircle(a.lat, a.lon, b.lat, b.lon, 14)
        samples.forEachIndexed { sIdx, (lat, lon) ->
            val frac = a.fraction + (b.fraction - a.fraction) * (sIdx.toDouble() / 14.0)
            val cur = proj.project(lat, lon)
            if (frac <= tel.airProgress) {
                if (prevFlown == null || abs(cur.x - prevFlown!!.x) > size.width * 0.45f) flownPath.moveTo(cur.x, cur.y)
                else flownPath.lineTo(cur.x, cur.y)
                prevFlown = cur
            } else {
                if (prevRem == null || abs(cur.x - prevRem!!.x) > size.width * 0.45f) remPath.moveTo(cur.x, cur.y)
                else remPath.lineTo(cur.x, cur.y)
                prevRem = cur
            }
        }
    }
    drawPath(
        remPath,
        color = Color.White.copy(alpha = 0.34f),
        style = Stroke(width = dp1 * 1.4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    )
    drawPath(flownPath, color = accent.copy(alpha = 0.28f), style = Stroke(width = dp1 * 5.2f, cap = StrokeCap.Round))
    drawPath(flownPath, color = accent, style = Stroke(width = dp1 * 2.2f, cap = StrokeCap.Round))
}

private fun DrawScope.drawWaypointsAndEndpoints(
    corr: AirwayCorridor,
    proj: RadarProjection,
    textMeasurer: TextMeasurer,
    accent: Color,
    secondary: Color,
    dp1: Float
) {
    val labelStyle = TextStyle(
        color = Color.White,
        fontSize = 10.sp,
        fontFamily = MonoFont,
        fontWeight = FontWeight.Bold
    )
    val wptStyle = TextStyle(
        color = Color.White.copy(alpha = 0.72f),
        fontSize = 10.sp,
        fontFamily = MonoFont
    )
    val placed = ArrayList<Offset>()
    val minDx = 36.dp.toPx()
    val minDy = 18.dp.toPx()

    val isLoop = corr.isClosedLoop || (
        corr.waypoints.size >= 3 &&
            corr.waypoints.first().ident == corr.waypoints.last().ident
        )

    corr.waypoints.forEachIndexed { idx, w ->
        val pt = proj.project(w.lat, w.lon)
        val isEndpoint = idx == 0 || idx == corr.waypoints.lastIndex
        if (isLoop && idx == corr.waypoints.lastIndex) {
            // Return anchor coincides with DEP pin; avoid double-drawing overlapping labels
            return@forEachIndexed
        }
        if (isEndpoint) {
            val dotColor = if (idx == 0) accent else secondary
            if (isLoop) {
                drawCircle(secondary.copy(alpha = 0.28f), radius = dp1 * 10.5f, center = pt, style = Stroke(width = dp1 * 1.3f))
            }
            drawCircle(dotColor.copy(alpha = 0.28f), radius = dp1 * 8f, center = pt)
            drawCircle(dotColor, radius = dp1 * 3.8f, center = pt)
            drawCircle(Color.White, radius = dp1 * 1.4f, center = pt)
            val displayIdent = if (isLoop) "↻ ${w.ident}" else w.ident
            val measured = textMeasurer.measure(displayIdent, style = labelStyle)
            val lx = (pt.x - measured.size.width / 2f).coerceIn(4f, (size.width - measured.size.width - 4f).coerceAtLeast(4f))
            val ly = (pt.y - measured.size.height - dp1 * 7f).coerceIn(4f, (size.height - measured.size.height - 4f).coerceAtLeast(4f))
            drawText(measured, topLeft = Offset(lx, ly))
            placed.add(pt)
        } else {
            // VOR = hexagon, RNAV/NAT = triangle
            val r = dp1 * 3.2f
            val shapePath = Path()
            if (w.type == "VOR") {
                for (k in 0..5) {
                    val ang = Math.toRadians(60.0 * k - 30.0)
                    val vx = pt.x + (cos(ang) * r).toFloat()
                    val vy = pt.y + (sin(ang) * r).toFloat()
                    if (k == 0) shapePath.moveTo(vx, vy) else shapePath.lineTo(vx, vy)
                }
                shapePath.close()
                drawPath(shapePath, color = secondary.copy(alpha = 0.9f), style = Stroke(width = dp1 * 1.1f))
            } else {
                shapePath.moveTo(pt.x, pt.y - r)
                shapePath.lineTo(pt.x + r * 0.9f, pt.y + r * 0.8f)
                shapePath.lineTo(pt.x - r * 0.9f, pt.y + r * 0.8f)
                shapePath.close()
                drawPath(shapePath, color = accent.copy(alpha = 0.85f))
            }
            val collides = placed.any { abs(it.x - pt.x) < minDx && abs(it.y - pt.y) < minDy }
            if (!collides) {
                val m = textMeasurer.measure(w.ident, style = wptStyle)
                val lx = pt.x + dp1 * 5f
                val ly = pt.y - m.size.height / 2f
                if (lx + m.size.width < size.width - 4f && ly > 4f && ly + m.size.height < size.height - 4f) {
                    drawText(m, topLeft = Offset(lx, ly))
                    placed.add(pt)
                }
            }
        }
    }
}

private fun DrawScope.drawLogbookNetwork(
    records: List<FlightLogRecord>,
    proj: RadarProjection,
    textMeasurer: TextMeasurer,
    accent: Color,
    divertColor: Color,
    dp1: Float
) {
    val freq = HashMap<String, Int>()
    records.forEach { r ->
        val k = if (r.originIata < r.destIata) "${r.originIata}-${r.destIata}" else "${r.destIata}-${r.originIata}"
        freq[k] = (freq[k] ?: 0) + 1
    }
    val drawnAirports = HashMap<String, Offset>()
    val seenPairs = HashSet<String>()

    records.forEach { r ->
        val k = if (r.originIata == r.destIata) {
            "${r.originIata}-LOOP-${r.distanceKm / 100}"
        } else if (r.originIata < r.destIata) {
            "${r.originIata}-${r.destIata}"
        } else {
            "${r.destIata}-${r.originIata}"
        }
        if (seenPairs.add(k)) {
            val samples = if (r.originIata == r.destIata) {
                val radiusKm = (r.distanceKm / (2.0 * PI)).coerceIn(80.0, 420.0)
                (0..28).map { i ->
                    AviationEngine.offsetPoint(r.originLat, r.originLon, (i.toDouble() / 28.0) * 360.0, radiusKm)
                }
            } else {
                AviationEngine.sampleGreatCircle(r.originLat, r.originLon, r.destLat, r.destLon, 22)
            }
            val path = Path()
            var prev: Offset? = null
            samples.forEach { (lat, lon) ->
                val cur = proj.project(lat, lon)
                if (prev == null || abs(cur.x - prev!!.x) > size.width * 0.45f) path.moveTo(cur.x, cur.y)
                else path.lineTo(cur.x, cur.y)
                prev = cur
            }
            val count = freq[k] ?: 1
            val strokeW = dp1 * (1.2f + min(count - 1, 4) * 0.45f)
            val col = if (r.status == "diverted") divertColor.copy(alpha = 0.72f) else accent.copy(alpha = 0.75f)
            drawPath(path, color = col, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        }
        drawnAirports[r.originIata] = proj.project(r.originLat, r.originLon)
        drawnAirports[r.destIata] = proj.project(r.destLat, r.destLon)
    }

    val labelStyle = TextStyle(color = Color.White, fontSize = 10.sp, fontFamily = MonoFont, fontWeight = FontWeight.SemiBold)
    val placed = ArrayList<Offset>()
    val minDx = 34.dp.toPx()
    val minDy = 16.dp.toPx()
    drawnAirports.entries.forEach { (iata, pt) ->
        drawCircle(accent.copy(alpha = 0.30f), radius = dp1 * 5.2f, center = pt)
        drawCircle(Color.White, radius = dp1 * 2.2f, center = pt)
        val collides = placed.any { abs(it.x - pt.x) < minDx && abs(it.y - pt.y) < minDy }
        if (!collides) {
            val m = textMeasurer.measure(iata, style = labelStyle)
            val lx = pt.x + dp1 * 4f
            val ly = pt.y - m.size.height / 2f
            if (lx > 4f && lx + m.size.width < size.width - 4f && ly > 4f && ly + m.size.height < size.height - 4f) {
                drawText(m, topLeft = Offset(lx, ly))
                placed.add(pt)
            }
        }
    }
}

private fun DrawScope.drawVisitedAirportDots(
    airports: List<VisitedAirportStat>,
    focusedIata: String?,
    proj: RadarProjection,
    textMeasurer: TextMeasurer,
    accent: Color,
    highlight: Color,
    dp1: Float
) {
    val labelStyle = TextStyle(color = Color.White, fontSize = 10.sp, fontFamily = MonoFont, fontWeight = FontWeight.Bold)
    val placed = ArrayList<Offset>()
    val minDx = 36.dp.toPx()
    val minDy = 16.dp.toPx()
    airports.forEach { ap ->
        val pt = proj.project(ap.lat, ap.lon)
        val isFocused = ap.iata == focusedIata
        val col = if (isFocused) highlight else accent
        val r = dp1 * (if (isFocused) 4.8f else 2.8f + min(ap.visits, 6) * 0.35f)
        drawCircle(col.copy(alpha = 0.28f), radius = r * 2.1f, center = pt)
        drawCircle(col, radius = r, center = pt)
        drawCircle(Color.White, radius = dp1 * 1.2f, center = pt)
        val collides = !isFocused && placed.any { abs(it.x - pt.x) < minDx && abs(it.y - pt.y) < minDy }
        if (!collides) {
            val m = textMeasurer.measure(ap.iata, style = labelStyle)
            val lx = pt.x + dp1 * 5f
            val ly = pt.y - m.size.height / 2f
            if (lx > 4f && lx + m.size.width < size.width - 4f && ly > 4f && ly + m.size.height < size.height - 4f) {
                drawText(m, topLeft = Offset(lx, ly))
                placed.add(pt)
            }
        }
    }
}
