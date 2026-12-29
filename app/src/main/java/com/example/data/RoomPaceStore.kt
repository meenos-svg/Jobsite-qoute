package com.example.data

import android.content.Context
import com.example.domain.RoomPace

/** The contractor's room and coat numbers, and the room picked on a line. Kept on this phone only. */
class RoomPaceStore(context: Context) {
    private val prefs = context.getSharedPreferences("room_pace", Context.MODE_PRIVATE)

    fun numbers(): RoomPace.Numbers {
        val start = RoomPace.Numbers()
        fun read(key: String, or: Double) = prefs.getString(key, null)?.toDoubleOrNull() ?: or
        return RoomPace.Numbers(read(TIGHT, start.tightPct), read(PLANK, start.plankPerHour), read(COATS, start.bookCoats.toDouble()).toInt()).clean()
    }

    fun save(numbers: RoomPace.Numbers) = numbers.clean().let {
        prefs.edit().putString(TIGHT, it.tightPct.toString()).putString(PLANK, it.plankPerHour.toString()).putString(COATS, it.bookCoats.toString()).apply()
    }

    fun picks(): Map<Long, RoomPace.Pick> = prefs.all.mapNotNull { (key, value) ->
        val id = key.removePrefix(LINE).takeIf { key.startsWith(LINE) }?.toLongOrNull() ?: return@mapNotNull null
        val parts = (value as? String)?.split("|") ?: return@mapNotNull null
        id to RoomPace.Pick(RoomPace.Kind.entries.firstOrNull { it.key == parts[0] }, parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(2) == "1")
    }.toMap()

    /** Keeps the answers that weren't tapped this time. */
    fun pick(lineId: Long, new: RoomPace.Pick) {
        val old = picks()[lineId]
        val tearOut = new.tearOutAnswered || old?.tearOutAnswered == true
        prefs.edit().putString("$LINE$lineId", "${(new.kind ?: old?.kind)?.key.orEmpty()}|${new.coats ?: old?.coats ?: ""}|${if (tearOut) "1" else ""}").apply()
    }

    fun clearAll() = prefs.edit().clear().apply()

    private companion object {
        const val TIGHT = "tight_pct"
        const val PLANK = "plank_per_hour"
        const val COATS = "book_coats"
        const val LINE = "line_"
    }
}
