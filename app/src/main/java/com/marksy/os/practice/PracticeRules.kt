package com.marksy.os.practice

import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeHoldingDto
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

data class PracticeEstimate(val tradedValue: BigDecimal, val cost: BigDecimal, val total: BigDecimal)

object PracticeCost {
    val RATE_PER_SIDE = BigDecimal("0.00225")

    /** The server's arithmetic: value and cost each rounded half up to the paisa; a buy pays the cost, a sell gives it up. */
    fun estimate(price: BigDecimal, quantity: Int, side: TradeSide, ratePerSide: BigDecimal = RATE_PER_SIDE): PracticeEstimate {
        val value = (price * BigDecimal(quantity)).setScale(2, RoundingMode.HALF_UP)
        val cost = (value * ratePerSide).setScale(2, RoundingMode.HALF_UP)
        return PracticeEstimate(value, cost, if (side == TradeSide.BUY) value + cost else value - cost)
    }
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
