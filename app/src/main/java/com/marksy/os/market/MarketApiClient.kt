package com.marksy.os.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

interface MarketApiClient {
    suspend fun marketSummary(): MarketSummaryDto
    suspend fun liveQuotes(symbols: List<String>? = null): LiveQuotesResponseDto
    suspend fun liveFeedHealth(): LiveFeedHealthDto
    suspend fun indexHistory(name: String, range: String): IndexHistoryDto
    suspend fun sectors(): List<SectorOptionDto>
    suspend fun instrument(symbol: String, includeCalls: Boolean = false): InstrumentLifecycleDto
    suspend fun activePredictions(cursor: String? = null): ActivePredictionPageDto
    suspend fun activePrediction(id: Int): ActivePredictionDto
    suspend fun ipos(stage: String? = null, query: String? = null): List<IpoListItemDto>
    suspend fun iposPage(stage: String? = null, query: String? = null, ids: List<String>? = null, limit: Int, cursor: String? = null): IpoPageDto =
        IpoPageDto(ipos(stage, query).filter { ids == null || it.id in ids }, null)
    suspend fun ipoAttention(limit: Int = 4): List<IpoAttentionItemDto>
    suspend fun ipoStageCounts(): IpoStageCountsDto
    suspend fun ipoDetail(id: String): IpoDetailDto
    suspend fun ipoHistory(id: String): List<IpoHistoryEntryDto>
    /** Marksy's full analysis behind one recommendation, kept raw so every section can be shown. */
    suspend fun recommendation(id: Int): JSONObject = JSONObject()
    suspend fun closedPredictions(cursor: String? = null): ClosedPredictionPageDto = ClosedPredictionPageDto(emptyList(), null)
    suspend fun performanceSummary(range: String = "30d"): PerformanceSummaryDto? = null
    suspend fun performanceBreakdown(dimension: String): PerformanceBreakdownDto? = null
    /** The signed-in reader's watched IPOs; watching is server-side so it follows the account. */
    suspend fun trackedIpos(): List<IpoTrackedItemDto> = emptyList()
    suspend fun setIpoTracking(id: String, tracking: Boolean): IpoTrackingStateDto = throw MarketApiException("IPO watching is not supported")
    /** Tip ledger (spec §9) under the bearer session; `filter` is a §8.3 query string from `ScorecardQuery.filterParams`. */
    suspend fun myTips(status: String?, cursor: String?): MyTipPageDto = MyTipPageDto(emptyList(), null)
    /** Tips from the channels, callers and engines the customer follows; same item shape as [myTips]. */
    suspend fun followingTips(status: String?, cursor: String?): MyTipPageDto = MyTipPageDto(emptyList(), null)
    suspend fun myScorecard(filter: String): ScorecardDto = throw MarketApiException("Scorecards are not supported")
    suspend fun scorecards(entity: String, filter: String): EntityScorecardListDto = throw MarketApiException("Scorecards are not supported")
    suspend fun scorecardSummary(filter: String): ScorecardSummaryDto = throw MarketApiException("Scorecards are not supported")
    suspend fun scorecard(entity: String, id: Int, filter: String): ScorecardDto = throw MarketApiException("Scorecards are not supported")
    suspend fun scorecardDetail(entity: String, id: Int, filter: String): ScorecardDetailDto = throw MarketApiException("Scorecards are not supported")
    suspend fun tipDetail(tipId: String): TipDetailDto = throw MarketApiException("Tip detail is not supported")
    suspend fun tipProgress(tipId: String): List<ProgressPointDto> = throw MarketApiException("Tip progress is not supported")
    /** Follows live on the server (`/me/follows`); the app never keeps its own list. */
    suspend fun follows(): FollowListDto = FollowListDto(emptyList(), 0)
    suspend fun follow(key: FollowKey): FollowDto = throw MarketApiException("Follows are not supported")
    suspend fun unfollow(key: FollowKey): FollowListDto = throw MarketApiException("Follows are not supported")
    suspend fun tipAlerts(): List<TipAlertDto> = emptyList()
    suspend fun markAlertRead(id: Long) = Unit
    /** The signed-in user's paper-money account (`/me/practice`, docs/practice-mode.md). */
    suspend fun practiceAccount(): PracticeAccountDto = throw MarketApiException("Practice is not supported")
    suspend fun practiceHoldings(): List<PracticeHoldingDto> = throw MarketApiException("Practice is not supported")
    suspend fun practiceOrders(cursor: String?): PracticeOrderPageDto = throw MarketApiException("Practice is not supported")
    suspend fun placePracticeOrder(order: PracticeOrderRequest, idempotencyKey: String): PracticeOrderDto = throw MarketApiException("Practice is not supported")
    suspend fun cancelPracticeOrder(orderId: String): PracticeOrderDto = throw MarketApiException("Practice is not supported")
    suspend fun resetPractice(): PracticeAccountDto = throw MarketApiException("Practice is not supported")
    /** You vs Marksy (`/me/practice/compare`): [amount] rupees on every line over [period] (1M, 3M, 6M or MAX); reads only. */
    suspend fun practiceCompare(amount: Int, period: String, lines: List<String>? = null): PracticeCompareDto = throw MarketApiException("Practice is not supported")
    /** Test this: one pre-set rule on one stock's past official daily prices (`/me/rule-backtest`); reads only. */
    suspend fun ruleBacktest(request: RuleBacktestRequest): RuleBacktestDto = throw MarketApiException("Test this is not supported")
    /** One tip, and a source's closed tips, after costs against the Nifty 50 (`/tips/{id}/against-index`, `/scorecards/{entity}/{id}/against-index`). */
    suspend fun tipAgainstIndex(tipId: String): TipAgainstIndexDto = throw MarketApiException("Against the index is not supported")
    suspend fun sourceAgainstIndex(entity: String, id: Int, filter: String): SourceAgainstIndexDto = throw MarketApiException("Against the index is not supported")
    /** Marksy's own strategies (`/strategies`): read-only; none is proven yet. */
    suspend fun strategies(): List<StrategyDto> = throw MarketApiException("Strategies are not supported")
    suspend fun strategy(versionId: Int): StrategyDetailDto = throw MarketApiException("Strategies are not supported")
    /** A strategy's settled paper days with earned, costs and kept (`/strategies/{id}/record`), and one day's trades. */
    suspend fun strategyRecord(versionId: Int): PaperRecordDto = throw MarketApiException("Paper records are not supported")
    suspend fun strategyRecordDay(versionId: Int, sessionDate: String): PaperDayDetailDto = throw MarketApiException("Paper records are not supported")
    /** Following a strategy with practice money (`/me/practice/follows`); there is no real-money follow. */
    suspend fun practiceFollows(): List<PracticeFollowDto> = throw MarketApiException("Following is not supported")
    suspend fun followStrategy(versionId: Int, amount: Int): PracticeFollowDto = throw MarketApiException("Following is not supported")
    suspend fun stopFollowing(followId: String): PracticeFollowDto = throw MarketApiException("Following is not supported")
    /** Official daily closes from Marksy's EOD history (`/market/candles`); [range] is 1M, 3M, 6M, 1Y, 5Y or MAX. */
    suspend fun dailyCloses(symbol: String, range: String): List<DailyClose> = throw MarketApiException("Candles are not supported")
    /** Sectoral indices against the Nifty 50 (`/market/sectors/strength`). */
    suspend fun sectorStrength(): SectorStrengthDto = throw MarketApiException("Sector strength is not supported")
    /** Fixed price and volume filters over the Liquid-200 (`/market/screens`): filters, never tips. */
    suspend fun screens(): ScreensDto = throw MarketApiException("Screens are not supported")
    suspend fun screen(id: String): ScreenDetailDto = throw MarketApiException("Screens are not supported")
    suspend fun screensFor(symbol: String): SymbolScreensDto = throw MarketApiException("Screens are not supported")
    /** The current Nifty 50 member symbols (`/market/indices/nifty-50/members`). */
    suspend fun nifty50Members(): List<String> = throw MarketApiException("Index members are not supported")
}

