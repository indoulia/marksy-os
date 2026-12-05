package com.marksy.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.marksy.os.EmptyState
import com.marksy.os.MarksyFormat
import com.marksy.os.market.CallerScorecardDto
import com.marksy.os.market.FollowKey
import com.marksy.os.market.Follows
import com.marksy.os.market.HorizonHitDto
import com.marksy.os.market.LedgerCalls
import com.marksy.os.market.LedgerTipDto
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.ScorecardBodyDto
import com.marksy.os.market.ScorecardDetailDto
import com.marksy.os.market.ScorecardPeriod
import com.marksy.os.market.ScorecardQuery
import com.marksy.os.market.ScorecardSource
import com.marksy.os.market.ScorecardSources
import com.marksy.os.market.ScorecardTrustDto
import com.marksy.os.market.SeriesPointDto
import com.marksy.os.market.SourceAgainstIndexDto
import com.marksy.os.market.TopSymbolDto

private const val RECENT_PREVIEW = 5
private const val NOW_ALPHA = .45f
// Narrower than this the "not scored yet" label would wrap to a column of letters.
private const val UNSCORED_LABEL_SHARE = .2f

private val HorizonShort = mapOf("INTRADAY" to "Intraday", "UP_TO_1_WEEK" to "≤ 1 week", "UP_TO_1_MONTH" to "≤ 1 month", "LONGER_THAN_1_MONTH" to "> 1 month")

