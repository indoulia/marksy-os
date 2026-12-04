package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Insights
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
                items(conversation.size) { i -> AskAnswerView(conversation[i], onOpen) }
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

@Composable
private fun AskAnswerView(exchange: TradingAsk.Exchange, onOpen: (TradingAsk.Open) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        Text(
            exchange.question, color = MarksyTheme.OnAccent, style = MarksyType.Body, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.End).widthIn(max = MarksySize.BubbleWidth).clip(MarksyShape.BubbleOut)
                .background(MarksyTheme.PrimaryEmerald).padding(horizontal = MarksySpace.CardPadding, vertical = MarksySpace.Gap)
        )
        Column(
            Modifier.fillMaxWidth().clip(MarksyShape.BubbleIn).background(MarksyTheme.Surface)
                .border(MarksySpace.Border, MarksyTheme.BorderGlow, MarksyShape.BubbleIn).padding(MarksySpace.CardPadding),
            verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)
        ) {
            val answer = exchange.answer
            if (answer == null) MarksyInlineLoader("Checking Marksy's data…") else {
                Text(answer.text, color = MarksyTheme.TextPrimary, style = MarksyType.Body)
                answer.rows.forEach { row -> AnswerRow(row, onOpen) }
                answer.link?.let { link -> Pill(link.label) { onOpen(link.open) } }
                answer.basis?.let { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Caption) }
            }
        }
    }
}

@Composable
private fun AnswerRow(row: TradingAsk.Row, onOpen: (TradingAsk.Open) -> Unit) {
    val open = row.open
    Row(
        Modifier.fillMaxWidth().clip(MarksyShape.Chip).background(MarksyTheme.SurfaceRaised)
            .let { m -> if (open != null) m.clickable { onOpen(open) } else m }
            .padding(horizontal = MarksySpace.ListGap, vertical = MarksySpace.Inner),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.title, color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.body, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (row.meta.isNotEmpty()) Text(row.meta, color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (open != null) Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
    }
}
