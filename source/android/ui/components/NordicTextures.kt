package com.blocker.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.blocker.ui.theme.BlockerThemeState
import com.blocker.ui.theme.NordicColors

object BackgroundPatternCache {
    @Volatile
    private var cachedBitmap: androidx.compose.ui.graphics.ImageBitmap? = null

    fun get(context: android.content.Context): androidx.compose.ui.graphics.ImageBitmap? {
        val existing = cachedBitmap
        if (existing != null) return existing
        return synchronized(this) {
            val current = cachedBitmap
            if (current != null) return current
            runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 2
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                context.assets.open("bg-pattern.jpg").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
                }
            }.getOrNull()?.also {
                cachedBitmap = it
            }
        }
    }
}

/**
 * Full-screen Warm Deep Obsidian canvas (#0D0C15) with ultra-clean futuristic dual radial
 * ambient lighting matching Blocker's cross-platform dark clay canvas without photographic clutter.
 */
@Composable
fun RoyalObsidianBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = BlockerThemeState.isDark
    val bgColor = ClayColors.CanvasBg
    val bgEnd = ClayColors.CanvasBgEnd
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val maxDim = maxOf(size.width, size.height).coerceAtLeast(1f)
                val bgGradient = Brush.verticalGradient(listOf(bgColor, bgEnd))
                val topLeftAura = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color(0xFF54ACBF).copy(alpha = if (isDark) 0.14f else 0.06f),
                        0.45f to Color(0xFF26658C).copy(alpha = if (isDark) 0.06f else 0.025f),
                        1f to Color.Transparent
                    ),
                    center = Offset(size.width * 0.14f, size.height * 0.06f),
                    radius = maxDim * 0.58f
                )
                val bottomRightAura = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color(0xFFA7EBF2).copy(alpha = if (isDark) 0.07f else 0.03f),
                        0.45f to Color(0xFF023859).copy(alpha = if (isDark) 0.08f else 0.02f),
                        1f to Color.Transparent
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.84f),
                    radius = maxDim * 0.54f
                )
                onDrawBehind {
                    drawRect(bgGradient)
                    drawRect(topLeftAura)
                    drawRect(bottomRightAura)
                }
            }
    ) {
        content()
    }
}

@Composable
fun NordicTexturedScaffold(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize(),
        content = content
    )
}

fun Modifier.nordicBackgroundTexture(): Modifier = this.background(ClayColors.CanvasBg)

/**
 * Plump matte-satin Hero Card retaining the botanical amethyst crest watermark across the right quadrant,
 * using outer hardware shadow + inner clay pillow cushion (zero blur, zero outline borders, zero hard gloss split).
 */
