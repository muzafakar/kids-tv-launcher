package com.zulfakar.kidshome

import com.zulfakar.kidshome.UsageMath.PAUSED
import com.zulfakar.kidshome.UsageMath.RESUMED
import com.zulfakar.kidshome.UsageMath.SCREEN_INTERACTIVE
import com.zulfakar.kidshome.UsageMath.SCREEN_NON_INTERACTIVE
import com.zulfakar.kidshome.UsageMath.DEVICE_SHUTDOWN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageMathTest {
    private val min = 60_000L
    private val day = 1_000_000_000L // arbitrary midnight
    private val counted: (String) -> Boolean = { it != "home" && it != "settings" }

    private fun r(pkg: String?, type: Int, atMin: Long) = UsageRecord(pkg, type, day + atMin * min)

    @Test fun countsSimpleSession() {
        val res = UsageMath.sum(listOf(r("yt", RESUMED, 10), r("yt", PAUSED, 40), r("home", RESUMED, 40)), day, day + 60 * min, counted)
        assertEquals(30 * min, res.usedMs)
        assertEquals("home", res.foreground)
    }

    @Test fun ongoingSessionCountsUntilNow() {
        val res = UsageMath.sum(listOf(r("yt", RESUMED, 10)), day, day + 25 * min, counted)
        assertEquals(15 * min, res.usedMs)
        assertEquals("yt", res.foreground)
    }

    @Test fun launcherAndExemptAppsAreFree() {
        val res = UsageMath.sum(
            listOf(r("home", RESUMED, 0), r("home", PAUSED, 5), r("settings", RESUMED, 5), r("settings", PAUSED, 20)),
            day, day + 30 * min, counted,
        )
        assertEquals(0L, res.usedMs)
        assertNull(res.foreground)
    }

    @Test fun clipsAtMidnight() {
        val res = UsageMath.sum(listOf(r("yt", RESUMED, -30), r("yt", PAUSED, 20)), day, day + 60 * min, counted)
        assertEquals(20 * min, res.usedMs)
    }

    @Test fun screenOffIsNotCounted() {
        val res = UsageMath.sum(
            listOf(r("yt", RESUMED, 0), r(null, SCREEN_NON_INTERACTIVE, 10), r(null, SCREEN_INTERACTIVE, 50), r("yt", PAUSED, 55)),
            day, day + 60 * min, counted,
        )
        assertEquals(15 * min, res.usedMs)
    }

    @Test fun switchingAppsWithoutPauseEvents() {
        val res = UsageMath.sum(listOf(r("yt", RESUMED, 0), r("kids", RESUMED, 10), r("home", RESUMED, 25)), day, day + 30 * min, counted)
        assertEquals(25 * min, res.usedMs)
    }

    @Test fun shutdownEndsSession() {
        val res = UsageMath.sum(listOf(r("yt", RESUMED, 0), r(null, DEVICE_SHUTDOWN, 10)), day, day + 60 * min, counted)
        assertEquals(10 * min, res.usedMs)
        assertNull(res.foreground)
    }

    @Test fun trampolineActivityStopDoesNotEndSession() {
        val ev = listOf(
            UsageRecord("yt", RESUMED, day + 10 * min, "Shell"),
            UsageRecord("yt", PAUSED, day + 10 * min + 1000, "Shell"),
            UsageRecord("yt", RESUMED, day + 10 * min + 1000, "Main"),
            UsageRecord("yt", UsageMath.STOPPED, day + 10 * min + 2000, "Shell"),
        )
        val res = UsageMath.sum(ev, day, day + 40 * min, counted)
        assertEquals(30 * min, res.usedMs)
        assertEquals("yt", res.foreground)
    }

    @Test fun lateEventsAreSortedFirst() {
        val res = UsageMath.sum(listOf(r("yt", PAUSED, 30), r("yt", RESUMED, 10)), day, day + 60 * min, counted)
        assertEquals(20 * min, res.usedMs)
    }
}
