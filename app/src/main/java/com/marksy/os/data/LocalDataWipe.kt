package com.marksy.os.data

import android.content.Context
import com.marksy.os.alerts.IpoBandWatch
import com.marksy.os.alerts.PriceAlertStore
import com.marksy.os.data.local.MarksyDatabase
import com.marksy.os.gateway.AuthSessionStore
import com.marksy.os.market.MarketIntelligenceRepository
import com.marksy.os.portfolio.PortfolioRepository
import com.marksy.os.practice.PracticeMode
import com.marksy.os.practice.TradingMode
import com.marksy.os.upstox.UpstoxFeed
import com.marksy.os.upstox.UpstoxTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Clear All Data: every store on this phone that holds the user's data. Server data goes only with Delete my account. */
object LocalDataWipe {
    /** What the confirm dialog lists, with the preference files each part empties; captures and watchlists also fill the database. */
    enum class Part(val prefs: List<String>) {
        CAPTURES(listOf("tip_capture", "whatsapp_connector", "marksy_tip_alerts")),
        WATCHLISTS(listOf("marksy_price_alerts", "marksy_ipo_band_watch")),
        UPSTOX(listOf("upstox_oauth", "upstox_token")),
        SIGN_IN(listOf("auth_session", "auth_credentials", "secure_credentials")),
        PRACTICE(listOf("trading_mode")),
        SETTINGS(listOf("marksy_learning", "marksy_memory", "marksy_validation", "marksy_rules", "marksy_connector_sync"))
    }

    val PREFS: List<String> = Part.entries.flatMap { it.prefs }

    suspend fun run(context: Context, db: MarksyDatabase = MarksyContainer.database(context)) {
        val app = context.applicationContext
        // In-memory copies first, so nothing re-saves an old value over the emptied files.
        PracticeMode.set(TradingMode.PRACTICE)
        PriceAlertStore.remove(app, PriceAlertStore.current(app).map { it.id })
        IpoBandWatch.current(app).keys.forEach { IpoBandWatch.set(app, it, "", on = false) }
        AuthSessionStore(app).clearSession()
        UpstoxTokenStore(app).clear()
        PortfolioRepository(app).disconnect()
        UpstoxFeed.clear()
        MarketIntelligenceRepository.forgetFollows()
        MarketIntelligenceRepository.forgetLastGood()
        withContext(Dispatchers.IO) {
            db.clearAllTables()
            PREFS.forEach { app.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        }
    }
}
