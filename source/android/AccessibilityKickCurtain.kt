package com.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Auto-expiring 450 ms `TYPE_ACCESSIBILITY_OVERLAY` touch-swallow curtain shown synchronously
 * during Accessibility Settings exits so rapid repeated taps cannot slip past the Back/Home
 * transition animation and reach "Blocker", "Use Blocker", or "Stop".
 *
 * Strictly single-instance, non-focusable, non-blurring (never uses `FLAG_BLUR_BEHIND` or
 * `blurBehindRadius`), and zero-polling: relies purely on a single resettable delayed
 * `removeViewImmediate` call plus explicit lifecycle dismissal hooks.
 */
object AccessibilityKickCurtain {

    const val DEFAULT_DURATION_MS = 450L
    const val SETTINGS_LOCK_DURATION_MS = 600L
    private const val DEFAULT_LABEL_TEXT = "Accessibility Settings Locked"
    private const val SCRIM_COLOR = 0xCC0D071B.toInt()
    private const val CARD_BG_COLOR = 0xEB150C2E.toInt()
    private const val CARD_BORDER_COLOR = 0xFF6B46E5.toInt()
    private const val LOCK_TINT_COLOR = 0xFFE4D8FF.toInt()
    private const val TEXT_COLOR = 0xFFF5F0FF.toInt()

    /**
     * Pure JVM-testable single-instance attachment and auto-dismiss state coordinator.
     */
    class CurtainController(
        private val attachView: () -> Boolean,
        private val detachViewImmediate: () -> Unit,
        private val cancelScheduledDismiss: () -> Unit,
        private val scheduleDismiss: (delayMs: Long, action: () -> Unit) -> Unit
    ) {
        var isAttached: Boolean = false
            private set
        var attachedViewCount: Int = 0
            private set
        private var currentGeneration: Long = 0L

        fun showAndAutoDismiss(durationMs: Long = DEFAULT_DURATION_MS) {
            val safeDuration = durationMs.coerceIn(100L, 1_500L)
            cancelScheduledDismiss()
            val gen = ++currentGeneration
            if (!isAttached) {
                if (attachView()) {
                    isAttached = true
                    attachedViewCount = 1
                }
            } else {
                attachedViewCount = 1
            }
            if (isAttached) {
                scheduleDismiss(safeDuration) {
                    if (gen == currentGeneration && isAttached) {
                        dismissImmediately()
                    }
                }
            }
        }

        fun dismissImmediately() {
            currentGeneration++
            cancelScheduledDismiss()
            if (isAttached) {
                isAttached = false
                attachedViewCount = 0
                detachViewImmediate()
            } else {
                attachedViewCount = 0
            }
        }
    }

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    // Strictly Main-Thread view references
    private var attachedWindowManager: WindowManager? = null
    private var curtainView: FrameLayout? = null
    private var curtainLabelView: TextView? = null
    private var curtainParams: WindowManager.LayoutParams? = null
    private var pendingDismissRunnable: Runnable? = null
    @Volatile
    private var pendingLabelText: String = DEFAULT_LABEL_TEXT

    private val runtimeController = CurtainController(
        attachView = { attachOnMain() },
        detachViewImmediate = { detachOnMainImmediate() },
        cancelScheduledDismiss = {
            pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingDismissRunnable = null
        },
        scheduleDismiss = { delayMs, action ->
            val r = Runnable {
                pendingDismissRunnable = null
                action()
            }
            pendingDismissRunnable = r
            mainHandler.postDelayed(r, delayMs)
        }
    )

    @Volatile
    private var activeServiceContext: AccessibilityService? = null

    @JvmStatic
    fun isShowing(): Boolean = runtimeController.isAttached

    fun showAndAutoDismiss(
        service: AccessibilityService,
        durationMs: Long = DEFAULT_DURATION_MS,
        message: String? = null
    ) {
        activeServiceContext = service
        val resolvedLabel = message?.takeIf { it.isNotBlank() } ?: DEFAULT_LABEL_TEXT
        pendingLabelText = resolvedLabel
        if (Looper.myLooper() == Looper.getMainLooper()) {
            curtainLabelView?.text = resolvedLabel
            runtimeController.showAndAutoDismiss(durationMs)
        } else {
            mainHandler.post {
                curtainLabelView?.text = resolvedLabel
                runtimeController.showAndAutoDismiss(durationMs)
            }
        }
    }

    fun dismissImmediately() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runtimeController.dismissImmediately()
        } else {
            mainHandler.post {
                runtimeController.dismissImmediately()
            }
        }
    }

    fun cleanup() {
        val cleanupAction = Runnable {
            runtimeController.dismissImmediately()
            curtainView = null
            curtainLabelView = null
            curtainParams = null
            attachedWindowManager = null
            activeServiceContext = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanupAction.run()
        } else {
            mainHandler.post(cleanupAction)
        }
    }

    private fun attachOnMain(): Boolean {
        val service = activeServiceContext ?: return false
        val wm = runCatching {
            service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        }.getOrNull() ?: return false
        attachedWindowManager = wm

        val view = curtainView ?: buildCurtainView(service).also { curtainView = it }
        curtainLabelView?.text = pendingLabelText
        val params = curtainParams ?: WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).also { curtainParams = it }

        if (view.parent != null || view.isAttachedToWindow) {
            return true
        }
        return runCatching {
            wm.addView(view, params)
            true
        }.getOrElse {
            runCatching { wm.removeViewImmediate(view) }
            curtainView = null
            false
        }
    }

    private fun detachOnMainImmediate() {
        val view = curtainView ?: return
        val wm = attachedWindowManager ?: activeServiceContext?.let {
            runCatching { it.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }.getOrNull()
        }
        if (wm != null && (view.parent != null || view.isAttachedToWindow)) {
            runCatching { wm.removeViewImmediate(view) }
        }
        curtainView = null
        curtainLabelView = null
    }

    private fun buildCurtainView(context: Context): FrameLayout {
        val density = context.resources.displayMetrics.density

        val scrim = FrameLayout(context).apply {
            setBackgroundColor(SCRIM_COLOR)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setOnTouchListener { _, _ -> true }
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(
                (20f * density).toInt(),
                (14f * density).toInt(),
                (20f * density).toInt(),
                (14f * density).toInt()
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * density
                setColor(CARD_BG_COLOR)
                setStroke((1.2f * density).toInt().coerceAtLeast(1), CARD_BORDER_COLOR)
            }
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_lock_cyber)
            setColorFilter(LOCK_TINT_COLOR)
        }
        val iconSize = (20f * density).toInt()
        pill.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize).apply {
            marginEnd = (10f * density).toInt()
        })

        val label = TextView(context).apply {
            text = pendingLabelText
            setTextColor(TEXT_COLOR)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setSingleLine(true)
        }.also { curtainLabelView = it }
        pill.addView(label)

        scrim.addView(
            pill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        return scrim
    }
}
