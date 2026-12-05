package com.marksy.os.ask

import com.marksy.os.MarksyFormat
import com.marksy.os.market.ActivePredictionDto
import com.marksy.os.market.AgainstIndexCopy
import com.marksy.os.market.EntityScorecardDto
import com.marksy.os.market.IndexHistoryDto
import com.marksy.os.market.LedgerCalls
import com.marksy.os.market.LedgerTipDto
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.ScorecardCountsDto
import com.marksy.os.market.ScorecardEntity
import com.marksy.os.market.ScorecardQuery
import com.marksy.os.market.ScorecardSource
import com.marksy.os.market.StrategyDto
import com.marksy.os.portfolio.HoldingsSnapshot
import com.marksy.os.ui.TipTrack
import com.marksy.os.ui.TrackTone
import com.marksy.os.ui.TradingSetupsFilter
import com.marksy.os.ui.TradingTipsFilter
import com.marksy.os.ui.map
import com.marksy.os.ui.predictionEngineCard
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

/** Trading-only Ask (owner 2026-12-04): a fixed set of questions answered from Marksy's trading data and cached holdings, never advice. */
object TradingAsk {
    enum class Kind { SETUPS, TIPS_TODAY, OPEN_TIPS, BEST_SOURCE, MARKET, PRACTICE, HOLDINGS, STRATEGIES, ABOUT, ADVICE, HELP, UNKNOWN }

    data class Route(val kind: Kind, val subject: String? = null, val advice: Boolean = false)

    /** A page an answer opens. */
    sealed interface Open {
        data class Trading(val view: String) : Open
        data object Market : Open
        data object Holdings : Open
        data class Stock(val symbol: String) : Open
        data class Source(val source: ScorecardSource) : Open
        data object Practice : Open
        data object Strategies : Open
        data class Strategy(val versionId: Int, val label: String) : Open
    }

    /**
     * A compact row: [tag] (BUY or SELL) and [title] (a symbol chip when [open] is a stock), [by] beside them, [value] as a pill
     * coloured by [tone] at the end; [body] and [meta] are the lines under it.
     */
    data class Row(
        val title: String, val body: String = "", val meta: String = "", val open: Open? = null,
        val value: String? = null, val tone: TrackTone = TrackTone.NEUTRAL, val tag: String? = null, val by: String? = null
    )
    data class Link(val label: String, val open: Open)

    /** A figure as a pill: [label], then [value] in its [tone]; [up] adds a rising or falling arrow. */
    data class Metric(val label: String, val value: String, val tone: TrackTone = TrackTone.NEUTRAL, val up: Boolean? = null)

    /** One bar of an answer's comparison block: [value] sets its length on the block's scale, [text] is printed beside it. */
    data class Bar(val label: String, val value: Double, val text: String, val tone: TrackTone, val open: Open? = null)

    /**
     * Owner 2026-12-05: one short line plus visuals, never a paragraph of figures. [symbol] leads as a chip that opens the stock page;
     * [barMax] fixes the bars' scale (Trust is out of 100); [outcomes] draw as a split bar; [note] is the longer wording behind the "i";
     * [followUps] are questions offered as pills.
     */
    data class Answer(
        val text: String, val rows: List<Row> = emptyList(), val basis: String? = null, val link: Link? = null,
        val metrics: List<Metric> = emptyList(), val bars: List<Bar> = emptyList(), val barMax: Double? = null,
        val outcomes: ScorecardCountsDto? = null, val note: String? = null, val followUps: List<String> = emptyList(), val symbol: String? = null,
        val status: Status? = null, val retry: Boolean = false
    )

    /** An answer with no figures to show draws as an icon and one short line, never a sentence about why. */
    enum class Status { EMPTY, PROBLEM, SIGN_IN, LIMIT, NOT_FOUND, ADVICE, GUIDE }

    /** A question and its answer; null while the data is read. */
    data class Exchange(val question: String, val answer: Answer?)

    /** Everything Ask may read: Marksy's trading API and the Upstox holdings already cached on the phone. */
    class Data(val repo: MarketIntelligenceRepository, val holdings: () -> HoldingsSnapshot? = { null })

    val Prompts = listOf(
        "Show Marksy's setups", "Which tips came in today?", "How are my open tips?", "Which source can I trust most?",
        "How is the market today?", "How is my practice portfolio?", "How are Marksy's strategies doing?", "What can you do?"
    )

    const val FALLBACK = "I can answer questions about your tips, sources, portfolio and the market."
    const val NO_ADVICE = "I don't give buy or sell advice or predictions."
    private const val HELP = "Tap a question, or name a stock, source or strategy. $NO_ADVICE"
    const val HOLDINGS_PROMPT = "How are my Upstox holdings?"
    private const val MARKET_TODAY = "How is the market today?"
    private const val UNREAD_DATE = "I couldn't read that date. Try \"since 1 Nov\"."
    private val MEASURED = listOf("How are my open tips?", "Show Marksy's setups", "Which source can I trust most?")
    private const val MAX_ROWS = 5
    // Gainers, then losers.
    private const val MOVERS = 3
    private const val TRUST_MAX = 100.0
    // Same cap as Trading's lists.
    private const val MAX_PAGES = 20
    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    // ---------------------------------------------------------------- routing

