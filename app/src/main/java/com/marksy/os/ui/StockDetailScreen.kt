package com.marksy.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.MarksyFormat
import com.marksy.os.market.InstrumentLifecycleDto
import com.marksy.os.market.LedgerCalls
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.TrackedTip
import com.marksy.os.market.TrackedTips
import com.marksy.os.upstox.Candle
import com.marksy.os.upstox.ChartRange
import com.marksy.os.upstox.DepthLevel
import com.marksy.os.upstox.UpstoxQuote

/** Upstox data for the page; [candles] null means still loading, [note] explains missing live data. */
data class StockLive(
    val quote: UpstoxQuote? = null,
    val candles: List<Candle>? = null,
    val yearRange: Pair<Double, Double>? = null,
    val returns: Map<String, Double> = emptyMap(),
    val averageVolume: Long? = null,
    val isin: String? = null,
    val note: String? = null,
    val streaming: Boolean = false,
    val daily: List<Candle> = emptyList(),
    val key: String? = null,
    val monthly: List<Candle> = emptyList(),
    val index: List<Candle> = emptyList()
)

@Composable
fun StockDetailScreen(
    state: MarketDataState<InstrumentLifecycleDto>,
    padding: PaddingValues,
    symbol: String? = null,
    live: StockLive = StockLive(),
    range: ChartRange = ChartRange.D1,
    onRangeSelected: (ChartRange) -> Unit = {},
    minutes: Int? = null,
    onMinutesSelected: (Int?) -> Unit = {},
    mentions: List<com.marksy.os.data.local.NotificationEventEntity> = emptyList(),
    onEventSelected: (com.marksy.os.data.local.NotificationEventEntity) -> Unit = {},
    fundamentals: StockFundamentals = StockFundamentals(),
    onOpenSymbol: (String) -> Unit = {},
    analysis: org.json.JSONObject? = null,
    onOpenTip: (String) -> Unit = {},
    followed: Set<com.marksy.os.market.FollowKey>? = null,
    onToggleFollow: ((com.marksy.os.market.FollowKey, String, Boolean) -> Unit)? = null,
    repository: com.marksy.os.market.MarketIntelligenceRepository? = null,
    onOpenScreen: ((String) -> Unit)? = null
) {
    val instrument = (state as? MarketDataState.Loaded)?.value ?: (state as? MarketDataState.Stale)?.value
    val inScreens by produceState<com.marksy.os.market.SymbolScreensDto?>(null, symbol, repository) {
        value = null
        value = symbol?.let { s -> (repository?.screensFor(s) as? MarketDataState.Loaded)?.value }
    }
    // A new symbol (e.g. a tapped peer) opens at its header, not at the previous stock's scroll position.
    val listState = rememberSaveable(symbol, saver = LazyListState.Saver) { LazyListState() }
    // Three floating buttons here (search, alerts, trade), so the last card scrolls clear of all three.
    MarksyList(state = listState, modifier = Modifier.background(MarksyTheme.Background), bottom = oneHandStackBottomPadding(3)) {
        // One sector for the header and About (phone test 2026-12-05: "Energy" above, "Refineries" below).
        val sector = com.marksy.os.upstox.UpstoxFundamentals.sector(instrument?.sector, fundamentals.profile?.sector)
        item { PriceHeader(instrument, symbol, live, sector) }
        // Channels are listed only with a call here, but every engine is, so an engine-only box needs a tip.
        val calls = instrument?.calls?.takeIf { c -> c.engines.any { it.tips.isNotEmpty() } || c.channels.isNotEmpty() }
        calls?.let { c -> item(key = "calls") { CallsBox(c, live.quote?.lastPrice, analysis, onOpenTip, followed, onToggleFollow) } }
        (instrument?.symbol ?: symbol)?.let { s ->
            item(key = "test-this") { RecordAndTestThis(s, instrument?.companyName, remember(instrument) { TrackedTips.of(instrument?.calls) }, repository) }
        }
        live.note?.let { note -> item { Text(note, color = MarksyTheme.TextMuted, style = MarksyType.Meta) } }
        val levels = LedgerCalls.chartLevels(LedgerCalls.leadingMarksyCall(instrument?.calls))
        if (live.quote != null || live.candles != null) item { ChartCard(live, range, onRangeSelected, levels, minutes, onMinutesSelected) }
        live.quote?.let { q ->
            item { StatsCard(q, live) }
            item { TechnicalCard(live.daily, q.lastPrice) }
            if (live.monthly.size >= 13) item { SeasonalityCard(live.monthly, symbol ?: instrument?.symbol.orEmpty()) }
            // After the close the book is empty on one side and read "0% buyers / 100% sellers" (phone test 2026-12-05).
            if ((q.bids.isNotEmpty() || q.asks.isNotEmpty()) && com.marksy.os.upstox.UpstoxFeed.isMarketOpen()) item { DepthCard(q) }
        }
        live.key?.let { k -> item(key = "fno-$k") { DerivativesCard(k) } }
        inScreens?.takeIf { it.screens.isNotEmpty() }?.let { s -> item(key = "in-screens") { InScreensCard(s, onOpenScreen) } }
        fundamentalsContent(fundamentals, live.quote?.lastPrice, onOpenSymbol, sector)
        if (mentions.isNotEmpty()) {
            item { SectionLabel("In your notifications") }
            items(mentions.take(5), key = { "mention-${it.id}" }) { e ->
                MarksyRowCard(onClick = { onEventSelected(e) }) {
                    Text(e.title.ifBlank { e.sourceName }, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(e.body, color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 2)
                    Text("${e.sourceName} · ${MarksyFormat.dayTime(at(e.postedAt))}", color = MarksyTheme.TextMuted, style = MarksyType.Caption)
                }
            }
        }
    }
}

/** Where the Probability gauge was: the measured record of the source behind the stock's tracked tip, its "Why this score?" and Test this. */
@Composable
private fun RecordAndTestThis(symbol: String, companyName: String?, tracked: TrackedTip?, repository: com.marksy.os.market.MarketIntelligenceRepository?) {
    val line = tracked?.let(TrackedTips::recordLine)
    val test = TestThisRequest(symbol, companyName, tracked?.tip?.tipId)
    if (tracked == null || line == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TestThisButton(test) }
        return
    }
    var why by remember { mutableStateOf(false) }
    if (why && repository != null) WhyScoreSheetFor(repository, tracked.source, tracked.engine) { why = false }
    MarksyRowCard {
        Text(line, color = MarksyTheme.TextPrimary, style = MarksyType.Small)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (repository != null) MarksyButton("Why this score?", onClick = { why = true }, style = MarksyButtonStyle.Text)
            Spacer(Modifier.weight(1f))
            TestThisButton(test)
        }
    }
}

