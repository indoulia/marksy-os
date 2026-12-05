package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.MarksyFormat
import com.marksy.os.market.AgainstIndexCopy
import com.marksy.os.market.BacktestPeriod
import com.marksy.os.market.BacktestRule
import com.marksy.os.market.BacktestTone
import com.marksy.os.market.LedgerCalls
import com.marksy.os.market.LedgerTipDto
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.RuleBacktestCopy
import com.marksy.os.market.RuleBacktestDto
import com.marksy.os.market.RuleBacktestRequest
import com.marksy.os.market.ScorecardQuery
import com.marksy.os.market.SourceAgainstIndexDto
import com.marksy.os.market.TestThisMode
import com.marksy.os.market.TestThisModes
import com.marksy.os.market.TipAgainstIndexDto
import com.marksy.os.market.TipDetailDto
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** What MainActivity opens Test this on: a stock, with the tip whose mode it offers, if any. */
data class TestThisRequest(val symbol: String, val companyName: String?, val tipId: String? = null, val fromTip: Boolean = false)

/** Asks MainActivity to open Test this from the stock page or a tip. */
object TestThisNav {
    val request = mutableStateOf<TestThisRequest?>(null)
}

/** The way in from the stock page and a tip: a small pill; a request with a tip adds the tip mode. */
@Composable
internal fun TestThisButton(request: TestThisRequest, label: String = "Test this") {
    Pill(label, leading = {
        Icon(Icons.Default.Replay, contentDescription = null, tint = MarksyTheme.PrimaryEmerald, modifier = Modifier.size(MarksySize.IconSmall))
    }) { TestThisNav.request.value = request }
}

private const val SIGN_IN = "Sign in to your Marksy account in Settings to use Test this."

