package com.zulfakar.kidshome

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

data class VideoItem(
    val path: String,
    val uri: Uri,
    val title: String,
    val durationMs: Long,
)

/** Videos from [Config.VIDEO_FOLDER] (subfolders included), newest first. */
object VideoRepo {
    private val EXTENSIONS = VideoPaths.EXTENSIONS

    @Volatile private var lastSignature: String? = null
    @Volatile private var lastItems: List<VideoItem> = emptyList()
    private val loadLock = Mutex()

    /** Bumped when the companion app adds, deletes or renames a video, so the home grid reloads. */
    val changed = MutableStateFlow(0)

    @Suppress("DEPRECATION")
    fun root(): File = File(Environment.getExternalStorageDirectory(), Config.VIDEO_FOLDER)

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun load(ctx: Context): List<VideoItem> = withContext(Dispatchers.IO) { loadLock.withLock { loadLocked(ctx) } }

    private suspend fun loadLocked(ctx: Context): List<VideoItem> {
        if (!hasPermission(ctx)) return emptyList()
        val dir = root()
        val files = dir.walkTopDown()
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in EXTENSIONS }
            .sortedByDescending { it.lastModified() }
            .take(Config.MAX_VIDEOS)
            .toList()
        // Skip the media scan when nothing in the folder changed since last time.
        val signature = files.joinToString("|") { "${it.path}:${it.lastModified()}:${it.length()}" }
        if (signature == lastSignature) return lastItems

