package com.marksy.os.watchlist

import com.marksy.os.market.DailyClose
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** A watchlist row's move since it was added and its last-six-days strip. */
object WatchlistSince {
    const val STRIP_DAYS = 6
    private const val SPLIT_UP_PCT = 80.0
    private const val SPLIT_DOWN_PCT = -45.0
    private val MARKET_CLOSE: LocalTime = LocalTime.of(15, 30)

    // The server's ranges (22, 66, 132, 264, 1320 sessions), each with the calendar days it safely reaches back.
    internal val RANGES = listOf("1M" to 25L, "3M" to 85L, "6M" to 175L, "1Y" to 355L, "5Y" to 1780L, "MAX" to Long.MAX_VALUE)

    /** % from the add price to [current]; null without both. */
    fun percent(current: Double?, addPrice: Double?): Double? =
        if (current == null || addPrice == null || addPrice <= 0) null else (current / addPrice - 1) * 100

    /** No split or bonus data may be used, so a move this size is flagged instead of adjusted. */
    fun checkSplits(pct: Double): Boolean = pct > SPLIT_UP_PCT || pct < SPLIT_DOWN_PCT

    /** Daily % changes across the last seven closes, oldest first; empty until there are seven. */
    fun strip(closes: List<DailyClose>): List<Double> {
        val last = closes.sortedBy { it.day }.takeLast(STRIP_DAYS + 1)
        if (last.size <= STRIP_DAYS) return emptyList()
        return last.zipWithNext { a, b -> (b.close / a.close - 1) * 100 }
    }

    /**
     * The row's price and day %: with NSE shut and [closes] holding the quote's session, the official close the strip ends on
     * (phone test 2026-12-05: the LTP and the close differed); otherwise the live quote.
     */
    fun headline(livePrice: Double?, liveChangePct: Double?, liveDay: LocalDate?, closes: List<DailyClose>?, marketOpen: Boolean): Pair<Double, Double?>? {
        val sorted = closes.orEmpty().sortedBy { it.day }
        val last = sorted.lastOrNull()
        if (livePrice != null && (marketOpen || liveDay == null || last == null || liveDay > last.day)) return livePrice to liveChangePct
        return last?.let { l -> l.close to sorted.getOrNull(sorted.size - 2)?.let { (l.close / it.close - 1) * 100 } }
            ?: livePrice?.let { it to liveChangePct }
    }

    /** The close standing on [addDay]; null until that session has closed. */
    fun addDayClose(closes: List<DailyClose>, addDay: LocalDate): Double? {
        closes.firstOrNull { it.day == addDay }?.let { return it.close }
        // A later session proves the add day had none (weekend, holiday), so the close before it stood all day.
        if (closes.none { it.day > addDay }) return null
        return closes.filter { it.day < addDay }.maxByOrNull { it.day }?.close
    }

    /** [now] in IST: today's bar counts only once the session has closed. */
    fun completed(closes: List<DailyClose>, now: ZonedDateTime): List<DailyClose> {
        val today = now.toLocalDate()
        return closes.filter { it.day < today || (it.day == today && !now.toLocalTime().isBefore(MARKET_CLOSE)) }
    }

    /** The server's smallest range that reaches back to [since]. */
    fun serverRange(since: LocalDate, today: LocalDate): String = RANGES[rangeIndex(since, today)].first

    internal fun rangeIndex(since: LocalDate, today: LocalDate): Int =
        ChronoUnit.DAYS.between(since, today).let { days -> RANGES.indexOfFirst { days <= it.second } }
}

/** Daily closes for watchlist rows, server first then Upstox, cached for the IST day; one instance is one list open of [maxRequests] calls. */
class WatchlistCloses(
    private val server: (suspend (symbol: String, range: String) -> List<DailyClose>)?,
    private val upstox: (suspend (symbol: String, from: LocalDate, to: LocalDate) -> List<DailyClose>)?,
    private val cache: MutableMap<String, Pair<Int, List<DailyClose>>> = SHARED,
    maxRequests: Int = MAX_REQUESTS
) {
    private val left = AtomicInteger(maxRequests)
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Closes reaching back to [since]; null when neither source has them or the allowance is spent. */
    suspend fun closes(symbol: String, since: LocalDate, today: LocalDate): List<DailyClose>? {
        val need = WatchlistSince.rangeIndex(since, today)
        val key = "$today|$symbol"
        cache[key]?.takeIf { it.first >= need }?.let { return it.second }
        if (symbol in failed) return null
        val (range, days) = WatchlistSince.RANGES[need]
        val got = server?.let { s -> call { s(symbol, range) } }
            ?: upstox?.let { u -> call { u(symbol, today.minusDays(minOf(days, UPSTOX_MAX_DAYS) + SHUT_DAYS_PAD), today) } }
        if (got == null) {
            failed += symbol
            return null
        }
        cache.keys.removeAll { !it.startsWith("$today|") }
        cache[key] = need to got
        return got
    }

    private suspend fun call(fetch: suspend () -> List<DailyClose>): List<DailyClose>? {
        if (left.getAndDecrement() <= 0) return null
        return try {
            fetch().takeIf { it.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_REQUESTS = WatchlistRepository.MAX_STOCKS
        private const val UPSTOX_MAX_DAYS = 3_650L
        // Reaches the close before a weekend or holiday add day.
        private const val SHUT_DAYS_PAD = 7L
        private val SHARED = ConcurrentHashMap<String, Pair<Int, List<DailyClose>>>()
    }
}
