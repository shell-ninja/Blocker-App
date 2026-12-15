package com.blocker.data

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.blocker.AccessibilityPenaltyController
import com.blocker.BlockerStore
import com.blocker.FocusSchedule
import com.blocker.FocusScheduleLockController
import com.blocker.PrayerSlot
import com.blocker.ProtectionStateCache
import java.io.ByteArrayOutputStream

object BlockerBackupManager {

    const val BACKUP_VERSION = 1
    const val MAX_BACKUP_BYTES = 5 * 1024 * 1024 // 5 MB safety cap

    private val RECOGNIZED_KEYS = setOf(
        "blockedApps",
        "whitelistedApps",
        "appDailyLimits",
        "manualFocusAllowedApps",
        "schedules",
        "prayerSlots",
        "blockedDomains",
        "blockedKeywords",
        "whitelistedKeywords",
        "distractionShield"
    )

    data class BackupStateSnapshot(
        val blockedApps: Set<String> = emptySet(),
        val whitelistedApps: Set<String> = emptySet(),
        val appDailyLimits: Map<String, Int> = emptyMap(),
        val manualFocusAllowedApps: Set<String> = emptySet(),
        val schedules: List<FocusSchedule> = emptyList(),
        val prayerSlots: List<PrayerSlot> = emptyList(),
        val blockedDomains: Set<String> = emptySet(),
        val blockedKeywords: Set<String> = emptySet(),
        val whitelistedKeywords: Set<String> = emptySet(),
        val blockYtShorts: Boolean = true,
        val blockInstaReels: Boolean = true,
        val blockInstaSearch: Boolean = true,
        val blockFbReels: Boolean = false,
        val blockIncognitoMode: Boolean = false,
        val enforceSafeSearchGuard: Boolean = true,
        val suppressNotificationsInFocus: Boolean = true,
        val preventPowerOff: Boolean = false,
        val popupLanguage: String = "en",
        val protectionActivePreserved: Boolean = false
    )

    private fun scheduleToMap(s: FocusSchedule): Map<String, Any?> = linkedMapOf(
        "id" to s.id,
        "label" to s.label,
        "startMin" to s.startMin,
        "endMin" to s.endMin,
        "enabled" to s.enabled,
        "allowedApps" to s.allowedApps.toList(),
        "allowedPackages" to s.allowedPackages.toList(),
        "daysOfWeek" to s.daysOfWeek.sorted()
    )