@Composable
private fun PriceHeader(instrument: InstrumentLifecycleDto?, symbol: String?, live: StockLive, sector: String?) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(instrument?.companyName ?: symbol ?: instrument?.symbol.orEmpty(), color = MarksyTheme.TextPrimary, style = MarksyType.Heading, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
            (instrument?.symbol ?: symbol)?.let { WatchlistButton(it, Modifier.padding(start = MarksySpace.Tight)) }
        }
        Text(listOfNotNull(instrument?.symbol ?: symbol, instrument?.exchange?.ifBlank { null }, sector, live.isin?.let { "ISIN $it" }).joinToString(" · "), color = MarksyTheme.TextSecondary, style = MarksyType.Small)
        val q = live.quote
        val price = q?.lastPrice ?: instrument?.market?.lastClosePrice
        if (price != null) Row(Modifier.padding(top = MarksySpace.Inner), verticalAlignment = Alignment.Bottom) {
            Text(MarksyFormat.rupees(price), color = MarksyTheme.TextPrimary, style = MarksyType.Display, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(MarksySpace.Gap))
            val change = q?.change
            val pct = q?.changePct
            if (change != null && pct != null) {
                Text(
                    "${if (change >= 0) "+" else ""}${money(change)} (${MarksyFormat.percent(pct)})",
                    color = if (change >= 0) MarksyTheme.Positive else MarksyTheme.Negative, style = MarksyType.Subhead, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = MarksySpace.Tight)
                )
            } else if (q == null) {
                Text("last close", color = MarksyTheme.TextMuted, style = MarksyType.Small, modifier = Modifier.padding(bottom = MarksySpace.Tight))
            }
            Spacer(Modifier.weight(1f))
            if (live.streaming) MarksyBadge("LIVE", MarksyTheme.Positive, MarksyTheme.BadgeTradingBg, Modifier.padding(bottom = MarksySpace.Tight))
        }
        q?.lastTradeTime?.let { Text("Last trade ${MarksyFormat.dayTime(at(it))}", color = MarksyTheme.TextMuted, style = MarksyType.Caption) }
    }
}

