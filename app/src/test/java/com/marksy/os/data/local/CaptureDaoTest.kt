package com.marksy.os.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaptureDaoTest {
    private lateinit var db: MarksyDatabase
    private lateinit var dao: CaptureDao
    private val t0 = 1_790_000_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MarksyDatabase::class.java).allowMainThreadQueries().build()
        dao = db.captureDao()
    }

    @After
    fun tearDown() = db.close()

    private fun evidence(hash: String? = "h1", at: Long = t0) = CaptureEvidenceEntity(
        method = "USER_SHARED_IMAGE", sourcePackage = null, sourceName = null, sourceVerified = false, capturedAt = at,
        evidenceRef = "sha256:$hash", contentHash = hash, state = "REVIEW_REQUIRED", updatedAt = at
    )

    private fun candidate(evidenceId: Long, at: Long = t0) = TipCandidateEntity(
        evidenceId = evidenceId, method = "USER_SHARED_IMAGE", sourcePackage = null, sourceName = null, sourceVerified = false,
        capturedAt = at, evidenceRef = "sha256:h1", extractedText = "x", confidence = .5, symbol = "ABC", side = "BUY", entry = 500.0,
        target = 650.0, stopLoss = 470.0, horizon = null, visibleTimestamp = null, ambiguities = "", state = "REVIEW_REQUIRED", updatedAt = at
    )

    private fun workflow(key: String = "k1") = CaptureWorkflowEntity(
        sourcePackage = "com.research.app", sourceKey = key, notificationEventId = 7, reason = "TEASER", state = "NEEDS_SOURCE_VIEW",
        createdAt = t0, updatedAt = t0
    )

    @Test
    fun workflowIsUniquePerNotificationSourceKey() = runBlocking {
        val id = dao.insertWorkflow(workflow())
        assertEquals(-1L, dao.insertWorkflow(workflow()))
        assertEquals(id, dao.workflowBySource("com.research.app", "k1")!!.id)
        assertEquals(1, dao.moveWorkflow(id, "NEEDS_SOURCE_VIEW", "USER_OPENED_SOURCE", null, t0 + 1))
        // A stale caller can never move a workflow from a state it has already left.
        assertEquals(0, dao.moveWorkflow(id, "NEEDS_SOURCE_VIEW", "CAPTURE_REQUESTED", null, t0 + 2))
    }

    @Test
    fun candidateFoundByContentHashAndDeliveryClaimedOnce() = runBlocking {
        val candidateId = dao.insertCandidate(candidate(dao.insertEvidence(evidence())))
        assertEquals(candidateId, dao.candidateIdByHash("h1", t0 - 1))
        assertNull(dao.candidateIdByHash("h1", t0 + 1))
        assertNull(dao.candidateIdByHash("other", t0 - 1))

        dao.updateCandidate(dao.candidate(candidateId)!!.copy(state = "ACCEPTED", deliveryState = DeliveryState.PENDING.name))
        assertEquals(listOf(candidateId), dao.findPendingDelivery(5).map { it.id })
        assertEquals(1, dao.claimPendingDelivery(candidateId, 1, t0))
        assertEquals(0, dao.claimPendingDelivery(candidateId, 1, t0))
        assertEquals(1, dao.updateInFlightDelivery(candidateId, DeliveryState.DELIVERED.name, 1, t0))
        assertEquals(DeliveryState.DELIVERED.name, dao.candidate(candidateId)!!.deliveryState)
    }

    @Test
    fun pruneKeepsAcceptedCapturesThirtyDaysAndEverythingElseSeven() = runBlocking {
        val day = 24 * 60 * 60 * 1000L
        val now = t0 + 40 * day
        suspend fun capture(state: String, age: Long): Pair<Long, Long> {
            val evidenceId = dao.insertEvidence(evidence(hash = "h$state$age", at = now - age * day))
            return evidenceId to dao.insertCandidate(candidate(evidenceId, at = now - age * day).copy(state = state))
        }
        val accepted = capture("ACCEPTED", 10)
        val oldAccepted = capture("ACCEPTED", 31)
        val expired = capture("EXPIRED", 8)
        val failed = dao.insertEvidence(evidence(hash = null, at = now - 6 * day).copy(state = "FAILED"))
        val keptWorkflow = dao.insertWorkflow(workflow("a").copy(state = "ACCEPTED", createdAt = now - 10 * day))
        val oldWorkflow = dao.insertWorkflow(workflow("b").copy(state = "EXPIRED", createdAt = now - 8 * day))

        dao.pruneExpired(now)

        assertEquals(accepted.second, dao.candidate(accepted.second)?.id)
        assertEquals(accepted.first, dao.evidence(accepted.first)?.id)
        listOf(oldAccepted, expired).forEach { (evidenceId, candidateId) ->
            assertNull(dao.candidate(candidateId))
            assertNull(dao.evidence(evidenceId))
        }
        assertEquals(failed, dao.evidence(failed)?.id)
        assertEquals(keptWorkflow, dao.workflow(keptWorkflow)?.id)
        assertNull(dao.workflow(oldWorkflow))
    }

    // Nothing went to Marksy, so an approved option call is the only copy: it outlives the 30-day capture cleanup.
    @Test
    fun anApprovedOptionCallOutlivesTheCaptureCleanup() = runBlocking {
        val day = 24 * 60 * 60 * 1000L
        val now = t0 + 400 * day
        suspend fun capture(hash: String, state: String, age: Long, ambiguities: String = ""): Pair<Long, Long> {
            val evidenceId = dao.insertEvidence(evidence(hash = hash, at = now - age * day))
            return evidenceId to dao.insertCandidate(candidate(evidenceId, at = now - age * day).copy(state = state, ambiguities = ambiguities))
        }
        val option = capture("opt", "ACCEPTED", 365, "missing-target,option-contract")
        val recentOption = capture("new", "ACCEPTED", 10, "option-contract")
        val stock = capture("stk", "ACCEPTED", 31)
        val rejectedOption = capture("rej", "REJECTED", 8, "option-contract")
        val confirmedStock = capture("cfm", "ACCEPTED", 31, "option-contract,stock-confirmed")

        dao.pruneExpired(now)

        // Reviewed fields and status stay until the user removes the tip; the recognized text goes after 30 days.
        val kept = dao.candidate(option.second)!!
        assertEquals(listOf("ABC", "BUY", "ACCEPTED", "missing-target,option-contract"), listOf(kept.symbol, kept.side, kept.state, kept.ambiguities))
        assertEquals(listOf(500.0, 650.0, 470.0), listOf(kept.entry, kept.target, kept.stopLoss))
        assertNull(kept.extractedText)
        assertEquals("x", dao.candidate(recentOption.second)?.extractedText)
        assertEquals(option.first, dao.evidence(option.first)?.id)
        assertEquals(listOf(recentOption.second, option.second), dao.observeKeptOptions().first().map { it.id })
        listOf(stock, rejectedOption, confirmedStock).forEach { (evidenceId, candidateId) ->
            assertNull(dao.candidate(candidateId))
            assertNull(dao.evidence(evidenceId))
        }
    }

    @Test
    fun removingAKeptOptionDeletesTheTipAndItsScreenshotHashOnly() = runBlocking {
        suspend fun add(hash: String, state: String, ambiguities: String): Pair<Long, Long> {
            val evidenceId = dao.insertEvidence(evidence(hash))
            return evidenceId to dao.insertCandidate(candidate(evidenceId).copy(state = state, ambiguities = ambiguities))
        }
        val option = add("r1", "ACCEPTED", "option-contract")
        val stock = add("r2", "ACCEPTED", "")
        val toReview = add("r3", "REVIEW_REQUIRED", "option-contract")

        assertEquals(true, dao.removeKeptOption(option.second))
        assertNull(dao.candidate(option.second))
        assertNull(dao.evidence(option.first))
        // Only an approved option call can be removed this way; anything else is left as it is.
        listOf(stock, toReview).forEach { (evidenceId, candidateId) ->
            assertEquals(false, dao.removeKeptOption(candidateId))
            assertEquals(candidateId, dao.candidate(candidateId)?.id)
            assertEquals(evidenceId, dao.evidence(evidenceId)?.id)
        }
    }

    @Test
    fun keptOptionsAreOnlyApprovedOptionCalls() = runBlocking {
        suspend fun add(hash: String, state: String, ambiguities: String) =
            dao.insertCandidate(candidate(dao.insertEvidence(evidence(hash))).copy(state = state, ambiguities = ambiguities))
        val kept = add("o1", "ACCEPTED", "missing-target,option-contract")
        add("o2", "ACCEPTED", "")
        add("o3", "REVIEW_REQUIRED", "option-contract")
        add("o4", "REJECTED", "option-contract")
        // Confirmed as a stock tip in review: an ordinary capture, not a kept option.
        val confirmed = add("o5", "ACCEPTED", "option-contract,stock-confirmed")

        assertEquals(listOf(kept), dao.observeKeptOptions().first().map { it.id })
        assertEquals(false, dao.removeKeptOption(confirmed))
        assertEquals(confirmed, dao.candidate(confirmed)?.id)
    }

    @Test
    fun migrationFrom8CreatesCaptureTablesThatPassRoomValidation() {
        val context = RuntimeEnvironment.getApplication()
        val name = "capture-migration.db"
        context.deleteDatabase(name)
        Room.databaseBuilder(context, MarksyDatabase::class.java, name).build().apply { openHelper.writableDatabase; close() }
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            listOf("capture_evidence", "tip_candidates", "capture_workflows").forEach { raw.execSQL("DROP TABLE $it") }
            raw.version = 8
        }
        val migrated = Room.databaseBuilder(context, MarksyDatabase::class.java, name)
            .addMigrations(MarksyDatabase.MIGRATION_8_9, MarksyDatabase.MIGRATION_9_10).allowMainThreadQueries().build()
        try {
            val captureDao = migrated.captureDao()
            val id = runBlocking { captureDao.insertCandidate(candidate(captureDao.insertEvidence(evidence()))) }
            assertEquals("ABC", runBlocking { captureDao.candidate(id) }!!.symbol)
            runBlocking { captureDao.insertWorkflow(workflow()) }
            assertEquals(-1L, runBlocking { captureDao.insertWorkflow(workflow()) })
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
