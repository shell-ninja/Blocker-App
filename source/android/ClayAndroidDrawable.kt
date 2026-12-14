package com.blocker

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Zero-blur, GPU-friendly Android Canvas drawables implementing Blocker's matte-satin
 * Claymorphism over the dark obsidian & royal-purple palette.
 * Strictly zero Gaussian blurs, zero mask filters, zero render effects, zero window blur flags,
 * zero hard gloss splits, and zero wireframe outlines.
 */
object ClayAndroidDrawable {

    const val FULL_PAGE_DIM_SCRIM: Int = 0xD906060C.toInt() // ~85% dark obsidian scrim
    const val DIALOG_DIM_SCRIM: Int = 0x9E040408.toInt() // ~62% dark obsidian scrim

    fun createClayCardDrawable(
        cornerRadiusPx: Float,
        density: Float,
        isWarningAccent: Boolean = false
    ): Drawable = MatteClayDrawable(
        cornerRadiusPx = cornerRadiusPx,
        topLeftColor = if (isWarningAccent) 0xFF2B1823.toInt() else 0xFF28233E.toInt(),
        bottomRightColor = if (isWarningAccent) 0xFF22131C.toInt() else 0xFF1F1B30.toInt(),
        highlightColor = if (isWarningAccent) 0xFFFFA5BA.toInt() else 0xFFFFFFFF.toInt(),
        highlightTopAlpha = 0.11f,
        highlightLeftAlpha = 0.06f,
        shadowColor = 0xFF06050B.toInt(),
        shadowBottomAlpha = 0.50f,
        shadowRightAlpha = 0.28f,
        topSpreadPx = 12f * density,
        leftSpreadPx = 10f * density,
        bottomSpreadPx = 16f * density,
        rightSpreadPx = 12f * density,
        rimStrokePx = 0.85f * density,
        rimColor = 0x18FFFFFF
    )

    fun createClayBadgeDrawable(
        cornerRadiusPx: Float,
        density: Float,
        isWarningAccent: Boolean = false
    ): Drawable = MatteClayDrawable(
        cornerRadiusPx = cornerRadiusPx,
        topLeftColor = if (isWarningAccent) 0xFF3E1F2E.toInt() else 0xFF2E274B.toInt(),
        bottomRightColor = if (isWarningAccent) 0xFF311724.toInt() else 0xFF241E3C.toInt(),
        highlightColor = if (isWarningAccent) 0xFFFFA5BA.toInt() else 0xFFB8A9FF.toInt(),
        highlightTopAlpha = 0.18f,
        highlightLeftAlpha = 0.11f,
        shadowColor = 0xFF06050B.toInt(),
        shadowBottomAlpha = 0.44f,
        shadowRightAlpha = 0.28f,
        topSpreadPx = 12f * density,
        leftSpreadPx = 10f * density,
        bottomSpreadPx = 14f * density,
        rightSpreadPx = 10f * density
    )

    fun createClayPillDrawable(
        cornerRadiusPx: Float,
        density: Float,
        isWarningAccent: Boolean = false
    ): Drawable = MatteClayDrawable(
        cornerRadiusPx = cornerRadiusPx,
        topLeftColor = if (isWarningAccent) 0xFF391C28.toInt() else 0xFF28233E.toInt(),
        bottomRightColor = if (isWarningAccent) 0xFF2E1520.toInt() else 0xFF1D1B2B.toInt(),
        highlightColor = if (isWarningAccent) 0xFFFFA5BA.toInt() else 0xFFB8A9FF.toInt(),
        highlightTopAlpha = 0.14f,
        highlightLeftAlpha = 0.08f,
        shadowColor = 0xFF06050B.toInt(),
        shadowBottomAlpha = 0.42f,
        shadowRightAlpha = 0.24f,
        topSpreadPx = 10f * density,
        leftSpreadPx = 8f * density,
        bottomSpreadPx = 12f * density,
        rightSpreadPx = 8f * density
    )

