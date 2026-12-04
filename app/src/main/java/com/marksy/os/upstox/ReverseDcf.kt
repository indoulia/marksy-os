package com.marksy.os.upstox

import kotlin.math.pow

/** Reverse DCF: the sales growth at which 8 years of net profit (margin sliding to the end margin) plus a Gordon tail equal the market cap. */
object ReverseDcf {
    const val YEARS = 8
    const val LOW = -0.30
    const val HIGH = 0.80

    data class Assumptions(val discount: Double = 0.13, val endMargin: Double = 0.09, val endGrowth: Double = 0.05)

    /** What the solver needs, all ₹ Cr except [margin] (latest yearly net profit ÷ revenue). */
    data class Inputs(val marketCapCr: Double, val salesCr: Double, val margin: Double)

    fun value(sales: Double, margin: Double, growth: Double, a: Assumptions = Assumptions()): Double {
        var total = 0.0
        var profit = 0.0
        for (t in 1..YEARS) {
            profit = sales * (1 + growth).pow(t) * (margin + (a.endMargin - margin) * t / YEARS)
            total += profit / (1 + a.discount).pow(t)
        }
        return total + profit * (1 + a.endGrowth) / (a.discount - a.endGrowth) / (1 + a.discount).pow(YEARS)
    }

    /** The growth in [LOW]..[HIGH] whose [value] is [marketCap], by bisection; null when there is none. */
    fun impliedGrowth(marketCap: Double, sales: Double, margin: Double, a: Assumptions = Assumptions()): Double? {
        if (a.discount <= a.endGrowth) return null
        fun gap(g: Double) = value(sales, margin, g, a) - marketCap
        var lo = LOW
        var hi = HIGH
        var loGap = gap(lo)
        if (loGap == 0.0) return lo
        if ((loGap < 0) == (gap(hi) < 0)) return null
        repeat(100) {
            val mid = (lo + hi) / 2
            val midGap = gap(mid)
            if ((midGap < 0) == (loGap < 0)) { lo = mid; loGap = midGap } else hi = mid
        }
        return (lo + hi) / 2
    }

    private val FINANCIAL = listOf("bank", "financ", "nbfc", "insur", "lending")

    /** Banks, lenders and insurers live on their balance sheets, so sales growth says little; an unknown sector counts as one. */
    fun isFinancial(sector: String?): Boolean = sector == null || FINANCIAL.any { sector.contains(it, ignoreCase = true) }

    /** Upstox documents `sector_market_cap_inr` as the sector's total but its samples are per company, so it must match P/E × trailing profit. */
    fun inputs(sector: String?, profileCapCr: Double?, pe: Double?, yearly: List<FinancialSeries>, quarterly: List<FinancialSeries>): Inputs? {
        if (isFinancial(sector) || profileCapCr == null || profileCapCr <= 0 || pe == null || pe <= 0) return null
        val revenue = yearly.firstOrNull { it.category == "revenue" }?.history.orEmpty()
        val profit = yearly.firstOrNull { it.category == "net_profit" }?.history.orEmpty().associateBy { it.period }
        val latest = revenue.firstOrNull { it.period in profit } ?: return null
        if (latest.value <= 0) return null
        val lastFour = quarterly.firstOrNull { it.category == "net_profit" }?.history?.take(4)
        val trailing = if (lastFour?.size == 4) lastFour.sumOf { it.value } else profit.getValue(latest.period).value
        if (trailing <= 0) return null
        val ratio = profileCapCr / (pe * trailing)
        if (ratio !in (1 / CAP_TOLERANCE)..CAP_TOLERANCE) return null
        return Inputs(profileCapCr, latest.value, profit.getValue(latest.period).value / latest.value)
    }

    private const val CAP_TOLERANCE = 1.5
}
