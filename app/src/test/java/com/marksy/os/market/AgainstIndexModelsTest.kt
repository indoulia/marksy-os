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

class AgainstIndexModelsTest {
    private fun tip(measured: Boolean = true, reason: String? = null) = JSONObject(
        """{"version": "AIX-001", "tipId": "t-1", "direction": "BUY", "measured": $measured,
           "leftOutReason": ${reason?.let { "\"$it\"" } ?: "null"},
           "returnBeforeCosts": ${if (measured) "\"0.071700\"" else "null"}, "returnAfterCosts": ${if (measured) "\"0.067200\"" else "null"},
           "costRoundTrip": "0.004500", "indexFrom": ${if (measured) "\"2026-10-13\"" else "null"}, "indexTo": ${if (measured) "\"2026-10-24\"" else "null"},
           "indexMove": ${if (measured) "\"-0.012300\"" else "null"}, "indexReturn": ${if (measured) "\"-0.012300\"" else "null"},
           "edgeOverIndex": ${if (measured) "\"0.079500\"" else "null"}, "beatIndex": ${if (measured) "true" else "null"}}"""
    )

    private fun source(enough: Boolean = true, minimum: Int = 25, low: String = "\"-0.019000\"", high: String = "\"0.010800\"") = JSONObject(
        """{"version": "AIX-001", "scope": "channel", "scopeId": 7, "name": "Swing Picks", "channelId": 7, "channelName": "Swing Picks",
           "channelType": "TELEGRAM_CHANNEL", "engine": false, "filter": {"period": "LIFETIME", "basis": "FIRST_SEEN", "asOf": "2026-12-04T00:00:00Z"},
           "againstIndex": {"measured": 210, "avgReturnBeforeCosts": "0.008700", "avgReturnAfterCosts": "0.004200",
             "avgIndexReturn": "0.008300", "avgEdgeOverIndex": "-0.004100", "edgeLow": ${if (enough) low else "null"}, "edgeHigh": ${if (enough) high else "null"},
             "beatIndex": 96, "beatIndexPct": "45.71", "enoughTips": $enough, "minimumTips": $minimum, "costRoundTrip": "0.004500",
             "leftOut": {"total": 54, "voided": 41, "mergedDuplicate": 0, "open": 13, "noEntry": 0, "noResult": 0, "noHoldDates": 0, "noIndexData": 0}}}"""
    )

    @Test
    fun aTipKeepsItsFractionsExactlyAndReadsThemAsPercent() {
        val t = TipAgainstIndexDto.parse(tip())
        assertTrue(t.measured)
        assertEquals(BigDecimal("0.071700"), t.returnBeforeCosts)
        assertEquals(BigDecimal("0.067200"), t.returnAfterCosts)
        assertEquals(BigDecimal("0.004500"), t.costRoundTrip)
        assertEquals(LocalDate.of(2026, 10, 13), t.indexFrom)
        assertEquals(BigDecimal("0.079500"), t.edgeOverIndex)
        assertEquals(true, t.beatIndex)
        // Fractions: 0.0717 is 7.17%.
        assertEquals("+7.17%", AgainstIndexCopy.percent(t.returnBeforeCosts!!))
        assertEquals("−1.23%", AgainstIndexCopy.percent(t.indexReturn!!))
        assertEquals("0.45%", AgainstIndexCopy.percent(t.costRoundTrip, signed = false))
        assertEquals(BacktestTone.GAIN, AgainstIndexCopy.toneOf(t.returnAfterCosts))
        assertEquals(BacktestTone.LOSS, AgainstIndexCopy.toneOf(t.indexReturn))
        // Printed as 0.00%, so it is not coloured as a loss.
        assertEquals(BacktestTone.FLAT, AgainstIndexCopy.toneOf(BigDecimal("-0.00004")))
    }

    @Test
    fun anUnmeasuredTipHasNoFiguresAndAMissingFlagIsAnError() {
        val open = TipAgainstIndexDto.parse(tip(measured = false, reason = "OPEN"))
        assertFalse(open.measured)
        assertEquals("OPEN", open.leftOutReason)
        assertNull(open.returnBeforeCosts)
        assertNull(open.indexReturn)
        assertNull(open.indexFrom)
        assertNull(open.beatIndex)
        assertThrows(JSONException::class.java) { TipAgainstIndexDto.parse(tip().apply { remove("measured") }) }
    }

