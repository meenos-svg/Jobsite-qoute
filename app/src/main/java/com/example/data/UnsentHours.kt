package com.example.data

import android.content.Context

/**
 * Hours an admin typed in for someone else that the cloud hasn't confirmed yet. Kept on disk: the catch-up after no signal
 * only knows a person's own punches, so without this list a worker's hours would stay on the one phone.
 */
class UnsentHours(context: Context, name: String = "unsent_worker_hours") {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Synchronized fun add(entryId: Long) = prefs.edit().putBoolean("$entryId", true).apply()
    @Synchronized fun remove(entryId: Long) = prefs.edit().remove("$entryId").apply()
    @Synchronized fun ids(): Set<Long> = prefs.all.keys.mapNotNull { it.toLongOrNull() }.toSet()
    @Synchronized fun clearAll() = prefs.edit().clear().apply()
}
