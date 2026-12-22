package com.example.domain

/**
 * Walk-throughs saved while the window was checkboxes and size boxes (22 Dec 2026, builds 35 to 40). Everything filled in
 * is written out as plain lines in its room's box, word for word, so nothing he entered is lost.
 */
internal object WalkOld {
    private val PLAIN = setOf("room", "id", "notes", "")
    private const val YES = "yes"

    fun isOld(text: String): Boolean = text.lines().any { it.substringBefore("\t") !in PLAIN }

    /** Old box name to what it says, by the kind of work it was under. "" goes with the room itself. */
    private val BOXES: Map<String, List<Pair<String, String>>> = linkedMapOf(
        "" to listOf("SIZE" to "Room size (ft)", "HEIGHT" to "Wall height (ft)", "DOORS" to "Doors in the room", "WINDOWS" to "Windows in the room"),
        "TEAR_OUT" to listOf("TEAR_WHAT" to "what comes out", "TEAR_HOURS" to "hours to tear out"),
        "FRAMING" to listOf("WALL_FT" to "new wall (ft)", "WALL_OPENINGS" to "openings in it", "STUD" to "studs", "OUTSIDE" to "outside wall", "BEARING" to "bearing wall",
            "FIX_STUDS" to "studs to fix", "FIX_HOURS" to "hours to repair"),
        "DRYWALL" to listOf("DW_WALLS" to "new board on all walls", "DW_CEILING" to "new board on the whole ceiling", "DW_NEW_WALL" to "new wall, both sides", "DW_PATCH" to "patches (sq ft)",
            "DW_HOURS" to "hours to tape and finish", "PLASTER_SPOTS" to "plaster spots to patch", "PLASTER_SQFT" to "plaster patches, about how many sq ft", "PLASTER_WITH" to "patch plaster with"),
        "PAINT" to listOf("PT_WALLS" to "walls", "PT_CEILING" to "ceiling", "PT_TRIM" to "trim", "PT_HOURS" to "hours to paint"),
        "OPENINGS" to listOf("NEW_DOORS" to "new doors", "DOOR_WIDTH" to "door width (in)", "DOOR_HEIGHT" to "door height (in)", "DOOR_KIND" to "door kind", "DOOR_SWING" to "door swing",
            "DOOR_OPENS" to "door opens", "DOOR_WIDEN" to "cut the opening wider", "NEW_WINDOWS" to "new windows", "WINDOW_SIZE" to "window W x H (in)", "HANG_HOURS" to "hours to hang doors and windows"),
        "FLOOR" to listOf("FLOOR_KIND" to "floor", "FLOOR_BASE" to "new baseboard", "FLOOR_HOURS" to "hours to lay the floor")
    )
    private val WORK = mapOf("TEAR_OUT" to "Tear-out", "FRAMING" to "Framing", "DRYWALL" to "Drywall", "PAINT" to "Paint", "OPENINGS" to "Doors and windows", "FLOOR" to "Flooring")
    private val JOB = mapOf("SPACING" to "Stud spacing (in)", "COATS" to "Coats of paint", "HAUL" to "Debris", "JAMB" to "Jamb board (in)", "RACKING" to "Racking room (in)",
        "OVER" to "Rough opening over the door height (in)", "HAUL_COST" to "Dumpster or dump fee ($)", "OLD_HOUSE" to "Built before 1978")

    private fun say(label: String, value: String) = if (value == YES) label else "$label: $value"

    private class Room(val head: List<String>) {
        val tasks = mutableListOf<String>()
        val boxes = linkedMapOf<String, String>()
        val lines = mutableListOf<String>()
        var notes = ""

        fun text(): String {
            val left = boxes.toMutableMap()
            fun take(group: String) = BOXES.getValue(group).mapNotNull { (k, label) -> left.remove(k)?.takeIf { it.isNotBlank() }?.let { say(label, it) } }
            val out = take("").toMutableList()
            WORK.forEach { (key, name) ->
                val said = take(key)
                if (key in tasks) out += if (said.isEmpty()) name else "$name: ${said.joinToString(", ")}"
                else if (said.isNotEmpty()) out += "$name (filled in, not ticked): ${said.joinToString(", ")}"
            }
            // A box this list doesn't know still comes along
            left.filterValues { it.isNotBlank() }.forEach { (k, v) -> out += say(k, v) }
            return (out + lines + listOf(notes.trim())).filter { it.isNotBlank() }.joinToString("\n")
        }
    }

