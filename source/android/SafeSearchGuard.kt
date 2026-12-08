package com.blocker

import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.net.URI
import java.net.URLDecoder
import java.util.ArrayDeque

data class SafeSearchViolation(
    val englishReason: String,
    val banglaReason: String,
    val triggerBadge: String
)

data class StrictSearchRewrite(
    val strictUrl: String,
    val engine: SafeSearchGuard.SearchEngine,
    val host: String,
    val querySignature: String,
    val wasExplicitlyRelaxed: Boolean
)

/**
 * Local Stage-0 SafeSearch & search query guard for major search engines.
 * Inspects SafeSearch-off URL parameters, search settings pages, and decoded search queries.
 */
object SafeSearchGuard {

    private val GOOGLE_HOST_REGEX = Regex("^(?:[a-z0-9-]+\\.)*google\\.[a-z.]{2,}$")
    private val YANDEX_HOST_REGEX = Regex("^(?:[a-z0-9-]+\\.)*yandex\\.[a-z.]{2,}$")
    private val SEARCH_QUERY_PARAM_KEYS = setOf(
        "q", "query", "p", "text", "k", "kw", "keyword", "keywords",
        "search", "search_query", "oq", "as_q", "as_epq", "wd", "term"
    )

    /**
     * Parses a raw address bar string into normalized (host, pathLower, queryPairs).
     * Returns null when the text does not look like a URL or belongs to a non-search host.
     */
    fun parseSearchEngineUrl(rawUrl: String): ParsedSearchUrl? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.contains(' ')) return null
        if (!trimmed.contains('.') && !trimmed.contains("://")) return null

        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val host = (uri.host ?: return null).lowercase().removePrefix("www.")
        val engine = identifyEngine(host) ?: return null

        val pathLower = (uri.rawPath ?: "").lowercase()
        val rawQuery = uri.rawQuery ?: ""
        val params = ArrayList<Pair<String, String>>()
        if (rawQuery.isNotEmpty()) {
            for (part in rawQuery.split('&')) {
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                val rawKey = if (eq >= 0) part.substring(0, eq) else part
                val rawVal = if (eq >= 0) part.substring(eq + 1) else ""
                val key = decodeComponent(rawKey).trim().lowercase()
                val value = decodeComponent(rawVal).trim()
                if (key.isNotEmpty()) {
                    params.add(key to value)
                }
            }
        }
        return ParsedSearchUrl(engine, host, pathLower, params)
    }

    enum class SearchEngine {
        GOOGLE, BING, DUCKDUCKGO, YAHOO, BRAVE, YANDEX, ECOSIA
    }

    data class ParsedSearchUrl(
        val engine: SearchEngine,
        val host: String,
        val pathLower: String,
        val params: List<Pair<String, String>>
    ) {
        fun isSettingsPage(): Boolean = when (engine) {
            SearchEngine.GOOGLE -> pathLower.contains("/safesearch") || pathLower.contains("/preferences")
            SearchEngine.BING -> pathLower.startsWith("/account") || pathLower.contains("/account/general")
            SearchEngine.DUCKDUCKGO -> pathLower.contains("/settings")
            SearchEngine.BRAVE -> pathLower.contains("/settings")
            SearchEngine.YAHOO -> pathLower.contains("/preferences")
            SearchEngine.YANDEX -> pathLower.contains("/tune") || pathLower.contains("/settings")
            SearchEngine.ECOSIA -> pathLower.contains("/settings")
        }
    }

    private fun identifyEngine(host: String): SearchEngine? = when {
        host == "bing.com" || host.endsWith(".bing.com") -> SearchEngine.BING
        host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") -> SearchEngine.DUCKDUCKGO
        host == "search.yahoo.com" || host.endsWith(".search.yahoo.com") -> SearchEngine.YAHOO
        host == "search.brave.com" -> SearchEngine.BRAVE
        host == "ecosia.org" || host.endsWith(".ecosia.org") -> SearchEngine.ECOSIA
        GOOGLE_HOST_REGEX.matches(host) -> SearchEngine.GOOGLE
        YANDEX_HOST_REGEX.matches(host) -> SearchEngine.YANDEX
        else -> null
    }

    /**
     * Enforces strict SafeSearch query parameters across Google, Bing, DuckDuckGo, Brave, Yahoo, Yandex, and Ecosia.
     * Returns null when the URL is already strict, is not an active search query, or points to a non-search domain.
     */
    fun enforceStrictSafeSearchUrl(rawUrl: String): String? =
        enforceStrictSafeSearchDetails(rawUrl)?.strictUrl

    fun enforceStrictSafeSearchDetails(rawUrl: String): StrictSearchRewrite? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.contains(' ')) return null
        if (!trimmed.contains('.') && !trimmed.contains("://")) return null

        val hasExplicitScheme = trimmed.contains("://")
        val withScheme = if (hasExplicitScheme) trimmed else "https://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val authority = uri.rawAuthority ?: return null
        val hostLower = (uri.host ?: return null).lowercase().removePrefix("www.")
        val engine = identifyEngine(hostLower) ?: return null
        val pathLower = (uri.rawPath ?: "").lowercase()
        val rawQuery = uri.rawQuery ?: ""
        if (rawQuery.isEmpty()) return null

        val parsedTemp = parseSearchEngineUrl(trimmed) ?: return null
        if (parsedTemp.isSettingsPage()) return null

        val rawParts = rawQuery.split('&').filter { it.isNotEmpty() }
        var activeQuerySig: String? = null
        for (part in rawParts) {
            val eq = part.indexOf('=')
            val rawKey = if (eq >= 0) part.substring(0, eq) else part
            val rawVal = if (eq >= 0) part.substring(eq + 1) else ""
            val key = decodeComponent(rawKey).trim().lowercase()
            val value = decodeComponent(rawVal).trim()
            if (key in SEARCH_QUERY_PARAM_KEYS && value.isNotEmpty()) {
                activeQuerySig = "$key=${value.lowercase()}"
                break
            }
        }
        if (activeQuerySig == null) return null

        val (strictKey, strictVal) = when (engine) {
            SearchEngine.GOOGLE -> "safe" to "active"
            SearchEngine.BING -> "adlt" to "strict"
            SearchEngine.DUCKDUCKGO -> "kp" to "1"
            SearchEngine.BRAVE -> "safesearch" to "strict"
            SearchEngine.YAHOO -> "vm" to "r"
            SearchEngine.YANDEX -> "family" to "yes"
            SearchEngine.ECOSIA -> "safesearch" to "2"
        }

        var hasStrictExact = false
        var wasExplicitlyRelaxed = false
        val rewrittenParts = ArrayList<String>(rawParts.size + 2)
        var replacedMainKey = false

        for (part in rawParts) {
            val eq = part.indexOf('=')
            val rawKey = if (eq >= 0) part.substring(0, eq) else part
            val rawVal = if (eq >= 0) part.substring(eq + 1) else ""
            val key = decodeComponent(rawKey).trim().lowercase()
            val valLower = decodeComponent(rawVal).trim().lowercase()

            if (key == strictKey) {
                if (valLower == strictVal) {
                    hasStrictExact = true
                    if (!replacedMainKey) {
                        rewrittenParts.add("$strictKey=$strictVal")
                        replacedMainKey = true
                    }
                } else {
                    wasExplicitlyRelaxed = true
                    if (!replacedMainKey) {
                        rewrittenParts.add("$strictKey=$strictVal")
                        replacedMainKey = true
                    }
                }
            } else if (engine == SearchEngine.YANDEX && key == "fyandex" && valLower != "1") {
                wasExplicitlyRelaxed = true
                rewrittenParts.add("fyandex=1")
            } else {
                rewrittenParts.add(part)
            }
        }

        if (hasStrictExact && !wasExplicitlyRelaxed) {
            return null
        }

        if (!replacedMainKey) {
            rewrittenParts.add("$strictKey=$strictVal")
        }

        val schemeOut = uri.scheme?.takeIf { it.equals("http", true) || it.equals("https", true) } ?: "https"
        val rawPath = uri.rawPath.orEmpty().ifEmpty { "/" }
        val frag = uri.rawFragment?.let { "#$it" }.orEmpty()
        val rebuiltUrl = "$schemeOut://$authority$rawPath?${rewrittenParts.joinToString("&")}$frag"

        return StrictSearchRewrite(
            strictUrl = rebuiltUrl,
            engine = engine,
            host = hostLower,
            querySignature = activeQuerySig,
            wasExplicitlyRelaxed = wasExplicitlyRelaxed
        )
    }

    fun isBlockedSettingsUrl(rawUrl: String): Boolean =
        parseSearchEngineUrl(rawUrl)?.isSettingsPage() == true

    /**
     * Checks Stage-0 search engine URL rules:
     * a) Explicit SafeSearch-Off parameters (safe=off, adlt=off, kp=-2, etc.)
     * c) Decoded search query (`q=`, `p=`, `text=`) against native binary engine & custom keywords.
     */
    fun inspectSearchUrl(
        rawUrl: String,
        nativeMatcher: (String) -> String?,
        customKeywordHit: (String) -> String?,
        whitelistShieldedCheck: (String, String) -> Boolean,
        includeUnsafeParamCheck: Boolean = true
    ): SafeSearchViolation? {
        val parsed = parseSearchEngineUrl(rawUrl) ?: return null

        // 3(a) Explicit SafeSearch-Off URL Parameters
        if (includeUnsafeParamCheck) {
            for ((k, rawVal) in parsed.params) {
                val v = rawVal.lowercase()
                val unsafeParam = when {
                    parsed.engine == SearchEngine.GOOGLE && k == "safe" && (v == "off" || v == "0" || v == "images") -> "safe=$v"
                    parsed.engine == SearchEngine.BING && k == "adlt" && (v == "off" || v == "demote") -> "adlt=$v"
                    parsed.engine == SearchEngine.DUCKDUCKGO && k == "kp" && (v == "-2" || v == "-1") -> "kp=$v"
                    parsed.engine == SearchEngine.YAHOO && k == "vm" && (v == "p" || v == "m") -> "vm=$v"
                    parsed.engine == SearchEngine.BRAVE && k == "safesearch" && (v == "off" || v == "moderate") -> "safesearch=$v"
                    parsed.engine == SearchEngine.YANDEX && k == "family" && (v == "0" || v == "no") -> "family=$v"
                    parsed.engine == SearchEngine.YANDEX && k == "fyandex" && v == "0" -> "fyandex=0"
                    parsed.engine == SearchEngine.ECOSIA && k == "safesearch" && (v == "0" || v == "1" || v == "off" || v == "moderate") -> "safesearch=$v"
                    else -> null
                }
                if (unsafeParam != null) {
                    return SafeSearchViolation(
                        englishReason = "Unsafe search filter ($unsafeParam)",
                        banglaReason = "আনসেফ সার্চ ফিল্টার ($unsafeParam)",
                        triggerBadge = unsafeParam
                    )
                }
            }
        }

        // 3(c) Search Query Parameter (q=, query=, p=, text=, etc.) Deep Inspection
        for ((k, rawVal) in parsed.params) {
            if (k !in SEARCH_QUERY_PARAM_KEYS) continue
            val queryNormalized = com.blocker.data.EncryptedBlocklistLoader
                .safeUrlDecode(rawVal, plusAsSpace = true)
                .trim()
                .lowercase()
            if (queryNormalized.isEmpty()) continue

            val nativeRule = nativeMatcher(queryNormalized)
            if (nativeRule != null && !whitelistShieldedCheck(queryNormalized, nativeRule)) {
                return SafeSearchViolation(
                    englishReason = "Blocked search keyword \"$nativeRule\"",
                    banglaReason = "নিষিদ্ধ সার্চ কীওয়ার্ড: \"$nativeRule\"",
                    triggerBadge = nativeRule
                )
            }

            val customRule = customKeywordHit(queryNormalized)
            if (customRule != null) {
                return SafeSearchViolation(
                    englishReason = "Blocked search keyword \"$customRule\"",
                    banglaReason = "নিষিদ্ধ সার্চ কীওয়ার্ড: \"$customRule\"",
                    triggerBadge = customRule
                )
            }
        }

        return null
    }

    /**
     * 3(b) Detects attempts to disable SafeSearch (settings URLs, selecting Off/Blur/Moderate,
     * or interacting with in-page SafeSearch chips/dropdowns) across search engines.
     */
    fun isSafeSearchDisableAttempt(
        ev: AccessibilityEvent?,
        root: AccessibilityNodeInfo?,
        currentUrl: String
    ): Boolean {
        val parsed = parseSearchEngineUrl(currentUrl) ?: return false
        val onSettingsPage = parsed.isSettingsPage()

        // 1. User directly tapped/selected a SafeSearch chip/dropdown or "Off"/"Blur"/"Moderate" option
        if (ev?.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED || ev?.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED) {
            val evCombined = ((ev.text.joinToString(" ")) + " " + (ev.contentDescription ?: "")).trim().lowercase()
            val src = ev.source
            val srcId = src?.safeViewId()?.lowercase().orEmpty()
            if (isSafeSearchInteractiveMatch(evCombined, srcId, onSettingsPage)) {
                src?.safeRecycle()
                return true
            }
            if (src != null) {
                try {
                    val srcTxt = ((src.safeText()?.toString().orEmpty()) + " " + (src.safeDesc()?.toString().orEmpty())).trim().lowercase()
                    if (isSafeSearchInteractiveMatch(srcTxt, srcId, onSettingsPage)) return true
                    val childCount = src.safeChildCount()
                    for (i in 0 until minOf(childCount, 8)) {
                        val c = src.safeGetChild(i) ?: continue
                        try {
                            val cid = c.safeViewId()?.lowercase().orEmpty()
                            val ct = ((c.safeText()?.toString().orEmpty()) + " " + (c.safeDesc()?.toString().orEmpty())).trim().lowercase()
                            if (isSafeSearchInteractiveMatch(ct, cid, onSettingsPage)) return true
                        } finally {
                            c.safeRecycle()
                        }
                    }
                } finally {
                    src.safeRecycle()
                }
            }
        }

        if (!onSettingsPage) {
            // Check if an in-page SafeSearch filter menu/dialog (Filter / Blur / Off or Strict / Moderate / Off) is open
            if (root != null) {
                var sawSafeSearchHeader = false
                var sawFilterOrStrict = false
                var sawOffOrBlurOrModerate = false
                val queue = ArrayDeque<AccessibilityNodeInfo>(64)
                val visited = HashSet<Int>(64)
                queue.add(root)
                visited.add(System.identityHashCode(root))
                var count = 0
                while (queue.isNotEmpty() && count < 64) {
                    val n = queue.removeFirst()
                    count++
                    val txt = ((n.safeText()?.toString().orEmpty()) + " " + (n.safeDesc()?.toString().orEmpty())).trim().lowercase()
                    if (txt.length in 2..48) {
                        if (txt.contains("safesearch") || txt.contains("safe search")) sawSafeSearchHeader = true
                        if (txt == "filter" || txt == "strict" || txt == "explicit results filter") sawFilterOrStrict = true
                        if (txt == "off" || txt == "blur" || txt == "moderate") sawOffOrBlurOrModerate = true
                    }
                    if (sawSafeSearchHeader && sawFilterOrStrict && sawOffOrBlurOrModerate) {
                        while (queue.isNotEmpty()) {
                            val rem = queue.removeFirst()
                            if (rem !== root) rem.safeRecycle()
                        }
                        if (n !== root) n.safeRecycle()
                        return true
                    }
                    val childCount = n.safeChildCount()
                    for (i in 0 until childCount) {
                        if (count + queue.size >= 64) break
                        val c = n.safeGetChild(i) ?: continue
                        if (visited.add(System.identityHashCode(c))) queue.add(c) else c.safeRecycle()
                    }
                    if (n !== root) n.safeRecycle()
                }
            }
            return false
        }

        // 2. On explicit settings pages, also block immediately if an "Off"/"Blur"/"Moderate" control is active
        if (root != null) {
            val queue = ArrayDeque<AccessibilityNodeInfo>(80)
            val visited = HashSet<Int>(80)
            queue.add(root)
            visited.add(System.identityHashCode(root))
            var visitedCount = 0
            while (queue.isNotEmpty() && visitedCount < 80) {
                val n = queue.removeFirst()
                visitedCount++
                val isSelectedOrChecked = n.safeIsChecked() || n.safeIsSelected()
                if (isSelectedOrChecked) {
                    val txt = ((n.safeText()?.toString().orEmpty()) + " " + (n.safeDesc()?.toString().orEmpty())).trim().lowercase()
                    if (txt == "off" || txt == "turn off" || txt == "safesearch off" || txt == "blur" || txt == "moderate") {
                        while (queue.isNotEmpty()) {
                            val rem = queue.removeFirst()
                            if (rem !== root) rem.safeRecycle()
                        }
                        if (n !== root) n.safeRecycle()
                        return true
                    }
                }
                val childCount = n.safeChildCount()
                for (i in 0 until childCount) {
                    if (visitedCount + queue.size >= 80) break
                    val c = n.safeGetChild(i) ?: continue
                    if (visited.add(System.identityHashCode(c))) {
                        queue.add(c)
                    } else {
                        c.safeRecycle()
                    }
                }
                if (n !== root) n.safeRecycle()
            }
        }

        return false
    }

    /**
     * Detects native browser SafeSearch / Secure DNS / Private DNS / DNS-over-HTTPS Settings UI
     * inside Chrome, Edge, Brave, Samsung Internet, Firefox, DuckDuckGo, and Opera without
     * false-positiving on normal web articles discussing DNS or SafeSearch.
     */
    fun isNativeBrowserSafeSearchOrDnsSettingsOpen(
        ev: AccessibilityEvent?,
        root: AccessibilityNodeInfo?,
        browserPkg: String
    ): Boolean {
        if (root == null) return false
        val pkgLower = browserPkg.lowercase()
        val isSupportedSettingsBrowser = pkgLower.contains("chrome") ||
            pkgLower.contains("emmx") ||
            pkgLower.contains("brave") ||
            pkgLower.contains("sbrowser") ||
            pkgLower.contains("firefox") ||
            pkgLower.contains("fenix") ||
            pkgLower.contains("duckduckgo") ||
            pkgLower.contains("opera") ||
            pkgLower.contains("vivaldi") ||
            pkgLower.contains("kiwi")
        if (!isSupportedSettingsBrowser) return false

        val clsLower = ev?.className?.toString()?.lowercase().orEmpty()
        var hasNativeSettingsStructure = clsLower.contains("settings") ||
            clsLower.contains("preference") ||
            clsLower.contains("doh") ||
            clsLower.contains("safesearch")

        var hasHttpWebPageUrl = false
        var hasLongWebArticleBody = false
        var sawWebView = false
        val shortLabels = ArrayList<String>(32)

        val queue = ArrayDeque<AccessibilityNodeInfo>(90)
        val visited = HashSet<Int>(90)
        queue.add(root)
        visited.add(System.identityHashCode(root))
        var visitedCount = 0

        try {
            while (queue.isNotEmpty() && visitedCount < 90) {
                val n = queue.removeFirst()
                visitedCount++
                val viewId = n.safeViewId()?.lowercase().orEmpty()
                val nodeCls = n.safeClassName()?.toString()?.lowercase().orEmpty()
                val txt = n.safeText()?.toString()?.trim().orEmpty()
                val desc = n.safeDesc()?.toString()?.trim().orEmpty()
                val combinedLower = (txt + " " + desc).trim().lowercase()

                val isUrlBarId = "url_bar" in viewId || "location_bar" in viewId || "omnibox" in viewId
                if (isUrlBarId && (combinedLower.startsWith("http://") || combinedLower.startsWith("https://") ||
                        (combinedLower.contains('.') && !combinedLower.contains("settings") && !combinedLower.startsWith("chrome://") &&
                            !combinedLower.startsWith("edge://") && !combinedLower.startsWith("brave://") && !combinedLower.startsWith("opera://")))) {
                    hasHttpWebPageUrl = true
                }

                if (nodeCls.contains("switch") || nodeCls.contains("checkbox") || nodeCls.contains("radiobutton") ||
                    "switch_widget" in viewId || "recycler_view" in viewId || viewId == "android:id/list") {
                    hasNativeSettingsStructure = true
                }

                if (nodeCls.contains("webview")) {
                    sawWebView = true
                }

                if (combinedLower.length > 150 && ('.' in combinedLower || ", " in combinedLower)) {
                    hasLongWebArticleBody = true
                }

                if (txt.isNotEmpty() && txt.length <= 75) {
                    shortLabels.add(txt.lowercase())
                }
                if (desc.isNotEmpty() && desc != txt && desc.length <= 75) {
                    shortLabels.add(desc.lowercase())
                }

                val childCount = n.safeChildCount()
                for (i in 0 until childCount) {
                    if (visitedCount + queue.size >= 90) break
                    val c = n.safeGetChild(i) ?: continue
                    if (visited.add(System.identityHashCode(c))) {
                        queue.add(c)
                    } else {
                        c.safeRecycle()
                    }
                }
                if (n !== root) n.safeRecycle()
            }
        } finally {
            while (queue.isNotEmpty()) {
                val rem = queue.removeFirst()
                if (rem !== root) rem.safeRecycle()
            }
        }

        return evaluateNativeBrowserSettingsScreen(
            hasHttpWebPageUrl = hasHttpWebPageUrl,
            hasWebViewArticle = hasLongWebArticleBody || (sawWebView && hasHttpWebPageUrl),
            hasNativeSettingsStructure = hasNativeSettingsStructure,
            candidateLabels = shortLabels
        )
    }

    fun evaluateNativeBrowserSettingsScreen(
        hasHttpWebPageUrl: Boolean,
        hasWebViewArticle: Boolean,
        hasNativeSettingsStructure: Boolean,
        candidateLabels: List<String>
    ): Boolean {
        if (hasHttpWebPageUrl || hasWebViewArticle || !hasNativeSettingsStructure) return false
        var sawDnsOrSafeSearchSetting = false
        var sawToggleOrProviderContext = false
        for (raw in candidateLabels) {
            val l = raw.trim().lowercase()
            if (l.isEmpty() || l.length > 75) continue
            if (l == "always use secure dns" ||
                l == "use secure dns" ||
                l.startsWith("use secure dns") ||
                l.startsWith("dns-over-https") ||
                l.startsWith("dns over https") ||
                l == "private dns" ||
                l == "safesearch" ||
                l == "safe search" ||
                l == "enable safesearch" ||
                l == "strict safesearch" ||
                l == "enforce safesearch" ||
                l == "safesearch filter"
            ) {
                sawDnsOrSafeSearchSetting = true
            }
            if (l.contains("choose another provider") ||
                l.contains("current service provider") ||
                l == "off" ||
                l == "automatic" ||
                l == "custom" ||
                l == "on" ||
                l == "strict" ||
                l == "moderate" ||
                l.contains("look up site") ||
                l.contains("filter explicit") ||
                l.contains("dns") ||
                l.contains("safesearch")
            ) {
                sawToggleOrProviderContext = true
            }
        }
        return sawDnsOrSafeSearchSetting && sawToggleOrProviderContext
    }

    private fun isSafeSearchInteractiveMatch(label: String, viewId: String, onSettingsPage: Boolean): Boolean {
        if ("safesearch" in viewId || "safe_search" in viewId) return true
        if (label.isEmpty() || label.length > 60) return false
        if (label == "safesearch" || label == "safe search" ||
            label.contains("safesearch:") || label.contains("safe search:") ||
            label.contains("safesearch off") || label.contains("safe search off") ||
            label.contains("safesearch blur") || label.contains("blur explicit")) {
            return true
        }
        return onSettingsPage && isUnsafeSafeSearchOptionLabel(label)
    }

    private fun isUnsafeSafeSearchOptionLabel(t: String): Boolean {
        if (t.isEmpty() || t.length > 80) return false
        return t == "off" ||
            t == "turn off" ||
            t == "blur" ||
            t == "moderate" ||
            t.startsWith("off ") ||
            t.startsWith("blur explicit") ||
            t.contains("safesearch off") ||
            (t.contains("blur") && (t.contains("explicit") || t.contains("images") || t.contains("videos")))
    }

    private fun decodeComponent(raw: String): String {
        return com.blocker.data.EncryptedBlocklistLoader.safeUrlDecode(raw, plusAsSpace = true)
    }
}
