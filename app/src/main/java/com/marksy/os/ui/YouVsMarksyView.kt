package com.marksy.os.ui

import androidx.compose.ui.graphics.Color
import com.marksy.os.MarksyFormat
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.PracticeChargeRates
import com.marksy.os.market.PracticeCompareDto
import com.marksy.os.market.PracticeCompareLine
import com.marksy.os.practice.PracticeChargeCopy
import com.marksy.os.practice.PracticeCompareStore
import com.marksy.os.practice.PracticeCost
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** Board "Trade style": a style keeps you and the index fund, which are neither. */
internal enum class CompareStyle(val label: String, val tradeStyle: String?) { ALL("All", null), SAME_DAY("Intraday", "same-day"), HELD("A few days", "held") }

/** Which lines the block shows; tip sources start off, as on the board. */
internal data class CompareFilter(
    val you: Boolean = true, val strategies: Boolean = true, val nifty: Boolean = true, val sources: Boolean = false,
    val style: CompareStyle = CompareStyle.ALL, val only30: Boolean = false
) {
    val dirty: Boolean get() = this != CompareFilter()

    fun shows(kind: String): Boolean = when (kind) {
        PracticeCompareLine.YOU -> you
        PracticeCompareLine.STRATEGY -> strategies
        PracticeCompareLine.SOURCE -> sources
        PracticeCompareLine.NIFTY -> nifty
        else -> false
    }

    fun toggle(kind: String): CompareFilter = when (kind) {
        PracticeCompareLine.YOU -> copy(you = !you)
        PracticeCompareLine.STRATEGY -> copy(strategies = !strategies)
        PracticeCompareLine.SOURCE -> copy(sources = !sources)
        PracticeCompareLine.NIFTY -> copy(nifty = !nifty)
        else -> this
    }
}

/** The block's answer after a load: [data] null hides it; [failed] when a reload failed and [data] is the last good one. */
internal class CompareLoad(val data: PracticeCompareDto?, val failed: Boolean)

internal class CompareShown(val lines: List<PracticeCompareLine>, val hiddenEarly: Int)

/** A line's points on a shared date axis: x and y each 0..1, y from the top. */
internal class CompareChartLine(val line: PracticeCompareLine, val points: List<Pair<Float, Float>>)

internal class CompareChart(val lines: List<CompareChartLine>, val zeroY: Float, val from: LocalDate, val to: LocalDate)

/** You vs Marksy's words and numbers, kept apart from Compose so they are testable. Lines are compared, never ranked. */
internal object YouVsMarksyView {
    const val EARLY = PaperRecordView.EARLY
    private const val EARLY_DAYS = 30
    val AMOUNTS = listOf(10_000, 50_000, 100_000, 500_000, 1_000_000)
    val PERIODS = PracticeCompareStore.PERIODS
    val KINDS = listOf(PracticeCompareLine.YOU, PracticeCompareLine.STRATEGY, PracticeCompareLine.SOURCE, PracticeCompareLine.NIFTY)
    private val LAKH = BigDecimal(100_000)
    private val THOUSAND = BigDecimal(1_000)
    private val TEN_THOUSAND = BigDecimal(10_000)
    // marksy-api lab.BENCHMARK: the modelled index fund's 0.05% a year.
    private const val INDEX_FUND_PER_10K = 5.0

    /** Worth a block only with something to set beside the index. */
    fun worthShowing(d: PracticeCompareDto): Boolean = d.lines.any { it.kind != PracticeCompareLine.NIFTY }

    /**
     * A first answer must be worth a block, else it stays hidden; once shown, a failed reload keeps [previous] and its
     * controls ([CompareLoad.failed]), so the user can switch back.
     */
    fun reload(previous: PracticeCompareDto?, answer: MarketDataState<PracticeCompareDto>): CompareLoad {
        val value = (answer as? MarketDataState.Loaded)?.value
        return when {
            previous == null -> CompareLoad(value?.takeIf(::worthShowing), failed = false)
            value != null && value.lines.isNotEmpty() -> CompareLoad(value, failed = false)
            else -> CompareLoad(previous, failed = true)
        }
    }

    fun staleNote(d: PracticeCompareDto): String = "Couldn't update. Showing ${MarksyFormat.rupees(d.amount.toDouble(), 0)} · ${periodLabel(d.period)}."

    fun shown(lines: List<PracticeCompareLine>, f: CompareFilter): CompareShown {
        val picked = lines.filter { f.shows(it.kind) && (f.style.tradeStyle == null || !judged(it) || it.tradeStyle == f.style.tradeStyle) }
        val kept = picked.filterNot { f.only30 && greyed(it) }
        return CompareShown(kept, picked.size - kept.size)
    }

    private fun judged(l: PracticeCompareLine) = l.kind == PracticeCompareLine.STRATEGY || l.kind == PracticeCompareLine.SOURCE

    /** Only a strategy or tip source is too early to judge; you and the market are what they are. */
    fun greyed(l: PracticeCompareLine): Boolean = judged(l) && l.early

    fun hiddenNote(n: Int): String = "$n ${if (n == 1) "line" else "lines"} hidden: under 30 days"

    fun kindLabel(kind: String): String = when (kind) {
        PracticeCompareLine.YOU -> "You"
        PracticeCompareLine.STRATEGY -> "Strategies"
        PracticeCompareLine.SOURCE -> "Tip sources"
        PracticeCompareLine.NIFTY -> "Nifty 50"
        else -> kind
    }

    fun amountLabel(amount: Int): String {
        val v = BigDecimal(amount)
        return if (v >= LAKH) "₹${v.divide(LAKH).stripTrailingZeros().toPlainString()}L" else "₹${v.divide(THOUSAND).stripTrailingZeros().toPlainString()}K"
    }

