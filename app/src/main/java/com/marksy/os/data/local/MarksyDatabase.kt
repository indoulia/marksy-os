package com.marksy.os.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [NotificationEventEntity::class, LearningSignalEntity::class, LearningOverrideEntity::class, EventActionEntity::class, ContextEntity::class, ContextLink::class, ContextRelation::class, RuleExecutionEntity::class, AiInvocationEntity::class, MemoryEntryEntity::class, ConnectorEventEntity::class, MetricCounterEntity::class, PlanItemEntity::class, WatchlistEntity::class, WatchlistItemEntity::class, CaptureEvidenceEntity::class, TipCandidateEntity::class, CaptureWorkflowEntity::class],
    version = 10,
    exportSchema = false
)
abstract class MarksyDatabase : RoomDatabase() {
    abstract fun notificationEventDao(): NotificationEventDao
    abstract fun learningDao(): LearningDao
    abstract fun eventActionDao(): EventActionDao
    abstract fun contextGraphDao(): ContextGraphDao
    abstract fun ruleExecutionDao(): RuleExecutionDao
    abstract fun aiInvocationDao(): AiInvocationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun connectorDao(): ConnectorDao
    abstract fun metricsDao(): MetricsDao
    abstract fun planItemDao(): PlanItemDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun captureDao(): CaptureDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE notification_events ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_notification_events_archived ON notification_events(archived)")
            }
        }

        // EPIC-010..023 derived-intelligence schema. Additive and idempotent, so it is safe both as the
        // 2->3 step and as a repair inside 3->4 for installs that ran the pre-merge gateway branch's v3.
        private fun applyIntelligenceSchema(database: SupportSQLiteDatabase) {
            val lifecycleAdded = addColumn(database, "lifecycleState", "TEXT NOT NULL DEFAULT 'ACTIVE'")
            addColumn(database, "lifecycleUpdatedAt", "INTEGER")
            addColumn(database, "lifecycleReason", "TEXT")
            addColumn(database, "importanceScore", "INTEGER NOT NULL DEFAULT 0")
            addColumn(database, "intelligenceConfidence", "REAL NOT NULL DEFAULT 0")
            addColumn(database, "threadKey", "TEXT")
            addColumn(database, "correlationKey", "TEXT")
            addColumn(database, "duplicateOfId", "INTEGER")
            addColumn(database, "intelligenceJson", "TEXT")
            addColumn(database, "intelligenceVersion", "INTEGER NOT NULL DEFAULT 0")
            addColumn(database, "snoozedUntil", "INTEGER")
            if (lifecycleAdded) database.execSQL("UPDATE notification_events SET lifecycleState = 'ARCHIVED' WHERE archived = 1")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_notification_events_threadKey ON notification_events(threadKey)")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_notification_events_correlationKey ON notification_events(correlationKey)")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_notification_events_lifecycleState ON notification_events(lifecycleState)")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_notification_events_intelligenceVersion ON notification_events(intelligenceVersion)")
            // EPIC-012 learning history + explicit corrections.
            database.execSQL("CREATE TABLE IF NOT EXISTS `learning_signals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `eventId` INTEGER NOT NULL, `subjectType` TEXT NOT NULL, `subjectKey` TEXT NOT NULL, `label` TEXT NOT NULL, `signal` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_learning_signals_eventId_subjectType_signal` ON `learning_signals` (`eventId`, `subjectType`, `signal`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_signals_subjectType_subjectKey` ON `learning_signals` (`subjectType`, `subjectKey`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_signals_createdAt` ON `learning_signals` (`createdAt`)")
            // EPIC-021..023 connector lifecycle log and daily metric counters.
            database.execSQL("CREATE TABLE IF NOT EXISTS `connector_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `connectorId` TEXT NOT NULL, `adapterId` TEXT, `type` TEXT NOT NULL, `detail` TEXT, `at` INTEGER NOT NULL)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_connector_events_connectorId_at` ON `connector_events` (`connectorId`, `at`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_connector_events_at` ON `connector_events` (`at`)")
            database.execSQL("CREATE TABLE IF NOT EXISTS `metric_counters` (`day` TEXT NOT NULL, `scope` TEXT NOT NULL, `metric` TEXT NOT NULL, `value` INTEGER NOT NULL, PRIMARY KEY(`day`, `scope`, `metric`))")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_metric_counters_metric` ON `metric_counters` (`metric`)")
            // EPIC-020 personal memory.
            database.execSQL("CREATE TABLE IF NOT EXISTS `memory_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, `memoryKey` TEXT NOT NULL, `label` TEXT NOT NULL, `confidence` REAL NOT NULL, `firstObservedAt` INTEGER NOT NULL, `lastObservedAt` INTEGER NOT NULL, `observations` INTEGER NOT NULL, `expiresAt` INTEGER, `origin` TEXT NOT NULL, `state` TEXT NOT NULL, `detailJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL)")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_memory_entries_kind_memoryKey` ON `memory_entries` (`kind`, `memoryKey`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_entries_state` ON `memory_entries` (`state`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_entries_expiresAt` ON `memory_entries` (`expiresAt`)")
            // EPIC-019 AI invocation metrics (no content).
            database.execSQL("CREATE TABLE IF NOT EXISTS `ai_invocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `task` TEXT NOT NULL, `modelId` TEXT, `modelVersion` TEXT, `templateId` TEXT NOT NULL, `templateVersion` INTEGER NOT NULL, `outcome` TEXT NOT NULL, `latencyMs` INTEGER NOT NULL, `confidence` REAL, `at` INTEGER NOT NULL)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_invocations_at` ON `ai_invocations` (`at`)")
            // EPIC-018 rule audit trail.
            database.execSQL("CREATE TABLE IF NOT EXISTS `rule_executions` (`ruleId` TEXT NOT NULL, `ruleVersion` INTEGER NOT NULL, `eventId` INTEGER NOT NULL, `action` TEXT NOT NULL, `trigger` TEXT NOT NULL, `applied` INTEGER NOT NULL, `note` TEXT, `executedAt` INTEGER NOT NULL, PRIMARY KEY(`ruleId`, `ruleVersion`, `eventId`))")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_rule_executions_eventId` ON `rule_executions` (`eventId`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_rule_executions_executedAt` ON `rule_executions` (`executedAt`)")
            // EPIC-015 context graph.
            database.execSQL("CREATE TABLE IF NOT EXISTS `context_entities` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `canonicalKey` TEXT NOT NULL, `displayName` TEXT NOT NULL, `confidence` REAL NOT NULL, `firstSeenAt` INTEGER NOT NULL, `lastSeenAt` INTEGER NOT NULL, `mentionCount` INTEGER NOT NULL, `sourceCount` INTEGER NOT NULL, `mergedIntoId` INTEGER)")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_context_entities_type_canonicalKey` ON `context_entities` (`type`, `canonicalKey`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_context_entities_mergedIntoId` ON `context_entities` (`mergedIntoId`)")
            database.execSQL("CREATE TABLE IF NOT EXISTS `context_links` (`entityId` INTEGER NOT NULL, `eventId` INTEGER NOT NULL, `sourcePackage` TEXT NOT NULL, `confidence` REAL NOT NULL, `signal` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`entityId`, `eventId`))")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_context_links_eventId` ON `context_links` (`eventId`)")
            database.execSQL("CREATE TABLE IF NOT EXISTS `context_relations` (`fromId` INTEGER NOT NULL, `toId` INTEGER NOT NULL, `weight` INTEGER NOT NULL, `confidence` REAL NOT NULL, `lastSeenAt` INTEGER NOT NULL, PRIMARY KEY(`fromId`, `toId`))")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_context_relations_toId` ON `context_relations` (`toId`)")
            // EPIC-014 action history / audit trail.
            database.execSQL("CREATE TABLE IF NOT EXISTS `event_actions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `eventId` INTEGER NOT NULL, `type` TEXT NOT NULL, `state` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `scheduledFor` INTEGER, `detail` TEXT, `error` TEXT, `attempts` INTEGER NOT NULL)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_event_actions_eventId` ON `event_actions` (`eventId`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_event_actions_state` ON `event_actions` (`state`)")
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_event_actions_type` ON `event_actions` (`type`)")
            database.execSQL("CREATE TABLE IF NOT EXISTS `learning_overrides` (`subjectType` TEXT NOT NULL, `subjectKey` TEXT NOT NULL, `preference` TEXT NOT NULL, `label` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`subjectType`, `subjectKey`))")
        }

        /** Adds a column only if absent; returns true when it was added. */
        private fun addColumn(database: SupportSQLiteDatabase, name: String, definition: String, table: String = "notification_events"): Boolean {
            database.query("PRAGMA table_info($table)").use { c ->
                val nameIndex = c.getColumnIndex("name")
                while (c.moveToNext()) if (c.getString(nameIndex) == name) return false
            }
            database.execSQL("ALTER TABLE $table ADD COLUMN $name $definition")
            return true
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) = applyIntelligenceSchema(database)
        }

        // Inbox read/keep/reminder state (was the gateway branch's 2->3; renumbered after EPIC-010..023's 2->3).
        // Devices that ran the old gateway v3 already have these columns but lack the intelligence schema, which is
        // repaired here. Existing rows start read so the upgrade doesn't turn the whole inbox bold.
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                applyIntelligenceSchema(database)
                if (addColumn(database, "isRead", "INTEGER NOT NULL DEFAULT 0")) database.execSQL("UPDATE notification_events SET isRead = 1")
                addColumn(database, "kept", "INTEGER NOT NULL DEFAULT 0")
                addColumn(database, "remindAt", "INTEGER")
            }
        }

        // Reminders & to-do store; existing "Remind me" reminders are carried over as follow-ups.
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plan_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, `counterparty` TEXT, `amountMinor` INTEGER, `dueAt` INTEGER, `recurrence` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, `origin` TEXT NOT NULL, `sourceEventId` INTEGER, `dedupeKey` TEXT, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `completedAt` INTEGER)"
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_plan_items_dedupeKey` ON `plan_items` (`dedupeKey`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_items_status` ON `plan_items` (`status`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_items_dueAt` ON `plan_items` (`dueAt`)")
                database.execSQL(
                    "INSERT OR IGNORE INTO plan_items (kind, title, counterparty, dueAt, recurrence, status, origin, sourceEventId, dedupeKey, createdAt, updatedAt) " +
                        "SELECT 'FOLLOW_UP', CASE WHEN title = '' THEN sourceName ELSE title END, sourceName, remindAt, 'NONE', 'TODO', 'REMIND_ME', id, " +
                        "'remind|' || id, createdAt, createdAt FROM notification_events WHERE remindAt IS NOT NULL"
                )
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `watchlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watchlist_items` (`watchlistId` INTEGER NOT NULL, `symbol` TEXT NOT NULL, `name` TEXT, " +
                        "`addedAt` INTEGER NOT NULL, PRIMARY KEY(`watchlistId`, `symbol`))"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_watchlist_items_symbol` ON `watchlist_items` (`symbol`)")
            }
        }

        // Tip capture sends group chats only; rows captured before this have unknown group-ness and stay local.
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addColumn(database, "chatGroup", "INTEGER")
            }
        }

        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addColumn(database, "deliveryNote", "TEXT")
            }
        }

        // EPIC-036 capture evidence, tip candidates and notification-to-screen workflows.
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `capture_evidence` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `method` TEXT NOT NULL, " +
                        "`sourcePackage` TEXT, `sourceName` TEXT, `sourceVerified` INTEGER NOT NULL, `capturedAt` INTEGER NOT NULL, `evidenceRef` TEXT NOT NULL, " +
                        "`contentHash` TEXT, `notificationEventId` INTEGER, `workflowId` INTEGER, `state` TEXT NOT NULL, `failureCode` TEXT, `updatedAt` INTEGER NOT NULL)"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_capture_evidence_contentHash` ON `capture_evidence` (`contentHash`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_capture_evidence_capturedAt` ON `capture_evidence` (`capturedAt`)")
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tip_candidates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `evidenceId` INTEGER NOT NULL, " +
                        "`method` TEXT NOT NULL, `sourcePackage` TEXT, `sourceName` TEXT, `sourceVerified` INTEGER NOT NULL, `capturedAt` INTEGER NOT NULL, " +
                        "`evidenceRef` TEXT NOT NULL, `notificationEventId` INTEGER, `workflowId` INTEGER, `extractedText` TEXT, `confidence` REAL NOT NULL, " +
                        "`symbol` TEXT, `side` TEXT, `entry` REAL, `target` REAL, `stopLoss` REAL, `horizon` TEXT, `visibleTimestamp` TEXT, " +
                        "`ambiguities` TEXT NOT NULL, `state` TEXT NOT NULL, `userChoseSend` INTEGER NOT NULL, `reviewedAt` INTEGER, " +
                        "`deliveryState` TEXT NOT NULL, `deliveryAttempts` INTEGER NOT NULL, `lastDeliveryAttemptAt` INTEGER, `deliveryNote` TEXT, `updatedAt` INTEGER NOT NULL)"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_tip_candidates_evidenceId` ON `tip_candidates` (`evidenceId`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_tip_candidates_state` ON `tip_candidates` (`state`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_tip_candidates_deliveryState` ON `tip_candidates` (`deliveryState`)")
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `capture_workflows` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourcePackage` TEXT NOT NULL, " +
                        "`sourceKey` TEXT NOT NULL, `notificationEventId` INTEGER NOT NULL, `reason` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `openedViaDeepLink` INTEGER, `failureCode` TEXT, `candidateId` INTEGER)"
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_capture_workflows_sourcePackage_sourceKey` ON `capture_workflows` (`sourcePackage`, `sourceKey`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_capture_workflows_state` ON `capture_workflows` (`state`)")
            }
        }

        // Watchlist "since added": rows from before this have no add price until the add-day close is filled in.
        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                addColumn(database, "addPrice", "REAL", "watchlist_items")
                addColumn(database, "addPriceBasis", "TEXT", "watchlist_items")
            }
        }

        @Volatile private var INSTANCE: MarksyDatabase? = null

        fun getInstance(context: Context): MarksyDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MarksyDatabase::class.java,
                    "marksy_os.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
