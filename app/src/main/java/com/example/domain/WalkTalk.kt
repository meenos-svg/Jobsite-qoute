package com.example.domain

import com.example.domain.WalkSheet.F
import com.example.domain.WalkSheet.Task
import java.util.Locale

/**
 * Fills the walk-through's boxes from talking ("kitchen is 12 by 14 with 8 foot ceilings, tear out the plaster, hang
 * drywall on the walls"). Plain word rules, no AI: a number only gets into a box if it was said, and everything said is
 * kept word for word in the room's notes, so what the rules don't catch isn't lost.
 */
object WalkTalk {
    /** [filled] names each box that changed, with the old value when one was replaced. */
    data class Result(val sheet: WalkSheet, val room: Int, val filled: List<String>)

    private const val N = """(\d+(?:\.\d+)?)"""
    private const val FT = """(?:'|ft\b\.?|feet\b|foot\b)"""

    private val kinds = listOf(
        "living room" to "Living room", "dining room" to "Dining room", "laundry room" to "Laundry", "laundry" to "Laundry", "bathroom" to "Bathroom", "bath" to "Bathroom",
        "bedroom" to "Bedroom", "kitchen" to "Kitchen", "hallway" to "Hall", "hall" to "Hall", "closet" to "Closet", "basement" to "Basement",
        "garage" to "Garage", "outside" to "Outside", "room" to "Room")
    private val kindWords = kinds.joinToString("|") { it.first }

    /** A room name counts as moving to that room only at the start, or after words that mean it ("in the kitchen", "next is the bath"). */
    private val roomCall = Regex("""(?:^|[.;,]\s*|\b(?:and|then|now|okay|ok)\s+)(?:(?:and|then|now|next|okay|ok|so|up)\s+)*(?:(add|new|another)\s+(?:(?:a|an|another|new)\s+)?|(?:in|for|to)\s+(?:the\s+)?|(?:next\s+)?(?:room\s+)?is\s+(?:the\s+)?|the\s+)?\b($kindWords)\b(?:\s+(?:number\s+)?(\d)\b(?!\s*(?:$FT|by\b|x\b|\.|inch|in\b|doors?|windows?|hours?)))?""")

    fun fill(sheet: WalkSheet, room: Int, spoken: String): Result {
        val said = spoken.trim()
        if (said.isBlank()) return Result(sheet, room, emptyList())
        val text = WalkNumbers.digits(said)
        var s = sheet
        var at = room
        val filled = mutableListOf<String>()
        val calls = roomCall.findAll(text).toList()
        // Words before the first room name belong to the room that's open
        val chunks = buildList {
            val first = calls.firstOrNull()?.range?.first ?: text.length
            if (text.substring(0, first).isNotBlank()) add(null to text.substring(0, first))
            calls.forEachIndexed { i, c -> add(c to text.substring(c.range.last + 1, calls.getOrNull(i + 1)?.range?.first ?: text.length)) }
        }
        for ((call, words) in chunks) {
            if (call != null) {
                val name = kinds.first { it.first == call.groupValues[2] }.second
                val number = call.groupValues[3]
                val wanted = if (number.isBlank() || number == "1") name else "$name $number"
                val found = s.rooms.indexOfFirst { it.name.equals(wanted, ignoreCase = true) }
                // "the room is 12 by 14" means the open one
                val openRoom = name == "Room" && number.isBlank() && call.groupValues[1].isBlank() && at in s.rooms.indices
                if (openRoom) Unit
                else if (found >= 0 && call.groupValues[1].isBlank()) at = found
                else { s = s.addRoom(if (found >= 0) name else wanted); at = s.rooms.lastIndex; filled += "Added ${s.rooms[at].name}" }
            }
            if (at !in s.rooms.indices) { s = s.addRoom("Room"); at = s.rooms.lastIndex; filled += "Added ${s.rooms[at].name}" }
            val (r, changes) = room(s.rooms[at], words)
            // His own words, kept as said when they're all for one room
            val keep = if (chunks.size == 1) said else (call?.value.orEmpty() + words).trim(' ', ',', '.', ';')
            s = s.withRoom(at, if (keep.isBlank()) r else r.copy(notes = listOf(r.notes, keep).filter { it.isNotBlank() }.joinToString("\n")))
            filled += changes.map { "${s.rooms[at].name}: $it" }
        }
        return Result(s, at, filled)
    }

