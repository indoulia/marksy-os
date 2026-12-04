package com.marksy.os.upstox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ResultsDueTest {
    private fun quarterly(vararg periods: String) =
        listOf(FinancialSeries("revenue", periods.map { FinancialPeriod(it, 1.0, null) }), FinancialSeries("net_profit", listOf(FinancialPeriod(periods.last(), 1.0, null))))

    @Test
    fun decemberQuarterIs45DaysIntoTheNextYear() {
        val due = ResultsDue.from(quarterly("Sep 2026", "Jun 2026"), LocalDate.of(2026, 12, 3))!!
        assertEquals("Q3 FY27", due.quarter)
        assertEquals(LocalDate.of(2027, 2, 14), due.by)
        assertEquals("in 73 days", due.countdown)
    }

    @Test
    fun marchQuarterGets60Days() {
        val due = ResultsDue.from(quarterly("Dec 2026"), LocalDate.of(2027, 5, 30))!!
        assertEquals("Q4 FY27", due.quarter)
        assertEquals(LocalDate.of(2027, 5, 30), due.by)
        assertEquals("today", due.countdown)
    }

    @Test
    fun pastTheDeadlineWithNoNewerQuarterIsLate() {
        val due = ResultsDue.from(quarterly("Jun 2026", "Mar 2026"), LocalDate.of(2026, 12, 5))!!
        assertEquals("Q2 FY27", due.quarter)
        assertEquals(LocalDate.of(2026, 11, 14), due.by)
        assertEquals("21 days late", due.countdown)
    }

    @Test
    fun noQuarterlyDataHidesIt() {
        assertNull(ResultsDue.from(emptyList(), LocalDate.of(2026, 12, 5)))
        assertNull(ResultsDue.from(quarterly("FY 2026"), LocalDate.of(2026, 12, 5)))
    }
}