/** Test this: a tip's own result after costs beside the Nifty 50, or one pre-set rule on past official daily prices. Places no order. */
@Composable
internal fun TestThisScreen(
    repository: MarketIntelligenceRepository, symbol: String, companyName: String?, tipId: String?, fromTip: Boolean, padding: PaddingValues
) {
    val modes = remember(tipId) { TestThisModes.modes(tipId) }
    var mode by rememberSaveable(symbol, tipId) { mutableStateOf(TestThisModes.start(tipId, fromTip)) }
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

    // The tip mode reads once when first shown; a mode switch keeps what it read.
    var tipAttempt by remember { mutableIntStateOf(0) }
    var detail by remember(tipId) { mutableStateOf<MarketDataState<TipDetailDto>?>(null) }
    var measure by remember(tipId) { mutableStateOf<MarketDataState<TipAgainstIndexDto>?>(null) }
    var record by remember(tipId) { mutableStateOf<MarketDataState<SourceAgainstIndexDto>?>(null) }
    if (mode == TestThisMode.TIP && tipId != null) LaunchedEffect(tipId, tipAttempt) {
        coroutineScope {
            if (measure !is MarketDataState.Loaded) launch { measure = MarketDataState.Loading; measure = repository.tipAgainstIndex(tipId) }
            if (detail !is MarketDataState.Loaded) detail = repository.tipDetail(tipId)
            val source = (detail as? MarketDataState.Loaded)?.value?.ledger?.let(AgainstIndexCopy::sourceOf)
            if (source != null && record !is MarketDataState.Loaded) { record = MarketDataState.Loading; record = repository.sourceAgainstIndex(source, ScorecardQuery()) }
        }
    }

    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        if (modes.size > 1) item(key = "modes") {
            MarksySegmented(modes.map { it.name }, mode.name, { mode = TestThisMode.valueOf(it) }, Modifier.fillMaxWidth(), label = { TestThisMode.valueOf(it).label })
        }
        if (mode == TestThisMode.TIP) {
            tipItems((detail as? MarketDataState.Loaded)?.value?.ledger, measure, record) { tipAttempt++ }
            return@MarksyList
        }
        item {
            MarksyRowCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    Text(symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead)
                    (loaded?.companyName ?: companyName)?.let { Text(it, color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis) }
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

/** A tip: its terms, how it did before and after costs beside the Nifty 50 over its own days, then its source's record. */
private fun LazyListScope.tipItems(
    t: LedgerTipDto?, measure: MarketDataState<TipAgainstIndexDto>?, record: MarketDataState<SourceAgainstIndexDto>?, onRetry: () -> Unit
) {
    t?.let { tip -> item(key = "tip") { TipTerms(tip) } }
    when (measure) {
        null, MarketDataState.Loading -> item(key = "tip-loading") { MarksyInlineLoader("Reading how this tip did…") }
        MarketDataState.Unavailable -> item(key = "tip-sign-in") { Text(SIGN_IN, color = MarksyTheme.TextSecondary, style = MarksyType.Body) }
        is MarketDataState.Error -> item(key = "tip-error") {
            Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(measure.message, color = MarksyTheme.TextSecondary, style = MarksyType.Body)
                if (measure.message == AgainstIndexCopy.UNREACHABLE) MarksyButton("Try again", onRetry, style = MarksyButtonStyle.Text)
            }
        }
        is MarketDataState.Loaded -> tipResultItems(measure.value)
        else -> Unit
    }
    if (record.shown()) item(key = "tip-record") { AgainstIndexCard(record, "THIS SOURCE · AGAINST THE INDEX") }
    (measure as? MarketDataState.Loaded)?.value?.let { m ->
        item(key = "tip-notice") {
            Text(
                "${AgainstIndexCopy.percent(m.costRoundTrip, signed = false)} costs are taken off each tip. Past results do not predict future ones.",
                color = MarksyTheme.TextMuted, style = MarksyType.Meta
            )
        }
    }
}

@Composable
private fun TipTerms(t: LedgerTipDto) {
    MarksyRowCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(t.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead)
            t.direction?.let { SideBadge(it == "SELL") }
            Text(
                listOfNotNull(t.channel?.name, t.caller?.name, LedgerCalls.day(t.firstSeenAt)).joinToString(" · "),
                color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        MarksyStatRow {
            MarksyStat("Entry", (t.enteredPrice ?: LedgerCalls.entryMid(t))?.let { MarksyFormat.rupees(it) } ?: "—", Modifier.weight(1f))
            MarksyStat("Target", t.target?.let { MarksyFormat.rupees(it) } ?: "—", Modifier.weight(1f))
            MarksyStat("Stop", t.stopLoss?.let { MarksyFormat.rupees(it) } ?: "—", Modifier.weight(1f))
        }
    }
}

private fun LazyListScope.tipResultItems(m: TipAgainstIndexDto) {
    // Not measured: one plain sentence and no figures.
    if (!m.measured) {
        item(key = "tip-left-out") { MarksyCard { Text(AgainstIndexCopy.leftOut(m.leftOutReason), color = MarksyTheme.TextSecondary, style = MarksyType.Body) } }
        return
    }
    fun pct(v: BigDecimal?) = v?.let { AgainstIndexCopy.percent(it) } ?: "—"
    fun tone(v: BigDecimal?) = AgainstIndexCopy.toneOf(v).color()
    item(key = "tip-returns") {
        MarksyStatRow {
            MarksyStat("Before costs", pct(m.returnBeforeCosts), Modifier.weight(1f), tone(m.returnBeforeCosts))
            MarksyStat(
                "After costs", pct(m.returnAfterCosts), Modifier.weight(1f), tone(m.returnAfterCosts),
                "${AgainstIndexCopy.percent(m.costRoundTrip, signed = false)} taken off"
            )
        }
    }
    item(key = "tip-index") {
        MarksyStatRow {
            MarksyStat("${AgainstIndexCopy.INDEX}, same days", pct(m.indexReturn), Modifier.weight(1f), tone(m.indexReturn), AgainstIndexCopy.heldNote(m))
            MarksyStat(
                "Edge over the index", pct(m.edgeOverIndex), Modifier.weight(1f), tone(m.edgeOverIndex),
                when (m.beatIndex) { true -> "Beat the index"; false -> "Behind the index"; null -> null }
            )
        }
    }
}

private fun LazyListScope.resultItems(r: RuleBacktestDto) {
    item(key = "result") { RuleResult(r) }
}

/** Verdict against buy and hold, the money over time, three bars on one scale, then trade and fall pills; the rest behind "i". */
@Composable
private fun RuleResult(r: RuleBacktestDto) {
    var open by remember(r) { mutableStateOf(false) }
    val tint = r.toneOf(r.returnPct).color()
    MarksyCard {
        Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(
                    "${r.ruleLabel.ifBlank { r.rule }} · ${r.period}", color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                VerdictPill(SheetVisuals.ruleVerdict(r))
            }
            Text(RuleBacktestCopy.span(r), color = if (r.shorterThanAsked) MarksyTheme.Warning else MarksyTheme.TextMuted, style = MarksyType.Meta)
        }
        val (ruleLine, holdLine) = r.chartLines()
        if (ruleLine.size >= 2) Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
            Box(Modifier.clearAndSetSemantics { contentDescription = "Money over time: this rule ${percentOf(r.returnPct)}, buy and hold ${percentOf(r.buyHoldReturnPct)}" }) {
                ReturnLines(ruleLine, holdLine, tint, MarksySize.ChartMini, dashedColor = MarksyTheme.TextMuted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap, Alignment.End)) {
                LegendLine(tint, dashed = false, "this rule")
                LegendLine(MarksyTheme.TextMuted, dashed = true, "buy and hold")
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            val scale = SheetVisuals.bars(listOf(r.returnPct, r.buyHoldReturnPct, r.indexReturnPct).map { it?.toDouble() })
            ComparisonBar("This rule", percentOf(r.returnPct), scale.shares[0], tint, scale.diverging, description = "This rule ${percentOf(r.returnPct)} after costs")
            ComparisonBar("Buy & hold", percentOf(r.buyHoldReturnPct), scale.shares[1], r.toneOf(r.buyHoldReturnPct).color(), scale.diverging, description = "Buy and hold ${percentOf(r.buyHoldReturnPct)}")
            r.indexReturnPct?.let { index ->
                val name = r.indexName.ifBlank { "The index" }
                ComparisonBar(name, percentOf(index), scale.shares[2], MarksyTheme.TextMuted, scale.diverging, valueColor = MarksyTheme.TextSecondary, description = "$name over the same days ${percentOf(index)}, no costs")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            VerdictPill(SheetVisuals.tradesPill(r))
            VerdictPill("Deepest fall ${percentOf(r.deepestFallPct)}", TrackTone.NEUTRAL)
            Spacer(Modifier.weight(1f))
            MarksyInfoButton(open, { open = !open }, "this result")
        }
        if (open) MarksyInfoNote(SheetVisuals.ruleNotes(r).map { null to it })
    }
}

internal fun BacktestTone.color(): Color = when (this) {
    BacktestTone.GAIN -> MarksyTheme.Positive
    BacktestTone.LOSS -> MarksyTheme.Negative
    BacktestTone.FLAT, BacktestTone.MUTED -> MarksyTheme.TextSecondary
}

private fun percentOf(v: BigDecimal) = MarksyFormat.percent(v.toDouble(), 1)

