package com.marksy.os.practice

import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeChargeRates
import com.marksy.os.market.PracticeCostParts
import com.marksy.os.market.PracticeHoldingDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.market.PracticeQuote
import com.marksy.os.ui.TradeSide
import com.marksy.os.upstox.FeedFreshness
import com.marksy.os.upstox.UpstoxLtp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

class PracticeRulesTest {
    // Thursday 3 Dec 2026, 11:00 IST.
    private val now = Instant.parse("2026-12-03T05:30:00Z")
    private val thursday = LocalDate.of(2026, 12, 3)
    private fun quote(price: Double = 101.35, tradedAt: String? = "2026-12-03T05:29:55Z") =
        UpstoxLtp("NSE_EQ|INE009A01021", price, 100.0, tradedAt?.let { Instant.parse(it).toEpochMilli() })
    private fun eligible(q: UpstoxLtp?, feed: FeedFreshness = FeedFreshness.LIVE, at: Instant = now, holidays: Set<LocalDate> = emptySet()) =
        PracticeQuotes.eligible(q, feed, at, holidays)

    @Test
    fun aFreshStreamingTickIsSentWithItsOwnTradeTime() {
        assertEquals(PracticeQuote(BigDecimal("101.35"), Instant.parse("2026-12-03T05:29:55Z")), eligible(quote()))
        assertEquals(BigDecimal("2500.00"), eligible(quote(price = 2500.0))?.price)
        // A phone clock a little behind the exchange still counts.
        assertEquals(Instant.parse("2026-12-03T05:30:02Z"), eligible(quote(tradedAt = "2026-12-03T05:30:02Z"))?.at)
    }

    @Test
    fun noQuoteUnlessTheFeedIsStreamingNow() {
        listOf(FeedFreshness.STALE, FeedFreshness.CLOSED, FeedFreshness.OFF, FeedFreshness.CONNECTING, FeedFreshness.RECONNECTING, FeedFreshness.TOKEN_REJECTED)
            .forEach { assertNull(it.name, eligible(quote(), feed = it)) }
        assertNull(eligible(null))
    }

    @Test
    fun noQuoteWithoutATrueRecentTradeTime() {
        assertNull(eligible(quote(tradedAt = null)))
        assertNull(eligible(quote(tradedAt = "2026-12-03T05:29:05Z")))
        assertNull(eligible(quote(tradedAt = "2026-12-02T09:59:00Z")))
        assertNull(eligible(quote(tradedAt = "2026-12-03T05:30:10Z")))
    }

    @Test
    fun theSessionOpensAt0915AndClosesAt1530() {
        assertEquals(Instant.parse("2026-12-03T03:45:00Z"), eligible(quote(tradedAt = "2026-12-03T03:45:00Z"), at = Instant.parse("2026-12-03T03:45:00Z"))?.at)
        assertEquals(Instant.parse("2026-12-03T09:59:59Z"), eligible(quote(tradedAt = "2026-12-03T09:59:59Z"), at = Instant.parse("2026-12-03T09:59:59Z"))?.at)
        assertNull(eligible(quote(tradedAt = "2026-12-03T10:00:00Z"), at = Instant.parse("2026-12-03T10:00:01Z")))
    }

    @Test
    fun noQuoteOutsideTheRegularSession() {
        assertNull(eligible(quote(tradedAt = "2026-12-03T03:43:58Z"), at = Instant.parse("2026-12-03T03:44:00Z")))
        assertNull(eligible(quote(tradedAt = "2026-12-03T09:59:58Z"), at = Instant.parse("2026-12-03T10:00:00Z")))
        assertNull(eligible(quote(), holidays = setOf(thursday)))
    }

    @Test
    fun noQuoteForAPriceThatIsNotAWholeNumberOfPaise() {
        assertNull(eligible(quote(price = 101.355)))
        assertNull(eligible(quote(price = 0.0)))
        assertNull(eligible(quote(price = Double.NaN)))
    }

    @Test
    fun theTicketSaysWhenAnOrderWithoutAQuoteFills() {
        fun line(at: String, holidays: Set<LocalDate> = emptySet()) = PracticeTicketCopy.fillLine(null, Instant.parse(at), holidays)
        assertEquals("Fills at today's official close", line("2026-12-03T04:30:00Z"))
        assertEquals("Fills at today's official close", line("2026-12-03T03:37:00Z"))
        assertEquals("Fills at today's official close", line("2026-12-03T09:59:59Z"))
        assertEquals("Fills at the next market open", line("2026-12-03T03:36:59Z"))
        assertEquals("Fills at the next market open", line("2026-12-03T10:00:00Z"))
        assertEquals("Fills at the next market open", line("2026-12-05T05:00:00Z"))
        assertEquals("Fills at the next market open", line("2026-12-03T04:30:00Z", setOf(thursday)))
    }

