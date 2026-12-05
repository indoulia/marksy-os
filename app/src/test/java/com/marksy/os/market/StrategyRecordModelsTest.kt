package com.marksy.os.market

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class StrategyRecordModelsTest {
    private val parts = """{"brokerInr": 40.0, "sttInr": 50.0, "exchangeSebiInr": 20.0, "gstInr": 10.0, "stampInr": 5.0, "slippageInr": 35.0, "dpInr": 0.0}"""
    private val noParts = """{"brokerInr": null, "sttInr": null, "exchangeSebiInr": null, "gstInr": null, "stampInr": null, "slippageInr": null, "dpInr": null}"""

    private fun day(date: String, costParts: String = parts) =
        """{"sessionDate": "$date", "grossInr": 500.0, "costInr": 160.0, "netInr": 340.0, "netPct": 0.34, "indexPct": -0.2, "pickCount": 20, "costParts": $costParts}"""

    private fun record(capital: String = "100000") = JSONObject(
        """{"versionId": 1, "label": "Day Fade Picks · v1", "capitalInr": $capital,
           "summary": {"days": 2, "minDays": 30, "daysToLook": 28, "daysUp": 1, "daysBeatIndex": 1, "grossInr": 600.0, "costInr": 320.0,
                       "netInr": 280.0, "grossPct": 0.6, "costPct": 0.32, "netPct": 0.28, "costParts": $noParts,
                       "deepestFallInr": 60.0, "deepestFallPct": 0.06},
           "days": [${day("2026-11-27")}, {"sessionDate": "2026-11-30", "grossInr": null, "costInr": null, "netInr": null, "netPct": -0.06,
                    "indexPct": null, "pickCount": 20, "costParts": $noParts}]}"""
    )

    @Test
    fun aRecordKeepsEveryDayWithItsEarnedCostsAndKept() {
        val r = PaperRecordDto.parse(record())
        assertEquals(1, r.versionId)
        assertEquals(100000, r.capitalInr)
        assertEquals(listOf("2026-11-27", "2026-11-30"), r.days.map { it.sessionDate })
        val d = r.days.first()
        assertEquals(500.0, d.grossInr!!, 0.0)
        assertEquals(160.0, d.costInr!!, 0.0)
        assertEquals(340.0, d.netInr!!, 0.0)
        assertEquals(-0.2, d.indexPct!!, 0.0)
        assertEquals(20, d.pickCount)
        assertEquals(PaperCostPartsDto(40.0, 50.0, 20.0, 10.0, 5.0, 35.0, 0.0), d.costParts)
        val s = r.summary
        assertEquals(28, s.daysToLook)
        assertEquals(1, s.daysBeatIndex)
        assertEquals(0.32, s.costPct!!, 0.0)
        assertEquals(60.0, s.deepestFallInr!!, 0.0)
    }

    @Test
    fun unrebuiltCostsAndMissingFiguresReadAsNull() {
        val r = PaperRecordDto.parse(record(capital = "null"))
        assertNull(r.capitalInr)
        assertNull(r.summary.costParts)
        val d = r.days[1]
        assertNull(d.grossInr)
        assertNull(d.netInr)
        assertNull(d.indexPct)
        assertNull(d.costParts)
        assertEquals(-0.06, d.netPct, 0.0)
    }

    @Test
    fun moreThanFiftyDaysAreAllKept() {
        val many = (1..60).joinToString(",") { day("2026-01-01") }
        val json = record().put("days", org.json.JSONArray("[$many]"))
        assertEquals(60, PaperRecordDto.parse(json).days.size)
    }

    @Test
    fun anOlderServersAnswerIsRefused() {
        assertThrows(JSONException::class.java) { PaperRecordDto.parse(JSONObject("""{"versionId": 1, "label": "x"}""")) }
    }

    @Test
    fun aDayKeepsItsTradesInPickOrder() {
        val json = JSONObject(day("2026-11-27")).put(
            "picks", org.json.JSONArray(
                """[{"symbol": "AAA", "side": "SHORT", "entryDate": "2026-11-27", "entryPrice": 1234.5, "exitPrice": 1220.0, "quantity": 40,
                     "grossInr": 580.0, "costInr": 12.5, "netInr": 567.5},
                    {"symbol": "BBB", "side": "SHORT", "entryDate": "2026-11-26", "entryPrice": 99.0, "exitPrice": 101.0, "quantity": 10,
                     "grossInr": -20.0, "costInr": 1.0, "netInr": -21.0}]"""
            )
        )
        val d = PaperDayDetailDto.parse(json)
        assertEquals("2026-11-27", d.day.sessionDate)
        assertEquals(listOf("AAA", "BBB"), d.picks.map { it.symbol })
        assertEquals(PaperPickDto("AAA", "SHORT", "2026-11-27", 1234.5, 1220.0, 40, 580.0, 12.5, 567.5), d.picks.first())
        assertEquals("2026-11-26", d.picks[1].entryDate)
    }

    @Test
    fun aMissingDayReadsInPlainWords() {
        val notFound = MarketApiException("x", 404, "PAPER_DAY_NOT_FOUND", "No settled paper result for that day.")
        assertEquals(MarketDataState.Error("No settled paper result for that day."), StrategyCopy.of(notFound, StrategyCopy.NOT_AVAILABLE))
    }
}
