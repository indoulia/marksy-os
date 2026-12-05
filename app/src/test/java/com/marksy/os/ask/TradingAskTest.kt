package com.marksy.os.ask

import com.marksy.os.ask.TradingAsk.Bar
import com.marksy.os.ask.TradingAsk.Kind
import com.marksy.os.ask.TradingAsk.Metric
import com.marksy.os.market.ActivePredictionDto
import com.marksy.os.market.ActivePredictionPageDto
import com.marksy.os.market.AgainstIndexLeftOutDto
import com.marksy.os.market.ChannelRefDto
import com.marksy.os.market.EntityScorecardDto
import com.marksy.os.market.EntityScorecardListDto
import com.marksy.os.market.IndexHistoryDto
import com.marksy.os.market.IndexHistoryPointDto
import com.marksy.os.market.IndexQuoteDto
import com.marksy.os.market.InstrumentLifecycleDto
import com.marksy.os.market.LiveQuoteDto
import com.marksy.os.market.LiveQuotesResponseDto
import com.marksy.os.market.InstrumentMarketDto
import com.marksy.os.market.LedgerTipDto
import com.marksy.os.market.MarketApiClient
import com.marksy.os.market.MarketApiException
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.MarketMoverDto
import com.marksy.os.market.MarketSummaryDto
import com.marksy.os.market.MyTipDto
import com.marksy.os.market.MyTipPageDto
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeHoldingDto
import com.marksy.os.market.ProgressPointDto
import com.marksy.os.market.ScorecardBodyDto
import com.marksy.os.market.ScorecardCountsDto
import com.marksy.os.market.ScorecardFilterEchoDto
import com.marksy.os.market.ScorecardHeadlineDto
import com.marksy.os.market.ScorecardPerformanceDto
import com.marksy.os.market.ScorecardTrustDto
import com.marksy.os.market.SectorMoveDto
import com.marksy.os.market.SourceAgainstIndexDto
import com.marksy.os.market.StrategyDto
import com.marksy.os.market.StrategyResultsDto
import com.marksy.os.portfolio.Holding
import com.marksy.os.portfolio.HoldingType
import com.marksy.os.portfolio.HoldingsSnapshot
import com.marksy.os.ui.TrackTone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

class TradingAskTest {
    private val today = LocalDate.of(2026, 12, 4)

    private fun tip(symbol: String, status: String = "ACTIVE", entry: String? = "ENTERED", seen: String = "2026-12-04T04:00:00Z", ret: Double? = null, channel: String = "5paisa") = LedgerTipDto(
        tipId = "$symbol-$seen", symbol = symbol, direction = "BUY", entryLow = 100.0, entryHigh = 100.0, entryBasis = null, target = 110.0, stopLoss = 95.0,
        horizonSessions = 5, horizonBasis = null, firstSeenAt = seen, status = status, entryStatus = entry, outcome = if (status == "TARGET_HIT") "SUCCESS" else null,
        reason = null, enteredSession = null, closedSession = null, closedAt = null, exitPrice = null, promisedReturn = null,
        actualReturn = if (status == "ACTIVE") null else ret, predictionId = null, channel = ChannelRefDto(1, channel, "BROKER_APP"), caller = null,
        latestProgress = ret?.takeIf { status == "ACTIVE" }?.let { ProgressPointDto("2026-12-03", 2, "ENTERED", "ACTIVE", it, null, null, null, null, "DAILY", "FINAL") }
    )

    private fun mine(t: LedgerTipDto) = MyTipDto(t, ScorecardHeadlineDto(14, 3, 11, 6, 4, 1, 1, 54.5, 57.0, 0.012, 62), null, emptyList(), 0)

    private fun card(id: Int, name: String, trust: Int?) = EntityScorecardDto(
        "channel", id, name, id, name,
        ScorecardBodyDto(
            ScorecardCountsDto(total = 30, open = 3, successful = 12, failed = 9, expired = 6, completed = 27, exited = 0, invalidated = 0, unscorable = 0, dataUnresolved = 0),
            ScorecardPerformanceDto(44.4, 55.6, 44.0, 0.012, null, null, null, null, null),
            ScorecardTrustDto(trust, 27, 10, null, null, 0)
        )
    )

