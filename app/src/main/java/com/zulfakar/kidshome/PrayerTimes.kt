package com.zulfakar.kidshome

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

enum class Prayer(val label: String, val emoji: String, val myQuranKey: String, val aladhanKey: String) {
    Subuh("Subuh", "🌄", "subuh", "Fajr"),
    Dzuhur("Dzuhur", "☀️", "dzuhur", "Dhuhr"),
    Ashar("Ashar", "🌤️", "ashar", "Asr"),
    Maghrib("Maghrib", "🌇", "maghrib", "Maghrib"),
    Isya("Isya", "🌙", "isya", "Isha"),
}

data class PrayerSchedule(val date: LocalDate, val times: Map<Prayer, LocalTime>) {

    /** The next prayer after [now]; after Isya it rolls over to [tomorrow]'s Subuh. */
    fun next(now: LocalDateTime, tomorrow: PrayerSchedule?): Pair<Prayer, LocalDateTime>? {
        times.forEach { (p, t) ->
            val at = date.atTime(t)
            if (at.isAfter(now)) return p to at
        }
        val subuh = tomorrow?.times?.get(Prayer.Subuh) ?: return null
        return Prayer.Subuh to tomorrow.date.atTime(subuh)
    }

    /** The prayer whose time started within the last [windowMinutes], if any. */
    fun current(now: LocalDateTime, windowMinutes: Long = 15): Prayer? =
        times.entries.firstOrNull { (_, t) ->
            val at = date.atTime(t)
            !now.isBefore(at) && now.isBefore(at.plusMinutes(windowMinutes))
        }?.key
}

/**
 * Prayer times from public APIs, cached per month in SharedPreferences.
 *  1. myQuran (official Kemenag RI schedule per kabupaten/kota)
 *  2. Aladhan, method 20 (Kemenag) by coordinates, as a fallback
 */
object PrayerRepo {
    private const val PREFS = "prayer"

    /** Stored format: {"2026-11-29": {"subuh": "04:22", ...}, ...} */
    fun cached(ctx: Context, date: LocalDate): PrayerSchedule? {
        // A schedule for another place is useless after the TV moves.
        if (prefs(ctx).getString("placeKey", null) != PlaceRepo.current(ctx).key) return null
        val raw = prefs(ctx).getString(key(YearMonth.from(date)), null) ?: return null
        val real = runCatching { parseDay(JSONObject(raw).getJSONObject(date.toString()), date) }.getOrNull()
        return Config.TEST_PRAYER_OFFSET_MIN?.let { real?.withTestDzuhur(it) } ?: real
    }

    // Test hook, see Config.TEST_PRAYER_OFFSET_MIN.
    private val testBase = java.time.LocalTime.now().withSecond(0).withNano(0)
    private fun PrayerSchedule.withTestDzuhur(offsetMin: Int) =
        copy(times = times + (Prayer.Dzuhur to testBase.plusMinutes(offsetMin.toLong())))

    /** Makes sure the month holding [date] is cached; returns that day's schedule or null. */
    suspend fun ensure(ctx: Context, date: LocalDate): PrayerSchedule? {
        cached(ctx, date)?.let { return it }
        val month = YearMonth.from(date)
        val place = PlaceRepo.current(ctx)
        val days = withContext(Dispatchers.IO) {
            place.myQuranId?.let { id -> runCatching { fetchMyQuran(id, month) }.getOrNull() }
                ?: runCatching { fetchAladhan(place, month) }.getOrNull()
        } ?: return null
        val samePlace = prefs(ctx).getString("placeKey", null) == place.key
        prefs(ctx).edit().apply {
            // Keep only this month and the one before (and nothing from another place).
            prefs(ctx).all.keys.filter { !samePlace || (it != key(month) && it != key(month.minusMonths(1))) }.forEach { remove(it) }
            putString(key(month), days.toString())
            putString("placeKey", place.key)
        }.apply()
        return cached(ctx, date)
    }

    private fun fetchMyQuran(cityId: String, month: YearMonth): JSONObject? {
        val url = "https://api.myquran.com/v2/sholat/jadwal/$cityId/${month.year}/${month.monthValue}"
        val body = JSONObject(httpGet(url) ?: return null)
        if (!body.optBoolean("status")) return null
        val jadwal = body.getJSONObject("data").getJSONArray("jadwal")
        val out = JSONObject()
        for (i in 0 until jadwal.length()) {
            val d = jadwal.getJSONObject(i)
            out.put(d.getString("date"), JSONObject().apply {
                Prayer.entries.forEach { put(it.myQuranKey, d.getString(it.myQuranKey)) }
            })
        }
        return out.takeIf { it.length() > 0 }
    }

    private fun fetchAladhan(place: Place, month: YearMonth): JSONObject? {
        // tune = Imsak,Fajr,Sunrise,Dhuhr,Asr,Maghrib,Sunset,Isha,Midnight: +2 min ihtiyat like Kemenag.
        val url = "https://api.aladhan.com/v1/calendar/${month.year}/${month.monthValue}" +
            "?latitude=${place.lat}&longitude=${place.lon}&method=20&school=0" +
            "&tune=0,2,0,2,2,2,0,2,0&timezonestring=${java.time.ZoneId.systemDefault().id.replace("/", "%2F")}"
        val data = JSONObject(httpGet(url) ?: return null).getJSONArray("data")
        val out = JSONObject()
        for (i in 0 until data.length()) {
            val day = data.getJSONObject(i)
            val greg = day.getJSONObject("date").getJSONObject("gregorian").getString("date") // dd-MM-yyyy
            val (dd, mm, yyyy) = greg.split("-")
            val timings = day.getJSONObject("timings")
            out.put("$yyyy-$mm-$dd", JSONObject().apply {
                Prayer.entries.forEach { put(it.myQuranKey, timings.getString(it.aladhanKey).take(5)) }
            })
        }
        return out.takeIf { it.length() > 0 }
    }

    internal fun parseDay(day: JSONObject, date: LocalDate) = PrayerSchedule(
        date,
        Prayer.entries.associateWith { LocalTime.parse(day.getString(it.myQuranKey).trim().take(5)) },
    )

    private fun httpGet(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        return try {
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }

    private fun key(m: YearMonth) = "month-$m"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
