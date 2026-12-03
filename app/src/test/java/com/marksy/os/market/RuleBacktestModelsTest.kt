package com.marksy.os.market

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate

class RuleBacktestModelsTest {
    private fun answer(index: String = "\"12.40\"", tooFew: Boolean = false, shorter: Boolean = false) = JSONObject(
        """{"symbol": "ARE&M", "companyName": "Amara Raja Energy", "rule": "MA50_CROSS", "ruleLabel": "Price crosses above its 50-day average",
           "ruleHow": "Buys when the price crosses above its 50-day average; sells when it crosses back below.", "period": "3Y",
           "testedFrom": "2023-12-04", "testedTo": "2026-12-03", "shorterThanAsked": $shorter, "startingAmount": "100000.00",
           "returnPct": "-4.10", "endAmount": "95900.00", "buyHoldReturnPct": "-23.05", "buyHoldEndAmount": "76950.00",
           "indexName": "Nifty 50", "indexReturnPct": $index, "trades": 21, "holdingAtEnd": true, "deepestFallPct": "-21.80",
           "minTrades": 30, "tooFewTrades": $tooFew, "warning": ${if (tooFew) "\"Only 21 trades. That is too few to trust; this could be luck.\"" else "null"},
           "costRoundTripPct": "0.45", "curve": [{"date": "2023-12-04", "rule": "100000.00", "buyHold": "100000.00"},
           {"date": "2026-12-03", "rule": "95900.00", "buyHold": "76950.00"}],
           "notice": "Tested on official NSE daily prices from 4 Dec 2023 to 3 Dec 2026. Past results do not predict future results."}"""
    )

    @Test
    fun theAnswerKeepsEveryDecimalStringExactly() {
        val r = RuleBacktestDto.parse(answer())
        assertEquals(BigDecimal("100000.00"), r.startingAmount)
        assertEquals(BigDecimal("-4.10"), r.returnPct)
        assertEquals(BigDecimal("95900.00"), r.endAmount)
        assertEquals(BigDecimal("-23.05"), r.buyHoldReturnPct)
        assertEquals(BigDecimal("12.40"), r.indexReturnPct)
        assertEquals(BigDecimal("-21.80"), r.deepestFallPct)
        assertEquals(BigDecimal("0.45"), r.costRoundTripPct)
        assertEquals(LocalDate.of(2023, 12, 4), r.testedFrom)
        assertEquals(21, r.trades)
        assertTrue(r.holdingAtEnd)
        assertNull(r.warning)
        assertEquals(2, r.curve.size)
        assertEquals(BigDecimal("76950.00"), r.curve[1].buyHold)
        // The chart reads the curve as percent from the starting amount, so its zero line is the start.
        val (rule, hold) = r.chartLines()
        assertEquals(listOf(0.0, -4.1), rule.map { Math.round(it * 100) / 100.0 })
        assertEquals(-23.05, Math.round(hold.last() * 100) / 100.0, 0.0)
    }

    @Test
    fun anIndexThatDoesNotCoverTheSessionsIsNull() {
        assertNull(RuleBacktestDto.parse(answer(index = "null")).indexReturnPct)
    }

    @Test
    fun aMissingFigureIsAnErrorNeverAZero() {
        val partial = answer().apply { remove("returnPct") }
        assertThrows(JSONException::class.java) { RuleBacktestDto.parse(partial) }
    }

    @Test
    fun theRequestSendsTheServersIdsAndEncodesTheSymbol() {
        assertEquals("symbol=ARE%26M&rule=MA20_MA50_CROSS&period=5Y", RuleBacktestRequest("ARE&M", BacktestRule.MA20_MA50_CROSS, BacktestPeriod.FIVE_YEARS).query())
        assertEquals("symbol=INFY&rule=RSI_UNDER_30&period=1Y", RuleBacktestRequest("INFY", BacktestRule.RSI_UNDER_30, BacktestPeriod.ONE_YEAR).query())
        assertEquals(listOf("MA50_CROSS", "RSI_UNDER_30", "HIGH20_BREAKOUT", "MA20_MA50_CROSS"), BacktestRule.entries.map { it.name })
        assertEquals(listOf("1Y", "3Y", "5Y"), BacktestPeriod.entries.map { it.id })
    }

