package com.zulfakar.kidshome

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

data class AppEntry(
    val packageName: String,
    val label: String,
    val banner: ImageBitmap?,
    val icon: ImageBitmap?,
    val launchIntent: Intent,
    val color: Long = 0xFFE9E3FF,
)

object Apps {

    private fun launchIntent(pm: PackageManager, pkg: String): Intent? =
        (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg))
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    private fun entry(ctx: Context, pkg: String, label: String? = null, color: Long? = null): AppEntry? {
        val pm = ctx.packageManager
        val intent = launchIntent(pm, pkg) ?: return null
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        val banner = runCatching {
            (intent.component?.let { pm.getActivityBanner(it) } ?: pm.getApplicationBanner(info))
                ?.toBitmap(320, 180)?.asImageBitmap()
        }.getOrNull()
        val icon = runCatching { pm.getApplicationIcon(info).toBitmap(128, 128).asImageBitmap() }.getOrNull()
        return AppEntry(
            packageName = pkg,
            label = label ?: pm.getApplicationLabel(info).toString(),
            banner = banner,
            icon = icon,
            launchIntent = intent,
            color = color ?: 0xFFE9E3FF,
        )
    }

    /** Pinned apps that are installed, in pin order, each with a pastel tile colour. */
    fun kidApps(ctx: Context): List<AppEntry> =
        PinnedApps.list(ctx).mapNotNull { pkg ->
            val preset = Config.KID_APPS.firstOrNull { it.packageName == pkg }
            entry(ctx, pkg, preset?.label, preset?.color)
        }.mapIndexed { i, app ->
            if (Config.KID_APPS.any { it.packageName == app.packageName }) app
            else app.copy(color = Config.TILE_COLORS[i % Config.TILE_COLORS.size])
        }

    fun allApps(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val pkgs = linkedSetOf<String>()
        listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).forEach { cat ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
                .forEach { pkgs += it.activityInfo.packageName }
        }
        pkgs -= ctx.packageName
        return pkgs.mapNotNull { entry(ctx, it) }.sortedBy { it.label.lowercase() }
    }
}

/** Which apps get a big tile on the kids' screen. Managed from the parent screen. */
object PinnedApps {
    private const val PREFS = "pinned"
    private const val KEY = "packages"

    fun list(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY, null) ?: return Config.KID_APPS.map { it.packageName }
        return raw.split(',').filter { it.isNotBlank() }
    }

    fun isPinned(ctx: Context, pkg: String) = pkg in list(ctx)

    /** Pins at the end of the row, or unpins. Returns the new pinned state. */
    fun toggle(ctx: Context, pkg: String): Boolean {
        val current = list(ctx).toMutableList()
        val pinned = if (pkg in current) { current.remove(pkg); false } else { current.add(pkg); true }
        save(ctx, current)
        return pinned
    }

    /** Moves a pinned app one step left (-1) or right (+1). */
    fun move(ctx: Context, pkg: String, delta: Int) {
        val current = list(ctx).toMutableList()
        val i = current.indexOf(pkg)
        val j = i + delta
        if (i < 0 || j !in current.indices) return
        current[i] = current[j].also { current[j] = current[i] }
        save(ctx, current)
    }

    private fun save(ctx: Context, pkgs: List<String>) =
        prefs(ctx).edit().putString(KEY, pkgs.joinToString(",")).apply()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Home screen layout options set by a parent. */
object HomeLayout {
    private const val PREFS = "layout"

    /** When false the app tiles row is hidden, the parent button moves to the top-right and videos get the space. */
    fun showApps(ctx: Context) = prefs(ctx).getBoolean("showApps", true)

    fun setShowApps(ctx: Context, show: Boolean) = prefs(ctx).edit().putBoolean("showApps", show).apply()

    /** When true, the next video in the row starts by itself after one finishes in VLC. Off by default. */
    fun autoplay(ctx: Context) = prefs(ctx).getBoolean("autoplay", false)

    fun setAutoplay(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("autoplay", on).apply()

    /** When true, a video continues where it was stopped last time. On by default. */
    fun resume(ctx: Context) = prefs(ctx).getBoolean("resume", true)

    fun setResume(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("resume", on).apply()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