    private val ADVICE = listOf(
        Regex("\\b(should|shall|can|could|do|would) i (buy|sell|hold|exit|invest|add|book|short|enter|keep|average)\\b"),
        Regex("\\b(good|right|safe|best|worth) (time )?(to )?(buy|sell|invest|exit|stock|share|investment|buying|selling)\\b"),
        Regex("\\bwill .+ (go up|go down|rise|fall|crash|recover|reach|hit)\\b"),
        Regex("\\b(what|which)( stock| stocks| share| shares)? (should i|to|do i|can i) (buy|sell|invest)\\b"),
        Regex("\\b(recommend|predict|prediction|forecast|advice|advise)\\b")
    )
    private val TIPS_ON = Regex("\\btips? (?:on|for|about) (.+)")
    private val SUBJECT = listOf(
        TIPS_ON,
        Regex("\\b(?:should|shall|can|could|do|would) i (?:buy|sell|hold|exit|invest in|invest|add|book|short|enter|keep|average) (.+)"),
        Regex("^is (.+?) (?:a |an )?(?:good|right|safe|best|worth)\\b"),
        Regex("^will (.+?) (?:go up|go down|rise|fall|crash|recover|reach|hit)\\b"),
        Regex("^how (?:is|are) (.+?)(?: doing| performing| going| looking)?$"),
        Regex("^(?:what about|tell me about|about|show me|show|price of|record of|look up|find) (.+)")
    )
    private val FILLER = Regex("^(?:the|my|a|an) |\\s(?:today|now|right now|these days|lately|stock|stocks|shares|share|doing)$")
    private val VAGUE = setOf("it", "this", "that", "anything", "something", "things", "everything", "you", "me")
    private val GREETINGS = setOf("hi", "hello", "hey", "thanks", "thank you", "ok", "okay")
    private val QUESTION_WORDS = setOf("what", "which", "how", "why", "when", "who", "is", "are", "do", "does", "can", "should", "will")

    fun route(question: String): Route {
        val t = normalize(question)
        if (t.isEmpty() || t in GREETINGS) return Route(Kind.UNKNOWN)
        val advice = ADVICE.any { it.containsMatchIn(t) }
        val subject = subjectOf(t)
        val kind = when {
            has(t, "what can you do", "what can i ask", "how do i use", "how does this work", "help") -> Kind.HELP
            subject != null && TIPS_ON.containsMatchIn(t) -> Kind.ABOUT
            has(t, "practice", "paper") -> Kind.PRACTICE
            has(t, "holding", "holdings", "portfolio", "my stocks", "my shares", "upstox") -> Kind.HOLDINGS
            has(t, "setup", "setups", "opportunity", "opportunities", "marksy picks", "marksy's picks", "marksy's tips", "marksy's calls") -> Kind.SETUPS
            has(t, "strategy", "strategies") && (subject == null || has(subject, "strategy", "strategies")) -> Kind.STRATEGIES
            has(t, "tip", "tips") && (has(t, "today", "came in", "new", "latest") || has(t, *PERIOD_WORDS)) -> Kind.TIPS_TODAY
            has(t, "trust most", "most trust", "trust the most", "most trusted", "best source", "best sources", "top source", "which source", "which sources",
                "best channel", "which channel", "most reliable") -> Kind.BEST_SOURCE
            has(t, "open tips", "open tip", "my tips", "my open", "active tips", "tips open", "tips are open", "open trades") -> Kind.OPEN_TIPS
            has(t, "market", "markets", "nifty", "sensex", "index", "indices", "moved", "movers", "gainers", "losers", "sector", "sectors") -> Kind.MARKET
            subject != null -> Kind.ABOUT
            else -> Kind.UNKNOWN
        }
        return when {
            advice && kind in setOf(Kind.UNKNOWN, Kind.HELP) -> Route(Kind.ADVICE, advice = true)
            else -> Route(kind, subject.takeIf { kind == Kind.ABOUT }, advice)
        }
    }

    private fun normalize(q: String): String = q.lowercase(Locale.ROOT).replace('’', '\'')
        .replace("what's", "what is").replace("how's", "how is").replace("who's", "who is")
        .replace(Regex("[^\\p{L}\\p{N}&' -]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun has(t: String, vararg words: String) = words.any { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])").containsMatchIn(t) }

    private fun subjectOf(t: String): String? {
        val raw = SUBJECT.firstNotNullOfOrNull { it.find(t)?.groupValues?.get(1) }
            ?: t.takeIf { it.split(' ').size <= 3 && it.split(' ').none(QUESTION_WORDS::contains) }
        var s = raw?.trim() ?: return null
        repeat(3) { s = s.replace(FILLER, "").trim() }
        return s.takeIf { it.isNotEmpty() && it !in VAGUE }
    }

    // ---------------------------------------------------------------- answers

    suspend fun answer(question: String, data: Data, today: LocalDate = LocalDate.now(IST)): Answer {
        val r = route(question)
        val a = when (r.kind) {
            Kind.HELP -> Answer(HELP, followUps = Prompts.filter { route(it).kind != Kind.HELP } + HOLDINGS_PROMPT, status = Status.GUIDE)
            Kind.ADVICE -> Answer(NO_ADVICE, followUps = MEASURED, status = Status.ADVICE, note = "I can tell you what Marksy has measured: your open tips, Marksy's setups, a source's record or the tips on a stock.")
            Kind.UNKNOWN -> Answer(FALLBACK, followUps = Prompts.filter { route(it).kind != Kind.HELP }, status = Status.GUIDE)
            Kind.SETUPS -> setups(data.repo)
            Kind.TIPS_TODAY -> tipsToday(data.repo, today, window(question, today))
            Kind.OPEN_TIPS -> openTips(data.repo)
            Kind.BEST_SOURCE -> bestSource(data.repo)
            Kind.MARKET -> market(data.repo, question, today)
            Kind.PRACTICE -> practice(data.repo)
            // Holdings stay on the phone: this answer never calls the Marksy backend.
            Kind.HOLDINGS -> holdings(data.holdings())
            Kind.STRATEGIES -> strategies(data.repo)
            Kind.ABOUT -> about(r.subject.orEmpty(), data.repo)
        }
        return if (r.advice && r.kind != Kind.ADVICE) a.copy(text = "$NO_ADVICE ${a.text}") else a
    }

