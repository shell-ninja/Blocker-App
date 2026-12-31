package com.prachir.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.prachir.ui.theme.NordicColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Minimal Top Bar:
 * 1. Left: Protection status icon only (green ShieldCheck when active; amber warning shield if inactive).
 * 2. Right: Weekly Insights icon button + Dark / Light clay toggle.
 */
@Composable
fun BrandTopBar(
    isProtected: Boolean = true,
    isDarkTheme: Boolean = true,
    onToggleTheme: ((Offset) -> Unit)? = null,
    onWarningClick: (() -> Unit)? = null,
    onInsightsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val statusColor = if (isProtected) NordicColors.SuccessMuted else NordicColors.WarningStatus
    val statusBg = if (isProtected) ClayColors.EmeraldBody else ClayColors.AmberBody
    val haptics = LocalHapticFeedback.current
    var tooltipDismissed by remember { mutableStateOf(false) }
    LaunchedEffect(isProtected) {
        if (isProtected) {
            tooltipDismissed = false
        }
    }
    val density = LocalDensity.current
    val warningPulse = rememberInfiniteTransition(label = "warning_tooltip_pulse")
    val tooltipAlpha by warningPulse.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "warning_tooltip_alpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
    ) {
        ClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            tone = ClayTone.DARK,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(statusBg)
                            .then(
                                if (!isProtected && onWarningClick != null) {
                                    Modifier.clickable {
                                        tooltipDismissed = true
                                        onWarningClick()
                                    }
                                } else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isProtected) CyberIcons.ShieldCheck else CyberIcons.Warning,
                            contentDescription = if (isProtected) "Protection Active" else "Protection Inactive — Tap to enable",
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (!isProtected && !tooltipDismissed && onWarningClick != null) {
                        Popup(
                            alignment = Alignment.TopStart,
                            offset = IntOffset(
                                x = 0,
                                y = with(density) { 38.dp.roundToPx() }
                            ),
                            onDismissRequest = {},
                            properties = PopupProperties(
                                focusable = false,
                                dismissOnBackPress = false,
                                dismissOnClickOutside = false,
                                clippingEnabled = false
                            )
                        ) {
                            val tooltipBg = if (isDarkTheme) Color(0xFF063A5E) else Color(0xFFF4FBFD)
                            val tooltipBorder = if (isDarkTheme) Color(0xFF54ACBF).copy(alpha = 0.55f) else Color(0xFF1B5478).copy(alpha = 0.28f)
                            Column(
                                horizontalAlignment = Alignment.Start,
                                modifier = Modifier.alpha(tooltipAlpha)
                            ) {
                                // Upward-pointing triangle aimed directly at the 32dp warning icon center (x ~ 16dp)
                                Canvas(
                                    modifier = Modifier
                                        .padding(start = 10.dp)
                                        .size(width = 12.dp, height = 7.dp)
                                ) {
                                    val tri = Path().apply {
                                        moveTo(size.width / 2f, 0f)
                                        lineTo(size.width, size.height)
                                        lineTo(0f, size.height)
                                        close()
                                    }
                                    drawPath(tri, color = tooltipBg)
                                    drawLine(tooltipBorder, Offset(size.width / 2f, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
                                    drawLine(tooltipBorder, Offset(size.width / 2f, 0f), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .shadow(
                                            elevation = 8.dp,
                                            shape = RoundedCornerShape(12.dp),
                                            ambientColor = ClayColors.OuterShadowAmbient,
                                            spotColor = ClayColors.OuterShadowSpot
                                        )
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(tooltipBg)
                                        .border(1.dp, tooltipBorder, RoundedCornerShape(12.dp))
                                        .clickable {
                                            tooltipDismissed = true
                                            onWarningClick()
                                        }
                                        .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                                ) {
                                    Text(
                                        text = "Protection is off • Tap icon to enable",
                                        color = NordicColors.TextPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .clickable { tooltipDismissed = true },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = CyberIcons.Close,
                                            contentDescription = "Dismiss tooltip",
                                            tint = NordicColors.TextSecondary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (onInsightsClick != null || onToggleTheme != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (onInsightsClick != null) {
                            val insightsBg = if (isDarkTheme) Color(0xFF063A5E) else Color(0xFFD9EEF4)
                            val insightsBorder = if (isDarkTheme) Color(0x33A7EBF2) else Color(0xFFC2DDE8)
                            val insightsTint = if (isDarkTheme) Color(0xFFA7EBF2) else Color(0xFF0284C7)
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(insightsBg)
                                    .border(1.dp, insightsBorder, CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onInsightsClick()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = CyberIcons.BarChart,
                                    contentDescription = "Weekly Insights",
                                    tint = insightsTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        if (onToggleTheme != null) {
                            LunaClayThemeSwitch(
                                isDarkTheme = isDarkTheme,
                                onToggleAt = onToggleTheme
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Animated 3D Clay Dark/Light Pill Toggle (64dp x 32dp) in strict Luna colors:
 * - Outer rim (#F4FBFD Light / #0E3E63 Dark) + recessed inner track (#CFE3EC Light / #062D4D Dark)
 * - Fixed outlined Sun (left) & Crescent Moon + two 4-point stars (right)
 * - Raised 26dp 3D clay thumb sliding over the active icon with spring overshoot & micro-motion.
 */
@Composable
fun LunaClayThemeSwitch(
    isDarkTheme: Boolean,
    onToggleAt: (Offset) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    var switchCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var switchCenterInWindow by remember { mutableStateOf<Offset?>(null) }

    // Single continuous transition progress (0f = Light/left, 1f = Dark/right) synced with 1s wave reveal
    val progress by animateFloatAsState(
        targetValue = if (isDarkTheme) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "luna_switch_progress"
    )

    val trackColor = lerp(Color(0xFFCFE3EC), Color(0xFF062D4D), progress)
    val rimColor = lerp(Color(0xFFF4FBFD), Color(0xFF0E3E63), progress)
    val thumbColor = lerp(Color(0xFFFFFFFF), Color(0xFFEAF6FA), progress)
    val sunColor = lerp(Color(0xFFF59E0B), Color(0xFF6E97AE), progress)
    val moonColor = lerp(Color(0xFF7B9EB0), Color(0xFF1B5478), progress)

    val basePadPx = with(density) { 3.dp.toPx() }
    val maxTravelPx = with(density) { 32.dp.toPx() }
    val sunRotation = 25f * (1f - progress)
    val sunScale = 0.88f + 0.12f * (1f - progress)
    val moonTilt = -12f * (1f - progress)
    val moonScale = 0.88f + 0.12f * progress

    Box(
        modifier = modifier
            .size(width = 64.dp, height = 32.dp)
            .onGloballyPositioned { coords ->
                switchCoords = coords
                if (coords.isAttached) {
                    val topLeft = coords.positionInWindow()
                    switchCenterInWindow = Offset(
                        topLeft.x + coords.size.width / 2f,
                        topLeft.y + coords.size.height / 2f
                    )
                }
            }
            .clip(CircleShape)
            .background(trackColor)
            .border(width = 1.5.dp, color = rimColor, shape = CircleShape)
            .matteClayCushion(
                topAlpha = if (isDarkTheme) 0.34f else 0.16f,
                leftAlpha = if (isDarkTheme) 0.18f else 0.10f,
                bottomAlpha = 0.10f,
                rightAlpha = 0.06f,
                highlightColor = if (isDarkTheme) Color(0xFF011C40) else Color(0xFF023859),
                shadowColor = Color.White,
                topSpreadDp = 8.dp,
                bottomSpreadDp = 7.dp,
                cornerRadiusDp = 16.dp,
                microRimAlpha = 0.05f
            )
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val liveCoords = switchCoords
                val freshCenter = if (liveCoords != null && liveCoords.isAttached) {
                    val topLeft = liveCoords.positionInWindow()
                    Offset(
                        topLeft.x + liveCoords.size.width / 2f,
                        topLeft.y + liveCoords.size.height / 2f
                    )
                } else {
                    switchCenterInWindow ?: Offset.Unspecified
                }
                onToggleAt(freshCenter)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Sliding raised 3D clay thumb driven purely by translationX on graphicsLayer
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = basePadPx + maxTravelPx * progress
                }
                .size(26.dp)
                .shadow(
                    elevation = 4.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color(0x28023859),
                    spotColor = Color(0x38011C40)
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(thumbColor, thumbColor.copy(alpha = 0.92f))
                    )
                )
                .matteClayCushion(
                    topAlpha = 0.36f,
                    leftAlpha = 0.20f,
                    bottomAlpha = 0.14f,
                    rightAlpha = 0.10f,
                    highlightColor = Color.White,
                    shadowColor = Color(0xFF023859),
                    topSpreadDp = 8.dp,
                    bottomSpreadDp = 8.dp,
                    cornerRadiusDp = 13.dp,
                    microRimAlpha = 0.25f
                )
        )

        // Dual fixed outlined icons in left & right track slots
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Outlined Sun (circle + 8 rays)
            Box(
                modifier = Modifier.size(26.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer {
                            rotationZ = sunRotation
                            scaleX = sunScale
                            scaleY = sunScale
                        }
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val strokePx = 1.4.dp.toPx()
                    val rCircle = size.minDimension * 0.24f
                    val rInner = size.minDimension * 0.34f
                    val rOuter = size.minDimension * 0.48f
                    drawCircle(
                        color = sunColor,
                        radius = rCircle,
                        center = Offset(cx, cy),
                        style = Stroke(width = strokePx)
                    )
                    for (i in 0 until 8) {
                        val rad = Math.toRadians(i * 45.0)
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()
                        drawLine(
                            color = sunColor,
                            start = Offset(cx + rInner * cosA, cy + rInner * sinA),
                            end = Offset(cx + rOuter * cosA, cy + rOuter * sinA),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            // Right: Outlined Crescent Moon + two 4-point stars
            Box(
                modifier = Modifier.size(26.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer {
                            rotationZ = moonTilt
                            scaleX = moonScale
                            scaleY = moonScale
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val strokePx = 1.35.dp.toPx()
                    val moonPath = Path().apply {
                        moveTo(w * 0.56f, h * 0.14f)
                        cubicTo(w * 0.24f, h * 0.16f, w * 0.12f, h * 0.46f, w * 0.24f, h * 0.72f)
                        cubicTo(w * 0.36f, h * 0.92f, w * 0.68f, h * 0.92f, w * 0.84f, h * 0.72f)
                        cubicTo(w * 0.62f, h * 0.78f, w * 0.44f, h * 0.62f, w * 0.44f, h * 0.40f)
                        cubicTo(w * 0.44f, h * 0.28f, w * 0.49f, h * 0.20f, w * 0.56f, h * 0.14f)
                        close()
                    }
                    drawPath(
                        path = moonPath,
                        color = moonColor,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    // Larger 4-point star (top-right)
                    val s1x = w * 0.72f
                    val s1y = h * 0.28f
                    val s1r = w * 0.12f
                    drawLine(moonColor, Offset(s1x, s1y - s1r), Offset(s1x, s1y + s1r), strokeWidth = strokePx * 0.85f, cap = StrokeCap.Round)
                    drawLine(moonColor, Offset(s1x - s1r, s1y), Offset(s1x + s1r, s1y), strokeWidth = strokePx * 0.85f, cap = StrokeCap.Round)

                    // Smaller 4-point star (mid-right)
                    val s2x = w * 0.85f
                    val s2y = h * 0.48f
                    val s2r = w * 0.08f
                    drawLine(moonColor, Offset(s2x, s2y - s2r), Offset(s2x, s2y + s2r), strokeWidth = strokePx * 0.78f, cap = StrokeCap.Round)
                    drawLine(moonColor, Offset(s2x - s2r, s2y), Offset(s2x + s2r, s2y), strokeWidth = strokePx * 0.78f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

/**
 * Hero Numerals: 38.sp to 44.sp Light/Regular tabular numbers (fontFeatureSettings = "tnum")
 * with clean 12.sp 0xFF7E869A caption underneath.
 */
@Composable
fun HeroNumeral(
    value: String,
    caption: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start
) {
    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlignment
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = NordicColors.TextPrimary,
                fontSize = 42.sp,
                fontWeight = FontWeight.Normal,
                style = TextStyle(fontFeatureSettings = "tnum"),
                lineHeight = 44.sp
            )
            if (unit != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = unit,
                    color = NordicColors.TextSecondary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = caption,
            color = NordicColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal
        )
    }
}

@Composable
private fun rememberArcPulse(active: Boolean): Pair<Float, Float> {
    if (!active) {
        return Pair(1f, 0f)
    }
    val infiniteTransition = rememberInfiniteTransition(label = "arc_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_alpha"
    )
    return Pair(pulseScale, pulseAlpha)
}

/**
 * Solid-to-Dotted Circular Arc Gauge (NordicArcGauge):
 * Draws a 2.5.dp solid 0xFFECEFF4 arc for active progress ending in a hollow 5.dp 0xFFECEFF4
 * circle node, transitioning seamlessly into evenly spaced 2.dp circular dots in 0xFF3B4154.
 */
@Composable
fun NordicArcGauge(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 150.dp,
    content: (@Composable BoxScope.() -> Unit)? = null
) {
    val p = progress.coerceIn(0f, 1f)
    val (pulseScale, pulseAlpha) = rememberArcPulse(active = p > 0f)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 2.5.dp.toPx()
            val dotSpacing = 7.dp.toPx()
            val dotDash = 2.dp.toPx()
            val dottedEffect = PathEffect.dashPathEffect(floatArrayOf(dotDash, dotSpacing), 0f)

            val pad = strokeWidth * 2.5f
            val arcSize = Size(this.size.width - pad * 2, this.size.height - pad * 2)
            val arcOffset = Offset(pad, pad)

            val startAngle = 140f
            val totalSweep = 260f
            val activeSweep = totalSweep * p
            val remainingSweep = totalSweep - activeSweep

            // Inactive dotted arc
            if (remainingSweep > 0f) {
                drawArc(
                    color = NordicColors.TrackMuted,
                    startAngle = startAngle + activeSweep,
                    sweepAngle = remainingSweep,
                    useCenter = false,
                    topLeft = arcOffset,
                    size = arcSize,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dottedEffect)
                )
            }

            // Active solid arc
            if (activeSweep > 0f) {
                drawArc(
                    color = NordicColors.AccentPrimary,
                    startAngle = startAngle,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = arcOffset,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Hollow circle node at the tip of progress with pulsing halo dot
                val radius = arcSize.width / 2f
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val tipAngleRad = Math.toRadians((startAngle + activeSweep).toDouble())
                val tipX = (center.x + radius * cos(tipAngleRad)).toFloat()
                val tipY = (center.y + radius * sin(tipAngleRad)).toFloat()

                // Pulsing accent halo ring at the tip node
                drawCircle(
                    color = NordicColors.AccentPrimary.copy(alpha = pulseAlpha),
                    radius = 4.dp.toPx() * pulseScale,
                    center = Offset(tipX, tipY)
                )

                // Inner fill matching hero card surface
                drawCircle(
                    color = NordicColors.CardSurfaceHero,
                    radius = 3.dp.toPx(),
                    center = Offset(tipX, tipY)
                )
                // Outer ring node (AccentSecondary soft lavender)
                drawCircle(
                    color = NordicColors.AccentSecondary,
                    radius = 3.dp.toPx(),
                    center = Offset(tipX, tipY),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        if (content != null) {
            content()
        }
    }
}

/**
 * Solid-to-Dotted Linear Progress Bar:
 * Draws a 2.5.dp solid 0xFFECEFF4 line for elapsed progress transitioning into
 * spaced 2.dp 0xFF3B4154 dots up to the right-aligned target value.
 */
@Composable
fun NordicLinearBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val p = progress.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        val y = size.height / 2f
        val w = size.width
        val activeW = w * p
        val strokeWidth = 2.5.dp.toPx()

        // Active solid line
        if (activeW > 0f) {
            drawLine(
                color = NordicColors.AccentPrimary,
                start = Offset(0f, y),
                end = Offset(activeW, y),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }

        // Remaining dotted line
        if (activeW < w) {
            val dotDash = 2.dp.toPx()
            val dotSpacing = 6.dp.toPx()
            val dottedEffect = PathEffect.dashPathEffect(floatArrayOf(dotDash, dotSpacing), 0f)
            drawLine(
                color = NordicColors.TrackMuted,
                start = Offset(activeW, y),
                end = Offset(w, y),
                strokeWidth = 2.dp.toPx(),
                pathEffect = dottedEffect
            )
        }
    }
}

/**
 * Home Dotted Wave Activity Graph:
 * 7-day protection curve ("M  T  W  T  F  S  S") drawn with spaced 2.5.dp dots along
 * a smooth Bezier curve, featuring a highlighted ring node and a crisp 0xFFECEFF4 pill
 * callout tag (with 0xFF171923 text) on the active day.
 */
@Composable
fun HomeDottedWaveActivityGraph(
    modifier: Modifier = Modifier,
    activeDayIndex: Int = 6 // 0..6 (default Sunday)
) {
    val days = listOf("M", "T", "W", "T", "F", "S", "S")
    // Normalized sample points for the smooth 7-day curve
    val pointsRatio = listOf(0.35f, 0.65f, 0.45f, 0.80f, 0.60f, 0.90f, 1.0f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height - 18.dp.toPx() // clearance for callout pill
                val baselineY = h + 6.dp.toPx()

                val stepX = w / (days.size - 1)
                val coordinates = pointsRatio.mapIndexed { idx, ratio ->
                    val x = idx * stepX
                    val y = baselineY - (ratio * h * 0.75f)
                    Offset(x, y)
                }

                // Build smooth Bezier path
                val wavePath = Path().apply {
                    moveTo(coordinates[0].x, coordinates[0].y)
                    for (i in 0 until coordinates.size - 1) {
                        val p0 = coordinates[i]
                        val p1 = coordinates[i + 1]
                        val cx = (p0.x + p1.x) / 2f
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }

                val dottedEffect = PathEffect.dashPathEffect(
                    floatArrayOf(2.5.dp.toPx(), 6.5.dp.toPx()), 0f
                )

                // Dotted Bezier wave
                drawPath(
                    path = wavePath,
                    color = NordicColors.TrackMuted,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dottedEffect)
                )

                // Active day ring node
                val activeCoord = coordinates[activeDayIndex.coerceIn(0, coordinates.size - 1)]

                // Solid wave up to active point
                val activeWavePath = Path().apply {
                    moveTo(coordinates[0].x, coordinates[0].y)
                    for (i in 0 until activeDayIndex) {
                        val p0 = coordinates[i]
                        val p1 = coordinates[i + 1]
                        val cx = (p0.x + p1.x) / 2f
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }
                drawPath(
                    path = activeWavePath,
                    color = NordicColors.AccentPrimary,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dottedEffect)
                )

                // Highlighted ring node
                drawCircle(
                    color = NordicColors.CardSurface,
                    radius = 5.dp.toPx(),
                    center = activeCoord
                )
                drawCircle(
                    color = NordicColors.AccentPrimary,
                    radius = 5.dp.toPx(),
                    center = activeCoord,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Floating 0xFFECEFF4 pill callout tag with 0xFF171923 text on the active day
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(NordicColors.AccentPrimary)
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "ACTIVE",
                    color = NordicColors.OnAccentPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Day labels row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            days.forEachIndexed { idx, day ->
                val isActive = idx == activeDayIndex
                Text(
                    text = day,
                    color = if (isActive) NordicColors.TextPrimary else NordicColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

/**
 * Custom Nordic Capsule Switch (NordicSwitch):
 * 48.dp x 26.dp pill toggle:
 * - When ON: 0xFF8B5CF6 with 0xFFFFFFFF thumb
 * - When OFF: 0xFF0D0A1C with 0xFF2E2552 border and 0xFF9E94C4 thumb
 */
@Composable
fun NordicSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val isDark = com.prachir.ui.theme.BlockerThemeState.isDark
    val haptics = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 23.dp else 3.dp,
        animationSpec = tween(durationMillis = 180),
        label = "switch_thumb"
    )
    val inactiveTrackColor = if (isDark) Color(0xFF02233E) else Color(0xFFBBDCE6)
    val trackTop by animateColorAsState(
        targetValue = if (checked) Color(0xFF26658C) else inactiveTrackColor,
        animationSpec = tween(durationMillis = 180),
        label = "switch_track_top"
    )
    val trackBottom by animateColorAsState(
        targetValue = if (checked) Color(0xFF1B5478) else inactiveTrackColor,
        animationSpec = tween(durationMillis = 180),
        label = "switch_track_bot"
    )
    val thumbBrush = remember(isDark) {
        Brush.verticalGradient(listOf(Color(0xFFF4FBFD), Color(0xFFE4F2F6)))
    }

    val capsuleShape = CircleShape

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 26.dp)
            .clip(capsuleShape)
            .background(Brush.verticalGradient(listOf(trackTop, trackBottom)))
            .then(
                if (checked) {
                    Modifier.matteClayCushion(
                        topAlpha = 0.22f,
                        leftAlpha = 0.10f,
                        bottomAlpha = 0.36f,
                        rightAlpha = 0.18f,
                        highlightColor = Color.White,
                        shadowColor = Color(0xFF011C40),
                        topSpreadDp = 8.dp,
                        bottomSpreadDp = 10.dp,
                        cornerRadiusDp = 13.dp,
                        microRimAlpha = 0.14f
                    )
                } else {
                    Modifier.matteClayCushion(
                        topAlpha = if (isDark) 0.36f else 0.16f,
                        leftAlpha = if (isDark) 0.20f else 0.10f,
                        bottomAlpha = 0.08f,
                        rightAlpha = 0.05f,
                        highlightColor = Color(0xFF023859),
                        shadowColor = Color.White,
                        topSpreadDp = 8.dp,
                        bottomSpreadDp = 7.dp,
                        cornerRadiusDp = 13.dp,
                        microRimAlpha = 0.05f
                    )
                }
            )
            .clickable(enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .shadow(
                    elevation = 4.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = ClayColors.OuterShadowAmbient,
                    spotColor = ClayColors.OuterShadowSpot
                )
                .clip(CircleShape)
                .background(thumbBrush)
                .matteClayCushion(
                    topAlpha = 0.35f,
                    leftAlpha = 0.20f,
                    bottomAlpha = 0.16f,
                    rightAlpha = 0.12f,
                    highlightColor = Color.White,
                    shadowColor = Color(0xFF023859),
                    topSpreadDp = 7.dp,
                    bottomSpreadDp = 7.dp
                )
        )
    }
}