    fun periodLabel(period: String): String = if (period == PracticeCompareStore.DEFAULT_PERIOD) "All" else period

    fun caption(amount: Int): String = "YOU VS MARKSY · ${MarksyFormat.rupees(amount.toDouble(), 0)} · AFTER COSTS"

    /** The kinds asked of the server, which starts "All" at the earliest one asked; style and 30+ days stay on the phone. */
    fun requestKinds(f: CompareFilter): List<String> = KINDS.filter(f::shows)

    /** Each line its own hue: you Info, the index grey, strategies then sources along one palette (phone test 2026-12-05). */
    fun lineColors(lines: List<PracticeCompareLine>): Map<String, Color> {
        var next = 0
        return lines.associate { l ->
            l.key to when (l.kind) {
                PracticeCompareLine.YOU -> MarksyTheme.Info
                PracticeCompareLine.NIFTY -> MarksyTheme.TextSecondary
                else -> MarksyTheme.ChartLines[next++ % MarksyTheme.ChartLines.size]
            }
        }
    }

    fun sub(l: PracticeCompareLine): String {
        val days = if (greyed(l)) "${l.days} of $EARLY_DAYS days" else "${l.days} ${if (l.days == 1) "day" else "days"}"
        // Phone test 2026-12-05: Overview's Nifty is close to close; this one is a fund bought at the first day's open.
        if (l.kind == PracticeCompareLine.NIFTY) return "$days · index fund" + (l.points.minOfOrNull { it.date }?.let { " from ${MarksyFormat.day(it)} open" } ?: "") + ", after its fee"
        return "$days · ${styleWords(l.tradeStyle)}"
    }

    private fun styleWords(tradeStyle: String): String = when (tradeStyle) {
        "same-day" -> "same-day trades"
        "held" -> "held shares"
        "mixed" -> "shares and strategies"
        else -> tradeStyle
    }

    fun keptPct(l: PracticeCompareLine): Verdict = Verdict(MarksyFormat.percent(l.keptPct.toDouble(), 2), if (greyed(l)) TrackTone.MUTED else tone(l.keptInr))

    fun strip(l: PracticeCompareLine): MoneyStrip? = PaperRecordView.strip(l.earnedInr.toDouble(), l.costInr.toDouble(), l.keptInr.toDouble())
        ?.let { if (greyed(l)) it.copy(keptTone = TrackTone.MUTED) else it }

    fun costsCaption(l: PracticeCompareLine): String? = PaperRecordView.costsCaption(l.costInr.toDouble(), l.costParts != null)

    fun costPills(l: PracticeCompareLine): List<String> = PracticeChargeCopy.pills(l.costParts, paise = false, total = l.costInr)

    fun chart(lines: List<PracticeCompareLine>): CompareChart? {
        val dates = lines.flatMap { l -> l.points.map { it.date } }.distinct().sorted()
        if (dates.isEmpty()) return null
        val at = dates.withIndex().associate { it.value to it.index }
        val values = lines.flatMap { l -> l.points.map { it.keptInr.toDouble() } } + 0.0
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val last = (dates.size - 1).coerceAtLeast(1).toFloat()
        fun y(v: Double) = ((hi - v) / span).toFloat()
        return CompareChart(
            lines.map { l -> CompareChartLine(l, l.points.map { p -> at.getValue(p.date) / last to y(p.keptInr.toDouble()) }) },
            y(0.0), dates.first(), dates.last()
        )
    }

    fun chartDescription(amount: Int, chart: CompareChart): String =
        "Kept on ${MarksyFormat.rupees(amount.toDouble(), 0)} from ${MarksyFormat.day(chart.from)} to ${MarksyFormat.day(chart.to)}: " +
            chart.lines.joinToString(", ") { "${it.line.label} ${MarksyFormat.signedRupees(it.line.keptInr.toDouble(), 0)}" }

    fun axis(d: LocalDate): String = MarksyFormat.day(d).uppercase()

    /** Costs in rupees per ₹10,000: the held round trip from the server's own [rates], left out without them. */
    fun notes(rates: PracticeChargeRates?): List<Pair<String?, String>> {
        val held = rates?.let { r ->
            val buy = PracticeCost.charge(r, TradeSide.BUY, TEN_THOUSAND).total
            val sell = PracticeCost.charge(r, TradeSide.SELL, TEN_THOUSAND).total
            "Shares held for days about ${whole(buy + sell)} to buy and sell, ${whole(r.dpInr)} of it the DP charge on the sale."
        }
        return listOf(
            null to "The same amount on the same days for every line. Kept is what is left after costs, and each line pays what its kind of trade really costs at a discount broker. A line counts only from the day it started; nothing is filled in before that.",
            "Costs per ₹10,000" to listOfNotNull(
                "Same-day trades about ${MarksyFormat.rupees(PaperRecordView.ROUND_TRIP_PER_10K, 0)} a round trip.", held,
                "The Nifty 50 index fund about ${MarksyFormat.rupees(INDEX_FUND_PER_10K, 0)} a year."
            ).joinToString(" "),
            EARLY to "Under $EARLY_DAYS days of results: too early to judge. It could be luck.",
            "Where the costs went" to "Tap a line for its STT, stamp duty, exchange and SEBI fees, GST, DP charge and price slip."
        )
    }

    private fun whole(v: BigDecimal) = MarksyFormat.rupees(v.setScale(0, RoundingMode.HALF_UP).toDouble(), 0)

    private fun tone(v: BigDecimal): TrackTone = when (v.setScale(0, RoundingMode.HALF_UP).signum()) {
        1 -> TrackTone.POSITIVE
        -1 -> TrackTone.NEGATIVE
        else -> TrackTone.NEUTRAL
    }
}