    private open class Fake : MarketApiClient {
        val calls = mutableListOf<String>()
        var active = listOf<MyTipDto>()
        var closed = listOf<MyTipDto>()
        var channels = listOf<EntityScorecardDto>()
        var against: SourceAgainstIndexDto? = null
        var summary: MarketSummaryDto? = null
        var setups = listOf<ActivePredictionDto>()
        var account: PracticeAccountDto? = null
        var holdings = listOf<PracticeHoldingDto>()
        var strategies = listOf<StrategyDto>()
        val instruments = mutableMapOf<String, InstrumentLifecycleDto>()
        var quotes: LiveQuotesResponseDto? = null
        val history = mutableMapOf<String, IndexHistoryDto>()

        override suspend fun myTips(status: String?, cursor: String?): MyTipPageDto { calls += "myTips"; return MyTipPageDto(if (status == "ACTIVE") active else closed, null) }
        override suspend fun scorecards(entity: String, filter: String): EntityScorecardListDto {
            calls += "scorecards"
            return EntityScorecardListDto("v", entity, ScorecardFilterEchoDto("LIFETIME", null, null, "FIRST_SEEN", null, null, null, null, null, "2026-12-04T00:00:00Z"),
                if (entity == "channel") channels else emptyList())
        }
        override suspend fun sourceAgainstIndex(entity: String, id: Int, filter: String): SourceAgainstIndexDto { calls += "against"; return against ?: throw MarketApiException("none", 404) }
        override suspend fun marketSummary(): MarketSummaryDto { calls += "market"; return summary ?: throw MarketApiException("down", 503) }
        override suspend fun activePredictions(cursor: String?): ActivePredictionPageDto { calls += "setups"; return ActivePredictionPageDto(setups, null) }
        override suspend fun practiceAccount(): PracticeAccountDto { calls += "practice"; return account ?: throw MarketApiException("none", 404) }
        override suspend fun practiceHoldings(): List<PracticeHoldingDto> { calls += "practice"; return holdings }
        override suspend fun strategies(): List<StrategyDto> { calls += "strategies"; return strategies }
        override suspend fun instrument(symbol: String, includeCalls: Boolean): InstrumentLifecycleDto { calls += "instrument"; return instruments[symbol] ?: throw MarketApiException("Not found", 404) }
        override suspend fun liveQuotes(symbols: List<String>?): LiveQuotesResponseDto { calls += "quotes"; return quotes ?: throw MarketApiException("none", 404) }
        override suspend fun liveFeedHealth() = throw NotImplementedError()
        override suspend fun indexHistory(name: String, range: String): IndexHistoryDto { calls += "history"; return history[name] ?: throw MarketApiException("Unknown index", 422) }
        override suspend fun sectors() = throw NotImplementedError()
        override suspend fun activePrediction(id: Int) = throw NotImplementedError()
        override suspend fun ipos(stage: String?, query: String?) = throw NotImplementedError()
        override suspend fun ipoAttention(limit: Int) = throw NotImplementedError()
        override suspend fun ipoStageCounts() = throw NotImplementedError()
        override suspend fun ipoDetail(id: String) = throw NotImplementedError()
        override suspend fun ipoHistory(id: String) = throw NotImplementedError()
    }

    private fun ask(q: String, fake: Fake, holdings: HoldingsSnapshot? = null, on: LocalDate = today) =
        runBlocking { TradingAsk.answer(q, TradingAsk.Data(MarketIntelligenceRepository(fake)) { holdings }, on) }

    // Daily bars are anchored at midnight IST of their session, which is 18:30Z the day before.
    private fun closes(name: String, vararg c: Pair<String, Double>) =
        IndexHistoryDto(name, "DAILY", c.map { (d, v) -> IndexHistoryPointDto("${LocalDate.parse(d).minusDays(1)}T18:30:00Z", v, v, v, 0) })

    private val niftyBars = closes(
        "NIFTY 50", "2026-11-20" to 25800.0, "2026-11-24" to 25900.0, "2026-11-27" to 26000.0, "2026-11-30" to 25900.0,
        "2026-12-02" to 26050.0, "2026-12-04" to 26104.0
    )

    private fun summary(asOf: String = "2026-12-03T18:30:00Z") = MarketSummaryDto(
        asOf, "CLOSED", null, null, null, null, listOf(IndexQuoteDto("NIFTY 50", 26104.0, 0.2, null), IndexQuoteDto("BANK NIFTY", 49500.0, -0.5, null)),
        emptyList(), emptyList(),
        listOf(MarketMoverDto("TRU", "TruCap", 5.49, 19.9, null, null), MarketMoverDto("BEL", "Bharat Electronics", 409.0, 4.2, null, null)),
        listOf(MarketMoverDto("ORCHASP", "Orchasp", 1.34, -9.8, null, null), MarketMoverDto("ITC", "ITC", 401.0, -3.1, null, null))
    )

