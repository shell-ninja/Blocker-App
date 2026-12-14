package com.blocker.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.ui.theme.NordicColors

/**
 * Color tokens strictly implementing matte-satin Claymorphism over Blocker's dark
 * obsidian & royal-purple palette. Zero blur, zero sharp wireframe borders, zero hard gloss splits.
 */
object ClayColors {
    val CanvasBg = Color(0xFF0D0C15)

    // Raised Dark Clay Card Body (~5% smooth tonal shift across top-left -> bottom-right)
    val CardTopLeft = Color(0xFF1F1D2E)
    val CardBody = Color(0xFF1D1B2B)
    val CardBottomRight = Color(0xFF191726)

    // Elevated Hero / Featured Clay Card Body
    val HeroTopLeft = Color(0xFF28233E)
    val HeroBody = Color(0xFF242038)
    val HeroBottomRight = Color(0xFF1F1B30)

    // Recessed / Debossed Well
    val WellBody = Color(0xFF13121E)
    val WellInnerShadow = Color.Black.copy(alpha = 0.45f)
    val WellInnerLight = Color(0xFFB8A9FF).copy(alpha = 0.08f)

    // Cushion Highlight & Inner Shadow
    val CushionLight = Color(0xFFB8A9FF)
    val CushionShadow = Color(0xFF06050B)
    val OuterShadowAmbient = Color(0xCC040308)
    val OuterShadowSpot = Color(0xE6030208)

    // Primary Purple Matte-Satin Clay
    val PrimaryTopLeft = Color(0xFF8F6BFF)
    val PrimaryMid = Color(0xFF7C53FA)
    val PrimaryBottomRight = Color(0xFF6339E3)
    val PrimaryShadowAmbient = Color(0xFF5D34E0)
    val PrimaryShadowSpot = Color(0xFF4C24CC)
    val PrimaryInnerShadow = Color(0xFF2E1280)

    // Destructive Crimson Matte-Satin Clay
    val DangerTopLeft = Color(0xFFFF6E89)
    val DangerMid = Color(0xFFEC3D60)
    val DangerBottomRight = Color(0xFFC51D43)
    val DangerShadow = Color(0xFF6B0B24)

    // Secondary Raised Dark Clay
    val SecondaryTopLeft = Color(0xFF29263D)
    val SecondaryBottomRight = Color(0xFF201D30)

    // Semantic Matte Clay Chips (no outline strokes)
    val EmeraldBody = Color(0xFF17332C)
    val EmeraldText = Color(0xFF5CE0B8)
    val CrimsonBody = Color(0xFF331924)
    val CrimsonText = Color(0xFFFF708D)
    val AmberBody = Color(0xFF312617)
    val AmberText = Color(0xFFFBBF24)
    val AccentChipBody = Color(0xFF2B234A)
    val AccentChipText = Color(0xFFC4B5FD)
    val NeutralChipBody = Color(0xFF242136)
    val NeutralChipText = Color(0xFFC7C2DF)

    // Semantic Clay Icon Tile Pads
    val TileViolet = Color(0xFF2A2444)
    val TileEmerald = Color(0xFF18362F)
    val TileRose = Color(0xFF381C29)
    val TileAmber = Color(0xFF352818)

