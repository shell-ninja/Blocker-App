package com.blocker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

data class InstalledBrowserEntry(
    val packageName: String,
    val label: String
)

/**
 * Discovers installed web browsers via a wildcard `.invalid` BROWSABLE HTTPS/HTTP probe
 * and maintains the default 27-browser family whitelist.
 */
object BrowserRegistry {

    /**
     * Exact pre-approved Android browser packages for the 27 approved browser families
     * (Safari is iOS-only). Comparison is case-insensitive.
     */
    val DEFAULT_APPROVED_BROWSER_PACKAGES: Set<String> = linkedSetOf(
        // Chrome
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        // Samsung Internet / Samsung Browser
        "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta",
        // Opera
        "com.opera.browser",
        "com.opera.browser.beta",
        "com.opera.gx",
        "com.opera.touch",
        // Opera Mini
        "com.opera.mini.native",
        "com.opera.mini.native.beta",
        // Firefox
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "org.mozilla.firefox_nightly",
        // Microsoft Edge
        "com.microsoft.emmx",
        "com.microsoft.emmx.beta",
        "com.microsoft.emmx.canary",
        // Brave
        "com.brave.browser",
        "com.brave.browser_beta",
        "com.brave.browser_nightly",
        // DuckDuckGo
        "com.duckduckgo.mobile.android",
        // Ecosia
        "com.ecosia.android",
        // Vivaldi
        "com.vivaldi.browser",
        "com.vivaldi.browser.snapshot",
        // Tor Browser
        "org.torproject.torbrowser",
        "org.torproject.torbrowser_alpha",
        // Kiwi Browser
        "com.kiwibrowser.browser",
        // Dolphin
        "mobi.mgeek.tunnybrowser",
        "com.dolphin.browser.zero",
        "com.dolphin.browser.express.web",
        // Spin Browser
        "com.nationaledtech.spinbrowser",
        // UC Browser
        "com.ucmobile.intl",
        "com.uc.browser.en",
        "com.uc.browser.hd",
        "com.uc.browser.mini",
        // Phoenix Browser
        "com.transsion.phoenix",
        // QQ Browser
        "com.tencent.mtt",
        // 360 Safe Browser
        "com.qihoo.browser",
        "com.qihoo.contents",
        // Mi Browser
        "com.mi.globalbrowser",
        "com.android.browser",
        // Huawei Browser
        "com.huawei.browser",
        // Baidu Browser
        "com.baidu.browser.apps",
        "com.baidu.searchbox",
        // Yandex Browser
        "com.yandex.browser",
        "com.yandex.browser.beta",
        "com.yandex.browser.lite",
        // Maxthon
        "com.mx.browser",
        "com.mx.browser.star",
        // Aloha Browser
        "com.aloha.browser",
        "com.alohamobile.browser",
        "com.alohamobile.browser.lite",
        // Via Browser
        "mark.via.gp",
        "mark.via"
    )

