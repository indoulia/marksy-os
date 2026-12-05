package com.marksy.os.market

import com.marksy.os.practice.TradingMode
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

// Marksy's own strategies (marksy-api `/strategies`, docs/practice-mode.md "Following a strategy"). None is proven yet.
private fun JSONObject.required(name: String): String = textOrNull(name) ?: throw JSONException("Strategy answer has no $name")

/** Real paper days after costs; [netPct] and [indexPct] are percent, null with no days. */
data class StrategyResultsDto(
    val days: Int, val minDays: Int, val tooFewDays: Boolean, val netPct: Double?, val indexPct: Double?,
    val indexIncomplete: Boolean, val firstDay: String?, val lastDay: String?
) {
    companion object {
        fun parse(json: JSONObject) = StrategyResultsDto(
            json.intOrNull("days") ?: throw JSONException("Strategy results have no days"), json.intOrNull("minDays") ?: 30,
            json.boolOrNull("tooFewDays") ?: true, json.doubleOrNull("netPct"), json.doubleOrNull("indexPct"),
            json.boolOrFalse("indexIncomplete"), json.textOrNull("firstDay"), json.textOrNull("lastDay")
        )
    }
}

data class StrategyDto(
    val versionId: Int, val name: String, val label: String, val kind: String?, val tagline: String?,
    val status: String, val statusText: String, val results: StrategyResultsDto
) {
    val followable: Boolean get() = status == TESTING

    companion object {
        const val TESTING = "testing"

        // An older server answers this route in another shape; a missing field reads as "not available yet".
        fun parse(json: JSONObject) = StrategyDto(
            json.intOrNull("versionId") ?: throw JSONException("Strategy has no versionId"), json.required("name"), json.required("label"),
            json.textOrNull("kind"), json.textOrNull("tagline"), json.required("status"), json.required("statusText"),
            StrategyResultsDto.parse(json.optJSONObject("results") ?: throw JSONException("Strategy has no results"))
        )

        fun parseList(array: JSONArray): List<StrategyDto> = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map(::parse)
    }
}

data class StrategyPickDto(val symbol: String, val side: String)

/** The picks of a session that has started; the server never sends a later one. */
data class StrategyPicksDto(val sessionDate: String, val items: List<StrategyPickDto>)

data class StrategyDetailDto(val strategy: StrategyDto, val howItTrades: List<Pair<String, String>>, val picks: StrategyPicksDto?) {
    companion object {
        private val HOW = listOf("direction" to "Direction", "holding" to "Holding", "names" to "Names a day", "universe" to "From", "position" to "Size")

        fun parse(json: JSONObject): StrategyDetailDto {
            val how = json.optJSONObject("howItTrades")
            val picks = json.optJSONObject("picks")?.let { p ->
                StrategyPicksDto(
                    p.required("sessionDate"),
                    p.optJSONArray("items").objects().mapNotNull { i -> i.textOrNull("symbol")?.let { StrategyPickDto(it, i.textOrNull("side") ?: "") } }
                )
            }
            return StrategyDetailDto(StrategyDto.parse(json), HOW.mapNotNull { (k, label) -> how?.textOrNull(k)?.let { label to it.replace(RS, "₹") } }, picks)
        }

        // The server writes "Rs 5,000 a name"; the app's money reads ₹5,000 everywhere.
        private val RS = Regex("""\bRs\.?\s*(?=\d)""")
    }
}

data class PracticeFollowDayDto(val sessionDate: String, val netPct: BigDecimal, val resultInr: BigDecimal)

