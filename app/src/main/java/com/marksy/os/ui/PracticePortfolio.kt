package com.marksy.os.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.EmptyState
import com.marksy.os.MarksyFormat
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeCopy
import com.marksy.os.market.PracticeFollowDto
import com.marksy.os.market.PracticeHoldingDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.market.StrategyCopy
import com.marksy.os.practice.PracticeBook
import com.marksy.os.practice.PracticeHoldingLine
import com.marksy.os.practice.PracticeOrderCopy
import com.marksy.os.practice.PracticeSession
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.math.abs

private const val SIGN_IN = "Sign in to your Marksy account in Settings to use practice money."
private const val RING_GAP_DEGREES = 1.5f
private const val DAY_BAR_FILL = 0.5f
private val LAKH = BigDecimal("100000")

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

/** Home's Practice card: value, up or down, and a bar of where the money is; tap opens the practice page. */
@Composable
internal fun PracticeHomeCard(repository: MarketIntelligenceRepository, onOpen: () -> Unit) {
    PracticeHomeCardContent(rememberPracticeBook(repository, 0), onOpen)
}

@Composable
internal fun PracticeHomeCardContent(load: PracticeLoad, onOpen: () -> Unit) {
    val book = load.book
    val slices = remember(book) { book?.let(PracticeGlance::slices) }
    MarksyCard(onClick = onOpen, onClickLabel = "Open practice portfolio") {
        MarksyCardHeader("Practice ›")
        // Every state keeps the loaded card's three rows, so Home's rows below never move when the money arrives.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(
                book?.let { MarksyFormat.rupees(it.total.toDouble(), 0) } ?: "—", color = if (book == null) MarksyTheme.TextMuted else MarksyTheme.TextPrimary,
                style = MarksyType.Display, maxLines = 1
            )
            when {
                book != null -> VerdictPill(PracticeGlance.change(book), small = true)
                load.failure != null -> Text(load.failure, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                else -> MarksyInlineLoader("Loading practice money…")
            }
        }
        MoneyBar(slices)
        MoneyLegend(slices?.map { it.part } ?: MoneyPart.entries.filter { it != MoneyPart.WAITING })
    }
}

/**
 * Practice at a glance: up or down and where the money is, then shares, strategies and waiting orders (each opens more);
 * a brand-new account gets three ways to start. The rules and Reset sit at the bottom.
 */
