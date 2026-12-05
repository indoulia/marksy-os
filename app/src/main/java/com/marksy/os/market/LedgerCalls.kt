package com.marksy.os.market

import com.marksy.os.MarksyFormat
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

/** An open tip's Target Progress for its sheet: the bar's share and start (null without a value), one plain line, the details behind "i". */
data class TargetProgressView(val share: Float?, val start: Float?, val line: String, val notes: List<String>)

/** Words a ledger tip's server state, outcome and returns (spec §6.6, §7): a withdrawn losing call is a failed exit, not an invalidation. */
object LedgerCalls {
    const val STATUS_ACTIVE = "ACTIVE"
    // The tracker voids a call only before a valid entry (marksy-api tip_tracker `_void`).
    const val STATUS_INVALIDATED = "INVALIDATED"
    // Received in market hours, awaiting its first price check (marksy-api lists it with the open tips).
    const val STATUS_PENDING_CHECK = "PENDING_CHECK"
    const val STATUS_MERGED_DUPLICATE = "MERGED_DUPLICATE"
    const val STATUS_UNSCORABLE = "UNSCORABLE"
    private const val DATA_BASIS_PROVISIONAL = "PROVISIONAL"
    private const val DATA_BASIS_FINAL = "FINAL"
    const val TARGET_PROGRESS_AVAILABLE = "AVAILABLE"

    enum class Tone { POSITIVE, NEGATIVE, NEUTRAL, MUTED }

    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private val STATUS = mapOf(
        "TARGET_HIT" to "Target hit", "STOP_LOSS_HIT" to "Stop-loss hit", "SOURCE_EXIT" to "Exited",
        "HORIZON_EXPIRED" to "Expired", "DIRECTION_HORIZON" to "Horizon reached", "INVALIDATED" to "Invalidated",
        "UNSCORABLE" to "Unscorable", "DATA_UNRESOLVED" to "No market data", STATUS_PENDING_CHECK to "Checking price"
    )
    private val OUTCOME = mapOf("SUCCESS" to "Succeeded", "FAILURE" to "Failed")
    private val CHANNEL_TYPE = mapOf(
        "BROKER_APP" to "broker app", "NEWS_PORTAL" to "news", "SMS_SENDER" to "SMS", "WHATSAPP_GROUP" to "WhatsApp group",
        "TELEGRAM_CHANNEL" to "Telegram", "YOUTUBE" to "YouTube"
    )
    private val MEDIUM = mapOf(
        "APP_NOTIFICATION" to "app", "SMS" to "SMS", "WHATSAPP" to "WhatsApp", "TELEGRAM" to "Telegram", "EMAIL" to "email", "MANUAL" to "paste"
    )

    fun isActive(t: LedgerTipDto): Boolean = t.status == STATUS_ACTIVE

    /** Open rather than history: tracked, or still waiting for its first price check. */
    fun isOpen(t: LedgerTipDto): Boolean = t.status == STATUS_ACTIVE || t.status == STATUS_PENDING_CHECK

    fun isPendingCheck(t: LedgerTipDto): Boolean = t.status == STATUS_PENDING_CHECK

    /** A merged duplicate reads through the tip it follows, so it is never a row of its own. */
    fun listed(t: LedgerTipDto): Boolean = t.status != STATUS_MERGED_DUPLICATE

    /** A return's colour by the sign it prints with: one that prints as 0.00% is neutral. */
    fun signTone(fraction: Double, decimals: Int = 2): Tone = MarksyFormat.percent(fraction * 100, decimals).let {
        when {
            it.startsWith("+") -> Tone.POSITIVE
            it.startsWith(MarksyFormat.MINUS) -> Tone.NEGATIVE
            else -> Tone.NEUTRAL
        }
    }

    private val MONITOR_ENDED = setOf("INVALIDATED", "DATA_UNRESOLVED")

    /** Live on both sides: the tip is open and Marksy has not withdrawn it. Without `ledger` (an older backend) the monitor decides. */
    fun isLive(p: ActivePredictionDto): Boolean = p.lifecycleState !in MONITOR_ENDED && p.ledger?.let(::isOpen) != false

