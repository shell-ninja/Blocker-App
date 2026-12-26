package com.blocker

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Single-instance, strictly 5-second, buttonless full-page blocked overlay rendered via
 * `TYPE_ACCESSIBILITY_OVERLAY` with zero window blur or screenshot effects
 * RenderEffect) and Blocker's sculpted 3D Dark Clay Card aesthetic.
 *
 * Safety invariants:
 * - Zero buttons anywhere in the view hierarchy (strictly auto-dismisses at 5,000 ms monotonic).
 * - Never displays when keyguard is locked, screen is off/non-interactive, or an incoming/active
 *   phone/emergency call is active.
 * - Single-instance window: subsequent block events update content in place and reset the single
 *   5-second timer without attaching an overlapping window.
 * - Immediately removed via `removeViewImmediate` on `ACTION_SCREEN_OFF`, `onUnbind`, `onDestroy`,
 *   `onInterrupt`, or active phone call.
 */
object BlockedFullPageOverlay {

    const val POPUP_DURATION_MS: Long = 5_000L
    const val STRICT_DURATION_MS: Long = POPUP_DURATION_MS
    private const val COUNTDOWN_TICK_MS: Long = 33L
    const val BACKDROP_SCRIM_COLOR: Int = ClayAndroidDrawable.FULL_PAGE_DIM_SCRIM // 0xD906060C (~85% dark dim)

    /**
     * Pure-JVM testable policy and single-instance timer state machine.
     * Avoids touching Android Looper/SystemClock during static initialization.
     */
    class OverlayPolicyController(
        private val attachWindow: () -> Boolean,
        private val updateWindow: () -> Unit,
        private val detachWindowImmediate: () -> Unit,
        private val cancelTimers: () -> Unit,
        private val scheduleAutoDismiss: (delayMs: Long, action: () -> Unit) -> Unit,
        private val scheduleCountdownTick: (intervalMs: Long, action: () -> Unit) -> Unit
    ) {
        var isVisible: Boolean = false
            private set
        var attachedWindowCount: Int = 0
            private set
        var currentHeadline: String = ""
            private set
        var currentSubtitle: String = ""
            private set
        var currentSubheading: String = ""
            private set
        var currentIsWarningAccent: Boolean = false
            private set
        var currentIsLockIcon: Boolean = false
            private set
        var dismissAtElapsedMs: Long = 0L
            private set
        var lastAppliedDurationMs: Long = STRICT_DURATION_MS
            private set
        val hasAnyButton: Boolean = false

        private var generation: Long = 0L

        fun showOrUpdate(
            headline: String,
            subtitle: String,
            subheading: String = "",
            isWarningAccent: Boolean = true,
            isLockIcon: Boolean = false,
            nowElapsedMs: Long,
            canDisplay: Boolean,
            durationMs: Long = STRICT_DURATION_MS
        ): Boolean {
            if (!canDisplay) {
                if (isVisible || attachedWindowCount > 0) {
                    dismissImmediately()
                }
                return false
            }

            cancelTimers()
            val gen = ++generation
            val clampedDurationMs = durationMs.coerceIn(2_000L, 30_000L)
            currentHeadline = headline
            currentSubtitle = subtitle
            currentSubheading = subheading
            currentIsWarningAccent = isWarningAccent
            currentIsLockIcon = isLockIcon
            lastAppliedDurationMs = clampedDurationMs
            dismissAtElapsedMs = nowElapsedMs + clampedDurationMs

            if (!isVisible || attachedWindowCount == 0) {
                val attached = attachWindow()
                if (!attached) {
                    isVisible = false
                    attachedWindowCount = 0
                    dismissAtElapsedMs = 0L
                    return false
                }
                isVisible = true
                attachedWindowCount = 1
            } else {
                attachedWindowCount = 1
                updateWindow()
            }

            scheduleCountdownTick(COUNTDOWN_TICK_MS) {
                if (gen == generation && isVisible) {
                    updateCountdownDisplay()
                }
            }
            scheduleAutoDismiss(clampedDurationMs) {
                if (gen == generation && isVisible) {
                    dismissImmediately()
                }
            }
            return true
        }

        private var countdownTickHandler: ((remainingSec: Int) -> Unit)? = null

        fun setCountdownListener(listener: ((remainingSec: Int) -> Unit)?) {
            countdownTickHandler = listener
        }

        fun updateCountdownDisplay() {
            // Driven externally on runtime via monotonic remaining calculation
            countdownTickHandler?.invoke(remainingSeconds(0L))
        }

        fun progressFraction(nowElapsedMs: Long): Float {
            if (!isVisible || dismissAtElapsedMs <= 0L || lastAppliedDurationMs <= 0L) return 0f
            val rem = (dismissAtElapsedMs - nowElapsedMs).coerceAtLeast(0L)
            return (rem.toFloat() / lastAppliedDurationMs.toFloat()).coerceIn(0f, 1f)
        }

        fun remainingSeconds(nowElapsedMs: Long): Int {
            if (!isVisible || dismissAtElapsedMs <= 0L) return 0
            val rem = (dismissAtElapsedMs - nowElapsedMs).coerceAtLeast(0L)
            return kotlin.math.ceil(rem / 1000.0).toInt().coerceAtLeast(0)
        }

        fun dismissImmediately() {
            generation++
            cancelTimers()
            if (isVisible || attachedWindowCount > 0) {
                isVisible = false
                attachedWindowCount = 0
                dismissAtElapsedMs = 0L
                detachWindowImmediate()
            } else {
                attachedWindowCount = 0
                dismissAtElapsedMs = 0L
            }
        }

        companion object {
            fun canDisplay(
                isInteractive: Boolean,
                isKeyguardLocked: Boolean,
                isInPhoneOrRingtoneCall: Boolean,
                isEmergencyOrCallPackage: Boolean
            ): Boolean {
                return isInteractive && !isKeyguardLocked && !isInPhoneOrRingtoneCall && !isEmergencyOrCallPackage
            }
        }
    }

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var dismissRunnable: Runnable? = null
    private var tickRunnable: Runnable? = null
    private var progressAnimator: ValueAnimator? = null
    internal const val progressSliderDurationMs: Long = POPUP_DURATION_MS

