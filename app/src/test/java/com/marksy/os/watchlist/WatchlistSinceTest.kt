package com.marksy.os.watchlist

import com.marksy.os.market.DailyClose
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap

class WatchlistSinceTest {
    private fun day(d: Int) = LocalDate.of(2026, 11, d)
    private fun closes(vararg c: Pair<Int, Double>) = c.map { (d, v) -> DailyClose(day(d), v) }

    @Test fun sinceAddedIsCurrentOverAddPriceAndSplitSizedMovesAreFlagged() {
        assertEquals(4.536, WatchlistSince.percent(732.80, 701.0)!!, 0.001)
        assertNull(WatchlistSince.percent(null, 701.0))
        assertNull(WatchlistSince.percent(700.0, null))
        assertNull(WatchlistSince.percent(700.0, 0.0))
        assertFalse(WatchlistSince.checkSplits(80.0))
        assertTrue(WatchlistSince.checkSplits(80.1))
        assertFalse(WatchlistSince.checkSplits(-45.0))
        assertTrue(WatchlistSince.checkSplits(-45.1))
    }

    @Test fun theStripIsSixDailyChangesFromTheLastSevenCloses() {
        val c = closes(3 to 90.0, 4 to 100.0, 5 to 110.0, 6 to 99.0, 7 to 99.0, 10 to 49.5, 11 to 99.0, 12 to 99.99)
        val strip = WatchlistSince.strip(c.reversed())
        assertEquals(listOf(10.0, -10.0, 0.0, -50.0, 100.0, 1.0).size, strip.size)
        listOf(10.0, -10.0, 0.0, -50.0, 100.0, 1.0).zip(strip).forEach { (want, got) -> assertEquals(want, got, 1e-9) }
        assertEquals(emptyList<Double>(), WatchlistSince.strip(c.take(6)))
    }

    @Test fun theAddDayCloseIsThatSessionsOrTheOneBeforeAShutDayAndOnlyCompletedBarsCount() {
        val c = closes(13 to 700.0, 14 to 701.0, 17 to 720.0)
        assertEquals(701.0, WatchlistSince.addDayClose(c, day(14)))
        // Saturday 15 Nov: Friday's close stood all weekend.
        assertEquals(701.0, WatchlistSince.addDayClose(c, day(15)))
        assertNull(WatchlistSince.addDayClose(c, day(18)))
        assertNull(WatchlistSince.addDayClose(c, day(1)))

        val ist = ZoneId.of("Asia/Kolkata")
        assertEquals(2, WatchlistSince.completed(c, ZonedDateTime.of(2026, 11, 17, 12, 0, 0, 0, ist)).size)
        assertEquals(3, WatchlistSince.completed(c, ZonedDateTime.of(2026, 11, 17, 15, 30, 0, 0, ist)).size)
    }

    @Test fun closesAreFetchedOncePerDayWithinFifteenRequestsPerListOpen() = runBlocking {
        val cache = ConcurrentHashMap<String, Pair<Int, List<DailyClose>>>()
        val data = closes(10 to 1.0, 11 to 2.0)
        val ranges = mutableListOf<String>()
        var upstoxCalls = 0
        val server: suspend (String, String) -> List<DailyClose> = { s, r -> ranges += r; if (s == "DOWN") throw IOException("down") else data }
        val upstox: suspend (String, LocalDate, LocalDate) -> List<DailyClose> = { _, _, _ -> upstoxCalls++; data }
        val today = day(18)
        fun calls() = ranges.size + upstoxCalls

        val open = WatchlistCloses(server, upstox, cache)
        assertEquals(data, open.closes("DOWN", today, today))
        assertEquals(2, calls())
        (1..20).forEach { open.closes("S$it", today, today) }
        assertEquals(15, calls())
        assertNull(open.closes("S20", today, today))

        // Scrolling back or reopening the list the same day costs nothing.
        val reopened = WatchlistCloses(server, upstox, cache)
        (1..13).forEach { assertEquals(data, reopened.closes("S$it", today, today)) }
        assertEquals(15, calls())

        // An old add needs a longer range once; the same stock's 1M ask after the fill reuses it.
        val later = WatchlistCloses(server, upstox, cache)
        later.closes("OLD", today.minusDays(60), today)
        later.closes("OLD", today, today)
        assertEquals("3M", ranges.last())
        assertEquals(16, calls())
        assertEquals(listOf("1M", "5Y"), listOf(today, today.minusDays(400)).map { WatchlistSince.serverRange(it, today) })
    }

    @Test fun serverCandlesParseWithDecimalStringsAndDateStamps() {
        val body = JSONObject("""{"symbol":"HAL","interval":"day","candles":[["2026-11-12","700.5","710","690","701.00",1200],["2026-11-13T00:00:00",701,712,699,705.25,900]]}""")
        assertEquals(listOf(DailyClose(day(12), 701.0), DailyClose(day(13), 705.25)), DailyClose.parse(body))
    }

    // Phone 2026-12-05: GVKPIL read −0.98% (last trade) above a strip ending −1.47% (official close).
    @Test fun withTheMarketShutTheRowReadsTheOfficialCloseTheStripEndsOn() {
        val c = closes(3 to 2.04, 4 to 2.01)
        val shut = WatchlistSince.headline(2.02, -0.98, day(4), c, marketOpen = false)!!
        assertEquals(2.01, shut.first, 1e-9)
        assertEquals((2.01 / 2.04 - 1) * 100, shut.second!!, 1e-9)
        assertEquals(WatchlistSince.strip(closes(1 to 2.0, 2 to 2.0, 3 to 2.04, 4 to 2.01, 5 to 2.0, 6 to 2.0, 7 to 2.04, 8 to 2.01)).last(), shut.second!!, 1e-9)
        // Live while NSE trades, and while the quote's session has no official close yet.
        assertEquals(2.02 to -0.98, WatchlistSince.headline(2.02, -0.98, day(4), c, marketOpen = true))
        assertEquals(2.02 to -0.98, WatchlistSince.headline(2.02, -0.98, day(5), c, marketOpen = false))
        assertEquals(2.02 to -0.98, WatchlistSince.headline(2.02, -0.98, null, c, marketOpen = false))
        assertEquals(2.01, WatchlistSince.headline(null, null, null, c, marketOpen = false)!!.first, 1e-9)
        assertNull(WatchlistSince.headline(null, null, null, null, marketOpen = true))
    }
}
