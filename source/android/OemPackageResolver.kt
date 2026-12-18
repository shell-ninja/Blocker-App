package com.blocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Universal cross-OEM Android package & call-state resolver.
 *
 * Dynamically queries Android's PackageManager across Samsung One UI, Xiaomi HyperOS/MIUI,
 * Oppo/OnePlus/Realme ColorOS/OxygenOS, Vivo/iQOO Funtouch/OriginOS, Huawei/Honor, Pixel/AOSP,
 * Motorola, Nothing OS, and Transsion XOS/HiOS, paired with O(1) lowercase fallback sets.
 */
object OemPackageResolver {

    private const val CACHE_TTL_MS = 15_000L

    internal val FALLBACK_LAUNCHER_PACKAGES: Set<String> = setOf(
        // Pixel / AOSP / Lineage
        "com.android.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "org.lineageos.trebuchet",
        // Samsung One UI
        "com.sec.android.app.launcher",
        "com.sec.android.app.easylauncher",
        // Xiaomi / Redmi / POCO (HyperOS / MIUI)
        "com.miui.home",
        "com.mi.android.globallauncher",
        // Oppo / ColorOS / Realme UI / OnePlus OxygenOS
        "com.oppo.launcher",
        "com.coloros.launcher",
        "com.oplus.launcher",
        "com.realme.launcher",
        "com.oneplus.launcher",
        "net.oneplus.launcher",
        // Vivo / iQOO (Funtouch / OriginOS)
        "com.bbk.launcher2",
        "com.bbk.launcher",
        "com.vivo.launcher",
        "com.vivo.upslide",
        // Huawei / Honor
        "com.huawei.android.launcher",
        "com.hihonor.android.launcher",
        // Nothing / Motorola / Sony / Asus
        "com.nothing.launcher",
        "com.motorola.launcher3",
        "com.sonymobile.home",
        "com.asus.launcher",
        // Transsion (XOS / HiOS / Itel)
        "com.transsion.xoslauncher",
        "com.transsion.hilauncher",
        "com.transsion.itel.launcher",
        "com.transsion.launcher",
        "com.transsion.magiclauncher",
        "com.transsion.smartpanel",
        "com.transsion.os.smartpanel",
        "com.transsion.desktop",
        "com.transsion.zerohome",
        "com.transsion.minusone",
        "com.transsion.hiassistant",
        "com.transsion.folax",
        "com.transsion.aivoiceassistant",
        "com.transsion.systemui",
        // Popular 3rd-party launchers
        "com.teslacoilsw.launcher",
        "app.lawnchair",
        "ch.deletescape.lawnchair.plah",
        "ch.deletescape.lawnchair",
        "com.microsoft.launcher",
        "bitpit.launcher",
        "org.fossify.launcher"
    )

    internal val FALLBACK_SETTINGS_PACKAGES: Set<String> = setOf(
        // AOSP / Pixel
        "com.android.settings",
        "com.google.android.settings.intelligence",
        // Samsung One UI
        "com.samsung.android.settings",
        // Xiaomi / HyperOS / MIUI
        "com.miui.settings",
        "com.miui.securitycenter",
        // Oppo / ColorOS / Realme / OnePlus
        "com.coloros.settings",
        "com.coloros.safecenter",
        "com.coloros.securitypermission",
        "com.oplus.settings",
        "com.oplus.safecenter",
        "com.oplus.securitypermission",
        "com.oneplus.settings",
        // Vivo / iQOO
        "com.vivo.settings",
        "com.vivo.permissionmanager",
        "com.vivo.safecenter",
        "com.iqoo.secure",
        // Huawei / Honor
        "com.huawei.settings",
        "com.huawei.systemmanager",
        "com.hihonor.systemmanager",
        // Transsion XOS / HiOS
        "com.transsion.settings",
        "com.transsion.ossettingsext",
        "com.transsion.phonemaster",
        "com.transsion.phonemanager",
        "com.transsion.appmanager",
        "com.transsion.powercenter",
        "com.transsion.batterylab",
        "com.transsion.applock",
        "com.scorpio.securitycom",
        // Permission controllers & provisioners
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.storagemanager",
        "com.android.managedprovisioning"
    )

