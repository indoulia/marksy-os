package com.marksy.os.ask

import com.marksy.os.MarksyFormat
import com.marksy.os.market.ActivePredictionDto
import com.marksy.os.market.AgainstIndexCopy
import com.marksy.os.market.EntityScorecardDto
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
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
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
        val outcomes: ScorecardCountsDto? = null, val note: String? = null, val followUps: List<String> = emptyList(), val symbol: String? = null
    )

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
    private const val MAX_ROWS = 5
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
            has(t, "tip", "tips") && has(t, "today", "came in", "new", "latest") -> Kind.TIPS_TODAY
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
            Kind.HELP -> Answer(HELP, followUps = Prompts.filter { route(it).kind != Kind.HELP } + HOLDINGS_PROMPT)
            Kind.ADVICE -> Answer("$NO_ADVICE I can tell you what Marksy has measured: your open tips, Marksy's setups, a source's record or the tips on a stock.")
            Kind.UNKNOWN -> Answer(FALLBACK)
            Kind.SETUPS -> setups(data.repo)
            Kind.TIPS_TODAY -> tipsToday(data.repo, today)
            Kind.OPEN_TIPS -> openTips(data.repo)
            Kind.BEST_SOURCE -> bestSource(data.repo)
            Kind.MARKET -> market(data.repo)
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
        val link = Link("Open Setups", Open.Trading(TradingSetupsFilter))
        if (setups.isEmpty()) return Answer("Marksy has no setups waiting to buy right now.", link = link)
        // With cards, the text is one line the cards can't give; names and levels are in the cards.
        val engine = repo.scorecards(ScorecardEntity.ENGINE, ScorecardQuery(entity = ScorecardEntity.ENGINE)).orNull()?.items?.let(::predictionEngineCard)
        val trust = listOfNotNull(engine?.body?.trust?.trustScore?.let { Metric("Trust", "$it", trustTone(it)) })
        return Answer("Marksy has ${count(setups.size, "setup")} waiting to buy.", setups.take(MAX_ROWS).map(::setupRow), shown("From Marksy's setups in Trading", setups.size), link, trust)
    }

    private suspend fun tipsToday(repo: MarketIntelligenceRepository, today: LocalDate): Answer {
        val active = myTips(repo, "ACTIVE").let { s -> s.orNull() ?: return missing(s, "your tips") }
        val closed = myTips(repo, "CLOSED").let { s -> s.orNull() ?: return missing(s, "your tips") }
        val tips = (active + closed).map { it.tip }.filter { LedgerCalls.listed(it) && seenOn(it) == today }.distinctBy { it.tipId }.sortedByDescending { it.firstSeenAt }
        val basis = "Based on your tip record · Today"
        if (tips.isEmpty()) return Answer("No tips came in today.", basis = basis)
        return Answer("${count(tips.size, "tip")} came in today.", tips.take(MAX_ROWS).map(::tipRow), basis, Link("Open Trading", Open.Trading(TradingTipsFilter)))
    }

    private suspend fun openTips(repo: MarketIntelligenceRepository): Answer {
        val tips = myTips(repo, "ACTIVE").let { s -> s.orNull() ?: return missing(s, "your tips") }.map { it.tip }.filter(LedgerCalls::isOpen)
        val link = Link("Open Trading", Open.Trading(TradingTipsFilter))
        if (tips.isEmpty()) return Answer("You have no open tips.", link = link)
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
            if (s == MarketDataState.Empty) return Answer("None of your sources has a record yet.")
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

    private suspend fun market(repo: MarketIntelligenceRepository): Answer {
        val s = repo.overview().let { st -> st.orNull() ?: return missing(st, "Marksy's market summary") }
        if (s.indexes.isEmpty() && s.topGainers.isEmpty() && s.topLosers.isEmpty()) return Answer("Marksy's market summary has no figures right now.")
        val lead = s.indexes.firstOrNull()
        val text = when {
            lead == null -> "Today's biggest movers."
            tone(lead.changePct) == TrackTone.NEUTRAL -> "${lead.name} is unchanged."
            else -> "${lead.name} is ${if (lead.changePct > 0) "up" else "down"} ${MarksyFormat.percent(abs(lead.changePct), signed = false)}."
        }
        val indexes = s.indexes.take(3).map { Metric("${it.name} ${MarksyFormat.number(it.value)}", MarksyFormat.percent(it.changePct), tone(it.changePct), up(it.changePct)) }
        val sectors = (s.sectorLeaders.take(2) + s.sectorLaggards.take(2)).map { Bar(it.sector, it.averageChangePct, MarksyFormat.percent(it.averageChangePct), tone(it.averageChangePct)) }
        val rows = (s.topGainers.take(3) + s.topLosers.take(3)).map { m ->
            Row(m.symbol, open = Open.Stock(m.symbol), value = MarksyFormat.percent(m.changePercent), tone = tone(m.changePercent),
                by = listOfNotNull(m.name.takeIf { it.isNotBlank() && it != m.symbol }, m.price?.let(MarksyFormat::rupees)).joinToString(" · "))
        }
        return Answer(text, rows, "Marksy's market summary · as of ${asOf(s.asOf)}", Link("Open Market", Open.Market), indexes, sectors)
    }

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
            a.realisedPnl.toDouble().takeIf { holdings.isEmpty() }?.let { Metric("Realised", MarksyFormat.signedRupees(it), tone(it), up(it)) },
            a.unrealisedPnl.toDouble().takeIf { holdings.isEmpty() }?.let { Metric("Unrealised", MarksyFormat.signedRupees(it), tone(it), up(it)) }
        )
        val rows = holdings.sortedByDescending { it.marketValue }.take(MAX_ROWS).map { h ->
            val pnl = h.unrealisedPnl.toDouble()
            Row(h.symbol, open = Open.Stock(h.symbol), value = MarksyFormat.signedRupees(pnl), tone = tone(pnl),
                by = "${h.quantity} shares · average ${MarksyFormat.rupees(h.averageCost.toDouble())}")
        }
        return Answer("Your practice portfolio is worth ${MarksyFormat.rupees(total)}.", rows, "Practice money, not real", Link("Open Practice", Open.Practice), metrics)
    }

    private fun holdings(snapshot: HoldingsSnapshot?): Answer {
        val link = Link("Open Portfolio", Open.Holdings)
        val held = snapshot?.holdings.orEmpty()
        if (snapshot == null || held.isEmpty()) return Answer("No Upstox holdings are in the app yet. Connect Upstox in Settings to see them here.", link = link)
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
            if (s == MarketDataState.Empty) return Answer("Marksy has no strategies listed yet.")
            s.orNull() ?: return missing(s, "Marksy's strategies")
        }
        return Answer("Marksy has ${count(list.size, "strategy")} on paper.", list.take(MAX_ROWS).map(::strategyRow), "Paper results after costs", Link("Open Strategies", Open.Strategies))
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
        val net = r.netPct ?: return Answer("${s.label} (${s.statusText}): no paper days yet.", basis = "Paper results after costs", link = link)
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

    private fun missing(state: MarketDataState<*>, what: String) = Answer(
        when (state) {
            MarketDataState.Unavailable -> "Marksy is not connected, so I can't see $what. Sign in to your Marksy account in Settings."
            is MarketDataState.Error -> "I can't see $what right now: ${state.message.trimEnd('.')}."
            else -> "I can't see $what right now."
        }
    )

    private fun notFound(subject: String) = Answer("I couldn't find \"$subject\" in your tips, sources, strategies or Marksy's stock data. $FALLBACK")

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

    private fun day(iso: String): String = runCatching { MarksyFormat.day(LocalDate.parse(iso)) }.getOrDefault(iso)

    private fun asOf(iso: String): String = runCatching { MarksyFormat.dayTime(OffsetDateTime.parse(iso).atZoneSameInstant(IST)) }
        .recoverCatching { MarksyFormat.day(LocalDate.parse(iso)) }.getOrDefault(iso)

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
