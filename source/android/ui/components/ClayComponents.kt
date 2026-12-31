package com.blocker.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.ui.theme.BlockerThemeState
import com.blocker.ui.theme.NordicColors

/**
 * Color tokens implementing Light & Dark matte-satin Claymorphism.
 * Zero blur, zero sharp wireframe borders, zero hard gloss splits.
 */
object ClayColors {
    val CanvasBg: Color get() = if (BlockerThemeState.isDark) Color(0xFF011C40) else Color(0xFFE4F2F6)
    val CanvasBgEnd: Color get() = if (BlockerThemeState.isDark) Color(0xFF02264A) else Color(0xFFE4F2F6)

    // Raised Clay Card Body (Strict Luna Dark & Light)
    val CardTopLeft: Color get() = if (BlockerThemeState.isDark) Color(0xFF042E4D) else Color(0xFFF4FBFD)
    val CardBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF042E4D) else Color(0xFFF4FBFD)
    val CardBottomRight: Color get() = if (BlockerThemeState.isDark) Color(0xFF023859) else Color(0xFFEEF8FB)

    // Elevated Hero / Featured Clay Card Body
    val HeroTopLeft: Color get() = if (BlockerThemeState.isDark) Color(0xFF063A5E) else Color(0xFFF4FBFD)
    val HeroBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF042E4D) else Color(0xFFF4FBFD)
    val HeroBottomRight: Color get() = if (BlockerThemeState.isDark) Color(0xFF023859) else Color(0xFFE4F2F6)

    // Nested Container / Recessed Well (#02233E Dark, #D4EBF2 Light)
    val WellBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFD4EBF2)
    val WellInnerShadow: Color get() = if (BlockerThemeState.isDark) Color(0xFF010E22).copy(alpha = 0.55f) else Color(0xFF023859).copy(alpha = 0.14f)
    val WellInnerLight: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2).copy(alpha = 0.12f) else Color.White

    // Cushion Highlight & Inner Shadow
    val CushionLight: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2) else Color.White
    val CushionShadow: Color get() = if (BlockerThemeState.isDark) Color(0xFF010D1E) else Color(0xFF023859)
    val OuterShadowAmbient: Color get() = if (BlockerThemeState.isDark) Color(0xCC010E22) else Color(0x14023859)
    val OuterShadowSpot: Color get() = if (BlockerThemeState.isDark) Color(0xE6010917) else Color(0x1A023859)

    // Primary Luna Matte-Satin Clay (#1B5478 / #26658C -> #54ACBF)
    val PrimaryTopLeft: Color get() = if (BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF26658C)
    val PrimaryMid: Color get() = if (BlockerThemeState.isDark) Color(0xFF26658C) else Color(0xFF1F5D83)
    val PrimaryBottomRight: Color get() = if (BlockerThemeState.isDark) Color(0xFF1B5478) else Color(0xFF1B5478)
    val PrimaryShadowAmbient = Color(0xFF011530)
    val PrimaryShadowSpot = Color(0xFF011026)
    val PrimaryInnerShadow = Color(0xFF011C40)

    // Destructive Crimson Matte-Satin Clay
    val DangerTopLeft = Color(0xFFEF4444)
    val DangerMid = Color(0xFFDC2626)
    val DangerBottomRight = Color(0xFFB91C1C)
    val DangerShadow = Color(0xFF7F1D1D)

    // Secondary Raised Clay (#02233E Dark, #CBE6EE Light)
    val SecondaryTopLeft: Color get() = if (BlockerThemeState.isDark) Color(0xFF063759) else Color(0xFFD9EEF4)
    val SecondaryBottomRight: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFCBE6EE)

    // Semantic Matte Clay Chips
    val EmeraldBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF07342D) else Color(0xFFD1FAE5)
    val EmeraldText: Color get() = if (BlockerThemeState.isDark) Color(0xFF10B981) else Color(0xFF059669)
    val CrimsonBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF331820) else Color(0xFFFEE2E2)
    val CrimsonText: Color get() = if (BlockerThemeState.isDark) Color(0xFFEF4444) else Color(0xFFDC2626)
    val AmberBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF312612) else Color(0xFFFEF3C7)
    val AmberText: Color get() = if (BlockerThemeState.isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val AccentChipBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF073858) else Color(0xFFCBE6EE)
    val AccentChipText: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2) else Color(0xFF023859)
    val NeutralChipBody: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFCBE6EE)
    val NeutralChipText: Color get() = if (BlockerThemeState.isDark) Color(0xFFF0F9FC) else Color(0xFF023859)

    // Semantic Clay Icon Tile Pads (Zero purple)
    val TileViolet: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFD4EBF2)
    val TileEmerald: Color get() = if (BlockerThemeState.isDark) Color(0xFF07342D) else Color(0xFFD1FAE5)
    val TileRose: Color get() = if (BlockerThemeState.isDark) Color(0xFF331820) else Color(0xFFFEE2E2)
    val TileAmber: Color get() = if (BlockerThemeState.isDark) Color(0xFF312612) else Color(0xFFFEF3C7)

    // Dimmed popup scrim
    val DimmedPopupScrim = Color(0xFF011026).copy(alpha = 0.66f)
}

enum class ClayTone {
    DARK, HERO, ACCENT, DANGER, WARN, SUCCESS
}

enum class ClayButtonStyle {
    PRIMARY, SECONDARY, DESTRUCTIVE, GHOST
}

enum class ClayPillTone {
    ACCENT, EMERALD, CRIMSON, AMBER, NEUTRAL
}