/** One channel, finfluencer or engine: its trust score and why, outcomes, returns, horizons, then its tips and who tips there. */
@Composable
internal fun ScorecardDetailScreen(
    repository: MarketIntelligenceRepository, source: ScorecardSource, query: ScorecardQuery, bottomPadding: Dp,
    followed: Set<FollowKey>?, onToggleFollow: (FollowKey, String, Boolean) -> Unit, onBack: () -> Unit,
    onOpenSource: (ScorecardSource) -> Unit, onOpenStock: (String) -> Unit, filter: FloatingAction? = null,
    onPeriod: ((ScorecardPeriod) -> Unit)? = null
) {
    val state by produceState<MarketDataState<ScorecardDetailDto>>(MarketDataState.Loading, source, query) { value = repository.scorecardDetail(source, query) }
    val againstIndex = rememberSourceAgainstIndex(repository, source, query)
    var ticket by remember { mutableStateOf<TradeIntent?>(null) }
    ticket?.let { TradeTicketSheet(it) { ticket = null } }
    ScorecardDetailContent(
        state, source, bottomPadding, followed, onToggleFollow, onBack, onOpenSource, onOpenStock, againstIndex, filter, query = query, onPeriod = onPeriod
    ) { tipId, dismiss ->
        TipSheetFor(
            repository, tipId, onDismiss = dismiss, onTrade = { dismiss(); ticket = it },
            onOpenStock = { dismiss(); onOpenStock(it) }, onScore = { dismiss(); onOpenSource(it) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScorecardDetailContent(
    state: MarketDataState<ScorecardDetailDto>, source: ScorecardSource, bottomPadding: Dp,
    followed: Set<FollowKey>?, onToggleFollow: (FollowKey, String, Boolean) -> Unit, onBack: () -> Unit,
    onOpenSource: (ScorecardSource) -> Unit, onOpenStock: (String) -> Unit,
    againstIndex: MarketDataState<SourceAgainstIndexDto>? = null,
    filter: FloatingAction? = null,
    query: ScorecardQuery? = null,
    onPeriod: ((ScorecardPeriod) -> Unit)? = null,
    tipSheet: @Composable (String, () -> Unit) -> Unit = { _, _ -> }
) {
    var openTip by remember(source) { mutableStateOf<String?>(null) }
    openTip?.let { id -> tipSheet(id) { openTip = null } }
    var allRecent by remember(source) { mutableStateOf(false) }
    val d = (state as? MarketDataState.Loaded)?.value
    val name = d?.card?.name ?: source.name
    val via = d?.let { Follows.via(it) }
    val notice = rememberNotice()
    Column(Modifier.fillMaxSize().background(MarksyTheme.Background)) {
        DetailHeader(
            name, d?.let(ScorecardSources::kind), d?.let { Follows.isFollowing(followed, source.followKey, it.card.following, via) }, onBack, filter
        ) { follow ->
            if (d != null && Follows.throughChannel(followed, source.followKey, via)) notice(Follows.throughChannelText(name, d.card.channelName)) else onToggleFollow(source.followKey, name, follow)
        }
        MarksyList(Modifier.weight(1f), bottom = bottomPadding) {
            when {
                d != null -> {
                    item(key = "score") { ScoreCard(d, againstIndex) }
                    ScorecardGraphics.trustLine(d.series)?.let { line ->
                        item(key = "trust-over-time") { TrustOverTimeCard(line, d.series, d.card.body.trust.minimumCompleted, query, onPeriod) }
                    }
                    item(key = "tiles") { Tiles(d) }
                    if (againstIndex.shown()) item(key = "against-index") { AgainstIndexCard(againstIndex) }
                    item(key = "outcomes") { Outcomes(d) }
                    if (d.series.isNotEmpty()) item(key = "returns") { ReturnsCard(d.series) }
                    d.byHorizon.filter { it.completed > 0 }.takeIf { it.isNotEmpty() }?.let { rows -> item(key = "horizon") { HorizonCard(rows) } }
                    if (d.recent.isNotEmpty()) item(key = "recent") {
                        MarksyCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Caption("RECENT TIPS", Modifier.weight(1f))
                                if (d.recent.size > RECENT_PREVIEW) Text(
                                    if (allRecent) "Show less" else "Show all ${d.recent.size}", color = MarksyTheme.PrimaryEmerald, style = MarksyType.Meta, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, modifier = Modifier.clip(MarksyShape.Chip).clickable(role = Role.Button) { allRecent = !allRecent }.padding(vertical = MarksySpace.Tight)
                                )
                            }
                            Column {
                                (if (allRecent) d.recent else d.recent.take(RECENT_PREVIEW)).forEach { t ->
                                    MarksyDivider()
                                    RecentRow(t) { openTip = t.tipId }
                                }
                            }
                        }
                    }
                    d.callers?.takeIf { it.isNotEmpty() }?.let { callers ->
                        item(key = "callers") {
                            MarksyCard {
                                Caption("FINFLUENCERS IN THIS CHANNEL")
                                Column {
                                    callers.forEach { c ->
                                        MarksyDivider()
                                        CallerRow(c) { onOpenSource(ScorecardSource.caller(c)) }
                                    }
                                }
                            }
                        }
                    }
                    if (d.topSymbols.isNotEmpty()) item(key = "symbols") {
                        FlowRow(
                            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner),
                            verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner), itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Caption("MOST TIPPED")
                            d.topSymbols.forEach { s -> SymbolChip(s) { onOpenStock(s.symbol) } }
                        }
                    }
                }
                state is MarketDataState.Unavailable -> item { EmptyState("Marksy is not connected", "Sign in to your Marksy account in More.") }
                state is MarketDataState.Error -> item { EmptyState("Scorecard unavailable", state.message) }
                else -> item { MarksyLoader("Loading ${source.name}…") }
            }
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1, modifier = modifier)

// The filter sits in the header here: floating, it covered the returns chart (phone 2026-12-04).
@Composable
private fun DetailHeader(name: String, kind: String?, following: Boolean?, onBack: () -> Unit, filter: FloatingAction?, onFollow: (Boolean) -> Unit) {
    // The star's 44dp touch box sits 4dp outside its circle, so the end inset is 4dp short of the gutter.
    Row(
        Modifier.fillMaxWidth().padding(start = MarksySpace.Gutter, end = MarksySpace.Section, top = MarksySpace.Tight, bottom = MarksySpace.Tight),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)
    ) {
        HeaderIconBadge(Icons.Default.ChevronLeft, "Back to Trust", onBack)
        Column(Modifier.weight(1f).heightIn(min = MarksySize.Touch), verticalArrangement = Arrangement.Center) {
            Text(name, color = MarksyTheme.TextPrimary, style = MarksyType.Heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
            kind?.let { Text(it, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        filter?.let { HeaderFilterButton(it) }
        following?.let { FollowStar(it, name, onFollow, size = MarksySize.HeaderButton) }
    }
}

@Composable
private fun HeaderFilterButton(action: FloatingAction) {
    Box {
        HeaderIconBadge(action.icon, action.label, action.onClick)
        if (action.active) Box(
            Modifier.align(Alignment.TopEnd).size(MarksySize.ActiveDot).clip(CircleShape).background(MarksyTheme.YellowImportant)
                .border(MarksySpace.BorderRing, MarksyTheme.Background, CircleShape)
        )
    }
}

@Composable
private fun ScoreCard(d: ScorecardDetailDto, againstIndex: MarketDataState<SourceAgainstIndexDto>?) {
    val b = d.card.body
    val score = b.trust.trustScore
    var how by remember { mutableStateOf(false) }
    MarksyCard {
        Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(score?.toString() ?: "—", color = score?.let { trackColor(TipTrack.band(it)) } ?: MarksyTheme.TextMuted, style = MarksyType.Display, maxLines = 1, modifier = Modifier.alignByBaseline())
                Text("/ 100 trust", color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 1, modifier = Modifier.alignByBaseline())
                Text(
                    "${b.counts.completed} closed · ${b.counts.open} open", color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1,
                    modifier = Modifier.weight(1f).alignByBaseline(), textAlign = TextAlign.End
                )
            }
            MarksyInfoButton(how, { how = !how }, "how this score is made")
        }
        if (how) MarksyInfoNote(listOf(null to TrustModel.scoreWhy(b.trust, engine = d.card.engine == true)))
        HitRateBand(d)
        var why by remember { mutableStateOf(false) }
        MarksyButton("Why this score?", onClick = { why = true }, style = MarksyButtonStyle.Text)
        if (why) WhyScoreSheet(b, engine = d.card.engine == true, againstIndex, d.card.name) { why = false }
    }
}

/** A source's score explained with its own numbers, then how its closed tips did against the index. */
@Composable
internal fun WhyScoreSheet(
    b: ScorecardBodyDto, engine: Boolean, againstIndex: MarketDataState<SourceAgainstIndexDto>? = null, name: String? = null, onDismiss: () -> Unit
) {
    MarksyBottomSheet(onDismissRequest = onDismiss) { WhyScoreContent(b, engine, againstIndex, name) }
}

/** The sheet for a source known only by id (the stock page): its record and its read against the index load when it opens. */
@Composable
internal fun WhyScoreSheetFor(repository: MarketIntelligenceRepository, source: ScorecardSource, engine: Boolean, onDismiss: () -> Unit) {
    val query = remember { ScorecardQuery() }
    val detail by produceState<MarketDataState<ScorecardDetailDto>>(MarketDataState.Loading, source) { value = repository.scorecardDetail(source, query) }
    val againstIndex = rememberSourceAgainstIndex(repository, source, query)
    MarksyBottomSheet(onDismissRequest = onDismiss) {
        when (val d = detail) {
            is MarketDataState.Loaded -> WhyScoreContent(d.value.card.body, d.value.card.engine ?: engine, againstIndex, d.value.card.name)
            is MarketDataState.Error -> Text(d.message, color = MarksyTheme.TextSecondary, style = MarksyType.Body, modifier = Modifier.padding(MarksySpace.Wide))
            MarketDataState.Unavailable -> Text("Sign in to your Marksy account in More.", color = MarksyTheme.TextSecondary, style = MarksyType.Body, modifier = Modifier.padding(MarksySpace.Wide))
            else -> MarksyLoader("Loading ${source.name}…")
        }
    }
}

/** Verdict, ring and hit/miss split, the score's sum as three tiles, then the index bars; each paragraph sits behind its block's "i". */
@Composable
private fun WhyScoreContent(b: ScorecardBodyDto, engine: Boolean, againstIndex: MarketDataState<SourceAgainstIndexDto>?, name: String?) {
    val t = b.trust
    val (measures, sum, rests, blind) = remember(b, engine) { TrustModel.why(b, engine) }
    var aboutOpen by remember { mutableStateOf(false) }
    var sumOpen by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Wide).padding(bottom = MarksySpace.Wide),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Section)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text("Trust", color = MarksyTheme.TextPrimary, style = MarksyType.Heading, modifier = Modifier.weight(1f))
                VerdictPill(SheetVisuals.trustVerdict(t))
                MarksyInfoButton(aboutOpen, { aboutOpen = !aboutOpen }, "the Trust score")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Section)) {
                Box(Modifier.clearAndSetSemantics { contentDescription = SheetVisuals.ringDescription(t) }) {
                    TrustRing(t.trustScore, MarksySize.OrbSmall, MarksySize.Bar, MarksyType.Heading, caption = false, track = MarksyTheme.SurfaceHigh)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                    Text(
                        listOfNotNull(name, "${b.counts.completed} closed tips").joinToString(" · "), color = MarksyTheme.TextSecondary, style = MarksyType.Small,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    SplitBar(SheetVisuals.outcomeSplit(b.counts))
                }
            }
            if (aboutOpen) MarksyInfoNote(listOf(measures, rests, blind))
        }
        Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            MarksyInfoCaption(t.trustScore?.let { "HOW THE $it IS MADE" } ?: "HOW A SCORE IS MADE", sumOpen, { sumOpen = !sumOpen })
            ScoreSum(t)
            if (sumOpen) MarksyInfoNote(listOf(sum))
        }
        if (againstIndex != null && againstIndex.shown()) AgainstIndexBlock(againstIndex, "AFTER COSTS, PER TIP")
    }
}

