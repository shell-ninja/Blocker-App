package com.blocker.data

import android.content.Context
import android.content.pm.ApplicationInfo
import com.blocker.BlockerStore
import com.blocker.BrowserRegistry
import com.blocker.MessagingAppExclusions
import com.blocker.SystemExemptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.InputStream
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class DecryptedAdultAppState(
    val exactPackageSet: Set<String> = emptySet(),
    val singleWordTokens: Set<String> = emptySet(),
    val compactTokens: Set<String> = emptySet(),
    val phraseTokens: List<String> = emptyList(),
    val substringTokens: List<String> = emptyList(),
    val isLoaded: Boolean = false
)

/**
 * In-memory engine for AES-256-GCM encrypted adult app package IDs & clone/label tokens (`bl_p.enc`).
 * Loaded once asynchronously with O(1) exact lookups and ConcurrentHashMap-cached clone/label scans.
 * Contains zero plaintext adult app names or package IDs in Kotlin source.
 */
object AdultAppBlockEngine {

    private const val ASSET_ADULT_PACKAGES = "bl_p.enc"
    private val CAMEL_BOUNDARY_REGEX = Regex("([a-z0-9])([A-Z])")
    private val NON_WORD_REGEX = Regex("[^a-z0-9+]+")
    private val NON_COMPACT_REGEX = Regex("[^a-z0-9+]")
    private val PKG_SPLIT_DELIMS = charArrayOf('.', '_', '-')
    private val SPACE_SPLIT_DELIMS = charArrayOf(' ')

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initStarted = AtomicBoolean(false)
    private val loadLock = Any()

    // ConcurrentHashMap decision cache keyed by lowercase package name; invalidated on package broadcasts.
    private val decisionCache = ConcurrentHashMap<String, Boolean>()

    @Volatile
    var current: DecryptedAdultAppState = DecryptedAdultAppState()
        private set

    fun initAsync(context: Context) {
        if (current.isLoaded) return
        val appCtx = context.applicationContext
        if (initStarted.compareAndSet(false, true)) {
            scope.launch {
                loadInternal(appCtx)
            }
        }
    }

    fun ensureLoadedBlocking(context: Context): DecryptedAdultAppState {
        val snap = current
        if (snap.isLoaded) return snap
        return loadInternal(context.applicationContext)
    }

    /**
     * Parses decrypted `PKG:` and `LBL:` lines from an arbitrary [InputStream]
     * (used at runtime via assets and directly inside unit tests).
     */
    fun loadFromStream(stream: InputStream): DecryptedAdultAppState {
        val lines = EncryptedBlocklistLoader.decryptLinesFromStream(stream)
        val parsed = parseDecryptedLines(lines)
        current = parsed
        decisionCache.clear()
        return parsed
    }

