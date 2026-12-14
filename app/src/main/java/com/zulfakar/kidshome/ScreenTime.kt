package com.zulfakar.kidshome

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** One usage event, reduced to what the counting needs (keeps the math testable). */
data class UsageRecord(val pkg: String?, val type: Int, val time: Long, val cls: String? = null)

data class UsageResult(val usedMs: Long, val foreground: String?)

/** Pure counting logic over usage events. Event type values match [UsageEvents.Event]. */
object UsageMath {
    const val RESUMED = 1            // ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
    const val PAUSED = 2             // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
    const val SCREEN_INTERACTIVE = 15
    const val SCREEN_NON_INTERACTIVE = 16
    const val STOPPED = 23
    const val DEVICE_SHUTDOWN = 26
    const val DEVICE_STARTUP = 27

    /**
     * Adds up foreground time of counted apps between [dayStart] and [now].
     * Events may start before [dayStart] (so an app already open at midnight is seen); time before it is clipped.
     */
    /**
     * Today's extra minutes when a parent adds [addMin] after "stop now":
     * the kid gets [addMin] minutes from now, whatever the limit and the time already used.
     */
    fun resumeBonusMin(usedMs: Long, limitMin: Int, addMin: Int): Int {
        val usedMin = ((usedMs.coerceAtLeast(0) + 59_999) / 60_000).toInt() // round up: never less than addMin
        return usedMin - limitMin + addMin
    }

    fun sum(events: List<UsageRecord>, dayStart: Long, now: Long, counted: (String) -> Boolean): UsageResult {
        var total = 0L
        var fg: String? = null
        var fgCls: String? = null
        var since = 0L
        var screenOn = true

        fun close(at: Long) {
            val pkg = fg ?: return
            if (screenOn && counted(pkg)) {
                val from = maxOf(since, dayStart)
                val to = minOf(at, now)
                if (to > from) total += to - from
            }
            since = at
        }

        for (e in events.sortedBy { it.time }) {
            when (e.type) {
                RESUMED -> { close(e.time); fg = e.pkg; fgCls = e.cls; since = e.time }
                // Only the activity that is in front ends the session: apps like YouTube start through a
                // trampoline activity whose PAUSED/STOPPED arrives after the real screen has resumed.
                PAUSED, STOPPED -> if (e.pkg == fg && (e.cls == null || fgCls == null || e.cls == fgCls)) {
                    close(e.time); fg = null; fgCls = null
                }
                SCREEN_NON_INTERACTIVE -> { close(e.time); screenOn = false }
                SCREEN_INTERACTIVE -> { since = e.time; screenOn = true }
                DEVICE_SHUTDOWN, DEVICE_STARTUP -> { close(e.time); fg = null; fgCls = null; screenOn = true }
            }
        }
        close(now)
        return UsageResult(total, fg)
    }
}

data class ScreenTimeState(
    val usedMs: Long,
    val budgetMs: Long,
    val foreground: String?,
    val hasUsagePermission: Boolean,
    /** The prayer whose break is running now (and not skipped by a parent), if any. */
    val prayerBreak: Prayer? = null,
    val prayerBreakEndsAt: LocalDateTime? = null,
    /** The next prayer and when it starts (today only), for the pre-prayer warning. */
    val upcomingPrayer: Pair<Prayer, LocalDateTime>? = null,
    /** A parent pressed "stop now" today; lifted by adding time. */
    val stopped: Boolean = false,
) {
    val remainingMs: Long get() = if (stopped) 0 else (budgetMs - usedMs).coerceAtLeast(0)
    val timeUp: Boolean get() = stopped || (hasUsagePermission && usedMs >= budgetMs)

    /** Watching is not allowed right now: daily time used up, or a prayer break. */
    val blocked: Boolean get() = timeUp || prayerBreak != null
}

object ScreenTime {
    private const val PREFS = "screentime"
    private val zone: ZoneId get() = ZoneId.systemDefault()

    /** Packages that never use up the budget. Settings is guarded by the PIN instead. */
    private val EXEMPT = setOf(
        "com.android.tv.settings", "com.android.systemui", "android",
        "com.google.android.permissioncontroller", "com.google.android.packageinstaller",
        // Shows the pairing code for the companion app's remote; nothing to watch there.
        "com.google.android.tv.remote.service",
    )

    private val _state = MutableStateFlow<ScreenTimeState?>(null)
    val state: StateFlow<ScreenTimeState?> = _state

    fun isCounted(ctx: Context, pkg: String) = pkg != ctx.packageName && pkg !in EXEMPT

    fun refresh(ctx: Context): ScreenTimeState {
        val today = LocalDate.now(zone)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val perm = hasUsagePermission(ctx)
        val usage = if (perm) {
            UsageMath.sum(readEvents(ctx, dayStart - 6 * 3600_000L, now), dayStart, now) { isCounted(ctx, it) }
        } else UsageResult(0, null)
        // Prayer break: from each prayer time for PRAYER_BREAK_MIN minutes, unless a parent skipped it.
        val nowTime = LocalDateTime.now(zone)
        val schedule = PrayerRepo.cached(ctx, today)
        val current = schedule?.current(nowTime, Config.PRAYER_BREAK_MIN.toLong())
        val skipped = current != null && prefs(ctx).getString("prayerOverride", null) == "$today:${current.name}"
        val breakPrayer = current?.takeIf { !skipped }
        val breakEnds = breakPrayer?.let { schedule.times[it]?.let { t -> today.atTime(t).plusMinutes(Config.PRAYER_BREAK_MIN.toLong()) } }
        val upcoming = schedule?.next(nowTime, null)
        val s = ScreenTimeState(
            usage.usedMs, budgetMs(ctx, today), usage.foreground, perm,
            prayerBreak = breakPrayer, prayerBreakEndsAt = breakEnds, upcomingPrayer = upcoming,
            stopped = prefs(ctx).getString("stoppedDate", null) == today.toString(),
        )
        _state.value = s
        return s
    }

