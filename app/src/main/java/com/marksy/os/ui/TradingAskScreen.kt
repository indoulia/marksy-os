package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.MarksyFormat
import com.marksy.os.ask.TradingAsk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// One per TradingAsk.Prompts entry, in order.
private val promptIcons = listOf(
    Icons.Default.TrendingUp, Icons.Default.Today, Icons.Default.BarChart, Icons.Default.VerifiedUser,
    Icons.Default.ShowChart, Icons.Default.AccountBalanceWallet, Icons.Default.Insights, Icons.Default.HelpOutline
)

/** Trading-only Ask: typed or suggested questions, answered by [TradingAsk] from Marksy's trading data. No voice. */
@Composable
internal fun TradingAskScreen(
    padding: PaddingValues,
    data: TradingAsk.Data,
    // Hoisted so the conversation survives opening a stock and coming back.
    conversation: SnapshotStateList<TradingAsk.Exchange>,
    onOpen: (TradingAsk.Open) -> Unit
) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    // A question still being read when the page closed lost its reader; drop it rather than wait forever.
    LaunchedEffect(Unit) { conversation.removeAll { it.answer == null } }
    LaunchedEffect(conversation.size) { if (conversation.isNotEmpty()) listState.animateScrollToItem(conversation.size) }

    fun ask(question: String) {
        val clean = question.trim()
        if (clean.isEmpty()) return
        input = ""
        conversation += TradingAsk.Exchange(clean, null)
        val index = conversation.lastIndex
        scope.launch {
            val answer = try {
                TradingAsk.answer(clean, data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TradingAsk.Answer("I couldn't read Marksy's data just now. Try again in a moment.")
            }
            if (index < conversation.size) conversation[index] = TradingAsk.Exchange(clean, answer)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MarksyTheme.Background)
            .padding(padding)
            // The bottom bar's padding sits under the keyboard; without this it's added on top as a black gap.
            .consumeWindowInsets(padding)
            .imePadding()
    ) {
        MarksyList(Modifier.weight(1f), state = listState, bottom = MarksySpace.ListGap) {
            item { Greeting(compact = conversation.isNotEmpty(), subtitle = "Ask about your tips, sources, portfolio or the market. I report what Marksy has measured, not advice.") }
            if (conversation.isEmpty()) {
                items(TradingAsk.Prompts.size) { i ->
                    val prompt = TradingAsk.Prompts[i]
                    MarksyCard(onClick = { ask(prompt) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(promptIcons[i], contentDescription = null, tint = MarksyTheme.PrimaryEmerald, modifier = Modifier.size(MarksySize.Icon))
                            Spacer(Modifier.width(MarksySpace.Gap))
                            Text(prompt, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
                        }
                    }
                }
            } else {
                items(conversation.size) { i -> AskAnswerView(conversation[i], onOpen, ::ask) }
            }
        }
        if (conversation.isNotEmpty()) Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Gutter, vertical = MarksySpace.Inner),
            horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)
        ) {
            TradingAsk.Prompts.forEach { prompt -> Pill(prompt) { ask(prompt) } }
        }
        Row(
            Modifier.fillMaxWidth().background(MarksyTheme.Surface).padding(horizontal = MarksySpace.CardPadding, vertical = MarksySpace.Gap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MarksySearchField(
                input, { input = it.take(200) }, "Ask about your tips or the market…", Modifier.weight(1f),
                onSubmit = { ask(input) }, lifted = false, autoFocus = false,
                trailing = if (input.isNotBlank()) { { MarksyIconButton(Icons.AutoMirrored.Filled.Send, "Send", { ask(input) }) } } else null
            )
        }
    }
}

// Owner 2026-12-05: one short line, then figures as pills, comparisons as bars and compact rows; longer words only behind the "i".
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskAnswerView(exchange: TradingAsk.Exchange, onOpen: (TradingAsk.Open) -> Unit, onAsk: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        Text(
            exchange.question, color = MarksyTheme.OnAccent, style = MarksyType.Body, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.End).widthIn(max = MarksySize.BubbleWidth).clip(MarksyShape.BubbleOut)
                .background(MarksyTheme.PrimaryEmerald).padding(horizontal = MarksySpace.CardPadding, vertical = MarksySpace.Gap)
        )
        Column(
            Modifier.fillMaxWidth().clip(MarksyShape.BubbleIn).background(MarksyTheme.Surface)
                .border(MarksySpace.Border, MarksyTheme.BorderGlow, MarksyShape.BubbleIn).padding(MarksySpace.CardPadding),
            verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
        ) {
            val answer = exchange.answer
            if (answer == null) MarksyInlineLoader("Checking Marksy's data…") else {
                var noteOpen by remember(exchange) { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    answer.status?.let { StatusBadge(it) }
                    answer.symbol?.let { s -> SymbolChip(s) { onOpen(TradingAsk.Open.Stock(s)) } }
                    Text(
                        answer.text, color = MarksyTheme.TextPrimary, style = MarksyType.Body, modifier = Modifier.weight(1f),
                        fontWeight = if (answer.status != null) FontWeight.Medium else null
                    )
                    if (answer.note != null) MarksyInfoButton(noteOpen, { noteOpen = !noteOpen }, "this answer")
                }
                answer.note?.takeIf { noteOpen }?.let { MarksyInfoNote(listOf(null to it)) }
                if (answer.metrics.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                    answer.metrics.forEach { MetricPill(it) }
                }
                answer.outcomes?.takeIf { it.successful + it.failed + it.expired > 0 }?.let { SplitBar(SheetVisuals.outcomeSplit(it)) }
                if (answer.bars.isNotEmpty()) AnswerBars(answer, onOpen)
                if (answer.rows.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) { answer.rows.forEach { row -> AnswerRow(row, onOpen) } }
                if (answer.followUps.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                    answer.followUps.forEach { q -> Pill(q, compact = true) { onAsk(q) } }
                }
                if (answer.retry || answer.link != null) Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                    if (answer.retry) Pill("Try again", leading = {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = MarksyTheme.PrimaryEmerald, modifier = Modifier.size(MarksySize.IconSmall))
                    }) { onAsk(exchange.question) }
                    answer.link?.let { link -> Pill(link.label) { onOpen(link.open) } }
                }
                answer.basis?.let { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Caption) }
            }
        }
    }
}

