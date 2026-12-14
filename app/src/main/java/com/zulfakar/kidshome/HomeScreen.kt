package com.zulfakar.kidshome

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val Ink = Color(0xFF3D3355)
internal val InkSoft = Color(0xFF7A7192)
internal val Card = Color(0xFFFFFFFF)
private val BgTop = Color(0xFFFFF1E6)
private val BgBottom = Color(0xFFE3F2FD)
private val Zone: ZoneId get() = ZoneId.systemDefault()
private val Indo = Locale.forLanguageTag("id-ID")

private enum class Screen { Home, Pin, CreatePin, Parent, AllApps, ManagePins, Companion, PlacePicker }

@Composable
fun HomeScreen(homeSignal: Int, onLaunch: (Intent) -> Unit, onPlayVideo: (VideoItem) -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    var kidApps by remember { mutableStateOf(emptyList<AppEntry>()) }
    var screen by remember { mutableStateOf(Screen.Home) }
    val firstTile = remember { FocusRequester() }
    val time by ScreenTime.state.collectAsState()
    var videos by remember { mutableStateOf(emptyList<VideoItem>()) }
    val progress by VideoProgress.all.collectAsState()
    var showApps by remember { mutableStateOf(HomeLayout.showApps(ctx)) }
    var resumes by remember { mutableIntStateOf(0) }
    val locked = time?.timeUp == true

    fun goHome() { ScreenTime.lockParent(ctx); kidApps = Apps.kidApps(ctx); showApps = HomeLayout.showApps(ctx); screen = Screen.Home }
    fun openParent() { screen = if (Pin.isSet(ctx)) Screen.Pin else Screen.CreatePin }

    // Re-read installed apps and usage whenever we come back; drop an expired parent session.
    LifecycleResumeEffect(Unit) {
        kidApps = Apps.kidApps(ctx)
        resumes++
        ScreenTime.refresh(ctx)
        ScreenTimeService.start(ctx)
        if (screen in setOf(Screen.Parent, Screen.AllApps, Screen.ManagePins, Screen.Companion, Screen.PlacePicker) && !ScreenTime.isParentUnlocked(ctx)) goHome()
        onPauseOrDispose { }
    }
    // Pressing Home (or being sent here by the time limit) always lands on the kids' screen.
    LaunchedEffect(homeSignal) { if (homeSignal > 0 && screen != Screen.Home) goHome() }
    // Videos in the Movies folder: reload on every return home, and every minute (cheap when unchanged).
    val videosChanged by VideoRepo.changed.collectAsState()
    LaunchedEffect(resumes, videosChanged) {
        while (true) {
            videos = VideoRepo.load(ctx)
            delay(60_000)
        }
    }
    // Keep the remaining-time chip fresh even between service ticks.
    LaunchedEffect(Unit) { while (true) { delay(15_000); ScreenTime.refresh(ctx) } }

    BackHandler(enabled = true) {
        when (screen) {
            Screen.AllApps, Screen.ManagePins, Screen.Companion, Screen.PlacePicker -> screen = Screen.Parent
            Screen.Pin, Screen.Parent -> goHome()
            Screen.CreatePin -> if (ScreenTime.isParentUnlocked(ctx)) screen = Screen.Parent else goHome()
            Screen.Home -> Unit
        }
    }

    // One shared clock for the time display and the prayer strip, ticking on the minute.
    val now by produceState(ZonedDateTime.now(Zone)) {
        while (true) {
            value = ZonedDateTime.now(Zone)
            delay(1000L * (60 - value.second).coerceAtLeast(1))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
    ) {
        when (screen) {
            Screen.Pin -> PinScreen(
                PinMode.Verify,
                onSuccess = { ScreenTime.unlockParent(ctx); screen = Screen.Parent },
                onCancel = { goHome() },
            )
            Screen.CreatePin -> PinScreen(
                PinMode.Create,
                onSuccess = { ScreenTime.unlockParent(ctx); screen = Screen.Parent },
                onCancel = { if (ScreenTime.isParentUnlocked(ctx)) screen = Screen.Parent else goHome() },
            )
            Screen.Parent -> ParentScreen(
                onAllApps = { screen = Screen.AllApps },
                onManagePins = { screen = Screen.ManagePins },
                onCompanion = { screen = Screen.Companion },
                onSettings = onOpenSettings,
                onPickPlace = { screen = Screen.PlacePicker },
                onChangePin = { screen = Screen.CreatePin },
                onExit = { goHome() },
            )
            Screen.AllApps -> AllAppsScreen(onLaunch = { onLaunch(it); goHome() })
            Screen.Companion -> CompanionScreen(onDone = { screen = Screen.Parent })
            Screen.PlacePicker -> PlacePickerScreen(onDone = { screen = Screen.Parent })
            Screen.ManagePins -> PinManagerScreen(onDone = { kidApps = Apps.kidApps(ctx); screen = Screen.Parent })
            Screen.Home -> if (time?.prayerBreak != null) {
                PrayerBreakScreen(time!!, now.toLocalDateTime()) { openParent() }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ClockBlock(now, time, Modifier.weight(1f))
                        WeatherCard()
                        if (!showApps) {
                            // Apps row hidden: the parent button lives in the top-right corner instead.
                            Spacer(Modifier.width(16.dp))
                            SmallTile(
                                "🔒", "Orang tua",
                                if (videos.isEmpty() && !locked) Modifier.focusRequester(firstTile) else Modifier,
                                size = 84.dp,
                            ) { openParent() }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    PrayerStrip(now.toLocalDateTime())
                    when {
                        locked -> {
                            Spacer(Modifier.weight(1f))
                            LockedCard(Modifier.focusRequester(firstTile)) { openParent() }
                            Spacer(Modifier.weight(1f))
                        }
                        showApps -> {
                            Spacer(Modifier.weight(1f))
                            AppsRow(kidApps, firstTile, onLaunch) { openParent() }
                            if (videos.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    items(videos, key = { it.path }) { v ->
                                        VideoCard(v, progress[v.path]) { onPlayVideo(v) }
                                    }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                        }
                        else -> {
                            // Videos only: a grid that uses all the space between the prayer strip and the quote.
                            Spacer(Modifier.height(6.dp))
                            if (videos.isEmpty()) {
                                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text("Belum ada video · No videos yet", color = InkSoft, fontSize = 22.sp)
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(4),
                                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                ) {
                                    gridItemsIndexed(videos, key = { _, v -> v.path }) { i, v ->
                                        VideoCard(
                                            v,
                                            progress[v.path],
                                            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                                .then(if (i == 0) Modifier.focusRequester(firstTile) else Modifier),
                                        ) { onPlayVideo(v) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    QuoteBanner()
                }
                LaunchedEffect(kidApps, locked, showApps, videos.isEmpty()) { runCatching { firstTile.requestFocus() } }
            }
        }
    }
}

@Composable
private fun AppsRow(
    kidApps: List<AppEntry>,
    firstTile: FocusRequester,
    onLaunch: (Intent) -> Unit,
    onParent: () -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        // Room for the focused tile to grow without being clipped.
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(kidApps, key = { _, app -> app.packageName }) { i, app ->
            KidTile(
                app = app,
                modifier = if (i == 0) Modifier.focusRequester(firstTile) else Modifier,
                onClick = { onLaunch(app.launchIntent) },
            )
        }
        if (kidApps.isEmpty()) {
            item { Text("Belum ada aplikasi · No apps yet", color = InkSoft, fontSize = 22.sp) }
        }
        item(key = "parent") {
            SmallTile(
                "🔒", "Orang tua",
                if (kidApps.isEmpty()) Modifier.focusRequester(firstTile) else Modifier,
            ) { onParent() }
        }
    }
}

@Composable
private fun LockedCard(buttonModifier: Modifier, onParent: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xFFE9E3FF))
            .padding(horizontal = 32.dp, vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("🌙", fontSize = 64.sp)
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f)) {
            Text("Waktu nonton hari ini sudah habis", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Besok main lagi ya! Ayo bermain, membaca, atau bantu Ayah & Ibu 💛", color = InkSoft, fontSize = 18.sp)
        }
        SmallTile("🔒", "Orang tua", buttonModifier) { onParent() }
    }
}

@Composable
private fun ClockBlock(now: ZonedDateTime, time: ScreenTimeState?, modifier: Modifier) {
    val greeting = when (now.hour) {
        in 4..10 -> "Selamat pagi! ☀️"
        in 11..14 -> "Selamat siang! 🌤️"
        in 15..17 -> "Selamat sore! 🌇"
        else -> "Selamat malam! 🌙"
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                now.format(DateTimeFormatter.ofPattern("HH:mm")),
                color = Ink, fontSize = 60.sp, fontWeight = FontWeight.Bold, lineHeight = 64.sp,
            )
            if (time != null && time.hasUsagePermission) {
                Spacer(Modifier.width(20.dp))
                val low = time.remainingMs <= Config.WARN_AT_MIN * 60_000L
                Text(
                    if (time.timeUp) "⏳ Waktu habis" else "⏳ Sisa ${formatDuration(time.remainingMs)}",
                    color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (low) Color(0xFFFFE08A) else Color(0xFFC8F0DC))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
        Text(
            "$greeting  ·  " + now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Indo)),
            color = InkSoft, fontSize = 20.sp, fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun WeatherCard() {
    val ctx = LocalContext.current
    val place by PlaceRepo.place.collectAsState()
    val here = place ?: PlaceRepo.current(ctx)
    val weather by produceState(WeatherRepo.cached(ctx), here.key) {
        value = WeatherRepo.cached(ctx)
        while (true) {
            val fresh = WeatherRepo.fetch(ctx)
            if (fresh != null) value = fresh
            delay(
                when {
                    fresh != null -> Config.WEATHER_REFRESH_MS
                    value == null -> Config.FIRST_LOAD_RETRY_MS // e.g. Wi-Fi not up yet right after boot
                    else -> Config.WEATHER_RETRY_MS
                }
            )
        }
    }
    val w = weather ?: return
    Row(
        Modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Card.copy(alpha = 0.85f))
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(w.emoji, fontSize = 48.sp)
        Spacer(Modifier.width(14.dp))
        Text("${w.tempC}°", color = Ink, fontSize = 44.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(w.label, color = InkSoft, fontSize = 15.sp)
            Text(
                "↑${w.maxC}°  ↓${w.minC}°  ☂ ${w.rainChance}%",
                color = InkSoft, fontSize = 15.sp,
            )
            Text("📍 ${here.name}", color = InkSoft, fontSize = 13.sp, maxLines = 1)
        }
    }
}

private val PrayerNext = Color(0xFFC8F0DC)
private val PrayerNow = Color(0xFFFFE08A)

@Composable
private fun PrayerStrip(now: LocalDateTime) {
    val ctx = LocalContext.current
    val date = now.toLocalDate()
    val place by PlaceRepo.place.collectAsState()
    val here = place ?: PlaceRepo.current(ctx)
    val area = (here.regency ?: here.name).removePrefix("Kab. ").removePrefix("Kota ")
    // Today's and tomorrow's schedules (tomorrow is needed for the countdown to Subuh after Isya).
    val schedule by produceState(PrayerRepo.cached(ctx, date), date, here.key) {
        value = PrayerRepo.cached(ctx, date)
        while (value == null) {
            value = PrayerRepo.ensure(ctx, date)
            if (value == null) delay(Config.PRAYER_RETRY_MS)
        }
    }
    val tomorrow by produceState(PrayerRepo.cached(ctx, date.plusDays(1)), date, here.key) {
        value = PrayerRepo.cached(ctx, date.plusDays(1))
        while (value == null) {
            value = PrayerRepo.ensure(ctx, date.plusDays(1))
            if (value == null) delay(Config.PRAYER_RETRY_MS)
        }
    }
    val today = schedule ?: return
    val current = today.current(now)
    val nextPair = today.next(now, tomorrow)
    val isFriday = now.dayOfWeek == DayOfWeek.FRIDAY
    fun name(p: Prayer) = if (p == Prayer.Dzuhur && isFriday) "Jumat" else p.label

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Card.copy(alpha = 0.75f))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("🕌", fontSize = 30.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.width(190.dp)) {
            if (current != null) {
                Text("Waktunya ${name(current)}!", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Ayo sholat dulu 🤲", color = InkSoft, fontSize = 14.sp)
            } else if (nextPair != null) {
                val (next, nextAt) = nextPair
                val mins = Duration.between(now, nextAt).toMinutes() + 1
                val left = if (mins >= 60) "${mins / 60} jam ${mins % 60} menit" else "$mins menit"
                Text("${name(next)} $left lagi", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("Jadwal sholat $area", color = InkSoft, fontSize = 13.sp, maxLines = 1)
            } else {
                Text("Jadwal sholat", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(area, color = InkSoft, fontSize = 13.sp, maxLines = 1)
            }
        }
        today.times.forEach { (p, time) ->
            val bg = when (p) {
                current -> PrayerNow
                nextPair?.first?.takeIf { current == null && nextPair.second.toLocalDate() == date } -> PrayerNext
                else -> Color.Transparent
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("${p.emoji} ${name(p)}", color = InkSoft, fontSize = 13.sp, maxLines = 1)
                Text(time.format(DateTimeFormatter.ofPattern("HH:mm")), color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun KidTile(app: AppEntry, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.size(width = 200.dp, height = 132.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(app.color),
            focusedContainerColor = Color(app.color),
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(5.dp, Color.White), shape = shape),
        ),
        glow = ClickableSurfaceDefaults.glow(
            focusedGlow = Glow(elevationColor = Color(app.color), elevation = 24.dp),
        ),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    app.banner != null -> Image(app.banner, app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    app.icon != null -> Image(app.icon, app.label, Modifier.size(64.dp))
                }
            }
            Text(
                app.label,
                color = Ink,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun SmallTile(symbol: String, label: String, modifier: Modifier, size: Dp = 100.dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Card.copy(alpha = 0.5f),
            focusedContainerColor = Card,
            contentColor = InkSoft,
            focusedContentColor = Ink,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(4.dp, Color(0xFFB8A9E8)), shape = shape),
        ),
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(symbol, fontSize = if (size < 100.dp) 24.sp else 30.sp)
            Text(label, fontSize = if (size < 100.dp) 12.sp else 14.sp)
        }
    }
}

@Composable
private fun QuoteBanner() {
    val ctx = LocalContext.current
    val quotes = remember { Quotes.load(ctx).shuffled() }
    val quote by produceState(quotes.first()) {
        var i = 0
        while (true) {
            delay(Config.QUOTE_ROTATE_MS)
            i = (i + 1) % quotes.size
            value = quotes[i]
        }
    }
    Crossfade(targetState = quote, animationSpec = tween(900), label = "quote") { q ->
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Card.copy(alpha = 0.7f))
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("💡", fontSize = 22.sp)
            Spacer(Modifier.width(14.dp))
            Text(q.id, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                "  ·  ${q.en}", color = InkSoft, fontSize = 15.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AllAppsScreen(onLaunch: (Intent) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember { Apps.allApps(ctx) }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Text("Semua aplikasi · All apps", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(12.dp),
        ) {
            items(apps, key = { it.packageName }) { app ->
                AppGridTile(
                    app = app,
                    pinned = null,
                    modifier = if (app == apps.first()) Modifier.focusRequester(first) else Modifier,
                ) { onLaunch(app.launchIntent) }
            }
        }
    }
    LaunchedEffect(apps) { if (apps.isNotEmpty()) runCatching { first.requestFocus() } }
}

/** One app in a grid. [pinned] null = plain launcher tile; true/false shows the pin state. */
@Composable
internal fun AppGridTile(app: AppEntry, pinned: Boolean?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val pinColor = Color(0xFFC8F0DC)
    Surface(
        onClick = onClick,
        modifier = modifier.height(110.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (pinned == true) pinColor else Card.copy(alpha = 0.7f),
            focusedContainerColor = if (pinned == true) pinColor else Card,
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (pinned == true) Border(BorderStroke(3.dp, Color(0xFF6CC79A)), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, Color(0xFFB8A9E8)), shape = shape),
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    when {
                        app.banner != null -> Image(app.banner, app.label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        app.icon != null -> Image(app.icon, app.label, Modifier.size(48.dp))
                    }
                }
                Text(app.label, color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(4.dp))
            }
            if (pinned == true) {
                Text(
                    "📌", fontSize = 18.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** Parent-only: choose which apps get a big tile on the kids' screen, and their order. */
@Composable
internal fun PinManagerScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember { Apps.allApps(ctx) }
    var pinned by remember { mutableStateOf(PinnedApps.list(ctx)) }
    val first = remember { FocusRequester() }
    fun touch() { ScreenTime.unlockParent(ctx) }
    val labels = apps.associate { it.packageName to it.label }

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("📌 Aplikasi di layar anak", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Pilih aplikasi untuk disematkan / dilepas · OK to pin or unpin", color = InkSoft, fontSize = 16.sp)
            }
            PillButton("✓  Selesai") { onDone() }
        }
        Spacer(Modifier.height(12.dp))
        // Current order, with buttons to move each pinned app left or right.
        val installedPinned = pinned.filter { it in labels }
        if (installedPinned.isEmpty()) {
            Text("Belum ada aplikasi yang disematkan", color = InkSoft, fontSize = 16.sp)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                items(installedPinned, key = { it }) { pkg ->
                    Row(
                        Modifier.clip(RoundedCornerShape(18.dp)).background(Card.copy(alpha = 0.6f)).padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillButton("◀", width = 48.dp) { PinnedApps.move(ctx, pkg, -1); pinned = PinnedApps.list(ctx); touch() }
                        Text(labels.getValue(pkg), color = Ink, fontSize = 16.sp, maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp))
                        PillButton("▶", width = 48.dp) { PinnedApps.move(ctx, pkg, 1); pinned = PinnedApps.list(ctx); touch() }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(12.dp),
        ) {
            items(apps, key = { it.packageName }) { app ->
                AppGridTile(
                    app = app,
                    pinned = app.packageName in pinned,
                    modifier = if (app == apps.first()) Modifier.focusRequester(first) else Modifier,
                ) {
                    PinnedApps.toggle(ctx, app.packageName)
                    pinned = PinnedApps.list(ctx)
                    touch()
                }
            }
        }
    }
    LaunchedEffect(apps) { if (apps.isNotEmpty()) runCatching { first.requestFocus() } }
}

@Composable
private fun VideoCard(
    video: VideoItem,
    progress: WatchProgress?,
    modifier: Modifier = Modifier.size(width = 192.dp, height = 108.dp),
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(16.dp)
    val thumb by produceState(Thumbnails.cached(video)?.asImageBitmap(), video.path) {
        if (value == null) value = Thumbnails.load(ctx, video)?.asImageBitmap()
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0xFF3D3355), focusedContainerColor = Color(0xFF3D3355)),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(4.dp, Color.White), shape = shape)),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(elevationColor = Color(0xFF8FD3F4), elevation = 16.dp)),
    ) {
        Box(Modifier.fillMaxSize()) {
            val t = thumb
            if (t != null) {
                Image(t, video.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text("🎬", fontSize = 36.sp, modifier = Modifier.align(Alignment.Center))
            }
            if (video.durationMs > 0) {
                Text(
                    formatClock(video.durationMs), color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (progress?.watched == true) {
                Text(
                    "✓ Ditonton", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color(0xFF2E9E6A).copy(alpha = 0.9f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            val fraction = progress?.fraction(video.durationMs) ?: 0f
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = if (fraction > 0f) 8.dp else 6.dp),
            ) {
                Text(
                    video.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
                )
                if (fraction > 0f) {
                    // Watch progress: a rounded bar under the title, inset from the rounded corners.
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.35f))
                    ) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color(0xFFFF5C8A)))
                    }
                }
            }
        }
    }
}

