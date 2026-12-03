package com.marksy.os.practice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TradingModeStoreTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(TradingModeStore.NAME, Context.MODE_PRIVATE)

    @Before
    fun freshInstall() { prefs.edit().clear().commit() }

    @Test
    fun aNewInstallStartsInPractice() {
        assertEquals(TradingMode.PRACTICE, TradingModeStore(prefs).load())
    }

    @Test
    fun theChoiceSurvivesARestart() {
        TradingModeStore(prefs).save(TradingMode.REAL)
        assertEquals(TradingMode.REAL, TradingModeStore(prefs).load())
        TradingModeStore(prefs).save(TradingMode.PRACTICE)
        assertEquals(TradingMode.PRACTICE, TradingModeStore(prefs).load())
    }

    @Test
    fun anUnreadableValueFallsBackToPractice() {
        prefs.edit().putString("mode", "LIVE").commit()
        assertEquals(TradingMode.PRACTICE, TradingModeStore(prefs).load())
    }
}