/**
 * Smooth, multi-stop diffused inner pillow cushion shader + micro architectural specular rim using drawWithCache.
 * Matches Blocker's cross-platform dark clay.css geometry (`0.8.dp` 6% white rim + subtle top cushion + deep bottom shade)
 * without hard gloss splits or heavy wireframe outlines.
 */
fun Modifier.matteClayCushion(
    topAlpha: Float = 0.10f,
    leftAlpha: Float = 0.055f,
    bottomAlpha: Float = 0.50f,
    rightAlpha: Float = 0.28f,
    highlightColor: Color = ClayColors.CushionLight,
    shadowColor: Color = ClayColors.CushionShadow,
    topSpreadDp: Dp = 14.dp,
    leftSpreadDp: Dp = 12.dp,
    bottomSpreadDp: Dp = 16.dp,
    rightSpreadDp: Dp = 12.dp,
    cornerRadiusDp: Dp = 0.dp,
    microRimAlpha: Float = 0.065f
): Modifier = this.drawWithCache {
    val topH = topSpreadDp.toPx().coerceAtMost(size.height * 0.65f)
    val leftW = leftSpreadDp.toPx().coerceAtMost(size.width * 0.55f)
    val botH = bottomSpreadDp.toPx().coerceAtMost(size.height * 0.65f)
    val rightW = rightSpreadDp.toPx().coerceAtMost(size.width * 0.55f)
    val rimPx = 0.85.dp.toPx()
    val cornerPx = if (cornerRadiusDp > 0.dp) {
        cornerRadiusDp.toPx().coerceAtMost(minOf(size.width, size.height) * 0.5f)
    } else {
        0f
    }

    val safeTopAlpha = topAlpha.coerceIn(0f, 1f)
    val safeLeftAlpha = leftAlpha.coerceIn(0f, 1f)
    val safeBottomAlpha = bottomAlpha.coerceIn(0f, 1f)
    val safeRightAlpha = rightAlpha.coerceIn(0f, 1f)
    val safeRimAlpha = microRimAlpha.coerceIn(0f, 1f)

    val topBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0f to highlightColor.copy(alpha = safeTopAlpha),
            0.45f to highlightColor.copy(alpha = (safeTopAlpha * 0.35f).coerceIn(0f, 1f)),
            1f to Color.Transparent
        ),
        startY = 0f,
        endY = topH
    )
    val leftBrush = Brush.horizontalGradient(
        colorStops = arrayOf(
            0f to highlightColor.copy(alpha = safeLeftAlpha),
            0.45f to highlightColor.copy(alpha = (safeLeftAlpha * 0.35f).coerceIn(0f, 1f)),
            1f to Color.Transparent
        ),
        startX = 0f,
        endX = leftW
    )
    val botBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0f to Color.Transparent,
            0.55f to shadowColor.copy(alpha = (safeBottomAlpha * 0.42f).coerceIn(0f, 1f)),
            1f to shadowColor.copy(alpha = safeBottomAlpha)
        ),
        startY = (size.height - botH).coerceAtLeast(0f),
        endY = size.height
    )
    val rightBrush = Brush.horizontalGradient(
        colorStops = arrayOf(
            0f to Color.Transparent,
            0.55f to shadowColor.copy(alpha = (safeRightAlpha * 0.42f).coerceIn(0f, 1f)),
            1f to shadowColor.copy(alpha = safeRightAlpha)
        ),
        startX = (size.width - rightW).coerceAtLeast(0f),
        endX = size.width
    )
    val rimBrush = if (cornerPx > 0f && safeRimAlpha > 0f) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.White.copy(alpha = (safeRimAlpha * 1.45f).coerceIn(0f, 1f)),
                0.5f to Color.White.copy(alpha = (safeRimAlpha * 0.65f).coerceIn(0f, 1f)),
                1f to Color.White.copy(alpha = (safeRimAlpha * 0.25f).coerceIn(0f, 1f))
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
    } else {
        null
    }

    onDrawWithContent {
        drawContent()
        if (topH > 0f) {
            drawRect(brush = topBrush, topLeft = Offset.Zero, size = Size(size.width, topH))
        }
        if (leftW > 0f) {
            drawRect(brush = leftBrush, topLeft = Offset.Zero, size = Size(leftW, size.height))
        }
        if (botH > 0f) {
            drawRect(
                brush = botBrush,
                topLeft = Offset(0f, (size.height - botH).coerceAtLeast(0f)),
                size = Size(size.width, botH)
            )
        }
        if (rightW > 0f) {
            drawRect(
                brush = rightBrush,
                topLeft = Offset((size.width - rightW).coerceAtLeast(0f), 0f),
                size = Size(rightW, size.height)
            )
        }
        if (rimBrush != null && size.width > rimPx && size.height > rimPx) {
            val inset = rimPx * 0.5f
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(inset, inset),
                size = Size(size.width - rimPx, size.height - rimPx),
                cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                style = Stroke(width = rimPx)
            )
        }
    }
}

/**
 * Plump matte-satin inflated Clay Card:
 * Hardware outer drop shadow + seamless diagonal tonal fill + soft inner pillow cushion + micro catchlight bevel.
 * Zero blur, zero sharp borders, zero hard gloss split.
 */
