package com.blocker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable

/**
 * Legacy-compatible overlay surface helper refactored strictly to Zero-Blur 3D Clay drawables.
 * Never invokes box blur, render effects, screenshot capture, or OS window blur flags.
 */
object OverlayBackdropBlur {

    const val CROSS_WINDOW_BLUR_RADIUS = 0

    fun isCrossWindowBlurSupported(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = false

    fun createTopPillGlassDrawable(
        @Suppress("UNUSED_PARAMETER") blurredBitmap: Bitmap? = null,
        @Suppress("UNUSED_PARAMETER") screenWidthPx: Int = 1,
        @Suppress("UNUSED_PARAMETER") screenHeightPx: Int = 1,
        @Suppress("UNUSED_PARAMETER") pillTopPx: Int = 0,
        cornerRadiusPx: Float,
        strokeWidthPx: Float,
        @Suppress("UNUSED_PARAMETER") hasOsCrossWindowBlur: Boolean = false
    ): Drawable = ClayAndroidDrawable.createClayPillDrawable(
        cornerRadiusPx = cornerRadiusPx,
        density = (strokeWidthPx / 1.0f).coerceIn(1f, 4f),
        isWarningAccent = false
    )

    fun createRoyalPurpleGlassDrawable(
        cornerRadiusPx: Float,
        strokeWidthPx: Float,
        @Suppress("UNUSED_PARAMETER") hasBlurredBackdrop: Boolean = false,
        isWarningAccent: Boolean = false
    ): Drawable = ClayAndroidDrawable.createClayCardDrawable(
        cornerRadiusPx = cornerRadiusPx,
        density = (strokeWidthPx / 1.0f).coerceIn(1f, 4f),
        isWarningAccent = isWarningAccent
    )
}