    @Volatile
    private var activeService: AccessibilityService? = null
    private var attachedWindowManager: WindowManager? = null
    private var rootContainer: FrameLayout? = null
    private var rootParams: WindowManager.LayoutParams? = null
    private var cardLayout: LinearLayout? = null
    private var badgeContainer: FrameLayout? = null
    private var badgeIconShadow: ImageView? = null
    private var badgeIcon: ImageView? = null
    private var subheadingTv: TextView? = null
    private var headingTv: TextView? = null
    private var countdownPillTv: TextView? = null
    private var subtitleBox: LinearLayout? = null
    private var subtitleTv: TextView? = null
    private var reasonEnTv: TextView? = null
    private var reasonBnTv: TextView? = null
    private var progressFill: View? = null
    private var footerLabelTv: TextView? = null

    @Volatile
    private var pendingReasonEn: String? = null
    @Volatile
    private var pendingReasonBn: String? = null
    @Volatile
    private var pendingIsBn: Boolean = false

    private val runtimeController: OverlayPolicyController by lazy {
        OverlayPolicyController(
            attachWindow = { attachOnMain() },
            updateWindow = { updateCardOnMain(isInitialShow = false) },
            detachWindowImmediate = { detachOnMainImmediate() },
            cancelTimers = {
                dismissRunnable?.let { mainHandler.removeCallbacks(it) }
                dismissRunnable = null
                tickRunnable?.let { mainHandler.removeCallbacks(it) }
                tickRunnable = null
            },
            scheduleAutoDismiss = { delayMs, _ ->
                val r = Runnable {
                    dismissRunnable = null
                    runCatching { runtimeController.dismissImmediately() }
                }
                dismissRunnable = r
                runCatching { mainHandler.postDelayed(r, delayMs) }
            },
            scheduleCountdownTick = { intervalMs, _ ->
                val ticker = object : Runnable {
                    override fun run() {
                        runCatching {
                            if (!runtimeController.isVisible) {
                                tickRunnable = null
                                return
                            }
                            val now = SystemClock.elapsedRealtime()
                            if (now >= runtimeController.dismissAtElapsedMs) {
                                tickRunnable = null
                                runtimeController.dismissImmediately()
                                return
                            }
                            updateCountdownViewsOnMain(now)
                            mainHandler.postDelayed(this, intervalMs)
                        }.onFailure { tickRunnable = null }
                    }
                }
                tickRunnable = ticker
                runCatching { mainHandler.postDelayed(ticker, intervalMs) }
            }
        )
    }