    private suspend fun setups(repo: MarketIntelligenceRepository): Answer {
        val all = pages { c -> repo.activePredictions(c).map { it.items to it.nextCursor } }.let { s -> s.orNull() ?: return missing(s, "Marksy's setups") }
        val setups = all.filter { LedgerCalls.isLive(it) && it.ledger?.let(TipTrack::waiting) != false }.distinctBy { it.predictionId }
        val link = Link("Open setups", Open.Trading(TradingSetupsFilter))
        if (setups.isEmpty()) return empty("Marksy has no setups waiting to buy right now.", link)
        // With cards, the text is one line the cards can't give; names and levels are in the cards.
        val engine = repo.scorecards(ScorecardEntity.ENGINE, ScorecardQuery(entity = ScorecardEntity.ENGINE)).orNull()?.items?.let(::predictionEngineCard)
        val trust = listOfNotNull(engine?.body?.trust?.trustScore?.let { Metric("Trust", "$it", trustTone(it)) })
        return Answer("Marksy has ${count(setups.size, "setup")} waiting to buy.", setups.take(MAX_ROWS).map(::setupRow), shown("From Marksy's setups in Trading", setups.size), link, trust)
    }

    private suspend fun tipsToday(repo: MarketIntelligenceRepository, today: LocalDate, w: Window?): Answer {
        if (w?.unread == true) return limit(UNREAD_DATE)
        val from = w?.from ?: today
        val label = w?.label ?: "today"
        val active = myTips(repo, "ACTIVE").let { s -> s.orNull() ?: return missing(s, "your tips") }
        val closed = myTips(repo, "CLOSED").let { s -> s.orNull() ?: return missing(s, "your tips") }
        val until = w?.until
        val tips = (active + closed).map { it.tip }
            .filter { t -> LedgerCalls.listed(t) && seenOn(t)?.let { d -> d >= from && d <= today && (until == null || d < until) } == true }
            .distinctBy { it.tipId }.sortedByDescending { it.firstSeenAt }
        val basis = "Based on your tip record · ${label.replaceFirstChar { it.titlecase(Locale.ROOT) }}"
        if (tips.isEmpty()) return empty("No tips came in $label.", basis = basis)
        return Answer("${count(tips.size, "tip")} came in $label.", tips.take(MAX_ROWS).map(::tipRow), shown(basis, tips.size), Link("Open trading", Open.Trading(TradingTipsFilter)))
    }

    private suspend fun openTips(repo: MarketIntelligenceRepository): Answer {
        val tips = myTips(repo, "ACTIVE").let { s -> s.orNull() ?: return missing(s, "your tips") }.map { it.tip }.filter(LedgerCalls::isOpen)
        val link = Link("Open trading", Open.Trading(TradingTipsFilter))
        if (tips.isEmpty()) return empty("You have no open tips.", link)
        val waiting = tips.count(TipTrack::waiting)
        val checking = tips.count(LedgerCalls::isPendingCheck)
        val active = tips.filter { LedgerCalls.isActive(it) && !TipTrack.waiting(it) }
        val returns = active.mapNotNull { it.latestProgress?.returnToDate }
        val metrics = listOfNotNull(
            Metric("Active", "${active.size}").takeIf { active.isNotEmpty() },
            Metric("Waiting to buy", "$waiting", TrackTone.WARNING).takeIf { waiting > 0 },
            Metric("Being checked", "$checking").takeIf { checking > 0 },
            Metric("Up", "${returns.count { it > 0 }}", TrackTone.POSITIVE, up = true).takeIf { returns.isNotEmpty() },
            Metric("Down", "${returns.count { it < 0 }}", TrackTone.NEGATIVE, up = false).takeIf { returns.isNotEmpty() }
        )
        // Home counts followed and Marksy's tips too, so this names whose it counts.
        val basis = shown("Based on your tip record" + if (returns.isEmpty()) "" else " · up or down at the last daily close", tips.size)
        return Answer("You have ${count(tips.size, "open tip")} of your own.", tips.take(MAX_ROWS).map(::tipRow), basis, link, metrics)
    }

    private suspend fun bestSource(repo: MarketIntelligenceRepository): Answer {
        val cards = repo.scorecards(ScorecardEntity.CHANNEL, ScorecardQuery()).let { s ->
            if (s == MarketDataState.Empty) return empty("None of your sources has a record yet.")
            s.orNull()?.items ?: return missing(s, "your sources' records")
        }
        val scored = cards.filter { it.body.trust.trustScore != null }.sortedByDescending { it.body.trust.trustScore }
        if (scored.isEmpty()) return Answer(
            "No source has enough completed tips for a Trust score yet" + (cards.firstOrNull()?.body?.trust?.minimumCompleted?.let { " (it takes $it)" } ?: "") + "."
        )
        val top = scored.first()
        val bars = scored.take(MAX_ROWS).mapNotNull { c ->
            c.body.trust.trustScore?.let { Bar(c.name, it.toDouble(), "$it", TipTrack.band(it.toDouble()), Open.Source(ScorecardSource.of(c))) }
        }
        return Answer(
            "${top.name} has the highest Trust score.", basis = "Lifetime records from the tip ledger", link = Link("Open ${top.name}", Open.Source(ScorecardSource.of(top))),
            bars = bars, barMax = TRUST_MAX
        )
    }

    // Phone 2026-12-05: a question's period and index are honoured; "this week" was answered with the day's change.
    private suspend fun market(repo: MarketIntelligenceRepository, question: String, today: LocalDate): Answer {
        val index = indexIn(normalize(question))
        val w = window(question, today) ?: return marketToday(repo, index, today)
        if (w.unread) return limit(UNREAD_DATE)
        return marketOver(repo, index ?: Index.NIFTY50, w, today)
    }

