package com.marksy.os.market

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant

class PracticeModelsTest {
    @Test
    fun theAccountKeepsEveryServerAmountExactly() {
        val a = PracticeAccountDto.parse(JSONObject(
            """{"startingCash": "100000.00", "cash": "98972.69", "reservedCash": "0.00", "availableCash": "98972.69",
               "holdingsValue": "1040.00", "totalValue": "100012.69", "totalCostPaid": "2.31", "realisedPnl": "0.00",
               "unrealisedPnl": "12.69", "pendingOrders": 0, "costRatePerSide": "0.00225",
               "createdAt": "2026-12-03T12:30:00Z", "resetAt": null}"""
        ))
        assertEquals(BigDecimal("100000.00"), a.startingCash)
        assertEquals(BigDecimal("98972.69"), a.cash)
        assertEquals(BigDecimal("98972.69"), a.availableCash)
        assertEquals(BigDecimal("100012.69"), a.totalValue)
        assertEquals(BigDecimal("0.00225"), a.costRatePerSide)
        assertEquals(0, a.pendingOrders)
    }

    @Test
    fun theAccountCarriesTheRealCostRatesAndAnOldServerNone() {
        val json = JSONObject(
            """{"startingCash": "100000.00", "cash": "100000.00", "reservedCash": "0.00", "availableCash": "100000.00",
               "holdingsValue": "0.00", "totalValue": "100000.00", "totalCostPaid": "0.00", "realisedPnl": "0.00",
               "unrealisedPnl": "0.00", "pendingOrders": 0, "costRatePerSide": "0.00225", "resetAt": null,
               "chargeRates": {"buy": {"brokerInr": "0.0", "sttInr": "0.001", "stampInr": "0.00015", "gstInr": "5.706E-6"},
                               "sell": {"sttInr": "0.001", "stampInr": "0.0"}, "dpInr": "15.93"}}"""
        )
        val rates = PracticeAccountDto.parse(json).chargeRates!!
        assertEquals(BigDecimal("0.00015"), rates.buy["stampInr"])
        assertEquals(BigDecimal("5.706E-6"), rates.buy["gstInr"])
        assertEquals(BigDecimal("0.001"), rates.sell["sttInr"])
        assertEquals(BigDecimal("15.93"), rates.dpInr)
        json.remove("chargeRates")
        assertNull(PracticeAccountDto.parse(json).chargeRates)
    }

    @Test
    fun aFillsChargePartsStayExactAndAreNullWhenNotSent() {
        val base = """"orderId": "19", "symbol": "INFY", "side": "SELL", "quantity": 10, "status": "FILLED", "fillRule": "",
               "tradedValue": "1100.00", "cost": "17.40""""
        val o = PracticeOrderDto.parse(JSONObject(
            """{$base, "chargeParts": {"brokerInr": "0.00", "sttInr": "1.10", "exchangeSebiInr": "0.03", "gstInr": "0.01",
               "stampInr": "0.00", "slippageInr": "0.33", "dpInr": "15.93", "fundInr": "0.00"}}"""
        ))
        assertEquals(BigDecimal("15.93"), o.chargeParts!!.parts["dpInr"])
        assertEquals(BigDecimal("17.40"), o.chargeParts!!.total)
        assertNull(PracticeOrderDto.parse(JSONObject("{$base, \"chargeParts\": null}")).chargeParts)
        assertNull(PracticeOrderDto.parse(JSONObject("{$base}")).chargeParts)
    }

    @Test
    fun aMissingAmountIsAnErrorNeverAZero() {
        assertThrows(JSONException::class.java) { PracticeAccountDto.parse(JSONObject("""{"startingCash": "100000.00"}""")) }
    }

    @Test
    fun aHoldingWithoutAStoredCloseHasNoLastPrice() {
        val h = PracticeHoldingDto.parseList(org.json.JSONArray(
            """[{"symbol": "INFY", "quantity": 10, "invested": "1027.31", "averageCost": "102.73", "lastPrice": "104.000000",
                 "lastPriceSessionDate": "2026-12-04", "marketValue": "1040.00", "unrealisedPnl": "12.69"},
                {"symbol": "TCS", "quantity": 1, "invested": "3120.00", "averageCost": "3120.00", "lastPrice": null,
                 "lastPriceSessionDate": null, "marketValue": "3120.00", "unrealisedPnl": "0.00"}]"""
        ))
        assertEquals(2, h.size)
        assertEquals(BigDecimal("104.000000"), h[0].lastPrice)
        assertEquals("2026-12-04", h[0].lastPriceSessionDate)
        assertNull(h[1].lastPrice)
        assertEquals(BigDecimal("3120.00"), h[1].marketValue)
    }

    @Test
    fun aPendingOrderKeepsTheServersFillRuleWordForWord() {
        val rule = "Not filled at once: NSE's regular session (09:15-15:30 IST on a trading day) was not open. Placed before ...  "
        val o = PracticeOrderDto.parse(JSONObject()
            .put("orderId", "17").put("symbol", "INFY").put("side", "BUY").put("quantity", 10).put("orderType", "MARKET")
            .put("status", "PENDING").put("placedAt", "2026-12-03T12:30:00Z").put("fillDueAt", "2026-12-04T03:37:00Z")
            .put("fillRule", rule).put("quoteCheck", "MARKET_CLOSED").put("quotedAt", JSONObject.NULL).put("referencePrice", "100.000000")
            .put("filledAt", JSONObject.NULL).put("fillPrice", JSONObject.NULL).put("cost", JSONObject.NULL))
        assertEquals(rule, o.fillRule)
        assertTrue(o.pending)
        assertNull(o.fillPrice)
        assertNull(o.cost)
        assertEquals(BigDecimal("100.000000"), o.referencePrice)
    }

