package com.marksy.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.marksy.os.market.LedgerCalls
import com.marksy.os.market.LedgerTipDto
import com.marksy.os.market.SeriesPointDto
import com.marksy.os.market.TrustBandDto
import java.time.Duration
import java.time.OffsetDateTime

enum class ReturnRange(val label: String, val days: Long?) { W1("1W", 7), M1("1M", 30), M3("3M", 90), ALL("All", null) }

/** Scorecard drawing math, kept apart from Compose so the numbers are testable. */
object ScorecardGraphics {
    /** A trust ring's filled share; a real score shows at least a sliver, null shows none. */
    fun ringFraction(score: Double?): Float = score?.let { (maxOf(it, 3.0) / 100).coerceIn(0.0, 1.0).toFloat() } ?: 0f

    /** The Trust chips' bands (TipTrack.band); grey when unknown. */
    fun tone(score: Double?): Color = score?.let { trackColor(TipTrack.band(it)) } ?: MarksyTheme.TextMuted

    /** The hero bar as 0-1 shares: the Wilson hit-rate interval, and the observed hit rate that always falls inside it. */
    data class HitRateBar(val low: Float, val high: Float, val marker: Float?)

    fun hitRateBand(band: TrustBandDto?, hitRatePct: Double?): HitRateBar? = band?.let {
        HitRateBar(it.low.toFloat().coerceIn(0f, 1f), it.high.toFloat().coerceIn(0f, 1f), hitRatePct?.let { h -> (h / 100).toFloat().coerceIn(0f, 1f) })
    }

    fun hitRateRangeText(band: TrustBandDto): String = "Hit-rate range ${Math.round(band.low * 100)}–${Math.round(band.high * 100)}%"

    /** By the sign the return prints with at [decimals]; zero at that precision is neutral, none is muted. */
    fun returnTone(fraction: Double?, decimals: Int = 2): Color = fraction?.let { trackColor(TipTrack.returnTone(it, decimals)) } ?: MarksyTheme.TextMuted

    /** Each count's share of the whole; all zero when nothing is counted. */
    fun shares(counts: List<Int>): List<Float> {
        val total = counts.sumOf { maxOf(it, 0) }
        return counts.map { if (total == 0) 0f else maxOf(it, 0).toFloat() / total }
    }

    /** Donut segments as (start, sweep) fractions of the full turn, in the order given. */
    fun donut(counts: List<Int>): List<Pair<Float, Float>> {
        var start = 0f
        return shares(counts).map { sweep -> (start to sweep).also { start += sweep } }
    }

    /** Points 0–1 across and 0 (top) – 1 (bottom) down; the bounds always include zero so the baseline shows. */
    fun chartPoints(values: List<Double>, lo: Double, hi: Double): List<Pair<Float, Float>> {
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val last = (values.size - 1).coerceAtLeast(1)
        return values.mapIndexed { i, v -> (if (values.size == 1) 1f else i.toFloat() / last) to (1 - (v - lo) / span).toFloat().coerceIn(0f, 1f) }
    }

    fun bounds(vararg series: List<Double>): Pair<Double, Double> {
        val all = series.flatMap { it }
        val lo = minOf(0.0, all.minOrNull() ?: 0.0)
        val hi = maxOf(0.0, all.maxOrNull() ?: 0.0)
        return if (hi - lo < 1e-9) (lo - 1) to (hi + 1) else lo to hi
    }

    /** Fitted to realised and zero; promised widens it only within half a span, else pins to the edge above a fifth of headroom. */
    fun returnBounds(realised: List<Double>, promised: List<Double>): Pair<Double, Double> {
        val (rlo, rhi) = bounds(realised)
        val span = rhi - rlo
        val (lo, hi) = bounds(realised, promised.filter { it in rlo - span / 2..rhi + span / 2 })
        return (if (promised.any { it < lo }) lo - span / 5 else lo) to (if (promised.any { it > hi }) hi + span / 5 else hi)
    }

    /** A row's trend from its outcome counts: hits step up, stops step down, expiries hold, spread evenly. */
    fun sparkline(hits: Int, stops: Int, expired: Int, points: Int = 16): List<Double> {
        val counts = listOf(maxOf(hits, 0), maxOf(stops, 0), maxOf(expired, 0))
        val n = counts.sum()
        if (n == 0) return listOf(0.0, 0.0)
        val step = listOf(1.0, -1.0, 0.0)
        val placed = IntArray(3)
        val walk = ArrayList<Double>(n + 1).apply { add(0.0) }
        for (i in 1..n) {
            val pick = (0..2).maxByOrNull { k -> counts[k].toDouble() * i / n - placed[k] }!!
            placed[pick]++
            walk.add(walk.last() + step[pick])
        }
        if (walk.size <= points) return walk
        return (0 until points).map { walk[Math.round(it.toDouble() * (walk.size - 1) / (points - 1)).toInt()] }
    }

