package com.marksy.os.market

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class PracticeCompareModelsTest {
    private val answer = """{"amount": 100000, "period": "MAX", "from": "2026-11-02", "to": "2026-12-04", "lines": [
        {"kind": "YOU", "id": "you", "label": "You", "tradeStyle": "mixed", "costTag": "Your practice charges", "days": 3, "early": true,
         "earnedInr": "150.25", "costInr": "40.10", "keptInr": "110.15", "keptPct": "0.11",
         "costParts": {"brokerInr": "0.00", "sttInr": "20.00", "exchangeSebiInr": "0.63", "gstInr": "0.11", "stampInr": "1.50",
                       "slippageInr": "1.93", "dpInr": "15.93", "fundInr": "0.00"},
         "points": [{"date": "2026-12-02", "keptInr": "-10.00"}, {"date": "2026-12-03", "keptInr": "45.50"}, {"date": "2026-12-04", "keptInr": "110.15"}]},
        {"kind": "NIFTY", "id": "NSE_INDEX|Nifty 50", "label": "Nifty 50", "tradeStyle": "index fund", "costTag": "Index fund fee", "days": 24,
         "early": true, "earnedInr": "-300.00", "costInr": "4.80", "keptInr": "-304.80", "keptPct": "-0.30", "costParts": null,
         "points": [{"date": "2026-11-02", "keptInr": "12.00"}]}]}"""

    @Test
    fun moneyArrivesAsExactDecimalsAndPointsAsDates() {
        val c = PracticeCompareDto.parse(JSONObject(answer))
        assertEquals(100000, c.amount)
        assertEquals(LocalDate.parse("2026-11-02"), c.from)
        assertEquals(LocalDate.parse("2026-12-04"), c.to)
        val you = c.lines[0]
        assertEquals(PracticeCompareLine.YOU, you.kind)
        assertEquals(BigDecimal("150.25"), you.earnedInr)
        assertEquals(BigDecimal("40.10"), you.costInr)
        assertEquals(BigDecimal("110.15"), you.keptInr)
        assertEquals(BigDecimal("0.11"), you.keptPct)
        assertTrue(you.early)
        assertEquals(BigDecimal("40.10"), you.costParts!!.total)
        assertEquals(listOf(LocalDate.parse("2026-12-02"), LocalDate.parse("2026-12-03"), LocalDate.parse("2026-12-04")), you.points.map { it.date })
        assertEquals(you.keptInr, you.points.last().keptInr)
        assertNull(c.lines[1].costParts)
    }

    @Test
    fun aLineWithoutItsMoneyFailsTheWholeAnswer() {
        val broken = JSONObject(answer).apply { getJSONArray("lines").getJSONObject(0).remove("keptInr") }
        assertThrows(JSONException::class.java) { PracticeCompareDto.parse(broken) }
    }
}
