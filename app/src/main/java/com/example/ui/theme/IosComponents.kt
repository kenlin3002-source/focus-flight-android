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
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.LocalDensity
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
 * UIKit-style spring press feedback with gentle tactile response.
 */
fun Modifier.iosPressClickable(
    enabled: Boolean = true,
    haptic: Boolean = true,
    scaleDown: Float = 0.974f,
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
 * Mature iOS 26 Liquid Glass container (Waze / liquidglassdesign.com inspired):
 * - Organic 26dp corners with depth-aware shadow in Light mode & translucent specular sheen in Dark mode
 * - Ultra-subtle directional rim light (no harsh box borders)
 * - Designed so inner elements stay borderless tonal surfaces
 */
@Composable
fun IosGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = DsRadius.lg,
    elevated: Boolean = false,
    accentBorder: Color? = null,
    contentPadding: PaddingValues = PaddingValues(DsSpacing.lg),
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val bgTop = if (elevated) palette.glassElevated else palette.glassSurface
    val bgBot = if (palette.isDark) {
        if (elevated) palette.glassSurface.copy(alpha = 0.11f) else palette.glassSurface.copy(alpha = 0.065f)
    } else {
        if (elevated) palette.glassSurface.copy(alpha = 0.88f) else palette.glassSurface.copy(alpha = 0.72f)
    }

    val rimBrush = if (accentBorder != null) {
        Brush.linearGradient(
            listOf(
                accentBorder.copy(alpha = 0.60f),
                palette.glassRimMid,
                accentBorder.copy(alpha = 0.28f)
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                palette.glassRimStart,
                palette.glassRimMid,
                palette.glassRimEnd
            )
        )
    }

    val elevationModifier = if (!palette.isDark) {
        Modifier.shadow(
            elevation = if (elevated) 10.dp else 4.dp,
            shape = shape,
            ambientColor = Color(0x16241B14),
            spotColor = Color(0x1C241B14)
        )
    } else Modifier

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(elevationModifier)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(bgTop, bgBot),
                    start = Offset(0f, 0f),
                    end = Offset(550f, 880f)
                )
            )
            .border(width = 0.75.dp, brush = rimBrush, shape = shape)
            .drawBehind {
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            palette.glassHighlight.copy(alpha = if (palette.isDark) 0.24f else 0.75f),
                            palette.glassHighlight.copy(alpha = if (palette.isDark) 0.08f else 0.25f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(size.width * 0.10f, 1.dp.toPx()),
                    end = Offset(size.width * 0.88f, 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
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
 * Borderless tonal inner surface for elements placed inside IosGlassCard
 * (eliminates boxy card-in-card borders; shows soft accent ring only when selected).
 */
@Composable
fun LiquidTonalSurface(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accentColor: Color? = null,
    cornerRadius: Dp = DsRadius.md,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = DsSpacing.md, vertical = DsSpacing.sm),
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val accent = accentColor ?: palette.accent
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = if (palette.isDark) 0.18f else 0.13f) else palette.tonalFill,
        label = "tonalBg"
    )
    val borderMod = if (selected) {
        Modifier.border(1.dp, accent.copy(alpha = if (palette.isDark) 0.58f else 0.45f), shape)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(borderMod)
            .then(if (onClick != null) Modifier.iosPressClickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Unified frosted Liquid Glass Modal Sheet wrapper (high opacity so underlying screen text NEVER bleeds through).
 */
@Composable
fun IosGlassSheetSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(topStart = DsRadius.sheet, topEnd = DsRadius.sheet)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        palette.sheetBg.copy(alpha = 0.96f),
                        palette.sheetBg.copy(alpha = 0.99f)
                    )
                )
            )
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        palette.glassRimStart,
                        palette.glassRimMid,
                        Color.Transparent
                    )
                ),
                shape = shape
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            content = content
        )
    }
}

/**
 * Monochrome circular icon medallion.
 */
@Composable
fun LiquidIconCircle(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    tint: Color? = null,
    backgroundColor: Color? = null,
    contentDescription: String? = null
) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(backgroundColor ?: palette.tonalFill),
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
 * Crisp monochrome vector airplane icon (replaces Unicode ✈ which renders as color emoji on some OEMs).
 */
