package com.example.ui.theme

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * UIKit-style subtle press scale with spring rebound & optional haptic tap.
 */
fun Modifier.iosPressClickable(
    enabled: Boolean = true,
    haptic: Boolean = true,
    scaleDown: Float = 0.972f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) scaleDown else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "iosPressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            if (haptic) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

/**
 * Organic Apple Liquid Glass translucent frosted surface (Waze Reimagined & Provit inspired):
 * - Generous 28dp organic corners (less boxy/rigid)
 * - Diagonal directional refractive rim highlight
 * - Warm luminous top-edge glass sheen
 */
@Composable
fun IosGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    elevated: Boolean = false,
    accentBorder: Color? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val bgTop = if (elevated) palette.glassElevated else palette.glassSurface
    val bgBot = if (elevated) palette.glassSurface.copy(alpha = 0.11f) else palette.glassSurface.copy(alpha = 0.055f)
    val rimBrush = if (accentBorder != null) {
        Brush.linearGradient(
            listOf(
                accentBorder.copy(alpha = 0.78f),
                Color.White.copy(alpha = 0.14f),
                accentBorder.copy(alpha = 0.44f)
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.38f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.24f)
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(bgTop, bgBot),
                    start = Offset(0f, 0f),
                    end = Offset(600f, 900f)
                )
            )
            .border(width = 1.dp, brush = rimBrush, shape = shape)
            .drawBehind {
                // Soft directional top-left specular glass refraction sheen
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.28f),
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.08f, 1.3f),
                    end = Offset(size.width * 0.88f, 1.3f),
                    strokeWidth = 1.6f
                )
            }
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * Soft monochrome circular icon medallion for cohesive Liquid Glass iconography.
 */
@Composable
fun LiquidIconCircle(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    tint: Color? = null,
    contentDescription: String? = null
) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.07f))
                )
            )
            .border(0.8.dp, Color.White.copy(alpha = 0.24f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: palette.textPrimary,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Unified monochrome Material Vector icon mapper for Focus Tags (replaces multicolor OS emojis!).
 */
fun focusTagVector(tagId: String, iconKey: String): ImageVector = when {
    iconKey == "auto_awesome" || iconKey == "✦" || tagId == "focus" -> Icons.Rounded.AutoAwesome
    iconKey == "school" || iconKey == "📖" || tagId == "study" -> Icons.Rounded.School
    iconKey == "code" || iconKey == "⌨" || tagId == "coding" -> Icons.Rounded.Code
    iconKey == "menu_book" || iconKey == "📚" || tagId == "read" -> Icons.Rounded.MenuBook
    iconKey == "edit_note" || iconKey == "✍" || tagId == "write" -> Icons.Rounded.EditNote
    iconKey == "work" || iconKey == "💼" || tagId == "work" -> Icons.Rounded.WorkOutline
    iconKey == "target" || iconKey == "🎯" -> Icons.Rounded.TrackChanges
    iconKey == "palette" || iconKey == "🎨" -> Icons.Rounded.Palette
    iconKey == "run" || iconKey == "🏃" -> Icons.Rounded.DirectionsRun
    iconKey == "music" || iconKey == "🎵" -> Icons.Rounded.MusicNote
    iconKey == "headphones" -> Icons.Rounded.Headphones
    iconKey == "coffee" -> Icons.Rounded.LocalCafe
    else -> Icons.Rounded.AutoAwesome
}

@Composable
fun FocusTagIcon(
    tagId: String,
    iconKey: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    size: Dp = 15.dp
) {
    val palette = LocalLiquidPalette.current
    Icon(
        imageVector = focusTagVector(tagId, iconKey),
        contentDescription = null,
        tint = tint ?: palette.textPrimary,
        modifier = modifier.size(size)
    )
}

/**
 * Apple HIG Inset Grouped Section container with subtle header kicker & frosted dividers.
 */
@Composable
fun IosGroupedSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalLiquidPalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                modifier = Modifier.padding(start = 16.dp, bottom = 7.dp)
            )
        }
        IosGlassCard(
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(0.dp),
            content = content
        )
    }
}

