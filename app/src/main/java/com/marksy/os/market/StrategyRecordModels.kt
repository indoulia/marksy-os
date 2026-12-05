package com.marksy.os.market

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// A strategy's paper record (marksy-api `/strategies/{id}/record`): each settled day's earned, costs and kept, in rupees.
private fun JSONObject.need(name: String): JSONObject = optJSONObject(name) ?: throw JSONException("Paper record has no $name")
private fun JSONObject.count(name: String): Int = intOrNull(name) ?: throw JSONException("Paper record has no $name")

// Unlike objects(), never capped: a record grows by one day every session.
private fun JSONArray?.all(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** Where the costs went, in rupees; null when the server could not rebuild them (it then sends every part null). */
data class PaperCostPartsDto(
    val brokerInr: Double, val sttInr: Double, val exchangeSebiInr: Double, val gstInr: Double, val stampInr: Double, val slippageInr: Double, val dpInr: Double
) {
    companion object {
        fun parse(json: JSONObject?): PaperCostPartsDto? {
            if (json == null) return null
            val v = listOf("brokerInr", "sttInr", "exchangeSebiInr", "gstInr", "stampInr", "slippageInr", "dpInr").map { json.doubleOrNull(it) ?: return null }
            return PaperCostPartsDto(v[0], v[1], v[2], v[3], v[4], v[5], v[6])
        }
    }
}

/** One settled paper day; percents are of that day's paper amount. */
data class PaperDayDto(
    val sessionDate: String, val grossInr: Double?, val costInr: Double?, val netInr: Double?, val netPct: Double, val indexPct: Double?,
    val pickCount: Int, val costParts: PaperCostPartsDto?
) {
    companion object {
        fun parse(json: JSONObject) = PaperDayDto(
            json.textOrNull("sessionDate") ?: throw JSONException("Paper day has no sessionDate"), json.doubleOrNull("grossInr"), json.doubleOrNull("costInr"),
            json.doubleOrNull("netInr"), json.doubleOrNull("netPct") ?: throw JSONException("Paper day has no netPct"), json.doubleOrNull("indexPct"),
            json.intOrNull("pickCount") ?: 0, PaperCostPartsDto.parse(json.optJSONObject("costParts"))
        )
    }
}

/** The days added up (percents summed, not compounded); [deepestFallInr] is a positive drop below the best running total. */
data class PaperRecordSummaryDto(
    val days: Int, val minDays: Int, val daysToLook: Int, val daysUp: Int, val daysBeatIndex: Int,
    val grossInr: Double?, val costInr: Double?, val netInr: Double?, val grossPct: Double?, val costPct: Double?, val netPct: Double?,
    val costParts: PaperCostPartsDto?, val deepestFallInr: Double?, val deepestFallPct: Double?
) {
    companion object {
        fun parse(json: JSONObject) = PaperRecordSummaryDto(
            json.count("days"), json.intOrNull("minDays") ?: 30, json.count("daysToLook"), json.count("daysUp"), json.count("daysBeatIndex"),
            json.doubleOrNull("grossInr"), json.doubleOrNull("costInr"), json.doubleOrNull("netInr"),
            json.doubleOrNull("grossPct"), json.doubleOrNull("costPct"), json.doubleOrNull("netPct"),
            PaperCostPartsDto.parse(json.optJSONObject("costParts")), json.doubleOrNull("deepestFallInr"), json.doubleOrNull("deepestFallPct")
        )
    }
}

/** [days] oldest first; [capitalInr] is the paper amount each session. */
data class PaperRecordDto(val versionId: Int, val label: String, val capitalInr: Int?, val summary: PaperRecordSummaryDto, val days: List<PaperDayDto>) {
    companion object {
        fun parse(json: JSONObject) = PaperRecordDto(
            json.count("versionId"), json.textOrNull("label") ?: "", json.intOrNull("capitalInr"),
            PaperRecordSummaryDto.parse(json.need("summary")), json.optJSONArray("days").all().map(PaperDayDto::parse)
        )
    }
}

/** A paper trade closed that day; SHORT is sold at [entryPrice] and bought back at [exitPrice]. */
data class PaperPickDto(
    val symbol: String, val side: String, val entryDate: String, val entryPrice: Double, val exitPrice: Double, val quantity: Int,
    val grossInr: Double, val costInr: Double, val netInr: Double
) {
    val short: Boolean get() = side == "SHORT"
}

data class PaperDayDetailDto(val day: PaperDayDto, val picks: List<PaperPickDto>) {
    companion object {
        fun parse(json: JSONObject): PaperDayDetailDto {
            val day = PaperDayDto.parse(json)
            return PaperDayDetailDto(day, json.optJSONArray("picks").all().mapNotNull { p ->
                PaperPickDto(
                    p.textOrNull("symbol") ?: return@mapNotNull null, p.textOrNull("side") ?: "SHORT", p.textOrNull("entryDate") ?: day.sessionDate,
                    p.doubleOrNull("entryPrice") ?: return@mapNotNull null, p.doubleOrNull("exitPrice") ?: return@mapNotNull null, p.intOrNull("quantity") ?: 0,
                    p.doubleOrNull("grossInr") ?: 0.0, p.doubleOrNull("costInr") ?: 0.0, p.doubleOrNull("netInr") ?: return@mapNotNull null
                )
            })
        }
    }
}
