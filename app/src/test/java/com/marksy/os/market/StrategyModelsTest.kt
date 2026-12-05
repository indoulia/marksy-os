package com.marksy.os.market

import com.marksy.os.practice.TradingMode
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

class StrategyModelsTest {
    private fun item(status: String = "testing", days: Int = 12, tooFew: Boolean = true) = JSONObject(
        """{"versionId": 1, "name": "Day Fade Picks", "version": 1, "label": "Day Fade Picks · v1", "kind": "Intraday short",
           "tagline": "Short the gainers.", "status": "$status", "statusText": "Being tested, not proven",
           "results": {"days": $days, "minDays": 30, "tooFewDays": $tooFew, "netPct": 1.25, "indexPct": -0.4,
                       "indexIncomplete": false, "firstDay": "2026-11-02", "lastDay": "2026-12-03"}}"""
    )

    private fun percent(v: Double) = String.format(java.util.Locale.ROOT, "%+.1f%%", v)

    @Test
    fun aStrategyParsesItsStatusAndRealResults() {
        val s = StrategyDto.parse(item())
        assertEquals("Day Fade Picks · v1", s.label)
        assertEquals("Being tested, not proven", s.statusText)
        assertEquals(12, s.results.days)
        assertEquals(1.25, s.results.netPct!!, 0.0)
        assertTrue(s.results.tooFewDays)
        assertTrue(s.followable)
        assertFalse(StrategyDto.parse(item(status = "stopped")).followable)
    }

    @Test
    fun anOlderServersShapeIsRefusedSoItReadsNotAvailable() {
        val old = JSONObject("""{"versionId": 2, "label": "Coin-Flip Fade · v1", "name": "Coin-Flip Fade", "stage": "practice", "mode": "PRACTICE",
            "paper": {"sessions": 3, "pnlInrCum": {"zeroDelivery": 1.0, "flat20": 2.0}}}""")
        val error = assertThrows(JSONException::class.java) { StrategyDto.parse(old) }
        assertEquals(MarketDataState.Error(StrategyCopy.NOT_AVAILABLE), StrategyCopy.of(error, StrategyCopy.NOT_AVAILABLE))
    }

    @Test
    fun tooFewDaysIsSaidFirstAndNoDaysShowsNoFigures() {
        val few = StrategyDto.parse(item()).results
        assertEquals("Too few days to judge · +1.3% after costs · Nifty -0.4% · 12 days", StrategyCopy.results(few, ::percent))
        val enough = StrategyDto.parse(item(days = 30, tooFew = false)).results
        assertEquals("+1.3% after costs · Nifty -0.4% · 30 days", StrategyCopy.results(enough, ::percent))
        val none = StrategyResultsDto(0, 30, true, null, null, false, null, null)
        assertEquals("No paper days yet", StrategyCopy.results(none, ::percent))
    }

    @Test
    fun theDetailKeepsPlainWordsAndStartedPicksOnly() {
        val json = item().put("howItTrades", JSONObject("""{"direction": "short only", "holding": "open to close", "names": "20"}"""))
            .put("picks", JSONObject("""{"sessionDate": "2026-12-04", "items": [{"symbol": "AAA", "side": "SHORT"}, {"side": "SHORT"}]}"""))
        val d = StrategyDetailDto.parse(json)
        assertEquals(listOf("Direction" to "short only", "Holding" to "open to close", "Names a day" to "20"), d.howItTrades)
        assertEquals("2026-12-04", d.picks!!.sessionDate)
        assertEquals(listOf(StrategyPickDto("AAA", "SHORT")), d.picks!!.items)
        assertNull(StrategyDetailDto.parse(item().put("picks", JSONObject.NULL)).picks)
    }

    @Test
    fun rupeesInHowItTradesReadAsTheRupeeSign() {
        val d = StrategyDetailDto.parse(item().put("howItTrades", JSONObject("""{"position": "Rs 5,000 a name", "universe": "Rs. 100 Cr+ names"}""")))
        assertEquals(listOf("From" to "₹100 Cr+ names", "Size" to "₹5,000 a name"), d.howItTrades)
    }

