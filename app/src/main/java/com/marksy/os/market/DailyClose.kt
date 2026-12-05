package com.marksy.os.market

import org.json.JSONObject
import java.time.LocalDate

/** One session's close, dated by its IST session day. */
data class DailyClose(val day: LocalDate, val close: Double) {
    companion object {
        /** `/market/candles` data: oldest first `[day, open, high, low, close, volume]`; prices may arrive as decimal strings. */
        fun parse(data: JSONObject): List<DailyClose> {
            val rows = data.optJSONArray("candles") ?: return emptyList()
            return (0 until rows.length()).mapNotNull { i ->
                val c = rows.optJSONArray(i) ?: return@mapNotNull null
                runCatching { DailyClose(LocalDate.parse(c.getString(0).take(10)), c.getDouble(4)) }.getOrNull()?.takeIf { it.close > 0 }
            }.sortedBy { it.day }
        }
    }
}
