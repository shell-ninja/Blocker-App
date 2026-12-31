package com.prachir

import android.app.ActivityManager
import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.drawToBitmap
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt
import com.prachir.data.BlockerRepository
import com.prachir.ui.BlockerAppRoot
import com.prachir.ui.components.RoyalObsidianBackground
import com.prachir.ui.theme.BlockerTheme
import com.prachir.ui.theme.NordicColors

import android.os.SystemClock

enum class AllowedGrantType {
    OVERLAY,
    USAGE_ACCESS,
    NOTIFICATION_LISTENER,
    DND_ACCESS,
    BATTERY_UNRESTRICTED,
    EXACT_ALARM,
    LOCATION,
    DEVICE_ADMIN
}

object PermissionFlowTracker {
    @Volatile
    var isLaunchingPermissionIntent: Boolean = false
    @Volatile
    var lastDndPermissionRequestMs: Long = 0L
    @Volatile
    var lastNotificationAccessRequestMs: Long = 0L
    @Volatile
    var lastBatteryPermissionRequestMs: Long = 0L
    @Volatile
    var lastAccessibilityPermissionRequestMs: Long = 0L
    @Volatile
    var isOnPermissionSetupScreen: Boolean = true
    @Volatile
    var activeGrantType: AllowedGrantType? = null
    @Volatile
    var grantExpiresAtElapsedMs: Long = 0L

    fun beginFeatureGrant(type: AllowedGrantType, durationMs: Long = 45_000L) {
        val now = SystemClock.elapsedRealtime()
        activeGrantType = type
        grantExpiresAtElapsedMs = now + durationMs.coerceAtMost(45_000L)
        isLaunchingPermissionIntent = true
        MainActivity.isLaunchingExternal = true
        when (type) {
            AllowedGrantType.DND_ACCESS -> lastDndPermissionRequestMs = now
            AllowedGrantType.NOTIFICATION_LISTENER -> lastNotificationAccessRequestMs = now
            AllowedGrantType.BATTERY_UNRESTRICTED -> lastBatteryPermissionRequestMs = now
            else -> Unit
        }
    }

    fun clearGrantWindow() {
        activeGrantType = null
        grantExpiresAtElapsedMs = 0L
        isLaunchingPermissionIntent = false
    }

    fun isGrantWindowActive(): Boolean {
        val type = activeGrantType ?: return false
        if (SystemClock.elapsedRealtime() >= grantExpiresAtElapsedMs) {
            activeGrantType = null
            grantExpiresAtElapsedMs = 0L
            return false
        }
        return true
    }

    /**
     * HARD SECURITY BOUNDARY: Never whitelist Uninstall, PackageInstaller, Device Admin deactivation,
     * Blocker's Clear Data / Force Stop / App Info, Accessibility disable, Developer Options, or Date & Time screens.
     */
    fun isAllowedGrantScreen(
        pkg: String,
        cls: String?,
        textSnapshot: String?,
        adminActive: Boolean = false
    ): Boolean {
        if (!isGrantWindowActive()) return false
        val p = pkg.lowercase()
        val c = cls.orEmpty().lowercase()
        val t = textSnapshot.orEmpty().lowercase()

        // Hard block on sensitive system/tamper surfaces — regardless of activeGrantType
        if (p.contains("packageinstaller") || p.contains("uninstall")) return false
        if ((c.contains("deviceadmin") && (activeGrantType != AllowedGrantType.DEVICE_ADMIN || adminActive)) ||
            c.contains("uninstaller") || c.contains("development") ||
            c.contains("developeroptions") || c.contains("wirelessdebug") || c.contains("adb") ||
            c.contains("datetime") || c.contains("dateandtime") || c.contains("timezone") ||
            c.contains("installedappdetails") || c.contains("applicationdetails")
        ) return false
        if (t.contains("uninstall") || t.contains("force stop") || t.contains("clear data") ||
            t.contains("clear storage") || t.contains("deactivate") || t.contains("developer options") ||
            t.contains("usb debugging") || t.contains("wireless debugging") ||
            t.contains("date & time") || t.contains("date and time") ||
            t.contains("set time automatically") || t.contains("automatic date") ||
            t.contains("use blocker") || t.contains("stop blocker") ||
            t.contains("turn off blocker") || t.contains("turning off blocker") ||
            t.contains("app info")
        ) return false

        val isGrantHostPkg = p.contains("settings") || p.contains("permissioncontroller") ||
            p.contains("securitycenter") || p.contains("power") || p.contains("battery") || p == "android"
        if (!isGrantHostPkg) return false

        return when (activeGrantType) {
            AllowedGrantType.OVERLAY ->
                c.contains("overlay") || t.contains("display over other apps") || t.contains("draw over other apps") || t.contains("appear on top")
            AllowedGrantType.USAGE_ACCESS ->
                c.contains("usage") || t.contains("usage access")
            AllowedGrantType.NOTIFICATION_LISTENER ->
                c.contains("notification") || t.contains("notification access") || t.contains("device & app notifications")
            AllowedGrantType.DND_ACCESS ->
                c.contains("zen") || c.contains("notificationpolicy") || t.contains("do not disturb")
            AllowedGrantType.BATTERY_UNRESTRICTED ->
                c.contains("battery") || c.contains("power") || t.contains("battery optimization") || t.contains("unrestricted")
            AllowedGrantType.EXACT_ALARM ->
                c.contains("alarm") || t.contains("alarms & reminders")
            AllowedGrantType.LOCATION ->
                p.contains("permissioncontroller") || c.contains("permission") || t.contains("location")
            AllowedGrantType.DEVICE_ADMIN ->
                !adminActive && (c.contains("deviceadmin") || t.contains("activate")) && !t.contains("deactivate")
            null -> false
        }
    }
}