/** [status] is the HTTP status, or 401 when no session exists, so a screen can word the failure instead of showing it. */
class MarketApiException(message: String, val status: Int? = null, val code: String? = null, val serverMessage: String? = null) : IOException(message)

/** The `MRA_*` error envelope's code and message, when the body is one. */
internal object MarketApiError {
    fun parse(response: String): Pair<String?, String?> = try {
        val envelope = JSONObject(response)
        val error = envelope.optJSONObject("error")
        val message = error?.optString("message")?.takeIf { it.isNotBlank() } ?: envelope.optString("message").takeIf { it.isNotBlank() }
        error?.optString("code")?.takeIf { it.isNotBlank() } to message
    } catch (_: Exception) { null to null }
}

/** HTTPS-enforced, `X-API-Key`-authenticated client for the `marksy-api` market-intelligence
 * surface, structurally mirroring `MarksyTipsApiClient` (raw `HttpURLConnection`, `{data, meta}`
 * envelope). Uses a separate scoped credential — never the EPIC-803 tips integration key. */
class RealMarketApiClient(private val authRepository: com.marksy.os.gateway.AuthRepository, baseUrl: String) : MarketApiClient {
    private val base: String = normalizeBaseUrl(baseUrl)

    override suspend fun marketSummary(): MarketSummaryDto =
        MarketSummaryDto.parse(getData("$base/market/summary"))

