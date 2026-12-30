package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The punch this phone's owner went to lunch from, so one tap puts them back on the same job. 0 when they aren't at lunch. */
class LunchBreak(context: Context) {
    private val prefs = context.getSharedPreferences("lunch_break", Context.MODE_PRIVATE)
    private val _entryId = MutableStateFlow(prefs.getLong(KEY, 0L))
    val entryId: StateFlow<Long> = _entryId.asStateFlow()

    fun start(entryId: Long) = save(entryId)
    fun end() = save(0L)

    @Synchronized
    private fun save(id: Long) {
        prefs.edit().putLong(KEY, id).apply()
        _entryId.value = id
    }

    private companion object { const val KEY = "entry_id" }
}
