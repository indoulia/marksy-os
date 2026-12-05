package com.marksy.os.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.EmptyState
import com.marksy.os.MarksyFormat
import com.marksy.os.market.FollowAmounts
import com.marksy.os.market.FollowControl
import com.marksy.os.market.MarketDataState
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.market.PaperDayDetailDto
import com.marksy.os.market.PaperDayDto
import com.marksy.os.market.PaperRecordDto
import com.marksy.os.market.PracticeAccountDto
import com.marksy.os.market.PracticeFollowDto
import com.marksy.os.market.StrategyCopy
import com.marksy.os.market.StrategyDetailDto
import com.marksy.os.market.StrategyDto
import com.marksy.os.market.StrategyResultsDto
import com.marksy.os.practice.PracticeMode
import com.marksy.os.practice.TradingMode
import kotlinx.coroutines.launch
import java.math.RoundingMode
import java.time.LocalDate

/** Asks MainActivity to open one strategy (version id to label) from the list or the practice portfolio. */
object StrategiesNav {
    val detail = mutableStateOf<Pair<Int, String>?>(null)
}

private const val SIGN_IN = "Sign in to your Marksy account in Settings to see Marksy's strategies."
private const val NOTE = "Marksy's own strategies, run on paper every trading day. None is proven yet: the results are real paper days after costs, not past tests."

/** Marksy's strategies: each with its plain status and its real paper results; no ranking, nothing recommended. */
@Composable
internal fun StrategiesScreen(repository: MarketIntelligenceRepository, padding: PaddingValues) {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<MarketDataState<List<StrategyDto>>>(MarketDataState.Loading) }
    var follows by remember { mutableStateOf<List<PracticeFollowDto>>(emptyList()) }
    val mode by PracticeMode.mode
    LaunchedEffect(attempt, mode) {
        state = repository.strategies()
        follows = if (mode == TradingMode.PRACTICE) (repository.practiceFollows() as? MarketDataState.Loaded)?.value.orEmpty() else emptyList()
    }
    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        item(key = "note") { Text(NOTE, color = MarksyTheme.TextMuted, style = MarksyType.Meta) }
        when (val s = state) {
            MarketDataState.Loading -> item { MarksyLoader("Loading strategies…") }
            MarketDataState.Unavailable -> item { EmptyState(SIGN_IN, "Strategies are read from your Marksy account.") }
            MarketDataState.Empty -> item { EmptyState("No strategies to show yet", "Marksy's strategies show here while they are tested on paper.") }
            is MarketDataState.Error -> item { Failure(s.message) { attempt++ } }
            is MarketDataState.Loaded -> items(s.value, key = { it.versionId }) { st ->
                StrategyRow(st, follows.firstOrNull { it.active && it.versionId == st.versionId }) { StrategiesNav.detail.value = st.versionId to st.label }
            }
            else -> Unit
        }
    }
}

@Composable
private fun StrategyRow(s: StrategyDto, follow: PracticeFollowDto?, onOpen: () -> Unit) {
    MarksyRowCard(onClick = onOpen, onClickLabel = "Open ${s.name}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text(s.label, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            StatusBadge(s)
        }
        Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
            Text(listOfNotNull(s.kind, s.tagline).joinToString(" · "), color = MarksyTheme.TextSecondary, style = MarksyType.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(StrategyCopy.results(s.results, ::percentOf), color = resultsColor(s.results), style = MarksyType.Meta)
            follow?.let { Text("Following with ${rupeesOf(it.amount.toDouble())} of practice money", color = MarksyTheme.TextSecondary, style = MarksyType.Meta) }
        }
    }
}

/** Amber for "being tested": a caution, never a win. Anything worse is muted. */
@Composable
private fun StatusBadge(s: StrategyDto) {
    if (s.followable) MarksyBadge(s.statusText, MarksyTheme.Warning, MarksyTheme.BadgeImportantBg)
    else MarksyBadge(s.statusText, MarksyTheme.TextSecondary, MarksyTheme.SurfaceRaised)
}