    @Test
    fun withALiveQuoteTheTicketSaysItFillsNow() {
        val q = PracticeQuote(BigDecimal("101.35"), now)
        // Not a promise: the server can still hold it for its own checks (e.g. more than 20% from the last close).
        assertEquals("Should fill now at your live Upstox price", PracticeTicketCopy.fillLine(q, now, emptySet()))
        assertNull(PracticeTicketCopy.instantHint(q, FeedFreshness.LIVE, now, emptySet()))
    }

    @Test
    fun withoutAQuoteTheTicketSaysHowToFillAtOnce() {
        fun hint(feed: FeedFreshness, at: Instant = now) = PracticeTicketCopy.instantHint(null, feed, at, emptySet())
        assertTrue(hint(FeedFreshness.OFF)!!.contains("Settings › Upstox"))
        assertTrue(hint(FeedFreshness.OFF, Instant.parse("2026-12-05T05:00:00Z"))!!.contains("Settings › Upstox"))
        assertTrue(hint(FeedFreshness.TOKEN_REJECTED)!!.contains("Settings › Upstox"))
        assertEquals("No live Upstox price for this stock right now, so it can't fill at once.", hint(FeedFreshness.LIVE))
        assertEquals("No live Upstox price for this stock right now, so it can't fill at once.", hint(FeedFreshness.STALE))
        assertNull(hint(FeedFreshness.CLOSED, Instant.parse("2026-12-03T11:00:00Z")))
    }

    @Test
    fun theEstimateAddsTheCostOnABuyAndTakesItOffASell() {
        val buy = PracticeCost.estimate(BigDecimal("101.35"), 10, TradeSide.BUY)
        assertEquals(BigDecimal("1013.50"), buy.tradedValue)
        assertEquals(BigDecimal("2.28"), buy.cost)
        assertEquals(BigDecimal("1015.78"), buy.total)
        assertEquals(BigDecimal("1011.22"), PracticeCost.estimate(BigDecimal("101.35"), 10, TradeSide.SELL).total)
        // The server rounds half up to the paisa: 0.045 is 0.05.
        assertEquals(BigDecimal("0.05"), PracticeCost.estimate(BigDecimal("20.00"), 1, TradeSide.BUY).cost)
        assertEquals(BigDecimal("0.50"), PracticeCost.estimate(BigDecimal("100"), 1, TradeSide.BUY, BigDecimal("0.005")).cost)
    }

    // marksy-api's delivery rates at the zero-brokerage broker, tier-2 price slip (test_practice_routes.py's fills).
    private val rates = PracticeChargeRates(
        buy = mapOf("brokerInr" to "0.0", "sttInr" to "0.001", "exchangeSebiInr" to "0.0000317", "gstInr" to "0.000005706", "stampInr" to "0.00015", "slippageInr" to "0.0003")
            .mapValues { BigDecimal(it.value) },
        sell = mapOf("brokerInr" to "0.0", "sttInr" to "0.001", "exchangeSebiInr" to "0.0000317", "gstInr" to "0.000005706", "stampInr" to "0.0", "slippageInr" to "0.0003")
            .mapValues { BigDecimal(it.value) },
        dpInr = BigDecimal("15.93")
    )

    @Test
    fun withTheServersRatesTheEstimateIsTheFillToThePaisa() {
        val buy = PracticeCost.estimate(BigDecimal("102.50"), 10, TradeSide.BUY, rates = rates)
        assertEquals(BigDecimal("1025.00"), buy.tradedValue)
        // Each part rounded half up on its own: STT 1.025 is 1.03, stamp 0.15375 is 0.15, slip 0.3075 is 0.31.
        assertEquals(BigDecimal("1.53"), buy.cost)
        assertEquals(BigDecimal("1026.53"), buy.total)
        assertEquals(BigDecimal("1.03"), buy.parts!!.parts["sttInr"])
        assertEquals(BigDecimal("0.00"), buy.parts!!.parts["dpInr"])
        val sell = PracticeCost.estimate(BigDecimal("110.00"), 10, TradeSide.SELL, rates = rates)
        assertEquals(BigDecimal("17.40"), sell.cost)
        assertEquals(BigDecimal("15.93"), sell.parts!!.parts["dpInr"])
        assertEquals(BigDecimal("0.00"), sell.parts!!.parts["stampInr"])
        assertEquals(BigDecimal("1082.60"), sell.total)
    }

