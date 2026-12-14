package com.zulfakar.kidshome.companion

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF3D3355)
val InkSoft = Color(0xFF7A7192)
val Purple = Color(0xFF6B5BB5)
val Pink = Color(0xFFFF5C8A)
val Mint = Color(0xFF2E9E6A)
val Bg = Color(0xFFFFF1E6)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Purple, onPrimary = Color.White, secondary = Pink,
                    background = Bg, surface = Color.White, onSurface = Ink, onBackground = Ink,
                    primaryContainer = Color(0xFFE9E3FF), onPrimaryContainer = Ink,
                ),
            ) {
                var tv by remember { mutableStateOf(TvStore.load(this)) }
                val current = tv
                if (current == null) {
                    PairScreen(onPaired = { TvStore.save(this, it); tv = it })
                } else {
                    VideosScreen(
                        tv = current,
                        onTvMoved = { TvStore.save(this, it); tv = it },
                        onForget = {
                            val old = tv
                            if (old != null) lifecycleScope.launch { runCatching { TvApi(old).unpair() } }
                            TvStore.clear(this); tv = null
                        },
                    )
                }
            }
        }
    }
}
