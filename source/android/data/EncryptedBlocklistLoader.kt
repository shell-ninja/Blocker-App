package com.blocker.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class DecryptedBlocklistState(
    val domainSet: Set<String> = emptySet(),
    val keywordSet: Set<String> = emptySet(),
    val singleKeywordSet: Set<String> = emptySet(),
    val phraseKeywordList: List<String> = emptyList(),
    val cjkKeywordList: List<String> = emptyList(),
    val isLoaded: Boolean = false
)

/**
 * Loads AES-256-GCM encrypted domain (`bl_d.enc`) and keyword (`bl_k.enc`) assets once
 * asynchronously on Dispatchers.IO into immutable in-memory HashSets for O(1) matching.
 * Never persists or logs decrypted rules.
 */
object EncryptedBlocklistLoader {

    private const val ASSET_DOMAINS = "bl_d.enc"
    private const val ASSET_KEYWORDS = "bl_k.enc"
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_BITS = 128

    // Split XOR-masked 8-byte key shards reconstructed transiently at runtime.
    private val SHARD_A = intArrayOf(0x6B, 0xC4, 0x2F, 0x91, 0xE7, 0x38, 0x5A, 0x1D)
    private val MASK_A = intArrayOf(0x39, 0x71, 0x8A, 0x2C, 0x55, 0x62, 0xE1, 0x4F)

    private val SHARD_B = intArrayOf(0xA3, 0x19, 0x7E, 0x52, 0xC8, 0x06, 0x94, 0xDF)
    private val MASK_B = intArrayOf(0x14, 0x8B, 0x33, 0xE0, 0x49, 0x7D, 0x22, 0x6A)

    private val SHARD_C = intArrayOf(0x4D, 0x82, 0xE1, 0x3B, 0x70, 0xF5, 0x18, 0x66)
    private val MASK_C = intArrayOf(0x9A, 0x54, 0x1C, 0x87, 0xD3, 0x29, 0x6E, 0xB1)

    private val SHARD_D = intArrayOf(0x92, 0x0E, 0x57, 0xB4, 0x3D, 0x89, 0xC1, 0x73)
    private val MASK_D = intArrayOf(0x27, 0x68, 0xDF, 0x15, 0xA4, 0x31, 0x59, 0xCE)

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val SEARCH_PARAM_KEYS = setOf(
        "q", "query", "p", "text", "k", "kw", "keyword", "keywords",
        "search", "search_query", "oq", "as_q", "as_epq", "wd", "word", "term", "terms", "find"
    )
    private val TOKEN_STRIP_EDGE_CHARS = charArrayOf(
        '(', ')', '[', ']', '{', '}', '"', '\'', ',', ';', '<', '>'
    )
    // Short tokens that frequently occur inside harmless English dictionary words (handled via whole-word match instead of substring):
    private val SUBSTRING_AMBIGUOUS_TOKENS = setOf(
        "cam", "anal", "cock", "ass", "cum", "jav", "tit", "escort", "facial", "bong"
    )
    private val SAFE_SHORT_SUBSTRING_TOKENS = setOf(
        "xxx", "milf", "bbw", "nsfw", "fap", "sex"
    )
    private val SAFE_SEX_SUBSTRING_WHITELIST = listOf(
        "essex", "sussex", "wessex", "middlesex", "unisex", "asexual",
        "bisexual", "sexual", "sexism", "sexist", "sexton", "sextant",
        "sextet", "sextuple", "intersex", "transex", "transsex", "homosex", "heterosex"
    )

    val SAFE_COMPOUND_WHITELIST: Set<String> = setOf(
        "unixporn", "linuxporn", "cableporn", "serverporn", "earthporn",
        "foodporn", "spaceporn", "designporn", "mapporn", "cityporn",
        "architectureporn", "engineeringporn", "machineporn", "powerwashingporn",
        "roomporn", "historyporn", "artporn", "carporn", "bookporn",
        "skyporn", "waterporn", "natureporn", "penmanshipporn",
        "shittyfoodporn", "abandonedporn", "itookapicture"
    )

