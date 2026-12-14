package com.zulfakar.kidshome

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Small HTTP API on the home Wi-Fi for the Kids Home Companion phone app:
 * list, upload, rename, delete, reset progress and play videos in the Movies folder.
 * Every call except pairing needs the token the phone got when it paired.
 */
class CompanionServer(context: Context) : NanoHTTPD(Config.COMPANION_PORT) {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    fun startSafely(): Boolean = runCatching { start(SOCKET_READ_TIMEOUT_MS, true); true }
        .onFailure { Log.w(TAG, "companion server failed to start", it) }.getOrDefault(false)

    override fun serve(session: IHTTPSession): Response = try {
        route(session)
    } catch (e: Exception) {
        Log.w(TAG, "request failed: ${session.method} ${session.uri}", e)
        error(Response.Status.INTERNAL_ERROR, "Terjadi kesalahan di TV")
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri.trimEnd('/')
        if (s.method == Method.POST && path == "/api/pair") return pair(s)
        if (path == "/api/hello") return json(hello()) // unauthenticated: lets the phone check it found a Kids Home TV
        if (!CompanionPairing.isAuthorized(ctx, s.headers["authorization"])) {
            return error(Response.Status.UNAUTHORIZED, "Belum terhubung, pasangkan HP lagi")
        }
        val id = s.parameters["id"]?.firstOrNull()
        return when {
            s.method == Method.GET && path == "/api/info" -> json(info())
            s.method == Method.GET && path == "/api/videos" -> json(JSONObject().put("videos", videos()))
            s.method == Method.GET && path == "/api/thumb" -> thumb(id)
            s.method == Method.PUT && path == "/api/videos" -> upload(s)
            s.method == Method.DELETE && path == "/api/videos" -> delete(id)
            s.method == Method.POST && path == "/api/rename" -> rename(id, s.parameters["title"]?.firstOrNull())
            s.method == Method.POST && path == "/api/reset-progress" -> resetProgress(id)
            s.method == Method.POST && path == "/api/play" -> play(id)
            s.method == Method.GET && path == "/api/screentime" -> json(screenTime(ScreenTime.refresh(ctx)))
            s.method == Method.POST && path == "/api/screentime/limit" -> {
                val min = s.parameters["min"]?.firstOrNull()?.toIntOrNull() ?: return error(Response.Status.BAD_REQUEST, "Angka menit tidak valid")
                ScreenTime.setDailyLimitMin(ctx, min)
                changed("limit=$min")
            }
            s.method == Method.POST && path == "/api/screentime/bonus" -> {
                val min = s.parameters["min"]?.firstOrNull()?.toIntOrNull()?.takeIf { it in -180..180 && it != 0 }
                    ?: return error(Response.Status.BAD_REQUEST, "Angka menit tidak valid")
                ScreenTime.addBonus(ctx, min)
                changed("bonus+=$min")
            }
            s.method == Method.POST && path == "/api/screentime/stop" -> { ScreenTime.stopNow(ctx); changed("stop") }
            s.method == Method.POST && path == "/api/screentime/skip-prayer" -> {
                if (ScreenTime.refresh(ctx).prayerBreak == null) return error(Response.Status.CONFLICT, "Tidak sedang istirahat sholat")
                ScreenTime.skipCurrentPrayerBreak(ctx)
                changed("skip-prayer")
            }
            s.method == Method.POST && path == "/api/unpair" -> { CompanionPairing.forget(ctx, s.headers["authorization"]); json(JSONObject().put("ok", true)) }
            else -> error(Response.Status.NOT_FOUND, "Tidak ditemukan")
        }
    }

    // --- endpoints ---

    private fun hello() = JSONObject()
        .put("app", "kidshome").put("api", 1)
        .put("id", CompanionPairing.tvId(ctx)).put("name", CompanionPairing.tvName(ctx))

    private fun pair(s: IHTTPSession): Response {
        val body = JSONObject(readBody(s))
        val token = CompanionPairing.pair(ctx, body.optString("code"), body.optString("phone"))
            ?: return error(Response.Status.FORBIDDEN, "Kode salah atau sudah kedaluwarsa")
        return json(hello().put("token", token))
    }

