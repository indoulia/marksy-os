package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.marksy.os.EmptyState
import com.marksy.os.MarksyFormat
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeCopy
import com.marksy.os.market.PracticeFollowDto
import com.marksy.os.market.PracticeHoldingDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.practice.PracticeBook
import com.marksy.os.practice.PracticeHoldingLine
import com.marksy.os.practice.PracticeSession
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

private const val SIGN_IN = "Sign in to your Marksy account in Settings to use practice money."

/** The practice account and holdings, valued live where the user's own Upstox feed streams; [failure] in plain words. */
internal class PracticeLoad(val book: PracticeBook?, val failure: String?, val loading: Boolean)

@Composable
internal fun rememberPracticeBook(repository: MarketIntelligenceRepository, version: Int): PracticeLoad {
    var account by remember { mutableStateOf<MarketDataState<PracticeAccountDto>>(MarketDataState.Loading) }
    var holdings by remember { mutableStateOf<MarketDataState<List<PracticeHoldingDto>>>(MarketDataState.Loading) }
    LaunchedEffect(repository, version) {
        val a = repository.practiceAccount()
        holdings = if (a is MarketDataState.Loaded) repository.practiceHoldings() else MarketDataState.Loading
        account = a
    }
    val held = (holdings as? MarketDataState.Loaded)?.value
    val quotes = rememberUpstoxQuotes(remember(held) { held.orEmpty().map { it.symbol } })
    val feed = rememberFeedFreshness()
    val today = LocalDate.now(PracticeSession.IST)
    val loaded = (account as? MarketDataState.Loaded)?.value
    val book = remember(loaded, held, quotes, feed, today) {
        if (loaded == null || held == null) null
        else PracticeBook.of(loaded, held, quotes.filterValues { CallPrice.streaming(it, feed, today) && it.lastPrice.isFinite() && it.lastPrice > 0 }.mapValues { BigDecimal.valueOf(it.value.lastPrice) })
    }
    val failure = listOf(account, holdings).firstNotNullOfOrNull { s ->
        when (s) { is MarketDataState.Error -> s.message; MarketDataState.Unavailable -> SIGN_IN; else -> null }
    }
    return PracticeLoad(book, failure, book == null && failure == null)
}

