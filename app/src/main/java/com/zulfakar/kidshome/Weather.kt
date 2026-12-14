package com.zulfakar.kidshome

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Weather(
    val tempC: Int,
    val code: Int,
    val isDay: Boolean,
    val maxC: Int,
    val minC: Int,
    val rainChance: Int,
    val fetchedAt: Long,
) {
    val emoji: String get() = when (code) {
        0 -> if (isDay) "☀️" else "🌙"
        1, 2 -> if (isDay) "🌤️" else "🌙"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67, in 80..82 -> "🌧️"
        in 71..77, 85, 86 -> "❄️"
        in 95..99 -> "⛈️"
        else -> "🌈"
    }

    /** Short label in Bahasa Indonesia with English hint. */
    val label: String get() = when (code) {
        0 -> if (isDay) "Cerah · Sunny" else "Cerah · Clear"
        1, 2 -> "Berawan sebagian · Partly cloudy"
        3 -> "Mendung · Cloudy"
        45, 48 -> "Berkabut · Foggy"
        in 51..57 -> "Gerimis · Drizzle"
        in 61..67, in 80..82 -> "Hujan · Rain"
        in 71..77, 85, 86 -> "Salju · Snow"
        in 95..99 -> "Badai petir · Storm"
        else -> ""
    }
}

object WeatherRepo {
    private const val PREFS = "weather"
    private const val KEY = "last"

    private fun url(p: Place) = "https://api.open-meteo.com/v1/forecast" +
        "?latitude=${p.lat}&longitude=${p.lon}" +
        "&current=temperature_2m,weather_code,is_day" +
        "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
        "&timezone=${java.time.ZoneId.systemDefault().id.replace("/", "%2F")}&forecast_days=1"

    /** The last weather for the current place (none after the TV moves). */
    fun cached(ctx: Context): Weather? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString("placeKey", null) != PlaceRepo.current(ctx).key) return null
        return prefs.getString(KEY, null)?.let { runCatching { parse(JSONObject(it), 0L) }.getOrNull() }
    }

    suspend fun fetch(ctx: Context): Weather? = withContext(Dispatchers.IO) {
        val place = PlaceRepo.current(ctx)
        runCatching {
            val conn = (URL(url(place)).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val now = System.currentTimeMillis()
                val json = JSONObject(body).put("_fetchedAt", now)
                val w = parse(json, now)
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY, json.toString()).putString("placeKey", place.key).apply()
                w
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun parse(json: JSONObject, fallbackTime: Long): Weather {
        val cur = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        return Weather(
            tempC = Math.round(cur.getDouble("temperature_2m")).toInt(),
            code = cur.getInt("weather_code"),
            isDay = cur.optInt("is_day", 1) == 1,
            maxC = Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)).toInt(),
            minC = Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)).toInt(),
            rainChance = daily.getJSONArray("precipitation_probability_max").optInt(0, 0),
            fetchedAt = json.optLong("_fetchedAt", fallbackTime),
        )
    }
}
