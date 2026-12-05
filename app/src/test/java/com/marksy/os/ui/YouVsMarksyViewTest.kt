package com.marksy.os.ui

import com.marksy.os.market.MarketDataState
import com.marksy.os.market.PracticeChargeRates
import com.marksy.os.market.PracticeCompareDto
import com.marksy.os.market.PracticeCompareLine
import com.marksy.os.market.PracticeComparePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class YouVsMarksyViewTest {
    private fun d(day: Int) = LocalDate.of(2026, 12, day)

    private fun line(
        kind: String, label: String, style: String = "same-day", days: Int = 40, early: Boolean = days < 30,
        kept: String = "100.00", points: List<Pair<Int, String>> = listOf(1 to "50.00", 2 to kept)
    ) = PracticeCompareLine(
        kind, label.lowercase(), label, style, "tag", days, early, BigDecimal(kept) + BigDecimal("10.00"), BigDecimal("10.00"), BigDecimal(kept),
        BigDecimal("0.10"), null, points.map { (day, v) -> PracticeComparePoint(d(day), BigDecimal(v)) }
    )

    private val you = line(PracticeCompareLine.YOU, "You", style = "mixed", days = 3)
    private val fade = line(PracticeCompareLine.STRATEGY, "Day Fade Picks", days = 23)
    private val held = line(PracticeCompareLine.STRATEGY, "Swing Picks", style = "held", days = 40)
    private val source = line(PracticeCompareLine.SOURCE, "Channel A", style = "held", days = 12)
    private val nifty = line(PracticeCompareLine.NIFTY, "Nifty 50", style = "index fund", days = 3)
    private val all = listOf(you, fade, held, source, nifty)

    @Test
    fun byDefaultTipSourcesAreOffAndTheRestShowInTheServersOrder() {
        assertEquals(listOf(you, fade, held, nifty), YouVsMarksyView.shown(all, CompareFilter()).lines)
        assertFalse(CompareFilter().dirty)
        assertTrue(CompareFilter(sources = true).dirty)
    }

    @Test
    fun aTradeStyleKeepsYouAndTheIndexFund() {
        assertEquals(listOf(you, fade, nifty), YouVsMarksyView.shown(all, CompareFilter(style = CompareStyle.SAME_DAY)).lines)
        assertEquals(listOf(you, held, source, nifty), YouVsMarksyView.shown(all, CompareFilter(sources = true, style = CompareStyle.HELD)).lines)
    }

    @Test
    fun thirtyDaysOnlyHidesEarlyStrategiesAndSourcesAndCountsThem() {
        val shown = YouVsMarksyView.shown(all, CompareFilter(sources = true, only30 = true))
        assertEquals(listOf(you, held, nifty), shown.lines)
        assertEquals(2, shown.hiddenEarly)
        assertEquals("2 lines hidden: under 30 days", YouVsMarksyView.hiddenNote(2))
        assertEquals("1 line hidden: under 30 days", YouVsMarksyView.hiddenNote(1))
    }

    @Test
    fun onlyAnEarlyStrategyOrSourceIsGreyed() {
        assertTrue(YouVsMarksyView.greyed(fade))
        assertTrue(YouVsMarksyView.greyed(source))
        assertFalse(YouVsMarksyView.greyed(held))
        assertFalse(YouVsMarksyView.greyed(you))
        assertFalse(YouVsMarksyView.greyed(nifty))
        assertEquals("23 of 30 days · same-day trades", YouVsMarksyView.sub(fade))
        assertEquals("40 days · held shares", YouVsMarksyView.sub(held))
        assertEquals("3 days · shares and strategies", YouVsMarksyView.sub(you))
        // Phone 2026-12-05: the Nifty's 1M here and on Overview differed; this line says its window.
        assertEquals("1 day · index fund from 1 Dec open, after its fee", YouVsMarksyView.sub(line(PracticeCompareLine.NIFTY, "Nifty 50", style = "index fund", days = 1)))
    }

    @Test
    fun theBlockShowsOnlyWithSomethingBesideTheIndex() {
        fun dto(lines: List<PracticeCompareLine>) = PracticeCompareDto(100000, "MAX", d(1), d(2), lines)
        assertFalse(YouVsMarksyView.worthShowing(dto(listOf(nifty))))
        assertFalse(YouVsMarksyView.worthShowing(dto(emptyList())))
        assertTrue(YouVsMarksyView.worthShowing(dto(listOf(fade, nifty))))
    }

    @Test
    fun aFailedOrIndexOnlyFirstLoadHidesTheBlock() {
        val onlyIndex = PracticeCompareDto(100000, "MAX", d(1), d(2), listOf(nifty))
        assertNull(YouVsMarksyView.reload(null, MarketDataState.Error("Not found")).data)
        assertNull(YouVsMarksyView.reload(null, MarketDataState.Unavailable).data)
        assertNull(YouVsMarksyView.reload(null, MarketDataState.Loaded(onlyIndex)).data)
        val first = YouVsMarksyView.reload(null, MarketDataState.Loaded(PracticeCompareDto(100000, "MAX", d(1), d(2), listOf(fade, nifty))))
        assertEquals(listOf(fade, nifty), first.data!!.lines)
        assertFalse(first.failed)
    }

    @Test
    fun aLaterFailedReloadKeepsTheLastGoodAnswerAndSaysSo() {
        val good = PracticeCompareDto(100000, "MAX", d(1), d(2), listOf(fade, nifty))
        val kept = YouVsMarksyView.reload(good, MarketDataState.Error("Marksy couldn't be reached."))
        assertEquals(good, kept.data)
        assertTrue(kept.failed)
        assertEquals("Couldn't update. Showing ₹1,00,000 · All.", YouVsMarksyView.staleNote(kept.data!!))
        assertEquals("Couldn't update. Showing ₹50,000 · 3M.", YouVsMarksyView.staleNote(good.copy(amount = 50_000, period = "3M")))
        // A later answer with only the index still loads, so the controls stay.
        val next = YouVsMarksyView.reload(good, MarketDataState.Loaded(good.copy(period = "1M", lines = listOf(nifty))))
        assertEquals(listOf(nifty), next.data!!.lines)
        assertFalse(next.failed)
        assertTrue(YouVsMarksyView.reload(good, MarketDataState.Loaded(good.copy(lines = emptyList()))).failed)
    }

    @Test
    fun amountsAreShortInLakhsAndThousands() {
        assertEquals(listOf("₹10K", "₹50K", "₹1L", "₹5L", "₹10L"), YouVsMarksyView.AMOUNTS.map(YouVsMarksyView::amountLabel))
        assertEquals("₹2.5L", YouVsMarksyView.amountLabel(250_000))
        assertEquals("YOU VS MARKSY · ₹1,00,000 · AFTER COSTS", YouVsMarksyView.caption(100_000))
    }

    @Test
    fun aLineThatStartedLaterStartsLaterOnTheSharedAxis() {
        val early = line(PracticeCompareLine.STRATEGY, "A", kept = "200.00", points = listOf(1 to "-100.00", 2 to "0.00", 3 to "100.00", 4 to "200.00"))
        val late = line(PracticeCompareLine.YOU, "You", kept = "50.00", points = listOf(3 to "20.00", 4 to "50.00"))
        val chart = YouVsMarksyView.chart(listOf(early, late))!!
        assertEquals(listOf(0f, 1f / 3, 2f / 3, 1f), chart.lines[0].points.map { it.first })
        assertEquals(listOf(2f / 3, 1f), chart.lines[1].points.map { it.first })
        // ₹200 at the top, −₹100 at the bottom, ₹0 a third of the way up.
        assertEquals(0f, chart.lines[0].points.last().second)
        assertEquals(1f, chart.lines[0].points.first().second)
        assertEquals(2f / 3, chart.zeroY, 1e-6f)
        assertEquals(d(1), chart.from)
        assertEquals(d(4), chart.to)
        assertNull(YouVsMarksyView.chart(emptyList()))
    }

    @Test
    fun theNoteGivesCostsPerTenThousandFromTheServersRates() {
        val rates = PracticeChargeRates(
            buy = mapOf("sttInr" to "0.001", "exchangeSebiInr" to "0.0000317", "gstInr" to "0.000005706", "stampInr" to "0.00015", "slippageInr" to "0.0003").mapValues { BigDecimal(it.value) },
            sell = mapOf("sttInr" to "0.001", "exchangeSebiInr" to "0.0000317", "gstInr" to "0.000005706", "slippageInr" to "0.0003").mapValues { BigDecimal(it.value) },
            dpInr = BigDecimal("15.93")
        )
        val costs = YouVsMarksyView.notes(rates).first { it.first == "Costs per ₹10,000" }.second
        // ₹14.88 to buy and ₹29.31 to sell ₹10,000 of shares.
        assertTrue(costs, costs.contains("held for days about ₹44 to buy and sell, ₹16 of it the DP charge"))
        assertTrue(costs, costs.contains("Same-day trades about ₹16"))
        assertFalse(YouVsMarksyView.notes(null).first { it.first == "Costs per ₹10,000" }.second.contains("held for days"))
    }

    // Phone 2026-12-05: two strategies both brown, Marksy and AITradingAgent both magenta, ICICI and 5paisa both blue.
    @Test
    fun everyLineHasItsOwnColour() {
        val lines = listOf(you, fade, held) + listOf("Marksy", "AITradingAgent", "ICICI Direct", "5paisa").map { line(PracticeCompareLine.SOURCE, it) } + nifty
        val colors = YouVsMarksyView.lineColors(lines)
        assertEquals(lines.size, colors.values.toSet().size)
        assertEquals(MarksyTheme.Info, colors.getValue(you.key))
    }

    // The server starts "All" at the earliest line it was asked for, so only the shown kinds are asked for.
    @Test
    fun onlyTheShownKindsAreRequested() {
        assertEquals(listOf(PracticeCompareLine.YOU, PracticeCompareLine.STRATEGY, PracticeCompareLine.NIFTY), YouVsMarksyView.requestKinds(CompareFilter()))
        assertEquals(YouVsMarksyView.KINDS, YouVsMarksyView.requestKinds(CompareFilter(sources = true)))
        assertEquals(YouVsMarksyView.requestKinds(CompareFilter()), YouVsMarksyView.requestKinds(CompareFilter(style = CompareStyle.HELD, only30 = true)))
    }
}
