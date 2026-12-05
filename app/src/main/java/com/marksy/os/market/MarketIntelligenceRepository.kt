package com.marksy.os.market

import com.marksy.os.ui.Nifty50
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

/** Every Market screen reads through this repository, never `MarketApiClient` directly, so
 * "not configured" / network / server-error handling lives in one place. Separate from the
 * existing `MarketRepository` (Trading tab's ad-hoc `/dashboard/snapshot` client) by design. */
class MarketIntelligenceRepository(private val client: MarketApiClient?, private val keepsLastGood: Boolean = false) {
    /** Last good overview, so coming back to Market shows it at once while a fresh one loads. */
    @Volatile var lastOverview: MarketSummaryDto? = null
        private set

    /**
     * The last good [key] value for the app's life, so a screen shows it at once and refreshes behind it (phone test 2026-12-05:
     * Home, Trading and IPOs waited 4–8 s on every visit). Only the app's own repository keeps them; never while signed out.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> lastGood(key: String): T? = if (keepsLastGood && client != null) lastGoodCache[key] as? T else null

    fun keepLastGood(key: String, value: Any) {
        if (keepsLastGood && client != null) lastGoodCache[key] = value
    }

    suspend fun overview(): MarketDataState<MarketSummaryDto> = fetch { it.marketSummary() }.also { if (it is MarketDataState.Loaded) lastOverview = it.value }

    suspend fun liveQuotes(symbols: List<String>? = null): MarketDataState<LiveQuotesResponseDto> =
        fetch { it.liveQuotes(symbols) }

    /** Daily closes of "NIFTY 50", "BANK NIFTY" or "SENSEX" over 1M, 3M, 6M or 1Y. */
    suspend fun indexHistory(name: String, range: String): MarketDataState<IndexHistoryDto> = fetch { it.indexHistory(name, range) }

    suspend fun instrument(symbol: String, includeCalls: Boolean = false): MarketDataState<InstrumentLifecycleDto> = fetch { it.instrument(symbol, includeCalls) }

    suspend fun sectors(): MarketDataState<List<SectorOptionDto>> = fetch(emptyCheck = { it.isEmpty() }) { it.sectors() }

    suspend fun activePredictions(cursor: String? = null): MarketDataState<ActivePredictionPageDto> =
        fetch(emptyCheck = { it.items.isEmpty() }) { c -> c.activePredictions(cursor).also { p -> p.latestScan?.let { _latestScan.value = it } } }

    suspend fun closedPredictions(cursor: String? = null): MarketDataState<ClosedPredictionPageDto> =
        fetch(emptyCheck = { it.items.isEmpty() }) { it.closedPredictions(cursor) }

    suspend fun performanceSummary(range: String = "30d"): MarketDataState<PerformanceSummaryDto> =
        fetch { it.performanceSummary(range) ?: throw java.io.IOException("Track record unavailable") }

    suspend fun performanceBreakdown(dimension: String): MarketDataState<PerformanceBreakdownDto> =
        fetch(emptyCheck = { it.items.isEmpty() }) { it.performanceBreakdown(dimension) ?: throw java.io.IOException("Breakdown unavailable") }

    suspend fun ipos(stage: String? = null, query: String? = null): MarketDataState<List<IpoListItemDto>> =
        fetch(emptyCheck = { it.isEmpty() }) { it.ipos(stage, query) }

    suspend fun iposPage(stage: String? = null, query: String? = null, ids: List<String>? = null, limit: Int, cursor: String? = null): MarketDataState<IpoPageDto> =
        fetch(emptyCheck = { it.items.isEmpty() }) { it.iposPage(stage, query, ids, limit, cursor) }

    suspend fun ipoStageCounts(): MarketDataState<IpoStageCountsDto> = fetch { it.ipoStageCounts() }

    suspend fun ipoDetail(id: String): MarketDataState<IpoDetailDto> = fetch { it.ipoDetail(id) }

    suspend fun recommendation(id: Int): MarketDataState<org.json.JSONObject> = fetch(emptyCheck = { it.length() == 0 }) { it.recommendation(id) }

    suspend fun trackedIpos(): MarketDataState<List<IpoTrackedItemDto>> = fetch(emptyCheck = { it.isEmpty() }) { it.trackedIpos() }

    suspend fun setIpoTracking(id: String, tracking: Boolean): MarketDataState<IpoTrackingStateDto> = fetch { it.setIpoTracking(id, tracking) }

    suspend fun ipoHistory(id: String): MarketDataState<List<IpoHistoryEntryDto>> = fetch { it.ipoHistory(id) }

