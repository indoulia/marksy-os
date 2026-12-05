package com.marksy.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.MarksyFormat
import com.marksy.os.market.AlsoTippedDto
import com.marksy.os.market.LedgerCalls
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.ProgressPointDto
import com.marksy.os.market.ScorecardSource
import com.marksy.os.market.TargetProgressView
import java.time.LocalDate
import java.time.ZoneId

/** One tip in a bottom sheet: its track, the price since it was tipped, prices, scores, other sources and the way out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TipSheet(
    m: TipCardModel, repository: MarketIntelligenceRepository?, onDismiss: () -> Unit, onTrade: (TradeIntent) -> Unit,
    onOpenStock: (String) -> Unit, onScore: (ScorecardSource) -> Unit, impliedStatus: String? = null
) {
    val t = m.ledger
    val progress by produceState<List<ProgressPointDto>>(emptyList(), t?.tipId) {
        value = t?.tipId?.takeIf { it.isNotEmpty() }?.let { id -> (repository?.tipProgress(id) as? MarketDataState.Loaded)?.value }.orEmpty()
    }
    var daily by remember { mutableStateOf<AlsoTippedDto?>(null) }
    if (t != null && repository != null) daily?.let { o -> DayByDayDialog(repository, t, o) { daily = null } }
    MarksyBottomSheet(onDismissRequest = onDismiss) {
        TipSheetContent(m, progress, onTrade, onOpenStock, onScore, impliedStatus) { daily = it }
    }
}

@Composable
internal fun TipSheetContent(
    m: TipCardModel, progress: List<ProgressPointDto>, onTrade: (TradeIntent) -> Unit, onOpenStock: (String) -> Unit, onScore: (ScorecardSource) -> Unit,
    impliedStatus: String? = null, onSourceRow: (AlsoTippedDto) -> Unit
) {
    val t = m.ledger
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Wide).padding(bottom = MarksySpace.Wide),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.CardPadding)
    ) {
        SheetHeader(m, impliedStatus)
        if (m.scores.isNotEmpty()) ScoreLines(m.scores, onScore)
        m.track?.let { track ->
            Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                PriceTrackView(track, backdrop = MarksyTheme.SurfaceRaised, large = true, block = false)
                TrackLegend(track)
            }
        }
        m.ledger?.takeIf(LedgerCalls::isOpen)?.let(LedgerCalls::targetProgress)?.let { TargetProgressRow(it) }
        m.track?.let { PriceChart(it, progress) }
        SheetPrices(m, progress)
        if (t != null && t.alsoBy.isNotEmpty()) AlsoTippedBy(t, onRow = onSourceRow)
        t?.tipId?.takeIf { it.isNotEmpty() }?.let { id -> TestThisButton(TestThisRequest(m.symbol, null, id, fromTip = true), "Test this tip") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            (m.trade ?: m.track?.takeIf { it.live }?.let { TipTrack.trade(m.symbol, it) })?.let { trade -> MarksyButton("${if (trade.side == TradeSide.SELL) "Sell" else "Buy"} ${m.symbol}", { onTrade(trade) }, Modifier.weight(1f)) }
            MarksyButton("View stock", { onOpenStock(m.symbol) }, Modifier.weight(1f), style = MarksyButtonStyle.Outlined, color = MarksyTheme.TextPrimary)
        }
    }
}

/** Each marker the track draws, in its own shape and colour, with its word. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackLegend(track: PriceTrack) {
    val marks = TipTrack.legend(track)
    if (marks.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.CardPadding), verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        marks.forEach { (mark, word) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
                MarkGlyph(mark, track)
                Text(word, color = MarksyTheme.TextSecondary, style = MarksyType.Caption, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MarkGlyph(mark: TrackMark, track: PriceTrack) {
    val tone = trackColor(track.tone)
    val now = if (track.live) (if (track.returnFraction == null) MarksyTheme.TextPrimary else tone) else MarksyTheme.TextMuted
    Canvas(Modifier.size(MarksyDraw.Swatch)) {
        val c = Offset(size.width / 2, size.height / 2)
        val line = MarksyDraw.Line.toPx()
        when (mark) {
            TrackMark.RING -> drawCircle(MarksyTheme.TextPrimary, size.minDimension / 2 - line, c, style = Stroke(line))
            TrackMark.TICK -> MarksyDraw.Tick.toPx().let { w -> drawRoundRect(MarksyTheme.Warning, Offset(c.x - w / 2, 0f), Size(w, size.height), CornerRadius(w / 2)) }
            TrackMark.ZONE -> MarksyDraw.Zone.toPx().let { h ->
                val top = Offset(0f, c.y - h / 2)
                drawRoundRect(MarksyTheme.BadgeImportantBg, top, Size(size.width, h), CornerRadius(MarksyDraw.Corner.toPx()))
                drawRoundRect(MarksyTheme.Warning, top, Size(size.width, h), CornerRadius(MarksyDraw.Corner.toPx()), style = Stroke(MarksyDraw.Hairline.toPx()))
            }
            TrackMark.DOT -> drawCircle(now, size.minDimension / 2 - line, c)
            TrackMark.DIAMOND -> (size.minDimension * 0.7f).let { side ->
                rotate(45f, c) { drawRoundRect(tone, Offset(c.x - side / 2, c.y - side / 2), Size(side, side), CornerRadius(MarksyDraw.Corner.toPx())) }
            }
        }
    }
}

/** A bar from stop to target, filled to the server's stored close with a tick where the tip was bought; the details behind "i". */
@Composable
private fun TargetProgressRow(p: TargetProgressView) {
    var open by remember(p) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Icon(Icons.Outlined.Flag, contentDescription = null, tint = MarksyTheme.Positive, modifier = Modifier.size(MarksySize.IconSmall))
            p.share?.let { share ->
                val ahead = p.start?.let { share >= it } ?: true
                Canvas(Modifier.width(MarksySize.ProgressWidth).height(MarksySize.BarThick).clearAndSetSemantics {}) {
                    val r = size.height / 2
                    drawRoundRect(MarksyTheme.SurfaceHigh, cornerRadius = CornerRadius(r))
                    if (share > 0f) drawRoundRect(if (ahead) MarksyTheme.Positive else MarksyTheme.Negative, size = Size(size.width * share, size.height), cornerRadius = CornerRadius(r))
                    p.start?.let { s -> drawLine(MarksyTheme.TextPrimary, Offset(size.width * s, 0f), Offset(size.width * s, size.height), MarksyDraw.Line.toPx()) }
                }
            }
            Text(p.line, color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            MarksyInfoButton(open, { open = !open }, "progress to target")
        }
        if (open) MarksyInfoNote(p.notes.map { null to it })
    }
}