    @Test
    fun eachLeftOutReasonReadsAsAPlainSentence() {
        assertEquals("This tip is still open, so there is no result yet.", AgainstIndexCopy.leftOut("OPEN"))
        assertEquals("This tip was voided, so it is not measured.", AgainstIndexCopy.leftOut("VOIDED"))
        assertEquals("This tip repeats an earlier one with the same terms, so only the first is measured.", AgainstIndexCopy.leftOut("MERGED_DUPLICATE"))
        assertEquals("This tip closed without being entered, so there is no result.", AgainstIndexCopy.leftOut("NO_ENTRY"))
        assertEquals("This tip closed without a result Marksy could score.", AgainstIndexCopy.leftOut("NO_RESULT"))
        assertEquals("The days this tip was held are not on record, so it can't be set against the index.", AgainstIndexCopy.leftOut("NO_HOLD_DATES"))
        assertEquals("There are no Nifty 50 prices for the days this tip was held, so it can't be set against the index.", AgainstIndexCopy.leftOut("NO_INDEX_DATA"))
        assertEquals("This tip is not measured.", AgainstIndexCopy.leftOut(null))
        assertEquals("This tip is not measured.", AgainstIndexCopy.leftOut("SOMETHING_NEW"))
    }

    @Test
    fun aSourceWithTooFewTipsMutesEveryFigureAndUsesTheServersMinimum() {
        val few = SourceAgainstIndexDto.parse(source(enough = false, minimum = 25))
        assertFalse(few.enoughTips)
        assertEquals("Too few closed tips to judge (needs 25)", AgainstIndexCopy.tooFew(few))
        assertEquals(BacktestTone.MUTED, few.toneOf(few.avgReturnAfterCosts))
        assertEquals(BacktestTone.MUTED, few.toneOf(few.avgEdgeOverIndex))
        assertNull(few.verdict())
        assertNull(AgainstIndexCopy.edgeRange(few))

        val enough = SourceAgainstIndexDto.parse(source())
        assertEquals(210, enough.measured)
        assertEquals(BigDecimal("45.71"), enough.beatIndexPct)
        assertEquals(54, enough.leftOut.total)
        assertEquals(13, enough.leftOut.open)
        assertEquals(BacktestTone.GAIN, enough.toneOf(enough.avgReturnAfterCosts))
        assertEquals(BacktestTone.LOSS, enough.toneOf(enough.avgEdgeOverIndex))
        assertEquals("likely −1.90% to +1.08%", AgainstIndexCopy.edgeRange(enough))
        assertEquals("210 tips measured, 54 left out", AgainstIndexCopy.counts(enough))
        assertEquals(AgainstIndexVerdict.NO_EDGE, enough.verdict())
        assertEquals(AgainstIndexVerdict.AHEAD, SourceAgainstIndexDto.parse(source(low = "\"0.001000\"", high = "\"0.020000\"")).verdict())
        assertEquals(AgainstIndexVerdict.BEHIND, SourceAgainstIndexDto.parse(source(low = "\"-0.029100\"", high = "\"-0.019300\"")).verdict())
    }

    @Test
    fun aSourceAnswerWithoutItsJudgementFieldsIsAnError() {
        val noFlag = source().apply { getJSONObject("againstIndex").remove("enoughTips") }
        assertThrows(JSONException::class.java) { SourceAgainstIndexDto.parse(noFlag) }
        val noMinimum = source().apply { getJSONObject("againstIndex").remove("minimumTips") }
        assertThrows(JSONException::class.java) { SourceAgainstIndexDto.parse(noMinimum) }
    }