    @JvmStatic
    fun isVisible(): Boolean = runtimeController.isVisible

    fun canShowSafelyNow(context: Context, foregroundPackage: String? = null): Boolean {
        val pm = runCatching { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()
        val km = runCatching { context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }.getOrNull()
        val am = runCatching { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()

        val interactive = pm?.isInteractive != false
        val keyguardLocked = km?.isKeyguardLocked == true
        val mode = runCatching { am?.mode ?: AudioManager.MODE_NORMAL }.getOrDefault(AudioManager.MODE_NORMAL)
        val inCallOrRing = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE
        val emergencyPkg = !foregroundPackage.isNullOrBlank() &&
            OemPackageResolver.isEmergencyOrActiveCallPackage(context, foregroundPackage)

        return OverlayPolicyController.canDisplay(
            isInteractive = interactive,
            isKeyguardLocked = keyguardLocked,
            isInPhoneOrRingtoneCall = inCallOrRing,
            isEmergencyOrCallPackage = emergencyPkg
        )
    }

    fun show(
        service: AccessibilityService,
        heading: String,
        subtitle: String,
        subheading: String? = null,
        blockReason: BlockReason? = null,
        isWarningAccent: Boolean = true,
        isLockIcon: Boolean = false,
        foregroundPackage: String? = null
    ) {
        activeService = service
        val isBn = runCatching { BlockerStore.popupLanguage(service) == "bn" }.getOrDefault(false)
        val popupMode = runCatching { BlockerStore.popupMessageMode(service) }.getOrDefault(BlockerStore.POPUP_MODE_ISLAMIC)
        val customHeading = runCatching { BlockerStore.customPopupHeading(service) }.getOrDefault("")
        val customMsg = runCatching { BlockerStore.customPopupMessage(service) }.getOrDefault("")
        val popupDurationMs = runCatching {
            BlockerStore.popupDurationSeconds(service) * 1000L
        }.getOrDefault(STRICT_DURATION_MS).coerceIn(2_000L, 30_000L)

        pendingIsBn = isBn
        pendingReasonEn = blockReason?.toEnglish()
        pendingReasonBn = blockReason?.toBangla()

        val resolvedHeading = if (popupMode == BlockerStore.POPUP_MODE_CUSTOM) {
            customHeading.ifBlank { "Stay Focused" }
        } else {
            heading.ifBlank {
                if (isBn) "অ্যাক্সেস ব্লক করা হয়েছে" else "Access Blocked"
            }
        }
        val defaultSubtitle = subtitle.ifBlank {
            if (isBn) "সুরক্ষা নীতিমালার কারণে এই কনটেন্ট ব্লক করা হয়েছে।" else "Restricted by Blocker protection policy."
        }
        val resolvedSubtitle = if (popupMode == BlockerStore.POPUP_MODE_CUSTOM) {
            customMsg.ifBlank { "This app or content is blocked." }
        } else {
            defaultSubtitle
        }
        val resolvedSubheading = if (popupMode == BlockerStore.POPUP_MODE_CUSTOM) {
            val rawSub = subheading.orEmpty()
            if (rawSub.contains("akhirah", ignoreCase = true) ||
                rawSub.contains("আখিরাত") ||
                rawSub.contains("fear allah", ignoreCase = true) ||
                rawSub.contains("আল্লাহ")
            ) {
                ""
            } else {
                rawSub
            }
        } else {
            subheading.orEmpty()
        }

        val applyOnMain = Runnable {
            val safeToDisplay = canShowSafelyNow(service, foregroundPackage)
            if (!safeToDisplay) {
                runtimeController.dismissImmediately()
                return@Runnable
            }
            // Suppress transient HUD pill & hand off seamlessly from any short transition curtain
            OverlayHudManager.suppressForFullModal(popupDurationMs + 250L)
            AccessibilityKickCurtain.dismissImmediately()
            TamperCurtainOverlay.dismissImmediately(service)

            runtimeController.showOrUpdate(
                headline = resolvedHeading,
                subtitle = resolvedSubtitle,
                subheading = resolvedSubheading,
                isWarningAccent = isWarningAccent,
                isLockIcon = isLockIcon,
                nowElapsedMs = SystemClock.elapsedRealtime(),
                canDisplay = true,
                durationMs = popupDurationMs
            )
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyOnMain.run()
        } else {
            mainHandler.post(applyOnMain)
        }
    }

    @JvmStatic
    fun dismissImmediately() {
        OverlayHudManager.clearFullModalSuppression()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runtimeController.dismissImmediately()
        } else {
            mainHandler.post {
                runtimeController.dismissImmediately()
            }
        }
    }

    fun cleanup() {
        val cleanAction = Runnable {
            runtimeController.dismissImmediately()
            rootContainer = null
            cardLayout = null
            badgeContainer = null
            badgeIconShadow = null
            badgeIcon = null
            subheadingTv = null
            headingTv = null
            countdownPillTv = null
            subtitleBox = null
            subtitleTv = null
            reasonEnTv = null
            reasonBnTv = null
            progressFill = null
            footerLabelTv = null
            rootParams = null
            attachedWindowManager = null
            activeService = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanAction.run()
        } else {
            mainHandler.post(cleanAction)
        }
    }

    private fun attachOnMain(): Boolean {
        val service = activeService ?: return false
        val wm = runCatching {
            service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        }.getOrNull() ?: return false
        attachedWindowManager = wm

        val root = rootContainer ?: buildOverlayViews(service).also { rootContainer = it }
        val params = rootParams ?: WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }.also { rootParams = it }

        if (root.parent != null || root.isAttachedToWindow) {
            updateCardOnMain(isInitialShow = true)
            return true
        }

        val added = runCatching {
            wm.addView(root, params)
            true
        }.getOrElse {
            runCatching { wm.removeViewImmediate(root) }
            false
        }
        if (added) {
            updateCardOnMain(isInitialShow = true)
        }
        return added
    }

