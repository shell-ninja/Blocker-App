package com.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Window
import android.view.WindowManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware-independent frosted-glass blur engine for overlay windows over other apps.
 * Uses Android 11+ AccessibilityService.takeScreenshot + fast 1/8th scale 2-pass Box/StackBlur
 * with 2-second caching and 120ms timeout fallback, alongside API 31+ cross-window blur support.
 */
object OverlayBackdropBlur {

    private const val CACHE_TTL_MS = 2_000L
    private const val SCREENSHOT_COOLDOWN_MS = 1_050L
    private const val DOWNSCALE_FACTOR = 8
    private const val BLUR_RADIUS = 16 // 14-18 on 1/8th scale => creamy ~50dp blur
    const val CROSS_WINDOW_BLUR_RADIUS = 56

    private val mainHandler = Handler(Looper.getMainLooper())
    private val blurExecutor = Executors.newSingleThreadExecutor()
    private val cacheLock = Any()

    @Volatile
    private var cachedBlurredBitmap: Bitmap? = null

    @Volatile
    private var cachedAtElapsedMs: Long = 0L

    @Volatile
    private var lastCaptureAttemptElapsedMs: Long = 0L

    fun isCrossWindowBlurSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            wm?.isCrossWindowBlurEnabled == true
        }.getOrDefault(false)
    }

    fun applyCrossWindowBlur(
        context: Context,
        params: WindowManager.LayoutParams,
        blurRadiusPx: Int = CROSS_WINDOW_BLUR_RADIUS
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isCrossWindowBlurSupported(context)) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = blurRadiusPx
        }
    }

    fun applyCrossWindowBlur(
        context: Context,
        window: Window,
        blurRadiusPx: Int = CROSS_WINDOW_BLUR_RADIUS
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isCrossWindowBlurSupported(context)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val attrs = window.attributes
            attrs.blurBehindRadius = blurRadiusPx
            window.attributes = attrs
            runCatching { window.setBackgroundBlurRadius(blurRadiusPx) }
        }
    }

    fun getFreshCachedBackdrop(): Bitmap? = synchronized(cacheLock) {
        val bmp = cachedBlurredBitmap ?: return null
        if (bmp.isRecycled) {
            cachedBlurredBitmap = null
            cachedAtElapsedMs = 0L
            return null
        }
        val ageMs = SystemClock.elapsedRealtime() - cachedAtElapsedMs
        if (ageMs in 0L..CACHE_TTL_MS) bmp else null
    }

    /**
     * Captures the active screen on Android 11+, downscales 1/8th, and runs a 2-pass blur in <5ms.
     * Always invokes [onReady] on the main thread within [timeoutMs] (reusing a valid 2s cache or null).
     */
    fun captureBlurredBackdrop(
        service: AccessibilityService,
        timeoutMs: Long = 120L,
        onReady: (Bitmap?) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            dispatchOnMain { onReady(null) }
            return
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val existingCache = getFreshCachedBackdrop()
        if (existingCache != null && (nowElapsed - lastCaptureAttemptElapsedMs) < SCREENSHOT_COOLDOWN_MS) {
            dispatchOnMain { onReady(existingCache) }
            return
        }

        lastCaptureAttemptElapsedMs = nowElapsed
        val completed = AtomicBoolean(false)

        val timeoutRunnable = Runnable {
            if (completed.compareAndSet(false, true)) {
                onReady(getFreshCachedBackdrop())
            }
        }
        mainHandler.postDelayed(timeoutRunnable, timeoutMs)

        runCatching {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                blurExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        var blurred: Bitmap? = null
                        try {
                            val hwBmp = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            if (hwBmp != null) {
                                val swBmp = try {
                                    hwBmp.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    hwBmp.recycle()
                                }
                                if (swBmp != null) {
                                    blurred = try {
                                        downscaleAndBlur(swBmp)
                                    } finally {
                                        swBmp.recycle()
                                    }
                                }
                            }
                        } catch (_: Throwable) {
                            blurred = null
                        } finally {
                            runCatching { buffer.close() }
                        }

                        if (blurred != null && !blurred.isRecycled) {
                            synchronized(cacheLock) {
                                cachedBlurredBitmap = blurred
                                cachedAtElapsedMs = SystemClock.elapsedRealtime()
                            }
                        }

                        mainHandler.removeCallbacks(timeoutRunnable)
                        if (completed.compareAndSet(false, true)) {
                            val resultBmp = blurred ?: getFreshCachedBackdrop()
                            dispatchOnMain { onReady(resultBmp) }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        if (completed.compareAndSet(false, true)) {
                            dispatchOnMain { onReady(getFreshCachedBackdrop()) }
                        }
                    }
                }
            )
        }.onFailure {
            mainHandler.removeCallbacks(timeoutRunnable)
            if (completed.compareAndSet(false, true)) {
                dispatchOnMain { onReady(getFreshCachedBackdrop()) }
            }
        }
    }

    private fun dispatchOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun downscaleAndBlur(src: Bitmap): Bitmap? {
        val targetW = (src.width / DOWNSCALE_FACTOR).coerceAtLeast(32)
        val targetH = (src.height / DOWNSCALE_FACTOR).coerceAtLeast(32)
        val small = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(
            src,
            Rect(0, 0, src.width, src.height),
            Rect(0, 0, targetW, targetH),
            paint
        )
        fastTwoPassBoxBlur(small, BLUR_RADIUS)
        return small
    }

    /**
     * Pure-Kotlin 2-pass separable BoxBlur (Horizontal + Vertical, applied twice for Gaussian softness).
     * Runs in O(W * H) independently of radius (<3ms on 1/8th screen ARGB_8888 bitmaps).
     */
    private fun fastTwoPassBoxBlur(bitmap: Bitmap, radius: Int) {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 2 || h < 2 || radius < 1) return

        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val r = minOf(radius, maxOf(w, h) / 2 - 1).coerceAtLeast(1)
        repeat(2) {
            boxBlurHorizontal(pixels, temp, w, h, r)
            boxBlurVertical(temp, pixels, w, h, r)
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val win = r + r + 1
        val maxX = w - 1
        for (y in 0 until h) {
            val rowOff = y * w
            var aSum = 0
            var rSum = 0
            var gSum = 0
            var bSum = 0

            val leftEdge = src[rowOff]
            aSum += (leftEdge ushr 24) * (r + 1)
            rSum += ((leftEdge ushr 16) and 0xFF) * (r + 1)
            gSum += ((leftEdge ushr 8) and 0xFF) * (r + 1)
            bSum += (leftEdge and 0xFF) * (r + 1)

            for (i in 1..r) {
                val p = src[rowOff + minOf(i, maxX)]
                aSum += p ushr 24
                rSum += (p ushr 16) and 0xFF
                gSum += (p ushr 8) and 0xFF
                bSum += p and 0xFF
            }

            for (x in 0 until w) {
                dst[rowOff + x] =
                    ((aSum / win) shl 24) or
                    ((rSum / win) shl 16) or
                    ((gSum / win) shl 8) or
                    (bSum / win)

                val pIn = src[rowOff + minOf(x + r + 1, maxX)]
                val pOut = src[rowOff + maxOf(x - r, 0)]

                aSum += (pIn ushr 24) - (pOut ushr 24)
                rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val win = r + r + 1
        val maxY = h - 1
        for (x in 0 until w) {
            var aSum = 0
            var rSum = 0
            var gSum = 0
            var bSum = 0

            val topEdge = src[x]
            aSum += (topEdge ushr 24) * (r + 1)
            rSum += ((topEdge ushr 16) and 0xFF) * (r + 1)
            gSum += ((topEdge ushr 8) and 0xFF) * (r + 1)
            bSum += (topEdge and 0xFF) * (r + 1)

            for (i in 1..r) {
                val p = src[minOf(i, maxY) * w + x]
                aSum += p ushr 24
                rSum += (p ushr 16) and 0xFF
                gSum += (p ushr 8) and 0xFF
                bSum += p and 0xFF
            }

            for (y in 0 until h) {
                dst[y * w + x] =
                    ((aSum / win) shl 24) or
                    ((rSum / win) shl 16) or
                    ((gSum / win) shl 8) or
                    (bSum / win)

                val pIn = src[minOf(y + r + 1, maxY) * w + x]
                val pOut = src[maxOf(y - r, 0) * w + x]

                aSum += (pIn ushr 24) - (pOut ushr 24)
                rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                bSum += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    /**
     * Creates a rounded pill drawable that crops the exact top-banner slice of [blurredBitmap]
     * inside the pill clip (when available) underneath the royal-purple frosted-glass layers.
     */
    fun createTopPillGlassDrawable(
        blurredBitmap: Bitmap?,
        screenWidthPx: Int,
        screenHeightPx: Int,
        pillTopPx: Int,
        cornerRadiusPx: Float,
        strokeWidthPx: Float,
        hasOsCrossWindowBlur: Boolean
    ): Drawable = TopPillGlassDrawable(
        blurredBitmap = blurredBitmap,
        screenWidthPx = screenWidthPx.coerceAtLeast(1),
        screenHeightPx = screenHeightPx.coerceAtLeast(1),
        pillTopPx = pillTopPx.coerceAtLeast(0),
        cornerRadiusPx = cornerRadiusPx,
        strokeWidthPx = strokeWidthPx,
        hasOsCrossWindowBlur = hasOsCrossWindowBlur
    )

    private class TopPillGlassDrawable(
        private val blurredBitmap: Bitmap?,
        private val screenWidthPx: Int,
        private val screenHeightPx: Int,
        private val pillTopPx: Int,
        private val cornerRadiusPx: Float,
        private val strokeWidthPx: Float,
        private val hasOsCrossWindowBlur: Boolean
    ) : Drawable() {

        private val glass = RoyalPurpleGlassDrawable(
            cornerRadiusPx = cornerRadiusPx,
            strokeWidthPx = strokeWidthPx,
            hasBlurredBackdrop = (blurredBitmap != null && !blurredBitmap.isRecycled) || hasOsCrossWindowBlur,
            isWarningAccent = false
        )
        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val clipPath = android.graphics.Path()
        private val rectF = RectF()
        private val srcRect = Rect()
        private val dstRect = Rect()

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            glass.bounds = bounds
            rectF.set(bounds)
            clipPath.reset()
            clipPath.addRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, android.graphics.Path.Direction.CW)
            dstRect.set(bounds)
            val bmp = blurredBitmap
            if (bmp != null && !bmp.isRecycled) {
                val w = bounds.width().coerceAtLeast(1)
                val h = bounds.height().coerceAtLeast(1)
                val pillLeftScreen = ((screenWidthPx - w) / 2f).coerceIn(0f, screenWidthPx.toFloat())
                val pillRightScreen = (pillLeftScreen + w).coerceIn(0f, screenWidthPx.toFloat())
                val pillTopScreen = pillTopPx.toFloat().coerceIn(0f, screenHeightPx.toFloat())
                val pillBottomScreen = (pillTopScreen + h).coerceIn(0f, screenHeightPx.toFloat())

                val sx = bmp.width.toFloat() / screenWidthPx.toFloat()
                val sy = bmp.height.toFloat() / screenHeightPx.toFloat()
                srcRect.set(
                    (pillLeftScreen * sx).toInt().coerceIn(0, (bmp.width - 2).coerceAtLeast(0)),
                    (pillTopScreen * sy).toInt().coerceIn(0, (bmp.height - 2).coerceAtLeast(0)),
                    (pillRightScreen * sx).toInt().coerceIn(1, bmp.width),
                    (pillBottomScreen * sy).toInt().coerceIn(1, bmp.height)
                )
            }
        }

        override fun draw(canvas: Canvas) {
            val bmp = blurredBitmap
            if (bmp != null && !bmp.isRecycled) {
                val save = canvas.save()
                canvas.clipPath(clipPath)
                canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
                canvas.restoreToCount(save)
            }
            glass.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {
            bmpPaint.alpha = alpha
            glass.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bmpPaint.colorFilter = colorFilter
            glass.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * Builds the royal-purple frosted-glass card drawable:
     * base gradient fill + vertical specular glass highlight + 1.2dp gradient frosted rim border.
     */
    fun createRoyalPurpleGlassDrawable(
        cornerRadiusPx: Float,
        strokeWidthPx: Float,
        hasBlurredBackdrop: Boolean,
        isWarningAccent: Boolean = false
    ): Drawable = RoyalPurpleGlassDrawable(
        cornerRadiusPx = cornerRadiusPx,
        strokeWidthPx = strokeWidthPx,
        hasBlurredBackdrop = hasBlurredBackdrop,
        isWarningAccent = isWarningAccent
    )

    private class RoyalPurpleGlassDrawable(
        private val cornerRadiusPx: Float,
        private val strokeWidthPx: Float,
        private val hasBlurredBackdrop: Boolean,
        private val isWarningAccent: Boolean
    ) : Drawable() {

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
        }
        private val rectF = RectF()
        private val borderRectF = RectF()

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            val w = bounds.width().toFloat().coerceAtLeast(1f)
            val h = bounds.height().toFloat().coerceAtLeast(1f)
            rectF.set(bounds)
            val halfStroke = strokeWidthPx * 0.5f
            borderRectF.set(
                bounds.left + halfStroke,
                bounds.top + halfStroke,
                bounds.right - halfStroke,
                bounds.bottom - halfStroke
            )

            val fillColors = if (hasBlurredBackdrop) {
                intArrayOf(0xBA221047.toInt(), 0xC9160A30.toInt(), 0xD60D061E.toInt())
            } else {
                intArrayOf(0xDE221047.toInt(), 0xE8160A30.toInt(), 0xF00D061E.toInt())
            }
            fillPaint.shader = LinearGradient(
                0f, 0f, w, h,
                fillColors,
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )

            specularPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(0x269D73FF, 0x0D6B3FD1, 0x00000000),
                floatArrayOf(0f, 0.38f, 1f),
                Shader.TileMode.CLAMP
            )

            val borderColors = if (isWarningAccent) {
                intArrayOf(0x4DB89BFF.toInt(), 0x3D9E4CE0.toInt(), 0x1AFFFFFF.toInt())
            } else {
                intArrayOf(0x4DB89BFF.toInt(), 0x337A4CE0.toInt(), 0x1AFFFFFF.toInt())
            }
            borderPaint.shader = LinearGradient(
                0f, 0f, w, h,
                borderColors,
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            canvas.drawRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, fillPaint)
            canvas.drawRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, specularPaint)
            canvas.drawRoundRect(borderRectF, cornerRadiusPx, cornerRadiusPx, borderPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            specularPaint.alpha = alpha
            borderPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            specularPaint.colorFilter = colorFilter
            borderPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