    suspend fun myTips(status: String?, cursor: String? = null): MarketDataState<MyTipPageDto> =
        fetch(emptyCheck = { it.items.isEmpty() }, ledger = true) { it.myTips(status, cursor) }

    suspend fun followingTips(status: String?, cursor: String? = null): MarketDataState<MyTipPageDto> =
        fetch(emptyCheck = { it.items.isEmpty() }, ledger = true) { it.followingTips(status, cursor) }

    suspend fun myScorecard(query: ScorecardQuery): MarketDataState<ScorecardDto> =
        query.filterParams()?.let { f -> fetch(ledger = true) { it.myScorecard(f) } } ?: incompleteRange

    suspend fun scorecardSummary(query: ScorecardQuery): MarketDataState<ScorecardSummaryDto> =
        query.filterParams()?.let { f -> fetch(ledger = true) { it.scorecardSummary(f) } } ?: incompleteRange

    suspend fun scorecards(entity: ScorecardEntity, query: ScorecardQuery): MarketDataState<EntityScorecardListDto> =
        query.filterParams()?.let { f ->
            fetch(emptyCheck = { it.items.isEmpty() }, ledger = true) { c ->
                c.scorecards(entity.param, f).let { l -> if (entity == ScorecardEntity.ENGINE) l.copy(items = l.items.filter(ScorecardSources::isEngine)) else l }
            }
        } ?: incompleteRange

    suspend fun scorecard(entity: ScorecardEntity, id: Int, query: ScorecardQuery): MarketDataState<ScorecardDto> =
        query.filterParams()?.let { f -> fetch(ledger = true) { it.scorecard(entity.param, id, f) } } ?: incompleteRange

    suspend fun scorecardDetail(source: ScorecardSource, query: ScorecardQuery): MarketDataState<ScorecardDetailDto> =
        query.filterParams()?.let { f -> fetch(ledger = true) { it.scorecardDetail(source.entity, source.id, f) } } ?: incompleteRange

    suspend fun tipDetail(tipId: String): MarketDataState<TipDetailDto> = fetch(ledger = true) { it.tipDetail(tipId) }

    /** A tip's sessions with their closes; a backend without `/tips/{id}/progress` gives the ones `GET /tips/{id}` carries. */
    suspend fun tipProgress(tipId: String): MarketDataState<List<ProgressPointDto>> {
        val own = fetch(ledger = true) { it.tipProgress(tipId) }
        if (own is MarketDataState.Loaded) return own
        return when (val d = tipDetail(tipId)) {
            is MarketDataState.Loaded -> MarketDataState.Loaded(d.value.progress)
            is MarketDataState.Stale -> MarketDataState.Loaded(d.value.progress)
            is MarketDataState.Error -> d
            MarketDataState.Empty -> MarketDataState.Empty
            MarketDataState.Loading -> MarketDataState.Loading
            MarketDataState.Unavailable -> MarketDataState.Unavailable
        }
    }

    /** Re-reads the customer's follows from the server and publishes them as [followed]. */
    suspend fun follows(): MarketDataState<FollowListDto> =
        fetch(emptyCheck = { it.items.isEmpty() }, ledger = true) { c -> c.follows().also { _followed.value = Follows.keys(it) } }

    /** Optimistic in [followed] while saving, then the server's answer; a failure undoes only this key. */
    suspend fun setFollowing(key: FollowKey, follow: Boolean): MarketDataState<Set<FollowKey>> {
        // M4: a toggle settles on the server's whole set, so read it first when it was never read.
        if (_followed.value == null) follows()
        _followed.value = Follows.toggled(_followed.value, key, follow)
        val result = fetch(ledger = true) { c ->
            try {
                if (follow) Follows.followed(_followed.value, key, c.follow(key)) else Follows.keys(c.unfollow(key))
            } catch (limit: MarketApiException) {
                throw if (limit.status == 422) MarketApiException(Follows.LIMIT_TEXT, 422, serverMessage = Follows.LIMIT_TEXT) else limit
            }
        }
        _followed.value = if (result is MarketDataState.Loaded) result.value else Follows.toggled(_followed.value, key, !follow)
        return result
    }

    suspend fun tipAlerts(): MarketDataState<List<TipAlertDto>> = fetch(emptyCheck = { it.isEmpty() }, ledger = true) { it.tipAlerts() }

    suspend fun markAlertRead(id: Long): MarketDataState<Unit> = fetch(ledger = true) { it.markAlertRead(id) }

    suspend fun practiceAccount(): MarketDataState<PracticeAccountDto> = fetch(practice = true) { it.practiceAccount() }

    suspend fun practiceHoldings(): MarketDataState<List<PracticeHoldingDto>> = fetch(practice = true) { it.practiceHoldings() }