@Composable
fun PlaneVectorIcon(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    size: Dp = 15.dp,
    rotationDeg: Float = 90f
) {
    val palette = LocalLiquidPalette.current
    Icon(
        imageVector = Icons.Rounded.Flight,
        contentDescription = null,
        tint = tint ?: palette.textPrimary,
        modifier = modifier
            .size(size)
            .graphicsLayer { rotationZ = rotationDeg }
    )
}

/**
 * Unified thin-stroke monochrome SF-Symbol-inspired icon mapper for Focus Tags.
 * Supports all Android keys AND all Web v3.2 emoji keys (🎯 📚 💻 📖 ✍️ 💼 🎨 🎧 🧠 🏋️).
 */
fun focusTagVector(tagId: String, iconKey: String): ImageVector {
    val k = iconKey.replace("\uFE0F", "").trim()
    return when {
        k == "target" || k == "🎯" || k == "auto_awesome" || k == "✦" -> Icons.Outlined.TrackChanges
        k == "school" || k == "📚" -> Icons.Outlined.School
        k == "code" || k == "💻" || k == "⌨" -> Icons.Outlined.Code
        k == "menu_book" || k == "📖" -> Icons.AutoMirrored.Outlined.MenuBook
        k == "edit_note" || k == "✍" -> Icons.Outlined.Edit
        k == "work" || k == "💼" -> Icons.Outlined.WorkOutline
        k == "palette" || k == "🎨" -> Icons.Outlined.Palette
        k == "headphones" || k == "🎧" -> Icons.Outlined.Headphones
        k == "brain" || k == "🧠" -> Icons.Outlined.Psychology
        k == "run" || k == "🏋" || k == "🏃" -> Icons.Outlined.FitnessCenter
        k == "music" || k == "🎵" -> Icons.Outlined.MusicNote
        k == "coffee" -> Icons.Outlined.LocalCafe
        else -> when (tagId) {
            "focus" -> Icons.Outlined.TrackChanges
            "study" -> Icons.Outlined.School
            "coding" -> Icons.Outlined.Code
            "read" -> Icons.AutoMirrored.Outlined.MenuBook
            "write" -> Icons.Outlined.Edit
            "work" -> Icons.Outlined.WorkOutline
            else -> Icons.Outlined.TrackChanges
        }
    }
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
 * Apple HIG Inset Grouped Section container.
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
                modifier = Modifier.padding(start = 14.dp, bottom = 7.dp)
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
    val palette = LocalLiquidPalette.current
    HorizontalDivider(
        modifier = Modifier.padding(start = startPadding),
        thickness = 0.6.dp,
        color = palette.divider
    )
}

/**
 * True iOS Fluid Segmented Control with a single spring-sliding liquid glass indicator pill.
 */
@Composable
fun <T> IosSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val palette = LocalLiquidPalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var containerWidthPx by remember { mutableIntStateOf(0) }
    val selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val paddingPx = with(density) { 4.dp.toPx() }
    val segWidthPx = ((containerWidthPx - paddingPx * 2) / options.size.coerceAtLeast(1)).coerceAtLeast(0f)
    val segWidthDp = with(density) { segWidthPx.toDp() }
    val indicatorOffsetPx by animateFloatAsState(
        targetValue = segWidthPx * selectedIndex,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "segSlideOffset"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(palette.tonalFill)
            .onSizeChanged { containerWidthPx = it.width }
            .padding(4.dp)
    ) {
        if (segWidthDp > 0.dp) {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = indicatorOffsetPx }
                    .width(segWidthDp)
                    .fillMaxHeight()
                    .then(
                        if (!palette.isDark) {
                            Modifier.shadow(2.dp, CircleShape, ambientColor = Color(0x18000000), spotColor = Color(0x18000000))
                        } else Modifier
                    )
                    .clip(CircleShape)
                    .background(if (palette.isDark) palette.glassElevated else Color.White)
                    .border(0.65.dp, palette.glassRimStart.copy(alpha = if (palette.isDark) 0.45f else 0.9f), CircleShape)
            )
        }
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val txtColor by animateColorAsState(
                    targetValue = if (isSelected) palette.textPrimary else palette.textSecondary,
                    label = "segTxt"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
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
}

