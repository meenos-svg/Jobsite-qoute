package com.example.domain

import java.util.Locale

/**
 * Reads each room's size and work out of what he typed in the walk-through ("12x14, 9 ft ceilings, 2 windows, paint the
 * walls"), so the drywall, paint and flooring counts don't need it typed again. Plain word rules, no AI. A size that
 * could mean something else (a window, a hole, a sheet of drywall) or that isn't clear is left out, never guessed.
 */
object WalkSizes {
    /** What a room gets: walls and ceiling can differ. */
    data class Faces(val walls: Boolean, val ceiling: Boolean)

    data class Room(
        val name: String,
        val lengthFt: Double? = null,
        val widthFt: Double? = null,
        val heightFt: Double? = null,
        val doors: Int? = null,
        val windows: Int? = null,
        /** More than one size was typed and nothing says which is the room. */
        val unclear: Boolean = false,
        /** New board on whole walls or ceiling; null when he didn't say. Patches are in [patchSqFt] instead. */
        val board: Faces? = null,
        val patches: Boolean = false,
        val patchSqFt: Double = 0.0,
        val paint: Faces? = null,
        val trim: Boolean = false,
        val floor: Boolean = false
    ) {
        val hasSize: Boolean get() = lengthFt != null && widthFt != null
        /** Not a room with walls: what's typed there goes for every room. */
        val isWholeJob: Boolean get() = name.trim().equals("Whole job", ignoreCase = true)
        internal val isOutside: Boolean get() = name.trim().startsWith("Outside", ignoreCase = true)

        fun plan(otherHeight: Double) = RoomPlan.Room(
            name.trim(), lengthFt ?: 0.0, widthFt ?: 0.0, heightFt ?: otherHeight, doors = doors ?: 1,
            windows = windows ?: if (name.startsWith("Closet", true) || name.startsWith("Hall", true)) 0 else 1
        )
    }

    private const val FT = """(?:ft\b\.?|feet\b|foot\b|['’])"""
    private const val INCH = """(?:"|”|in\b|inch(?:es)?\b)"""
    /** One side of a room: 12, 12.5, 12 ft, 12'6", 12 ft 6 in. */
    private const val SIDE = """(\d{1,2}(?:\.\d+)?)\s*(?:['’](\d{1,2})(?!\d)["”]?|$FT(?:\s*(\d{1,2})\s*$INCH)?)?"""
    private val SIZE = Regex("""(?<![\d./x'’\-])$SIDE\s*(?:x|×|\bby\b)\s*$SIDE(?!\d)(?:\s*(?:x|×|\bby\b)\s*(\d{1,2}(?:\.\d+)?))?""")

    /** Things that get measured but aren't the room. */
    private const val THING = """(?:holes?|patch(?:es)?(?!\s+(?:the|drywall|plaster|walls?|ceiling|it)\b)|spots?|sections?|tubs?|showers?|openings?|vanity|cabinets?|islands?|slabs?|pads?|hatch|skylights?|windows?|doors?|sheets?|boards?|panels?|plywood|osb|tiles?(?!\s+(?:the|floors?|it)\b)|posts?|beams?|rugs?|mirrors?|sinks?|joists?|studs?|headers?|deck|porch|wall)\b"""
    private const val LIKE = """(?:(?:new|old|big|bad|small|ceramic|porcelain|floor|glass|exterior|interior|steel|plywood|drywall|plaster|water)\s+)"""
    private val THING_AFTER = Regex("""^\s*$LIKE{0,2}$THING""")
    private val THING_BEFORE = Regex("""\b$THING(?:\s+(?:is|are|was|that's|thats|about|around|like|roughly)){0,3}\s*:?\s*$""")
    private val INCHES_AFTER = Regex("""^\s*$INCH""")
    private val ROOM_AFTER = Regex("""^\s*(?:(?:walk-?in|master|half|big|little|small|other|new|old)\s+){0,2}(bed|bath|kitchen|living|family|dining|office|den|hall|closet|laundry|basement|garage|foyer|entry|pantry)""")
    private val OOPS = Regex("""\b(?:no|nah|wait|actually|scratch that|make (?:that|it)|i mean|sorry)\b""")