@Composable
fun ClayCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    @Suppress("UNUSED_PARAMETER") bevelHeight: Dp = 0.dp,
    tone: ClayTone = ClayTone.DARK,
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isDark = BlockerThemeState.isDark

    val scale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "clay_card_scale"
    )

    val (topLeftColor, bottomRightColor) = remember(tone, active, isDark) {
        if (isDark) {
            when {
                tone == ClayTone.HERO || active -> ClayColors.HeroTopLeft to ClayColors.HeroBottomRight
                tone == ClayTone.DANGER -> Color(0xFF331820) to Color(0xFF281219)
                tone == ClayTone.WARN -> Color(0xFF312612) to Color(0xFF261D0D)
                tone == ClayTone.SUCCESS -> Color(0xFF07342D) to Color(0xFF052722)
                tone == ClayTone.ACCENT -> Color(0xFF063A5E) to Color(0xFF022B49)
                else -> ClayColors.CardTopLeft to ClayColors.CardBottomRight
            }
        } else {
            when {
                tone == ClayTone.HERO || active -> ClayColors.HeroTopLeft to ClayColors.HeroBottomRight
                tone == ClayTone.DANGER -> Color(0xFFFFF1F2) to Color(0xFFFEE2E2)
                tone == ClayTone.WARN -> Color(0xFFFFFBEB) to Color(0xFFFEF3C7)
                tone == ClayTone.SUCCESS -> Color(0xFFECFDF5) to Color(0xFFD1FAE5)
                tone == ClayTone.ACCENT -> Color(0xFFE6F5F9) to Color(0xFFD4EBF2)
                else -> ClayColors.CardTopLeft to ClayColors.CardBottomRight
            }
        }
    }

    val bodyGradient = remember(topLeftColor, bottomRightColor) {
        Brush.linearGradient(listOf(topLeftColor, bottomRightColor))
    }

    val interactiveMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
        )
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (isDark) 12.dp else 8.dp,
                shape = shape,
                clip = false,
                ambientColor = ClayColors.OuterShadowAmbient,
                spotColor = ClayColors.OuterShadowSpot
            )
            .clip(shape)
            .background(bodyGradient)
            .matteClayCushion(
                topAlpha = if (isDark) 0.08f else 0.75f,
                leftAlpha = if (isDark) 0.045f else 0.35f,
                bottomAlpha = if (isDark) 0.42f else 0.16f,
                rightAlpha = if (isDark) 0.22f else 0.10f,
                highlightColor = if (tone == ClayTone.DANGER && isDark) Color(0xFFFCA5A5) else ClayColors.CushionLight,
                shadowColor = ClayColors.CushionShadow,
                topSpreadDp = 10.dp,
                leftSpreadDp = 8.dp,
                bottomSpreadDp = 12.dp,
                rightSpreadDp = 10.dp,
                cornerRadiusDp = cornerRadius,
                microRimAlpha = if (isDark) 0.12f else 0.58f
            )
            .then(interactiveMod)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Chunky inflated matte-satin Clay Button with colored outer shadow, soft inner pillow highlight
 * and bottom inner cushion shade, plus squishy bounce animation.
 */