    override suspend fun liveQuotes(symbols: List<String>?): LiveQuotesResponseDto {
        val query = symbols?.takeIf { it.isNotEmpty() }?.joinToString(",")?.let { "?symbols=${encode(it)}" } ?: ""
        return LiveQuotesResponseDto.parse(getData("$base/market/live$query"))
    }

    override suspend fun liveFeedHealth(): LiveFeedHealthDto =
        LiveFeedHealthDto.parse(getData("$base/market/live/health"))

    override suspend fun indexHistory(name: String, range: String): IndexHistoryDto = IndexHistoryDto.parse(getData(indexHistoryUrl(name, range)))

    internal fun indexHistoryUrl(name: String, range: String): String = "$base/market/indices/${encode(name)}/history?range=${encode(range)}"

    override suspend fun nifty50Members(): List<String> {
        val symbols = getData("$base/market/indices/nifty-50/members").optJSONArray("symbols")
        return (0 until (symbols?.length() ?: 0)).mapNotNull { symbols?.optString(it)?.trim()?.ifEmpty { null } }
    }

    override suspend fun sectors(): List<SectorOptionDto> =
        SectorOptionDto.parseList(getDataArray("$base/market/sectors"))

    override suspend fun instrument(symbol: String, includeCalls: Boolean): InstrumentLifecycleDto =
        InstrumentLifecycleDto.parse(getData(instrumentUrl(symbol, includeCalls)))

    // Split out so the URL (incl. the include=calls flag) is checkable without a live server.
    internal fun instrumentUrl(symbol: String, includeCalls: Boolean): String =
        "$base/instruments/${encode(symbol)}" + if (includeCalls) "?include=calls" else ""

    override suspend fun activePredictions(cursor: String?): ActivePredictionPageDto {
        val query = cursor?.let { "?cursor=${encode(it)}" } ?: ""
        return ActivePredictionPageDto.parse(getEnvelope("$base/predictions/active$query"))
    }

    override suspend fun closedPredictions(cursor: String?): ClosedPredictionPageDto =
        ClosedPredictionPageDto.parse(getEnvelope("$base/tracking/predictions?status=closed&pageSize=50" + (cursor?.let { "&cursor=${encode(it)}" } ?: "")))

    override suspend fun performanceBreakdown(dimension: String): PerformanceBreakdownDto =
        PerformanceBreakdownDto.parse(getData("$base/performance/breakdown?dimension=${encode(dimension)}"))

    override suspend fun performanceSummary(range: String): PerformanceSummaryDto =
        PerformanceSummaryDto.parse(getData("$base/performance/summary?range=${encode(range)}"))

    override suspend fun activePrediction(id: Int): ActivePredictionDto =
        ActivePredictionDto.parse(getData("$base/predictions/active/$id"))

    override suspend fun ipos(stage: String?, query: String?): List<IpoListItemDto> {
        val params = listOfNotNull(stage?.let { "stage=${encode(it)}" }, query?.let { "q=${encode(it)}" })
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        // The IPO list is far larger than other responses (hundreds of issues with details).
        val items = execute("$base/ipos$suffix", IPO_MAX_RESPONSE_CHARS).getJSONArray("data")
        com.marksy.os.ai.DiagLog.i("MarksyMarket", "ipos stage=$stage items=${items.length()}")
        return IpoListItemDto.parseList(items)
    }