/** One strategy: how it trades, its real paper results and day-by-day record, the picks of a started session, and following in Practice. */
@Composable
internal fun StrategyDetailScreen(repository: MarketIntelligenceRepository, versionId: Int, padding: PaddingValues) {
    var attempt by remember { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var state by remember(versionId) { mutableStateOf<MarketDataState<StrategyDetailDto>>(MarketDataState.Loading) }
    var follow by remember(versionId) { mutableStateOf<PracticeFollowDto?>(null) }
    var account by remember(versionId) { mutableStateOf<PracticeAccountDto?>(null) }
    var followFailure by remember(versionId) { mutableStateOf<String?>(null) }
    var record by remember(versionId) { mutableStateOf<PaperRecordDto?>(null) }
    var day by remember(versionId) { mutableStateOf<PaperDayDto?>(null) }
    var dayDetail by remember(versionId) { mutableStateOf<MarketDataState<PaperDayDetailDto>?>(null) }
    var pending by remember(versionId) { mutableStateOf<java.time.LocalDate?>(null) }
    val mode by PracticeMode.mode
    LaunchedEffect(versionId, attempt) { state = repository.strategy(versionId) }
    // Hidden on any failure: an older server has no record route.
    LaunchedEffect(versionId, attempt) { record = PaperRecordView.shown(repository.strategyRecord(versionId)) }
    LaunchedEffect(day) {
        dayDetail = null
        day?.let { dayDetail = repository.strategyRecordDay(versionId, it.sessionDate) }
    }
    LaunchedEffect(versionId, attempt, version, mode) {
        if (mode != TradingMode.PRACTICE) return@LaunchedEffect
        when (val f = repository.practiceFollows()) {
            is MarketDataState.Loaded -> { follow = f.value.firstOrNull { it.active && it.versionId == versionId }; followFailure = null }
            is MarketDataState.Error -> followFailure = f.message
            MarketDataState.Unavailable -> followFailure = SIGN_IN
            else -> Unit
        }
        account = (repository.practiceAccount() as? MarketDataState.Loaded)?.value
    }
    val notice = rememberNotice()
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val loaded = (state as? MarketDataState.Loaded)?.value

    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        when (val s = state) {
            MarketDataState.Loading -> item { MarksyLoader("Loading strategy…") }
            MarketDataState.Unavailable -> item { EmptyState(SIGN_IN, "Strategies are read from your Marksy account.") }
            is MarketDataState.Error -> item { Failure(s.message) { attempt++ } }
            is MarketDataState.Loaded -> {
                val d = s.value
                item(key = "about") { About(d) }
                item(key = "results") { Results(d.strategy.results) }
                record?.let { r ->
                    item(key = "record") { PaperRecordCard(r, { day = it }, PaperRecordView.pendingDay(d.picks?.sessionDate, r.days)) { pending = it } }
                }
                item(key = "follow") {
                    FollowCard(FollowControl.of(mode, d.strategy, follow), d.strategy, follow, followFailure, busy,
                        onFollow = { asking = true },
                        onStop = { f ->
                            busy = true
                            scope.launch {
                                when (val r = repository.stopFollowing(f.followId)) {
                                    is MarketDataState.Loaded -> { notice("Stopped. No new sessions from ${d.strategy.name}."); version++ }
                                    is MarketDataState.Error -> notice(r.message)
                                    else -> notice(StrategyCopy.UNREACHABLE)
                                }
                                busy = false
                            }
                        })
                }
                item(key = "picks") { Picks(d) }
            }
            else -> Unit
        }
    }
    day?.let { d -> MarksyBottomSheet(onDismissRequest = { day = null }) { PaperDaySheetContent(d, dayDetail) } }
    pending?.let { p -> MarksyBottomSheet(onDismissRequest = { pending = null }) { PendingDaySheetContent(p, loaded?.picks) } }
    if (asking && loaded != null) {
        FollowDialog(loaded.strategy, account, busy, onDismiss = { if (!busy) asking = false }) { amount ->
            busy = true
            scope.launch {
                when (val r = repository.followStrategy(versionId, amount)) {
                    is MarketDataState.Loaded -> { notice("Following ${loaded.strategy.name} with ${rupeesOf(amount.toDouble())} of practice money"); version++ }
                    is MarketDataState.Error -> notice(r.message)
                    MarketDataState.Unavailable -> notice(SIGN_IN)
                    else -> notice(StrategyCopy.UNREACHABLE)
                }
                busy = false; asking = false
            }
        }
    }
}