@Composable
private fun ChartCard(
    live: StockLive, range: ChartRange, onRangeSelected: (ChartRange) -> Unit, levels: List<Pair<String, Double>> = emptyList(),
    minutes: Int? = null, onMinutesSelected: (Int?) -> Unit = {}
) {
    val prefs = rememberChartPrefs()
    var tuning by remember { mutableStateOf(false) }
    if (tuning) ChartSettingsDialog(prefs, range, minutes ?: range.defaultMinutes, onMinutesSelected) { tuning = false }
    MarksyCard {
        val candles = live.candles
        var selected by remember(candles) { mutableStateOf<Int?>(null) }
        val pick = selected?.let { candles?.getOrNull(it) }
        // 1D is measured from the previous close, as brokers show it; longer ranges from the range's first open.
        val base = if (range == ChartRange.D1) live.quote?.prevClose ?: candles?.firstOrNull()?.open else candles?.firstOrNull()?.open
        val last = candles?.lastOrNull()?.close
        fun change(v: Double?) = v?.let { base?.takeIf { it > 0 }?.let { b -> (v - b) / b * 100 } }
        val overall = if (range == ChartRange.D1 && live.quote?.changePct != null) live.quote.changePct else change(last)
        val pct = if (pick != null) change(pick.close) else overall
        fun tintOf(v: Double?) = if ((v ?: live.quote?.change ?: 0.0) >= 0) MarksyTheme.Positive else MarksyTheme.Negative
        val tint = tintOf(pct)
        fun day(ms: Long) = MarksyFormat.day(at(ms).toLocalDate())
        // After hours the intraday feed can be empty and history may lag a session; say which day the chart is.
        val session = candles?.lastOrNull()?.time?.let { day(it) }
        val stale = range == ChartRange.D1 && session != null && live.quote?.lastTradeTime?.let { day(it) } != session
        run {
            val headline = when {
                pick != null -> "${MarksyFormat.rupees(pick.close)}  " + (pct?.let { MarksyFormat.percent(it) } ?: "")
                pct != null -> "${MarksyFormat.percent(pct)} ${when (range) { ChartRange.D1 -> "today"; ChartRange.MAX -> "all time"; else -> "in ${range.label}" }}"
                else -> ""
            }
            MarksyCardHeader(headline, titleColor = tint, trailing = {
                ChartIconButton(if (prefs.candles) Icons.Default.CandlestickChart else Icons.Default.ShowChart, if (prefs.candles) "Show line" else "Show candles") { prefs.candles = !prefs.candles }
                ChartIconButton(Icons.Default.Tune, "Indicators and interval", active = prefs.overlays.isNotEmpty()) { tuning = true }
            })
        }
        val detail = when {
            pick != null && prefs.candles -> "${ChartAxis.readout(range, pick.time)} · O ${money(pick.open)} H ${money(pick.high)} L ${money(pick.low)} C ${money(pick.close)} · Vol ${compact(pick.volume)}"
            pick != null -> "${ChartAxis.readout(range, pick.time)} · H ${money(pick.high)} · L ${money(pick.low)} · Vol ${compact(pick.volume)}"
            !candles.isNullOrEmpty() -> listOfNotNull(if (stale) "$session session" else null, "Low ${MarksyFormat.rupees(candles.minOf { it.low })} · High ${MarksyFormat.rupees(candles.maxOf { it.high })}").joinToString(" · ")
            else -> ""
        }
        Text(detail, color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val overlays = remember(candles, prefs.overlays, range) { candles?.let { chartOverlays(it, prefs.overlays, range) }.orEmpty() }
        if (overlays.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            overlays.distinctBy { it.label }.forEach { o -> Text(o.label, color = o.color, style = MarksyType.Caption, fontWeight = FontWeight.SemiBold) }
        }
        Box(Modifier.fillMaxWidth().height(if (prefs.volume) MarksySize.ChartTall else MarksySize.Chart), contentAlignment = Alignment.Center) {
            when {
                candles == null -> MarksyLoader("Loading chart…")
                candles.size < 2 -> Text("No chart data for ${range.label}", color = MarksyTheme.TextMuted, style = MarksyType.Small)
                else -> PriceChart(
                    candles, range, tintOf(overall), reference = live.quote?.prevClose?.takeIf { range == ChartRange.D1 }, selected = selected, onSelect = { selected = it },
                    levels = levels, candleMode = prefs.candles, overlays = overlays, showVolume = prefs.volume
                )
            }
        }
        // Ranges sit under the chart, as on Upstox and Groww, so the header keeps room for the move.
        MarksySegmented(
            ChartRange.entries.map { it.label }, range.label, { l -> ChartRange.entries.first { it.label == l }.let(onRangeSelected) },
            Modifier.fillMaxWidth(), segmentPadding = MarksySpace.Hair  // eight ranges: "MAX" was cut to "MA" (phone test 2026-12-05)
        )
    }
}

@Composable
private fun ChartIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) =
    MarksyIconButton(icon, label, onClick, raised = true, active = active)

