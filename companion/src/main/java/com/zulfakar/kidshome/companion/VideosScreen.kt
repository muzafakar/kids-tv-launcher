package com.zulfakar.kidshome.companion

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

private val thumbCache = LruCache<String, Bitmap>(60)

/** Step 2: the TV's videos, storage, uploads and per-video actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideosScreen(tv: SavedTv, onTvMoved: (SavedTv) -> Unit, onForget: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val api = remember(tv) { TvApi(tv) }
    var info by remember { mutableStateOf<TvInfo?>(null) }
    var videos by remember { mutableStateOf<List<TvVideo>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var unpaired by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<TvVideo?>(null) }
    var deleting by remember { mutableStateOf<TvVideo?>(null) }
    var tab by rememberSaveable { mutableStateOf(0) } // 0 = Waktu, 1 = Video, 2 = Unduh, 3 = Remote
    val incomingTab by Incoming.tab.collectAsState()
    LaunchedEffect(incomingTab) { incomingTab?.let { tab = it; Incoming.tab.value = null } }
    var time by remember { mutableStateOf<TvScreenTime?>(null) }
    var timeProblem by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val uploads by Uploads.items.collectAsState()
    val finished by Uploads.finished.collectAsState()

    fun toast(msg: String) = scope.launch { snackbar.showSnackbar(msg) }

    /** The TV's IP may have changed: look for the same TV on the network. */
    suspend fun findTvAgain(): Boolean {
        val d = TvDiscovery(ctx)
        d.start()
        val match = withTimeoutOrNull(8_000) { d.tvs.first { list -> list.any { it.id == tv.id } } }
            ?.first { it.id == tv.id }
        d.stop()
        if (match != null && (match.host != tv.host || match.port != tv.port)) {
            onTvMoved(tv.copy(host = match.host, port = match.port))
            return true
        }
        return false
    }

    suspend fun reload() {
        loading = true
        try {
            info = api.info()
            videos = api.videos()
            problem = null
        } catch (e: TvException) {
            if (e.status == 401) unpaired = true else problem = e.message
        } catch (e: IOException) {
            problem = "TV tidak terjangkau. Pastikan TV menyala dan HP di Wi-Fi yang sama."
            if (findTvAgain()) problem = null
        } finally {
            loading = false
        }
    }

    suspend fun act(okMessage: String, block: suspend () -> Unit) {
        try {
            block()
            toast(okMessage)
            reload()
        } catch (e: TvException) {
            if (e.status == 401) unpaired = true else toast(e.message ?: "Gagal")
        } catch (e: IOException) {
            toast("TV tidak terjangkau")
        }
    }

    LaunchedEffect(tv, finished) { reload() }

    suspend fun loadTime() {
        try {
            time = api.screenTime()
            timeProblem = null
        } catch (e: TvException) {
            if (e.status == 401) unpaired = true else timeProblem = e.message
        } catch (e: IOException) {
            timeProblem = "TV tidak terjangkau. Pastikan TV menyala dan HP di Wi-Fi yang sama."
        }
    }

    /** Sends a screen-time change and shows the TV's new state right away. */
    fun timeAction(message: (TvScreenTime) -> String, block: suspend () -> TvScreenTime) = scope.launch {
        try {
            val t = block()
            time = t
            timeProblem = null
            toast(message(t))
        } catch (e: TvException) {
            if (e.status == 401) unpaired = true else toast(e.message ?: "Gagal")
        } catch (e: IOException) {
            toast("TV tidak terjangkau")
        }
    }

    // Live view of the TV's timer while the app is on screen.
    LaunchedEffect(tv) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                loadTime()
                delay(5_000)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val files = uris.mapNotNull { uri ->
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Uploads.describe(ctx, uri)?.let { (name, size) -> Triple(uri, name, size) }
        }.filter { it.third > 0 }
        val total = files.sumOf { it.third }
        val room = info?.usableBytes
        when {
            files.isEmpty() -> toast("File tidak bisa dibaca")
            room != null && total > room ->
                toast("Tidak cukup tempat: perlu ${formatBytes(total)}, tersedia ${formatBytes(room)} di TV")
            else -> { Uploads.enqueue(ctx, files); toast("Mengirim ${files.size} video ke TV…") }
        }
    }

    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
                title = {
                    Column {
                        Text(when (tab) { 0 -> "Waktu nonton"; 1 -> "Video anak"; 2 -> "Unduh video"; else -> "Remote TV" }, fontWeight = FontWeight.Bold, color = Ink)
                        val t = time
                        val left = when {
                            t == null -> ""
                            t.prayerBreak != null -> " · 🕌 istirahat sholat"
                            t.timeUp -> " · ⛔ waktu habis"
                            else -> " · ⏳ sisa ${TvApi.formatShort(t.remainingMs)}"
                        }
                        Text("📺 ${tv.name}$left", fontSize = 13.sp, color = InkSoft)
                    }
                },
                actions = {
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("⋮", fontSize = 22.sp, color = Ink) }
                        DropdownMenu(menuOpen, { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Muat ulang") }, onClick = { menuOpen = false; scope.launch { reload(); loadTime() } })
                            DropdownMenuItem(text = { Text("Perbarui mesin unduh") }, onClick = {
                                menuOpen = false
                                toast("Memperbarui mesin unduh…")
                                scope.launch {
                                    toast(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        if (Downloads.ready.value != true) "Mesin unduh belum siap"
                                        else runCatching { Downloads.updateEngine(ctx) }.getOrElse { "Gagal memperbarui. Cek internet." }
                                    })
                                }
                            })
                            DropdownMenuItem(text = { Text("Ganti / putuskan TV") }, onClick = { menuOpen = false; onForget() })
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                val colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFFEDE7F6))
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, colors = colors,
                    icon = { Text("⏳", fontSize = 20.sp) }, label = { Text("Waktu") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, colors = colors,
                    icon = { Text("🎬", fontSize = 20.sp) }, label = { Text("Video") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, colors = colors,
                    icon = { Text("⬇", fontSize = 20.sp) }, label = { Text("Unduh") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, colors = colors,
                    icon = { Text("🎮", fontSize = 20.sp) }, label = { Text("Remote") })
            }
        },
        floatingActionButton = {
            if (tab == 1 && videos != null && info?.canWrite != false) {
                ExtendedFloatingActionButton(
                    onClick = { picker.launch(arrayOf("video/*")) },
                    containerColor = Pink, contentColor = Color.White,
                    text = { Text("Tambah video", fontWeight = FontWeight.SemiBold) },
                    icon = { Text("＋", fontSize = 20.sp, color = Color.White) },
                )
            }
        },
    ) { pad ->
        if (tab == 3) {
            Box(Modifier.padding(pad)) { RemoteContent(tv = tv, toast = { toast(it) }) }
            return@Scaffold
        }
        if (tab == 2) {
            Box(Modifier.padding(pad)) { DownloadContent(tvInfo = info, toast = { toast(it) }) }
            return@Scaffold
        }
        if (tab == 0) {
            var refreshing by remember { mutableStateOf(false) }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { scope.launch { refreshing = true; loadTime(); refreshing = false } },
                modifier = Modifier.padding(pad),
            ) {
                TimeContent(
                    st = time, problem = timeProblem,
                    onAddTime = { m -> timeAction({ "Ditambah $m menit · sisa ${TvApi.formatMinutes(it.remainingMs)}" }) { api.addTime(m) } },
                    onSetLimit = { m -> timeAction({ "Batas harian: ${TvApi.formatMinutes(m * 60_000L)} · sisa ${TvApi.formatMinutes(it.remainingMs)}" }) { api.setLimit(m) } },
                    onStop = { timeAction({ if (it.timeUp) "TV dihentikan ⏹" else "TV belum berhenti, coba lagi" }) { api.stopNow() } },
                    onSkipPrayer = { timeAction({ "Boleh nonton lagi" }) { api.skipPrayer() } },
                )
            }
            return@Scaffold
        }
        PullToRefreshBox(isRefreshing = loading, onRefresh = { scope.launch { reload() } }, modifier = Modifier.padding(pad)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                info?.let { i -> item { StorageCard(i) } }
                if (info?.canWrite == false) item {
                    Notice("TV belum mengizinkan Kids Home menyimpan file. Buka Kids Home di TV sekali dan izinkan akses penyimpanan.")
                }
                problem?.let { p -> item { Notice(p) } }
                if (uploads.isNotEmpty()) {
                    items(uploads, key = { it.key }) { UploadCard(it) }
                    if (uploads.none { it.status == UploadStatus.Queued || it.status == UploadStatus.Uploading }) item {
                        TextButton(onClick = { Uploads.clearFinished() }) { Text("Bersihkan daftar unggahan") }
                    }
                }
                val list = videos
                if (list != null && list.isEmpty()) item {
                    Text("Belum ada video di TV. Tekan Tambah video untuk mengirim dari HP.", color = InkSoft,
                        modifier = Modifier.padding(vertical = 24.dp))
                }
                if (list != null) items(list, key = { it.id }) { v ->
                    VideoCard(
                        api = api, video = v,
                        onPlay = { scope.launch { act("Diputar di TV ▶") { api.play(v.id) } } },
                        onRename = { renaming = v },
                        onReset = { scope.launch { act("Tontonan direset") { api.resetProgress(v.id) } } },
                        onDelete = { deleting = v },
                    )
                }
            }
        }
    }

    renaming?.let { v ->
        var title by remember(v) { mutableStateOf(v.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Ganti nama") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                Button(onClick = {
                    renaming = null
                    scope.launch { act("Nama diganti") { api.rename(v.id, title.trim()); thumbCache.remove(v.id) } }
                }, enabled = title.isNotBlank()) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Batal") } },
        )
    }
    deleting?.let { v ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus video?") },
            text = { Text("\"${v.title}\" akan dihapus dari TV (${formatBytes(v.sizeBytes)}). Ini tidak bisa dibatalkan.") },
            confirmButton = {
                Button(
                    onClick = {
                        deleting = null
                        scope.launch { act("Video dihapus") { api.delete(v.id); thumbCache.remove(v.id) } }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD1495B)),
                ) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal") } },
        )
    }
    if (unpaired) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("HP tidak terhubung lagi") },
            text = { Text("TV sudah memutuskan HP ini. Pasangkan lagi dengan kode baru dari TV.") },
            confirmButton = { Button(onClick = { unpaired = false; onForget() }) { Text("Pasangkan lagi") } },
        )
    }
}

