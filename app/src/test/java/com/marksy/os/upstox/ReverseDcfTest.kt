package com.marksy.os.upstox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.abs

class ReverseDcfTest {
    // By hand: margin stays 9%, so profit = 90 × 1.1^t; Σ 90 × (1.1/1.13)^t over 8 years = 639.10,
    // terminal 90 × 1.1^8 × 1.05 / (0.13 − 0.05) / 1.13^8 = 952.48, together ₹1,591.58 Cr.
    @Test
    fun knownGrowthReproducesTheMarketCap() {
        val cap = 1591.58
        assertEquals(cap, ReverseDcf.value(sales = 1000.0, margin = 0.09, growth = 0.10), cap * 0.001)
        val g = ReverseDcf.impliedGrowth(cap, sales = 1000.0, margin = 0.09)!!
        assertEquals(0.10, g, 1e-4)
        assertEquals(cap, ReverseDcf.value(1000.0, 0.09, g), cap * 0.001)
    }

    @Test
    fun marginMovingToTheEndMarginStillSolves() {
        val a = ReverseDcf.Assumptions(discount = 0.12, endMargin = 0.12, endGrowth = 0.04)
        val cap = ReverseDcf.value(1000.0, 0.02, 0.18, a)
        assertEquals(0.18, ReverseDcf.impliedGrowth(cap, 1000.0, 0.02, a)!!, 1e-4)
    }

    @Test
    fun noRootInRangeIsNull() {
        assertNull(ReverseDcf.impliedGrowth(1e9, sales = 100.0, margin = 0.01))
        assertNull(ReverseDcf.impliedGrowth(0.001, sales = 100.0, margin = 0.10))
    }

    private val yearly = listOf(
        FinancialSeries("revenue", listOf(FinancialPeriod("Mar 2026", 1000.0, null))),
        FinancialSeries("net_profit", listOf(FinancialPeriod("Mar 2026", 90.0, null)))
    )
    private val quarterly = listOf(FinancialSeries("net_profit", listOf("Sep 2026", "Jun 2026", "Mar 2026", "Dec 2025", "Sep 2025").map { FinancialPeriod(it, 25.0, null) }))

    private fun inputs(sector: String? = "Refineries", cap: Double? = 1591.58, pe: Double? = 16.0, y: List<FinancialSeries> = yearly) =
        ReverseDcf.inputs(sector, cap, pe, y, quarterly)

    @Test
    fun inputsUseTheLatestYearAndTheProfileMarketCap() {
        val i = inputs()
        assertNotNull(i)
        i!!
        assertEquals(1591.58, i.marketCapCr, 0.0)
        assertEquals(1000.0, i.salesCr, 0.0)
        assertEquals(0.09, i.margin, 1e-9)
    }

    @Test
    fun hiddenForFinancials() {
        listOf("Banks - Private Sector", "Finance - NBFC", "Insurance", "Finance - Housing").forEach { assertNull(it, inputs(sector = it)) }
        assertNull(inputs(sector = null))
    }

    @Test
    fun hiddenWithoutRevenue() {
        assertNull(inputs(y = yearly.filter { it.category != "revenue" }))
        assertNull(inputs(y = listOf(FinancialSeries("revenue", listOf(FinancialPeriod("Mar 2026", 0.0, null))), yearly[1])))
    }

    @Test
    fun hiddenWithoutACompanyMarketCap() {
        assertNull(inputs(cap = null))
        assertNull(inputs(pe = null))
        // Ten times P/E × trailing profit: a sector total, not this company.
        assertNull(inputs(cap = 16_000.0))
    }
}