    @Test
    fun anInstantFillCarriesItsPriceAndCost() {
        val o = PracticeOrderDto.parse(JSONObject(
            """{"orderId": "18", "symbol": "INFY", "side": "SELL", "quantity": 10, "orderType": "MARKET", "status": "FILLED",
               "placedAt": "2026-12-03T05:30:00Z", "fillDueAt": "2026-12-03T05:30:00Z", "fillRule": "Filled at once at the price from your own Upstox feed.",
               "quoteCheck": "ACCEPTED", "quotedAt": "2026-12-03T05:29:55Z", "referencePrice": "100.000000",
               "filledAt": "2026-12-03T05:30:00Z", "fillPrice": "101.350000", "fillBasis": "USER_QUOTE", "priceSessionDate": "2026-12-03",
               "priceSource": "user-upstox-feed", "tradedValue": "1013.50", "cost": "2.28", "realisedPnl": "-16.09",
               "rejectReason": null, "rejectedAt": null, "cancelledAt": null}"""
        ))
        assertFalse(o.pending)
        assertEquals("FILLED", o.status)
        assertEquals(BigDecimal("101.350000"), o.fillPrice)
        assertEquals(BigDecimal("2.28"), o.cost)
        assertEquals(BigDecimal("-16.09"), o.realisedPnl)
    }

    @Test
    fun theOrderPageCarriesTheNextCursor() {
        val page = PracticeOrderPageDto.parse(JSONObject(
            """{"data": [{"orderId": "1", "symbol": "INFY", "side": "BUY", "quantity": 1, "orderType": "MARKET", "status": "CANCELLED",
                          "placedAt": "2026-12-03T05:30:00Z", "fillDueAt": "2026-12-03T10:00:00Z", "fillRule": "r", "cancelledAt": "2026-12-03T05:31:00Z"}],
               "meta": {"pageSize": 20, "nextCursor": "abc", "requestId": "x", "timestamp": "2026-12-03T05:31:00Z"}}"""
        ))
        assertEquals(1, page.items.size)
        assertEquals("abc", page.nextCursor)
        assertNull(PracticeOrderPageDto.parse(JSONObject("""{"data": [], "meta": {"pageSize": 20, "nextCursor": null}}""")).nextCursor)
    }

    @Test
    fun anOrderSendsTheQuoteOnlyAsAPairWithAZonedTime() {
        val quoted = PracticeOrderRequest("INFY", "BUY", 10, PracticeQuote(BigDecimal("101.35"), Instant.parse("2026-12-03T05:29:55Z"))).toJson()
        assertEquals("INFY", quoted.getString("symbol"))
        assertEquals("BUY", quoted.getString("side"))
        assertEquals(10, quoted.getInt("quantity"))
        assertEquals("MARKET", quoted.getString("orderType"))
        assertEquals("101.35", quoted.getString("quotedPrice"))
        assertEquals("2026-12-03T05:29:55Z", quoted.getString("quotedAt"))

        val plain = PracticeOrderRequest("INFY", "SELL", 1, null).toJson()
        assertFalse(plain.has("quotedPrice"))
        assertFalse(plain.has("quotedAt"))
    }

    @Test
    fun practiceFailuresReadAsPlainWords() {
        assertEquals(MarketDataState.Error("Practice is not available yet"),
            PracticeCopy.of(MarketApiException("Marksy Market API returned HTTP 503: Practice mode is not configured on this server.", 503, "MRA_NOT_CONFIGURED", "Practice mode is not configured on this server.")))
        assertEquals(MarketDataState.Unavailable, PracticeCopy.of(MarketApiException("Not signed in to Marksy", 401)))
        assertEquals(MarketDataState.Error("Not enough practice cash for this buy."),
            PracticeCopy.of(MarketApiException("HTTP 409", 409, "MRA_PRACTICE_INSUFFICIENT_CASH", "Not enough practice cash for this buy.")))
        assertEquals(MarketDataState.Error("Stock 'XYZ' was not found."), PracticeCopy.of(MarketApiException("HTTP 404", 404, "MRA_NOT_FOUND", "Stock 'XYZ' was not found.")))
        assertEquals(MarketDataState.Error("This ticket already placed a different order. Close it and check your practice orders."),
            PracticeCopy.of(MarketApiException("HTTP 409", 409, "MRA_PRACTICE_IDEMPOTENCY_CONFLICT", "This Idempotency-Key was already used for a different order.")))
        assertEquals(MarketDataState.Error(PracticeCopy.UNREACHABLE), PracticeCopy.of(MarketApiException("HTTP 500", 500, "MRA_INTERNAL", "An unexpected error occurred.")))
        assertEquals(MarketDataState.Error(PracticeCopy.UNREACHABLE), PracticeCopy.of(java.io.IOException("timeout")))
        assertEquals(MarketDataState.Error(PracticeCopy.UNREACHABLE), PracticeCopy.of(JSONException("bad")))
    }

    @Test
    fun anErrorEnvelopeGivesItsCodeAndMessage() {
        val body = """{"error": {"code": "MRA_NOT_CONFIGURED", "message": "Practice mode is not configured on this server.", "details": null, "retryable": true}, "meta": {}}"""
        assertEquals("MRA_NOT_CONFIGURED" to "Practice mode is not configured on this server.", MarketApiError.parse(body))
        assertEquals(null to null, MarketApiError.parse("<html>Bad gateway</html>"))
    }
}
