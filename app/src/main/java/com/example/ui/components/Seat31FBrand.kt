package com.example.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.BarlowFontFamily
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Locked Brand Identity V1 colors (docs/BRAND_IDENTITY_V1.md & Issue #7 / #15). */
val Seat31FObsidian = Color(0xFF0D0F14)
val Seat31FInk = Color(0xFFFAF7F4)
val Seat31FPeach = Color(0xFFF2AD84)
val Seat31FPeachLight = Color(0xFFD46E3C)

private const val MODE2_MIN_DURATION_SEC = 1.15f
private const val EXIT_A_DURATION_MS = 560
private const val REDUCED_MOTION_FADE_MS = 180

private fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)
private fun segment(value: Float, start: Float, end: Float): Float =
    if (end <= start) 1f else clamp01((value - start) / (end - start))

private fun lerpFloat(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction

private fun easeOutCubic(x: Float): Float = 1f - (1f - clamp01(x)).pow(3)
private fun easeOutQuart(x: Float): Float = 1f - (1f - clamp01(x)).pow(4)

/** Returns true when system accessibility disables animator duration (`ANIMATOR_DURATION_SCALE == 0f`). */
fun isSystemAnimatorDisabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) == 0f
}.getOrDefault(false)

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
 * Locked T5 Barlow + Touch A wordmark (Issue #7):
 * `SEAT` (Regular 400, 52%) + thin 1.5dp rounded sunset-peach vertical rule (62% height, 78% alpha)
 * + `31F` (SemiBold 600, 100%).
 * All-caps with +0.16em tracking; monochrome ink keeps focus on the single peach dot in the mark.
 */
@Composable
fun Seat31FWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 17.sp,
    inkColor: Color = LocalLiquidPalette.current.textPrimary,
    dividerColor: Color = if (LocalLiquidPalette.current.isDark) Seat31FPeach else Seat31FPeachLight,
    dividerScaleYProvider: (() -> Float)? = null
) {
    val dividerHeight = with(LocalDensity.current) { (fontSize * 0.62f).toDp() }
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
                .graphicsLayer {
                    scaleY = dividerScaleYProvider?.invoke()?.coerceIn(0f, 1f) ?: 1f
                }
                .clip(RoundedCornerShape(1.dp))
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
 * Horizontal `[E] ENTING STUDIO` studio signature for the launch screen footer (58% opacity).
 */
@Composable
internal fun Seat31FStudioFooter(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "ENTING STUDIO"
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .height(14.dp)
                .aspectRatio(74f / 88f)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_enting_studio_mark),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(Seat31FInk),
                modifier = Modifier.matchParentSize()
            )
            Image(
                painter = painterResource(id = R.drawable.ic_enting_studio_mark_accent),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(Seat31FPeach),
                modifier = Modifier.matchParentSize()
            )
        }
        Text(
            text = "ENTING STUDIO",
            fontFamily = MonoFont,
            fontWeight = FontWeight.Medium,
            fontSize = 10.5.sp,
            letterSpacing = 0.24.em,
            color = Seat31FInk,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * GPU-friendly alpha & translation helper for the main app content underneath during Exit A.
 * Read strictly inside `Modifier.graphicsLayer` so Exit A runs with zero recompositions at 60fps.
 */
fun mainContentExitAlpha(exitProgress: Float, isReducedMotion: Boolean): Float {
    if (isReducedMotion) return 1f
    return easeOutQuart(segment(exitProgress, 0.26f, 1.0f))
}

fun mainContentExitTranslationY(exitProgress: Float, maxShiftPx: Float, isReducedMotion: Boolean): Float {
    if (isReducedMotion) return 0f
    val p = easeOutQuart(segment(exitProgress, 0.26f, 1.0f))
    return lerpFloat(maxShiftPx, 0f, p)
}

/**
 * Keeps the real FocusTopBar icon hidden while the hero Option C logo is mid-flight, then
 * seamlessly hands off at the final landing frames (`0.84 -> 0.94`).
 */
fun topBarLogoHandoffAlpha(
    isLaunchActive: Boolean,
    exitProgress: Float,
    hasTargetBounds: Boolean,
    isReducedMotion: Boolean
): Float {
    if (!isLaunchActive || isReducedMotion || !hasTargetBounds) return 1f
    return segment(exitProgress, 0.84f, 0.94f)
}

/**
 * Native 60fps Jetpack Compose launch experience implementing Issue #7 (**Mode 2 × Exit A**):
 * - Pure `#0D0F14` solid backdrop (zero blur, zero glow, zero ripples, zero audio).
 * - **Mode 2 (`0.0s–0.85s`)**: Seamless handoff from Android 12+ static Option C splash;
 *   chevron `∧` gently lifts & locks (`0.15–0.65s`), peach `F` dot pops (`1.0 -> 1.24 -> 1.0`),
 *   `SEAT | 31F` rises cleanly from horizontal clip mask with midpoint divider expansion,
 *   and `[E] ENTING STUDIO` fades in at 58% opacity above the navigation bar.
 * - **Slow-device standby (`> 1.15s` while `isLoadingDb == true`)**: Zero spinner; only the
 *   peach `F` dot gently breathes (`1.0 <-> 1.16`) until offline charts finish loading.
 * - **Exit A (`560ms`, GPU `graphicsLayer` only)**: Text/footer exit (`0–180ms`), backdrop clears,
 *   central Option C logo flies & scales smoothly (`FastOutSlowInEasing`) into `targetIconBounds`
 *   in `FocusTopBar`, while the pre-measured main screen rises gently underneath.
 * - **Reduced-motion fallback**: When `ANIMATOR_DURATION_SCALE == 0f`, skips flight and runs a
 *   clean `180ms` fade-out once `!isLoadingDb`.
 */
@Composable
fun Seat31FLaunchOverlay(
    isLoadingDb: Boolean,
    targetIconBoundsProvider: () -> Rect?,
    exitProgressAnimatable: Animatable<Float, *>,
    isReducedMotion: Boolean,
    onAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestIsLoadingDb by rememberUpdatedState(isLoadingDb)
    val latestOnFinished by rememberUpdatedState(onAnimationFinished)

    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val elapsedSec = remember { mutableFloatStateOf(0f) }
    var isExiting by remember { mutableStateOf(false) }

    LaunchedEffect(isReducedMotion) {
        if (isReducedMotion) {
            elapsedSec.floatValue = MODE2_MIN_DURATION_SEC
            while (latestIsLoadingDb) {
                withFrameNanos { }
            }
            // Allow 1 frame for underlying main UI to finish first layout before fading out
            withFrameNanos { }
            isExiting = true
            exitProgressAnimatable.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = REDUCED_MOTION_FADE_MS, easing = LinearEasing)
            )
            latestOnFinished()
            return@LaunchedEffect
        }

        // Mode 2 opening + slow-device standby driven by frame clock (zero recompositions)
        val startNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val sec = ((now - startNanos) / 1_000_000_000.0).toFloat().coerceAtLeast(0f)
            elapsedSec.floatValue = sec
            if (sec >= MODE2_MIN_DURATION_SEC && !latestIsLoadingDb && rootSize.width > 0) {
                break
            }
        }

        // Wait one frame after !isLoadingDb so main UI underneath is measured & top-bar bounds are settled
        withFrameNanos { }
        isExiting = true
        exitProgressAnimatable.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = EXIT_A_DURATION_MS, easing = LinearEasing)
        )
        latestOnFinished()
    }

    Seat31FLaunchCanvasContent(
        elapsedSecProvider = { elapsedSec.floatValue },
        exitProgressProvider = { exitProgressAnimatable.value },
        isExitingProvider = { isExiting },
        isWaitingForDbProvider = { !isExiting && elapsedSec.floatValue >= MODE2_MIN_DURATION_SEC && latestIsLoadingDb },
        targetIconBoundsProvider = targetIconBoundsProvider,
        rootSize = rootSize,
        isReducedMotion = isReducedMotion,
        onRootSizeChanged = { rootSize = it },
        modifier = modifier
    )
}

