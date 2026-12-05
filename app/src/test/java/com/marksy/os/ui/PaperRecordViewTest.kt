package com.marksy.os.ui

import com.marksy.os.market.MarketDataState
import com.marksy.os.market.PaperCostPartsDto
import com.marksy.os.market.PaperDayDto
import com.marksy.os.market.PaperPickDto
import com.marksy.os.market.PaperRecordDto
import com.marksy.os.market.PaperRecordSummaryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class PaperRecordViewTest {
    private val parts = PaperCostPartsDto(600.0, 750.0, 300.0, 150.0, 75.0, 525.0, 0.0)

    private fun summary(
        days: Int = 15, toLook: Int = 15, up: Int = 8, beat: Int = 6, costPct: Double? = 2.4, costInr: Double? = 2400.0, fall: Double? = 1400.0
    ) = PaperRecordSummaryDto(days, 30, toLook, up, beat, 4700.0, costInr, 2300.0, 4.7, costPct, 2.3, parts, fall, fall?.let { it / 1000 })

    private fun day(date: String, net: Double? = 340.0, index: Double? = -0.2, picks: Int = 20) =
        PaperDayDto(date, 500.0, 160.0, net, 0.34, index, picks, null)

    private fun record(s: PaperRecordSummaryDto = summary(), capital: Int? = 100000, days: List<PaperDayDto> = listOf(day("2026-11-27"))) =
        PaperRecordDto(1, "Day Fade Picks · v1", capital, s, days)

    private fun pick(net: Double, entry: String = "2026-11-27", side: String = "SHORT", qty: Int = 40) =
        PaperPickDto("AAA", side, entry, 1234.5, 1220.0, qty, 580.0, 12.5, net)

    @Test
    fun theStripPutsCostsBesideWhatWasEarned() {
        val s = PaperRecordView.strip(4700.0, 2400.0, 2300.0)!!
        assertEquals("Earned ₹4,700", s.earned)
        assertEquals("Costs −₹2,400", s.costs)
        assertEquals("Kept ₹2,300", s.kept)
        assertEquals(TrackTone.POSITIVE, s.keptTone)
        assertEquals(2300f / 4700f, s.keptShare!!, 1e-4f)
    }

    @Test
    fun costsThatEatTheGainShowAsALossKeptAndAFullCostBar() {
        val s = PaperRecordView.strip(100.0, 160.0, -60.0)!!
        assertEquals("Kept −₹60", s.kept)
        assertEquals(TrackTone.NEGATIVE, s.keptTone)
        assertEquals(0f, s.keptShare!!, 0f)
        assertNull(PaperRecordView.strip(-200.0, 160.0, -360.0)!!.keptShare)
        assertNull(PaperRecordView.strip(null, null, null))
        assertEquals("Earned —", PaperRecordView.strip(null, 160.0, -60.0)!!.earned)
    }

    @Test
    fun underThirtyDaysThePillsAreMutedAndCountDownToTheLook() {
        val s = summary()
        assertTrue(PaperRecordView.early(s))
        assertEquals(
            listOf(
                Verdict("Up 8 of 15 days", TrackTone.MUTED), Verdict("Beat Nifty 6 of 15", TrackTone.MUTED),
                Verdict("Deepest fall −₹1,400", TrackTone.MUTED), Verdict("Next look in 15 days", TrackTone.MUTED)
            ),
            PaperRecordView.pills(s)
        )
        assertEquals(
            listOf(Verdict("Up 0 of 1 day", TrackTone.MUTED), Verdict("Beat Nifty 1 of 1", TrackTone.MUTED), Verdict("Next look in 29 days", TrackTone.MUTED)),
            PaperRecordView.pills(summary(days = 1, toLook = 29, up = 0, beat = 1, fall = null))
        )
    }

    @Test
    fun atThirtyDaysThePillsAreNeutralAndTheLookIsGone() {
        val s = summary(days = 40, toLook = 0, up = 22, beat = 21, fall = 0.0)
        assertFalse(PaperRecordView.early(s))
        assertEquals(
            listOf(Verdict("Up 22 of 40 days", TrackTone.NEUTRAL), Verdict("Beat Nifty 21 of 40", TrackTone.NEUTRAL), Verdict("Deepest fall ₹0", TrackTone.NEUTRAL)),
            PaperRecordView.pills(s)
        )
        assertEquals("Next look in 1 day", PaperRecordView.pills(summary(days = 29, toLook = 1)).last().text)
    }

    @Test
    fun theCaptionNamesThePaperAmount() {
        assertEquals("PAPER RECORD · ON ₹1,00,000", PaperRecordView.caption(record()))
        assertEquals("PAPER RECORD", PaperRecordView.caption(record(capital = null)))
    }

    @Test
    fun costPartsAreLargestFirstAndZeroPartsAreHidden() {
        assertEquals(
            listOf("STT ₹750", "Broker ₹600", "Price slip ₹525", "Exchange & SEBI ₹300", "GST ₹150", "Stamp duty ₹75"),
            PaperRecordView.costParts(parts)
        )
        assertEquals(listOf("Broker ₹1"), PaperRecordView.costParts(PaperCostPartsDto(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.3)))
        assertEquals(emptyList<String>(), PaperRecordView.costParts(null))
        assertEquals("WHERE THE COSTS WENT · ₹2,400", PaperRecordView.costsCaption(2400.0, hasParts = true))
        assertEquals("COSTS · ₹2,400", PaperRecordView.costsCaption(2400.0, hasParts = false))
        assertNull(PaperRecordView.costsCaption(null, hasParts = true))
    }

    @Test
    fun costsReadAsRupeesPerTenThousandADay() {
        assertEquals(16, PaperRecordView.costPer10k(record()))
        assertEquals(16, PaperRecordView.costPer10k(record(summary(costPct = null))))
        assertNull(PaperRecordView.costPer10k(record(summary(costPct = null), capital = null)))
        assertNull(PaperRecordView.costPer10k(record(summary(days = 0, costPct = null))))
    }

    @Test
    fun theNotesSayItIsEarlyAndWhatCostsCame() {
        val notes = PaperRecordView.notes(record())
        assertEquals(null to "Early: 15 of the 30 settled days a first look needs. This could be luck; nothing here is proven.", notes.first())
        assertTrue(("Costs" to "Costs averaged ₹16 per ₹10,000 a day. A realistic same-day round trip is about ₹16 per ₹10,000.") in notes)
        assertTrue(PaperRecordView.notes(record(summary(days = 30, toLook = 0))).none { it.second.startsWith("Early") })
    }

    @Test
    fun theCalendarIsWeekdaysOnlyAndTrimmedToTheRecord() {
        val days = listOf(day("2026-11-27"), day("2026-11-30"), day("2026-12-01"), day("2026-12-02"))
        val months = PaperRecordView.months(days)
        assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12)), months.map { it.month })
        val nov = months[0].weeks
        assertEquals(2, nov.size)
        assertEquals((23..26).map { PaperCell.Quiet(LocalDate.of(2026, 11, it)) }, nov[0].take(4))
        assertEquals(PaperCell.Day(LocalDate.of(2026, 11, 27), days[0]), nov[0][4])
        assertEquals(listOf<PaperCell>(PaperCell.Day(LocalDate.of(2026, 11, 30), days[1])) + List(4) { PaperCell.Blank }, nov[1])
        assertEquals(
            listOf(listOf(PaperCell.Blank, PaperCell.Day(LocalDate.of(2026, 12, 1), days[2]), PaperCell.Day(LocalDate.of(2026, 12, 2), days[3]),
                PaperCell.Quiet(LocalDate.of(2026, 12, 3)), PaperCell.Quiet(LocalDate.of(2026, 12, 4)))),
            months[1].weeks
        )
        assertEquals(emptyList<PaperMonth>(), PaperRecordView.months(emptyList()))
        assertEquals("NOVEMBER 2026 · KEPT · NIFTY 50", PaperRecordView.monthCaption(YearMonth.of(2026, 11)))
    }

    @Test
    fun aDayCellShowsKeptRupeesAndTheNifty() {
        val d = day("2026-11-27")
        assertEquals("+₹340", PaperRecordView.cellKept(d))
        assertEquals("−0.2%", PaperRecordView.cellIndex(d))
        assertEquals(TrackTone.POSITIVE, PaperRecordView.dayTone(d))
        assertEquals("Fri, 27 Nov: kept +₹340, Nifty 50 −0.2%", PaperRecordView.cellDescription(LocalDate.of(2026, 11, 27), d))
        val bare = day("2026-11-30", net = null, index = null).copy(netPct = -0.06)
        assertEquals("−0.06%", PaperRecordView.cellKept(bare))
        assertEquals("—", PaperRecordView.cellIndex(bare))
        assertEquals(TrackTone.NEGATIVE, PaperRecordView.dayTone(bare))
    }

    @Test
    fun aTradeReadsSoldFirstThenBoughtBack() {
        assertEquals("Sold at ₹1,234.50 → bought back at ₹1,220.00 · 40 shares", PaperRecordView.pickLine(pick(567.5), "2026-11-27"))
        assertEquals("Sold 26 Nov at ₹1,234.50 → bought back at ₹1,220.00 · 40 shares", PaperRecordView.pickLine(pick(567.5, entry = "2026-11-26"), "2026-11-27"))
        assertEquals("Bought at ₹1,234.50 → sold at ₹1,220.00 · 1 share", PaperRecordView.pickLine(pick(1.0, side = "LONG", qty = 1), "2026-11-27"))
        assertEquals("+₹568", PaperRecordView.pickKept(pick(567.5)))
        assertEquals("TRADES · SOLD FIRST, BOUGHT BACK", PaperRecordView.picksCaption(listOf(pick(1.0), pick(-1.0))))
        assertEquals("TRADES", PaperRecordView.picksCaption(listOf(pick(1.0), pick(1.0, side = "LONG"))))
    }

    @Test
    fun theDaySheetSaysKeptTheNiftyAndHowManyTradesWereUp() {
        val d = day("2026-11-27")
        assertEquals("Fri, 27 Nov", PaperRecordView.dayTitle(d))
        assertEquals(Verdict("Kept +0.34%", TrackTone.POSITIVE), PaperRecordView.dayKept(d))
        assertEquals(listOf(Verdict("Nifty 50 −0.20%", TrackTone.NEUTRAL), Verdict("20 trades", TrackTone.NEUTRAL)), PaperRecordView.dayPills(d, null))
        assertEquals(listOf(Verdict("Nifty 50 −0.20%", TrackTone.NEUTRAL), Verdict("1 of 2 trades up", TrackTone.NEUTRAL)), PaperRecordView.dayPills(d, listOf(pick(5.0), pick(-5.0))))
        assertEquals(listOf(Verdict("1 trade", TrackTone.NEUTRAL)), PaperRecordView.dayPills(day("2026-11-27", index = null, picks = 1), null))
    }

    @Test
    fun aTradingLossDrawsItsOwnBarOfLossAndCosts() {
        assertEquals(200f / 360f, PaperRecordView.strip(-200.0, 160.0, -360.0)!!.lossShare!!, 1e-4f)
        assertNull(PaperRecordView.strip(100.0, 160.0, -60.0)!!.lossShare)
        assertNull(PaperRecordView.strip(4700.0, 2400.0, 2300.0)!!.lossShare)
    }

    @Test
    fun costPillsAddUpToTheShownTotalWithRoundingOnTheLargestPart() {
        val p = PaperCostPartsDto(930.4, 388.2, 98.3, 185.4, 46.4, 727.3, 0.0)
        assertEquals(
            listOf("Broker ₹932", "Price slip ₹727", "STT ₹388", "GST ₹185", "Exchange & SEBI ₹98", "Stamp duty ₹46"),
            PaperRecordView.costParts(p, total = 2376.0)
        )
        // A total the parts can't round to is shown as sent, never forced.
        assertEquals("Broker ₹930", PaperRecordView.costParts(p, total = 3000.0).first())
    }

    @Test
    fun theStartedSessionAfterTheLastSettledDayShowsAsPending() {
        val days = listOf(day("2026-12-01"), day("2026-12-02"), day("2026-12-03"))
        val fri = LocalDate.of(2026, 12, 4)
        assertEquals(fri, PaperRecordView.pendingDay("2026-12-04", days))
        assertNull(PaperRecordView.pendingDay("2026-12-03", days))
        assertNull(PaperRecordView.pendingDay(null, days))
        assertEquals(
            listOf(PaperCell.Blank, PaperCell.Day(LocalDate.of(2026, 12, 1), days[0]), PaperCell.Day(LocalDate.of(2026, 12, 2), days[1]),
                PaperCell.Day(LocalDate.of(2026, 12, 3), days[2]), PaperCell.Pending(fri)),
            PaperRecordView.months(days, fri).single().weeks.single()
        )
        // A pending Monday opens the next week's row.
        val mon = LocalDate.of(2026, 12, 7)
        assertEquals(PaperCell.Pending(mon), PaperRecordView.months(days + day("2026-12-04"), mon).single().weeks.last().first())
    }

    @Test
    fun aPendingDaySettlesAtTheNextWeekdaysCheck() {
        val fri = LocalDate.of(2026, 12, 4)
        assertEquals(LocalDate.of(2026, 12, 7), PaperRecordView.settlesOn(fri))
        assertEquals(LocalDate.of(2026, 12, 8), PaperRecordView.settlesOn(LocalDate.of(2026, 12, 7)))
        assertEquals("settles Mon", PaperRecordView.pendingCell(fri))
        assertEquals(Verdict("Settles Mon, 7 Dec", TrackTone.WARNING), PaperRecordView.pendingPill(fri))
        assertEquals("Fri, 4 Dec: pending, settles Mon, 7 Dec", PaperRecordView.pendingDescription(fri))
        assertEquals("PICKS · 3 · RESULT AFTER IT SETTLES", PaperRecordView.pendingPicksCaption(3))
        assertEquals("NO PICKS THIS SESSION", PaperRecordView.pendingPicksCaption(0))
    }

    @Test
    fun aFailedOrEmptyRecordIsHiddenQuietly() {
        val r = record()
        assertEquals(r, PaperRecordView.shown(MarketDataState.Loaded(r)))
        assertNull(PaperRecordView.shown(MarketDataState.Loaded(record(days = emptyList()))))
        assertNull(PaperRecordView.shown(MarketDataState.Error("Strategies are not available yet")))
        assertNull(PaperRecordView.shown(MarketDataState.Unavailable))
        assertNull(PaperRecordView.shown(MarketDataState.Empty))
    }
}
