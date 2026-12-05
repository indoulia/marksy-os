package com.marksy.os.market

import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class IpoLifecycleTest {
    private val now = ZonedDateTime.of(2026, 10, 1, 10, 42, 0, 0, IpoLifecycle.IST)
    private fun v(x: Any?) = IpoValueDto(if (x == null) "MISSING" else "AVAILABLE", x, null)
    private fun ipo(
        id: String, stage: String, opens: String? = null, closes: String? = null, lists: String? = null, sme: Boolean = false,
        band: Pair<Int, Int>? = 412 to 434, lot: Int? = 34, odds: Double? = null
    ) = IpoListItemDto(
        id = id, companyName = "Co $id", issueName = null, isSme = sme, sector = "Healthcare", stage = stage,
        opensOn = v(opens), closesOn = v(closes), listsOn = v(lists),
        terms = IpoTermsDto(priceBand = band?.let { v(JSONObject().put("lower", it.first).put("upper", it.second)) }, lotSize = v(lot), issueSizeCrore = null),
        retailAllocation = odds?.let { IpoAllocationDto(it, null) }
    )

    @Test fun anchorLockInsOnlyForMainboardWithAnchorAndKnownDates() {
        val open = LocalDate.of(2026, 10, 5); val allot = LocalDate.of(2026, 10, 9)
        assertEquals(LocalDate.of(2026, 11, 8) to LocalDate.of(2027, 1, 7), IpoLifecycle.anchorLockIns(false, 500.0, open, allot))
        assertNull(IpoLifecycle.anchorLockIns(true, 500.0, open, allot))
        assertNull(IpoLifecycle.anchorLockIns(false, null, open, allot))
        assertNull(IpoLifecycle.anchorLockIns(false, 0.0, open, allot))
        assertNull(IpoLifecycle.anchorLockIns(false, 500.0, open, null))
        assertNull(IpoLifecycle.anchorLockIns(false, 500.0, LocalDate.of(2022, 6, 30), allot))
    }

    private val book = listOf(
        ipo("today", "CLOSING_SOON", closes = "2026-10-01"), ipo("later", "OPEN", closes = "2026-10-05"),
        ipo("allot", "CLOSED", lists = "2026-10-07", odds = 0.25), ipo("up2", "UPCOMING", opens = "2026-10-09"),
        ipo("up1", "UPCOMING", opens = "2026-10-06", band = null, lot = null, sme = true), ipo("listed", "RECENTLY_LISTED", lists = "2026-09-28"),
        ipo("gone", "HANDED_OVER")
    )

    @Test fun lanesFollowStageAndCloseDate() {
        val lanes = IpoLifecycle.lanes(book, IpoLifecycle.StageFilter.ALL, IpoLifecycle.Board.ALL, "", emptySet(), now)
        assertEquals(
            listOf("TODAY" to listOf("today"), "OPEN" to listOf("later"), "ALLOTMENT" to listOf("allot"), "UPCOMING" to listOf("up1", "up2"), "LISTED" to listOf("listed")),
            lanes.map { (l, xs) -> l.name to xs.map { it.id } }
        )
        // A stage the server has not moved yet still stops taking bids at the 5 pm cutoff.
        assertEquals(IpoLifecycle.Lane.ALLOTMENT, IpoLifecycle.laneOf(book[0], now.withHour(17).withMinute(5)))
        assertEquals(IpoLifecycle.Lane.ALLOTMENT, IpoLifecycle.laneOf(book[1], now.plusDays(5)))
    }

    @Test fun filtersCombineBoardSearchAndWatching() {
        fun ids(stage: IpoLifecycle.StageFilter, board: IpoLifecycle.Board = IpoLifecycle.Board.ALL, q: String = "", w: Set<String> = emptySet()) =
            IpoLifecycle.lanes(book, stage, board, q, w, now).flatMap { it.second }.map { it.id }
        assertEquals(listOf("today", "later"), ids(IpoLifecycle.StageFilter.OPEN))
        assertEquals(listOf("up1"), ids(IpoLifecycle.StageFilter.ALL, IpoLifecycle.Board.SME))
        assertEquals(listOf("allot"), ids(IpoLifecycle.StageFilter.WATCHING, w = setOf("allot", "gone")))
        assertEquals(listOf("up2"), ids(IpoLifecycle.StageFilter.ALL, q = "co up2"))
    }

    @Test fun homeNoteCountsOpenAndClosingTodayOrNamesTheFilter() {
        assertEquals("IPOs · 2 open · 1 closing today", IpoLifecycle.homeNote(book, IpoLifecycle.StageFilter.ALL, IpoLifecycle.Board.ALL, "", now))
        assertEquals("IPOs · SME · Opens soon", IpoLifecycle.homeNote(book, IpoLifecycle.StageFilter.UPCOMING, IpoLifecycle.Board.SME, "", now))
        assertEquals("IPOs · 2 opening soon", IpoLifecycle.homeNote(book.filter { it.stage == "UPCOMING" }, IpoLifecycle.StageFilter.ALL, IpoLifecycle.Board.ALL, "", now))
        // Open is the home view, so it summarises rather than naming itself.
        assertEquals("IPOs · 2 open · 1 closing today", IpoLifecycle.homeNote(book, IpoLifecycle.StageFilter.OPEN, IpoLifecycle.Board.ALL, "", now))
    }

    @Test fun listedCountsComeFromTheServerUntilEveryPageIsIn() {
        fun n(f: IpoLifecycle.StageFilter, board: IpoLifecycle.Board = IpoLifecycle.Board.ALL, done: Boolean = false) =
            IpoLifecycle.stageCount(book, f, board, emptySet(), now, listedTotal = 413, listedDone = done)
        assertEquals(413, n(IpoLifecycle.StageFilter.LISTED))
        assertEquals(5 + 413, n(IpoLifecycle.StageFilter.ALL))
        assertEquals(2, n(IpoLifecycle.StageFilter.OPEN))
        assertNull("the server count is board-blind", n(IpoLifecycle.StageFilter.LISTED, IpoLifecycle.Board.SME))
        assertEquals(1, n(IpoLifecycle.StageFilter.LISTED, done = true))
    }

    @Test fun cardFactsFollowTheStage() {
        val sub = IpoSubscriptionDto("AVAILABLE", null, emptyMap(), mapOf("OVERALL" to IpoSubscriptionReading(2.31, null)))
        val today = IpoLifecycle.cardFacts(book[0].copy(subscription = sub), now)
        assertEquals("2.31x", today.stat)
        assertEquals("Bid and approve the UPI mandate by 5 pm · min ₹14,756", today.line)
        assertEquals("Closes today · 6 h 18 m left", today.chip)
        assertEquals("Price band not out yet · bids 6 Oct", IpoLifecycle.cardFacts(book[4], now).line)
        assertEquals("Retail about 1 in 4 · lists Wed, 7 Oct", IpoLifecycle.cardFacts(book[2], now).line)
        assertEquals("closes 5 pm", IpoLifecycle.stageWord(book[0], now))
    }

    @Test fun gmpSummaryShowsEverySourceAsARange() {
        val one = IpoGmpDto("AVAILABLE", listOf(IpoGmpReading("ipoji.com", 48.0, null, "2026-10-01T04:45:00Z")))
        assertEquals("GMP +₹48 (+11%) · unofficial · 10:15", IpoLifecycle.gmpSummary(one, 434.0, now)!!.text)
        val many = IpoGmpDto("AVAILABLE", listOf(
            IpoGmpReading("a", 48.0, 11.1, "2026-10-01T04:45:00Z"), IpoGmpReading("b", 39.0, 9.0, "2026-09-30T12:00:00Z"), IpoGmpReading("c", -5.0, -1.2, null)
        ))
        val s = IpoLifecycle.gmpSummary(many, 434.0, now)!!
        assertEquals("GMP −1% to +11% · 3 sources · unofficial · 10:15", s.text)
        assertEquals(-5.0, s.lowestPremium, 1e-9)
        val agree = IpoGmpDto("AVAILABLE", listOf(IpoGmpReading("a", 48.0, 11.1, null), IpoGmpReading("b", 39.0, 9.0, null)))
        assertEquals("GMP +9–11% · 2 sources · unofficial", IpoLifecycle.gmpSummary(agree, 434.0, now)!!.text)
        assertNull(IpoLifecycle.gmpSummary(IpoGmpDto("EMPTY", emptyList()), 434.0, now))
    }

    @Test fun subscriptionDaysKeepEachCategorysLastReadingPerIstDay() {
        val sub = IpoSubscriptionDto("AVAILABLE", null, mapOf(
            "RETAIL" to listOf(IpoSubscriptionReading(0.5, "2026-09-29T06:00:00Z"), IpoSubscriptionReading(1.18, "2026-09-29T11:30:00Z"), IpoSubscriptionReading(2.41, "2026-09-30T11:30:00Z")),
            "QIB" to listOf(IpoSubscriptionReading(0.93, "2026-09-30T11:30:00Z"))
        ), emptyMap())
        val days = IpoLifecycle.subscriptionDays(sub)
        assertEquals(listOf(LocalDate.of(2026, 9, 29), LocalDate.of(2026, 9, 30)), days.map { it.date })
        assertEquals(mapOf("RETAIL" to 1.18), days[0].values)
        assertEquals(mapOf("RETAIL" to 2.41, "QIB" to 0.93), days[1].values)
    }

    // Phone 2026-12-05: a Saturday snapshot read "Day 1 · Sat 5" while the header said "day 2 of 3".
    @Test fun subscriptionDaysAreNumberedByBiddingDay() {
        val sub = IpoSubscriptionDto("AVAILABLE", null, mapOf(
            "OVERALL" to listOf(
                IpoSubscriptionReading(0.1, "2026-12-02T12:00:00Z"), IpoSubscriptionReading(0.4, "2026-12-03T11:30:00Z"),
                IpoSubscriptionReading(1.2, "2026-12-05T04:00:00Z"), IpoSubscriptionReading(3.5, "2026-12-08T05:00:00Z")
            )
        ), emptyMap())
        val days = IpoLifecycle.subscriptionDays(sub, open = LocalDate.of(2026, 12, 3), close = LocalDate.of(2026, 12, 7), holidays = emptyMap())
        // Before the open: no day; Saturday's reading is Friday's close; one after the close is the last day's.
        assertEquals(listOf(1 to LocalDate.of(2026, 12, 3), 2 to LocalDate.of(2026, 12, 4), 3 to LocalDate.of(2026, 12, 7)), days.map { it.day to it.date })
        assertEquals(mapOf("OVERALL" to 3.5), days[2].values)
        // A market holiday inside the window is no bidding day either.
        val holiday = IpoLifecycle.subscriptionDays(sub, open = LocalDate.of(2026, 12, 3), close = LocalDate.of(2026, 12, 7), holidays = mapOf(LocalDate.of(2026, 12, 4) to "Holiday"))
        assertEquals(listOf(1 to LocalDate.of(2026, 12, 3), 2 to LocalDate.of(2026, 12, 7)), holiday.map { it.day to it.date })
    }

    @Test fun lotCategoriesFollowRupeeLimits() {
        val main = IpoLifecycle.lotCategories(14_756.0, isSme = false)
        assertEquals(listOf(1 to 13, 14 to 67), main.take(2).map { it.minLots to it.maxLots })
        assertEquals(68, main[2].minLots)
        assertEquals(listOf(2 to 2, 3 to 50), IpoLifecycle.lotCategories(120_000.0, isSme = true).map { it.minLots to it.maxLots })
    }

    @Test fun calculatorWarnsThatMoreLotsDoNotRaiseOddsPastOneTimes() {
        val cats = IpoLifecycle.lotCategories(14_756.0, isSme = false)
        val q = IpoLifecycle.lotQuote(cats, cats[0], lots = 5, lotSize = 34, upper = 434.0, poolTimes = 3.92, lowestGmp = 40.0, poolName = "Retail")
        assertEquals(73_780.0, q.amount, 1e-6)
        assertEquals("About 1 in 4", q.chance)
        assertEquals(1, q.gainLots)
        assertEquals(1_360.0, q.gain!!, 1e-6)
        assertEquals("Retail is 3.92x subscribed, so allotment is a lottery for 1 lot. Bidding 5 lots blocks ₹73,780 for the same chance as 1 lot (₹14,756).", q.callout)
        assertNull(IpoLifecycle.lotQuote(cats, cats[0], 5, 34, 434.0, 0.8, null, "Retail").callout)
        assertEquals("SHNI", IpoLifecycle.lotQuote(cats, cats[0], 13, 34, 434.0, null, null, "Retail").next?.key)
    }

    @Test fun reminderEventsSkipTimesAlreadyPast() {
        val dates = mapOf("open" to LocalDate.of(2026, 9, 29), "close" to LocalDate.of(2026, 10, 1), "allot" to LocalDate.of(2026, 10, 5))
        assertEquals(listOf("close", "allot"), IpoLifecycle.reminderEvents(dates, now).map { it.key })
        assertEquals(listOf("allot"), IpoLifecycle.reminderEvents(dates, now.withHour(15).withMinute(1)).map { it.key })
        assertEquals("ipo|kaveri|close", IpoLifecycle.reminderKey("kaveri", "close"))
    }

    @Test fun disputedTermsSayHowSureTheyAre() {
        val terms = book[3].terms!!
        val disputed = book[3].copy(terms = terms.copy(priceBand = IpoValueDto("CONFLICTING", JSONObject().put("lower", 412).put("upper", 434), null)))
        assertEquals("₹412–434 · min ₹14,756 (sources disagree)", IpoLifecycle.cardFacts(disputed, now).line)
        assertEquals("sources disagree", IpoLifecycle.termsNote(disputed))
        assertNull(IpoLifecycle.termsNote(book[3]))
    }

    @Test fun oddsJustPastOneTimesAreStillALottery() {
        val sub = IpoSubscriptionDto("AVAILABLE", null, emptyMap(), mapOf("RETAIL" to IpoSubscriptionReading(1.3, null)))
        assertEquals("About 1 in 2 (est.)", IpoLifecycle.retailOdds(book[2].copy(retailAllocation = null, subscription = sub)))
        val cats = IpoLifecycle.lotCategories(14_756.0, isSme = false)
        assertEquals("About 1 in 2", IpoLifecycle.lotQuote(cats, cats[0], 1, 34, 434.0, 1.3, null, "Retail").chance)
        val nearZero = IpoGmpDto("AVAILABLE", listOf(IpoGmpReading("a", -1.0, -0.3, null), IpoGmpReading("b", 48.0, 11.0, null)))
        assertEquals("GMP 0–11% · 2 sources · unofficial", IpoLifecycle.gmpSummary(nearZero, 434.0, now)!!.text)
    }

    @Test fun aFailedStageKeepsItsLastRowsAndMarksTheListStale() {
        val boom = MarketDataState.Error("boom")
        val partial = IpoLifecycle.mergeStages(listOf("CLOSING_SOON" to boom, "UPCOMING" to MarketDataState.Loaded(listOf(book[3], book[4]))), previous = listOf(book[0], book[3]))
        assertTrue(partial is MarketDataState.Stale<*>)
        assertEquals(setOf("today", "up2", "up1"), (partial as MarketDataState.Stale<List<IpoListItemDto>>).value.map { it.id }.toSet())
        assertEquals(listOf("today"), (IpoLifecycle.mergeStages(listOf("CLOSING_SOON" to boom), listOf(book[0])) as MarketDataState.Stale<List<IpoListItemDto>>).value.map { it.id })
        assertEquals(boom, IpoLifecycle.mergeStages(listOf("CLOSING_SOON" to boom), emptyList()))
        assertEquals(MarketDataState.Loaded(listOf(book[3])), IpoLifecycle.mergeStages(listOf("UPCOMING" to MarketDataState.Loaded(listOf(book[3]))), emptyList()))
    }

    private fun detail(ipo: IpoListItemDto, allot: String? = null, outcome: IpoOutcomeDto? = null) = IpoDetailDto(
        summary = ipo, riskEngineRan = false, riskRun = null,
        keyDates = listOfNotNull(allot?.let { IpoKeyDate("Allotment", v(it)) }), outcome = outcome
    )

    @Test fun allotmentCardsNameTheResultsDayOnceTheDetailIsIn() {
        assertEquals("Allotment Mon, 5 Oct · retail about 1 in 4 · lists Wed, 7 Oct", IpoLifecycle.cardFacts(book[2], now, detail(book[2], "2026-10-05")).line)
        assertEquals("Results tonight · retail about 1 in 4 · lists Wed, 7 Oct", IpoLifecycle.cardFacts(book[2], now, detail(book[2], "2026-10-01")).line)
        assertEquals("Allotment out, check by PAN · lists Wed, 7 Oct", IpoLifecycle.cardFacts(book[2], now.withHour(18).withMinute(5), detail(book[2], "2026-10-01")).line)
    }

    @Test fun listedCardsShowTheListingGainAndTheFoldNamesBestAndWorst() {
        val up = detail(book[5], outcome = IpoOutcomeDto(570.0, 637.0, 11.75, 9.5))
        val facts = IpoLifecycle.cardFacts(book[5], now, up)
        assertEquals("+11.8%" to "on listing", facts.stat to facts.statLabel)
        assertEquals(true, facts.statUp)
        assertEquals("Listed Mon, 28 Sep at ₹637", facts.line)
        val other = book[5].copy(id = "l2", companyName = "Co l2")
        val down = detail(other, outcome = IpoOutcomeDto(100.0, 97.0, -3.0, null))
        assertEquals("Best Co listed +11.8% · worst Co l2 −3.0%", IpoLifecycle.listedSummary(listOf(book[5], other), mapOf("listed" to up, "l2" to down)))
        assertEquals("Best Co listed +11.8%", IpoLifecycle.listedSummary(listOf(book[5]), mapOf("listed" to up)))
        assertNull(IpoLifecycle.listedSummary(listOf(book[5]), emptyMap()))
    }

    @Test fun homeNoteMentionsAllotmentsTonightWhenNothingClosesToday() {
        val items = listOf(book[1], book[2])
        assertEquals("IPOs · 1 open · 1 allotment tonight", IpoLifecycle.homeNote(items, IpoLifecycle.StageFilter.ALL, IpoLifecycle.Board.ALL, "", now, mapOf("allot" to detail(book[2], "2026-10-01"))))
    }

    @Test fun holidayNoteNamesMarketHolidaysInsideTheIssueWindow() {
        val holidays = mapOf(LocalDate.of(2026, 10, 2) to "Gandhi Jayanti")
        assertEquals("Fri, 2 Oct is a market holiday (Gandhi Jayanti), so these dates skip it.", IpoLifecycle.holidayNote(holidays, LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 7)))
        assertNull(IpoLifecycle.holidayNote(holidays, LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 9)))
    }

    @Test fun detailsAreRefetchedUntilTheyCarryWhatTheCardNeeds() {
        assertEquals(true, IpoLifecycle.needsDetail(book[2], null, now))
        assertEquals(true, IpoLifecycle.needsDetail(book[2], detail(book[2]), now))
        assertEquals(false, IpoLifecycle.needsDetail(book[2], detail(book[2], "2026-10-05"), now))
        assertEquals(true, IpoLifecycle.needsDetail(book[5], detail(book[5]), now))
        assertEquals(false, IpoLifecycle.needsDetail(book[5], detail(book[5], outcome = IpoOutcomeDto(570.0, 637.0, 11.75, null)), now))
        assertEquals(false, IpoLifecycle.needsDetail(book[1], null, now))
    }

    @Test fun holidaysOnAWeekendAreNotSkippedDates() {
        assertNull(IpoLifecycle.holidayNote(mapOf(LocalDate.of(2026, 10, 3) to "Saturday holiday"), LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 7)))
    }

    @Test fun detailNoteReadsAllotmentAndListingFromTheDetail() {
        assertEquals("Co allot · allotment · lists 7 Oct", IpoLifecycle.detailNote(book[2], now))
        assertEquals("Co allot · allotment tonight", IpoLifecycle.detailNote(book[2], now, detail(book[2], "2026-10-01")))
        assertEquals("Co allot · allotment out", IpoLifecycle.detailNote(book[2], now.withHour(18).withMinute(5), detail(book[2], "2026-10-01")))
        assertEquals("Co allot · allotment 5 Oct", IpoLifecycle.detailNote(book[2], now, detail(book[2], "2026-10-05")))
        assertEquals("Co listed · listed 28 Sep", IpoLifecycle.detailNote(book[5], now))
        assertEquals("Co listed · listed +11.8%", IpoLifecycle.detailNote(book[5], now, detail(book[5], outcome = IpoOutcomeDto(570.0, 637.0, 11.75, 9.5))))
    }

    @Test fun businessDaysSkipWeekendsAndHolidays() {
        val holidays = mapOf(LocalDate.of(2026, 10, 2) to "Gandhi Jayanti")
        // Thu 1 Oct to Tue 6 Oct: Thu, (Fri holiday), (Sat, Sun), Mon, Tue
        assertEquals(3, IpoLifecycle.businessDays(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 6), holidays))
        assertEquals(4, IpoLifecycle.businessDays(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 6), emptyMap()))
        assertEquals("day 2 of 3", IpoLifecycle.openDayText(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 6), LocalDate.of(2026, 10, 5), holidays))
        assertNull(IpoLifecycle.openDayText(LocalDate.of(2026, 10, 1), null, LocalDate.of(2026, 10, 5), holidays))
        assertNull(IpoLifecycle.openDayText(LocalDate.of(2026, 10, 6), LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 5), holidays))
    }

    @Test fun marketTabCountsOpenAndUpcomingOnly() {
        assertEquals(5, IpoLifecycle.actionableCount(mapOf("OPEN" to 2, "CLOSING_SOON" to 1, "UPCOMING" to 2, "CLOSED" to 4, "ALLOTMENT" to 1, "RECENTLY_LISTED" to 300)))
        assertEquals(0, IpoLifecycle.actionableCount(mapOf("RECENTLY_LISTED" to 3)))
        assertNull(IpoLifecycle.actionableCount(null))
    }
}
