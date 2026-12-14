package com.zulfakar.kidshome.companion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** The TV this phone is paired with. */
data class SavedTv(val id: String, val name: String, val host: String, val port: Int, val token: String)

object TvStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tv", Context.MODE_PRIVATE)

    fun load(ctx: Context): SavedTv? {
        val p = prefs(ctx)
        val token = p.getString("token", null) ?: return null
        return SavedTv(p.getString("id", "")!!, p.getString("name", "TV")!!, p.getString("host", "")!!, p.getInt("port", 8765), token)
    }

    fun save(ctx: Context, tv: SavedTv) {
        prefs(ctx).edit().putString("id", tv.id).putString("name", tv.name).putString("host", tv.host)
            .putInt("port", tv.port).putString("token", tv.token).apply()
    }

    fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()

    /** A friendly name for this phone, shown on the TV's list of paired phones. */
    fun phoneName(ctx: Context): String =
        runCatching { Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "${Build.MANUFACTURER} ${Build.MODEL}"
}

data class TvInfo(val name: String, val version: String, val freeBytes: Long, val totalBytes: Long, val reserveBytes: Long, val canWrite: Boolean) {
    /** Space the TV will accept for new videos. */
    val usableBytes get() = (freeBytes - reserveBytes).coerceAtLeast(0)
}

data class TvVideo(
    val id: String, val title: String, val fileName: String, val durationMs: Long, val sizeBytes: Long,
    val progress: Float, val watched: Boolean,
)

/** Today's watching time on the TV. Times of day are "HH:mm". */
data class TvScreenTime(
    val usedMs: Long, val budgetMs: Long, val remainingMs: Long,
    val limitMin: Int, val bonusMin: Int, val minLimitMin: Int, val maxLimitMin: Int, val stepMin: Int,
    val timeUp: Boolean, val stopped: Boolean, val hasUsagePermission: Boolean,
    val prayerBreak: String?, val prayerBreakEndsAt: String?,
    val nextPrayer: String?, val nextPrayerAt: String?,
) {
    companion object {
        fun parse(o: JSONObject): TvScreenTime {
            val pb = o.optJSONObject("prayerBreak")
            val np = o.optJSONObject("nextPrayer")
            return TvScreenTime(
                o.optLong("usedMs"), o.optLong("budgetMs"), o.optLong("remainingMs"),
                o.optInt("limitMin"), o.optInt("bonusMin"), o.optInt("minLimitMin", 15), o.optInt("maxLimitMin", 360),
                o.optInt("stepMin", 15), o.optBoolean("timeUp"), o.optBoolean("stopped"), o.optBoolean("hasUsagePermission", true),
                pb?.optString("name"), pb?.optString("endsAt")?.take(5),
                np?.optString("name"), np?.optString("at")?.take(5),
            )
        }
    }
}

/** An error the TV answered with (message is in Indonesian, ready to show). */
class TvException(val status: Int, message: String) : IOException(message)

/** Calls to the Kids Home API on the TV. All functions run on the IO dispatcher. */
class TvApi(private val host: String, private val port: Int, private val token: String?) {
    constructor(tv: SavedTv) : this(tv.host, tv.port, tv.token)

    private fun url(path: String, query: Map<String, String> = emptyMap()): URL {
        val q = query.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        return URL("http://${hostForUrl()}:$port$path" + if (q.isNotEmpty()) "?$q" else "")
    }

    private fun hostForUrl() = if (host.contains(':')) "[$host]" else host

    fun open(path: String, method: String, query: Map<String, String> = emptyMap(), timeoutMs: Int = 8_000): HttpURLConnection =
        (url(path, query).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 4_000
            readTimeout = timeoutMs
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
        }

    private suspend fun call(path: String, method: String = "GET", query: Map<String, String> = emptyMap(), body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val c = open(path, method, query)
            try {
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                readJson(c)
            } finally {
                c.disconnect()
            }
        }

