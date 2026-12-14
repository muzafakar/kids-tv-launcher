package com.zulfakar.kidshome

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Bumped on every Home press / service kick so the UI returns to the kids' screen. */
    private val homeSignal = mutableIntStateOf(0)

    /** The video VLC is playing for us, so its result can be saved and the next one found. */
    private var playingPath: String? = null

    /** A video the companion app asked to play; started once we're back in front. */
    private var pendingPlayPath: String? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private val vlcPlayer = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val pos = data?.getLongExtra("extra_position", -1L) ?: -1L
        val dur = data?.getLongExtra("extra_duration", -1L) ?: -1L
        val path = playingPath
        playingPath = null
        Log.d(TAG, "VLC finished: code=${result.resultCode} pos=$pos dur=$dur path=$path")
        if (path == null) return@registerForActivityResult
        val finished = finishedNormally(result.resultCode, pos, dur)
        val fallbackDur = VideoRepo.current().firstOrNull { it.path == path }?.durationMs ?: 0L
        when {
            finished -> VideoProgress.recordFinished(this, path, if (dur > 0) dur else fallbackDur)
            pos > 0 -> VideoProgress.recordStopped(this, path, pos, if (dur > 0) dur else fallbackDur)
        }
        if (finished && HomeLayout.autoplay(this)) {
            VideoRepo.nextAfter(path)?.let { playVideo(it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenTimeService.start(this)
        VideoProgress.load(this)
        // Needed to list videos in /sdcard/Movies (asked once; a parent can also grant it over adb).
        // WRITE lets the companion app add, rename and delete videos.
        // Location lets weather and prayer times follow where the TV is (Wi-Fi location; no GPS).
        val wanted = buildList {
            if (!VideoRepo.hasPermission(this@MainActivity) || !VideoRepo.canWrite(this@MainActivity)) {
                add(android.Manifest.permission.READ_EXTERNAL_STORAGE); add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            if (!PlaceRepo.hasPermission(this@MainActivity) && !PlaceRepo.answered(this@MainActivity)) {
                add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
        pendingPlayPath = intent?.getStringExtra(EXTRA_PLAY_PATH)
        setContent {
            HomeScreen(
                homeSignal = homeSignal.intValue,
                onLaunch = { launch(it) },
                onPlayVideo = { playVideo(it) },
                onOpenSettings = {
                    launch(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homeSignal.intValue++
        intent.getStringExtra(EXTRA_PLAY_PATH)?.let { pendingPlayPath = it }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Only an actual answer counts (a dialog closed by something else returns no results).
        val i = permissions.indexOf(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        if (i >= 0 && i < grantResults.size) PlaceRepo.setAnswered(this)
        if (PlaceRepo.hasPermission(this)) lifecycleScope.launch { PlaceRepo.refresh(this@MainActivity, force = true) }
    }

    override fun onResume() {
        super.onResume()
        // Follow the TV if it moved (looks at most every few hours).
        lifecycleScope.launch { PlaceRepo.refresh(this@MainActivity) }
        // Start after any VLC result from the video that was closed has been handled.
        val path = pendingPlayPath ?: return
        pendingPlayPath = null
        main.postDelayed({
            lifecycleScope.launch {
                val video = VideoRepo.load(this@MainActivity).firstOrNull { it.path == path }
                if (video != null) playVideo(video)
            }
        }, 400)
    }

    /**
     * True when VLC played the video to the end. VLC reports a finished video as RESULT_OK with
     * position and duration both 0; after Back it reports the real position (e.g. 3651 of 8000 ms).
     */
    private fun finishedNormally(code: Int, pos: Long, dur: Long): Boolean {
        if (code != Activity.RESULT_OK) return false
        if (pos <= 0 && dur <= 0) return true
        return dur > 0 && pos >= dur - minOf(END_TOLERANCE_MS, dur / 20)
    }

    private fun isBlocked(pkg: String): Boolean {
        val st = ScreenTime.refresh(this)
        return st.blocked && ScreenTime.isCounted(this, pkg) && !ScreenTime.isParentUnlocked(this)
    }

    private fun playVideo(video: VideoItem) {
        if (isBlocked(Config.VIDEO_PLAYER_PKG)) return
        // Always ask VLC to report back, so progress is saved (and autoplay can continue).
        if (VideoRepo.isPlayerInstalled(this)) {
            try {
                playingPath = video.path
                val start = if (HomeLayout.resume(this)) VideoProgress.resumePositionMs(video) else 0L
                vlcPlayer.launch(VideoRepo.playForResultIntent(video, start))
                return
            } catch (_: ActivityNotFoundException) {
                playingPath = null
            } catch (_: SecurityException) {
                playingPath = null
            }
        }
        launch(VideoRepo.playIntent(this, video))
    }

    private fun launch(intent: Intent) {
        // Never let a kid app start once the day's time is used up or during a prayer break.
        val pkg = intent.component?.packageName ?: intent.`package`
        if (pkg != null && isBlocked(pkg)) return
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val EXTRA_PLAY_PATH = "com.zulfakar.kidshome.PLAY_PATH"
        private const val TAG = "KidsHome"
        private const val END_TOLERANCE_MS = 2_000L
    }
}