@Composable
internal fun PracticePortfolioScreen(
    repository: MarketIntelligenceRepository, padding: PaddingValues,
    onOpenTips: () -> Unit = {}, onOpenStrategies: () -> Unit = {}, onTestRule: () -> Unit = {}, onOpenStock: (String) -> Unit = {}
) {
    var version by remember { mutableIntStateOf(0) }
    val load = rememberPracticeBook(repository, version)
    val compare = rememberYouVsMarksy(repository, version)
    val notice = rememberNotice()
    val scope = rememberCoroutineScope()
    val orders = remember { mutableStateListOf<PracticeOrderDto>() }
    var cursor by remember { mutableStateOf<String?>(null) }
    var ordersFailure by remember { mutableStateOf<String?>(null) }
    var ordersSettled by remember { mutableStateOf(false) }
    LaunchedEffect(version) {
        when (val page = repository.practiceOrders()) {
            is MarketDataState.Loaded -> { orders.clear(); orders.addAll(page.value.items); cursor = page.value.nextCursor; ordersFailure = null }
            is MarketDataState.Error -> ordersFailure = page.message
            MarketDataState.Unavailable -> ordersFailure = SIGN_IN
            else -> Unit
        }
        ordersSettled = true
    }
    // Null while not known; a server without follows has none.
    var follows by remember { mutableStateOf<List<PracticeFollowDto>?>(null) }
    var followsSettled by remember { mutableStateOf(false) }
    LaunchedEffect(version) {
        follows = when (val r = repository.practiceFollows()) {
            is MarketDataState.Loaded -> r.value
            MarketDataState.Empty -> emptyList()
            is MarketDataState.Error -> if (r.message == StrategyCopy.FOLLOW_NOT_AVAILABLE) emptyList() else null
            else -> null
        }
        followsSettled = true
    }
    var ticket by remember { mutableStateOf<TradeIntent?>(null) }
    ticket?.let { PracticeTicketSheet(it) { ticket = null; version++ } }
    var detail by remember { mutableStateOf<String?>(null) }
    var cancelling by remember { mutableStateOf<PracticeOrderDto?>(null) }
    var cancelBusy by remember { mutableStateOf(false) }
    var rules by remember { mutableStateOf(false) }
    var allOrders by remember { mutableStateOf(false) }
    var allShares by remember { mutableStateOf(false) }
    var pastOpen by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    BackHandler(enabled = allOrders) { allOrders = false }
    val book = load.book
    val now = Instant.now()
    val page = PracticePage(
        orders = orders.toList(), ordersKnown = ordersFailure == null, ordersFailure = ordersFailure, hasMoreOrders = cursor != null, follows = follows,
        allShares = allShares, pastOpen = pastOpen, now = now, compare = compare.takeIf { it.data != null }
    )
    val actions = PracticeActions(
        onHolding = { detail = it }, onToggleShares = { allShares = !allShares }, onTogglePast = { pastOpen = !pastOpen },
        onCancel = { cancelling = it }, onAllOrders = { allOrders = true }, onBack = { allOrders = false }, onRules = { rules = true },
        onReset = { confirmReset = true }, onRetryOrders = { version++ }, onOpenTips = onOpenTips, onOpenStrategies = onOpenStrategies, onTestRule = onTestRule,
        onMoreOrders = {
            cursor?.let { next ->
                scope.launch {
                    when (val more = repository.practiceOrders(next)) {
                        is MarketDataState.Loaded -> { orders.addAll(more.value.items.filter { n -> orders.none { it.orderId == n.orderId } }); cursor = more.value.nextCursor }
                        is MarketDataState.Error -> notice(more.message)
                        else -> notice(PracticeCopy.UNREACHABLE)
                    }
                }
            }
        }
    )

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
            // Waits for orders and follows too, so the page never flips between its new and active layouts.
            book == null || !ordersSettled || !followsSettled -> item { MarksyLoader("Loading practice money…") }
            else -> practiceItems(book, page, allOrders, actions)
        }
    }

    detail?.let { symbol ->
        book?.holdings?.firstOrNull { it.holding.symbol == symbol }?.let { line ->
            MarksyBottomSheet(onDismissRequest = { detail = null }) {
                HoldingSheetContent(
                    line,
                    onTrade = { side -> detail = null; ticket = TradeIntent(symbol, side, line.price?.toDouble()) },
                    onStock = { detail = null; onOpenStock(symbol) }
                )
            }
        }
    }
    if (rules) MarksyBottomSheet(onDismissRequest = { rules = false }) { RulesSheetContent(book?.account) }
    cancelling?.let { o ->
        MarksyDialog(
            onDismissRequest = { if (!cancelBusy) cancelling = null },
            title = { Text("Cancel this order?", color = MarksyTheme.TextPrimary) },
            text = { Text("${PracticeGlance.orderTitle(o)}. Nothing is bought or sold, and money set aside for it is free again.", color = MarksyTheme.TextSecondary) },
            confirmButton = {
                MarksyButton("Cancel order", {
                    cancelBusy = true
                    scope.launch {
                        when (val r = repository.cancelPracticeOrder(o.orderId)) {
                            is MarketDataState.Loaded -> { notice("Order cancelled"); version++ }
                            is MarketDataState.Error -> notice(r.message)
                            else -> notice(PracticeCopy.UNREACHABLE)
                        }
                        cancelBusy = false; cancelling = null
                    }
                }, style = MarksyButtonStyle.Text, color = MarksyTheme.Negative, enabled = !cancelBusy)
            },
            dismissButton = { MarksyButton("Keep it", { cancelling = null }, style = MarksyButtonStyle.Text, color = MarksyTheme.TextSecondary, enabled = !cancelBusy) }
        )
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

/** What the page lists once loaded; [ordersKnown] false when the order list failed (its old rows are not trusted). */
internal class PracticePage(
    val orders: List<PracticeOrderDto>, val ordersKnown: Boolean, val ordersFailure: String?, val hasMoreOrders: Boolean,
    val follows: List<PracticeFollowDto>?, val allShares: Boolean, val pastOpen: Boolean, val now: Instant,
    /** You vs Marksy, only once it has something to show. */
    val compare: YouVsMarksyState? = null
)

internal class PracticeActions(
    val onHolding: (String) -> Unit = {}, val onToggleShares: () -> Unit = {}, val onTogglePast: () -> Unit = {},
    val onCancel: (PracticeOrderDto) -> Unit = {}, val onAllOrders: () -> Unit = {}, val onBack: () -> Unit = {}, val onRules: () -> Unit = {},
    val onReset: () -> Unit = {}, val onRetryOrders: () -> Unit = {}, val onMoreOrders: () -> Unit = {},
    val onOpenTips: () -> Unit = {}, val onOpenStrategies: () -> Unit = {}, val onTestRule: () -> Unit = {}
)

internal fun LazyListScope.practiceItems(book: PracticeBook, page: PracticePage, allOrders: Boolean, actions: PracticeActions) {
    val known = if (page.ordersKnown) page.orders else null
    when {
        allOrders -> allOrderItems(page, actions)
        PracticeGlance.fresh(book, known, page.follows) -> freshItems(book, page, actions)
        else -> activeItems(book, page, actions)
    }
}

private fun LazyListScope.activeItems(book: PracticeBook, page: PracticePage, actions: PracticeActions) {
    val known = if (page.ordersKnown) page.orders else null
    val sections = PracticeGlance.sections(book, known, page.follows)
    item(key = "money") { MoneyCard(book, PracticeGlance.figures(book, page.follows)) }
    page.compare?.let { c -> item(key = "compare") { YouVsMarksyCard(c, book.account.chargeRates) } }
    if (sections.shares) {
        val more = PracticeGlance.moreThanTop(book.holdings)
        item(key = "shares-label") {
            SectionLabel("Your shares", count = book.holdings.size, trailing = if (more) ({ TapText(if (page.allShares) "Show less" else "See all", MarksyTheme.PrimaryEmerald, actions.onToggleShares) }) else null)
        }
        item(key = "shares") {
            MarksyGroupCard {
                PracticeGlance.top(book.holdings, page.allShares).forEachIndexed { i, line ->
                    if (i > 0) MarksyDivider()
                    HoldingRow(line) { actions.onHolding(line.holding.symbol) }
                }
            }
        }
    }
    if (sections.strategies) {
        val all = page.follows.orEmpty()
        val active = all.filter { it.active }
        val past = all.filterNot { it.active }
        item(key = "follows-label") { SectionLabel(if (active.isEmpty()) "Strategies you followed" else "Strategies you follow", count = active.size.takeIf { it > 0 }) }
        items(active, key = { "f-" + it.followId }) { FollowCard(it) }
        if (past.isNotEmpty()) {
            item(key = "past") { PastLine(past.size, page.pastOpen, actions.onTogglePast) }
            if (page.pastOpen) items(past, key = { "p-" + it.followId }) { FollowCard(it) }
        }
    }
    if (sections.waiting) {
        val pending = page.orders.filter { it.pending }
        item(key = "waiting-label") { SectionLabel("Waiting", count = pending.size, trailing = { TapText("All orders ›", MarksyTheme.PrimaryEmerald, actions.onAllOrders) }) }
        items(pending, key = { "w-" + it.orderId }) { o -> OrderRow(o, page.now) { actions.onCancel(o) } }
    } else if (sections.orders) item(key = "orders") { AllOrdersRow(actions.onAllOrders) }
    page.ordersFailure?.let { f -> item(key = "orders-failure") { OrdersFailure(f, actions.onRetryOrders) } }
    item(key = "bottom") { BottomRow(actions.onRules, actions.onReset) }
}

private fun LazyListScope.freshItems(book: PracticeBook, page: PracticePage, actions: PracticeActions) {
    item(key = "hero") { Hero(book.account.startingCash) }
    item(key = "start-label") { SectionLabel("Start with one", rule = false) }
    item(key = "start") {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            StartTile(Icons.AutoMirrored.Filled.TrendingUp, MarksyTheme.Positive, MarksyTheme.BadgeTradingBg, "Buy a tip", "Pick an open tip and try it", actions.onOpenTips)
            StartTile(Icons.Default.Adjust, MarksyTheme.Warning, MarksyTheme.BadgeImportantBg, "Follow a strategy", "Let Marksy's picks run", actions.onOpenStrategies)
            StartTile(Icons.Default.Replay, MarksyTheme.EmailBlue, MarksyTheme.BadgeEmailBg, "Test a rule", "Pick a stock, try it on past prices", actions.onTestRule)
        }
    }
    page.compare?.let { c -> item(key = "compare") { YouVsMarksyCard(c, book.account.chargeRates) } }
    item(key = "bottom") { BottomRow(actions.onRules, null) }
}

