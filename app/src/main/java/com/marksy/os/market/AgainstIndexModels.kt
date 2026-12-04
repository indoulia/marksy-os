package com.marksy.os.market

import com.marksy.os.MarksyFormat
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

// Against the index (marksy-api AIX-001): returns are fractions as decimal strings (0.0123 is 1.23%); beatIndexPct is 0-100.
private fun JSONObject.fraction(name: String): BigDecimal = decimalOrNull(name) ?: throw JSONException("Against the index answer has no $name")
private fun JSONObject.flag(name: String): Boolean = boolOrNull(name) ?: throw JSONException("Against the index answer has no $name")
private fun JSONObject.dayOrNull(name: String): LocalDate? = textOrNull(name)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
private fun JSONObject.count(name: String): Int = intOrNull(name) ?: 0

/** `GET /tips/{tipId}/against-index`: one tip after a round trip's costs, beside the Nifty 50 over the sessions it was held. */
data class TipAgainstIndexDto(
    val tipId: String, val direction: String?, val measured: Boolean, val leftOutReason: String?,
    val returnBeforeCosts: BigDecimal?, val returnAfterCosts: BigDecimal?, val costRoundTrip: BigDecimal,
    val indexFrom: LocalDate?, val indexTo: LocalDate?, val indexMove: BigDecimal?, val indexReturn: BigDecimal?,
    val edgeOverIndex: BigDecimal?, val beatIndex: Boolean?
) {
    companion object {
        fun parse(json: JSONObject) = TipAgainstIndexDto(
            json.textOrNull("tipId") ?: throw JSONException("Against the index answer has no tipId"), json.textOrNull("direction"),
            json.flag("measured"), json.textOrNull("leftOutReason"),
            json.decimalOrNull("returnBeforeCosts"), json.decimalOrNull("returnAfterCosts"), json.fraction("costRoundTrip"),
            json.dayOrNull("indexFrom"), json.dayOrNull("indexTo"), json.decimalOrNull("indexMove"), json.decimalOrNull("indexReturn"),
            json.decimalOrNull("edgeOverIndex"), json.boolOrNull("beatIndex")
        )
    }
}

data class AgainstIndexLeftOutDto(
    val total: Int, val voided: Int, val mergedDuplicate: Int, val open: Int, val noEntry: Int, val noResult: Int, val noHoldDates: Int, val noIndexData: Int
)

enum class AgainstIndexVerdict(val label: String) { AHEAD("Ahead"), NO_EDGE("No edge shown"), BEHIND("Behind") }

/** `GET /scorecards/{entity}/{id}/against-index`'s `againstIndex`: a source's closed tips after costs, against the Nifty 50. */
data class SourceAgainstIndexDto(
    val measured: Int, val avgReturnBeforeCosts: BigDecimal?, val avgReturnAfterCosts: BigDecimal?, val avgIndexReturn: BigDecimal?,
    val avgEdgeOverIndex: BigDecimal?, val edgeLow: BigDecimal?, val edgeHigh: BigDecimal?, val beatIndex: Int, val beatIndexPct: BigDecimal?,
    val enoughTips: Boolean, val minimumTips: Int, val costRoundTrip: BigDecimal, val leftOut: AgainstIndexLeftOutDto
) {
    /** Grey below the server's minimum, so no average reads as a win or a loss. */
    fun toneOf(fraction: BigDecimal?): BacktestTone = if (!enoughTips) BacktestTone.MUTED else AgainstIndexCopy.toneOf(fraction)

    /** Whether the whole likely edge range sits above or below zero; none until there are enough tips. */
    fun verdict(): AgainstIndexVerdict? {
        if (!enoughTips) return null
        val low = edgeLow ?: return null
        val high = edgeHigh ?: return null
        return when {
            low.signum() > 0 -> AgainstIndexVerdict.AHEAD
            high.signum() < 0 -> AgainstIndexVerdict.BEHIND
            else -> AgainstIndexVerdict.NO_EDGE
        }
    }

    companion object {
        fun parse(view: JSONObject): SourceAgainstIndexDto {
            val json = view.optJSONObject("againstIndex") ?: throw JSONException("Against the index answer has no againstIndex")
            val left = json.optJSONObject("leftOut") ?: JSONObject()
            return SourceAgainstIndexDto(
                json.count("measured"), json.decimalOrNull("avgReturnBeforeCosts"), json.decimalOrNull("avgReturnAfterCosts"), json.decimalOrNull("avgIndexReturn"),
                json.decimalOrNull("avgEdgeOverIndex"), json.decimalOrNull("edgeLow"), json.decimalOrNull("edgeHigh"), json.count("beatIndex"), json.decimalOrNull("beatIndexPct"),
                // No flag or minimum means no claim either way, so the answer is refused rather than guessed.
                json.flag("enoughTips"), json.intOrNull("minimumTips") ?: throw JSONException("Against the index answer has no minimumTips"),
                json.fraction("costRoundTrip"),
                AgainstIndexLeftOutDto(
                    left.count("total"), left.count("voided"), left.count("mergedDuplicate"), left.count("open"), left.count("noEntry"),
                    left.count("noResult"), left.count("noHoldDates"), left.count("noIndexData")
                )
            )
        }
    }
}

