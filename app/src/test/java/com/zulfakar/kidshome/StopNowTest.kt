package com.zulfakar.kidshome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopNowTest {
    private val min = 60_000L

    private fun remainingAfterResume(usedMs: Long, limitMin: Int, addMin: Int): Long {
        val budget = (limitMin + UsageMath.resumeBonusMin(usedMs, limitMin, addMin)) * min
        return budget - usedMs
    }

    @Test fun addingTimeAfterStopGivesThatMuchFromNow() {
        assertEquals(15 * min, remainingAfterResume(40 * min, 120, 15))
        assertTrue(remainingAfterResume(40 * min + 20_000, 120, 15) >= 15 * min)
        assertTrue(remainingAfterResume(40 * min + 20_000, 120, 15) < 16 * min)
    }

    @Test fun worksWhenAlreadyOverTheLimit() {
        assertEquals(15 * min, remainingAfterResume(24 * min, 15, 15))
    }

    @Test fun nothingWatchedYet() {
        assertEquals(30 * min, remainingAfterResume(0, 120, 30))
    }

    @Test fun stopFlagMeansTimeUp() {
        val s = ScreenTimeState(usedMs = 10 * min, budgetMs = 120 * min, foreground = null, hasUsagePermission = true, stopped = true)
        assertTrue(s.timeUp)
        assertTrue(s.blocked)
        assertEquals(0L, s.remainingMs)
        assertFalse(s.copy(stopped = false).timeUp)
    }
}