    private fun readEvents(ctx: Context, from: Long, to: Long): List<UsageRecord> {
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val events = usm.queryEvents(from, to) ?: return emptyList()
        val out = ArrayList<UsageRecord>(256)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            out += UsageRecord(e.packageName, e.eventType, e.timeStamp, e.className)
        }
        return out
    }

    // --- budget -----------------------------------------------------------------

    fun dailyLimitMin(ctx: Context) = prefs(ctx).getInt("limitMin", Config.DEFAULT_DAILY_LIMIT_MIN)

    fun setDailyLimitMin(ctx: Context, min: Int) =
        prefs(ctx).edit().putInt("limitMin", min.coerceIn(Config.MIN_LIMIT_MIN, Config.MAX_LIMIT_MIN)).apply()

    fun bonusMinToday(ctx: Context, today: LocalDate = LocalDate.now(zone)): Int {
        val p = prefs(ctx)
        return if (p.getString("bonusDate", null) == today.toString()) p.getInt("bonusMin", 0) else 0
    }

    fun addBonus(ctx: Context, min: Int) {
        val today = LocalDate.now(zone)
        val p = prefs(ctx)
        if (p.getString("stoppedDate", null) == today.toString()) {
            // After "stop now": give exactly [min] minutes from now, and lift the stop.
            val used = refresh(ctx).usedMs
            p.edit().remove("stoppedDate").apply()
            setBonusToday(ctx, UsageMath.resumeBonusMin(used, dailyLimitMin(ctx), min))
            return
        }
        // Negative extra time (left by older versions of "stop now") would swallow the added minutes.
        val current = bonusMinToday(ctx, today).coerceAtLeast(0)
        p.edit().putString("bonusDate", today.toString()).putInt("bonusMin", current + min).apply()
    }

    /** Sets today's extra time to an exact value (may be negative). */
    fun setBonusToday(ctx: Context, min: Int) {
        prefs(ctx).edit().putString("bonusDate", LocalDate.now(zone).toString()).putInt("bonusMin", min).apply()
    }

    /** Ends today's watching now, until a parent adds time (or midnight). Limit changes don't lift it. */
    fun stopNow(ctx: Context): ScreenTimeState {
        prefs(ctx).edit().putString("stoppedDate", LocalDate.now(zone).toString()).apply()
        return refresh(ctx)
    }

    private fun budgetMs(ctx: Context, today: LocalDate) =
        (dailyLimitMin(ctx) + bonusMinToday(ctx, today)) * 60_000L

    /** True once per budget per day, so the warning pill shows only once (again after extra time). */
    fun shouldWarn(ctx: Context, s: ScreenTimeState): Boolean {
        val key = "${LocalDate.now(zone)}:${s.budgetMs}"
        val p = prefs(ctx)
        if (p.getString("warned", null) == key) return false
        p.edit().putString("warned", key).apply()
        return true
    }

    /** Parent override: let watching continue during the prayer break that is running now. */
    fun skipCurrentPrayerBreak(ctx: Context) {
        val p = _state.value?.prayerBreak ?: refresh(ctx).prayerBreak ?: return
        prefs(ctx).edit().putString("prayerOverride", "${LocalDate.now(zone)}:${p.name}").apply()
        refresh(ctx)
    }

    /** True once per key, for one-time warnings (e.g. "prayer:2026-11-29:Dzuhur"). */
    fun firstTime(ctx: Context, key: String): Boolean {
        val p = prefs(ctx)
        if (p.getString("warnedPrayer", null) == key) return false
        p.edit().putString("warnedPrayer", key).apply()
        return true
    }

    // --- parent session -----------------------------------------------------------

    fun isParentUnlocked(ctx: Context) = prefs(ctx).getLong("parentUntil", 0) > System.currentTimeMillis()

    fun unlockParent(ctx: Context) =
        prefs(ctx).edit().putLong("parentUntil", System.currentTimeMillis() + Config.PARENT_SESSION_MS).apply()

    fun lockParent(ctx: Context) = prefs(ctx).edit().putLong("parentUntil", 0).apply()

    // --- permissions ----------------------------------------------------------------

    fun hasUsagePermission(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun canDrawOverlays(ctx: Context) = Settings.canDrawOverlays(ctx)

    internal fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** "1 jam 5 menit". Remaining time rounds up, elapsed time rounds down. */
fun formatDuration(ms: Long, roundUp: Boolean = true): String {
    val totalMin = if (roundUp) (ms + 59_999) / 60_000 else ms / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h == 0L -> "$m menit"
        m == 0L -> "$h jam"
        else -> "$h jam $m menit"
    }
}
