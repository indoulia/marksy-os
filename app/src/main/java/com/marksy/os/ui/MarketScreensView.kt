package com.marksy.os.ui

import com.marksy.os.MarksyFormat
import com.marksy.os.market.ScreenSummaryDto
import com.marksy.os.market.ScreensDto
import com.marksy.os.market.SectorStrengthRowDto
import com.marksy.os.market.SymbolScreenDto
import java.time.LocalDate
import kotlin.math.abs

/** A sector row and its signed share of half the centred bar. */
internal data class SectorBar(val row: SectorStrengthRowDto, val share: Float)

/** The sector strength card's numbers and words, kept apart from Compose so they are testable. */
internal object SectorBoard {
    /** Folded, the card shows this many from each end. */
    const val EACH_END = 3
    private const val DASH = "—"
    private const val NIFTY = "the Nifty 50"

    /** One scale for every sector, so a bar keeps its length when the card unfolds. */
    fun bars(sectors: List<SectorStrengthRowDto>): List<SectorBar> =
        sectors.zip(SheetVisuals.bars(sectors.map { it.monthVsNiftyPct }).shares) { row, share -> SectorBar(row, share) }

    fun visible(bars: List<SectorBar>, all: Boolean): List<SectorBar> =
        if (all || bars.size <= EACH_END * 2) bars else bars.take(EACH_END) + bars.takeLast(EACH_END)

    fun value(pct: Double?, decimals: Int = 2): String = pct?.let { MarksyFormat.percent(it, decimals) } ?: DASH

    fun badge(label: String, pct: Double?): String = "$label ${value(pct, 1)}"

    fun periods(row: SectorStrengthRowDto): List<Pair<String, Double?>> =
        listOf("1D" to row.dayPct, "1W" to row.weekPct, "1M" to row.monthPct, "3M" to row.threeMonthPct)

    fun tone(pct: Double?): TrackTone = when {
        pct == null || pct == 0.0 -> TrackTone.NEUTRAL
        pct > 0 -> TrackTone.POSITIVE
        else -> TrackTone.NEGATIVE
    }

    fun caption(asOf: LocalDate?): String = "SECTORS VS NIFTY 50 · 1M" + (asOf?.let { " · CLOSE ${MarksyFormat.day(it).uppercase()}" } ?: "")

    /** The benchmark strip's window, so its 1M reads apart from You vs Marksy's index-fund line. */
    fun benchmarkLabel(name: String): String = "$name · close to close"

    fun spoken(row: SectorStrengthRowDto): String = row.monthVsNiftyPct?.let { v ->
        "${row.name} ${MarksyFormat.percent(abs(v), 2, signed = false)} ${if (v < 0) "weaker" else "stronger"} than $NIFTY over a month"
    } ?: "${row.name}: no one-month figure yet"

    fun notes(): List<Pair<String?, String>> = listOf(
        null to "Each bar is the sector index's move over the last month minus the Nifty 50's over the same days. Right and green: stronger than the Nifty. Left and red: weaker.",
        null to "Tap a sector for its own moves over a day, a week, a month and three months. From official NSE index closes; it describes what happened, not what comes next.",
        null to "Each move is close to close; 1M is 21 sessions back."
    )
}

/** The Screens block's and the stock page's words for screens; a screen is a filter, never a tip. */
internal object ScreenBoard {
    /** Matches listed under an open screen, newest first. */
    const val SHOWN = 10
    private const val SESSIONS = 10
    const val CAPTION = "SCREENS · FIXED RULES, RUN AFTER EACH CLOSE"

    fun line(s: ScreenSummaryDto, asOf: LocalDate?): String =
        (asOf?.let { "${s.matchCount} on ${MarksyFormat.day(it)} · " } ?: "") + "${s.recentCount} in $SESSIONS sessions"

    fun shown(total: Int, all: Boolean = false): Int = if (all) total else minOf(total, SHOWN)

    fun shownLine(total: Int, all: Boolean = false): String = when {
        total <= 0 -> "No matches in the last $SESSIONS sessions."
        total == 1 -> "1 match shown."
        total <= SHOWN || all -> "All $total matches shown."
        else -> "$SHOWN of $total matches shown."
    }

    /** The in-place unfold for a screen with more matches than fit folded; null when all already show. */
    fun toggle(total: Int, all: Boolean): String? = when {
        total <= SHOWN -> null
        all -> "Show fewer"
        else -> "Show all $total"
    }

    fun matched(day: LocalDate): String = "matched ${MarksyFormat.day(day)}"

    fun move(pct: Double?): String = SectorBoard.value(pct)

    fun pill(s: SymbolScreenDto): String = s.matchedOn?.let { "${s.name} · ${MarksyFormat.day(it)}" } ?: s.name

    fun inScreensNote(asOf: LocalDate?): String = asOf?.let { "$SESSIONS sessions to ${MarksyFormat.day(it)}" } ?: "Last $SESSIONS sessions"

    fun notes(s: ScreensDto): List<Pair<String?, String>> = s.screens.map { it.name to it.rule } + (null to
        "Run on the ${s.universe.ifBlank { "Liquid-200" }} (${s.universeSize} stocks) after each close. A match counts for $SESSIONS sessions; " +
        "the move is from the close on the day it matched to the latest close.")
}