    override suspend fun iposPage(stage: String?, query: String?, ids: List<String>?, limit: Int, cursor: String?): IpoPageDto {
        val params = listOfNotNull(
            "limit=$limit", stage?.let { "stage=${encode(it)}" }, query?.let { "q=${encode(it)}" },
            ids?.let { "ids=${encode(it.joinToString(","))}" }, cursor?.let { "cursor=${encode(it)}" }
        )
        return IpoPageDto.parse(execute("$base/ipos?" + params.joinToString("&"), IPO_MAX_RESPONSE_CHARS)).also {
            com.marksy.os.ai.DiagLog.i("MarksyMarket", "ipos page stage=$stage items=${it.items.size} more=${it.nextCursor != null}")
        }
    }

    override suspend fun ipoAttention(limit: Int): List<IpoAttentionItemDto> =
        IpoAttentionItemDto.parseList(getDataArray("$base/ipos/attention?limit=$limit"))

    override suspend fun ipoStageCounts(): IpoStageCountsDto =
        IpoStageCountsDto.parse(getData("$base/ipos/counts"))

    override suspend fun ipoDetail(id: String): IpoDetailDto =
        IpoDetailDto.parse(getData("$base/ipos/${encode(id)}"))

    override suspend fun recommendation(id: Int): JSONObject = getData("$base/recommendations/$id")

    override suspend fun ipoHistory(id: String): List<IpoHistoryEntryDto> =
        IpoHistoryEntryDto.parseList(getDataArray("$base/ipos/${encode(id)}/history"))

    override suspend fun trackedIpos(): List<IpoTrackedItemDto> =
        IpoTrackedItemDto.parseList(getDataArray("$base/ipos/tracked"))

    override suspend fun setIpoTracking(id: String, tracking: Boolean): IpoTrackingStateDto =
        IpoTrackingStateDto.parse(execute("$base/ipos/${encode(id)}/tracking", method = if (tracking) "POST" else "DELETE").getJSONObject("data"))

    override suspend fun myTips(status: String?, cursor: String?): MyTipPageDto {
        val params = listOfNotNull("pageSize=$MY_TIPS_PAGE_SIZE", status?.let { "status=${encode(it)}" }, cursor?.let { "cursor=${encode(it)}" })
        return MyTipPageDto.parse(getEnvelope("$base/me/tips?" + params.joinToString("&")))
    }

    override suspend fun followingTips(status: String?, cursor: String?): MyTipPageDto {
        val params = listOfNotNull("pageSize=$MY_TIPS_PAGE_SIZE", status?.let { "status=${encode(it)}" }, cursor?.let { "cursor=${encode(it)}" })
        return MyTipPageDto.parse(getEnvelope("$base/me/following/tips?" + params.joinToString("&")))
    }

    override suspend fun myScorecard(filter: String): ScorecardDto = ScorecardDto.parse(getData("$base/me/scorecard" + query(filter)))

    override suspend fun scorecards(entity: String, filter: String): EntityScorecardListDto =
        EntityScorecardListDto.parse(getData("$base/scorecards?entity=${encode(entity)}" + (if (filter.isEmpty()) "" else "&$filter")))

    override suspend fun scorecardSummary(filter: String): ScorecardSummaryDto =
        ScorecardSummaryDto.parse(getData("$base/scorecards/summary" + query(filter)))

    override suspend fun scorecard(entity: String, id: Int, filter: String): ScorecardDto =
        ScorecardDto.parse(getData("$base/scorecards/${encode(entity)}/$id" + query(filter)))

    override suspend fun scorecardDetail(entity: String, id: Int, filter: String): ScorecardDetailDto =
        ScorecardDetailDto.parse(getData("$base/scorecards/${encode(entity)}/$id/detail" + query(filter)))

    override suspend fun tipDetail(tipId: String): TipDetailDto = TipDetailDto.parse(getData("$base/tips/${encode(tipId)}"))

    override suspend fun tipProgress(tipId: String): List<ProgressPointDto> = ProgressPointDto.parseList(getEnvelope("$base/tips/${encode(tipId)}/progress"))

    override suspend fun follows(): FollowListDto = FollowListDto.parse(getData("$base/me/follows"))

    override suspend fun follow(key: FollowKey): FollowDto = FollowDto.parse(
        execute("$base/me/follows", method = "POST", body = JSONObject().put("entityType", key.type).put("entityId", key.id).toString()).getJSONObject("data")
    )