/** Home's Practice card: value and gain or loss; tap opens the practice portfolio. */
@Composable
internal fun PracticeHomeCard(repository: MarketIntelligenceRepository, onOpen: () -> Unit) {
    val load = rememberPracticeBook(repository, 0)
    MarksyCard(onClick = onOpen, onClickLabel = "Open practice portfolio") {
        MarksyCardHeader("Practice ›")
        val book = load.book
        when {
            book != null -> {
                Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    Text(MarksyFormat.rupees(book.total.toDouble()), color = MarksyTheme.TextPrimary, style = MarksyType.Display, maxLines = 1, modifier = Modifier.alignByBaseline())
                    Text(gainText(book), color = tone(book.pnl), style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.alignByBaseline())
                }
                Text("Started with ${MarksyFormat.rupees(book.account.startingCash.toDouble(), 0)}", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
            }
            load.failure != null -> Text(load.failure, color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            else -> MarksyInlineLoader("Loading practice money…")
        }
    }
}

/** Practice portfolio: value, cash, gain or loss, holdings (tap for Sell), orders (pending ones cancellable), and reset. */
@Composable
internal fun PracticePortfolioScreen(repository: MarketIntelligenceRepository, padding: PaddingValues) {
    var version by remember { mutableIntStateOf(0) }
    val load = rememberPracticeBook(repository, version)
    val notice = rememberNotice()
    val scope = rememberCoroutineScope()
    val orders = remember { mutableStateListOf<PracticeOrderDto>() }
    var cursor by remember { mutableStateOf<String?>(null) }
    var ordersFailure by remember { mutableStateOf<String?>(null) }
    var ordersLoading by remember { mutableStateOf(true) }
    LaunchedEffect(version) {
        ordersLoading = true
        when (val page = repository.practiceOrders()) {
            is MarketDataState.Loaded -> { orders.clear(); orders.addAll(page.value.items); cursor = page.value.nextCursor; ordersFailure = null }
            is MarketDataState.Error -> ordersFailure = page.message
            MarketDataState.Unavailable -> ordersFailure = SIGN_IN
            else -> Unit
        }
        ordersLoading = false
    }
    var followed by remember { mutableStateOf<List<PracticeFollowDto>>(emptyList()) }
    // A server without follows just shows none.
    LaunchedEffect(version) { followed = (repository.practiceFollows() as? MarketDataState.Loaded)?.value.orEmpty() }
    var openFollow by remember { mutableStateOf<String?>(null) }
    var selling by remember { mutableStateOf<TradeIntent?>(null) }
    selling?.let { PracticeTicketSheet(it) { selling = null; version++ } }
    var open by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    val book = load.book

    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        when {
            book == null && load.failure != null -> item {
                Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    EmptyState(load.failure, when (load.failure) {
                        PracticeCopy.NOT_AVAILABLE -> "Practice money will show here once Marksy turns it on."
                        SIGN_IN -> "Practice money is kept with your Marksy account."
                        else -> "Check your connection, then try again."
                    })
                    if (load.failure != PracticeCopy.NOT_AVAILABLE && load.failure != SIGN_IN) MarksyButton("Try again", { version++ }, Modifier.fillMaxWidth(), style = MarksyButtonStyle.Text)
                }
            }
            book == null -> item { MarksyLoader("Loading practice money…") }
            else -> {
                item { Summary(book) }
                item { SectionLabel("Holdings", count = book.holdings.size) }
                if (book.holdings.isEmpty()) item { InlineEmpty("No practice shares yet. Buy from any tip or stock page.") }
                items(book.holdings, key = { "h-" + it.holding.symbol }) { line ->
                    HoldingRow(line, open == line.holding.symbol, onToggle = { open = if (open == line.holding.symbol) null else line.holding.symbol }) {
                        selling = TradeIntent(line.holding.symbol, TradeSide.SELL, line.price?.toDouble())
                    }
                }
                if (followed.isNotEmpty()) {
                    item { SectionLabel("Followed strategies", count = followed.count { it.active }) }
                    items(followed, key = { "f-" + it.followId }) { f ->
                        FollowedStrategyRow(f, openFollow == f.followId) { openFollow = if (openFollow == f.followId) null else f.followId }
                    }
                }
                item { SectionLabel("Your orders") }
                ordersFailure?.let { f -> item { InlineEmpty(f) } }
                if (orders.isEmpty() && ordersFailure == null) item { if (ordersLoading) MarksyInlineLoader("Loading orders…") else InlineEmpty("No practice orders yet.") }
                items(orders, key = { "o-" + it.orderId }) { o ->
                    OrderRow(o) {
                        scope.launch {
                            when (val r = repository.cancelPracticeOrder(o.orderId)) {
                                is MarketDataState.Loaded -> { notice("Order cancelled"); version++ }
                                is MarketDataState.Error -> notice(r.message)
                                else -> notice(PracticeCopy.UNREACHABLE)
                            }
                        }
                    }
                }
                cursor?.let { next ->
                    item {
                        MarksyButton("More orders", {
                            scope.launch {
                                when (val page = repository.practiceOrders(next)) {
                                    is MarketDataState.Loaded -> { orders.addAll(page.value.items.filter { n -> orders.none { it.orderId == n.orderId } }); cursor = page.value.nextCursor }
                                    is MarketDataState.Error -> notice(page.message)
                                    else -> notice(PracticeCopy.UNREACHABLE)
                                }
                            }
                        }, Modifier.fillMaxWidth(), style = MarksyButtonStyle.Text)
                    }
                }
                item { MarksyButton("Reset practice account", { confirmReset = true }, Modifier.fillMaxWidth(), style = MarksyButtonStyle.Outlined, color = MarksyTheme.Negative) }
            }
        }
    }
    if (confirmReset) {
        val start = MarksyFormat.rupees((book?.account?.startingCash ?: BigDecimal("100000")).toDouble(), 0)
        MarksyDialog(
            onDismissRequest = { if (!resetting) confirmReset = false },
            title = { Text("Reset practice account?", color = MarksyTheme.TextPrimary) },
            text = { Text("Practice money goes back to $start. Your practice holdings, orders and followed strategies are cleared.", color = MarksyTheme.TextSecondary) },
            confirmButton = {
                MarksyButton("Reset", {
                    resetting = true
                    scope.launch {
                        when (val r = repository.resetPractice()) {
                            is MarketDataState.Loaded -> { notice("Practice money reset to ${MarksyFormat.rupees(r.value.startingCash.toDouble(), 0)}"); version++ }
                            is MarketDataState.Error -> notice(r.message)
                            MarketDataState.Unavailable -> notice(SIGN_IN)
                            else -> notice(PracticeCopy.UNREACHABLE)
                        }
                        resetting = false; confirmReset = false
                    }
                }, style = MarksyButtonStyle.Text, color = MarksyTheme.Negative, enabled = !resetting)
            },
            dismissButton = { MarksyButton("Cancel", { confirmReset = false }, style = MarksyButtonStyle.Text, color = MarksyTheme.TextSecondary, enabled = !resetting) }
        )
    }
}

