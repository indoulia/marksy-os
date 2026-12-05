package com.marksy.os.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.PracticeChargeRates
import com.marksy.os.market.PracticeCompareDto
import com.marksy.os.market.PracticeCompareLine
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.practice.PracticeChargeCopy
import com.marksy.os.practice.PracticeCompareStore
import com.marksy.os.practice.TradingModeStore

// Strategies warm, tip sources cool; you blue and the market grey, as on the board.
private val STRATEGY_COLORS = listOf(MarksyTheme.OrangeDelivery, MarksyTheme.YellowImportant, MarksyTheme.SecondaryCyan)
private val SOURCE_COLORS = listOf(MarksyTheme.PurpleWork, MarksyTheme.EmailBlue)
private const val EARLY_ALPHA = 0.45f

internal enum class CompareMenu { AMOUNT, PERIOD }

/** The block's choices and its last good answer; [data] null hides the block (an old server, offline, nothing to compare). */
@Stable
internal class YouVsMarksyState(private val store: PracticeCompareStore) {
    var amount by mutableIntStateOf(store.amount())
        private set
    var period by mutableStateOf(store.period())
        private set
    var data by mutableStateOf<PracticeCompareDto?>(null)
    var failed by mutableStateOf(false)
    var filter by mutableStateOf(CompareFilter())
    var open by mutableStateOf<String?>(null)
    var menu by mutableStateOf<CompareMenu?>(null)
    var sheet by mutableStateOf(false)
    var info by mutableStateOf(false)

    fun choose(amount: Int = this.amount, period: String = this.period) {
        this.amount = amount
        this.period = period
        store.save(amount, period)
        menu = null
    }
}

@Composable
internal fun rememberYouVsMarksy(repository: MarketIntelligenceRepository, version: Int): YouVsMarksyState {
    val context = LocalContext.current.applicationContext
    val state = remember { YouVsMarksyState(PracticeCompareStore(context.getSharedPreferences(TradingModeStore.NAME, Context.MODE_PRIVATE))) }
    LaunchedEffect(repository, version, state.amount, state.period) {
        val load = YouVsMarksyView.reload(state.data, repository.practiceCompare(state.amount, state.period))
        state.data = load.data
        state.failed = load.failed
    }
    return state
}

