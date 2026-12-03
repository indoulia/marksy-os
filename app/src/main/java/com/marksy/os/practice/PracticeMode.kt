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