    /**
     * Normalizes a temporary copy of [rawInput] to lowercase and replaces whole-word occurrences of
     * [SAFE_COMPOUND_WHITELIST] plus any user-added [userWhitelist] terms with a space, without
     * early-returning `false` so bypass attempts like `"unixporn porn"` are still caught.
     */
    fun sanitizeSafeCompounds(rawInput: String, userWhitelist: Set<String> = emptySet()): String {
        if (rawInput.isEmpty()) return rawInput
        var sanitized = rawInput.lowercase(Locale.ROOT)
        val merged = LinkedHashSet<String>(SAFE_COMPOUND_WHITELIST.size + userWhitelist.size)
        merged.addAll(SAFE_COMPOUND_WHITELIST)
        for (w in userWhitelist) {
            val clean = w.trim().lowercase(Locale.ROOT)
            if (clean.isNotEmpty()) merged.add(clean)
        }
        val sorted = merged.sortedByDescending { it.length }
        for (safeWord in sorted) {
            if (safeWord !in sanitized) continue
            val regex = Regex("(?<![a-z0-9])${Regex.escape(safeWord)}(?![a-z0-9])")
            sanitized = regex.replace(sanitized, " ")
        }
        return sanitized
    }
    private val RETIRED_KEYWORDS = setOf(
        "usb debugging",
        "wireless debugging",
        "wireless adb",
        "usb debug",
        "wireless debug",
        "oem unlocking",
        "oem unlock",
        "bare"
    )

    private val EXCLUDED_DEBUGGING_PHRASES = listOf(
        "usb debugging",
        "wireless debugging",
        "wireless adb",
        "usb debug",
        "wireless debug"
    )

    fun isExcludedKeyword(keyword: String): Boolean {
        val norm = keyword.trim().lowercase(Locale.ROOT)
        if (norm in RETIRED_KEYWORDS) return true
        val spaceNorm = norm.replace('-', ' ').replace('_', ' ').replace('+', ' ')
            .replace(Regex("\\s+"), " ").trim()
        return spaceNorm in RETIRED_KEYWORDS
    }

    fun buildExcludedDebuggingRanges(textLower: String): List<IntRange> {
        if (textLower.isEmpty()) return emptyList()
        val ranges = ArrayList<IntRange>()
        for (phrase in EXCLUDED_DEBUGGING_PHRASES) {
            var idx = 0
            while (true) {
                val found = textLower.indexOf(phrase, idx)
                if (found < 0) break
                val end = found + phrase.length
                val leftOk = found == 0 || !textLower[found - 1].isLetterOrDigit()
                val rightOk = end == textLower.length || !textLower[end].isLetterOrDigit()
                if (leftOk && rightOk) {
                    ranges.add(found until end)
                }
                idx = found + 1
            }
        }
        return ranges
    }

