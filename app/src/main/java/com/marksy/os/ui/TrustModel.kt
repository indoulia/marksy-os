package com.marksy.os.ui

import com.marksy.os.MarksyFormat
import com.marksy.os.market.EntityScorecardDto
import com.marksy.os.market.EntityScorecardListDto
import com.marksy.os.market.HorizonBucket
import com.marksy.os.market.HorizonHitDto
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.ScorecardBodyDto
import com.marksy.os.market.ScorecardEntity
import com.marksy.os.market.ScorecardPeriod
import com.marksy.os.market.ScorecardQuery
import com.marksy.os.market.ScorecardSources
import com.marksy.os.market.ScorecardTrustDto
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How the Trust list orders its scored sources, each high to low. */
internal enum class TrustSort(val label: String) { TRUST("Trust"), HIT_RATE("Hit rate"), TIPS("Tips"), RETURN("Return") }

/** What closed tips made ([gain]) or lost, in [rupees], for every ₹100 their targets promised. */
internal data class Promised(val rupees: Int, val gain: Boolean, val sentence: String)

internal data class TrustSplit(val scored: List<EntityScorecardDto>, val unscored: List<EntityScorecardDto>)

/** Words and orders for the Trust tab and a source's record; only the hit-rate ceiling is computed here. */
internal object TrustModel {
    private const val WILSON_Z = 1.96

    fun tabLabel(e: ScorecardEntity): String = if (e == ScorecardEntity.CALLER) "Finfluencers" else e.label

    /** marksy-api `wilson_upper_bound`: the same interval whose lower bound the server sends. */
    fun wilsonUpper(successes: Int, n: Int, z: Double = WILSON_Z): Double? {
        if (n <= 0) return null
        val p = successes.toDouble() / n
        val z2 = z * z
        val margin = z * sqrt(p * (1 - p) / n + z2 / (4.0 * n * n))
        return min(1.0, (p + z2 / (2.0 * n) + margin) / (1 + z2 / n))
    }

    /** The server's score is round(100 × Wilson floor × this). */
    fun returnFactor(quality: Double): Double = 0.5 + 0.5 * quality

    private fun whole(fraction: Double): Int = (fraction * 100).roundToInt()

    private fun pct(v: Double): String = MarksyFormat.percent(v, 0, signed = false)

    fun likely(b: ScorecardBodyDto): Pair<Int, Int>? {
        val low = b.trust.wilsonLowerBound ?: return null
        val high = wilsonUpper(b.counts.successful, b.counts.completed) ?: return null
        return whole(low) to whole(high)
    }

    fun factors(t: ScorecardTrustDto, floor: String = "hit floor"): String? {
        if (t.trustScore == null) return null
        val wilson = t.wilsonLowerBound ?: return null
        val quality = t.returnQuality ?: return null
        return "${whole(wilson)}% $floor × ${MarksyFormat.number(returnFactor(quality), 2)} return factor"
    }

    fun scoreWhy(t: ScorecardTrustDto, engine: Boolean = false): String = factors(t, "hit-rate floor")
        ?.let { "Score = $it. " + if (engine) "The floor is the low end of the likely hit rate, from Marksy's own tips only; external sources never count here." else "The floor is the low end of the likely hit rate, so few tips can’t score high." }
        ?: if (t.minimumCompleted > 0) "A score needs ${t.minimumCompleted} closed tips; ${t.completed} so far." else "Not scored yet."

    /** The "Why?" sheet: what the score measures, the sum with this source's numbers, what it rests on and what it misses. */
    fun why(b: ScorecardBodyDto, engine: Boolean = false): List<Pair<String, String>> {
        val t = b.trust
        val c = b.counts
        val who = if (engine) "Marksy's own picks" else "this source's tips"
        val measures = "How often $who reached the target before the stop, marked down when losses outweigh gains." +
            if (engine) " Tips from other sources never count here." else ""
        val low = t.wilsonLowerBound
        val quality = t.returnQuality
        val range = likely(b)
        val sum = if (t.trustScore == null || low == null || quality == null) {
            "No score yet. A score needs ${t.minimumCompleted} closed tips and this source has ${t.completed}."
        } else listOfNotNull(
            "${c.successful} of ${c.completed} closed tips ${if (c.exited > 0) "were hits" else "hit their target"}: ${whole(c.successful.toDouble() / c.completed.coerceAtLeast(1))}%." +
                (range?.let { (l, h) -> " From that many tips the true rate is likely $l–$h%, and the score uses the low end, $l%." } ?: ""),
            "Gains are ${whole(quality)}% of all gains and losses added up, which gives a return factor of ${MarksyFormat.number(returnFactor(quality), 2)} (0.5 + half of ${MarksyFormat.number(quality, 2)}).",
            "${whole(low)}% × ${MarksyFormat.number(returnFactor(quality), 2)} = ${t.trustScore} out of 100."
        ).joinToString("\n")
        fun parts(vararg p: Pair<Int, String>) = p.filter { it.first > 0 }.joinToString(", ") { "${it.first} ${it.second}" }
        // The server's exited counts closed tips of any outcome (a gain is a hit), so it is a share, never a fourth kind.
        val closed = if (c.exited > 0) parts(c.successful to if (c.successful == 1) "hit" else "hits", c.failed to if (c.failed == 1) "miss" else "misses", c.expired to "ran out of time")
            else parts(c.successful to "hit target", c.failed to "hit stop", c.expired to "ran out of time")
        val early = when {
            c.exited <= 0 -> ""
            c.exited == c.completed && c.completed > 1 -> " All ${c.exited} were closed early by the source: a gain counts as a hit, a loss as a miss."
            else -> " ${c.exited} of them ${if (c.exited == 1) "was" else "were"} closed early by the source: a gain counts as a hit, a loss as a miss."
        }
        val left = parts(c.invalidated to "voided", c.unscorable to "could not be scored", c.dataUnresolved to "missing price data", c.open to "still open")
        val rests = "${c.completed} closed tips" + (if (closed.isEmpty()) "." else ": $closed.") + early + if (left.isEmpty()) "" else " Left out: $left."
        val blind = "Returns ignore trading costs and how the whole market moved. A hit means the source's own target was reached, so small targets are easier to hit. It is a record of the past, not a forecast."
        return listOf("WHAT IT MEASURES" to measures, "THE SUM" to sum, "WHAT IT RESTS ON" to rests, "WHAT IT DOES NOT TELL YOU" to blind)
    }