@Composable
fun ClayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ClayButtonStyle = ClayButtonStyle.PRIMARY,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(50),
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    content: @Composable RowScope.() -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "clay_btn_scale"
    )

    val isDark = BlockerThemeState.isDark
    val gradientColors = remember(style, enabled, isDark) {
        when {
            !enabled -> if (isDark) listOf(Color(0xFF0A2E4B), Color(0xFF02233E)) else listOf(Color(0xFFD4EBF2), Color(0xFFCBE6EE))
            style == ClayButtonStyle.PRIMARY -> listOf(Color(0xFF26658C), Color(0xFF1F5D83), Color(0xFF1B5478))
            style == ClayButtonStyle.DESTRUCTIVE -> listOf(ClayColors.DangerTopLeft, ClayColors.DangerMid, ClayColors.DangerBottomRight)
            style == ClayButtonStyle.SECONDARY -> listOf(ClayColors.SecondaryTopLeft, ClayColors.SecondaryBottomRight)
            else -> listOf(ClayColors.CardTopLeft, ClayColors.CardBottomRight)
        }
    }
    val shadowAmbient = when {
        !enabled -> ClayColors.OuterShadowAmbient
        style == ClayButtonStyle.PRIMARY -> ClayColors.PrimaryShadowAmbient
        style == ClayButtonStyle.DESTRUCTIVE -> Color(0xFF991B1B)
        else -> ClayColors.OuterShadowAmbient
    }
    val shadowSpot = when {
        !enabled -> ClayColors.OuterShadowSpot
        style == ClayButtonStyle.PRIMARY -> ClayColors.PrimaryShadowSpot
        style == ClayButtonStyle.DESTRUCTIVE -> Color(0xFF7F1D1D)
        else -> ClayColors.OuterShadowSpot
    }
    val innerShadowClr = when (style) {
        ClayButtonStyle.PRIMARY -> ClayColors.PrimaryInnerShadow
        ClayButtonStyle.DESTRUCTIVE -> ClayColors.DangerShadow
        else -> ClayColors.CushionShadow
    }

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .alpha(if (enabled) 1f else 0.58f)
            .shadow(
                elevation = if (enabled) 12.dp else 4.dp,
                shape = shape,
                clip = false,
                ambientColor = shadowAmbient,
                spotColor = shadowSpot
            )
            .clip(shape)
            .background(Brush.verticalGradient(gradientColors))
            .matteClayCushion(
                topAlpha = if (enabled && (style == ClayButtonStyle.PRIMARY || style == ClayButtonStyle.DESTRUCTIVE)) 0.24f else 0.11f,
                leftAlpha = 0.12f,
                bottomAlpha = 0.48f,
                rightAlpha = 0.26f,
                highlightColor = Color.White,
                shadowColor = innerShadowClr,
                topSpreadDp = 12.dp,
                leftSpreadDp = 10.dp,
                bottomSpreadDp = 14.dp,
                rightSpreadDp = 10.dp,
                cornerRadiusDp = 26.dp,
                microRimAlpha = if (enabled && (style == ClayButtonStyle.PRIMARY || style == ClayButtonStyle.DESTRUCTIVE)) 0.16f else 0.075f
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun ClayPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    fontSizeOverride: TextUnit? = null,
    horizontalPaddingOverride: Dp? = null,
    shape: Shape = RoundedCornerShape(50)
) {
    val textColor = if (enabled) Color.White else NordicColors.TextSecondary
    val minH = if (compact) 40.dp else 54.dp
    ClayButton(
        onClick = onClick,
        modifier = modifier.height(minH),
        style = if (destructive) ClayButtonStyle.DESTRUCTIVE else ClayButtonStyle.PRIMARY,
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(
            horizontal = horizontalPaddingOverride ?: if (compact) 14.dp else 20.dp,
            vertical = if (compact) 8.dp else 14.dp
        )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(if (compact) 15.dp else 17.dp)
            )
            Spacer(modifier = Modifier.width(if (compact) 6.dp else 8.dp))
        }
        Text(
            text = text,
            color = textColor,
            fontSize = fontSizeOverride ?: if (compact) 12.5.sp else 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ClaySecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    ghost: Boolean = false,
    fontSizeOverride: TextUnit? = null,
    horizontalPaddingOverride: Dp? = null,
    shape: Shape = RoundedCornerShape(50)
) {
    val textColor = if (enabled) {
        if (ghost) NordicColors.TextSecondary else NordicColors.TextPrimary
    } else {
        NordicColors.TextMuted
    }
    val minH = if (compact) 40.dp else 50.dp
    ClayButton(
        onClick = onClick,
        modifier = modifier.height(minH),
        style = if (ghost) ClayButtonStyle.GHOST else ClayButtonStyle.SECONDARY,
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(
            horizontal = horizontalPaddingOverride ?: if (compact) 14.dp else 18.dp,
            vertical = if (compact) 8.dp else 12.dp
        )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(if (compact) 15.dp else 16.dp)
            )
            Spacer(modifier = Modifier.width(if (compact) 6.dp else 8.dp))
        }
        Text(
            text = text,
            color = textColor,
            fontSize = fontSizeOverride ?: if (compact) 12.5.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Matte-satin inflated clay squircle icon pad (`46.dp`–`50.dp`, `16.dp` corner radius).
 */
@Composable
fun ClayIconTile(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    cornerRadius: Dp = 16.dp,
    accentTint: Color = NordicColors.AccentPrimary,
    filledAccent: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseColor = remember(accentTint, filledAccent) {
        when {
            filledAccent -> accentTint
            accentTint == NordicColors.SuccessMuted || accentTint == Color(0xFF10B981) -> ClayColors.TileEmerald
            accentTint == NordicColors.AlertDanger || accentTint == NordicColors.AlertMuted -> ClayColors.TileRose
            accentTint == Color(0xFFF59E0B) || accentTint == Color(0xFFFBBF24) || accentTint == Color(0xFFEBCB8B) -> ClayColors.TileAmber
            else -> ClayColors.TileViolet
        }
    }

    val topLeft = if (filledAccent) {
        Color(
            red = (baseColor.red * 1.15f).coerceAtMost(1f),
            green = (baseColor.green * 1.15f).coerceAtMost(1f),
            blue = (baseColor.blue * 1.10f).coerceAtMost(1f)
        )
    } else {
        Color(
            red = (baseColor.red * 1.08f).coerceAtMost(1f),
            green = (baseColor.green * 1.08f).coerceAtMost(1f),
            blue = (baseColor.blue * 1.08f).coerceAtMost(1f)
        )
    }
    val bottomRight = Color(
        red = baseColor.red * 0.88f,
        green = baseColor.green * 0.88f,
        blue = baseColor.blue * 0.88f
    )

    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 8.dp,
                shape = shape,
                clip = false,
                ambientColor = ClayColors.OuterShadowAmbient,
                spotColor = ClayColors.OuterShadowSpot
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(topLeft, bottomRight)))
            .matteClayCushion(
                topAlpha = if (filledAccent) 0.24f else 0.13f,
                leftAlpha = 0.08f,
                bottomAlpha = 0.45f,
                rightAlpha = 0.28f,
                highlightColor = if (filledAccent) Color.White else ClayColors.CushionLight,
                shadowColor = if (filledAccent) ClayColors.PrimaryInnerShadow else ClayColors.CushionShadow,
                topSpreadDp = 10.dp,
                leftSpreadDp = 8.dp,
                bottomSpreadDp = 12.dp,
                rightSpreadDp = 8.dp,
                cornerRadiusDp = cornerRadius,
                microRimAlpha = if (filledAccent) 0.14f else 0.085f
            ),
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
fun ClayIconBadge(
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    cornerRadius: Dp = 16.dp,
    accentTint: Color = NordicColors.AccentPrimary,
    filledAccent: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    ClayIconTile(
        modifier = modifier,
        size = size,
        cornerRadius = cornerRadius,
        accentTint = accentTint,
        filledAccent = filledAccent,
        content = content
    )
}

/**
 * Embossed 3D clay glyph with vertical clay gradient tint + soft bottom shadow depth.
 */
@Composable
fun ClayVectorIcon(
    imageVector: ImageVector,
    modifier: Modifier = Modifier,
    topColor: Color = if (BlockerThemeState.isDark) Color(0xFFA7EBF2) else Color(0xFF26658C),
    bottomColor: Color = if (BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF023859)
) {
    val gradBrush = remember(topColor, bottomColor) {
        Brush.verticalGradient(listOf(topColor, bottomColor))
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = ClayColors.CushionShadow.copy(alpha = 0.30f),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 2.dp, start = 1.dp)
        )
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(brush = gradBrush, blendMode = BlendMode.SrcIn)
                }
        )
    }
}

