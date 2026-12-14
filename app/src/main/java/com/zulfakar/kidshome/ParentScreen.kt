package com.zulfakar.kidshome

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

internal val Accent = Color(0xFFB8A9E8)
internal val Danger = Color(0xFFD1495B)

@Composable
internal fun PillButton(
    text: String,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.then(if (width != null) Modifier.width(width) else Modifier).height(52.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Card.copy(alpha = 0.7f),
            focusedContainerColor = Card,
            contentColor = Ink,
            focusedContentColor = Ink,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Accent), shape = shape)),
    ) {
        Box(
            (if (width != null) Modifier.fillMaxWidth() else Modifier).fillMaxHeight().padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

enum class PinMode { Verify, Create }

/** 4-digit PIN entry driven by the D-pad. */
@Composable
fun PinScreen(mode: PinMode, onSuccess: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var entry by remember { mutableStateOf("") }
    var firstEntry by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val firstKey = remember { FocusRequester() }

    val title = when {
        mode == PinMode.Verify -> "Masukkan PIN orang tua"
        firstEntry == null -> "Buat PIN orang tua (4 angka)"
        else -> "Ulangi PIN"
    }

    fun submit(pin: String) {
        when (mode) {
            PinMode.Verify -> {
                val wait = Pin.lockoutLeftMs(ctx)
                if (wait > 0) {
                    error = "Terlalu banyak percobaan. Tunggu ${(wait + 999) / 1000} detik."
                } else if (Pin.verify(ctx, pin)) {
                    onSuccess()
                } else {
                    val w = Pin.lockoutLeftMs(ctx)
                    error = if (w > 0) "PIN salah. Tunggu ${(w + 999) / 1000} detik." else "PIN salah"
                }
            }
            PinMode.Create -> {
                val first = firstEntry
                if (first == null) {
                    firstEntry = pin; error = null
                } else if (first == pin) {
                    Pin.set(ctx, pin); onSuccess()
                } else {
                    firstEntry = null; error = "PIN tidak sama, coba lagi"
                }
            }
        }
        entry = ""
    }

    fun press(key: String) {
        when (key) {
            "⌫" -> entry = entry.dropLast(1)
            "✕" -> onCancel()
            else -> if (entry.length < 4) {
                entry += key
                if (entry.length == 4) submit(entry)
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("🔒", fontSize = 44.sp)
        Text(title, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(4) { i ->
                Box(
                    Modifier.size(20.dp).clip(CircleShape)
                        .background(if (i < entry.length) Ink else Ink.copy(alpha = 0.15f))
                )
            }
        }
        Text(error ?: " ", color = Danger, fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(8.dp))
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("✕", "0", "⌫"))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { key ->
                        PillButton(
                            key,
                            width = 84.dp,
                            modifier = if (key == "1") Modifier.focusRequester(firstKey) else Modifier,
                        ) { press(key) }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { firstKey.requestFocus() } }
}

/** Grown-up controls: today's usage, daily limit, extra time, and the way to Settings / all apps. */
@Composable
fun ParentScreen(
    onAllApps: () -> Unit,
    onManagePins: () -> Unit,
    onCompanion: () -> Unit,
    onSettings: () -> Unit,
    onPickPlace: () -> Unit,
    onChangePin: () -> Unit,
    onExit: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by ScreenTime.state.collectAsState()
    var limit by remember { mutableIntStateOf(ScreenTime.dailyLimitMin(ctx)) }
    var bonus by remember { mutableIntStateOf(ScreenTime.bonusMinToday(ctx)) }
    val first = remember { FocusRequester() }

    fun touch() { ScreenTime.unlockParent(ctx); ScreenTime.refresh(ctx) }

    // Pick up changes made from the companion app while this screen is open.
    LaunchedEffect(state) {
        limit = ScreenTime.dailyLimitMin(ctx)
        bonus = ScreenTime.bonusMinToday(ctx)
    }

    // Re-lock after the session times out.
    LaunchedEffect(Unit) {
        ScreenTime.refresh(ctx)
        while (true) {
            delay(10_000)
            if (!ScreenTime.isParentUnlocked(ctx)) { onExit(); break }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 22.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Orang tua · Parent controls", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            PillButton("✓  Selesai") { onExit() }
        }
        Spacer(Modifier.height(4.dp))
        val s = state
        if (s != null) {
            Text(
                "Terpakai hari ini: ${formatDuration(s.usedMs, roundUp = false)}   ·   Sisa: ${formatDuration(s.remainingMs)}",
                color = InkSoft, fontSize = 20.sp,
            )
        }
        val pb = s?.prayerBreak
        if (pb != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("🕌 Jeda sholat ${pb.label} sedang berjalan", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                PillButton("Izinkan nonton sekarang") { ScreenTime.skipCurrentPrayerBreak(ctx); touch() }
            }
        }
        if (!ScreenTime.hasUsagePermission(ctx) || !ScreenTime.canDrawOverlays(ctx)) {
            Text(
                "⚠ Izin belum aktif — jalankan: adb shell appops set ${ctx.packageName} GET_USAGE_STATS allow ; " +
                    "adb shell appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow",
                color = Danger, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))

        Text("Batas harian", color = InkSoft, fontSize = 18.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PillButton("−", width = 64.dp, modifier = Modifier.focusRequester(first)) {
                limit = (limit - Config.LIMIT_STEP_MIN).coerceAtLeast(Config.MIN_LIMIT_MIN)
                ScreenTime.setDailyLimitMin(ctx, limit); touch()
            }
            Text(formatDuration(limit * 60_000L), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.width(190.dp))
            PillButton("+", width = 64.dp) {
                limit = (limit + Config.LIMIT_STEP_MIN).coerceAtMost(Config.MAX_LIMIT_MIN)
                ScreenTime.setDailyLimitMin(ctx, limit); touch()
            }
        }
        Spacer(Modifier.height(10.dp))

        Text("Tambah waktu hari ini" + if (bonus > 0) " (sudah +${bonus} menit)" else "", color = InkSoft, fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf(15, 30, 60).forEach { m ->
                PillButton("+$m menit", width = 140.dp) {
                    ScreenTime.addBonus(ctx, m); bonus = ScreenTime.bonusMinToday(ctx); touch()
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        var showApps by remember { mutableStateOf(HomeLayout.showApps(ctx)) }
        var autoplay by remember { mutableStateOf(HomeLayout.autoplay(ctx)) }
        var resume by remember { mutableStateOf(HomeLayout.resume(ctx)) }
        Text("Layar anak", color = InkSoft, fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PillButton(if (showApps) "☑  Baris aplikasi" else "☐  Baris aplikasi") {
                showApps = !showApps
                HomeLayout.setShowApps(ctx, showApps)
                touch()
            }
            PillButton(if (autoplay) "☑  Putar berikutnya otomatis" else "☐  Putar berikutnya otomatis") {
                autoplay = !autoplay
                HomeLayout.setAutoplay(ctx, autoplay)
                touch()
            }
            PillButton(if (resume) "☑  Lanjutkan tontonan" else "☐  Lanjutkan tontonan") {
                resume = !resume
                HomeLayout.setResume(ctx, resume)
                touch()
            }
        }
        Spacer(Modifier.height(10.dp))
        LocationRow(touch = { touch() }, onSettings = onSettings, onPick = onPickPlace)
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("📌  Aplikasi anak") { touch(); onManagePins() }
            PillButton("📱  HP orang tua") { touch(); onCompanion() }
            PillButton("▦  Semua app") { touch(); onAllApps() }
            PillButton("⚙  Setelan") { touch(); onSettings() }
            PillButton("🔑  Ganti PIN") { touch(); onChangePin() }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** Where weather and prayer times come from, and a way to look again. */
@Composable
private fun LocationRow(touch: () -> Unit, onSettings: () -> Unit, onPick: () -> Unit) {
    val ctx = LocalContext.current
    val place by PlaceRepo.place.collectAsState()
    val here = place ?: PlaceRepo.current(ctx)
    var status by remember { mutableStateOf(PlaceRepo.quickStatus(ctx)) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Text("Lokasi (cuaca & jadwal sholat)", color = InkSoft, fontSize = 18.sp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "📍 ${here.name}" + (here.regency?.let { " · $it" } ?: "") +
                when { here.detected -> " (otomatis)"; here.manual -> " (dipilih)"; else -> " (bawaan)" },
            color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
        PillButton("📍  Pilih lokasi") { touch(); onPick() }
        PillButton(if (busy) "Mencari…" else "⟳  Lokasi TV") {
            if (busy) return@PillButton
            touch()
            if (!PlaceRepo.hasPermission(ctx)) {
                (ctx as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), 2)
                return@PillButton
            }
            busy = true
            scope.launch {
                PlaceRepo.refresh(ctx, force = true)
                status = PlaceRepo.status.value
                busy = false
            }
        }
        val hint = when (status) {
            LocationStatus.NoPermission -> "Izin lokasi belum diberikan"
            LocationStatus.LocationOff -> "Lokasi TV mati"
            LocationStatus.NotFound -> "Lokasi TV belum ditemukan, coba lagi nanti"
            else -> null
        }
        if (hint != null) Text("⚠ $hint", color = Danger, fontSize = 15.sp, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
        if (status == LocationStatus.LocationOff) {
            PillButton("Buka setelan Lokasi") {
                touch() // Settings stays open only during a parent session
                runCatching {
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { onSettings() }
            }
        }
    }
}
