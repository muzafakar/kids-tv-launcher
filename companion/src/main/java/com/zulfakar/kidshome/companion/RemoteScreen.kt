package com.zulfakar.kidshome.companion

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Red = Color(0xFFD1495B)
private val PadRing = Color(0xFFEDE7F6)

/** Tab 4: the phone as a TV remote (Android TV's built-in remote service). */
@Composable
fun RemoteContent(tv: SavedTv, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val remote = remember(tv) { TvRemote(ctx.applicationContext, tv) }
    val state by remote.state.collectAsState()
    val volume by remote.volume.collectAsState()
    val field by remote.textField.collectAsState()
    val scope = rememberCoroutineScope()
    var pairingBusy by remember { mutableStateOf(false) }
    var askCode by remember { mutableStateOf(false) }

    // Connected only while this tab is on screen.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(remote, lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> remote.start()
                Lifecycle.Event.ON_PAUSE -> remote.stop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) remote.start()
        onDispose { lifecycle.removeObserver(obs); remote.stop() }
    }

    fun beginPairing() {
        pairingBusy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { remote.beginPairing() }
                askCode = true
            } catch (e: Exception) {
                toast("TV tidak terjangkau untuk pemasangan remote")
            } finally {
                pairingBusy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state == TvRemote.State.NeedsPairing) {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pasangkan remote", fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 17.sp)
                    Text("Sekali saja: TV akan menampilkan kode 6 huruf/angka. Masukkan kode itu di HP.",
                        color = InkSoft, fontSize = 14.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (pairingBusy) CircularProgressIndicator(Modifier.size(24.dp), color = Purple, strokeWidth = 3.dp)
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { beginPairing() }, enabled = !pairingBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text("Tampilkan kode di TV") }
                    }
                }
            }
            return@Column
        }

        StatusChip(state)
        val enabled = state == TvRemote.State.Connected
        DPad(enabled) { remote.key(it) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RemoteButton("↩", "Kembali", enabled, Modifier.weight(1f)) { remote.key(TvRemote.KEY_BACK) }
            RemoteButton("🏠", "Home", enabled, Modifier.weight(1f)) { remote.key(TvRemote.KEY_HOME) }
            RemoteButton(if (volume?.muted == true) "🔇" else "🔈", "Bisu", enabled, Modifier.weight(1f)) { remote.key(TvRemote.KEY_MUTE) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RemoteButton("⏪", "Mundur", enabled, Modifier.weight(1f), repeat = true) { remote.key(TvRemote.KEY_REWIND) }
            RemoteButton("⏯", "Putar/Jeda", enabled, Modifier.weight(1f)) { remote.key(TvRemote.KEY_PLAY_PAUSE) }
            RemoteButton("⏩", "Maju", enabled, Modifier.weight(1f), repeat = true) { remote.key(TvRemote.KEY_FAST_FORWARD) }
        }

        VolumeCard(volume, enabled, onDown = { remote.key(TvRemote.KEY_VOL_DOWN) }, onUp = { remote.key(TvRemote.KEY_VOL_UP) })
        TypeCard(field, enabled,
            onEdit = { _, new -> remote.setText(new) },
            onEnter = { remote.key(TvRemote.KEY_ENTER) },
        )
        Spacer(Modifier.height(8.dp))
    }

    if (askCode) {
        var code by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) { askCode = false; remote.cancelPairing() } },
            title = { Text("Kode di TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Masukkan kode yang tampil di layar TV.", color = InkSoft)
                    OutlinedTextField(
                        code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6); error = null },
                        singleLine = true, isError = error != null,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 26.sp, letterSpacing = 6.sp, fontWeight = FontWeight.SemiBold),
                    )
                    error?.let { Text(it, color = Red, fontSize = 13.sp) }
                }
            },
            confirmButton = {
                Button(enabled = code.length == 6 && !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { remote.finishPairing(code) }
                            askCode = false
                            toast("Remote terpasang ✓")
                            remote.start()
                        } catch (e: Exception) {
                            error = e.message ?: "Gagal"
                            // A wrong code ends the TV's pairing screen: start a fresh one.
                            runCatching { withContext(Dispatchers.IO) { remote.beginPairing() } }
                            code = ""
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Pasangkan") }
            },
            dismissButton = { TextButton(onClick = { askCode = false; remote.cancelPairing() }, enabled = !busy) { Text("Batal") } },
        )
    }
}

@Composable
private fun StatusChip(state: TvRemote.State) {
    val (text, color) = when (state) {
        TvRemote.State.Connected -> "● Terhubung" to Mint
        TvRemote.State.Unreachable -> "● TV tidak terjangkau, mencoba lagi…" to Red
        else -> "● Menyambung…" to InkSoft
    }
    Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.background(Color.White, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp))
}

/** Calls [onPress] on touch, and again every 120 ms while held (after a short pause) if [repeat]. */
private fun Modifier.pressable(enabled: Boolean, repeat: Boolean, onPress: () -> Unit, haptic: () -> Unit) =
    pointerInput(enabled, repeat) {
        if (!enabled) return@pointerInput
        kotlinx.coroutines.coroutineScope {
            detectTapGestures(onPress = {
                haptic(); onPress()
                var job: Job? = null
                if (repeat) job = launch { delay(400); while (true) { haptic(); onPress(); delay(120) } }
                tryAwaitRelease()
                job?.cancel()
            })
        }
    }