    /** An ended call reads as its ledger result (spec §7); a withdrawal the tracker has not priced yet says so, never "Invalidated". */
    fun endedLine(p: ActivePredictionDto): String? {
        val t = p.ledger ?: return null
        return if (isOpen(t)) "Withdrawn · result pending" else listOfNotNull(state(t), returnText(t.actualReturn)).joinToString(" · ")
    }

    /** The monitor's lifecycle word, dropped once the tip speaks for an ended call. */
    fun lifecycleWord(p: ActivePredictionDto): String? =
        p.lifecycleState.takeIf { it != "UNAVAILABLE" && (p.ledger == null || it !in MONITOR_ENDED) }

    fun closedLabel(c: ClosedPredictionDto): String? = c.ledger?.let(::state)

    fun closedReturn(c: ClosedPredictionDto): Double? = if (c.ledger != null) c.ledger.actualReturn else c.realizedReturn

    const val OPTION_UNSUPPORTED = "Option tracking unsupported · not tracked or scored"

    fun state(t: LedgerTipDto): String = state(t.status, t.reason, t.entryStatus, t.outcome)

    /** Why Marksy's own call ended early (phone test 2026-12-05: no reason showed); a Marksy tip carries its prediction id. */
    fun exitReason(t: LedgerTipDto): String? =
        "Marksy withdrew this call".takeIf { t.status == "SOURCE_EXIT" && (t.predictionId != null || t.channel?.type == "MARKSY") }

    /** A ledger status in words; the accepted reply's bare status and reason read the same way. */
    fun state(status: String, reason: String?, entryStatus: String? = null, outcome: String? = null): String = when {
        reason == "OPTION_UNSUPPORTED" -> OPTION_UNSUPPORTED
        status == STATUS_ACTIVE -> if (entryStatus == "WAITING") "Waiting to buy" else "Active"
        status in setOf("SOURCE_EXIT", "DIRECTION_HORIZON") -> listOfNotNull(STATUS[status], outcome?.let(OUTCOME::get)).joinToString(" · ")
        status in setOf("INVALIDATED", "UNSCORABLE", "DATA_UNRESOLVED") -> listOfNotNull(STATUS[status], reason?.let(::words)).joinToString(" · ")
        else -> STATUS[status] ?: words(status)
    }

    fun tone(t: LedgerTipDto): Tone = when (t.outcome) {
        "SUCCESS" -> Tone.POSITIVE
        "FAILURE" -> Tone.NEGATIVE
        "EXPIRED" -> Tone.NEUTRAL
        else -> if (isOpen(t)) Tone.NEUTRAL else Tone.MUTED
    }

    fun returnText(fraction: Double?): String? = fraction?.let { MarksyFormat.percent(it * 100) }

    /** The latest return while open, flagged when provisional; the actual return once closed. */
    fun progressText(t: LedgerTipDto): String? {
        if (!isActive(t)) return returnText(t.actualReturn)
        val point = t.latestProgress ?: return null
        val text = returnText(point.returnToDate) ?: return null
        return "$text so far" + if (point.dataBasis == DATA_BASIS_PROVISIONAL) " · provisional" else ""
    }

    fun progressTone(t: LedgerTipDto): Tone {
        val value = (if (isActive(t)) t.latestProgress?.returnToDate else t.actualReturn) ?: return Tone.MUTED
        return signTone(value)
    }

    /** Shown under an available Target Progress; the server computes the value, the app only words it. */
    fun targetProgressNote(liveBar: Boolean): String =
        "Where that close sits between stop-loss (0%) and target (100%), not a chance of success." + if (liveBar) " The bar uses the live price." else ""