@Composable
fun ClayVectorIcon(
    painter: Painter,
    modifier: Modifier = Modifier,
    topColor: Color = if (BlockerThemeState.isDark) Color(0xFFA7EBF2) else Color(0xFF26658C),
    bottomColor: Color = if (BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF023859)
) {
    val gradBrush = remember(topColor, bottomColor) {
        Brush.verticalGradient(listOf(topColor, bottomColor))
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            painter = painter,
            contentDescription = null,
            tint = ClayColors.CushionShadow.copy(alpha = 0.30f),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 2.dp, start = 1.dp)
        )
        Icon(
            painter = painter,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(brush = gradBrush, blendMode = BlendMode.SrcIn)
                }
        )
    }
}

/**
 * Puffy, borderless matte clay status pill (`Accessibility`, `Admin Lock`, `RAM Guard`,
 * `Standby`, `Last 7 Days`, `PROTECTION INACTIVE`).
 */
@Composable
fun ClayPill(
    label: String,
    modifier: Modifier = Modifier,
    tone: ClayPillTone = ClayPillTone.NEUTRAL,
    icon: ImageVector? = null,
    dotColor: Color? = null,
    dotAlpha: Float = 1f,
    small: Boolean = false,
    fontSizeOverride: TextUnit? = null,
    fontWeight: FontWeight = FontWeight.SemiBold,
    onClick: (() -> Unit)? = null
) {
    val targetText = when (tone) {
        ClayPillTone.ACCENT -> Color.White
        ClayPillTone.EMERALD -> ClayColors.EmeraldText
        ClayPillTone.CRIMSON -> ClayColors.CrimsonText
        ClayPillTone.AMBER -> ClayColors.AmberText
        ClayPillTone.NEUTRAL -> ClayColors.NeutralChipText
    }
    val textClr by animateColorAsState(targetText, tween(180), label = "clay_pill_text")

    val isDark = BlockerThemeState.isDark
    val bgBrush = when (tone) {
        ClayPillTone.ACCENT -> Brush.linearGradient(
            listOf(Color(0xFF26658C), Color(0xFF1B5478))
        )
        ClayPillTone.EMERALD -> Brush.linearGradient(
            if (isDark) listOf(Color(0xFF0B3F36), ClayColors.EmeraldBody)
            else listOf(Color(0xFFECFDF5), ClayColors.EmeraldBody)
        )
        ClayPillTone.CRIMSON -> Brush.linearGradient(
            if (isDark) listOf(Color(0xFF3D1C26), ClayColors.CrimsonBody)
            else listOf(Color(0xFFFFF1F2), ClayColors.CrimsonBody)
        )
        ClayPillTone.AMBER -> Brush.linearGradient(
            if (isDark) listOf(Color(0xFF3B2E17), ClayColors.AmberBody)
            else listOf(Color(0xFFFFFBEB), ClayColors.AmberBody)
        )
        ClayPillTone.NEUTRAL -> Brush.linearGradient(
            if (isDark) listOf(Color(0xFF063759), ClayColors.NeutralChipBody)
            else listOf(Color(0xFFD9EEF4), ClayColors.NeutralChipBody)
        )
    }

    val shape = CircleShape
    val padH = if (small) 10.dp else 13.dp
    val padV = if (small) 5.dp else 7.dp
    val resolvedFontSize: TextUnit = fontSizeOverride ?: if (small) 10.5.sp else 11.5.sp
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Row(
        modifier = modifier
            .shadow(
                elevation = if (tone == ClayPillTone.ACCENT) 8.dp else 6.dp,
                shape = shape,
                clip = false,
                ambientColor = if (tone == ClayPillTone.ACCENT) ClayColors.PrimaryShadowAmbient else ClayColors.OuterShadowAmbient,
                spotColor = if (tone == ClayPillTone.ACCENT) ClayColors.PrimaryShadowSpot else ClayColors.OuterShadowSpot
            )
            .clip(shape)
            .background(bgBrush)
            .matteClayCushion(
                topAlpha = if (tone == ClayPillTone.ACCENT) 0.20f else 0.11f,
                leftAlpha = 0.07f,
                bottomAlpha = 0.42f,
                rightAlpha = 0.22f,
                highlightColor = if (tone == ClayPillTone.ACCENT) Color.White else ClayColors.CushionLight,
                shadowColor = if (tone == ClayPillTone.ACCENT) ClayColors.PrimaryInnerShadow else ClayColors.CushionShadow,
                topSpreadDp = 8.dp,
                leftSpreadDp = 6.dp,
                bottomSpreadDp = 10.dp,
                rightSpreadDp = 8.dp,
                cornerRadiusDp = 18.dp,
                microRimAlpha = if (tone == ClayPillTone.ACCENT) 0.14f else 0.075f
            )
            .then(clickMod)
            .padding(horizontal = padH, vertical = padV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textClr,
                modifier = Modifier.size(if (small) 11.dp else 13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
        } else if (dotColor != null) {
            Box(
                modifier = Modifier.size(if (small) 10.dp else 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(dotAlpha * 0.28f)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Box(
                    modifier = Modifier
                        .size(if (small) 5.5.dp else 6.5.dp)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Spacer(modifier = Modifier.width(5.dp))
        }

        Text(
            text = label,
            color = textClr,
            fontSize = resolvedFontSize,
            fontWeight = fontWeight,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            letterSpacing = 0.2.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Debossed / Pressed-In Clay Well (#13121E) with soft top/left inner shadow and subtle bottom/right
 * inner highlight lip — ideal for Daily Blocked Activity chart, search/text inputs, and tab tracks.
 */
@Composable
fun ClayWell(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(ClayColors.WellBody)
            .drawWithCache {
                val topH = 12.dp.toPx().coerceAtMost(size.height * 0.5f)
                val leftW = 10.dp.toPx().coerceAtMost(size.width * 0.45f)
                val botH = 8.dp.toPx().coerceAtMost(size.height * 0.4f)
                val rightW = 8.dp.toPx().coerceAtMost(size.width * 0.4f)

                val topShadow = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to ClayColors.WellInnerShadow,
                        0.5f to ClayColors.WellInnerShadow.copy(alpha = 0.16f),
                        1f to Color.Transparent
                    ),
                    startY = 0f,
                    endY = topH
                )
                val leftShadow = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to ClayColors.WellInnerShadow.copy(alpha = 0.36f),
                        0.5f to ClayColors.WellInnerShadow.copy(alpha = 0.12f),
                        1f to Color.Transparent
                    ),
                    startX = 0f,
                    endX = leftW
                )
                val botLight = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        1f to ClayColors.WellInnerLight
                    ),
                    startY = (size.height - botH).coerceAtLeast(0f),
                    endY = size.height
                )
                val rightLight = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        1f to ClayColors.WellInnerLight.copy(alpha = 0.06f)
                    ),
                    startX = (size.width - rightW).coerceAtLeast(0f),
                    endX = size.width
                )

                onDrawWithContent {
                    drawContent()
                    drawRect(topShadow, topLeft = Offset.Zero, size = Size(size.width, topH))
                    drawRect(leftShadow, topLeft = Offset.Zero, size = Size(leftW, size.height))
                    drawRect(
                        botLight,
                        topLeft = Offset(0f, (size.height - botH).coerceAtLeast(0f)),
                        size = Size(size.width, botH)
                    )
                    drawRect(
                        rightLight,
                        topLeft = Offset((size.width - rightW).coerceAtLeast(0f), 0f),
                        size = Size(rightW, size.height)
                    )
                }
            }
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun ClayRecessedTrack(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    contentPadding: PaddingValues = PaddingValues(6.dp),
    content: @Composable BoxScope.() -> Unit
) {
    ClayWell(
        modifier = modifier,
        shape = shape,
        contentPadding = contentPadding,
        content = content
    )
}

/**
 * Shared recessed / inward Luna Clay container matching Web screen input geometry:
 * sunken surface (#D4EBF2 Light / #02233E Dark), inset top-left dark bevel + soft bottom-right
 * highlight lip, and rounded 15.dp corners with zero harsh flat border stroke.
 */
@Composable
fun RecessedClayContainer(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 15.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val isDark = BlockerThemeState.isDark
    val haptics = LocalHapticFeedback.current
    val bevelBrush = Brush.linearGradient(
        listOf(
            if (isDark) Color(0xFF010E22).copy(alpha = 0.72f) else Color(0xFF023859).copy(alpha = 0.22f),
            if (isDark) Color(0xFFA7EBF2).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)
        )
    )
    val clickMod = if (onClick != null) {
        Modifier
            .clip(shape)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
    } else {
        Modifier
    }

    ClayWell(
        modifier = modifier
            .then(clickMod)
            .border(width = 1.dp, brush = bevelBrush, shape = shape),
        shape = shape,
        contentPadding = contentPadding,
        content = content
    )
}