    override suspend fun unfollow(key: FollowKey): FollowListDto =
        FollowListDto.parse(execute("$base/me/follows/${encode(key.type)}/${key.id}", method = "DELETE").getJSONObject("data"))

    override suspend fun tipAlerts(): List<TipAlertDto> = TipAlertDto.parseList(getData("$base/alerts?limit=${TipAlertDto.PAGE}"))

    override suspend fun markAlertRead(id: Long) { execute("$base/alerts/$id/read", method = "POST") }

    override suspend fun practiceAccount(): PracticeAccountDto = PracticeAccountDto.parse(getData("$base/me/practice/account"))

    override suspend fun practiceHoldings(): List<PracticeHoldingDto> = PracticeHoldingDto.parseList(getDataArray("$base/me/practice/holdings"))

    override suspend fun practiceOrders(cursor: String?): PracticeOrderPageDto =
        PracticeOrderPageDto.parse(getEnvelope("$base/me/practice/orders?pageSize=$PRACTICE_PAGE_SIZE" + (cursor?.let { "&cursor=${encode(it)}" } ?: "")))

    override suspend fun placePracticeOrder(order: PracticeOrderRequest, idempotencyKey: String): PracticeOrderDto = PracticeOrderDto.parse(
        execute("$base/me/practice/orders", method = "POST", body = order.toJson().toString(), headers = mapOf("Idempotency-Key" to idempotencyKey)).getJSONObject("data")
    )

    override suspend fun cancelPracticeOrder(orderId: String): PracticeOrderDto =
        PracticeOrderDto.parse(execute("$base/me/practice/orders/${encode(orderId)}/cancel", method = "POST").getJSONObject("data"))

    override suspend fun resetPractice(): PracticeAccountDto = PracticeAccountDto.parse(execute("$base/me/practice/reset", method = "POST").getJSONObject("data"))

    // marksy-api #175: `lines` drops the kinds not asked for and starts MAX at the earliest asked; an empty one is a 422.
    override suspend fun practiceCompare(amount: Int, period: String, lines: List<String>?): PracticeCompareDto =
        PracticeCompareDto.parse(getData("$base/me/practice/compare?amount=$amount&period=${encode(period)}" +
            (lines?.takeIf { it.isNotEmpty() }?.let { "&lines=${encode(it.joinToString(","))}" } ?: "")))

    override suspend fun ruleBacktest(request: RuleBacktestRequest): RuleBacktestDto = RuleBacktestDto.parse(getData("$base/me/rule-backtest?${request.query()}"))

    override suspend fun tipAgainstIndex(tipId: String): TipAgainstIndexDto = TipAgainstIndexDto.parse(getData("$base/tips/${encode(tipId)}/against-index"))

    override suspend fun sourceAgainstIndex(entity: String, id: Int, filter: String): SourceAgainstIndexDto =
        SourceAgainstIndexDto.parse(getData("$base/scorecards/${encode(entity)}/$id/against-index" + query(filter)))

    override suspend fun strategies(): List<StrategyDto> = StrategyDto.parseList(getDataArray("$base/strategies"))

    override suspend fun strategy(versionId: Int): StrategyDetailDto = StrategyDetailDto.parse(getData("$base/strategies/$versionId"))

    override suspend fun strategyRecord(versionId: Int): PaperRecordDto = PaperRecordDto.parse(getData("$base/strategies/$versionId/record"))

    override suspend fun strategyRecordDay(versionId: Int, sessionDate: String): PaperDayDetailDto =
        PaperDayDetailDto.parse(getData("$base/strategies/$versionId/record/${encode(sessionDate)}"))

    override suspend fun practiceFollows(): List<PracticeFollowDto> = PracticeFollowDto.parseList(getDataArray("$base/me/practice/follows"))

    // The mode is always PRACTICE: the server refuses any other, and the app has no real-money follow.
    override suspend fun followStrategy(versionId: Int, amount: Int): PracticeFollowDto = PracticeFollowDto.parse(
        execute("$base/me/practice/follows", method = "POST", body = JSONObject().put("versionId", versionId).put("amount", amount).put("mode", "PRACTICE").toString())
            .getJSONObject("data")
    )