@Composable
private fun StatsCard(q: UpstoxQuote, live: StockLive) {
    val year = live.yearRange
    val stats = listOf(
        "Open" to q.open?.let(::money), "Prev. close" to q.prevClose?.let(::money), "Avg. price" to q.averagePrice?.let(::money),
        "Day high" to q.high?.let(::money), "Day low" to q.low?.let(::money), "Volume" to q.volume?.let(::compact),
        "52W high" to year?.second?.let(::money), "52W low" to year?.first?.let(::money),
        "From 52W high" to year?.second?.takeIf { it > 0 }?.let { MarksyFormat.percent((q.lastPrice - it) / it * 100, 1) },
        "Upper circuit" to q.upperCircuit?.let(::money), "Lower circuit" to q.lowerCircuit?.let(::money),
        "Traded value" to q.volume?.let { v -> q.averagePrice?.let { "₹" + compact(Math.round(v * it)) } },
        "Avg. vol. (20D)" to live.averageVolume?.let(::compact),
        "Vol. vs 20D" to q.volume?.let { v -> live.averageVolume?.takeIf { it > 0 }?.let { MarksyFormat.number(v.toDouble() / it, 1) + "×" } },
        "ATR (14)" to com.marksy.os.upstox.Technicals.atr(live.daily)?.let(::money),
        "Volatility (1Y)" to com.marksy.os.upstox.Technicals.volatility(live.daily)?.let { MarksyFormat.percent(it, 1, signed = false) },
        "Beta (NIFTY 50)" to com.marksy.os.upstox.Technicals.beta(live.daily, live.index, java.time.ZoneId.of("Asia/Kolkata"))?.let(::money)
    ).filter { it.second != null }
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)) {
        val zone = java.time.ZoneId.of("Asia/Kolkata")
        val long = remember(live.monthly, q.lastPrice) { com.marksy.os.upstox.Seasonality.longReturns(live.monthly, q.lastPrice, zone) }
        val returns = listOf("1W", "1M", "3M", "6M", "YTD", "1Y", "3Y", "5Y", "10Y").mapNotNull { k -> (live.returns[k] ?: long[k])?.let { k to it } }
        stats.chunked(3).forEach { row ->
            MarksyStatRow {
                row.forEach { (label, value) -> MarksyStat(label, value!!, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        MarksyCard {
        if (returns.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gutter)) {
            returns.forEach { (label, raw) ->
                val pct = if (kotlin.math.abs(raw) < .05) 0.0 else raw
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = MarksyTheme.TextMuted, style = MarksyType.Caption)
                    Text(MarksyFormat.percent(pct, 1), color = if (pct >= 0) MarksyTheme.Positive else MarksyTheme.Negative, style = MarksyType.Body, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (q.low != null && q.high != null) RangeBar("Day range", q.low, q.high, q.lastPrice)
        year?.let { (lo, hi) -> RangeBar("52-week range", lo, hi, q.lastPrice) }
        com.marksy.os.upstox.Seasonality.allTime(live.monthly)?.let { (lo, hi) ->
            fun month(ms: Long) = MarksyFormat.shortMonth(at(ms))
            RangeBar("All-time range (since ${month(live.monthly.first().time)})", lo.first, hi.first, q.lastPrice)
            Text("Low in ${month(lo.second)} · high in ${month(hi.second)}", color = MarksyTheme.TextMuted, style = MarksyType.Caption)
        }
        VolumeTrend(live.daily, live.averageVolume)
        }
    }
}

/** The last seven sessions' volume against the 20-day average. */
@Composable
private fun VolumeTrend(daily: List<Candle>, average: Long?) {
    val days = daily.takeLast(7).takeIf { it.size >= 2 } ?: return
    val peak = (days.maxOf { it.volume }.toDouble()).coerceAtLeast(average?.toDouble() ?: 0.0).takeIf { it > 0 } ?: return
    Column(Modifier.fillMaxWidth()) {
        Row {
            Text("Volume trend", color = MarksyTheme.TextMuted, style = MarksyType.Meta, modifier = Modifier.weight(1f))
            average?.let { Text("20D avg ${compact(it)}", color = MarksyTheme.TextMuted, style = MarksyType.Caption) }
        }
        Row(Modifier.fillMaxWidth().height(MarksySize.BarChart).padding(top = MarksySpace.Tight), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalAlignment = Alignment.Bottom) {
            days.forEach { c ->
                val above = average != null && c.volume > average
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Text(if (c.volume >= 10_000_000) MarksyFormat.number(c.volume / 1e7, 1) + "Cr" else if (c.volume >= 100_000) "${c.volume / 100_000}L" else count(c.volume), color = MarksyTheme.TextSecondary, style = MarksyType.Caption, maxLines = 1)
                    Box(Modifier.fillMaxWidth(.7f).fillMaxHeight((c.volume / peak * .6).toFloat().coerceAtLeast(.02f)).clip(MarksyShape.BarTop)
                        .background(if (above) MarksyTheme.Positive.copy(alpha = MarksyAlpha.Strong) else MarksyTheme.TextMuted.copy(alpha = MarksyAlpha.Half)))
                    Text(MarksyFormat.day(at(c.time).toLocalDate()), color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun RangeBar(label: String, low: Double, high: Double, price: Double) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, color = MarksyTheme.TextMuted, style = MarksyType.Meta)
        val at = if (high > low) ((price - low) / (high - low)).coerceIn(0.0, 1.0).toFloat() else .5f
        Canvas(Modifier.fillMaxWidth().height(MarksySize.Strip)) {
            val mid = size.height / 2
            drawLine(MarksyTheme.Divider, Offset(0f, mid), Offset(size.width, mid), MarksyDraw.Track.toPx(), StrokeCap.Round)
            drawLine(MarksyTheme.PrimaryEmerald, Offset(0f, mid), Offset(size.width * at, mid), MarksyDraw.Track.toPx(), StrokeCap.Round)
            drawCircle(MarksyTheme.TextPrimary, MarksyDraw.Marker.toPx(), Offset(size.width * at, mid))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(MarksyFormat.rupees(low), color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
            Text(MarksyFormat.rupees(high), color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
        }
    }
}

@Composable
private fun DepthCard(q: UpstoxQuote) {
    MarksyCard {
        MarksyCardHeader("Market depth")
        val deepest = (q.bids + q.asks).take(10).maxOfOrNull { it.quantity }?.takeIf { it > 0 } ?: 1L
        Row(Modifier.fillMaxWidth()) {
            DepthSide("Buy", q.bids, MarksyTheme.Positive, sell = false, deepest, Modifier.weight(1f))
            Spacer(Modifier.width(MarksySpace.Gap))
            DepthSide("Sell", q.asks, MarksyTheme.Negative, sell = true, deepest, Modifier.weight(1f))
        }
        val buy = q.totalBuyQty
        val sell = q.totalSellQty
        if (buy != null && sell != null && buy + sell > 0) {
            Row(Modifier.fillMaxWidth()) {
                Text("Total", color = MarksyTheme.TextSecondary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(count(buy), color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(MarksySpace.ListGap))
                Text(count(sell), color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("Total", color = MarksyTheme.TextSecondary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold)
            }
            val share = buy.toFloat() / (buy + sell)
            Row(Modifier.fillMaxWidth().height(MarksySize.Bar).clip(MarksyShape.Badge)) {
                Box(Modifier.weight(share.coerceAtLeast(.01f)).fillMaxHeight().background(MarksyTheme.Positive))
                Box(Modifier.weight((1 - share).coerceAtLeast(.01f)).fillMaxHeight().background(MarksyTheme.Negative))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${Math.round(share * 100)}% buyers", color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
                Text("${100 - Math.round(share * 100)}% sellers", color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
            }
        }
    }
}

/** One side of the book, mirrored like a broker's: Qty · Orders · Price for buys, Price · Orders · Qty for sells. */
@Composable
private fun DepthSide(title: String, levels: List<DepthLevel>, tint: Color, sell: Boolean, deepest: Long, modifier: Modifier) {
    @Composable
    fun RowScope.cells(qty: String, orders: String, price: String, qtyColor: Color, priceColor: Color, style: TextStyle) {
        val first = if (sell) price to priceColor else qty to qtyColor
        val last = if (sell) qty to qtyColor else price to priceColor
        Text(first.first, color = first.second, style = style, modifier = Modifier.weight(1f))
        Text(orders, color = MarksyTheme.TextMuted, style = style, modifier = Modifier.weight(.6f), textAlign = TextAlign.Center)
        Text(last.first, color = last.second, style = style, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
    Column(modifier) {
        Text(title, color = tint, style = MarksyType.Small, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().padding(top = MarksySpace.Hair, bottom = MarksySpace.Hair)) { cells("Qty", "Orders", "Price", MarksyTheme.TextMuted, MarksyTheme.TextMuted, MarksyType.Caption) }
        Box(Modifier.fillMaxWidth().height(MarksySpace.Border).background(tint.copy(alpha = MarksyAlpha.Half)))
        levels.take(5).forEach { l ->
            Box(Modifier.fillMaxWidth().padding(top = MarksySpace.Tight).height(MarksySize.TableRow), contentAlignment = Alignment.CenterStart) {
                // The bar grows from the centre of the book, so the two sides read against each other.
                Box(
                    Modifier.align(if (sell) Alignment.CenterStart else Alignment.CenterEnd)
                        .fillMaxWidth((l.quantity.toFloat() / deepest).coerceIn(0f, 1f)).fillMaxHeight().background(tint.copy(alpha = MarksyAlpha.Wash))
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    cells(count(l.quantity), l.orders.toString(), money(l.price), MarksyTheme.TextPrimary, tint, MarksyType.Small)
                }
            }
        }
    }
}

/** Indian grouping, two decimals: 1234567.5 -> "12,34,567.50". */
internal fun money(v: Double): String = (if (v < 0) MarksyFormat.MINUS else "") + MarksyFormat.number(v)

internal fun count(v: Long): String = MarksyFormat.number(v.toDouble(), 0)

private fun at(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())

/** Indian units for big counts: 13138735 -> "1.31 Cr", 452000 -> "4.52 L". */
internal fun compact(v: Long): String = when {
    v >= 10_000_000 -> money(v / 1e7) + " Cr"
    v >= 100_000 -> money(v / 1e5) + " L"
    else -> count(v)
}