/**
 * Pressed-in / recessed Luna Clay text input matching ClayWell geometry:
 * sunken surface (#D4EBF2 Light / #02233E Dark), inset top-left dark bevel + soft bottom-right highlight,
 * and rounded 15.dp corners with high-contrast text & placeholder styling.
 */
@Composable
fun RecessedClayTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    inputModifier: Modifier = Modifier,
    label: String? = null,
    leadingIcon: ImageVector? = null,
    singleLine: Boolean = true,
    textAlign: TextAlign = TextAlign.Start,
    fontSize: TextUnit = 13.5.sp,
    fontWeight: FontWeight = FontWeight.Medium,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    cornerRadius: Dp = 15.dp
) {
    val contentAlign = if (textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart
    RecessedClayContainer(
        modifier = modifier,
        cornerRadius = cornerRadius,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = if (label != null) 9.dp else 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = NordicColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                if (label != null) {
                    Text(
                        text = label,
                        color = NordicColors.TextMuted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = contentAlign
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = NordicColors.TextMuted,
                            fontSize = fontSize,
                            fontWeight = fontWeight,
                            textAlign = textAlign,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = singleLine,
                        keyboardOptions = keyboardOptions,
                        textStyle = TextStyle(
                            color = NordicColors.TextPrimary,
                            fontSize = fontSize,
                            fontWeight = fontWeight,
                            textAlign = textAlign,
                            fontFeatureSettings = "tnum"
                        ),
                        cursorBrush = SolidColor(NordicColors.AccentPrimary),
                        modifier = inputModifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * Lightweight zero-blur dimmed popup backdrop (`#040408` @ 62% alpha) with 160ms fade animation.
 */
@Composable
fun DimmedPopupScrim(
    onDismissRequest: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val alphaAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        alphaAnim.animateTo(1f, animationSpec = tween(durationMillis = 160))
    }

    val clickMod = if (onDismissRequest != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onDismissRequest
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ClayColors.DimmedPopupScrim.copy(alpha = 0.62f * alphaAnim.value))
            .then(clickMod),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Multi-layered futuristic 3D Clay vector glyphs inspired by Blocker's cross-platform
 * ClayIcons design system (zero blur, soft gradient bodies, crisp catchlights).
 */
@Composable
fun ClayShieldCheckGlyph(
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sx = w / 40f
        val sy = h / 40f

        val shieldPath = Path().apply {
            moveTo(20f * sx, 3.8f * sy)
            lineTo(7.5f * sx, 8.8f * sy)
            lineTo(7.5f * sx, 18.6f * sy)
            cubicTo(7.5f * sx, 27.1f * sy, 12.9f * sx, 34.4f * sy, 20f * sx, 36.2f * sy)
            cubicTo(27.1f * sx, 34.4f * sy, 32.5f * sx, 27.1f * sy, 32.5f * sx, 18.6f * sy)
            lineTo(32.5f * sx, 8.8f * sy)
            close()
        }

        val bodyBrush = if (active) {
            Brush.linearGradient(
                listOf(Color(0xFFA7EBF2), Color(0xFF54ACBF), Color(0xFF26658C)),
                start = Offset(6f * sx, 4f * sy),
                end = Offset(34f * sx, 36f * sy)
            )
        } else {
            Brush.linearGradient(
                listOf(Color(0xFF608EA0), Color(0xFF2B5B73), Color(0xFF023859)),
                start = Offset(6f * sx, 4f * sy),
                end = Offset(34f * sx, 36f * sy)
            )
        }

        drawPath(shieldPath, brush = bodyBrush)

        // Inner catchlight crescent
        val glossPath = Path().apply {
            moveTo(10f * sx, 10.6f * sy)
            lineTo(20f * sx, 6.4f * sy)
            lineTo(26f * sx, 8.0f * sy)
            cubicTo(19f * sx, 8.2f * sy, 13.5f * sx, 12.2f * sy, 10.4f * sx, 18.2f * sy)
            close()
        }
        drawPath(glossPath, color = Color.White.copy(alpha = 0.28f))

        // Inner frosted core capsule
        drawRoundRect(
            color = Color.White.copy(alpha = 0.16f),
            topLeft = Offset(11.5f * sx, 13.5f * sy),
            size = Size(17f * sx, 13f * sy),
            cornerRadius = CornerRadius(6.5f * sx, 6.5f * sy)
        )

        if (active) {
            val checkPath = Path().apply {
                moveTo(14.2f * sx, 20.4f * sy)
                lineTo(18.1f * sx, 24.3f * sy)
                lineTo(25.9f * sx, 16.5f * sy)
            }
            drawPath(
                path = checkPath,
                brush = Brush.linearGradient(
                    listOf(Color(0xFFA7F3D0), Color(0xFF10B981), Color(0xFF059669)),
                    start = Offset(13f * sx, 14f * sy),
                    end = Offset(27f * sx, 26f * sy)
                ),
                style = Stroke(
                    width = 3.5f * minOf(sx, sy),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        } else {
            val pauseBarLeft = Offset(17.2f * sx, 16.5f * sy)
            val pauseBarRight = Offset(22.8f * sx, 16.5f * sy)
            drawLine(
                color = Color(0xFFF59E0B),
                start = pauseBarLeft,
                end = Offset(17.2f * sx, 23.5f * sy),
                strokeWidth = 3f * sx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xFFF59E0B),
                start = pauseBarRight,
                end = Offset(22.8f * sx, 23.5f * sy),
                strokeWidth = 3f * sx,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun ClayTelemetryPulseGlyph(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sx = w / 36f
        val sy = h / 36f

        val wavePath = Path().apply {
            moveTo(4f * sx, 23f * sy)
            cubicTo(9f * sx, 23f * sy, 10f * sx, 11f * sy, 15f * sx, 11f * sy)
            cubicTo(19f * sx, 11f * sy, 19f * sx, 25f * sy, 23f * sx, 25f * sy)
            cubicTo(27f * sx, 25f * sy, 28f * sx, 14f * sy, 32f * sx, 14f * sy)
        }
        drawPath(
            path = wavePath,
            brush = Brush.horizontalGradient(
                listOf(Color(0xFF5CE0B8), Color(0xFFA7EBF2), Color(0xFF54ACBF))
            ),
            style = Stroke(width = 3.2f * minOf(sx, sy), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(
            color = Color(0xFF5CE0B8),
            radius = 2.8f * minOf(sx, sy),
            center = Offset(32f * sx, 14f * sy)
        )
    }
}

@Composable
fun ClayEyeShieldGlyph(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sx = w / 40f
        val sy = h / 40f

        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFFA7EBF2), Color(0xFF54ACBF), Color(0xFF26658C)),
                start = Offset(5f * sx, 7f * sy),
                end = Offset(35f * sx, 33f * sy)
            ),
            topLeft = Offset(5f * sx, 8f * sy),
            size = Size(30f * sx, 24f * sy),
            cornerRadius = CornerRadius(7.5f * sx, 7.5f * sy)
        )
        drawRect(
            color = Color.White.copy(alpha = 0.25f),
            topLeft = Offset(5f * sx, 14f * sy),
            size = Size(30f * sx, 1.8f * sy)
        )
        drawCircle(color = Color.White, radius = 1.4f * sx, center = Offset(9.5f * sx, 11f * sy))
        drawCircle(color = Color.White.copy(alpha = 0.7f), radius = 1.4f * sx, center = Offset(13.5f * sx, 11f * sy))

        val eyePath = Path().apply {
            moveTo(12f * sx, 23f * sy)
            cubicTo(15.5f * sx, 18.2f * sy, 24.5f * sx, 18.2f * sy, 28f * sx, 23f * sy)
            cubicTo(24.5f * sx, 27.8f * sy, 15.5f * sx, 27.8f * sy, 12f * sx, 23f * sy)
            close()
        }
        drawPath(eyePath, color = Color.White.copy(alpha = 0.22f))
        drawCircle(
            color = Color(0xFF5CE0B8),
            radius = 3.2f * minOf(sx, sy),
            center = Offset(20f * sx, 23f * sy)
        )
        drawCircle(
            color = Color.White,
            radius = 1.3f * minOf(sx, sy),
            center = Offset(19.2f * sx, 22.2f * sy)
        )
    }
}

@Composable
fun ClayLockGlyph(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sx = w / 40f
        val sy = h / 40f

        val shackle = Path().apply {
            moveTo(13f * sx, 18f * sy)
            lineTo(13f * sx, 13.5f * sy)
            cubicTo(13f * sx, 9.2f * sy, 16.1f * sx, 6f * sy, 20f * sx, 6f * sy)
            cubicTo(23.9f * sx, 6f * sy, 27f * sx, 9.2f * sy, 27f * sx, 13.5f * sy)
            lineTo(27f * sx, 18f * sy)
        }
        drawPath(
            path = shackle,
            brush = Brush.verticalGradient(listOf(Color(0xFFA7EBF2), Color(0xFF54ACBF))),
            style = Stroke(width = 4.2f * minOf(sx, sy), cap = StrokeCap.Round)
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFF54ACBF), Color(0xFF26658C), Color(0xFF023859)),
                start = Offset(8f * sx, 16f * sy),
                end = Offset(32f * sx, 35f * sy)
            ),
            topLeft = Offset(8.5f * sx, 16.5f * sy),
            size = Size(23f * sx, 18f * sy),
            cornerRadius = CornerRadius(7f * sx, 7f * sy)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.25f),
            topLeft = Offset(11.5f * sx, 19f * sy),
            size = Size(9f * sx, 2.5f * sy),
            cornerRadius = CornerRadius(1.25f * sx, 1.25f * sy)
        )
        drawCircle(
            color = Color(0xFFF0F9FC),
            radius = 2.4f * minOf(sx, sy),
            center = Offset(20f * sx, 24.4f * sy)
        )
        drawRoundRect(
            color = Color(0xFFF0F9FC),
            topLeft = Offset(18.8f * sx, 25.2f * sy),
            size = Size(2.4f * sx, 4.4f * sy),
            cornerRadius = CornerRadius(1.2f * sx, 1.2f * sy)
        )
    }
}

