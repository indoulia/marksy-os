package com.marksy.os.ask

import com.marksy.os.ask.TradingAsk.Kind
import com.marksy.os.market.ActivePredictionDto
import com.marksy.os.market.ActivePredictionPageDto
import com.marksy.os.market.AgainstIndexLeftOutDto
import com.marksy.os.market.ChannelRefDto
import com.marksy.os.market.EntityScorecardDto
import com.marksy.os.market.EntityScorecardListDto
import com.marksy.os.market.IndexQuoteDto
import com.marksy.os.market.InstrumentLifecycleDto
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
        override suspend fun liveQuotes(symbols: List<String>?) = throw NotImplementedError()
        override suspend fun liveFeedHealth() = throw NotImplementedError()
        override suspend fun indexHistory(name: String, range: String) = throw NotImplementedError()
        override suspend fun sectors() = throw NotImplementedError()
        override suspend fun activePrediction(id: Int) = throw NotImplementedError()
        override suspend fun ipos(stage: String?, query: String?) = throw NotImplementedError()
        override suspend fun ipoAttention(limit: Int) = throw NotImplementedError()
        override suspend fun ipoStageCounts() = throw NotImplementedError()
        override suspend fun ipoDetail(id: String) = throw NotImplementedError()
        override suspend fun ipoHistory(id: String) = throw NotImplementedError()
    }

    private fun ask(q: String, fake: Fake, holdings: HoldingsSnapshot? = null) =
        runBlocking { TradingAsk.answer(q, TradingAsk.Data(MarketIntelligenceRepository(fake)) { holdings }, today) }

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
        assertEquals("You have 3 open tips of your own: 2 active (1 up, 1 down), 1 waiting to buy.", a.text)
        assertEquals(listOf("BUY HAL · 5paisa", "BUY BEL · 5paisa", "BUY TCS · 5paisa"), a.rows.map { it.title })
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
        assertEquals(listOf("BUY HAL · 5paisa", "BUY TCS · 5paisa"), a.rows.map { it.title })
        assertEquals("Based on your tip record · Today", a.basis)
    }

    @Test
    fun bestSourceIsTheHighestTrustScoreAndItsCardsCarryTheRecord() {
        val fake = Fake().apply { channels = listOf(card(1, "Options Desk", 15), card(2, "Auto Desk", 31), card(3, "New Desk", null)) }
        val a = ask("Which source can I trust most?", fake)

        assertEquals("Auto Desk has the highest Trust score, 31.", a.text)
        assertEquals(listOf("Auto Desk", "Options Desk"), a.rows.map { it.title })
        assertEquals(TradingAsk.Open.Source(com.marksy.os.market.ScorecardSource.of(fake.channels[1])), a.link?.open)
    }

    @Test
    fun aSourceAskedByNameStillGivesItsRecordAgainstTheIndex() {
        val fake = Fake().apply {
            channels = listOf(card(2, "Auto Desk", 31))
            against = SourceAgainstIndexDto(20, null, BigDecimal("0.0123"), BigDecimal("0.0040"), BigDecimal("0.0083"), null, null, 12, null, true, 10,
                BigDecimal("0.0045"), AgainstIndexLeftOutDto(7, 0, 0, 3, 4, 0, 0, 0))
        }
        assertTrue(ask("How is Auto Desk doing?", fake).text.endsWith("After costs Auto Desk averaged +1.23% a tip against +0.40% for the Nifty 50 over the same days, beating it in 12 of 20."))
    }

    @Test
    fun tipsOnAStockGiveTheTipsTheSourcesRecordAndTheLastClose() {
        val fake = Fake().apply {
            active = listOf(mine(tip("HAL", ret = 0.021)))
            instruments["HAL"] = InstrumentLifecycleDto("HAL", "Hindustan Aeronautics", "NSE", null, true, InstrumentMarketDto(4321.5, "2026-12-03", "FRESH"), 0, 0, emptyList())
        }
        val a = ask("tips on HAL", fake)

        assertEquals(
            "Hindustan Aeronautics (HAL) last closed at ₹4,321.50 on 3 Dec. 5paisa's record: Trust 62 · 14 calls · 57% hit · 1 invalidated.",
            a.text
        )
        assertEquals(TradingAsk.Open.Stock("HAL"), a.link?.open)
    }

    @Test
    fun shouldIBuyGivesTheFactsAndSaysItGivesNoAdvice() {
        val fake = Fake().apply { instruments["TCS"] = InstrumentLifecycleDto("TCS", "Tata Consultancy", "NSE", null, true, InstrumentMarketDto(3100.0, "2026-12-03", "FRESH"), 0, 0, emptyList()) }
        val a = ask("Should I buy TCS?", fake)

        assertTrue(a.text, a.text.startsWith(TradingAsk.NO_ADVICE + " Tata Consultancy (TCS) last closed at ₹3,100.00 on 3 Dec. You have no tips on TCS."))
        assertEquals("${TradingAsk.NO_ADVICE} I can tell you what Marksy has measured: your open tips, Marksy's setups, a source's record or the tips on a stock.", ask("What should I buy?", Fake()).text)
    }

    @Test
    fun whatIsNotInTheAppIsSaidNeverInvented() {
        val unknown = ask("How is xyzzy doing?", Fake())
        assertEquals("I couldn't find \"xyzzy\" in your tips, sources, strategies or Marksy's stock data. ${TradingAsk.FALLBACK}", unknown.text)

        val signedOut = runBlocking { TradingAsk.answer("How are my open tips?", TradingAsk.Data(MarketIntelligenceRepository(null)), today) }
        assertEquals("Marksy is not connected, so I can't see your tips. Sign in to your Marksy account in Settings.", signedOut.text)
        assertFalse(signedOut.text.any(Char::isDigit))
        assertEquals("I can't see Marksy's market summary right now: down.", ask("How is the market today?", Fake()).text)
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

        // The mover and holding cards carry their own figures.
        assertEquals("Nifty 50 25,670.35, −0.86%. Leading: Pharma +1.20%. Lagging: Auto −1.10%.", ask("How is the market today?", fake).text)
        assertEquals(
            "Your practice portfolio is worth ₹1,02,300.00 against ₹1,00,000.00 at the start (+2.30%), with ₹60,000.00 cash free.",
            ask("How is my practice portfolio?", fake).text
        )
        assertEquals("Marksy has 1 strategy on paper.", ask("How are Marksy's strategies doing?", fake).text)
        assertEquals("Day Fade Picks (Practice): +2.30% over 15 paper days after costs, Nifty −2.80% over the same days, too few days to judge (needs 30).", ask("How is Day Fade Picks doing?", fake).text)
    }

    // Holdings come from Upstox to the phone only; answering about them must not call the Marksy backend.
    @Test
    fun holdingsAreAnsweredOnThePhoneWithoutCallingMarksy() {
        val fake = Fake()
        val snapshot = HoldingsSnapshot("upstox", listOf(Holding("HAL", "HAL", "INE066F01020", "NSE_EQ|INE066F01020", HoldingType.STOCK, 10, 4000.0, 4230.0, 4200.0)), 1_764_820_800_000)
        val a = ask("How are my holdings doing?", fake, snapshot)

        assertEquals("Your 1 holding is worth ₹42,300.00 against ₹40,000.00 invested (+₹2,300.00, +5.75%). Since the previous close: +₹300.00.", a.text)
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
