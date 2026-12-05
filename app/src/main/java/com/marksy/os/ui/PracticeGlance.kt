package com.marksy.os.ui

import com.marksy.os.MarksyFormat
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeChargeRates
import com.marksy.os.market.PracticeFollowDto
import com.marksy.os.market.PracticeOrderDto
import com.marksy.os.practice.PracticeBook
import com.marksy.os.practice.PracticeCost
import com.marksy.os.practice.PracticeHoldingLine
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** Where practice money sits; [short] labels the Home card's legend. */
internal enum class MoneyPart(val label: String, val short: String) {
    FREE("Free to use", "Free"), SHARES("In shares", "Shares"), STRATEGIES("In strategies", "Strategies"), WAITING("Waiting orders", "Waiting")
}

/** One part of the money ring: its rupees and its drawn share of the turn. */
internal data class MoneySlice(val part: MoneyPart, val amount: BigDecimal, val share: Float)

/** A small figure under the ring; a null [value] is not known and shows "—". */
internal data class Figure(val label: String, val value: BigDecimal?, val signed: Boolean = true) {
    val text: String get() = label + " " + (value?.let { if (signed) MarksyFormat.signedRupees(it.toDouble(), 0) else MarksyFormat.rupees(it.toDouble(), 0) } ?: "—")
}

internal data class PracticeSections(val shares: Boolean, val strategies: Boolean, val waiting: Boolean, val orders: Boolean)

/** A holding's gain or loss and its percent of what was paid. */
internal data class HoldingGain(val amount: BigDecimal, val percent: Double?)

/** The practice page's numbers and choices (ring, pills, sections, top rows), kept apart from Compose so they are testable. */
internal object PracticeGlance {
    /** A non-zero part never draws thinner than this, so it stays visible beside a large one. */
    const val MIN_SLICE = 0.03f
    const val TOP = 3
    const val MAX_DAYS = 20
    /** Day bars keep at least this many slots, so a few days do not draw as wide blocks. */
    const val MIN_DAY_SLOTS = 12

    /**
     * The server's own sums (docs/practice-mode.md): total = cash + holdings, cash = available + reserved + followed.
     * Shares take the value the total uses (live where the feed streams), so the parts always add up to the total shown.
     */
    fun slices(book: PracticeBook): List<MoneySlice> {
        val a = book.account
        val parts = listOfNotNull(
            MoneyPart.FREE to a.availableCash,
            MoneyPart.SHARES to book.holdings.fold(BigDecimal.ZERO) { s, l -> s + l.value },
            MoneyPart.STRATEGIES to a.followedCash,
            (MoneyPart.WAITING to a.reservedCash).takeIf { a.reservedCash.signum() > 0 }
        )
        val drawn = shares(parts.map { it.second })
        return parts.mapIndexed { i, (part, amount) -> MoneySlice(part, amount, drawn[i]) }
    }

    /** Each amount's share of the turn: a negative one draws nothing, a positive one at least [MIN_SLICE], and the turn always closes. */
    fun shares(amounts: List<BigDecimal>): List<Float> {
        val weights = amounts.map { maxOf(it.toDouble(), 0.0) }
        val total = weights.sum()
        if (total <= 0.0) return amounts.map { 0f }
        val floored = BooleanArray(weights.size)
        var out = weights.map { it / total }
        while (true) {
            val thin = out.indices.filter { !floored[it] && weights[it] > 0 && out[it] < MIN_SLICE }
            if (thin.isEmpty()) break
            thin.forEach { floored[it] = true }
            val left = 1.0 - MIN_SLICE * floored.count { it }
            val rest = weights.indices.filterNot { floored[it] }.sumOf { weights[it] }
            out = weights.indices.map { i -> if (floored[i]) MIN_SLICE.toDouble() else if (rest > 0) weights[i] / rest * left else 0.0 }
        }
        val drawn = out.map { it.toFloat() }.toMutableList()
        val largest = drawn.indices.maxByOrNull { drawn[it] } ?: return drawn
        drawn[largest] += 1f - drawn.fold(0f) { s, x -> s + x }
        return drawn
    }

