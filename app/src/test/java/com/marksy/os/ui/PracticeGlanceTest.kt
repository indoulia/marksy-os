package com.marksy.os.ui

import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeFollowDayDto
import com.marksy.os.market.PracticeFollowDto
import com.marksy.os.market.PracticeHoldingDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.practice.PracticeBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class PracticeGlanceTest {
    private fun d(v: String) = BigDecimal(v)

    private fun holding(symbol: String, qty: Int, invested: String, last: String?): PracticeHoldingDto {
        val inv = d(invested)
        val value = last?.let { (d(it) * BigDecimal(qty)).setScale(2, RoundingMode.HALF_UP) } ?: inv
        return PracticeHoldingDto(symbol, qty, inv, inv.divide(BigDecimal(qty), 2, RoundingMode.HALF_UP), last?.let(::d), last?.let { "2026-12-04" }, value, value - inv)
    }

    // Consistent the way the server keeps it: cash = start + sales P&L + strategy results − what the held shares cost.
    private fun account(
        holdings: List<PracticeHoldingDto>, realised: String = "320.00", strategies: String = "0.00", reserved: String = "0.00",
        followed: String = "0.00", cost: String = "60.00", pending: Int = 0
    ): PracticeAccountDto {
        val invested = holdings.fold(BigDecimal.ZERO) { s, h -> s + h.invested }
        val value = holdings.fold(BigDecimal.ZERO) { s, h -> s + h.marketValue }
        val cash = d("100000.00") + d(realised) + d(strategies) - invested
        return PracticeAccountDto(
            d("100000.00"), cash, d(reserved), cash - d(reserved) - d(followed), value, cash + value, d(cost), d(realised),
            value - invested, pending, d("0.00225"), null, d(followed)
        )
    }

    private val castrol = holding("CASTROLIND", 100, "18990.00", "198.50")
    private val gvk = holding("GVKPIL", 2000, "4000.00", "2.06")

    private fun book(a: PracticeAccountDto, h: List<PracticeHoldingDto>, live: Map<String, BigDecimal> = emptyMap()) = PracticeBook.of(a, h, live)

    private fun follow(id: String, result: String, active: Boolean = true, days: List<String> = emptyList()) = PracticeFollowDto(
        id, 1, "Day Fade Picks", d("25000"), "2026-12-01", null, active, days.size, d(result),
        days.mapIndexed { i, pct -> PracticeFollowDayDto("2026-12-0${days.size - i}", d(pct), d(pct) * d("250")) }
    )

    private fun order(status: String) = PracticeOrderDto(
        "1", "INFY", "BUY", 1, status, "2026-12-03T12:30:00Z", "2026-12-04T03:45:00Z", "", null, null,
        null, null, null, null, null, null, null, null
    )

    private fun sum(v: List<Float>) = v.fold(0f) { s, x -> s + x }

    @Test
    fun theSlicesAddUpToTheTotalShown() {
        val h = listOf(castrol, gvk)
        val b = book(account(h, followed = "25000.00"), h)
        val slices = PracticeGlance.slices(b)
        assertEquals(listOf(MoneyPart.FREE, MoneyPart.SHARES, MoneyPart.STRATEGIES), slices.map { it.part })
        assertEquals(b.account.availableCash, slices[0].amount)
        assertEquals(b.account.holdingsValue, slices[1].amount)
        assertEquals(d("25000.00"), slices[2].amount)
        assertEquals(0, slices.fold(BigDecimal.ZERO) { s, x -> s + x.amount }.compareTo(b.total))
        assertEquals(1f, sum(slices.map { it.share }), 1e-6f)
    }

    @Test
    fun waitingOrdersShowOnlyWhileMoneyIsSetAsideForThem() {
        val h = listOf(castrol)
        val waiting = PracticeGlance.slices(book(account(h, reserved = "1500.00", pending = 1), h))
        assertEquals(MoneyPart.WAITING, waiting.last().part)
        assertEquals(d("1500.00"), waiting.last().amount)
        assertEquals(0, waiting.fold(BigDecimal.ZERO) { s, x -> s + x.amount }.compareTo(book(account(h, reserved = "1500.00"), h).total))
        assertTrue(PracticeGlance.slices(book(account(h), h)).none { it.part == MoneyPart.WAITING })
    }

    @Test
    fun aLivePriceMovesTheSharesSliceWithTheTotal() {
        val h = listOf(castrol)
        val b = book(account(h), h, mapOf("CASTROLIND" to d("200.00")))
        val slices = PracticeGlance.slices(b)
        assertEquals(d("20000.00"), slices.first { it.part == MoneyPart.SHARES }.amount)
        assertEquals(0, slices.fold(BigDecimal.ZERO) { s, x -> s + x.amount }.compareTo(b.total))
    }

    @Test
    fun nothingToShareDrawsNothing() {
        assertEquals(listOf(0f, 0f, 0f), PracticeGlance.shares(listOf(d("0"), d("0.00"), d("0"))))
    }

    @Test
    fun sharesFollowTheAmounts() {
        val s = PracticeGlance.shares(listOf(d("50"), d("25"), d("25")))
        assertEquals(0.5f, s[0], 1e-6f)
        assertEquals(0.25f, s[1], 1e-6f)
        assertEquals(0.25f, s[2], 1e-6f)
    }

    @Test
    fun aTinySliceStaysVisibleAndTheRingStillSumsToOne() {
        val s = PracticeGlance.shares(listOf(d("100000"), d("10"), d("0"), d("12")))
        assertEquals(PracticeGlance.MIN_SLICE, s[1], 1e-6f)
        assertEquals(0f, s[2], 0f)
        assertEquals(PracticeGlance.MIN_SLICE, s[3], 1e-6f)
        assertEquals(1f, sum(s), 1e-6f)
    }

    @Test
    fun aSliceJustAboveTheFloorIsNotPushedUnderIt() {
        val s = PracticeGlance.shares(listOf(d("1000"), d("1"), d("1"), d("31.5")))
        assertTrue(s.all { it == 0f || it >= PracticeGlance.MIN_SLICE - 1e-6f })
        assertEquals(1f, sum(s), 1e-6f)
    }

    @Test
    fun aNegativeAmountDrawsNoSlice() {
        assertEquals(listOf(0f, 1f, 0f), PracticeGlance.shares(listOf(d("-500"), d("1000"), d("0"))))
    }

    @Test
    fun theChangePillRisesFallsOrStaysNeutral() {
        val h = listOf(castrol)
        val up = PracticeGlance.change(book(account(h), h))
        assertEquals(TrackTone.POSITIVE, up.tone)
        assertEquals(true, up.up)
        assertEquals("+₹1,180 · +1.18%", up.text)

        val down = PracticeGlance.change(book(account(h, realised = "-2000.00"), h))
        assertEquals(TrackTone.NEGATIVE, down.tone)
        assertEquals(false, down.up)
        assertEquals("−₹1,140 · −1.14%", down.text)

        val flat = PracticeGlance.change(book(account(emptyList(), realised = "0.00"), emptyList()))
        assertEquals(TrackTone.NEUTRAL, flat.tone)
        assertNull(flat.up)
        assertEquals("₹0 · 0.00%", flat.text)

        val paisa = PracticeGlance.change(book(account(emptyList(), realised = "0.40"), emptyList()))
        assertEquals(TrackTone.NEUTRAL, paisa.tone)
    }

    @Test
    fun aFollowResultIsYourMoneySoItTakesUpOrDownColours() {
        assertEquals(TrackTone.POSITIVE, PracticeGlance.result(follow("a", "260.40")).tone)
        assertEquals("+₹260", PracticeGlance.result(follow("a", "260.40")).text)
        assertEquals(TrackTone.NEGATIVE, PracticeGlance.result(follow("b", "-75.00")).tone)
        assertEquals(TrackTone.NEUTRAL, PracticeGlance.result(follow("c", "0.00")).tone)
    }

    @Test
    fun bookedOpenAndStrategiesAddUpToTheChange() {
        val h = listOf(castrol, gvk)
        val b = book(account(h, strategies = "260.00", followed = "25000.00"), h, mapOf("GVKPIL" to d("2.10")))
        val f = PracticeGlance.figures(b, listOf(follow("a", "300.00"), follow("b", "-40.00", active = false)))
        assertEquals(listOf("Booked", "Open", "Strategies", "Costs"), f.map { it.label })
        assertEquals(d("320.00"), f[0].value)
        assertEquals(b.holdings.fold(BigDecimal.ZERO) { s, l -> s + l.gain }, f[1].value)
        assertEquals(d("260.00"), f[2].value)
        assertEquals(d("60.00"), f[3].value)
        assertEquals(0, (f[0].value!! + f[1].value!! + f[2].value!!).compareTo(b.pnl))
    }

    @Test
    fun strategiesShowOnlyWhenThereAreFollowsAndDashWhenUnknown() {
        val h = listOf(castrol)
        assertTrue(PracticeGlance.figures(book(account(h), h), emptyList()).none { it.label == "Strategies" })
        val unknown = PracticeGlance.figures(book(account(h, followed = "25000.00"), h), null).single { it.label == "Strategies" }
        assertNull(unknown.value)
    }

    @Test
    fun aFreshAccountIsNew() {
        val b = book(account(emptyList(), realised = "0.00"), emptyList())
        assertTrue(PracticeGlance.fresh(b, emptyList(), emptyList()))
        assertTrue(PracticeGlance.fresh(b, emptyList(), null))
    }

    @Test
    fun anyActivityOrAnUnknownOrderListIsNotNew() {
        val empty = book(account(emptyList(), realised = "0.00"), emptyList())
        assertFalse(PracticeGlance.fresh(empty, null, emptyList()))
        assertFalse(PracticeGlance.fresh(empty, listOf(order(PracticeOrderDto.CANCELLED)), emptyList()))
        assertFalse(PracticeGlance.fresh(empty, emptyList(), listOf(follow("a", "0.00", active = false))))
        assertFalse(PracticeGlance.fresh(book(account(listOf(castrol)), listOf(castrol)), emptyList(), emptyList()))
        assertFalse(PracticeGlance.fresh(book(account(emptyList(), realised = "5.00"), emptyList()), emptyList(), emptyList()))
    }

    @Test
    fun sectionsShowOnlyWhatTheAccountHas() {
        val h = listOf(castrol)
        val b = book(account(h), h)
        val none = PracticeGlance.sections(b, listOf(order(PracticeOrderDto.FILLED)), emptyList())
        assertTrue(none.shares)
        assertFalse(none.strategies)
        assertFalse(none.waiting)
        assertTrue(none.orders)
        val all = PracticeGlance.sections(b, listOf(order(PracticeOrderDto.PENDING)), listOf(follow("a", "0.00", active = false)))
        assertTrue(all.strategies)
        assertTrue(all.waiting)
        assertFalse(PracticeGlance.sections(book(account(emptyList()), emptyList()), emptyList(), emptyList()).let { it.shares || it.orders })
    }

    @Test
    fun theTopThreeAreTheLargestHoldings() {
        val h = listOf(holding("A", 1, "100.00", "100.00"), holding("B", 1, "900.00", "900.00"), holding("C", 1, "500.00", "500.00"), holding("D", 1, "700.00", "700.00"))
        val b = book(account(h), h)
        assertEquals(listOf("B", "D", "C"), PracticeGlance.top(b.holdings, all = false).map { it.holding.symbol })
        assertEquals(listOf("B", "D", "C", "A"), PracticeGlance.top(b.holdings, all = true).map { it.holding.symbol })
        assertTrue(PracticeGlance.moreThanTop(b.holdings))
        assertFalse(PracticeGlance.moreThanTop(b.holdings.take(3)))
    }

    @Test
    fun aHoldingWithoutAPriceHasNoGainToShow() {
        val h = listOf(holding("NOPRICE", 10, "1000.00", null), castrol)
        val b = book(account(h), h)
        assertNull(PracticeGlance.gain(b.holdings[0]))
        val g = PracticeGlance.gain(b.holdings[1])!!
        assertEquals(d("860.00"), g.amount)
        assertEquals(860.0 / 18990.0 * 100, g.percent!!, 1e-6)
    }

    @Test
    fun strategyDaysRunOldestToNewestOnOneScale() {
        val bars = PracticeGlance.days(follow("a", "0", days = listOf("0.40", "-0.20", "0.80")))
        assertTrue(bars.diverging)
        assertEquals(listOf(1f, -0.25f, 0.5f), bars.shares)
        assertEquals(PracticeGlance.MAX_DAYS, PracticeGlance.days(follow("a", "0", days = List(30) { "0.10" })).shares.size)
    }

    @Test
    fun theRingIsReadAsASentence() {
        val h = listOf(castrol)
        val text = PracticeGlance.ringDescription(PracticeGlance.slices(book(account(h, followed = "25000.00"), h)))
        assertTrue(text, text.startsWith("Where your money is: "))
        assertTrue(text, text.contains("in shares ₹19,850"))
    }
}
