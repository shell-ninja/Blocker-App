package com.prachir

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Calendar

/**
 * Lightweight local store tracking rolling 7-day block counts, per-site limit hits,
 * Focus Mode completion streaks, and time-of-day risk buckets.
 */
object WeeklyInsightsStore {

    private const val PREF_NAME = "blocker_weekly_insights"
    private const val KEY_DAYS_JSON = "days_json"
    private const val MAX_DAYS = 7

    data class DayRecord(
        val date: String,
        val blocksPrevented: Int = 0,
        val siteLimitHits: Map<String, Int> = emptyMap(),
        val focusSessionCompleted: Boolean = false,
        val morning: Int = 0,
        val afternoon: Int = 0,
        val evening: Int = 0,
        val lateNight: Int = 0
    )

    data class WeeklySummary(
        val totalBlocks7d: Int = 0,
        val focusStreakDays: Int = 0,
        val peakRiskTime: String = "None",
        val topLimitedSites: List<Pair<String, Int>> = emptyList(),
        val morningTotal: Int = 0,
        val afternoonTotal: Int = 0,
        val eveningTotal: Int = 0,
        val lateNightTotal: Int = 0
    )

    private val lock = Any()

    private fun dateString(date: LocalDate = LocalDate.now()): String = date.toString()

    private fun rollingSevenDates(today: LocalDate = LocalDate.now()): Set<String> =
        (0L until MAX_DAYS.toLong()).mapTo(LinkedHashSet()) { today.minusDays(it).toString() }

