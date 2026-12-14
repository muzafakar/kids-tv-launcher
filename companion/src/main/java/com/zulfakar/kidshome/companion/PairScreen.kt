package com.zulfakar.kidshome.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Step 1: find the TV on the Wi-Fi and pair with the 6-digit code shown on it. */
@Composable
fun PairScreen(onPaired: (SavedTv) -> Unit) {
    val ctx = LocalContext.current
    val discovery = remember { TvDiscovery(ctx) }
    val found by discovery.tvs.collectAsState()
    var chosen by remember { mutableStateOf<FoundTv?>(null) }
    var manualIp by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        discovery.start()
        onDispose { discovery.stop() }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("📺 Kids Home Companion", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(
            "Kelola video anak di TV dari HP ini. Pastikan HP dan TV memakai Wi-Fi yang sama, lalu di TV buka " +
                "🔒 Orang tua → 📱 HP orang tua.",
            color = InkSoft, fontSize = 15.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text("TV yang ditemukan", fontWeight = FontWeight.SemiBold, color = Ink)
        if (found.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Mencari TV di Wi-Fi…", color = InkSoft)
            }
        }
        found.forEach { tv ->
            Card(
                Modifier.fillMaxWidth().clickable { chosen = tv },
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(18.dp),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("📺", fontSize = 30.sp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tv.name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = Ink)
                        Text(tv.host, color = InkSoft, fontSize = 14.sp)
                    }
                    Text("Hubungkan ›", color = Purple, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Tidak muncul? Masukkan alamat IP TV", color = InkSoft, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                manualIp, { manualIp = it.trim() }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("mis. 192.168.1.4") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = { chosen = FoundTv("TV", null, manualIp, 8765) }, enabled = manualIp.isNotBlank()) { Text("Lanjut") }
        }
    }

    chosen?.let { tv -> CodeDialog(tv, onDismiss = { chosen = null }, onPaired = onPaired) }
}

@Composable
private fun CodeDialog(tv: FoundTv, onDismiss: () -> Unit, onPaired: (SavedTv) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        busy = true
        error = null
        scope.launch {
            try {
                val o = TvApi(tv.host, tv.port, null).pair(code, TvStore.phoneName(ctx))
                onPaired(SavedTv(o.optString("id", tv.id ?: ""), o.optString("name", tv.name), tv.host, tv.port, o.getString("token")))
            } catch (e: TvException) {
                error = e.message
            } catch (e: Exception) {
                error = "Tidak bisa menghubungi TV. Cek Wi-Fi dan alamatnya."
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hubungkan ke ${tv.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Masukkan 6 angka yang tampil di layar TV (🔒 Orang tua → 📱 HP orang tua).", color = InkSoft)
                OutlinedTextField(
                    code, { v -> code = v.filter { it.isDigit() }.take(6) }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 28.sp, letterSpacing = 6.sp, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = Color(0xFFD1495B)) }
            }
        },
        confirmButton = {
            Button(onClick = { submit() }, enabled = code.length == 6 && !busy) { Text(if (busy) "Menghubungkan…" else "Hubungkan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
