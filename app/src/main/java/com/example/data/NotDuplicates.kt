package com.example.data

import android.content.Context
import com.example.domain.DuplicateLineItemChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Pairs of quote lines marked "Not a duplicate" ([DuplicateLineItemChecker.pairKey]). Kept on this phone only. */
class NotDuplicates(context: Context) {
    private val prefs = context.getSharedPreferences("not_duplicate_lines", Context.MODE_PRIVATE)
    private val _pairs = MutableStateFlow<Set<String>>(prefs.all.keys.toSet())
    val pairs: StateFlow<Set<String>> = _pairs.asStateFlow()

    @Synchronized
    fun add(line: EstimateLineItemEntity, others: List<EstimateLineItemEntity>) {
        val keys = others.map { DuplicateLineItemChecker.pairKey(line, it) }
        prefs.edit().apply { keys.forEach { putBoolean(it, true) } }.apply()
        _pairs.value = _pairs.value + keys
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
        _pairs.value = emptySet()
    }
}
