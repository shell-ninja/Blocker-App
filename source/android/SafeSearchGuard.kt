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

enum class InPageSafeSearchAction {
    NONE,
    BLOCK_PICKER_OR_SETTINGS,
    ENFORCE_STRICT_SEARCH_URL
}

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
        GOOGLE, BING, DUCKDUCKGO, YAHOO, BRAVE, YANDEX, ECOSIA, QWANT, STARTPAGE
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
            SearchEngine.QWANT -> pathLower.contains("/settings")
            SearchEngine.STARTPAGE -> pathLower.contains("/do/settings") || pathLower.contains("/settings")
        }
    }

    private fun identifyEngine(host: String): SearchEngine? = when {
        host == "bing.com" || host.endsWith(".bing.com") -> SearchEngine.BING
        host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") -> SearchEngine.DUCKDUCKGO
        host == "search.yahoo.com" || host.endsWith(".search.yahoo.com") -> SearchEngine.YAHOO
        host == "search.brave.com" -> SearchEngine.BRAVE
        host == "ecosia.org" || host.endsWith(".ecosia.org") -> SearchEngine.ECOSIA
        host == "qwant.com" || host.endsWith(".qwant.com") -> SearchEngine.QWANT
        host == "startpage.com" || host.endsWith(".startpage.com") -> SearchEngine.STARTPAGE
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
            SearchEngine.QWANT -> "s" to "2"
            SearchEngine.STARTPAGE -> return null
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
                    parsed.engine == SearchEngine.QWANT && k == "s" && (v == "0" || v == "1" || v == "off" || v == "moderate") -> "s=$v"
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
     * in-page SafeSearch Filter/Blur/Off or Strict/Moderate/Off pickers, or "SafeSearch is off" banners)
     * across Vivaldi, Brave, Opera, Firefox, Chrome, Edge, Samsung, and DDG — even when the browser
     * URL bar does not expose `/safesearch`.
     */
    fun evaluateInPageSafeSearchAction(
        ev: AccessibilityEvent?,
        root: AccessibilityNodeInfo?,
        currentUrl: String
    ): InPageSafeSearchAction {
        val parsed = if (currentUrl.isNotBlank()) parseSearchEngineUrl(currentUrl) else null
        if (parsed?.isSettingsPage() == true) {
            return InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS
        }

        val isInteractive = ev?.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            ev?.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED
        var clickedLabel = ""
        var clickedViewId = ""
        if (isInteractive && ev != null) {
            val evText = ((ev.text.joinToString(" ")) + " " + (ev.contentDescription ?: "")).trim()
            val src = ev.source
            clickedViewId = src?.safeViewId()?.lowercase().orEmpty()
            clickedLabel = if (evText.isNotEmpty()) {
                evText
            } else if (src != null) {
                buildString {
                    src.safeText()?.let { append(it).append(' ') }
                    src.safeDesc()?.let { append(it).append(' ') }
                    val cc = src.safeChildCount()
                    for (i in 0 until minOf(cc, 6)) {
                        val c = src.safeGetChild(i) ?: continue
                        try {
                            c.safeText()?.let { append(it).append(' ') }
                            c.safeDesc()?.let { append(it).append(' ') }
                        } finally {
                            c.safeRecycle()
                        }
                    }
                }.trim()
            } else ""
            src?.safeRecycle()
        }

        val shortLabels = ArrayList<String>(64)
        var hasLongArticleBody = false
        if (root != null) {
            val queue = ArrayDeque<AccessibilityNodeInfo>(160)
            val visited = HashSet<Int>(160)
            queue.add(root)
            visited.add(System.identityHashCode(root))
            var count = 0
            try {
                while (queue.isNotEmpty() && count < 160) {
                    val n = queue.removeFirst()
                    count++
                    val txt = n.safeText()?.toString()?.trim().orEmpty()
                    val desc = n.safeDesc()?.toString()?.trim().orEmpty()
                    if ((txt.length > 150 && ('.' in txt || ", " in txt)) ||
                        (desc.length > 150 && ('.' in desc || ", " in desc))) {
                        hasLongArticleBody = true
                    }
                    if (txt.isNotEmpty() && txt.length <= 85) shortLabels.add(txt)
                    if (desc.isNotEmpty() && desc != txt && desc.length <= 85) shortLabels.add(desc)
                    val childCount = n.safeChildCount()
                    for (i in 0 until childCount) {
                        if (count + queue.size >= 160) break
                        val c = n.safeGetChild(i) ?: continue
                        if (visited.add(System.identityHashCode(c))) queue.add(c) else c.safeRecycle()
                    }
                    if (n !== root) n.safeRecycle()
                }
            } finally {
                while (queue.isNotEmpty()) {
                    val rem = queue.removeFirst()
                    if (rem !== root) rem.safeRecycle()
                }
            }
        }

        return evaluateInPageSafeSearchLabels(
            currentUrl = currentUrl,
            isInteractiveEvent = isInteractive,
            clickedLabel = clickedLabel,
            clickedViewId = clickedViewId,
            visibleLabels = shortLabels,
            hasLongArticleBody = hasLongArticleBody
        )
    }

    /**
     * Pure-JVM testable SafeSearch UI & picker evaluator with strict article false-positive protection.
     */
    fun evaluateInPageSafeSearchLabels(
        currentUrl: String,
        isInteractiveEvent: Boolean = false,
        clickedLabel: String = "",
        clickedViewId: String = "",
        visibleLabels: List<String> = emptyList(),
        hasLongArticleBody: Boolean = false
    ): InPageSafeSearchAction {
        val parsed = if (currentUrl.isNotBlank()) parseSearchEngineUrl(currentUrl) else null
        if (parsed?.isSettingsPage() == true) {
            return InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS
        }

        val urlTrimmed = currentUrl.trim()
        val hasHttpUrl = urlTrimmed.startsWith("http://", true) ||
            urlTrimmed.startsWith("https://", true) ||
            ('.' in urlTrimmed && !urlTrimmed.contains(' '))
        val isLikelyNonSearchWebArticle = hasHttpUrl && parsed == null && hasLongArticleBody

        var sawSafeSearchHeader = false
        var sawFilterOption = false
        var sawStrictOption = false
        var sawBlurOption = false
        var sawModerateOption = false
        var sawOffOption = false
        var sawExplicitOffBanner = false

        for (raw in visibleLabels) {
            val l = raw.trim().lowercase()
            if (l.isEmpty() || l.length > 85) continue
            val wordCount = l.split(' ').count { it.isNotEmpty() }

            if ((l.contains("safesearch") || l.contains("safe search")) && wordCount <= 7) {
                sawSafeSearchHeader = true
            }
            if (l == "safesearch is off" || l == "safe search is off" ||
                l == "safesearch: off" || l == "safe search: off" ||
                l == "safesearch off" || l == "safe search off" ||
                l == "safesearch: blur" || l == "safe search: blur" ||
                l == "safesearch: moderate" || l == "safe search: moderate" ||
                l == "safesearch blur" || l == "safe search blur" ||
                l.startsWith("safesearch is off ") || l.startsWith("safe search is off ")
            ) {
                sawExplicitOffBanner = true
            }
            if (l == "filter" || l == "explicit results filter" || l.startsWith("filter explicit")) {
                sawFilterOption = true
            }
            if (l == "strict" || l.startsWith("strict:") || l == "strict filtering") {
                sawStrictOption = true
            }
            if (l == "blur" || l.startsWith("blur explicit")) {
                sawBlurOption = true
            }
            if (l == "moderate" || l.startsWith("moderate:")) {
                sawModerateOption = true
            }
            if (l == "off" || l == "turn off" || l == "safesearch off" || l == "safe search off") {
                sawOffOption = true
            }
        }

        if (isLikelyNonSearchWebArticle) {
            return InPageSafeSearchAction.NONE
        }

        if (isInteractiveEvent) {
            val cid = clickedViewId.lowercase()
            val cl = clickedLabel.trim().lowercase()
            if ("safesearch" in cid || "safe_search" in cid) {
                return InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS
            }
            if (cl.isNotEmpty() && cl.length <= 70) {
                if (cl == "safesearch" || cl == "safe search" ||
                    cl.startsWith("safesearch:") || cl.startsWith("safe search:") ||
                    cl.startsWith("safesearch ") && (cl.contains("filter") || cl.contains("off") || cl.contains("blur") || cl.contains("moderate")) ||
                    cl.startsWith("safe search ") && (cl.contains("filter") || cl.contains("off") || cl.contains("blur") || cl.contains("moderate")) ||
                    cl == "manage safesearch" || cl == "change safesearch" ||
                    cl == "turn off safesearch" || cl == "turn off safe search" ||
                    cl == "blur explicit images" || cl == "filter explicit results"
                ) {
                    return InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS
                }
                if ((sawSafeSearchHeader && (sawFilterOption || sawStrictOption || parsed != null)) &&
                    isUnsafeSafeSearchOptionLabel(cl)
                ) {
                    return InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS
                }
            }
        }

        val pickerOpen = sawSafeSearchHeader && (
            (sawFilterOption && (sawBlurOption || sawOffOption)) ||
                (sawStrictOption && (sawModerateOption || sawOffOption)) ||
                (sawBlurOption && sawOffOption) ||
                (sawModerateOption && sawOffOption)
            )
        if (pickerOpen) {
            return InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS
        }

        if (sawExplicitOffBanner) {
            return InPageSafeSearchAction.ENFORCE_STRICT_SEARCH_URL
        }

        return InPageSafeSearchAction.NONE
    }

    fun isSafeSearchDisableAttempt(
        ev: AccessibilityEvent?,
        root: AccessibilityNodeInfo?,
        currentUrl: String
    ): Boolean = evaluateInPageSafeSearchAction(ev, root, currentUrl) != InPageSafeSearchAction.NONE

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