    @Test
    fun failuresReadAsPlainWords() {
        // Until the server is deployed every call is an unknown route: FastAPI's own 404, or a proxy's page with no envelope.
        assertEquals(MarketDataState.Error(RuleBacktestCopy.NOT_AVAILABLE), RuleBacktestCopy.of(MarketApiException("HTTP 404", 404, "MRA_NOT_FOUND", "Not Found")))
        assertEquals(MarketDataState.Error(RuleBacktestCopy.NOT_AVAILABLE), RuleBacktestCopy.of(MarketApiException("HTTP 404", 404)))
        assertEquals(MarketDataState.Error(RuleBacktestCopy.NOT_AVAILABLE), RuleBacktestCopy.of(MarketApiException("HTTP 503", 503, "MRA_NOT_CONFIGURED", "Not configured.")))
        assertEquals(MarketDataState.Error(RuleBacktestCopy.NO_HISTORY),
            RuleBacktestCopy.of(MarketApiException("HTTP 404", 404, "MRA_NO_PRICE_HISTORY", "Daily prices 'INFY 3Y' was not found.")))
        assertEquals(MarketDataState.Error("Stock 'XYZ' was not found."), RuleBacktestCopy.of(MarketApiException("HTTP 404", 404, "MRA_NOT_FOUND", "Stock 'XYZ' was not found.")))
        val jump = "This stock's price history has a jump on 12 Mar 2024 that looks like a split or bonus we cannot adjust for, so the result is not shown."
        assertEquals(MarketDataState.Error(jump), RuleBacktestCopy.of(MarketApiException("HTTP 422", 422, "MRA_UNADJUSTED_PRICE_JUMP", jump)))
        assertEquals(MarketDataState.Error("Test this covers NSE equities only."),
            RuleBacktestCopy.of(MarketApiException("HTTP 422", 422, "MRA_VALIDATION_FAILED", "Test this covers NSE equities only.")))
        assertEquals(MarketDataState.Unavailable, RuleBacktestCopy.of(MarketApiException("Not signed in to Marksy", 401)))
        assertEquals(MarketDataState.Error(RuleBacktestCopy.UNREACHABLE), RuleBacktestCopy.of(MarketApiException("HTTP 500", 500, "MRA_INTERNAL", "An unexpected error occurred.")))
        assertEquals(MarketDataState.Error(RuleBacktestCopy.UNREACHABLE), RuleBacktestCopy.of(IOException("timeout")))
        assertEquals(MarketDataState.Error(RuleBacktestCopy.UNREACHABLE), RuleBacktestCopy.of(JSONException("bad")))
    }

    @Test
    fun tooFewTradesMutesEveryReturn() {
        val few = RuleBacktestDto.parse(answer(tooFew = true))
        assertTrue(few.tooFewTrades)
        assertEquals("Only 21 trades. That is too few to trust; this could be luck.", few.warning)
        assertEquals(BacktestTone.MUTED, few.toneOf(BigDecimal("18.60")))
        assertEquals(BacktestTone.MUTED, few.toneOf(BigDecimal("-4.10")))

        val enough = RuleBacktestDto.parse(answer())
        assertFalse(enough.tooFewTrades)
        assertEquals(BacktestTone.GAIN, enough.toneOf(BigDecimal("18.60")))
        assertEquals(BacktestTone.LOSS, enough.toneOf(BigDecimal("-4.10")))
        // Shown to one decimal, so a figure that reads 0.0% is not coloured as a loss.
        assertEquals(BacktestTone.FLAT, enough.toneOf(BigDecimal("-0.04")))
    }

    @Test
    fun aShortHistorySaysWhichDaysItCovers() {
        assertEquals("4 Dec 2023 – 3 Dec 2026 · ₹1,00,000 at the start", RuleBacktestCopy.span(RuleBacktestDto.parse(answer())))
        assertEquals("Covers only 4 Dec 2023 – 3 Dec 2026: stored prices don't reach back 3 years.", RuleBacktestCopy.span(RuleBacktestDto.parse(answer(shorter = true))))
    }
}