    @Test
    fun anOldServerWithoutRatesKeepsTheFlatRate() {
        val e = PracticeCost.estimate(BigDecimal("101.35"), 10, TradeSide.BUY, BigDecimal("0.00225"), rates = null)
        assertEquals(BigDecimal("2.28"), e.cost)
        assertNull(e.parts)
    }

    @Test
    fun chargePillsAreBiggestFirstWithoutZerosInPaiseForAnOrder() {
        val parts = PracticeCostParts(
            mapOf("brokerInr" to "0.00", "sttInr" to "10.00", "exchangeSebiInr" to "0.32", "gstInr" to "0.06", "stampInr" to "1.50",
                "slippageInr" to "3.00", "dpInr" to "15.93", "fundInr" to "0.00").mapValues { BigDecimal(it.value) }
        )
        assertEquals(
            listOf("DP ₹15.93", "STT ₹10", "Price slip ₹3", "Stamp ₹1.50", "Exchange & SEBI ₹0.32", "GST ₹0.06"),
            PracticeChargeCopy.pills(parts, paise = true)
        )
        // A period's total in whole rupees: a part under 50 paise rounds to ₹0 and is left out.
        assertEquals(listOf("DP ₹16", "STT ₹10", "Price slip ₹3", "Stamp ₹2"), PracticeChargeCopy.pills(parts, paise = false))
        assertEquals(emptyList<String>(), PracticeChargeCopy.pills(null, paise = true))
        assertEquals("Charges ₹30.81", PracticeChargeCopy.total(parts.total))
        assertEquals("Charges ₹2", PracticeChargeCopy.total(BigDecimal("2.00")))
    }

    @Test
    fun wholeRupeePillsAddUpToTheTotalWithTheRoundingOnTheLargestPart() {
        val parts = PracticeCostParts(mapOf("dpInr" to "15.40", "sttInr" to "10.40", "slippageInr" to "3.40").mapValues { BigDecimal(it.value) })
        assertEquals(listOf("DP ₹16", "STT ₹10", "Price slip ₹3"), PracticeChargeCopy.pills(parts, paise = false, total = BigDecimal("29.20")))
        assertEquals(listOf("DP ₹15", "STT ₹10", "Price slip ₹3"), PracticeChargeCopy.pills(parts, paise = false))
        assertEquals(
            listOf(BigDecimal("932"), BigDecimal("727"), BigDecimal("46")),
            PracticeChargeCopy.wholeParts(listOf(BigDecimal("930.4"), BigDecimal("727.3"), BigDecimal("46.4")), BigDecimal("1705.0"))
        )
    }

    private val account = PracticeAccountDto(
        startingCash = BigDecimal("100000.00"), cash = BigDecimal("98972.69"), reservedCash = BigDecimal("0.00"), availableCash = BigDecimal("98972.69"),
        holdingsValue = BigDecimal("1040.00"), totalValue = BigDecimal("100012.69"), totalCostPaid = BigDecimal("2.31"), realisedPnl = BigDecimal("0.00"),
        unrealisedPnl = BigDecimal("12.69"), pendingOrders = 0, costRatePerSide = BigDecimal("0.00225"), resetAt = null
    )
    private val infy = PracticeHoldingDto("INFY", 10, BigDecimal("1027.31"), BigDecimal("102.73"), BigDecimal("104.000000"), "2026-12-04", BigDecimal("1040.00"), BigDecimal("12.69"))

    @Test
    fun withoutLivePricesTheBookIsTheServersStoredCloseValue() {
        val book = PracticeBook.of(account, listOf(infy), emptyMap())
        assertEquals(BigDecimal("100012.69"), book.total)
        assertEquals(BigDecimal("12.69"), book.pnl)
        assertEquals(BigDecimal("1040.00"), book.holdings.single().value)
        assertFalse(book.holdings.single().live)
        assertFalse(book.live)
    }

    // Phone 2026-12-04: "Cash left ₹1,00,000.00" sat above "₹25,000.00 set aside" while the ticket said ₹75,000 available.
    @Test
    fun theCashLineMatchesTheTicketsAvailableMoneyAndNamesWhatIsSetAside() {
        val following = account.copy(
            cash = BigDecimal("100000.00"), reservedCash = BigDecimal("0.00"), followedCash = BigDecimal("25000.00"), availableCash = BigDecimal("75000.00"),
            holdingsValue = BigDecimal("0.00"), totalValue = BigDecimal("100000.00")
        )
        assertEquals("Free to use ₹75,000.00 · Set aside ₹25,000.00 · Holdings ₹0.00", PracticeBookCopy.cashLine(PracticeBook.of(following, emptyList(), emptyMap())))
        val pending = following.copy(reservedCash = BigDecimal("1015.78"), availableCash = BigDecimal("73984.22"))
        assertEquals("Free to use ₹73,984.22 · Set aside ₹26,015.78 · Holdings ₹0.00", PracticeBookCopy.cashLine(PracticeBook.of(pending, emptyList(), emptyMap())))
        assertEquals("Free to use ₹98,972.69 · Holdings ₹1,040.00", PracticeBookCopy.cashLine(PracticeBook.of(account, listOf(infy), emptyMap())))
    }