    /** The server's return realization (closed tips' returns added up ÷ what their targets promised) as rupees per ₹100 promised. */
    fun promised(b: ScorecardBodyDto): Promised? = b.performance.returnRealizationPct?.takeIf { it.isFinite() }?.roundToInt()?.let { r ->
        Promised(abs(r), r >= 0, "For every ₹100 the targets promised, tips ${if (r >= 0) "made" else "lost"} ₹${abs(r)}.")
    }

    private val bySort: Map<TrustSort, Comparator<EntityScorecardDto>> = mapOf(
        TrustSort.TRUST to compareByDescending(nullsFirst()) { it.body.trust.trustScore },
        TrustSort.HIT_RATE to compareByDescending(nullsFirst()) { it.body.performance.hitRatePct },
        TrustSort.TIPS to compareByDescending { it.body.counts.completed },
        TrustSort.RETURN to compareByDescending(nullsFirst()) { it.body.performance.avgActualReturn }
    )

    fun sorted(items: List<EntityScorecardDto>, sort: TrustSort): List<EntityScorecardDto> =
        items.sortedWith(bySort.getValue(sort).thenByDescending { it.body.counts.completed }.thenBy { it.name })

    fun split(items: List<EntityScorecardDto>): TrustSplit {
        val (scored, unscored) = items.partition { it.body.trust.trustScore != null }
        return TrustSplit(scored, unscored.sortedWith(compareByDescending<EntityScorecardDto> { it.body.counts.completed }.thenByDescending { it.body.counts.open }))
    }

    /** An unscored source's way to a score: closed share of the server's minimum, and its words. */
    fun progress(b: ScorecardBodyDto): Pair<Float, String> {
        val done = b.counts.completed
        val need = b.trust.minimumCompleted
        val open = " · ${b.counts.open} open"
        return if (need > 0) (done.toFloat() / need).coerceIn(0f, 1f) to "$done of $need closed$open" else 0f to "$done closed$open"
    }

    fun closedLine(b: ScorecardBodyDto): String =
        "${b.counts.completed} closed" + (b.performance.hitRatePct?.let { " · ${pct(it)} hit" } ?: "")

    fun horizonLabel(name: String): String = HorizonBucket.entries.firstOrNull { it.name == name }?.label ?: name

    /** Only horizons with as many closed tips as a score needs compete, so two lucky tips never win. */
    fun bestHorizon(byHorizon: List<HorizonHitDto>, minimum: Int): String? = byHorizon
        .filter { it.hitRatePct != null && it.completed > 0 && it.completed >= minimum }
        .maxWithOrNull(compareBy<HorizonHitDto> { it.hitRatePct }.thenBy { it.completed })
        ?.let { "${horizonLabel(it.horizon)} · ${pct(it.hitRatePct!!)}" }

    /** One callers read serves two tabs: engines, and everyone else as finfluencers; Marksy's channel lives in the compare strip. */
    fun members(entity: ScorecardEntity, items: List<EntityScorecardDto>): List<EntityScorecardDto> = when (entity) {
        ScorecardEntity.CHANNEL -> items.filterNot { it == marksyChannel(items) }
        ScorecardEntity.CALLER -> items.filterNot(ScorecardSources::isEngine)
        ScorecardEntity.ENGINE -> items.filter(ScorecardSources::isEngine)
    }

    fun state(entity: ScorecardEntity, channels: MarketDataState<EntityScorecardListDto>, callers: MarketDataState<EntityScorecardListDto>) =
        if (entity == ScorecardEntity.CHANNEL) channels else callers

    /** Null until the tab's list has loaded, so a count never shows a partial number. */
    fun count(entity: ScorecardEntity, channels: MarketDataState<EntityScorecardListDto>, callers: MarketDataState<EntityScorecardListDto>): Int? =
        when (val s = state(entity, channels, callers)) {
            is MarketDataState.Loaded -> members(entity, s.value.items).size
            MarketDataState.Empty -> 0
            else -> null
        }

    fun marksyChannel(channels: List<EntityScorecardDto>): EntityScorecardDto? =
        channels.firstOrNull { it.entity == ScorecardEntity.CHANNEL.param && ScorecardSources.chip(it) == "Engine" }

    private val PERIODS = listOf(
        ScorecardPeriod.LIFETIME to "Lifetime", ScorecardPeriod.LAST_30_DAYS to "30 days", ScorecardPeriod.LAST_7_DAYS to "7 days",
        ScorecardPeriod.THIS_MONTH to "This month"
    )

    /** The four periods on one row, plus the chosen custom range (set from the filter button) while it is chosen. */
    fun periodPills(query: ScorecardQuery): List<Pair<ScorecardPeriod, String>> =
        if (PERIODS.any { it.first == query.period }) PERIODS else PERIODS + (query.period to query.copy(horizon = null).label())
}
