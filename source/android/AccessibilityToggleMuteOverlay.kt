package com.blocker

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight, strictly single-instance in-place touch-absorbing mute shield placed directly over
 * Blocker's Accessibility toggle switch bounds when Device Owner + Protection Mode are active.
 *
 * All view mutations are strictly serialized on the Main Thread and backed by a zero-idle-cost
 * 250ms active-window watchdog while [isShowing] is true so the overlay can never remain orphaned
 * when exiting System Settings via Back, Home, Recents, or gesture navigation.
 */
object AccessibilityToggleMuteOverlay {

    private const val WATCHDOG_INTERVAL_MS = 250L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideEpoch = AtomicLong(0L)

    @Volatile
    var isShowing: Boolean = false
        private set

    // Strictly Main-Thread-only view state
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lastBounds: Rect? = null
    private var attachedWindowManager: WindowManager? = null
    private var activeServiceRef: WeakReference<BlockerAccessibilityService>? = null
    private var pendingShowRunnable: Runnable? = null
    private var watchdogScheduled: Boolean = false

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            watchdogScheduled = false
            if (!isShowing || overlayView == null) {
                return
            }
            val svc = activeServiceRef?.get()
            if (svc == null) {
                hideOnMain()
                return
            }
            val stillValid = runCatching { svc.verifyMuteOverlayActiveOnWatchdog() }.getOrDefault(false)
            if (!stillValid || !isShowing || overlayView == null) {
                hideOnMain()
                return
            }
            scheduleWatchdogOnMain()
        }
    }

    fun showOrUpdate(service: BlockerAccessibilityService, bounds: Rect) {
        if (bounds.isEmpty || bounds.width() <= 0 || bounds.height() <= 0) {
            hide()
            return
        }
        val copy = Rect(bounds)
        val epoch = hideEpoch.get()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyShowOrUpdateOnMain(service, copy, epoch)
        } else {
            val runnable = Runnable {
                pendingShowRunnable = null
                applyShowOrUpdateOnMain(service, copy, epoch)
            }
            pendingShowRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingShowRunnable = runnable
            mainHandler.post(runnable)
        }
    }

    fun showOrUpdateOverBounds(service: BlockerAccessibilityService, targetRect: Rect) {
        showOrUpdate(service, targetRect)
    }

    private fun applyShowOrUpdateOnMain(
        service: BlockerAccessibilityService,
        bounds: Rect,
        expectedEpoch: Long
    ) {
        if (expectedEpoch != hideEpoch.get()) {
            return
        }
        if (bounds.isEmpty || bounds.width() <= 0 || bounds.height() <= 0) {
            hideOnMain()
            return
        }

        runCatching {
            val wm = (service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: run {
                hideOnMain()
                return@runCatching
            }
            val dm = service.resources.displayMetrics
            val density = dm.density
            val screenW = dm.widthPixels
            val screenH = dm.heightPixels

            val minHeight = (44f * density).toInt()
            val height = bounds.height().coerceAtLeast(minHeight).coerceAtMost((screenH / 3).coerceAtLeast(minHeight))
            val left = bounds.left.coerceIn(0, (screenW - 48).coerceAtLeast(0))
            val width = bounds.width().coerceIn(48, (screenW - left).coerceAtLeast(48))
            val top = bounds.top.coerceIn(0, (screenH - height).coerceAtLeast(0))

            val existing = overlayView
            if (existing != null) {
                if (existing.isAttachedToWindow) {
                    val lp = layoutParams
                    if (lp != null) {
                        val boundsChanged = lastBounds == null ||
                            lastBounds!!.left != left ||
                            lastBounds!!.top != top ||
                            lastBounds!!.width() != width ||
                            lastBounds!!.height() != height
                        if (boundsChanged) {
                            lp.x = left
                            lp.y = top
                            lp.width = width
                            lp.height = height
                            lastBounds = Rect(left, top, left + width, top + height)
                            (attachedWindowManager ?: wm).updateViewLayout(existing, lp)
                        }
                        activeServiceRef = WeakReference(service)
                        isShowing = true
                        scheduleWatchdogOnMain()
                        return@runCatching
                    }
                }
                // Never call addView() a second time while a prior view reference exists
                removeViewSafely(attachedWindowManager ?: wm, existing)
                overlayView = null
                layoutParams = null
                lastBounds = null
                attachedWindowManager = null
            }

            val newView = createView(service, density)
            val lp = WindowManager.LayoutParams(
                width,
                height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = left
                y = top
            }

            wm.addView(newView, lp)
            overlayView = newView
            layoutParams = lp
            attachedWindowManager = wm
            lastBounds = Rect(left, top, left + width, top + height)
            activeServiceRef = WeakReference(service)
            isShowing = true
            scheduleWatchdogOnMain()
        }.onFailure {
            hideOnMain()
        }
    }

    private fun createView(context: Context, density: Float): View {
        fun dp(v: Float): Int = (v * density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            setOnTouchListener { _, _ -> true }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xD4221047.toInt(), 0xE0160A30.toInt(), 0xEB0D061E.toInt())
            ).apply {
                cornerRadius = dp(14f).toFloat()
                setStroke(dp(1f).coerceAtLeast(1), 0x4DB89BFF.toInt())
            }

            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_lock_cyber)
                setColorFilter(0xFFC4B5FD.toInt())
            }
            val label = TextView(context).apply {
                text = "Muted by Kernel Lock"
                setTextColor(0xFFE7DEFF.toInt())
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(6f), 0, 0, 0)
            }
            addView(icon, LinearLayout.LayoutParams(dp(15f), dp(15f)))
            addView(label)
        }
    }

    fun hide() {
        hideEpoch.incrementAndGet()
        isShowing = false
        pendingShowRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingShowRunnable = null
        mainHandler.removeCallbacks(watchdogRunnable)
        watchdogScheduled = false

        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideOnMain()
        } else {
            mainHandler.postAtFrontOfQueue { hideOnMain() }
        }
    }

    private fun hideOnMain() {
        stopWatchdogOnMain()
        pendingShowRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingShowRunnable = null
        isShowing = false
        activeServiceRef = null

        val view = overlayView
        val wm = attachedWindowManager
        overlayView = null
        layoutParams = null
        lastBounds = null
        attachedWindowManager = null

        if (view != null && wm != null) {
            removeViewSafely(wm, view)
        }
    }

    private fun removeViewSafely(wm: WindowManager, view: View) {
        runCatching { wm.removeViewImmediate(view) }
            .onFailure { runCatching { wm.removeView(view) } }
    }

    private fun scheduleWatchdogOnMain() {
        if (!isShowing || overlayView == null) return
        if (!watchdogScheduled) {
            watchdogScheduled = true
            mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
        }
    }

    private fun stopWatchdogOnMain() {
        watchdogScheduled = false
        mainHandler.removeCallbacks(watchdogRunnable)
    }

    fun cleanup() {
        hide()
    }
}