@Composable
private fun About(d: StrategyDetailDto) {
    val s = d.strategy
    MarksyCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            s.kind?.let { MarksyBadge(it, MarksyTheme.TextSecondary, MarksyTheme.SurfaceRaised) }
            Spacer(Modifier.weight(1f))
            StatusBadge(s)
        }
        s.tagline?.let { Text(it, color = MarksyTheme.TextPrimary, style = MarksyType.Body) }
        if (d.howItTrades.isNotEmpty()) Text(d.howItTrades.joinToString(" · ") { (k, v) -> "$k: $v" }, color = MarksyTheme.TextMuted, style = MarksyType.Meta)
    }
}

@Composable
private fun Results(r: StrategyResultsDto) {
    MarksyCard {
        Text("Paper results after costs".uppercase(), color = MarksyTheme.TextMuted, style = MarksyType.Label)
        if (r.tooFewDays) Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MarksyTheme.Warning, modifier = Modifier.size(MarksySize.IconSmall))
            Text("Too few days to judge: ${r.days} of the ${r.minDays} it needs. This could be luck.", color = MarksyTheme.Warning, style = MarksyType.Small)
        }
        val tint = resultsColor(r)
        MarksyStatRow {
            MarksyStat("This strategy", r.netPct?.let(::percentOf) ?: "—", Modifier.weight(1f), tint, "${r.days} paper day${if (r.days == 1) "" else "s"}")
            MarksyStat("Nifty, same days", r.indexPct?.let(::percentOf) ?: "—", Modifier.weight(1f), tint, if (r.indexIncomplete) "some days missing" else null)
        }
        val since = r.firstDay?.let(::dayOf)?.let { "Since $it. " } ?: ""
        Text("${since}Each day it trades its full paper amount; the days are added up. Closed at the 15:15 price, after intraday costs.", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
    }
}

@Composable
private fun FollowCard(
    control: FollowControl, s: StrategyDto, follow: PracticeFollowDto?, failure: String?, busy: Boolean,
    onFollow: () -> Unit, onStop: (PracticeFollowDto) -> Unit
) {
    MarksyCard {
        when (control) {
            FollowControl.PRACTICE_ONLY -> Text(StrategyCopy.PRACTICE_ONLY, color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            FollowControl.NOT_RUNNING -> Text("${s.statusText}: it can't be followed.", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            FollowControl.FOLLOWING -> follow?.let { f ->
                Text("Following in practice with ${rupeesOf(f.amount.toDouble())}", color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold)
                Text(followLine(f), color = MarksyTheme.TextSecondary, style = MarksyType.Small)
                Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    MarksyButton("Stop following", { onStop(f) }, style = MarksyButtonStyle.Outlined, color = MarksyTheme.Negative, enabled = !busy)
                    MarksyButton("Practice portfolio", { PracticeNav.portfolio.value = true }, style = MarksyButtonStyle.Text)
                }
            }
            FollowControl.CAN_FOLLOW -> {
                MarksyButton("Follow in practice", onFollow, Modifier.fillMaxWidth(), enabled = !busy && failure == null)
                Text(failure ?: "Practice money only: each settled session adds this strategy's result after costs to your practice cash.", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
            }
        }
    }
}

@Composable
private fun FollowDialog(s: StrategyDto, account: PracticeAccountDto?, busy: Boolean, onDismiss: () -> Unit, onFollow: (Int) -> Unit) {
    val choices = remember(account) { account?.let { FollowAmounts.choices(it.availableCash) }.orEmpty() }
    var amount by remember(choices) { mutableStateOf(choices.firstOrNull()) }
    MarksyDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                Text("Follow ${s.name}", color = MarksyTheme.TextPrimary, modifier = Modifier.weight(1f, fill = false))
                MarksyBadge("PRACTICE", MarksyTheme.Warning, MarksyTheme.BadgeImportantBg)
            }
        },
        text = { FollowBody(s, account, choices, amount) { amount = it } },
        confirmButton = {
            MarksyButton(amount?.let { "Follow with ${rupeesOf(it.toDouble())}" } ?: "Follow", { amount?.let(onFollow) }, enabled = !busy && amount != null)
        },
        dismissButton = { MarksyButton("Cancel", onDismiss, style = MarksyButtonStyle.Text, color = MarksyTheme.TextSecondary, enabled = !busy) }
    )
}

