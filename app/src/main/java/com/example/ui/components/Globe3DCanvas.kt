package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

/**
 * Interactive Apple-style dark obsidian 3D orthographic globe rendered natively in Compose Canvas.
 * Supports smooth inertial drag rotation, zoom, auto-rotate, elevated 3D great-circle flight arcs,
 * glowing airport pins, and frosted IATA label pills.
 */
@Composable
fun Globe3DCanvas(
    worldPolygons: List<List<Pair<Double, Double>>>,
    flights: List<FlightLogRecord>,
    visitedAirports: List<VisitedAirportStat>,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    showControls: Boolean = true,
    initialAutoRotate: Boolean = true
) {
    val textMeasurer = rememberTextMeasurer()
    val palette = LocalLiquidPalette.current

    var rotLon by remember { mutableDoubleStateOf(121.5) }
    var rotLat by remember { mutableDoubleStateOf(22.0) }
    var velLon by remember { mutableDoubleStateOf(0.0) }
    var velLat by remember { mutableDoubleStateOf(0.0) }
    var zoom by remember { mutableFloatStateOf(1.0f) }
    var autoRotate by remember { mutableStateOf(initialAutoRotate) }
    var showLabels by remember { mutableStateOf(true) }
    var isDragging by remember { mutableStateOf(false) }

    // Pre-generate deterministic starfield
    val stars = remember {
        val rng = Random(2026)
        List(75) {
            Triple(rng.nextFloat(), rng.nextFloat(), 0.25f + rng.nextFloat() * 0.65f)
        }
    }

    // Smooth animation loop (auto-rotate + drag inertia)
    LaunchedEffect(autoRotate, isDragging) {
        while (true) {
            delay(24)
            if (!isDragging) {
                if (abs(velLon) > 0.02 || abs(velLat) > 0.02) {
                    rotLon = wrapDeg(rotLon + velLon)
                    rotLat = (rotLat + velLat).coerceIn(-70.0, 70.0)
                    velLon *= 0.92
                    velLat *= 0.92
                } else if (autoRotate) {
                    rotLon = wrapDeg(rotLon + 0.28)
                }
            }
        }
    }

    // Deduplicate route pairs for cleaner rendering
    val uniqueArcs = remember(flights) {
        flights.distinctBy { "${it.originIata}-${it.destIata}" }.take(40)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF0A0E14), Color(0xFF05070A))
                )
            )
            .border(0.9.dp, palette.glassBorder, RoundedCornerShape(26.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (interactive) {
                        Modifier.pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    velLon = 0.0
                                    velLat = 0.0
                                },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val sensitivity = 0.32 / zoom
                                    val dLon = -dragAmount.x * sensitivity
                                    val dLat = dragAmount.y * sensitivity
                                    rotLon = wrapDeg(rotLon + dLon)
                                    rotLat = (rotLat + dLat).coerceIn(-72.0, 72.0)
                                    velLon = dLon * 0.6
                                    velLat = dLat * 0.6
                                }
                            )
                        }
                    } else Modifier
                )
        ) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val radius = (min(size.width, size.height) * 0.41f * zoom).coerceAtLeast(40f)

            // 1. Crisp pinpoint starfield (no hazy fog)
            stars.forEach { (sx, sy, alpha) ->
                drawCircle(
                    color = Color.White.copy(alpha = alpha * 0.55f),
                    radius = if (alpha > 0.72f) 1.35f else 0.85f,
                    center = Offset(sx * size.width, sy * size.height)
                )
            }

            // 2. Razor-thin optical atmosphere edge (eliminates foggy halo)
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.92f to Color.Transparent,
                        0.97f to palette.accent.copy(alpha = 0.16f),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = radius * 1.045f
                ),
                radius = radius * 1.045f,
                center = Offset(cx, cy)
            )

            // 3. Deep crystal-clear dark ocean sphere
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF101924),
                        Color(0xFF091019),
                        Color(0xFF04070C)
                    ),
                    center = Offset(cx - radius * 0.30f, cy - radius * 0.30f),
                    radius = radius * 1.32f
                ),
                radius = radius,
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

            // 4. Subtle 30-degree orthographic graticule
            val gratColor = Color.White.copy(alpha = 0.055f)
            for (lat in -60..60 step 30) {
                val p = Path()
                var penDown = false
                for (lon in -180..180 step 10) {
                    val (px, py, z) = project3D(lat.toDouble(), lon.toDouble())
                    if (z > 0.0) {
                        if (!penDown) {
                            p.moveTo(px, py)
                            penDown = true
                        } else {
                            p.lineTo(px, py)
                        }
                    } else {
                        penDown = false
                    }
                }
                drawPath(p, gratColor, style = Stroke(width = 0.8f))
            }
            for (lon in -150..180 step 30) {
                val p = Path()
                var penDown = false
                for (lat in -85..85 step 10) {
                    val (px, py, z) = project3D(lat.toDouble(), lon.toDouble())
                    if (z > 0.0) {
                        if (!penDown) {
                            p.moveTo(px, py)
                            penDown = true
                        } else {
                            p.lineTo(px, py)
                        }
                    } else {
                        penDown = false
                    }
                }
                drawPath(p, gratColor, style = Stroke(width = 0.8f))
            }

            // 5. High-Contrast Crisp Natural Earth Landmasses & Coastlines
            val landFill = Color(0xFF24343E)
            val landStroke = Color(0xFF6B93A1)
            val landPath = Path()
            for (poly in worldPolygons) {
                landPath.reset()
                var visibleCount = 0
                var started = false
                for ((lon, lat) in poly) {
                    val (px, py, z) = project3D(lat, lon)
                    if (z > -0.02) {
                        visibleCount++
                        if (!started) {
                            landPath.moveTo(px, py)
                            started = true
                        } else {
                            landPath.lineTo(px, py)
                        }
                    } else {
                        // Clamp to horizon rim when crossing back hemisphere
                        val dx = px - cx
                        val dy = py - cy
                        val dist = hypot(dx, dy).coerceAtLeast(1f)
                        val hx = cx + (dx / dist) * radius
                        val hy = cy + (dy / dist) * radius
                        if (!started) {
                            landPath.moveTo(hx, hy)
                            started = true
                        } else {
                            landPath.lineTo(hx, hy)
                        }
                    }
                }
                if (visibleCount >= 2) {
                    landPath.close()
                    drawPath(landPath, color = landFill)
                    drawPath(landPath, color = landStroke, style = Stroke(width = 1.2f))
                }
            }

            // 6. Elevated 3D Great-Circle Flight Arcs
            for (arc in uniqueArcs) {
                val samples = AviationEngine.sampleGreatCircle(arc.originLat, arc.originLon, arc.destLat, arc.destLon, 28)
                val arcPath = Path()
                var penDown = false
                val distFactor = (arc.distanceKm / 12000.0).coerceIn(0.04, 0.22).toFloat()
                samples.forEachIndexed { idx, (lat, lon) ->
                    val frac = idx.toDouble() / (samples.size - 1)
                    val lift = 1.0f + sin(frac * PI).toFloat() * distFactor
                    val (px, py, z) = project3D(lat, lon, lift)
                    if (z > -0.05) {
                        if (!penDown) {
                            arcPath.moveTo(px, py)
                            penDown = true
                        } else {
                            arcPath.lineTo(px, py)
                        }
                    } else {
                        penDown = false
                    }
                }
                drawPath(
                    path = arcPath,
                    color = palette.accent.copy(alpha = 0.24f),
                    style = Stroke(width = 4.0f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = arcPath,
                    color = palette.accent,
                    style = Stroke(width = 2.0f, cap = StrokeCap.Round)
                )
            }

            // 7. Crisp Airport Pins & Frosted IATA Pills
            val pillStyle = TextStyle(
                color = Color.White,
                fontSize = 9.5.sp,
                fontFamily = MonoFont,
                fontWeight = FontWeight.Bold
            )
            val pinsToShow = if (visitedAirports.isNotEmpty()) {
                visitedAirports.take(28).map { Triple(it.iata, it.lat, it.lon) }
            } else {
                // Default major global showcase pins when logbook is empty
                listOf(
                    Triple("TPE", 25.0777, 121.2328),
                    Triple("HND", 35.5523, 139.7797),
                    Triple("SIN", 1.3502, 103.9940),
                    Triple("LHR", 51.4706, -0.4619),
                    Triple("JFK", 40.6398, -73.7789),
                    Triple("SFO", 37.6190, -122.3748)
                )
            }

            for ((iata, lat, lon) in pinsToShow) {
                val (px, py, z) = project3D(lat, lon, 1.005f)
                if (z > 0.08) {
                    val alpha = (z * 1.4).toFloat().coerceIn(0.32f, 1f)
                    val pinColor = if (visitedAirports.isNotEmpty()) palette.accentSecondary else palette.accent
                    drawCircle(pinColor.copy(alpha = 0.24f * alpha), radius = 7.5f, center = Offset(px, py))
                    drawCircle(pinColor.copy(alpha = alpha), radius = 3.6f, center = Offset(px, py))
                    drawCircle(Color.White.copy(alpha = alpha * 0.9f), radius = 1.4f, center = Offset(px, py))

                    if (showLabels && interactive) {
                        val measured = textMeasurer.measure(iata, style = pillStyle)
                        val padH = 5f
                        val padV = 2f
                        val bx = px - measured.size.width / 2f - padH
                        val by = py - measured.size.height - 9f - padV
                        if (bx > 4f && bx + measured.size.width + padH * 2 < size.width - 4f && by > 4f) {
                            drawRoundRect(
                                color = Color(0xD6080C12),
                                topLeft = Offset(bx, by),
                                size = Size(measured.size.width + padH * 2, measured.size.height + padV * 2),
                                cornerRadius = CornerRadius(8f, 8f)
                            )
                            drawText(
                                textLayoutResult = measured,
                                topLeft = Offset(bx + padH, by + padV)
                            )
                        }
                    }
                }
            }

            // 8. Sharp sphere rim edge
            drawCircle(
                color = Color.White.copy(alpha = 0.24f),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = 1.25f)
            )
        }

        if (showControls && interactive) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(palette.glassBar)
                    .border(0.85.dp, palette.glassBorder, CircleShape)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { autoRotate = !autoRotate }) {
                    Icon(
                        imageVector = Icons.Rounded.Autorenew,
                        contentDescription = "Auto rotate",
                        tint = if (autoRotate) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { showLabels = !showLabels }) {
                    Icon(
                        imageVector = Icons.Rounded.Label,
                        contentDescription = "Toggle labels",
                        tint = if (showLabels) palette.accentSecondary else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { zoom = (zoom * 1.25f).coerceAtMost(2.2f) }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Zoom in",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = { zoom = (zoom / 1.25f).coerceAtLeast(0.75f) }) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Zoom out",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = {
                    rotLon = 121.5
                    rotLat = 22.0
                    velLon = 0.0
                    velLat = 0.0
                    zoom = 1.0f
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset view",
                        tint = palette.textPrimary,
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