    private suspend fun marketToday(repo: MarketIntelligenceRepository, index: Index?, today: LocalDate): Answer {
        val s = repo.overview().let { st -> st.orNull() ?: return missing(st, "Marksy's market summary") }
        if (s.indexes.isEmpty() && s.topGainers.isEmpty() && s.topLosers.isEmpty()) return empty("Marksy's market summary has no figures right now.").copy(retry = true)
        // A question that names no index leads with the Nifty 50, not whichever index moved most.
        val wanted = index ?: Index.NIFTY50
        val lead = s.indexes.firstOrNull { wanted.names(it.name) } ?: s.indexes.firstOrNull()
        val name = wanted.takeIf { lead != null && it.names(lead.name) }?.label ?: lead?.name
        val session = sessionOf(s.asOf)
        val text = when {
            lead == null -> "Today's biggest Nifty 50 movers."
            session != null && session != today -> "$name ${moved(lead.changePct)} on ${MarksyFormat.day(session)}."
            tone(lead.changePct) == TrackTone.NEUTRAL -> "$name is unchanged."
            else -> "$name is ${if (lead.changePct > 0) "up" else "down"} ${MarksyFormat.percent(abs(lead.changePct), signed = false)}."
        }
        val indexes = (listOfNotNull(lead) + s.indexes.filter { it !== lead }).take(3)
            .map { Metric("${it.name} ${MarksyFormat.number(it.value)}", MarksyFormat.percent(it.changePct), tone(it.changePct), up(it.changePct)) }
        val sectors = (s.sectorLeaders.take(2) + s.sectorLaggards.take(2)).map { Bar(it.sector, it.averageChangePct, MarksyFormat.percent(it.averageChangePct), tone(it.averageChangePct)) }
        // Nifty 50 stocks only, as Market's movers: the whole-market list led with penny stocks.
        val members = repo.nifty50Members()
        val movers = nifty50Movers(repo, members) ?: (s.topGainers.take(MOVERS) + s.topLosers.take(MOVERS))
            .filter { it.symbol in members }.map { Mover(it.symbol, it.name, it.price, it.changePercent) }
        val rows = movers.map { m ->
            Row(m.symbol, open = Open.Stock(m.symbol), value = MarksyFormat.percent(m.change), tone = tone(m.change),
                by = listOfNotNull(m.name?.takeIf { it.isNotBlank() && it != m.symbol }, m.price?.let(MarksyFormat::rupees)).joinToString(" · "))
        }
        val basis = listOfNotNull("Marksy's market summary", asOf(s.asOf), "movers from the Nifty 50".takeIf { rows.isNotEmpty() }).joinToString(" · ")
        return Answer(text, rows, basis, Link("Open market", Open.Market), indexes, sectors)
    }

    private class Mover(val symbol: String, val name: String?, val price: Double?, val change: Double)

    private suspend fun nifty50Movers(repo: MarketIntelligenceRepository, members: List<String>): List<Mover>? {
        val ranked = repo.liveQuotes(members).orNull()?.quotes.orEmpty()
            .mapNotNull { q -> q.changePercent?.takeIf { q.symbol in members }?.let { Mover(q.symbol, q.name, q.price, it) } }
            .distinctBy { it.symbol }.sortedByDescending { it.change }
        if (ranked.size < 2 * MOVERS) return null
        return ranked.take(MOVERS) + ranked.takeLast(MOVERS).reversed()
    }

    private suspend fun marketOver(repo: MarketIntelligenceRepository, lead: Index, w: Window, today: LocalDate): Answer {
        val from = w.from ?: return limit(UNREAD_DATE)
        val range = historyRange(from, today) ?: return limit("Index history covers about a year.")
        val closes = repo.indexHistory(lead.api, range).let { s -> s.orNull() ?: return missing(s, "Marksy's index history") }.let(::closes)
        val first = closes.firstOrNull() ?: return empty("No ${lead.label} history yet.").copy(retry = true)
        if (first.first >= from) return limit("${lead.label} history starts ${MarksyFormat.day(first.first)}.")
        val m = move(closes, w) ?: return empty("No session has closed ${w.label} yet.")
        // The other indices over the very same closes, so the bars compare like with like.
        val others = Index.entries.filter { it != lead }.mapNotNull { i ->
            repo.indexHistory(i.api, range).orNull()?.let { move(closes(it), w) }?.takeIf { it.from == m.from && it.to == m.to }?.let { i to it }
        }
        val bars = (listOf(lead to m) + others).takeIf { it.size > 1 }?.map { (i, mv) -> Bar(i.label, mv.pct, MarksyFormat.percent(mv.pct), tone(mv.pct)) }.orEmpty()
        return Answer(
            "${lead.label} ${moved(m.pct)} ${w.label}.", basis = "Index daily closes · ${MarksyFormat.day(m.from)} to ${MarksyFormat.day(m.to)}",
            link = Link("Open market", Open.Market), metrics = listOf(Metric("${lead.label} ${MarksyFormat.number(m.close)}", MarksyFormat.percent(m.pct), tone(m.pct), up(m.pct))),
            bars = bars, followUps = listOf(MARKET_TODAY)
        )
    }

    /** [from] is the close the move starts from (the last before the period), [to] the last close in it. */
    private class Move(val from: LocalDate, val to: LocalDate, val close: Double, val pct: Double)

    private fun move(closes: List<Pair<LocalDate, Double>>, w: Window): Move? {
        val start = w.from ?: return null
        val base = closes.lastOrNull { it.first < start } ?: return null
        val end = closes.lastOrNull { (d, _) -> w.until == null || d < w.until }?.takeIf { it.first >= start } ?: return null
        return Move(base.first, end.first, end.second, (end.second / base.second - 1) * 100)
    }

