package com.marksy.os.ui

import com.marksy.os.MarksyFormat
import com.marksy.os.market.AgainstIndexCopy
import com.marksy.os.market.AgainstIndexVerdict
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.market.RuleBacktestDto
import com.marksy.os.market.ScorecardCountsDto
import com.marksy.os.market.ScorecardTrustDto
import com.marksy.os.market.SourceAgainstIndexDto
import com.marksy.os.market.StrategyDto
import com.marksy.os.market.StrategyResultsDto
import com.marksy.os.practice.PracticeOrderCopy
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sign

/** A verdict pill's words and tone; [up] adds a rising or falling arrow. */
internal data class Verdict(val text: String, val tone: TrackTone, val up: Boolean? = null)

/** One block's bars on one scale: each share is signed, of half the track when [diverging] (from a centre line), else of all of it. */
internal data class BarScale(val diverging: Boolean, val shares: List<Float>)

/** One part of a split bar: its count, the word under it, and the words a screen reader says. */
internal data class SplitPart(val count: Int, val label: String, val spoken: String, val tone: TrackTone)

internal enum class StepState { DONE, NOW, TODO, FAILED }

internal data class OrderStep(val label: String, val state: StepState, val at: String?)

/** The visual sheets' numbers and words (bar scales, verdicts, the notes behind "i"), kept apart from Compose so they are testable. */
internal object SheetVisuals {
    /** A non-zero value never draws thinner than this, so it stays visible beside a large one. */
    const val MIN_SHARE = 0.04f

    private const val TOO_FEW = "Too few to judge"
    private const val BROKER_NOTE = "Practice money only. Nothing reached your broker."

    /** [max] fixes the scale (values past it fill the track); otherwise the block's largest value fills it. */
    fun bars(values: List<Double?>, max: Double? = null): BarScale {
        val clean = values.map { v -> v?.takeIf { it.isFinite() } ?: 0.0 }
        val top = max?.takeIf { it.isFinite() && it > 0 } ?: clean.maxOfOrNull { abs(it) } ?: 0.0
        return BarScale(clean.any { it < 0 }, clean.map { v ->
            if (v == 0.0 || top <= 0.0) 0f else (sign(v) * (abs(v) / top).coerceIn(MIN_SHARE.toDouble(), 1.0)).toFloat()
        })
    }

    fun progress(done: Int, needed: Int): Float = when {
        done <= 0 -> 0f
        needed <= 0 -> 1f
        else -> (done.toFloat() / needed).coerceAtMost(1f)
    }

    /** The Trust chips' bands (TipTrack.band) in a word; an unscored source says why. */
    fun trustVerdict(t: ScorecardTrustDto): Verdict = t.trustScore?.let { score ->
        when (TipTrack.band(score)) {
            TrackTone.POSITIVE -> Verdict("Strong", TrackTone.POSITIVE, up = true)
            TrackTone.WARNING -> Verdict("Fair", TrackTone.WARNING)
            else -> Verdict("Weak", TrackTone.NEGATIVE, up = false)
        }
    } ?: if (t.minimumCompleted > 0) Verdict(TOO_FEW, TrackTone.WARNING) else Verdict("Not scored yet", TrackTone.MUTED)

    fun ringDescription(t: ScorecardTrustDto): String = t.trustScore?.let { "Trust $it out of 100" }
        ?: if (t.minimumCompleted > 0) "Not scored yet: ${t.completed} of ${t.minimumCompleted} closed tips" else "Not scored yet"

    /** Closed tips as hits against misses; the server's exited count is a share of these, so its tips read hit and miss. */
    fun outcomeSplit(c: ScorecardCountsDto): List<SplitPart> {
        val early = c.exited > 0
        return listOfNotNull(
            if (early) SplitPart(c.successful, "hit", if (c.successful == 1) "hit" else "hits", TrackTone.POSITIVE)
            else SplitPart(c.successful, "target", "hit target", TrackTone.POSITIVE),
            if (early) SplitPart(c.failed, "miss", if (c.failed == 1) "miss" else "misses", TrackTone.NEGATIVE)
            else SplitPart(c.failed, "stop", "hit stop", TrackTone.NEGATIVE),
            SplitPart(c.expired, "ran out", "ran out of time", TrackTone.MUTED).takeIf { c.expired > 0 }
        )
    }

