package com.marksy.os.ui

import com.marksy.os.MarksyFormat
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.PaperCostPartsDto
import com.marksy.os.market.PaperDayDto
import com.marksy.os.market.PaperPickDto
import com.marksy.os.market.PaperRecordDto
import com.marksy.os.market.PaperRecordSummaryDto
import com.marksy.os.practice.PracticeChargeCopy
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/**
 * Earned, costs and kept side by side; [keptShare] is the part of a gain left after costs (null with nothing earned);
 * [lossShare] is a trading loss's part of all that was lost, the rest being costs (null unless Earned is below zero).
 */
internal data class MoneyStrip(val earned: String, val costs: String, val kept: String, val keptTone: TrackTone, val keptShare: Float?, val lossShare: Float? = null)

/** One weekday of the paper calendar: outside the month, no settled day, a settled day, or a started day still to settle. */
internal sealed interface PaperCell {
    object Blank : PaperCell
    data class Quiet(val date: LocalDate) : PaperCell
    data class Day(val date: LocalDate, val record: PaperDayDto) : PaperCell
    data class Pending(val date: LocalDate) : PaperCell
}

/** A month's Monday-to-Friday rows, only the weeks the record spans. */
internal data class PaperMonth(val month: YearMonth, val weeks: List<List<PaperCell>>)

/** The paper record block and day sheet's words and numbers, kept apart from Compose so they are testable. */
internal object PaperRecordView {
    const val EARLY = "Early, not proven"
    private const val DASH = "—"
    private const val NIFTY = "Nifty 50"
    // A realistic intraday round trip (brokerage, STT, exchange and SEBI, GST, stamp, price slip) per ₹10,000 traded.
    const val ROUND_TRIP_PER_10K = 16.0

    fun shown(state: MarketDataState<PaperRecordDto>): PaperRecordDto? = (state as? MarketDataState.Loaded)?.value?.takeIf { it.days.isNotEmpty() }

    fun early(s: PaperRecordSummaryDto): Boolean = s.daysToLook > 0

    fun caption(r: PaperRecordDto): String = "PAPER RECORD" + (r.capitalInr?.let { " · ON ${rupees(it.toDouble())}" } ?: "")

    fun strip(gross: Double?, cost: Double?, net: Double?): MoneyStrip? {
        if (gross == null && cost == null && net == null) return null
        val share = if (gross != null && gross > 0 && net != null) (net / gross).coerceIn(0.0, 1.0).toFloat() else null
        val loss = if (gross != null && gross < 0) (-gross / (-gross + (cost ?: 0.0).coerceAtLeast(0.0))).toFloat() else null
        return MoneyStrip(
            "Earned ${gross?.let(::rupees) ?: DASH}", "Costs ${cost?.let { rupees(-it) } ?: DASH}", "Kept ${net?.let(::rupees) ?: DASH}",
            net?.let { tone(it, 0) } ?: TrackTone.NEUTRAL, share, loss
        )
    }

    /** Counts, never a ranking; muted until the first look. */
    fun pills(s: PaperRecordSummaryDto): List<Verdict> {
        val tone = if (early(s)) TrackTone.MUTED else TrackTone.NEUTRAL
        return listOfNotNull(
            Verdict("Up ${s.daysUp} of ${s.days} ${plural(s.days, "day")}", tone),
            Verdict("Beat Nifty ${s.daysBeatIndex} of ${s.days}", tone),
            s.deepestFallInr?.let { Verdict("Deepest fall ${rupees(-it)}", tone) },
            Verdict("Next look in ${s.daysToLook} ${plural(s.daysToLook, "day")}", tone).takeIf { s.daysToLook > 0 }
        )
    }

    /** Whole-rupee pills, biggest first; with [total], rounding lands on the largest so they add up to the total shown. */
    fun costParts(p: PaperCostPartsDto?, total: Double? = null): List<String> {
        if (p == null) return emptyList()
        val parts = listOf(
            "Broker" to p.brokerInr, "STT" to p.sttInr, "Exchange & SEBI" to p.exchangeSebiInr, "GST" to p.gstInr,
            "Stamp duty" to p.stampInr, "Price slip" to p.slippageInr, "DP charge" to p.dpInr
        ).sortedByDescending { it.second }
        val whole = PracticeChargeCopy.wholeParts(parts.map { BigDecimal.valueOf(it.second) }, total?.let(BigDecimal::valueOf))
        return parts.zip(whole).filter { (_, v) -> v.signum() != 0 }.map { (part, v) -> "${part.first} ${rupees(v.toDouble())}" }
    }