/** You vs Marksy: the same amount on you, each strategy, tip sources and the Nifty 50, each after its own costs; never ranked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun YouVsMarksyCard(state: YouVsMarksyState, rates: PracticeChargeRates?) {
    val data = state.data ?: return
    val shown = remember(data, state.filter) { YouVsMarksyView.shown(data.lines, state.filter) }
    val chart = remember(shown) { YouVsMarksyView.chart(shown.lines) }
    val colors = remember(data) { lineColors(data.lines) }
    MarksyCard {
        MarksyInfoCaption(YouVsMarksyView.caption(data.amount), state.info, { state.info = !state.info })
        if (state.info) MarksyInfoNote(YouVsMarksyView.notes(rates))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            MenuPill(YouVsMarksyView.amountLabel(state.amount), Icons.Outlined.Payments, state.menu == CompareMenu.AMOUNT) { state.menu = CompareMenu.AMOUNT.takeIf { state.menu != it } }
            MenuPill(YouVsMarksyView.periodLabel(state.period), Icons.Outlined.CalendarMonth, state.menu == CompareMenu.PERIOD) { state.menu = CompareMenu.PERIOD.takeIf { state.menu != it } }
            Spacer(Modifier.weight(1f))
            FilterButton(state.filter.dirty) { state.sheet = true; state.menu = null }
        }
        when (state.menu) {
            CompareMenu.AMOUNT -> ChoiceRow(YouVsMarksyView.AMOUNTS, state.amount, YouVsMarksyView::amountLabel) { state.choose(amount = it) }
            CompareMenu.PERIOD -> ChoiceRow(YouVsMarksyView.PERIODS, state.period, YouVsMarksyView::periodLabel) { state.choose(period = it) }
            null -> Unit
        }
        if (state.failed) Text(YouVsMarksyView.staleNote(data), color = MarksyTheme.TextMuted, style = MarksyType.Meta)
        chart?.let { c ->
            CompareLines(c, colors, YouVsMarksyView.chartDescription(data.amount, c))
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                Text(YouVsMarksyView.axis(c.from), color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text(YouVsMarksyView.axis(c.to), color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1)
            }
        }
        Column {
            shown.lines.forEachIndexed { i, l ->
                if (i > 0) MarksyDivider()
                CompareRow(l, colors[l.key] ?: MarksyTheme.TextSecondary, state.open == l.key) { state.open = l.key.takeIf { state.open != it } }
            }
            if (shown.lines.isEmpty()) Text("Turn on a line in the filter.", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            if (shown.hiddenEarly > 0) Text(YouVsMarksyView.hiddenNote(shown.hiddenEarly), color = MarksyTheme.TextMuted, style = MarksyType.Meta)
        }
    }
    if (state.sheet) MarksyBottomSheet(onDismissRequest = { state.sheet = false }) {
        FilterSheet(state, YouVsMarksyView.KINDS.filter { k -> data.lines.any { it.kind == k } })
    }
}

/** A filled practice order's charges: the total, then where it went, biggest first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OrderCharges(o: PracticeOrderDto, modifier: Modifier = Modifier) {
    val cost = o.cost?.takeIf { o.filled } ?: return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        VerdictPill(PracticeChargeCopy.total(cost), TrackTone.NEUTRAL, small = true)
        PracticeChargeCopy.pills(o.chargeParts, paise = true).forEach { VerdictPill(it, TrackTone.WARNING, small = true) }
    }
}

@Composable
private fun MenuPill(text: String, icon: ImageVector, open: Boolean, onClick: () -> Unit) {
    Pill(text, selected = open, compact = true, leading = {
        Icon(icon, contentDescription = null, tint = if (open) MarksyTheme.OnAccent else MarksyTheme.TextSecondary, modifier = Modifier.size(MarksySize.IconSmall))
    }, onClick = onClick)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(options: List<T>, chosen: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        options.forEach { o -> Pill(label(o), selected = o == chosen, compact = true) { onPick(o) } }
    }
}

@Composable
private fun FilterButton(dirty: Boolean, onClick: () -> Unit) {
    Box {
        MarksyIconButton(Icons.Default.Tune, if (dirty) "Compare and filter, filters on" else "Compare and filter", onClick, raised = true, small = true)
        if (dirty) Box(
            Modifier.align(Alignment.TopEnd).size(MarksySize.StepDot).clip(CircleShape).background(MarksyTheme.YellowImportant)
                .border(MarksySpace.Border, MarksyTheme.Surface, CircleShape)
        )
    }
}

/** Kept so far for each line on one date axis over a dashed ₹0 line; the market dashed, an early line faint. */
@Composable
private fun CompareLines(chart: CompareChart, colors: Map<String, Color>, description: String) {
    Canvas(Modifier.fillMaxWidth().height(MarksySize.ChartSmall).clearAndSetSemantics { contentDescription = description }) {
        val pad = MarksyDraw.Point.toPx() + MarksyDraw.Inset.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        fun at(p: Pair<Float, Float>) = Offset(pad + p.first * w, pad + p.second * h)
        val dash = PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dash.toPx(), MarksyDraw.DashGap.toPx()))
        val zero = pad + chart.zeroY * h
        drawLine(MarksyTheme.Divider, Offset(0f, zero), Offset(size.width, zero), MarksyDraw.Hairline.toPx(), pathEffect = dash)
        // You last, so your line sits on top.
        chart.lines.asReversed().forEach { cl ->
            val base = colors[cl.line.key] ?: MarksyTheme.TextSecondary
            val color = if (YouVsMarksyView.greyed(cl.line)) base.copy(alpha = EARLY_ALPHA) else base
            val you = cl.line.kind == PracticeCompareLine.YOU
            val pts = cl.points.map(::at)
            if (pts.size > 1) drawPath(
                Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }, color,
                style = Stroke(
                    (if (you) MarksyDraw.Line else MarksyDraw.Fine).toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                    pathEffect = if (cl.line.kind == PracticeCompareLine.NIFTY) dash else null
                )
            )
            pts.lastOrNull()?.let { drawCircle(color, MarksyDraw.Point.toPx(), it) }
        }
    }
}

