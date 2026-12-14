package com.zulfakar.kidshome

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.launch

/** Parent controls → 📍 Pilih lokasi: set the place by name when the TV can't find itself. */
@Composable
fun PlacePickerScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlaceCandidate>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }

    fun touch() = ScreenTime.unlockParent(ctx)

    var searched by remember { mutableStateOf("") }

    fun search() {
        if (query.isBlank() || busy || query.trim() == searched) return
        searched = query.trim()
        touch(); busy = true; message = null
        scope.launch {
            results = runCatching { PlaceRepo.search(query) }.getOrElse { message = "Tidak bisa mencari, periksa internet"; null }
            if (results?.isEmpty() == true) message = "Tidak ditemukan. Coba nama kota/kabupaten terdekat."
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
        Text("Pilih lokasi · Choose location", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Untuk cuaca dan jadwal sholat. Ketik nama desa atau kota (bisa juga dari HP: Remote → Ketik di TV).",
            color = InkSoft, fontSize = 17.sp,
        )
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val shape = RoundedCornerShape(18.dp)
            BasicTextField(
                value = query,
                onValueChange = { query = it.take(60) },
                singleLine = true,
                textStyle = TextStyle(color = Ink, fontSize = 22.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier
                    .width(520.dp).height(56.dp)
                    .focusRequester(field)
                    .onFocusChanged { fieldFocused = it.isFocused }
                    .clip(shape).background(Card)
                    .border(BorderStroke(3.dp, if (fieldFocused) Accent else Card), shape)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) Text("mis. Aikmel, Mataram, Bandung", color = InkSoft, fontSize = 22.sp)
                        inner()
                    }
                },
            )
            PillButton(if (busy) "Mencari…" else "🔍  Cari") { search() }
        }
        message?.let { Text(it, color = Danger, fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp)) }
        Spacer(Modifier.height(16.dp))

        val list = results.orEmpty()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list) { c ->
                val where = listOfNotNull(c.regency, c.province).joinToString(", ")
                PillButton(
                    "📍  ${c.name}" + if (where.isNotEmpty()) "  ·  $where" else "",
                    modifier = if (c == list.first()) Modifier.focusRequester(firstResult) else Modifier,
                ) {
                    if (busy) return@PillButton
                    touch(); busy = true
                    scope.launch {
                        PlaceRepo.choose(ctx, c)
                        busy = false
                        onDone()
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("✓  Selesai") { onDone() }
        }
    }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    // Search by itself once typing pauses: Enter doesn't always reach the app (e.g. typed from the phone).
    LaunchedEffect(query) {
        if (query.trim().length < 3) return@LaunchedEffect
        kotlinx.coroutines.delay(1_000)
        search()
    }
    LaunchedEffect(results) { if (!results.isNullOrEmpty()) runCatching { firstResult.requestFocus() } }
}