private fun LazyListScope.allOrderItems(page: PracticePage, actions: PracticeActions) {
    item(key = "orders-back") { TapText("Practice", MarksyTheme.TextSecondary, actions.onBack, icon = Icons.AutoMirrored.Filled.ArrowBack, description = "Back to practice") }
    item(key = "orders-label") { SectionLabel("All orders", count = page.orders.size.takeIf { !page.hasMoreOrders }) }
    if (page.orders.isEmpty() && page.ordersFailure == null) item(key = "orders-none") { InlineEmpty("No practice orders yet.") }
    items(page.orders, key = { "o-" + it.orderId }) { o -> OrderRow(o, page.now) { actions.onCancel(o) } }
    page.ordersFailure?.let { f -> item(key = "orders-failure") { OrdersFailure(f, actions.onRetryOrders) } }
    if (page.hasMoreOrders) item(key = "orders-more") { MarksyButton("More orders", actions.onMoreOrders, Modifier.fillMaxWidth(), style = MarksyButtonStyle.Text) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoneyCard(book: PracticeBook, figures: List<Figure>) {
    var open by remember { mutableStateOf(false) }
    val slices = remember(book) { PracticeGlance.slices(book) }
    MarksyCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text("PRACTICE MONEY", color = MarksyTheme.TextMuted, style = MarksyType.Label, maxLines = 1)
            if (book.live) MarksyBadge("LIVE", MarksyTheme.OnAccent, MarksyTheme.PrimaryEmerald)
            Spacer(Modifier.weight(1f))
            VerdictPill(PracticeGlance.change(book))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Section)) {
            MoneyRing(slices)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
                Column {
                    Text(MarksyFormat.rupees(book.total.toDouble(), 0), color = MarksyTheme.TextPrimary, style = MarksyType.Display, maxLines = 1)
                    Text("Started with ${MarksyFormat.rupees(book.account.startingCash.toDouble(), 0)}", color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1)
                }
                slices.forEach { LegendRow(it) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            figures.forEach { f -> VerdictPill(f.text, TrackTone.NEUTRAL, Modifier.align(Alignment.CenterVertically), small = true) }
            MarksyInfoButton(open, { open = !open }, figures.joinToString(", ") { it.label.lowercase() }, Modifier.align(Alignment.CenterVertically))
        }
        if (open) MarksyInfoNote(PracticeGlance.figureNotes(figures).map { (label, text) -> label to text })
    }
}