val LocalThemeRevealController = staticCompositionLocalOf<((Offset) -> Unit)?> { null }

class MainActivity : ComponentActivity() {

    companion object {
        var isLaunchingExternal: Boolean
            get() = PermissionFlowTracker.isLaunchingPermissionIntent
            set(value) {
                PermissionFlowTracker.isLaunchingPermissionIntent = value
            }
        @Volatile
        var requestedTab: String? = null
    }

    private lateinit var repo: BlockerRepository

    private fun isLeavingForAllowedSystemFlow(): Boolean =
        PermissionFlowTracker.isLaunchingPermissionIntent ||
            PermissionFlowTracker.isGrantWindowActive() ||
            BackupRestoreFlowGuard.isActive() ||
            (BlockerStore.studyActive(this) && StudyModeEmergencyState.isPhoneAllowedNow())

    private fun enforceRecentsExclusion() {
        val shouldExclude = ProtectionStateCache.isProtectionActiveNow(this)
        runCatching {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.appTasks?.forEach { it.setExcludeFromRecents(shouldExclude) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialThemeMode = runCatching { BlockerStore.appThemeMode(this) }.getOrDefault(BlockerStore.THEME_SYSTEM)
        val initialDark = when (initialThemeMode) {
            BlockerStore.THEME_DARK -> true
            BlockerStore.THEME_LIGHT -> false
            else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        runCatching {
            enableEdgeToEdge(
                statusBarStyle = if (initialDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                },
                navigationBarStyle = if (initialDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
            )
        }
        super.onCreate(savedInstanceState)
        enforceRecentsExclusion()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val tab = intent?.getStringExtra("tab")
        if (tab != null) {
            requestedTab = tab
        }
        PermissionAutoReturnMonitor.handleAutoReturnIntent(intent)

        BlockerStore.autoClampStuckTimers(this)
        ProtectionStateCache.ensureLoaded(this)
        repo = BlockerRepository(this)

        setContent {
            val hostView = LocalView.current
            val themeMode by repo.appThemeMode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (themeMode) {
                BlockerStore.THEME_DARK -> true
                BlockerStore.THEME_LIGHT -> false
                else -> systemDark
            }
            val revealScope = rememberCoroutineScope()
            var rootTopLeftInWindow by remember { mutableStateOf(Offset.Zero) }
            var rootOverlayWidthPx by remember { mutableStateOf(0f) }
            var rootOverlayHeightPx by remember { mutableStateOf(0f) }
            var isThemeTransitioning by remember { mutableStateOf(false) }
            var frozenOldBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
            val frozenImageBitmap = remember(frozenOldBitmap) {
                frozenOldBitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
            }
            var revealCenter by remember { mutableStateOf(Offset.Zero) }
            val revealRadius = remember { Animatable(0f) }

            DisposableEffect(Unit) {
                onDispose {
                    val bmp = frozenOldBitmap
                    frozenOldBitmap = null
                    if (bmp != null && !bmp.isRecycled) {
                        bmp.recycle()
                    }
                }
            }

            val triggerThemeReveal: (Offset) -> Unit = { toggleCenterInWindow ->
                if (!isThemeTransitioning) {
                    val nextMode = if (useDark) BlockerStore.THEME_LIGHT else BlockerStore.THEME_DARK
                    val animatorsEnabled = runCatching {
                        android.animation.ValueAnimator.areAnimatorsEnabled() &&
                            android.provider.Settings.Global.getFloat(
                                contentResolver,
                                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                                1f
                            ) > 0f
                    }.getOrDefault(true)

                    if (!animatorsEnabled) {
                        repo.setAppThemeMode(nextMode)
                    } else {
                        isThemeTransitioning = true
                        revealScope.launch {
                            var captured: android.graphics.Bitmap? = null
                            try {
                                captured = runCatching {
                                    val decor = this@MainActivity.window?.decorView
                                    if (decor != null &&
                                        decor.width > 0 &&
                                        decor.height > 0 &&
                                        ViewCompat.isLaidOut(decor)
                                    ) {
                                        decor.drawToBitmap(android.graphics.Bitmap.Config.ARGB_8888)
                                    } else {
                                        null
                                    }
                                }.getOrNull()

                                val widthPx = rootOverlayWidthPx
                                    .takeIf { it > 0f }
                                    ?: hostView.width.takeIf { it > 0 }?.toFloat()
                                    ?: (captured?.width ?: 1).toFloat()
                                val heightPx = rootOverlayHeightPx
                                    .takeIf { it > 0f }
                                    ?: hostView.height.takeIf { it > 0 }?.toFloat()
                                    ?: (captured?.height ?: 1).toFloat()

                                val origin = if (toggleCenterInWindow.isSpecified && toggleCenterInWindow != Offset.Zero) {
                                    Offset(
                                        x = (toggleCenterInWindow.x - rootTopLeftInWindow.x).coerceIn(0f, widthPx),
                                        y = (toggleCenterInWindow.y - rootTopLeftInWindow.y).coerceIn(0f, heightPx)
                                    )
                                } else {
                                    val densityPx = resources.displayMetrics.density
                                    Offset(
                                        x = (widthPx - 66f * densityPx).coerceIn(0f, widthPx),
                                        y = (56f * densityPx).coerceIn(0f, heightPx)
                                    )
                                }
                                revealCenter = origin
                                revealRadius.snapTo(0f)

                                if (captured != null && !captured.isRecycled) {
                                    frozenOldBitmap = captured
                                    // Commit frame showing the frozen old-theme snapshot first
                                    withFrameNanos { }
                                    // Flip persisted theme underneath while snapshot covers screen
                                    repo.setAppThemeMode(nextMode)
                                    // Wait one frame for the new theme & toggle slide to compose behind snapshot
                                    withFrameNanos { }

                                    val maxR = hypot(
                                        maxOf(origin.x, widthPx - origin.x),
                                        maxOf(origin.y, heightPx - origin.y)
                                    )
                                    revealRadius.animateTo(
                                        targetValue = maxR.coerceAtLeast(1f),
                                        animationSpec = tween(
                                            durationMillis = 1000,
                                            easing = FastOutSlowInEasing
                                        )
                                    )
                                } else {
                                    repo.setAppThemeMode(nextMode)
                                }
                            } catch (_: Throwable) {
                                repo.setAppThemeMode(nextMode)
                            } finally {
                                val old = frozenOldBitmap
                                frozenOldBitmap = null
                                if (old != null && !old.isRecycled) {
                                    old.recycle()
                                }
                                if (captured != null && captured !== old && !captured.isRecycled) {
                                    captured.recycle()
                                }
                                revealRadius.snapTo(0f)
                                isThemeTransitioning = false
                            }
                        }
                    }
                }
            }

            CompositionLocalProvider(LocalThemeRevealController provides triggerThemeReveal) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            rootTopLeftInWindow = coords.positionInWindow()
                            rootOverlayWidthPx = coords.size.width.toFloat()
                            rootOverlayHeightPx = coords.size.height.toFloat()
                        }
                ) {
                    BlockerTheme(darkTheme = useDark) {
                        RoyalObsidianBackground(modifier = Modifier.fillMaxSize()) {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                color = Color.Transparent
                            ) {
                                BlockerAppRoot(repo = repo)
                            }
                        }
                    }

                    val frozenImg = frozenImageBitmap
                    if (frozenImg != null) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(1000f)
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        ) {
                            val dstW = size.width.roundToInt().coerceAtLeast(1)
                            val dstH = size.height.roundToInt().coerceAtLeast(1)
                            val srcX = rootTopLeftInWindow.x.roundToInt()
                                .coerceIn(0, (frozenImg.width - 1).coerceAtLeast(0))
                            val srcY = rootTopLeftInWindow.y.roundToInt()
                                .coerceIn(0, (frozenImg.height - 1).coerceAtLeast(0))
                            val availW = (frozenImg.width - srcX).coerceAtLeast(1)
                            val availH = (frozenImg.height - srcY).coerceAtLeast(1)
                            drawImage(
                                image = frozenImg,
                                srcOffset = IntOffset(srcX, srcY),
                                srcSize = IntSize(dstW.coerceAtMost(availW), dstH.coerceAtMost(availH)),
                                dstSize = IntSize(dstW, dstH)
                            )
                            val r = revealRadius.value
                            if (r > 0f) {
                                drawCircle(
                                    color = Color.Black,
                                    radius = r,
                                    center = revealCenter,
                                    blendMode = BlendMode.Clear
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        BlockerStore.autoClampStuckTimers(this)
        FocusStopController.reconcileIfExpired(this)
        PermissionAutoReturnMonitor.handleHostActivityResumed(this)
        enforceRecentsExclusion()
        if (BlockerStore.studyActive(this)) {
            requestedTab = "focus"
            StudyModeEmergencyState.onReturnedToBlocker(OemPackageResolver.isVoiceCallInProgressNow(this))
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (nm?.isNotificationPolicyAccessGranted == true) {
            PermissionFlowTracker.lastDndPermissionRequestMs = 0L
        }
        if (BlockerNotificationListenerService.isGranted(this)) {
            PermissionFlowTracker.lastNotificationAccessRequestMs = 0L
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            PermissionFlowTracker.lastBatteryPermissionRequestMs = 0L
        }
        if (::repo.isInitialized) {
            repo.refreshAll()
        }
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent?.getStringExtra("tab")
        if (tab != null) {
            requestedTab = tab
        } else if (intent?.getBooleanExtra("resume_study_mode", false) == true || BlockerStore.studyActive(this)) {
            requestedTab = "focus"
        }
        PermissionAutoReturnMonitor.handleAutoReturnIntent(intent)
        if (::repo.isInitialized) {
            repo.refreshAll()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!BlockerStore.studyActive(this) &&
            !isLeavingForAllowedSystemFlow() &&
            ProtectionStateCache.isProtectionActiveNow(this)
        ) {
            enforceRecentsExclusion()
            finishAndRemoveTask()
        }
    }

    override fun onPause() {
        super.onPause()
        if (!isChangingConfigurations &&
            !BlockerStore.studyActive(this) &&
            !isLeavingForAllowedSystemFlow() &&
            ProtectionStateCache.isProtectionActiveNow(this)
        ) {
            enforceRecentsExclusion()
            finishAndRemoveTask()
        }
    }

    override fun onStop() {
        super.onStop()
        enforceRecentsExclusion()
        if (!isChangingConfigurations &&
            !BlockerStore.studyActive(this) &&
            !isLeavingForAllowedSystemFlow() &&
            ProtectionStateCache.isProtectionActiveNow(this)
        ) {
            finishAndRemoveTask()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (BlockerStore.studyActive(this)) {
            return
        }
        val isActivated = ProtectionStateCache.isProtectionActiveNow(this)
        if (!isActivated || PermissionFlowTracker.isOnPermissionSetupScreen) {
            moveTaskToBack(true)
            return
        }
        enforceRecentsExclusion()
        finishAndRemoveTask()
    }
}
