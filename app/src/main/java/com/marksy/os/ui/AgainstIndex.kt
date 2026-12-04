package com.marksy.os.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.marksy.os.MarksyFormat
import com.marksy.os.market.AgainstIndexCopy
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
    MarksyCard { AgainstIndexBlock(state, caption) }
}

/** The verdict pill, this source beside the Nifty 50 as two bars on one scale, and how many beat it; the caveats sit behind "i". */
@Composable
internal fun AgainstIndexBlock(state: MarketDataState<SourceAgainstIndexDto>, caption: String) {
    val a = when (state) {
        is MarketDataState.Loaded -> state.value
        is MarketDataState.Stale -> state.value
        else -> null
    }
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        MarksyInfoCaption(caption, open, if (a != null) { { open = !open } } else null) {
            a?.let(SheetVisuals::indexVerdict)?.let { VerdictPill(it, small = true) }
        }
        when (state) {
            MarketDataState.Loading -> MarksyInlineLoader("Checking against the index…")
            is MarketDataState.Error -> Text(state.message, color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            else -> a?.let { AgainstIndexBars(it) }
        }
        if (open && a != null) MarksyInfoNote(SheetVisuals.indexNotes(a).map { null to it })
    }
}

/** Every figure grey below the server's minimum, so no average reads as a win or a loss. */
@Composable
private fun AgainstIndexBars(a: SourceAgainstIndexDto) {
    fun pct(v: BigDecimal?) = v?.let { AgainstIndexCopy.percent(it) } ?: "—"
    val scale = SheetVisuals.bars(listOf(a.avgReturnAfterCosts?.toDouble(), a.avgIndexReturn?.toDouble()))
    ComparisonBar(
        "This source", pct(a.avgReturnAfterCosts), scale.shares[0], a.toneOf(a.avgReturnAfterCosts).color(), scale.diverging,
        description = "This source: ${pct(a.avgReturnAfterCosts)} a tip after costs"
    )
    ComparisonBar(
        AgainstIndexCopy.INDEX, pct(a.avgIndexReturn), scale.shares[1], a.toneOf(a.avgIndexReturn).color(), scale.diverging,
        description = "${AgainstIndexCopy.INDEX} over the same days: ${pct(a.avgIndexReturn)}"
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Beat the index", color = MarksyTheme.TextSecondary, style = MarksyType.Small, modifier = Modifier.weight(1f))
        Text(
            "${a.beatIndex} of ${a.measured}" + (a.beatIndexPct?.let { " · ${MarksyFormat.percent(it.toDouble(), 0, signed = false)}" } ?: ""),
            color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1
        )
    }
}