@Composable
private fun LegendRow(s: MoneySlice) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        Box(Modifier.size(MarksySize.Dot).clip(CircleShape).background(partColor(s.part)))
        Text(s.part.label, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            MarksyFormat.rupees(s.amount.toDouble(), 0), color = if (s.amount.signum() < 0) MarksyTheme.Negative else MarksyTheme.TextPrimary,
            style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1
        )
    }
}

/** Where the money is, as one ring; a screen reader hears the parts and their rupees. */
@Composable
private fun MoneyRing(slices: List<MoneySlice>) {
    val description = PracticeGlance.ringDescription(slices)
    Canvas(Modifier.size(MarksySize.Donut).clearAndSetSemantics { contentDescription = description }) {
        val w = MarksyDraw.DonutRing.toPx()
        val topLeft = Offset(w / 2, w / 2)
        val arc = Size(size.width - w, size.height - w)
        drawArc(MarksyTheme.SurfaceHigh, 0f, 360f, false, topLeft, arc, style = Stroke(w))
        val drawn = slices.filter { it.share > 0f }
        val gap = if (drawn.size > 1) RING_GAP_DEGREES else 0f
        var start = -90f
        drawn.forEach { s ->
            val sweep = 360f * s.share
            drawArc(partColor(s.part), start + gap / 2, sweep - gap, false, topLeft, arc, style = Stroke(w))
            start += sweep
        }
    }
}

