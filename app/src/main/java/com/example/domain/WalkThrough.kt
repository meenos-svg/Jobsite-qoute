package com.example.domain

import java.util.Locale

/** The walk-through for one quote: each room's name and what he typed is going on in it. */
data class WalkSheet(val rooms: List<Room> = emptyList()) {
    /** [id] stays the same when the room is renamed; pictures are filed under it. */
    data class Room(val name: String, val notes: String = "", val id: String = "")

    val isBlank: Boolean get() = rooms.all { it.notes.isBlank() }

    fun withRoom(i: Int, r: Room): WalkSheet = copy(rooms = rooms.toMutableList().also { it[i] = r })

    /** Adds a room, numbering a repeat ("Bedroom 2"). */
    fun addRoom(kind: String): WalkSheet {
        val base = kind.trim().ifBlank { "Room" }
        val taken = rooms.map { it.name.trim().lowercase(Locale.US) }.toSet()
        var name = base
        var n = 2
        while (name.lowercase(Locale.US) in taken) name = "$base ${n++}"
        return copy(rooms = rooms + Room(name, id = newId()))
    }

    /** Room by room in his words, a blank line between rooms and none inside one. A room with nothing typed is left out. */
    fun scope(): String = rooms.filter { it.notes.isNotBlank() }.joinToString("\n\n") { "${it.name.trim().ifBlank { "Room" }}\n${it.notes.trim().replace(BLANK_LINES, "\n")}" }

    fun encode(): String = buildString {
        rooms.forEach { r ->
            appendLine("room\t${esc(r.name)}")
            if (r.id.isNotBlank()) appendLine("id\t${esc(r.id)}")
            if (r.notes.isNotEmpty()) appendLine("notes\t${esc(r.notes)}")
        }
    }

    companion object {
        val ROOM_KINDS = listOf("Living room", "Kitchen", "Bathroom", "Bedroom", "Dining room", "Hall", "Closet", "Laundry", "Basement", "Garage", "Outside", "Whole job")

        private val BLANK_LINES = Regex("""\n\s*\n""")
        internal fun newId() = java.util.UUID.randomUUID().toString()
        private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", " ").replace("\r", "").replace("\n", "\\n")
        internal fun unesc(s: String) = Regex("""\\(.)""").replace(s) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }

        /** Reads a saved walk-through. One from the checkbox days comes in as text, see [WalkOld]. */
        fun parse(text: String): WalkSheet {
            val rooms = mutableListOf<Room>()
            fun last(change: (Room) -> Room) { if (rooms.isNotEmpty()) rooms[rooms.lastIndex] = change(rooms.last()) }
            (if (WalkOld.isOld(text)) WalkOld.toText(text) else text).lines().map { it.split("\t") }.forEach { p ->
                val a = unesc(p.getOrNull(1).orEmpty())
                when (p[0]) {
                    "room" -> rooms += Room(a)
                    "id" -> last { it.copy(id = a) }
                    "notes" -> last { it.copy(notes = a) }
                }
            }
            return WalkSheet(rooms.map { if (it.id.isBlank()) it.copy(id = newId()) else it })
        }
    }
}

/** Keeps the walk-through's part of a quote's scope notes in one marked block, so saving again replaces it. */
object WalkNotes {
    private const val START = "--- Walk-through ---"
    private const val END = "--- End of walk-through ---"

    fun has(notes: String): Boolean = notes.indexOf(START).let { it >= 0 && notes.indexOf(END) > it }

    /** Only the walk-through's part, "" when there isn't one. */
    fun inside(notes: String): String = if (has(notes)) notes.substring(notes.indexOf(START) + START.length, notes.indexOf(END)).trim() else ""

    /** The notes with the walk-through taken out. It can have his hours and costs in it, so clients never get it as typed. */
    fun forClient(notes: String): String {
        if (!has(notes)) return notes
        val rest = notes.substring(0, notes.indexOf(START)).trim() to notes.substring(notes.indexOf(END) + END.length).trim()
        return listOf(rest.first, rest.second).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    fun put(notes: String, sheet: WalkSheet, pictures: List<String> = emptyList()): String {
        val block = listOf(START, sheet.scope(), if (pictures.isEmpty()) "" else "Pictures\n" + pictures.joinToString("\n") { "- $it" }, END)
            .filter { it.isNotBlank() }.let { p -> p.first() + "\n" + p.drop(1).dropLast(1).joinToString("\n\n") + "\n" + p.last() }
        val a = notes.indexOf(START)
        val b = notes.indexOf(END)
        val rest = if (a >= 0 && b > a) notes.substring(0, a).trim() to notes.substring(b + END.length).trim() else notes.trim() to ""
        return listOf(rest.first, block, rest.second).filter { it.isNotBlank() }.joinToString("\n\n")
    }
}
