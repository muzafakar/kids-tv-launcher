package com.zulfakar.kidshome.companion

import android.content.Context
import android.os.Environment
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

enum class DlStatus { Queued, Downloading, Done, Failed, Cancelled }

/** A video downloaded (or being downloaded) to the phone. */
data class DlItem(
    val id: String,
    val url: String,
    val title: String,
    val uploader: String = "",
    val durationSec: Int = 0,
    val thumbUrl: String? = null,
    val height: Int,
    val autoSend: Boolean,
    val status: DlStatus = DlStatus.Queued,
    val progress: Float = 0f,
    val etaSec: Long = 0,
    val file: String? = null,
    val sizeBytes: Long = 0,
    val error: String? = null,
    val engineProblem: Boolean = false,
    val sentToTv: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
) {
    val active get() = status == DlStatus.Queued || status == DlStatus.Downloading
    /** Name used when sending to the TV: the title, made safe for a file name. */
    val tvFileName: String get() {
        val ext = file?.substringAfterLast('.', "mp4") ?: "mp4"
        val clean = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(90)
        return (clean.ifEmpty { "Video" }) + "." + ext
    }
}

/** What "Cari" found for a link. */
data class LinkInfo(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Int,
    val thumbUrl: String?,
    /** Estimated size per quality (height → bytes, 0 = unknown). */
    val sizes: Map<Int, Long>,
)

/** yt-dlp + ffmpeg on the phone (the same engine ytdlnis uses) plus the list of downloads. */
object Downloads {
    private const val TAG = "KidsDownloads"
    val QUALITIES = listOf(360, 480, 720)

    /** null = still preparing; true = ready; false = failed to start. */
    val ready = MutableStateFlow<Boolean?>(null)
    val engineVersion = MutableStateFlow<String?>(null)

    private val _items = MutableStateFlow<List<DlItem>>(emptyList())
    val items: StateFlow<List<DlItem>> = _items

    @Volatile var currentProcess: String? = null