@Composable
private fun MoneyBar(slices: List<MoneySlice>?) {
    Canvas(
        Modifier.fillMaxWidth().height(MarksySize.Bar).clip(CircleShape).background(MarksyTheme.SurfaceHigh)
            .clearAndSetSemantics { slices?.let { contentDescription = PracticeGlance.ringDescription(it) } }
    ) {
        var x = 0f
        slices.orEmpty().forEach { s ->
            val w = size.width * s.share
            if (w > 0f) drawRect(partColor(s.part), Offset(x, 0f), Size(w, size.height))
            x += w
        }
    }
}

@Composable
private fun MoneyLegend(parts: List<MoneyPart>) {
    Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Section), verticalAlignment = Alignment.CenterVertically) {
        parts.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
                Box(Modifier.size(MarksySize.Dot).clip(CircleShape).background(partColor(p)))
                Text(p.short, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1)
            }
        }
    }
}

// Free green, shares blue, strategies amber, waiting orders grey.
private fun partColor(p: MoneyPart): Color = when (p) {
    MoneyPart.FREE -> MarksyTheme.Positive
    MoneyPart.SHARES -> MarksyTheme.Info
    MoneyPart.STRATEGIES -> MarksyTheme.Warning
    MoneyPart.WAITING -> MarksyTheme.TextSecondary
}

@Composable
private fun HoldingRow(line: PracticeHoldingLine, onOpen: () -> Unit) {
    val h = line.holding
    val gain = PracticeGlance.gain(line)
    val tone = gain?.let { amountColor(it.amount) } ?: MarksyTheme.TextMuted
    Row(Modifier.marksyRow(onOpen, "Open ${h.symbol}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        Column(Modifier.weight(1f)) {
            Text(h.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${sharesText(h.quantity)} · avg ${MarksyFormat.rupees(h.averageCost.toDouble())}", color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(gain?.let { MarksyFormat.signedRupees(it.amount.toDouble(), 0) } ?: "—", color = tone, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                when { gain == null -> "No price yet"; gain.percent == null -> "—"; else -> MarksyFormat.percent(gain.percent, 1) },
                color = tone, style = MarksyType.Meta, maxLines = 1
            )
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
    }
}

/** A holding's sheet: gain or loss, bought at / now / shares, Buy more and Sell, and the stock page. */
@Composable
internal fun HoldingSheetContent(line: PracticeHoldingLine, onTrade: (TradeSide) -> Unit, onStock: () -> Unit) {
    var open by remember(line.holding.symbol) { mutableStateOf(false) }
    val h = line.holding
    val gain = PracticeGlance.gain(line)
    Column(Modifier.fillMaxWidth().padding(horizontal = MarksySpace.Gutter).padding(bottom = MarksySpace.Gutter), verticalArrangement = Arrangement.spacedBy(MarksySpace.CardPadding)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(h.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Heading, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            VerdictPill(gain?.let(PracticeGlance::holdingPill) ?: Verdict("No price yet", TrackTone.MUTED))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            Tile("BOUGHT AT", MarksyFormat.rupees(h.averageCost.toDouble()))
            Tile("NOW", line.price?.let { MarksyFormat.rupees(it.toDouble()) } ?: "—")
            Tile("SHARES", MarksyFormat.number(h.quantity.toDouble(), 0))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            MarksyButton("Buy more", { onTrade(TradeSide.BUY) }, Modifier.weight(1f), color = MarksyTheme.Positive)
            MarksyButton("Sell", { onTrade(TradeSide.SELL) }, Modifier.weight(1f), style = MarksyButtonStyle.Outlined, color = MarksyTheme.Negative)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TapText("Open the stock page ›", MarksyTheme.PrimaryEmerald, onStock)
            Spacer(Modifier.weight(1f))
            MarksyInfoButton(open, { open = !open }, "this holding")
        }
        if (open) MarksyInfoNote(PracticeGlance.holdingNotes(line).map { null to it })
    }
}

@Composable
private fun RowScope.Tile(label: String, value: String) {
    Column(
        Modifier.weight(1f).clip(MarksyShape.Chip).background(MarksyTheme.SurfaceHigh).padding(vertical = MarksySpace.Gap, horizontal = MarksySpace.Inner),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)
    ) {
        Text(label, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1)
        Text(value, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, maxLines = 1)
    }
}