    private fun closes(h: IndexHistoryDto): List<Pair<LocalDate, Double>> =
        h.points.mapNotNull { p -> sessionDay(p.date)?.let { it to p.close } }.filter { it.second > 0 }.sortedBy { it.first }

    // Sessions each range holds (marksy-api INDEX_HISTORY_RANGES); the smallest that reaches the close before [from].
    private val RANGES = listOf("1M" to 22, "3M" to 66, "6M" to 132, "1Y" to 264)

    private fun historyRange(from: LocalDate, today: LocalDate): String? {
        val sessions = ChronoUnit.DAYS.between(from, today) * 5 / 7 + 8
        return RANGES.firstOrNull { it.second >= sessions }?.first
    }

    private fun moved(pct: Double): String = when (tone(pct)) {
        TrackTone.POSITIVE -> "rose ${MarksyFormat.percent(pct, signed = false)}"
        TrackTone.NEGATIVE -> "fell ${MarksyFormat.percent(abs(pct), signed = false)}"
        else -> "was flat"
    }

    private enum class Index(val api: String, val label: String, private val keys: Set<String>) {
        NIFTY50("NIFTY 50", "Nifty 50", setOf("NIFTY50", "NIFTY")),
        BANKNIFTY("BANK NIFTY", "Bank Nifty", setOf("BANKNIFTY", "NIFTYBANK")),
        SENSEX("SENSEX", "Sensex", setOf("SENSEX", "BSESENSEX"));

        fun names(name: String) = name.uppercase(Locale.ROOT).replace(" ", "") in keys
    }

    private fun indexIn(t: String): Index? = when {
        has(t, "bank nifty", "banknifty", "nifty bank") -> Index.BANKNIFTY
        has(t, "sensex") -> Index.SENSEX
        has(t, "nifty", "nifty50") -> Index.NIFTY50
        else -> null
    }

    // ---------------------------------------------------------------- periods

    /** The days a question names: from [from] up to, not including, [until]; [unread] when "since" names no date Ask can read. */
    internal data class Window(val label: String, val from: LocalDate?, val until: LocalDate? = null, val unread: Boolean = false)

    private val PERIOD_WORDS = arrayOf("since", "week", "weekly", "month", "monthly")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val ISO_DAY = Regex("\\bsince (\\d{4})-(\\d{1,2})-(\\d{1,2})\\b")
    private val DAY_MONTH = Regex("\\bsince (\\d{1,2})(?:st|nd|rd|th)? ([a-z]{3,9})(?: (\\d{4}))?\\b")
    private val MONTH_DAY = Regex("\\bsince ([a-z]{3,9}) (\\d{1,2})(?:st|nd|rd|th)?(?: (\\d{4}))?\\b")
    private val SINCE_WEEKDAY = Regex("\\bsince (monday|tuesday|wednesday|thursday|friday)\\b")

    /** Null when the question names no period, which means today. */
    internal fun window(question: String, today: LocalDate): Window? {
        val t = normalize(question)
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val first = today.withDayOfMonth(1)
        return when {
            has(t, "since") -> since(t, today)?.takeIf { it <= today }?.let { Window("since ${MarksyFormat.day(it)}", it) } ?: Window("", null, unread = true)
            has(t, "last week", "previous week") -> Window("last week", monday.minusWeeks(1), monday)
            has(t, "this week", "the week", "week", "weekly") -> Window("this week", monday)
            has(t, "last month", "previous month") -> Window("last month", first.minusMonths(1), first)
            has(t, "this month", "the month", "month", "monthly") -> Window("this month", first)
            else -> null
        }
    }

    private fun since(t: String, today: LocalDate): LocalDate? = runCatching {
        ISO_DAY.find(t)?.destructured?.let { (y, m, d) -> return@runCatching LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }
        SINCE_WEEKDAY.find(t)?.let { return@runCatching today.with(TemporalAdjusters.previousOrSame(DayOfWeek.valueOf(it.groupValues[1].uppercase(Locale.ROOT)))) }
        val (d, m, y) = DAY_MONTH.find(t)?.destructured?.let { (d, m, y) -> Triple(d, m, y) }
            ?: MONTH_DAY.find(t)?.destructured?.let { (m, d, y) -> Triple(d, m, y) } ?: return@runCatching null
        val month = MONTHS.indexOfFirst { m.startsWith(it) }.takeIf { it >= 0 }?.plus(1) ?: return@runCatching null
        if (y.isNotEmpty()) LocalDate.of(y.toInt(), month, d.toInt())
        else LocalDate.of(today.year, month, d.toInt()).let { if (it > today) it.minusYears(1) else it }
    }.getOrNull()

    private suspend fun practice(repo: MarketIntelligenceRepository): Answer {
        val a = repo.practiceAccount().let { s -> s.orNull() ?: return missing(s, "your practice portfolio") }
        val holdings = repo.practiceHoldings().orNull().orEmpty()
        val start = a.startingCash.toDouble()
        val total = a.totalValue.toDouble()
        val change = if (start > 0) (total - start) / start * 100 else null
        // Without holding rows, the realised and unrealised figures say where the change came from.
        val metrics = listOfNotNull(
            Metric("Started", MarksyFormat.rupees(start)),
            change?.let { Metric("Change", MarksyFormat.percent(it), tone(it), up(it)) },
            Metric("Cash free", MarksyFormat.rupees(a.availableCash.toDouble())),
            // With these the pills add up to the total, as the practice page's ring does.
            a.followedCash.takeIf { it.signum() > 0 }?.let { Metric("In strategies", MarksyFormat.rupees(it.toDouble())) },
            a.reservedCash.takeIf { it.signum() > 0 }?.let { Metric("Waiting orders", MarksyFormat.rupees(it.toDouble())) },
            a.realisedPnl.toDouble().takeIf { holdings.isEmpty() }?.let { Metric("Realised", MarksyFormat.signedRupees(it), tone(it), up(it)) },
            a.unrealisedPnl.toDouble().takeIf { holdings.isEmpty() }?.let { Metric("Unrealised", MarksyFormat.signedRupees(it), tone(it), up(it)) }
        )
        val rows = holdings.sortedByDescending { it.marketValue }.take(MAX_ROWS).map { h ->
            val pnl = h.unrealisedPnl.toDouble()
            Row(h.symbol, open = Open.Stock(h.symbol), value = MarksyFormat.signedRupees(pnl), tone = tone(pnl),
                by = "${h.quantity} shares · average ${MarksyFormat.rupees(h.averageCost.toDouble())}")
        }
        return Answer("Your practice portfolio is worth ${MarksyFormat.rupees(total)}.", rows, "Practice money, not real", Link("Open practice", Open.Practice), metrics)
    }