@Composable
private fun StorageCard(info: TvInfo) {
    val used = (info.totalBytes - info.freeBytes).coerceAtLeast(0)
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("💾 ${formatBytes(info.freeBytes)} kosong dari ${formatBytes(info.totalBytes)}",
                fontWeight = FontWeight.SemiBold, color = Ink)
            LinearProgressIndicator(
                progress = { if (info.totalBytes > 0) used.toFloat() / info.totalBytes else 0f },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = if (info.usableBytes < 500L * 1024 * 1024) Color(0xFFD1495B) else Purple,
                trackColor = Color(0xFFEDE7F6),
            )
            Text("Bisa menambah sampai ${formatBytes(info.usableBytes)} video", fontSize = 13.sp, color = InkSoft)
        }
    }
}

@Composable
private fun Notice(text: String) {
    Text(text, color = Color(0xFF8A4B00), fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().background(Color(0xFFFFE8C2), RoundedCornerShape(14.dp)).padding(14.dp))
}

@Composable
private fun UploadCard(u: UploadItem) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3EEFF)), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("⬆", fontSize = 18.sp)
                Spacer(Modifier.width(8.dp))
                Text(u.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink, fontWeight = FontWeight.Medium)
                if (u.status == UploadStatus.Queued || u.status == UploadStatus.Uploading) {
                    TextButton(onClick = { Uploads.cancel(u.key) }) { Text("Batal") }
                }
            }
            when (u.status) {
                UploadStatus.Uploading -> {
                    LinearProgressIndicator(progress = { u.fraction }, modifier = Modifier.fillMaxWidth(), color = Pink, trackColor = Color.White)
                    Text("${(u.fraction * 100).toInt()}% · ${formatBytes(u.sent)} dari ${formatBytes(u.size)} · ${formatBytes(u.bytesPerSec)}/s",
                        fontSize = 13.sp, color = InkSoft)
                }
                UploadStatus.Queued -> Text("Menunggu · ${formatBytes(u.size)}", fontSize = 13.sp, color = InkSoft)
                UploadStatus.Done -> Text("✓ Terkirim ke TV", fontSize = 13.sp, color = Mint, fontWeight = FontWeight.SemiBold)
                UploadStatus.Failed -> Text("✕ Gagal: ${u.error}", fontSize = 13.sp, color = Color(0xFFD1495B))
                UploadStatus.Cancelled -> Text("Dibatalkan", fontSize = 13.sp, color = InkSoft)
            }
        }
    }
}

