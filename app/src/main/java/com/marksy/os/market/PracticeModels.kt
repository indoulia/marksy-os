package com.marksy.os.market

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant

// Practice mode (marksy-api docs/practice-mode.md): money arrives as decimal strings and stays exact.
internal fun JSONObject.decimalOrNull(name: String): BigDecimal? = textOrNull(name)?.let { runCatching { BigDecimal(it) }.getOrNull() }
private fun JSONObject.decimal(name: String): BigDecimal = decimalOrNull(name) ?: throw JSONException("Practice answer has no $name")

data class PracticeAccountDto(
    val startingCash: BigDecimal, val cash: BigDecimal, val reservedCash: BigDecimal, val availableCash: BigDecimal,
    val holdingsValue: BigDecimal, val totalValue: BigDecimal, val totalCostPaid: BigDecimal, val realisedPnl: BigDecimal,
    val unrealisedPnl: BigDecimal, val pendingOrders: Int, val costRatePerSide: BigDecimal, val resetAt: String?,
    /** Set aside for followed strategies; zero from a server without follows. */
    val followedCash: BigDecimal = BigDecimal.ZERO
) {
    companion object {
        fun parse(json: JSONObject) = PracticeAccountDto(
            json.decimal("startingCash"), json.decimal("cash"), json.decimal("reservedCash"), json.decimal("availableCash"),
            json.decimal("holdingsValue"), json.decimal("totalValue"), json.decimal("totalCostPaid"), json.decimal("realisedPnl"),
            json.decimal("unrealisedPnl"), json.intOrNull("pendingOrders") ?: 0, json.decimal("costRatePerSide"), json.textOrNull("resetAt"),
            json.decimalOrNull("followedCash") ?: BigDecimal.ZERO
        )
    }
}

/** One stock held; [lastPrice] is the latest stored close, null when there is none (valued at [invested]). */
data class PracticeHoldingDto(
    val symbol: String, val quantity: Int, val invested: BigDecimal, val averageCost: BigDecimal,
    val lastPrice: BigDecimal?, val lastPriceSessionDate: String?, val marketValue: BigDecimal, val unrealisedPnl: BigDecimal
) {
    companion object {
        fun parse(json: JSONObject) = PracticeHoldingDto(
            json.textOrNull("symbol") ?: throw JSONException("Practice holding has no symbol"), json.intOrNull("quantity") ?: 0,
            json.decimal("invested"), json.decimal("averageCost"), json.decimalOrNull("lastPrice"), json.textOrNull("lastPriceSessionDate"),
            json.decimal("marketValue"), json.decimal("unrealisedPnl")
        )

        fun parseList(array: JSONArray): List<PracticeHoldingDto> = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map(::parse)
    }
}

data class PracticeOrderDto(
    val orderId: String, val symbol: String, val side: String, val quantity: Int, val status: String,
    val placedAt: String?, val fillDueAt: String?, val fillRule: String, val quoteCheck: String?, val referencePrice: BigDecimal?,
    val filledAt: String?, val fillPrice: BigDecimal?, val fillBasis: String?, val tradedValue: BigDecimal?, val cost: BigDecimal?,
    val realisedPnl: BigDecimal?, val rejectReason: String?, val cancelledAt: String?
) {
    val pending: Boolean get() = status == PENDING
    val filled: Boolean get() = status == FILLED

    companion object {
        const val PENDING = "PENDING"
        const val FILLED = "FILLED"
        const val CANCELLED = "CANCELLED"
        const val REJECTED = "REJECTED"

        fun parse(json: JSONObject) = PracticeOrderDto(
            json.textOrNull("orderId") ?: throw JSONException("Practice order has no orderId"), json.textOrNull("symbol") ?: "",
            json.textOrNull("side") ?: "", json.intOrNull("quantity") ?: 0, json.textOrNull("status") ?: "",
            json.textOrNull("placedAt"), json.textOrNull("fillDueAt"),
            // Kept as sent (textOrNull trims and caps); screens show PracticeOrderCopy's one line instead.
            if (json.isNull("fillRule")) "" else json.optString("fillRule"),
            json.textOrNull("quoteCheck"), json.decimalOrNull("referencePrice"), json.textOrNull("filledAt"), json.decimalOrNull("fillPrice"),
            json.textOrNull("fillBasis"), json.decimalOrNull("tradedValue"), json.decimalOrNull("cost"), json.decimalOrNull("realisedPnl"),
            json.textOrNull("rejectReason"), json.textOrNull("cancelledAt")
        )
    }
}

data class PracticeOrderPageDto(val items: List<PracticeOrderDto>, val nextCursor: String?) {
    companion object {
        fun parse(envelope: JSONObject) = PracticeOrderPageDto(
            envelope.optJSONArray("data")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(PracticeOrderDto::parse) }.orEmpty(),
            envelope.optJSONObject("meta")?.textOrNull("nextCursor")
        )
    }
}

/** A last traded price and its tick time from the user's own Upstox feed. */
data class PracticeQuote(val price: BigDecimal, val at: Instant)

data class PracticeOrderRequest(val symbol: String, val side: String, val quantity: Int, val quote: PracticeQuote?) {
    // quotedPrice and quotedAt go together or not at all (the server answers 422 to one alone).
    fun toJson(): JSONObject = JSONObject().put("symbol", symbol).put("side", side).put("quantity", quantity).put("orderType", "MARKET").apply {
        quote?.let { put("quotedPrice", it.price.toPlainString()); put("quotedAt", it.at.toString()) }
    }
}

/** A practice call's failure in plain words; never the raw HTTP text. */
object PracticeCopy {
    const val NOT_AVAILABLE = "Practice is not available yet"
    const val UNREACHABLE = "Marksy couldn't be reached. Try again in a moment."
    private const val SAME_KEY = "This ticket already placed a different order. Close it and check your practice orders."

    fun of(error: Exception): MarketDataState<Nothing> {
        val api = error as? MarketApiException
        return when {
            error !is IOException -> MarketDataState.Error(UNREACHABLE)
            api == null -> MarketDataState.Error(UNREACHABLE)
            api.status == 401 -> MarketDataState.Unavailable
            api.code == "MRA_NOT_CONFIGURED" -> MarketDataState.Error(NOT_AVAILABLE)
            api.code == "MRA_PRACTICE_IDEMPOTENCY_CONFLICT" -> MarketDataState.Error(SAME_KEY)
            // The practice refusals are written for people (docs/practice-mode.md); anything else is ours to word.
            api.status != null && api.status in 400..499 && api.serverMessage != null -> MarketDataState.Error(api.serverMessage)
            else -> MarketDataState.Error(UNREACHABLE)
        }
    }
}