/** One line: name, kept percent and how long, Earned · Costs · Kept, and on a tap where the costs went. */
@Composable
private fun CompareRow(l: PracticeCompareLine, color: Color, open: Boolean, onToggle: () -> Unit) {
    val greyed = YouVsMarksyView.greyed(l)
    Column(
        Modifier.fillMaxWidth().clip(MarksyShape.Chip)
            .clickable(role = Role.Button, onClickLabel = if (open) "Hide where the costs went" else "Show where the costs went", onClick = onToggle)
            .padding(vertical = MarksySpace.Gap),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            Box(Modifier.size(MarksySize.StepDot).clip(CircleShape).background(if (greyed) color.copy(alpha = EARLY_ALPHA) else color))
            Text(
                l.label, color = if (greyed) MarksyTheme.TextSecondary else MarksyTheme.TextPrimary, style = MarksyType.Subhead,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            VerdictPill(YouVsMarksyView.keptPct(l), small = true)
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.IconSmall))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            Text(YouVsMarksyView.sub(l), color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (greyed) VerdictPill(YouVsMarksyView.EARLY, TrackTone.MUTED, small = true)
        }
        YouVsMarksyView.strip(l)?.let { MoneyStripView(it) }
        if (open) {
            if (l.costTag.isNotBlank()) Text(l.costTag, color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
            CostPills(YouVsMarksyView.costsCaption(l), YouVsMarksyView.costPills(l))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(state: YouVsMarksyState, kinds: List<String>) {
    val f = state.filter
    Column(
        Modifier.fillMaxWidth().padding(horizontal = MarksySpace.Gutter).padding(bottom = MarksySpace.Gutter),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
    ) {
        Text("Compare and filter", color = MarksyTheme.TextPrimary, style = MarksyType.Heading)
        Text("COMPARE WITH", color = MarksyTheme.TextMuted, style = MarksyType.Label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            kinds.forEach { k -> Pill(YouVsMarksyView.kindLabel(k), selected = f.shows(k)) { state.filter = f.toggle(k) } }
        }
        Text("TRADE STYLE", color = MarksyTheme.TextMuted, style = MarksyType.Label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            CompareStyle.entries.forEach { s -> Pill(s.label, selected = f.style == s) { state.filter = f.copy(style = s) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Only lines with 30+ days", color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            MarksySwitch(f.only30, { state.filter = f.copy(only30 = it) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            MarksyButton("Reset", { state.filter = CompareFilter() }, Modifier.weight(1f), style = MarksyButtonStyle.Outlined, enabled = f.dirty)
            MarksyButton("Done", { state.sheet = false }, Modifier.weight(1f))
        }
    }
}

private fun lineColors(lines: List<PracticeCompareLine>): Map<String, Color> {
    var strategy = 0
    var source = 0
    return lines.associate { l ->
        l.key to when (l.kind) {
            PracticeCompareLine.YOU -> MarksyTheme.Info
            PracticeCompareLine.STRATEGY -> STRATEGY_COLORS[strategy++ % STRATEGY_COLORS.size]
            PracticeCompareLine.SOURCE -> SOURCE_COLORS[source++ % SOURCE_COLORS.size]
            else -> MarksyTheme.TextSecondary
        }
    }
}