/** Against the index in plain words: failures, why a tip is left out, and fractions as percent. */
object AgainstIndexCopy {
    const val NOT_AVAILABLE = "Results against the index are not available yet"
    const val UNREACHABLE = PracticeCopy.UNREACHABLE
    const val INDEX = "Nifty 50"

    fun of(error: Exception): MarketDataState<Nothing> {
        val api = error as? MarketApiException ?: return MarketDataState.Error(UNREACHABLE)
        return when {
            api.status == 401 -> MarketDataState.Unavailable
            api.code == "MRA_NOT_CONFIGURED" -> MarketDataState.Error(NOT_AVAILABLE)
            // Until the route is deployed every call gets FastAPI's bare "Not Found", or a proxy page with no envelope.
            api.status == 404 && (api.serverMessage == null || api.serverMessage == "Not Found") -> MarketDataState.Error(NOT_AVAILABLE)
            api.status != null && api.status in 400..499 && api.serverMessage != null -> MarketDataState.Error(api.serverMessage)
            else -> MarketDataState.Error(UNREACHABLE)
        }
    }

    fun leftOut(reason: String?): String = when (reason) {
        "OPEN" -> "This tip is still open, so there is no result yet."
        "VOIDED" -> "This tip was voided, so it is not measured."
        "MERGED_DUPLICATE" -> "This tip repeats an earlier one with the same terms, so only the first is measured."
        "NO_ENTRY" -> "This tip closed without being entered, so there is no result."
        "NO_RESULT" -> "This tip closed without a result Marksy could score."
        "NO_HOLD_DATES" -> "The days this tip was held are not on record, so it can't be set against the index."
        "NO_INDEX_DATA" -> "There are no $INDEX prices for the days this tip was held, so it can't be set against the index."
        else -> "This tip is not measured."
    }

    const val BESIDE_TRUST = "Shown beside the Trust score; it never changes it."

    /** The sessions the index is read over; a SELL tip's index is read as a short, as the tip was. */
    fun heldNote(t: TipAgainstIndexDto): String? {
        val from = t.indexFrom ?: return null
        val to = t.indexTo ?: from
        val days = if (from == to) MarksyFormat.day(from) else "${MarksyFormat.day(from)} – ${MarksyFormat.day(to)}"
        return if (t.direction == "SELL") "$days · as a short" else days
    }

    fun tooFew(a: SourceAgainstIndexDto): String = "Too few closed tips to judge (needs ${a.minimumTips})"

