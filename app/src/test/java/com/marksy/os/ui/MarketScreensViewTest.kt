package com.marksy.os.ui

import com.marksy.os.market.ScreenSummaryDto
import com.marksy.os.market.ScreensDto
import com.marksy.os.market.SectorStrengthRowDto
import com.marksy.os.market.SymbolScreenDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class MarketScreensViewTest {
    private fun sector(name: String, vsNifty: Double?, day: Double? = null) = SectorStrengthRowDto(name, null, day, null, null, null, vsNifty)

    @Test
    fun barsShareOneScaleCentredOnZero() {
        val bars = SectorBoard.bars(listOf(sector("Pharma", 3.8), sector("IT", 1.0), sector("Realty", null), sector("Media", -6.3)))
        assertEquals(listOf("Pharma", "IT", "Realty", "Media"), bars.map { it.row.name })
        assertEquals(3.8f / 6.3f, bars[0].share, 1e-4f)
        assertEquals(1.0f / 6.3f, bars[1].share, 1e-4f)
        assertEquals(0f, bars[2].share, 0f)
        assertEquals(-1f, bars[3].share, 0f)
    }

    @Test
    fun aTinyMoveStillDrawsAndAllZeroDrawsNothing() {
        assertEquals(SheetVisuals.MIN_SHARE, SectorBoard.bars(listOf(sector("A", 0.05), sector("B", -6.0)))[0].share, 0f)
        assertEquals(listOf(0f, 0f), SectorBoard.bars(listOf(sector("A", 0.0), sector("B", null))).map { it.share })
    }

    @Test
    fun collapsedShowsTheThreeStrongestAndThreeWeakest() {
        val bars = SectorBoard.bars((1..8).map { sector("S$it", 9.0 - it) })
        assertEquals(listOf("S1", "S2", "S3", "S6", "S7", "S8"), SectorBoard.visible(bars, all = false).map { it.row.name })
        assertEquals(8, SectorBoard.visible(bars, all = true).size)
        assertEquals(6, SectorBoard.visible(bars.take(6), all = false).size)
    }

    @Test
    fun missingFiguresReadAsADash() {
        assertEquals("+3.80%", SectorBoard.value(3.8))
        assertEquals("−6.30%", SectorBoard.value(-6.3))
        assertEquals("—", SectorBoard.value(null))
        assertEquals("1D +0.4%", SectorBoard.badge("1D", 0.41))
        assertEquals("3M —", SectorBoard.badge("3M", null))
        assertEquals(listOf("1D", "1W", "1M", "3M"), SectorBoard.periods(sector("A", 1.0, day = 0.2)).map { it.first })
        assertEquals(0.2, SectorBoard.periods(sector("A", 1.0, day = 0.2))[0].second!!, 0.0)
    }

    @Test
    fun captionAndSpokenRowSayWhatTheBarMeans() {
        assertEquals("SECTORS VS NIFTY 50 · 1M · CLOSE 4 DEC", SectorBoard.caption(LocalDate.of(2026, 12, 4)))
        assertEquals("SECTORS VS NIFTY 50 · 1M", SectorBoard.caption(null))
        assertEquals("Pharma 3.80% stronger than the Nifty 50 over a month", SectorBoard.spoken(sector("Pharma", 3.8)))
        assertEquals("Media 6.30% weaker than the Nifty 50 over a month", SectorBoard.spoken(sector("Media", -6.3)))
        assertEquals("Realty: no one-month figure yet", SectorBoard.spoken(sector("Realty", null)))
    }

    private val high = ScreenSummaryDto("high_52w_heavy_volume", "52-week high on heavy volume", "Today's close is the highest close of the last 52 weeks.", 3, 11)

    @Test
    fun screenRowLineCountsTheCloseAndTheLastTenSessions() {
        assertEquals("3 on 4 Dec · 11 in 10 sessions", ScreenBoard.line(high, LocalDate.of(2026, 12, 4)))
        assertEquals("11 in 10 sessions", ScreenBoard.line(high, null))
    }

    @Test
    fun shownLineSaysHowManyOfTheMatchesAreListed() {
        assertEquals(10, ScreenBoard.shown(25))
        assertEquals(3, ScreenBoard.shown(3))
        assertEquals("10 of 25 matches shown.", ScreenBoard.shownLine(25))
        assertEquals("All 3 matches shown.", ScreenBoard.shownLine(3))
        assertEquals("1 match shown.", ScreenBoard.shownLine(1))
        assertEquals("No matches in the last 10 sessions.", ScreenBoard.shownLine(0))
    }

    @Test
    fun showAllUnfoldsEveryMatchInPlace() {
        assertEquals(25, ScreenBoard.shown(25, all = true))
        assertEquals("All 25 matches shown.", ScreenBoard.shownLine(25, all = true))
        assertEquals("Show all 25", ScreenBoard.toggle(25, all = false))
        assertEquals("Show fewer", ScreenBoard.toggle(25, all = true))
        assertEquals(null, ScreenBoard.toggle(10, all = false))
    }

    @Test
    fun matchAndPillWordsCarryTheMatchDay() {
        assertEquals("matched 28 Nov", ScreenBoard.matched(LocalDate.of(2026, 11, 28)))
        assertEquals("−3.16%", ScreenBoard.move(-3.16))
        assertEquals("—", ScreenBoard.move(null))
        assertEquals("52-week high on heavy volume · 3 Dec", ScreenBoard.pill(SymbolScreenDto("x", "52-week high on heavy volume", LocalDate.of(2026, 12, 3))))
        assertEquals("Near 52-week low", ScreenBoard.pill(SymbolScreenDto("y", "Near 52-week low", null)))
        assertEquals("10 sessions to 4 Dec", ScreenBoard.inScreensNote(LocalDate.of(2026, 12, 4)))
        assertEquals("Last 10 sessions", ScreenBoard.inScreensNote(null))
    }

    @Test
    fun notesNameEachRuleAndNeverSayBuyOrSell() {
        val notes = ScreenBoard.notes(ScreensDto(LocalDate.of(2026, 12, 4), "Liquid-200", 198, "A screen is a filter, not a tip.", listOf(high)))
        assertEquals(high.name to high.rule, notes.first())
        assertEquals(null, notes.last().first)
        val words = notes.joinToString(" ") { "${it.first} ${it.second}" } + ScreenBoard.CAPTION + ScreenBoard.line(high, null) + ScreenBoard.shownLine(25) +
            SectorBoard.notes().joinToString(" ") { it.second }
        assertFalse(Regex("(?i)\\b(buy|sell|recommend)").containsMatchIn(words))
    }
}
