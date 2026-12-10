package com.blocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Single source of truth for all system exemptions across Focus Mode, Study Mode,
 * and Watchdog enforcers.
 */
object SystemExemptions {

    @Volatile
    var lastFocusHomeKickElapsedMs: Long = 0L

    @Volatile
    private var cachedHomePackages: Set<String> = emptySet()

    @Volatile
    private var lastHomeQueryMs: Long = 0L

    @Volatile
    private var cachedImePackages: Set<String> = emptySet()

    @Volatile
    private var lastImeQueryMs: Long = 0L

    @Volatile
    private var receiverRegistered = false

    private val perPackageProbeCache = ConcurrentHashMap<String, Boolean>()

    internal val DIALER_PACKAGES = OemPackageResolver.CORE_EMERGENCY_CALL_PACKAGES + OemPackageResolver.DIALER_APP_PACKAGES

    // All Major OEM & Custom Launchers (lowercase)
    internal val KNOWN_LAUNCHERS = OemPackageResolver.FALLBACK_LAUNCHER_PACKAGES

    fun init(context: Context) {
        OemPackageResolver.init(context)
        refreshHomePackages(context)
        refreshImePackages(context)
        if (!receiverRegistered) {
            receiverRegistered = true
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            runCatching {
                context.applicationContext.registerReceiver(object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (ctx != null) {
                            perPackageProbeCache.clear()
                            OemPackageResolver.invalidateCaches()
                            OemPackageResolver.refreshAll(ctx)
                            refreshHomePackages(ctx)
                            refreshImePackages(ctx)
                        }
                    }
                }, filter)
            }
        }
    }

    private fun queryHomePackages(pm: PackageManager): Set<String> {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val list = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    homeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())

        val defaultResolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(
                    homeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrNull()

        return buildSet {
            list.mapNotNull { it.activityInfo?.packageName }.forEach { add(it.trim().lowercase(Locale.ROOT)) }
            defaultResolved?.activityInfo?.packageName?.let { add(it.trim().lowercase(Locale.ROOT)) }
        }
    }

    fun refreshHomePackages(context: Context): Set<String> {
        val pkgs = OemPackageResolver.refreshHomePackages(context)
        if (pkgs.isNotEmpty()) {
            cachedHomePackages = pkgs
            lastHomeQueryMs = SystemClock.elapsedRealtime()
        }
        return cachedHomePackages
    }

    fun getHomePackages(context: Context): Set<String> {
        return OemPackageResolver.getHomePackages(context)
    }

    fun isLauncherPackage(context: Context, rawPkg: String?): Boolean {
        return OemPackageResolver.isLauncherPackage(context, rawPkg)
    }

    fun refreshImePackages(context: Context): Set<String> {
        val imes = runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.mapNotNull { it.packageName?.trim()?.lowercase(Locale.ROOT) }?.toSet()
        }.getOrNull() ?: emptySet()
        if (imes.isNotEmpty()) {
            cachedImePackages = imes
            lastImeQueryMs = SystemClock.elapsedRealtime()
        }
        return cachedImePackages
    }

    fun getImePackages(context: Context): Set<String> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedImePackages
        if (cached.isNotEmpty() && now - lastImeQueryMs < 15_000L) {
            return cached
        }
        val refreshed = refreshImePackages(context)
        return if (refreshed.isNotEmpty()) refreshed else cached
    }

    /**
     * Primary single-source-of-truth helper:
     * Returns true if a package must NEVER be blocked under Stage 4 Total Focus Mode or core exemptions.
     */
    fun isCoreSystemExemptPackage(
        rawPkg: String?,
        ownPackage: String = "com.blocker",
        launcherPackages: Set<String> = KNOWN_LAUNCHERS,
        dynamicEmergencyLower: Set<String> = emptySet(),
        isVoiceCallInProgress: Boolean = false
    ): Boolean = OemPackageResolver.isStage4FocusExemptPackagePure(
        rawPkg = rawPkg,
        ownPackage = ownPackage,
        dynamicLaunchersLower = launcherPackages,
        dynamicEmergencyLower = dynamicEmergencyLower,
        isVoiceCallInProgress = isVoiceCallInProgress
    )

    fun isNeverBlockPackage(context: Context, rawPkg: String?): Boolean {
        // 1. rawPkg.isNullOrBlank()
        if (rawPkg.isNullOrBlank()) return true

        val pkg = rawPkg.trim().lowercase(Locale.ROOT)

        // 2. pkg == context.packageName.lowercase(Locale.ROOT) (Blocker itself)
        if (pkg == context.packageName.lowercase(Locale.ROOT)) return true

        // 3. pkg == "android" || pkg == "com.android.systemui"
        if (pkg == "android" || pkg == "com.android.systemui") return true

        // 4. Launcher checks (CATEGORY_HOME probe, OEM lists, safe patterns)
        if (isLauncherPackage(context, rawPkg)) return true

        // 5. Enabled Keyboards / IMEs
        if (pkg in getImePackages(context)) return true

        // 6. Active Phone / Dialer UI
        if (pkg in DIALER_PACKAGES) return true

        // 7. System Permission Controller ONLY when PermissionFlowTracker is launching permission intent
        if (PermissionFlowTracker.isLaunchingPermissionIntent) {
            if (pkg == "com.android.permissioncontroller" ||
                pkg == "com.google.android.permissioncontroller" ||
                pkg == "com.android.settings") {
                return true
            }
        }

        return false
    }

    fun isExemptFromFocusBlocking(context: Context, rawPkg: String?): Boolean {
        return isNeverBlockPackage(context, rawPkg)
    }

    fun getLauncherPackages(context: Context): Set<String> {
        return getHomePackages(context) + KNOWN_LAUNCHERS
    }
}
