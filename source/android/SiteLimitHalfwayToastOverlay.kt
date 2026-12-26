package com.blocker

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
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

/**
 * Lightweight, non-blocking top-of-screen toast pill shown once per day when a custom-limited
 * website reaches 50% of its daily limit.
 *
 * Uses `TYPE_ACCESSIBILITY_OVERLAY` with `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or
 * FLAG_LAYOUT_IN_SCREEN` so all touches, scrolls, and keyboard input pass through to the browser.
 */
object SiteLimitHalfwayToastOverlay {

    private const val AUTO_DISMISS_MS = 4_000L

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var attachedView: View? = null
    private var windowManager: WindowManager? = null
    private var dismissRunnable: Runnable? = null

    fun showWarning(service: AccessibilityService, message: String) {
        val action = Runnable {
            showOnMain(service, message)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    fun show(service: AccessibilityService, pattern: String, remainingFormatted: String) {
        showWarning(service, "50% used on $pattern \u2022 $remainingFormatted left today")
    }

    @JvmStatic
    fun dismissImmediately() {
        val action = Runnable { detachNow() }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            mainHandler.post(action)
        }
    }

    fun cleanup() {
        dismissImmediately()
        windowManager = null
    }

    private fun showOnMain(context: Context, message: String) {
        runCatching {
            detachNow()
            val wm = (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: return
            windowManager = wm

            val dm = context.resources.displayMetrics
            val density = dm.density
            fun dp(v: Int): Int = (v * density).toInt()

            val statusBarHeightPx = runCatching {
                val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
                if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(24)
            }.getOrDefault(dp(24))

            val pillBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(0xF21C192E.toInt())
                setStroke(dp(1), 0xAA8B5CF6.toInt())
            }

            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pillBg
                elevation = dp(8).toFloat()
                setPadding(dp(16), dp(10), dp(18), dp(10))

                val icon = ImageView(context).apply {
                    setImageResource(R.drawable.ic_shield_cyber)
                    setColorFilter(0xFFC4B5FD.toInt())
                }
                addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginEnd = dp(10)
                })

                val tv = TextView(context).apply {
                    text = message
                    setTextColor(0xFFFFFFFF.toInt())
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    maxWidth = (dm.widthPixels - dp(64)).coerceAtLeast(dp(180))
                }
                addView(tv, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ))
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = statusBarHeightPx + dp(12)
            }

            pill.alpha = 0f
            pill.translationY = -dp(16).toFloat()
            wm.addView(pill, params)
            attachedView = pill

            pill.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180L)
                .start()

            val hideRun = Runnable {
                val cur = attachedView ?: return@Runnable
                runCatching {
                    cur.animate()
                        .alpha(0f)
                        .translationY(-dp(12).toFloat())
                        .setDuration(150L)
                        .withEndAction { detachNow() }
                        .start()
                }.onFailure { detachNow() }
            }
            dismissRunnable = hideRun
            mainHandler.postDelayed(hideRun, AUTO_DISMISS_MS)
        }.onFailure {
            detachNow()
        }
    }

    private fun detachNow() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        val view = attachedView
        attachedView = null
        if (view != null) {
            runCatching { view.animate().cancel() }
            runCatching {
                if (view.isAttachedToWindow) {
                    windowManager?.removeViewImmediate(view)
                }
            }
        }
    }
}
