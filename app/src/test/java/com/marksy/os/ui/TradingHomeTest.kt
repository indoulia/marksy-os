package com.marksy.os.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TradingHomeTest {
    // Home names the tips about to end: the last 15% before the target, the first 15% above the stop (0 = stop, 1 = target).
    @Test
    fun nearLinesNameTheTipsCloseToTargetOrStop() {
        val at = listOf("HAL" to 0.9f, "TCS" to 0.5f, "KIRLOSBROS" to 0.1f, "INFY" to 0.85f, "SBIN" to 0.99f, "ITC" to 1f)
        assertEquals("4 near target · HAL, INFY +2", TradingHome.nearTarget(at))
        assertEquals("1 near stop · KIRLOSBROS", TradingHome.nearStop(at))
        assertEquals("None near target", TradingHome.nearTarget(listOf("TCS" to 0.5f)))
        assertEquals("None near stop", TradingHome.nearStop(emptyList()))
    }

    // Phone 2026-12-04: Home counted yours, followed and Marksy's tips as "Open tips" while Ask counted only yours.
    @Test
    fun homeSaysItCountsAllOpenTips() {
        assertEquals("All open tips", TradingHome.TITLE)
        assertEquals(OpenScope.ALL.label, TradingHome.TITLE.substringBefore(' '))
    }
}
