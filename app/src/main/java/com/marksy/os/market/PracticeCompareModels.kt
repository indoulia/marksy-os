package com.marksy.os.market

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate

// You vs Marksy (marksy-api `/me/practice/compare`): one amount over the same sessions, each line after its own costs.
private fun JSONObject.money(name: String): BigDecimal = decimalOrNull(name) ?: throw JSONException("Compare line has no $name")
private fun JSONObject.dateOrNull(name: String): LocalDate? = textOrNull(name)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
// Uncapped, unlike objects(): a line has one point per session.
private fun JSONArray?.every(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** Kept so far, after costs, at that session's close. */
data class PracticeComparePoint(val date: LocalDate, val keptInr: BigDecimal)

/** One line; [points] oldest first, the last equal to [keptInr]; [earnedInr] is [keptInr] plus [costInr]. */
data class PracticeCompareLine(
    val kind: String, val id: String, val label: String, val tradeStyle: String, val costTag: String, val days: Int, val early: Boolean,
    val earnedInr: BigDecimal, val costInr: BigDecimal, val keptInr: BigDecimal, val keptPct: BigDecimal, val costParts: PracticeCostParts?,
    val points: List<PracticeComparePoint>
) {
    val key: String get() = "$kind|$id"

    companion object {
        const val YOU = "YOU"
        const val STRATEGY = "STRATEGY"
        const val SOURCE = "SOURCE"
        const val NIFTY = "NIFTY"

        fun parse(json: JSONObject) = PracticeCompareLine(
            json.textOrNull("kind") ?: throw JSONException("Compare line has no kind"), json.textOrNull("id") ?: "",
            json.textOrNull("label") ?: "", json.textOrNull("tradeStyle") ?: "", json.textOrNull("costTag") ?: "",
            json.intOrNull("days") ?: 0, json.boolOrFalse("early"),
            json.money("earnedInr"), json.money("costInr"), json.money("keptInr"), json.money("keptPct"),
            PracticeCostParts.parse(json.optJSONObject("costParts")),
            json.optJSONArray("points").every().mapNotNull { p -> p.dateOrNull("date")?.let { d -> p.decimalOrNull("keptInr")?.let { PracticeComparePoint(d, it) } } }
        )
    }
}

/** Lines in the server's fixed order (you, strategies, tip sources, the Nifty 50), never ranked; [to] is the as-of session. */
data class PracticeCompareDto(val amount: Int, val period: String, val from: LocalDate?, val to: LocalDate?, val lines: List<PracticeCompareLine>) {
    companion object {
        fun parse(json: JSONObject) = PracticeCompareDto(
            json.intOrNull("amount") ?: throw JSONException("Compare answer has no amount"), json.textOrNull("period") ?: "",
            json.dateOrNull("from"), json.dateOrNull("to"), json.optJSONArray("lines").every().map(PracticeCompareLine::parse)
        )
    }
}
