package com.example.data

import android.content.Context
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which quote prices came out of a Google search, and when. Kept on this phone only and never in the Price Book: Google
 * doesn't allow its results to be collected, and the published cloud rules turn away a line with a field they don't know.
 * A price that's changed afterwards no longer matches, so its mark goes away by itself.
 */
class GooglePrices(context: Context) {
    private val prefs = context.getSharedPreferences("google_prices", Context.MODE_PRIVATE)
    private val _marks = MutableStateFlow(prefs.all.mapNotNull { (key, at) -> (at as? Long)?.let { key to it } }.toMap())
    val marks: StateFlow<Map<String, Long>> = _marks.asStateFlow()

    @Synchronized
    fun add(lines: List<EstimateLineItemEntity>, nowMs: Long) {
        val new = lines.filter { it.unitMaterialCost > 0.0 }.associate { key(it) to nowMs }
        if (new.isEmpty()) return
        prefs.edit().apply { new.forEach { (key, at) -> putLong(key, at) } }.apply()
        _marks.value = _marks.value + new
    }

    /** Somebody checked this price, so it's theirs now. */
    @Synchronized
    fun remove(line: EstimateLineItemEntity) {
        prefs.edit().remove(key(line)).apply()
        _marks.value = _marks.value - key(line)
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().clear().apply()
        _marks.value = emptyMap()
    }

    companion object {
        private fun key(line: EstimateLineItemEntity): String =
            "${line.estimateId}|${PriceBookIdNormalizer.normalize(line.matchedSkuCode)}|${(line.unitMaterialCost * 100).roundToLong()}"

        /** When this line's price came from Google, or null when it didn't. */
        fun dateOf(line: EstimateLineItemEntity, marks: Map<String, Long>): Long? = if (marks.isEmpty()) null else marks[key(line)]
    }
}