    /** Running average (realised, promised) in percent at each point in [range]; a shorter range averages only its own closes. */
    fun window(series: List<SeriesPointDto>, range: ReturnRange): List<Pair<Double, Double>> {
        val end = series.lastOrNull()?.let { instant(it.at) }
        val start = range.days?.let { d -> end?.minus(Duration.ofDays(d)) }
        val first = if (start == null) 0 else series.indexOfFirst { p -> instant(p.at)?.let { !it.isBefore(start) } ?: true }
        if (series.isEmpty() || first < 0) return emptyList()
        var closes = 0
        val counted = series.map { closes += it.n; closes }
        val base = series.getOrNull(first - 1)
        val baseN = counted.getOrNull(first - 1) ?: 0
        return (first until series.size).map { i ->
            val p = series[i]
            val n = (counted[i] - baseN).coerceAtLeast(1)
            // The whole series takes the server's means; a window (or an older backend) divides its own sums.
            if (base == null) (p.realisedAvg ?: (p.realisedCum / n)) * 100 to (p.promisedAvg ?: (p.promisedCum / n)) * 100
            else (p.realisedCum - base.realisedCum) / n * 100 to (p.promisedCum - base.promisedCum) / n * 100
        }
    }

    /** Trust over time on a fixed 0–100 scale: scored points (x 0–1, y 0 top – 1 bottom), the greyed share before the first score, the score now. */
    data class TrustLine(val points: List<Pair<Float, Float>>, val unscored: Float, val now: Int?)

    /** Null when the server sends no trust per point (an older backend). */
    fun trustLine(series: List<SeriesPointDto>): TrustLine? {
        if (series.none { it.completed != null }) return null
        val s = if (series.size == 1) series + series else series
        val last = (s.size - 1).toFloat()
        val first = s.indexOfFirst { it.trustScore != null }
        val points = s.mapIndexedNotNull { i, p -> p.trustScore?.let { i / last to 1 - it.coerceIn(0, 100) / 100f } }
        return TrustLine(points, if (first < 0) 1f else first / last, s.last().trustScore)
    }

    /** The delivered-vs-promised arc: its share of the half turn and colour; a shortfall below zero draws red by its size. */
    fun gauge(realizationPct: Double?): Pair<Float, Color> = when {
        realizationPct == null -> 0f to MarksyTheme.TextMuted
        realizationPct < 0 -> (-realizationPct / 100).coerceIn(0.0, 1.0).toFloat() to MarksyTheme.Negative
        else -> (realizationPct / 100).coerceIn(0.0, 1.0).toFloat() to tone(realizationPct)
    }

    private fun instant(iso: String) = runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()

    /** Where a tip's price stands between stop (0) and target (1): its exit once closed, else its last return from entry. */
    fun levelPosition(t: LedgerTipDto): Float? {
        val stop = t.stopLoss ?: return null
        val target = t.target ?: return null
        if (target == stop) return null
        val entry = LedgerCalls.entryMid(t)
        val sign = if (t.direction == "SELL") -1 else 1
        val move = if (LedgerCalls.isActive(t)) t.latestProgress?.returnToDate else t.actualReturn
        val now = t.exitPrice ?: entry?.let { e -> move?.let { e * (1 + sign * it) } ?: e } ?: return null
        return ((now - stop) / (target - stop)).coerceIn(0.0, 1.0).toFloat()
    }

    fun entryPosition(t: LedgerTipDto): Float? {
        val stop = t.stopLoss ?: return null
        val target = t.target ?: return null
        val entry = LedgerCalls.entryMid(t) ?: return null
        return if (target == stop) null else ((entry - stop) / (target - stop)).coerceIn(0.0, 1.0).toFloat()
    }
}

