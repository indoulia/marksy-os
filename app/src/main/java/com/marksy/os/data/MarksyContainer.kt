package com.marksy.os.data

import androidx.room.withTransaction
import android.content.Context
import com.marksy.os.ai.AiModelRegistry
import com.marksy.os.ai.IntelligenceService
import com.marksy.os.ai.ModelQueryInterpreter
import com.marksy.os.ai.RoomAiInvocationSink
import com.marksy.os.connector.IngestionPipeline
import com.marksy.os.data.local.MarksyDatabase
import com.marksy.os.intelligence.ContextGraph
import com.marksy.os.intelligence.EventIntelligencePipeline
import com.marksy.os.intelligence.RuleStore

object MarksyContainer {
    fun database(context: Context): MarksyDatabase =
        MarksyDatabase.getInstance(context)

    fun learning(context: Context): LearningRepository {
        val db = database(context)
        val settings = LearningSettings(context.applicationContext)
        return LearningRepository(db.learningDao(), db.notificationEventDao(), isEnabled = { settings.enabled }, metrics = metrics(context))
    }

    fun actions(context: Context): ActionRepository {
        val db = database(context)
        val learning = learning(context)
        return ActionRepository(
            db.eventActionDao(), db.notificationEventDao(),
            NotificationRepository(db.notificationEventDao(), learning, metrics(context)), learning,
            com.marksy.os.notification.AndroidActionPlatform(context.applicationContext),
            metrics = metrics(context)
        )
    }

    fun metrics(context: Context): MetricsRecorder = MetricsRecorder(database(context).metricsDao())

    fun ingestion(context: Context, onTradingCaptured: () -> Unit = {}): IngestionPipeline {
        val db = database(context)
        val app = context.applicationContext
        val ruleStore = RuleStore(app)
        return IngestionPipeline(
            db.notificationEventDao(), db.connectorDao(), metrics(context), rules = { ruleStore.load() },
            ruleRunner = rules(context),
            intelligence = EventIntelligencePipeline(db.notificationEventDao(), graph = ContextGraph(db.contextGraphDao())),
            onTradingCaptured = onTradingCaptured,
            onStored = { event ->
                if (com.marksy.os.Features.INBOX) runCatching { plan(app).captureFromEvent(event) }
                captureGateway(app).onNotificationStored(event)
            },
            chatAllowList = { com.marksy.os.notification.WhatsAppSenderWatchlist.get(app) },
            tipFilter = if (com.marksy.os.Features.INBOX) null else { event ->
                com.marksy.os.gateway.CaptureGate.looksLikeTip(event.sourcePackage, event.category, event.title, event.body) || captureGateway(app).needsSourceView(event)
            }
        )
    }