    private fun detachOnMainImmediate() {
        runCatching { progressAnimator?.cancel() }
        progressAnimator = null
        val root = rootContainer ?: return
        runCatching { progressFill?.animate()?.cancel() }
        runCatching { cardLayout?.animate()?.cancel() }
        val wm = attachedWindowManager ?: activeService?.let {
            runCatching { it.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }.getOrNull()
        }
        if (wm != null && (root.parent != null || root.isAttachedToWindow)) {
            runCatching { wm.removeViewImmediate(root) }
                .onFailure { runCatching { wm.removeView(root) } }
        }
    }

    private fun updateCardOnMain(isInitialShow: Boolean) {
        try {
            val service = activeService ?: return
        val density = service.resources.displayMetrics.density
        val isWarning = runtimeController.currentIsWarningAccent
        val isLock = runtimeController.currentIsLockIcon

        cardLayout?.background = ClayAndroidDrawable.createClayCardDrawable(
            cornerRadiusPx = 28f * density,
            density = density,
            isWarningAccent = isWarning
        )
        badgeContainer?.background = ClayAndroidDrawable.createClayBadgeDrawable(
            cornerRadiusPx = 16f * density,
            density = density,
            isWarningAccent = isWarning
        )
        badgeIconShadow?.apply {
            setImageResource(if (isLock) R.drawable.ic_lock_cyber else R.drawable.ic_shield_cyber)
            setColorFilter(0x4D06050B)
        }
        badgeIcon?.apply {
            setImageResource(if (isLock) R.drawable.ic_lock_cyber else R.drawable.ic_shield_cyber)
            setColorFilter(if (isWarning) 0xFFFF708D.toInt() else 0xFFC4B5FD.toInt())
        }

        val subhead = runtimeController.currentSubheading
        if (subhead.isNotBlank()) {
            subheadingTv?.text = subhead.uppercase()
            subheadingTv?.visibility = View.VISIBLE
        } else {
            subheadingTv?.visibility = View.GONE
        }

        headingTv?.text = runtimeController.currentHeadline
        subtitleTv?.text = runtimeController.currentSubtitle

        val en = pendingReasonEn
        val bn = pendingReasonBn
        if (!en.isNullOrBlank()) {
            reasonEnTv?.text = en
            reasonEnTv?.visibility = View.VISIBLE
            if (!bn.isNullOrBlank() && bn != en) {
                reasonBnTv?.text = bn
                reasonBnTv?.visibility = View.VISIBLE
            } else {
                reasonBnTv?.visibility = View.GONE
            }
        } else {
            reasonEnTv?.visibility = View.GONE
            reasonBnTv?.visibility = View.GONE
        }

        val fillColors = if (isWarning) {
            intArrayOf(0xFFFF6E89.toInt(), 0xFFEC3D60.toInt())
        } else {
            intArrayOf(0xFF8E6AFF.toInt(), 0xFF6237E0.toInt())
        }
        progressFill?.background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            fillColors
        ).apply {
            cornerRadius = 3f * density
        }

        updateCountdownViewsOnMain(SystemClock.elapsedRealtime())

        if (isInitialShow) {
            cardLayout?.apply {
                animate().cancel()
                alpha = 0.85f
                scaleX = 0.94f
                scaleY = 0.94f
                animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(150L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
            }
        }

        progressAnimator?.cancel()
        progressAnimator = null
        } catch (_: Throwable) {
            // Never allow OEM view/animator errors to crash AccessibilityService
        }
    }