    // Dimmed popup scrim
    val DimmedPopupScrim = Color(0xFF040408).copy(alpha = 0.62f)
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
 * Smooth, multi-stop diffused inner pillow cushion shader using drawWithCache.
 * Produces soft matte-satin 3D curvature without hard gloss splits or sharp borders.
 */
fun Modifier.matteClayCushion(
    topAlpha: Float = 0.14f,
    leftAlpha: Float = 0.08f,
    bottomAlpha: Float = 0.48f,
    rightAlpha: Float = 0.30f,
    highlightColor: Color = ClayColors.CushionLight,
    shadowColor: Color = ClayColors.CushionShadow,
    topSpreadDp: Dp = 18.dp,
    leftSpreadDp: Dp = 14.dp,
    bottomSpreadDp: Dp = 20.dp,
    rightSpreadDp: Dp = 14.dp
): Modifier = this.drawWithCache {
    val topH = topSpreadDp.toPx().coerceAtMost(size.height * 0.65f)
    val leftW = leftSpreadDp.toPx().coerceAtMost(size.width * 0.55f)
    val botH = bottomSpreadDp.toPx().coerceAtMost(size.height * 0.65f)
    val rightW = rightSpreadDp.toPx().coerceAtMost(size.width * 0.55f)

    val topBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0f to highlightColor.copy(alpha = topAlpha),
            0.45f to highlightColor.copy(alpha = topAlpha * 0.35f),
            1f to Color.Transparent
        ),
        startY = 0f,
        endY = topH
    )
    val leftBrush = Brush.horizontalGradient(
        colorStops = arrayOf(
            0f to highlightColor.copy(alpha = leftAlpha),
            0.45f to highlightColor.copy(alpha = leftAlpha * 0.35f),
            1f to Color.Transparent
        ),
        startX = 0f,
        endX = leftW
    )
    val botBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0f to Color.Transparent,
            0.55f to shadowColor.copy(alpha = bottomAlpha * 0.42f),
            1f to shadowColor.copy(alpha = bottomAlpha)
        ),
        startY = (size.height - botH).coerceAtLeast(0f),
        endY = size.height
    )
    val rightBrush = Brush.horizontalGradient(
        colorStops = arrayOf(
            0f to Color.Transparent,
            0.55f to shadowColor.copy(alpha = rightAlpha * 0.42f),
            1f to shadowColor.copy(alpha = rightAlpha)
        ),
        startX = (size.width - rightW).coerceAtLeast(0f),
        endX = size.width
    )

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
    }
}

/**
 * Plump matte-satin inflated Clay Card:
 * Hardware outer drop shadow + seamless diagonal tonal fill + soft inner pillow cushion.
 * Zero blur, zero sharp borders, zero hard gloss split.
 */