@Composable
internal fun Seat31FLaunchCanvasContent(
    elapsedSecProvider: () -> Float,
    exitProgressProvider: () -> Float,
    isExitingProvider: () -> Boolean,
    isWaitingForDbProvider: () -> Boolean,
    targetIconBoundsProvider: () -> Rect?,
    rootSize: IntSize,
    isReducedMotion: Boolean,
    onRootSizeChanged: (IntSize) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val heroSize = 112.dp
    val heroSizePx = with(density) { heroSize.toPx() }
    val wordmarkGapPx = with(density) { 20.dp.toPx() }
    val wordmarkRisePx = with(density) { 26.dp.toPx() }
    val exitTextDriftPx = with(density) { 10.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged(onRootSizeChanged)
    ) {
        // 1. Pure solid #0D0F14 backdrop (fades cleanly via GPU graphicsLayer during Exit A)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = exitProgressProvider()
                    alpha = when {
                        p <= 0f -> 1f
                        isReducedMotion -> 1f - easeOutCubic(p)
                        else -> 1f - easeOutCubic(segment(p, 0.18f, 0.76f))
                    }
                }
                .background(Seat31FObsidian)
        )

        // 2. SEAT | 31F wordmark positioned 20dp below the 43%-height hero logo, rising from horizontal clip mask
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    val h = if (rootSize.height > 0) rootSize.height.toFloat() else size.height
                    val restCenterY = h * 0.43f
                    val p = exitProgressProvider()
                    val textOut = when {
                        p <= 0f -> 1f
                        isReducedMotion -> 1f - easeOutCubic(p)
                        else -> 1f - easeOutCubic(segment(p, 0f, 0.32f))
                    }
                    val exitShift = if (isReducedMotion) 0f else lerpFloat(0f, -exitTextDriftPx, 1f - textOut)
                    translationY = restCenterY + heroSizePx * 0.5f + wordmarkGapPx + exitShift
                    alpha = textOut
                }
                .clipToBounds()
                .padding(vertical = 2.dp)
        ) {
            Seat31FWordmark(
                fontSize = 20.sp,
                inkColor = Seat31FInk,
                dividerColor = Seat31FPeach,
                dividerScaleYProvider = {
                    if (isReducedMotion) 1f else easeOutQuart(segment(elapsedSecProvider(), 0.36f, 0.70f))
                },
                modifier = Modifier.graphicsLayer {
                    if (isReducedMotion) {
                        alpha = 1f
                        translationY = 0f
                    } else {
                        val wmP = segment(elapsedSecProvider(), 0.30f, 0.75f)
                        val wmEase = easeOutQuart(wmP)
                        translationY = lerpFloat(wordmarkRisePx, 0f, wmEase)
                        alpha = (wmP * 1.6f).coerceIn(0f, 1f)
                    }
                }
            )
        }

        // 3. Quiet 58%-opacity horizontal [E] ENTING STUDIO signature above navigation bar
        Seat31FStudioFooter(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 32.dp)
                .graphicsLayer {
                    val baseAlpha = if (isReducedMotion) {
                        0.58f
                    } else {
                        0.58f * easeOutCubic(segment(elapsedSecProvider(), 0.42f, 0.85f))
                    }
                    val p = exitProgressProvider()
                    val exitFade = when {
                        p <= 0f -> 1f
                        isReducedMotion -> 1f - easeOutCubic(p)
                        else -> 1f - easeOutCubic(segment(p, 0f, 0.32f))
                    }
                    alpha = baseAlpha * exitFade
                    translationY = if (isReducedMotion) 0f else lerpFloat(0f, -6.dp.toPx(), 1f - exitFade)
                }
        )

        // 4. Hero Option C Cabin Window Logo — positioned & flown strictly via GPU graphicsLayer
        Box(
            modifier = Modifier
                .size(heroSize)
                .graphicsLayer {
                    val w = if (rootSize.width > 0) rootSize.width.toFloat() else heroSizePx
                    val h = if (rootSize.height > 0) rootSize.height.toFloat() else heroSizePx * 3f
                    val restCx = w * 0.5f
                    val restCy = h * 0.43f

                    val p = exitProgressProvider()
                    val target = targetIconBoundsProvider()

                    if (p <= 0f) {
                        translationX = restCx - heroSizePx * 0.5f
                        translationY = restCy - heroSizePx * 0.5f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = 1f
                    } else if (isReducedMotion || target == null) {
                        translationX = restCx - heroSizePx * 0.5f
                        translationY = restCy - heroSizePx * 0.5f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = 1f - easeOutCubic(p)
                    } else {
                        val fly = FastOutSlowInEasing.transform(segment(p, 0.08f, 0.90f))
                        val targetCx = target.center.x
                        val targetCy = target.center.y
                        val targetScale = (target.width / heroSizePx).coerceIn(0.15f, 1.5f)

                        val curCx = lerpFloat(restCx, targetCx, fly)
                        val curCy = lerpFloat(restCy, targetCy, fly)
                        val curScale = lerpFloat(1f, targetScale, fly)

                        translationX = curCx - heroSizePx * 0.5f
                        translationY = curCy - heroSizePx * 0.5f
                        scaleX = curScale
                        scaleY = curScale
                        // Smooth micro-crossfade at landing so handoff to FocusTopBar icon is seamless
                        alpha = 1f - segment(p, 0.86f, 0.96f)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = exitProgressProvider()
                val tileAlpha = if (!isReducedMotion && p > 0f && targetIconBoundsProvider() != null) {
                    easeOutCubic(segment(p, 0.12f, 0.48f))
                } else {
                    0f
                }
                if (tileAlpha > 0.005f) {
                    val tileRadius = size.minDimension * 0.28f
                    drawRoundRect(
                        color = Seat31FObsidian.copy(alpha = tileAlpha),
                        cornerRadius = CornerRadius(tileRadius, tileRadius)
                    )
                    drawRoundRect(
                        color = Seat31FInk.copy(alpha = 0.14f * tileAlpha),
                        cornerRadius = CornerRadius(tileRadius, tileRadius),
                        style = Stroke(width = 1.5f)
                    )
                }

                // Match Seat31FLogoMark's 4% inner padding so the flying vector aligns pixel-exact on landing
                val pad = size.minDimension * 0.04f
                val innerSize = size.minDimension - pad * 2f
                val scale = innerSize / 200f
                val ox = pad
                val oy = pad
                val strokePx = 11f * scale
                val t = elapsedSecProvider()
                val exiting = isExitingProvider()
                val waiting = isWaitingForDbProvider()

                // Mode 2 opening: in-place chevron cruise lift (0.15s - 0.65s) + peach F pop (0.22s - 0.62s)
                val liftWave = if (isReducedMotion) 0f else sin(segment(t, 0.15f, 0.65f) * PI).toFloat()
                val dotPop = if (isReducedMotion) 1f else 1f + 0.24f * sin(segment(t, 0.22f, 0.62f) * PI).toFloat()

                // Slow-device standby: C1-continuous gentle peach dot breathing (1.0 <-> 1.16)
                val dotBreath = if (!isReducedMotion && waiting && !exiting) {
                    val waitSec = (t - MODE2_MIN_DURATION_SEC).coerceAtLeast(0f)
                    1f + 0.08f * (1f - cos(waitSec * 4.6f))
                } else {
                    1f
                }

                // 1. Minimalist cabin window frame (rect x=48, y=32, w=104, h=136, rx=38)
                drawRoundRect(
                    color = Seat31FInk,
                    topLeft = Offset(ox + 48f * scale, oy + 32f * scale),
                    size = Size(104f * scale, 136f * scale),
                    cornerRadius = CornerRadius(38f * scale, 38f * scale),
                    style = Stroke(
                        width = strokePx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // 2. Ascending flight chevron ∧ (lifts gently in-place then settles back)
                val chevronDy = -10f * liftWave * scale
                val chevronPath = Path().apply {
                    moveTo(ox + 76f * scale, oy + 104f * scale + chevronDy)
                    lineTo(ox + 100f * scale, oy + 66f * scale + chevronDy)
                    lineTo(ox + 124f * scale, oy + 104f * scale + chevronDy)
                }
                drawPath(
                    path = chevronPath,
                    color = Seat31FInk,
                    style = Stroke(
                        width = strokePx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // 3. Subtle D/E seats dash (32% opacity)
                drawLine(
                    color = Seat31FInk.copy(alpha = 0.32f),
                    start = Offset(ox + 72f * scale, oy + 134f * scale),
                    end = Offset(ox + 105f * scale, oy + 134f * scale),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )

                // 4. Signature sunset-peach window seat dot (Seat 31F)
                drawCircle(
                    color = Seat31FPeach,
                    radius = 6.5f * scale * dotPop * dotBreath,
                    center = Offset(ox + 127f * scale, oy + 134f * scale)
                )
            }
        }
    }
}
