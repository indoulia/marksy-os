package com.marksy.os.practice

import com.marksy.os.MarksyFormat
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeChargeRates
import com.marksy.os.market.PracticeCostParts
import com.marksy.os.market.PracticeHoldingDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.market.PracticeQuote
import com.marksy.os.ui.CallPrice
import com.marksy.os.ui.TradeSide
import com.marksy.os.upstox.FeedFreshness
import com.marksy.os.upstox.UpstoxLtp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** NSE hours as the practice server reads them (marksy-api docs/practice-mode.md, "Fill rule" and "Instant fills"). */
object PracticeSession {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private val PREOPEN_CUTOFF = LocalTime.of(9, 7)
    private val OPEN = LocalTime.of(9, 15)
    private val CLOSE = LocalTime.of(15, 30)

    fun tradingDay(day: LocalDate, holidays: Set<LocalDate>): Boolean =
        day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY && day !in holidays

    /** The regular session, 09:15 to 15:30 on a trading day: the only time a live price can fill an order. */
    fun open(now: Instant, holidays: Set<LocalDate>): Boolean {
        val local = now.atZone(IST)
        val t = local.toLocalTime()
        return tradingDay(local.toLocalDate(), holidays) && !t.isBefore(OPEN) && t.isBefore(CLOSE)
    }

    /** From 09:07 to 15:30 on a trading day an order without a live price takes that day's close; otherwise the next open. */
    fun fillsAtTodaysClose(now: Instant, holidays: Set<LocalDate>): Boolean {
        val local = now.atZone(IST)
        val t = local.toLocalTime()
        return tradingDay(local.toLocalDate(), holidays) && !t.isBefore(PREOPEN_CUTOFF) && t.isBefore(CLOSE)
    }

    fun sessionStart(day: LocalDate): Instant = day.atTime(OPEN).atZone(IST).toInstant()

    /** A fill due at 15:30 takes that session's close; any other due moment is the next open. */
    fun atClose(due: Instant): Boolean = due.atZone(IST).toLocalTime() == CLOSE
}

object PracticeQuotes {
    // Under the server's 60 s limit, leaving time for the request to arrive.
    private const val MAX_AGE_MS = 50_000L
    private const val MAX_AHEAD_MS = 5_000L

    /** The quote an order may carry: a fresh tick the user's own Upstox feed is streaming now, with its real trade time; else none. */
    fun eligible(quote: UpstoxLtp?, feed: FeedFreshness, now: Instant, holidays: Set<LocalDate>): PracticeQuote? {
        val tradedMs = quote?.tradeTime ?: return null
        val today = now.atZone(PracticeSession.IST).toLocalDate()
        if (!CallPrice.streaming(quote, feed, today) || !PracticeSession.open(now, holidays)) return null
        val age = now.toEpochMilli() - tradedMs
        val traded = Instant.ofEpochMilli(tradedMs)
        if (age > MAX_AGE_MS || age < -MAX_AHEAD_MS || traded.isBefore(PracticeSession.sessionStart(today))) return null
        if (!quote.lastPrice.isFinite()) return null
        val price = BigDecimal.valueOf(quote.lastPrice)
        if (price.signum() <= 0 || price.stripTrailingZeros().scale() > 2) return null
        return PracticeQuote(price.setScale(2), traded)
    }
}

object PracticeTicketCopy {
    // "Should": the server can still hold the order for its own checks (docs/practice-mode.md "Instant fills").
    const val FILLS_NOW = "Should fill now at your live Upstox price"
    const val TODAYS_CLOSE = "Fills at today's official close"
    const val NEXT_OPEN = "Fills at the next market open"

    fun fillLine(quote: PracticeQuote?, now: Instant, holidays: Set<LocalDate>): String = when {
        quote != null -> FILLS_NOW
        PracticeSession.fillsAtTodaysClose(now, holidays) -> TODAYS_CLOSE
        else -> NEXT_OPEN
    }

    /** Why the order won't fill at once and where to fix that; null when nothing would (a live quote, or the market is shut). */
    fun instantHint(quote: PracticeQuote?, feed: FeedFreshness, now: Instant, holidays: Set<LocalDate>): String? = when {
        quote != null -> null
        feed == FeedFreshness.OFF -> "To fill at once at your live price while the market is open, add your Upstox token in Settings › Upstox."
        feed == FeedFreshness.TOKEN_REJECTED -> "Upstox refused your token. Renew it in Settings › Upstox to fill at once at your live price."
        !PracticeSession.open(now, holidays) -> null
        else -> "No live Upstox price for this stock right now, so it can't fill at once."
    }
}