    suspend fun practiceOrders(cursor: String? = null): MarketDataState<PracticeOrderPageDto> = fetch(practice = true) { it.practiceOrders(cursor) }

    /** Retrying with the same [idempotencyKey] returns the first answer; it never places or fills twice. */
    suspend fun placePracticeOrder(order: PracticeOrderRequest, idempotencyKey: String): MarketDataState<PracticeOrderDto> =
        fetch(practice = true) { it.placePracticeOrder(order, idempotencyKey) }

    suspend fun cancelPracticeOrder(orderId: String): MarketDataState<PracticeOrderDto> = fetch(practice = true) { it.cancelPracticeOrder(orderId) }

    suspend fun practiceCompare(amount: Int, period: String, lines: List<String>? = null): MarketDataState<PracticeCompareDto> =
        fetch(practice = true) { it.practiceCompare(amount, period, lines) }

    suspend fun resetPractice(): MarketDataState<PracticeAccountDto> = fetch(practice = true) { it.resetPractice() }

    suspend fun ruleBacktest(request: RuleBacktestRequest): MarketDataState<RuleBacktestDto> = fetch(backtest = true) { it.ruleBacktest(request) }

    suspend fun tipAgainstIndex(tipId: String): MarketDataState<TipAgainstIndexDto> = fetch(copy = AgainstIndexCopy::of) { it.tipAgainstIndex(tipId) }

    suspend fun sourceAgainstIndex(source: ScorecardSource, query: ScorecardQuery): MarketDataState<SourceAgainstIndexDto> =
        query.filterParams()?.let { f -> fetch(copy = AgainstIndexCopy::of) { it.sourceAgainstIndex(source.entity, source.id, f) } } ?: incompleteRange

    suspend fun strategies(): MarketDataState<List<StrategyDto>> =
        fetch(emptyCheck = { it.isEmpty() }, copy = { StrategyCopy.of(it, StrategyCopy.NOT_AVAILABLE) }) { it.strategies() }

    suspend fun strategy(versionId: Int): MarketDataState<StrategyDetailDto> =
        fetch(copy = { StrategyCopy.of(it, StrategyCopy.NOT_AVAILABLE) }) { it.strategy(versionId) }

    suspend fun strategyRecord(versionId: Int): MarketDataState<PaperRecordDto> =
        fetch(emptyCheck = { it.days.isEmpty() }, copy = { StrategyCopy.of(it, StrategyCopy.NOT_AVAILABLE) }) { it.strategyRecord(versionId) }

    suspend fun strategyRecordDay(versionId: Int, sessionDate: String): MarketDataState<PaperDayDetailDto> =
        fetch(copy = { StrategyCopy.of(it, StrategyCopy.NOT_AVAILABLE) }) { it.strategyRecordDay(versionId, sessionDate) }

    suspend fun practiceFollows(): MarketDataState<List<PracticeFollowDto>> = fetch(copy = followCopy) { it.practiceFollows() }

    suspend fun followStrategy(versionId: Int, amount: Int): MarketDataState<PracticeFollowDto> = fetch(copy = followCopy) { it.followStrategy(versionId, amount) }

    suspend fun stopFollowing(followId: String): MarketDataState<PracticeFollowDto> = fetch(copy = followCopy) { it.stopFollowing(followId) }

    private val followCopy: (Exception) -> MarketDataState<Nothing> = { StrategyCopy.of(it, StrategyCopy.FOLLOW_NOT_AVAILABLE) }

    suspend fun sectorStrength(): MarketDataState<SectorStrengthDto> = daily("sectors") { fetch(emptyCheck = { it.sectors.isEmpty() }) { it.sectorStrength() } }

    suspend fun screens(): MarketDataState<ScreensDto> = daily("screens") { fetch(emptyCheck = { it.screens.isEmpty() }) { it.screens() } }

    suspend fun screen(id: String): MarketDataState<ScreenDetailDto> = daily("screen|$id") { fetch { it.screen(id) } }

    suspend fun screensFor(symbol: String): MarketDataState<SymbolScreensDto> = daily("for|$symbol") { fetch { it.screensFor(symbol) } }

    /** The current Nifty 50 members; the built-in list when signed out, offline, or the answer isn't a full 50. */
    suspend fun nifty50Members(): List<String> =
        (daily("nifty50") { fetch(emptyCheck = { it.toSet().size != Nifty50.SYMBOLS.size }) { it.nifty50Members() } } as? MarketDataState.Loaded)?.value ?: Nifty50.SYMBOLS

