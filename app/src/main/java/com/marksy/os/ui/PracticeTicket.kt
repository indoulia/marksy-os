package com.marksy.os.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import com.marksy.os.MarksyFormat
import com.marksy.os.data.MarksyContainer
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeCopy
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.market.PracticeOrderRequest
import com.marksy.os.practice.PracticeCost
import com.marksy.os.practice.PracticeQuotes
import com.marksy.os.practice.PracticeSession
import com.marksy.os.practice.PracticeTicketCopy
import com.marksy.os.upstox.UpstoxHolidays
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Asks MainActivity to open the practice portfolio from a sheet that has no navigation of its own. */
object PracticeNav {
    val portfolio = mutableStateOf(false)
}

/** The small amber PRACTICE mark in the header while the app is in Practice; tap opens Settings. */
@Composable
fun PracticePill(onClick: () -> Unit) {
    MarksyChip(MarksyTheme.BadgeImportantBg, onClick = onClick, onClickLabel = "Open Settings") {
        Text("PRACTICE", color = MarksyTheme.Warning, style = MarksyType.Caption, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Practice order ticket: a market order on paper money, kept on the Marksy server; nothing reaches a broker. */
@Composable
internal fun PracticeTicketSheet(intent: TradeIntent, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val repository = remember { MarksyContainer.marketIntelligence(context) }
    // One key per order on this ticket: a retry after a lost answer gets the same order back, never a second one.
    var key by remember(intent) { mutableStateOf(UUID.randomUUID().toString()) }
    var side by remember(intent) { mutableStateOf(intent.side) }
    var quantityText by remember(intent) { mutableStateOf("1") }
    val quantity = quantityText.toIntOrNull()?.takeIf { it in 1..MAX_QUANTITY }
    var account by remember { mutableStateOf<MarketDataState<PracticeAccountDto>>(MarketDataState.Loading) }
    var accountVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(accountVersion) { account = repository.practiceAccount() }
    val today = LocalDate.now(PracticeSession.IST)
    // Null until read, so the fill sentence never guesses on a holiday; a failed read falls back to weekdays.
    val holidays by produceState<Set<LocalDate>?>(null, today) { value = UpstoxHolidays.load(context, today).keys }
    val quotes = rememberUpstoxQuotes(listOf(intent.symbol))
    val feed = rememberFeedFreshness()
    val now by produceState(Instant.now()) { while (true) { delay(1_000); value = Instant.now() } }
    val quote = holidays?.let { PracticeQuotes.eligible(quotes[intent.symbol], feed, now, it) }
    val loaded = (account as? MarketDataState.Loaded)?.value
    val price = quote?.price ?: intent.price?.takeIf { it.isFinite() && it > 0 }?.let { BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP) }
    val estimate = if (price != null && quantity != null) PracticeCost.estimate(price, quantity, side, loaded?.costRatePerSide ?: PracticeCost.RATE_PER_SIDE) else null
    val short = side == TradeSide.BUY && loaded != null && estimate != null && estimate.total > loaded.availableCash
    var placing by remember { mutableStateOf(false) }
    var failure by remember(intent) { mutableStateOf<String?>(null) }
    var placed by remember(intent) { mutableStateOf<PracticeOrderDto?>(null) }
    val scope = rememberCoroutineScope()
    val tint = if (side == TradeSide.BUY) MarksyTheme.Positive else MarksyTheme.Negative

    MarksyBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = MarksySpace.Gutter).padding(bottom = MarksySpace.Gutter), verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(intent.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Heading)
                MarksyBadge("PRACTICE", MarksyTheme.Warning, MarksyTheme.BadgeImportantBg)
                Spacer(Modifier.weight(1f))
                price?.let { Text(MarksyFormat.rupees(it.toDouble()) + if (quote != null) " · Live" else "", color = MarksyTheme.TextSecondary, style = MarksyType.Body) }
            }
            val done = placed
            when {
                done != null -> PlacedOrder(done, loaded,
                    onAnother = { placed = null; failure = null; key = UUID.randomUUID().toString() },
                    onPortfolio = { onDismiss(); PracticeNav.portfolio.value = true })
                account is MarketDataState.Loading -> MarksyInlineLoader("Loading practice money…")
                account is MarketDataState.Unavailable -> Note("Sign in to your Marksy account in Settings to practise.")
                account is MarketDataState.Error -> {
                    val message = (account as MarketDataState.Error).message
                    Note(message)
                    if (message != PracticeCopy.NOT_AVAILABLE) MarksyButton("Try again", { accountVersion++ }, style = MarksyButtonStyle.Text)
                }
                else -> {
                    MarksySegmented(
                        TradeSide.entries.map { it.name }, side.name, { side = TradeSide.valueOf(it); failure = null }, Modifier.fillMaxWidth(),
                        label = { it.lowercase().replaceFirstChar(Char::uppercase) },
                        color = { if (it == TradeSide.BUY.name) MarksyTheme.Positive else MarksyTheme.Negative }
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                        Text("Quantity", color = MarksyTheme.TextMuted, style = MarksyType.Small, modifier = Modifier.weight(1f))
                        MarksyIconButton(Icons.Default.Remove, "Fewer", { quantity?.takeIf { it > 1 }?.let { quantityText = "${it - 1}"; failure = null } }, tint = MarksyTheme.TextPrimary, raised = true)
                        CompactTextField(
                            value = quantityText, onValueChange = { v -> quantityText = v.filter(Char::isDigit).take(7); failure = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(MarksySize.ColumnValue)
                        )
                        MarksyIconButton(Icons.Default.Add, "More", { quantityText = "${(quantity ?: 0) + 1}"; failure = null }, tint = MarksyTheme.TextPrimary, raised = true)
                    }
                    estimate?.let { e ->
                        val rate = (loaded?.costRatePerSide ?: PracticeCost.RATE_PER_SIDE).toDouble() * 100
                        Line("Order value", MarksyFormat.rupees(e.tradedValue.toDouble()))
                        Line("Charges (${MarksyFormat.percent(rate, 3, signed = false)})", MarksyFormat.rupees(e.cost.toDouble()))
                        Line(if (side == TradeSide.BUY) "You pay about" else "You get about", MarksyFormat.rupees(e.total.toDouble()), bold = true)
                    }
                    if (intent.target != null || intent.stop != null) Line(
                        "Stop · target from the tip",
                        "${intent.stop?.let { MarksyFormat.rupees(it) } ?: "–"} · ${intent.target?.let { MarksyFormat.rupees(it) } ?: "–"}"
                    )
                    loaded?.let { Line("Practice money available", MarksyFormat.rupees(it.availableCash.toDouble()), tone = if (short) MarksyTheme.Negative else MarksyTheme.TextPrimary) }
                    holidays?.let { h ->
                        Text(PracticeTicketCopy.fillLine(quote, now, h), color = MarksyTheme.Warning, style = MarksyType.Small, fontWeight = FontWeight.SemiBold)
                        PracticeTicketCopy.instantHint(quote, feed, now, h)?.let { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Meta) }
                    }
                    failure?.let { Text(it, color = MarksyTheme.Negative, style = MarksyType.Small) }
                    MarksyButton(
                        when { placing -> "Placing…"; short -> "Not enough practice money"; failure == PracticeCopy.UNREACHABLE -> "Try again"; else -> "Place practice order" },
                        {
                            val qty = quantity ?: return@MarksyButton
                            val calendar = holidays ?: return@MarksyButton
                            placing = true; failure = null
                            // The quote is read at the tap, so it is the freshest tick there is.
                            val sent = PracticeQuotes.eligible(quotes[intent.symbol], feed, Instant.now(), calendar)
                            scope.launch {
                                when (val r = repository.placePracticeOrder(PracticeOrderRequest(intent.symbol, side.name, qty, sent), key)) {
                                    is MarketDataState.Loaded -> { placed = r.value; account = repository.practiceAccount() }
                                    is MarketDataState.Error -> failure = r.message
                                    MarketDataState.Unavailable -> failure = "Sign in to your Marksy account in Settings to practise."
                                    else -> failure = PracticeCopy.UNREACHABLE
                                }
                                placing = false
                            }
                        },
                        Modifier.fillMaxWidth(), color = tint, enabled = !placing && !short && quantity != null && holidays != null
                    )
                    Text("Practice order. Nothing is sent to a broker.", color = MarksyTheme.TextMuted, style = MarksyType.Meta, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun PlacedOrder(order: PracticeOrderDto, account: PracticeAccountDto?, onAnother: () -> Unit, onPortfolio: () -> Unit) {
    val verb = if (order.side == TradeSide.SELL.name) "Sold" else "Bought"
    if (order.filled) {
        Text("Practice order filled", color = MarksyTheme.Positive, style = MarksyType.Subhead)
        Text(
            "$verb ${order.quantity} ${order.symbol}" + (order.fillPrice?.let { " at ${MarksyFormat.rupees(it.toDouble())}" } ?: "") +
                (order.cost?.let { " · cost ${MarksyFormat.rupees(it.toDouble())}" } ?: ""),
            color = MarksyTheme.TextPrimary, style = MarksyType.Body
        )
    } else {
        Text(if (order.pending) "Practice order placed, waiting for its price" else "Practice order ${order.status.lowercase()}", color = MarksyTheme.Warning, style = MarksyType.Subhead)
    }
    // The server's own words for how this order fills (or why not at once).
    if (order.fillRule.isNotBlank()) Text(order.fillRule, color = MarksyTheme.TextSecondary, style = MarksyType.Small)
    account?.let { Text("Practice money available ${MarksyFormat.rupees(it.availableCash.toDouble())}. Nothing reached your broker.", color = MarksyTheme.TextMuted, style = MarksyType.Meta) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        MarksyButton("Place another", onAnother, Modifier.weight(1f), style = MarksyButtonStyle.Outlined)
        MarksyButton("See practice portfolio", onPortfolio, Modifier.weight(1f))
    }
}

@Composable
private fun Line(label: String, value: String, bold: Boolean = false, tone: androidx.compose.ui.graphics.Color = MarksyTheme.TextPrimary) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = MarksyTheme.TextMuted, style = MarksyType.Small, modifier = Modifier.weight(1f))
        Text(value, color = tone, style = MarksyType.Small, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = MarksyTheme.TextSecondary, style = MarksyType.Body)
}

private const val MAX_QUANTITY = 1_000_000
