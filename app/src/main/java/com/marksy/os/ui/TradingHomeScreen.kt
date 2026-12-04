package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.gateway.MarketState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.upstox.UpstoxLiveState
import java.time.LocalDate
import java.time.ZoneId

internal object TradingHome {
    private const val EDGE = 0.15f
    // Yours, followed and Marksy's (Trading's "All"); Ask counts only yours and says so.
    const val TITLE = "All open tips"

    /** Bought open tips as symbol to position between stop (0) and target (1). */
    fun positions(cards: List<TipCardModel>): List<Pair<String, Float>> = cards.mapNotNull { m ->
        val t = m.track?.takeIf { it.bought } ?: return@mapNotNull null
        t.current?.let(t::at)?.let { m.symbol to it }
    }

    fun nearTarget(at: List<Pair<String, Float>>): String = line("target", at.filter { it.second >= 1f - EDGE })
    fun nearStop(at: List<Pair<String, Float>>): String = line("stop", at.filter { it.second <= EDGE })

    private fun line(end: String, near: List<Pair<String, Float>>): String {
        if (near.isEmpty()) return "None near $end"
        val names = near.take(2).joinToString(", ") { it.first } + if (near.size > 2) " +${near.size - 2}" else ""
        return "${near.size} near $end · $names"
    }
}

/** The trading-only Home: where the open tips stand, the market, and the pages off the bottom bar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TradingHomeScreen(
    repository: MarketIntelligenceRepository?, market: MarketState, liveIndices: UpstoxLiveState, padding: PaddingValues,
    onOpenTrading: () -> Unit, onOpenMarket: () -> Unit, onOpenCaptured: () -> Unit, onOpenIpos: () -> Unit, onOpenSettings: () -> Unit,
    onOpenPractice: () -> Unit, onOpenStrategies: () -> Unit = {}
) {
    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        item {
            MarksyCard(onClick = onOpenTrading, onClickLabel = "Open Trading") {
                MarksyCardHeader("${TradingHome.TITLE} ›")
                if (repository == null) Text("Sign in to your Marksy account in Settings to see your tips.", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
                else OpenTips(repository)
            }
        }
        item { MarketPulseCard(market, liveIndices, onOpen = onOpenMarket) }
        if (com.marksy.os.practice.PracticeMode.on && repository != null) item { PracticeHomeCard(repository, onOpenPractice) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                Pill("Strategies", onClick = onOpenStrategies)
                Pill("Captured tips", onClick = onOpenCaptured)
                Pill("IPOs", onClick = onOpenIpos)
                Pill("Settings", onClick = onOpenSettings)
            }
        }
    }
}

@Composable
private fun OpenTips(repository: MarketIntelligenceRepository) {
    // The Trading page's own loader, so this count is its Open count.
    val feed = remember(repository) { TradingFeed(repository) }
    LaunchedEffect(feed) { feed.load() }
    val symbols = remember(feed.myOpen.items, feed.marksyActive.items, feed.followingOpen.items) {
        (feed.myOpen.items.map { it.tip.symbol } + feed.marksyActive.items.map { it.symbol } + feed.followingOpen.items.map { it.tip.symbol }).distinct()
    }
    val quotes = rememberUpstoxQuotes(symbols)
    val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    val open = remember(feed.myOpen.items, feed.marksyActive.items, feed.followingOpen.items, feed.engine, quotes, today) {
        TradingLists.build(feed.myOpen.items, emptyList(), feed.marksyActive.items, emptyList(), feed.engine, quotes, today, feed.followingOpen.items, emptyList(), emptySet()).open
    }
    val lists = feed.openLists(OpenScope.ALL)
    OpenTipsLines(
        when {
            lists.any { it.failed } -> OpenTipsState.FAILED
            !feed.ready(lists) -> OpenTipsState.LOADING
            else -> OpenTipsState.READY
        },
        open
    )
}

internal enum class OpenTipsState { LOADING, FAILED, READY }

/** Every state fills the same two lines (count, then near target and stop), so the cards and pills below never move when tips arrive. */
@Composable
internal fun OpenTipsLines(state: OpenTipsState, open: List<TipCardModel>) {
    val ready = state == OpenTipsState.READY
    Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        Text(
            if (ready) open.size.toString() else "—", color = if (ready) MarksyTheme.TextPrimary else MarksyTheme.TextMuted, style = MarksyType.Display, maxLines = 1,
            modifier = Modifier.alignByBaseline()
        )
        val line = when {
            state == OpenTipsState.LOADING -> null
            state == OpenTipsState.FAILED -> "Tips could not be loaded. Open Trading to retry."
            open.isEmpty() -> "No open tips right now."
            else -> TradingLists.openSummary(open).line
        }
        if (line == null) MarksyInlineLoader("Loading tips…", Modifier.align(Alignment.CenterVertically))
        else Text(line, color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
    }
    val at = TradingHome.positions(open)
    Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        if (ready && open.isNotEmpty()) {
            Text(TradingHome.nearTarget(at), color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(TradingHome.nearStop(at), color = if (at.any { it.second <= 0.15f }) MarksyTheme.Negative else MarksyTheme.TextSecondary, style = MarksyType.Meta, fontWeight = FontWeight.SemiBold, maxLines = 1)
        } else Text(if (ready) "Tips you take or follow show here." else "", color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1)
    }
}