    @Test
    fun aFollowKeepsEveryRupeeExactly() {
        val f = PracticeFollowDto.parse(JSONObject(
            """{"followId": "7", "versionId": 1, "label": "Day Fade Picks · v1", "amount": "25000.00", "firstSession": "2026-12-08",
               "followedAt": "2026-12-07T12:30:00Z", "stoppedAt": null, "lastSession": null, "active": true, "days": 2, "resultInr": "182.50",
               "entries": [{"sessionDate": "2026-12-09", "netPct": "-0.5000", "resultInr": "-125.00"},
                           {"sessionDate": "2026-12-08", "netPct": "1.2300", "resultInr": "307.50"}]}"""
        ))
        assertEquals(BigDecimal("25000.00"), f.amount)
        assertEquals(BigDecimal("182.50"), f.resultInr)
        assertEquals(BigDecimal("-125.00"), f.entries.first().resultInr)
        assertTrue(f.active)
        assertEquals(2, f.entries.size)
    }

    @Test
    fun realModeNeverOffersAFollow() {
        val s = StrategyDto.parse(item())
        assertEquals(FollowControl.PRACTICE_ONLY, FollowControl.of(TradingMode.REAL, s, null))
        assertEquals(FollowControl.CAN_FOLLOW, FollowControl.of(TradingMode.PRACTICE, s, null))
        assertEquals(FollowControl.NOT_RUNNING, FollowControl.of(TradingMode.PRACTICE, StrategyDto.parse(item(status = "failed")), null))
        val following = PracticeFollowDto("7", 1, "x", BigDecimal("25000"), null, null, true, 0, BigDecimal.ZERO, emptyList())
        assertEquals(FollowControl.FOLLOWING, FollowControl.of(TradingMode.PRACTICE, s, following))
        assertEquals(FollowControl.CAN_FOLLOW, FollowControl.of(TradingMode.PRACTICE, s, following.copy(active = false)))
    }

    @Test
    fun amountChoicesFitTheAvailableCash() {
        assertEquals(listOf(25_000, 50_000, 1_00_000), FollowAmounts.choices(BigDecimal("100000.00")))
        assertEquals(listOf(25_000, 30_000), FollowAmounts.choices(BigDecimal("30999.99")))
        assertEquals(listOf(25_000, 50_000), FollowAmounts.choices(BigDecimal("50000")))
        assertEquals(listOf(12_000), FollowAmounts.choices(BigDecimal("12345")))
        assertEquals(emptyList<Int>(), FollowAmounts.choices(BigDecimal("9999")))
        assertEquals(listOf(25_000, 50_000, 10_00_000), FollowAmounts.choices(BigDecimal("2500000")))
    }

    @Test
    fun failuresReadInPlainWords() {
        fun api(status: Int, code: String?, message: String?) = MarketApiException("x", status, code, message)
        val na = StrategyCopy.FOLLOW_NOT_AVAILABLE
        assertEquals(MarketDataState.Unavailable, StrategyCopy.of(api(401, "MRA_UNAUTHENTICATED", "no"), na))
        assertEquals(MarketDataState.Error(na), StrategyCopy.of(api(404, null, null), na))
        assertEquals(MarketDataState.Error(na), StrategyCopy.of(api(404, "MRA_NOT_FOUND", "Not Found"), na))
        assertEquals(MarketDataState.Error(na), StrategyCopy.of(api(503, "MRA_NOT_CONFIGURED", "Strategies are not configured on this server."), na))
        assertEquals(MarketDataState.Error(StrategyCopy.PRACTICE_ONLY), StrategyCopy.of(api(403, "MRA_PRACTICE_ONLY", "Following a strategy works with practice money only."), na))
        assertEquals(MarketDataState.Error("No such strategy."), StrategyCopy.of(api(404, "STRATEGY_NOT_FOUND", "No such strategy."), na))
        assertEquals(MarketDataState.Error(StrategyCopy.UNREACHABLE), StrategyCopy.of(api(500, "MRA_INTERNAL", "boom"), na))
        assertEquals(MarketDataState.Error(StrategyCopy.UNREACHABLE), StrategyCopy.of(IOException("timeout"), na))
    }

    @Test
    fun theAccountReadsFollowedCashAndDefaultsItToZero() {
        val base = """{"startingCash": "100000.00", "cash": "100182.50", "reservedCash": "0.00", "availableCash": "75182.50",
            "holdingsValue": "0.00", "totalValue": "100182.50", "totalCostPaid": "0.00", "realisedPnl": "0.00", "unrealisedPnl": "0.00",
            "pendingOrders": 0, "costRatePerSide": "0.00225", "resetAt": null"""
        assertEquals(BigDecimal("25000.00"), PracticeAccountDto.parse(JSONObject("$base, \"followedCash\": \"25000.00\"}")).followedCash)
        assertEquals(BigDecimal.ZERO, PracticeAccountDto.parse(JSONObject("$base}")).followedCash)
    }
}