/** Low-end hit rate × gain-vs-loss factor = score; until scored, the closed tips a score needs. */
@Composable
private fun ScoreSum(t: ScorecardTrustDto) {
    val score = t.trustScore
    val low = t.wilsonLowerBound
    val quality = t.returnQuality
    if (score == null || low == null || quality == null) {
        if (t.minimumCompleted > 0) ComparisonBar(
            "Closed tips", "${t.completed} / ${t.minimumCompleted}", SheetVisuals.progress(t.completed, t.minimumCompleted), MarksyTheme.Warning, diverging = false,
            description = "${t.completed} of the ${t.minimumCompleted} closed tips a score needs"
        )
        return
    }
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        SumTile("HIT RATE, LOW END", MarksyFormat.percent(low * 100, 0, signed = false), MarksyTheme.TextPrimary, Modifier.weight(1f))
        Text("×", color = MarksyTheme.TextMuted, style = MarksyType.Body)
        SumTile("GAIN VS LOSS", MarksyFormat.number(TrustModel.returnFactor(quality), 2), MarksyTheme.TextPrimary, Modifier.weight(1f))
        Text("=", color = MarksyTheme.TextMuted, style = MarksyType.Body)
        SumTile("TRUST", "$score", trackColor(TipTrack.band(score)), Modifier.weight(1f))
    }
}

