package com.marksy.os.market

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

// Sector strength (`/market/sectors/strength`) and Screens (`/market/screens`); moves are percent, prices rupees (decimal strings).
private fun JSONObject.dateOrNull(name: String): LocalDate? = textOrNull(name)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }

// Unlike objects(), never capped: a screen can match more than fifty stocks in ten sessions.
private fun JSONArray?.every(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** One sectoral index (or the Nifty 50 itself); a period is null when its history is too short. */
data class SectorStrengthRowDto(
    val name: String, val lastCloseDate: LocalDate?, val dayPct: Double?, val weekPct: Double?, val monthPct: Double?,
    val threeMonthPct: Double?, val monthVsNiftyPct: Double?
) {
    companion object {
        fun parse(json: JSONObject): SectorStrengthRowDto? = SectorStrengthRowDto(
            json.textOrNull("name") ?: return null, json.dateOrNull("lastCloseDate"), json.doubleOrNull("dayPct"), json.doubleOrNull("weekPct"),
            json.doubleOrNull("monthPct"), json.doubleOrNull("threeMonthPct"), json.doubleOrNull("monthVsNiftyPct")
        )
    }
}

/** [sectors] strongest first against the Nifty 50 over a month, as the server sorts them. */
data class SectorStrengthDto(val asOf: LocalDate?, val benchmark: SectorStrengthRowDto?, val sectors: List<SectorStrengthRowDto>) {
    companion object {
        fun parse(json: JSONObject) = SectorStrengthDto(
            json.dateOrNull("asOf"), json.optJSONObject("benchmark")?.let(SectorStrengthRowDto::parse),
            json.optJSONArray("sectors").objects().mapNotNull(SectorStrengthRowDto::parse)
        )
    }
}

/** [matchCount] matched on the newest session; [recentCount] on any of the last ten. */
data class ScreenSummaryDto(val id: String, val name: String, val rule: String, val matchCount: Int, val recentCount: Int)

data class ScreensDto(val asOf: LocalDate?, val universe: String, val universeSize: Int, val disclaimer: String, val screens: List<ScreenSummaryDto>) {
    companion object {
        fun parse(json: JSONObject) = ScreensDto(
            json.dateOrNull("asOf"), json.textOrNull("universe") ?: "", json.intOrNull("universeSize") ?: 0, json.textOrNull("disclaimer") ?: "",
            json.optJSONArray("screens").objects().mapNotNull { s ->
                ScreenSummaryDto(
                    s.textOrNull("id") ?: return@mapNotNull null, s.textOrNull("name") ?: return@mapNotNull null, s.textOrNull("rule") ?: "",
                    s.intOrNull("matchCount") ?: 0, s.intOrNull("recentCount") ?: 0
                )
            }
        )
    }
}

/** One stock's newest match in the last ten sessions and its move from that close to the latest one. */
data class ScreenMatchDto(
    val symbol: String, val name: String?, val matchedOn: LocalDate, val matchedClose: Double?, val latestClose: Double?, val moveSinceMatchedPct: Double?
)

/** [matches] newest first. */
data class ScreenDetailDto(
    val id: String, val name: String, val rule: String, val asOf: LocalDate?, val universe: String, val universeSize: Int, val disclaimer: String,
    val matches: List<ScreenMatchDto>
) {
    companion object {
        fun parse(json: JSONObject) = ScreenDetailDto(
            json.textOrNull("id") ?: "", json.textOrNull("name") ?: "", json.textOrNull("rule") ?: "", json.dateOrNull("asOf"),
            json.textOrNull("universe") ?: "", json.intOrNull("universeSize") ?: 0, json.textOrNull("disclaimer") ?: "",
            json.optJSONArray("matches").every().mapNotNull { m ->
                ScreenMatchDto(
                    m.textOrNull("symbol") ?: return@mapNotNull null, m.textOrNull("name"), m.dateOrNull("matchedOn") ?: return@mapNotNull null,
                    m.doubleOrNull("matchedClose"), m.doubleOrNull("latestClose"), m.doubleOrNull("moveSinceMatchedPct")
                )
            }
        )
    }
}

data class SymbolScreenDto(val id: String, val name: String, val matchedOn: LocalDate?)

/** The screens one stock matched in the last ten sessions; empty when none or it is outside the universe. */
data class SymbolScreensDto(val symbol: String, val asOf: LocalDate?, val screens: List<SymbolScreenDto>) {
    companion object {
        fun parse(json: JSONObject) = SymbolScreensDto(
            json.textOrNull("symbol") ?: "", json.dateOrNull("asOf"),
            json.optJSONArray("screens").objects().mapNotNull { s ->
                SymbolScreenDto(s.textOrNull("id") ?: return@mapNotNull null, s.textOrNull("name") ?: return@mapNotNull null, s.dateOrNull("matchedOn"))
            }
        )
    }
}