    internal fun parseDecryptedLines(lines: List<String>): DecryptedAdultAppState {
        val pkgs = HashSet<String>(64)
        val singleWords = HashSet<String>(128)
        val compactSet = HashSet<String>(128)
        val phrases = ArrayList<String>(32)
        val substrings = ArrayList<String>(64)

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("PKG:", ignoreCase = true) -> {
                    val pkg = line.substring(4).trim().lowercase(Locale.ROOT)
                    if (pkg.isNotEmpty()) pkgs.add(pkg)
                }
                line.startsWith("LBL:", ignoreCase = true) -> {
                    val token = line.substring(4)
                        .trim()
                        .lowercase(Locale.ROOT)
                        .replace(NON_WORD_REGEX, " ")
                        .trim()
                    if (token.isEmpty()) continue
                    val compact = token.replace(NON_COMPACT_REGEX, "")
                    if (compact.isNotEmpty()) {
                        compactSet.add(compact)
                        if (compact.length >= 6) {
                            substrings.add(compact)
                        }
                    }
                    if (' ' in token) {
                        phrases.add(token)
                    } else {
                        singleWords.add(token)
                    }
                }
            }
        }

        return DecryptedAdultAppState(
            exactPackageSet = Collections.unmodifiableSet(pkgs),
            singleWordTokens = Collections.unmodifiableSet(singleWords),
            compactTokens = Collections.unmodifiableSet(compactSet),
            phraseTokens = Collections.unmodifiableList(phrases.distinct()),
            substringTokens = Collections.unmodifiableList(substrings.distinct()),
            isLoaded = true
        )
    }

    private fun loadInternal(appCtx: Context): DecryptedAdultAppState {
        synchronized(loadLock) {
            if (current.isLoaded) return current
            val loaded = runCatching {
                appCtx.assets.open(ASSET_ADULT_PACKAGES).use { stream ->
                    loadFromStream(stream)
                }
            }.onFailure { err ->
                android.util.Log.e("AdultAppBlockEngine", "Failed decrypting bl_p.enc", err)
                initStarted.set(false)
            }.getOrNull()
            return loaded ?: current
        }
    }

    fun invalidatePackage(pkg: String?) {
        val lower = pkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isEmpty()) {
            decisionCache.clear()
        } else {
            decisionCache.remove(lower)
        }
    }

    fun clearCache() {
        decisionCache.clear()
    }

    /**
     * Pure rule evaluator against already-loaded [DecryptedAdultAppState].
     * Checks O(1) exact package match first, then normalized app label words/phrases,
     * camelCase-split label words, compact token matches, package ID segments, and
     * length >= 6 distinctive adult clone substrings.
     */
    fun matchesRule(
        pkg: String,
        rawAppLabel: String?,
        state: DecryptedAdultAppState = current
    ): Boolean {
        if (!state.isLoaded) return false
        val pkgLower = pkg.trim().lowercase(Locale.ROOT)
        if (pkgLower.isEmpty()) return false

        // 1. O(1) exact package ID match
        if (pkgLower in state.exactPackageSet) return true

        // 2. Package-ID segment match (catches randomized wrappers like com.xyz.wankzvr.app)
        val pkgCompact = pkgLower.replace(NON_COMPACT_REGEX, "")
        val pkgSegments = pkgLower.split(*PKG_SPLIT_DELIMS)
        for (seg in pkgSegments) {
            val segClean = seg.trim()
            if (segClean.isEmpty()) continue
            if (segClean in state.singleWordTokens || segClean in state.compactTokens) {
                return true
            }
        }
        for (sub in state.substringTokens) {
            if (sub in pkgCompact) return true
        }

        val label = rawAppLabel?.trim().orEmpty()
        if (label.isEmpty()) return false

        val labelLower = label.lowercase(Locale.ROOT)
        val normalizedLabel = labelLower.replace(NON_WORD_REGEX, " ").trim()
        val compactLabel = labelLower.replace(NON_COMPACT_REGEX, "")

        if (compactLabel in state.compactTokens) return true

        // Word-level exact match on both standard normalization and camelCase-split normalization
        val words = normalizedLabel.split(*SPACE_SPLIT_DELIMS)
        for (w in words) {
            if (w.isNotEmpty() && w in state.singleWordTokens) return true
        }

        val camelExpanded = label.replace(CAMEL_BOUNDARY_REGEX, "$1 $2")
            .lowercase(Locale.ROOT)
            .replace(NON_WORD_REGEX, " ")
            .trim()
        val camelWords = camelExpanded.split(*SPACE_SPLIT_DELIMS)
        for (w in camelWords) {
            if (w.isNotEmpty() && w in state.singleWordTokens) return true
        }

        // Bounded whole-phrase match on padded normalized strings
        if (state.phraseTokens.isNotEmpty()) {
            val paddedNorm = " $normalizedLabel "
            val paddedCamel = " $camelExpanded "
            for (phrase in state.phraseTokens) {
                val target = " $phrase "
                if (target in paddedNorm || target in paddedCamel) {
                    return true
                }
            }
        }

        // Distinctive >= 6 char clone substring match (safe against short false positives)
        for (sub in state.substringTokens) {
            if (sub in compactLabel) return true
        }

        return false
    }

    /**
     * Checks whether a WebAPK / PWA label matches either `bl_p.enc` tokens or `bl_d.enc`/`bl_k.enc`.
     */
    fun matchesWebApkLabel(
        pkg: String,
        label: String?,
        customDomains: Set<String> = emptySet(),
        customKeywords: Set<String> = emptySet(),
        whitelist: Set<String> = emptySet(),
        state: DecryptedAdultAppState = current
    ): Boolean {
        if (matchesRule(pkg, label, state)) return true
        val l = label?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (l.isEmpty()) return false
        return EncryptedBlocklistLoader.checkInputOrText(
            rawInput = l,
            customDomains = customDomains,
            customKeywords = customKeywords,
            whitelist = whitelist
        ) != null
    }

    /**
     * Runtime cached foreground package / clone / WebAPK evaluation with strict safety exclusions.
     */
    fun isPackageBlocked(context: Context, pkg: String): Boolean {
        if (pkg.isBlank() || pkg == context.packageName) return false
        if (SystemExemptions.isNeverBlockPackage(context, pkg)) return false
        if (MessagingAppExclusions.isExcludedMessagingApp(context, pkg)) return false

        val lower = pkg.trim().lowercase(Locale.ROOT)
        val state = ensureLoadedBlocking(context)
        if (!state.isLoaded) return false

        val isWebApk = BrowserRegistry.isWebApkPackage(lower)
        if (!isWebApk && (BrowserRegistry.isDefaultApprovedPackage(lower) || BrowserRegistry.isDetectedBrowser(context, pkg))) {
            return false
        }

        if (!isWebApk) {
            decisionCache[lower]?.let { return it }
        }

        val pm = context.packageManager
        val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        val isSystemApp = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val label = appInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }

        val result = if (isWebApk) {
            EncryptedBlocklistLoader.ensureLoadedBlocking(context)
            val customDomains = BlockerStore.set(context, "sites")
            val customKeywords = BlockerStore.set(context, "keywords")
            val whitelist = BlockerStore.set(context, "whitelist")
            matchesWebApkLabel(lower, label, customDomains, customKeywords, whitelist, state)
        } else if (isSystemApp && lower !in state.exactPackageSet) {
            false
        } else {
            matchesRule(lower, label, state)
        }

        if (!isWebApk) {
            decisionCache[lower] = result
        }
        return result
    }

    /**
     * Enumerates installed user packages matching [bl_p.enc] so Device Owner mode can
     * natively suspend them via `dpm.setPackagesSuspended(...)` and unsuspend on unlock.
     */
    fun findMatchingInstalledPackages(context: Context): Set<String> {
        val state = ensureLoadedBlocking(context)
        if (!state.isLoaded) return emptySet()
        val pm = context.packageManager
        val apps = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
        val matched = LinkedHashSet<String>()
        for (ai in apps) {
            val pkg = ai.packageName ?: continue
            if (pkg == context.packageName) continue
            if (SystemExemptions.isNeverBlockPackage(context, pkg)) continue
            if (MessagingAppExclusions.isExcludedMessagingApp(context, pkg)) continue
            val lower = pkg.lowercase(Locale.ROOT)
            val isWebApk = BrowserRegistry.isWebApkPackage(lower)
            if (!isWebApk && (BrowserRegistry.isDefaultApprovedPackage(lower) || BrowserRegistry.isDetectedBrowser(context, pkg))) {
                continue
            }
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem && lower !in state.exactPackageSet) continue
            val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrNull()
            if (matchesRule(lower, label, state)) {
                matched.add(pkg)
            }
        }
        return matched
    }
}