    private fun mapToSchedule(m: Map<*, *>): FocusSchedule {
        val rawId = (m["id"] as? String).orEmpty().ifBlank { "sched_${System.nanoTime()}" }
        val label = (m["label"] as? String).orEmpty().ifBlank { "Focus Schedule" }
        val startMin = (m["startMin"] as? Number)?.toInt() ?: 0
        val endMin = (m["endMin"] as? Number)?.toInt() ?: 60
        val enabled = (m["enabled"] as? Boolean) ?: false
        val pkgList = ((m["allowedPackages"] as? List<*>) ?: (m["allowedApps"] as? List<*>))
            ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.toSet()
            ?: emptySet()
        val daysSet = (m["daysOfWeek"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toInt()?.takeIf { d -> d in 1..7 } }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: setOf(1, 2, 3, 4, 5, 6, 7)
        return FocusSchedule(
            id = rawId,
            label = label,
            startMin = startMin.coerceIn(0, 1439),
            endMin = endMin.coerceIn(0, 1439),
            enabled = enabled,
            allowedApps = pkgList,
            allowedPackages = pkgList,
            daysOfWeek = daysSet
        )
    }

    private fun prayerToMap(p: PrayerSlot): Map<String, Any?> = linkedMapOf(
        "id" to p.id,
        "nameEn" to p.nameEn,
        "nameBn" to p.nameBn,
        "startHour24" to p.startHour24.coerceIn(0, 23),
        "startMinute" to p.startMinute.coerceIn(0, 59),
        "durationMinutes" to p.durationMinutes.coerceIn(10, 90),
        "isEnabled" to p.isEnabled,
        "autoDnd" to p.autoDnd
    )

    private fun mapToPrayer(m: Map<*, *>): PrayerSlot = PrayerSlot(
        id = (m["id"] as? String).orEmpty(),
        nameEn = (m["nameEn"] as? String).orEmpty(),
        nameBn = (m["nameBn"] as? String).orEmpty(),
        startHour24 = ((m["startHour24"] as? Number)?.toInt() ?: 0).coerceIn(0, 23),
        startMinute = ((m["startMinute"] as? Number)?.toInt() ?: 0).coerceIn(0, 59),
        durationMinutes = ((m["durationMinutes"] as? Number)?.toInt() ?: 20).coerceIn(10, 90),
        isEnabled = (m["isEnabled"] as? Boolean) ?: false,
        autoDnd = (m["autoDnd"] as? Boolean) ?: true
    )

    fun exportSnapshotToJson(snapshot: BackupStateSnapshot, timestampMs: Long = System.currentTimeMillis()): String {
        val limitsMap = linkedMapOf<String, Int>()
        snapshot.appDailyLimits.forEach { (pkg, mins) ->
            if (pkg.isNotBlank() && mins > 0) limitsMap[pkg] = mins
        }

        val shieldMap = linkedMapOf<String, Any?>(
            "blockYtShorts" to snapshot.blockYtShorts,
            "blockInstaReels" to snapshot.blockInstaReels,
            "blockInstaSearch" to snapshot.blockInstaSearch,
            "blockFbReels" to snapshot.blockFbReels,
            "blockIncognitoMode" to snapshot.blockIncognitoMode,
            "enforceSafeSearchGuard" to snapshot.enforceSafeSearchGuard,
            "suppressNotificationsInFocus" to snapshot.suppressNotificationsInFocus,
            "preventPowerOff" to snapshot.preventPowerOff,
            "popupLanguage" to snapshot.popupLanguage
        )

        val root = linkedMapOf<String, Any?>(
            "version" to BACKUP_VERSION,
            "timestamp" to timestampMs,
            "blockedApps" to snapshot.blockedApps.toList(),
            "whitelistedApps" to snapshot.whitelistedApps.toList(),
            "appDailyLimits" to limitsMap,
            "manualFocusAllowedApps" to snapshot.manualFocusAllowedApps.toList(),
            "schedules" to snapshot.schedules.map(::scheduleToMap),
            "prayerSlots" to snapshot.prayerSlots.map(::prayerToMap),
            "blockedDomains" to snapshot.blockedDomains.toList(),
            "blockedKeywords" to snapshot.blockedKeywords.toList(),
            "whitelistedKeywords" to snapshot.whitelistedKeywords.toList(),
            "distractionShield" to shieldMap
        )
        return JsonCodec.stringify(root, indent = 2)
    }

    fun isValidBackupPayload(root: Map<String, Any?>): Boolean {
        val version = (root["version"] as? Number)?.toInt() ?: -1
        if (version < 1 || version > BACKUP_VERSION + 10) return false
        return RECOGNIZED_KEYS.any { root.containsKey(it) }
    }

    fun restoreSnapshotFromJson(
        jsonString: String,
        current: BackupStateSnapshot,
        isProtectionActiveNow: Boolean,
        isFocusOrStudyActiveNow: Boolean,
        lockedScheduleIds: Set<String> = emptySet()
    ): Result<BackupStateSnapshot> = runCatching {
        if (jsonString.isBlank()) {
            throw IllegalArgumentException("Invalid backup file: file is empty")
        }
        if (jsonString.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
            throw IllegalArgumentException("Backup file exceeds maximum allowed size (5 MB)")
        }
        val parsed = try {
            JsonCodec.parseObject(jsonString)
        } catch (_: Throwable) {
            throw IllegalArgumentException("Invalid backup file")
        }
        if (!isValidBackupPayload(parsed)) {
            throw IllegalArgumentException("Invalid backup file: unrecognized backup format")
        }

        fun stringSetOr(key: String, fallback: Set<String>): Set<String> {
            val list = parsed[key] as? List<*> ?: return fallback
            return list.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }.toSet()
        }

        val parsedBlockedApps = stringSetOr("blockedApps", current.blockedApps)
        val parsedWhitelistedApps = stringSetOr("whitelistedApps", current.whitelistedApps)
        val parsedManualFocus = stringSetOr("manualFocusAllowedApps", current.manualFocusAllowedApps)
        val parsedDomains = stringSetOr("blockedDomains", current.blockedDomains)
        val parsedKeywords = stringSetOr("blockedKeywords", current.blockedKeywords)
        val parsedWhiteKeywords = stringSetOr("whitelistedKeywords", current.whitelistedKeywords)

        val parsedLimits = (parsed["appDailyLimits"] as? Map<*, *>)?.let { m ->
            buildMap {
                for ((k, v) in m) {
                    val key = (k as? String).orEmpty()
                    val mins = (v as? Number)?.toInt() ?: 0
                    if (key.isNotBlank() && mins > 0) put(key, mins)
                }
            }
        } ?: current.appDailyLimits

        val parsedSchedules = (parsed["schedules"] as? List<*>)?.let { arr ->
            val next = arr.map { elem ->
                val obj = elem as? Map<*, *> ?: throw IllegalArgumentException("Invalid schedule entry")
                mapToSchedule(obj)
            }
            if (isProtectionActiveNow || isFocusOrStudyActiveNow) {
                val lockedById = current.schedules.filter {
                    it.id in lockedScheduleIds ||
                        (it.enabled && (isProtectionActiveNow || isFocusOrStudyActiveNow))
                }.associateBy { it.id }
                val nextIds = next.map { it.id }.toSet()
                buildList {
                    for (item in next) {
                        add(lockedById[item.id] ?: item)
                    }
                    for (orig in current.schedules) {
                        if (orig.id !in nextIds && orig.id in lockedById) {
                            add(orig)
                        }
                    }
                }
            } else {
                next
            }
        } ?: current.schedules

        val parsedPrayerSlots = (parsed["prayerSlots"] as? List<*>)?.let { arr ->
            arr.map { elem ->
                val obj = elem as? Map<*, *> ?: throw IllegalArgumentException("Invalid prayer slot entry")
                mapToPrayer(obj)
            }
        } ?: current.prayerSlots

        val shield = parsed["distractionShield"] as? Map<*, *>
        fun resolveToggle(key: String, currVal: Boolean): Boolean {
            if (shield == null || !shield.containsKey(key)) return currVal
            val nextVal = (shield[key] as? Boolean) ?: return currVal
            return if (!isProtectionActiveNow || nextVal || !currVal) nextVal else currVal
        }

        val parsedLang = if (shield != null && shield.containsKey("popupLanguage")) {
            if ((shield["popupLanguage"] as? String) == "bn") "bn" else "en"
        } else current.popupLanguage

        val suppressNotif = (shield?.get("suppressNotificationsInFocus") as? Boolean)
            ?: current.suppressNotificationsInFocus

        BackupStateSnapshot(
            blockedApps = parsedBlockedApps,
            whitelistedApps = parsedWhitelistedApps,
            appDailyLimits = parsedLimits,
            manualFocusAllowedApps = parsedManualFocus,
            schedules = parsedSchedules,
            prayerSlots = parsedPrayerSlots,
            blockedDomains = parsedDomains,
            blockedKeywords = parsedKeywords,
            whitelistedKeywords = parsedWhiteKeywords,
            blockYtShorts = resolveToggle("blockYtShorts", current.blockYtShorts),
            blockInstaReels = resolveToggle("blockInstaReels", current.blockInstaReels),
            blockInstaSearch = resolveToggle("blockInstaSearch", current.blockInstaSearch),
            blockFbReels = resolveToggle("blockFbReels", current.blockFbReels),
            blockIncognitoMode = resolveToggle("blockIncognitoMode", current.blockIncognitoMode),
            enforceSafeSearchGuard = resolveToggle("enforceSafeSearchGuard", current.enforceSafeSearchGuard),
            suppressNotificationsInFocus = suppressNotif,
            preventPowerOff = resolveToggle("preventPowerOff", current.preventPowerOff),
            popupLanguage = parsedLang,
            protectionActivePreserved = isProtectionActiveNow
        )
    }

