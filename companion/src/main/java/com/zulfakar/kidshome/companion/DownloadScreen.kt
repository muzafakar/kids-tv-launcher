package com.zulfakar.kidshome.companion

import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

private val Red = Color(0xFFD1495B)
private val webThumbs = LruCache<String, Bitmap>(20)

/** Tab 3: download a video on the phone (yt-dlp), keep it, and send it to the TV. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadContent(tvInfo: TvInfo?, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ready by Downloads.ready.collectAsState()
    val items by Downloads.items.collectAsState()
    val uploads by Uploads.items.collectAsState()
    val shared by Incoming.link.collectAsState()
    val engine by Downloads.engineVersion.collectAsState()
    var url by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<LinkInfo?>(null) }
    var deleting by remember { mutableStateOf<DlItem?>(null) }

    fun search() {
        val link = url.trim()
        if (!link.startsWith("http")) { searchError = "Tempel link video (diawali http)"; return }
        searching = true
        searchError = null
        scope.launch {
            try {
                found = withContext(Dispatchers.IO) { Downloads.fetchInfo(link) }
            } catch (e: Throwable) {
                searchError = Downloads.explain(e.message).first
            } finally {
                searching = false
            }
        }
    }

    // A link shared from YouTube or the browser: fill it in and look it up.
    LaunchedEffect(shared, ready) {
        val s = shared ?: return@LaunchedEffect
        url = s
        if (ready == true) { Incoming.link.value = null; search() }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Unduh dari link", fontWeight = FontWeight.SemiBold, color = Ink)
                    OutlinedTextField(
                        url, { url = it; searchError = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://youtube.com/watch?v=…") },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = {
                            val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                            val link = Regex("https?://\\S+").find(text)?.value
                            if (link != null) { url = link; searchError = null } else toast("Tidak ada link di papan klip")
                        }) { Text("📋 Tempel") }
                        Spacer(Modifier.weight(1f))
                        if (searching) CircularProgressIndicator(Modifier.size(24.dp), color = Purple, strokeWidth = 3.dp)
                        Button(onClick = { search() }, enabled = ready == true && !searching && url.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text("Cari") }
                    }
                    when (ready) {
                        null -> Text("Menyiapkan mesin unduh… (hanya lama di pembukaan pertama)", fontSize = 13.sp, color = InkSoft)
                        false -> Text("Mesin unduh gagal disiapkan. Tutup lalu buka lagi aplikasinya.", fontSize = 13.sp, color = Red)
                        true -> Text(searchError ?: "Tip: di YouTube, tekan Bagikan → Kids Home Companion.",
                            fontSize = 13.sp, color = if (searchError != null) Red else InkSoft)
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(top = 6.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Di HP", fontWeight = FontWeight.SemiBold, color = Ink, modifier = Modifier.weight(1f))
                Text("${formatBytes(items.sumOf { if (it.status == DlStatus.Done) it.sizeBytes else 0L })} dipakai", fontSize = 13.sp, color = InkSoft)
            }
        }
        engine?.let { v -> item(key = "engine") {
            Text("Mesin unduh: yt-dlp $v", fontSize = 12.sp, color = InkSoft, modifier = Modifier.padding(horizontal = 4.dp))
        } }
        if (items.isEmpty()) item {
            Text("Belum ada unduhan. Video yang diunduh disimpan di HP, jadi bisa dikirim ke TV kapan saja. " +
                "File ini ikut terhapus kalau aplikasi dicopot.", color = InkSoft, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
        }
        items(items, key = { it.id }) { d ->
            val upload = uploads.lastOrNull { it.downloadId == d.id }
            DownloadCard(
                d = d, upload = upload,
                onSend = {
                    val room = tvInfo?.usableBytes
                    if (room != null && d.sizeBytes > room) toast("Tidak cukup tempat di TV (tersedia ${formatBytes(room)})")
                    else { Uploads.enqueueDownload(ctx, d); toast("Mengirim ke TV…") }
                },
                onPlay = {
                    val f = File(d.file ?: return@DownloadCard)
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                    runCatching {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }.onFailure { toast("Tidak ada pemutar video di HP") }
                },
                onRetry = { Downloads.retry(ctx, d.id) },
                onUpdateEngine = {
                    toast("Memperbarui mesin unduh…")
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) { runCatching { Downloads.updateEngine(ctx) }.getOrElse { "Gagal memperbarui. Cek internet." } }
                        toast(msg)
                        Downloads.retry(ctx, d.id)
                    }
                },
                onCancel = { Downloads.cancel(ctx, d.id) },
                onDelete = { deleting = d },
            )
        }
    }

    found?.let { info ->
        ConfirmSheet(info, tvInfo, onDismiss = { found = null }) { height, autoSend ->
            Downloads.enqueue(ctx, info, height, autoSend)
            found = null
            url = ""
            toast(if (autoSend) "Mengunduh… lalu dikirim ke TV" else "Mengunduh ke HP…")
        }
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus dari HP?") },
            text = { Text("\"${d.title}\" akan dihapus dari HP" + (if (d.sizeBytes > 0) " (${formatBytes(d.sizeBytes)})" else "") +
                ". Video yang sudah ada di TV tidak ikut terhapus.") },
            confirmButton = {
                Button(onClick = { Downloads.delete(ctx, d.id); deleting = null },
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmSheet(info: LinkInfo, tvInfo: TvInfo?, onDismiss: () -> Unit, onDownload: (Int, Boolean) -> Unit) {
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var height by remember { mutableStateOf(Downloads.qualityDefault(ctx).takeIf { it in Downloads.QUALITIES } ?: 480) }
    var autoSend by remember { mutableStateOf(Downloads.autoSendDefault(ctx)) }
    val size = info.sizes[height] ?: 0L
    val room = tvInfo?.usableBytes
    val tooBig = room != null && size > 0 && size > room
    val thumb by produceState(info.thumbUrl?.let { webThumbs.get(it) }, info.thumbUrl) {
        val u = info.thumbUrl ?: return@produceState
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = URL(u).openStream().use { it.readBytes() }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 2 })
            }.getOrNull()
        }?.also { webThumbs.put(u, it) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Bg) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color(0xFFEDE7F6))) {
                thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (info.durationSec > 0) {
                    Text(formatClock(info.durationSec * 1000L), color = Color.White, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                            .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            Text(info.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (info.uploader.isNotBlank()) Text(info.uploader, fontSize = 13.sp, color = InkSoft)

            Text("Kualitas", fontWeight = FontWeight.SemiBold, color = Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Downloads.QUALITIES.forEach { h ->
                    val s = info.sizes[h] ?: 0L
                    FilterChip(
                        selected = height == h, onClick = { height = h },
                        label = { Text(if (s > 0) "${h}p · ±${formatBytes(s)}" else "${h}p") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFE9E3FF)),
                    )
                }
            }
            Text("480p cukup untuk TV dan hemat tempat.", fontSize = 12.sp, color = InkSoft)

            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Kirim ke TV otomatis", fontWeight = FontWeight.Medium, color = Ink)
                        Text(if (autoSend) "Setelah selesai diunduh. Tetap disimpan di HP." else "Disimpan di HP saja. Kirim nanti dari daftar.",
                            fontSize = 12.sp, color = InkSoft)
                    }
                    Switch(autoSend, { autoSend = it }, colors = SwitchDefaults.colors(checkedTrackColor = Mint))
                }
            }
            if (tooBig && autoSend) {
                Text("Tempat di TV mungkin tidak cukup (tersedia ${formatBytes(room)}). Pilih kualitas lebih rendah atau simpan di HP saja.",
                    fontSize = 13.sp, color = Color(0xFF8A4B00),
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFFFE8C2), RoundedCornerShape(12.dp)).padding(12.dp))
            }
            Button(onClick = { onDownload(height, autoSend && !tooBig) }, modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Pink)) {
                Text("⬇  Unduh" + (if (size > 0) " (±${formatBytes(size)})" else ""), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DownloadCard(
    d: DlItem, upload: UploadItem?,
    onSend: () -> Unit, onPlay: () -> Unit, onRetry: () -> Unit, onUpdateEngine: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val thumb by produceState<Bitmap?>(null, d.id, d.status) {
        value = withContext(Dispatchers.IO) {
            Downloads.thumbFile(ctx, d.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDE7F6))) {
                    thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    if (d.durationSec > 0) {
                        Text(formatClock(d.durationSec * 1000L), color = Color.White, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(d.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                    StatusLine(d, upload)
                }
                Box {
                    TextButton(onClick = { menu = true }) { Text("⋮", fontSize = 22.sp, color = Ink) }
                    DropdownMenu(menu, { menu = false }) {
                        val done = d.status == DlStatus.Done
                        val sending = upload?.status == UploadStatus.Queued || upload?.status == UploadStatus.Uploading
                        if (d.active) DropdownMenuItem(text = { Text("■  Batal") }, onClick = { menu = false; onCancel() })
                        if (done) {
                            DropdownMenuItem(text = { Text(if (d.sentToTv) "📺  Kirim lagi ke TV" else "📺  Kirim ke TV") },
                                onClick = { menu = false; onSend() }, enabled = !sending)
                            DropdownMenuItem(text = { Text("▶  Putar di HP") }, onClick = { menu = false; onPlay() })
                        }
                        if (d.status == DlStatus.Failed || d.status == DlStatus.Cancelled) {
                            DropdownMenuItem(text = { Text("↻  Coba lagi") }, onClick = { menu = false; onRetry() })
                        }
                        DropdownMenuItem(text = { Text("🗑  Hapus dari HP", color = Red) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            if (d.status == DlStatus.Downloading) {
                LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = Pink, trackColor = Color(0xFFF0F0F0))
            }
            if (upload?.status == UploadStatus.Uploading) {
                LinearProgressIndicator(progress = { upload.fraction }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                    color = Purple, trackColor = Color(0xFFF0F0F0))
            }
            if (d.status == DlStatus.Failed && d.engineProblem) {
                Row {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onUpdateEngine) { Text("Perbarui mesin & coba lagi") }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(d: DlItem, upload: UploadItem?) {
    val (text, color) = when {
        d.status == DlStatus.Queued -> "Menunggu · ${d.height}p" to InkSoft
        d.status == DlStatus.Downloading -> {
            val eta = if (d.etaSec > 0) " · ${formatClock(d.etaSec * 1000)} lagi" else ""
            "Mengunduh ${(d.progress * 100).toInt()}%$eta" to Purple
        }
        d.status == DlStatus.Failed -> "✕ ${d.error ?: "Gagal"}" to Red
        d.status == DlStatus.Cancelled -> "Dibatalkan" to InkSoft
        upload?.status == UploadStatus.Uploading -> "Mengirim ke TV ${(upload.fraction * 100).toInt()}%" to Purple
        upload?.status == UploadStatus.Queued -> "Menunggu dikirim ke TV" to Purple
        upload?.status == UploadStatus.Failed -> "Gagal kirim ke TV: ${upload.error} · ${formatBytes(d.sizeBytes)}" to Red
        d.sentToTv -> "✓ Terkirim ke TV · ${formatBytes(d.sizeBytes)}" to Mint
        else -> "Di HP · ${d.height}p · ${formatBytes(d.sizeBytes)}" to InkSoft
    }
    Text(text, fontSize = 13.sp, color = color, fontWeight = if (color == Mint) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}