    fun costsCaption(cost: Double?, hasParts: Boolean): String? = cost?.let { (if (hasParts) "WHERE THE COSTS WENT" else "COSTS") + " · " + rupees(it) }

    /** Costs as whole rupees per ₹10,000 of the paper amount, per day. */
    fun costPer10k(r: PaperRecordDto): Int? {
        val s = r.summary
        if (s.days <= 0) return null
        val perDayPct = s.costPct?.let { it / s.days } ?: run {
            val cost = s.costInr ?: return null
            val capital = r.capitalInr?.takeIf { it > 0 } ?: return null
            cost / capital * 100 / s.days
        }
        return (perDayPct * 100).roundToInt()
    }

    fun notes(r: PaperRecordDto): List<Pair<String?, String>> {
        val s = r.summary
        val fall = s.deepestFallInr?.let { inr ->
            val pct = s.deepestFallPct?.let { p -> r.capitalInr?.let { ", ${MarksyFormat.percent(p, 1, signed = false)} of ${rupees(it.toDouble())}" } } ?: ""
            "Deepest fall" to "The most the running total fell below its best so far: ${rupees(inr)}$pct."
        }
        return listOfNotNull(
            (null to "Early: ${s.days} of the ${s.minDays} settled days a first look needs. This could be luck; nothing here is proven.").takeIf { early(s) },
            "Earned · Costs · Kept" to "Earned is what the trades made before costs. Costs are brokerage, taxes, exchange fees and price slip. Kept is what is left: the real result.",
            "Costs" to (costPer10k(r)?.let { "Costs averaged ${rupees(it.toDouble())} per ₹10,000 a day. " } ?: "") +
                "A realistic same-day round trip is about ${rupees(ROUND_TRIP_PER_10K)} per ₹10,000.",
            "Beat Nifty" to "The days its kept percent was above the $NIFTY's that day.",
            fall,
            "Days" to "Paper results only. Percents are of the paper amount, added day by day. Tap a day for its trades; a grey day had no session; a pending day settles the next weekday morning."
        )
    }

    /** The started session (the strategy's picks) when it is newer than every settled day: it settles at the next weekday's check. */
    fun pendingDay(picksSession: String?, days: List<PaperDayDto>): LocalDate? {
        val session = picksSession?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val last = days.mapNotNull { runCatching { LocalDate.parse(it.sessionDate) }.getOrNull() }.maxOrNull()
        return session.takeIf { last == null || it > last }
    }

    // marksy-api confirms a session at 03:15 UTC on the next weekday.
    fun settlesOn(day: LocalDate): LocalDate = generateSequence(day.plusDays(1)) { it.plusDays(1) }.first { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }

    fun pendingCell(day: LocalDate): String = "settles ${MarksyFormat.weekday(settlesOn(day))}"

    fun pendingPill(day: LocalDate): Verdict = Verdict("Settles ${MarksyFormat.weekdayDay(settlesOn(day))}", TrackTone.WARNING)

    fun pendingDescription(day: LocalDate): String = "${MarksyFormat.weekdayDay(day)}: pending, settles ${MarksyFormat.weekdayDay(settlesOn(day))}"

    fun months(days: List<PaperDayDto>, pending: LocalDate? = null): List<PaperMonth> {
        val byDate = days.mapNotNull { d -> runCatching { LocalDate.parse(d.sessionDate) }.getOrNull()?.let { it to d } }.toMap()
        val first = (byDate.keys + listOfNotNull(pending)).minOrNull() ?: return emptyList()
        val last = (byDate.keys + listOfNotNull(pending)).max()
        return generateSequence(YearMonth.from(first)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(last) }.map { ym ->
            val weeks = generateSequence(ym.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) { it.plusWeeks(1) }
                .takeWhile { it <= ym.atEndOfMonth() }
                .filter { monday -> !monday.plusDays(4).isBefore(first) && !monday.isAfter(last) }
                .map { monday ->
                    (0L..4L).map { i ->
                        val d = monday.plusDays(i)
                        when {
                            YearMonth.from(d) != ym -> PaperCell.Blank
                            d == pending && d !in byDate -> PaperCell.Pending(d)
                            else -> byDate[d]?.let { PaperCell.Day(d, it) } ?: PaperCell.Quiet(d)
                        }
                    }
                }
                .filter { w -> w.any { it != PaperCell.Blank } }
                .toList()
            PaperMonth(ym, weeks)
        }.filter { it.weeks.isNotEmpty() }.toList()
    }

