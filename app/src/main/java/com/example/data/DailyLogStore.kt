package com.example.data

import android.content.Context
import com.example.domain.DailyLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Answers typed into the daily log, saved as they're typed. Kept on this phone only. */
class DailyLogStore(context: Context) {
    private val prefs = context.getSharedPreferences("daily_log", Context.MODE_PRIVATE)
    private val _saved = MutableStateFlow(
        prefs.all.mapNotNull { (k, v) -> DailyLog.Key.parse(k)?.let { it to v.toString() } }.toMap()
    )
    val saved: StateFlow<Map<DailyLog.Key, String>> = _saved.asStateFlow()

    /** Blank takes the answer back off. */
    @Synchronized
    fun save(key: DailyLog.Key, text: String) {
        prefs.edit().apply { if (text.isBlank()) remove(key.encode()) else putString(key.encode(), text) }.apply()
        _saved.value = if (text.isBlank()) _saved.value - key else _saved.value + (key to text)
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
        _saved.value = emptyMap()
    }
}