    private fun room(start: WalkSheet.Room, words: String): Pair<WalkSheet.Room, List<String>> {
        var r = start
        var t = " $words "
        val out = mutableListOf<String>()
        fun set(f: F, v: String, task: Task? = null) {
            if (task != null && task !in r.tasks) { r = r.copy(tasks = r.tasks + task); out += task.label }
            val old = r[f]
            if (old == v) return
            r = r.with(f, v)
            val label = f.label.substringBefore(" (").substringBefore(", how many")
            out += when {
                v == WalkSheet.YES -> "${task?.label.orEmpty()} ${label.lowercase(Locale.US)}".trim()
                old.isBlank() -> "$label $v"
                else -> "$label $old changed to $v"
            }
        }
        /** Finds [re], hands it over, and takes it out of the text so a later rule can't read it again. */
        fun take(re: String, use: (MatchResult) -> Unit): Boolean {
            val m = Regex(re).find(t) ?: return false
            use(m)
            t = t.removeRange(m.range).let { it.substring(0, m.range.first) + " , " + it.substring(m.range.first) }
            return true
        }
        val stop = """(?=[,.;]|\s+(?:and|then)\s+(?:then\s+)?(?:hang|frame|build|put|install|replace|paint|patch|lay|add|new|set|tear|rip|it|there|\d)|\s+then\b|\s*$)"""

        // "no paint", "not doing the ceiling": stays in the notes, fills nothing
        while (take("""\b(?:no|not|don't|dont|do not|without|skip|leave|except|isn't|never)\b.*?$stop""") {}) Unit

        // Hours first: "6 hours of painting"
        val jobs = listOf("""(?:tear|demo|rip)\w*""" to (F.TEAR_HOURS to Task.TEAR_OUT), """(?:tap|finish|mud)\w*""" to (F.DW_HOURS to Task.DRYWALL),
            """paint\w*""" to (F.PT_HOURS to Task.PAINT), """(?:hang\w*\s+(?:the\s+)?doors?|doors?|windows?)""" to (F.HANG_HOURS to Task.OPENINGS),
            """(?:floor|lay|til)\w*""" to (F.FLOOR_HOURS to Task.FLOOR))
        for ((w, k) in jobs) {
            take("""\b$N\s*(?:hours?|hrs?)\s+(?:for|of|to|on)\s+(?:the\s+|do\s+the\s+)?$w(?:\s+out)?""") { set(k.first, it.groupValues[1], k.second) }
        }

        // Tear-out takes the words after it, before "carpet" or "drywall" can look like new work
        while (take("""\b(?:tear(?:ing)?|rip(?:ping)?|pull(?:ing)?|tak(?:e|ing)|demo(?:ing)?|gut(?:ting)?|remov(?:e|ing))\s+(?:out\s+|up\s+|down\s+|off\s+)?(?:the\s+|all\s+the\s+|all\s+)?([a-z].*?)(?:\s+(?:out|up|down|off))?$stop""") { m ->
                val what = m.groupValues[1].trim()
                val old = r[F.TEAR_WHAT]
                if (what.isNotBlank() && !old.contains(what)) set(F.TEAR_WHAT, if (old.isBlank()) what else "$old, $what", Task.TEAR_OUT)
            }) Unit

        // Windows and doors with sizes, before the room size can grab the numbers
        val act = """(?:new|hang|install|set|replace|put\s+in|add|swap)"""
        take("""\b(?:$act\s+)+(?:the\s+)?(\d+)?\s*(?:new\s+)?(?:(\d{2,3})\s*(?:by|x)\s*(\d{2,3})(?:\s*(?:inch|in\b))?\s+)?windows?\b""") { m ->
            if (m.groupValues[2].isNotBlank()) set(F.WINDOW_SIZE, "${m.groupValues[2]}x${m.groupValues[3]}", Task.OPENINGS)
            if (m.groupValues[1].isNotBlank()) set(F.NEW_WINDOWS, m.groupValues[1], Task.OPENINGS)
            else if (Task.OPENINGS !in r.tasks) { r = r.copy(tasks = r.tasks + Task.OPENINGS); out += Task.OPENINGS.label }
        }
        take("""\bwindows?\s+(?:is|are)\s+(\d{2,3})\s*(?:by|x)\s*(\d{2,3})\b""") { set(F.WINDOW_SIZE, "${it.groupValues[1]}x${it.groupValues[2]}", Task.OPENINGS) }
        val kindRe = """(exterior|outside|entry|interior|inside|bifold|bi-fold|sliding|patio|closet)"""
        take("""\b(?:$act\s+)+(?:the\s+|a\s+|an\s+)?(\d+(?!\d|\s*(?:inch|in\b|")))?\s*(?:new\s+)?(?:(\d{2,3})\s*-?\s*(?:inch|in\b|")\s*)?(?:$kindRe\s+)?(?:prehung\s+)?doors?\b""") { m ->
            if (m.groupValues[1].isNotBlank()) set(F.NEW_DOORS, m.groupValues[1], Task.OPENINGS)
            else if (Regex("""\b(a|an)\b""").containsMatchIn(m.value)) set(F.NEW_DOORS, "1", Task.OPENINGS)
            else if (Task.OPENINGS !in r.tasks) { r = r.copy(tasks = r.tasks + Task.OPENINGS); out += Task.OPENINGS.label }
            if (m.groupValues[2].isNotBlank()) set(F.DOOR_WIDTH, m.groupValues[2], Task.OPENINGS)
            when (m.groupValues[3]) {
                "exterior", "outside", "entry" -> DoorPlan.Kind.EXTERIOR
                "interior", "inside" -> DoorPlan.Kind.INTERIOR
                "bifold", "bi-fold" -> DoorPlan.Kind.BIFOLD
                "sliding", "patio" -> DoorPlan.Kind.SLIDER
                else -> null
            }?.let { set(F.DOOR_KIND, it.word, Task.OPENINGS) }
        }

        // Framing
        take("""\b2\s*(?:by|x)\s*([46])s?\b""") { set(F.STUD, "2x${it.groupValues[1]}", Task.FRAMING) }
        take("""\b(?:replace|sister|swap)\s+(\d+)\s+(?:\w+\s+)?studs?\b""") { set(F.FIX_STUDS, it.groupValues[1], Task.FRAMING) }
        val wallKind = """(?:(?:new|(outside|exterior)|(bearing|load bearing)|inside|interior|partition)\s+)*"""
        val wall = { m: MatchResult ->
            set(F.WALL_FT, m.groupValues[1], Task.FRAMING)
            if (m.groupValues[2].isNotBlank()) set(F.OUTSIDE, WalkSheet.YES, Task.FRAMING)
            if (m.groupValues[3].isNotBlank()) set(F.BEARING, WalkSheet.YES, Task.FRAMING)
        }
        take("""\b$N\s*$FT\s+(?:long\s+)?(?:of\s+)$wallKind\s*wall\b""", wall) ||
            take("""\b(?:frame|framing|build)\s+(?:up\s+)?(?:a\s+|an\s+)?$N\s*$FT\s+(?:long\s+)?$wallKind\s*wall\b""", wall)
        take("""\b(\d+)\s+(?:framed\s+|rough\s+)?openings?\b""") { set(F.WALL_OPENINGS, it.groupValues[1], Task.FRAMING) }

        // The room
        take("""\b$N\s*-?\s*$FT\s*(?:high\s+|tall\s+)?(?:ceilings?|walls?|high|tall)\b""") { set(F.HEIGHT, it.groupValues[1]) } ||
            take("""\b(?:ceilings?|walls?)\s+(?:is|are|at)\s+(?:about\s+)?$N\s*(?:$FT)?(?!\s*(?:by|x))""") { set(F.HEIGHT, it.groupValues[1]) }
        take("""\b($N\s*(?:$FT)?(?:\s*$N\s*(?:inches|inch|in\b|"))?)\s*(?:by|x)\s*($N\s*(?:$FT)?(?:\s*$N\s*(?:inches|inch|in\b|"))?)""") { m ->
            // 4 by 8 is a sheet and 2 by 4 is a stick, not a room
            WalkNumbers.size(m.value.trim())?.takeIf { it.first >= 3 && it.second >= 3 && it != (4.0 to 8.0) }?.let {
                set(F.SIZE, "${DeckPlan.n(it.first)} x ${DeckPlan.n(it.second)}")
            }
        }

        // Drywall and paint: which surfaces
        take("""\b$N\s*(?:square\s+feet|square\s+foot|sq\.?\s*ft\.?)\s+(?:of\s+)?(?:drywall\s+|sheetrock\s+)?patch\w*""") { set(F.DW_PATCH, it.groupValues[1], Task.DRYWALL) }
        fun surfaces(verb: String, task: Task, walls: F, ceiling: F, trim: F?) {
            take("""\b$verb\b.*?(?=[.;]|\b(?:paint|drywall|sheetrock|then|frame|hang|install|lay)\b|\s*$)""") { m ->
                if (task !in r.tasks) { r = r.copy(tasks = r.tasks + task); out += task.label }
                if (Regex("""\bnew wall\b""").containsMatchIn(m.value) && task == Task.DRYWALL) set(F.DW_NEW_WALL, WalkSheet.YES, task)
                else if (Regex("""\b(walls?|whole room|everything)\b""").containsMatchIn(m.value)) set(walls, WalkSheet.YES, task)
                if (Regex("""\b(ceilings?|whole room|everything)\b""").containsMatchIn(m.value)) set(ceiling, WalkSheet.YES, task)
                if (trim != null && Regex("""\b(trim|baseboards?|casings?)\b""").containsMatchIn(m.value)) set(trim, WalkSheet.YES, task)
            }
        }
        surfaces("""(?:hang\s+|new\s+|put\s+up\s+|install\s+)*(?:the\s+)?(?:drywall|sheetrock)""", Task.DRYWALL, F.DW_WALLS, F.DW_CEILING, null)
        surfaces("""(?:re)?paint(?:ing)?""", Task.PAINT, F.PT_WALLS, F.PT_CEILING, F.PT_TRIM)

        // Floors
        listOf("""(?:lvp|vinyl plank|laminate|plank flooring)""" to FloorPlan.Type.LVP, """hardwoods?""" to FloorPlan.Type.HARDWOOD, """(?:floor tile|tile floors?|tile)""" to FloorPlan.Type.TILE, """carpet""" to FloorPlan.Type.CARPET)
            .firstOrNull { (w, _) -> take("""\b$w\b""") {} }?.let { set(F.FLOOR_KIND, it.second.word, Task.FLOOR) }
        take("""\bnew\s+(?:baseboards?|base\s+trim)\b""") { if (Task.FLOOR in r.tasks) set(F.FLOOR_BASE, WalkSheet.YES, Task.FLOOR) }

        // Doors and windows already there
        take("""\b(\d+)\s+(?:existing\s+|old\s+)?doors?\b""") { set(F.DOORS, it.groupValues[1]) }
        take("""\b(\d+)\s+(?:existing\s+|old\s+)?windows?\b""") { set(F.WINDOWS, it.groupValues[1]) }
        return r to out.distinct()
    }
}