/** A followed strategy: amount and sessions, its result in rupees, and its recent days; tap opens the strategy. */
@Composable
private fun FollowCard(f: PracticeFollowDto) {
    MarksyRowCard(onClick = { StrategiesNav.detail.value = f.versionId to f.label }, onClickLabel = "Open ${f.label}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            MarksyIconDisc(
                Icons.Default.Adjust, if (f.active) MarksyTheme.Warning else MarksyTheme.TextMuted, if (f.active) MarksyTheme.BadgeImportantBg else MarksyTheme.SurfaceHigh,
                size = MarksySize.Avatar, iconSize = MarksySize.IconSmall
            )
            Column(Modifier.weight(1f)) {
                Text(f.label, color = if (f.active) MarksyTheme.TextPrimary else MarksyTheme.TextSecondary, style = MarksyType.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(followLine(f), color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            VerdictPill(PracticeGlance.result(f), small = true)
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
        }
        if (f.active && f.entries.isNotEmpty()) DayBars(f, Modifier.padding(top = MarksySpace.Gap))
    }
}

/** The recent settled sessions as bars up or down from one baseline; empty slots wait for days to come. */
@Composable
private fun DayBars(f: PracticeFollowDto, modifier: Modifier = Modifier) {
    val scale = remember(f) { PracticeGlance.days(f) }
    val description = PracticeGlance.daysDescription(f)
    Canvas(modifier.fillMaxWidth().height(MarksySize.DayBars).clearAndSetSemantics { contentDescription = description }) {
        val slots = maxOf(scale.shares.size, PracticeGlance.MIN_DAY_SLOTS)
        val slot = size.width / slots
        val bar = slot * DAY_BAR_FILL
        val base = if (scale.diverging) size.height / 2 else size.height
        val reach = if (scale.diverging) size.height / 2 else size.height
        val tick = MarksyDraw.Line.toPx()
        val corner = CornerRadius(MarksyDraw.Corner.toPx())
        drawRect(MarksyTheme.Divider, Offset(0f, base - tick / 2), Size(size.width, tick))
        for (i in 0 until slots) {
            val share = scale.shares.getOrNull(i) ?: 0f
            if (share == 0f) continue
            val h = reach * abs(share)
            drawRoundRect(if (share > 0) MarksyTheme.Positive else MarksyTheme.Negative, Offset(i * slot + (slot - bar) / 2, if (share > 0) base - h else base), Size(bar, h), corner)
        }
    }
}

@Composable
private fun PastLine(count: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = MarksySize.Touch).clip(MarksyShape.Chip)
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide past strategies" else "Show past strategies", onClick = onToggle)
            .padding(horizontal = MarksySpace.Tight),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)
    ) {
        Text("Past · $count", color = MarksyTheme.TextSecondary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold)
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.IconSmall))
    }
}

