package com.zulfakar.kidshome.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.net.URL

/** Downloads queued links on the phone one at a time, in the foreground so it keeps going with the screen off. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running = false
    private lateinit var nm: NotificationManager
    private var wake: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Unduh video", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, NOTIF_ID, notification("Menyiapkan…", 0, true, null),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kidshome:download").apply { acquire(6 * 60 * 60_000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra(EXTRA_CANCEL)?.let { Downloads.cancel(this, it) }
        if (!running) {
            running = true
            scope.launch { runQueue() }
        }
        return START_NOT_STICKY
    }

    private suspend fun runQueue() {
        var done = 0
        var failed = 0
        try {
            if (Downloads.ready.value != true) Downloads.ready.first { it != null }
            while (true) {
                val item = Downloads.nextQueued() ?: break
                if (Downloads.ready.value != true) {
                    Downloads.update(this, item.id) { it.copy(status = DlStatus.Failed, error = "Mesin unduh gagal disiapkan") }
                    failed++
                    continue
                }
                when (downloadOne(item)) { true -> done++; false -> failed++; null -> {} }
            }
        } finally {
            running = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            if (done + failed > 0) {
                nm.notify(NOTIF_DONE_ID, Notification.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(if (failed == 0) "$done video selesai diunduh" else "$done selesai, $failed gagal")
                    .setContentIntent(openApp()).setAutoCancel(true).build())
            }
            stopSelf()
        }
    }

    /** true = done, false = failed, null = cancelled. */
    private fun downloadOne(item: DlItem): Boolean? {
        Downloads.update(this, item.id) { it.copy(status = DlStatus.Downloading, progress = 0f, error = null) }
        val dir = Downloads.dir(this)
        saveThumb(item)
        Downloads.partialFiles(this, item.id).forEach { it.delete() }
        val req = YoutubeDLRequest(item.url)
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("-f", Downloads.formatFor(item.height))
            .addOption("--merge-output-format", "mp4")
            .addOption("-o", File(dir, "${item.id}.%(ext)s").absolutePath)
        val process = "dl-${item.id}"
        Downloads.currentProcess = process
        var lastUi = 0L
        return try {
            YoutubeDL.getInstance().execute(req, process) { progress, eta, _ ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUi > 700 && progress >= 0) {
                    lastUi = now
                    Downloads.update(this, item.id) { it.copy(progress = progress / 100f, etaSec = eta) }
                    nm.notify(NOTIF_ID, notification(item.title, progress.toInt(), false, item.id))
                }
            }
            val file = Downloads.partialFiles(this, item.id)
                .filter { it.extension in setOf("mp4", "mkv", "webm", "mov", "m4v") }
                .maxByOrNull { it.length() } ?: error("file not found after download")
            Downloads.update(this, item.id) {
                it.copy(status = DlStatus.Done, progress = 1f, file = file.absolutePath, sizeBytes = file.length())
            }
            val finished = Downloads.items.value.first { it.id == item.id }
            if (finished.autoSend && TvStore.load(this) != null) Uploads.enqueueDownload(this, finished)
            true
        } catch (e: YoutubeDL.CanceledException) {
            Downloads.partialFiles(this, item.id).forEach { it.delete() }
            null
        } catch (e: Throwable) {
            Log.w(TAG, "download failed: ${e.message}")
            if (Downloads.items.value.firstOrNull { it.id == item.id }?.status == DlStatus.Cancelled) {
                Downloads.partialFiles(this, item.id).forEach { it.delete() }
                return null
            }
            val (msg, engine) = Downloads.explain(e.message)
            Downloads.update(this, item.id) { it.copy(status = DlStatus.Failed, error = msg, engineProblem = engine) }
            false
        } finally {
            Downloads.currentProcess = null
        }
    }

    /** Keeps a small thumbnail next to the file, so the list works offline. */
    private fun saveThumb(item: DlItem) {
        val out = Downloads.thumbFile(this, item.id)
        if (out.exists() || item.thumbUrl == null) return
        runCatching {
            val bytes = URL(item.thumbUrl).openStream().use { it.readBytes() }
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return
            out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
        }
    }

    private fun notification(text: String, percent: Int, indeterminate: Boolean, id: String?): Notification {
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Mengunduh video")
            .setContentText(text)
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
        if (id != null) {
            val cancel = PendingIntent.getService(this, 7, Intent(this, DownloadService::class.java).putExtra(EXTRA_CANCEL, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(null, "Batal", cancel).build())
        }
        return b.build()
    }

    private fun openApp() = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 2),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onDestroy() {
        scope.cancel()
        runCatching { wake?.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "KidsDownloads"
        private const val CHANNEL = "download"
        private const val NOTIF_ID = 3
        private const val NOTIF_DONE_ID = 4
        private const val EXTRA_CANCEL = "cancel"
    }
}
