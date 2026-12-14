package com.zulfakar.kidshome

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps the daily budget: every [Config.TICK_MS] it recounts today's usage, pauses and locks
 * when time is up, guards Android Settings behind the parent PIN, and shows a warning pill.
 */
class ScreenTimeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var lastKickAt = 0L
    private var server: CompanionServer? = null

    private val tick = object : Runnable {
        override fun run() {
            runCatching { check() }
            main.postDelayed(this, Config.TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen time", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Kids Home")
            .setContentText("Menjaga waktu nonton")
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, 1, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        instance = this
        main.post(tick)
        // LAN API for the companion phone app (manage videos from a parent's phone).
        server = CompanionServer(this).takeIf { it.startSafely() }
        if (server != null) CompanionPairing.advertise(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        if (instance === this) instance = null
        main.removeCallbacks(tick)
        CompanionPairing.stopAdvertising(this)
        runCatching { server?.stop() }
        server = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun check() {
        val s = ScreenTime.refresh(this)
        val power = getSystemService(PowerManager::class.java)
        if (!power.isInteractive) return
        val fg = s.foreground ?: return

        if (fg == SETTINGS_PKG && !ScreenTime.isParentUnlocked(this)) {
            kickHome()
            return
        }
        if (fg == SETTINGS_PKG) {
            ScreenTime.unlockParent(this) // keep the parent session alive while they are in Settings
            return
        }
        if (!ScreenTime.isCounted(this, fg)) return

        if (s.blocked) {
            Log.d("KidsHome", "blocked: closing $fg (timeUp=${s.timeUp}, prayer=${s.prayerBreak})")
            pauseMedia()
            kickHome()
            // Some players keep the sound going in the background; ask once more.
            main.postDelayed({ pauseMedia() }, 1_000)
            return
        }
        val upcoming = s.upcomingPrayer
        val minsToPrayer = upcoming?.let { java.time.Duration.between(java.time.LocalDateTime.now(java.time.ZoneId.of(Config.TIMEZONE)), it.second).toMinutes() + 1 }
        if (upcoming != null && minsToPrayer != null && minsToPrayer <= Config.PRAYER_WARN_MIN &&
            ScreenTime.firstTime(this, "prayer:${upcoming.second}:${upcoming.first.name}")
        ) {
            showWarning("🕌  $minsToPrayer menit lagi waktu ${upcoming.first.label}")
        } else if (s.hasUsagePermission && s.remainingMs <= Config.WARN_AT_MIN * 60_000L && ScreenTime.shouldWarn(this, s)) {
            showWarning("⏰  ${formatDuration(s.remainingMs)} lagi ya!")
        }
    }

    private fun kickHome() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastKickAt < 2_000) return
        lastKickAt = now
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun pauseMedia() {
        val am = getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
    }

    private fun showWarning(message: String) {
        if (!ScreenTime.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        val view = TextView(this).apply {
            text = message
            setTextColor(0xFF3D3355.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setPadding(dp(28f), dp(14f), dp(28f), dp(14f))
            background = GradientDrawable().apply {
                cornerRadius = dp(28f).toFloat()
                setColor(0xFFFFE08A.toInt())
            }
            elevation = dp(8f).toFloat()
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(32f)
            y = dp(32f)
        }
        runCatching { wm.addView(view, lp) }.onSuccess {
            main.postDelayed({ runCatching { wm.removeView(view) } }, 10_000)
        }
    }

    companion object {
        private const val CHANNEL = "screentime"
        const val SETTINGS_PKG = "com.android.tv.settings"

        @Volatile private var instance: ScreenTimeService? = null

        /** Re-checks right away (e.g. after the companion app changed the time), instead of on the next tick. */
        fun checkNow() {
            val svc = instance ?: return
            svc.main.post { runCatching { svc.check() } }
        }

        fun start(ctx: Context) {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, ScreenTimeService::class.java))
            }
        }
    }
}