    /** After a time change from the phone: let the TV act on it now, and answer with the new state. */
    private fun changed(what: String): Response {
        val st = ScreenTime.refresh(ctx)
        Log.d(TAG, "screentime $what: used=${st.usedMs / 60_000}m budget=${st.budgetMs / 60_000}m blocked=${st.blocked}")
        ScreenTimeService.checkNow()
        return json(screenTime(st))
    }

    private fun screenTime(st: ScreenTimeState): JSONObject = JSONObject()
        .put("usedMs", st.usedMs)
        .put("budgetMs", st.budgetMs)
        .put("remainingMs", st.remainingMs)
        .put("limitMin", ScreenTime.dailyLimitMin(ctx))
        .put("bonusMin", ScreenTime.bonusMinToday(ctx))
        .put("minLimitMin", Config.MIN_LIMIT_MIN)
        .put("maxLimitMin", Config.MAX_LIMIT_MIN)
        .put("stepMin", Config.LIMIT_STEP_MIN)
        .put("timeUp", st.timeUp)
        .put("stopped", st.stopped)
        .put("hasUsagePermission", st.hasUsagePermission)
        .put("prayerBreak", st.prayerBreak?.let { p ->
            JSONObject().put("name", p.label).put("endsAt", st.prayerBreakEndsAt?.toLocalTime()?.toString() ?: "")
        } ?: JSONObject.NULL)
        .put("nextPrayer", st.upcomingPrayer?.let { (p, at) ->
            JSONObject().put("name", p.label).put("at", at.toLocalTime().toString())
        } ?: JSONObject.NULL)

    private fun info(): JSONObject {
        val st = StatFs(storagePath())
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        return hello()
            .put("version", version ?: "")
            .put("freeBytes", st.availableBytes)
            .put("totalBytes", st.totalBytes)
            .put("reserveBytes", VideoPaths.RESERVE_BYTES)
            .put("canWrite", VideoRepo.canWrite(ctx))
    }

    private fun videos(): JSONArray {
        val root = VideoRepo.root()
        val progress = VideoProgress.all.value
        val arr = JSONArray()
        runBlocking { VideoRepo.load(ctx) }.forEach { v ->
            val f = File(v.path)
            val p = progress[v.path]
            arr.put(
                JSONObject()
                    .put("id", VideoPaths.idOf(root, f))
                    .put("title", v.title)
                    .put("fileName", f.name)
                    .put("durationMs", v.durationMs)
                    .put("sizeBytes", f.length())
                    .put("addedAt", f.lastModified())
                    .put("progress", (p?.fraction(v.durationMs) ?: 0f).toDouble())
                    .put("positionMs", p?.positionMs ?: 0)
                    .put("watched", p?.watched == true)
            )
        }
        return arr
    }

    private fun thumb(id: String?): Response {
        val video = videoFor(id) ?: return error(Response.Status.NOT_FOUND, "Video tidak ada")
        val bmp = runBlocking { Thumbnails.load(ctx, video) } ?: return error(Response.Status.NOT_FOUND, "Tidak ada gambar")
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        return newFixedLengthResponse(Response.Status.OK, "image/jpeg", ByteArrayInputStream(bytes), bytes.size.toLong())
            .apply { addHeader("Cache-Control", "max-age=86400") }
    }

