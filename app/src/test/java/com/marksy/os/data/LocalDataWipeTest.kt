package com.marksy.os.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.marksy.os.alerts.PriceAlertStore
import com.marksy.os.capture.CaptureGateway
import com.marksy.os.capture.CaptureMethod
import com.marksy.os.capture.CaptureSourceRegistry
import com.marksy.os.data.local.MarksyDatabase
import com.marksy.os.data.local.NotificationEventEntity
import com.marksy.os.gateway.AuthSessionStore
import com.marksy.os.gateway.CaptureStore
import com.marksy.os.gateway.SecureCredentialStore
import com.marksy.os.gateway.TestAndroidKeyStoreProvider
import com.marksy.os.notification.WhatsAppSenderWatchlist
import com.marksy.os.practice.PracticeMode
import com.marksy.os.practice.TradingMode
import com.marksy.os.upstox.UpstoxOAuthStore
import com.marksy.os.upstox.UpstoxTokenStore
import com.marksy.os.watchlist.WatchlistRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.Security

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalDataWipeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: MarksyDatabase

    companion object {
        @BeforeClass
        @JvmStatic
        fun keystore() {
            if (Security.getProvider("AndroidKeyStore") == null) Security.addProvider(TestAndroidKeyStoreProvider())
        }
    }

    @Before
    fun setUp() {
        runCatching { WorkManager.initialize(context, Configuration.Builder().setExecutor { it.run() }.build()) }
        db = Room.inMemoryDatabaseBuilder(context, MarksyDatabase::class.java).allowMainThreadQueries().build()
    }

    // WorkManager is process-wide across Robolectric tests; leave none behind for tests that initialize their own.
    @After
    fun tearDown() {
        db.close()
        androidx.work.impl.WorkManagerImpl.setDelegate(null)
    }

    private fun rows(): Map<String, Int> {
        val tables = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('room_master_table','sqlite_sequence','android_metadata')", null)
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
        return tables.associateWith { t -> db.query("SELECT COUNT(*) FROM `$t`", null).use { it.moveToFirst(); it.getInt(0) } }
    }

    // Clear All Data: captured notifications, screenshot tips, watchlists and alerts, Upstox, the Marksy sign-in and Practice mode, on disk and in memory.
    @Test
    fun clearsEveryStoreTheDialogLists() = runBlocking {
        db.notificationEventDao().insert(
            NotificationEventEntity(
                sourcePackage = "com.zerodha.kite3", sourceName = "Kite", sourceKey = "k1", eventFingerprint = "f1", title = "Research call",
                body = "BUY INFY CMP 1500 SL 1450 TGT 1600", postedAt = 1L, category = "TRADING", priority = 1, confidence = 1f, isTrading = true
            )
        )
        val gateway = CaptureGateway(db.captureDao(), CaptureSourceRegistry(capturePackages = { setOf("com.research.app") }, displayName = { "App" }))
        gateway.submitRecognized(CaptureMethod.USER_SHARED_IMAGE, null, false, "hash1", "BUY ABC @ 500 Target 650 SL 470", 0.95f, null)
        val watchlists = WatchlistRepository(db.watchlistDao())
        watchlists.add(watchlists.createList("Banks")!!, "HDFCBANK", null)
        context.getSharedPreferences("marksy_price_alerts", Context.MODE_PRIVATE).edit()
            .putString("alerts", """[{"id":1,"symbol":"INFY","price":1600.0,"above":true,"createdAt":1}]""").commit()
        context.getSharedPreferences("marksy_ipo_band_watch", Context.MODE_PRIVATE).edit().putString("watching", """{"ipo1":"ABC IPO"}""").commit()
        CaptureStore(context).rememberChatSenders(listOf("Swing Group"))
        WhatsAppSenderWatchlist.replace(context, listOf("Ravi"))
        val auth = AuthSessionStore(context)
        auth.saveSession("sess", "user1", System.currentTimeMillis() + 3_600_000L, remember = true)
        auth.saveCredentials("user1", "secret")
        SecureCredentialStore(context).setBaseUrl("https://example.com/api/v1")
        UpstoxOAuthStore(context).apply { saveCredentials("key", "secret", ""); saveToken("utok", System.currentTimeMillis()) }
        UpstoxTokenStore(context).save("atok")
        PracticeMode.set(TradingMode.REAL)
        assertTrue(rows().values.sum() >= 4)

        LocalDataWipe.run(context, db)

        assertEquals(emptyMap<String, Int>(), rows().filterValues { it > 0 })
        LocalDataWipe.PREFS.forEach { assertTrue(it, context.getSharedPreferences(it, Context.MODE_PRIVATE).all.isEmpty()) }
        assertNull(auth.getToken())
        assertNull(auth.signedInUserId())
        assertFalse(auth.hasCredentials())
        assertNull(SecureCredentialStore(context).getBaseUrl())
        assertNull(UpstoxOAuthStore(context).credentials())
        assertFalse(UpstoxTokenStore(context).hasToken())
        assertEquals(TradingMode.PRACTICE, PracticeMode.mode.value)
        assertTrue(PriceAlertStore.current(context).isEmpty())
        assertTrue(CaptureStore(context).chatSenders().isEmpty())
        assertTrue(WhatsAppSenderWatchlist.get(context).isEmpty())
    }

    @Test
    fun theDialogNamesEveryKindOfStore() {
        assertEquals(
            listOf("CAPTURES", "WATCHLISTS", "UPSTOX", "SIGN_IN", "PRACTICE", "SETTINGS"),
            LocalDataWipe.Part.entries.map { it.name }
        )
        assertEquals(LocalDataWipe.Part.entries.flatMap { it.prefs }.toSet(), LocalDataWipe.PREFS.toSet())
    }
}