/** Amount chips, the paper days so far, and "Stop any time"; the follow sentence behind "i". */
@Composable
private fun FollowBody(s: StrategyDto, account: PracticeAccountDto?, choices: List<Int>, amount: Int?, onAmount: (Int) -> Unit) {
    var resultsOpen by remember { mutableStateOf(false) }
    var followOpen by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(MarksySpace.Section)) {
        if (choices.isEmpty()) Text(
            if (account == null) "Reading your practice money…" else "Needs at least ₹10,000 of practice money free.",
            color = MarksyTheme.TextSecondary, style = MarksyType.Small
        )
        else Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
            choices.forEach { c -> Pill(rupeesOf(c.toDouble()), selected = c == amount, compact = true) { onAmount(c) } }
        }
        SoFar(s, resultsOpen) { resultsOpen = !resultsOpen }
        if (choices.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
                VerdictPill("Stop any time", TrackTone.NEUTRAL)
                Spacer(Modifier.weight(1f))
                MarksyInfoButton(followOpen, { followOpen = !followOpen }, "following")
            }
            if (followOpen) MarksyInfoNote(listOf(null to SheetVisuals.followNote(amount ?: 0)))
        }
    }
}

/** Paper days so far: the strategy beside the Nifty on one scale, and the days done of the days a judgement needs. Never win colours. */
@Composable
private fun SoFar(s: StrategyDto, open: Boolean, onToggle: () -> Unit) {
    val r = s.results
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        MarksyInfoCaption(if (r.days == 0) "SO FAR · NO PAPER DAYS" else "SO FAR · ${r.days} PAPER DAY${if (r.days == 1) "" else "S"}", open, onToggle) {
            VerdictPill(SheetVisuals.strategyPill(s), small = true)
        }
        val scale = SheetVisuals.bars(listOf(r.netPct, r.indexPct))
        val net = r.netPct?.let(::percentOf) ?: "—"
        val index = r.indexPct?.let(::percentOf) ?: "—"
        ComparisonBar("Strategy", net, scale.shares[0], MarksyTheme.TextSecondary, scale.diverging, valueColor = resultsColor(r), description = "Strategy $net after costs")
        ComparisonBar("Nifty 50", index, scale.shares[1], MarksyTheme.TextMuted, scale.diverging, valueColor = resultsColor(r), description = "Nifty 50 over the same days $index")
        ComparisonBar(
            "Days needed", "${r.days} / ${r.minDays}", SheetVisuals.progress(r.days, r.minDays), if (r.tooFewDays) MarksyTheme.Warning else MarksyTheme.TextSecondary,
            diverging = false, description = "${r.days} of the ${r.minDays} paper days it needs"
        )
        if (open) MarksyInfoNote(SheetVisuals.strategyNotes(r).map { null to it })
    }
}

