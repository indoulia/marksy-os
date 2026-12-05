package com.marksy.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.MarksyFormat
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.PaperCostPartsDto
import com.marksy.os.market.PaperDayDetailDto
import com.marksy.os.market.PaperDayDto
import com.marksy.os.market.PaperPickDto
import com.marksy.os.market.PaperRecordDto
import com.marksy.os.market.StrategyPicksDto
import java.time.LocalDate

private val WEEKDAYS = listOf("MON", "TUE", "WED", "THU", "FRI")

/** A strategy's paper record: Earned · Costs · Kept, count pills, the day calendar and where the costs went; tap a day for its trades. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperRecordCard(r: PaperRecordDto, onDay: (PaperDayDto) -> Unit, pending: LocalDate? = null, onPending: (LocalDate) -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    val s = r.summary
    MarksyCard {
        MarksyInfoCaption(PaperRecordView.caption(r), open, { open = !open }) {
            if (PaperRecordView.early(s)) VerdictPill(PaperRecordView.EARLY, TrackTone.WARNING, small = true)
        }
        PaperRecordView.strip(s.grossInr, s.costInr, s.netInr)?.let { MoneyStripView(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            PaperRecordView.pills(s).forEach { VerdictPill(it, small = true) }
        }
        DayCalendar(remember(r.days, pending) { PaperRecordView.months(r.days, pending) }, onDay, onPending)
        CostsBlock(s.costInr, s.costParts)
        if (open) MarksyInfoNote(PaperRecordView.notes(r))
    }
}

/** The three figures in one line over one bar: the kept part of the gain in green, the part costs took in amber. */
@Composable
internal fun MoneyStripView(m: MoneyStrip) {
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${m.earned}, ${m.costs}, ${m.kept}" },
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(m.earned, color = MarksyTheme.TextSecondary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(m.costs, color = MarksyTheme.Warning, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(m.kept, color = trackColor(m.keptTone), style = MarksyType.Small, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        // A loss gets a bar too (phone test 2026-12-05): the trading loss in red, then what costs added in amber.
        val share = m.keptShare ?: m.lossShare
        val first = if (m.keptShare != null) MarksyTheme.Positive else MarksyTheme.Negative
        if (share != null) {
            Canvas(Modifier.fillMaxWidth().height(MarksySize.Bar).clip(CircleShape).background(MarksyTheme.SurfaceHigh)) {
                val lead = size.width * share
                drawRect(first, size = Size(lead, size.height))
                drawRect(MarksyTheme.Warning, Offset(lead, 0f), Size(size.width - lead, size.height))
            }
        }
    }
}

/** The cost total, and its parts as pills when the server could rebuild them. */
@Composable
private fun CostsBlock(cost: Double?, parts: PaperCostPartsDto?) {
    val caption = PaperRecordView.costsCaption(cost, parts != null) ?: return
    CostPills(caption, PaperRecordView.costParts(parts, cost))
}

/** A costs caption over its parts as amber pills. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CostPills(caption: String?, pills: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        caption?.let { Text(it, color = MarksyTheme.TextSecondary, style = MarksyType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (pills.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            pills.forEach { VerdictPill(it, TrackTone.WARNING, small = true) }
        }
    }
}

/** One month of weekdays, latest month first shown; a settled day is tinted by its kept result. */
@Composable
private fun DayCalendar(months: List<PaperMonth>, onDay: (PaperDayDto) -> Unit, onPending: (LocalDate) -> Unit) {
    if (months.isEmpty()) return
    var index by remember(months) { mutableIntStateOf(months.lastIndex) }
    val m = months[index.coerceIn(months.indices)]
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PaperRecordView.monthCaption(m.month), color = MarksyTheme.TextSecondary, style = MarksyType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (months.size > 1) {
                MarksyIconButton(Icons.Default.ChevronLeft, "Previous month", { index-- }, enabled = index > 0, small = true)
                MarksyIconButton(Icons.Default.ChevronRight, "Next month", { index++ }, enabled = index < months.lastIndex, small = true)
            }
        }
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
            WEEKDAYS.forEach { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        m.weeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
                week.forEach { cell -> DayCell(cell, Modifier.weight(1f), onDay, onPending) }
            }
        }
    }
}