/** The sheet for a tip known only by id; a tip the ledger cannot serve says why in a dialog. */
@Composable
internal fun TipSheetFor(
    repository: MarketIntelligenceRepository, tipId: String, onDismiss: () -> Unit, onTrade: (TradeIntent) -> Unit,
    onOpenStock: (String) -> Unit, onScore: (ScorecardSource) -> Unit
) {
    val detail by produceState<MarketDataState<com.marksy.os.market.TipDetailDto>>(MarketDataState.Loading, tipId) { value = repository.tipDetail(tipId) }
    val t = (detail as? MarketDataState.Loaded)?.value?.ledger
    val quotes = rememberUpstoxQuotes(remember(t?.symbol) { listOfNotNull(t?.symbol) })
    val freshness = rememberFeedFreshness()
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    when {
        t != null -> TipSheet(
            TipCards.ledger(t, quotes[t.symbol]?.lastPrice, today, quotes[t.symbol]?.let { CallPrice.streaming(it, freshness, today) } == true),
            repository, onDismiss, onTrade, onOpenStock, onScore
        )
        detail is MarketDataState.Loading -> Unit
        else -> MarksyDialog(
            onDismissRequest = onDismiss,
            title = { Text("Tip") },
            text = {
                Text(
                    when (val d = detail) {
                        is MarketDataState.Error -> d.message
                        MarketDataState.Unavailable -> "Sign in to your Marksy account in More."
                        else -> "This tip is not in the ledger yet."
                    }, color = MarksyTheme.TextSecondary
                )
            },
            confirmButton = { MarksyButton("Done", onDismiss, style = MarksyButtonStyle.Text) }
        )
    }
}