/** One plain line per order state; the server's fillRule stays the full rule of record (docs/practice-mode.md). */
object PracticeOrderCopy {
    const val MARKET_CLOSED = "Market is closed. This fills at the next market open."
    const val TODAYS_CLOSE = "This fills at today's closing price."
    const val WAITING = "Waiting for the official price, usually by the next morning."

    fun line(o: PracticeOrderDto, now: Instant): String = when (o.status) {
        PracticeOrderDto.PENDING -> {
            val due = due(o)
            when {
                due == null || !due.isAfter(now) -> WAITING
                PracticeSession.atClose(due) -> TODAYS_CLOSE
                else -> MARKET_CLOSED
            }
        }
        PracticeOrderDto.FILLED -> when (o.fillBasis) {
            "USER_QUOTE" -> "Filled at once at your live Upstox price."
            "OPEN" -> "Filled at the official opening price."
            "CLOSE" -> "Filled at the official closing price."
            else -> "Filled."
        }
        PracticeOrderDto.REJECTED -> "Not filled: ${rejected(o.rejectReason)}."
        PracticeOrderDto.CANCELLED -> "Cancelled."
        else -> ""
    }

    /** "Mon at market open", "today at the close": the server's due time is a cutoff (09:07 pre-open), not the fill. Null unless still due. */
    fun fillWhen(o: PracticeOrderDto, now: Instant): String? {
        if (o.status != PracticeOrderDto.PENDING) return null
        val due = due(o)?.takeIf { it.isAfter(now) } ?: return null
        val day = due.atZone(PracticeSession.IST).toLocalDate()
        val words = if (day == now.atZone(PracticeSession.IST).toLocalDate()) "today" else MarksyFormat.weekday(day)
        return words + if (PracticeSession.atClose(due)) " at the close" else " at market open"
    }

    private fun due(o: PracticeOrderDto): Instant? = o.fillDueAt?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    fun rejected(reason: String?): String = when (reason) {
        "INSUFFICIENT_CASH_AT_FILL" -> "not enough practice money at the fill price"
        "INSUFFICIENT_HOLDINGS_AT_FILL" -> "not enough shares held at the fill"
        "NO_PRICE" -> "no price came for it in five sessions"
        else -> "refused"
    }
}

object PracticeBookCopy {
    /** Free to use is the ticket's available money; set aside is what pending orders and followed strategies hold. */
    fun cashLine(book: PracticeBook): String {
        val a = book.account
        val aside = a.cash - a.availableCash
        return listOfNotNull(
            "Free to use ${rupees(a.availableCash)}",
            aside.takeIf { it.signum() > 0 }?.let { "Set aside ${rupees(it)}" },
            "Holdings ${rupees(book.total - a.cash)}"
        ).joinToString(" · ")
    }

    private fun rupees(v: BigDecimal) = MarksyFormat.rupees(v.toDouble())
}

/** [parts] is null on the old flat rate, which has none. */
data class PracticeEstimate(val tradedValue: BigDecimal, val cost: BigDecimal, val total: BigDecimal, val parts: PracticeCostParts? = null)

object PracticeCost {
    /** The flat rate a side, for a server that sends no [PracticeChargeRates]. */
    val RATE_PER_SIDE = BigDecimal("0.00225")
    private val PAISE_ZERO = BigDecimal.ZERO.setScale(2)

    /**
     * The server's arithmetic: the value rounded half up to the paisa, then its [rates] part by part (or the flat
     * [ratePerSide] when there are none); a buy pays the cost, a sell gives it up.
     */
    fun estimate(price: BigDecimal, quantity: Int, side: TradeSide, ratePerSide: BigDecimal = RATE_PER_SIDE, rates: PracticeChargeRates? = null): PracticeEstimate {
        val value = (price * BigDecimal(quantity)).setScale(2, RoundingMode.HALF_UP)
        val parts = rates?.let { charge(it, side, value) }
        val cost = parts?.total ?: (value * ratePerSide).setScale(2, RoundingMode.HALF_UP)
        return PracticeEstimate(value, cost, if (side == TradeSide.BUY) value + cost else value - cost, parts)
    }