    private fun holdings(snapshot: HoldingsSnapshot?): Answer {
        val link = Link("Open portfolio", Open.Holdings)
        val held = snapshot?.holdings.orEmpty()
        if (snapshot == null || held.isEmpty()) return Answer("Connect Upstox to see your holdings.", link = link, status = Status.SIGN_IN, note = "Connect Upstox in Settings; holdings stay on this phone.")
        val value = held.sumOf { it.lastPrice * it.quantity }
        val invested = held.sumOf { it.averagePrice * it.quantity }
        val pct = if (invested > 0) " · ${MarksyFormat.percent((value - invested) / invested * 100)}" else ""
        val day = held.filter { it.previousClose != null }.takeIf { it.isNotEmpty() }?.sumOf { (it.lastPrice - it.previousClose!!) * it.quantity }
        val metrics = listOfNotNull(
            Metric("Invested", MarksyFormat.rupees(invested)),
            Metric("P&L", MarksyFormat.signedRupees(value - invested) + pct, tone(value - invested), up(value - invested)),
            day?.let { Metric("Since the previous close", MarksyFormat.signedRupees(it), tone(it), up(it)) }
        )
        val rows = held.sortedByDescending { it.lastPrice * it.quantity }.take(MAX_ROWS).map { h ->
            val pnl = (h.lastPrice - h.averagePrice) * h.quantity
            Row(h.symbol, "Average ${MarksyFormat.rupees(h.averagePrice)} · last ${MarksyFormat.rupees(h.lastPrice)}", open = Open.Stock(h.symbol),
                value = MarksyFormat.signedRupees(pnl), tone = tone(pnl), by = "${h.quantity} shares")
        }
        val at = MarksyFormat.dayTime(Instant.ofEpochMilli(snapshot.fetchedAt).atZone(IST))
        val text = "Your ${count(held.size, "holding")} ${if (held.size == 1) "is" else "are"} worth ${MarksyFormat.rupees(value)}."
        return Answer(text, rows, "Upstox holdings cached on this phone · $at", link, metrics)
    }

    private suspend fun strategies(repo: MarketIntelligenceRepository): Answer {
        val list = repo.strategies().let { s ->
            if (s == MarketDataState.Empty) return empty("Marksy has no strategies listed yet.")
            s.orNull() ?: return missing(s, "Marksy's strategies")
        }
        return Answer("Marksy has ${count(list.size, "strategy")} on paper.", list.take(MAX_ROWS).map(::strategyRow), "Paper results after costs", Link("Open strategies", Open.Strategies))
    }

    private fun strategyRow(s: StrategyDto): Row {
        val r = s.results
        val net = r.netPct
        return Row(
            s.label,
            if (net == null) "No paper days yet" else count(r.days, "paper day") + " after costs" + (r.indexPct?.let { " · Nifty ${MarksyFormat.percent(it)}" } ?: ""),
            listOfNotNull(s.statusText, "too few days to judge (needs ${r.minDays})".takeIf { net != null && r.tooFewDays }).joinToString(" · "),
            Open.Strategy(s.versionId, s.label), net?.let(MarksyFormat::percent), net?.let(::tone) ?: TrackTone.NEUTRAL
        )
    }

    // A named strategy, then a source, then a stock: whichever Marksy actually has.
    private suspend fun about(subject: String, repo: MarketIntelligenceRepository): Answer {
        val strategies = repo.strategies().orNull().orEmpty()
        val sources = listOf(ScorecardEntity.CHANNEL, ScorecardEntity.CALLER).flatMap { repo.scorecards(it, ScorecardQuery(entity = it)).orNull()?.items.orEmpty() }
        fun exact(name: String) = name.lowercase(Locale.ROOT) == subject
        fun partial(name: String) = subject.length >= 4 && name.lowercase(Locale.ROOT).contains(subject)
        for (match in listOf(::exact, ::partial)) {
            strategies.firstOrNull { match(it.label) || match(it.name) }?.let { return strategy(it) }
            sources.firstOrNull { match(it.name) }?.let { return source(it, repo) }
        }
        return stock(subject, repo)
    }

    private fun strategy(s: StrategyDto): Answer {
        val r = s.results
        val link = Link("Open ${s.label}", Open.Strategy(s.versionId, s.label))
        val net = r.netPct ?: return empty("${s.label} (${s.statusText}): no paper days yet.", link, "Paper results after costs")
        val bars = listOfNotNull(
            Bar(s.label, net, MarksyFormat.percent(net), tone(net)),
            r.indexPct?.let { Bar(AgainstIndexCopy.INDEX, it, MarksyFormat.percent(it), TrackTone.NEUTRAL) }
        )
        val metrics = listOfNotNull(Metric("Paper days", "${r.days}"), Metric("Too few days to judge", "needs ${r.minDays}", TrackTone.WARNING).takeIf { r.tooFewDays })
        return Answer("${s.label} (${s.statusText}).", basis = "Paper results after costs", link = link, metrics = metrics, bars = bars)
    }

