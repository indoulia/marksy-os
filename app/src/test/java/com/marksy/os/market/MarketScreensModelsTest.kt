package com.marksy.os.market

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MarketScreensModelsTest {
    @Test
    fun sectorStrengthKeepsServerOrderAndNullPeriods() {
        val s = SectorStrengthDto.parse(JSONObject(
            """{"asOf": "2026-12-04",
               "benchmark": {"name": "Nifty 50", "lastCloseDate": "2026-12-04", "dayPct": 0.41, "weekPct": -1.1, "monthPct": 2.3, "threeMonthPct": 5.0, "monthVsNiftyPct": null},
               "sectors": [
                 {"name": "Pharma", "lastCloseDate": "2026-12-04", "dayPct": 1.2, "weekPct": 2.0, "monthPct": 6.1, "threeMonthPct": null, "monthVsNiftyPct": 3.8},
                 {"name": "Media", "lastCloseDate": "2026-12-03", "dayPct": -0.5, "weekPct": null, "monthPct": -4.0, "threeMonthPct": -9.5, "monthVsNiftyPct": -6.3},
                 {"lastCloseDate": "2026-12-04", "dayPct": 1.0}
               ]}"""
        ))
        assertEquals(LocalDate.of(2026, 12, 4), s.asOf)
        assertEquals("Nifty 50", s.benchmark!!.name)
        assertEquals(-1.1, s.benchmark!!.weekPct!!, 0.0)
        assertNull(s.benchmark!!.monthVsNiftyPct)
        assertEquals(listOf("Pharma", "Media"), s.sectors.map { it.name })
        assertNull(s.sectors[0].threeMonthPct)
        assertEquals(3.8, s.sectors[0].monthVsNiftyPct!!, 0.0)
        assertEquals(LocalDate.of(2026, 12, 3), s.sectors[1].lastCloseDate)
        assertNull(s.sectors[1].weekPct)
    }

    @Test
    fun sectorStrengthWithNoNiftyBarsHasNoDateOrBenchmark() {
        val s = SectorStrengthDto.parse(JSONObject("""{"asOf": null, "benchmark": null, "sectors": []}"""))
        assertNull(s.asOf)
        assertNull(s.benchmark)
        assertTrue(s.sectors.isEmpty())
    }

    @Test
    fun screensListCarriesCountsUniverseAndDisclaimer() {
        val s = ScreensDto.parse(JSONObject(
            """{"asOf": "2026-12-04", "universe": "Liquid-200", "universeSize": 198,
               "disclaimer": "A screen is a filter, not a tip.",
               "screens": [
                 {"id": "high_52w_heavy_volume", "name": "52-week high on heavy volume", "rule": "Today's close is the highest close of the last 52 weeks.", "matchCount": 3, "recentCount": 11},
                 {"name": "No id"},
                 {"id": "near_52w_low", "name": "Near 52-week low", "rule": "Close is within 5%.", "matchCount": 0, "recentCount": 0}
               ]}"""
        ))
        assertEquals(LocalDate.of(2026, 12, 4), s.asOf)
        assertEquals("Liquid-200", s.universe)
        assertEquals(198, s.universeSize)
        assertEquals("A screen is a filter, not a tip.", s.disclaimer)
        assertEquals(listOf("high_52w_heavy_volume", "near_52w_low"), s.screens.map { it.id })
        assertEquals(ScreenSummaryDto("high_52w_heavy_volume", "52-week high on heavy volume", "Today's close is the highest close of the last 52 weeks.", 3, 11), s.screens[0])
    }

    @Test
    fun screenDetailReadsDecimalStringsAndKeepsEveryMatchNewestFirst() {
        val many = (1..60).joinToString(",") { """{"symbol": "S$it", "name": null, "matchedOn": "2026-12-01", "matchedClose": "100.00", "latestClose": "101.50", "moveSinceMatchedPct": "1.50"}""" }
        val d = ScreenDetailDto.parse(JSONObject(
            """{"id": "big_drop_heavy_volume", "name": "Big drop on heavy volume", "rule": "Close fell 5% or more.", "asOf": "2026-12-04",
               "universe": "Liquid-200", "universeSize": 200, "disclaimer": "Not a tip.",
               "matches": [
                 {"symbol": "BEL", "name": "Bharat Electronics", "matchedOn": "2026-12-04", "matchedClose": "412.35", "latestClose": "412.35", "moveSinceMatchedPct": "0.00"},
                 {"symbol": "TRENT", "name": "Trent", "matchedOn": "2026-11-28", "matchedClose": "5120.00", "latestClose": "4958.10", "moveSinceMatchedPct": "-3.16"},
                 {"symbol": "NODATE", "matchedOn": null, "matchedClose": "1", "latestClose": "1", "moveSinceMatchedPct": "0"},
                 $many
               ]}"""
        ))
        assertEquals("Big drop on heavy volume", d.name)
        assertEquals(LocalDate.of(2026, 12, 4), d.asOf)
        assertEquals(62, d.matches.size)
        val t = d.matches[1]
        assertEquals(ScreenMatchDto("TRENT", "Trent", LocalDate.of(2026, 11, 28), 5120.0, 4958.10, -3.16), t)
        assertNull(d.matches[2].name)
    }

    @Test
    fun symbolScreensListsWhatTheStockMatched() {
        val s = SymbolScreensDto.parse(JSONObject(
            """{"symbol": "BEL", "asOf": "2026-12-04", "screens": [
                 {"id": "high_52w_heavy_volume", "name": "52-week high on heavy volume", "matchedOn": "2026-12-03"},
                 {"id": "", "name": "Blank id", "matchedOn": "2026-12-03"}
               ]}"""
        ))
        assertEquals("BEL", s.symbol)
        assertEquals(listOf(SymbolScreenDto("high_52w_heavy_volume", "52-week high on heavy volume", LocalDate.of(2026, 12, 3))), s.screens)
        assertTrue(SymbolScreensDto.parse(JSONObject("""{"symbol": "INFY", "asOf": null, "screens": []}""")).screens.isEmpty())
    }
}