@Composable
fun NordicFoliageHeroCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardShape = RoundedCornerShape(26.dp)
    val clickModifier = if (onClick != null) Modifier.pressScaleClickable(onClick = onClick) else Modifier
    val bodyGradient = remember {
        Brush.linearGradient(listOf(ClayColors.HeroTopLeft, ClayColors.HeroBottomRight))
    }

    Column(
        modifier = modifier
            .shadow(
                elevation = 14.dp,
                shape = cardShape,
                clip = false,
                ambientColor = ClayColors.OuterShadowAmbient,
                spotColor = ClayColors.OuterShadowSpot
            )
            .clip(cardShape)
            .background(bodyGradient)
            .drawWithCache {
                val crestColorLayer1 = Color(0xFF0A4A6E).copy(alpha = 0.48f)
                val crestColorLayer2 = Color(0xFF26658C).copy(alpha = 0.48f)
                val stemColor = Color(0xFF54ACBF).copy(alpha = 0.40f)

                val w = size.width
                val h = size.height

                val stemPath = Path().apply {
                    moveTo(w * 0.98f, h * 0.98f)
                    cubicTo(w * 0.92f, h * 0.65f, w * 0.85f, h * 0.35f, w * 0.72f, h * 0.08f)
                }

                val frondPathsLayer1 = listOf(
                    Path().apply {
                        moveTo(w * 0.95f, h * 0.85f)
                        cubicTo(w * 0.78f, h * 0.82f, w * 0.66f, h * 0.72f, w * 0.58f, h * 0.68f)
                        cubicTo(w * 0.70f, h * 0.76f, w * 0.86f, h * 0.82f, w * 0.94f, h * 0.86f)
                        close()
                    },
                    Path().apply {
                        moveTo(w * 0.90f, h * 0.65f)
                        cubicTo(w * 0.70f, h * 0.58f, w * 0.56f, h * 0.46f, w * 0.48f, h * 0.40f)
                        cubicTo(w * 0.62f, h * 0.50f, w * 0.78f, h * 0.60f, w * 0.89f, h * 0.66f)
                        close()
                    },
                    Path().apply {
                        moveTo(w * 0.84f, h * 0.45f)
                        cubicTo(w * 0.66f, h * 0.36f, w * 0.54f, h * 0.25f, w * 0.46f, h * 0.18f)
                        cubicTo(w * 0.60f, h * 0.28f, w * 0.74f, h * 0.38f, w * 0.83f, h * 0.46f)
                        close()
                    }
                )

                val frondPathsLayer2 = listOf(
                    Path().apply {
                        moveTo(w * 0.96f, h * 0.75f)
                        cubicTo(w * 0.80f, h * 0.70f, w * 0.70f, h * 0.60f, w * 0.64f, h * 0.55f)
                        cubicTo(w * 0.74f, h * 0.64f, w * 0.88f, h * 0.72f, w * 0.95f, h * 0.76f)
                        close()
                    },
                    Path().apply {
                        moveTo(w * 0.88f, h * 0.55f)
                        cubicTo(w * 0.72f, h * 0.46f, w * 0.60f, h * 0.35f, w * 0.52f, h * 0.28f)
                        cubicTo(w * 0.66f, h * 0.40f, w * 0.78f, h * 0.48f, w * 0.87f, h * 0.56f)
                        close()
                    },
                    Path().apply {
                        moveTo(w * 0.80f, h * 0.35f)
                        cubicTo(w * 0.64f, h * 0.24f, w * 0.55f, h * 0.14f, w * 0.48f, h * 0.06f)
                        cubicTo(w * 0.60f, h * 0.18f, w * 0.72f, h * 0.28f, w * 0.79f, h * 0.36f)
                        close()
                    }
                )

                onDrawBehind {
                    for (p in frondPathsLayer1) {
                        drawPath(p, crestColorLayer1)
                    }
                    for (p in frondPathsLayer2) {
                        drawPath(p, crestColorLayer2)
                    }
                    drawPath(stemPath, stemColor, style = Stroke(width = 1.5.dp.toPx()))
                }
            }
            .matteClayCushion(
                topAlpha = 0.16f,
                leftAlpha = 0.09f,
                bottomAlpha = 0.48f,
                rightAlpha = 0.30f
            )
            .then(clickModifier)
            .padding(20.dp),
        content = content
    )
}

@Composable
fun Elevated3DCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val radius = when (shape) {
        RoundedCornerShape(18.dp) -> 18.dp
        RoundedCornerShape(22.dp) -> 22.dp
        RoundedCornerShape(24.dp) -> 22.dp
        else -> 20.dp
    }
    ClayCard(
        modifier = modifier,
        cornerRadius = radius,
        tone = ClayTone.DARK,
        active = active,
        onClick = onClick,
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun Hero3DCard(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    ClayCard(
        modifier = modifier,
        cornerRadius = 22.dp,
        tone = ClayTone.HERO,
        active = true,
        onClick = onClick,
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun Recessed3DWell(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable BoxScope.() -> Unit
) {
    ClayWell(
        modifier = modifier,
        shape = shape,
        contentPadding = contentPadding,
        content = content
    )
}

@Composable
fun Tactile3DButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: RoundedCornerShape = RoundedCornerShape(50),
    content: @Composable RowScope.() -> Unit
) {
    ClayButton(
        onClick = onClick,
        modifier = modifier,
        style = ClayButtonStyle.PRIMARY,
        enabled = enabled,
        shape = shape,
        content = content
    )
}

@Composable
fun Tactile3DButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: RoundedCornerShape = RoundedCornerShape(50)
) {
    ClayPrimaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape
    )
}

@Composable
fun RaisedSquirclePedestal(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 48.dp,
    @Suppress("UNUSED_PARAMETER") shape: RoundedCornerShape = RoundedCornerShape(16.dp),
    accentTint: Color = NordicColors.AccentPrimary,
    content: @Composable BoxScope.() -> Unit
) {
    ClayIconTile(
        modifier = modifier,
        size = size,
        cornerRadius = 16.dp,
        accentTint = accentTint,
        content = content
    )
}

@Composable
fun SoftGradientHairlineDivider(
    modifier: Modifier = Modifier
) {
    val brush = remember {
        Brush.horizontalGradient(
            listOf(
                Color.Transparent,
                Color.White.copy(alpha = 0.065f),
                Color.Transparent
            )
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(brush)
    )
}

@Composable
fun NordicMicroGridCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Elevated3DCard(
        modifier = modifier,
        onClick = onClick,
        content = content
    )
}
