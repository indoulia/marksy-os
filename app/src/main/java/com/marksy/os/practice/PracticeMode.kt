package com.marksy.os.practice

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.marksy.os.AppContext

enum class TradingMode { PRACTICE, REAL }

/** The phone's Practice / Real choice; a new install, or a value it can't read, is Practice (owner 2026-12-03). */
class TradingModeStore(private val prefs: SharedPreferences) {
    fun load(): TradingMode = prefs.getString(KEY, null)?.let { v -> TradingMode.entries.firstOrNull { it.name == v } } ?: TradingMode.PRACTICE

    fun save(mode: TradingMode) { prefs.edit().putString(KEY, mode.name).apply() }

    companion object {
        const val NAME = "trading_mode"
        private const val KEY = "mode"
    }
}

/** You vs Marksy's amount and period, kept with the practice choices (cleared with them); a stored value the server can't take reads as the default. */
class PracticeCompareStore(private val prefs: SharedPreferences) {
    fun amount(): Int = prefs.getInt(AMOUNT, DEFAULT_AMOUNT).takeIf { it in MIN_AMOUNT..MAX_AMOUNT } ?: DEFAULT_AMOUNT

    fun period(): String = prefs.getString(PERIOD, null)?.takeIf { it in PERIODS } ?: DEFAULT_PERIOD

    fun save(amount: Int, period: String) { prefs.edit().putInt(AMOUNT, amount).putString(PERIOD, period).apply() }

    companion object {
        const val DEFAULT_AMOUNT = 100_000
        const val DEFAULT_PERIOD = "MAX"
        val PERIODS = listOf("1M", "3M", "6M", DEFAULT_PERIOD)
        // The server's bounds: ₹1,000 to ₹10 crore.
        private const val MIN_AMOUNT = 1_000
        private const val MAX_AMOUNT = 100_000_000
        private const val AMOUNT = "compare_amount"
        private const val PERIOD = "compare_period"
    }
}

/** The app-wide mode as Compose state, so the header pill and every order ticket follow a switch at once. */
object PracticeMode {
    private fun store() = TradingModeStore(AppContext.get().getSharedPreferences(TradingModeStore.NAME, Context.MODE_PRIVATE))

    val mode: MutableState<TradingMode> by lazy { mutableStateOf(store().load()) }

    val on: Boolean get() = mode.value == TradingMode.PRACTICE

    fun set(value: TradingMode) {
        mode.value = value
        store().save(value)
    }
}
