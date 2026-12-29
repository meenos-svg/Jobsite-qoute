package com.example.data

import android.content.Context
import com.example.domain.QuoteLaborCheck

/** Lines whose man-hours the contractor said are right ([QuoteLaborCheck.okayKey]). Kept on this phone only. */
class HoursOkayed(context: Context) {
    private val prefs = context.getSharedPreferences("okayed_line_hours", Context.MODE_PRIVATE)

    fun keys(): Set<String> = prefs.all.keys.toSet()

    fun add(line: EstimateLineItemEntity) = prefs.edit().putBoolean(QuoteLaborCheck.okayKey(line), true).apply()

    fun clearAll() = prefs.edit().clear().apply()
}