/** A round icon that says what kind of empty answer this is, so the line beside it can stay short. */
@Composable
private fun StatusBadge(status: TradingAsk.Status) {
    val (icon, tint) = when (status) {
        TradingAsk.Status.EMPTY -> Icons.Default.Inbox to MarksyTheme.TextSecondary
        TradingAsk.Status.PROBLEM -> Icons.Default.CloudOff to MarksyTheme.Warning
        TradingAsk.Status.SIGN_IN -> Icons.Default.Login to MarksyTheme.Info
        TradingAsk.Status.LIMIT -> Icons.Default.EventBusy to MarksyTheme.TextSecondary
        TradingAsk.Status.NOT_FOUND -> Icons.Default.SearchOff to MarksyTheme.TextSecondary
        TradingAsk.Status.ADVICE -> Icons.Default.Shield to MarksyTheme.Info
        TradingAsk.Status.GUIDE -> Icons.Default.AutoAwesome to MarksyTheme.PrimaryEmerald
    }
    Box(Modifier.size(MarksySize.Avatar).clip(CircleShape).background(MarksyTheme.SurfaceHigh), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(MarksySize.Icon))
    }
}

/** A stock symbol as a chip; the stock page opens on tap when [onClick] is set. */
@Composable
private fun SymbolChip(symbol: String, onClick: (() -> Unit)? = null) {
    MarksyChip(MarksyTheme.BadgeTradingBg, onClick = onClick, onClickLabel = onClick?.let { "Open $symbol" }) {
        Text(symbol, color = MarksyTheme.PrimaryEmerald, style = MarksyType.Meta, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MetricPill(m: TradingAsk.Metric) {
    val color = if (m.tone == TrackTone.NEUTRAL) MarksyTheme.TextPrimary else trackColor(m.tone)
    MarksyChip(MarksyTheme.SurfaceHigh) {
        Text(m.label, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(MarksySpace.Tight))
        m.up?.let { up ->
            Icon(if (up) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown, contentDescription = null, tint = color, modifier = Modifier.size(MarksySize.IconSmall))
            Spacer(Modifier.width(MarksySpace.Hair))
        }
        Text(m.value, color = color, style = MarksyType.Meta, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun AnswerBars(answer: TradingAsk.Answer, onOpen: (TradingAsk.Open) -> Unit) {
    val scale = remember(answer.bars, answer.barMax) { SheetVisuals.bars(answer.bars.map { it.value }, answer.barMax) }
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Tight)) {
        answer.bars.forEachIndexed { i, b ->
            val open = b.open
            ComparisonBar(
                b.label, b.text, scale.shares[i], trackColor(b.tone), scale.diverging,
                if (open != null) Modifier.clickable(onClickLabel = "Open ${b.label}") { onOpen(open) } else Modifier
            )
        }
    }
}

@Composable
private fun AnswerRow(row: TradingAsk.Row, onOpen: (TradingAsk.Open) -> Unit) {
    val open = row.open
    Column(
        Modifier.fillMaxWidth().clip(MarksyShape.Chip).background(MarksyTheme.SurfaceRaised)
            .let { m -> if (open != null) m.clickable { onOpen(open) } else m }
            .padding(horizontal = MarksySpace.ListGap, vertical = MarksySpace.Inner),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            row.tag?.let { MarksyBadge(it, MarksyTheme.TextSecondary, MarksyTheme.SurfaceHigh) }
            val by = row.by?.takeIf { it.isNotBlank() }
            if (open is TradingAsk.Open.Stock) SymbolChip(row.title)
            // Owner 2026-12-05: a strategy's name is never cut; without a "by" beside it, it takes the row and wraps.
            else Text(
                row.title, color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.Medium,
                maxLines = if (by == null) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = by == null)
            )
            if (by != null) Text(by, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            else if (open is TradingAsk.Open.Stock) Spacer(Modifier.weight(1f))
            row.value?.let { v ->
                val signed = v.startsWith("+") || v.startsWith("-") || v.startsWith(MarksyFormat.MINUS)
                VerdictPill(v, row.tone, up = if (!signed) null else when (row.tone) { TrackTone.POSITIVE -> true; TrackTone.NEGATIVE -> false; else -> null }, small = true)
            }
            if (open != null && open !is TradingAsk.Open.Stock) Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
        }
        if (row.body.isNotEmpty()) Text(row.body, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (row.meta.isNotEmpty()) Text(row.meta, color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
