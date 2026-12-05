package com.marksy.os.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.data.MarksyContainer
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.ScreenDetailDto
import com.marksy.os.market.ScreensDto
import com.marksy.os.market.SectorStrengthDto
import com.marksy.os.market.SectorStrengthRowDto
import com.marksy.os.market.SymbolScreensDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

/** Overview: each sector against the Nifty 50 over a month on a centred bar; folded to both ends, a tap shows a sector's own moves. */
@Composable
internal fun SectorStrengthCard(data: SectorStrengthDto) {
    var info by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val bars = remember(data) { SectorBoard.bars(data.sectors) }
    MarksyCard {
        MarksyInfoCaption(SectorBoard.caption(data.asOf), info, { info = !info }) {
            if (bars.size > SectorBoard.EACH_END * 2) Pill(if (all) "Fewer" else "All ${bars.size}", compact = true) { all = !all }
        }
        if (info) MarksyInfoNote(SectorBoard.notes())
        Column {
            SectorBoard.visible(bars, all).forEachIndexed { i, b ->
                if (i > 0) MarksyDivider()
                key(b.row.name) { SectorRow(b, open == b.row.name) { open = if (open == b.row.name) null else b.row.name } }
            }
        }
        data.benchmark?.let { PeriodStrip(it, SectorBoard.benchmarkLabel(it.name)) }
    }
}

@Composable
private fun SectorRow(b: SectorBar, open: Boolean, onToggle: () -> Unit) {
    val tint = trackColor(SectorBoard.tone(b.row.monthVsNiftyPct))
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide its moves" else "Show its moves", onClick = onToggle).padding(vertical = MarksySpace.Inner),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)
    ) {
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = SectorBoard.spoken(b.row) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
        ) {
            Text(
                b.row.name, color = if (open) MarksyTheme.PrimaryEmerald else MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            CentredBar(b.share, tint, Modifier.width(MarksySize.ProgressWidth).height(MarksySize.BarWide))
            Text(
                SectorBoard.value(b.row.monthVsNiftyPct), color = tint, style = MarksyType.Small, fontWeight = FontWeight.SemiBold, maxLines = 1,
                textAlign = TextAlign.End, modifier = Modifier.widthIn(min = MarksySize.ColumnValue)
            )
        }
        if (open) PeriodStrip(b.row)
    }
}

/** A row's own moves over 1D, 1W, 1M and 3M as up/down badges, like the watchlist's six-day strip. */
@Composable
private fun PeriodStrip(row: SectorStrengthRowDto, label: String? = null) {
    val periods = SectorBoard.periods(row)
    val spoken = (label?.let { "$it: " } ?: "") + periods.joinToString { (p, v) -> SectorBoard.badge(p, v) }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Tight)
    ) {
        label?.let { Text(it, color = MarksyTheme.TextMuted, style = MarksyType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)) }
        periods.forEach { (p, v) ->
            val tone = when (SectorBoard.tone(v)) { TrackTone.POSITIVE -> MarksySource.TRADING; TrackTone.NEGATIVE -> MarksySource.URGENT; else -> MarksySource.OTHER }
            MarksyBadge(SectorBoard.badge(p, v), tone.accent, tone.background)
        }
    }
}

/** Grows right of the centre line for a positive [share], left for a negative one. */
@Composable
private fun CentredBar(share: Float, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.height / 2
        val zero = size.width / 2
        drawRoundRect(MarksyTheme.SurfaceHigh, cornerRadius = CornerRadius(r))
        val length = zero * abs(share)
        if (length > 0f) {
            drawRoundRect(color, Offset(if (share < 0) zero - length else zero, 0f), Size(length, size.height), CornerRadius(r))
            minOf(r, length).let { sq -> drawRect(color, Offset(if (share < 0) zero - sq else zero, 0f), Size(sq, size.height)) }
        }
        drawLine(MarksyTheme.TextMuted, Offset(zero, 0f), Offset(zero, size.height), MarksyDraw.Hairline.toPx())
    }
}

/** A screen a stock page asked Watchlist & Screens to open; taken once the screens load there. */
internal object ScreenRequest {
    val id = MutableStateFlow<String?>(null)
}

/** The screens once loaded (null hides the block), the open one, and how to change it. */
internal class ScreensState(val screens: ScreensDto?, val open: String?, val onOpen: (String?) -> Unit)

/** [at] is the screens item's index in [list], scrolled to when a stock page asks for a screen. */
@Composable
internal fun rememberScreens(list: LazyListState, at: Int): ScreensState {
    val context = LocalContext.current.applicationContext
    val screens by produceState<ScreensDto?>(null) { value = (MarksyContainer.marketIntelligence(context).screens() as? MarketDataState.Loaded)?.value }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val asked by ScreenRequest.id.collectAsState()
    LaunchedEffect(asked, screens) {
        val id = asked ?: return@LaunchedEffect
        val s = screens ?: return@LaunchedEffect
        ScreenRequest.id.value = null
        if (s.screens.any { it.id == id }) {
            open = id
            list.animateScrollToItem(at)
        }
    }
    return ScreensState(screens, open) { open = it }
}