    /** `TPR-001` for the tip sheet from the server's stored close; null for a closed tip or an older backend, never a stand-in 0. */
    fun targetProgress(t: LedgerTipDto): TargetProgressView? {
        val tp = t.targetProgress ?: return null
        val close = tp.priceSessionDate?.let { d -> runCatching { MarksyFormat.day(LocalDate.parse(d)) }.getOrDefault(d) }
        val start = tp.startValue?.let { (it / 100).toFloat().coerceIn(0f, 1f) }
        if (tp.status == TARGET_PROGRESS_AVAILABLE && tp.value != null) return TargetProgressView(
            (tp.value / 100).toFloat().coerceIn(0f, 1f), start, "${progressPct(tp.value)} of the way from stop to target",
            listOfNotNull(targetProgressNote(liveBar = false), tp.startValue?.let { "It was at ${progressPct(it)} when bought." }, storedClose(tp, close))
        )
        val line = when (tp.reason) {
            "NOT_OPEN" -> return null
            "AWAITING_FIRST_CLOSE" -> "shows after the first daily close"
            "AWAITING_ENTRY" -> "starts once bought"
            "PRICE_UNAVAILABLE" -> ": no daily price yet"
            "PRICE_STALE" -> "paused: no new price" + (close?.let { " since $it" } ?: "")
            "LIFECYCLE_RECONCILIATION_REQUIRED" -> "paused: the ${close ?: "latest"} close reached the stop or target, result coming"
            "INSUFFICIENT_TERMS" -> "needs " + when {
                t.target != null && t.stopLoss == null -> "a stop"
                t.target == null && t.stopLoss != null -> "a target"
                else -> "a target and a stop"
            }
            "INVALID_GEOMETRY" -> "not shown: the tip's prices are out of order"
            else -> "not available"
        }
        return TargetProgressView(null, start, "Progress to target" + (if (line.startsWith(":")) "" else " ") + line, listOf(targetProgressNote(liveBar = false)))
    }

    // The official candle and the same-evening provisional price read differently; an unknown basis or date is said, not guessed.
    private fun storedClose(tp: TargetProgressDto, day: String?): String {
        val kind = when (tp.dataBasis) { DATA_BASIS_FINAL -> "daily close"; DATA_BASIS_PROVISIONAL -> "provisional close"; else -> "close" }
        val at = "Measured at " + (day?.let { "the $it $kind" } ?: "a $kind") + (tp.price?.let { ", ${MarksyFormat.rupees(it)}" } ?: "")
        return at + when {
            tp.dataBasis == DATA_BASIS_PROVISIONAL -> ": the same evening's price, before the official close."
            tp.dataBasis != DATA_BASIS_FINAL -> " (price type unknown)."
            day == null -> " (date unknown)."
            else -> "."
        }
    }

    // Two decimals only where rounding would read as 0% or 100% on a tip that is still open.
    private fun progressPct(v: Double) = MarksyFormat.percent(v, if (v < 0.5 || v >= 99.5) 2 else 0, signed = false)

    fun progressLine(p: ProgressPointDto): String = listOfNotNull(
        runCatching { MarksyFormat.day(LocalDate.parse(p.sessionDate)) }.getOrDefault(p.sessionDate),
        "S${p.sessionIndex}",
        returnText(p.returnToDate),
        returnText(p.bestReturn)?.let { "best $it" },
        returnText(p.worstReturn)?.let { "worst $it" },
        "provisional".takeIf { p.dataBasis == DATA_BASIS_PROVISIONAL }
    ).joinToString(" · ")

    fun entryMid(t: LedgerTipDto): Double? = if (t.entryLow != null && t.entryHigh != null) (t.entryLow + t.entryHigh) / 2 else t.entryLow ?: t.entryHigh

    fun levelsText(t: LedgerTipDto): String {
        val low = t.entryLow
        val high = t.entryHigh
        val entry = when {
            low == null && high == null -> "first price"
            low != null && high != null && low != high -> "${rupees(low)}–${rupees(high).removePrefix("₹")}"
            else -> rupees(low ?: high!!)
        }
        return listOfNotNull("Entry $entry", t.target?.let { "Target ${rupees(it)}" }, t.stopLoss?.let { "Stop ${rupees(it)}" }).joinToString(" · ")
    }

    fun headline(t: LedgerTipDto, withCaller: Boolean): String = listOfNotNull(
        t.direction ?: "No direction", t.caller?.name?.takeIf { withCaller }, state(t), horizonText(t.horizonSessions), "seen ${day(t.firstSeenAt)}"
    ).joinToString(" · ")

