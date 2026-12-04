package com.marksy.os.ui

import com.marksy.os.market.EntityScorecardDto
import com.marksy.os.market.EntityScorecardListDto
import com.marksy.os.market.HorizonHitDto
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.ScorecardBodyDto
import com.marksy.os.market.ScorecardCountsDto
import com.marksy.os.market.ScorecardEntity
import com.marksy.os.market.ScorecardFilterEchoDto
import com.marksy.os.market.ScorecardPerformanceDto
import com.marksy.os.market.ScorecardTrustDto
import com.marksy.os.market.ScorecardPeriod
import com.marksy.os.market.ScorecardQuery
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrustModelTest {
    private fun body(
        score: Int? = null, successful: Int = 0, completed: Int = 0, open: Int = 0, hit: Double? = null, ret: Double? = null,
        wilson: Double? = null, quality: Double? = null, minimum: Int = 10, realization: Double? = null
    ) = ScorecardBodyDto(
        ScorecardCountsDto(completed + open, open, successful, completed - successful, 0, completed, 0, 0, 0, 0),
        ScorecardPerformanceDto(null, null, hit, ret, null, null, null, realization, null),
        ScorecardTrustDto(score, completed, minimum, wilson, quality, 0)
    )

    private fun card(name: String, b: ScorecardBodyDto, entity: String = "channel", engine: Boolean? = null, type: String? = null) =
        EntityScorecardDto(entity, name.hashCode(), name, null, null, b, channelType = type, engine = engine)

    private fun list(vararg items: EntityScorecardDto) =
        MarketDataState.Loaded(EntityScorecardListDto("1", "x", ScorecardFilterEchoDto("LIFETIME", null, null, "first_seen", null, null, null, null, null, ""), items.toList()))

    @Test
    fun wilsonUpperBoundMatchesMarksyApi() {
        // Reference values from marksy-api `wilson_upper_bound` (z = 1.96).
        assertEquals(0.4191166720846763, TrustModel.wilsonUpper(74, 210)!!, 1e-12)
        assertEquals(0.16217343370877002, TrustModel.wilsonUpper(3, 50)!!, 1e-12)
        assertEquals(0.2425007574992425, TrustModel.wilsonUpper(0, 12)!!, 1e-12)
        assertEquals(1.0, TrustModel.wilsonUpper(10, 10)!!, 0.0)
        assertNull(TrustModel.wilsonUpper(0, 0))
    }

    @Test
    fun theLikelyRangeComesFromTheServerFloorAndTheAppCeiling() {
        val b = body(score = 22, successful = 74, completed = 210, hit = 35.24, wilson = 0.290949, quality = 0.56)
        assertEquals(29 to 42, TrustModel.likely(b))
        assertNull(TrustModel.likely(body(completed = 4, successful = 1, hit = 35.0)))
    }

    // V1: every score explains itself, with this source's own numbers and what the score leaves out.
    @Test
    fun theWhySheetShowsTheSumWithThisSourcesNumbersAndWhatIsLeftOut() {
        val b = ScorecardBodyDto(
            ScorecardCountsDto(230, 12, 74, 120, 16, 210, 0, 5, 3, 0),
            ScorecardPerformanceDto(null, null, 35.24, null, null, null, null, null, null),
            ScorecardTrustDto(23, 210, 10, 0.290949, 0.5612, 5)
        )
        val why = TrustModel.why(b).toMap()
        assertEquals(listOf("WHAT IT MEASURES", "THE SUM", "WHAT IT RESTS ON", "WHAT IT DOES NOT TELL YOU"), TrustModel.why(b).map { it.first })
        assertEquals(
            "74 of 210 closed tips hit their target: 35%. From that many tips the true rate is likely 29–42%, and the score uses the low end, 29%.\n" +
                "Gains are 56% of all gains and losses added up, which gives a return factor of 0.78 (0.5 + half of 0.56).\n29% × 0.78 = 23 out of 100.",
            why["THE SUM"]
        )
        assertEquals("210 closed tips: 74 hit target, 120 hit stop, 16 ran out of time. Left out: 5 voided, 3 could not be scored, 12 still open.", why["WHAT IT RESTS ON"])
        org.junit.Assert.assertTrue(TrustModel.why(b, engine = true).first().second.startsWith("How often Marksy's own picks reached the target"))
        val unscored = TrustModel.why(ScorecardBodyDto(ScorecardCountsDto(6, 2, 1, 3, 0, 4, 0, 0, 0, 0), b.performance, ScorecardTrustDto(null, 4, 10, null, null, 0))).toMap()
        assertEquals("No score yet. A score needs 10 closed tips and this source has 4.", unscored["THE SUM"])
        assertEquals("4 closed tips: 1 hit target, 3 hit stop. Left out: 2 still open.", unscored["WHAT IT RESTS ON"])
    }

    // Phone 2026-12-04: "34 closed tips: 9 hit target, 25 hit stop, 34 exited early." Exited is a share of the closed tips, not another kind.
    @Test
    fun tipsTheSourceClosedEarlyAreAShareOfTheClosedTipsNotAnotherKind() {
        val b = ScorecardBodyDto(
            ScorecardCountsDto(34, 0, 9, 25, 0, 34, 34, 0, 0, 0),
            ScorecardPerformanceDto(null, null, 26.47, null, null, null, null, null, null),
            ScorecardTrustDto(10, 34, 10, 0.145, 0.4, 0)
        )
        val why = TrustModel.why(b).toMap()
        assertEquals("34 closed tips: 9 hits, 25 misses. All 34 were closed early by the source: a gain counts as a hit, a loss as a miss.", why["WHAT IT RESTS ON"])
        org.junit.Assert.assertTrue(why.getValue("THE SUM").startsWith("9 of 34 closed tips were hits: 26%."))
        val some = ScorecardBodyDto(ScorecardCountsDto(40, 0, 1, 31, 8, 40, 1, 0, 0, 0), b.performance, b.trust)
        assertEquals("40 closed tips: 1 hit, 31 misses, 8 ran out of time. 1 of them was closed early by the source: a gain counts as a hit, a loss as a miss.", TrustModel.why(some).toMap()["WHAT IT RESTS ON"])
    }

    @Test
    fun theScoreLineNamesTheFloorAndTheReturnFactorTheScoreMultiplies() {
        val t = ScorecardTrustDto(22, 210, 10, 0.290949, 0.5612, 0)
        assertEquals(0.7806, TrustModel.returnFactor(0.5612), 1e-9)
        assertEquals("29% hit floor × 0.78 return factor", TrustModel.factors(t))
        assertEquals(
            "Score = 29% hit-rate floor × 0.78 return factor. The floor is the low end of the likely hit rate, so few tips can’t score high.",
            TrustModel.scoreWhy(t)
        )
        assertEquals(
            "Score = 29% hit-rate floor × 0.78 return factor. The floor is the low end of the likely hit rate, from Marksy's own tips only; external sources never count here.",
            TrustModel.scoreWhy(t, engine = true)
        )
        assertNull(TrustModel.factors(t.copy(trustScore = null)))
        assertEquals("A score needs 20 closed tips; 4 so far.", TrustModel.scoreWhy(ScorecardTrustDto(null, 4, 20, null, null, 0)))
    }

    // Phone 2026-12-04: "Delivered −10% of promised" was jargon. The server's figure is the closed tips' returns added up over what their targets promised.
    @Test
    fun deliveredReadsAsRupeesForEveryHundredPromised() {
        assertEquals(Promised(62, gain = true, "For every ₹100 the targets promised, tips made ₹62."), TrustModel.promised(body(realization = 61.8)))
        assertEquals(Promised(12, gain = false, "For every ₹100 the targets promised, tips lost ₹12."), TrustModel.promised(body(realization = -12.0)))
        assertEquals(Promised(0, gain = true, "For every ₹100 the targets promised, tips made ₹0."), TrustModel.promised(body(realization = -0.2)))
        assertNull(TrustModel.promised(body()))
    }

    @Test
    fun sortsPutTheHighestFirstAndUnknownsLast() {
        val a = card("A", body(score = 30, completed = 40, hit = 40.0, ret = 0.002))
        val b = card("B", body(score = 50, completed = 12, hit = 55.0, ret = null))
        val c = card("C", body(score = 10, completed = 90, hit = null, ret = 0.01))
        val all = listOf(a, b, c)
        assertEquals(listOf("B", "A", "C"), TrustModel.sorted(all, TrustSort.TRUST).map { it.name })
        assertEquals(listOf("B", "A", "C"), TrustModel.sorted(all, TrustSort.HIT_RATE).map { it.name })
        assertEquals(listOf("C", "A", "B"), TrustModel.sorted(all, TrustSort.TIPS).map { it.name })
        assertEquals(listOf("C", "A", "B"), TrustModel.sorted(all, TrustSort.RETURN).map { it.name })
    }

    @Test
    fun unscoredSourcesFoldApartClosestToAScoreFirstWithTheServerMinimum() {
        val scored = card("Scored", body(score = 5, completed = 30))
        val near = card("Near", body(completed = 5, open = 9, minimum = 20))
        val fresh = card("Fresh", body(completed = 0, open = 6, minimum = 20))
        val split = TrustModel.split(listOf(fresh, scored, near))
        assertEquals(listOf("Scored"), split.scored.map { it.name })
        assertEquals(listOf("Near", "Fresh"), split.unscored.map { it.name })
        assertEquals(0.25f to "5 of 20 closed · 9 open", TrustModel.progress(near.body))
        assertEquals(0f to "3 closed · 1 open", TrustModel.progress(body(completed = 3, open = 1, minimum = 0)))
        assertEquals("30 closed", TrustModel.closedLine(scored.body))
        assertEquals("210 closed · 35% hit", TrustModel.closedLine(body(completed = 210, successful = 74, hit = 35.24)))
    }

    @Test
    fun theBestHorizonIsTheHighestHitRateAmongHorizonsWithEnoughClosedTips() {
        val buckets = listOf(
            HorizonHitDto("INTRADAY", 100.0, 2), HorizonHitDto("UP_TO_1_WEEK", 37.0, 74),
            HorizonHitDto("UP_TO_1_MONTH", 42.4, 48), HorizonHitDto("LONGER_THAN_1_MONTH", null, 0)
        )
        assertEquals("Up to 1 month · 42%", TrustModel.bestHorizon(buckets, minimum = 10))
        assertNull(TrustModel.bestHorizon(buckets, minimum = 80))
        assertNull(TrustModel.bestHorizon(emptyList(), minimum = 10))
    }

    @Test
    fun countsShowOnlyOnceTheirListHasLoadedAndFinfluencersLeaveEnginesToTheirTab() {
        val engine = card("Prediction engine", body(score = 6), entity = "caller", engine = true)
        val person = card("Rahul", body(score = 23), entity = "caller", engine = false)
        val channels = list(card("Swing", body()), card("Pharma", body()))
        val callers = list(engine, person)

        assertNull(TrustModel.count(ScorecardEntity.CHANNEL, MarketDataState.Loading, callers))
        assertNull(TrustModel.count(ScorecardEntity.CALLER, channels, MarketDataState.Loading))
        assertNull(TrustModel.count(ScorecardEntity.ENGINE, channels, MarketDataState.Error("down")))
        assertEquals(2, TrustModel.count(ScorecardEntity.CHANNEL, channels, MarketDataState.Loading))
        assertEquals(1, TrustModel.count(ScorecardEntity.CALLER, channels, callers))
        assertEquals(1, TrustModel.count(ScorecardEntity.ENGINE, channels, callers))
        assertEquals(0, TrustModel.count(ScorecardEntity.CALLER, channels, MarketDataState.Empty))
        assertEquals(listOf("Rahul"), TrustModel.members(ScorecardEntity.CALLER, callers.value.items).map { it.name })
        assertEquals(listOf("Prediction engine"), TrustModel.members(ScorecardEntity.ENGINE, callers.value.items).map { it.name })
    }

    // The four periods fit one row; a custom range is a pill only while chosen (set from the filter), and the title names the page.
    @Test
    fun periodPillsFitOneRowAndTheTitleNamesTrust() {
        val q = ScorecardQuery()
        assertEquals(listOf("Lifetime", "30 days", "7 days", "This month"), TrustModel.periodPills(q).map { it.second })
        val custom = q.copy(period = ScorecardPeriod.CUSTOM, startDate = LocalDate.of(2026, 10, 1), endDate = LocalDate.of(2026, 10, 16))
        assertEquals(ScorecardPeriod.CUSTOM to "1 Oct – 16 Oct", TrustModel.periodPills(custom).last())
        assertEquals("Trust · Lifetime", trustTitleNote(q))
    }

    // The header names the filter the server applied (its echo wins over the request) and when it counted.
    @Test
    fun theHeaderSaysWhichWindowTheServerCountedAndWhen() {
        val echo = ScorecardFilterEchoDto("LAST_30_DAYS", "2026-10-18", "2026-11-17", "first_seen", null, null, null, null, null, "2026-11-17T10:00:00Z")
        assertEquals("Trust · Last 30 days", trustTitleNote(ScorecardQuery(), echo))
        assertEquals("Trust · Last 30 days · Up to 1 week", trustTitleNote(ScorecardQuery(), echo.copy(horizon = "UP_TO_1_WEEK")))
        assertEquals("Trust · 1 Oct – 16 Oct", trustTitleNote(ScorecardQuery(), echo.copy(period = "CUSTOM", startDate = "2026-10-01", endDate = "2026-10-16")))
        // The range already names the day it ends on, so the as-of keeps only its time (and fits a 360dp header).
        assertEquals("18 Oct – 17 Nov 2026 · as of 15:30", trustTitleSub(echo))
        assertEquals("18 Dec 2025 – 17 Jan 2026 · as of 17 Nov, 15:30", trustTitleSub(echo.copy(startDate = "2025-12-18", endDate = "2026-01-17")))

        val lifetime = echo.copy(period = "LIFETIME", startDate = null, endDate = null)
        assertEquals("Trust · Lifetime", trustTitleNote(ScorecardQuery(), lifetime))
        assertEquals("as of 17 Nov, 15:30", trustTitleSub(lifetime))
        assertNull(trustTitleSub(lifetime.copy(asOf = "")))
        assertNull(trustTitleSub(null))
    }

    @Test
    fun marksyComparesAgainstItsOwnChannel() {
        val marksy = card("Marksy", body(), type = "MARKSY")
        assertEquals(marksy, TrustModel.marksyChannel(listOf(card("Swing", body(), type = "TELEGRAM_CHANNEL"), marksy)))
        assertNull(TrustModel.marksyChannel(listOf(card("Swing", body()))))
        // Its compare card already shows Marksy, so the Channels list doesn't repeat it.
        assertEquals(listOf("Swing"), TrustModel.members(ScorecardEntity.CHANNEL, listOf(card("Swing", body(), type = "TELEGRAM_CHANNEL"), marksy)).map { it.name })
    }
}