/** One order: status icon, "Buy 1 INFY", its one line, and Cancel while it can still be cancelled (else its status). */
@Composable
private fun OrderRow(o: PracticeOrderDto, now: Instant, onCancel: () -> Unit) {
    val tone = SheetVisuals.orderTone(o)
    val title = PracticeGlance.orderTitle(o)
    MarksyRowCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            MarksyIconDisc(orderIcon(o), trackColor(tone), toneFill(tone), size = MarksySize.Avatar, iconSize = MarksySize.IconSmall)
            Column(Modifier.weight(1f)) {
                Text(title, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(orderLine(o, now), color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
            }
            if (o.pending && at(o.fillDueAt)?.isAfter(now) == true) TapText("Cancel", MarksyTheme.TextPrimary, onCancel, description = "Cancel $title", pill = true)
            else VerdictPill(PracticeGlance.statusWord(o), tone, small = true)
        }
        OrderCharges(o, Modifier.padding(start = MarksySize.Avatar + MarksySpace.Gap, top = MarksySpace.Inner))
    }
}

@Composable
private fun AllOrdersRow(onOpen: () -> Unit) {
    MarksyRowCard(onClick = onOpen, onClickLabel = "Open all orders") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            MarksyIconDisc(Icons.Default.History, MarksyTheme.TextSecondary, MarksyTheme.SurfaceHigh, size = MarksySize.Avatar, iconSize = MarksySize.IconSmall)
            Column(Modifier.weight(1f)) {
                Text("All orders", color = MarksyTheme.TextPrimary, style = MarksyType.Subhead)
                Text("Filled, cancelled and not filled", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
        }
    }
}

@Composable
private fun OrdersFailure(message: String, onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        InlineEmpty("Orders: $message")
        if (message != SIGN_IN && message != PracticeCopy.NOT_AVAILABLE) MarksyButton("Try again", onRetry, style = MarksyButtonStyle.Text)
    }
}

@Composable
private fun Hero(start: BigDecimal) {
    MarksyCard {
        Column(
            Modifier.fillMaxWidth().padding(vertical = MarksySpace.Gap), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
        ) {
            ValueRing(1f, MarksyTheme.Positive, MarksySize.Donut, MarksyDraw.DonutRing, track = MarksyTheme.SurfaceHigh) {
                Text(lakhs(start) ?: "₹", color = MarksyTheme.TextPrimary, style = MarksyType.Heading)
            }
            Text("${MarksyFormat.rupees(start.toDouble(), 0)} of practice money", color = MarksyTheme.TextPrimary, style = MarksyType.Lead, textAlign = TextAlign.Center)
            Text("Real prices. Pretend money. Nothing reaches your broker.", color = MarksyTheme.TextSecondary, style = MarksyType.Small, textAlign = TextAlign.Center)
        }
    }
}

// "₹1L" in the ring for a whole number of lakhs.
private fun lakhs(v: BigDecimal): String? =
    v.divide(LAKH).stripTrailingZeros().takeIf { it.signum() > 0 && it.scale() <= 0 }?.let { "₹${it.toPlainString()}L" }

@Composable
private fun RowScope.StartTile(icon: ImageVector, tint: Color, fill: Color, title: String, line: String, onClick: () -> Unit) {
    MarksyCard(Modifier.weight(1f).fillMaxHeight(), onClick = onClick, onClickLabel = title) {
        MarksyIconDisc(icon, tint, fill, size = MarksySize.Avatar, iconSize = MarksySize.IconSmall)
        Text(title, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead)
        Text(line, color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
    }
}

@Composable
private fun BottomRow(onRules: () -> Unit, onReset: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(top = MarksySpace.Gap, start = MarksySpace.Tight, end = MarksySpace.Tight), verticalAlignment = Alignment.CenterVertically) {
        TapText("How practice works", MarksyTheme.TextSecondary, onRules, icon = Icons.Outlined.Info)
        Spacer(Modifier.weight(1f))
        onReset?.let { TapText("Reset", MarksyTheme.Negative, it, description = "Reset practice account") }
    }
}