/** A 0–1 ring; [dashed] draws the grey outline used while a value is unknown; [track] must differ from the surface behind it. */
@Composable
internal fun ValueRing(
    fraction: Float, color: Color, size: Dp, stroke: Dp, dashed: Boolean = false, track: Color = MarksyTheme.SurfaceRaised, content: @Composable BoxScope.() -> Unit = {}
) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx()
            val inset = w / 2
            val arcSize = Size(this.size.width - w, this.size.height - w)
            if (dashed) {
                drawCircle(MarksyTheme.TextMuted, radius = (this.size.minDimension - w) / 2, style = Stroke(MarksyDraw.Fine.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(MarksyDraw.Dash.toPx(), MarksyDraw.DashGap.toPx()))))
            } else {
                drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
                if (fraction > 0f) drawArc(color, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

@Composable
internal fun TrustRing(trust: Int?, size: Dp, stroke: Dp, numberStyle: TextStyle, caption: Boolean = true, track: Color = MarksyTheme.SurfaceRaised) {
    val score = trust?.toDouble()
    ValueRing(ScorecardGraphics.ringFraction(score), ScorecardGraphics.tone(score), size, stroke, dashed = trust == null, track = track) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(trust?.toString() ?: "—", color = if (trust == null) MarksyTheme.TextMuted else MarksyTheme.TextPrimary, style = numberStyle, fontWeight = FontWeight.Bold)
            if (caption) Text("TRUST", color = MarksyTheme.TextSecondary, style = MarksyType.Caption)
        }
    }
}

/** Hit / stop / expired filled, open outlined, each by its share of the calls. */
@Composable
internal fun OutcomeBar(hits: Int, stops: Int, expired: Int, open: Int, modifier: Modifier = Modifier, height: Dp = MarksySize.Bar) {
    val shares = ScorecardGraphics.shares(listOf(hits, stops, expired, open))
    val colors = listOf(MarksyTheme.PrimaryEmerald, MarksyTheme.Negative, MarksyTheme.TextMuted, MarksyTheme.SecondaryCyan)
    Canvas(modifier.fillMaxWidth().height(height).clip(CircleShape).background(MarksyTheme.SurfaceRaised)) {
        var x = 0f
        shares.forEachIndexed { i, s ->
            val w = size.width * s
            if (w > 0f) {
                if (i == 3) {
                    val line = MarksyDraw.Fine.toPx()
                    drawRoundRect(colors[i], Offset(x + line / 2, line / 2), Size(w - line, size.height - line), CornerRadius(size.height / 2), style = Stroke(line))
                } else drawRect(colors[i], Offset(x, 0f), Size(w, size.height))
            }
            x += w
        }
    }
}

/** The Trust rows' bar colours: hit, stop and expired. */
@Composable
internal fun OutcomeLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap), verticalAlignment = Alignment.CenterVertically) {
        listOf("hit" to MarksyTheme.PrimaryEmerald, "stop" to MarksyTheme.Negative, "expired" to MarksyTheme.TextMuted).forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
                Box(Modifier.size(MarksySize.Dot).clip(CircleShape).background(color))
                Text(label, color = MarksyTheme.TextSecondary, style = MarksyType.Caption, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun Sparkline(values: List<Double>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val (lo, hi) = ScorecardGraphics.bounds(values)
        val pts = ScorecardGraphics.chartPoints(values, lo, hi)
        val pad = MarksyDraw.Inset.toPx()
        val path = Path()
        pts.forEachIndexed { i, (x, y) ->
            val px = pad + x * (size.width - 2 * pad)
            val py = pad + y * (size.height - 2 * pad)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, color, style = Stroke(MarksyDraw.Line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A signed return in a tinted capsule; [waiting] marks a call still open with no return yet. */
@Composable
internal fun ReturnBadge(fraction: Double?, style: TextStyle = MarksyType.Body, waiting: Boolean = false) {
    val (fg, bg) = when {
        fraction == null && waiting -> MarksyTheme.SecondaryCyan to MarksyTheme.SecondaryCyan.copy(alpha = MarksyAlpha.Wash)
        fraction == null -> MarksyTheme.TextMuted to MarksyTheme.SurfaceRaised
        else -> when (TipTrack.returnTone(fraction)) {
            TrackTone.POSITIVE -> MarksyTheme.PrimaryEmerald to MarksyTheme.BadgeTradingBg
            TrackTone.NEGATIVE -> MarksyTheme.Negative to MarksyTheme.BadgeUrgentBg
            else -> MarksyTheme.TextSecondary to MarksyTheme.SurfaceRaised
        }
    }
    MarksyChip(bg) { Text(LedgerCalls.returnText(fraction) ?: if (waiting) "Waiting" else "—", color = fg, style = style, fontWeight = FontWeight.Bold, maxLines = 1) }
}

@Composable
internal fun TagChip(text: String, fg: Color = MarksyTheme.TextSecondary, bg: Color = MarksyTheme.SurfaceRaised) = MarksyBadge(text, fg, bg)