    private fun updateCountdownViewsOnMain(nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val fraction = runtimeController.progressFraction(nowElapsedMs)
        progressFill?.scaleX = fraction
        val remSec = runtimeController.remainingSeconds(nowElapsedMs)
        countdownPillTv?.text = "${remSec}s"
        footerLabelTv?.text = if (pendingIsBn) {
            "স্বয়ংক্রিয়ভাবে বন্ধ হবে ${remSec}s পরে"
        } else {
            "Auto-closing in ${remSec}s"
        }
    }

    private fun buildOverlayViews(context: Context): FrameLayout {
        val dm = context.resources.displayMetrics
        val density = dm.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = FrameLayout(context).apply {
            setBackgroundColor(BACKDROP_SCRIM_COLOR)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setOnTouchListener { _, _ -> true }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(24))
            background = ClayAndroidDrawable.createClayCardDrawable(
                cornerRadiusPx = dp(28).toFloat(),
                density = density,
                isWarningAccent = true
            )
            elevation = dp(16).toFloat()
            isClickable = true
        }.also { cardLayout = it }

        // Header Row: Sculpted Matte Clay Badge + Headline + 5s..1s Tabular Countdown Pill
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val badgeShadowIv = ImageView(context).apply {
            setImageResource(R.drawable.ic_shield_cyber)
            setColorFilter(0x4D06050B)
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER).apply {
                topMargin = dp(2)
                marginStart = dp(1)
            }
        }.also { badgeIconShadow = it }

        val badgeIv = ImageView(context).apply {
            setImageResource(R.drawable.ic_shield_cyber)
            setColorFilter(0xFFFF708D.toInt())
            layoutParams = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        }.also { badgeIcon = it }

        val badge = FrameLayout(context).apply {
            background = ClayAndroidDrawable.createClayBadgeDrawable(
                cornerRadiusPx = dp(16).toFloat(),
                density = density,
                isWarningAccent = true
            )
            elevation = dp(8).toFloat()
            addView(badgeShadowIv)
            addView(badgeIv)
        }.also { badgeContainer = it }

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val subheadTv = TextView(context).apply {
            text = ""
            setTextColor(0xFFA78BFA.toInt())
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            visibility = View.GONE
        }.also { subheadingTv = it }

        val titleTv = TextView(context).apply {
            text = "Access Blocked"
            setTextColor(0xFFF5F3FF.toInt())
            textSize = 19.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
        }.also { headingTv = it }

        titleCol.addView(subheadTv)
        titleCol.addView(titleTv)

        val countPill = TextView(context).apply {
            text = "5s"
            setTextColor(0xFFF5F3FF.toInt())
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(dp(11), dp(6), dp(11), dp(6))
            background = ClayAndroidDrawable.createRecessedTrackDrawable(
                cornerRadiusPx = dp(12).toFloat(),
                density = density
            )
        }.also { countdownPillTv = it }

        headerRow.addView(badge, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        headerRow.addView(countPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Recessed Dark Reason Container (zero buttons)
        val reasonContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = ClayAndroidDrawable.createRecessedTrackDrawable(
                cornerRadiusPx = dp(16).toFloat(),
                density = density
            )
        }.also { subtitleBox = it }

        val bodyText = TextView(context).apply {
            text = ""
            setTextColor(0xFFE7DEFF.toInt())
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1.12f)
        }.also { subtitleTv = it }

        val rEnTv = TextView(context).apply {
            setTextColor(0xFFC4B5FD.toInt())
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }.also { reasonEnTv = it }

        val rBnTv = TextView(context).apply {
            setTextColor(0xFFB4ABD4.toInt())
            textSize = 12f
            setPadding(0, dp(3), 0, 0)
            visibility = View.GONE
        }.also { reasonBnTv = it }

        reasonContainer.addView(bodyText)
        reasonContainer.addView(rEnTv)
        reasonContainer.addView(rBnTv)

        // Slim 5-Second Countdown Track & Animated Bar
        val trackWrap = FrameLayout(context).apply {
            background = ClayAndroidDrawable.createRecessedTrackDrawable(
                cornerRadiusPx = dp(4).toFloat(),
                density = density
            )
        }
        val fillView = View(context).apply {
            pivotX = 0f
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF9F77FF.toInt(), 0xFF8B5CF6.toInt())
            ).apply {
                cornerRadius = dp(3).toFloat()
            }
        }.also { progressFill = it }
        trackWrap.addView(fillView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)))

        val footerTv = TextView(context).apply {
            text = "Auto-closing in 5s"
            setTextColor(0xFFB4ABD4.toInt())
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.03f
        }.also { footerLabelTv = it }

        card.addView(headerRow)
        card.addView(
            reasonContainer,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
                bottomMargin = dp(16)
            }
        )
        card.addView(
            trackWrap,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply {
                bottomMargin = dp(10)
            }
        )
        card.addView(footerTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val maxCardWidthPx = minOf((dm.widthPixels * 0.90f).toInt(), dp(420))
        val cardLp = FrameLayout.LayoutParams(
            maxCardWidthPx,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        root.addView(card, cardLp)

        // Enforce buttonless invariant programmatically on the constructed hierarchy
        checkNoButtonsInHierarchy(root)
        return root
    }

    internal fun checkNoButtonsInHierarchy(view: View): Boolean {
        if (view is Button) return false
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (!checkNoButtonsInHierarchy(view.getChildAt(i))) return false
            }
        }
        return true
    }
}