    private val HEIGHT = listOf(
        Regex("""(?<![\d.x])(\d{1,2}(?:\.\d+)?)\s*-?\s*$FT\s*(?:(\d{1,2})\s*$INCH?\s*)?(?:(?:high|tall)\s+(?:ceilings?|walls?|lids?)|ceilings?|walls|lids?)\b"""),
        Regex("""\b(?:ceilings?|walls|lids?)\s+(?:(?:is|are|at|height|about|around)\s+){0,2}(\d{1,2}(?:\.\d+)?)\s*$FT(?:\s*(\d{1,2})\s*$INCH)?""")
    )
    private val COUNTS = mapOf("no" to 0, "a" to 1, "one" to 1, "two" to 2, "a couple" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8)
    private val COUNT = Regex("""(?<![\w\-/.])([1-9]\d?|no|one|two|three|four|five|six|seven|eight|a couple|a)\s+(?:of\s+)?(?:(?:new|old|big|small|bad|busted|broken|wood|vinyl|closet|exterior|interior|double[- ]hung)\s+){0,3}(doors?|windows?)\b""")

    private const val MATERIAL = """(?:carpet(?:ing)?|tiles?|lvp|vinyl|laminate|linoleum|hardwood|flooring|floors?|drywall|sheet\s?rock|plaster|trim|baseboards?)"""
    /** "tear out the old carpet" and "no paint" aren't new carpet and paint. */
    private val NOT_NEW = listOf(
        Regex("""\b(?:tear|rip|pull|yank|take|haul|remove|strip|demo|get\s+rid\s+of)(?:ing|ping|s)?\s+(?:(?:out|up|off|down)\s+)?(?:(?:the|all|old|existing|that|this|of)\s+){0,4}$MATERIAL(?:\s+(?:floors?|flooring|tiles?))?"""),
        Regex("""\b(?:old|existing)\s+$MATERIAL(?:\s+(?:floors?|flooring|tiles?))?"""),
        Regex("""\b(?:no|not|don't|dont|skip|without|already)\s+(?:(?:new|the|any|do|doing|need|needs)\s+){0,2}(?:(?:re)?paint\w*|prime\w*|$MATERIAL)""")
    )
    private val BOARD = Regex("""\b(?:drywall\w*|sheet\s?rock\w*|gypsum|wallboard)\b|\brock(?:ing)?\s+(?:the|walls?|ceilings?|it)\b""")
    private val PATCHY = Regex("""\b(?:patch\w*|holes?|repair\w*|fix\w*|spots?)\b""")
    private val PAINT = Regex("""\b(?:re)?paint(?:ing)?\b|\bprimer?\b""")
    private val TRIM = Regex("""\b(?:trim|baseboards?|casings?)\b""")
    private val WALLS = Regex("""\bwalls?\b""")
    private val CEILING = Regex("""\b(?:ceilings?|lids?)\b""")
    private val AREA = Regex("""\b(\d{1,4})\s*(?:sq\.?\s*(?:ft|feet|foot)|sf\b|square\s+(?:feet|foot))""")
    private val CLAUSE = Regex("""[,;\n]|\.(?!\d)""")

    /** [text] without the work he said comes out or isn't being done. */
    internal fun newWork(text: String): String = NOT_NEW.fold(text.lowercase(Locale.US)) { t, re -> re.replace(t, " ") }

    private fun feet(ft: String, inches: String): Double = ft.toDouble() + (inches.toDoubleOrNull() ?: 0.0) / 12