@Composable
private fun Summary(book: PracticeBook) {
    val a = book.account
    MarksyCard {
        Text("Practice value · started with ${MarksyFormat.rupees(a.startingCash.toDouble(), 0)}".uppercase(), color = MarksyTheme.TextMuted, style = MarksyType.Label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(MarksyFormat.rupees(book.total.toDouble()), color = MarksyTheme.TextPrimary, style = MarksyType.Display)
            if (book.live) MarksyBadge("LIVE", MarksyTheme.OnAccent, MarksyTheme.PrimaryEmerald)
        }
        Text(gainText(book), color = tone(book.pnl), style = MarksyType.Small, fontWeight = FontWeight.SemiBold)
        Text(
            "Cash left ${MarksyFormat.rupees(a.cash.toDouble())} · Holdings ${MarksyFormat.rupees((book.total - a.cash).toDouble())}",
            color = MarksyTheme.TextSecondary, style = MarksyType.Small
        )
        if (a.pendingOrders > 0) Text(
            "${a.pendingOrders} order${if (a.pendingOrders == 1) "" else "s"} waiting for a price · ${MarksyFormat.rupees(a.reservedCash.toDouble())} set aside",
            color = MarksyTheme.TextMuted, style = MarksyType.Meta
        )
        if (a.followedCash.signum() > 0) Text(
            "${MarksyFormat.rupees(a.followedCash.toDouble())} set aside for followed strategies",
            color = MarksyTheme.TextMuted, style = MarksyType.Meta
        )
    }
}

@Composable
private fun HoldingRow(line: PracticeHoldingLine, open: Boolean, onToggle: () -> Unit, onSell: () -> Unit) {
    val h = line.holding
    MarksyRowCard(onClick = onToggle, onClickLabel = "Show or hide Sell") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(h.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, modifier = Modifier.weight(1f))
            Text(priceText(line), color = MarksyTheme.TextPrimary, style = MarksyType.Body)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${h.quantity} share${if (h.quantity == 1) "" else "s"} · avg ${MarksyFormat.rupees(h.averageCost.toDouble())}", color = MarksyTheme.TextMuted, style = MarksyType.Meta, modifier = Modifier.weight(1f))
            val pct = if (h.invested.signum() == 0) null else line.gain.divide(h.invested, 6, RoundingMode.HALF_UP).toDouble() * 100
            Text(MarksyFormat.signedRupees(line.gain.toDouble()) + (pct?.let { " · " + MarksyFormat.percent(it) } ?: ""), color = tone(line.gain), style = MarksyType.Meta, fontWeight = FontWeight.SemiBold)
        }
        if (open) Row(Modifier.padding(top = MarksySpace.Inner), verticalAlignment = Alignment.CenterVertically) {
            Text("Worth ${MarksyFormat.rupees(line.value.toDouble())} · paid ${MarksyFormat.rupees(h.invested.toDouble())}", color = MarksyTheme.TextSecondary, style = MarksyType.Meta, modifier = Modifier.weight(1f))
            MarksyButton("Sell", onSell, style = MarksyButtonStyle.Outlined, color = MarksyTheme.Negative)
        }
    }
}