    fun init(app: Context) {
        _items.value = load(app).map {
            // A download that was running when the app was closed can't continue.
            if (it.active) it.copy(status = DlStatus.Failed, error = "Terhenti. Coba lagi.") else it
        }
        save(app)
        thread(name = "ytdl-init") {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                engineVersion.value = YoutubeDL.getInstance().version(app)
                ready.value = true
                // Sites change often: refresh yt-dlp about once a week.
                val p = prefs(app)
                if (System.currentTimeMillis() - p.getLong("engineUpdatedAt", 0) > 7 * 24 * 3600_000L) {
                    runCatching { updateEngine(app) }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "engine init failed", e)
                ready.value = false
            }
        }
    }

    /** Downloads the newest yt-dlp. Returns a message for the parent. */
    fun updateEngine(ctx: Context): String {
        val status = YoutubeDL.getInstance().updateYoutubeDL(ctx, YoutubeDL.UpdateChannel.STABLE)
        prefs(ctx).edit().putLong("engineUpdatedAt", System.currentTimeMillis()).apply()
        engineVersion.value = YoutubeDL.getInstance().version(ctx)
        return if (status == YoutubeDL.UpdateStatus.DONE) "Mesin unduh diperbarui (${engineVersion.value})"
        else "Mesin unduh sudah terbaru (${engineVersion.value})"
    }

    /** Looks up a link: title, thumbnail and estimated size per quality. Blocking. */
    fun fetchInfo(url: String): LinkInfo {
        val req = YoutubeDLRequest(url).addOption("--no-playlist")
        val info = YoutubeDL.getInstance().getInfo(req)
        val formats = info.formats.orEmpty()
        return LinkInfo(
            url = info.webpageUrl ?: url,
            title = info.title ?: info.fulltitle ?: "Video",
            uploader = info.uploader ?: "",
            durationSec = info.duration,
            thumbUrl = info.thumbnail,
            sizes = QUALITIES.associateWith { estimateSize(formats, it, info.duration) },
        )
    }

    /** Best guess of the file size at [height]: the chosen video stream plus the m4a audio. */
    internal fun estimateSize(formats: List<VideoFormat>, height: Int, durationSec: Int): Long {
        fun size(f: VideoFormat): Long = when {
            f.fileSize > 0 -> f.fileSize
            f.fileSizeApproximate > 0 -> f.fileSizeApproximate
            f.tbr > 0 && durationSec > 0 -> f.tbr.toLong() * 1000 / 8 * durationSec
            else -> 0
        }
        val videoOnly = formats.filter { it.vcodec != null && it.vcodec != "none" && it.acodec == "none" && it.height in 1..height }
        val video = videoOnly.filter { it.vcodec?.startsWith("avc1") == true }.maxByOrNull { it.height }
            ?: videoOnly.maxByOrNull { it.height }
        val audio = formats.filter { it.vcodec == "none" && it.ext == "m4a" }.maxByOrNull { it.abr }
        if (video != null && audio != null && size(video) > 0 && size(audio) > 0) return size(video) + size(audio)
        val combined = formats.filter { it.vcodec != "none" && it.acodec != null && it.acodec != "none" && it.height in 1..height }
            .maxByOrNull { it.height }
        return combined?.let { size(it) } ?: 0
    }

    /** yt-dlp format choice: H.264 + AAC in MP4, so VLC on the TV stick plays it smoothly. */
    internal fun formatFor(height: Int) =
        "bv*[height<=$height][vcodec^=avc1]+ba[ext=m4a]/b[height<=$height][ext=mp4]/bv*[height<=$height]+ba/b[height<=$height]/b"

    fun dir(ctx: Context): File =
        File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Kids Home").apply { mkdirs() }

    fun thumbFile(ctx: Context, id: String) = File(dir(ctx), "$id.jpg")

    fun enqueue(ctx: Context, info: LinkInfo, height: Int, autoSend: Boolean) {
        prefs(ctx).edit().putBoolean("autoSend", autoSend).putInt("quality", height).apply()
        val item = DlItem(
            id = UUID.randomUUID().toString().take(12), url = info.url, title = info.title, uploader = info.uploader,
            durationSec = info.durationSec, thumbUrl = info.thumbUrl, height = height, autoSend = autoSend,
        )
        _items.value = listOf(item) + _items.value
        save(ctx)
        ContextCompat.startForegroundService(ctx, android.content.Intent(ctx, DownloadService::class.java))
    }

    fun retry(ctx: Context, id: String) {
        update(ctx, id) { it.copy(status = DlStatus.Queued, progress = 0f, error = null, engineProblem = false) }
        ContextCompat.startForegroundService(ctx, android.content.Intent(ctx, DownloadService::class.java))
    }

    fun cancel(ctx: Context, id: String) {
        val item = _items.value.firstOrNull { it.id == id } ?: return
        if (item.status == DlStatus.Downloading) currentProcess?.let { YoutubeDL.getInstance().destroyProcessById(it) }
        update(ctx, id) { it.copy(status = DlStatus.Cancelled, error = null) }
    }

    fun delete(ctx: Context, id: String) {
        val item = _items.value.firstOrNull { it.id == id } ?: return
        if (item.active) cancel(ctx, id)
        item.file?.let { File(it).delete() }
        thumbFile(ctx, id).delete()
        partialFiles(ctx, id).forEach { it.delete() }
        _items.value = _items.value.filterNot { it.id == id }
        save(ctx)
    }

    fun partialFiles(ctx: Context, id: String) =
        dir(ctx).listFiles { f -> f.name.startsWith("$id.") && f.extension != "jpg" }.orEmpty().toList()

    fun markSent(ctx: Context, id: String) = update(ctx, id) { it.copy(sentToTv = true) }

    fun nextQueued(): DlItem? = _items.value.lastOrNull { it.status == DlStatus.Queued } // oldest first

    fun autoSendDefault(ctx: Context) = prefs(ctx).getBoolean("autoSend", true)
    fun qualityDefault(ctx: Context) = prefs(ctx).getInt("quality", 480)

    fun update(ctx: Context, id: String, f: (DlItem) -> DlItem) {
        _items.value = _items.value.map { if (it.id == id) f(it) else it }
        // Progress ticks only live in memory; everything else is saved.
        val item = _items.value.firstOrNull { it.id == id }
        if (item?.status != DlStatus.Downloading || item.progress == 0f) save(ctx)
    }

    /** Short, parent-friendly reason from yt-dlp's error output, plus whether a newer engine might help. */
    internal fun explain(raw: String?): Pair<String, Boolean> {
        val m = raw.orEmpty()
        return when {
            m.contains("Unsupported URL", true) -> "Link ini tidak didukung" to false
            m.contains("Private video", true) -> "Video ini privat" to false
            m.contains("DRM", false) -> "Video ini dilindungi DRM dan tidak bisa diunduh" to false
            m.contains("confirm your age", true) || m.contains("age-restricted", true) -> "Video dibatasi umur (perlu login)" to false
            m.contains("not a bot", true) || m.contains("Sign in to confirm", true) ->
                "YouTube meminta verifikasi. Coba lagi nanti atau perbarui mesin unduh." to true
            m.contains("Unable to resolve", true) || m.contains("Failed to resolve", true) || m.contains("Network is unreachable", true) ->
                "Tidak ada internet" to false
            m.contains("No space left", true) -> "Penyimpanan HP penuh" to false
            else -> {
                val line = m.lines().lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()
                ((line ?: "Gagal mengunduh").take(160)) to true
            }
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    private fun save(ctx: Context) {
        val arr = JSONArray()
        _items.value.forEach { d ->
            arr.put(JSONObject().put("id", d.id).put("url", d.url).put("title", d.title).put("uploader", d.uploader)
                .put("durationSec", d.durationSec).put("thumbUrl", d.thumbUrl).put("height", d.height)
                .put("autoSend", d.autoSend).put("status", d.status.name).put("file", d.file).put("sizeBytes", d.sizeBytes)
                .put("error", d.error).put("engineProblem", d.engineProblem).put("sentToTv", d.sentToTv).put("addedAt", d.addedAt))
        }
        prefs(ctx).edit().putString("items", arr.toString()).apply()
    }

    private fun load(ctx: Context): List<DlItem> = runCatching {
        val arr = JSONArray(prefs(ctx).getString("items", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            DlItem(
                id = o.getString("id"), url = o.getString("url"), title = o.optString("title", "Video"),
                uploader = o.optString("uploader"), durationSec = o.optInt("durationSec"),
                thumbUrl = o.optString("thumbUrl").takeIf { it.isNotEmpty() && it != "null" },
                height = o.optInt("height", 480), autoSend = o.optBoolean("autoSend"),
                status = runCatching { DlStatus.valueOf(o.optString("status")) }.getOrDefault(DlStatus.Failed),
                file = o.optString("file").takeIf { it.isNotEmpty() && it != "null" }, sizeBytes = o.optLong("sizeBytes"),
                error = o.optString("error").takeIf { it.isNotEmpty() && it != "null" }, engineProblem = o.optBoolean("engineProblem"),
                sentToTv = o.optBoolean("sentToTv"), addedAt = o.optLong("addedAt"),
                progress = if (o.optString("status") == "Done") 1f else 0f,
            )
        }.filter { it.status != DlStatus.Done || it.file?.let { f -> File(f).exists() } == true }
    }.getOrDefault(emptyList())
}