    private suspend fun source(card: EntityScorecardDto, repo: MarketIntelligenceRepository): Answer {
        val b = card.body
        val text = b.trust.trustScore?.let { "${card.name} has a Trust score of $it." }
            ?: "${card.name} has no Trust score yet: ${b.trust.completed} of ${b.trust.minimumCompleted} completed tips needed."
        val avg = b.performance.avgActualReturn
        val facts = listOfNotNull(
            b.trust.trustScore?.let { Metric("Trust", "$it", trustTone(it)) },
            Metric("Completed", "${b.counts.completed}"),
            b.performance.hitRatePct?.let { Metric("Hit rate", MarksyFormat.percent(it, 0, signed = false)) },
            avg?.let { Metric("Average a tip", LedgerCalls.returnText(it).orEmpty(), tone(it * 100), up(it * 100)) },
            Metric("Open", "${b.counts.open}")
        )
        val index = against(repo, card)
        return Answer(
            text, basis = "Lifetime record from the tip ledger", link = Link("Open ${card.name}", Open.Source(ScorecardSource.of(card))),
            metrics = facts + index.metrics, bars = index.bars, outcomes = b.counts, note = index.note
        )
    }

    private suspend fun stock(subject: String, repo: MarketIntelligenceRepository): Answer {
        val symbol = subject.uppercase(Locale.ROOT).replace(" ", "")
        if (!Regex("[A-Z0-9&-]{2,20}").matches(symbol)) return notFound(subject)
        val mine = listOf("ACTIVE", "CLOSED").flatMap { status -> myTips(repo, status).let { s -> if (s == MarketDataState.Unavailable) return missing(s, "your tips") else s.orNull().orEmpty() } }
            .filter { it.tip.symbol.equals(symbol, ignoreCase = true) && LedgerCalls.listed(it.tip) }.distinctBy { it.tip.tipId }
        val setups = pages { c -> repo.activePredictions(c).map { it.items to it.nextCursor } }.orNull().orEmpty().filter { it.symbol.equals(symbol, ignoreCase = true) && LedgerCalls.isLive(it) }
        val instrument = repo.instrument(symbol).orNull()
        if (mine.isEmpty() && setups.isEmpty() && instrument == null) return notFound(subject)
        // The chip beside the answer shows the symbol, so the line names the company.
        val name = instrument?.companyName?.takeIf { it.isNotBlank() } ?: symbol
        val text = instrument?.market?.lastClosePrice?.let { p ->
            "$name last closed at ${MarksyFormat.rupees(p)}" + (instrument.market.asOfSessionDate?.let { d -> " on ${day(d)}" } ?: "") + "."
        } ?: "Marksy has no recent close for $name."
        val open = mine.count { LedgerCalls.isOpen(it.tip) }
        val yours = if (mine.isEmpty()) "None" else listOfNotNull("$open open".takeIf { open > 0 }, "${mine.size - open} closed".takeIf { mine.size > open }).joinToString(" · ")
        val record = mine.firstOrNull()?.let { m -> (m.channelHeadline ?: m.callerHeadline)?.let { h -> sourceName(m.tip)?.let { it to h } } }
        val metrics = listOfNotNull(
            Metric("Your tips", yours),
            Metric("Marksy", "${setups.size} open").takeIf { setups.isNotEmpty() },
            record?.let { (source, h) -> h.trustScore?.let { Metric(source, "Trust $it", trustTone(it)) } ?: Metric(source, "Not enough history", TrackTone.MUTED) }
        )
        val rows = mine.take(MAX_ROWS).map { tipRow(it.tip) } + setups.take(MAX_ROWS).map(::setupRow)
        return Answer(
            text, rows.take(MAX_ROWS), "From your tip record, Marksy's tips and Marksy's last close", metrics = metrics,
            note = record?.let { (source, h) -> "$source's record: ${LedgerCalls.recordText(h)}." }, symbol = symbol
        )
    }

    // ---------------------------------------------------------------- wording

    // Owner 2026-12-05: the server's own error ("HTTP 422: Unknown index") is never the answer.
    private fun missing(state: MarketDataState<*>, what: String) =
        if (state == MarketDataState.Unavailable) Answer("Sign in to Marksy to see $what.", status = Status.SIGN_IN, note = "Sign in to your Marksy account in Settings.")
        else Answer("Couldn't load $what.", status = Status.PROBLEM, retry = true)

    private fun notFound(subject: String) = Answer(
        "No match for \"$subject\".", status = Status.NOT_FOUND, followUps = MEASURED,
        note = "I looked in your tips, sources, strategies and Marksy's stock data."
    )

    private fun empty(text: String, link: Link? = null, basis: String? = null) = Answer(text, basis = basis, link = link, status = Status.EMPTY)

    private fun limit(text: String) = Answer(text, status = Status.LIMIT)

    private class AgainstIndex(val metrics: List<Metric> = emptyList(), val bars: List<Bar> = emptyList(), val note: String? = null)

    private suspend fun against(repo: MarketIntelligenceRepository, card: EntityScorecardDto): AgainstIndex {
        val a = repo.sourceAgainstIndex(ScorecardSource.of(card), ScorecardQuery()).orNull() ?: return AgainstIndex()
        if (!a.enoughTips) return AgainstIndex(listOf(Metric("Against the index", "too few closed tips (needs ${a.minimumTips})", TrackTone.WARNING)))
        val after = a.avgReturnAfterCosts ?: return AgainstIndex()
        val index = a.avgIndexReturn ?: return AgainstIndex()
        return AgainstIndex(
            listOf(Metric("Beat the index", "${a.beatIndex} of ${a.measured}")),
            listOf(
                Bar(card.name, pct(after), AgainstIndexCopy.percent(after), tone(pct(after))),
                Bar(AgainstIndexCopy.INDEX, pct(index), AgainstIndexCopy.percent(index), TrackTone.NEUTRAL)
            ),
            "After costs ${card.name} averaged ${AgainstIndexCopy.percent(after)} a tip against ${AgainstIndexCopy.percent(index)} for the ${AgainstIndexCopy.INDEX} " +
                "over the same days, beating it in ${a.beatIndex} of ${a.measured}."
        )
    }