    internal val CORE_EMERGENCY_CALL_PACKAGES: Set<String> = setOf(
        "com.android.emergency",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.oplus.incallui",
        "com.coloros.incallui",
        "com.miui.incallui",
        "com.vivo.incallui",
        "com.transsion.incallui",
        "com.android.server.telecom",
        "com.android.phone"
    )

    internal val DIALER_APP_PACKAGES: Set<String> = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.transsion.dialer",
        "com.sh.smart.caller",
        "com.oplus.dialer",
        "com.coloros.dialer",
        "com.miui.dialer",
        "com.vivo.dialer"
    )

    internal val EMERGENCY_AND_COMMS_ALLOWLIST: Set<String> = CORE_EMERGENCY_CALL_PACKAGES + DIALER_APP_PACKAGES + setOf(
        "com.android.contacts",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.google.android.contacts",
        "com.android.incallui",
        "com.android.server.telecom",
        "com.android.phone",
        "com.android.emergency",
        "com.vivo.sos"
    )

    @Volatile private var cachedHomePackages: Set<String> = emptySet()
    @Volatile private var cachedActiveDefaultLauncher: String? = null
    @Volatile private var lastHomeQueryMs: Long = 0L

    @Volatile private var cachedSettingsPackages: Set<String> = emptySet()
    @Volatile private var lastSettingsQueryMs: Long = 0L

    @Volatile private var cachedEmergencyPackages: Set<String> = emptySet()
    @Volatile private var lastEmergencyQueryMs: Long = 0L

    @Volatile private var cachedDialerPackages: Set<String> = emptySet()
    @Volatile private var lastDialerQueryMs: Long = 0L

    @Volatile private var receiverRegistered = false
    private val perPackageHomeProbeCache = ConcurrentHashMap<String, Boolean>()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        refreshAll(appCtx)
        if (!receiverRegistered) {
            receiverRegistered = true
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            runCatching {
                appCtx.registerReceiver(object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        invalidateCaches()
                        if (ctx != null) {
                            refreshAll(ctx.applicationContext)
                        }
                    }
                }, filter)
            }
        }
    }

    fun invalidateCaches() {
        perPackageHomeProbeCache.clear()
        lastHomeQueryMs = 0L
        lastSettingsQueryMs = 0L
        lastEmergencyQueryMs = 0L
        lastDialerQueryMs = 0L
    }

    fun refreshAll(context: Context) {
        refreshHomePackages(context)
        refreshSettingsPackages(context)
        refreshEmergencyPackages(context)
        refreshDialerPackages(context)
    }

    private fun queryIntentPackages(pm: PackageManager, intent: Intent, flags: Int): List<String> {
        val list = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, flags)
            }
        }.getOrDefault(emptyList())
        return list.mapNotNull { it.activityInfo?.packageName?.trim()?.lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
    }

    private fun resolveDefaultActivityPackage(pm: PackageManager, intent: Intent): String? {
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrNull()
        return resolved?.activityInfo?.packageName?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    }

    fun refreshHomePackages(context: Context): Set<String> {
        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val defaultOnly = queryIntentPackages(pm, homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        val allHome = queryIntentPackages(pm, homeIntent, PackageManager.MATCH_ALL)
        val activeDefault = resolveDefaultActivityPackage(pm, homeIntent)
        val combined = buildSet {
            addAll(defaultOnly)
            addAll(allHome)
            if (activeDefault != null && activeDefault != "android") {
                add(activeDefault)
            }
        }
        if (activeDefault != null && activeDefault != "android") {
            cachedActiveDefaultLauncher = activeDefault
        }
        if (combined.isNotEmpty()) {
            cachedHomePackages = combined
            lastHomeQueryMs = SystemClock.elapsedRealtime()
        }
        return cachedHomePackages
    }

    fun getHomePackages(context: Context): Set<String> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedHomePackages
        if (cached.isNotEmpty() && (now - lastHomeQueryMs) < CACHE_TTL_MS) {
            return cached
        }
        val refreshed = refreshHomePackages(context)
        return if (refreshed.isNotEmpty()) refreshed else cached
    }

    fun getActiveDefaultLauncher(context: Context): String? {
        getHomePackages(context)
        return cachedActiveDefaultLauncher
    }

    private fun probePackageIsCategoryHome(context: Context, rawPkg: String): Boolean {
        val norm = rawPkg.trim().lowercase(Locale.ROOT)
        perPackageHomeProbeCache[norm]?.let { return it }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(rawPkg)
        val isHome = queryIntentPackages(pm, intent, PackageManager.MATCH_ALL).isNotEmpty()
        perPackageHomeProbeCache[norm] = isHome
        return isHome
    }

    fun isLauncherPackagePure(
        rawPkg: String?,
        dynamicLaunchersLower: Set<String> = emptySet()
    ): Boolean {
        if (rawPkg.isNullOrBlank()) return false
        val pkg = rawPkg.trim().lowercase(Locale.ROOT)
        if (pkg == "android" || pkg == "com.android.systemui") return false
        if (pkg in dynamicLaunchersLower || pkg in FALLBACK_LAUNCHER_PACKAGES) return true
        return pkg.startsWith("com.transsion.xoslauncher") ||
            pkg.startsWith("com.transsion.hilauncher") ||
            pkg.startsWith("com.transsion.itel.launcher") ||
            pkg.startsWith("com.transsion.launcher") ||
            pkg.startsWith("com.transsion.magiclauncher") ||
            pkg.contains("xoslauncher") ||
            pkg.contains("hilauncher") ||
            pkg.contains("nexuslauncher") ||
            pkg.contains("trebuchet") ||
            pkg.contains("quickstep") ||
            pkg.contains("lawnchair") ||
            pkg.endsWith(".launcher") ||
            pkg.endsWith(".launcher2") ||
            pkg.endsWith(".launcher3") ||
            pkg.endsWith(".home")
    }

    fun isLauncherPackage(context: Context, rawPkg: String?): Boolean {
        if (rawPkg.isNullOrBlank()) return true
        val dynamic = getHomePackages(context)
        if (isLauncherPackagePure(rawPkg, dynamic)) return true
        return probePackageIsCategoryHome(context, rawPkg)
    }

    fun refreshSettingsPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val appPkg = context.packageName
        val actions = listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$appPkg")),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_DATE_SETTINGS)
        )
        val discovered = buildSet {
            for (intent in actions) {
                addAll(queryIntentPackages(pm, intent, PackageManager.MATCH_DEFAULT_ONLY))
                addAll(queryIntentPackages(pm, intent, PackageManager.MATCH_ALL))
            }
        }
        val filtered = discovered.filterTo(LinkedHashSet()) { pkg ->
            pkg != appPkg.lowercase(Locale.ROOT) &&
                pkg != "android" &&
                pkg != "com.android.systemui" &&
                !isLauncherPackagePure(pkg)
        }
        if (filtered.isNotEmpty()) {
            cachedSettingsPackages = filtered
            lastSettingsQueryMs = SystemClock.elapsedRealtime()
        }
        return cachedSettingsPackages
    }

    fun getSettingsPackages(context: Context): Set<String> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedSettingsPackages
        if (cached.isNotEmpty() && (now - lastSettingsQueryMs) < CACHE_TTL_MS) {
            return cached
        }
        val refreshed = refreshSettingsPackages(context)
        return if (refreshed.isNotEmpty()) refreshed else cached
    }

    fun isSettingsPackagePure(
        rawPkg: String?,
        dynamicSettingsLower: Set<String> = emptySet(),
        ownPackage: String = "com.blocker"
    ): Boolean {
        val lower = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isEmpty()) return false
        val ownLower = ownPackage.trim().lowercase(Locale.ROOT).ifEmpty { "com.blocker" }
        if (lower == ownLower || lower == "android" || lower == "com.android.systemui") return false
        if (isLauncherPackagePure(lower)) return false
        if (lower.contains("installer") || lower.contains("xhide") || lower.contains("freezer")) return false
        if (lower in dynamicSettingsLower || lower in FALLBACK_SETTINGS_PACKAGES) return true
        return lower.contains("settings") ||
            lower.contains("securitycenter") ||
            lower.contains("safecenter") ||
            lower.contains("phonemaster") ||
            lower.contains("phonemanager") ||
            lower.contains("ossettingsext") ||
            lower.contains("scorpio") ||
            lower.contains("securitycom") ||
            lower.contains("permissioncontroller")
    }

    fun isSettingsPackage(context: Context, rawPkg: String?): Boolean {
        return isSettingsPackagePure(
            rawPkg = rawPkg,
            dynamicSettingsLower = getSettingsPackages(context),
            ownPackage = context.packageName
        )
    }

    fun settingsProcessesToKill(
        liveSettingsPkg: String?,
        ownPackage: String = "com.blocker",
        dynamicSettingsLower: Set<String> = emptySet()
    ): List<String> {
        val ownLower = ownPackage.trim().lowercase(Locale.ROOT)
        val candidates = LinkedHashSet<String>()
        val liveClean = liveSettingsPkg?.trim().orEmpty()
        if (liveClean.isNotEmpty()) candidates.add(liveClean)
        candidates.add("com.android.settings")
        if (dynamicSettingsLower.isNotEmpty()) {
            for (dyn in dynamicSettingsLower) {
                if (dyn.isNotEmpty()) candidates.add(dyn)
            }
        } else {
            candidates.add("com.transsion.settings")
        }

        val out = ArrayList<String>(candidates.size)
        val seen = HashSet<String>(candidates.size)
        for (raw in candidates) {
            val clean = raw.trim()
            val lower = clean.lowercase(Locale.ROOT)
            if (clean.isEmpty()) continue
            if (lower == ownLower || lower == "android" || lower == "com.android.systemui") continue
            if (isLauncherPackagePure(lower)) continue
            if (lower.contains("installer") || lower.contains("ime") || lower.contains("keyboard") || lower.contains("inputmethod")) continue
            if (!isSettingsPackagePure(lower, dynamicSettingsLower, ownPackage)) continue
            if (seen.add(lower)) {
                out.add(clean)
            }
        }
        return out
    }

    fun refreshEmergencyPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val intents = listOf(
            Intent("com.android.phone.EmergencyDialer.DIAL"),
            Intent("android.intent.action.CALL_EMERGENCY")
        )
        val discovered = buildSet {
            for (intent in intents) {
                addAll(queryIntentPackages(pm, intent, PackageManager.MATCH_DEFAULT_ONLY))
                addAll(queryIntentPackages(pm, intent, PackageManager.MATCH_ALL))
            }
        }
        cachedEmergencyPackages = discovered
        lastEmergencyQueryMs = SystemClock.elapsedRealtime()
        return discovered
    }

    fun refreshDialerPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val discovered = buildSet {
            addAll(queryIntentPackages(pm, Intent(Intent.ACTION_DIAL), PackageManager.MATCH_DEFAULT_ONLY))
            addAll(queryIntentPackages(pm, Intent(Intent.ACTION_DIAL), PackageManager.MATCH_ALL))
            val contactsIntent = Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
            addAll(queryIntentPackages(pm, contactsIntent, PackageManager.MATCH_DEFAULT_ONLY))
            addAll(queryIntentPackages(pm, contactsIntent, PackageManager.MATCH_ALL))
            val defaultDialer = runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                tm?.defaultDialerPackage?.trim()?.lowercase(Locale.ROOT)
            }.getOrNull()
            if (!defaultDialer.isNullOrEmpty()) add(defaultDialer)
        }
        cachedDialerPackages = discovered
        lastDialerQueryMs = SystemClock.elapsedRealtime()
        return discovered
    }

    fun getDialerPackages(context: Context): Set<String> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedDialerPackages
        if (lastDialerQueryMs > 0L && (now - lastDialerQueryMs) < CACHE_TTL_MS) {
            return cached
        }
        return refreshDialerPackages(context)
    }

    fun isDialerPackagePure(
        rawPkg: String?,
        dynamicDialersLower: Set<String> = emptySet()
    ): Boolean {
        val pkg = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return false
        return pkg in DIALER_APP_PACKAGES ||
            pkg in dynamicDialersLower ||
            pkg.endsWith(".dialer") ||
            pkg == "com.sh.smart.caller"
    }

    fun isDialerPackage(context: Context, rawPkg: String?): Boolean =
        isDialerPackagePure(rawPkg, getDialerPackages(context))

    fun getDefaultDialerPackage(context: Context): String? = runCatching {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        tm?.defaultDialerPackage?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun getEmergencyDialerPackages(context: Context): Set<String> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedEmergencyPackages
        if (lastEmergencyQueryMs > 0L && (now - lastEmergencyQueryMs) < CACHE_TTL_MS) {
            return cached
        }
        return refreshEmergencyPackages(context)
    }

    fun isVoiceCallInProgressNow(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mode = runCatching { am?.mode }.getOrNull()
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE) {
            return true
        }
        val hasPhoneState = context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        if (hasPhoneState) {
            val telecomInCall = runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                @Suppress("DEPRECATION")
                tm?.isInCall == true
            }.getOrDefault(false)
            if (telecomInCall) return true
        }
        return false
    }

    fun isEmergencyOrActiveCallPackagePure(
        rawPkg: String?,
        dynamicEmergencyLower: Set<String> = emptySet(),
        isVoiceCallInProgress: Boolean = false
    ): Boolean {
        val pkg = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return false
        if (pkg in CORE_EMERGENCY_CALL_PACKAGES || pkg in dynamicEmergencyLower) return true
        if ("incallui" in pkg || "emergencydialer" in pkg) return true
        if (isVoiceCallInProgress && (pkg in DIALER_APP_PACKAGES || pkg.endsWith(".dialer"))) {
            return true
        }
        return false
    }

    fun isEmergencyOrActiveCallPackage(context: Context, rawPkg: String?): Boolean {
        return isEmergencyOrActiveCallPackagePure(
            rawPkg = rawPkg,
            dynamicEmergencyLower = getEmergencyDialerPackages(context),
            isVoiceCallInProgress = isVoiceCallInProgressNow(context)
        )
    }

    fun isCallOrEmergencyInProgress(context: Context, livePkg: String? = null): Boolean {
        if (isVoiceCallInProgressNow(context)) return true
        return isEmergencyOrActiveCallPackage(context, livePkg)
    }

    fun isEmergencyAndCommsAllowlistedPure(
        rawPkg: String?,
        dynamicCommsLower: Set<String> = emptySet()
    ): Boolean {
        val pkg = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isEmpty()) return false
        return pkg in EMERGENCY_AND_COMMS_ALLOWLIST || pkg in dynamicCommsLower
    }

    fun isEmergencyAndCommsAllowlisted(context: Context, rawPkg: String?): Boolean {
        return isEmergencyAndCommsAllowlistedPure(rawPkg, getDialerPackages(context) + getEmergencyDialerPackages(context))
    }

    /**
     * Stage 4 Total Focus Mode strict exemption check:
     * Keeps ONLY minimal non-crash / emergency & comms plumbing exempt:
     *   1. Active/resolved Home launcher
     *   2. `com.android.systemui` and `android`
     *   3. Active emergency, Phone, Contacts, & Telecom allowlist
     *   4. `com.blocker` itself
     */
    fun isStage4FocusExemptPackagePure(
        rawPkg: String?,
        ownPackage: String = "com.blocker",
        dynamicLaunchersLower: Set<String> = emptySet(),
        dynamicEmergencyLower: Set<String> = emptySet(),
        isVoiceCallInProgress: Boolean = false
    ): Boolean {
        if (rawPkg.isNullOrBlank()) return true
        val pkg = rawPkg.trim().lowercase(Locale.ROOT)
        val ownLower = ownPackage.trim().lowercase(Locale.ROOT).ifEmpty { "com.blocker" }
        if (pkg == ownLower) return true
        if (pkg == "com.android.systemui" || pkg == "android") return true
        if (isLauncherPackagePure(pkg, dynamicLaunchersLower)) return true
        if (isEmergencyAndCommsAllowlistedPure(pkg, dynamicEmergencyLower)) return true
        if (isEmergencyOrActiveCallPackagePure(pkg, dynamicEmergencyLower, isVoiceCallInProgress)) return true
        return false
    }

    fun isStage4FocusExemptPackage(context: Context, rawPkg: String?): Boolean {
        if (rawPkg.isNullOrBlank()) return true
        val pkg = rawPkg.trim().lowercase(Locale.ROOT)
        val ownLower = context.packageName.trim().lowercase(Locale.ROOT)
        if (pkg == ownLower) return true
        if (pkg == "com.android.systemui" || pkg == "android") return true
        if (isLauncherPackage(context, pkg)) return true
        if (isEmergencyAndCommsAllowlisted(context, pkg)) return true
        if (isEmergencyOrActiveCallPackage(context, pkg)) return true
        return false
    }
}
