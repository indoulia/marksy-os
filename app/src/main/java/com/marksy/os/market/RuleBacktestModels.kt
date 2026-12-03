package com.marksy.os.market

import com.marksy.os.MarksyFormat
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder
import java.time.LocalDate

// Test this (marksy-api GET /me/rule-backtest): money and percent arrive as decimal strings and stay exact.
private fun JSONObject.figure(name: String): BigDecimal = decimalOrNull(name) ?: throw JSONException("Test this answer has no $name")
private fun JSONObject.day(name: String): LocalDate =
    textOrNull(name)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: throw JSONException("Test this answer has no $name")

/** The four pre-set rules; [label] is the server's ruleLabel, so the picker reads the same before anything runs. */
enum class BacktestRule(val label: String) {
    MA50_CROSS("Price crosses above its 50-day average"),
    RSI_UNDER_30("RSI falls under 30"),
    HIGH20_BREAKOUT("Price closes above its 20-day high"),
    MA20_MA50_CROSS("20-day average crosses above the 50-day")
}

enum class BacktestPeriod(val id: String, val years: Int) { ONE_YEAR("1Y", 1), THREE_YEARS("3Y", 3), FIVE_YEARS("5Y", 5) }

data class RuleBacktestRequest(val symbol: String, val rule: BacktestRule, val period: BacktestPeriod) {
    fun query(): String = "symbol=${URLEncoder.encode(symbol, "UTF-8")}&rule=${rule.name}&period=${period.id}"
}

data class RuleBacktestPoint(val date: LocalDate, val rule: BigDecimal, val buyHold: BigDecimal)

enum class BacktestTone { GAIN, LOSS, FLAT, MUTED }

data class RuleBacktestDto(
    val symbol: String, val companyName: String?, val rule: String, val ruleLabel: String, val ruleHow: String, val period: String,
    val testedFrom: LocalDate, val testedTo: LocalDate, val shorterThanAsked: Boolean, val startingAmount: BigDecimal,
    val returnPct: BigDecimal, val endAmount: BigDecimal, val buyHoldReturnPct: BigDecimal, val buyHoldEndAmount: BigDecimal,
    val indexName: String, val indexReturnPct: BigDecimal?, val trades: Int, val holdingAtEnd: Boolean, val deepestFallPct: BigDecimal,
    val minTrades: Int, val tooFewTrades: Boolean, val warning: String?, val costRoundTripPct: BigDecimal,
    val curve: List<RuleBacktestPoint>, val notice: String
) {
    /** Muted whenever there are too few trades to judge, so no figure reads as a win or a loss; else by its one-decimal sign. */
    fun toneOf(pct: BigDecimal): BacktestTone = if (tooFewTrades) BacktestTone.MUTED else when (pct.setScale(1, RoundingMode.HALF_UP).signum()) {
        1 -> BacktestTone.GAIN
        -1 -> BacktestTone.LOSS
        else -> BacktestTone.FLAT
    }

    /** The rule's and buy and hold's money as percent from [startingAmount], oldest first. */
    fun chartLines(): Pair<List<Double>, List<Double>> {
        val start = startingAmount.toDouble().takeIf { it > 0 } ?: return emptyList<Double>() to emptyList()
        fun pct(v: BigDecimal) = (v.toDouble() / start - 1) * 100
        return curve.map { pct(it.rule) } to curve.map { pct(it.buyHold) }
    }

    companion object {
        fun parse(json: JSONObject): RuleBacktestDto {
            val points = json.optJSONArray("curve")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            return RuleBacktestDto(
                json.textOrNull("symbol") ?: throw JSONException("Test this answer has no symbol"), json.textOrNull("companyName"),
                json.textOrNull("rule").orEmpty(), json.textOrNull("ruleLabel").orEmpty(), json.textOrNull("ruleHow").orEmpty(), json.textOrNull("period").orEmpty(),
                json.day("testedFrom"), json.day("testedTo"), json.boolOrFalse("shorterThanAsked"), json.figure("startingAmount"),
                json.figure("returnPct"), json.figure("endAmount"), json.figure("buyHoldReturnPct"), json.figure("buyHoldEndAmount"),
                json.textOrNull("indexName").orEmpty(), json.decimalOrNull("indexReturnPct"), json.intOrNull("trades") ?: 0, json.boolOrFalse("holdingAtEnd"),
                json.figure("deepestFallPct"), json.intOrNull("minTrades") ?: 0,
                // No flag means no claim that there were enough trades.
                json.boolOrNull("tooFewTrades") ?: throw JSONException("Test this answer has no tooFewTrades"), json.textOrNull("warning"),
                json.figure("costRoundTripPct"),
                points.map { RuleBacktestPoint(it.day("date"), it.figure("rule"), it.figure("buyHold")) },
                json.textOrNull("notice") ?: throw JSONException("Test this answer has no notice")
            )
        }
    }
}

/** A Test this failure, and the tested days, in plain words; never the raw HTTP text. */
object RuleBacktestCopy {
    const val NOT_AVAILABLE = "Test this is not available yet"
    const val NO_HISTORY = "Marksy has too few stored daily prices for this stock in this period to test it."
    const val UNREACHABLE = PracticeCopy.UNREACHABLE

    fun of(error: Exception): MarketDataState<Nothing> {
        val api = error as? MarketApiException ?: return MarketDataState.Error(UNREACHABLE)
        return when {
            api.status == 401 -> MarketDataState.Unavailable
            api.code == "MRA_NOT_CONFIGURED" -> MarketDataState.Error(NOT_AVAILABLE)
            api.code == "MRA_NO_PRICE_HISTORY" -> MarketDataState.Error(NO_HISTORY)
            // Until the route is deployed every call gets FastAPI's bare "Not Found", or a proxy page with no envelope.
            api.status == 404 && (api.serverMessage == null || api.serverMessage == "Not Found") -> MarketDataState.Error(NOT_AVAILABLE)
            // The refusals (price jump, not an equity, unknown stock) are written for people.
            api.status != null && api.status in 400..499 && api.serverMessage != null -> MarketDataState.Error(api.serverMessage)
            else -> MarketDataState.Error(UNREACHABLE)
        }
    }

    fun span(r: RuleBacktestDto): String {
        val days = "${MarksyFormat.fullDay(r.testedFrom)} – ${MarksyFormat.fullDay(r.testedTo)}"
        if (!r.shorterThanAsked) return "$days · ${MarksyFormat.rupees(r.startingAmount.toDouble(), 0)} at the start"
        val years = BacktestPeriod.entries.firstOrNull { it.id == r.period }?.years
        return "Covers only $days: stored prices don't reach back " + when (years) { null -> "the whole period."; 1 -> "1 year."; else -> "$years years." }
    }
}