@Composable
fun IosInsetDivider(startPadding: Dp = 16.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startPadding),
        thickness = 0.65.dp,
        color = Color.White.copy(alpha = 0.12f)
    )
}

/**
 * Apple HIG Liquid Glass Capsule Segmented Control.
 */
@Composable
fun <T> IosSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.24f))
            .border(0.85.dp, palette.glassBorder, CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) Color.White.copy(alpha = 0.20f) else Color.Transparent,
                label = "segBg"
            )
            val txtColor by animateColorAsState(
                targetValue = if (isSelected) palette.textPrimary else palette.textSecondary,
                label = "segTxt"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .then(
                        if (isSelected) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                        else Modifier
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab
                    ) {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(value)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = txtColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Apple HIG Liquid Glass Pill Toggle Switch.
 */
@Composable
fun IosToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalLiquidPalette.current
    val haptic = LocalHapticFeedback.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.accent.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.16f),
        label = "iosToggleTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "iosToggleThumb"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Switch
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(trackColor)
                .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .offset(x = thumbOffset)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

/**
 * Tactile Codex-style Fat Liquid Glass Slider:
 * - Chunky 50dp frosted glass pill track with subtle detent ticks
 * - Warm color-shifting luminous fill gradient tailored to each of the 5 themes
 * - Crisp per-step haptic click vibration on drag & tap
 */
@Composable
fun LiquidGlassFatSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    stepSize: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    leadingLabel: String? = null,
    trailingLabel: String? = null,
    tickCount: Int = 8,
    fillColors: List<Color>? = null
) {
    val palette = LocalLiquidPalette.current
    val view = LocalView.current
    var trackWidthPx by remember { mutableFloatStateOf(1f) }

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "fatSliderFrac"
    )

    val startCol = fillColors?.firstOrNull() ?: palette.sliderLow
    val midCol = fillColors?.getOrNull(1) ?: palette.sliderMid
    val endCol = fillColors?.lastOrNull() ?: palette.sliderHigh

    val activeTipColor = remember(animatedFraction, startCol, midCol, endCol) {
        if (animatedFraction < 0.5f) {
            lerp(startCol, midCol, animatedFraction * 2f)
        } else {
            lerp(midCol, endCol, (animatedFraction - 0.5f) * 2f)
        }
    }

    var lastSnapped by remember(valueRange) { mutableFloatStateOf(value) }

    fun updateFromX(xPx: Float) {
        val rawFrac = (xPx / trackWidthPx).coerceIn(0f, 1f)
        val rawVal = valueRange.start + rawFrac * span
        val snapped = if (stepSize > 0f) {
            (valueRange.start + ((rawVal - valueRange.start) / stepSize).roundToInt() * stepSize)
                .coerceIn(valueRange.start, valueRange.endInclusive)
        } else {
            rawVal.coerceIn(valueRange.start, valueRange.endInclusive)
        }
        if (snapped != lastSnapped) {
            lastSnapped = snapped
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onValueChange(snapped)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.26f))
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.10f))
                ),
                shape = CircleShape
            )
            .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(valueRange, stepSize) {
                detectTapGestures { offset -> updateFromX(offset.x) }
            }
            .pointerInput(valueRange, stepSize) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> updateFromX(offset.x) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        updateFromX(change.position.x)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 4.dp.toPx()
            val innerH = size.height - pad * 2
            val innerW = size.width - pad * 2
            val minFillW = innerH.coerceAtMost(innerW)
            val fillW = (minFillW + (innerW - minFillW) * animatedFraction).coerceIn(minFillW, innerW)
            val cr = innerH / 2f

            // Subtle detent tick dots along track
            if (tickCount > 1) {
                for (i in 1 until tickCount) {
                    val tx = pad + (innerW * i / tickCount)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f),
                        radius = 2.dp.toPx(),
                        center = Offset(tx, size.height / 2f)
                    )
                }
            }

            // Luminous warm gradient fill capsule
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        startCol.copy(alpha = 0.80f),
                        activeTipColor.copy(alpha = 0.96f)
                    ),
                    startX = pad,
                    endX = pad + fillW
                ),
                topLeft = Offset(pad, pad),
                size = Size(fillW, innerH),
                cornerRadius = CornerRadius(cr, cr)
            )

            // Top specular glass highlight along filled capsule
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.36f), Color.Transparent),
                    startY = pad,
                    endY = pad + innerH * 0.46f
                ),
                topLeft = Offset(pad, pad),
                size = Size(fillW, innerH * 0.46f),
                cornerRadius = CornerRadius(cr, cr)
            )

            // Tactile luminous lens thumb inside tip of filled bar
            val thumbCenterX = pad + fillW - (innerH / 2f)
            drawCircle(
                color = Color.White.copy(alpha = 0.96f),
                radius = (innerH * 0.36f),
                center = Offset(thumbCenterX, size.height / 2f)
            )
            drawCircle(
                color = activeTipColor,
                radius = (innerH * 0.12f),
                center = Offset(thumbCenterX, size.height / 2f)
            )
        }

        if (!leadingLabel.isNullOrBlank() || !trailingLabel.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (animatedFraction > 0.26f) {
                    Text(
                        text = leadingLabel.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accentOnFill.copy(alpha = 0.92f)
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Text(
                    text = trailingLabel.orEmpty(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = if (animatedFraction > 0.82f) palette.accentOnFill else palette.textPrimary
                )
            }
        }
    }
}