    private fun loadDaysLocked(context: Context): MutableMap<String, DayRecord> {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DAYS_JSON, "[]") ?: "[]"
        val validDates = rollingSevenDates()
        val out = LinkedHashMap<String, DayRecord>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val date = obj.optString("date", "")
                if (date.isBlank() || date !in validDates) continue
                val hitsObj = obj.optJSONObject("siteLimitHits")
                val hits = LinkedHashMap<String, Int>()
                if (hitsObj != null) {
                    val keys = hitsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hitsObj.optInt(k, 0)
                        if (k.isNotBlank() && v > 0) hits[k] = v
                    }
                }
                out[date] = DayRecord(
                    date = date,
                    blocksPrevented = obj.optInt("blocksPrevented", 0).coerceAtLeast(0),
                    siteLimitHits = hits,
                    focusSessionCompleted = obj.optBoolean("focusSessionCompleted", false),
                    morning = obj.optInt("morning", 0).coerceAtLeast(0),
                    afternoon = obj.optInt("afternoon", 0).coerceAtLeast(0),
                    evening = obj.optInt("evening", 0).coerceAtLeast(0),
                    lateNight = obj.optInt("lateNight", 0).coerceAtLeast(0)
                )
            }
        }
        return out
    }

    private fun saveDaysLocked(context: Context, map: Map<String, DayRecord>) {
        runCatching {
            val validDates = rollingSevenDates()
            val arr = JSONArray()
            map.values
                .filter { it.date in validDates }
                .sortedByDescending { it.date }
                .forEach { d ->
                    val hitsObj = JSONObject()
                    d.siteLimitHits.forEach { (site, count) ->
                        if (site.isNotBlank() && count > 0) hitsObj.put(site, count)
                    }
                    arr.put(
                        JSONObject().apply {
                            put("date", d.date)
                            put("blocksPrevented", d.blocksPrevented)
                            put("siteLimitHits", hitsObj)
                            put("focusSessionCompleted", d.focusSessionCompleted)
                            put("morning", d.morning)
                            put("afternoon", d.afternoon)
                            put("evening", d.evening)
                            put("lateNight", d.lateNight)
                        }
                    )
                }
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DAYS_JSON, arr.toString())
                .apply()
        }
    }

    fun recordBlock(
        context: Context,
        siteLimitPattern: String? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ) {
        if (!DirectBootState.isUserUnlocked(context)) return
        synchronized(lock) {
            val cal = Calendar.getInstance().apply { timeInMillis = nowEpochMs }
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val today = dateString()
            val map = loadDaysLocked(context)
            val cur = map[today] ?: DayRecord(date = today)

            val nextMorning = if (hour in 5..11) cur.morning + 1 else cur.morning
            val nextAfternoon = if (hour in 12..16) cur.afternoon + 1 else cur.afternoon
            val nextEvening = if (hour in 17..21) cur.evening + 1 else cur.evening
            val nextLateNight = if (hour >= 22 || hour <= 4) cur.lateNight + 1 else cur.lateNight

            val nextHits = if (!siteLimitPattern.isNullOrBlank()) {
                val m = cur.siteLimitHits.toMutableMap()
                val norm = BlockerStore.normalizeSiteLimitPattern(siteLimitPattern).ifBlank { siteLimitPattern.trim() }
                m[norm] = (m[norm] ?: 0) + 1
                m
            } else {
                cur.siteLimitHits
            }

            map[today] = cur.copy(
                blocksPrevented = cur.blocksPrevented + 1,
                siteLimitHits = nextHits,
                morning = nextMorning,
                afternoon = nextAfternoon,
                evening = nextEvening,
                lateNight = nextLateNight
            )
            saveDaysLocked(context, map)
        }
    }

    fun recordFocusSessionCompleted(context: Context) {
        if (!DirectBootState.isUserUnlocked(context)) return
        synchronized(lock) {
            val today = dateString()
            val map = loadDaysLocked(context)
            val cur = map[today] ?: DayRecord(date = today)
            if (!cur.focusSessionCompleted) {
                map[today] = cur.copy(focusSessionCompleted = true)
                saveDaysLocked(context, map)
            }
        }
    }

    fun getSummary(context: Context): WeeklySummary {
        if (!DirectBootState.isUserUnlocked(context)) return WeeklySummary()
        synchronized(lock) {
            val map = loadDaysLocked(context)
            return computeSummary(map.values.toList(), LocalDate.now())
        }
    }

    fun computeSummary(records: List<DayRecord>, today: LocalDate = LocalDate.now()): WeeklySummary {
        val validDates = rollingSevenDates(today)
        val filtered = records.filter { it.date in validDates }
        val byDate = filtered.associateBy { it.date }

        var totalBlocks = 0
        var morning = 0
        var afternoon = 0
        var evening = 0
        var lateNight = 0
        val siteTotals = LinkedHashMap<String, Int>()

        for (d in filtered) {
            totalBlocks += d.blocksPrevented
            morning += d.morning
            afternoon += d.afternoon
            evening += d.evening
            lateNight += d.lateNight
            d.siteLimitHits.forEach { (site, count) ->
                siteTotals[site] = (siteTotals[site] ?: 0) + count
            }
        }

        // Consecutive completed Focus days counting backward from today (or yesterday if today not completed yet)
        var streak = 0
        var checkDate = if (byDate[today.toString()]?.focusSessionCompleted == true) today else today.minusDays(1)
        for (i in 0 until MAX_DAYS) {
            val rec = byDate[checkDate.toString()]
            if (rec?.focusSessionCompleted == true) {
                streak++
                checkDate = checkDate.minusDays(1)
            } else {
                break
            }
        }

        val buckets = listOf(
            "Morning" to morning,
            "Afternoon" to afternoon,
            "Evening" to evening,
            "Late Night" to lateNight
        )
        val maxBucket = buckets.maxByOrNull { it.second }
        val peakRisk = if (maxBucket == null || maxBucket.second <= 0) "None" else maxBucket.first

        val topSites = siteTotals.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key to it.value }

        return WeeklySummary(
            totalBlocks7d = totalBlocks,
            focusStreakDays = streak,
            peakRiskTime = peakRisk,
            topLimitedSites = topSites,
            morningTotal = morning,
            afternoonTotal = afternoon,
            eveningTotal = evening,
            lateNightTotal = lateNight
        )
    }
}
