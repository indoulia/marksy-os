package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.MarksyFormat
import com.marksy.os.market.BacktestPeriod
import com.marksy.os.market.BacktestRule
import com.marksy.os.market.BacktestTone
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.RuleBacktestCopy
import com.marksy.os.market.RuleBacktestDto
import com.marksy.os.market.RuleBacktestRequest
import java.math.BigDecimal

/** Asks MainActivity to open Test this for a stock (symbol to company name) from the stock page. */
object TestThisNav {
    val stock = mutableStateOf<Pair<String, String?>?>(null)
}

/** The stock page's way in: a small pill at the right. */
@Composable
internal fun TestThisPill(symbol: String, companyName: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Pill("Test this", leading = {
            Icon(Icons.Default.Replay, contentDescription = null, tint = MarksyTheme.PrimaryEmerald, modifier = Modifier.size(MarksySize.IconSmall))
        }) { TestThisNav.stock.value = symbol to companyName }
    }
}

private const val SIGN_IN = "Sign in to your Marksy account in Settings to use Test this."

/** Test this: one pre-set rule on the stock's past official daily prices, after costs, beside buy and hold. Places no order. */
@Composable
internal fun TestThisScreen(repository: MarketIntelligenceRepository, symbol: String, companyName: String?, padding: PaddingValues) {
    var rule by rememberSaveable(symbol) { mutableStateOf(BacktestRule.MA50_CROSS) }
    var period by rememberSaveable(symbol) { mutableStateOf(BacktestPeriod.THREE_YEARS) }
    // A new pick drops the asked request (cancelling its call), so a result never sits under the wrong rule or period.
    var asked by remember(symbol) { mutableStateOf<RuleBacktestRequest?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(symbol) { mutableStateOf<MarketDataState<RuleBacktestDto>?>(null) }
    LaunchedEffect(asked, attempt) {
        val request = asked
        result = if (request == null) null else MarketDataState.Loading
        if (request != null) result = repository.ruleBacktest(request)
    }
    val running = result is MarketDataState.Loading
    val loaded = (result as? MarketDataState.Loaded)?.value

    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        item {
            MarksyRowCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    Text(symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead)
                    (loaded?.companyName ?: companyName)?.let { Text(it, color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        item {
            MarksyGroupCard {
                BacktestRule.entries.forEachIndexed { i, r ->
                    if (i > 0) MarksyDivider()
                    val on = r == rule
                    Row(
                        Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) { rule = r; asked = null }.padding(vertical = MarksySpace.Gap),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)
                    ) {
                        Icon(
                            if (on) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked, contentDescription = null,
                            tint = if (on) MarksyTheme.PrimaryEmerald else MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon)
                        )
                        Text(r.label, color = MarksyTheme.TextPrimary, style = MarksyType.Body)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                BacktestPeriod.entries.forEach { p -> Pill(p.id, selected = p == period) { period = p; asked = null } }
            }
        }
        item {
            val request = RuleBacktestRequest(symbol, rule, period)
            MarksyButton(if (running) "Running…" else "Run", { if (asked == request) attempt++ else asked = request }, Modifier.fillMaxWidth(), enabled = !running)
        }
        when (val r = result) {
            MarketDataState.Loading -> item { MarksyInlineLoader("Testing on past prices…") }
            MarketDataState.Unavailable -> item { Text(SIGN_IN, color = MarksyTheme.TextSecondary, style = MarksyType.Body) }
            is MarketDataState.Error -> item {
                Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    Text(r.message, color = MarksyTheme.TextSecondary, style = MarksyType.Body)
                    if (r.message == RuleBacktestCopy.UNREACHABLE) MarksyButton("Try again", { attempt++ }, style = MarksyButtonStyle.Text)
                }
            }
            is MarketDataState.Loaded -> resultItems(r.value)
            else -> Unit
        }
    }
}

private fun LazyListScope.resultItems(r: RuleBacktestDto) {
    // Too few trades: the warning comes before any figure, and every return is shown grey.
    if (r.tooFewTrades) item(key = "few") {
        MarksyRowCard(border = MarksyTheme.flagBorder(MarksyTheme.Warning), fill = MarksyTheme.BadgeImportantBg) {
            Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MarksyTheme.Warning, modifier = Modifier.size(MarksySize.Icon))
                Text(r.warning ?: "Too few trades to judge; this could be luck.", color = MarksyTheme.Warning, style = MarksyType.Small)
            }
        }
    }
    item(key = "how") {
        MarksyCard {
            Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
                Text(r.ruleHow.ifBlank { r.ruleLabel }, color = MarksyTheme.TextPrimary, style = MarksyType.Body)
                Text(RuleBacktestCopy.span(r), color = if (r.shorterThanAsked) MarksyTheme.Warning else MarksyTheme.TextMuted, style = MarksyType.Meta)
            }
        }
    }
    item(key = "returns") {
        MarksyStatRow {
            MarksyStat("Return after costs", percentOf(r.returnPct), Modifier.weight(1f), r.toneOf(r.returnPct).color(), "${rupeesOf(r.startingAmount)} → ${rupeesOf(r.endAmount)}")
            MarksyStat("Buy and hold", percentOf(r.buyHoldReturnPct), Modifier.weight(1f), r.toneOf(r.buyHoldReturnPct).color(), "${rupeesOf(r.startingAmount)} → ${rupeesOf(r.buyHoldEndAmount)}")
        }
    }
    item(key = "trades") {
        MarksyStatRow {
            MarksyStat("Trades", "${r.trades}", Modifier.weight(1f), note = if (r.holdingAtEnd) "Last one still open" else null)
            MarksyStat("Deepest fall", percentOf(r.deepestFallPct), Modifier.weight(1f), r.toneOf(r.deepestFallPct).color())
        }
    }
    r.indexReturnPct?.let { index ->
        item(key = "index") {
            Text("${r.indexName.ifBlank { "The index" }} over the same days: ${percentOf(index)}, no costs", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
        }
    }
    val (ruleLine, holdLine) = r.chartLines()
    if (ruleLine.size >= 2) item(key = "chart") {
        val tint = r.toneOf(r.returnPct).color()
        MarksyCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text("${rupeesOf(r.startingAmount)} over time".uppercase(), color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1, modifier = Modifier.weight(1f))
                LegendLine(tint, dashed = false, "this rule")
                LegendLine(MarksyTheme.TextMuted, dashed = true, "buy and hold")
            }
            ReturnLines(ruleLine, holdLine, tint, MarksySize.ChartSmall, dashedColor = MarksyTheme.TextMuted)
        }
    }
    item(key = "notice") { Text(r.notice, color = MarksyTheme.TextMuted, style = MarksyType.Meta) }
}

private fun BacktestTone.color(): Color = when (this) {
    BacktestTone.GAIN -> MarksyTheme.Positive
    BacktestTone.LOSS -> MarksyTheme.Negative
    BacktestTone.FLAT, BacktestTone.MUTED -> MarksyTheme.TextSecondary
}

private fun percentOf(v: BigDecimal) = MarksyFormat.percent(v.toDouble(), 1)

private fun rupeesOf(v: BigDecimal) = MarksyFormat.rupees(v.toDouble(), 0)
