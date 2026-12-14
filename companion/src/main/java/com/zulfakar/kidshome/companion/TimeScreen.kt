package com.zulfakar.kidshome.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Warn = Color(0xFFE0A100)
private val Red = Color(0xFFD1495B)

/** The "Waktu" tab: today's watching time on the TV, and the parent's controls for it. */
@Composable
fun TimeContent(
    st: TvScreenTime?,
    problem: String?,
    onAddTime: (Int) -> Unit,
    onSetLimit: (Int) -> Unit,
    onStop: () -> Unit,
    onSkipPrayer: () -> Unit,
) {
    var confirmStop by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        problem?.let { p ->
            item {
                Text(p, color = Color(0xFF8A4B00), fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFFFE8C2), RoundedCornerShape(14.dp)).padding(14.dp))
            }
        }
        if (st == null) {
            if (problem == null) item { Text("Memuat…", color = InkSoft, modifier = Modifier.padding(16.dp)) }
            return@LazyColumn
        }
        item { StatusCard(st) }
        item { PrayerCard(st, onSkipPrayer) }
        item { AddTimeCard(st, onAddTime) }
        item { LimitCard(st, onSetLimit) }
        item {
            Button(
                onClick = { confirmStop = true },
                enabled = !st.timeUp,
                colors = ButtonDefaults.buttonColors(containerColor = Red),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("⏹  Hentikan sekarang", fontWeight = FontWeight.SemiBold) }
        }
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Hentikan nonton sekarang?") },
            text = { Text("TV akan berhenti dan menampilkan layar waktu habis. Anda bisa menambah waktu lagi kapan saja.") },
            confirmButton = {
                Button(onClick = { confirmStop = false; onStop() }, colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                    Text("Hentikan")
                }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun StatusCard(st: TvScreenTime) {
    val low = !st.timeUp && st.remainingMs <= 5 * 60_000
    val accent = when { st.timeUp -> Red; low -> Warn; else -> Mint }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when { st.stopped -> "Dihentikan oleh orang tua"; st.timeUp -> "Waktu nonton habis"; else -> "Sisa waktu nonton" },
                color = InkSoft, fontSize = 14.sp,
            )
            Text(
                if (st.stopped) "⛔ Dihentikan" else if (st.timeUp) "⛔ Habis" else "⏳ ${TvApi.formatMinutes(st.remainingMs)}",
                color = accent, fontSize = 30.sp, fontWeight = FontWeight.Bold,
            )
            LinearProgressIndicator(
                progress = { if (st.budgetMs > 0) (st.usedMs.toFloat() / st.budgetMs).coerceIn(0f, 1f) else 1f },
                modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                color = accent, trackColor = Color(0xFFEDE7F6),
            )
            val extra = when {
                st.bonusMin > 0 -> " (+${st.bonusMin} menit tambahan)"
                st.bonusMin < 0 -> " (${st.bonusMin} menit)"
                else -> ""
            }
            Text("Dipakai ${TvApi.formatMinutes(st.usedMs)} dari batas ${TvApi.formatMinutes(st.limitMin * 60_000L)}$extra",
                fontSize = 14.sp, color = Ink)
            if (st.stopped) Text("Tambah waktu di bawah untuk mengizinkan nonton lagi.", fontSize = 13.sp, color = InkSoft)
            if (!st.hasUsagePermission) {
                Text("TV belum punya izin akses penggunaan, jadi waktu nonton tidak dihitung. Lihat README: Device setup langkah 5.",
                    fontSize = 13.sp, color = Red)
            }
        }
    }
}

@Composable
private fun PrayerCard(st: TvScreenTime, onSkip: () -> Unit) {
    val inBreak = st.prayerBreak != null
    Card(
        colors = CardDefaults.cardColors(containerColor = if (inBreak) Color(0xFFE3F5EC) else Color.White),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (inBreak) {
                Text("🕌 Istirahat sholat ${st.prayerBreak} sampai ${st.prayerBreakEndsAt}", fontWeight = FontWeight.SemiBold, color = Ink)
                Text("TV dikunci selama istirahat sholat.", fontSize = 13.sp, color = InkSoft)
                OutlinedButton(onClick = onSkip) { Text("Izinkan nonton sekarang") }
            } else if (st.nextPrayer != null) {
                Text("🕌 Berikutnya: ${st.nextPrayer} ${st.nextPrayerAt}", color = Ink)
                Text("TV istirahat 30 menit saat waktu sholat.", fontSize = 13.sp, color = InkSoft)
            } else {
                Text("🕌 Jadwal sholat belum dimuat di TV", color = InkSoft)
            }
        }
    }
}

/** Taps add up here; nothing reaches the TV until the parent confirms. */
@Composable
private fun AddTimeCard(st: TvScreenTime, onAddTime: (Int) -> Unit) {
    var pending by remember { mutableStateOf(0) }
    Section("Tambah waktu hari ini") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(15, 30, 60).forEach { m ->
                FilledTonalButton(onClick = { pending = (pending + m).coerceAtMost(180) }, modifier = Modifier.weight(1f)) {
                    Text("+$m menit")
                }
            }
        }
        if (pending > 0) {
            Text("Akan ditambah: ${TvApi.formatMinutes(pending * 60_000L)}", fontWeight = FontWeight.SemiBold, color = Ink)
            ConfirmRow(
                confirm = "Tambahkan",
                onCancel = { pending = 0 },
                onConfirm = { onAddTime(pending); pending = 0 },
            )
        } else if (st.bonusMin > 0) {
            Text("Sudah ditambah ${st.bonusMin} menit hari ini", fontSize = 13.sp, color = InkSoft)
        }
    }
}

@Composable
private fun ConfirmRow(confirm: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onCancel) { Text("Batal") }
        Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text(confirm) }
    }
}

@Composable
private fun LimitCard(st: TvScreenTime, onSetLimit: (Int) -> Unit) {
    // − / + only change the number here; "Simpan" sends it to the TV.
    var pending by remember(st.limitMin) { mutableStateOf(st.limitMin) }
    Section("Batas harian") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { pending = (pending - st.stepMin).coerceAtLeast(st.minLimitMin) },
                enabled = pending > st.minLimitMin) { Text("−", fontSize = 20.sp) }
            Spacer(Modifier.width(12.dp))
            Text(TvApi.formatMinutes(pending * 60_000L), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            OutlinedButton(onClick = { pending = (pending + st.stepMin).coerceAtMost(st.maxLimitMin) },
                enabled = pending < st.maxLimitMin) { Text("+", fontSize = 20.sp) }
        }
        if (pending != st.limitMin) {
            ConfirmRow(confirm = "Simpan", onCancel = { pending = st.limitMin }, onConfirm = { onSetLimit(pending) })
        } else {
            Text("Berlaku setiap hari. Tambahan waktu hari ini terpisah.", fontSize = 13.sp, color = InkSoft)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = Ink)
            content()
        }
    }
}
