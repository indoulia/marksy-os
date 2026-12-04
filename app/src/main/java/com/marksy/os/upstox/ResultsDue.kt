package com.marksy.os.upstox

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** The listing-rule deadline for the quarter after the latest one reported: 45 days after it ends, 60 for the March (year-end) quarter. */
data class ResultsDue(val quarter: String, val by: LocalDate, val daysLeft: Long) {
    val countdown: String get() = when {
        daysLeft > 0 -> "in $daysLeft ${if (daysLeft == 1L) "day" else "days"}"
        daysLeft == 0L -> "today"
        else -> "${-daysLeft} ${if (daysLeft == -1L) "day" else "days"} late"
    }

    companion object {
        /** "Sep 2026" -> 2026-09. */
        private fun yearMonth(label: String): YearMonth? {
            val parts = label.trim().split(' ')
            if (parts.size != 2 || parts[0].length < 3) return null
            val month = Month.entries.firstOrNull { it.name.take(3).equals(parts[0].take(3), ignoreCase = true) } ?: return null
            return parts[1].toIntOrNull()?.let { YearMonth.of(it, month) }
        }

        /** From Upstox's quarterly income periods; null when none parse. */
        fun from(quarterly: List<FinancialSeries>, today: LocalDate): ResultsDue? {
            val latest = quarterly.flatMap { s -> s.history.mapNotNull { yearMonth(it.period) } }.maxOrNull() ?: return null
            val next = latest.plusMonths(3)
            val by = next.atEndOfMonth().plusDays(if (next.month == Month.MARCH) 60 else 45)
            // Indian fiscal years end in March: Apr–Jun is Q1 of the year ending the next March.
            val fiscal = if (next.monthValue > 3) next.year + 1 else next.year
            val q = (next.monthValue + 8) % 12 / 3 + 1
            return ResultsDue("Q$q FY${(fiscal % 100).toString().padStart(2, '0')}", by, ChronoUnit.DAYS.between(today, by))
        }
    }
}
