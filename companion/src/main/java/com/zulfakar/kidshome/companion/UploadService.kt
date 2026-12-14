package com.zulfakar.kidshome.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.HttpURLConnection
import java.util.UUID

enum class UploadStatus { Queued, Uploading, Done, Failed, Cancelled }

data class UploadItem(
    val key: String, val uri: Uri, val name: String, val size: Long,
    val sent: Long = 0, val bytesPerSec: Long = 0, val status: UploadStatus = UploadStatus.Queued, val error: String? = null,
    /** Set when this upload sends a video downloaded on the phone ([Downloads]). */
    val downloadId: String? = null,
) {
    val fraction get() = if (size > 0) (sent.toFloat() / size).coerceIn(0f, 1f) else 0f
}

/** Upload queue shared by the UI and [UploadService]. */
object Uploads {
    private val _items = MutableStateFlow<List<UploadItem>>(emptyList())
    val items: StateFlow<List<UploadItem>> = _items

    /** Bumped after each finished upload, so the video list refreshes. */
    val finished = MutableStateFlow(0)

    @Volatile var current: HttpURLConnection? = null
    @Volatile private var cancelled = setOf<String>()

    fun describe(ctx: Context, uri: Uri): Pair<String, Long>? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val name = c.getString(0) ?: return@use null
            val size = if (c.isNull(1)) -1L else c.getLong(1)
            name to size
        }
    }.getOrNull()

    fun enqueue(ctx: Context, files: List<Triple<Uri, String, Long>>) {
        _items.value = _items.value.filter { it.status == UploadStatus.Queued || it.status == UploadStatus.Uploading } +
            files.map { (uri, name, size) -> UploadItem(UUID.randomUUID().toString(), uri, name, size) }
        ContextCompat.startForegroundService(ctx, Intent(ctx, UploadService::class.java))
    }

    /** Sends a video downloaded on the phone. */
    fun enqueueDownload(ctx: Context, item: DlItem) {
        val f = java.io.File(item.file ?: return)
        if (!f.exists()) return
        _items.value = _items.value.filter { it.status == UploadStatus.Queued || it.status == UploadStatus.Uploading } +
            UploadItem(UUID.randomUUID().toString(), Uri.fromFile(f), item.tvFileName, f.length(), downloadId = item.id)
        ContextCompat.startForegroundService(ctx, Intent(ctx, UploadService::class.java))
    }

    fun cancel(key: String) {
        cancelled = cancelled + key
        val item = _items.value.firstOrNull { it.key == key } ?: return
        if (item.status == UploadStatus.Uploading) runCatching { current?.disconnect() }
        update(key) { it.copy(status = UploadStatus.Cancelled) }
    }

    fun clearFinished() {
        _items.value = _items.value.filter { it.status == UploadStatus.Queued || it.status == UploadStatus.Uploading }
    }

    fun isCancelled(key: String) = key in cancelled

    fun nextQueued(): UploadItem? = _items.value.firstOrNull { it.status == UploadStatus.Queued }

    fun update(key: String, f: (UploadItem) -> UploadItem) {
        _items.value = _items.value.map { if (it.key == key) f(it) else it }
    }
}

/** Sends queued videos to the TV one at a time, in the foreground so it keeps going with the screen off. */
class UploadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running = false
    private lateinit var nm: NotificationManager
    private var wake: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Unggah video", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, NOTIF_ID, notification("Menyiapkan…", 0, true),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kidshome:upload").apply { acquire(6 * 60 * 60_000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            scope.launch { runQueue() }
        }
        return START_NOT_STICKY
    }

    private fun runQueue() {
        try {
            while (true) {
                val tv = TvStore.load(this) ?: break
                val item = Uploads.nextQueued() ?: break
                uploadOne(tv, item)
            }
        } finally {
            running = false
            val failed = Uploads.items.value.count { it.status == UploadStatus.Failed }
            val done = Uploads.items.value.count { it.status == UploadStatus.Done }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            if (done + failed > 0) {
                nm.notify(NOTIF_DONE_ID, Notification.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                    .setContentTitle(if (failed == 0) "$done video terkirim ke TV" else "$done terkirim, $failed gagal")
                    .setContentIntent(openApp()).setAutoCancel(true).build())
            }
            stopSelf()
        }
    }

    private fun uploadOne(tv: SavedTv, item: UploadItem) {
        Uploads.update(item.key) { it.copy(status = UploadStatus.Uploading, sent = 0) }
        val api = TvApi(tv)
        var conn: HttpURLConnection? = null
        try {
            conn = api.open("/api/videos", "PUT", mapOf("name" to item.name), timeoutMs = 120_000).apply {
                doOutput = true
                setFixedLengthStreamingMode(item.size)
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            Uploads.current = conn
            val start = SystemClock.elapsedRealtime()
            var lastUi = 0L
            contentResolver.openInputStream(item.uri)!!.use { input ->
                conn.outputStream.use { out ->
                    val buf = ByteArray(256 * 1024)
                    var sent = 0L
                    while (true) {
                        if (Uploads.isCancelled(item.key)) throw IOException("cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUi > 500) {
                            lastUi = now
                            val speed = sent * 1000 / (now - start).coerceAtLeast(1)
                            Uploads.update(item.key) { it.copy(sent = sent, bytesPerSec = speed) }
                            nm.notify(NOTIF_ID, notification(item.name, (sent * 100 / item.size.coerceAtLeast(1)).toInt(), false))
                        }
                    }
                }
            }
            TvApi.readJson(conn)
            Uploads.update(item.key) { it.copy(sent = item.size, status = UploadStatus.Done) }
            item.downloadId?.let { Downloads.markSent(this, it) }
            Uploads.finished.value++
        } catch (e: Exception) {
            if (Uploads.isCancelled(item.key)) {
                Uploads.update(item.key) { it.copy(status = UploadStatus.Cancelled) }
            } else {
                val msg = (e as? TvException)?.message ?: "Koneksi ke TV terputus"
                Uploads.update(item.key) { it.copy(status = UploadStatus.Failed, error = msg) }
            }
        } finally {
            Uploads.current = null
            conn?.disconnect()
        }
    }

    private fun notification(text: String, percent: Int, indeterminate: Boolean): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Mengirim video ke TV")
            .setContentText(text)
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .build()

    private fun openApp() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onDestroy() {
        scope.cancel()
        runCatching { wake?.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "upload"
        private const val NOTIF_ID = 1
        private const val NOTIF_DONE_ID = 2
    }
}