    fun captureSources(context: Context): com.marksy.os.capture.CaptureSourceRegistry {
        val app = context.applicationContext
        val store = com.marksy.os.gateway.CaptureStore(app)
        val pm = app.packageManager
        // Capture lists are lowercase but package names are case-sensitive (com.divum.MoneyControl); match launcher apps by lowercase.
        val installed = { pkg: String ->
            runCatching { pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0) }
                .getOrDefault(emptyList()).map { it.activityInfo.packageName }.firstOrNull { it.equals(pkg.trim(), ignoreCase = true) }
        }
        return com.marksy.os.capture.CaptureSourceRegistry(
            store::capturePackages,
            { pkg -> installed(pkg)?.let { real -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(real, 0)).toString().trim() }.getOrNull() }?.takeIf { it.isNotBlank() }
                ?: com.marksy.os.notification.SourceRegistry.displayName(app, pkg) },
            isInstalled = { installed(it) != null }
        )
    }

    fun captureGateway(context: Context): com.marksy.os.capture.CaptureGateway {
        val app = context.applicationContext
        return com.marksy.os.capture.CaptureGateway(
            database(app).captureDao(), captureSources(app), log = { android.util.Log.i("MarksyCapture", it) },
            onDeliveryQueued = { com.marksy.os.gateway.TradingDeliveryScheduler.requestImmediateDelivery(app) }
        )
    }

    /** One process-wide ML Kit client; the model is loaded once. */
    val textRecognizer: com.marksy.os.capture.TextRecognizer by lazy { com.marksy.os.capture.MlKitTextRecognizer() }

    fun imageIntake(context: Context): com.marksy.os.capture.ImageIntake =
        com.marksy.os.capture.ImageIntake(captureGateway(context), textRecognizer, log = { android.util.Log.i("MarksyCapture", it) })

    fun workflowSourceOpener(context: Context): com.marksy.os.capture.WorkflowSourceOpener {
        val app = context.applicationContext
        return com.marksy.os.capture.WorkflowSourceOpener(captureGateway(app), database(app).captureDao()) { pkg, key ->
            com.marksy.os.notification.OriginalAppLauncher.openDetailed(app, pkg, key)
        }
    }

    fun plan(context: Context): com.marksy.os.plan.PlanRepository =
        com.marksy.os.plan.PlanRepository(database(context).planItemDao(), com.marksy.os.notification.PlanAlarmScheduler(context))

    fun watchlist(context: Context): com.marksy.os.watchlist.WatchlistRepository =
        com.marksy.os.watchlist.WatchlistRepository(database(context).watchlistDao())

    fun memory(context: Context): MemoryRepository {
        val db = database(context)
        return MemoryRepository(db.memoryDao(), db.notificationEventDao(), db.learningDao(), PrefsMemorySettings(context.applicationContext), metrics = metrics(context))
    }

    fun rules(context: Context): RuleRunner {
        val db = database(context)
        return RuleRunner(db.notificationEventDao(), db.ruleExecutionDao(), transaction = { block -> db.withTransaction { block() } })
    }

    fun briefing(context: Context): BriefingRepository {
        val db = database(context)
        return BriefingRepository(db.notificationEventDao(), db.eventActionDao(), learning(context))
    }

    /** No external provider exists, so external processing is hard-off rather than a setting. */
    fun intelligence(context: Context): IntelligenceService =
        IntelligenceService(
            AiModelRegistry.also { it.bind(context) }.installed(), allowExternal = { false }, sink = RoomAiInvocationSink(database(context).aiInvocationDao(), metrics(context)),
            // Gemini Nano's first call after idle includes model load; slower answers fall back to deterministic parsing.
            timeoutMs = 5_000L
        )

    fun ask(context: Context): AskMarksyRepository {
        val db = database(context)
        return AskMarksyRepository(
            db.notificationEventDao(), db.contextGraphDao(), listOf(ModelQueryInterpreter(intelligence(context))),
            planDao = db.planItemDao(), symbols = { com.marksy.os.upstox.UpstoxInstruments.symbolFor(context.applicationContext, it) }
        )
    }

    fun repository(context: Context): NotificationRepository =
        NotificationRepository(database(context).notificationEventDao(), learning(context), metrics(context))

    fun marketIntelligence(context: Context): com.marksy.os.market.MarketIntelligenceRepository =
        com.marksy.os.market.MarketIntelligenceRepository(com.marksy.os.gateway.MarksyGatewayProvider.marketIntelligenceClient(), keepsLastGood = true)

    fun authRepository(context: Context): com.marksy.os.gateway.AuthRepository {
        val baseUrl = (com.marksy.os.gateway.SecureCredentialStore(context).getBaseUrl() ?: com.marksy.os.BuildConfig.MARKSY_API_BASE_URL).trimEnd('/')
        val client = runCatching { com.marksy.os.gateway.RealAuthApiClient(baseUrl) }
            .getOrElse { com.marksy.os.gateway.RealAuthApiClient(com.marksy.os.BuildConfig.MARKSY_API_BASE_URL) }
        return com.marksy.os.gateway.AuthRepository(client, com.marksy.os.gateway.AuthSessionStore(context))
    }
}