/**
 * Apple HIG Pill Toggle Switch (Light & Dark calibrated).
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
    val density = LocalDensity.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.accent else if (palette.isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f),
        label = "iosToggleTrack"
    )
    val thumbOffsetPx by animateFloatAsState(
        targetValue = with(density) { (if (checked) 22.dp else 2.dp).toPx() },
        animationSpec = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessMedium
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
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .graphicsLayer { translationX = thumbOffsetPx }
                    .size(26.dp)
                    .shadow(2.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

/**
 * Tactile Fat Liquid Glass Slider (Light & Dark adaptive with smooth detent ticks & haptics).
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
    LaunchedEffect(value) { lastSnapped = value }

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
            .height(48.dp)
            .clip(CircleShape)
            .background(if (palette.isDark) Color.Black.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.07f))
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

            if (tickCount > 1) {
                val tickCol = if (palette.isDark) Color.White.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.14f)
                for (i in 1 until tickCount) {
                    val tx = pad + (innerW * i / tickCount)
                    drawCircle(
                        color = tickCol,
                        radius = 1.8.dp.toPx(),
                        center = Offset(tx, size.height / 2f)
                    )
                }
            }

            val fillGradient = if (animatedFraction > 0.5f) {
                listOf(
                    startCol.copy(alpha = 0.92f),
                    midCol.copy(alpha = 0.96f),
                    activeTipColor
                )
            } else {
                listOf(
                    startCol.copy(alpha = 0.92f),
                    activeTipColor
                )
            }

            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = fillGradient,
                    startX = pad,
                    endX = pad + fillW
                ),
                topLeft = Offset(pad, pad),
                size = Size(fillW, innerH),
                cornerRadius = CornerRadius(cr, cr)
            )

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.White.copy(alpha = 0.34f), Color.Transparent),
                    startY = pad,
                    endY = pad + innerH * 0.44f
                ),
                topLeft = Offset(pad, pad),
                size = Size(fillW, innerH * 0.44f),
                cornerRadius = CornerRadius(cr, cr)
            )

            val thumbCenterX = pad + fillW - (innerH / 2f)
            drawCircle(
                color = Color.White.copy(alpha = 0.97f),
                radius = (innerH * 0.35f),
                center = Offset(thumbCenterX, size.height / 2f)
            )
            drawCircle(
                color = activeTipColor,
                radius = (innerH * 0.11f),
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
                        color = palette.sliderInk.copy(alpha = 0.92f)
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Text(
                    text = trailingLabel.orEmpty(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold),
                    color = if (animatedFraction > 0.80f) palette.sliderInk else palette.textPrimary
                )
            }
        }
    }
}

/**
 * Borderless tonal capsule pill badge.
 */
@Composable
fun IosBadgePill(
    text: String,
    color: Color? = null,
    background: Color? = null,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    leading: (@Composable () -> Unit)? = null
) {
    val palette = LocalLiquidPalette.current
    val fg = color ?: palette.accent
    val bg = background ?: fg.copy(alpha = if (palette.isDark) 0.16f else 0.12f)
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (leading != null) leading()
        Text(
            text = text,
            style = if (mono) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Refined 3-orb Liquid Glass ambient mesh backdrop (Light & Dark modes).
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
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.ambientGlowA, Color.Transparent),
                        center = Offset(size.width * 0.86f, size.height * 0.06f),
                        radius = size.width * 0.80f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.ambientGlowB, Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.12f),
                        radius = size.width * 0.78f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(palette.ambientGlowC, Color.Transparent),
                        center = Offset(size.width * 0.62f, size.height * 0.86f),
                        radius = size.width * 0.85f
                    )
                )
            },
        content = content
    )
}