    fun read(name: String, notes: String): Room {
        val r = Room(name.trim().ifBlank { "Room" })
        val said = notes.lowercase(Locale.US)
        val low = r.name.lowercase(Locale.US)

        val sizes = if (r.isWholeJob || r.isOutside) emptyList() else SIZE.findAll(said).filter { m ->
            val g = m.groupValues
            val before = said.substring(0, m.range.first).split(CLAUSE).last()
            val after = said.substring(m.range.last + 1)
            val other = ROOM_AFTER.find(after)?.groupValues?.get(1)
            feet(g[1], g[2] + g[3]) in 3.0..60.0 && feet(g[4], g[5] + g[6]) in 3.0..60.0 && (g[7].isEmpty() || g[7].toDouble() in 6.5..20.0) &&
                !INCHES_AFTER.containsMatchIn(after) && !THING_AFTER.containsMatchIn(after) && !THING_BEFORE.containsMatchIn(before) &&
                (other == null || other in low)
        }.toList()
        fun dims(m: MatchResult) = m.groupValues.let { g -> feet(g[1], g[2] + g[3]) to feet(g[4], g[5] + g[6]) }
        val fixed = sizes.size > 1 && OOPS.containsMatchIn(said.substring(sizes[sizes.size - 2].range.last + 1, sizes.last().range.first))
        val size = if (fixed || sizes.map(::dims).distinct().size == 1) sizes.last() else null

        val height = size?.groupValues?.get(7)?.toDoubleOrNull()
            ?: HEIGHT.firstNotNullOfOrNull { it.find(said) }?.let { feet(it.groupValues[1], it.groupValues[2]) }?.takeIf { it in 6.5..20.0 }
        fun count(what: String, most: Int) = COUNT.findAll(said).filter { it.groupValues[2].startsWith(what) }
            .mapNotNull { m -> COUNTS[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull() }.filter { it <= most }.maxOrNull()

        // The height isn't work on the ceiling
        val work = newWork(HEIGHT.fold(said) { t, re -> re.replace(t, " ") }).split(CLAUSE)
        /** Naming only the walls or only the ceiling leaves the other out. */
        fun faces(clauses: List<String>): Faces? {
            if (clauses.isEmpty()) return null
            val walls = clauses.any(WALLS::containsMatchIn)
            val ceiling = clauses.any(CEILING::containsMatchIn)
            return if (walls == ceiling) Faces(true, true) else Faces(walls, ceiling)
        }
        val (patchy, whole) = work.filter(BOARD::containsMatchIn).partition(PATCHY::containsMatchIn)
        val painted = work.filter(PAINT::containsMatchIn)
        return r.copy(
            lengthFt = size?.let(::dims)?.first, widthFt = size?.let(::dims)?.second, unclear = size == null && sizes.isNotEmpty(),
            heightFt = height, doors = count("door", 6), windows = count("window", 20),
            board = faces(whole), patches = patchy.isNotEmpty(), patchSqFt = patchy.sumOf { c -> AREA.findAll(c).sumOf { it.groupValues[1].toDouble() } },
            paint = faces(painted), trim = painted.any(TRIM::containsMatchIn), floor = work.any(FloorChecker::isFloorJob)
        )
    }

    /** The rooms in the walk-through part of a quote's scope notes. */
    fun rooms(scopeNotes: String): List<Room> {
        val rooms = mutableListOf<Pair<String, String>>()
        WalkNotes.inside(scopeNotes).split(Regex("""\n\s*\n""")).map { it.trim() }.filter { it.isNotBlank() }.forEach { part ->
            val name = part.substringBefore("\n").trim()
            val notes = part.substringAfter("\n", "")
            when {
                name == "Pictures" && notes.lines().all { it.startsWith("- ") } -> Unit
                // A blank line he typed inside a room's notes, not a new room
                rooms.isNotEmpty() && (name.length > 40 || SIZE.containsMatchIn(name.lowercase(Locale.US))) -> rooms[rooms.lastIndex] = rooms.last().let { it.first to it.second + "\n" + part }
                else -> rooms += name to notes
            }
        }
        return rooms.map { (name, notes) -> read(name, notes) }
    }

    /** Rooms with work the [kind] check counts but no size it can use, in plain words. */
    fun missing(scopeNotes: String, kind: CheckKind): List<String> = rooms(scopeNotes).filter { !it.isWholeJob && !it.isOutside }.mapNotNull { r ->
        val needsRoom = when (kind) {
            CheckKind.ROOMS -> r.board != null || r.paint != null
            CheckKind.FLOOR -> r.floor
            else -> false
        }
        when {
            needsRoom && !r.hasSize -> "${r.name} isn't counted: " + (if (r.unclear) "it has more than one size in the walk-through." else "no size in the walk-through.") + " Type it there like 12x14."
            kind == CheckKind.ROOMS && r.patches && r.board == null && r.patchSqFt <= 0.0 -> "${r.name}: the drywall patches aren't counted. Type about how many sq ft in the walk-through, like \"patch 20 sq ft of drywall\"."
            else -> null
        }
    }

    /** The line under a room's notes: what the counts take from them. */
    fun heard(name: String, notes: String): String {
        val r = read(name, notes)
        if (r.isWholeJob || r.isOutside) return ""
        if (r.unclear) return "More than one room size in here, so the counts won't use any. Leave just the one."
        if (!r.hasSize) return "Type the size like 12x14, 9 ft ceilings, 2 windows, and the drywall, paint and floor counts use it."
        fun n(v: Double) = DeckPlan.n(v)
        fun many(k: Int, what: String) = "$k $what" + if (k == 1) "" else "s"
        fun on(f: Faces) = listOfNotNull("walls".takeIf { f.walls }, "ceiling".takeIf { f.ceiling }).joinToString(" and ")
        val p = r.plan(8.0)
        val work = listOfNotNull(r.board?.let { "drywall ${on(it)}" }, "patch ${n(r.patchSqFt)} sq ft".takeIf { r.patchSqFt > 0 }, r.paint?.let { "paint ${on(it)}" }, "new floor".takeIf { r.floor })
        return "Counts use ${n(p.lengthFt)} x ${n(p.widthFt)} ft, " + (if (r.heightFt == null) "8 ft walls unless you say" else "${n(p.heightFt)} ft walls") +
            ", ${many(p.doors, "door")}, ${many(p.windows, "window")}" + (if (work.isEmpty()) "" else ": " + work.joinToString(", ")) + "."
    }
}