    fun createClayButtonDrawable(
        cornerRadiusPx: Float,
        density: Float,
        isWarningAccent: Boolean = false
    ): Drawable = MatteClayDrawable(
        cornerRadiusPx = cornerRadiusPx,
        topLeftColor = if (isWarningAccent) 0xFFFF6E89.toInt() else 0xFF8E6AFF.toInt(),
        bottomRightColor = if (isWarningAccent) 0xFFC51D43.toInt() else 0xFF6237E0.toInt(),
        highlightColor = 0xFFFFFFFF.toInt(),
        highlightTopAlpha = 0.26f,
        highlightLeftAlpha = 0.14f,
        shadowColor = if (isWarningAccent) 0xFF6B0B24.toInt() else 0xFF2E1280.toInt(),
        shadowBottomAlpha = 0.46f,
        shadowRightAlpha = 0.26f,
        topSpreadPx = 14f * density,
        leftSpreadPx = 12f * density,
        bottomSpreadPx = 16f * density,
        rightSpreadPx = 12f * density
    )

    fun createRecessedTrackDrawable(
        cornerRadiusPx: Float,
        density: Float
    ): Drawable = MatteRecessedWellDrawable(
        cornerRadiusPx = cornerRadiusPx,
        density = density
    )

    private fun withAlpha(color: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    private class MatteClayDrawable(
        private val cornerRadiusPx: Float,
        private val topLeftColor: Int,
        private val bottomRightColor: Int,
        private val highlightColor: Int,
        private val highlightTopAlpha: Float,
        private val highlightLeftAlpha: Float,
        private val shadowColor: Int,
        private val shadowBottomAlpha: Float,
        private val shadowRightAlpha: Float,
        private val topSpreadPx: Float,
        private val leftSpreadPx: Float,
        private val bottomSpreadPx: Float,
        private val rightSpreadPx: Float,
        private val rimStrokePx: Float = 0f,
        private val rimColor: Int = 0x00000000
    ) : Drawable() {

        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val topCushionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val leftCushionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bottomCushionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rightCushionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimStrokePx
            color = rimColor
        }
        private val bodyRect = RectF()
        private val clipPath = Path()
        private var topH = 0f
        private var leftW = 0f
        private var botH = 0f
        private var rightW = 0f

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            val w = bounds.width().toFloat().coerceAtLeast(1f)
            val h = bounds.height().toFloat().coerceAtLeast(1f)
            bodyRect.set(bounds)
            clipPath.reset()
            clipPath.addRoundRect(bodyRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)

            topH = topSpreadPx.coerceAtMost(h * 0.65f)
            leftW = leftSpreadPx.coerceAtMost(w * 0.55f)
            botH = bottomSpreadPx.coerceAtMost(h * 0.65f)
            rightW = rightSpreadPx.coerceAtMost(w * 0.55f)

            bodyPaint.shader = LinearGradient(
                bodyRect.left,
                bodyRect.top,
                bodyRect.right,
                bodyRect.bottom,
                intArrayOf(topLeftColor, bottomRightColor),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )

            topCushionPaint.shader = LinearGradient(
                0f,
                bodyRect.top,
                0f,
                bodyRect.top + topH,
                intArrayOf(
                    withAlpha(highlightColor, highlightTopAlpha),
                    withAlpha(highlightColor, highlightTopAlpha * 0.35f),
                    0x00000000
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )

            leftCushionPaint.shader = LinearGradient(
                bodyRect.left,
                0f,
                bodyRect.left + leftW,
                0f,
                intArrayOf(
                    withAlpha(highlightColor, highlightLeftAlpha),
                    withAlpha(highlightColor, highlightLeftAlpha * 0.35f),
                    0x00000000
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )

            bottomCushionPaint.shader = LinearGradient(
                0f,
                (bodyRect.bottom - botH).coerceAtLeast(bodyRect.top),
                0f,
                bodyRect.bottom,
                intArrayOf(
                    0x00000000,
                    withAlpha(shadowColor, shadowBottomAlpha * 0.42f),
                    withAlpha(shadowColor, shadowBottomAlpha)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )

            rightCushionPaint.shader = LinearGradient(
                (bodyRect.right - rightW).coerceAtLeast(bodyRect.left),
                0f,
                bodyRect.right,
                0f,
                intArrayOf(
                    0x00000000,
                    withAlpha(shadowColor, shadowRightAlpha * 0.42f),
                    withAlpha(shadowColor, shadowRightAlpha)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            val saved = canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRoundRect(bodyRect, cornerRadiusPx, cornerRadiusPx, bodyPaint)
            if (topH > 0f) {
                canvas.drawRect(bodyRect.left, bodyRect.top, bodyRect.right, bodyRect.top + topH, topCushionPaint)
            }
            if (leftW > 0f) {
                canvas.drawRect(bodyRect.left, bodyRect.top, bodyRect.left + leftW, bodyRect.bottom, leftCushionPaint)
            }
            if (botH > 0f) {
                canvas.drawRect(
                    bodyRect.left,
                    (bodyRect.bottom - botH).coerceAtLeast(bodyRect.top),
                    bodyRect.right,
                    bodyRect.bottom,
                    bottomCushionPaint
                )
            }
            if (rightW > 0f) {
                canvas.drawRect(
                    (bodyRect.right - rightW).coerceAtLeast(bodyRect.left),
                    bodyRect.top,
                    bodyRect.right,
                    bodyRect.bottom,
                    rightCushionPaint
                )
            }
            if (rimStrokePx > 0f) {
                val half = rimStrokePx * 0.5f
                canvas.drawRoundRect(
                    bodyRect.left + half,
                    bodyRect.top + half,
                    bodyRect.right - half,
                    bodyRect.bottom - half,
                    (cornerRadiusPx - half).coerceAtLeast(0f),
                    (cornerRadiusPx - half).coerceAtLeast(0f),
                    rimPaint
                )
            }
            canvas.restoreToCount(saved)
        }

        override fun setAlpha(alpha: Int) {
            bodyPaint.alpha = alpha
            topCushionPaint.alpha = alpha
            leftCushionPaint.alpha = alpha
            bottomCushionPaint.alpha = alpha
            rightCushionPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bodyPaint.colorFilter = colorFilter
            topCushionPaint.colorFilter = colorFilter
            leftCushionPaint.colorFilter = colorFilter
            bottomCushionPaint.colorFilter = colorFilter
            rightCushionPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class MatteRecessedWellDrawable(
        private val cornerRadiusPx: Float,
        private val density: Float
    ) : Drawable() {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF13121E.toInt() }
        private val topShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val leftShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val botLightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val clipPath = Path()
        private var topH = 0f
        private var leftW = 0f
        private var botH = 0f

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            val w = bounds.width().toFloat().coerceAtLeast(1f)
            val h = bounds.height().toFloat().coerceAtLeast(1f)
            rect.set(bounds)
            clipPath.reset()
            clipPath.addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)

            topH = (12f * density).coerceAtMost(h * 0.55f)
            leftW = (10f * density).coerceAtMost(w * 0.45f)
            botH = (8f * density).coerceAtMost(h * 0.45f)

            topShadowPaint.shader = LinearGradient(
                0f,
                rect.top,
                0f,
                rect.top + topH,
                intArrayOf(0x73000000, 0x26000000, 0x00000000),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            leftShadowPaint.shader = LinearGradient(
                rect.left,
                0f,
                rect.left + leftW,
                0f,
                intArrayOf(0x5C000000, 0x1E000000, 0x00000000),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            botLightPaint.shader = LinearGradient(
                0f,
                (rect.bottom - botH).coerceAtLeast(rect.top),
                0f,
                rect.bottom,
                intArrayOf(0x00000000, 0x14B8A9FF),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            val saved = canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, fillPaint)
            if (topH > 0f) {
                canvas.drawRect(rect.left, rect.top, rect.right, rect.top + topH, topShadowPaint)
            }
            if (leftW > 0f) {
                canvas.drawRect(rect.left, rect.top, rect.left + leftW, rect.bottom, leftShadowPaint)
            }
            if (botH > 0f) {
                canvas.drawRect(
                    rect.left,
                    (rect.bottom - botH).coerceAtLeast(rect.top),
                    rect.right,
                    rect.bottom,
                    botLightPaint
                )
            }
            canvas.restoreToCount(saved)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            topShadowPaint.alpha = alpha
            leftShadowPaint.alpha = alpha
            botLightPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            topShadowPaint.colorFilter = colorFilter
            leftShadowPaint.colorFilter = colorFilter
            botLightPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