/** The technical rules, kept off the page: fills, costs, money set aside, values, the broker and reset. */
@Composable
internal fun RulesSheetContent(account: PracticeAccountDto?) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Gutter).padding(bottom = MarksySpace.Gutter),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)
    ) {
        Text("How practice works", color = MarksyTheme.TextPrimary, style = MarksyType.Heading)
        MarksyInfoNote(PracticeGlance.rules(account).map { (label, text) -> label to text })
    }
}

/**
 * A text (or small pill) action at its own size; its [MarksySize.Touch] target overhangs evenly, as the "i" does,
 * so the row it sits in stays compact.
 */
@Composable
private fun TapText(
    text: String, color: Color, onClick: () -> Unit, icon: ImageVector? = null, description: String = text, pill: Boolean = false
) {
    Box(contentAlignment = Alignment.Center) {
        Row(
            Modifier.clearAndSetSemantics {}
                .then(if (pill) Modifier.clip(MarksyShape.Pill).background(MarksyTheme.SurfaceHigh).border(MarksySpace.Border, MarksyTheme.BorderGlow, MarksyShape.Pill).padding(horizontal = MarksySpace.Control, vertical = MarksySpace.Tight) else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)
        ) {
            icon?.let { Icon(it, contentDescription = null, tint = color, modifier = Modifier.size(MarksySize.IconSmall)) }
            Text(text, color = color, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Box(
            Modifier.matchParentSize().requiredHeight(MarksySize.Touch).requiredWidthIn(min = MarksySize.Touch).clip(MarksyShape.Pill)
                .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }
        )
    }
}

private fun toneFill(tone: TrackTone): Color = when (tone) {
    TrackTone.POSITIVE -> MarksyTheme.BadgeTradingBg
    TrackTone.NEGATIVE -> MarksyTheme.BadgeUrgentBg
    TrackTone.WARNING -> MarksyTheme.BadgeImportantBg
    else -> MarksyTheme.SurfaceHigh
}

private fun amountColor(v: BigDecimal): Color = when (v.setScale(2, java.math.RoundingMode.HALF_UP).signum()) {
    1 -> MarksyTheme.Positive; -1 -> MarksyTheme.Negative; else -> MarksyTheme.TextSecondary
}

private fun sharesText(n: Int) = "${MarksyFormat.number(n.toDouble(), 0)} share${if (n == 1) "" else "s"}"

private fun followLine(f: PracticeFollowDto): String {
    val days = "${f.days} session${if (f.days == 1) "" else "s"}"
    return when {
        !f.active -> "Stopped · $days"
        f.days == 0 -> "${MarksyFormat.rupees(f.amount.toDouble(), 0)} · starts ${f.firstSession?.let(::dayOf) ?: "next session"}"
        else -> "${MarksyFormat.rupees(f.amount.toDouble(), 0)} · $days"
    }
}

private fun dayOf(iso: String): String? = runCatching { MarksyFormat.day(LocalDate.parse(iso)) }.getOrNull()

private fun at(iso: String?): Instant? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

private fun shown(iso: String?): String? = at(iso)?.let { MarksyFormat.dayTime(it.atZone(PracticeSession.IST)) }

private fun orderLine(o: PracticeOrderDto, now: Instant): String = when (o.status) {
    PracticeOrderDto.PENDING -> PracticeOrderCopy.line(o, now)
    PracticeOrderDto.FILLED -> listOfNotNull(
        shown(o.filledAt), o.fillPrice?.let { "at ${MarksyFormat.rupees(it.toDouble())}" }, o.realisedPnl?.let { "${if (it.signum() < 0) "loss" else "gain"} ${MarksyFormat.signedRupees(it.toDouble())}" }
    ).joinToString(" · ").ifEmpty { "Filled" }
    PracticeOrderDto.CANCELLED -> shown(o.cancelledAt)?.let { "Cancelled $it" } ?: "Cancelled"
    PracticeOrderDto.REJECTED -> PracticeOrderCopy.rejected(o.rejectReason).replaceFirstChar(Char::uppercase)
    else -> shown(o.placedAt)?.let { "Placed $it" } ?: ""
}