@Composable
private fun SheetHeader(m: TipCardModel, impliedStatus: String?) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(m.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                SideBadge(m.sell)
                TipTrack.shownStatus(m.status, impliedStatus)?.let { Text(it, color = trackColor(m.statusTone), style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            val meta = TipTrack.sheetMeta(m.meta, recommendedCell = m.track?.recommendedText != null)
            if (meta.isNotEmpty()) Text(meta, color = MarksyTheme.TextMuted, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
            m.ledger?.let(LedgerCalls::exitReason)?.let { Text(it, color = MarksyTheme.Warning, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        m.returnFraction?.let { r ->
            Column(horizontalAlignment = Alignment.End) {
                Text(TipTrack.percent(r).orEmpty(), color = trackColor(m.track?.tone ?: TipTrack.returnTone(r)), style = MarksyType.Title)
                Text("from entry", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
            }
        }
    }
}

/** The closes since the tip, between dashed target and stop lines; hidden until the backend sends two closes. */
@Composable
private fun PriceChart(track: PriceTrack, progress: List<ProgressPointDto>) {
    val points = progress.mapNotNull { p -> p.close?.let { p.sessionDate to it } }
    if (points.size < 2) return
    val pulse = rememberPulse(track.live && track.streaming)
    val line = if (track.returnFraction == null) MarksyTheme.TextPrimary else trackColor(track.tone)
    val levels = listOfNotNull(track.stop, track.target, track.recommended, track.entryRef) + points.map { it.second }
    val lo = levels.min(); val hi = levels.max()
    val measurer = rememberTextMeasurer()
    val entryLabel = MarksyType.Caption.copy(color = MarksyTheme.TextMuted)
    Column(Modifier.fillMaxWidth().clip(MarksyShape.Field).background(MarksyTheme.Background).padding(MarksySpace.ListGap), verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        Box(Modifier.fillMaxWidth().height(MarksySize.ChartSmall)) {
            Canvas(Modifier.fillMaxSize()) {
                val pad = MarksySpace.Gap.toPx()
                fun y(v: Double) = if (hi == lo) size.height / 2 else (pad + (1 - (v - lo) / (hi - lo)) * (size.height - 2 * pad)).toFloat()
                fun x(i: Int) = size.width * i / (points.size - 1)
                val dash = PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dash.toPx(), MarksyDraw.DashGap.toPx()))
                val hairline = MarksyDraw.Hairline.toPx()
                track.target?.let { drawLine(MarksyTheme.Positive, Offset(0f, y(it)), Offset(size.width, y(it)), hairline, pathEffect = dash) }
                track.stop?.let { drawLine(MarksyTheme.Negative, Offset(0f, y(it)), Offset(size.width, y(it)), hairline, pathEffect = dash) }
                track.entryRef?.let {
                    drawLine(MarksyTheme.TextMuted, Offset(0f, y(it)), Offset(size.width, y(it)), hairline, pathEffect = PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dot.toPx(), MarksyDraw.Dash.toPx())))
                    val label = measurer.measure("Entry", entryLabel)
                    drawText(label, topLeft = Offset((size.width - label.size.width) / 2, (y(it) - label.size.height).coerceAtLeast(0f)))
                }
                val path = Path().apply { points.forEachIndexed { i, (_, v) -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
                drawPath(path, line, style = Stroke(MarksyDraw.Line.toPx(), join = StrokeJoin.Round))
                val r = MarksyDraw.Marker.toPx()
                track.recommended?.let { v ->
                    drawCircle(MarksyTheme.Background, r, Offset(r, y(v)))
                    drawCircle(MarksyTheme.TextPrimary, r, Offset(r, y(v)), style = Stroke(MarksyDraw.Line.toPx()))
                }
                val end = Offset(x(points.size - 1), y(points.last().second))
                pulseRing(pulse.value, end, r, line)
                drawCircle(line, r, end)
            }
            // The labels sit on the chart's fill so the dashed lines pass behind them.
            track.target?.let { Text("Target ${TipTrack.price(it)}", color = MarksyTheme.Positive, style = MarksyType.Caption, modifier = Modifier.align(Alignment.TopStart).background(MarksyTheme.Background).padding(end = MarksySpace.Tight)) }
            track.stop?.let { Text("Stop ${TipTrack.price(it)}", color = MarksyTheme.Negative, style = MarksyType.Caption, modifier = Modifier.align(Alignment.BottomStart).background(MarksyTheme.Background).padding(end = MarksySpace.Tight)) }
        }
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
        val days = points.map { (d, _) -> TipTrack.date(d) }
        val shown = listOf(0, points.size / 2, points.size - 1).distinct()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            shown.forEach { i -> Text(days[i]?.let { if (it == today) "today" else MarksyFormat.day(it) } ?: points[i].first, color = MarksyTheme.TextMuted, style = MarksyType.Caption) }
        }
    }
}

private data class SheetCell(val caption: String, val value: String, val color: Color, val note: String?)

@Composable
private fun SheetPrices(m: TipCardModel, progress: List<ProgressPointDto>) {
    val track = m.track
    val t = m.ledger
    val quotes = rememberUpstoxQuotes(remember(m.symbol) { listOf(m.symbol) })
    val feed = rememberFeedFreshness()
    val now = CallPrice.of(quotes[m.symbol], feed, t?.targetProgress?.price, t?.targetProgress?.priceAt, LocalDate.now(ZoneId.of("Asia/Kolkata")))
    val (best, worst) = TipTrack.extremes(progress)
    val tone = track?.let { trackColor(it.tone) } ?: MarksyTheme.TextPrimary
    val cells = listOfNotNull(
        track?.recommendedText?.let { SheetCell("RECOMMENDED", it, MarksyTheme.TextPrimary, t?.firstSeenAt?.let(TipTrack::dayTime)) },
        track?.entryText?.let { SheetCell("ENTRY", it, MarksyTheme.Warning, if (track.bought) t?.enteredOn?.let(TipTrack::date)?.let { d -> "bought ${MarksyFormat.day(d)}" } else null) },
        // A stored close names its day in the caption; a quote says how live it is.
        track?.currentText?.let { SheetCell(track.currentCaption, it, if (track.live && track.returnFraction != null) tone else MarksyTheme.TextPrimary, now.label?.takeIf { track.closeCaption == null && quotes[m.symbol] != null }) },
        track?.slot?.let { SheetCell(it.caption, it.text.substringBefore(" · "), if (it.exited) tone else MarksyTheme.TextSecondary, it.note) },
        best?.let { (v, d) -> SheetCell("BEST", TipTrack.percent(v).orEmpty(), trackColor(TipTrack.returnTone(v)), d) },
        worst?.let { (v, d) -> SheetCell("WORST", TipTrack.percent(v).orEmpty(), trackColor(TipTrack.returnTone(v)), d) }
    )
    CellGrid(cells.map { c -> { CellBox(c.caption, c.value, c.color, c.note) } })
}

@Composable
private fun CellGrid(cells: List<@Composable () -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        cells.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                row.forEach { cell -> Box(Modifier.weight(1f)) { cell() } }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) {} }
            }
        }
    }
}