@Composable
private fun DayCell(cell: PaperCell, modifier: Modifier, onDay: (PaperDayDto) -> Unit, onPending: (LocalDate) -> Unit) {
    val base = modifier.heightIn(min = MarksySize.DayCell).clip(MarksyShape.Chip)
    val inner = Modifier.padding(horizontal = MarksySpace.Tight, vertical = MarksySpace.Hair)
    when (cell) {
        PaperCell.Blank -> Spacer(modifier)
        // Phone test 2026-12-05: a started session showed as a blank cell until it settled.
        is PaperCell.Pending -> {
            val description = PaperRecordView.pendingDescription(cell.date)
            Column(
                base.background(MarksyTheme.BadgeImportantBg).clickable(role = Role.Button, onClickLabel = "Show the day's picks") { onPending(cell.date) }
                    .semantics { contentDescription = description }.then(inner)
            ) {
                Text(cell.date.dayOfMonth.toString(), color = MarksyTheme.TextSecondary, style = MarksyType.PriceLabel, maxLines = 1)
                Text("Pending", color = MarksyTheme.Warning, style = MarksyType.Caption, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                Text(PaperRecordView.pendingCell(cell.date), color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1, softWrap = false)
            }
        }
        is PaperCell.Quiet -> Column(base.background(MarksyTheme.SurfaceRaised).clearAndSetSemantics {}.then(inner)) {
            Text(cell.date.dayOfMonth.toString(), color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1)
        }
        is PaperCell.Day -> {
            val d = cell.record
            val tone = PaperRecordView.dayTone(d)
            val fill = when (tone) {
                TrackTone.POSITIVE -> MarksyTheme.BadgeTradingBg
                TrackTone.NEGATIVE -> MarksyTheme.BadgeUrgentBg
                else -> MarksyTheme.SurfaceHigh
            }
            val description = PaperRecordView.cellDescription(cell.date, d)
            Column(
                base.background(fill).clickable(role = Role.Button, onClickLabel = "Show the day's trades") { onDay(d) }
                    .semantics { contentDescription = description }.then(inner)
            ) {
                Text(cell.date.dayOfMonth.toString(), color = MarksyTheme.TextSecondary, style = MarksyType.PriceLabel, maxLines = 1)
                Text(PaperRecordView.cellKept(d), color = trackColor(tone), style = MarksyType.Caption, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                Text(PaperRecordView.cellIndex(d), color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** A day's sheet: kept, the Nifty, Earned · Costs · Kept, where the costs went, then each trade; [detail] is null while it loads. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperDaySheetContent(day: PaperDayDto, detail: MarketDataState<PaperDayDetailDto>?) {
    var open by remember(day.sessionDate) { mutableStateOf(false) }
    val picks = (detail as? MarketDataState.Loaded)?.value?.picks
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Gutter).padding(bottom = MarksySpace.Gutter),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.CardPadding)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(PaperRecordView.dayTitle(day), color = MarksyTheme.TextPrimary, style = MarksyType.Heading, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            VerdictPill(PaperRecordView.dayKept(day))
            MarksyInfoButton(open, { open = !open }, "this day")
        }
        // Phone test 2026-12-05: the note opened below twenty trades, out of sight of the ⓘ.
        if (open) MarksyInfoNote(PaperRecordView.dayNotes)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            PaperRecordView.dayPills(day, picks).forEach { VerdictPill(it, small = true) }
        }
        PaperRecordView.strip(day.grossInr, day.costInr, day.netInr)?.let { MoneyStripView(it) }
        CostsBlock(day.costInr, day.costParts)
        Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(PaperRecordView.picksCaption(picks.orEmpty()), color = MarksyTheme.TextSecondary, style = MarksyType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                picks != null -> picks.forEach { PickRow(it, day.sessionDate) }
                detail == null || detail == MarketDataState.Loading -> Text("Loading trades…", color = MarksyTheme.TextMuted, style = MarksyType.Small)
                else -> Text("This day's trades aren't available right now.", color = MarksyTheme.TextMuted, style = MarksyType.Small)
            }
        }
    }
}

/** A started session's sheet: when it settles, then the picks it holds. */
@Composable
internal fun PendingDaySheetContent(day: LocalDate, picks: StrategyPicksDto?) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Gutter).padding(bottom = MarksySpace.Gutter),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.CardPadding)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(MarksyFormat.weekdayDay(day), color = MarksyTheme.TextPrimary, style = MarksyType.Heading, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            VerdictPill(PaperRecordView.pendingPill(day))
        }
        val items = picks?.items.orEmpty()
        Text(PaperRecordView.pendingPicksCaption(items.size), color = MarksyTheme.TextSecondary, style = MarksyType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        items.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(p.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val short = p.side == "SHORT"
                MarksyBadge(p.side, if (short) MarksyTheme.Negative else MarksyTheme.Positive, if (short) MarksyTheme.BadgeUrgentBg else MarksyTheme.BadgeTradingBg)
            }
        }
    }
}

@Composable
private fun PickRow(p: PaperPickDto, sessionDate: String) {
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(p.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(PaperRecordView.pickKept(p), color = trackColor(PaperRecordView.pickTone(p)), style = MarksyType.Small, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text(PaperRecordView.pickLine(p, sessionDate), color = MarksyTheme.TextMuted, style = MarksyType.Meta)
    }
}