    private val EXCLUDED_SYSTEM_AND_WEBVIEW_PKGS = setOf(
        "android",
        "com.android.settings",
        "com.android.vending",
        "com.google.android.webview",
        "com.android.webview",
        "com.huawei.webview",
        "com.android.htmlviewer",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.android.intentresolver",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    private val cacheLock = Any()

    @Volatile
    private var cachedBrowsersLower: Set<String> = emptySet()

    @Volatile
    private var cachedEntries: List<InstalledBrowserEntry> = emptyList()

    @Volatile
    private var lastRefreshElapsedMs: Long = 0L

    fun invalidateCache() {
        lastRefreshElapsedMs = 0L
    }

    fun isDefaultApprovedPackage(pkg: String): Boolean =
        pkg.trim().lowercase() in DEFAULT_APPROVED_BROWSER_PACKAGES

    fun isWebApkPackage(pkg: String): Boolean {
        val lower = pkg.trim().lowercase()
        return lower.startsWith("org.chromium.webapk.") ||
            lower.startsWith("com.sec.android.app.sbrowser.webapk.") ||
            lower.startsWith("com.chrome.beta.webapk.") ||
            lower.startsWith("com.chrome.dev.webapk.") ||
            lower.startsWith("com.chrome.canary.webapk.") ||
            ".webapk." in lower
    }

    fun getInstalledBrowserPackagesLower(context: Context, forceRefresh: Boolean = false): Set<String> {
        ensureCache(context, forceRefresh)
        return cachedBrowsersLower
    }

    fun getInstalledBrowsers(context: Context, forceRefresh: Boolean = false): List<InstalledBrowserEntry> {
        ensureCache(context, forceRefresh)
        return cachedEntries
    }

    fun refresh(context: Context): List<InstalledBrowserEntry> =
        ensureCache(context, force = true)

    fun isDetectedBrowser(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val lower = pkg.trim().lowercase()
        if (lower in DEFAULT_APPROVED_BROWSER_PACKAGES) return true
        val installed = getInstalledBrowserPackagesLower(context)
        if (lower in installed) return true
        // Fast probe check for a brand-new package launched before broadcast refresh
        if (!SystemExemptions.isNeverBlockPackage(context, pkg) && !isExcludedPackage(context, pkg)) {
            val fresh = querySinglePackageIsBrowser(context, pkg)
            if (fresh) {
                refresh(context)
                return true
            }
        }
        return false
    }

    fun isDisallowedBrowser(context: Context, pkg: String): Boolean {
        if (pkg.isBlank() || pkg == context.packageName) return false
        if (!ProtectionStateCache.isProtectionActiveNow(context)) return false
        if (!BlockerStore.active(context)) return false
        if (!BlockerStore.enforceBrowserWhitelist(context)) return false
        if (SystemExemptions.isNeverBlockPackage(context, pkg)) return false
        if (isExcludedPackage(context, pkg)) return false

        val lower = pkg.trim().lowercase()
        val isBrowser = (lower in getInstalledBrowserPackagesLower(context)) ||
            (!isDefaultApprovedPackage(lower) && querySinglePackageIsBrowser(context, pkg).also {
                if (it) refresh(context)
            })
        if (!isBrowser) return false

        return !BlockerStore.isBrowserApproved(context, lower)
    }

    private fun isExcludedNonBrowserApp(rawPkg: String?): Boolean {
        val pkg = rawPkg?.trim()?.lowercase(java.util.Locale.ROOT) ?: return true
        return pkg == "com.mxtech.videoplayer.ad" ||
            pkg == "com.mxtech.videoplayer.pro" ||
            pkg == "com.mxtech.videoplayer.beta" ||
            pkg == "com.mxtech.videoplayer.tv" ||
            pkg.startsWith("com.mxtech.videoplayer")
    }

    private fun isExcludedPackage(context: Context, pkg: String): Boolean {
        if (isExcludedNonBrowserApp(pkg)) return true
        if (MessagingAppExclusions.isExcludedMessagingApp(context, pkg)) return true
        val lower = pkg.trim().lowercase()
        if (lower == context.packageName.lowercase()) return true
        if (lower in EXCLUDED_SYSTEM_AND_WEBVIEW_PKGS) return true
        if (TamperGuardPolicy.isSettingsPackage(pkg)) return true
        if ("intentresolver" in lower || "packageinstaller" in lower || "htmlviewer" in lower || "webview" in lower) {
            return true
        }
        return false
    }

    private fun querySinglePackageIsBrowser(context: Context, pkg: String): Boolean {
        val pm = context.packageManager
        val httpsProbe = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://blocker-browser-probe.invalid")
        ).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg)
        val httpProbe = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("http://blocker-browser-probe.invalid")
        ).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg)
        val categoryAppBrowser = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_APP_BROWSER)
            .setPackage(pkg)
        return queryResolveInfo(pm, httpsProbe).isNotEmpty() ||
            queryResolveInfo(pm, httpProbe).isNotEmpty() ||
            queryResolveInfo(pm, categoryAppBrowser).isNotEmpty()
    }

    private fun ensureCache(context: Context, force: Boolean): List<InstalledBrowserEntry> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && lastRefreshElapsedMs > 0L && (now - lastRefreshElapsedMs) < 30_000L && cachedEntries.isNotEmpty()) {
            return cachedEntries
        }
        synchronized(cacheLock) {
            val nowLocked = android.os.SystemClock.elapsedRealtime()
            if (!force && lastRefreshElapsedMs > 0L && (nowLocked - lastRefreshElapsedMs) < 30_000L && cachedEntries.isNotEmpty()) {
                return cachedEntries
            }

            val pm = context.packageManager
            val httpsProbe = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://blocker-browser-probe.invalid")
            ).addCategory(Intent.CATEGORY_BROWSABLE)
            val httpProbe = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("http://blocker-browser-probe.invalid")
            ).addCategory(Intent.CATEGORY_BROWSABLE)
            val categoryAppBrowser = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_APP_BROWSER)

            val byPkgLower = LinkedHashMap<String, String>()
            val combined = queryResolveInfo(pm, httpsProbe) +
                queryResolveInfo(pm, httpProbe) +
                queryResolveInfo(pm, categoryAppBrowser)
            for (ri in combined) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                if (pkg == context.packageName) continue
                if (SystemExemptions.isNeverBlockPackage(context, pkg)) continue
                if (isExcludedPackage(context, pkg)) continue

                val lower = pkg.lowercase()
                if (!byPkgLower.containsKey(lower)) {
                    val label = runCatching {
                        val appInfo = pm.getApplicationInfo(pkg, 0)
                        pm.getApplicationLabel(appInfo).toString()
                    }.getOrElse {
                        runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    }.ifBlank { pkg }
                    byPkgLower[lower] = label
                }
            }

            val sorted = byPkgLower.entries
                .map { (pkg, label) -> InstalledBrowserEntry(packageName = pkg, label = label) }
                .sortedWith(compareBy<InstalledBrowserEntry> { it.label.lowercase() }.thenBy { it.packageName })

            cachedBrowsersLower = byPkgLower.keys.toSet()
            cachedEntries = sorted
            lastRefreshElapsedMs = nowLocked
            return sorted
        }
    }

    private fun queryResolveInfo(pm: PackageManager, intent: Intent) =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())
}