internal fun LazyListScope.screensItem(state: ScreensState, onOpenStock: (String) -> Unit) {
    val screens = state.screens ?: return
    item(key = "screens") { ScreensBlock(screens, state.open, state.onOpen, onOpenStock) }
}

@Composable
private fun ScreensBlock(screens: ScreensDto, open: String?, onOpen: (String?) -> Unit, onOpenStock: (String) -> Unit) {
    var info by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        MarksyInfoCaption(ScreenBoard.CAPTION, info, { info = !info })
        if (info) MarksyInfoNote(ScreenBoard.notes(screens))
        MarksyGroupCard {
            screens.screens.forEachIndexed { i, s ->
                if (i > 0) MarksyDivider()
                key(s.id) {
                    val on = s.id == open
                    Row(
                        Modifier.marksyRow(onClick = { onOpen(if (on) null else s.id) }, onClickLabel = if (on) "Close ${s.name}" else "Open ${s.name}"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
                            Text(s.name, color = if (on) MarksyTheme.PrimaryEmerald else MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(ScreenBoard.line(s, screens.asOf), color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            Icons.Default.ChevronRight, contentDescription = null, tint = if (on) MarksyTheme.PrimaryEmerald else MarksyTheme.TextSecondary,
                            modifier = Modifier.size(MarksySize.Icon).rotate(if (on) 90f else 0f)
                        )
                    }
                    if (on) ScreenMatches(s.id, onOpenStock)
                }
            }
        }
        if (screens.disclaimer.isNotBlank()) Text(screens.disclaimer, color = MarksyTheme.TextMuted, style = MarksyType.Caption)
    }
}

/** An open screen's newest matches; loaded only when opened, and nothing at all if that fails. */
@Composable
private fun ScreenMatches(id: String, onOpenStock: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val state by produceState<MarketDataState<ScreenDetailDto>>(MarketDataState.Loading, id) {
        value = MarketDataState.Loading
        value = MarksyContainer.marketIntelligence(context).screen(id)
    }
    when (val s = state) {
        MarketDataState.Loading -> MarksyInlineLoader("Loading matches…", Modifier.padding(bottom = MarksySpace.Gap))
        is MarketDataState.Loaded -> Column(
            Modifier.fillMaxWidth().padding(bottom = MarksySpace.Gap).clip(MarksyShape.Chip).background(MarksyTheme.SurfaceRaised)
                .padding(horizontal = MarksySpace.ListGap, vertical = MarksySpace.Tight)
        ) {
            val matches = s.value.matches
            var all by rememberSaveable(id) { mutableStateOf(false) }
            matches.take(ScreenBoard.shown(matches.size, all)).forEachIndexed { i, m ->
                if (i > 0) MarksyDivider()
                Row(
                    Modifier.marksyRow(onClick = { onOpenStock(m.symbol) }, onClickLabel = "Open ${m.symbol}"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)
                ) {
                    Text(m.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(ScreenBoard.matched(m.matchedOn), color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        ScreenBoard.move(m.moveSinceMatchedPct), color = trackColor(SectorBoard.tone(m.moveSinceMatchedPct)), style = MarksyType.Small,
                        fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.End
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = MarksySpace.Tight), verticalAlignment = Alignment.CenterVertically) {
                Text(ScreenBoard.shownLine(matches.size, all), color = MarksyTheme.TextMuted, style = MarksyType.Caption, modifier = Modifier.weight(1f))
                ScreenBoard.toggle(matches.size, all)?.let { label ->
                    Text(
                        label, color = MarksyTheme.PrimaryEmerald, style = MarksyType.Meta, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.clip(MarksyShape.Chip).clickable(role = Role.Button) { all = !all }.padding(vertical = MarksySpace.Tight)
                    )
                }
            }
        }
        else -> Unit
    }
}

/** The stock page's screens it matched in the last ten sessions; a pill opens that screen on Watchlist & Screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InScreensCard(s: SymbolScreensDto, onOpenScreen: ((String) -> Unit)?) {
    MarksyCard {
        MarksyCardHeader("In screens", trailing = { Text(ScreenBoard.inScreensNote(s.asOf), color = MarksyTheme.TextMuted, style = MarksyType.Caption) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            s.screens.forEach { sc -> Pill(ScreenBoard.pill(sc), compact = true, enabled = onOpenScreen != null) { onOpenScreen?.invoke(sc.id) } }
        }
    }
}