    /** Up or down since the start, in rupees and percent; neutral and arrowless when it prints as zero. */
    fun change(book: PracticeBook): Verdict {
        return signed(book.pnl, MarksyFormat.signedRupees(book.pnl.toDouble(), 0) + " · " + MarksyFormat.percent(book.pnlFraction.toDouble() * 100))
    }

    /** A follow's result is the user's own practice money, so it takes up or down colours like a holding. */
    fun result(f: PracticeFollowDto): Verdict = signed(f.resultInr, MarksyFormat.signedRupees(f.resultInr.toDouble(), 0))

    private fun signed(amount: BigDecimal, text: String): Verdict = when (amount.setScale(0, RoundingMode.HALF_UP).signum()) {
        1 -> Verdict(text, TrackTone.POSITIVE, up = true)
        -1 -> Verdict(text, TrackTone.NEGATIVE, up = false)
        else -> Verdict(text, TrackTone.NEUTRAL)
    }

    /**
     * Booked (the server's realisedPnl: sales only), Open (the held shares as valued above) and, with follows, Strategies
     * (their credited results, which realisedPnl leaves out): together the change. Costs are already inside them.
     * [follows] null is not known: Strategies then shows "—".
     */
    fun figures(book: PracticeBook, follows: List<PracticeFollowDto>?): List<Figure> = listOfNotNull(
        Figure("Booked", book.account.realisedPnl),
        Figure("Open", book.holdings.fold(BigDecimal.ZERO) { s, l -> s + l.gain }),
        when {
            follows == null -> Figure("Strategies", null)
            follows.isEmpty() -> null
            else -> Figure("Strategies", follows.fold(BigDecimal.ZERO) { s, f -> s + f.resultInr })
        },
        Figure("Costs", book.account.totalCostPaid, signed = false)
    )

    fun figureNotes(figures: List<Figure>): List<Pair<String, String>> = figures.mapNotNull { f ->
        when (f.label) {
            "Booked" -> "Booked" to "Profit or loss from shares you sold."
            "Open" -> "Open" to "Profit or loss on shares you still hold, at the price shown. It changes until you sell."
            "Strategies" -> "Strategies" to "What the strategies you follow added or took, day by day."
            "Costs" -> "Costs" to "Charges paid on every buy and sell. Already counted in Booked and Open."
            else -> null
        }
    }

    fun ringDescription(slices: List<MoneySlice>): String =
        "Where your money is: " + slices.joinToString(", ") { "${it.part.label.lowercase()} ${MarksyFormat.rupees(it.amount.toDouble(), 0)}" } + "."

    /** Nothing done yet: no shares, orders, follows or change since the start. Orders not yet known are not "nothing". */
    fun fresh(book: PracticeBook, orders: List<PracticeOrderDto>?, follows: List<PracticeFollowDto>?): Boolean {
        val a = book.account
        return book.holdings.isEmpty() && orders?.isEmpty() == true && follows.orEmpty().isEmpty() && a.pendingOrders == 0 &&
            a.followedCash.signum() == 0 && a.reservedCash.signum() == 0 && book.total.compareTo(a.startingCash) == 0
    }

    fun sections(book: PracticeBook, orders: List<PracticeOrderDto>?, follows: List<PracticeFollowDto>?) = PracticeSections(
        shares = book.holdings.isNotEmpty(),
        strategies = follows.orEmpty().isNotEmpty(),
        waiting = orders.orEmpty().any { it.pending },
        orders = orders.orEmpty().isNotEmpty()
    )

    /** Largest value first; the first [TOP] unless [all]. */
    fun top(lines: List<PracticeHoldingLine>, all: Boolean): List<PracticeHoldingLine> =
        lines.sortedWith(compareByDescending<PracticeHoldingLine> { it.value }.thenBy { it.holding.symbol }).let { if (all) it else it.take(TOP) }

    fun moreThanTop(lines: List<PracticeHoldingLine>): Boolean = lines.size > TOP

    /** Null without a price: the server values such a holding at what was paid, so its zero would not be real. */
    fun gain(line: PracticeHoldingLine): HoldingGain? {
        if (line.price == null) return null
        val paid = line.holding.invested
        return HoldingGain(line.gain, if (paid.signum() == 0) null else line.gain.divide(paid, 10, RoundingMode.HALF_UP).toDouble() * 100)
    }

