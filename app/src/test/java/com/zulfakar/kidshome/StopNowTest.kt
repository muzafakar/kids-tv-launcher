package com.zulfakar.kidshome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopNowTest {
    private val min = 60_000L

    private fun budgetMs(usedMs: Long, limitMin: Int) = (limitMin + UsageMath.stopBonusMin(usedMs, limitMin)) * min

    @Test fun stopsPartWayThroughTheDay() {
        assertEquals(-80, UsageMath.stopBonusMin(40 * min + 30_000, 120))
        assertTrue(budgetMs(40 * min + 30_000, 120) <= 40 * min + 30_000)
    }

    @Test fun alreadyOverTheLimitKeepsItUp() {
        assertEquals(10, UsageMath.stopBonusMin(130 * min, 120))
        assertTrue(budgetMs(130 * min, 120) <= 130 * min)
    }

    @Test fun nothingWatchedYet() {
        assertEquals(-120, UsageMath.stopBonusMin(0, 120))
        assertEquals(0L, budgetMs(0, 120))
    }

    @Test fun addingTimeAfterStopGivesThatMuchMore() {
        val used = 40 * min
        assertEquals(15 * min, budgetMs(used, 120) + 15 * min - used)
    }
}