@Composable
private fun VideoCard(api: TvApi, video: TvVideo, onPlay: () -> Unit, onRename: () -> Unit, onReset: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val thumb by produceState(thumbCache.get(video.id), video.id) {
        if (value == null) value = api.thumb(video.id)?.also { thumbCache.put(video.id, it) }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp), onClick = onPlay) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 128.dp, height = 72.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDE7F6))) {
                thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                if (video.durationMs > 0) {
                    Text(formatClock(video.durationMs), color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                            .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (video.watched) {
                        Text("✓ Ditonton", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(Mint, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(formatBytes(video.sizeBytes), color = InkSoft, fontSize = 12.sp)
                }
                if (video.progress > 0f) {
                    LinearProgressIndicator(progress = { video.progress }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = Pink, trackColor = Color(0xFFF0F0F0))
                }
            }
            Box {
                TextButton(onClick = { menu = true }) { Text("⋮", fontSize = 22.sp, color = Ink) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("▶  Putar di TV") }, onClick = { menu = false; onPlay() })
                    DropdownMenuItem(text = { Text("✎  Ganti nama") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("↺  Reset tontonan") }, onClick = { menu = false; onReset() },
                        enabled = video.progress > 0f || video.watched)
                    DropdownMenuItem(text = { Text("🗑  Hapus", color = Color(0xFFD1495B)) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