    fun pastLine(t: LedgerTipDto, withCaller: Boolean): String = listOfNotNull(
        day(t.firstSeenAt), t.direction, t.caller?.name?.takeIf { withCaller }, state(t), returnText(t.actualReturn)
    ).joinToString(" · ")

    fun termsText(t: LedgerTipDto): String = listOfNotNull(
        horizonText(t.horizonSessions)?.let { h -> "Horizon $h" + (t.horizonBasis?.let { " (${words(it)})" } ?: "") },
        "first seen ${time(t.firstSeenAt)}",
        t.closedAt?.let { c -> "closed ${time(c)}" + (t.closedSession?.let { " (session $it)" } ?: "") }
    ).joinToString(" · ")

    fun returnsText(t: LedgerTipDto): String? = listOfNotNull(
        returnText(t.promisedReturn)?.let { "Promised $it" }, returnText(t.actualReturn)?.let { "actual $it" }
    ).joinToString(" · ").ifEmpty { null }

    fun horizonText(sessions: Int?): String? = when (sessions) {
        null -> null
        0 -> "intraday"
        1 -> "1 session"
        else -> "$sessions sessions"
    }

    /** §8.2's headline, or "not enough history" below 10 completed calls, always with the invalidated count. */
    fun recordText(h: ScorecardHeadlineDto): String = listOfNotNull(
        h.trustScore?.let { "Trust $it" } ?: "Not enough history",
        "${h.total} call${if (h.total == 1) "" else "s"}",
        h.hitRatePct?.let { MarksyFormat.percent(it, 0, signed = false) + " hit" },
        h.invalidated.takeIf { it > 0 }?.let { "$it invalidated" }
    ).joinToString(" · ")

    fun channelType(type: String): String? = CHANNEL_TYPE[type]

    /** Where the customer's own copies came from, and how many others got it; never who (invariant 10). */
    fun receivedVia(item: MyTipDto): String {
        val via = item.receivedVia.map { MEDIUM[it.medium] ?: words(it.medium) }.distinct().joinToString(", ")
        val others = item.alsoReceivedBy.takeIf { it > 0 }?.let { " · $it other${if (it == 1) "" else "s"} got it" } ?: ""
        return "Received via $via$others"
    }

    /** The newest open Marksy call with levels: it draws the chart lines and fills the trade ticket. */
    fun leadingMarksyCall(calls: InstrumentCallsDto?): LedgerTipDto? = calls?.engines.orEmpty().flatMap { it.tips }
        .filter { isActive(it) && (it.target != null || it.stopLoss != null) }
        .maxByOrNull { it.firstSeenAt }

    /** The recommendation behind the Prediction engine's open call, else its newest; `predictions[]` only maps the id. */
    fun analysisRecommendationId(calls: InstrumentCallsDto?, predictions: List<InstrumentPredictionEntryDto>): Int? {
        val made = calls?.engines.orEmpty().flatMap { it.tips }.filter { it.predictionId != null }
        val pick = made.filter(::isActive).maxByOrNull { it.firstSeenAt } ?: made.maxByOrNull { it.firstSeenAt } ?: return null
        return predictions.firstOrNull { it.predictionId == pick.predictionId }?.recommendationId
    }

    fun chartLevels(t: LedgerTipDto?): List<Pair<String, Double>> = if (t == null) emptyList() else listOfNotNull(
        t.target?.let { "Target" to it }, entryMid(t)?.let { "Entry" to it }, t.stopLoss?.let { "Stop" to it }
    )

    fun day(iso: String): String = runCatching { MarksyFormat.day(OffsetDateTime.parse(iso).atZoneSameInstant(IST).toLocalDate()) }.getOrDefault(iso.take(10))

    private fun time(iso: String): String =
        runCatching { MarksyFormat.dayTime(OffsetDateTime.parse(iso).atZoneSameInstant(IST)) }.getOrDefault(iso.take(16).replace('T', ' '))

    private fun rupees(v: Double) = MarksyFormat.rupees(v)

    private fun words(s: String) = s.lowercase(Locale.ROOT).replace('_', ' ')
}