    override suspend fun stopFollowing(followId: String): PracticeFollowDto =
        PracticeFollowDto.parse(execute("$base/me/practice/follows/${encode(followId)}/stop", method = "POST").getJSONObject("data"))

    override suspend fun dailyCloses(symbol: String, range: String): List<DailyClose> =
        DailyClose.parse(getData("$base/market/candles?symbol=${encode(symbol)}&range=${encode(range)}&interval=day"))

    override suspend fun sectorStrength(): SectorStrengthDto = SectorStrengthDto.parse(getData("$base/market/sectors/strength"))

    override suspend fun screens(): ScreensDto = ScreensDto.parse(getData("$base/market/screens"))

    override suspend fun screen(id: String): ScreenDetailDto = ScreenDetailDto.parse(getData("$base/market/screens/${encode(id)}"))

    override suspend fun screensFor(symbol: String): SymbolScreensDto = SymbolScreensDto.parse(getData("$base/market/screens/for/${encode(symbol)}"))

    private fun query(filter: String) = if (filter.isEmpty()) "" else "?$filter"

    private suspend fun getEnvelope(url: String): JSONObject = execute(url)
    private suspend fun getData(url: String): JSONObject = execute(url).getJSONObject("data")
    private suspend fun getDataArray(url: String): org.json.JSONArray = execute(url).getJSONArray("data")

    private suspend fun execute(url: String, maxChars: Int = MAX_RESPONSE_CHARS, method: String = "GET", body: String? = null, headers: Map<String, String> = emptyMap()): JSONObject {
        val token = authRepository.currentToken() ?: throw MarketApiException("Not signed in to Marksy", 401)
        return withContext(Dispatchers.IO) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
                doInput = true
                if (method == "POST") {
                    val bytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    if (body != null) setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    setFixedLengthStreamingMode(bytes.size)
                    if (bytes.isNotEmpty()) outputStream.use { it.write(bytes) }
                }
            }
            try {
                val code = connection.responseCode
                if (code in REDIRECT_CODES) throw MarketApiException("Marksy Market API redirect refused")
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { reader ->
                    val buffer = CharArray(4096)
                    val builder = StringBuilder()
                    while (true) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        builder.append(buffer, 0, read)
                        if (builder.length > maxChars) throw IOException("Marksy Market API response exceeded the safety limit (${maxChars / 1_000_000}M chars)")
                    }
                    builder.toString()
                }.orEmpty()
                if (code !in 200..299) {
                    val (errorCode, message) = MarketApiError.parse(response)
                    val detail = message?.let { ": ${it.take(300)}" } ?: ""
                    if (code in 400..499) throw MarketApiException("Marksy Market API returned HTTP $code$detail", code, errorCode, message)
                    // A 503 MRA_NOT_CONFIGURED is a feature not switched on yet, so its code travels too.
                    throw MarketApiException("Marksy Market API returned HTTP $code$detail", code, errorCode, message)
                }
                return@withContext JSONObject(response).also { envelope ->
                    if (!envelope.has("data") || !envelope.has("meta")) throw IOException("Marksy Market API returned an invalid response envelope")
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun errorDetail(response: String): String = try {
        val envelope = JSONObject(response)
        val error = envelope.optJSONObject("error")
        val message = error?.optString("message")?.takeIf { it.isNotBlank() } ?: envelope.optString("message").takeIf { it.isNotBlank() }
        message?.let { ": ${it.take(300)}" } ?: ""
    } catch (_: Exception) { "" }

    // Form encoding writes a space as "+", which a URL path keeps as a literal plus ("NIFTY+50" was refused).
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_RESPONSE_CHARS = 4_000_000
        const val IPO_MAX_RESPONSE_CHARS = 16_000_000
        const val MY_TIPS_PAGE_SIZE = 50
        const val PRACTICE_PAGE_SIZE = 20
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun normalizeBaseUrl(value: String): String {
            val trimmed = value.trim().trimEnd('/')
            require(trimmed.isNotBlank()) { "MARKET_API_BASE_URL must not be blank" }
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: throw IllegalArgumentException("MARKET_API_BASE_URL is not a valid URL")
            require(uri.scheme.equals("https", ignoreCase = true)) { "MARKET_API_BASE_URL must use HTTPS" }
            require(uri.host?.isNotBlank() == true) { "MARKET_API_BASE_URL must include a host" }
            return trimmed
        }
    }
}