    private fun quote(symbol: String, change: Double) = LiveQuoteDto(symbol, null, 100.0, null, change, "CLOSED", null, null, null)

    // Owner 2026-12-05: a failed read printed "Marksy Market API returned HTTP 422: Unknown index" as the answer.
    @Test
    fun aFailedReadIsAStatusWithRetryNotTheServerError() {
        val a = ask("How did the Nifty 50 do this week?", Fake())
        assertEquals(TradingAsk.Status.PROBLEM, a.status)
        assertTrue(a.retry)
        assertFalse(listOf("422", "HTTP", "Unknown", "API").any { it in a.text })
    }

    @Test
    fun emptyAndOffTopicAnswersCarryAStatusAndQuestionsToTap() {
        assertEquals(TradingAsk.Status.EMPTY, ask("Which tips came in today?", Fake()).status)
        val unknown = ask("hello", Fake())
        assertEquals(TradingAsk.Status.GUIDE, unknown.status)
        assertTrue(unknown.followUps.isNotEmpty())
        val advice = ask("what should i buy", Fake())
        assertEquals(TradingAsk.Status.ADVICE, advice.status)
        assertTrue(advice.followUps.isNotEmpty())
    }

    // Phone 2026-12-05: the pills showed ₹74,808 free of ₹1,00,000 with nothing for the ₹25,000 set aside for strategies.
    @Test
    fun practicePillsShowTheMoneyInStrategiesAndWaitingOrders() {
        val fake = Fake().apply {
            account = PracticeAccountDto(BigDecimal("100000"), BigDecimal("100000"), BigDecimal("192"), BigDecimal("74808"), BigDecimal.ZERO, BigDecimal("100000"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 1, BigDecimal("0.00225"), null, followedCash = BigDecimal("25000"))
        }
        val labels = ask("How is my practice portfolio?", fake).metrics.map { it.label }
        assertTrue(labels.containsAll(listOf("Cash free", "In strategies", "Waiting orders")))
    }

    // Phone 2026-12-05: "this week" answered with the day's change and a whole-market mover list of penny stocks.
    @Test
    fun aWeekQuestionMeasuresTheIndexOverTheWeekAndListsNoPennyStocks() {
        val fake = Fake().apply {
            summary = summary()
            history["NIFTY 50"] = niftyBars
            history["BANK NIFTY"] = closes("BANK NIFTY", "2026-11-27" to 50000.0, "2026-12-04" to 49500.0)
        }
        val a = ask("How did the Nifty 50 do this week?", fake, on = LocalDate.of(2026, 12, 5))

        assertEquals("Nifty 50 rose 0.40% this week.", a.text)
        assertEquals(listOf(Metric("Nifty 50 26,104.00", "+0.40%", TrackTone.POSITIVE, up = true)), a.metrics)
        assertEquals(listOf("Nifty 50" to "+0.40%", "Bank Nifty" to "−1.00%"), a.bars.map { it.label to it.text })
        assertEquals(0.4, a.bars[0].value, 1e-9)
        assertTrue(a.rows.isEmpty())
        assertEquals("Index daily closes · 27 Nov to 4 Dec", a.basis)
        assertFalse(fake.calls.contains("market"))
    }

    @Test
    fun monthSinceAndLastWeekEachMeasureTheirOwnWindow() {
        val fake = Fake().apply { history["NIFTY 50"] = niftyBars }
        val sat = LocalDate.of(2026, 12, 5)

        assertEquals("Nifty 50 rose 0.79% this month.", ask("How is Nifty this month?", fake, on = sat).text)
        assertEquals("Nifty 50 rose 0.79% since 1 Dec.", ask("Nifty 50 since 1 Dec", fake, on = sat).text)
        assertEquals("Nifty 50 rose 1.18% since 24 Nov.", ask("How has the nifty done since 24th November?", fake, on = sat).text)
        assertEquals("Nifty 50 rose 0.78% last week.", ask("How did the Nifty do last week?", fake, on = sat).text)
        assertEquals("Index daily closes · 20 Nov to 27 Nov", ask("How did the Nifty do last week?", fake, on = sat).basis)
        // Before the stored history: said, never stretched.
        assertEquals("Nifty 50 history starts 20 Nov.", ask("Nifty since 1 Oct", fake, on = sat).text)
        assertEquals("No session has closed this week yet.", ask("How is the market this week?", fake, on = LocalDate.of(2026, 12, 7)).text)
        assertEquals("I couldn't read that date. Try \"since 1 Nov\".", ask("Nifty since whenever", fake, on = sat).text)
    }

    @Test
    fun todaysMoversAreNifty50StocksAndTheFooterNamesTheSession() {
        val nifty = listOf("BEL" to 4.2, "ITC" to -3.1, "INFY" to 1.5, "TCS" to 0.8, "HDFCBANK" to -0.4, "SBIN" to -1.2, "LT" to 2.0, "NTPC" to 0.1)
        val fake = Fake().apply {
            summary = summary()
            quotes = LiveQuotesResponseDto("2026-12-04T10:00:00Z", "CLOSED", nifty.map { (s, c) -> quote(s, c) } + quote("TRU", 19.9))
        }
        val a = ask("How is the Nifty 50 today?", fake)

        assertEquals(listOf("BEL", "LT", "INFY", "ITC", "SBIN", "HDFCBANK"), a.rows.map { it.title })
        assertEquals("Marksy's market summary · 4 Dec session · movers from the Nifty 50", a.basis)
        assertEquals("Nifty 50 is up 0.20%.", a.text)

        // Without quotes, the summary's movers are kept only where they are Nifty 50 stocks.
        fake.quotes = null
        assertEquals(listOf("BEL", "ITC"), ask("How is the market today?", fake).rows.map { it.title })
        // On a day after the session, the line says which day it was.
        assertEquals("Bank Nifty fell 0.50% on 4 Dec.", ask("How did Bank Nifty do today?", fake, on = LocalDate.of(2026, 12, 5)).text)
    }

    // Phone 2026-12-05: "How is the market today?" led with Bank Nifty because it moved most.
    @Test
    fun aGeneralMarketQuestionLeadsWithNifty50ButANamedIndexStillLeads() {
        val fake = Fake().apply { summary = summary().let { it.copy(indexes = it.indexes.reversed() + IndexQuoteDto("SENSEX", 85000.0, 1.33, null)) } }

        assertEquals("Nifty 50 is up 0.20%.", ask("How is the market today?", fake).text)
        assertEquals("Bank Nifty is down 0.50%.", ask("How is Bank Nifty today?", fake).text)
        assertEquals("Sensex is up 1.33%.", ask("How is the Sensex today?", fake).text)
    }

    @Test
    fun todaysMoversUseTheLiveNifty50ListAndFallBackToTheBuiltInOne() {
        MarketIntelligenceRepository.forgetDaily()
        val quoted = mutableListOf<List<String>?>()
        val live = List(50) { "LIVE$it" }
        val fake = object : Fake() {
            override suspend fun liveQuotes(symbols: List<String>?): LiveQuotesResponseDto { quoted += symbols; return super.liveQuotes(symbols) }
            override suspend fun nifty50Members(): List<String> = live
        }.apply { summary = summary(); quotes = LiveQuotesResponseDto("2026-12-04T10:00:00Z", "CLOSED", live.mapIndexed { i, s -> quote(s, i - 25.0) } + quote("WIPRO", 50.0)) }

        assertEquals("LIVE49", ask("How is the market today?", fake).rows.first().title)
        assertEquals(live, quoted.single())
        MarketIntelligenceRepository.forgetDaily()
    }

    @Test
    fun tipsThatCameInHonourThePeriod() {
        val fake = Fake().apply {
            active = listOf(mine(tip("HAL")), mine(tip("BEL", seen = "2026-12-01T05:00:00Z")), mine(tip("TCS", seen = "2026-11-27T05:00:00Z")))
        }
        val a = ask("Which tips came in this week?", fake)

        assertEquals("2 tips came in this week.", a.text)
        assertEquals(listOf("HAL", "BEL"), a.rows.map { it.title })
        assertEquals("Based on your tip record · This week", a.basis)
        assertEquals(Kind.TIPS_TODAY, TradingAsk.route("tips since 1 Nov").kind)
    }

    @Test
    fun routesEachQuestionType() {
        fun r(q: String) = TradingAsk.route(q).let { it.kind to it.subject }
        TradingAsk.Prompts.forEach { assertTrue(it, TradingAsk.route(it).kind !in setOf(Kind.UNKNOWN, Kind.ABOUT)) }
        assertEquals(Kind.SETUPS to null, r("Show trading opportunities"))
        assertEquals(Kind.TIPS_TODAY to null, r("Which tips came in today?"))
        assertEquals(Kind.OPEN_TIPS to null, r("How are my open tips?"))
        assertEquals(Kind.BEST_SOURCE to null, r("Which source can I trust most?"))
        assertEquals(Kind.MARKET to null, r("What moved today?"))
        assertEquals(Kind.PRACTICE to null, r("How is my practice portfolio?"))
        assertEquals(Kind.HOLDINGS to null, r("How are my holdings doing?"))
        assertEquals(Kind.STRATEGIES to null, r("How are Marksy's strategies doing?"))
        assertEquals(Kind.HELP to null, r("What can you do?"))
        assertEquals(Kind.ABOUT to "5paisa", r("How is 5paisa doing?"))
        assertEquals(Kind.ABOUT to "day fade picks", r("How is Day Fade Picks doing?"))
        assertEquals(Kind.ABOUT to "hal", r("Any tips on HAL today?"))
        assertEquals(Kind.ABOUT to "tcs", r("Should I buy TCS?"))
        assertTrue(TradingAsk.route("Should I buy TCS?").advice)
        assertEquals(Kind.ADVICE to null, r("What should I buy?"))
        assertEquals(Kind.UNKNOWN to null, r("hello"))
    }

    @Test
    fun openTipsAreCountedFromTheLedger() {
        val fake = Fake().apply { active = listOf(mine(tip("HAL", ret = 0.021)), mine(tip("BEL", ret = -0.01)), mine(tip("TCS", entry = "WAITING"))) }
        val a = ask("How are my open tips?", fake)

        // Phone 2026-12-04: Home's "Open tips" counts yours, followed and Marksy's; this counts only yours, so it says so.
        assertEquals("You have 3 open tips of your own.", a.text)
        // Owner 2026-12-05: figures as pills, not inside the sentence.
        assertEquals(
            listOf(Metric("Active", "2"), Metric("Waiting to buy", "1", TrackTone.WARNING), Metric("Up", "1", TrackTone.POSITIVE, up = true), Metric("Down", "1", TrackTone.NEGATIVE, up = false)),
            a.metrics
        )
        assertEquals(listOf("HAL", "BEL", "TCS"), a.rows.map { it.title })
        assertEquals(listOf("BUY"), a.rows.map { it.tag }.distinct())
        assertEquals(listOf("5paisa"), a.rows.map { it.by }.distinct())
        assertEquals(listOf("+2.10%", "−1.00%", "Waiting to buy"), a.rows.map { it.value })
        assertEquals(listOf(TrackTone.POSITIVE, TrackTone.NEGATIVE, TrackTone.WARNING), a.rows.map { it.tone })
        assertEquals("Entry ₹100.00 · Target ₹110.00 · Stop ₹95.00", a.rows[0].body)
        assertEquals("Active · seen 4 Dec", a.rows[0].meta)
        assertEquals(TradingAsk.Open.Stock("HAL"), a.rows[0].open)
        assertEquals(TradingAsk.Open.Trading("Open"), a.link?.open)
    }

    // Phone 2026-12-04: the paragraph restated what the cards under it show; with cards it keeps to one line of its own.
    @Test
    fun anAnswerWithCardsLeavesTheirDetailsToThem() {
        val fake = Fake().apply { active = listOf(mine(tip("HAL", ret = 0.021)), mine(tip("BEL"))) }
        listOf("Which tips came in today?", "How are my open tips?").forEach { q ->
            val a = ask(q, fake)
            assertTrue(q, a.rows.isNotEmpty())
            assertFalse(a.text, listOf("HAL", "BEL", "5paisa").any(a.text::contains))
            assertEquals(a.text, 1, a.text.count { it == '.' })
        }
    }

    @Test
    fun tipsTodayKeepsOnlyTipsFirstSeenToday() {
        val fake = Fake().apply {
            active = listOf(mine(tip("HAL")), mine(tip("BEL", seen = "2026-12-03T05:00:00Z")))
            closed = listOf(mine(tip("TCS", status = "TARGET_HIT", ret = 0.1, seen = "2026-12-04T03:00:00Z")))
        }
        val a = ask("Which tips came in today?", fake)

        assertEquals("2 tips came in today.", a.text)
        assertEquals(listOf("HAL", "TCS"), a.rows.map { it.title })
        assertEquals(listOf("Active", "+10.00%"), a.rows.map { it.value })
        assertEquals("Based on your tip record · Today", a.basis)
    }

    @Test
    fun bestSourceIsTheHighestTrustScoreAndItsCardsCarryTheRecord() {
        val fake = Fake().apply { channels = listOf(card(1, "Options Desk", 15), card(2, "Auto Desk", 31), card(3, "New Desk", null)) }
        val a = ask("Which source can I trust most?", fake)

        assertEquals("Auto Desk has the highest Trust score.", a.text)
        // Trust is out of 100, so the bars share that scale; each opens its source.
        assertEquals(
            listOf(
                Bar("Auto Desk", 31.0, "31", TrackTone.NEGATIVE, TradingAsk.Open.Source(com.marksy.os.market.ScorecardSource.of(fake.channels[1]))),
                Bar("Options Desk", 15.0, "15", TrackTone.NEGATIVE, TradingAsk.Open.Source(com.marksy.os.market.ScorecardSource.of(fake.channels[0])))
            ),
            a.bars
        )
        assertEquals(100.0, a.barMax!!, 0.0)
        assertTrue(a.rows.isEmpty())
        assertEquals(TradingAsk.Open.Source(com.marksy.os.market.ScorecardSource.of(fake.channels[1])), a.link?.open)
    }

    @Test
    fun aSourceAskedByNameStillGivesItsRecordAgainstTheIndex() {
        val fake = Fake().apply {
            channels = listOf(card(2, "Auto Desk", 31))
            against = SourceAgainstIndexDto(20, null, BigDecimal("0.0123"), BigDecimal("0.0040"), BigDecimal("0.0083"), null, null, 12, null, true, 10,
                BigDecimal("0.0045"), AgainstIndexLeftOutDto(7, 0, 0, 3, 4, 0, 0, 0))
        }
        val a = ask("How is Auto Desk doing?", fake)

        assertEquals("Auto Desk has a Trust score of 31.", a.text)
        assertEquals(
            listOf(
                Metric("Trust", "31", TrackTone.NEGATIVE), Metric("Completed", "27"), Metric("Hit rate", "44%"), Metric("Average a tip", "+1.20%", TrackTone.POSITIVE, up = true),
                Metric("Open", "3"), Metric("Beat the index", "12 of 20")
            ),
            a.metrics
        )
        assertEquals(fake.channels[0].body.counts, a.outcomes)
        assertEquals(listOf(Bar("Auto Desk", 1.23, "+1.23%", TrackTone.POSITIVE), Bar("Nifty 50", 0.4, "+0.40%", TrackTone.NEUTRAL)), a.bars)
        // The full sentence stays one tap away, behind the i.
        assertEquals("After costs Auto Desk averaged +1.23% a tip against +0.40% for the Nifty 50 over the same days, beating it in 12 of 20.", a.note)
    }

    @Test
    fun tipsOnAStockGiveTheTipsTheSourcesRecordAndTheLastClose() {
        val fake = Fake().apply {
            active = listOf(mine(tip("HAL", ret = 0.021)))
            instruments["HAL"] = InstrumentLifecycleDto("HAL", "Hindustan Aeronautics", "NSE", null, true, InstrumentMarketDto(4321.5, "2026-12-03", "FRESH"), 0, 0, emptyList())
        }
        val a = ask("tips on HAL", fake)

        assertEquals("Hindustan Aeronautics last closed at ₹4,321.50 on 3 Dec.", a.text)
        // The symbol chip opens the stock page, so there is no separate Open pill.
        assertEquals("HAL", a.symbol)
        assertEquals(null, a.link)
        assertEquals(listOf(Metric("Your tips", "1 open"), Metric("5paisa", "Trust 62", TrackTone.WARNING)), a.metrics)
        assertEquals("5paisa's record: Trust 62 · 14 calls · 57% hit · 1 invalidated.", a.note)
        assertEquals(listOf("HAL"), a.rows.map { it.title })
    }

    @Test
    fun shouldIBuyGivesTheFactsAndSaysItGivesNoAdvice() {
        val fake = Fake().apply { instruments["TCS"] = InstrumentLifecycleDto("TCS", "Tata Consultancy", "NSE", null, true, InstrumentMarketDto(3100.0, "2026-12-03", "FRESH"), 0, 0, emptyList()) }
        val a = ask("Should I buy TCS?", fake)

        assertEquals(TradingAsk.NO_ADVICE + " Tata Consultancy last closed at ₹3,100.00 on 3 Dec.", a.text)
        assertTrue(a.metrics.toString(), Metric("Your tips", "None") in a.metrics)
        assertEquals(TradingAsk.NO_ADVICE, ask("What should I buy?", Fake()).text)
    }

    // Phone 2026-12-05: the server sends the session day with a midnight time, which showed raw.
    @Test
    fun aSessionDayWithATimeReadsAsADay() {
        val fake = Fake().apply { instruments["TCS"] = InstrumentLifecycleDto("TCS", "Tata Consultancy", "NSE", null, true, InstrumentMarketDto(3100.0, "2026-12-04T00:00:00", "FRESH"), 0, 0, emptyList()) }

        assertEquals("Tata Consultancy last closed at ₹3,100.00 on 4 Dec.", ask("tips on TCS", fake).text)
    }

    @Test
    fun whatIsNotInTheAppIsSaidNeverInvented() {
        val unknown = ask("How is xyzzy doing?", Fake())
        assertEquals("No match for \"xyzzy\".", unknown.text)

        val signedOut = runBlocking { TradingAsk.answer("How are my open tips?", TradingAsk.Data(MarketIntelligenceRepository(null)), today) }
        assertEquals("Sign in to Marksy to see your tips.", signedOut.text)
        assertFalse(signedOut.text.any(Char::isDigit))
        assertEquals("Couldn't load Marksy's market summary.", ask("How is the market today?", Fake()).text)
        assertEquals(TradingAsk.FALLBACK, ask("hello", Fake()).text)
    }

    @Test
    fun marketPracticeAndStrategiesUseTheFiguresAsSent() {
        val fake = Fake().apply {
            summary = MarketSummaryDto("2026-12-04", "OPEN", null, null, null, null, listOf(IndexQuoteDto("Nifty 50", 25670.35, -0.86, null)),
                listOf(SectorMoveDto("Pharma", 1.2)), listOf(SectorMoveDto("Auto", -1.1)), listOf(MarketMoverDto("BEL", "Bharat Electronics", 409.0, 4.2, null, null)),
                listOf(MarketMoverDto("ITC", "ITC", 401.0, -3.1, null, null)))
            account = PracticeAccountDto(BigDecimal("100000"), BigDecimal("60000"), BigDecimal.ZERO, BigDecimal("60000"), BigDecimal("42300"), BigDecimal("102300"),
                BigDecimal("90"), BigDecimal("500"), BigDecimal("1800"), 0, BigDecimal("0.00225"), null)
            holdings = listOf(PracticeHoldingDto("HAL", 10, BigDecimal("40500"), BigDecimal("4050"), BigDecimal("4230"), "2026-12-03", BigDecimal("42300"), BigDecimal("1800")))
            strategies = listOf(StrategyDto(7, "day_fade", "Day Fade Picks", null, null, "PRACTICE", "Practice", StrategyResultsDto(15, 30, true, 2.3, -2.8, false, null, null)))
        }

        val market = ask("How is the market today?", fake)
        assertEquals("Nifty 50 is down 0.86%.", market.text)
        assertEquals(listOf(Metric("Nifty 50 25,670.35", "−0.86%", TrackTone.NEGATIVE, up = false)), market.metrics)
        assertEquals(listOf(Bar("Pharma", 1.2, "+1.20%", TrackTone.POSITIVE), Bar("Auto", -1.1, "−1.10%", TrackTone.NEGATIVE)), market.bars)
        assertEquals(listOf("BEL" to "+4.20%", "ITC" to "−3.10%"), market.rows.map { it.title to it.value })
        assertEquals(listOf(TrackTone.POSITIVE, TrackTone.NEGATIVE), market.rows.map { it.tone })

        val practice = ask("How is my practice portfolio?", fake)
        assertEquals("Your practice portfolio is worth ₹1,02,300.00.", practice.text)
        assertEquals(listOf(Metric("Started", "₹1,00,000.00"), Metric("Change", "+2.30%", TrackTone.POSITIVE, up = true), Metric("Cash free", "₹60,000.00")), practice.metrics)
        assertEquals(listOf("HAL" to "+₹1,800.00"), practice.rows.map { it.title to it.value })

        val strategies = ask("How are Marksy's strategies doing?", fake)
        assertEquals("Marksy has 1 strategy on paper.", strategies.text)
        val row = strategies.rows.single()
        assertEquals(listOf("Day Fade Picks", "+2.30%", "15 paper days after costs · Nifty −2.80%", "Practice · too few days to judge (needs 30)"), listOf(row.title, row.value, row.body, row.meta))
        assertEquals(TrackTone.POSITIVE, row.tone)

        val strategy = ask("How is Day Fade Picks doing?", fake)
        assertEquals("Day Fade Picks (Practice).", strategy.text)
        assertEquals(listOf(Bar("Day Fade Picks", 2.3, "+2.30%", TrackTone.POSITIVE), Bar("Nifty 50", -2.8, "−2.80%", TrackTone.NEUTRAL)), strategy.bars)
        assertEquals(listOf(Metric("Paper days", "15"), Metric("Too few days to judge", "needs 30", TrackTone.WARNING)), strategy.metrics)
    }

    @Test
    fun helpOffersTheQuestionsAsPillsAndKeepsTheNoAdviceLine() {
        val a = ask("What can you do?", Fake())

        assertTrue(a.text, a.text.endsWith(TradingAsk.NO_ADVICE))
        assertEquals(TradingAsk.Prompts - "What can you do?" + TradingAsk.HOLDINGS_PROMPT, a.followUps)
        assertEquals(Kind.HOLDINGS, TradingAsk.route(TradingAsk.HOLDINGS_PROMPT).kind)
    }

    // Holdings come from Upstox to the phone only; answering about them must not call the Marksy backend.
    @Test
    fun holdingsAreAnsweredOnThePhoneWithoutCallingMarksy() {
        val fake = Fake()
        val snapshot = HoldingsSnapshot("upstox", listOf(Holding("HAL", "HAL", "INE066F01020", "NSE_EQ|INE066F01020", HoldingType.STOCK, 10, 4000.0, 4230.0, 4200.0)), 1_764_820_800_000)
        val a = ask("How are my holdings doing?", fake, snapshot)

        assertEquals("Your 1 holding is worth ₹42,300.00.", a.text)
        assertEquals(
            listOf(Metric("Invested", "₹40,000.00"), Metric("P&L", "+₹2,300.00 · +5.75%", TrackTone.POSITIVE, up = true), Metric("Since the previous close", "+₹300.00", TrackTone.POSITIVE, up = true)),
            a.metrics
        )
        assertEquals(listOf("HAL" to "+₹2,300.00"), a.rows.map { it.title to it.value })
        assertEquals(emptyList<String>(), fake.calls)
    }

    // Ask is trading-only: no notification, inbox, plan or device store, no on-device model, no voice, no new permission.
    @Test
    fun askNeverReadsNotificationsInboxOrDeviceData() {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val files = File(main, "java/com/marksy/os/ask").walkTopDown().filter { it.extension == "kt" }.toList() + File(main, "java/com/marksy/os/ui/TradingAskScreen.kt")
        assertTrue(files.size >= 2 && files.all { it.exists() })
        val forbidden = Regex(
            "NotificationEvent|NotificationListener|StatusBarNotification|AskMarksy\\b|AskMarksyRepository|AskMarksyEngine|ContextGraph|PlanItem|SmartInbox|CaptureInbox|" +
                "MarksyDatabase|MarksyContainer|\\.dao\\b|Dao\\b|Gemma|LlmInference|IntelligenceService|SpeechRecognizer|rememberVoiceInput|RECORD_AUDIO|Manifest\\.permission|" +
                "ContactsContract|CalendarContract|LocationManager|FusedLocation|Telephony"
        )
        assertEquals(emptyList<String>(), files.filter { forbidden.containsMatchIn(it.readText()) }.map { it.name })
        fun live(path: String) = File(main, path).readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        listOf("RECORD_AUDIO", "microphone", "RecognitionService", "AskMarksyTileService").forEach { assertFalse("$it must stay parked", live("AndroidManifest.xml").contains(it)) }
        assertFalse("the Ask shortcut must stay parked", live("res/xml/shortcuts.xml").contains("android:value=\"ask\""))
    }
}