@Composable
private fun CellBox(caption: String, value: String, color: Color, note: String?, onClick: (() -> Unit)? = null, suffix: String? = null) {
    Column(
        Modifier.fillMaxWidth().clip(MarksyShape.Chip).background(MarksyTheme.SurfaceHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = MarksySpace.ListGap, vertical = MarksySpace.Gap),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)
    ) {
        Text(caption, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = color, style = MarksyType.Subhead, maxLines = 1)
            suffix?.let { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1) }
        }
        note?.let { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** TRUST and PREDICTION as two label-left lines right under the header; each Trust value opens its source's record. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScoreLines(scores: List<SheetScore>, onScore: (ScorecardSource) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        MarksyDivider()
        scores.groupBy { it.caption }.forEach { (caption, values) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(caption, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1)
                FlowRow(Modifier.padding(start = MarksySpace.Gap), horizontalArrangement = Arrangement.spacedBy(MarksySpace.CardPadding, Alignment.End)) {
                    values.forEach { s -> ScoreValue(s, s.source?.let { src -> { onScore(src) } }) }
                }
            }
        }
        MarksyDivider()
    }
}

@Composable
private fun ScoreValue(s: SheetScore, onClick: (() -> Unit)?) {
    Row(
        (if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = MarksySpace.Hair),
        verticalAlignment = Alignment.CenterVertically
    ) {
        s.name?.let { Text("$it ", color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
        Text(s.score?.toString() ?: "—", color = s.score?.let { trackColor(TipTrack.band(it)) } ?: MarksyTheme.TextMuted, style = MarksyType.Body, fontWeight = FontWeight.Bold, maxLines = 1)
        s.note?.let { Text((if (s.name != null) " · " else " ") + it, color = MarksyTheme.TextMuted, style = MarksyType.Small, maxLines = 1) }
        if (onClick != null) Text(" ›", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
    }
}

@Composable
private fun AlsoTippedBy(t: com.marksy.os.market.LedgerTipDto, onRow: (AlsoTippedDto) -> Unit) {
    Column {
        Text("ALSO TIPPED BY · ${t.alsoBy.size}", color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, modifier = Modifier.padding(bottom = MarksySpace.Tight))
        t.alsoBy.forEach { o ->
            MarksyDivider()
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Day by day") { onRow(o) }.padding(vertical = MarksySpace.Inner), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(TipTrack.alsoSource(t, o), TipTrack.alsoWhen(t, o)).joinToString(" · "),
                    color = MarksyTheme.TextPrimary, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                o.recommendedPrice?.let { Text(TipTrack.price(it), color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 1, modifier = Modifier.padding(start = MarksySpace.Gap)) }
            }
        }
    }
}

