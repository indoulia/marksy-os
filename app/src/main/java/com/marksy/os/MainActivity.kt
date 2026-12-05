package com.marksy.os

import androidx.lifecycle.repeatOnLifecycle
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import com.marksy.os.data.MarksyContainer
import com.marksy.os.data.RetentionScheduler
import com.marksy.os.data.local.NotificationEventEntity
import com.marksy.os.gateway.MarketRepository
import com.marksy.os.gateway.MarketState
import com.marksy.os.gateway.TradingDeliveryScheduler
import androidx.activity.compose.BackHandler
import com.marksy.os.intelligence.DashboardSnapshot
import com.marksy.os.intelligence.NotificationTrend
import com.marksy.os.clock.ClockZones
import com.marksy.os.ui.MarksyList
import com.marksy.os.ui.WorldClockSettings
import com.marksy.os.weather.Weather
import com.marksy.os.weather.WeatherRepository
import android.Manifest
import android.content.pm.PackageManager
import kotlinx.coroutines.delay
import com.marksy.os.intelligence.SmartInboxModel
import com.marksy.os.intelligence.AskMarksy
import com.marksy.os.notification.MarksyNotificationListenerService
import com.marksy.os.notification.ReminderScheduler
import com.marksy.os.notification.NotificationListenerStatus
import com.marksy.os.notification.WhatsAppConnectorStatus
import com.marksy.os.notification.WhatsAppSettingsActivity
import com.marksy.os.ui.AskExchange
import com.marksy.os.ui.AskMarksyScreen
import com.marksy.os.ui.CalendarScreen
import com.marksy.os.ui.DailyDigestModel
import com.marksy.os.ui.DailyDigestScreen
import com.marksy.os.ui.DashboardScreen
import com.marksy.os.ui.HeaderIconBadge
import com.marksy.os.ui.collapsingHeader
import com.marksy.os.ui.rememberCollapsingHeaderState
import com.marksy.os.ui.MarksyRefreshBox
import com.marksy.os.ui.UpstoxScreen
import com.marksy.os.upstox.UpstoxIndices
import com.marksy.os.upstox.UpstoxFeed
import com.marksy.os.upstox.UpstoxLiveState
import com.marksy.os.upstox.UpstoxTokenStore
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import com.marksy.os.ui.rememberRefreshState
import com.marksy.os.intelligence.EventIntelligenceWorker
import com.marksy.os.intelligence.ContextGraph
import com.marksy.os.ui.CaptureSessionBar
import com.marksy.os.ui.EventDetailDialog
import com.marksy.os.ui.InboxActions
import com.marksy.os.ui.BriefingScreen
import com.marksy.os.ui.LearningScreen
import com.marksy.os.ui.MemoryScreen
import com.marksy.os.ui.HealthScreen
import com.marksy.os.ui.ValidationScreen
import com.marksy.os.data.LearningSettings
import com.marksy.os.intelligence.PersonalLearning
import com.marksy.os.ui.InsightsScreen
import com.marksy.os.ui.MarksyTheme
import com.marksy.os.ui.MarksyBadge
import com.marksy.os.ui.MarksyButton
import com.marksy.os.ui.MarksyButtonStyle
import com.marksy.os.ui.MarksyCard
import com.marksy.os.ui.MarksyCardHeader
import com.marksy.os.ui.MarksySize
import com.marksy.os.ui.MarksySpace
import com.marksy.os.ui.MarksyType
import com.marksy.os.ui.marksyCard
import com.marksy.os.ui.MarksyViewModel
import com.marksy.os.ui.MarksyViewModelFactory
import com.marksy.os.ui.RulesScreen
import com.marksy.os.ui.SmartInboxScreen
import com.marksy.os.ui.TimelineScreen
import com.marksy.os.ui.TradingIntelligenceScreen
import com.marksy.os.ui.toTradingInsight
import com.marksy.os.ui.MarketScreen
import com.marksy.os.ui.MarketTab
import com.marksy.os.ui.TradingFilters
import com.marksy.os.ui.LoginScreen

class MainActivity : ComponentActivity() {
    private var notificationAccessEnabled by mutableStateOf(false)
    private var whatsappConnectorEnabled by mutableStateOf(false)
    /** Set when a reminder notification is tapped; the event dialog opens for it. */
    private var pendingEventId by mutableStateOf<Long?>(null)
    /** Set when a plan reminder notification is tapped; the Plan tab opens. */
    private var openPlanRequest by mutableStateOf(false)
    /** Set when a price alert notification is tapped; that stock's page opens. */
    private var pendingSymbol by mutableStateOf<String?>(null)
    /** Set by the Ask tile, launcher shortcuts and the Pulse action: which surface to open. */
    private var pendingOpen by mutableStateOf<String?>(null)
    /** Set by a shared or picked screenshot or a finished screen capture: the tip candidate whose review opens. */
    private var pendingCaptureReview by mutableStateOf<Long?>(null)
    /** A fixed capture code to explain (e.g. `protected-screen`, `not-a-tip`); never captured text. */
    private var captureNotice by mutableStateOf<String?>(null)