/** Full-screen, friendly "time to pray" lock shown during a prayer break. */
@Composable
private fun PrayerBreakScreen(state: ScreenTimeState, now: LocalDateTime, onParent: () -> Unit) {
    val prayer = state.prayerBreak ?: return
    val name = if (prayer == Prayer.Dzuhur && now.dayOfWeek == DayOfWeek.FRIDAY) "Jumat" else prayer.label
    val minsLeft = state.prayerBreakEndsAt?.let { (Duration.between(now, it).toMinutes() + 1).coerceAtLeast(1) }
    val parentButton = remember { FocusRequester() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFE6F7EE), Color(0xFFD6ECFA))))
    ) {
        Text(
            now.format(DateTimeFormatter.ofPattern("HH:mm")),
            color = InkSoft, fontSize = 30.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 28.dp),
        )
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("🕌", fontSize = 84.sp)
            Text(
                "Waktunya sholat $name!", color = Ink, fontSize = 44.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Ayo ambil wudhu dan sholat dulu 🤲", color = InkSoft, fontSize = 24.sp,
                textAlign = TextAlign.Center,
            )
            Text(
                "Time to pray — let's take wudu first", color = InkSoft.copy(alpha = 0.8f), fontSize = 17.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            )
            if (minsLeft != null) {
                Spacer(Modifier.height(22.dp))
                Text(
                    "⏳ Nonton lagi dalam $minsLeft menit",
                    color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.8f))
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
        SmallTile(
            "🔒", "Orang tua",
            Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 28.dp).focusRequester(parentButton),
            size = 84.dp,
        ) { onParent() }
    }
    LaunchedEffect(prayer) { runCatching { parentButton.requestFocus() } }
}
