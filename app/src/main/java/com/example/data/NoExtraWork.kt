package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Jobs somebody said have no extra work, with how many tenths of the quoted hours were used then. Kept on this phone only. */
class NoExtraWork(context: Context) {
    private val prefs = context.getSharedPreferences("no_extra_work", Context.MODE_PRIVATE)
    private val _answers = MutableStateFlow(
        prefs.all.mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> (v as? Int)?.let { id to it } } }.toMap()
    )
    val answers: StateFlow<Map<Long, Int>> = _answers.asStateFlow()

    @Synchronized
    fun save(estimateId: Long, tenthsUsed: Int) {
        prefs.edit().putInt(estimateId.toString(), tenthsUsed).apply()
        _answers.value = _answers.value + (estimateId to tenthsUsed)
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
        _answers.value = emptyMap()
    }
}