@Composable
private fun Picks(d: StrategyDetailDto) {
    MarksyCard {
        val p = d.picks
        Text((p?.let { "Picks for ${dayOf(it.sessionDate) ?: it.sessionDate}" } ?: "Picks").uppercase(), color = MarksyTheme.TextMuted, style = MarksyType.Label)
        when {
            p == null -> Text("Picks show here once their session has opened.", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            p.items.isEmpty() -> Text("No names were traded that session.", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
            else -> p.items.forEach { pick ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                    Text(pick.symbol, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val short = pick.side == "SHORT"
                    MarksyBadge(pick.side, if (short) MarksyTheme.Negative else MarksyTheme.Positive, if (short) MarksyTheme.BadgeUrgentBg else MarksyTheme.BadgeTradingBg)
                }
            }
        }
        Text("Shown only after that session's 09:15 open, never before.", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
    }
}

/** Practice portfolio: the strategies this account follows, each with its day-by-day results; tap for the days. */
@Composable
internal fun FollowedStrategyRow(f: PracticeFollowDto, open: Boolean, onToggle: () -> Unit) {
    MarksyRowCard(onClick = onToggle, onClickLabel = "Show or hide days") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.label, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(MarksyFormat.signedRupees(f.resultInr.toDouble()), color = toneOf(f.resultInr.toDouble()), style = MarksyType.Body, fontWeight = FontWeight.SemiBold)
        }
        Text(followLine(f), color = MarksyTheme.TextMuted, style = MarksyType.Meta)
        if (open) Column(Modifier.padding(top = MarksySpace.Inner), verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
            if (f.entries.isEmpty()) Text("No settled sessions yet.", color = MarksyTheme.TextMuted, style = MarksyType.Meta)
            f.entries.forEach { e ->
                Row {
                    Text(dayOf(e.sessionDate) ?: e.sessionDate, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, modifier = Modifier.weight(1f))
                    Text("${percentOf(e.netPct.toDouble())} · ${MarksyFormat.signedRupees(e.resultInr.toDouble())}", color = toneOf(e.resultInr.toDouble()), style = MarksyType.Meta)
                }
            }
            MarksyButton("Open strategy", { StrategiesNav.detail.value = f.versionId to f.label }, style = MarksyButtonStyle.Text)
        }
    }
}

private fun followLine(f: PracticeFollowDto): String {
    val days = "${f.days} session${if (f.days == 1) "" else "s"}"
    return if (f.active) "${rupeesOf(f.amount.toDouble())} set aside · $days · from ${f.firstSession?.let(::dayOf) ?: "the next session"}"
    else "Stopped · $days" + (f.lastSession?.let(::dayOf)?.let { " · last $it" } ?: "")
}

@Composable
private fun Failure(message: String, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
        Text(message, color = MarksyTheme.TextSecondary, style = MarksyType.Body)
        if (message == StrategyCopy.UNREACHABLE) MarksyButton("Try again", onRetry, style = MarksyButtonStyle.Text)
    }
}

// Results stay neutral (no win colours); too few days greys them.
private fun resultsColor(r: StrategyResultsDto): Color = if (r.tooFewDays) MarksyTheme.TextMuted else MarksyTheme.TextSecondary

private fun toneOf(v: Double): Color = when (java.math.BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).signum()) {
    1 -> MarksyTheme.Positive; -1 -> MarksyTheme.Negative; else -> MarksyTheme.TextSecondary
}

private fun percentOf(v: Double) = MarksyFormat.percent(v, 2)

private fun rupeesOf(v: Double) = MarksyFormat.rupees(v, 0)

private fun dayOf(iso: String): String? = runCatching { MarksyFormat.day(LocalDate.parse(iso)) }.getOrNull()