@Composable
private fun OrderRow(o: PracticeOrderDto, onCancel: () -> Unit) {
    val sell = o.side == TradeSide.SELL.name
    MarksyRowCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            MarksyBadge(o.side, if (sell) MarksyTheme.Negative else MarksyTheme.Positive, if (sell) MarksyTheme.BadgeUrgentBg else MarksyTheme.BadgeTradingBg)
            Text("${o.quantity} ${o.symbol}", color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                when (o.status) {
                    PracticeOrderDto.FILLED -> o.fillPrice?.let { MarksyFormat.rupees(it.toDouble()) } ?: "Filled"
                    PracticeOrderDto.PENDING -> "Waiting for price"
                    PracticeOrderDto.CANCELLED -> "Cancelled"
                    PracticeOrderDto.REJECTED -> "Not filled"
                    else -> o.status.lowercase()
                },
                color = when (o.status) { PracticeOrderDto.PENDING -> MarksyTheme.Warning; PracticeOrderDto.FILLED -> MarksyTheme.TextPrimary; else -> MarksyTheme.TextMuted },
                style = MarksyType.Small
            )
        }
        Text(orderLine(o), color = MarksyTheme.TextMuted, style = MarksyType.Meta)
        if (o.pending) {
            if (o.fillRule.isNotBlank()) Text(o.fillRule, color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
            if (at(o.fillDueAt)?.isAfter(Instant.now()) == true) MarksyButton("Cancel order", onCancel, style = MarksyButtonStyle.Text, color = MarksyTheme.Negative)
        }
    }
}

private fun gainText(book: PracticeBook): String =
    MarksyFormat.signedRupees(book.pnl.toDouble()) + " (" + MarksyFormat.percent(book.pnlFraction.toDouble() * 100) + ")"

private fun tone(v: BigDecimal): Color = when (v.setScale(2, RoundingMode.HALF_UP).signum()) { 1 -> MarksyTheme.Positive; -1 -> MarksyTheme.Negative; else -> MarksyTheme.TextSecondary }

private fun priceText(line: PracticeHoldingLine): String {
    val p = line.price ?: return "No price yet"
    val note = if (line.live) "Live" else line.holding.lastPriceSessionDate?.let { d -> runCatching { "Close " + MarksyFormat.day(LocalDate.parse(d)) }.getOrNull() }
    return MarksyFormat.rupees(p.toDouble()) + (note?.let { " · $it" } ?: "")
}

private fun at(iso: String?): Instant? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

private fun shown(iso: String?): String? = at(iso)?.let { MarksyFormat.dayTime(it.atZone(PracticeSession.IST)) }

private fun orderLine(o: PracticeOrderDto): String = when (o.status) {
    PracticeOrderDto.FILLED -> listOfNotNull(
        shown(o.filledAt)?.let { "Filled $it" }, o.cost?.let { "cost ${MarksyFormat.rupees(it.toDouble())}" },
        o.realisedPnl?.let { "P&L ${MarksyFormat.signedRupees(it.toDouble())}" }
    ).joinToString(" · ")
    PracticeOrderDto.CANCELLED -> shown(o.cancelledAt)?.let { "Cancelled $it" } ?: "Cancelled"
    PracticeOrderDto.REJECTED -> "Not filled: " + when (o.rejectReason) {
        "INSUFFICIENT_CASH_AT_FILL" -> "not enough practice money at the fill price"
        "INSUFFICIENT_HOLDINGS_AT_FILL" -> "not enough shares held at the fill"
        "NO_PRICE" -> "no price came for it in five sessions"
        else -> "refused"
    }
    else -> shown(o.placedAt)?.let { "Placed $it" } ?: "Placed"
}