    private fun upload(s: IHTTPSession): Response {
        if (!VideoRepo.canWrite(ctx)) return error(Response.Status.FORBIDDEN, "Kids Home belum diizinkan menyimpan file di TV")
        val name = VideoPaths.sanitizeFileName(s.parameters["name"]?.firstOrNull().orEmpty())
            ?: return error(Response.Status.BAD_REQUEST, "Bukan file video")
        val length = s.headers["content-length"]?.toLongOrNull()
            ?: return error(Response.Status.LENGTH_REQUIRED, "Ukuran file tidak diketahui")
        if (!VideoPaths.fits(length, StatFs(storagePath()).availableBytes)) {
            return error(PAYLOAD_TOO_LARGE, "Penyimpanan TV tidak cukup")
        }
        val root = VideoRepo.root().apply { mkdirs() }
        var target = File(root, name)
        if (target.exists()) {
            val base = name.substringBeforeLast('.')
            val ext = name.substringAfterLast('.')
            target = (2..99).map { File(root, "$base ($it).$ext") }.firstOrNull { !it.exists() }
                ?: return error(Response.Status.CONFLICT, "Nama file sudah dipakai")
        }
        val part = File(root, ".${target.name}.part")
        try {
            part.outputStream().buffered(256 * 1024).use { out ->
                val input = s.inputStream
                val buf = ByteArray(256 * 1024)
                var left = length
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) throw IOException("upload ended early")
                    out.write(buf, 0, n)
                    left -= n
                }
            }
        } catch (e: IOException) {
            part.delete()
            Log.w(TAG, "upload of $name failed", e)
            return error(Response.Status.BAD_REQUEST, "Unggahan terputus")
        }
        if (!part.renameTo(target)) {
            part.delete()
            return error(Response.Status.INTERNAL_ERROR, "Gagal menyimpan video")
        }
        VideoRepo.added(ctx, target)
        return json(JSONObject().put("id", VideoPaths.idOf(root, target)).put("fileName", target.name))
    }

    private fun delete(id: String?): Response {
        val f = fileFor(id) ?: return error(Response.Status.NOT_FOUND, "Video tidak ada")
        if (!VideoRepo.canWrite(ctx)) return error(Response.Status.FORBIDDEN, "Kids Home belum diizinkan menghapus file di TV")
        return if (VideoRepo.delete(ctx, f)) json(JSONObject().put("ok", true))
        else error(Response.Status.INTERNAL_ERROR, "Gagal menghapus video")
    }

    private fun rename(id: String?, title: String?): Response {
        val f = fileFor(id) ?: return error(Response.Status.NOT_FOUND, "Video tidak ada")
        val clean = VideoPaths.cleanTitle(title.orEmpty()) ?: return error(Response.Status.BAD_REQUEST, "Nama tidak boleh kosong")
        val newName = "$clean.${f.extension.lowercase()}"
        if (newName == f.name) return json(JSONObject().put("id", id))
        val target = VideoRepo.rename(ctx, f, newName)
            ?: return error(Response.Status.CONFLICT, "Nama itu sudah dipakai video lain")
        return json(JSONObject().put("id", VideoPaths.idOf(VideoRepo.root(), target)))
    }

    private fun resetProgress(id: String?): Response {
        val f = fileFor(id) ?: return error(Response.Status.NOT_FOUND, "Video tidak ada")
        VideoProgress.remove(ctx, f.absolutePath)
        return json(JSONObject().put("ok", true))
    }

    private fun play(id: String?): Response {
        val f = fileFor(id) ?: return error(Response.Status.NOT_FOUND, "Video tidak ada")
        val st = ScreenTime.refresh(ctx)
        if (st.blocked) {
            val why = if (st.prayerBreak != null) "Sedang istirahat sholat" else "Waktu nonton hari ini sudah habis"
            return error(Response.Status.CONFLICT, "$why — tambah waktu di TV dulu")
        }
        main.post {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_PLAY_PATH, f.absolutePath)
            )
        }
        return json(JSONObject().put("ok", true))
    }

    // --- helpers ---

    /** The file for a video id, expressed under [VideoRepo.root] so paths match the home screen's. */
    private fun fileFor(id: String?): File? {
        val root = VideoRepo.root()
        val f = VideoPaths.resolveId(root, id ?: return null) ?: return null
        return File(root, VideoPaths.idOf(root, f)).takeIf { it.isFile }
    }

    private fun videoFor(id: String?): VideoItem? {
        val f = fileFor(id) ?: return null
        return VideoRepo.current().firstOrNull { it.path == f.absolutePath }
            ?: runBlocking { VideoRepo.load(ctx) }.firstOrNull { it.path == f.absolutePath }
    }

    @Suppress("DEPRECATION")
    private fun storagePath() = Environment.getExternalStorageDirectory().path

    private fun readBody(s: IHTTPSession): String {
        val len = s.headers["content-length"]?.toIntOrNull()?.coerceAtMost(16 * 1024) ?: 0
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = s.inputStream.read(buf, read, len - read)
            if (n < 0) break
            read += n
        }
        return String(buf, 0, read).ifBlank { "{}" }
    }

    private fun json(o: JSONObject): Response =
        newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", o.toString())

    private fun error(status: Response.IStatus, message: String): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", JSONObject().put("error", message).toString())

    companion object {
        private const val TAG = "KidsHomeServer"
        private const val SOCKET_READ_TIMEOUT_MS = 60_000
        private val PAYLOAD_TOO_LARGE = object : Response.IStatus {
            override fun getDescription() = "413 Payload Too Large"
            override fun getRequestStatus() = 413
        }
    }
}