@Composable
private fun SumTile(caption: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier.clip(MarksyShape.Chip).background(MarksyTheme.SurfaceHigh).padding(vertical = MarksySpace.Gap, horizontal = MarksySpace.Tight),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)
    ) {
        Text(caption, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 2, textAlign = TextAlign.Center)
        Text(value, color = color, style = MarksyType.Lead, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The likely hit-rate range shaded on 0–100 with the observed rate marked; a progress line until a source is scored. */
@Composable
private fun HitRateBand(d: ScorecardDetailDto) {
    val b = d.card.body
    val t = b.trust
    val hit = b.performance.hitRatePct
    val band = d.trustBand
    val bar = ScorecardGraphics.hitRateBand(band, hit)
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        Canvas(Modifier.fillMaxWidth().height(MarksySize.Strip)) {
            val mid = size.height / 2
            val h = MarksySize.BarWide.toPx()
            val r = h / 2
            val span = size.width - h
            drawLine(MarksyTheme.SurfaceRaised, Offset(r, mid), Offset(size.width - r, mid), h, StrokeCap.Round)
            if (bar != null) {
                drawLine(MarksyTheme.Positive.copy(alpha = .35f), Offset(r + span * bar.low, mid), Offset(r + span * bar.high, mid), h, StrokeCap.Round)
                bar.marker?.let { m -> (r + span * m).let { x -> drawLine(MarksyTheme.TextPrimary, Offset(x, 0f), Offset(x, size.height), MarksyDraw.Tick.toPx(), StrokeCap.Round) } }
            } else if (t.minimumCompleted > 0) {
                val done = (t.completed.toFloat() / t.minimumCompleted).coerceIn(0f, 1f)
                if (done > 0f) drawLine(MarksyTheme.TextMuted, Offset(r, mid), Offset(r + span * done, mid), h, StrokeCap.Round)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (band != null) {
                Text(hit?.let { "hit rate ${MarksyFormat.percent(it, 0, signed = false)}" }.orEmpty(), color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1)
                Text(
                    "likely ${Math.round(band.low * 100)}–${Math.round(band.high * 100)}% with ${t.completed} closed",
                    color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1
                )
            } else Text(TrustModel.progress(b).second, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1)
        }
    }
}

@Composable
private fun Tiles(d: ScorecardDetailDto) {
    val p = d.card.body.performance
    val ret = p.avgActualReturn
    MarksyStatRow(Modifier.height(IntrinsicSize.Min)) {
        MarksyStat("Avg from entry", LedgerCalls.returnText(ret) ?: "—", Modifier.weight(1f).fillMaxHeight(), ret?.let { ScorecardGraphics.returnTone(it) } ?: MarksyTheme.TextPrimary)
        val promised = TrustModel.promised(d.card.body)
        MarksyStat(
            "₹100 promised", promised?.let { "₹${it.rupees}" } ?: "—", Modifier.weight(1f).fillMaxHeight(),
            promised?.let { if (it.gain) MarksyTheme.Positive else MarksyTheme.Negative } ?: MarksyTheme.TextPrimary, note = promised?.let { if (it.gain) "made" else "lost" }
        )
        MarksyStat("Avg days", p.avgDaysToCompletion?.let { MarksyFormat.number(it, 1) } ?: "—", Modifier.weight(1f).fillMaxHeight(), note = "to close")
    }
}

@Composable
private fun Outcomes(d: ScorecardDetailDto) {
    val c = d.card.body.counts
    MarksyCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caption("OUTCOMES", Modifier.weight(1f))
            if (c.invalidated > 0) Text("${c.invalidated} voided before buy · not scored", color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1)
        }
        OutcomeBar(c.successful, c.failed, c.expired, c.open, height = MarksySize.BarWide)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("Target" to c.successful, "Stop" to c.failed, "Expired" to c.expired, "Open" to c.open).forEach { (label, n) ->
                Text("$label $n", color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 1)
            }
        }
    }
}