@Composable
fun IosSheetGrabber(modifier: Modifier = Modifier) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(palette.textMuted.copy(alpha = 0.40f))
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
            .then(
                if (enabled && !palette.isDark) {
                    Modifier.shadow(6.dp, shape, ambientColor = resolvedBg.copy(alpha = 0.35f), spotColor = resolvedBg.copy(alpha = 0.35f))
                } else Modifier
            )
            .clip(shape)
            .background(
                if (enabled && containerColor == null) {
                    Brush.horizontalGradient(listOf(palette.accent, lerp(palette.accent, palette.accentSecondary, 0.35f)))
                } else {
                    Brush.horizontalGradient(listOf(bg, bg))
                }
            )
            .border(
                width = 0.75.dp,
                color = if (palette.isDark) {
                    Color.White.copy(alpha = if (enabled) 0.28f else 0.06f)
                } else {
                    palette.glassBorder
                },
                shape = shape
            )
            .iosPressClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = DsSpacing.xl, vertical = DsSpacing.md),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
        ) {
            if (leading != null) leading()
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) resolvedFg else resolvedFg.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun IosSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color? = null,
    leading: (@Composable () -> Unit)? = null
) {
    val palette = LocalLiquidPalette.current
    val fg = textColor ?: palette.textPrimary
    Box(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(CircleShape)
            .background(palette.tonalFill)
            .iosPressClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
        ) {
            if (leading != null) leading()
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) fg else fg.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// =============================================================================
// Design System Constitution v1.0 — Canonical Shared Primitives (Phase A, #43)
// =============================================================================

/**
 * Canonical borderless tonal text input field (height >= 52dp, DsRadius.md).
 * Replaces ad-hoc OutlinedTextField configurations across Dispatch, Logbook, Settings, and Onboarding.
 */
@Composable
fun DsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    mono: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val palette = LocalLiquidPalette.current
    val shape = remember { RoundedCornerShape(DsRadius.md) }
    val baseStyle = MaterialTheme.typography.bodyMedium
    val textStyle = if (mono) baseStyle.copy(fontFamily = MonoFont) else baseStyle

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        enabled = enabled,
        singleLine = singleLine,
        textStyle = textStyle,
        placeholder = placeholder?.let { hint ->
            {
                Text(
                    text = hint,
                    style = baseStyle,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = palette.accent,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            focusedContainerColor = palette.tonalFill,
            unfocusedContainerColor = palette.tonalFill,
            disabledContainerColor = palette.tonalFill.copy(alpha = 0.6f),
            focusedTextColor = palette.textPrimary,
            unfocusedTextColor = palette.textPrimary,
            disabledTextColor = palette.textMuted,
            cursorColor = palette.accent
        )
    )
}

/**
 * Canonical ergonomic selectable pill chip (min height 36dp, DsRadius.pill, 12x8dp padding).
 */
@Composable
fun DsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    mono: Boolean = false,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null
) {
    val palette = LocalLiquidPalette.current
    val accent = accentColor ?: palette.accent
    val contentColor = if (selected) accent else palette.textPrimary

    LiquidTonalSurface(
        modifier = modifier.heightIn(min = DsSpacing.minChipHeight),
        selected = selected,
        accentColor = accent,
        cornerRadius = DsRadius.pill,
        onClick = if (enabled) onClick else null,
        contentPadding = PaddingValues(horizontal = DsSpacing.md, vertical = DsSpacing.sm)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
        ) {
            if (leading != null) leading()
            Text(
                text = label,
                style = if (mono) {
                    MaterialTheme.typography.labelMedium
                } else {
                    MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                    )
                },
                color = if (enabled) contentColor else palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Canonical frosted Liquid Glass ModalBottomSheet (DsRadius.sheet top corners, grabber, 16dp gutter).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DsBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(
        start = DsSpacing.screenGutter,
        end = DsSpacing.screenGutter,
        bottom = DsSpacing.xl
    ),
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        modifier = modifier
    ) {
        IosGlassSheetSurface {
            IosSheetGrabber()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * Canonical Liquid Glass confirmation dialog (DsRadius.xl = 28dp, sheetBg + glassRimStart border, pill buttons).
 * Replaces stock Material 3 AlertDialogs across Dispatch, Logbook, and Settings.
 */
@Composable
fun DsConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false
) {
    val palette = LocalLiquidPalette.current
    val shape = remember { RoundedCornerShape(DsRadius.xl) }
    val rimBrush = remember(palette) {
        Brush.verticalGradient(listOf(palette.glassRimStart, palette.glassRimMid, palette.glassRimEnd))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = DsSpacing.xxl)
                .widthIn(max = 420.dp)
                .clip(shape)
                .background(palette.sheetBg.copy(alpha = 0.98f))
                .border(0.85.dp, rimBrush, shape)
                .padding(DsSpacing.xl)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.md)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(DsSpacing.xs))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    IosSecondaryButton(
                        text = dismissText,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    IosPrimaryButton(
                        text = confirmText,
                        onClick = onConfirm,
                        containerColor = if (isDestructive) palette.semanticRed else null,
                        contentColor = if (isDestructive) Color.White else null,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * Canonical theme selector card shared by Settings & Onboarding (DsRadius.md, min height 54dp, 24dp swatch orb).
 * Automatically chooses high-contrast check tint against the orb luminance (fixes TitaniumLight white-on-silver).
 */
@Composable
fun DsThemeOptionCard(
    title: String,
    themePalette: LiquidGlassPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val orbColor = themePalette.accent
    val checkTint = if (orbColor.luminance() > 0.55f) Color(0xFF14161C) else Color.White

    LiquidTonalSurface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp),
        selected = selected,
        accentColor = themePalette.accent,
        cornerRadius = DsRadius.md,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = DsSpacing.md, vertical = DsSpacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                themePalette.swatchColors.getOrElse(0) { orbColor },
                                themePalette.swatchColors.getOrElse(1) { orbColor },
                                themePalette.swatchColors.getOrElse(2) { orbColor }
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = if (selected) themePalette.accent else palette.glassBorder,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(orbColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = checkTint,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) palette.textPrimary else palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Canonical empty state glass card (monochrome icon medallion + titleMedium + bodySmall + optional CTA).
 */
@Composable
fun DsEmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val palette = LocalLiquidPalette.current
    IosGlassCard(
        modifier = modifier,
        contentPadding = PaddingValues(DsSpacing.xl)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
        ) {
            LiquidIconCircle(
                icon = icon,
                size = 48.dp,
                iconSize = 22.dp,
                tint = palette.accent,
                backgroundColor = palette.accentSoft
            )
            Spacer(Modifier.height(DsSpacing.xs))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                Spacer(Modifier.height(DsSpacing.sm))
                IosPrimaryButton(
                    text = actionLabel,
                    onClick = onActionClick
                )
            }
        }
    }
}

