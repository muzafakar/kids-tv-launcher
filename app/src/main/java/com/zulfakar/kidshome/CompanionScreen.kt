package com.zulfakar.kidshome

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/** Parent page that pairs the Kids Home Companion phone app: shows a 6-digit code and the paired phones. */
@Composable
fun CompanionScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val code by CompanionPairing.shownCode.collectAsState()
    val lastPaired by CompanionPairing.lastPaired.collectAsState()
    var phones by remember { mutableStateOf(CompanionPairing.phones(ctx)) }
    val ip = remember { CompanionPairing.ipAddress(ctx) }
    val first = remember { FocusRequester() }

    DisposableEffect(Unit) {
        CompanionPairing.open()
        onDispose { CompanionPairing.close() }
    }
    // Keep the parent session alive while pairing (up to the code's lifetime), then leave.
    LaunchedEffect(Unit) {
        repeat(60) {
            ScreenTime.unlockParent(ctx)
            phones = CompanionPairing.phones(ctx)
            delay(10_000)
        }
        onDone()
    }
    LaunchedEffect(lastPaired) { phones = CompanionPairing.phones(ctx) }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Text("📱 HP orang tua · Companion app", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Tambah, hapus, dan putar video anak dari HP — HP dan TV harus di Wi-Fi yang sama.",
            color = InkSoft, fontSize = 18.sp)
        Spacer(Modifier.height(24.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Step("1", "Pasang aplikasi Kids Home Companion di HP Android")
                Text("github.com/muzafakar/kids-tv-launcher", color = InkSoft, fontSize = 16.sp,
                    modifier = Modifier.padding(start = 44.dp))
                Step("2", "Buka aplikasinya, pilih TV ini dari daftar")
                Step("3", "Masukkan kode di sebelah kanan")
            }
            Column(
                Modifier.background(Card, RoundedCornerShape(24.dp)).padding(horizontal = 36.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Kode", color = InkSoft, fontSize = 18.sp)
                Text(code?.chunked(3)?.joinToString(" ") ?: "—", color = Ink, fontSize = 56.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false)
                Text("TV: ${CompanionPairing.tvName(ctx)}" + (ip?.let { " · $it" } ?: ""), color = InkSoft, fontSize = 15.sp)
            }
        }
        Spacer(Modifier.height(22.dp))
        lastPaired?.let {
            Text("✓ Terhubung: $it", color = Color(0xFF2E9E6A), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
        }
        Text(
            if (phones.isEmpty()) "Belum ada HP yang terhubung."
            else "HP terhubung: " + phones.joinToString(", ") { it.name },
            color = InkSoft, fontSize = 18.sp,
        )
        if (!VideoRepo.canWrite(ctx)) {
            Text("⚠ Izin penyimpanan belum aktif — jalankan: adb shell pm grant ${ctx.packageName} android.permission.WRITE_EXTERNAL_STORAGE",
                color = Color(0xFFD1495B), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PillButton("✓  Selesai", modifier = Modifier.focusRequester(first)) { onDone() }
            if (phones.isNotEmpty()) {
                PillButton("Putuskan semua HP") { CompanionPairing.forgetAll(ctx); phones = emptyList() }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun Step(n: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(n, color = Card, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.background(Color(0xFFB8A9E8), RoundedCornerShape(50)).padding(horizontal = 11.dp, vertical = 3.dp))
        Spacer(Modifier.width(14.dp))
        Text(text, color = Ink, fontSize = 20.sp)
    }
}