/** Trust re-scored at each close in the period: grey until it can be scored, a faint line at the score now; the pills set the period. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrustOverTimeCard(
    line: ScorecardGraphics.TrustLine, series: List<SeriesPointDto>, need: Int, query: ScorecardQuery?, onPeriod: ((ScorecardPeriod) -> Unit)?
) {
    var how by remember { mutableStateOf(false) }
    val tint = ScorecardGraphics.tone(line.now?.toDouble())
    MarksyCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Caption("TRUST OVER TIME", Modifier.weight(1f))
            line.now?.let { LegendLine(tint.copy(alpha = NOW_ALPHA), dashed = true, "now $it") }
            MarksyInfoButton(how, { how = !how }, "trust over time")
        }
        if (how) MarksyInfoNote(listOf(null to "Trust is re-scored each time a tip closes, from this period's closed tips so far. Grey until $need have closed; the faint line is the score now."))
        TrustChart(line, tint, series)
        if (query != null && onPeriod != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            TrustModel.periodPills(query).forEach { (p, label) -> Pill(label, selected = query.period == p, compact = true) { onPeriod(p) } }
        }
    }
}

/** A fixed 0–100 scale: the unscored start greyed, the score-now line dashed and faint, the trust line in [tint]. */
@Composable
private fun TrustChart(line: ScorecardGraphics.TrustLine, tint: Color, series: List<SeriesPointDto>) {
    val first = series.firstNotNullOfOrNull { it.trustScore }
    val description = if (line.now == null) "Trust over time: not scored yet" else
        "Trust over time: " + (if (line.unscored > 0f) "not scored at first, then " else "") + "$first, now ${line.now} of 100"
    Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        Column(Modifier.height(MarksySize.ChartMini), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
            listOf("100", "50", "0").forEach { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
            Box(Modifier.fillMaxWidth().height(MarksySize.ChartMini).clearAndSetSemantics { contentDescription = description }) {
                Canvas(Modifier.matchParentSize()) {
                    val pad = MarksyDraw.Inset.toPx()
                    fun y(f: Float) = pad + f * (size.height - 2 * pad)
                    val greyEnd = size.width * line.unscored
                    if (greyEnd > 0f) drawRoundRect(MarksyTheme.SurfaceRaised, Offset.Zero, Size(greyEnd, size.height), CornerRadius(MarksyDraw.Corner.toPx()))
                    listOf(0f, .5f, 1f).forEach { g -> drawLine(MarksyTheme.Divider, Offset(0f, y(g)), Offset(size.width, y(g)), MarksyDraw.Hairline.toPx()) }
                    line.now?.let { now ->
                        val ny = y(1 - now.coerceIn(0, 100) / 100f)
                        drawLine(
                            tint.copy(alpha = NOW_ALPHA), Offset(greyEnd, ny), Offset(size.width, ny), MarksyDraw.Hairline.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dash.toPx(), MarksyDraw.DashGap.toPx()))
                        )
                    }
                    val pts = line.points.map { (x, f) -> Offset(x * size.width, y(f)) }
                    if (pts.size > 1) drawPath(
                        Path().apply { pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } },
                        tint, style = Stroke(MarksyDraw.Line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    pts.lastOrNull()?.let { drawCircle(tint, MarksyDraw.Tick.toPx(), it) }
                }
                if (line.unscored >= UNSCORED_LABEL_SHARE) Box(Modifier.fillMaxWidth(line.unscored).fillMaxHeight(.5f), contentAlignment = Alignment.Center) {
                    Text("not scored yet", color = MarksyTheme.TextMuted, style = MarksyType.Caption, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(series.first().at, series.last().at).forEach { Text(LedgerCalls.day(it), color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1) }
            }
        }
    }
}

/** Cumulative returns tip by tip: what the source delivered against what its targets promised. */
@Composable
private fun ReturnsCard(series: List<SeriesPointDto>) {
    val points = if (series.size == 1) series + series else series
    val realised = points.map { it.realisedCum * 100 }
    val promised = points.map { it.promisedCum * 100 }
    // returnTone takes a fraction; `realised` is already in percent.
    val tint = ScorecardGraphics.returnTone(points.last().realisedCum)
    MarksyCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Caption("RETURNS · MADE VS PROMISED", Modifier.weight(1f))
            LegendLine(tint, dashed = false, "made")
            LegendLine(MarksyTheme.TextSecondary, dashed = true, "promised")
        }
        ReturnLines(realised, promised, tint)
    }
}