    /** marksy-api fill_charge_parts: each part rounded half up to the paisa on its own; the DP charge on a sale only. */
    fun charge(rates: PracticeChargeRates, side: TradeSide, value: BigDecimal): PracticeCostParts {
        val parts = LinkedHashMap<String, BigDecimal>()
        (if (side == TradeSide.BUY) rates.buy else rates.sell).forEach { (name, rate) -> parts[name] = (value * rate).setScale(2, RoundingMode.HALF_UP) }
        parts[DP] = if (side == TradeSide.SELL) rates.dpInr.setScale(2, RoundingMode.HALF_UP) else PAISE_ZERO
        return PracticeCostParts(parts)
    }

    const val DP = "dpInr"
}

/** A charge in pills, by its parts' plain names; the server's part names are kept as sent. */
object PracticeChargeCopy {
    private val LABELS = mapOf(
        "brokerInr" to "Broker", "sttInr" to "STT", "exchangeSebiInr" to "Exchange & SEBI", "gstInr" to "GST", "stampInr" to "Stamp",
        "slippageInr" to "Price slip", PracticeCost.DP to "DP", "fundInr" to "Fund fee"
    )

    /**
     * "DP ₹15.93", "STT ₹10": biggest first, ₹0 parts left out; [paise] for one order, whole rupees for a period's total,
     * which with [total] add up to it (phone test 2026-12-05: pills ₹2,374 under a ₹2,376 total).
     */
    fun pills(parts: PracticeCostParts?, paise: Boolean, total: BigDecimal? = null): List<String> {
        val named = parts?.parts.orEmpty().entries.mapNotNull { (name, v) -> LABELS[name]?.let { it to v } }.sortedByDescending { it.second }
        val shown = if (paise) named.map { it.second.setScale(2, RoundingMode.HALF_UP) } else wholeParts(named.map { it.second }, total)
        return named.zip(shown).filter { (_, v) -> v.signum() != 0 }.map { (part, v) -> "${part.first} ${rupees(v)}" }
    }

    /** Each part to whole rupees; a rounding gap to [total] (never more than rounding could make) goes on the largest part. */
    fun wholeParts(parts: List<BigDecimal>, total: BigDecimal?): List<BigDecimal> {
        val whole = parts.map { it.setScale(0, RoundingMode.HALF_UP) }
        val gap = total?.setScale(0, RoundingMode.HALF_UP)?.subtract(whole.fold(BigDecimal.ZERO, BigDecimal::add)) ?: return whole
        val largest = parts.indices.maxByOrNull { parts[it] } ?: return whole
        if (gap.signum() == 0 || gap.abs() > BigDecimal((parts.count { it.signum() != 0 } + 1) / 2)) return whole
        return whole.mapIndexed { i, v -> if (i == largest) v + gap else v }
    }

    fun total(cost: BigDecimal): String = "Charges ${rupees(cost.setScale(2, RoundingMode.HALF_UP))}"

    // ₹10 for a whole rupee, ₹1.50 otherwise.
    private fun rupees(v: BigDecimal): String = MarksyFormat.rupees(v.toDouble(), if (v.stripTrailingZeros().scale() <= 0) 0 else 2)
}

data class PracticeHoldingLine(val holding: PracticeHoldingDto, val price: BigDecimal?, val live: Boolean, val value: BigDecimal, val gain: BigDecimal)

/** The account valued on the phone: a holding the user's feed is streaming takes that price, the rest their stored close. */
data class PracticeBook(val account: PracticeAccountDto, val holdings: List<PracticeHoldingLine>, val total: BigDecimal, val pnl: BigDecimal) {
    val live: Boolean get() = holdings.any { it.live }
    val pnlFraction: BigDecimal get() = if (account.startingCash.signum() == 0) BigDecimal.ZERO else pnl.divide(account.startingCash, 6, RoundingMode.HALF_UP)

    companion object {
        fun of(account: PracticeAccountDto, holdings: List<PracticeHoldingDto>, livePrices: Map<String, BigDecimal>): PracticeBook {
            val lines = holdings.map { h ->
                val live = livePrices[h.symbol]
                val value = live?.let { (it * BigDecimal(h.quantity)).setScale(2, RoundingMode.HALF_UP) } ?: h.marketValue
                PracticeHoldingLine(h, live ?: h.lastPrice, live != null, value, if (live != null) value - h.invested else h.unrealisedPnl)
            }
            val total = account.cash + lines.fold(BigDecimal.ZERO) { sum, l -> sum + l.value }
            return PracticeBook(account, lines, total, total - account.startingCash)
        }
    }
}