    private fun door(v: (Int) -> String): String {
        fun size(t: String, way: String) = if (t.isBlank()) null else if (t.all(Char::isDigit)) "$t in $way" else "$t $way"
        val now = listOfNotNull(size(v(9), "wide"), size(v(10), "tall"))
        fun yes(i: Int, say: String) = say.takeIf { v(i) == YES }
        fun box(i: Int, label: String) = v(i).ifBlank { null }?.let { "$label: $it" }
        return listOfNotNull(
            "New ${v(1).ifBlank { "door" }.let { if ("door" in it) it else "$it door" }}",
            size(v(2), "wide"), size(v(3), "tall"),
            v(4).ifBlank { null }?.let { "$it hand" }, v(5).ifBlank { null }?.let { "swings $it" }, box(6, "wall"),
            now.takeIf { it.isNotEmpty() }?.let { "door there now is ${it.joinToString(" and ")}" }, yes(7, "make the opening bigger"),
            v(11).ifBlank { null }?.let { "$it wall" }, when (v(19).ifBlank { v(8) }) { YES -> "load bearing"; "no" -> "not load bearing"; "unsure" -> "not sure if it's load bearing"; else -> null },
            when (v(20)) { YES -> "room for a 2x6 header"; "no" -> "no room for a 2x6 header"; else -> null },
            box(16, if (v(11) == "brick") "lintel" else "header"), box(12, "hours to open up the wall"), yes(17, "electrical has to move"), box(18, "electrical hours"),
            box(13, "jamb (in)"), box(14, "racking room (in)"), box(15, "rough opening over the door height (in)"),
            yes(21, "cut a stock door down, change order"), box(22, "hours to cut it down"), box(23, "price to cut it down")
        ).joinToString(", ")
    }

    /** The same walk-through as room names and text, ready to read as a new one. */
    fun toText(old: String): String {
        val rooms = mutableListOf<Room>()
        val job = mutableListOf<String>()
        old.lines().filter { it.isNotBlank() }.forEach { line ->
            val p = line.split("\t")
            fun v(i: Int) = WalkSheet.unesc(p.getOrNull(i).orEmpty()).trim()
            val room = rooms.lastOrNull()
            when (p[0]) {
                "room" -> rooms += Room(listOf(line))
                "id" -> room?.let { rooms[rooms.lastIndex] = Room(it.head + line) }
                "job" -> if (v(2).isNotBlank()) job += say(JOB[v(1)] ?: v(1), v(2))
                "jobbox" -> if (v(2).isNotBlank()) job += "${v(1)}: ${v(2)}"
                "rate" -> listOfNotNull(v(2).ifBlank { null }?.let { "$$it each" }, v(3).ifBlank { null }?.let { "$it minutes each" }).takeIf { it.isNotEmpty() }?.let { job += "${v(1)}: ${it.joinToString(", ")}" }
                "task" -> room?.tasks?.add(v(1))
                "box" -> room?.boxes?.set(v(1), v(2))
                "door" -> if ((1..23).any { v(it).isNotBlank() }) room?.lines?.add(door(::v))
                "look" -> {
                    val fix = listOf(3 to "missing", 4 to "to replace", 5 to "to take out").mapNotNull { (i, w) -> v(i).toIntOrNull()?.takeIf { it > 0 }?.let { "$it $w" } }
                    if (fix.isNotEmpty() || v(2) == YES) room?.lines?.add("${v(1)}: ${fix.joinToString(", ").ifBlank { "fine" }}")
                }
                "own" -> {
                    val said = listOfNotNull(v(3).ifBlank { null }?.let { "$it ${v(4)}".trim() }, v(5).ifBlank { null }?.let { "$$it per ${v(4).ifBlank { "each" }}" }, v(6).ifBlank { null }?.let { "$it hours" }, v(7).ifBlank { null })
                    room?.lines?.add(v(1) + (if (v(2) == YES) "" else " (filled in, not ticked)") + if (said.isEmpty()) "" else ": ${said.joinToString(", ")}")
                }
                "extra" -> if (v(2).isNotBlank()) room?.lines?.add("${v(1)}: ${v(2)}")
                "notes" -> room?.notes = v(1)
            }
        }
        val out = rooms.map { it.head to it.text() } + if (job.isEmpty()) emptyList() else listOf(listOf("room\tWhole job") to job.joinToString("\n"))
        return out.joinToString("\n") { (head, text) -> (head + ("notes\t" + text.replace("\\", "\\\\").replace("\n", "\\n"))).joinToString("\n") }
    }
}
