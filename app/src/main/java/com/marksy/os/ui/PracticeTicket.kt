package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.marksy.os.practice.PracticeChargeCopy
import com.marksy.os.practice.PracticeCost
import com.marksy.os.practice.PracticeOrderCopy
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
    // The server's own rates make the estimate the fill to the paisa; an older server still charges the flat rate.
    val estimate = if (price != null && quantity != null) PracticeCost.estimate(price, quantity, side, loaded?.costRatePerSide ?: PracticeCost.RATE_PER_SIDE, loaded?.chargeRates) else null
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
                done != null -> PlacedOrder(done, loaded, estimate?.tradedValue,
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
                        Line("Order value", MarksyFormat.rupees(e.tradedValue.toDouble()))
                        if (e.parts != null) {
                            Line("Charges", MarksyFormat.rupees(e.cost.toDouble()))
                            CostPills(null, PracticeChargeCopy.pills(e.parts, paise = true))
                        } else {
                            val rate = (loaded?.costRatePerSide ?: PracticeCost.RATE_PER_SIDE).toDouble() * 100
                            Line("Charges (${MarksyFormat.percent(rate, 3, signed = false)})", MarksyFormat.rupees(e.cost.toDouble()))
                        }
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

/** Status icon and its one line, a side/quantity/value pill, Placed → Fills → In portfolio, and the money left; details behind "i". */
@Composable
private fun PlacedOrder(order: PracticeOrderDto, account: PracticeAccountDto?, approx: BigDecimal?, onAnother: () -> Unit, onPortfolio: () -> Unit) {
    var open by remember(order.orderId) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = MarksySpace.Inner),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)
    ) {
        Icon(orderIcon(order), contentDescription = null, tint = trackColor(SheetVisuals.orderTone(order)), modifier = Modifier.size(MarksySize.AvatarLarge))
        Text(PracticeOrderCopy.line(order, Instant.now()), color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, textAlign = TextAlign.Center)
        VerdictPill(SheetVisuals.orderPill(order, approx), TrackTone.NEUTRAL)
        OrderCharges(order)
    }
    OrderSteps(SheetVisuals.orderSteps(order, PracticeSession.IST, Instant.now()))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        Text("Practice money free", color = MarksyTheme.TextSecondary, style = MarksyType.Small, modifier = Modifier.weight(1f))
        Text(account?.let { MarksyFormat.rupees(it.availableCash.toDouble()) } ?: "—", color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold)
        MarksyInfoButton(open, { open = !open }, "this practice order")
    }
    if (open) MarksyInfoNote(SheetVisuals.orderNotes(order).map { null to it })
    MarksyButton("See practice portfolio", onPortfolio, Modifier.fillMaxWidth())
    MarksyButton("Place another", onAnother, Modifier.fillMaxWidth(), style = MarksyButtonStyle.Text)
}

internal fun orderIcon(o: PracticeOrderDto): ImageVector = when (o.status) {
    PracticeOrderDto.FILLED -> Icons.Default.CheckCircle
    PracticeOrderDto.PENDING -> Icons.Default.Schedule
    PracticeOrderDto.CANCELLED -> Icons.Default.Block
    else -> Icons.Default.Cancel
}

/** Three steps joined by lines; done green, due amber, failed red, to come grey. Read out as one sentence. */
@Composable
internal fun OrderSteps(steps: List<OrderStep>) {
    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = SheetVisuals.stepsDescription(steps) }) {
        steps.forEachIndexed { i, s ->
            // Level with the centre of the step's icon row.
            if (i > 0) Box(Modifier.weight(1f).padding(horizontal = MarksySpace.Gap).padding(top = MarksySpace.Inner).height(MarksyDraw.Line).background(MarksyTheme.Divider))
            val tone = when (s.state) { StepState.DONE -> TrackTone.POSITIVE; StepState.NOW -> TrackTone.WARNING; StepState.FAILED -> TrackTone.NEGATIVE; StepState.TODO -> TrackTone.MUTED }
            Column(
                horizontalAlignment = when (i) { 0 -> Alignment.Start; steps.lastIndex -> Alignment.End; else -> Alignment.CenterHorizontally },
                verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
                    Icon(stepIcon(s.state), contentDescription = null, tint = trackColor(tone), modifier = Modifier.size(MarksySize.IconSmall))
                    Text(s.label, color = if (s.state == StepState.TODO) MarksyTheme.TextSecondary else trackColor(tone), style = MarksyType.Meta, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                s.at?.let { Text(it, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1) }
            }
        }
    }
}

private fun stepIcon(state: StepState): ImageVector = when (state) {
    StepState.DONE -> Icons.Default.CheckCircle
    StepState.NOW -> Icons.Default.Schedule
    StepState.FAILED -> Icons.Default.Cancel
    StepState.TODO -> Icons.Default.RadioButtonUnchecked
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