/** One strategy followed with practice money: a result ledger, credited to practice cash each settled session. */
data class PracticeFollowDto(
    val followId: String, val versionId: Int, val label: String, val amount: BigDecimal, val firstSession: String?,
    val lastSession: String?, val active: Boolean, val days: Int, val resultInr: BigDecimal, val entries: List<PracticeFollowDayDto>
) {
    companion object {
        private fun JSONObject.money(name: String): BigDecimal = decimalOrNull(name) ?: throw JSONException("Follow has no $name")

        fun parse(json: JSONObject) = PracticeFollowDto(
            json.required("followId"), json.intOrNull("versionId") ?: throw JSONException("Follow has no versionId"), json.required("label"),
            json.money("amount"), json.textOrNull("firstSession"), json.textOrNull("lastSession"), json.boolOrFalse("active"),
            json.intOrNull("days") ?: 0, json.money("resultInr"),
            json.optJSONArray("entries").objects().mapNotNull { e ->
                val day = e.textOrNull("sessionDate") ?: return@mapNotNull null
                PracticeFollowDayDto(day, e.decimalOrNull("netPct") ?: return@mapNotNull null, e.decimalOrNull("resultInr") ?: return@mapNotNull null)
            }
        )

        fun parseList(array: JSONArray): List<PracticeFollowDto> = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map(::parse)
    }
}

/** How the follow control reads: following is practice money only, and only for a strategy still being tested. */
enum class FollowControl { PRACTICE_ONLY, NOT_RUNNING, FOLLOWING, CAN_FOLLOW;

    companion object {
        fun of(mode: TradingMode, strategy: StrategyDto, follow: PracticeFollowDto?): FollowControl = when {
            mode != TradingMode.PRACTICE -> PRACTICE_ONLY
            follow?.active == true -> FOLLOWING
            !strategy.followable -> NOT_RUNNING
            else -> CAN_FOLLOW
        }
    }
}

object FollowAmounts {
    private val PRESETS = listOf(25_000, 50_000)
    private const val MIN = 10_000
    private const val MAX = 10_00_000
    private const val STEP = 1_000

    /** The set-aside choices that fit [available]: the presets, then all of it rounded down to ₹1,000 (server limits). */
    fun choices(available: BigDecimal): List<Int> {
        val all = available.setScale(0, RoundingMode.DOWN).toInt().coerceAtMost(MAX).let { it - it % STEP }
        return (PRESETS.filter { it <= all } + all.takeIf { it >= MIN && it !in PRESETS }).filterNotNull()
    }
}

/** Strategy and follow failures in plain words; never the raw HTTP text. */
object StrategyCopy {
    const val NOT_AVAILABLE = "Strategies are not available yet"
    const val FOLLOW_NOT_AVAILABLE = "Following a strategy is not available yet"
    const val PRACTICE_ONLY = "Following works in Practice only. Switch to Practice to follow with practice money."
    const val UNREACHABLE = PracticeCopy.UNREACHABLE

    fun of(error: Exception, notAvailable: String): MarketDataState<Nothing> {
        if (error is JSONException) return MarketDataState.Error(notAvailable)  // an older server's shape
        val api = error as? MarketApiException ?: return MarketDataState.Error(UNREACHABLE)
        return when {
            api.status == 401 -> MarketDataState.Unavailable
            api.code == "MRA_NOT_CONFIGURED" -> MarketDataState.Error(notAvailable)
            api.code == "MRA_PRACTICE_ONLY" -> MarketDataState.Error(PRACTICE_ONLY)
            // Until the route is deployed every call gets FastAPI's bare "Not Found", or a proxy page with no envelope.
            api.status == 404 && (api.serverMessage == null || api.serverMessage == "Not Found") -> MarketDataState.Error(notAvailable)
            api.status != null && api.status in 400..499 && api.serverMessage != null -> MarketDataState.Error(api.serverMessage)
            else -> MarketDataState.Error(UNREACHABLE)
        }
    }

    /** "+1.2% after costs · Nifty +0.8% · 12 days"; with too few days it says so first and the figures are muted. */
    fun results(r: StrategyResultsDto, percent: (Double) -> String): String {
        if (r.days == 0) return "No paper days yet"
        val figures = listOfNotNull(
            r.netPct?.let { "${percent(it)} after costs" },
            r.indexPct?.let { "Nifty ${percent(it)}" + if (r.indexIncomplete) " (some days missing)" else "" },
            "${r.days} day${if (r.days == 1) "" else "s"}"
        ).joinToString(" · ")
        return if (r.tooFewDays) "Too few days to judge · $figures" else figures
    }
}