    fun isCoveredOnlyByExcludedDebuggingPhrases(fullTextLower: String, matchedRule: String): Boolean {
        val ruleNorm = matchedRule.trim().lowercase(Locale.ROOT)
        if (ruleNorm.isEmpty()) return false
        if (isExcludedKeyword(ruleNorm)) return true
        val decodedLower = safeUrlDecode(fullTextLower, plusAsSpace = true).lowercase(Locale.ROOT)
            .replace('-', ' ').replace('_', ' ')
        val ranges = buildExcludedDebuggingRanges(decodedLower)
        if (ranges.isEmpty()) return false
        var idx = 0
        var sawAny = false
        while (true) {
            val found = decodedLower.indexOf(ruleNorm, idx)
            if (found < 0) break
            val end = found + ruleNorm.length
            val leftOk = found == 0 || !decodedLower[found - 1].isLetterOrDigit()
            val rightOk = end == decodedLower.length || !decodedLower[end].isLetterOrDigit()
            if (leftOk && rightOk) {
                sawAny = true
                if (ranges.none { it.first <= found && end <= it.last + 1 }) {
                    return false
                }
            }
            idx = found + 1
        }
        return sawAny
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initStarted = AtomicBoolean(false)
    private val loadLock = Any()

    @Volatile
    var current: DecryptedBlocklistState = DecryptedBlocklistState()
        private set

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _countsFlow = MutableStateFlow(0 to 0)
    val countsFlow: StateFlow<Pair<Int, Int>> = _countsFlow.asStateFlow()

    fun initAsync(context: Context) {
        if (current.isLoaded) return
        val appCtx = context.applicationContext
        if (initStarted.compareAndSet(false, true)) {
            scope.launch {
                loadInternal(appCtx)
            }
        }
    }

    fun ensureLoadedBlocking(context: Context): DecryptedBlocklistState {
        val snap = current
        if (snap.isLoaded) return snap
        return loadInternal(context.applicationContext)
    }

    private fun loadInternal(appCtx: Context): DecryptedBlocklistState {
        synchronized(loadLock) {
            if (current.isLoaded) return current
            val loaded = runCatching {
                val rawDomains = decryptAssetLines(appCtx, ASSET_DOMAINS)
                val rawKeywords = decryptAssetLines(appCtx, ASSET_KEYWORDS)

                val domSet = HashSet<String>((rawDomains.size / 0.75f).toInt() + 16)
                for (line in rawDomains) {
                    val norm = line.trim().lowercase(Locale.ROOT).removePrefix("www.")
                    if (norm.isNotEmpty() && '.' in norm) {
                        domSet.add(norm)
                    }
                }

                val kwSet = HashSet<String>(rawKeywords.size * 2 + 16)
                val singleSet = HashSet<String>(rawKeywords.size * 2 + 16)
                val cjkList = ArrayList<String>()
                val phraseList = ArrayList<String>()

                for (line in rawKeywords) {
                    val kw = line.trim().lowercase(Locale.ROOT)
                    if (kw.isEmpty() || kw in RETIRED_KEYWORDS) continue
                    kwSet.add(kw)
                    when {
                        hasCjkOrKana(kw) -> cjkList.add(kw)
                        kw.any { !it.isLetterOrDigit() } -> phraseList.add(kw)
                        else -> singleSet.add(kw)
                    }
                }

                DecryptedBlocklistState(
                    domainSet = Collections.unmodifiableSet(domSet),
                    keywordSet = Collections.unmodifiableSet(kwSet),
                    singleKeywordSet = Collections.unmodifiableSet(singleSet),
                    phraseKeywordList = Collections.unmodifiableList(phraseList),
                    cjkKeywordList = Collections.unmodifiableList(cjkList),
                    isLoaded = true
                )
            }.onFailure { err ->
                android.util.Log.e("EncryptedBlocklistLoader", "Failed decrypting bl_d.enc/bl_k.enc", err)
                initStarted.set(false)
            }.getOrNull()

            if (loaded != null) {
                current = loaded
                _countsFlow.value = loaded.domainSet.size to loaded.keywordSet.size
                _isLoaded.value = true
                runCatching { RuleSnapshotHolder.syncFromStore(appCtx) }
                return loaded
            }
            return current
        }
    }

    private fun reconstructKeyBytes(): ByteArray {
        val out = ByteArray(32)
        val shards = arrayOf(SHARD_A, SHARD_B, SHARD_C, SHARD_D)
        val masks = arrayOf(MASK_A, MASK_B, MASK_C, MASK_D)
        var idx = 0
        for (s in 0 until 4) {
            val shard = shards[s]
            val mask = masks[s]
            for (i in 0 until 8) {
                val v = shard[i] xor mask[i] xor ((idx * 17 + 5) and 0xFF)
                out[idx] = (v and 0xFF).toByte()
                idx++
            }
        }
        return out
    }

    private fun decryptAssetLines(context: Context, assetName: String): List<String> =
        context.assets.open(assetName).use { decryptLinesFromStream(it) }

    fun decryptLinesFromStream(stream: java.io.InputStream): List<String> {
        val rawBytes = stream.readBytes()
        if (rawBytes.size <= GCM_IV_LEN + 16) return emptyList()

        val iv = rawBytes.copyOfRange(0, GCM_IV_LEN)
        val ciphertext = rawBytes.copyOfRange(GCM_IV_LEN, rawBytes.size)
        val keyBytes = reconstructKeyBytes()
        val gzipped = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } finally {
            keyBytes.fill(0)
        }

        val lines = ArrayList<String>()
        BufferedReader(InputStreamReader(GZIPInputStream(ByteArrayInputStream(gzipped)), Charsets.UTF_8)).use { br ->
            var line: String?
            while (br.readLine().also { line = it } != null) {
                val trimmed = line?.trim().orEmpty()
                if (trimmed.isNotEmpty()) lines.add(trimmed)
            }
        }
        return lines
    }

    fun safeUrlDecode(rawInput: String, plusAsSpace: Boolean = true): String {
        if (rawInput.isEmpty()) return rawInput
        var current = rawInput
        repeat(2) {
            if ('%' !in current && (!plusAsSpace || '+' !in current)) return current
            val decoded = decodePass(current, plusAsSpace)
            if (decoded == current) return current
            current = decoded
        }
        return current
    }