    private fun order(status: String, fillDueAt: String? = null, basis: String? = null, reject: String? = null) = PracticeOrderDto(
        "1", "INFY", "BUY", 10, status, "2026-12-04T12:40:00Z", fillDueAt,
        "Not filled at once: NSE's regular session (09:15-15:30 IST on a trading day) was not open. Placed before the pre-open auction ended…",
        "MARKET_CLOSED", null, null, null, basis, null, null, null, reject, null
    )

    // Phone 2026-12-04: the order sheet said "Fills Mon, 09:07", the server's pre-open cutoff, not when the order fills.
    @Test
    fun aPendingOrderSaysWhenItFillsInWords() {
        val friEvening = Instant.parse("2026-12-04T12:40:00Z")
        assertEquals("Mon at market open", PracticeOrderCopy.fillWhen(order(PracticeOrderDto.PENDING, "2026-12-07T03:37:00Z"), friEvening))
        assertEquals("today at market open", PracticeOrderCopy.fillWhen(order(PracticeOrderDto.PENDING, "2026-12-07T03:37:00Z"), Instant.parse("2026-12-07T02:00:00Z")))
        assertEquals("today at the close", PracticeOrderCopy.fillWhen(order(PracticeOrderDto.PENDING, "2026-12-04T10:00:00Z"), Instant.parse("2026-12-04T05:00:00Z")))
        assertNull(PracticeOrderCopy.fillWhen(order(PracticeOrderDto.PENDING, "2026-12-04T10:00:00Z"), Instant.parse("2026-12-04T12:00:00Z")))
        assertNull(PracticeOrderCopy.fillWhen(order(PracticeOrderDto.PENDING), friEvening))
        assertNull(PracticeOrderCopy.fillWhen(order(PracticeOrderDto.FILLED, "2026-12-07T03:37:00Z"), friEvening))
    }

    // Phone 2026-12-04: a Friday 18:10 order showed the server's whole fill rule; one plain line per case instead.
    @Test
    fun eachOrderStateGetsOnePlainLine() {
        val friEvening = Instant.parse("2026-12-04T12:40:00Z")
        assertEquals("Market is closed. This fills at the next market open.", PracticeOrderCopy.line(order(PracticeOrderDto.PENDING, "2026-12-07T03:37:00Z"), friEvening))
        assertEquals("This fills at today's closing price.", PracticeOrderCopy.line(order(PracticeOrderDto.PENDING, "2026-12-03T10:00:00Z"), now))
        assertEquals("Waiting for the official price, usually by the next morning.", PracticeOrderCopy.line(order(PracticeOrderDto.PENDING, "2026-12-03T10:00:00Z"), Instant.parse("2026-12-03T12:00:00Z")))
        assertEquals("Waiting for the official price, usually by the next morning.", PracticeOrderCopy.line(order(PracticeOrderDto.PENDING), now))
        assertEquals("Filled at once at your live Upstox price.", PracticeOrderCopy.line(order(PracticeOrderDto.FILLED, basis = "USER_QUOTE"), now))
        assertEquals("Filled at the official opening price.", PracticeOrderCopy.line(order(PracticeOrderDto.FILLED, basis = "OPEN"), now))
        assertEquals("Filled at the official closing price.", PracticeOrderCopy.line(order(PracticeOrderDto.FILLED, basis = "CLOSE"), now))
        assertEquals("Not filled: not enough practice money at the fill price.", PracticeOrderCopy.line(order(PracticeOrderDto.REJECTED, reject = "INSUFFICIENT_CASH_AT_FILL"), now))
        assertEquals("Not filled: refused.", PracticeOrderCopy.line(order(PracticeOrderDto.REJECTED), now))
    }

    @Test
    fun aStreamingPriceRevaluesItsHoldingAndTheTotal() {
        val book = PracticeBook.of(account, listOf(infy), mapOf("INFY" to BigDecimal("105.00")))
        val h = book.holdings.single()
        assertTrue(h.live)
        assertEquals(BigDecimal("1050.00"), h.value)
        assertEquals(BigDecimal("22.69"), h.gain)
        assertEquals(BigDecimal("100022.69"), book.total)
        assertEquals(BigDecimal("22.69"), book.pnl)
        assertTrue(book.live)
    }
}