/**
 * Soft frosted Liquid Glass capsule badge.
 */
@Composable
fun IosBadgePill(
    text: String,
    color: Color? = null,
    background: Color? = null,
    modifier: Modifier = Modifier,
    mono: Boolean = false
) {
    val palette = LocalLiquidPalette.current
    val fg = color ?: palette.accent
    val bg = background ?: fg.copy(alpha = 0.16f)
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(0.75.dp, fg.copy(alpha = 0.30f), CircleShape)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = if (mono) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Warm organic 3-orb Liquid Glass ambient gradient mesh backdrop (matching Image 2 & Waze Liquid Glass).
 */
@Composable
fun CockpitBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(palette.bgTop, palette.bgMid, palette.bgBottom)
                )
            )
            .drawBehind {
                // Upper-left warm ambient orb
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.ambientGlowA, Color.Transparent),
                        center = Offset(size.width * 0.14f, size.height * 0.06f),
                        radius = size.width * 0.85f
                    )
                )
                // Upper-right secondary warm mesh orb
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.ambientGlowB, Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.14f),
                        radius = size.width * 0.82f
                    )
                )
                // Lower warm luminous bounce orb behind floating glass cards
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.ambientGlowC, Color.Transparent),
                        center = Offset(size.width * 0.65f, size.height * 0.82f),
                        radius = size.width * 0.90f
                    )
                )
            },
        content = content
    )
}

@Composable
fun IosSheetGrabber(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(4.5.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.30f))
        )
    }
}

@Composable
fun IosPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color? = null,
    contentColor: Color? = null,
    shape: Shape = CircleShape,
    leading: (@Composable () -> Unit)? = null
) {
    val palette = LocalLiquidPalette.current
    val resolvedBg = containerColor ?: palette.accent
    val resolvedFg = contentColor ?: palette.accentOnFill
    val bg = if (enabled) resolvedBg else resolvedBg.copy(alpha = 0.35f)
    Box(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(shape)
            .background(
                if (enabled && containerColor == null) {
                    Brush.horizontalGradient(listOf(palette.accent, palette.accentSecondary))
                } else {
                    Brush.horizontalGradient(listOf(bg, bg))
                }
            )
            .border(0.9.dp, Color.White.copy(alpha = if (enabled) 0.34f else 0.08f), shape)
            .iosPressClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leading != null) leading()
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = if (enabled) resolvedFg else resolvedFg.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