@Composable
fun ClayCircleToggleButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isDark = BlockerThemeState.isDark

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "clay_circle_scale"
    )

    val bgBrush = remember(selected, isDark) {
        when {
            selected && isDark -> Brush.linearGradient(
                listOf(Color(0xFF54ACBF), Color(0xFF26658C))
            )
            selected -> Brush.linearGradient(
                listOf(Color(0xFF26658C), Color(0xFF1B5478))
            )
            isDark -> Brush.linearGradient(
                listOf(Color(0xFF073B60), Color(0xFF042E4D))
            )
            else -> Brush.linearGradient(
                listOf(Color(0xFFF4FBFD), Color(0xFFDCEFF5))
            )
        }
    }
    val labelColor = if (selected) Color.White else if (isDark) NordicColors.TextPrimary else Color(0xFF023859)

    Box(
        modifier = modifier
            .requiredSize(size)
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(
                elevation = if (selected) 7.dp else 5.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = if (selected) ClayColors.PrimaryShadowAmbient else ClayColors.OuterShadowAmbient,
                spotColor = if (selected) ClayColors.PrimaryShadowSpot else ClayColors.OuterShadowSpot
            )
            .clip(CircleShape)
            .background(bgBrush)
            .matteClayCushion(
                topAlpha = if (selected) 0.24f else if (isDark) 0.14f else 0.72f,
                leftAlpha = if (selected) 0.12f else if (isDark) 0.08f else 0.35f,
                bottomAlpha = if (selected) 0.44f else if (isDark) 0.42f else 0.16f,
                rightAlpha = if (selected) 0.22f else if (isDark) 0.20f else 0.10f,
                highlightColor = if (selected || !isDark) Color.White else ClayColors.CushionLight,
                shadowColor = if (selected) ClayColors.PrimaryInnerShadow else ClayColors.CushionShadow,
                topSpreadDp = 8.dp,
                leftSpreadDp = 7.dp,
                bottomSpreadDp = 9.dp,
                rightSpreadDp = 7.dp,
                cornerRadiusDp = size / 2f,
                microRimAlpha = if (selected) 0.16f else if (isDark) 0.12f else 0.52f
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = labelColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun InfoTooltipIcon(
    text: String,
    modifier: Modifier = Modifier
) {
    if (text.isBlank()) return
    val expanded = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val isDark = BlockerThemeState.isDark

    Box(
        modifier = modifier
            .requiredSize(22.dp)
            .aspectRatio(1f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .requiredSize(22.dp)
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(if (isDark) Color(0xFF02233E) else Color(0xFFD4EBF2))
                .clickable { expanded.value = !expanded.value },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = CyberIcons.HelpOutline,
                contentDescription = "Info",
                tint = NordicColors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
        }

        if (expanded.value) {
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopStart,
                onDismissRequest = { expanded.value = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 24.dp, end = 12.dp)
                        .widthIn(min = 180.dp, max = 300.dp)
                        .shadow(
                            elevation = 10.dp,
                            shape = RoundedCornerShape(14.dp),
                            ambientColor = ClayColors.OuterShadowAmbient,
                            spotColor = ClayColors.OuterShadowSpot
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDark) Color(0xFF042E4D) else Color(0xFFF4FBFD))
                        .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(14.dp))
                        .clickable { expanded.value = false }
                        .padding(horizontal = 13.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = text,
                        color = NordicColors.TextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 16.5.sp
                    )
                }
            }
        }
    }
}
