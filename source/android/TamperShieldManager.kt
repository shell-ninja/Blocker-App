package com.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

object TamperShieldManager {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var shieldView: FrameLayout? = null
    private var shieldParams: WindowManager.LayoutParams? = null
    private var isAttached = false
    @Volatile var isShieldActive = false
        private set

    private const val SHIELD_HOLD_DURATION_MS = 700L
    private const val REARM_COOLDOWN_MS = 120L

    @Volatile private var lastShieldShowTime = 0L

    // Unconditional safety watchdog: automatically hides shield after 700ms
    private val safetyTimeoutRunnable = Runnable {
        hideShield()
    }

    fun init(service: AccessibilityService) {
        if (shieldView != null) return
        mainHandler.post {
            setupViews(service)
        }
    }

    private fun setupViews(service: AccessibilityService) {
        if (shieldView != null) return

        val wm = runCatching {
            service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        }.getOrNull() ?: return
        windowManager = wm

        val container = FrameLayout(service).apply {
            // Subtle translucent purple glass absorbs 100% of rapid touches without blinding the screen
            setBackgroundColor(0x22160A36)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            setOnTouchListener { _, _ -> true }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            visibility = View.GONE
        }

        val wmParams = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )

        shieldView = container
        shieldParams = wmParams

        // Pre-attach the shield view in advance with View.GONE using live AccessibilityService Context
        runCatching {
            if (container.parent == null && !container.isAttachedToWindow) {
                wm.addView(container, wmParams)
                isAttached = true
            }
        }
    }

    fun isWithinShieldHoldWindow(): Boolean {
        if (!isShieldActive) return false
        return (SystemClock.uptimeMillis() - lastShieldShowTime) in 0L until SHIELD_HOLD_DURATION_MS
    }

    /**
     * Instantly shows the touch-absorbing shield in the exact same UI frame.
     * Consumes 100% of rapid user touches immediately for [durationMs] (default 700ms)
     * while remaining non-focusable so IME/navigation never stalls.
     * Guaranteed auto-dismiss via try/finally safety guard so it can never get stuck on screen.
     */
    fun showInstantShield(service: AccessibilityService, durationMs: Long = SHIELD_HOLD_DURATION_MS) {
        val holdMs = durationMs.coerceIn(250L, 1200L)
        val now = SystemClock.uptimeMillis()
        val recentlyShown = isShieldActive && (now - lastShieldShowTime in 0L until REARM_COOLDOWN_MS)
        lastShieldShowTime = now
        isShieldActive = true

        val action = Runnable {
            runCatching {
                if (shieldView == null) {
                    setupViews(service)
                }

                val view = shieldView ?: return@runCatching
                val params = shieldParams ?: return@runCatching
                val wm = (service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?: windowManager
                    ?: return@runCatching

                if (!isAttached || view.parent == null || !view.isAttachedToWindow) {
                    runCatching {
                        if (view.parent == null && !view.isAttachedToWindow) {
                            wm.addView(view, params)
                            isAttached = true
                        } else {
                            wm.updateViewLayout(view, params)
                            isAttached = true
                        }
                    }
                }

                if (!recentlyShown || view.visibility != View.VISIBLE) {
                    view.isClickable = true
                    view.isFocusable = false
                    view.isFocusableInTouchMode = false
                    view.visibility = View.VISIBLE
                }

                mainHandler.removeCallbacks(safetyTimeoutRunnable)
                mainHandler.postDelayed(safetyTimeoutRunnable, holdMs)
            }.onFailure {
                runCatching { hideShield() }
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            runCatching { mainHandler.post(action) }
        }
    }

    /**
     * Cleanly hides the shield with a try/finally guarantee so it can never remain stuck on screen.
     */
    fun hideShield() {
        mainHandler.removeCallbacks(safetyTimeoutRunnable)
        val action = Runnable {
            try {
                shieldView?.apply {
                    isClickable = false
                    isFocusable = false
                    visibility = View.GONE
                }
            } finally {
                isShieldActive = false
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            isShieldActive = false
            mainHandler.post(action)
        }
    }

    fun cleanup() {
        isShieldActive = false
        mainHandler.removeCallbacks(safetyTimeoutRunnable)
        mainHandler.post {
            val view = shieldView
            val wm = windowManager
            if (view != null && isAttached && wm != null) {
                try {
                    wm.removeViewImmediate(view)
                } catch (_: Throwable) {
                    try { wm.removeView(view) } catch (_: Throwable) {}
                }
            }
            isAttached = false
            shieldView = null
            shieldParams = null
            windowManager = null
        }
    }
}