/**
 * Allows a horizontal carousel (LazyRow or horizontalScroll Row) inside an IosGlassCard
 * to bleed cleanly to the true left/right glass edge (eliminating hard 16dp inner clipping).
 * Pair with `contentPadding = PaddingValues(horizontal = DsSpacing.lg)` on LazyRow
 * or `.padding(horizontal = DsSpacing.lg)` inside horizontalScroll Row so resting items
 * stay aligned to the 16dp rail while scrolling glides past the glass border.
 */
fun Modifier.dsFullBleedHorizontal(horizontalInset: Dp = DsSpacing.lg): Modifier = this.layout { measurable, constraints ->
    val insetPx = horizontalInset.roundToPx()
    val looseMaxW = if (constraints.maxWidth == androidx.compose.ui.unit.Constraints.Infinity) {
        constraints.maxWidth
    } else {
        constraints.maxWidth + insetPx * 2
    }
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = (constraints.minWidth + insetPx * 2).coerceAtMost(looseMaxW),
            maxWidth = looseMaxW
        )
    )
    layout((placeable.width - insetPx * 2).coerceAtLeast(0), placeable.height) {
        placeable.placeRelative(-insetPx, 0)
    }
}

/**
 * Canonical Seat 31F floating frosted-glass menu (Design System v1.1).
 * Replaces stock Material 3 DropdownMenu with the same glass language as NarrowIosFloatingPopover.
 */
@Composable
fun DsFloatingMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    minWidth: Dp = 188.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return
    val palette = LocalLiquidPalette.current
    val shape = remember { RoundedCornerShape(DsRadius.md) }
    val rimBrush = remember(palette) {
        Brush.verticalGradient(listOf(palette.glassRimStart, palette.glassBorder))
    }

    Popup(
        alignment = Alignment.TopEnd,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true)
    ) {
        Column(
            modifier = modifier
                .padding(top = DsSpacing.xs)
                .widthIn(min = minWidth, max = 260.dp)
                .shadow(
                    elevation = if (palette.isDark) 20.dp else 14.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.62f else 0.16f),
                    spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.70f else 0.20f)
                )
                .clip(shape)
                .background(palette.sheetBg.copy(alpha = 0.96f))
                .border(0.85.dp, rimBrush, shape)
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content
        )
    }
}

/**
 * Canonical option row inside DsFloatingMenu (DsRadius.sm, height >= 40dp, check icon when selected).
 */
@Composable
fun DsFloatingMenuItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val rowShape = remember { RoundedCornerShape(DsRadius.sm) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(rowShape)
            .background(if (selected) palette.accentSoft else Color.Transparent)
            .iosPressClickable(scaleDown = 0.97f, onClick = onClick)
            .padding(horizontal = DsSpacing.md, vertical = DsSpacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) palette.accent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (selected) {
            Spacer(Modifier.width(DsSpacing.sm))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