    private fun decodePass(s: String, plusAsSpace: Boolean): String {
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (plusAsSpace && ch == '+') {
                out.write(' '.code)
                i++
            } else if (ch == '%' && i + 2 < s.length) {
                val hi = Character.digit(s[i + 1], 16)
                val lo = Character.digit(s[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
                val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                out.write(bytes, 0, bytes.size)
                i++
            } else {
                if (ch.code < 0x80) {
                    out.write(ch.code)
                } else {
                    val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                    out.write(bytes, 0, bytes.size)
                }
                i++
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    fun normalizeHost(rawToken: String): String? {
        if (rawToken.isBlank()) return null
        val edgeTrimmed = rawToken.trim().trim { it in TOKEN_STRIP_EDGE_CHARS }
        if (edgeTrimmed.isEmpty()) return null
        val decoded = safeUrlDecode(edgeTrimmed, plusAsSpace = false)
        var s = decoded.trim().trim { it in TOKEN_STRIP_EDGE_CHARS }.lowercase(Locale.ROOT)
        val schemeIdx = s.indexOf("://")
        if (schemeIdx >= 0) {
            s = s.substring(schemeIdx + 3)
        }
        val atIdx = s.lastIndexOf('@')
        val slashBeforeAt = s.indexOfAny(charArrayOf('/', '?', '#'))
        if (atIdx >= 0 && (slashBeforeAt < 0 || atIdx < slashBeforeAt)) {
            s = s.substring(atIdx + 1)
        }
        val pathIdx = s.indexOfAny(charArrayOf('/', '?', '#'))
        if (pathIdx >= 0) {
            s = s.substring(0, pathIdx)
        }
        val colonIdx = s.indexOf(':')
        if (colonIdx >= 0) {
            s = s.substring(0, colonIdx)
        }
        s = s.trimEnd('.').removePrefix("www.")
        if (s.isEmpty() || s.any { it.isWhitespace() } || '.' !in s) return null
        if (!s.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }) return null
        return s
    }

    fun extractCandidateHosts(rawInput: String): List<String> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return emptyList()
        val out = ArrayList<String>(4)
        normalizeHost(trimmed)?.let { out.add(it) }
        if (trimmed.any { it.isWhitespace() }) {
            for (part in trimmed.split(WHITESPACE_REGEX)) {
                if ('.' !in part) continue
                normalizeHost(part)?.let { h ->
                    if (h !in out) out.add(h)
                }
            }
        }
        return out
    }

    /**
     * Extracts decoded search queries from URL query strings (?q=, ?query=, ?p=, search?, etc.)
     * with both `%20` and `+` decoded cleanly.
     */
    fun extractDecodedSearchQueries(rawUrl: String): List<String> {
        if (rawUrl.isBlank()) return emptyList()
        val out = ArrayList<String>(4)
        val qIdx = rawUrl.indexOf('?')
        val fragIdx = rawUrl.indexOf('#')
        val queryPart = when {
            qIdx >= 0 && fragIdx > qIdx -> rawUrl.substring(qIdx + 1, fragIdx)
            qIdx >= 0 -> rawUrl.substring(qIdx + 1)
            fragIdx >= 0 -> rawUrl.substring(fragIdx + 1)
            else -> ""
        }
        if (queryPart.isNotEmpty()) {
            val isExplicitSearchUrl = rawUrl.contains("search?", ignoreCase = true) ||
                rawUrl.contains("/search", ignoreCase = true)
            for (pair in queryPart.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val key = (if (eq >= 0) pair.substring(0, eq) else "").let { safeUrlDecode(it, plusAsSpace = false) }
                    .trim().lowercase(Locale.ROOT)
                val rawVal = if (eq >= 0) pair.substring(eq + 1) else pair
                if (rawVal.isEmpty()) continue
                if (key in SEARCH_PARAM_KEYS || (isExplicitSearchUrl && rawVal.length >= 2)) {
                    val decoded = safeUrlDecode(rawVal, plusAsSpace = true).trim()
                    if (decoded.isNotEmpty() && decoded !in out) {
                        out.add(decoded)
                    }
                }
            }
        }
        // Also support path-based search routes like .../search/my+query or .../search/porn%20video
        val searchPathIdx = rawUrl.indexOf("/search/", ignoreCase = true)
        if (searchPathIdx >= 0) {
            val tail = rawUrl.substring(searchPathIdx + 8).substringBefore('?').substringBefore('#')
            if (tail.isNotBlank()) {
                val decodedPath = safeUrlDecode(tail.replace('/', ' '), plusAsSpace = true).trim()
                if (decodedPath.isNotEmpty() && decodedPath !in out) {
                    out.add(decodedPath)
                }
            }
        }
        return out
    }

    /**
     * O(1) HashSet domain lookup checking exact host + stripped `www.`/`m.` + parent registrable domains.
     */
    fun findMatchingDomain(host: String, customDomains: Set<String> = emptySet()): String? {
        val builtin = current.domainSet
        if (builtin.isEmpty() && customDomains.isEmpty()) return null

        val clean = normalizeHost(host) ?: host.trim().lowercase(Locale.ROOT).trimEnd('.').removePrefix("www.")
        if (clean.isEmpty() || '.' !in clean) return null

        val normalizedCustom = if (customDomains.isEmpty()) {
            emptySet()
        } else {
            val out = HashSet<String>(customDomains.size + 4)
            for (cd in customDomains) {
                val nc = normalizeHost(cd) ?: cd.trim().lowercase(Locale.ROOT).trimEnd('.').removePrefix("www.")
                if (nc.isNotEmpty() && '.' in nc) out.add(nc)
            }
            out
        }

        fun walkSuffixes(startHost: String): String? {
            var d = startHost
            while (true) {
                if (d in builtin || d in normalizedCustom) return clean
                val dot = d.indexOf('.')
                if (dot < 0) break
                val next = d.substring(dot + 1)
                if ('.' !in next) break
                d = next
            }
            return null
        }

        walkSuffixes(clean)?.let { return it }
        if (clean.startsWith("m.") && clean.length > 2) {
            walkSuffixes(clean.substring(2))?.let { return it }
        }
        return null
    }

    fun findBlockedDomainInInput(rawInput: String, customDomains: Set<String> = emptySet()): String? {
        for (host in extractCandidateHosts(rawInput)) {
            findMatchingDomain(host, customDomains)?.let { return it }
        }
        return null
    }

    /**
     * O(1) keyword lookup across host slug segments / concatenated subdomains.
     */
    fun findBlockedKeywordInHost(
        host: String,
        customKeywords: Set<String> = emptySet(),
        whitelist: Set<String> = emptySet()
    ): String? {
        val rawLowerHost = host.trim().lowercase(Locale.ROOT)
        if (rawLowerHost.isEmpty()) return null
        val lowerHost = sanitizeSafeCompounds(rawLowerHost, whitelist)
        if (lowerHost.isBlank()) return null

        val state = current
        // 1. O(1) check on host segments split by dots, hyphens, underscores
        var i = 0
        while (i < lowerHost.length) {
            if (!lowerHost[i].isLetterOrDigit()) {
                i++
                continue
            }
            var j = i
            while (j < lowerHost.length && lowerHost[j].isLetterOrDigit()) j++
            val seg = lowerHost.substring(i, j)
            if ((seg in state.singleKeywordSet || seg in customKeywords) &&
                !isMatchShieldedByWhitelist(lowerHost, seg, whitelist)
            ) {
                return seg
            }
            i = j
        }

        // 2. Concatenated slug check (e.g., hyphen/underscore stripped hostname)
        val norm = lowerHost.replace("-", "").replace("_", "")
        if (!whitelist.any { it.isNotEmpty() && lowerHost.contains(it.lowercase(Locale.ROOT)) }) {
            for (kw in state.keywordSet) {
                if (kw.length >= 4 && kw in norm) return kw
            }
            for (kw in customKeywords) {
                if (kw.length >= 4 && kw in norm) return kw
            }
        }
        return null
    }

    fun findBlockedKeywordInText(
        textLower: String,
        customKeywords: Set<String> = emptySet(),
        whitelist: Set<String> = emptySet()
    ): String? {
        if (textLower.isEmpty()) return null
        val state = current
        if (state.keywordSet.isEmpty() && customKeywords.isEmpty()) return null

        val customSingles = HashSet<String>(customKeywords.size + 4)
        val customPhrases = ArrayList<String>()
        for (ck in customKeywords) {
            val clean = ck.trim().lowercase(Locale.ROOT)
            if (clean.isEmpty() || isExcludedKeyword(clean)) continue
            when {
                hasCjkOrKana(clean) -> if (clean in textLower) return clean
                clean.any { !it.isLetterOrDigit() } -> customPhrases.add(clean)
                else -> customSingles.add(clean)
            }
        }

        fun scanNormalized(candidateLower: String): String? {
            if (candidateLower.isEmpty()) return null
            val excludedDebugRanges = buildExcludedDebuggingRanges(candidateLower)
            val safeRanges = if (excludedDebugRanges.isEmpty()) {
                buildWhitelistRanges(candidateLower, whitelist)
            } else {
                buildWhitelistRanges(candidateLower, whitelist) + excludedDebugRanges
            }

            // 1. Token scan: exact single word, stem (-s/-es), and high-signal substring blocklist tokens
            var i = 0
            while (i < candidateLower.length) {
                if (!candidateLower[i].isLetterOrDigit()) {
                    i++
                    continue
                }
                var j = i
                while (j < candidateLower.length && candidateLower[j].isLetterOrDigit()) j++
                val token = candidateLower.substring(i, j)
                val stemS = if (token.length >= 5 && token.endsWith('s')) token.dropLast(1) else ""
                val stemEs = if (token.length >= 6 && token.endsWith("es")) token.dropLast(2) else ""
                var matchedTok: String? = when {
                    token in state.singleKeywordSet || token in customSingles -> token
                    stemS.isNotEmpty() && (stemS in state.singleKeywordSet || stemS in customSingles) -> stemS
                    stemEs.isNotEmpty() && (stemEs in state.singleKeywordSet || stemEs in customSingles) -> stemEs
                    else -> null
                }
                if (matchedTok == null && token.length >= 5) {
                    matchedTok = findSafeSubstringKeywordInToken(token, state.singleKeywordSet, customSingles)
                }
                if (matchedTok != null) {
                    if (safeRanges.none { it.first <= i && j <= it.last + 1 }) {
                        return matchedTok
                    }
                }
                i = j
            }

            // 2. CJK / Japanese non-space script keywords
            for (kw in state.cjkKeywordList) {
                if (kw in candidateLower && !isIndexRangeShielded(candidateLower, kw, safeRanges)) {
                    return kw
                }
            }

            // 3. Multi-word / punctuated phrases with word boundary enforcement
            for (kw in state.phraseKeywordList) {
                if (hasWholePhraseMatch(candidateLower, kw, safeRanges)) return kw
            }
            for (kw in customPhrases) {
                if (hasWholePhraseMatch(candidateLower, kw, safeRanges)) return kw
            }
            return null
        }

        val sanitizedInput = sanitizeSafeCompounds(textLower, whitelist)
        scanNormalized(sanitizedInput)?.let { return it }

        // If raw text contains URL escapes (%XX), +, -, or _, also check decoded & space-separated forms
        if ('%' in textLower || '+' in textLower || '-' in textLower || '_' in textLower) {
            val decoded = sanitizeSafeCompounds(safeUrlDecode(textLower, plusAsSpace = true).lowercase(Locale.ROOT), whitelist)
            if (decoded != sanitizedInput) {
                scanNormalized(decoded)?.let { return it }
            }
            val spaceNormalized = sanitizeSafeCompounds(decoded.replace('-', ' ').replace('_', ' '), whitelist)
            if (spaceNormalized != decoded && spaceNormalized != sanitizedInput) {
                scanNormalized(spaceNormalized)?.let { return it }
            }
        }
        return null
    }

    private fun findSafeSubstringKeywordInToken(
        token: String,
        builtinSingles: Set<String>,
        customSingles: Set<String>
    ): String? {
        for (kw in builtinSingles) {
            if (kw.length > token.length) continue
            val eligible = (kw.length >= 4 && kw !in SUBSTRING_AMBIGUOUS_TOKENS) || kw in SAFE_SHORT_SUBSTRING_TOKENS
            if (!eligible) continue
            if (kw !in token) continue
            if (kw == "sex" && SAFE_SEX_SUBSTRING_WHITELIST.any { it in token }) continue
            return kw
        }
        for (kw in customSingles) {
            if (kw.length > token.length) continue
            val eligible = (kw.length >= 4 && kw !in SUBSTRING_AMBIGUOUS_TOKENS) || kw in SAFE_SHORT_SUBSTRING_TOKENS
            if (!eligible) continue
            if (kw in token) return kw
        }
        return null
    }

    fun isMatchShieldedByWhitelist(fullTextLower: String, matchedRule: String, whitelist: Set<String>): Boolean {
        val ruleLower = matchedRule.trim().lowercase(Locale.ROOT)
        if (ruleLower.isEmpty()) return false
        val rawLower = fullTextLower.lowercase(Locale.ROOT)
        if (ruleLower in rawLower) {
            val sanitized = sanitizeSafeCompounds(rawLower, whitelist)
            if (ruleLower !in sanitized) return true
        }
        if (whitelist.isEmpty()) return false
        val safe = buildWhitelistRanges(fullTextLower, whitelist)
        if (safe.isEmpty()) return false
        return isIndexRangeShielded(fullTextLower, ruleLower, safe)
    }

    fun checkInputOrText(
        rawInput: String,
        customDomains: Set<String> = emptySet(),
        customKeywords: Set<String> = emptySet(),
        whitelist: Set<String> = emptySet(),
        tlds: Set<String> = emptySet()
    ): Pair<String, Boolean>? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val hosts = extractCandidateHosts(trimmed)
        for (h in hosts) {
            findMatchingDomain(h, customDomains)?.let { return Pair(it, true) }
            if (tlds.any { tld -> tld.isNotEmpty() && h.endsWith(tld.lowercase(Locale.ROOT)) }) {
                return Pair(h, true)
            }
            findBlockedKeywordInHost(h, customKeywords, whitelist)?.let { return Pair(it, false) }
        }
        for (query in extractDecodedSearchQueries(trimmed)) {
            findBlockedKeywordInText(query.lowercase(Locale.ROOT), customKeywords, whitelist)?.let {
                return Pair(it, false)
            }
            findBlockedDomainInInput(query, customDomains)?.let { return Pair(it, true) }
        }
        val decodedLower = safeUrlDecode(trimmed, plusAsSpace = true).lowercase(Locale.ROOT)
        findBlockedKeywordInText(decodedLower, customKeywords, whitelist)?.let {
            return Pair(it, false)
        }
        return null
    }

    private fun hasCjkOrKana(s: String): Boolean {
        for (c in s) {
            val code = c.code
            if ((code in 0x3040..0x30FF) || (code in 0x4E00..0x9FFF) || (code in 0xFF66..0xFF9F)) {
                return true
            }
        }
        return false
    }

    private fun buildWhitelistRanges(textLower: String, whitelist: Set<String>): List<IntRange> {
        if (whitelist.isEmpty()) return emptyList()
        val safe = ArrayList<IntRange>()
        for (w in whitelist) {
            val lw = w.lowercase()
            if (lw.isEmpty() || lw !in textLower) continue
            var from = 0
            while (true) {
                val idx = textLower.indexOf(lw, from)
                if (idx < 0) break
                safe.add(idx until (idx + lw.length))
                from = idx + 1
            }
        }
        return safe
    }

    private fun isIndexRangeShielded(textLower: String, rule: String, safeRanges: List<IntRange>): Boolean {
        if (safeRanges.isEmpty() || rule.isEmpty()) return false
        var from = 0
        var hasUnshieldedHit = false
        while (from < textLower.length) {
            val idx = textLower.indexOf(rule, from)
            if (idx < 0) break
            val endIdx = idx + rule.length
            val startBoundary = hasCjkOrKana(rule) || idx == 0 || !textLower[idx - 1].isLetterOrDigit()
            val endBoundary = hasCjkOrKana(rule) || endIdx == textLower.length || !textLower[endIdx].isLetterOrDigit()
            if (startBoundary && endBoundary) {
                val shielded = safeRanges.any { s -> !(endIdx <= s.first || idx >= s.last + 1) }
                if (!shielded) {
                    hasUnshieldedHit = true
                    break
                }
            }
            from = idx + 1
        }
        return !hasUnshieldedHit
    }

    private fun hasWholePhraseMatch(textLower: String, phrase: String, safeRanges: List<IntRange>): Boolean {
        if (phrase.isEmpty() || phrase !in textLower) return false
        var from = 0
        while (from < textLower.length) {
            val idx = textLower.indexOf(phrase, from)
            if (idx < 0) break
            val endIdx = idx + phrase.length
            val startBoundary = idx == 0 || !textLower[idx - 1].isLetterOrDigit()
            val endBoundary = endIdx == textLower.length || !textLower[endIdx].isLetterOrDigit()
            if (startBoundary && endBoundary) {
                val shielded = safeRanges.any { s -> !(endIdx <= s.first || idx >= s.last + 1) }
                if (!shielded) return true
            }
            from = idx + 1
        }
        return false
    }
}