    fun exportBackupJson(context: Context): String {
        val snap = BackupStateSnapshot(
            blockedApps = BlockerStore.set(context, "apps"),
            whitelistedApps = BlockerStore.set(context, "whitelist"),
            appDailyLimits = BlockerStore.appLimits(context),
            manualFocusAllowedApps = BlockerStore.focusApps(context),
            schedules = BlockerStore.schedules(context),
            prayerSlots = BlockerStore.prayerSlots(context),
            blockedDomains = BlockerStore.set(context, "domains"),
            blockedKeywords = BlockerStore.set(context, "keywords"),
            whitelistedKeywords = BlockerStore.set(context, "whitelist_keywords"),
            blockYtShorts = BlockerStore.granularToggle(context, "block_yt_shorts"),
            blockInstaReels = BlockerStore.granularToggle(context, "block_insta_reels"),
            blockInstaSearch = BlockerStore.granularToggle(context, "block_insta_search"),
            blockFbReels = BlockerStore.granularToggle(context, "block_fb_reels"),
            blockIncognitoMode = BlockerStore.blockIncognitoMode(context),
            enforceSafeSearchGuard = BlockerStore.enforceSafeSearchGuard(context),
            suppressNotificationsInFocus = BlockerStore.suppressNotificationsInFocus(context),
            preventPowerOff = BlockerStore.preventPowerOff(context),
            popupLanguage = BlockerStore.popupLanguage(context)
        )
        return exportSnapshotToJson(snap)
    }