    suspend fun hello(): JSONObject = call("/api/hello")

    /** Exchanges the code shown on the TV for a token. */
    suspend fun pair(code: String, phone: String): JSONObject =
        call("/api/pair", "POST", body = JSONObject().put("code", code).put("phone", phone))

    suspend fun info(): TvInfo {
        val o = call("/api/info")
        return TvInfo(o.optString("name"), o.optString("version"), o.optLong("freeBytes"), o.optLong("totalBytes"),
            o.optLong("reserveBytes"), o.optBoolean("canWrite", true))
    }

    suspend fun videos(): List<TvVideo> {
        val arr = call("/api/videos").getJSONArray("videos")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            TvVideo(o.getString("id"), o.getString("title"), o.optString("fileName"), o.optLong("durationMs"),
                o.optLong("sizeBytes"), o.optDouble("progress", 0.0).toFloat(), o.optBoolean("watched"))
        }
    }

    suspend fun thumb(id: String): Bitmap? = withContext(Dispatchers.IO) {
        val c = open("/api/thumb", "GET", mapOf("id" to id), timeoutMs = 20_000)
        try {
            if (c.responseCode == 200) c.inputStream.use { BitmapFactory.decodeStream(it) } else null
        } catch (_: IOException) {
            null
        } finally {
            c.disconnect()
        }
    }

    suspend fun delete(id: String) = call("/api/videos", "DELETE", mapOf("id" to id))
    suspend fun rename(id: String, title: String) = call("/api/rename", "POST", mapOf("id" to id, "title" to title))
    suspend fun resetProgress(id: String) = call("/api/reset-progress", "POST", mapOf("id" to id))
    suspend fun play(id: String) = call("/api/play", "POST", mapOf("id" to id))
    suspend fun unpair() = call("/api/unpair", "POST")

    suspend fun screenTime() = TvScreenTime.parse(call("/api/screentime"))
    suspend fun setLimit(min: Int) = TvScreenTime.parse(call("/api/screentime/limit", "POST", mapOf("min" to min.toString())))
    suspend fun addTime(min: Int) = TvScreenTime.parse(call("/api/screentime/bonus", "POST", mapOf("min" to min.toString())))
    suspend fun stopNow() = TvScreenTime.parse(call("/api/screentime/stop", "POST"))
    suspend fun skipPrayer() = TvScreenTime.parse(call("/api/screentime/skip-prayer", "POST"))

    companion object {
        /** "1 jam 20 menit", "20 menit", "kurang dari 1 menit". */
        fun formatMinutes(ms: Long): String {
            val m = (ms.coerceAtLeast(0) / 60_000).toInt()
            if (m == 0) return "kurang dari 1 menit"
            val h = m / 60; val r = m % 60
            return listOfNotNull(h.takeIf { it > 0 }?.let { "$it jam" }, r.takeIf { it > 0 }?.let { "$it menit" }).joinToString(" ")
        }

        /** Short form for the top bar: "1 j 20 m", "45 m". */
        fun formatShort(ms: Long): String {
            val m = (ms.coerceAtLeast(0) / 60_000).toInt()
            val h = m / 60; val r = m % 60
            return if (h > 0) "$h j $r m" else "$r m"
        }

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Reads a JSON answer, turning the TV's {"error": "..."} into a [TvException]. */
        fun readJson(c: HttpURLConnection): JSONObject {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (code !in 200..299) {
                throw TvException(code, json?.optString("error")?.takeIf { it.isNotBlank() } ?: "TV menjawab dengan kode $code")
            }
            return json ?: JSONObject()
        }
    }
}

/** Human-readable size in Indonesian style ("1,3 GB"). */
fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    val n = if (v >= 100 || i == 0) "%.0f".format(v) else "%.1f".format(v)
    return n.replace('.', ',') + " " + units[i]
}

fun formatClock(ms: Long): String {
    if (ms <= 0) return ""
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