    fun splitDescription(parts: List<SplitPart>): String = parts.joinToString(", ") { "${it.count} ${it.spoken}" }

    /** The server's verdict on the likely edge; below its minimum the pill says too few rather than nothing. */
    fun indexVerdict(a: SourceAgainstIndexDto): Verdict? = if (!a.enoughTips) Verdict(TOO_FEW, TrackTone.WARNING) else when (a.verdict()) {
        AgainstIndexVerdict.AHEAD -> Verdict("Ahead of the index", TrackTone.POSITIVE, up = true)
        AgainstIndexVerdict.BEHIND -> Verdict("Behind the index", TrackTone.NEGATIVE, up = false)
        AgainstIndexVerdict.NO_EDGE -> Verdict(AgainstIndexVerdict.NO_EDGE.label, TrackTone.NEUTRAL)
        null -> null
    }

    fun indexNotes(a: SourceAgainstIndexDto): List<String> = listOfNotNull(
        AgainstIndexCopy.tooFew(a).takeIf { !a.enoughTips },
        "The average tip after costs, beside the ${AgainstIndexCopy.INDEX} over the same days.",
        a.avgEdgeOverIndex?.let { e -> "Edge over the index: ${AgainstIndexCopy.percent(e)} a tip" + (AgainstIndexCopy.edgeRange(a)?.let { ", $it" } ?: "") + "." },
        "${AgainstIndexCopy.counts(a)} · ${AgainstIndexCopy.percent(a.costRoundTrip, signed = false)} costs taken off each tip",
        AgainstIndexCopy.BESIDE_TRUST
    )

    /**
     * Against buy and hold as both print (one decimal); a loss that beat it, or a gain that trailed it, stays neutral with no arrow.
     * Muted with too few trades, so it never reads as a win or a loss.
     */
    fun ruleVerdict(r: RuleBacktestDto): Verdict {
        val own = r.returnPct.setScale(1, RoundingMode.HALF_UP)
        val diff = own.compareTo(r.buyHoldReturnPct.setScale(1, RoundingMode.HALF_UP))
        val v = when {
            diff > 0 && own.signum() < 0 -> Verdict("Lost less than buy & hold", TrackTone.NEUTRAL)
            diff > 0 -> Verdict("Beat buy & hold", TrackTone.POSITIVE, up = true)
            diff < 0 && own.signum() > 0 -> Verdict("Gained less than buy & hold", TrackTone.NEUTRAL)
            diff < 0 -> Verdict("Lost to buy & hold", TrackTone.NEGATIVE, up = false)
            else -> Verdict("Level with buy & hold", TrackTone.NEUTRAL)
        }
        return if (r.tooFewTrades) v.copy(tone = TrackTone.MUTED) else v
    }

    fun tradesPill(r: RuleBacktestDto): Verdict {
        val n = "${r.trades} trade${if (r.trades == 1) "" else "s"}"
        return if (r.tooFewTrades) Verdict("$n · too few", TrackTone.WARNING) else Verdict(n, TrackTone.NEUTRAL)
    }

    fun ruleNotes(r: RuleBacktestDto): List<String> = listOfNotNull(
        (r.warning ?: "Too few trades to judge; this could be luck.").takeIf { r.tooFewTrades },
        r.ruleHow.ifBlank { r.ruleLabel }.takeIf { it.isNotBlank() },
        "This rule: ${rupees(r.startingAmount)} → ${rupees(r.endAmount)} after costs.",
        "Buy and hold: ${rupees(r.startingAmount)} → ${rupees(r.buyHoldEndAmount)}.",
        "The last trade is still open.".takeIf { r.holdingAtEnd },
        r.indexReturnPct?.let { "${r.indexName.ifBlank { "The index" }} over the same days: ${MarksyFormat.percent(it.toDouble(), 1)}, no costs." },
        r.notice
    )

    /** A strategy being tested is not proven (the server's own status says so); any other status shows as sent. */
    fun strategyPill(s: StrategyDto): Verdict = if (s.followable) Verdict("Not proven", TrackTone.WARNING) else Verdict(s.statusText, TrackTone.NEUTRAL)