    fun writeUriTextSafely(context: Context, uri: Uri, text: String): Result<Unit> = runCatching {
        val os = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri)
            ?: error("Unable to open backup destination for writing")
        os.use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
    }

    fun readUriTextSafely(context: Context, uri: Uri): Result<String> = runCatching {
        val input = context.contentResolver.openInputStream(uri)
            ?: error("Unable to open selected backup file")
        input.use { stream ->
            val buffer = ByteArray(16 * 1024)
            val out = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_BACKUP_BYTES) {
                    throw IllegalArgumentException("Backup file exceeds maximum allowed size (5 MB)")
                }
                out.write(buffer, 0, read)
            }
            val text = out.toString(Charsets.UTF_8.name())
            if (text.isBlank()) {
                throw IllegalArgumentException("Invalid backup file: file is empty")
            }
            text
        }
    }

    fun restoreBackupJson(context: Context, jsonString: String): Result<Unit> {
        val wasProtectionActive = BlockerStore.active(context) ||
            ProtectionStateCache.isProtectionActiveNow(context)
        val nowElapsed = SystemClock.elapsedRealtime()
        val activeFocusEndMs = BlockerStore.prefs(context).getLong("focus_until", 0L)
        val isFocusOrStudyActive = (activeFocusEndMs > System.currentTimeMillis()) || BlockerStore.studyActive(context)

        val currentSchedules = BlockerStore.schedules(context)
        val lockedScheduleIds = currentSchedules
            .filter {
                FocusScheduleLockController.getScheduleStatus(context, it.id, nowElapsed).state !=
                    FocusScheduleLockController.ScheduleLockState.UNLOCKED_FOR_CHANGE
            }
            .map { it.id }
            .toSet()

        val current = BackupStateSnapshot(
            blockedApps = BlockerStore.set(context, "apps"),
            whitelistedApps = BlockerStore.set(context, "whitelist"),
            appDailyLimits = BlockerStore.appLimits(context),
            manualFocusAllowedApps = BlockerStore.focusApps(context),
            schedules = currentSchedules,
            prayerSlots = BlockerStore.prayerSlots(context),
            blockedDomains = BlockerStore.set(context, "domains"),
            blockedKeywords = BlockerStore.set(context, "keywords"),
            whitelistedKeywords = BlockerStore.set(context, "whitelist_keywords"),
            blockYtShorts = BlockerStore.granularToggle(context, "block_yt_shorts"),
            blockInstaReels = BlockerStore.granularToggle(context, "block_insta_reels"),
            blockInstaSearch = BlockerStore.granularToggle(context, "block_insta_search"),
            blockFbReels = BlockerStore.granularToggle(context, "block_fb_reels"),
            blockIncognitoMode = BlockerStore.blockIncognitoMode(context),
            enforceSafeSearchGuard = BlockerStore.enforceSafeSearchGuard(context),
            suppressNotificationsInFocus = BlockerStore.suppressNotificationsInFocus(context),
            preventPowerOff = BlockerStore.preventPowerOff(context),
            popupLanguage = BlockerStore.popupLanguage(context)
        )

        val restored = restoreSnapshotFromJson(
            jsonString = jsonString,
            current = current,
            isProtectionActiveNow = wasProtectionActive,
            isFocusOrStudyActiveNow = isFocusOrStudyActive,
            lockedScheduleIds = lockedScheduleIds
        ).getOrElse { return Result.failure(it) }

        return runCatching {
            BlockerStore.putSet(context, "apps", restored.blockedApps)
            BlockerStore.putSet(context, "whitelist", restored.whitelistedApps)
            BlockerStore.putAppLimits(context, restored.appDailyLimits)
            BlockerStore.prefs(context).edit().putStringSet("focus_apps", restored.manualFocusAllowedApps).commit()
            BlockerStore.putSchedules(context, restored.schedules)
            BlockerStore.putPrayerSlots(context, restored.prayerSlots)
            BlockerStore.putSet(context, "domains", restored.blockedDomains)
            BlockerStore.putSet(context, "keywords", restored.blockedKeywords)
            BlockerStore.putSet(context, "whitelist_keywords", restored.whitelistedKeywords)

            BlockerStore.setGranularToggle(context, "block_yt_shorts", restored.blockYtShorts)
            BlockerStore.setGranularToggle(context, "block_insta_reels", restored.blockInstaReels)
            BlockerStore.setGranularToggle(context, "block_insta_search", restored.blockInstaSearch)
            BlockerStore.setGranularToggle(context, "block_fb_reels", restored.blockFbReels)
            BlockerStore.setBlockIncognitoMode(context, restored.blockIncognitoMode)
            BlockerStore.setEnforceSafeSearchGuard(context, restored.enforceSafeSearchGuard)
            BlockerStore.setSuppressNotificationsInFocus(context, restored.suppressNotificationsInFocus)
            BlockerStore.setPreventPowerOff(context, restored.preventPowerOff)
            BlockerStore.setPopupLanguage(context, restored.popupLanguage)

            if (wasProtectionActive && !BlockerStore.active(context)) {
                BlockerStore.prefs(context).edit().putBoolean("active", true).commit()
            }
            ProtectionStateCache.ensureLoaded(context)
            RuleSnapshotHolder.syncFromStore(context)
            AccessibilityPenaltyController.isSettingsLockActive(context, nowElapsed)
        }
    }

    /**
     * Pure-Kotlin RFC 8259 JSON serializer/parser that operates identically on both Android
     * (under R8 minification) and pure JVM unit tests without mocked `org.json` stubs.
     */
    internal object JsonCodec {
        fun stringify(value: Any?, indent: Int = 2): String {
            val sb = StringBuilder()
            writeValue(sb, value, indent, depth = 0)
            return sb.toString()
        }

        private fun writeValue(sb: StringBuilder, value: Any?, indent: Int, depth: Int) {
            when (value) {
                null -> sb.append("null")
                is Boolean -> sb.append(if (value) "true" else "false")
                is Number -> sb.append(value.toString())
                is String -> writeString(sb, value)
                is Map<*, *> -> {
                    if (value.isEmpty()) {
                        sb.append("{}")
                        return
                    }
                    sb.append("{\n")
                    var first = true
                    for ((k, v) in value) {
                        if (!first) sb.append(",\n")
                        first = false
                        sb.append(" ".repeat((depth + 1) * indent))
                        writeString(sb, k.toString())
                        sb.append(": ")
                        writeValue(sb, v, indent, depth + 1)
                    }
                    sb.append('\n').append(" ".repeat(depth * indent)).append('}')
                }
                is Iterable<*> -> {
                    val items = value.toList()
                    if (items.isEmpty()) {
                        sb.append("[]")
                        return
                    }
                    sb.append("[\n")
                    items.forEachIndexed { idx, elem ->
                        if (idx > 0) sb.append(",\n")
                        sb.append(" ".repeat((depth + 1) * indent))
                        writeValue(sb, elem, indent, depth + 1)
                    }
                    sb.append('\n').append(" ".repeat(depth * indent)).append(']')
                }
                else -> writeString(sb, value.toString())
            }
        }

        private fun writeString(sb: StringBuilder, s: String) {
            sb.append('"')
            for (ch in s) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
            sb.append('"')
        }

        fun parseObject(json: String): Map<String, Any?> {
            val p = Parser(json)
            val result = p.parseValue()
            p.skipWhitespace()
            if (!p.isAtEnd()) throw IllegalArgumentException("Unexpected trailing characters")
            @Suppress("UNCHECKED_CAST")
            return result as? Map<String, Any?>
                ?: throw IllegalArgumentException("Root JSON must be an object")
        }

        private class Parser(private val src: String) {
            private var pos = 0

            fun isAtEnd(): Boolean = pos >= src.length

            fun skipWhitespace() {
                while (pos < src.length && src[pos].isWhitespace()) pos++
            }

            fun parseValue(): Any? {
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
                return when (src[pos]) {
                    '{' -> parseObj()
                    '[' -> parseArr()
                    '"' -> parseStr()
                    't', 'f' -> parseBool()
                    'n' -> parseNull()
                    '-', in '0'..'9' -> parseNum()
                    else -> throw IllegalArgumentException("Unexpected token at $pos")
                }
            }

            private fun parseObj(): Map<String, Any?> {
                pos++ // '{'
                skipWhitespace()
                val map = linkedMapOf<String, Any?>()
                if (pos < src.length && src[pos] == '}') {
                    pos++
                    return map
                }
                while (true) {
                    skipWhitespace()
                    if (pos >= src.length || src[pos] != '"') {
                        throw IllegalArgumentException("Expected string key at $pos")
                    }
                    val key = parseStr()
                    skipWhitespace()
                    if (pos >= src.length || src[pos] != ':') {
                        throw IllegalArgumentException("Expected ':' at $pos")
                    }
                    pos++
                    map[key] = parseValue()
                    skipWhitespace()
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated object")
                    when (src[pos]) {
                        ',' -> pos++
                        '}' -> { pos++; return map }
                        else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                    }
                }
            }

            private fun parseArr(): List<Any?> {
                pos++ // '['
                skipWhitespace()
                val list = mutableListOf<Any?>()
                if (pos < src.length && src[pos] == ']') {
                    pos++
                    return list
                }
                while (true) {
                    list.add(parseValue())
                    skipWhitespace()
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated array")
                    when (src[pos]) {
                        ',' -> pos++
                        ']' -> { pos++; return list }
                        else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                    }
                }
            }

            private fun parseStr(): String {
                pos++ // opening quote
                val sb = StringBuilder()
                while (pos < src.length) {
                    val ch = src[pos++]
                    when (ch) {
                        '"' -> return sb.toString()
                        '\\' -> {
                            if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                            when (val esc = src[pos++]) {
                                '"', '\\', '/' -> sb.append(esc)
                                'b' -> sb.append('\b')
                                'f' -> sb.append('\u000C')
                                'n' -> sb.append('\n')
                                'r' -> sb.append('\r')
                                't' -> sb.append('\t')
                                'u' -> {
                                    if (pos + 4 > src.length) throw IllegalArgumentException("Bad unicode escape")
                                    val code = src.substring(pos, pos + 4).toInt(16)
                                    pos += 4
                                    sb.append(code.toChar())
                                }
                                else -> throw IllegalArgumentException("Invalid escape \\$esc")
                            }
                        }
                        else -> sb.append(ch)
                    }
                }
                throw IllegalArgumentException("Unterminated string")
            }

            private fun parseBool(): Boolean {
                return if (src.startsWith("true", pos)) {
                    pos += 4; true
                } else if (src.startsWith("false", pos)) {
                    pos += 5; false
                } else {
                    throw IllegalArgumentException("Invalid boolean at $pos")
                }
            }

            private fun parseNull(): Nothing? {
                if (src.startsWith("null", pos)) {
                    pos += 4
                    return null
                }
                throw IllegalArgumentException("Invalid null at $pos")
            }

            private fun parseNum(): Number {
                val start = pos
                if (src[pos] == '-') pos++
                while (pos < src.length && src[pos].isDigit()) pos++
                var isFloat = false
                if (pos < src.length && src[pos] == '.') {
                    isFloat = true
                    pos++
                    while (pos < src.length && src[pos].isDigit()) pos++
                }
                if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                    isFloat = true
                    pos++
                    if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                    while (pos < src.length && src[pos].isDigit()) pos++
                }
                val numStr = src.substring(start, pos)
                return if (isFloat) numStr.toDouble() else numStr.toLong()
            }
        }
    }
}
