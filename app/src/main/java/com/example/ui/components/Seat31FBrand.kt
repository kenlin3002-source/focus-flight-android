package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.BarlowFontFamily
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Locked Brand Identity V1 colors (docs/BRAND_IDENTITY_V1.md). */
val Seat31FObsidian = Color(0xFF0D0F14)
val Seat31FInk = Color(0xFFFAF7F4)
val Seat31FPeach = Color(0xFFF2AD84)

private val GeometricEase = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

/**
 * Option C minimalist cabin window mark inside its obsidian tile (or bare vector).
 */
@Composable
fun Seat31FLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    showTile: Boolean = true
) {
    val palette = LocalLiquidPalette.current
    if (!showTile) {
        Image(
            painter = painterResource(id = R.drawable.ic_seat31f_mark),
            contentDescription = "Seat 31F",
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
        return
    }

    val shape = RoundedCornerShape(size * 0.28f)
    val borderColor = if (palette.isDark) {
        Seat31FInk.copy(alpha = 0.14f)
    } else {
        Seat31FObsidian.copy(alpha = 0.12f)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Seat31FObsidian)
            .border(0.75.dp, borderColor, shape)
            .padding(size * 0.04f),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_seat31f_mark),
            contentDescription = "Seat 31F",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Locked T5 Barlow + Touch A wordmark:
 * `SEAT` (Regular 400, 52%) + thin 1.5dp sunset-peach vertical rule (78%) + `31F` (SemiBold 600, 100%)
 * All-caps with +0.16em tracking; monochrome ink keeps focus on the single peach dot in the mark.
 */
@Composable
fun Seat31FWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 17.sp,
    inkColor: Color = LocalLiquidPalette.current.textPrimary,
    dividerColor: Color = if (LocalLiquidPalette.current.isDark) Seat31FPeach else LocalLiquidPalette.current.accent
) {
    val dividerHeight = with(LocalDensity.current) { (fontSize * 0.78f).toDp() }
    val gap = (fontSize.value * 0.44f).dp

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Seat 31F"
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap)
    ) {
        Text(
            text = "SEAT",
            fontFamily = BarlowFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = fontSize,
            letterSpacing = 0.16.em,
            color = inkColor.copy(alpha = 0.52f),
            maxLines = 1,
            softWrap = false
        )
        Box(
            modifier = Modifier
                .width(1.5.dp)
                .height(dividerHeight)
                .background(dividerColor.copy(alpha = 0.78f))
        )
        Text(
            text = "31F",
            fontFamily = BarlowFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            letterSpacing = 0.16.em,
            color = inkColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Native Jetpack Compose ~1.45s pure-geometry launch experience (ENTING STUDIO v3 discipline:
 * pure geometric motion, zero audio, zero ripple circles, zero residual glow).
 * Seamlessly continues from the `#0D0F14` Android 12+ system splash and fades into the main app
 * once both the choreography finishes and offline aviation charts are loaded.
 */
@Composable
fun Seat31FLaunchOverlay(
    isLoadingDb: Boolean,
    onAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotScale = remember { Animatable(0f) }
    val dashProgress = remember { Animatable(0f) }
    val frameProgress = remember { Animatable(0f) }
    val chevronProgress = remember { Animatable(0f) }
    val chevronOffset = remember { Animatable(10f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val wordmarkShift = remember { Animatable(8f) }
    val studioAlpha = remember { Animatable(0f) }

    var minSequenceDone by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // Phase 1: Peach F seat dot settles + D/E subtle dash draws (0 - 340ms)
        launch {
            dotScale.animateTo(1f, animationSpec = tween(260, easing = GeometricEase))
        }
        launch {
            delay(70)
            dashProgress.animateTo(1f, animationSpec = tween(260, easing = GeometricEase))
        }
        // Phase 2: Cabin window frame crisply traces (180 - 760ms)
        launch {
            delay(180)
            frameProgress.animateTo(1f, animationSpec = tween(580, easing = GeometricEase))
        }
        // Phase 3: Ascending chevron rises & locks (500 - 940ms)
        launch {
            delay(500)
            launch {
                chevronProgress.animateTo(1f, animationSpec = tween(420, easing = GeometricEase))
            }
            launch {
                chevronOffset.animateTo(0f, animationSpec = tween(440, easing = GeometricEase))
            }
        }
        // Phase 4: SEAT | 31F wordmark & quiet ENTING STUDIO signature (760 - 1180ms)
        launch {
            delay(760)
            launch { wordmarkAlpha.animateTo(1f, animationSpec = tween(360, easing = GeometricEase)) }
            launch { wordmarkShift.animateTo(0f, animationSpec = tween(380, easing = GeometricEase)) }
        }
        launch {
            delay(860)
            studioAlpha.animateTo(1f, animationSpec = tween(340, easing = GeometricEase))
        }

        delay(1420)
        minSequenceDone = true
    }

    LaunchedEffect(minSequenceDone, isLoadingDb) {
        if (minSequenceDone && !isLoadingDb) {
            onAnimationFinished()
        }
    }

    Seat31FLaunchCanvasContent(
        dotScale = dotScale.value,
        dashProgress = dashProgress.value,
        frameProgress = frameProgress.value,
        chevronProgress = chevronProgress.value,
        chevronOffset = chevronOffset.value,
        wordmarkAlpha = wordmarkAlpha.value,
        wordmarkShift = wordmarkShift.value,
        studioAlpha = studioAlpha.value,
        modifier = modifier
    )
}

@Composable
internal fun Seat31FLaunchCanvasContent(
    dotScale: Float,
    dashProgress: Float,
    frameProgress: Float,
    chevronProgress: Float,
    chevronOffset: Float,
    wordmarkAlpha: Float,
    wordmarkShift: Float,
    studioAlpha: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Seat31FObsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(modifier = Modifier.size(132.dp)) {
                val scale = size.minDimension / 200f
                val strokePx = 11f * scale

                // 1. Cabin window frame path traced cleanly with PathMeasure
                if (frameProgress > 0f) {
                    val fullWindowPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                rect = Rect(
                                    left = 48f * scale,
                                    top = 32f * scale,
                                    right = 152f * scale,
                                    bottom = 168f * scale
                                ),
                                cornerRadius = CornerRadius(38f * scale, 38f * scale)
                            )
                        )
                    }
                    val drawnWindow = Path()
                    val measure = PathMeasure().apply { setPath(fullWindowPath, forceClosed = true) }
                    measure.getSegment(0f, measure.length * frameProgress.coerceIn(0f, 1f), drawnWindow, true)
                    drawPath(
                        path = drawnWindow,
                        color = Seat31FInk,
                        style = Stroke(
                            width = strokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // 2. Ascending flight chevron ∧
                if (chevronProgress > 0f) {
                    val dy = chevronOffset * scale
                    val fullChevron = Path().apply {
                        moveTo(76f * scale, 104f * scale + dy)
                        lineTo(100f * scale, 66f * scale + dy)
                        lineTo(124f * scale, 104f * scale + dy)
                    }
                    val drawnChevron = Path()
                    val measure = PathMeasure().apply { setPath(fullChevron, forceClosed = false) }
                    measure.getSegment(0f, measure.length * chevronProgress.coerceIn(0f, 1f), drawnChevron, true)
                    drawPath(
                        path = drawnChevron,
                        color = Seat31FInk.copy(alpha = chevronProgress.coerceIn(0f, 1f)),
                        style = Stroke(
                            width = strokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                // 3. Subtle D/E seats dash
                if (dashProgress > 0f) {
                    val startX = 72f * scale
                    val endX = (72f + (105f - 72f) * dashProgress.coerceIn(0f, 1f)) * scale
                    val y = 134f * scale
                    drawLine(
                        color = Seat31FInk.copy(alpha = 0.32f * dashProgress.coerceIn(0f, 1f)),
                        start = Offset(startX, y),
                        end = Offset(endX, y),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                }

                // 4. Signature sunset-peach window seat dot (Seat 31F)
                if (dotScale > 0f) {
                    drawCircle(
                        color = Seat31FPeach,
                        radius = 6.5f * scale * dotScale.coerceIn(0f, 1f),
                        center = Offset(127f * scale, 134f * scale)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Seat31FWordmark(
                fontSize = 20.sp,
                inkColor = Seat31FInk,
                dividerColor = Seat31FPeach,
                modifier = Modifier.graphicsLayer {
                    alpha = wordmarkAlpha
                    translationY = wordmarkShift * density
                }
            )
        }

        // Quiet bottom ENTING STUDIO signature
        Text(
            text = "ENTING STUDIO",
            fontFamily = MonoFont,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            letterSpacing = 0.24.em,
            color = Seat31FInk.copy(alpha = 0.42f * studioAlpha),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        )
    }
}