    // These change after the close and the 07:00 ingest: a good answer is kept for the IST hour (phone test 2026-12-05: a partial one stuck all day).
    private suspend fun <T : Any> daily(key: String, load: suspend () -> MarketDataState<T>): MarketDataState<T> {
        val day = dailyBucket(ZonedDateTime.now(IST))
        @Suppress("UNCHECKED_CAST")
        (dailyCache[day + key] as? T)?.let { return MarketDataState.Loaded(it) }
        return load().also { state ->
            if (state is MarketDataState.Loaded) {
                dailyCache.keys.removeAll { !it.startsWith(day) }
                dailyCache[day + key] = state.value
            }
        }
    }

    private val incompleteRange = MarketDataState.Error("Pick a start and an end date")

    // 4b review M1: the ledger screens word a session or access failure; signed out or 401 is the existing sign-in state.
    private fun ledgerCopy(error: IOException): MarketDataState<Nothing>? = when ((error as? MarketApiException)?.status) {
        401 -> MarketDataState.Unavailable
        403 -> MarketDataState.Error("Your account doesn't have access to tip records yet")
        404 -> MarketDataState.Error("Not available yet")
        else -> null
    }

    // A 4xx refusal's own message is written for people (the follow limit); anything else is ours to word.
    private fun loadFailed(error: IOException): MarketDataState<Nothing> {
        val api = error as? MarketApiException ?: return MarketDataState.Error(LOAD_FAILED)
        return MarketDataState.Error(api.serverMessage?.takeIf { api.status != null && api.status in 400..499 } ?: LOAD_FAILED)
    }

    /** The Overview freshness footer's source. `Stale` here means the feed's own reported
     * `feedState`/`fallbackActive` say it is degraded — never a client-invented age threshold. */
    suspend fun liveFeedHealth(): MarketDataState<LiveFeedHealthDto> {
        val activeClient = client ?: return MarketDataState.Unavailable
        return withContext(Dispatchers.IO) {
            try {
                val value = activeClient.liveFeedHealth()
                if (value.feedState != "STREAMING" || value.fallbackActive) MarketDataState.Stale(value, ageSeconds = null)
                else MarketDataState.Loaded(value)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: IOException) {
                MarketDataState.Error(LOAD_FAILED)
            } catch (error: JSONException) {
                MarketDataState.Error(LOAD_FAILED)
            }
        }
    }

    private suspend fun <T> fetch(
        emptyCheck: (T) -> Boolean = { false },
        ledger: Boolean = false,
        practice: Boolean = false,
        backtest: Boolean = false,
        copy: ((Exception) -> MarketDataState<Nothing>)? = null,
        call: suspend (MarketApiClient) -> T
    ): MarketDataState<T> {
        val activeClient = client ?: return MarketDataState.Unavailable
        return withContext(Dispatchers.IO) {
            try {
                val value = call(activeClient)
                if (emptyCheck(value)) MarketDataState.Empty else MarketDataState.Loaded(value)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: IOException) {
                if (copy != null) copy(error)
                else if (practice) PracticeCopy.of(error)
                else if (backtest) RuleBacktestCopy.of(error)
                else (if (ledger) ledgerCopy(error) else null) ?: loadFailed(error)
            } catch (error: JSONException) {
                if (copy != null) copy(error)
                else if (practice) PracticeCopy.of(error) else if (backtest) RuleBacktestCopy.of(error) else MarketDataState.Error(LOAD_FAILED)
            }
        }
    }

    companion object {
        // Owner 2026-12-05: a screen never shows the server's or the network's error text.
        const val LOAD_FAILED = "Couldn't load this right now. Try again in a moment."
        // Shared across instances (screens each build their own) and kept even when the page is Empty.
        private val _latestScan = MutableStateFlow<LatestScanDto?>(null)
        /** The newest discovery scan seen behind Marksy's picks, for the Trading title note. */
        val latestScan: StateFlow<LatestScanDto?> = _latestScan
        private val _followed = MutableStateFlow<Set<FollowKey>?>(null)
        /** The last follow set the server returned (null until read); memory only, re-read on every follow screen. */
        val followed: StateFlow<Set<FollowKey>?> = _followed
        internal fun forgetFollows() { _followed.value = null }  // the state before any server read: tests and Clear All Data
        private val IST: ZoneId = ZoneId.of("Asia/Kolkata")
        private val dailyCache = ConcurrentHashMap<String, Any>()
        internal fun forgetDaily() = dailyCache.clear()
        /** The IST clock hour a kept answer belongs to. */
        internal fun dailyBucket(now: ZonedDateTime): String = "${now.withZoneSameInstant(IST).truncatedTo(ChronoUnit.HOURS).toLocalDateTime()}|"
        private val lastGoodCache = ConcurrentHashMap<String, Any>()
        internal fun forgetLastGood() = lastGoodCache.clear()  // Clear All Data
    }
}