    /** The newest [MAX_DAYS] settled sessions, oldest first, on one scale (entries arrive newest first). */
    fun days(f: PracticeFollowDto): BarScale = SheetVisuals.bars(f.entries.take(MAX_DAYS).reversed().map { it.netPct.toDouble() })

    fun daysDescription(f: PracticeFollowDto): String {
        val shown = f.entries.take(MAX_DAYS)
        val up = shown.count { it.netPct.signum() > 0 }
        val down = shown.count { it.netPct.signum() < 0 }
        return "Last ${shown.size} session${if (shown.size == 1) "" else "s"}: $up up, $down down"
    }

    fun holdingPill(g: HoldingGain): Verdict =
        signed(g.amount, MarksyFormat.signedRupees(g.amount.toDouble(), 0) + (g.percent?.let { " · " + MarksyFormat.percent(it, 1) } ?: ""))

    fun holdingNotes(line: PracticeHoldingLine): List<String> {
        val h = line.holding
        val price = when {
            line.live -> "Now is your live Upstox price."
            line.price == null -> "No price is stored for it yet, so it counts at what you paid."
            else -> h.lastPriceSessionDate?.let { d -> runCatching { "Now is the close on ${MarksyFormat.day(LocalDate.parse(d))}." }.getOrNull() } ?: "Now is the last close."
        }
        return listOf(
            price, "Bought at is your average price a share, charges included.",
            "You paid ${MarksyFormat.rupees(h.invested.toDouble())} in all; at this price it is worth ${MarksyFormat.rupees(line.value.toDouble())}."
        )
    }

    /** The rules behind the page, for "How practice works" (docs/practice-mode.md "Fill rule" and "Instant fills"). */
    fun rules(a: PracticeAccountDto?): List<Pair<String, String>> {
        val rate = MarksyFormat.percent((a?.costRatePerSide ?: PracticeCost.RATE_PER_SIDE).toDouble() * 100, 3, signed = false)
        val start = MarksyFormat.rupees((a?.startingCash ?: BigDecimal("100000")).toDouble(), 0)
        return listOf(
            "Prices" to "Real NSE prices. Without a live price, an order placed on a market day between 09:07 and 15:30 fills at that day's " +
                "official close; at other times, at the next official open.",
            "Live fills" to "With your Upstox feed streaming between 09:15 and 15:30, an order can fill at once at your live price.",
            "Costs" to (a?.chargeRates?.let(::realCosts) ?: "Each buy and each sell pays $rate of its value, like a broker's charges."),
            "Set aside" to "A waiting buy holds its cost until it fills or you cancel it. Following a strategy holds its amount until you stop.",
            "Values" to "Shares count at your live Upstox price while it streams, otherwise at the last close.",
            "Your broker" to "Practice money only. Nothing reaches your broker or Upstox.",
            "Reset" to "Reset puts back $start and clears your shares, orders and strategies."
        )
    }

    // docs/practice-mode.md "Cost rule", in rupees on ₹10,000 from the server's own rates.
    private fun realCosts(r: PracticeChargeRates): String {
        val tenK = BigDecimal(10_000)
        fun rupees(v: BigDecimal) = MarksyFormat.rupees(v.toDouble())
        return "Each fill pays real delivery costs at a discount broker: STT, exchange and SEBI fees, GST, stamp duty on a buy, " +
            "a ${rupees(r.dpInr)} DP charge on a sale, and a small price slip. ₹10,000 of shares costs about " +
            "${rupees(PracticeCost.charge(r, TradeSide.BUY, tenK).total)} to buy and ${rupees(PracticeCost.charge(r, TradeSide.SELL, tenK).total)} to sell."
    }

    fun orderTitle(o: PracticeOrderDto): String {
        val sell = o.side == TradeSide.SELL.name
        val verb = if (o.filled) (if (sell) "Sold" else "Bought") else (if (sell) "Sell" else "Buy")
        return "$verb ${o.quantity} ${o.symbol}"
    }

    fun statusWord(o: PracticeOrderDto): String = when (o.status) {
        PracticeOrderDto.FILLED -> "Filled"
        PracticeOrderDto.PENDING -> "Waiting"
        PracticeOrderDto.CANCELLED -> "Cancelled"
        PracticeOrderDto.REJECTED -> "Not filled"
        else -> o.status.lowercase()
    }
}