    private fun tipRow(t: LedgerTipDto): Row {
        val ret = if (LedgerCalls.isActive(t)) t.latestProgress?.returnToDate else t.actualReturn
        val status = TipTrack.status(t)
        val provisional = LedgerCalls.progressText(t)?.endsWith(" · provisional") == true
        return Row(
            t.symbol, LedgerCalls.levelsText(t),
            listOfNotNull(status.takeIf { ret != null }, "provisional".takeIf { provisional }, "seen ${LedgerCalls.day(t.firstSeenAt)}").joinToString(" · "),
            Open.Stock(t.symbol), ret?.let { LedgerCalls.returnText(it) } ?: status, ret?.let { tone(it * 100) } ?: TipTrack.statusTone(t), t.direction, sourceName(t)
        )
    }

    private fun setupRow(p: ActivePredictionDto) = Row(
        p.symbol,
        p.ledger?.let(LedgerCalls::levelsText) ?: "Entry ${MarksyFormat.rupees(p.entryPrice)} · Target ${MarksyFormat.rupees(p.targetPrice)} · Stop ${MarksyFormat.rupees(p.stopLoss)}",
        open = Open.Stock(p.symbol), value = p.ledger?.let(TipTrack::status) ?: "Waiting to buy", tone = p.ledger?.let(TipTrack::statusTone) ?: TrackTone.WARNING,
        tag = p.ledger?.direction, by = "Marksy"
    )

    // Toned as printed (two decimals), so a figure that reads 0.00% is never green or red.
    private fun tone(v: Double): TrackTone = when {
        v >= 0.005 -> TrackTone.POSITIVE
        v <= -0.005 -> TrackTone.NEGATIVE
        else -> TrackTone.NEUTRAL
    }

    private fun up(v: Double): Boolean? = when (tone(v)) {
        TrackTone.POSITIVE -> true
        TrackTone.NEGATIVE -> false
        else -> null
    }

    private fun pct(fraction: BigDecimal): Double = fraction.movePointRight(2).toDouble()

    private fun trustTone(score: Int): TrackTone = TipTrack.band(score.toDouble())

    private fun sourceName(t: LedgerTipDto): String? = AgainstIndexCopy.sourceOf(t)?.name?.takeIf { it.isNotBlank() }

    private fun seenOn(t: LedgerTipDto): LocalDate? = runCatching { OffsetDateTime.parse(t.firstSeenAt).atZoneSameInstant(IST).toLocalDate() }.getOrNull()

    // A session day comes as "2026-12-04", a zoned IST midnight, or a bare midnight ("2026-12-04T00:00:00"); all name the day.
    private fun day(iso: String): String {
        val date = runCatching { LocalDate.parse(iso) }.getOrNull() ?: sessionOf(iso)
            ?: runCatching { java.time.LocalDateTime.parse(iso).toLocalDate() }.getOrNull()
        return date?.let(MarksyFormat::day) ?: iso
    }

    // Marksy anchors a session's figures at midnight IST of its day (EPIC-335): that names the session, not a time of 00:00.
    private fun sessionOf(iso: String): LocalDate? =
        runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(IST).takeIf { it.toLocalTime() == LocalTime.MIDNIGHT }?.toLocalDate() }.getOrNull()
            ?: runCatching { LocalDate.parse(iso) }.getOrNull()

    private fun asOf(iso: String): String = sessionOf(iso)?.let { "${MarksyFormat.day(it)} session" }
        ?: runCatching { "as of " + MarksyFormat.dayTime(OffsetDateTime.parse(iso).atZoneSameInstant(IST)) }.getOrDefault(iso)

    private fun sessionDay(iso: String): LocalDate? = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(IST).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(iso).atOffset(ZoneOffset.UTC).atZoneSameInstant(IST).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()

    private fun count(n: Int, noun: String): String = "$n ${if (n == 1) noun else if (noun.endsWith("y") && !noun.endsWith("ay")) noun.dropLast(1) + "ies" else noun + "s"}"

    private fun shown(basis: String, total: Int) = basis + if (total > MAX_ROWS) " · showing $MAX_ROWS of $total" else ""

    private suspend fun myTips(repo: MarketIntelligenceRepository, status: String) = pages { c -> repo.myTips(status, c).map { it.items to it.nextCursor } }

    private suspend fun <T> pages(fetch: suspend (String?) -> MarketDataState<Pair<List<T>, String?>>): MarketDataState<List<T>> {
        val items = mutableListOf<T>()
        var cursor: String? = null
        repeat(MAX_PAGES) {
            when (val page = fetch(cursor)) {
                is MarketDataState.Loaded -> { items += page.value.first; cursor = page.value.second ?: return MarketDataState.Loaded(items) }
                is MarketDataState.Stale -> { items += page.value.first; cursor = page.value.second ?: return MarketDataState.Loaded(items) }
                is MarketDataState.Error -> return page
                MarketDataState.Empty -> return MarketDataState.Loaded(items)
                MarketDataState.Unavailable -> return MarketDataState.Unavailable
                MarketDataState.Loading -> return MarketDataState.Loading
            }
        }
        return MarketDataState.Loaded(items)
    }

    private fun <T> MarketDataState<T>.orNull(): T? = when (this) {
        is MarketDataState.Loaded -> value
        is MarketDataState.Stale -> value
        else -> null
    }
}