    fun counts(a: SourceAgainstIndexDto): String = "${a.measured} tip${if (a.measured == 1) "" else "s"} measured, ${a.leftOut.total} left out"

    fun edgeRange(a: SourceAgainstIndexDto): String? {
        val low = a.edgeLow ?: return null
        val high = a.edgeHigh ?: return null
        return "likely ${percent(low)} to ${percent(high)}"
    }

    fun percent(fraction: BigDecimal, signed: Boolean = true): String = MarksyFormat.percent(fraction.movePointRight(2).toDouble(), 2, signed)

    /** By the sign it prints with at two decimals, so a figure that reads 0.00% is not a loss. */
    fun toneOf(fraction: BigDecimal?): BacktestTone = when (fraction?.movePointRight(2)?.setScale(2, RoundingMode.HALF_UP)?.signum()) {
        1 -> BacktestTone.GAIN
        -1 -> BacktestTone.LOSS
        else -> BacktestTone.FLAT
    }

    /** The source a tip's record belongs to: the engine for Marksy's own tips, else the channel, else the caller. */
    fun sourceOf(t: LedgerTipDto): ScorecardSource? {
        val channel = t.channel?.let { ScorecardSource(ScorecardEntity.CHANNEL.param, it.channelId, it.name) }
        val caller = t.caller?.let { ScorecardSource(ScorecardEntity.CALLER.param, it.callerId, it.name) }
        return if (t.channel?.type == MARKSY_CHANNEL_TYPE) caller ?: channel else channel ?: caller
    }

    private const val MARKSY_CHANNEL_TYPE = "MARKSY"
}

/** Test this's two modes; the tip one exists only with a tip. */
enum class TestThisMode(val label: String) { TIP("A tip"), RULE("A rule") }

object TestThisModes {
    fun modes(tipId: String?): List<TestThisMode> = if (tipId.isNullOrBlank()) listOf(TestThisMode.RULE) else listOf(TestThisMode.TIP, TestThisMode.RULE)

    /** Opened from a tip it starts on that tip; from the stock page on the rules, as before. */
    fun start(tipId: String?, fromTip: Boolean): TestThisMode = if (fromTip && !tipId.isNullOrBlank()) TestThisMode.TIP else TestThisMode.RULE
}

/** A tip on the stock page with the engine or channel whose record it is. */
data class TrackedTip(val tip: LedgerTipDto, val source: ScorecardSource, val record: ScorecardHeadlineDto, val engine: Boolean)

object TrackedTips {
    /** Marksy's leading call, else the newest open call, else the newest past one. */
    fun of(calls: InstrumentCallsDto?): TrackedTip? {
        val c = calls ?: return null
        val all = c.engines.flatMap { e ->
            e.tips.filter(LedgerCalls::listed).map { TrackedTip(it, ScorecardSource(ScorecardEntity.CALLER.param, e.callerId, e.name), e.scorecard, engine = true) }
        } + c.channels.flatMap { ch ->
            ch.tips.filter(LedgerCalls::listed).map { TrackedTip(it, ScorecardSource(ScorecardEntity.CHANNEL.param, ch.channelId, ch.name), ch.scorecard, engine = false) }
        }
        val lead = LedgerCalls.leadingMarksyCall(c)
        return all.firstOrNull { lead != null && it.tip.tipId == lead.tipId }
            ?: all.filter { LedgerCalls.isOpen(it.tip) }.maxByOrNull { it.tip.firstSeenAt }
            ?: all.maxByOrNull { it.tip.firstSeenAt }
    }

    /** The source's measured record in one line; none until it has a closed tip. */
    fun recordLine(t: TrackedTip): String? {
        val h = t.record.takeIf { it.completed > 0 } ?: return null
        return "Of ${h.completed} closed tip${if (h.completed == 1) "" else "s"} from ${t.source.name}, ${h.successful} reached their target first · " +
            (h.trustScore?.let { "Trust $it" } ?: "not scored yet")
    }
}
