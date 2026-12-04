package com.marksy.os.ui

import com.marksy.os.market.AgainstIndexCopy
import com.marksy.os.market.AgainstIndexLeftOutDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.market.RuleBacktestDto
import com.marksy.os.market.ScorecardCountsDto
import com.marksy.os.market.ScorecardTrustDto
import com.marksy.os.market.SourceAgainstIndexDto
import com.marksy.os.market.StrategyDto
import com.marksy.os.market.StrategyResultsDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class SheetVisualsTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val placed = Instant.parse("2026-12-04T12:42:00Z")

    private fun shares(vararg v: Double?, max: Double? = null) = SheetVisuals.bars(v.toList(), max)

    @Test
    fun barsShareOneScaleSetByTheLargest() {
        val s = shares(3.01, 2.68)
        assertFalse(s.diverging)
        assertEquals(1f, s.shares[0], 1e-6f)
        assertEquals(2.68f / 3.01f, s.shares[1], 1e-4f)
    }

    @Test
    fun aNegativeValueMakesTheBlockDivergeFromTheCentre() {
        val s = shares(-1.07, 0.09)
        assertTrue(s.diverging)
        assertEquals(-1f, s.shares[0], 1e-6f)
        assertEquals(0.09f / 1.07f, s.shares[1], 1e-4f)
    }

    @Test
    fun barsAreZeroSafe() {
        assertEquals(listOf(0f, 0f), shares(0.0, 0.0).shares)
        assertEquals(listOf(0f, 0f, 0f), shares(null, Double.NaN, Double.POSITIVE_INFINITY).shares)
        assertEquals(emptyList<Float>(), SheetVisuals.bars(emptyList()).shares)
        assertFalse(shares(null, 0.0).diverging)
    }

    @Test
    fun aTinyNonZeroValueStillShowsASliver() {
        val s = shares(100.0, 0.1, -0.1)
        assertEquals(SheetVisuals.MIN_SHARE, s.shares[1], 1e-6f)
        assertEquals(-SheetVisuals.MIN_SHARE, s.shares[2], 1e-6f)
    }

    @Test
    fun aFixedScaleCapsAtTheFullTrack() {
        val s = shares(50.0, 10.0, max = 30.0)
        assertEquals(1f, s.shares[0], 1e-6f)
        assertEquals(1f / 3, s.shares[1], 1e-4f)
    }

    @Test
    fun progressIsCappedAndZeroSafe() {
        assertEquals(17f / 30, SheetVisuals.progress(17, 30), 1e-5f)
        assertEquals(1f, SheetVisuals.progress(40, 30), 0f)
        assertEquals(0f, SheetVisuals.progress(-3, 30), 0f)
        assertEquals(0f, SheetVisuals.progress(0, 0), 0f)
        assertEquals(1f, SheetVisuals.progress(5, 0), 0f)
    }

    private fun trust(score: Int?, completed: Int = 34, minimum: Int = 10) = ScorecardTrustDto(score, completed, minimum, null, null, 0)

    @Test
    fun trustVerdictFollowsTheTrustChipBands() {
        assertEquals(Verdict("Weak", TrackTone.NEGATIVE, up = false), SheetVisuals.trustVerdict(trust(10)))
        assertEquals(Verdict("Fair", TrackTone.WARNING), SheetVisuals.trustVerdict(trust(45)))
        assertEquals(Verdict("Strong", TrackTone.POSITIVE, up = true), SheetVisuals.trustVerdict(trust(65)))
    }

    @Test
    fun anUnscoredSourceSaysSoInItsPill() {
        assertEquals(Verdict("Too few to judge", TrackTone.WARNING), SheetVisuals.trustVerdict(trust(null, completed = 3)))
        assertEquals(Verdict("Not scored yet", TrackTone.MUTED), SheetVisuals.trustVerdict(trust(null, minimum = 0)))
    }

    @Test
    fun ringDescriptionReadsTheScoreOrTheWayToOne() {
        assertEquals("Trust 10 out of 100", SheetVisuals.ringDescription(trust(10)))
        assertEquals("Not scored yet: 3 of 10 closed tips", SheetVisuals.ringDescription(trust(null, completed = 3)))
    }

    private fun counts(hits: Int, stops: Int, expired: Int = 0, exited: Int = 0) =
        ScorecardCountsDto(hits + stops + expired, 0, hits, stops, expired, hits + stops + expired, exited, 0, 0, 0)

    @Test
    fun outcomeSplitNamesTargetAndStop() {
        val parts = SheetVisuals.outcomeSplit(counts(9, 25))
        assertEquals(listOf(9 to "target", 25 to "stop"), parts.map { it.count to it.label })
        assertEquals("9 hit target, 25 hit stop", SheetVisuals.splitDescription(parts))
    }

    @Test
    fun outcomeSplitSaysHitAndMissWhenTipsWereClosedEarly() {
        val parts = SheetVisuals.outcomeSplit(counts(9, 25, expired = 3, exited = 34))
        assertEquals(listOf("hit", "miss", "ran out"), parts.map { it.label })
        assertEquals("9 hits, 25 misses, 3 ran out of time", SheetVisuals.splitDescription(parts))
    }

    private fun index(enough: Boolean = true, low: String? = "-0.0190", high: String? = "-0.0040") = SourceAgainstIndexDto(
        34, BigDecimal("-0.0062"), BigDecimal("-0.0107"), BigDecimal("0.0009"), BigDecimal("-0.0116"),
        low?.let(::BigDecimal), high?.let(::BigDecimal), 7, BigDecimal("20.6"), enough, 20, BigDecimal("0.0045"),
        AgainstIndexLeftOutDto(5, 1, 0, 4, 0, 0, 0, 0)
    )

    @Test
    fun indexVerdictKeepsTooFewVisible() {
        assertEquals(Verdict("Behind the index", TrackTone.NEGATIVE, up = false), SheetVisuals.indexVerdict(index()))
        assertEquals(Verdict("Ahead of the index", TrackTone.POSITIVE, up = true), SheetVisuals.indexVerdict(index(low = "0.001", high = "0.02")))
        assertEquals(Verdict("No edge shown", TrackTone.NEUTRAL), SheetVisuals.indexVerdict(index(low = "-0.01", high = "0.02")))
        assertEquals(Verdict("Too few to judge", TrackTone.WARNING), SheetVisuals.indexVerdict(index(enough = false)))
        assertNull(SheetVisuals.indexVerdict(index(low = null)))
    }

    @Test
    fun indexNotesKeepEveryCaveatTheOldBlockShowed() {
        val few = index(enough = false)
        val notes = SheetVisuals.indexNotes(few)
        assertTrue(notes.contains(AgainstIndexCopy.tooFew(few)))
        assertTrue(notes.any { it.contains("Edge over the index") && it.contains("−1.16%") && it.contains("likely −1.90% to −0.40%") })
        assertTrue(notes.any { it.contains(AgainstIndexCopy.counts(few)) && it.contains("0.45% costs taken off each tip") })
        assertTrue(notes.contains(AgainstIndexCopy.BESIDE_TRUST))
        assertFalse(SheetVisuals.indexNotes(index()).contains(AgainstIndexCopy.tooFew(few)))
    }

    private fun rule(
        ret: String = "-21.3", hold: String = "32.3", indexPct: String? = "23.3", trades: Int = 25, tooFew: Boolean = true, holding: Boolean = false
    ) = RuleBacktestDto(
        "CASTROLIND", null, "MA50_CROSS", "Price crosses above its 50-day average", "Buys when the price closes above its 50-day average.", "3Y",
        LocalDate.of(2023, 1, 2), LocalDate.of(2026, 1, 2), false, BigDecimal("100000"), BigDecimal(ret), BigDecimal("78700"),
        BigDecimal(hold), BigDecimal("132300"), "Nifty 50", indexPct?.let(::BigDecimal), trades, holding, BigDecimal("-41"),
        30, tooFew, if (tooFew) "Only 25 trades: too few to judge." else null, BigDecimal("0.45"), emptyList(), "Past results do not predict future ones."
    )

    @Test
    fun ruleVerdictComparesWithBuyAndHoldAndMutesWithTooFewTrades() {
        assertEquals(Verdict("Lost to buy & hold", TrackTone.MUTED, up = false), SheetVisuals.ruleVerdict(rule()))
        assertEquals(Verdict("Lost to buy & hold", TrackTone.NEGATIVE, up = false), SheetVisuals.ruleVerdict(rule(tooFew = false)))
        assertEquals(Verdict("Beat buy & hold", TrackTone.POSITIVE, up = true), SheetVisuals.ruleVerdict(rule(ret = "40", tooFew = false)))
        // Compared as printed, to one decimal.
        assertEquals(Verdict("Level with buy & hold", TrackTone.NEUTRAL), SheetVisuals.ruleVerdict(rule(ret = "10.04", hold = "9.96", tooFew = false)))
    }

    // Phone 2026-12-04: −49.6% against buy and hold's −80% read "Beat buy & hold" with a rising arrow, like a gain.
    @Test
    fun aLossNeverReadsAsAGainNorAGainAsALoss() {
        assertEquals(Verdict("Lost less than buy & hold", TrackTone.NEUTRAL), SheetVisuals.ruleVerdict(rule(ret = "-49.6", hold = "-80", tooFew = false)))
        assertEquals(Verdict("Gained less than buy & hold", TrackTone.NEUTRAL), SheetVisuals.ruleVerdict(rule(ret = "12", hold = "30", tooFew = false)))
        assertEquals(Verdict("Beat buy & hold", TrackTone.POSITIVE, up = true), SheetVisuals.ruleVerdict(rule(ret = "5", hold = "-10", tooFew = false)))
        assertEquals(Verdict("Lost less than buy & hold", TrackTone.MUTED), SheetVisuals.ruleVerdict(rule(ret = "-49.6", hold = "-80")))
    }

    @Test
    fun tradesPillWarnsBelowTheServersMinimum() {
        assertEquals(Verdict("25 trades · too few", TrackTone.WARNING), SheetVisuals.tradesPill(rule()))
        assertEquals(Verdict("1 trade", TrackTone.NEUTRAL), SheetVisuals.tradesPill(rule(trades = 1, tooFew = false)))
    }

    @Test
    fun ruleNotesKeepEverythingTheOldResultShowed() {
        val notes = SheetVisuals.ruleNotes(rule(holding = true))
        assertEquals("Only 25 trades: too few to judge.", notes.first())
        assertTrue(notes.contains("Buys when the price closes above its 50-day average."))
        assertTrue(notes.contains("This rule: ₹1,00,000 → ₹78,700 after costs."))
        assertTrue(notes.contains("Buy and hold: ₹1,00,000 → ₹1,32,300."))
        assertTrue(notes.contains("Nifty 50 over the same days: +23.3%, no costs."))
        assertTrue(notes.contains("The last trade is still open."))
        assertEquals("Past results do not predict future ones.", notes.last())
        assertFalse(SheetVisuals.ruleNotes(rule(tooFew = false, indexPct = null)).any { it.contains("too few") || it.contains("same days") })
    }

    private fun strategy(status: String = StrategyDto.TESTING, days: Int = 17, tooFew: Boolean = true, incomplete: Boolean = false) = StrategyDto(
        7, "Day Fade Picks", "Day Fade Picks", null, null, status, "Being tested, not proven",
        StrategyResultsDto(days, 30, tooFew, 3.01, 2.68, incomplete, "2026-11-10", "2026-12-03")
    )

    @Test
    fun strategyPillSaysNotProvenWhileBeingTested() {
        assertEquals(Verdict("Not proven", TrackTone.WARNING), SheetVisuals.strategyPill(strategy()))
        assertEquals(Verdict("Being tested, not proven", TrackTone.NEUTRAL), SheetVisuals.strategyPill(strategy(status = "stopped")))
    }

    @Test
    fun strategyNotesKeepTheResultsCaveats() {
        val notes = SheetVisuals.strategyNotes(strategy(incomplete = true).results)
        assertEquals("Too few days to judge: 17 of the 30 it needs. This could be luck.", notes.first())
        assertTrue(notes.any { it.startsWith("Since 10 Nov. Each day it trades its full paper amount") })
        assertTrue(notes.contains("Some Nifty days are missing."))
        assertFalse(SheetVisuals.strategyNotes(strategy(tooFew = false).results).any { it.startsWith("Too few") || it.contains("missing") })
    }

    @Test
    fun followNoteIsTheOldSentence() {
        assertEquals(
            "Each settled session adds this strategy's result after costs, scaled to ₹25,000, to your practice cash. It starts with the next session's 09:15 open. Stop any time.",
            SheetVisuals.followNote(25_000)
        )
    }

    private fun order(
        status: String = PracticeOrderDto.PENDING, side: String = "BUY", ref: String? = "190.40", fillPrice: String? = null, traded: String? = null
    ) = PracticeOrderDto(
        "o1", "CASTROLIND", side, 1, status, "2026-12-04T12:42:00Z", "2026-12-07T03:45:00Z", "", null, ref?.let(::BigDecimal),
        if (status == PracticeOrderDto.FILLED) "2026-12-07T03:45:00Z" else null, fillPrice?.let(::BigDecimal), null, traded?.let(::BigDecimal),
        if (status == PracticeOrderDto.FILLED) BigDecimal("0.43") else null, null, null, null
    )

    @Test
    fun orderPillShowsSideQuantityAndValue() {
        assertEquals("Buy 1 · about ₹190", SheetVisuals.orderPill(order(), approx = null))
        assertEquals("Buy 1 · about ₹200", SheetVisuals.orderPill(order(ref = null), approx = BigDecimal("199.6")))
        assertEquals("Buy 1", SheetVisuals.orderPill(order(ref = null), approx = null))
        assertEquals("Bought 1 · ₹190.25", SheetVisuals.orderPill(order(PracticeOrderDto.FILLED, fillPrice = "190.25", traded = "190.25"), approx = null))
        assertEquals("Sold 1 · ₹190.25", SheetVisuals.orderPill(order(PracticeOrderDto.FILLED, side = "SELL", fillPrice = "190.25"), approx = null))
    }

    @Test
    fun orderStepsShowWhereTheOrderIs() {
        val pending = SheetVisuals.orderSteps(order(), ist, placed)
        assertEquals(listOf("Placed", "Fills", "In portfolio"), pending.map { it.label })
        assertEquals(listOf(StepState.DONE, StepState.NOW, StepState.TODO), pending.map { it.state })
        assertEquals(listOf("Fri, 18:12", "Mon at market open", null), pending.map { it.at })

        val sold = SheetVisuals.orderSteps(order(PracticeOrderDto.FILLED, side = "SELL", fillPrice = "190.25"), ist, placed)
        assertEquals(listOf("Placed", "Filled", "Cash added"), sold.map { it.label })
        assertTrue(sold.all { it.state == StepState.DONE })

        // A refused or cancelled order never reaches the portfolio, so that step is left off.
        val refused = SheetVisuals.orderSteps(order(PracticeOrderDto.REJECTED), ist, placed)
        assertEquals(listOf("Placed", "Not filled"), refused.map { it.label })
        assertEquals(StepState.FAILED, refused[1].state)
        assertNull(refused[1].at)
        assertEquals("Placed Fri, 18:12. Not filled.", SheetVisuals.stepsDescription(refused))
        assertEquals("Placed Fri, 18:12. Fills Mon at market open. In portfolio: not yet.", SheetVisuals.stepsDescription(pending))
    }

    @Test
    fun orderToneFollowsItsState() {
        assertEquals(TrackTone.WARNING, SheetVisuals.orderTone(order()))
        assertEquals(TrackTone.POSITIVE, SheetVisuals.orderTone(order(PracticeOrderDto.FILLED, fillPrice = "190.25")))
        assertEquals(TrackTone.NEGATIVE, SheetVisuals.orderTone(order(PracticeOrderDto.REJECTED)))
        assertEquals(TrackTone.NEUTRAL, SheetVisuals.orderTone(order(PracticeOrderDto.CANCELLED)))
    }

    @Test
    fun orderNotesSayNothingReachedABroker() {
        assertEquals(listOf("Practice money only. Nothing reached your broker."), SheetVisuals.orderNotes(order()))
        assertEquals(
            listOf("Bought 1 CASTROLIND at ₹190.25 · cost ₹0.43", "Practice money only. Nothing reached your broker."),
            SheetVisuals.orderNotes(order(PracticeOrderDto.FILLED, fillPrice = "190.25"))
        )
    }
}