/** Two percent series over their zero line: [solid] in [tint] over a dashed [dashed]; also Test this's money over time. */
@Composable
internal fun ReturnLines(
    solid: List<Double>, dashed: List<Double>, tint: Color, height: Dp = MarksySize.ChartMini, dashedColor: Color = MarksyTheme.TextSecondary
) {
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val (lo, hi) = ScorecardGraphics.bounds(solid, dashed)
        val pad = MarksyDraw.Inset.toPx()
        fun at(p: Pair<Float, Float>) = Offset(p.first * size.width, pad + p.second * (size.height - 2 * pad))
        fun line(pts: List<Offset>) = Path().apply { pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        val zero = at(0f to ScorecardGraphics.chartPoints(listOf(0.0), lo, hi).first().second).y
        drawLine(MarksyTheme.Divider, Offset(0f, zero), Offset(size.width, zero), MarksyDraw.Hairline.toPx())
        drawPath(line(ScorecardGraphics.chartPoints(dashed, lo, hi).map(::at)), dashedColor, style = Stroke(MarksyDraw.Fine.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dash.toPx(), MarksyDraw.DashGap.toPx()))))
        drawPath(line(ScorecardGraphics.chartPoints(solid, lo, hi).map(::at)), tint, style = Stroke(MarksyDraw.Line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun LegendLine(color: Color, dashed: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        Canvas(Modifier.size(MarksyDraw.Swatch, MarksyDraw.Tick)) {
            drawLine(
                color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), MarksyDraw.Line.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dash.toPx(), MarksyDraw.DashGap.toPx())) else null
            )
        }
        Text(label, color = MarksyTheme.TextSecondary, style = MarksyType.Caption, maxLines = 1)
    }
}