    fun strategyNotes(r: StrategyResultsDto): List<String> = listOfNotNull(
        "Too few days to judge: ${r.days} of the ${r.minDays} it needs. This could be luck.".takeIf { r.tooFewDays },
        "Real paper days after costs, not past tests.",
        (r.firstDay?.let { runCatching { MarksyFormat.day(LocalDate.parse(it)) }.getOrNull() }?.let { "Since $it. " } ?: "") +
            "Each day it trades its full paper amount; the days are added up. Closed at the 15:15 price, after intraday costs.",
        "Some Nifty days are missing.".takeIf { r.indexIncomplete }
    )

    fun followNote(amount: Int): String =
        "Each settled session adds this strategy's result after costs, scaled to ${MarksyFormat.rupees(amount.toDouble(), 0)}, to your practice cash. " +
            "It starts with the next session's 09:15 open. Stop any time."

    /** Side, quantity and value: the filled value once filled, else about the reference price (or the ticket's estimate). */
    fun orderPill(o: PracticeOrderDto, approx: BigDecimal?): String {
        val sell = o.side == TradeSide.SELL.name
        if (o.filled) {
            val value = o.tradedValue ?: o.fillPrice?.multiply(BigDecimal(o.quantity))
            return "${if (sell) "Sold" else "Bought"} ${o.quantity}" + (value?.let { " · ${rupees(it, 2)}" } ?: "")
        }
        val about = o.referencePrice?.multiply(BigDecimal(o.quantity)) ?: approx
        return "${if (sell) "Sell" else "Buy"} ${o.quantity}" + (about?.let { " · about ${rupees(it)}" } ?: "")
    }

    fun orderTone(o: PracticeOrderDto): TrackTone = when (o.status) {
        PracticeOrderDto.FILLED -> TrackTone.POSITIVE
        PracticeOrderDto.PENDING -> TrackTone.WARNING
        PracticeOrderDto.REJECTED -> TrackTone.NEGATIVE
        else -> TrackTone.NEUTRAL
    }

    /** Placed, then the fill (due, done or failed), then the holding or cash it leads to unless it failed; times in [zone]. */
    fun orderSteps(o: PracticeOrderDto, zone: ZoneId, now: Instant): List<OrderStep> {
        fun at(iso: String?) = iso?.let { runCatching { MarksyFormat.weekdayTime(OffsetDateTime.parse(it).atZoneSameInstant(zone)) }.getOrNull() }
        val placed = OrderStep("Placed", StepState.DONE, at(o.placedAt))
        val fill = when (o.status) {
            PracticeOrderDto.FILLED -> OrderStep("Filled", StepState.DONE, at(o.filledAt))
            PracticeOrderDto.PENDING -> OrderStep("Fills", StepState.NOW, PracticeOrderCopy.fillWhen(o, now))
            PracticeOrderDto.CANCELLED -> return listOf(placed, OrderStep("Cancelled", StepState.FAILED, at(o.cancelledAt)))
            else -> return listOf(placed, OrderStep("Not filled", StepState.FAILED, null))
        }
        val last = if (o.side == TradeSide.SELL.name) "Cash added" else "In portfolio"
        return listOf(placed, fill, OrderStep(last, if (o.filled) StepState.DONE else StepState.TODO, null))
    }

    fun stepsDescription(steps: List<OrderStep>): String = steps.joinToString(". ", postfix = ".") { s ->
        when {
            s.at != null -> "${s.label} ${s.at}"
            s.state == StepState.TODO -> "${s.label}: not yet"
            else -> s.label
        }
    }

    fun orderNotes(o: PracticeOrderDto): List<String> = listOfNotNull(
        if (!o.filled) null else "${if (o.side == TradeSide.SELL.name) "Sold" else "Bought"} ${o.quantity} ${o.symbol}" +
            (o.fillPrice?.let { " at ${rupees(it, 2)}" } ?: "") + (o.cost?.let { " · cost ${rupees(it, 2)}" } ?: ""),
        BROKER_NOTE
    )

    private fun rupees(v: BigDecimal, decimals: Int = 0) = MarksyFormat.rupees(v.toDouble(), decimals)
}