@Composable
fun ClayCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    @Suppress("UNUSED_PARAMETER") bevelHeight: Dp = 0.dp,
    tone: ClayTone = ClayTone.DARK,
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "clay_card_scale"
    )

    val (topLeftColor, bottomRightColor) = remember(tone, active) {
        when {
            tone == ClayTone.HERO || active -> ClayColors.HeroTopLeft to ClayColors.HeroBottomRight
            tone == ClayTone.DANGER -> Color(0xFF2B1823) to Color(0xFF22131C)
            tone == ClayTone.WARN -> Color(0xFF292217) to Color(0xFF211B12)
            tone == ClayTone.SUCCESS -> Color(0xFF172D27) to Color(0xFF132520)
            tone == ClayTone.ACCENT -> Color(0xFF2C234B) to Color(0xFF231B3E)
            else -> ClayColors.CardTopLeft to ClayColors.CardBottomRight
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
                elevation = 14.dp,
                shape = shape,
                clip = false,
                ambientColor = ClayColors.OuterShadowAmbient,
                spotColor = ClayColors.OuterShadowSpot
            )
            .clip(shape)
            .background(bodyGradient)
            .matteClayCushion(
                topAlpha = if (tone == ClayTone.HERO || active) 0.16f else 0.14f,
                leftAlpha = 0.08f,
                bottomAlpha = 0.48f,
                rightAlpha = 0.30f,
                highlightColor = if (tone == ClayTone.DANGER) Color(0xFFFFA5BA) else ClayColors.CushionLight,
                shadowColor = ClayColors.CushionShadow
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

    val gradientColors = remember(style, enabled) {
        when {
            !enabled -> listOf(Color(0xFF211F31), Color(0xFF1A1828))
            style == ClayButtonStyle.PRIMARY -> listOf(Color(0xFF8E6AFF), Color(0xFF7449F6), Color(0xFF6237E0))
            style == ClayButtonStyle.DESTRUCTIVE -> listOf(ClayColors.DangerTopLeft, ClayColors.DangerMid, ClayColors.DangerBottomRight)
            style == ClayButtonStyle.SECONDARY -> listOf(ClayColors.SecondaryTopLeft, ClayColors.SecondaryBottomRight)
            else -> listOf(Color(0xFF1B1929), Color(0xFF161522))
        }
    }
    val shadowAmbient = when {
        !enabled -> Color(0x66040308)
        style == ClayButtonStyle.PRIMARY -> ClayColors.PrimaryShadowAmbient
        style == ClayButtonStyle.DESTRUCTIVE -> Color(0xFF881337)
        else -> ClayColors.OuterShadowAmbient
    }
    val shadowSpot = when {
        !enabled -> Color(0x88030208)
        style == ClayButtonStyle.PRIMARY -> ClayColors.PrimaryShadowSpot
        style == ClayButtonStyle.DESTRUCTIVE -> Color(0xFF6B0B24)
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
                topAlpha = if (enabled && (style == ClayButtonStyle.PRIMARY || style == ClayButtonStyle.DESTRUCTIVE)) 0.28f else 0.12f,
                leftAlpha = 0.14f,
                bottomAlpha = 0.48f,
                rightAlpha = 0.28f,
                highlightColor = Color.White,
                shadowColor = innerShadowClr,
                topSpreadDp = 14.dp,
                leftSpreadDp = 12.dp,
                bottomSpreadDp = 16.dp,
                rightSpreadDp = 12.dp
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
            horizontal = if (compact) 14.dp else 20.dp,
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
            fontSize = if (compact) 12.5.sp else 14.5.sp,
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
            horizontal = if (compact) 14.dp else 18.dp,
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
            fontSize = if (compact) 12.5.sp else 14.sp,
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
                topAlpha = if (filledAccent) 0.28f else 0.16f,
                leftAlpha = 0.10f,
                bottomAlpha = 0.45f,
                rightAlpha = 0.28f,
                highlightColor = if (filledAccent) Color.White else ClayColors.CushionLight,
                shadowColor = if (filledAccent) ClayColors.PrimaryInnerShadow else ClayColors.CushionShadow,
                topSpreadDp = 12.dp,
                leftSpreadDp = 10.dp,
                bottomSpreadDp = 14.dp,
                rightSpreadDp = 10.dp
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
    topColor: Color = Color(0xFFC4B5FD),
    bottomColor: Color = Color(0xFF8B5CF6)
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
    topColor: Color = Color(0xFFC4B5FD),
    bottomColor: Color = Color(0xFF8B5CF6)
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

    val bgBrush = when (tone) {
        ClayPillTone.ACCENT -> Brush.linearGradient(
            listOf(ClayColors.PrimaryTopLeft, ClayColors.PrimaryMid, ClayColors.PrimaryBottomRight)
        )
        ClayPillTone.EMERALD -> Brush.linearGradient(
            listOf(Color(0xFF1A3A32), ClayColors.EmeraldBody)
        )
        ClayPillTone.CRIMSON -> Brush.linearGradient(
            listOf(Color(0xFF391C28), ClayColors.CrimsonBody)
        )
        ClayPillTone.AMBER -> Brush.linearGradient(
            listOf(Color(0xFF372B1A), ClayColors.AmberBody)
        )
        ClayPillTone.NEUTRAL -> Brush.linearGradient(
            listOf(Color(0xFF28243C), ClayColors.NeutralChipBody)
        )
    }

    val shape = CircleShape
    val padH = if (small) 10.dp else 13.dp
    val padV = if (small) 5.dp else 7.dp
    val fontSize: TextUnit = if (small) 10.5.sp else 11.5.sp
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
                topAlpha = if (tone == ClayPillTone.ACCENT) 0.24f else 0.14f,
                leftAlpha = 0.08f,
                bottomAlpha = 0.42f,
                rightAlpha = 0.24f,
                highlightColor = if (tone == ClayPillTone.ACCENT) Color.White else ClayColors.CushionLight,
                shadowColor = if (tone == ClayPillTone.ACCENT) ClayColors.PrimaryInnerShadow else ClayColors.CushionShadow,
                topSpreadDp = 10.dp,
                leftSpreadDp = 8.dp,
                bottomSpreadDp = 12.dp,
                rightSpreadDp = 8.dp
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
                modifier = Modifier
                    .size(if (small) 5.dp else 6.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }

        Text(
            text = label,
            color = textClr,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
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