        val uris = scan(ctx, files.map { it.absolutePath })
        val items = files.mapNotNull { f ->
            val uri = uris[f.absolutePath] ?: return@mapNotNull null
            VideoItem(f.absolutePath, uri, prettyTitle(f.nameWithoutExtension), duration(ctx, uri))
        }
        lastSignature = signature
        lastItems = items
        return items
    }

    fun canWrite(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** Deletes [file] plus its media-index row, thumbnail and saved progress. */
    fun delete(ctx: Context, file: File): Boolean {
        Thumbnails.forget(ctx, file)
        if (!file.delete()) return false
        forgetInMediaStore(ctx, file)
        VideoProgress.remove(ctx, file.absolutePath)
        changed.value++
        return true
    }

    /** Renames [file] to [newName] in the same folder; keeps its saved progress. Returns the new file. */
    fun rename(ctx: Context, file: File, newName: String): File? {
        val target = File(file.parentFile, newName)
        if (target.exists()) return null
        Thumbnails.forget(ctx, file)
        if (!file.renameTo(target)) return null
        forgetInMediaStore(ctx, file)
        VideoProgress.move(ctx, file.absolutePath, target.absolutePath)
        MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), null, null)
        changed.value++
        return target
    }

    /** A new file finished uploading. */
    fun added(ctx: Context, file: File) {
        MediaScannerConnection.scanFile(ctx, arrayOf(file.absolutePath), null, null)
        changed.value++
    }

    private fun forgetInMediaStore(ctx: Context, file: File) {
        runCatching {
            @Suppress("DEPRECATION")
            ctx.contentResolver.delete(
                MediaStore.Files.getContentUri("external"),
                "${MediaStore.MediaColumns.DATA}=?", arrayOf(file.absolutePath),
            )
        }
    }

    /** Asks the media scanner to index the files (adb-pushed files often aren't) and returns their content URIs. */
    private suspend fun scan(ctx: Context, paths: List<String>): Map<String, Uri> {
        if (paths.isEmpty()) return emptyMap()
        val result = HashMap<String, Uri>()
        withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                var remaining = paths.size
                MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { path, uri ->
                    synchronized(result) {
                        if (uri != null) result[path] = uri
                        remaining--
                        if (remaining == 0 && cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
        return synchronized(result) { HashMap(result) }
    }

    private fun duration(ctx: Context, uri: Uri): Long = runCatching {
        ctx.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.DURATION), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    /** "my_video-file.720p" -> "my video file 720p"; drops common junk prefixes. */
    private fun prettyTitle(name: String): String =
        name.replace(Regex("^(vidssave\\.com|y2mate\\.com|savefrom\\.net)\\s*", RegexOption.IGNORE_CASE), "")
            .replace('_', ' ').replace(Regex("\\s+"), " ").trim()
            .ifEmpty { name }

    /** The videos from the last [load], in home-screen order (newest first). */
    fun current(): List<VideoItem> = lastItems

    /** The video after [path] in home-screen order, or null after the last one. */
    fun nextAfter(path: String): VideoItem? {
        val list = lastItems
        val i = list.indexOfFirst { it.path == path }
        return if (i >= 0 && i + 1 < list.size) list[i + 1] else null
    }

    fun isPlayerInstalled(ctx: Context) =
        runCatching { ctx.packageManager.getPackageInfo(Config.VIDEO_PLAYER_PKG, 0) }.isSuccess

    /**
     * Intent for VLC's player that reports back when it finishes (used for autoplay).
     * No NEW_TASK flag: a result is only delivered when VLC runs in our task.
     */
    fun playForResultIntent(video: VideoItem, startMs: Long = 0): Intent =
        Intent(Intent.ACTION_VIEW)
            .setComponent(android.content.ComponentName(Config.VIDEO_PLAYER_PKG, "org.videolan.vlc.gui.video.VideoPlayerActivity"))
            .setDataAndType(video.uri, "video/*")
            .putExtra("title", video.title)
            .apply {
                // VLC's player API: "position" (ms) to start at; "from_start" ignores VLC's own saved spot.
                if (startMs > 0) putExtra("position", startMs).putExtra("from_start", false)
                else putExtra("from_start", true)
            }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    fun playIntent(ctx: Context, video: VideoItem): Intent {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(video.uri, "video/*")
            .putExtra("title", video.title)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val vlcInstalled = runCatching { ctx.packageManager.getPackageInfo(Config.VIDEO_PLAYER_PKG, 0) }.isSuccess
        if (vlcInstalled) intent.setPackage(Config.VIDEO_PLAYER_PKG)
        return intent
    }
}

/**
 * Video thumbnails: memory cache -> disk cache -> MediaStore thumbnail -> a frame grabbed from the file.
 * (On the Mi Stick MediaStore can't generate video thumbnails, so the frame grab is what usually runs.)
 */
object Thumbnails {
    private val cache = LruCache<String, Bitmap>(24)

    fun cached(video: VideoItem): Bitmap? = cache.get(video.path)

    private fun diskFile(ctx: Context, file: File) =
        File(File(ctx.cacheDir, "thumbs").apply { mkdirs() },
            "${(file.path + file.lastModified() + file.length()).hashCode().toUInt()}.jpg")

    /** Drops the cached thumbnail of a file that is about to be deleted or renamed. */
    fun forget(ctx: Context, file: File) {
        cache.remove(file.absolutePath)
        runCatching { diskFile(ctx, file).delete() }
    }

    suspend fun load(ctx: Context, video: VideoItem): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(video.path)?.let { return@withContext it }
        val file = File(video.path)
        val diskFile = diskFile(ctx, file)
        val bmp = (if (diskFile.exists()) BitmapFactory.decodeFile(diskFile.path) else null)
            ?: runCatching { ctx.contentResolver.loadThumbnail(video.uri, Size(320, 180), null) }.getOrNull()
            ?: grabFrame(video)?.also { b ->
                runCatching { diskFile.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
            }
        bmp?.also { cache.put(video.path, it) }
    }

    /** A frame ~10% in (capped at 30 s) so intros/black first frames are skipped, scaled to 320×180. */
    private fun grabFrame(video: VideoItem): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(video.path)
            val atUs = (video.durationMs * 100).coerceIn(1_000_000, 30_000_000) // 10% of ms, in µs
            mmr.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
                ?: mmr.getFrameAtTime(atUs)?.let { Bitmap.createScaledBitmap(it, 320, 180, true) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}

fun formatClock(ms: Long): String {
    if (ms <= 0) return ""
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** How far a video has been watched. [watched] = played to the end at least once. */
data class WatchProgress(val positionMs: Long, val durationMs: Long, val watched: Boolean) {
    /** 0..1 for the progress bar (1 when watched and not restarted). */
    fun fraction(fallbackDurationMs: Long): Float {
        val dur = if (durationMs > 0) durationMs else fallbackDurationMs
        return when {
            positionMs > 0 && dur > 0 -> (positionMs.toFloat() / dur).coerceIn(0f, 1f)
            watched -> 1f
            else -> 0f
        }
    }
}

/** Per-video watch progress, saved from VLC's results. Keyed by file path. */
object VideoProgress {
    private const val PREFS = "progress"
    /** Shorter than this into a video, or this close to its end, counts as "start over". */
    private const val MIN_RESUME_MS = 10_000L
    private const val END_MARGIN_MS = 15_000L

    private val _all = MutableStateFlow<Map<String, WatchProgress>>(emptyMap())
    val all: StateFlow<Map<String, WatchProgress>> = _all

    fun load(ctx: Context) {
        val map = HashMap<String, WatchProgress>()
        // Forget videos that were deleted (only when we can actually see the folder).
        if (VideoRepo.hasPermission(ctx)) {
            val gone = prefs(ctx).all.keys.filter { !File(it).exists() }
            if (gone.isNotEmpty()) prefs(ctx).edit().apply { gone.forEach { remove(it) } }.apply()
        }
        prefs(ctx).all.forEach { (path, v) ->
            val parts = (v as? String)?.split(',') ?: return@forEach
            if (parts.size >= 3) {
                map[path] = WatchProgress(parts[0].toLongOrNull() ?: 0, parts[1].toLongOrNull() ?: 0, parts[2] == "1")
            }
        }
        _all.value = map
    }

    /** Where to start [video]: the saved spot, or 0 when barely started, finished, or nearly finished. */
    fun resumePositionMs(video: VideoItem): Long {
        val p = _all.value[video.path] ?: return 0
        val dur = if (p.durationMs > 0) p.durationMs else video.durationMs
        if (p.positionMs < MIN_RESUME_MS) return 0
        if (dur > 0 && p.positionMs > dur - END_MARGIN_MS) return 0
        return p.positionMs
    }

    /** Stopped part-way: remember the spot (keeps an earlier "watched" mark). */
    fun recordStopped(ctx: Context, path: String, positionMs: Long, durationMs: Long) {
        val old = _all.value[path]
        val nearEnd = durationMs > 0 && positionMs > durationMs - END_MARGIN_MS
        save(ctx, path, WatchProgress(if (nearEnd) 0 else positionMs, durationMs, (old?.watched == true) || nearEnd))
    }

    /** Played to the end: mark watched, next time starts from the beginning. */
    fun recordFinished(ctx: Context, path: String, durationMs: Long) =
        save(ctx, path, WatchProgress(0, durationMs, true))

    /** Clears a video's progress and "watched" badge. */
    fun remove(ctx: Context, path: String) {
        prefs(ctx).edit().remove(path).apply()
        _all.value = _all.value - path
    }

    /** Keeps progress when a video's file is renamed. */
    fun move(ctx: Context, from: String, to: String) {
        val p = _all.value[from] ?: return
        remove(ctx, from)
        save(ctx, to, p)
    }

    private fun save(ctx: Context, path: String, p: WatchProgress) {
        prefs(ctx).edit().putString(path, "${p.positionMs},${p.durationMs},${if (p.watched) 1 else 0}").apply()
        _all.value = _all.value + (path to p)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
