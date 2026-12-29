package com.example.data

import android.content.Context

/** Lines and titles the contractor said belong ([com.example.domain.FitCheck]). Kept on this phone only. */
class KeptLines(context: Context) {
    private val prefs = context.getSharedPreferences("kept_lines", Context.MODE_PRIVATE)

    fun keys(): Set<String> = prefs.all.keys.toSet()

    fun add(key: String) = prefs.edit().putBoolean(key, true).apply()

    fun clearAll() = prefs.edit().clear().apply()
}