@Composable
private fun HorizonCard(rows: List<HorizonHitDto>) {
    MarksyCard {
        Caption("TARGET HIT BY HORIZON")
        rows.forEach { h ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text(HorizonShort[h.horizon] ?: h.horizon, color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 1, modifier = Modifier.width(MarksySize.ColumnLabel))
                Box(Modifier.weight(1f).height(MarksySize.Dot).clip(CircleShape).background(MarksyTheme.Track)) {
                    val share = ((h.hitRatePct ?: 0.0) / 100).coerceIn(0.0, 1.0).toFloat()
                    if (share > 0f) Box(Modifier.fillMaxWidth(share).fillMaxHeight().clip(CircleShape).background(MarksyTheme.Positive))
                }
                Row(Modifier.width(MarksySize.ColumnLabel), horizontalArrangement = Arrangement.End) {
                    Text(h.hitRatePct?.let { MarksyFormat.percent(it, 0, signed = false) } ?: "—", color = MarksyTheme.TextPrimary, style = MarksyType.Small, maxLines = 1)
                    Text(" · ${h.completed}", color = MarksyTheme.TextMuted, style = MarksyType.Small, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun RecentRow(t: LedgerTipDto, onClick: () -> Unit) {
    val ret = if (LedgerCalls.isActive(t)) t.latestProgress?.returnToDate else t.actualReturn
    Row(
        Modifier.fillMaxWidth().heightIn(min = MarksySize.Touch).clickable(role = Role.Button, onClickLabel = "Open ${t.symbol} tip", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            Text(t.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            t.direction?.let { SideBadge(it == "SELL") }
            Text("· ${LedgerCalls.day(t.firstSeenAt)}", color = MarksyTheme.TextMuted, style = MarksyType.Small, maxLines = 1)
        }
        Text(TipTrack.status(t), color = trackColor(TipTrack.statusTone(t)), style = MarksyType.Meta, maxLines = 1)
        Text((LedgerCalls.returnText(ret) ?: "—") + " ›", color = ScorecardGraphics.returnTone(ret), style = MarksyType.Body, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun CallerRow(c: CallerScorecardDto, onClick: () -> Unit) {
    val h = c.scorecard
    Row(
        Modifier.fillMaxWidth().heightIn(min = MarksySize.Touch).clickable(role = Role.Button, onClickLabel = "Open ${c.name} record", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
    ) {
        Text(c.name, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            "${h.completed} closed" + (h.hitRatePct?.let { " · ${MarksyFormat.percent(it, 0, signed = false)} hit" } ?: ""),
            color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1
        )
        ScoreBadge(h.trustScore)
    }
}

@Composable
private fun SymbolChip(s: TopSymbolDto, onClick: () -> Unit) {
    val ret = s.avgActualReturn
    MarksyChip(MarksyTheme.SurfaceRaised, onClick = onClick, onClickLabel = "View ${s.symbol}") {
        Text("${s.symbol} ${s.calls}", color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1)
        ret?.let { Text(" · " + MarksyFormat.percent(it * 100, 1), color = ScorecardGraphics.returnTone(it, decimals = 1), style = MarksyType.Meta, maxLines = 1) }
    }
}
