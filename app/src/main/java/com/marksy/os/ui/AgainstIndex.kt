package com.marksy.os.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.marksy.os.MarksyFormat
import com.marksy.os.market.AgainstIndexCopy
import com.marksy.os.market.AgainstIndexVerdict
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.ScorecardQuery
import com.marksy.os.market.ScorecardSource
import com.marksy.os.market.SourceAgainstIndexDto
import java.math.BigDecimal

/** A source's read against the index, fetched once when the screen or sheet showing it opens. */
@Composable
internal fun rememberSourceAgainstIndex(repository: MarketIntelligenceRepository, source: ScorecardSource, query: ScorecardQuery): MarketDataState<SourceAgainstIndexDto> {
    val state by produceState<MarketDataState<SourceAgainstIndexDto>>(MarketDataState.Loading, source, query) { value = repository.sourceAgainstIndex(source, query) }
    return state
}

/** Nothing to show when signed out or not asked, so the page's own sign-in state speaks for it and no empty card is left. */
internal fun MarketDataState<SourceAgainstIndexDto>?.shown(): Boolean = this != null && this != MarketDataState.Unavailable && this != MarketDataState.Empty

@Composable
internal fun AgainstIndexCard(state: MarketDataState<SourceAgainstIndexDto>?, caption: String = "AGAINST THE INDEX") {
    if (state == null || !state.shown()) return
    MarksyCard {
        Text(caption, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel, maxLines = 1)
        AgainstIndexLines(state)
    }
}

@Composable
internal fun AgainstIndexLines(state: MarketDataState<SourceAgainstIndexDto>) {
    when (state) {
        MarketDataState.Loading -> MarksyInlineLoader("Checking against the index…")
        is MarketDataState.Error -> Text(state.message, color = MarksyTheme.TextSecondary, style = MarksyType.Small)
        is MarketDataState.Loaded -> AgainstIndexFigures(state.value)
        is MarketDataState.Stale -> AgainstIndexFigures(state.value)
        else -> Unit
    }
}

/** After costs, the index over the same days, the edge and how many beat it; every figure grey below the server's minimum. */
@Composable
private fun AgainstIndexFigures(a: SourceAgainstIndexDto) {
    fun perTip(v: BigDecimal?) = v?.let { "${AgainstIndexCopy.percent(it)} a tip" } ?: "—"
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        if (!a.enoughTips) Text(AgainstIndexCopy.tooFew(a), color = MarksyTheme.Warning, style = MarksyType.Small)
        Kv("After costs", perTip(a.avgReturnAfterCosts), a.toneOf(a.avgReturnAfterCosts).color())
        Kv("${AgainstIndexCopy.INDEX}, same days", perTip(a.avgIndexReturn), a.toneOf(a.avgIndexReturn).color())
        Kv("Edge over the index", perTip(a.avgEdgeOverIndex), a.toneOf(a.avgEdgeOverIndex).color())
        val range = AgainstIndexCopy.edgeRange(a)
        val verdict = a.verdict()
        if (range != null || verdict != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(range.orEmpty(), color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, modifier = Modifier.weight(1f))
            verdict?.let { VerdictBadge(it) }
        }
        Kv("Beat the index", "${a.beatIndex} of ${a.measured}" + (a.beatIndexPct?.let { " · ${MarksyFormat.percent(it.toDouble(), 0, signed = false)}" } ?: ""))
        Text(
            "${AgainstIndexCopy.counts(a)} · ${AgainstIndexCopy.percent(a.costRoundTrip, signed = false)} costs taken off each tip",
            color = MarksyTheme.TextMuted, style = MarksyType.Meta
        )
        Text(AgainstIndexCopy.BESIDE_TRUST, color = MarksyTheme.TextMuted, style = MarksyType.Caption)
    }
}

@Composable
private fun VerdictBadge(v: AgainstIndexVerdict) = when (v) {
    AgainstIndexVerdict.AHEAD -> MarksyBadge(v.label, MarksyTheme.Positive, MarksyTheme.BadgeTradingBg)
    AgainstIndexVerdict.BEHIND -> MarksyBadge(v.label, MarksyTheme.Negative, MarksyTheme.BadgeUrgentBg)
    AgainstIndexVerdict.NO_EDGE -> MarksyBadge(v.label, MarksyTheme.TextSecondary, MarksyTheme.Track)
}