    @Test
    fun failuresReadAsPlainWords() {
        // Until the server is deployed every call is an unknown route: FastAPI's own 404, or a proxy's page with no envelope.
        assertEquals(MarketDataState.Error(AgainstIndexCopy.NOT_AVAILABLE), AgainstIndexCopy.of(MarketApiException("HTTP 404", 404, "MRA_NOT_FOUND", "Not Found")))
        assertEquals(MarketDataState.Error(AgainstIndexCopy.NOT_AVAILABLE), AgainstIndexCopy.of(MarketApiException("HTTP 404", 404)))
        assertEquals(MarketDataState.Error(AgainstIndexCopy.NOT_AVAILABLE), AgainstIndexCopy.of(MarketApiException("HTTP 503", 503, "MRA_NOT_CONFIGURED", "Not configured.")))
        assertEquals(MarketDataState.Error("Tip 't-9' was not found."), AgainstIndexCopy.of(MarketApiException("HTTP 404", 404, "MRA_NOT_FOUND", "Tip 't-9' was not found.")))
        assertEquals(MarketDataState.Unavailable, AgainstIndexCopy.of(MarketApiException("Not signed in to Marksy", 401)))
        assertEquals(MarketDataState.Error(AgainstIndexCopy.UNREACHABLE), AgainstIndexCopy.of(MarketApiException("HTTP 500", 500, "MRA_INTERNAL", "An unexpected error occurred.")))
        assertEquals(MarketDataState.Error(AgainstIndexCopy.UNREACHABLE), AgainstIndexCopy.of(IOException("timeout")))
        assertEquals(MarketDataState.Error(AgainstIndexCopy.UNREACHABLE), AgainstIndexCopy.of(JSONException("bad")))
    }

    @Test
    fun theTipTabShowsOnlyWithATipAndOpensFirstOnlyFromOne() {
        assertEquals(listOf(TestThisMode.RULE), TestThisModes.modes(null))
        assertEquals(listOf(TestThisMode.RULE), TestThisModes.modes(""))
        assertEquals(listOf(TestThisMode.TIP, TestThisMode.RULE), TestThisModes.modes("t-1"))
        assertEquals(TestThisMode.TIP, TestThisModes.start("t-1", fromTip = true))
        assertEquals(TestThisMode.RULE, TestThisModes.start("t-1", fromTip = false))
        assertEquals(TestThisMode.RULE, TestThisModes.start(null, fromTip = true))
    }

    private fun callsJson(engineTips: String, channelTips: String) = InstrumentCallsDto.parse(JSONObject(
        """{"asOf": "2026-12-04T00:00:00Z", "closedWithinDays": 30,
           "marksy": {"engines": [{"callerId": 3, "name": "Prediction engine", "channelId": 1,
             "scorecard": {"total": 420, "open": 16, "completed": 403, "successful": 33, "failed": 290, "expired": 80, "invalidated": 5, "trustScore": 5},
             "tips": [$engineTips]}]},
           "external": {"channels": [{"channelId": 7, "name": "Swing Picks", "type": "TELEGRAM_CHANNEL",
             "scorecard": {"total": 0, "open": 1, "completed": 0, "successful": 0, "failed": 0, "expired": 0, "invalidated": 0, "trustScore": null},
             "tips": [$channelTips]}]}}"""
    ))

    private fun tipJson(id: String, status: String, seen: String, levels: Boolean = true) =
        """{"tipId": "$id", "symbol": "HAL", "direction": "BUY", "status": "$status", "firstSeenAt": "$seen"${if (levels) ", \"target\": 4780, \"stopLoss\": 4310" else ""}}"""

    @Test
    fun theTrackedTipIsMarksysLeadingCallThenTheNewestOpenThenTheNewestPast() {
        val lead = TrackedTips.of(callsJson(tipJson("e-1", "ACTIVE", "2026-12-01T04:00:00Z"), tipJson("c-1", "ACTIVE", "2026-12-03T04:00:00Z")))!!
        assertEquals("e-1", lead.tip.tipId)
        assertEquals(ScorecardSource("caller", 3, "Prediction engine"), lead.source)
        assertEquals("Of 403 closed tips from Prediction engine, 33 reached their target first · Trust 5", TrackedTips.recordLine(lead))

        val open = TrackedTips.of(callsJson(tipJson("e-2", "TARGET_HIT", "2026-12-02T04:00:00Z"), tipJson("c-2", "ACTIVE", "2026-11-20T04:00:00Z")))!!
        assertEquals("c-2", open.tip.tipId)
        assertEquals(ScorecardSource("channel", 7, "Swing Picks"), open.source)
        // A source with no closed tip has no record to show.
        assertNull(TrackedTips.recordLine(open))

        val past = TrackedTips.of(callsJson(tipJson("e-3", "STOP_HIT", "2026-11-02T04:00:00Z"), tipJson("c-3", "MERGED_DUPLICATE", "2026-11-30T04:00:00Z")))!!
        assertEquals("e-3", past.tip.tipId)
        assertNull(TrackedTips.of(callsJson("", "")))
        assertNull(TrackedTips.of(null))
    }
}