@Composable
private fun DPad(enabled: Boolean, onKey: (Int) -> Unit) {
    val haptic = rememberTick()
    val alpha = if (enabled) 1f else 0.4f
    Box(Modifier.size(290.dp).clip(CircleShape).background(Color.White).border(10.dp, PadRing, CircleShape)) {
        @Composable
        fun Arrow(label: String, key: Int, align: Alignment, w: Dp, h: Dp) {
            Box(Modifier.align(align).size(w, h).pressable(enabled, true, { onKey(key) }, haptic), contentAlignment = Alignment.Center) {
                Text(label, fontSize = 30.sp, color = Ink.copy(alpha = alpha))
            }
        }
        Arrow("▲\uFE0E", TvRemote.KEY_UP, Alignment.TopCenter, 130.dp, 92.dp)
        Arrow("▼\uFE0E", TvRemote.KEY_DOWN, Alignment.BottomCenter, 130.dp, 92.dp)
        Arrow("◀\uFE0E", TvRemote.KEY_LEFT, Alignment.CenterStart, 92.dp, 130.dp)
        Arrow("▶\uFE0E", TvRemote.KEY_RIGHT, Alignment.CenterEnd, 92.dp, 130.dp)
        Box(
            Modifier.align(Alignment.Center).size(112.dp).clip(CircleShape).background(Purple.copy(alpha = alpha))
                .pressable(enabled, false, { onKey(TvRemote.KEY_OK) }, haptic),
            contentAlignment = Alignment.Center,
        ) { Text("OK", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun RemoteButton(icon: String, label: String, enabled: Boolean, modifier: Modifier, repeat: Boolean = false, onPress: () -> Unit) {
    val haptic = rememberTick()
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Color.White)
            .pressable(enabled, repeat, onPress, haptic)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(icon, fontSize = 24.sp, color = if (enabled) Ink else InkSoft)
        Text(label, fontSize = 12.sp, color = InkSoft)
    }
}

@Composable
private fun VolumeCard(v: TvRemote.Volume?, enabled: Boolean, onDown: () -> Unit, onUp: () -> Unit) {
    val haptic = rememberTick()
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(PadRing).pressable(enabled, true, onDown, haptic),
                contentAlignment = Alignment.Center) { Text("−", fontSize = 28.sp, color = Ink) }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val muted = v?.muted == true
                val known = v != null && v.max > 0 // over HDMI the stick passes volume to the TV set and reports no level
                Text(
                    when { muted -> "Volume · bisu"; known -> "Volume ${v!!.level}/${v.max}"; else -> "Volume TV" },
                    color = if (muted) Red else Ink, fontWeight = FontWeight.Medium,
                )
                if (known) {
                    LinearProgressIndicator(
                        progress = { v!!.level.toFloat() / v.max },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = if (muted) Red else Pink, trackColor = Color(0xFFF0F0F0),
                    )
                } else {
                    Text("Tekan − / + untuk mengatur suara TV", fontSize = 12.sp, color = InkSoft)
                }
            }
            Box(Modifier.size(56.dp).clip(CircleShape).background(PadRing).pressable(enabled, true, onUp, haptic),
                contentAlignment = Alignment.Center) { Text("+", fontSize = 28.sp, color = Ink) }
        }
    }
}

@Composable
private fun TypeCard(field: TvRemote.TextField?, enabled: Boolean, onEdit: (String, String) -> Unit, onEnter: () -> Unit) {
    val haptic = rememberTick()
    // Mirrors the TV's text box: starts from what the TV has, then every change is sent as a diff.
    val boxKey = field?.let { it.imeCounter to it.label }
    var text by remember(boxKey) { mutableStateOf(field?.value ?: "") }
    val ready = enabled && field != null
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("⌨  Ketik di TV", fontWeight = FontWeight.SemiBold, color = Ink)
            OutlinedTextField(
                text, { if (ready) { onEdit(text, it); text = it } }, singleLine = true, enabled = ready,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(if (ready) (field?.label?.ifBlank { null } ?: "Ketik di sini…") else "Pilih kotak pencarian di TV dulu") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { haptic(); onEnter() }),
            )
            Row {
                Spacer(Modifier.weight(1f))
                Button(onClick = { haptic(); onEnter() }, enabled = ready,
                    colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text("Kirim ⏎") }
            }
        }
    }
}

/**
 * A short vibration for each remote press. Uses the vibrator directly, so it works even when the
 * phone's own "touch vibration" setting is off (the standard touch feedback follows that setting).
 */
@Composable
private fun rememberTick(): () -> Unit {
    val ctx = LocalContext.current
    return remember(ctx) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        // A firm 25 ms pulse: the predefined "tick" is too faint at low touch-vibration levels.
        val pulse = if (vibrator?.hasAmplitudeControl() == true) VibrationEffect.createOneShot(25, 200)
        else VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE)
        // Sonification usage, so the phone's low "touch" vibration level doesn't mute it.
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val vibrate: () -> Unit = {
            runCatching { vibrator?.vibrate(pulse, attrs) }
        }
        vibrate
    }
}