    fun monthCaption(ym: YearMonth): String = "${MarksyFormat.monthYear(ym).uppercase()} · KEPT · ${NIFTY.uppercase()}"

    fun cellKept(d: PaperDayDto): String = d.netInr?.let { MarksyFormat.signedRupees(it, 0) } ?: MarksyFormat.percent(d.netPct, 2)

    fun cellIndex(d: PaperDayDto): String = d.indexPct?.let { MarksyFormat.percent(it, 1) } ?: DASH

    fun dayTone(d: PaperDayDto): TrackTone = d.netInr?.let { tone(it, 0) } ?: tone(d.netPct, 2)

    fun cellDescription(date: LocalDate, d: PaperDayDto): String =
        "${MarksyFormat.weekdayDay(date)}: kept ${cellKept(d)}, " + (d.indexPct?.let { "$NIFTY ${MarksyFormat.percent(it, 1)}" } ?: "$NIFTY not known")

    fun dayTitle(d: PaperDayDto): String = runCatching { MarksyFormat.weekdayDay(LocalDate.parse(d.sessionDate)) }.getOrDefault(d.sessionDate)

    fun dayKept(d: PaperDayDto): Verdict = Verdict("Kept ${MarksyFormat.percent(d.netPct, 2)}", tone(d.netPct, 2))

    fun dayPills(d: PaperDayDto, picks: List<PaperPickDto>?): List<Verdict> = listOfNotNull(
        d.indexPct?.let { Verdict("$NIFTY ${MarksyFormat.percent(it, 2)}", TrackTone.NEUTRAL) },
        Verdict(
            picks?.takeIf { it.isNotEmpty() }?.let { p -> "${p.count { it.netInr > 0 }} of ${p.size} trades up" } ?: "${d.pickCount} ${plural(d.pickCount, "trade")}",
            TrackTone.NEUTRAL
        )
    )

    fun pendingPicksCaption(n: Int): String = if (n == 0) "NO PICKS THIS SESSION" else "PICKS · $n · RESULT AFTER IT SETTLES"

    fun picksCaption(picks: List<PaperPickDto>): String = if (picks.isNotEmpty() && picks.all { it.short }) "TRADES · SOLD FIRST, BOUGHT BACK" else "TRADES"

    /** "Sold at ₹1,234.50 → bought back at ₹1,220.00 · 40 shares"; a short carried from an earlier day names that day. */
    fun pickLine(p: PaperPickDto, sessionDate: String): String {
        val on = if (p.entryDate == sessionDate) "" else runCatching { " " + MarksyFormat.day(LocalDate.parse(p.entryDate)) }.getOrDefault("")
        val open = MarksyFormat.rupees(p.entryPrice, 2)
        val close = MarksyFormat.rupees(p.exitPrice, 2)
        val qty = "${MarksyFormat.number(p.quantity.toDouble(), 0)} ${plural(p.quantity, "share")}"
        return if (p.short) "Sold$on at $open → bought back at $close · $qty" else "Bought$on at $open → sold at $close · $qty"
    }

    fun pickKept(p: PaperPickDto): String = MarksyFormat.signedRupees(p.netInr, 0)

    fun pickTone(p: PaperPickDto): TrackTone = tone(p.netInr, 0)

    val dayNotes: List<Pair<String?, String>> = listOf(
        null to "Paper trades: each was sold first and bought back later; a short gains when the price falls. Kept is after each trade's own costs."
    )

    private fun plural(n: Int, word: String) = if (n == 1) word else "${word}s"

    private fun rupees(v: Double) = MarksyFormat.rupees(v, 0)

    private fun tone(v: Double, decimals: Int): TrackTone = when (BigDecimal.valueOf(v).setScale(decimals, RoundingMode.HALF_UP).signum()) {
        1 -> TrackTone.POSITIVE
        -1 -> TrackTone.NEGATIVE
        else -> TrackTone.NEUTRAL
    }
}