    companion object {
        const val EXTRA_OPEN = "com.marksy.os.OPEN"
        const val EXTRA_REVIEW_CANDIDATE = "com.marksy.os.REVIEW_CANDIDATE"
        const val EXTRA_CAPTURE_NOTICE = "com.marksy.os.CAPTURE_NOTICE"
        const val OPEN_ASK = "ask"
        const val OPEN_BRIEFING = "briefing"
        const val OPEN_SETUPS = "setups"
        const val OPEN_FOLLOWING = "following"
        const val OPEN_IPOS = "ipos"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingEventId = intent?.getLongExtra(ReminderScheduler.EXTRA_EVENT_ID, -1L)?.takeIf { it >= 0 }
        openPlanRequest = intent?.getBooleanExtra(com.marksy.os.notification.PlanAlarmScheduler.EXTRA_OPEN_PLAN, false) == true
        pendingSymbol = intent?.getStringExtra(com.marksy.os.alerts.PriceAlertNotifier.EXTRA_OPEN_SYMBOL)
        pendingOpen = intent?.getStringExtra(EXTRA_OPEN)
        // A recreated screen keeps its open review but never replays the launch intent's review or notice.
        if (savedInstanceState == null) readCaptureExtras(intent)
        else pendingCaptureReview = savedInstanceState.getLong(EXTRA_REVIEW_CANDIDATE, -1L).takeIf { it > 0 }
        if (savedInstanceState == null) takeSharedImage(intent, identityApplies = true)
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                com.marksy.os.capture.CaptureRouting.pending.collect { outcome ->
                    com.marksy.os.capture.CaptureRouting.reviewCandidate(outcome)?.let { pendingCaptureReview = it }
                    com.marksy.os.capture.CaptureRouting.notice(outcome)?.let { captureNotice = it }
                }
            }
        }
        lifecycleScope.launch { runCatching { com.marksy.os.pulse.MarksyPulse.update(applicationContext) } }
        RetentionScheduler.schedule(applicationContext)
        lifecycleScope.launch { repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { com.marksy.os.alerts.PriceAlertStore.monitor(applicationContext) } }
        TradingDeliveryScheduler.schedule(applicationContext)
        EventIntelligenceWorker.schedule(applicationContext)
        com.marksy.os.alerts.TipAlertWorker.schedule(applicationContext)
        lifecycleScope.launch { runCatching { MarksyContainer.actions(applicationContext).recover() } }
        // OTPs expire in minutes, so retire while the app is on screen, not only in the daily worker.
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                val repository = MarksyContainer.repository(applicationContext)
                while (true) {
                    runCatching { repository.retireExpired() }
                    delay(60_000)
                }
            }
        }
        notificationAccessEnabled = NotificationListenerStatus.isEnabled(this)
        whatsappConnectorEnabled = WhatsAppConnectorStatus.isAccessibilityServiceEnabled(this)
        setContent { com.marksy.os.ui.MarksyMaterialTheme { MarksyApp() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getLongExtra(ReminderScheduler.EXTRA_EVENT_ID, -1L).takeIf { it >= 0 }?.let { pendingEventId = it }
        if (intent.getBooleanExtra(com.marksy.os.notification.PlanAlarmScheduler.EXTRA_OPEN_PLAN, false)) openPlanRequest = true
        intent.getStringExtra(com.marksy.os.alerts.PriceAlertNotifier.EXTRA_OPEN_SYMBOL)?.let { pendingSymbol = it }
        intent.getStringExtra(EXTRA_OPEN)?.let { pendingOpen = it }
        readCaptureExtras(intent)
        // getLaunchedFromPackage names the activity's first launcher, not this intent's sender.
        takeSharedImage(intent, identityApplies = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingCaptureReview?.let { outState.putLong(EXTRA_REVIEW_CANDIDATE, it) }
    }

    private fun readCaptureExtras(intent: Intent?) {
        intent?.getLongExtra(EXTRA_REVIEW_CANDIDATE, -1L)?.takeIf { it > 0 }?.let { pendingCaptureReview = it }
        intent?.getStringExtra(EXTRA_CAPTURE_NOTICE)?.let { captureNotice = it }
    }

    /** Path A (EPIC-037): an image shared to Marksy is recognized in memory and opens its review. */
    private fun takeSharedImage(intent: Intent?, identityApplies: Boolean) {
        if (intent == null || !com.marksy.os.capture.ShareIntake.isImageShare(intent.action, intent.type)) return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uri = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java) ?: return
        val hint = if (identityApplies && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            com.marksy.os.capture.ShareIntake.sourceHint(launchedFromPackage, packageName)
        } else null
        com.marksy.os.capture.CaptureRouting.intake(applicationContext, uri, com.marksy.os.capture.CaptureMethod.USER_SHARED_IMAGE, hint)
    }

    override fun onResume() {
        super.onResume()
        notificationAccessEnabled = NotificationListenerStatus.isEnabled(this)
        // Reinstalls/updates can leave access granted but the listener unbound.
        if (notificationAccessEnabled) MarksyNotificationListenerService.requestRebind(this)
        whatsappConnectorEnabled = WhatsAppConnectorStatus.isAccessibilityServiceEnabled(this)
    }

    private fun openBatterySettings() = startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    private fun openNotificationAccess() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    /** Clear All Data, and the phone half of Delete my account; the app starts over signed out. */
    private suspend fun wipeThisPhone() {
        TradingDeliveryScheduler.cancelPendingDelivery(applicationContext)
        com.marksy.os.data.LocalDataWipe.run(applicationContext)
        TradingDeliveryScheduler.schedule(applicationContext)
        recreate()
    }
    private fun openWhatsAppConnector() = startActivity(Intent(this, WhatsAppSettingsActivity::class.java))

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun MarksyApp() {
        val repository = remember { MarksyContainer.repository(applicationContext) }
        val learning = remember { MarksyContainer.learning(applicationContext) }
        val learningSettings = remember { LearningSettings(applicationContext) }
        val actionRepository = remember { MarksyContainer.actions(applicationContext) }
        val askRepository = remember { MarksyContainer.ask(applicationContext) }
        val briefingRepository = remember { MarksyContainer.briefing(applicationContext) }
        val plan = remember { MarksyContainer.plan(applicationContext) }
        val planItems by remember { plan.observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val watchlist = remember { MarksyContainer.watchlist(applicationContext) }
        val watchlists by remember { watchlist.observeLists() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val watchItems by remember { watchlist.observeItems() }.collectAsStateWithLifecycle(initialValue = emptyList())
        var contactsGranted by remember { mutableStateOf(com.marksy.os.plan.BirthdaySync.hasPermission(applicationContext)) }
        val vm: MarksyViewModel = viewModel(factory = MarksyViewModelFactory(
            repository, learning, learningSettings, actionRepository,
            ContextGraph(MarksyContainer.database(applicationContext).contextGraphDao())
        ))
        // Inbox off: Trading is the home tab and the Inbox slot only ever shows Captured tips.
        val inbox = Features.INBOX
        val homeTab = 0
        LaunchedEffect(Unit) {
            repository.stripStoredMarkup()
            repository.reclassifyIfClassifierChanged(getSharedPreferences("marksy_classifier", MODE_PRIVATE))
            // Newly trading rows are PENDING; hand them to delivery now rather than at the next periodic run.
            TradingDeliveryScheduler.requestImmediateDelivery(applicationContext)
            // Dues captured before Plan existed (or reclassified just now) become reminders; idempotent by dedupe key.
            if (inbox) runCatching {
                plan.revalidate { repository.event(it) }
                plan.backfill(repository.inCategory("REMINDERS"))
                plan.rescheduleAll()
                if (contactsGranted) com.marksy.os.plan.BirthdaySync.sync(applicationContext, plan)
            }
        }
        val actionMessage by vm.actionMessage.collectAsStateWithLifecycle()
        val learningProfile by vm.learningProfile.collectAsStateWithLifecycle(initialValue = PersonalLearning.Profile.EMPTY)
        val learningEnabled by vm.learningEnabled.collectAsStateWithLifecycle()
        val events by vm.recentEvents.collectAsStateWithLifecycle(initialValue = emptyList())
        val inboxEvents by vm.activeEvents.collectAsStateWithLifecycle(initialValue = emptyList())
        val snapshot by vm.dashboardSnapshot.collectAsStateWithLifecycle(initialValue = DashboardSnapshot.from(emptyList()))
        val timelineEvents by vm.timelineEvents.collectAsStateWithLifecycle(initialValue = emptyList())
        val historyEvents by vm.historyEvents.collectAsStateWithLifecycle(initialValue = emptyList())
        val trend by vm.notificationTrend.collectAsStateWithLifecycle(initialValue = NotificationTrend(0, 0, 0, List(7) { 0 }, 0))
        val categoryStats by vm.homeCategoryStats.collectAsStateWithLifecycle(initialValue = emptyMap())
        val capturedEvents by vm.capturedEvents.collectAsStateWithLifecycle(initialValue = emptyList())
        var showCaptureHealth by rememberSaveable { mutableStateOf(false) }
        val capturedNote = remember(capturedEvents) { com.marksy.os.ui.capturedNote(com.marksy.os.ui.CapturedModel.lanes(capturedEvents, System.currentTimeMillis())) }

        var locationGranted by remember { mutableStateOf(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
        val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { locationGranted = it }
        val weather by produceState<Weather?>(null, locationGranted) {
            while (locationGranted) {
                value = WeatherRepository.current(applicationContext) ?: value
                delay(30 * 60 * 1000L)
            }
        }

        // Marksy snapshot refreshes while the app is open; screens show honest states when it is missing.
        val marketRefresh = rememberRefreshState()
        val market by produceState<MarketState>(MarketState.Loading, marketRefresh.key) {
            while (true) {
                value = MarketRepository.fetch().let { fresh -> if (fresh is MarketState.Unavailable && value is MarketState.Loaded) value else fresh }
                marketRefresh.done()
                delay(5 * 60 * 1000L)
            }
        }
        val todayDigest = remember(inboxEvents) { DailyDigestModel.build(inboxEvents) }
        val askConversation = remember { mutableStateListOf<AskExchange>() }
        val tradingAsk = remember { mutableStateListOf<com.marksy.os.ask.TradingAsk.Exchange>() }

        var selectedTab by rememberSaveable { mutableIntStateOf(homeTab) }
        var inboxFilterName by rememberSaveable { mutableStateOf(if (inbox) SmartInboxModel.Filter.ALL.name else com.marksy.os.ui.InboxCapturedFilter) }
        var tradingFilter by rememberSaveable { mutableStateOf(TradingFilters.first()) }
        var openScope by rememberSaveable { mutableStateOf(com.marksy.os.ui.OpenScope.ALL) }
        var historyScope by rememberSaveable { mutableStateOf(com.marksy.os.ui.HistoryScope.ALL) }
        var scorecardQuery by rememberSaveable(stateSaver = com.marksy.os.ui.ScorecardQuerySaver) { mutableStateOf(com.marksy.os.market.ScorecardQuery()) }
        var scorecardTrail by rememberSaveable(stateSaver = com.marksy.os.ui.ScorecardTrailSaver) { mutableStateOf(emptyList<com.marksy.os.market.ScorecardSource>()) }
        var trustEcho by remember { mutableStateOf<com.marksy.os.market.ScorecardFilterEchoDto?>(null) }
        var marketTabName by rememberSaveable { mutableStateOf(MarketTab.OVERVIEW.name) }
        var marketSymbol by rememberSaveable { mutableStateOf<String?>(null) }
        var ipoNote by remember { mutableStateOf<String?>(null) }
        var stockQuery by rememberSaveable { mutableStateOf("") }
        // Back from a stock returns to where it was opened: earlier stocks (peers), then the page it came from.
        var stockTrail by rememberSaveable { mutableStateOf(listOf<String>()) }
        var stockReturn by rememberSaveable { mutableStateOf<String?>(null) }
        var stockReturnMarketTab by rememberSaveable { mutableStateOf<String?>(null) }
        var showTimeline by rememberSaveable { mutableStateOf(false) }
        var showCalendar by rememberSaveable { mutableStateOf(false) }
        var showInsights by rememberSaveable { mutableStateOf(false) }
        var showRules by rememberSaveable { mutableStateOf(false) }
        var showLearning by rememberSaveable { mutableStateOf(false) }
        var showMemory by rememberSaveable { mutableStateOf(false) }
        var showHealth by rememberSaveable { mutableStateOf(false) }
        var showValidation by rememberSaveable { mutableStateOf(false) }
        val validationRepository = remember { com.marksy.os.data.ValidationRepository(applicationContext) }
        val healthRepository = remember { com.marksy.os.data.HealthRepository(applicationContext) }
        val memoryRepository = remember { MarksyContainer.memory(applicationContext) }
        var showDigest by rememberSaveable { mutableStateOf(false) }
        var showBriefing by rememberSaveable { mutableStateOf(false) }
        var showGatewaySettings by rememberSaveable { mutableStateOf(false) }
        var showUpstox by rememberSaveable { mutableStateOf(false) }
        var showPractice by rememberSaveable { mutableStateOf(false) }
        var testThis by rememberSaveable { mutableStateOf<String?>(null) }
        var testThisName by rememberSaveable { mutableStateOf<String?>(null) }
        var testThisTip by rememberSaveable { mutableStateOf<String?>(null) }
        var testThisFromTip by rememberSaveable { mutableStateOf(false) }
        var showStrategies by rememberSaveable { mutableStateOf(false) }
        var strategyId by rememberSaveable { mutableStateOf<Int?>(null) }
        var strategyLabel by rememberSaveable { mutableStateOf<String?>(null) }
        // Ask moved off the bottom bar (Plan took its slot); it opens from the ✦ header icon.
        var showAsk by rememberSaveable { mutableStateOf(false) }
        var planView by rememberSaveable { mutableStateOf(com.marksy.os.ui.PlanViews.first()) }
        // Plan moved off the bottom bar (Watchlist took its slot); it opens from the header icon.
        var showPlan by rememberSaveable { mutableStateOf(false) }
        var watchView by rememberSaveable { mutableStateOf("") }
        var watchQuery by rememberSaveable { mutableStateOf("") }
        var addingPlan by remember { mutableStateOf(false) }
        var editingPlan by remember { mutableStateOf<com.marksy.os.data.local.PlanItemEntity?>(null) }
        val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            contactsGranted = granted
            if (granted) lifecycleScope.launch { runCatching { com.marksy.os.plan.BirthdaySync.sync(applicationContext, plan) } }
        }
        var selectedEvent by remember { mutableStateOf<NotificationEventEntity?>(null) }

        val openEvent: (NotificationEventEntity) -> Unit = { event ->
            selectedEvent = event
            if (!event.isRead) vm.setRead(event.id, true)
        }
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val showCaptureNotice: (String) -> Unit = remember(snackbar, scope) { { msg -> scope.launch { snackbar.showSnackbar(msg, duration = SnackbarDuration.Short) } } }
        val captureActions = com.marksy.os.ui.rememberCaptureActions(showCaptureNotice)
        val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(pendingEventId, inboxEvents) {
            val id = pendingEventId?.takeIf { inbox } ?: return@LaunchedEffect
            inboxEvents.firstOrNull { it.id == id }?.let { openEvent(it); pendingEventId = null }
        }
        // Inbox swipes act on a whole thread; one undo restores every row of it.
        val archiveThreadWithUndo: (List<NotificationEventEntity>) -> Unit = { rows ->
            vm.archiveThread(rows.map { it.id })
            scope.launch {
                if (snackbar.showSnackbar("Archived", actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) rows.forEach { vm.unarchive(it.id) }
            }
        }
        val resolveThreadWithUndo: (List<Long>) -> Unit = { ids ->
            val at = System.currentTimeMillis()
            vm.resolveThread(ids)
            scope.launch {
                if (snackbar.showSnackbar("Marked done", actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.undoResolve(ids, at)
            }
        }
        val snoozeThreadWithUndo: (List<Long>, Long) -> Unit = { ids, until ->
            val at = System.currentTimeMillis()
            vm.snoozeThread(ids, until)
            scope.launch {
                if (snackbar.showSnackbar("Snoozed", actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.undoSnooze(ids, at)
            }
        }
        // "Hide" drops a row from one page only; nothing changes in storage.
        var inboxHidden by rememberSaveable { mutableStateOf(listOf<Long>()) }
        var homeHidden by rememberSaveable { mutableStateOf(listOf<Long>()) }
        var marketHidden by rememberSaveable { mutableStateOf(listOf<Long>()) }
        val homeEvents = remember(events, homeHidden) { events.filterNot { it.id in homeHidden } }
        val homeSnapshot = remember(homeEvents) { DashboardSnapshot.from(homeEvents) }
        val openCategory: (String) -> Unit = { label ->
            inboxFilterName = SmartInboxModel.Filter.forCategoryLabel(label).name
            selectedTab = 1
        }

        // System back / swipe: close an open sub-screen, else return to Home, else exit.
        val hostOpen = showTimeline || showCalendar || showInsights || showRules || showDigest || showGatewaySettings || showLearning || showMemory || showHealth || showValidation || showBriefing || showUpstox || showAsk || showPlan || showPractice || testThis != null || showStrategies || strategyId != null
        // Loading Gemma takes seconds; start when Ask opens so the first question isn't the one that waits.
        LaunchedEffect(showAsk) {
            val gemma = com.marksy.os.ai.MediaPipeGemmaBackend.ID
            if (showAsk && inbox) runCatching {
                val ai = MarksyContainer.intelligence(applicationContext)
                if (ai.refresh().any { (info, state) -> info.id == gemma && state == com.marksy.os.ai.ModelState.READY }) ai.prepare(gemma)
            }
        }
        LaunchedEffect(openPlanRequest) { if (openPlanRequest) { showAsk = false; showPlan = inbox; planView = com.marksy.os.ui.PlanViews.first(); openPlanRequest = false } }
        // Phone test 2026-12-05: back from Settings opened over a strategy page went Home; it returns to the page it covered.
        var settingsReturn by remember { mutableStateOf<(() -> Unit)?>(null) }
        fun rememberSettingsReturn() {
            val tab = selectedTab; val strategies = showStrategies; val id = strategyId; val label = strategyLabel; val practice = showPractice
            val upstox = showUpstox; val test = testThis; val testName = testThisName; val testTip = testThisTip; val testFromTip = testThisFromTip
            settingsReturn = {
                selectedTab = tab; showStrategies = strategies; strategyId = id; strategyLabel = label; showPractice = practice
                showUpstox = upstox; testThis = test; testThisName = testName; testThisTip = testTip; testThisFromTip = testFromTip
            }
        }
        BackHandler(enabled = hostOpen || selectedTab != homeTab) {
            when {
                showAsk -> showAsk = false
                showPlan -> showPlan = false
                showBriefing -> showBriefing = false
                showValidation -> showValidation = false
                showHealth -> showHealth = false
                showMemory -> showMemory = false
                showLearning -> showLearning = false
                showTimeline -> showTimeline = false
                showCalendar -> showCalendar = false
                showInsights -> showInsights = false
                showRules -> showRules = false
                showDigest -> showDigest = false
                showUpstox -> showUpstox = false
                strategyId != null -> strategyId = null
                showPractice -> showPractice = false
                showStrategies -> showStrategies = false
                testThis != null -> testThis = null
                showGatewaySettings -> showGatewaySettings = false
                settingsReturn != null -> { settingsReturn?.invoke(); settingsReturn = null }
                selectedTab != homeTab -> selectedTab = homeTab
            }
        }
        val tabs = listOf(
            "Home" to Icons.Default.Home,
            "Inbox" to Icons.Default.Inbox,
            "Market" to Icons.Default.QueryStats,
            "Trading" to Icons.Default.ShowChart,
            "Trust" to Icons.Default.VerifiedUser
        )
        LaunchedEffect(selectedTab) { if (selectedTab != tabs.size) settingsReturn = null }
        val onWatchlist = selectedTab == 2 && marketTabName == MarketTab.WATCHLIST.name
        // The page title lives in the same bar as the Ask/profile icons -- one header row per
        // screen, like Home's -- instead of a second title row underneath.
        // One word each, so the header keeps room for its icons.
        val screenTitle = when {
            showValidation -> "Validation"
            showHealth -> "Health"
            showMemory -> "Memory"
            showLearning -> "Learning"
            showBriefing -> "Briefing"
            showTimeline -> "Timeline"
            showCalendar -> "Calendar"
            showInsights -> "Insights"
            showRules -> "Rules"
            showDigest -> "Digest"
            showUpstox -> "Upstox"
            strategyId != null -> "Strategy"
            showPractice -> "Practice"
            showStrategies -> "Strategies"
            testThis != null -> "Test this"
            showGatewaySettings -> "Account"
            showAsk -> "Ask"
            showPlan -> "Plan"
            selectedTab == 0 && !inbox -> "Marksy"
            selectedTab == 1 -> if (inbox) "Inbox" else "Captured"
            selectedTab == 2 -> "Market"
            selectedTab == 3 -> "Trading"
            selectedTab == 4 -> "Trust"
            selectedTab == tabs.size -> "Settings"
            else -> null
        }
        val picksScan by com.marksy.os.market.MarketIntelligenceRepository.latestScan.collectAsState()
        // Unfiltered, so the badge and note are right before the Inbox tab is ever opened.
        val inboxSummary = remember(inboxEvents, inboxHidden, learningProfile) {
            SmartInboxModel.lanes(inboxEvents.filterNot { it.id in inboxHidden }, profile = learningProfile).summary
        }
        val portfolioNote by com.marksy.os.ui.PortfolioChrome.note.collectAsStateWithLifecycle()
        val titleNote = when {
            showPlan -> planView
            testThis != null -> "On past prices"
            strategyId != null -> strategyLabel
            hostOpen -> null
            onWatchlist -> com.marksy.os.ui.watchlistLabel(watchView, watchlists, watchItems)
            selectedTab == 2 && marketTabName == MarketTab.STOCKS.name -> marketSymbol
            selectedTab == 2 && marketTabName == MarketTab.IPOS.name -> ipoNote
            selectedTab == 2 && marketTabName == MarketTab.PORTFOLIO.name -> portfolioNote
            // Overview, Updates: the section name, so every Market page carries its green label.
            selectedTab == 2 -> MarketTab.entries.firstOrNull { it.name == marketTabName }?.label
            selectedTab == 3 -> com.marksy.os.ui.tradingTitleNote(tradingFilter, picksScan, openScope, historyScope)
            selectedTab == 1 && (!inbox || inboxFilterName == com.marksy.os.ui.InboxCapturedFilter) -> capturedNote
            selectedTab == 4 -> com.marksy.os.ui.trustTitleNote(scorecardQuery, trustEcho)
            selectedTab == 1 -> com.marksy.os.ui.inboxTitleNote(inboxSummary, inboxFilterName)
            else -> null
        }
        val titleSub = if (!showPlan && !hostOpen && !onWatchlist && selectedTab == 4) com.marksy.os.ui.trustTitleSub(trustEcho) else null
        // Leaving a searchable page drops its half-typed query.
        val searchPage = when {
            hostOpen -> null
            onWatchlist -> 2
            selectedTab == 2 && marketTabName == MarketTab.STOCKS.name -> 4
            selectedTab == 2 && marketTabName == MarketTab.OVERVIEW.name -> 5
            else -> null
        }
        fun resetSearch() {
            watchQuery = ""
            stockQuery = marketSymbol.takeIf { marketTabName == MarketTab.STOCKS.name }.orEmpty()
        }
        LaunchedEffect(searchPage) { resetSearch() }
        // origin: a tab index, "ask", "briefing" or "practice".
        fun openStockFrom(symbol: String, origin: String) {
            stockReturn = origin; stockReturnMarketTab = marketTabName; stockTrail = emptyList()
            showAsk = false; showBriefing = false; showTimeline = false; showCalendar = false; showInsights = false; showDigest = false; testThis = null
            marketTabName = MarketTab.STOCKS.name; marketSymbol = symbol; stockQuery = symbol; selectedTab = 2
        }
        fun stockOrigin() = when { showAsk -> "ask"; showBriefing -> "briefing"; else -> selectedTab.toString() }
        LaunchedEffect(pendingOpen) {
            when (pendingOpen) {
                OPEN_ASK -> showAsk = inbox
                OPEN_BRIEFING -> { showAsk = false; showBriefing = inbox }
                OPEN_SETUPS -> { showAsk = false; showBriefing = false; tradingFilter = com.marksy.os.ui.TradingSetupsFilter; selectedTab = 3 }
                OPEN_IPOS -> { showAsk = false; showBriefing = false; marketTabName = MarketTab.IPOS.name; selectedTab = 2 }
                OPEN_FOLLOWING -> {
                    showAsk = false; showBriefing = false
                    tradingFilter = com.marksy.os.ui.TradingTipsFilter; openScope = com.marksy.os.ui.OpenScope.FOLLOWING; selectedTab = 3
                }
            }
            pendingOpen = null
        }
        LaunchedEffect(pendingSymbol) { pendingSymbol?.let { openStockFrom(it, stockOrigin()); pendingSymbol = null } }
        val practiceRequested by com.marksy.os.ui.PracticeNav.portfolio
        LaunchedEffect(practiceRequested) {
            if (practiceRequested) { showAsk = false; showBriefing = false; showUpstox = false; strategyId = null; showPractice = true; com.marksy.os.ui.PracticeNav.portfolio.value = false }
        }
        val strategyRequested by com.marksy.os.ui.StrategiesNav.detail
        LaunchedEffect(strategyRequested) {
            strategyRequested?.let { (id, label) -> strategyId = id; strategyLabel = label; com.marksy.os.ui.StrategiesNav.detail.value = null }
        }
        val testRequested by com.marksy.os.ui.TestThisNav.request
        LaunchedEffect(testRequested) {
            testRequested?.let { r ->
                testThis = r.symbol; testThisName = r.companyName; testThisTip = r.tipId; testThisFromTip = r.fromTip
                com.marksy.os.ui.TestThisNav.request.value = null
            }
        }
        fun stockBack() {
            val previous = stockTrail.lastOrNull()
            val origin = stockReturn
            when {
                previous != null -> { stockTrail = stockTrail.dropLast(1); marketSymbol = previous; stockQuery = previous }
                origin != null -> {
                    stockReturn = null; marketSymbol = null; stockQuery = ""
                    marketTabName = stockReturnMarketTab ?: MarketTab.OVERVIEW.name
                    when (origin) { "ask" -> showAsk = true; "briefing" -> showBriefing = true; "practice" -> showPractice = true; else -> selectedTab = origin.toInt() }
                }
                else -> { marketSymbol = null; stockQuery = ""; marketTabName = MarketTab.OVERVIEW.name }
            }
        }
        val onHome = inbox && selectedTab == 0 && !hostOpen

        // Live prices from the user's own Upstox token over one WebSocket, open only while the app
        // is in the foreground; screens just watch the keys they show.
        val upstoxStore = remember { UpstoxTokenStore(applicationContext) }
        var upstoxVersion by remember { mutableIntStateOf(0) }
        val upstoxConfigured = remember(upstoxVersion) { upstoxStore.hasToken() }
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(upstoxConfigured, upstoxVersion) {
            if (!upstoxConfigured) { UpstoxFeed.clear(); return@LaunchedEffect }
            UpstoxFeed.watch(UpstoxIndices.HOME.map { it.first })
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { UpstoxFeed.run { upstoxStore.getToken() } }
        }
        val feedQuotes by UpstoxFeed.quotes.collectAsStateWithLifecycle()
        val feedStatus by UpstoxFeed.status.collectAsStateWithLifecycle()
        val feedTickAt by UpstoxFeed.lastTickAt.collectAsStateWithLifecycle()
        val feedNseOpen by UpstoxFeed.nseOpen.collectAsStateWithLifecycle()
        val marketOpen = feedNseOpen ?: UpstoxFeed.isMarketOpen()
        val feedFreshness = com.marksy.os.ui.rememberFeedFreshness()
        val upstoxLive: UpstoxLiveState = when {
            !upstoxConfigured -> UpstoxLiveState.NotConfigured
            feedStatus is UpstoxFeed.Status.TokenRejected -> UpstoxLiveState.Failed((feedStatus as UpstoxFeed.Status.TokenRejected).reason, tokenRejected = true)
            feedQuotes.isNotEmpty() -> UpstoxLiveState.Live(feedQuotes, feedTickAt, streaming = feedFreshness == com.marksy.os.upstox.FeedFreshness.LIVE, marketOpen = marketOpen)
            feedStatus is UpstoxFeed.Status.Reconnecting -> UpstoxLiveState.Failed((feedStatus as UpstoxFeed.Status.Reconnecting).reason, tokenRejected = false)
            else -> UpstoxLiveState.Loading
        }

        // A tip's Trust chip opens that scorecard on the Trust tab, at the Lifetime record the chip shows.
        val openScorecard: (com.marksy.os.market.ScorecardSource) -> Unit = { source ->
            scorecardQuery = scorecardQuery.copy(period = com.marksy.os.market.ScorecardPeriod.LIFETIME, startDate = null, endDate = null, horizon = null)
            scorecardTrail = listOf(source); selectedTab = 4
        }
        val onMarket = selectedTab == 2
        var ipoCount by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(onMarket) {
            if (onMarket) (MarksyContainer.marketIntelligence(applicationContext).ipoStageCounts() as? com.marksy.os.market.MarketDataState.Loaded)
                ?.let { ipoCount = com.marksy.os.market.IpoLifecycle.actionableCount(it.value.byStage) }
        }
        val marketTabCounts = mapOf(
            MarketTab.WATCHLIST.name to com.marksy.os.ui.watchlistCurrentId(watchView, watchlists, watchItems)?.let { id -> watchItems.count { it.watchlistId == id } },
            MarketTab.IPOS.name to ipoCount,
            MarketTab.UPDATES.name to inboxEvents.count { it.category == "MARKET" && it.id !in marketHidden }
        )

        val headerState = rememberCollapsingHeaderState()
        LaunchedEffect(screenTitle) { headerState.reset() }

        com.marksy.os.ui.WatchlistAddHost(
            repository = watchlist,
            lists = watchlists,
            items = watchItems,
            currentListId = if (onWatchlist && !hostOpen) com.marksy.os.ui.watchlistCurrentId(watchView, watchlists, watchItems) else null,
            onAdded = { listId, message ->
                if (onWatchlist && !hostOpen) { watchView = listId.toString(); resetSearch() }
                else scope.launch { snackbar.showSnackbar(message, duration = SnackbarDuration.Short) }
            }
        ) {
        androidx.compose.runtime.CompositionLocalProvider(com.marksy.os.ui.LocalMarksySnackbar provides snackbar) {
        Scaffold(
            // Home's header is already the first item of its own list, so it scrolls natively.
            modifier = if (!onHome) Modifier.nestedScroll(headerState.connection) else Modifier,
            containerColor = MarksyTheme.Background,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                // Home's own header already carries the same icons to the same destinations
                // (onOpenAsk/onOpenProfile below) -- a second bar here would just duplicate it.
                if (!onHome) {
                    fun closeSubScreens() {
                        showTimeline = false; showCalendar = false; showInsights = false
                        showRules = false; showDigest = false; showGatewaySettings = false
                        showLearning = false; showMemory = false; showHealth = false; showValidation = false; showBriefing = false; showUpstox = false; showAsk = false; showPlan = false
                        showPractice = false; testThis = null; showStrategies = false; strategyId = null
                    }
                    Column(Modifier.fillMaxWidth().background(MarksyTheme.Surface)) {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .collapsingHeader(headerState)
                            .padding(horizontal = MarksySpace.Gutter, vertical = MarksySpace.Inner),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Market pages carry a small LIVE mark on the title, only while NSE is in session.
                        val titleLive = (selectedTab == 2 || selectedTab == 3) && !hostOpen && feedStatus is UpstoxFeed.Status.Live && marketOpen && feedQuotes.isNotEmpty()
                        // Bottom-bar pages drop their name (the selected tab already shows it); the note takes its slot.
                        val tabPage = !hostOpen && selectedTab in 1 until tabs.size
                        Row(Modifier.weight(1f), verticalAlignment = if (tabPage) Alignment.CenterVertically else Alignment.Top) {
                            if (!tabPage) Text(
                                screenTitle.orEmpty(),
                                color = MarksyTheme.TextPrimary,
                                style = MarksyType.Title,
                                maxLines = 1,
                                softWrap = false
                            )
                            titleNote?.let {
                                if (!tabPage) Spacer(Modifier.width(MarksySpace.Tight))
                                // The title keeps its width; a long note wraps, then ellipsizes. Trust names its counted window beneath.
                                Column(Modifier.weight(1f, fill = false)) {
                                    Text(
                                        it, color = MarksyTheme.PrimaryEmerald, style = if (tabPage) MarksyType.Lead else MarksyType.Caption,
                                        fontWeight = FontWeight.SemiBold, maxLines = if (tabPage) 1 else 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.let { m -> if (selectedTab == 1 && (!inbox || inboxFilterName == com.marksy.os.ui.InboxCapturedFilter)) m.clickable { showCaptureHealth = true } else m }
                                    )
                                    titleSub?.let { s -> Text(s, color = MarksyTheme.TextMuted, style = MarksyType.Meta, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                                }
                            }
                            if (titleLive) {
                                Spacer(Modifier.width(MarksySpace.Tight))
                                MarksyBadge("LIVE", MarksyTheme.OnAccent, MarksyTheme.PrimaryEmerald)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(MarksySpace.ListGap), verticalAlignment = Alignment.CenterVertically) {
                            if (com.marksy.os.practice.PracticeMode.on) com.marksy.os.ui.PracticePill { rememberSettingsReturn(); closeSubScreens(); selectedTab = tabs.size }
                            // The inbox Ask is parked with the inbox; the trading-only Ask has its own switch.
                            if (inbox || Features.ASK_TRADING) HeaderIconBadge(icon = Icons.Default.AutoAwesome, contentDescription = "Ask Marksy") { closeSubScreens(); showAsk = true }
                            if (inbox) HeaderIconBadge(icon = Icons.Default.EventNote, contentDescription = "Plan") { closeSubScreens(); showPlan = true }
                            HeaderIconBadge(icon = Icons.Default.Person, contentDescription = "Profile & settings") { rememberSettingsReturn(); closeSubScreens(); selectedTab = tabs.size }
                        }
                    }
                    }
                }
            },
            bottomBar = {
                Column {
                CaptureSessionBar()
                NavigationBar(
                    containerColor = MarksyTheme.Surface,
                    contentColor = MarksyTheme.TextSecondary
                ) {
                    (if (inbox) tabs.indices.toList() else listOf(0, 2, 3, 4)).forEach { index ->
                        val icon = tabs[index].second
                        val label = tabs[index].first
                        // A header page (Plan, Ask, Timeline…) covers the tab, so no tab shows as current.
                        val current = selectedTab == index && !hostOpen
                        NavigationBarItem(
                            selected = current,
                            onClick = {
                                // Tapping a tab also closes any open sub-screen (Timeline, Calendar, …).
                                showTimeline = false; showCalendar = false; showInsights = false
                                showRules = false; showDigest = false; showGatewaySettings = false
                                showLearning = false; showMemory = false; showHealth = false; showValidation = false; showBriefing = false; showUpstox = false; showAsk = false; showPlan = false
                                showPractice = false; testThis = null; showStrategies = false; strategyId = null
                                stockReturn = null; stockTrail = emptyList()
                                // Watchlist always opens on the fullest list.
                                if (index == 2) watchView = ""
                                selectedTab = index
                            },
                            icon = {
                                if (inbox && index == 1 && inboxSummary.needsYou > 0) {
                                    BadgedBox(badge = {
                                        Badge(containerColor = MarksyTheme.Negative, contentColor = MarksyTheme.TextPrimary) { Text("${inboxSummary.needsYou}", style = MarksyType.Caption) }
                                    }) { Icon(icon, contentDescription = "$label, ${inboxSummary.needsYou} need you", modifier = Modifier.size(MarksySize.IconLarge)) }
                                } else Icon(icon, contentDescription = label, modifier = Modifier.size(MarksySize.IconLarge))
                            },
                            label = { Text(label, style = MarksyType.Meta, fontWeight = if (current) FontWeight.Bold else FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MarksyTheme.OnAccent,
                                selectedTextColor = MarksyTheme.PrimaryEmerald,
                                indicatorColor = MarksyTheme.PrimaryEmerald,
                                unselectedIconColor = MarksyTheme.TextMuted,
                                unselectedTextColor = MarksyTheme.TextMuted
                            )
                        )
                    }
                }
                }
            }
        ) { scaffoldPadding ->
            // Every page below the shared top bar starts the same distance from it.
            val padding = if (onHome) scaffoldPadding
            else PaddingValues(top = scaffoldPadding.calculateTopPadding() + MarksySpace.ListGap, bottom = scaffoldPadding.calculateBottomPadding())
            when {
                showValidation -> Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) {
                    ValidationScreen(validationRepository, padding)
                }
                showHealth -> Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) {
                    HealthScreen(padding, market = remember { MarksyContainer.marketIntelligence(applicationContext) }) { healthRepository.report() }
                }
                showMemory -> Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) {
                    MemoryScreen(memoryRepository, padding)
                }
                showLearning -> Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) {
                    LearningScreen(
                        profile = learningProfile,
                        enabled = learningEnabled,
                        padding = padding,
                        onEnabledChanged = vm::setLearningEnabled,
                        onPreference = vm::setPreference,
                        onResetLearning = vm::resetLearning,
                        onClearCorrections = vm::clearCorrections,
                        aiStatus = remember { MarksyContainer.intelligence(applicationContext).status() }
                    )
                }
                showBriefing -> Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) {
                    BriefingScreen(
                        padding = padding,
                        load = { kind -> briefingRepository.briefing(kind) },
                        onOpenEvent = { id -> lifecycleScope.launch { repository.event(id)?.let(openEvent) } },
                        onOpenStock = { openStockFrom(it, "briefing") }
                    )
                }
                showTimeline -> TimelineHost(timelineEvents, padding, openEvent)
                showCalendar -> CalendarHost(historyEvents, padding, openEvent)
                showInsights -> InsightsHost(inboxEvents, padding, market) { showInsights = false; openCategory(it) }
                showRules -> RulesHost(padding, onOpenLearning = { showLearning = true }, onOpenMemory = { showMemory = true })
                showDigest -> DigestHost(
                    inboxEvents, padding,
                    onOpenInbox = { showDigest = false; inboxFilterName = it; selectedTab = 1 },
                    onOpenTrading = { showDigest = false; selectedTab = 3 },
                    onEventSelected = openEvent
                )
                showUpstox -> UpstoxScreen(upstoxStore, padding) { upstoxVersion++ }
                strategyId != null -> com.marksy.os.ui.StrategyDetailScreen(remember { MarksyContainer.marketIntelligence(applicationContext) }, strategyId ?: 0, padding)
                showPractice -> com.marksy.os.ui.PracticePortfolioScreen(
                    remember { MarksyContainer.marketIntelligence(applicationContext) }, padding,
                    onOpenTips = { showPractice = false; tradingFilter = com.marksy.os.ui.TradingTipsFilter; openScope = com.marksy.os.ui.OpenScope.ALL; selectedTab = 3 },
                    onOpenStrategies = { showPractice = false; showStrategies = true },
                    // Test this needs a stock; the watchlist leads to one.
                    onTestRule = { showPractice = false; marketTabName = MarketTab.WATCHLIST.name; selectedTab = 2 },
                    onOpenStock = { showPractice = false; openStockFrom(it, "practice") }
                )
                showStrategies -> com.marksy.os.ui.StrategiesScreen(remember { MarksyContainer.marketIntelligence(applicationContext) }, padding)
                testThis != null -> com.marksy.os.ui.TestThisScreen(
                    remember { MarksyContainer.marketIntelligence(applicationContext) }, testThis.orEmpty(), testThisName, testThisTip, testThisFromTip, padding
                )
                showGatewaySettings -> Column(Modifier.fillMaxSize().background(MarksyTheme.Background)) {
                    LoginScreen(
                        authRepository = remember { MarksyContainer.authRepository(applicationContext) },
                        padding = padding,
                        currentUserId = remember { com.marksy.os.gateway.AuthSessionStore(applicationContext).signedInUserId() },
                        onSignedIn = {
                            showGatewaySettings = false
                            TradingDeliveryScheduler.requestImmediateDelivery(applicationContext)
                        }
                    )
                }
                showAsk && !inbox && Features.ASK_TRADING -> com.marksy.os.ui.TradingAskScreen(
                    padding,
                    remember { com.marksy.os.ask.TradingAsk.Data(MarksyContainer.marketIntelligence(applicationContext)) { com.marksy.os.portfolio.PortfolioRepository(applicationContext).cached() } },
                    tradingAsk
                ) { o ->
                    showAsk = false
                    when (o) {
                        is com.marksy.os.ask.TradingAsk.Open.Trading -> { tradingFilter = o.view; selectedTab = 3 }
                        com.marksy.os.ask.TradingAsk.Open.Market -> { marketTabName = MarketTab.OVERVIEW.name; selectedTab = 2 }
                        com.marksy.os.ask.TradingAsk.Open.Holdings -> { marketTabName = MarketTab.PORTFOLIO.name; selectedTab = 2 }
                        is com.marksy.os.ask.TradingAsk.Open.Stock -> openStockFrom(o.symbol, "ask")
                        is com.marksy.os.ask.TradingAsk.Open.Source -> openScorecard(o.source)
                        com.marksy.os.ask.TradingAsk.Open.Practice -> showPractice = true
                        com.marksy.os.ask.TradingAsk.Open.Strategies -> showStrategies = true
                        is com.marksy.os.ask.TradingAsk.Open.Strategy -> { strategyId = o.versionId; strategyLabel = o.label }
                    }
                }
                showAsk && inbox -> AskMarksyScreen(
                    padding, inboxEvents, market, openEvent, askConversation,
                    askGrounded = { q, prev -> askRepository.ask(q, prev) },
                    askRouted = { q, prev, intents -> askRepository.askIf(q, prev, intents) },
                    loadEvent = { id -> repository.event(id) },
                    onAction = { a ->
                        showAsk = false
                        when (a.page) {
                            AskMarksy.Page.HOME -> selectedTab = homeTab
                            AskMarksy.Page.INBOX -> { if (inbox) inboxFilterName = a.arg ?: SmartInboxModel.Filter.ALL.name; selectedTab = 1 }
                            AskMarksy.Page.PLAN -> if (inbox) { planView = a.arg ?: com.marksy.os.ui.PlanViews.first(); showPlan = true }
                            AskMarksy.Page.TRADING -> {
                                val (view, scope) = com.marksy.os.ui.tradingRoute(a.arg)
                                tradingFilter = view; scope?.let { historyScope = it }; selectedTab = 3
                            }
                            AskMarksy.Page.MARKET -> { marketTabName = a.arg ?: MarketTab.OVERVIEW.name; selectedTab = 2 }
                            AskMarksy.Page.STOCK -> a.arg?.let { openStockFrom(it, "ask") } ?: run { marketTabName = MarketTab.WATCHLIST.name; selectedTab = 2 }
                            AskMarksy.Page.TRUST -> selectedTab = 4
                            AskMarksy.Page.SETTINGS -> selectedTab = tabs.size
                        }
                    }
                )
                showPlan -> com.marksy.os.ui.PlanScreen(
                    items = planItems,
                    padding = padding,
                    view = planView,
                    onViewSelected = { planView = it },
                    onAdd = { addingPlan = true },
                    onEdit = { editingPlan = it },
                    onStatus = { item, status -> lifecycleScope.launch { plan.setStatus(item.id, status) } },
                    contactsAccess = contactsGranted,
                    onImportBirthdays = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) }
                )
                selectedTab == 0 && !inbox -> com.marksy.os.ui.TradingHomeScreen(
                    repository = remember { MarksyContainer.marketIntelligence(applicationContext) }, market = market, liveIndices = upstoxLive, padding = padding,
                    onOpenTrading = { selectedTab = 3 },
                    onOpenMarket = { marketTabName = MarketTab.OVERVIEW.name; selectedTab = 2 },
                    onOpenCaptured = { selectedTab = 1 },
                    onOpenIpos = { marketTabName = MarketTab.IPOS.name; selectedTab = 2 },
                    onOpenSettings = { selectedTab = tabs.size },
                    onOpenPractice = { showPractice = true },
                    onOpenStrategies = { showStrategies = true }
                )
                selectedTab == 0 -> MarksyRefreshBox(marketRefresh, Modifier.fillMaxSize().padding(padding)) { DashboardScreen(
                    snapshot = homeSnapshot,
                    events = homeEvents,
                    onEventSelected = openEvent,
                    onCategorySelected = openCategory,
                    onOpenTimeline = { showTimeline = true },
                    onOpenCalendar = { showCalendar = true },
                    onOpenInsights = { showInsights = true },
                    trend = trend,
                    categoryStats = categoryStats,
                    weather = weather,
                    weatherAvailable = locationGranted,
                    onRequestWeather = { locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                    market = market,
                    liveIndices = upstoxLive,
                    todayDigest = todayDigest,
                    onOpenTrading = { marketTabName = MarketTab.OVERVIEW.name; selectedTab = 2 },
                    onOpenAsk = { showAsk = true },
                    onOpenProfile = { selectedTab = 5 },
                    onArchive = archiveThreadWithUndo,
                    onHide = { rows -> homeHidden = homeHidden + rows.map { it.id } },
                    onMarkRead = vm::markThreadSeen,
                    onMarkUnread = { ids -> ids.forEach { vm.setRead(it, false) } },
                    planItems = planItems,
                    onOpenPlan = { planView = com.marksy.os.ui.PlanViews.first(); showPlan = true },
                    onAddReminder = { addingPlan = true },
                    modifier = Modifier.fillMaxSize()
                ) }
                selectedTab == 1 && (!inbox || inboxFilterName == com.marksy.os.ui.InboxCapturedFilter) -> com.marksy.os.ui.CapturedInboxView(
                    capturedEvents, padding,
                    onFilterSelected = { if (inbox) inboxFilterName = it },
                    onOpenStock = { openStockFrom(it, "1") },
                    onRetry = { id -> vm.retryDelivery(id) { TradingDeliveryScheduler.requestImmediateDelivery(applicationContext) } },
                    onSendNow = { TradingDeliveryScheduler.requestImmediateDelivery(applicationContext) },
                    onAllowBackground = ::openBatterySettings,
                    showHealth = showCaptureHealth,
                    onHealthDismiss = { showCaptureHealth = false },
                    inbox = com.marksy.os.ui.rememberCaptureInbox(captureActions),
                    fetchTip = { id -> MarksyContainer.marketIntelligence(applicationContext).tipDetail(id) }
                )
                selectedTab == 1 -> SmartInboxScreen(
                    events = inboxEvents.filterNot { it.id in inboxHidden },
                    padding = padding,
                    onEventSelected = openEvent,
                    selectedFilterName = inboxFilterName,
                    onFilterSelected = { inboxFilterName = it },
                    onArchive = archiveThreadWithUndo,
                    onHide = { rows -> inboxHidden = inboxHidden + rows.map { it.id } },
                    learningProfile = learningProfile,
                    onOpenHistory = { showTimeline = true },
                    actions = remember(vm) {
                        InboxActions(
                            markSeen = vm::markThreadSeen,
                            markUnread = { ids -> ids.forEach { vm.setRead(it, false) } },
                            resolve = resolveThreadWithUndo,
                            reopen = vm::reopenThread,
                            snooze = snoozeThreadWithUndo,
                            archive = vm::archiveThread,
                            prefer = vm::setPreference
                        )
                    }
                )
                onWatchlist -> com.marksy.os.ui.WatchlistScreen(
                    repository = watchlist,
                    lists = watchlists,
                    items = watchItems,
                    padding = padding,
                    view = watchView,
                    onViewSelected = { watchView = it },
                    query = watchQuery,
                    onQueryChange = { watchQuery = it },
                    onOpenStock = { openStockFrom(it, "2") },
                    onSectionSelected = { marketTabName = it; stockTrail = emptyList(); stockReturn = null },
                    tabCounts = marketTabCounts
                )
                selectedTab == 3 -> MarksyRefreshBox(marketRefresh, Modifier.padding(top = padding.calculateTopPadding())) {
                    TradingIntelligenceScreen(
                        PaddingValues(bottom = padding.calculateBottomPadding()), market,
                        selectedFilter = tradingFilter,
                        onFilterSelected = { tradingFilter = it },
                        onOpenStock = { openStockFrom(it, "3") },
                        marketRepository = remember { MarksyContainer.marketIntelligence(applicationContext) },
                        openScope = openScope,
                        onOpenScopeChange = { openScope = it },
                        historyScope = historyScope,
                        onHistoryScopeChange = { historyScope = it },
                        onOpenScorecard = openScorecard
                    )
                }
                selectedTab == 2 -> MarketScreen(
                    repository = remember { MarksyContainer.marketIntelligence(applicationContext) },
                    padding = padding,
                    tabName = marketTabName,
                    onTabSelected = { marketTabName = it; stockTrail = emptyList(); stockReturn = null; if (it == MarketTab.WATCHLIST.name) watchView = "" },
                    selectedSymbol = marketSymbol,
                    onSymbolSelected = {
                        val from = marketSymbol
                        if (it != null && from != null && it != from) stockTrail = stockTrail + from
                        marketSymbol = it; stockQuery = it ?: ""
                    },
                    onSymbolBack = ::stockBack,
                    stockQuery = stockQuery,
                    onStockQueryChange = { stockQuery = it },
                    onStockSubmit = { stockQuery.trim().uppercase().takeIf { it.isNotEmpty() }?.let { marketSymbol = it; stockQuery = it } },
                    marketEvents = remember(inboxEvents, marketHidden) { inboxEvents.filter { it.category == "MARKET" && it.id !in marketHidden } },
                    stockEvents = remember(inboxEvents) { inboxEvents.filter { it.category == "MARKET" || it.category == "TRADING" } },
                    onEventSelected = openEvent,
                    onArchiveEvent = { archiveThreadWithUndo(listOf(it)) },
                    onHideEvent = { marketHidden = marketHidden + it.id },
                    onOpenStock = { openStockFrom(it, "2") },
                    onIpoNote = { ipoNote = it },
                    market = market,
                    liveIndices = upstoxLive,
                    tabCounts = marketTabCounts,
                    onOpenSetups = { tradingFilter = com.marksy.os.ui.TradingSetupsFilter; selectedTab = 3 },
                    onOpenScorecard = openScorecard
                )
                selectedTab == 4 -> com.marksy.os.ui.TrustScreen(
                    repository = remember { MarksyContainer.marketIntelligence(applicationContext) },
                    padding = padding,
                    query = scorecardQuery,
                    onQueryChange = { if (it.entity != scorecardQuery.entity) scorecardTrail = emptyList(); scorecardQuery = it },
                    trail = scorecardTrail,
                    onTrailChange = { scorecardTrail = it },
                    onOpenStock = { openStockFrom(it, "4") },
                    onEcho = { trustEcho = it }
                )
                else -> MoreScreen(
                    access = notificationAccessEnabled,
                    whatsappAccess = whatsappConnectorEnabled,
                    openAccess = ::openNotificationAccess,
                    openWhatsAppAccess = ::openWhatsAppConnector,
                    openGatewaySettings = { showGatewaySettings = true },
                    openUpstox = { showUpstox = true },
                    upstoxConnected = upstoxLive is UpstoxLiveState.Live,
                    upstoxConfigured = upstoxLive !is UpstoxLiveState.NotConfigured,
                    openHealth = { showHealth = true },
                    openValidation = { showValidation = true },
                    clearAll = ::wipeThisPhone,
                    deleteAccount = {
                        MarksyContainer.authRepository(applicationContext).deleteAccount()
                            .also { if (it == com.marksy.os.gateway.AccountDeletion.DELETED) wipeThisPhone() }
                    },
                    openTimeline = { showTimeline = true },
                    openCalendar = { showCalendar = true },
                    openInsights = { showInsights = true },
                    openRules = { showRules = true },
                    openDigest = { showDigest = true },
                    openBriefing = { showBriefing = true },
                    watchlist = watchlist,
                    watchlists = watchlists,
                    watchItems = watchItems,
                    padding = padding
                )
            }
        }
        }
        }

        selectedEvent?.let { opened ->
            // Follow the live row so Keep/Remind changes show immediately.
            val event = inboxEvents.firstOrNull { it.id == opened.id } ?: opened
            LaunchedEffect(event.id) { vm.clearActionMessage() }
            // Re-discovered after each action so the list reflects the new state (e.g. resolved).
            val available = remember(event, actionMessage) { vm.availableActions(event) }
            var relatedVersion by remember(event.id) { mutableIntStateOf(0) }
            val related by produceState(emptyList<com.marksy.os.data.local.ContextEntity>(), event.id, relatedVersion) { value = vm.relatedEntities(event.id) }
            val teaser by remember { MarksyContainer.database(applicationContext).captureDao().observeOpenWorkflows() }
                .collectAsStateWithLifecycle(emptyList())
            val workflow = teaser.firstOrNull { it.notificationEventId == event.id && it.state != com.marksy.os.capture.WorkflowState.REVIEW_REQUIRED.name }
            val canCapture = workflow != null && MarksyContainer.captureSources(applicationContext).resolve(workflow.sourcePackage)?.offersScreenCapture == true
            EventDetailDialog(
                event = event,
                onViewTip = workflow?.let { w -> { captureActions.view(w.id) } },
                onCaptureTip = if (canCapture) ({ captureActions.capture(workflow!!.id) }) else null,
                engineActions = available,
                related = related,
                onUnlinkEntity = { entityId -> vm.unlinkEntity(entityId, event.id); relatedVersion++ },
                actionMessage = actionMessage,
                onAction = { type, at, detail -> vm.runAction(event.id, type, at, detail) },
                onArchive = { vm.archive(event.id); selectedEvent = null },
                onUnarchive = { vm.unarchive(event.id); selectedEvent = null },
                onDismiss = { selectedEvent = null },
                onToggleKeep = { vm.setKept(event.id, !event.kept) },
                onSetReminder = { at ->
                    vm.setReminder(event.id, at)
                    lifecycleScope.launch { plan.mirrorFollowUp(event.id, event.title.ifBlank { event.sourceName }, at) }
                    if (at == null) {
                        ReminderScheduler.cancel(applicationContext, event.id)
                    } else {
                        ReminderScheduler.schedule(applicationContext, event.id, at)
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onMarkUnread = { vm.setRead(event.id, false) },
                onOpenStock = { symbol -> selectedEvent = null; openStockFrom(symbol, stockOrigin()) }
            )
        }

        pendingCaptureReview?.let { id ->
            androidx.compose.runtime.CompositionLocalProvider(com.marksy.os.ui.LocalMarksySnackbar provides snackbar) {
                com.marksy.os.ui.CaptureReviewHost(id) { pendingCaptureReview = null }
            }
        }
        LaunchedEffect(captureNotice) {
            val code = captureNotice ?: return@LaunchedEffect
            captureNotice = null
            scope.launch { snackbar.showSnackbar(com.marksy.os.capture.CaptureMessages.failure(code), duration = SnackbarDuration.Short) }
        }

        if (addingPlan || editingPlan != null) {
            val editing = editingPlan
            val close = { addingPlan = false; editingPlan = null }
            com.marksy.os.ui.PlanItemDialog(
                initial = editing,
                onDismiss = close,
                onSave = { kind, title, counterparty, amount, dueAt, recurrence ->
                    lifecycleScope.launch {
                        if (editing == null) plan.add(kind, title, counterparty, amount, dueAt, recurrence)
                        else plan.update(editing.copy(kind = kind.name, title = title.trim(), counterparty = counterparty, amountMinor = amount, dueAt = dueAt, recurrence = recurrence.name))
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    close()
                },
                onDelete = editing?.let { item -> { lifecycleScope.launch { plan.delete(item.id) }; close() } }
            )
        }

    }
}

@Composable private fun TimelineHost(events: List<NotificationEventEntity>, padding: PaddingValues, onEventSelected: (NotificationEventEntity) -> Unit) { Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())) { TimelineScreen(events, PaddingValues(), onEventSelected) } }
@Composable private fun CalendarHost(events: List<NotificationEventEntity>, padding: PaddingValues, onEventSelected: (NotificationEventEntity) -> Unit) { Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())) { CalendarScreen(events = events, padding = PaddingValues(), onEventSelected = onEventSelected) } }
@Composable private fun InsightsHost(events: List<NotificationEventEntity>, padding: PaddingValues, market: MarketState, onCategorySelected: (String) -> Unit) { Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) { InsightsScreen(events = events, padding = PaddingValues(bottom = padding.calculateBottomPadding()), market = market, onCategorySelected = onCategorySelected) } }
@Composable private fun RulesHost(padding: PaddingValues, onOpenLearning: () -> Unit, onOpenMemory: () -> Unit) { val links = rememberCollapsingHeaderState(); Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding()).nestedScroll(links.connection)) { Row(Modifier.collapsingHeader(links).padding(horizontal = MarksySpace.ListGap, vertical = MarksySpace.Inner)) { MarksyButton("What Marksy learned", onClick = onOpenLearning, style = MarksyButtonStyle.Text); MarksyButton("What Marksy remembers", onClick = onOpenMemory, style = MarksyButtonStyle.Text) }; RulesScreen(PaddingValues(bottom = padding.calculateBottomPadding())) } }
@Composable private fun DigestHost(events: List<NotificationEventEntity>, padding: PaddingValues, onOpenInbox: (String) -> Unit, onOpenTrading: () -> Unit, onEventSelected: (NotificationEventEntity) -> Unit) { Column(Modifier.fillMaxSize().background(MarksyTheme.Background).padding(top = padding.calculateTopPadding())) { DailyDigestScreen(events = events, padding = PaddingValues(bottom = padding.calculateBottomPadding()), onOpenInbox = onOpenInbox, onOpenTrading = onOpenTrading, onEventSelected = onEventSelected) } }

