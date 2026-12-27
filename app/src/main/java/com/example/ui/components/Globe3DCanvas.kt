package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AviationEngine
import com.example.data.FlightLogRecord
import com.example.data.VisitedAirportStat
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import kotlin.math.*
import kotlin.random.Random

/**
 * Crisp, fog-free interactive 3D orthographic globe:
 * - True sphere clipPath (no jagged horizon chords)
 * - Sharp coastlines, subtle Fresnel inner rim light, dp-scaled geometry
 * - 60/120Hz VSync animation via withFrameNanos, pinch-to-zoom, smooth reset, label collision culling
 */
@Composable
fun Globe3DCanvas(
    worldPolygons: List<List<Pair<Double, Double>>>,
    flights: List<FlightLogRecord>,
    visitedAirports: List<VisitedAirportStat>,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    showControls: Boolean = true,
    initialAutoRotate: Boolean = true,
    hudStatsText: String? = null
) {
    val textMeasurer = rememberTextMeasurer()
    val palette = LocalLiquidPalette.current

    val homeLat = remember(visitedAirports) { visitedAirports.firstOrNull()?.lat?.coerceIn(-55.0, 55.0) ?: 23.5 }
    val homeLon = remember(visitedAirports) { visitedAirports.firstOrNull()?.lon ?: 121.5 }

    var rotLon by remember { mutableDoubleStateOf(homeLon) }
    var rotLat by remember { mutableDoubleStateOf(homeLat) }
    var targetLon by remember { mutableStateOf<Double?>(null) }
    var targetLat by remember { mutableStateOf<Double?>(null) }
    var velLon by remember { mutableDoubleStateOf(0.0) }
    var velLat by remember { mutableDoubleStateOf(0.0) }
    var zoom by remember { mutableFloatStateOf(1.0f) }
    var targetZoom by remember { mutableFloatStateOf(1.0f) }
    var autoRotate by remember { mutableStateOf(initialAutoRotate) }
    var showLabels by remember { mutableStateOf(true) }
    var isTouching by remember { mutableStateOf(false) }

    val stars = remember {
        val rng = Random(2026)
        List(70) { Triple(rng.nextFloat(), rng.nextFloat(), 0.28f + rng.nextFloat() * 0.62f) }
    }

    // Cache great-circle samples & bidirectional route dedupe (plus closed-loop rings for military missions)
    val cachedArcs = remember(flights) {
        val seen = HashSet<String>()
        flights.mapNotNull { r ->
            if (r.originIata == r.destIata) {
                val loopKey = "${r.originIata}-LOOP-${r.distanceKm / 100}"
                if (!seen.add(loopKey)) return@mapNotNull null
                val radiusKm = (r.distanceKm / (2.0 * PI)).coerceIn(85.0, 420.0)
                val samples = (0..32).map { i ->
                    val brg = (i.toDouble() / 32.0) * 360.0
                    AviationEngine.offsetPoint(r.originLat, r.originLon, brg, radiusKm)
                }
                return@mapNotNull samples to 0.03f
            }
            val key = if (r.originIata < r.destIata) "${r.originIata}-${r.destIata}" else "${r.destIata}-${r.originIata}"
            if (!seen.add(key)) return@mapNotNull null
            val samples = AviationEngine.sampleGreatCircle(r.originLat, r.originLon, r.destLat, r.destLon, 32)
            val distFactor = (r.distanceKm / 12000.0).coerceIn(0.045, 0.22).toFloat()
            samples to distFactor
        }.take(48)
    }

    // VSync frame loop (60/120Hz smooth delta timing)
    LaunchedEffect(autoRotate, isTouching) {
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - lastNanos) / 1_000_000_000.0).coerceIn(0.001, 0.05)
            lastNanos = now

            // Smooth zoom easing
            if (abs(targetZoom - zoom) > 0.002f) {
                zoom += ((targetZoom - zoom) * (1.0 - exp(-10.0 * dt))).toFloat()
            }

            if (!isTouching) {
                val tLon = targetLon
                val tLat = targetLat
                if (tLon != null && tLat != null) {
                    val dLon = wrapDeg(tLon - rotLon)
                    val dLat = tLat - rotLat
                    val step = 1.0 - exp(-7.5 * dt)
                    rotLon = wrapDeg(rotLon + dLon * step)
                    rotLat = (rotLat + dLat * step).coerceIn(-70.0, 70.0)
                    if (abs(dLon) < 0.2 && abs(dLat) < 0.2) {
                        targetLon = null
                        targetLat = null
                    }
                } else if (abs(velLon) > 0.015 || abs(velLat) > 0.015) {
                    rotLon = wrapDeg(rotLon + velLon * (dt * 60.0))
                    rotLat = (rotLat + velLat * (dt * 60.0)).coerceIn(-72.0, 72.0)
                    val decay = 0.92.pow(dt * 60.0)
                    velLon *= decay
                    velLat *= decay
                } else if (autoRotate) {
                    rotLon = wrapDeg(rotLon + 10.5 * dt)
                }
            }
        }
    }

    val sphereClipPath = remember { Path() }
    val scratchPath = remember { Path() }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.radialGradient(
                    listOf(palette.mapOceanTop, palette.mapOceanBottom)
                )
            )
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (interactive) {
                        Modifier.pointerInput(Unit) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                isTouching = false
                                targetLon = null
                                targetLat = null
                                if (abs(gestureZoom - 1f) > 0.001f) {
                                    targetZoom = (targetZoom * gestureZoom).coerceIn(0.75f, 2.4f)
                                    zoom = targetZoom
                                }
                                val sensitivity = 0.28 / zoom
                                val dLon = -pan.x * sensitivity
                                val dLat = pan.y * sensitivity
                                rotLon = wrapDeg(rotLon + dLon)
                                rotLat = (rotLat + dLat).coerceIn(-72.0, 72.0)
                                velLon = dLon * 0.45
                                velLat = dLat * 0.45
                            }
                        }
                    } else Modifier
                )
        ) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val radius = (min(size.width, size.height) * 0.415f * zoom).coerceAtLeast(40f)
            val dp1 = 1.dp.toPx()

            // 1. Crisp starfield
            stars.forEach { (sx, sy, alpha) ->
                drawCircle(
                    color = Color.White.copy(alpha = alpha * 0.45f),
                    radius = if (alpha > 0.72f) dp1 * 1.0f else dp1 * 0.6f,
                    center = Offset(sx * size.width, sy * size.height)
                )
            }

            // 2. Razor-thin optical edge aura (no hazy fog)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.95f to Color.Transparent,
                        0.985f to palette.accent.copy(alpha = 0.22f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = radius * 1.028f
                ),
                radius = radius * 1.028f,
                center = Offset(cx, cy)
            )

            val lon0 = Math.toRadians(rotLon)
            val lat0 = Math.toRadians(rotLat)
            val sinLat0 = sin(lat0)
            val cosLat0 = cos(lat0)

            fun project3D(latDeg: Double, lonDeg: Double, altScale: Float = 1.0f): Triple<Float, Float, Double> {
                val phi = Math.toRadians(latDeg)
                val lam = Math.toRadians(lonDeg) - lon0
                val cosPhi = cos(phi)
                val sinPhi = sin(phi)
                val cosLam = cos(lam)
                val z = sinLat0 * sinPhi + cosLat0 * cosPhi * cosLam
                val x = cosPhi * sin(lam)
                val y = cosLat0 * sinPhi - sinLat0 * cosPhi * cosLam
                val r = radius * altScale
                return Triple(cx + (x * r).toFloat(), cy - (y * r).toFloat(), z)
            }

            // 3. Strictly clipped sphere interior (ocean + graticule + crisp coastlines + Fresnel rim)
            sphereClipPath.reset()
            sphereClipPath.addOval(Rect(cx - radius, cy - radius, cx + radius, cy + radius))
            clipPath(sphereClipPath) {
                // Ocean sphere with subtle directional sun specular
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.mapOceanTop.copy(alpha = 1f),
                            palette.mapOceanBottom,
                            Color(0xFF05070A)
                        ),
                        center = Offset(cx - radius * 0.34f, cy - radius * 0.34f),
                        radius = radius * 1.38f
                    ),
                    radius = radius,
                    center = Offset(cx, cy)
                )

                // Subtle 30-degree graticule
                val gratColor = palette.mapGrid
                for (lat in -60..60 step 30) {
                    scratchPath.reset()
                    var penDown = false
                    for (lon in -180..180 step 10) {
                        val (px, py, z) = project3D(lat.toDouble(), lon.toDouble())
                        if (z > 0.0) {
                            if (!penDown) { scratchPath.moveTo(px, py); penDown = true }
                            else scratchPath.lineTo(px, py)
                        } else penDown = false
                    }
                    drawPath(scratchPath, gratColor, style = Stroke(width = dp1 * 0.65f))
                }
                for (lon in -150..180 step 30) {
                    scratchPath.reset()
                    var penDown = false
                    for (lat in -85..85 step 10) {
                        val (px, py, z) = project3D(lat.toDouble(), lon.toDouble())
                        if (z > 0.0) {
                            if (!penDown) { scratchPath.moveTo(px, py); penDown = true }
                            else scratchPath.lineTo(px, py)
                        } else penDown = false
                    }
                    drawPath(scratchPath, gratColor, style = Stroke(width = dp1 * 0.65f))
                }

                // Crisp Natural Earth landmasses & coastlines
                for (poly in worldPolygons) {
                    scratchPath.reset()
                    var visibleCount = 0
                    var started = false
                    for ((lon, lat) in poly) {
                        val (px, py, z) = project3D(lat, lon)
                        if (z > -0.02) {
                            visibleCount++
                            if (!started) { scratchPath.moveTo(px, py); started = true }
                            else scratchPath.lineTo(px, py)
                        } else {
                            val dx = px - cx
                            val dy = py - cy
                            val dist = hypot(dx, dy).coerceAtLeast(1f)
                            val hx = cx + (dx / dist) * (radius * 1.02f)
                            val hy = cy + (dy / dist) * (radius * 1.02f)
                            if (!started) { scratchPath.moveTo(hx, hy); started = true }
                            else scratchPath.lineTo(hx, hy)
                        }
                    }
                    if (visibleCount >= 2) {
                        scratchPath.close()
                        drawPath(scratchPath, color = palette.mapLandFill)
                        drawPath(scratchPath, color = palette.mapLandStroke, style = Stroke(width = dp1 * 0.9f))
                    }
                }

                // Crisp optical inner Fresnel rim light (gives true 3D glass-sphere curvature without fog)
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.76f to Color.Transparent,
                            0.94f to palette.accent.copy(alpha = 0.08f),
                            1.0f to Color.White.copy(alpha = 0.24f)
                        ),
                        center = Offset(cx, cy),
                        radius = radius
                    ),
                    radius = radius,
                    center = Offset(cx, cy)
                )
            }

            // 4. Elevated 3D Great-Circle Flight Arcs (outside clip so they arch cleanly above the limb)
            for ((samples, distFactor) in cachedArcs) {
                scratchPath.reset()
                var penDown = false
                val n = (samples.size - 1).coerceAtLeast(1)
                samples.forEachIndexed { idx, (lat, lon) ->
                    val frac = idx.toDouble() / n
                    val lift = 1.0f + sin(frac * PI).toFloat() * distFactor
                    val (px, py, z) = project3D(lat, lon, lift)
                    if (z > -0.04) {
                        if (!penDown) { scratchPath.moveTo(px, py); penDown = true }
                        else scratchPath.lineTo(px, py)
                    } else penDown = false
                }
                drawPath(
                    path = scratchPath,
                    color = palette.accent.copy(alpha = 0.26f),
                    style = Stroke(width = dp1 * 3.0f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = scratchPath,
                    color = palette.accent,
                    style = Stroke(width = dp1 * 1.45f, cap = StrokeCap.Round)
                )
            }

            // 5. Crisp Airport Pins & Collision-Culled IATA Pills
            val pillStyle = TextStyle(
                color = Color.White,
                fontSize = 9.5.sp,
                fontFamily = MonoFont,
                fontWeight = FontWeight.Bold
            )
            val pinsToShow = if (visitedAirports.isNotEmpty()) {
                visitedAirports.take(32).map { Triple(it.iata, it.lat, it.lon) }
            } else {
                listOf(
                    Triple("TPE", 25.0777, 121.2328),
                    Triple("HND", 35.5523, 139.7797),
                    Triple("SIN", 1.3502, 103.9940),
                    Triple("LHR", 51.4706, -0.4619),
                    Triple("JFK", 40.6398, -73.7789),
                    Triple("SFO", 37.6190, -122.3748)
                )
            }

            val placedLabels = ArrayList<Offset>()
            val minDx = 42.dp.toPx()
            val minDy = 20.dp.toPx()

            for ((iata, lat, lon) in pinsToShow) {
                val (px, py, z) = project3D(lat, lon, 1.006f)
                if (z > 0.08) {
                    val alpha = (z * 1.45).toFloat().coerceIn(0.35f, 1f)
                    val pinColor = if (visitedAirports.isNotEmpty()) palette.accentSecondary else palette.accent
                    drawCircle(pinColor.copy(alpha = 0.25f * alpha), radius = dp1 * 5.2f, center = Offset(px, py))
                    drawCircle(pinColor.copy(alpha = alpha), radius = dp1 * 2.6f, center = Offset(px, py))
                    drawCircle(Color.White.copy(alpha = alpha * 0.95f), radius = dp1 * 1.1f, center = Offset(px, py))

                    if (showLabels && interactive) {
                        val collides = placedLabels.any { abs(it.x - px) < minDx && abs(it.y - py) < minDy }
                        if (!collides) {
                            val measured = textMeasurer.measure(iata, style = pillStyle)
                            val padH = 5.dp.toPx()
                            val padV = 2.dp.toPx()
                            val bx = px - measured.size.width / 2f - padH
                            val by = py - measured.size.height - 7.dp.toPx() - padV
                            if (bx > 4f && bx + measured.size.width + padH * 2 < size.width - 4f && by > 4f) {
                                placedLabels.add(Offset(px, py))
                                drawRoundRect(
                                    color = Color(0xDC0B0E14),
                                    topLeft = Offset(bx, by),
                                    size = Size(measured.size.width + padH * 2, measured.size.height + padV * 2),
                                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                                )
                                drawText(
                                    textLayoutResult = measured,
                                    topLeft = Offset(bx + padH, by + padV)
                                )
                            }
                        }
                    }
                }
            }

            // 6. Hairline sphere contour
            drawCircle(
                color = Color.White.copy(alpha = 0.22f),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = dp1 * 0.9f)
            )
        }

        if (!hudStatsText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color(0xC00B0E14))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Text(
                    text = hudStatsText,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.92f)
                )
            }
        }

        if (showControls && interactive) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color(0xC80E1117))
                    .border(0.7.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { autoRotate = !autoRotate }) {
                    Icon(
                        imageVector = Icons.Rounded.Autorenew,
                        contentDescription = "Spin",
                        tint = if (autoRotate) palette.accent else Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { showLabels = !showLabels }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Label,
                        contentDescription = "Labels",
                        tint = if (showLabels) palette.accentSecondary else Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { targetZoom = (targetZoom * 1.25f).coerceAtMost(2.4f) }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Zoom in",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { targetZoom = (targetZoom / 1.25f).coerceAtLeast(0.75f) }) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Zoom out",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = {
                    targetLon = homeLon
                    targetLat = homeLat
                    targetZoom = 1.0f
                    velLon = 0.0
                    velLat = 0.0
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun wrapDeg(d: Double): Double {
    var x = d
    while (x > 180.0) x -= 360.0
    while (x < -180.0) x += 360.0
    return x
}