@Composable private fun MoreScreen(
    access: Boolean,
    whatsappAccess: Boolean,
    openAccess: () -> Unit,
    openWhatsAppAccess: () -> Unit,
    openGatewaySettings: () -> Unit,
    openUpstox: () -> Unit,
    upstoxConnected: Boolean,
    upstoxConfigured: Boolean,
    openHealth: () -> Unit,
    openValidation: () -> Unit,
    clearAll: suspend () -> Unit,
    deleteAccount: suspend () -> com.marksy.os.gateway.AccountDeletion,
    openTimeline: () -> Unit,
    openCalendar: () -> Unit,
    openInsights: () -> Unit,
    openRules: () -> Unit,
    openDigest: () -> Unit,
    openBriefing: () -> Unit,
    watchlist: com.marksy.os.watchlist.WatchlistRepository,
    watchlists: List<com.marksy.os.data.local.WatchlistEntity>,
    watchItems: List<com.marksy.os.data.local.WatchlistItemEntity>,
    padding: PaddingValues
) {
    val inbox = Features.INBOX
    var showClear by remember { mutableStateOf(false) }
    var managingWatchlists by remember { mutableStateOf(false) }
    var showZonePicker by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val signedInUserId = remember { com.marksy.os.gateway.AuthSessionStore(AppContext.get()).signedInUserId() }
    // Play policy: say what is read and get a yes before the system access screen.
    var disclosing by remember { mutableStateOf(false) }
    if (disclosing) com.marksy.os.ui.MarksyDialog(
        onDismissRequest = { disclosing = false },
        title = { Text("Before you turn this on") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
                com.marksy.os.ui.NotificationAccessDisclosure.LINES.forEach { Text(it, color = MarksyTheme.TextSecondary, style = MarksyType.Small) }
            }
        },
        confirmButton = { MarksyButton("Agree and continue", onClick = { disclosing = false; openAccess() }) },
        dismissButton = { MarksyButton("Not now", { disclosing = false }, style = MarksyButtonStyle.Text, color = MarksyTheme.TextPrimary) }
    )
    MarksyList(Modifier.background(MarksyTheme.Background).padding(padding)) {
        item {
            Text(if (inbox) "Rules, daily digest, insights and local data controls." else "Account, connections and local data.", color = MarksyTheme.TextSecondary, style = MarksyType.Small)
        }
        item {
            // Profile Banner Card
            MarksyCard(border = MarksyTheme.PrimaryEmerald, onClick = openGatewaySettings) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.marksy.os.ui.MarksyIconDisc(
                        Icons.Default.Person, MarksyTheme.PrimaryEmerald, MarksyTheme.BadgeTradingBg,
                        size = MarksySize.AvatarLarge, iconSize = MarksySize.IconLarge
                    )
                    Spacer(Modifier.width(MarksySpace.CardPadding))
                    Column(Modifier.weight(1f)) {
                        Text(signedInUserId ?: "Not signed in", color = MarksyTheme.TextPrimary, style = MarksyType.Lead, fontWeight = FontWeight.Bold)
                        Text(if (signedInUserId != null) "Signed in" else "Tap to sign in", color = MarksyTheme.PrimaryEmerald, style = MarksyType.Small)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.IconLarge))
                }
            }
        }
        item {
            val practice = com.marksy.os.practice.PracticeMode.on
            SettingsCard(
                "Mode", "",
                if (practice) "Practice money, ₹1,00,000. Orders are pretend: they fill at your live Upstox price or the official end-of-day price, less costs. Nothing reaches your broker."
                else "Real orders are not available yet. Your Upstox account stays read-only.",
                trailing = {
                    com.marksy.os.ui.MarksySegmented(listOf("Practice", "Real"), if (practice) "Practice" else "Real", {
                        com.marksy.os.practice.PracticeMode.set(if (it == "Practice") com.marksy.os.practice.TradingMode.PRACTICE else com.marksy.os.practice.TradingMode.REAL)
                    })
                }
            )
        }
        if (inbox) item { SettingsCard("Daily Digest", "TODAY", "Summary of today's notifications, built on this device.") { MarksyButton("Open Daily Digest", onClick = openDigest) } }
        if (inbox) item {
            val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
            var pulseOn by remember { mutableStateOf(com.marksy.os.pulse.MarksyPulse.enabled(context)) }
            val permission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
                scope.launch { com.marksy.os.pulse.MarksyPulse.update(context) }
            }
            SettingsCard("Marksy Pulse", if (pulseOn) "ON" else "OFF", "A quiet notification with today's summary and next due item, readable on the lock screen. While locked it shows only counts and the market.", trailing = {
                com.marksy.os.ui.MarksySwitch(
                    checked = pulseOn,
                    onCheckedChange = { on ->
                        pulseOn = on
                        scope.launch { com.marksy.os.pulse.MarksyPulse.setEnabled(context, on) }
                        if (on && android.os.Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                )
            })
        }
        if (inbox) item { SettingsCard("Daily Briefing", "LOCAL", "Morning, evening and overnight briefings built only from your notifications.") { MarksyButton("Open Briefing", onClick = openBriefing) } }
        item {
            SettingsCard(
                "Upstox market data",
                when { upstoxConnected -> "LIVE"; upstoxConfigured -> "SAVED"; else -> "OFF" },
                if (upstoxConfigured) "Live prices from your own Upstox token." else "Add your Upstox Analytics Token to see live prices. Connect Upstox shows how to get it."
            ) {
                MarksyButton(if (upstoxConfigured) "Manage Upstox" else "Connect Upstox", onClick = openUpstox)
            }
        }
        if (inbox) item { SettingsCard("Marksy Health", "LIVE", "Capture, connectors, processing, storage and battery status.") { MarksyButton("Open Health", onClick = openHealth) } }
        if (inbox) item { SettingsCard("30-day validation", "LOCAL", "Automatically collected accuracy, reliability and resource metrics.") { MarksyButton("Open Validation", onClick = openValidation) } }
        if (inbox) item { SettingsCard("Rules & Automation", "LOCAL", "Create custom rules to filter, group and route notifications.") { MarksyButton("Open Rules", onClick = openRules) } }
        item { SettingsCard("Notification access", if (access) "ON" else "OFF", if (!inbox) "Marksy reads tip messages only. Anything that is not a tip is ignored and not stored." else if (access) "Marksy OS can capture notifications." else "Enable notification access to start capturing.") { MarksyButton(if (access) "Manage Access" else "Open Access", onClick = { if (access) openAccess() else disclosing = true }) } }
        if (inbox) item { SettingsCard("WhatsApp connector", if (whatsappAccess) "ON" else "OPTIONAL", "Reads visible WhatsApp accessibility text for watchlist contacts.") { MarksyButton(if (whatsappAccess) "Manage Connector" else "Set Up Connector", onClick = openWhatsAppAccess) } }
        item {
            SettingsCard(
                "Marksy Account",
                if (signedInUserId != null) "SIGNED IN" else "NOT SIGNED IN",
                if (signedInUserId != null) "Signed in as $signedInUserId." else "Sign in to enable Trading delivery and Market Intelligence."
            ) {
                MarksyButton(if (signedInUserId != null) "Manage Account" else "Sign In", onClick = openGatewaySettings)
            }
        }
        if (inbox) item {
            val (first, second) = WorldClockSettings.zones.value
            val now = java.time.ZonedDateTime.now()
            SettingsCard("World clock", "${ClockZones.abbreviation(now.withZoneSameInstant(first))} / ${ClockZones.abbreviation(now.withZoneSameInstant(second))}", "Home shows ${ClockZones.cityName(first)} and ${ClockZones.cityName(second)}. Open the clocks to change either zone or convert a time.") {
                MarksyButton("Open World Clock", onClick = { showZonePicker = true })
            }
        }
        if (inbox) item { SettingsCard("Insights", "LOCAL", "Review notification patterns and attention levels.") { MarksyButton("Open Insights", onClick = openInsights) } }
        if (inbox) item { SettingsCard("Timeline", "LOCAL", "Review meaningful events chronologically.") { MarksyButton("Open Timeline", onClick = openTimeline) } }
        if (inbox) item { SettingsCard("Calendar", "LOCAL", "Browse retained notification history by day.") { MarksyButton("Open Calendar", onClick = openCalendar) } }
        item { SettingsCard("Watchlists", "${watchlists.size} LISTS", "Delete a watchlist and the stocks in it.") { MarksyButton("Manage Watchlists", onClick = { managingWatchlists = true }) } }
        item { SettingsCard("Local data", "7d / 30d", if (inbox) "Notifications expire after 7 days; trading events retained 30 days." else "Captured tips are kept for 30 days.") { MarksyButton(if (clearing) "Clearing…" else "Clear All Data", onClick = { showClear = true }, enabled = !clearing, color = MarksyTheme.Negative) } }
        item { com.marksy.os.ui.PrivacyRow() }
        item { com.marksy.os.ui.DeleteAccountRow(signedIn = signedInUserId != null, deleteAccount = deleteAccount) }
        item { com.marksy.os.ui.AboutRow() }
    }
    if (showZonePicker) com.marksy.os.ui.TimeZoneConverterDialog { showZonePicker = false }
    if (managingWatchlists) com.marksy.os.ui.ManageWatchlistsDialog(watchlist, watchlists, watchItems) { managingWatchlists = false }
    if (showClear) com.marksy.os.ui.ClearDataDialog(clearing, onConfirm = { clearing = true; scope.launch { try { clearAll() } finally { clearing = false; showClear = false } } }, onDismiss = { showClear = false })
}

@Composable private fun SettingsCard(title: String, status: String, description: String, trailing: (@Composable () -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    MarksyCard {
        MarksyCardHeader(title, trailing = { trailing?.invoke() ?: Text(status, color = MarksyTheme.PrimaryEmerald, style = MarksyType.Meta, fontWeight = FontWeight.Bold) })
        Text(description, color = MarksyTheme.TextSecondary, style = MarksyType.Small)
        action?.let { Spacer(Modifier.height(MarksySpace.Hair)); it() }
    }
}

@Composable internal fun EmptyState(title: String, message: String) {
    MarksyCard {
        Text(title, color = MarksyTheme.TextPrimary, style = MarksyType.Subhead, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(message, color = MarksyTheme.TextSecondary, style = MarksyType.Small, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
