package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * The walk-through window's notes for one quote: a card per room with the work ticked and the boxes filled in.
 * [WalkBuilder] turns it into a written scope and material counts. Boxes hold what was typed; a box that is blank or
 * can't be read is never guessed, it goes on the "still needed" list instead.
 */
data class WalkSheet(
    val rooms: List<Room> = emptyList(),
    /** Whole-job boxes: see [Job]. */
    val job: Map<String, String> = emptyMap(),
    /** Boxes added by hand that belong to the whole job. */
    val extras: List<Extra> = emptyList()
) {
    data class Extra(val label: String, val value: String = "")

    /** A kind of work he named himself. Unticked, it stays filled in but counts for nothing. [cost] is material per [unit], [hours] are for the room. */
    data class Own(
        val name: String, val on: Boolean = true, val qty: String = "", val unit: String = "each", val cost: String = "", val hours: String = "", val details: String = ""
    ) {
        /** How many: a "job" is one unless he says otherwise. Null when blank or unreadable. */
        fun count(): Double? = when {
            qty.isBlank() -> if (unit == JOB) 1.0 else null
            else -> (WalkNumbers.number(qty) ?: if (unit == LN_FT) WalkNumbers.feet(qty) else null)?.takeIf { it > 0 }
        }
        companion object {
            const val JOB = "job"
            const val LN_FT = "ln ft"
            val UNITS = listOf("each", "sq ft", LN_FT, JOB)
        }
    }

    /** His own kind of work as remembered for the next room or job. */
    data class OwnKind(val name: String, val unit: String = "each", val cost: String = "", val costAt: Long = 0)

    data class Room(
        val name: String,
        val tasks: Set<Task> = emptySet(),
        /** What's in the boxes, by [F] name. */
        val boxes: Map<String, String> = emptyMap(),
        val extras: List<Extra> = emptyList(),
        val notes: String = "",
        /** Stays the same when the room is renamed; pictures are filed under it. */
        val id: String = "",
        val own: List<Own> = emptyList()
    ) {
        operator fun get(f: F): String = boxes[f.name].orEmpty().trim()
        fun on(f: F): Boolean = this[f] == YES
        fun with(f: F, value: String): Room = copy(boxes = if (value.isBlank()) boxes - f.name else boxes + (f.name to value))
        fun toggle(f: F): Room = with(f, if (on(f)) "" else YES)
        /** Ticks his own work in this room, adding it when it isn't there. */
        fun withOwn(kind: OwnKind): Room {
            val name = kind.name.trim()
            val i = own.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            return if (i >= 0) copy(own = own.toMutableList().also { it[i] = own[i].copy(on = true) }) else copy(own = own + Own(name, unit = kind.unit, cost = kind.cost))
        }
        val isBlank: Boolean get() = tasks.isEmpty() && own.isEmpty() && boxes.isEmpty() && notes.isBlank() && extras.all { it.value.isBlank() }
    }

    enum class Task(val label: String) {
        TEAR_OUT("Tear-out"), FRAMING("Framing"), DRYWALL("Drywall"), PAINT("Paint"), OPENINGS("Doors & windows"), FLOOR("Flooring")
    }

    /** The built-in boxes. */
    enum class F(val label: String) {
        SIZE("Room size, L x W (ft)"), HEIGHT("Wall height (ft)"), DOORS("Doors in the room"), WINDOWS("Windows in the room"),
        TEAR_WHAT("What comes out"), TEAR_HOURS("Tear-out hours"),
        WALL_FT("New wall (ft)"), WALL_OPENINGS("Openings in it"), STUD("Studs"), OUTSIDE("Outside wall"), BEARING("Bearing wall"),
        FIX_STUDS("Studs to fix"), FIX_HOURS("Repair hours"),
        DW_WALLS("Walls"), DW_CEILING("Ceiling"), DW_NEW_WALL("New wall, both sides"), DW_PATCH("Patches (sq ft)"), DW_HOURS("Tape and finish hours"),
        PT_WALLS("Walls"), PT_CEILING("Ceiling"), PT_TRIM("Trim"), PT_HOURS("Paint hours"),
        NEW_DOORS("New doors"), DOOR_WIDTH("Door width (in)"), DOOR_KIND("Door kind"), DOOR_WIDEN("Cut the opening wider"),
        NEW_WINDOWS("New windows"), WINDOW_SIZE("Window W x H (in)"), HANG_HOURS("Hang and set hours"),
        FLOOR_KIND("Floor"), FLOOR_BASE("New baseboard"), FLOOR_HOURS("Floor laying hours")
    }

    /** Whole-job boxes. */
    enum class Job(val label: String) { SPACING("Stud spacing (in)"), COATS("Coats of paint"), HAUL("Debris"), HAUL_COST("Dumpster or dump fee ($)"), OLD_HOUSE("Built before 1978") }

    operator fun get(j: Job): String = job[j.name].orEmpty().trim()
    fun with(j: Job, value: String): WalkSheet = copy(job = if (value.isBlank()) job - j.name else job + (j.name to value))
    fun withRoom(i: Int, r: Room): WalkSheet = copy(rooms = rooms.toMutableList().also { it[i] = r })

    /** Adds a room, numbering a repeat ("Bedroom 2"). A bathroom comes with its fixture boxes. */
    fun addRoom(kind: String): WalkSheet {
        val base = kind.trim().ifBlank { "Room" }
        val taken = rooms.map { it.name.lowercase(Locale.US) }.toSet()
        var name = base
        var n = 2
        while (name.lowercase(Locale.US) in taken) name = "$base ${n++}"
        val extras = if (base.contains("bath", ignoreCase = true)) listOf("Tub or shower", "Toilet", "Vanity", "Exhaust fan").map { Extra(it) } else emptyList()
        return copy(rooms = rooms + Room(name, extras = extras, id = newId()))
    }

    /** Gives an id to rooms saved before rooms had one. */
    fun withIds(): WalkSheet = if (rooms.none { it.id.isBlank() }) this else copy(rooms = rooms.map { if (it.id.isBlank()) it.copy(id = newId()) else it })

    val isBlank: Boolean get() = rooms.all { it.isBlank } && extras.all { it.value.isBlank() } && job.isEmpty()

    fun encode(): String = buildString {
        job.forEach { (k, v) -> appendLine("job\t$k\t${esc(v)}") }
        extras.forEach { appendLine("jobbox\t${esc(it.label)}\t${esc(it.value)}") }
        rooms.forEach { r ->
            appendLine("room\t${esc(r.name)}")
            if (r.id.isNotBlank()) appendLine("id\t${esc(r.id)}")
            r.tasks.forEach { appendLine("task\t${it.name}") }
            r.boxes.forEach { (k, v) -> appendLine("box\t$k\t${esc(v)}") }
            r.own.forEach { o -> appendLine("own\t" + listOf(o.name, if (o.on) YES else "", o.qty, o.unit, o.cost, o.hours, o.details).joinToString("\t") { esc(it) }) }
            r.extras.forEach { appendLine("extra\t${esc(it.label)}\t${esc(it.value)}") }
            if (r.notes.isNotBlank()) appendLine("notes\t${esc(r.notes)}")
        }
    }

    companion object {
        const val YES = "yes"
        val ROOM_KINDS = listOf("Room", "Bedroom", "Bathroom", "Kitchen", "Living room", "Dining room", "Hall", "Closet", "Laundry", "Basement", "Garage", "Outside")

        private fun newId() = java.util.UUID.randomUUID().toString()
        private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", " ").replace("\r", "").replace("\n", "\\n")
        private fun unesc(s: String) = Regex("""\\(.)""").replace(s) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }

        fun parse(text: String): WalkSheet {
            var sheet = WalkSheet()
            fun last(change: (Room) -> Room) {
                if (sheet.rooms.isNotEmpty()) sheet = sheet.withRoom(sheet.rooms.lastIndex, change(sheet.rooms.last()))
            }
            text.lines().map { it.split("\t") }.forEach { p ->
                val a = unesc(p.getOrNull(1).orEmpty())
                val b = unesc(p.getOrNull(2).orEmpty())
                when (p[0]) {
                    "job" -> sheet = sheet.copy(job = sheet.job + (a to b))
                    "jobbox" -> sheet = sheet.copy(extras = sheet.extras + Extra(a, b))
                    "room" -> sheet = sheet.copy(rooms = sheet.rooms + Room(a))
                    "id" -> last { it.copy(id = a) }
                    "task" -> Task.entries.firstOrNull { it.name == a }?.let { t -> last { it.copy(tasks = it.tasks + t) } }
                    "box" -> last { it.copy(boxes = it.boxes + (a to b)) }
                    "own" -> {
                        fun at(i: Int) = unesc(p.getOrNull(i).orEmpty())
                        last { it.copy(own = it.own + Own(a, b == YES, at(3), at(4).ifBlank { "each" }, at(5), at(6), at(7))) }
                    }
                    "extra" -> last { it.copy(extras = it.extras + Extra(a, b)) }
                    "notes" -> last { it.copy(notes = a) }
                }
            }
            return sheet
        }
    }
}

/** Reads measurements the way they get typed or spoken. Null means "can't read it", never a guess. */
object WalkNumbers {
    private val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
        "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { it.value to it.index }
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

    /** "twelve and a half by fourteen" -> "12.5 by 14"; curly quotes and the times sign become plain. */
    fun digits(text: String): String {
        var t = text.lowercase(Locale.US).replace('’', '\'').replace('′', '\'').replace('”', '"').replace('″', '"').replace('×', 'x')
        t = Regex("""\b(${tens.keys.joinToString("|")})(?:[\s-]+(${ones.keys.drop(1).take(9).joinToString("|")}))?\b""").replace(t) { m ->
            (tens.getValue(m.groupValues[1]) + (ones[m.groupValues[2]] ?: 0)).toString()
        }
        t = Regex("""\b(${ones.keys.joinToString("|")})\b""").replace(t) { ones.getValue(it.value).toString() }
        // "fours", "sixes", "sixteens": how lumber and spacing get said
        t = Regex("""\b(${ones.keys.drop(1).joinToString("|")})e?s\b""").replace(t) { ones.getValue(it.groupValues[1]).toString() }
        t = Regex("""\b(\d+)\s+(?:and\s+)?(?:a\s+half|half|1/2)\b""").replace(t, "$1.5")
        return ABOUT.replace(t, "")
    }

    /** "bout 12", "12ish", "12 or so": the number is still the one that was said. */
    private val ABOUT = Regex("""(?:\b|')(?:about|bout|roughly|around|approx(?:imately)?\.?|maybe|like|probably|somewhere\s+around|right\s+at|close\s+to)\s+(?=(?:a\s+)?\d)|~\s*(?=\d)|(?<=\d)\s*-?ish\b|\s+(?:or\s+so|give\s+or\s+take)\b""")

    /** True when a number was given as "about", so the window can say to measure it. */
    fun saidAbout(text: String): Boolean = ABOUT.containsMatchIn(text.lowercase(Locale.US).let { t ->
        Regex("""\b(${(ones.keys + tens.keys).joinToString("|")})""").replace(t) { "1" }
    })

    private const val NUM = """(\d+(?:\.\d+)?)"""

    fun feet(text: String): Double? {
        val t = digits(text).trim()
        Regex("""^$NUM\s*(?:'|ft\.?|feet|foot)\s*(?:and\s+)?$NUM\s*(?:"|''|in\.?|inch|inches)?$""").find(t)?.let { m ->
            val inches = m.groupValues[2].toDouble()
            return if (inches < 12) m.groupValues[1].toDouble() + inches / 12 else null
        }
        Regex("""^$NUM\s*(?:"|''|in\.?|inch|inches)$""").find(t)?.let { return it.groupValues[1].toDouble() / 12 }
        return Regex("""^$NUM\s*(?:'|ft\.?|feet|foot)?$""").find(t)?.groupValues?.get(1)?.toDouble()
    }

    /** "12x14", "12 by 14", "12'6 x 14". */
    fun size(text: String): Pair<Double, Double>? {
        val p = digits(text).split(Regex("""\s*(?:\bby\b|x)\s*"""))
        if (p.size != 2) return null
        val a = feet(p[0]) ?: return null
        val b = feet(p[1]) ?: return null
        return (a to b).takeIf { a in 1.0..300.0 && b in 1.0..300.0 }
    }

    /** "36x60" in inches. */
    fun inches(text: String): Pair<Int, Int>? =
        Regex("""^(\d{2,3})\s*(?:"|in\.?|inch|inches)?\s*(?:by|x)\s*(\d{2,3})\s*(?:"|in\.?|inch|inches)?$""").find(digits(text).trim())
            ?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }?.takeIf { it.first in 12..144 && it.second in 12..144 }

    fun number(text: String): Double? =
        Regex("""^\$?$NUM\s*(?:sq\.?\s*ft\.?|square feet|hours?|hrs?|in\.?|inch|inches|")?$""").find(digits(text).trim().replace(",", ""))?.groupValues?.get(1)?.toDouble()

    fun count(text: String): Int? = number(text)?.takeIf { it % 1.0 == 0.0 && it < 1000 }?.toInt()
}

/** What the walk-through adds up to. */
data class WalkResult(
    /** The scope in plain words, room by room, for the quote. */
    val scope: String,
    /** Boxes that must be filled before the count is whole. */
    val needed: List<String>,
    val additions: List<ProposedScopeAddition>,
    val updates: List<ProposedScopeQuantityUpdate>,
    /** Things to look at; nothing here is applied. */
    val headsUp: List<String>,
    val framePlan: FramePlan? = null,
    val roomPlan: RoomPlan? = null,
    val doorPlan: DoorPlan? = null,
    val floorPlan: FloorPlan? = null
) {
    val unpriced: List<ProposedScopeAddition> get() = additions.filter { WalkBuilder.NO_PRICE in it.verificationNote }
    val noHours: List<ProposedScopeAddition> get() = additions.filter { WalkBuilder.NO_HOURS in it.verificationNote }
    val hasLines: Boolean get() = additions.isNotEmpty() || updates.isNotEmpty()

    fun toPending(estimateId: Long) = PendingScopeModification(estimateId, INSTRUCTION, "From the walk-through.", additions, updates)

    companion object { const val INSTRUCTION = "Walk-through" }
}

/** Turns a [WalkSheet] into scope and lines with the same takeoffs the quote checks use. Plain math, no AI. */
object WalkBuilder {
    const val NO_PRICE = "NO PRICE YET."
    const val NO_HOURS = "NO HOURS YET."
    private const val FROM = "From the walk-through."

    private fun n(v: Double) = DeckPlan.n(v)

    fun build(sheet: WalkSheet, lines: List<EstimateLineItemEntity> = emptyList(), priceBook: List<PriceBookItemEntity> = emptyList()): WalkResult {
        val needed = mutableListOf<String>()
        val headsUp = mutableListOf<String>()
        val scope = StringBuilder()
        val walls = mutableMapOf<Int, MutableList<FramePlan.Wall>>()
        val rooms = mutableListOf<RoomPlan.Room>()
        val floors = mutableMapOf<Pair<FloorPlan.Type, Boolean>, MutableList<RoomPlan.Room>>()
        val openings = mutableListOf<DoorPlan.Opening>()
        val own = mutableListOf<ProposedScopeAddition>()
        val hours = linkedMapOf<Labor, Double>()
        val hoursMissing = mutableMapOf<Labor, MutableList<String>>()
        val oc = WalkNumbers.count(sheet[WalkSheet.Job.SPACING])?.takeIf { it in setOf(12, 16, 24) } ?: 16
        val coats = WalkNumbers.count(sheet[WalkSheet.Job.COATS])?.takeIf { it in 1..4 } ?: 2

        // His own work: the same kind and unit is one line on the quote, whatever room it's in
        fun ownKey(o: WalkSheet.Own) = o.name.trim().lowercase(Locale.US) to o.unit
        val ownOn = sheet.rooms.flatMap { r -> r.own.filter { it.on && it.name.isNotBlank() } }
        val ownNames = ownOn.groupBy { it.name.trim().lowercase(Locale.US) }.values.flatMap { g ->
            val units = g.map { it.unit }.distinct()
            units.map { u -> ownKey(g.first().copy(unit = u)) to g.first().name.trim() + if (units.size > 1) " ($u)" else "" }
        }.toMap()
        val ownCosts = ownOn.groupBy(::ownKey).mapValues { (_, g) -> g.mapNotNull { WalkNumbers.number(it.cost) }.distinct() }
        val ownLines = mutableListOf<ProposedScopeAddition>()

        sheet.rooms.forEach { r ->
            val here = mutableListOf<String>()
            fun need(what: String) { needed += "${r.name}: $what" }
            /** Reads a box; an unreadable one is listed, a blank one only when [why] says it's needed. */
            fun <T : Any> read(f: WalkSheet.F, why: String? = null, parse: (String) -> T?): T? {
                val t = r[f]
                if (t.isBlank()) { if (why != null) need("${f.label.substringBefore(" (").lowercase(Locale.US)} ($why)"); return null }
                return parse(t) ?: run { need("can't read \"$t\" in ${f.label}"); null }
            }
            fun labor(kind: Labor, f: WalkSheet.F) {
                val h = read(f, null) { WalkNumbers.number(it) }
                hours[kind] = (hours[kind] ?: 0.0) + (h ?: 0.0)
                if (h == null) hoursMissing.getOrPut(kind) { mutableListOf() } += r.name
            }
            fun has(t: WalkSheet.Task) = t in r.tasks
            val dwRoom = has(WalkSheet.Task.DRYWALL) && (r.on(WalkSheet.F.DW_WALLS) || r.on(WalkSheet.F.DW_CEILING))
            val ptRoom = has(WalkSheet.Task.PAINT)
            val wallsCount = (has(WalkSheet.Task.DRYWALL) && r.on(WalkSheet.F.DW_WALLS)) || (ptRoom && (r.on(WalkSheet.F.PT_WALLS) || r.on(WalkSheet.F.PT_TRIM)))
            val needHeight = wallsCount || (has(WalkSheet.Task.FRAMING) && r[WalkSheet.F.WALL_FT].isNotBlank())
            val needSize = dwRoom || ptRoom || has(WalkSheet.Task.FLOOR)
            val size = read(WalkSheet.F.SIZE, if (needSize) "sizes the materials" else null) { WalkNumbers.size(it) }
            val height = read(WalkSheet.F.HEIGHT, if (needHeight) "sizes the walls" else null) { t -> WalkNumbers.feet(t)?.takeIf { it in 4.0..24.0 } }
            val doors = read(WalkSheet.F.DOORS) { WalkNumbers.count(it) }
            val windows = read(WalkSheet.F.WINDOWS) { WalkNumbers.count(it) }
            if (wallsCount && size != null && (r[WalkSheet.F.DOORS].isBlank() || r[WalkSheet.F.WINDOWS].isBlank()))
                headsUp += "${r.name}: no door or window count, so those aren't taken out of the walls."

            if (has(WalkSheet.Task.TEAR_OUT)) {
                val what = r[WalkSheet.F.TEAR_WHAT]
                if (what.isBlank()) need("what comes out (tear-out)")
                here += "Tear out " + what.ifBlank { "(to be listed)" }
                labor(Labor.TEAR, WalkSheet.F.TEAR_HOURS)
            }

            var newWall: Pair<Double, Double>? = null
            if (has(WalkSheet.Task.FRAMING)) {
                val ft = read(WalkSheet.F.WALL_FT) { t -> WalkNumbers.feet(t)?.takeIf { it > 0 } }
                val fix = read(WalkSheet.F.FIX_STUDS) { WalkNumbers.count(it) } ?: 0
                val stud = read(WalkSheet.F.STUD, "2x4 or 2x6") { t -> Regex("""([46])\s*$""").find(t)?.groupValues?.get(1)?.toInt() }
                val gaps = read(WalkSheet.F.WALL_OPENINGS) { WalkNumbers.count(it) } ?: 0
                if (r[WalkSheet.F.WALL_FT].isBlank() && r[WalkSheet.F.FIX_STUDS].isBlank()) need("feet of new wall, or studs to replace (framing)")
                val outside = r.on(WalkSheet.F.OUTSIDE)
                val bearing = r.on(WalkSheet.F.BEARING)
                if (ft != null) {
                    here += "Frame ${n(ft)} ft of new ${if (outside) "outside " else ""}${if (bearing) "bearing " else ""}wall" +
                        (height?.let { ", ${n(it)} ft high" } ?: "") + (stud?.let { ", 2x$it studs at $oc in on center" } ?: "") +
                        (if (gaps > 0) ", with $gaps framed opening${if (gaps == 1) "" else "s"}" else "")
                    if (height != null) {
                        newWall = ft to height
                        if (stud != null) walls.getOrPut(stud) { mutableListOf() } += FramePlan.Wall("${r.name} wall", ft, height, gaps, outside)
                    }
                    if (bearing && gaps > 0) headsUp += "${r.name}: openings in a bearing wall. Size each header from your header table; the quote carries a 2-ply 2x10."
                }
                if (fix > 0) {
                    here += "Replace or sister $fix stud${if (fix == 1) "" else "s"}"
                    if (stud != null) own += line("Framing", "2-in x $stud-in Stud (replace or sister)", fix.toDouble(), "board", if (stud == 6) 7.0 else 4.5,
                        "$FROM Typical retail price; confirm with your supplier.")
                    labor(Labor.FIX, WalkSheet.F.FIX_HOURS)
                }
            }

            var patch = 0.0
            if (has(WalkSheet.Task.DRYWALL)) {
                val typed = read(WalkSheet.F.DW_PATCH) { WalkNumbers.number(it) } ?: 0.0
                patch += typed
                if (r.on(WalkSheet.F.DW_NEW_WALL)) {
                    if (newWall != null) patch += 2 * newWall.first * newWall.second else need("new wall length and height (drywall on both sides)")
                }
                if (!dwRoom && r[WalkSheet.F.DW_PATCH].isBlank() && !r.on(WalkSheet.F.DW_NEW_WALL)) need("walls, ceiling or patches? (drywall)")
                val parts = listOfNotNull("walls".takeIf { r.on(WalkSheet.F.DW_WALLS) }, "ceiling".takeIf { r.on(WalkSheet.F.DW_CEILING) },
                    "both sides of the new wall".takeIf { r.on(WalkSheet.F.DW_NEW_WALL) })
                if (parts.isNotEmpty()) here += "Hang, tape and finish new drywall on " + join(parts)
                if (typed > 0) here += "Patch and finish about ${n(typed)} sq ft of drywall"
                labor(Labor.TAPE, WalkSheet.F.DW_HOURS)
            }
            if (ptRoom) {
                val parts = listOfNotNull("walls".takeIf { r.on(WalkSheet.F.PT_WALLS) }, "ceiling".takeIf { r.on(WalkSheet.F.PT_CEILING) }, "trim".takeIf { r.on(WalkSheet.F.PT_TRIM) })
                if (parts.isEmpty()) need("walls, ceiling or trim? (paint)")
                else here += "Paint ${join(parts)}, $coats coat${if (coats == 1) "" else "s"}"
                labor(Labor.PAINT, WalkSheet.F.PT_HOURS)
            }
            val dwW = has(WalkSheet.Task.DRYWALL) && r.on(WalkSheet.F.DW_WALLS)
            val dwC = has(WalkSheet.Task.DRYWALL) && r.on(WalkSheet.F.DW_CEILING)
            // A room whose size or height is missing still counts its patches
            val sized = size != null && (height != null || !wallsCount)
            if ((sized && (dwRoom || ptRoom)) || patch > 0) rooms += RoomPlan.Room(
                r.name, if (sized) size!!.first else 0.0, if (sized) size!!.second else 0.0, height ?: 8.0, true, doors ?: 0, windows ?: 0,
                drywallWalls = dwW, drywallCeiling = dwC, paintWalls = ptRoom && r.on(WalkSheet.F.PT_WALLS),
                paintCeiling = ptRoom && r.on(WalkSheet.F.PT_CEILING), paintTrim = ptRoom && r.on(WalkSheet.F.PT_TRIM), patchSqFt = patch)

            if (has(WalkSheet.Task.OPENINGS)) {
                val newDoors = read(WalkSheet.F.NEW_DOORS) { WalkNumbers.count(it) } ?: 0
                val newWindows = read(WalkSheet.F.NEW_WINDOWS) { WalkNumbers.count(it) } ?: 0
                if (r[WalkSheet.F.NEW_DOORS].isBlank() && r[WalkSheet.F.NEW_WINDOWS].isBlank()) need("how many new doors or windows")
                val widen = r.on(WalkSheet.F.DOOR_WIDEN)
                if (newDoors > 0) {
                    val w = read(WalkSheet.F.DOOR_WIDTH, "new doors") { t -> WalkNumbers.count(t)?.takeIf { it in 12..144 } }
                    val kind = r[WalkSheet.F.DOOR_KIND].takeIf { it.isNotBlank() }?.let { DoorPlan.Kind.of(it) }
                    if (kind == null) need("door kind (new doors)")
                    here += "Install $newDoors new ${w?.let { "$it in " } ?: ""}${kind?.let { it.label.lowercase(Locale.US) } ?: "door"}${if (newDoors == 1) "" else "s"}" + (if (widen) ", opening cut wider" else "")
                    if (w != null && kind != null) {
                        openings += DoorPlan.Opening(kind, newDoors, w, widen = widen, bearing = widen && r.on(WalkSheet.F.BEARING))
                        own += unit(kind, w, 80, newDoors, priceBook)
                    }
                }
                if (newWindows > 0) {
                    val s = read(WalkSheet.F.WINDOW_SIZE, "new windows") { WalkNumbers.inches(it) }
                    here += "Install $newWindows new ${s?.let { "${it.first}x${it.second} in " } ?: ""}window${if (newWindows == 1) "" else "s"}"
                    if (s != null) {
                        openings += DoorPlan.Opening(DoorPlan.Kind.WINDOW, newWindows, s.first, s.second)
                        own += unit(DoorPlan.Kind.WINDOW, s.first, s.second, newWindows, priceBook)
                    }
                }
                if (newDoors + newWindows > 0) labor(Labor.HANG, WalkSheet.F.HANG_HOURS)
            }
            if (has(WalkSheet.Task.FLOOR)) {
                val kind = r[WalkSheet.F.FLOOR_KIND].takeIf { it.isNotBlank() }?.let { FloorPlan.Type.of(it) }
                val base = r.on(WalkSheet.F.FLOOR_BASE)
                if (kind == null) need("which floor (flooring)")
                here += "Install ${kind?.label?.lowercase(Locale.US) ?: "new"} flooring" + (if (base) " and new baseboard" else "")
                if (kind != null && size != null) floors.getOrPut(kind to base) { mutableListOf() } += RoomPlan.Room(r.name, size.first, size.second, height ?: 8.0, doors = doors ?: 0, windows = windows ?: 0)
                labor(Labor.FLOOR, WalkSheet.F.FLOOR_HOURS)
            }
            r.own.filter { it.on && it.name.isNotBlank() }.forEach { o ->
                val name = o.name.trim()
                val qty = o.count()
                if (qty == null) need(if (o.qty.isBlank()) "how much ${name} (${o.unit})" else "can't read \"${o.qty.trim()}\" for $name")
                here += name + (if (qty != null && !(o.unit == WalkSheet.Own.JOB && qty == 1.0)) ", ${n(qty)}" + (if (o.unit == "each") "" else " ${o.unit}") else "") +
                    (if (o.details.isNotBlank()) ": ${o.details.trim()}" else "")
                val h = WalkNumbers.number(o.hours)
                if (h == null) need(if (o.hours.isBlank()) "$name hours" else "can't read \"${o.hours.trim()}\" in $name hours")
                var cost = WalkNumbers.number(o.cost)
                if (cost == null && o.cost.isNotBlank()) need("can't read \"${o.cost.trim()}\" in $name cost")
                if (cost == null && o.cost.isBlank()) cost = ownCosts[ownKey(o)]?.singleOrNull()?.also {
                    headsUp += "${r.name}: $name has no cost, so it uses the \$${money(it)} from your other room."
                }
                if (qty != null) ownLines += line("Other", ownNames.getValue(ownKey(o)), qty, o.unit, cost ?: 0.0,
                    FROM + (if (cost == null) " $NO_PRICE" else "") + (if (h == null) " $NO_HOURS" else ""), h ?: 0.0)
            }
            r.extras.filter { it.value.isNotBlank() }.forEach {
                here += "${it.label.ifBlank { "Other" }}: ${it.value.trim()}"
                headsUp += "${r.name}: \"${it.label.ifBlank { "Other" }}\" is in the scope but has no priced line."
            }
            if (here.isEmpty() && r.tasks.isEmpty() && !r.isBlank) need("no work ticked")
            if (here.isNotEmpty()) {
                if (scope.isNotEmpty()) scope.append("\n\n")
                val dims = listOfNotNull(size?.let { "${n(it.first)} x ${n(it.second)} ft" }, height?.let { "${n(it)} ft walls" }).joinToString(", ")
                scope.append(r.name).append(if (dims.isNotEmpty()) " ($dims)" else "")
                here.forEach { scope.append("\n- ").append(it) }
            }
        }

        // Whole job
        val jobLines = sheet.extras.filter { it.value.isNotBlank() }.map { e ->
            headsUp += "\"${e.label.ifBlank { "Other" }}\" is in the scope but has no priced line."
            "${e.label.ifBlank { "Other" }}: ${e.value.trim()}"
        }.toMutableList()
        val haul = sheet[WalkSheet.Job.HAUL]
        if (haul.isNotBlank()) {
            val dumpster = haul == "Dumpster"
            jobLines += if (dumpster) "Dumpster for job debris" else "Haul off job debris"
            val cost = sheet[WalkSheet.Job.HAUL_COST].takeIf { it.isNotBlank() }?.let { t -> WalkNumbers.number(t) ?: run { needed += "Whole job: can't read \"$t\" in ${WalkSheet.Job.HAUL_COST.label}"; null } }
            own += line("Demolition", if (dumpster) "Dumpster rental and disposal" else "Haul off debris and disposal fee", 1.0, "each", cost ?: 0.0, FROM + if (cost == null) " $NO_PRICE" else "")
        } else if (sheet.rooms.any { WalkSheet.Task.TEAR_OUT in it.tasks }) needed += "Whole job: dumpster or haul it? (tear-out)"
        if (sheet[WalkSheet.Job.OLD_HOUSE] == WalkSheet.YES && sheet.rooms.any { r -> r.tasks.any { it != WalkSheet.Task.FLOOR } })
            headsUp += "Built before 1978: federal lead-safe rules can apply when old paint gets disturbed. Price the test or the setup if so."
        if (jobLines.isNotEmpty()) {
            if (scope.isNotEmpty()) scope.append("\n\n")
            scope.append("Whole job")
            jobLines.forEach { scope.append("\n- ").append(it) }
        }

        hours.forEach { (k, h) ->
            val missing = hoursMissing[k].orEmpty()
            if (missing.isNotEmpty()) needed += "${missing.joinToString(", ")}: ${k.words} hours"
            own += line(k.category, k.lineName, 1.0, "each", 0.0, FROM + if (missing.isNotEmpty()) " $NO_HOURS" else "", h)
        }

        // Rooms at different costs share one line at what they come to together
        ownLines.groupBy { it.itemName }.values.forEach { g ->
            val qty = g.sumOf { it.qty }
            val unpriced = g.any { NO_PRICE in it.verificationNote }
            if (unpriced && g.any { it.unitMaterialCost > 0 }) needed += "${g.first().itemName}: a cost for every room"
            own += g.first().copy(qty = qty, laborHours = g.sumOf { it.laborHours }, unitMaterialCost = if (unpriced) 0.0 else g.sumOf { it.qty * it.unitMaterialCost } / qty,
                verificationNote = FROM + (if (unpriced) " $NO_PRICE" else "") + (if (g.any { NO_HOURS in it.verificationNote }) " $NO_HOURS" else ""))
        }
        val ownLineNames = ownLines.map { it.itemName }.toSet()

        // The same takeoffs the quote checks use
        val framePlans = walls.map { (stud, w) -> FramePlan(w, oc, stud) }
        val roomPlan = RoomPlan(rooms, rooms.any { it.drywallWalls == true }, rooms.any { it.drywallCeiling == true }, rooms.any { it.paintWalls == true },
            rooms.any { it.paintCeiling == true }, rooms.any { it.paintTrim == true }, coats).takeIf { it.isUsable }
        val doorPlan = DoorPlan(openings).takeIf { it.isUsable }
        val floorPlans = floors.map { (k, r) -> FloorPlan(r, k.first, k.second) }
        fun takeoff(on: List<EstimateLineItemEntity>): List<DeckCheckResult> =
            framePlans.map { FrameChecker.check(on, plan = it) } + listOfNotNull(roomPlan?.let { RoomChecker.check(on, plan = it) }, doorPlan?.let { DoorChecker.check(on, plan = it) }) +
                floorPlans.map { FloorChecker.check(on, plan = it) }

        // Lines this window put on the quote before keep their names, so a second pass updates them instead of adding twice
        val fresh = merge(takeoff(emptyList()).flatMap { it.additions } + own)
        val freshNames = fresh.map { it.itemName }.toSet()
        val (mine, others) = lines.partition { it.itemName in freshNames }
        val checks = takeoff(others)
        val want = merge(checks.flatMap { it.additions } + own.filter { o -> others.none { sameUnit(it, o) } })
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mergeUpdates(checks.flatMap { it.updates }).toMutableList()
        want.forEach { a ->
            val have = mine.filter { it.itemName == a.itemName }
            if (have.isEmpty()) { additions += a; return@forEach }
            val line = have.maxBy { it.qty }
            val billed = have.sumOf { EstimateCalculator.computeBilledQty(it.qty, it.wastePct).toDouble() }
            val isLabor = a.itemName.startsWith(LABOR)
            when {
                isLabor && a.laborHours > 0 && a.laborHours != line.laborHours ->
                    updates += update(line, line.qty, a.laborHours, "The walk-through now says ${n(a.laborHours)} hours.")
                isLabor -> Unit
                a.itemName in ownLineNames -> {
                    // The amount he typed, before waste and rounding up
                    val typed = have.sumOf { it.qty }
                    val q = if (typed < a.qty - 1e-6) line.qty + a.qty - typed else line.qty
                    if (typed > a.qty + 1e-6) headsUp += "${a.itemName}: the quote has ${n(typed)}, the walk-through needs ${n(a.qty)}. Left alone."
                    val h = if (a.laborHours > 0) a.laborHours else line.laborHours
                    // A price already on the quote may have been checked since, so only an empty one gets filled
                    val cost = a.unitMaterialCost.takeIf { it > 0 && line.unitMaterialCost <= 0 }
                    if (a.unitMaterialCost > 0 && line.unitMaterialCost > 0 && kotlin.math.abs(a.unitMaterialCost - line.unitMaterialCost) > 0.005)
                        headsUp += "${a.itemName}: the quote has \$${money(line.unitMaterialCost)}, the walk-through says \$${money(a.unitMaterialCost)}. Left alone."
                    if (q != line.qty || h != line.laborHours || cost != null)
                        updates += update(line, q, h, "The walk-through now says ${n(a.qty)} ${a.unit}, ${n(h)} hours.").copy(newUnitMaterialCost = cost)
                }
                billed < a.qty - 1e-6 -> {
                    val q = line.qty + ceil(a.qty - billed - 1e-9)
                    updates += update(line, q, if (line.qty > 0) line.laborHours * q / line.qty else line.laborHours, "The walk-through now needs ${n(a.qty)}.")
                }
                billed > a.qty + 1e-6 && line.wastePct <= 0.0 -> headsUp += "${a.itemName}: the quote has ${n(billed)}, the walk-through needs ${n(a.qty)}. Left alone."
            }
        }
        val hasTear = Labor.TEAR in hours
        headsUp += checks.flatMap { it.warnings }.distinct().filterNot {
            it.startsWith("No client name") || (haul.isNotBlank() && it.startsWith("No disposal line")) || (hasTear && it.startsWith("No removal line"))
        }
        return WalkResult(scope.toString(), needed.distinct(), additions, updates, headsUp.distinct(),
            framePlans.maxByOrNull { p -> p.walls.sumOf { it.lengthFt } }, roomPlan, doorPlan, floorPlans.maxByOrNull { it.sqFt })
    }

    private const val LABOR = "Labor: "
    private fun money(v: Double) = String.format(Locale.US, "%.2f", v)

    /** Work the parts counts carry no hours for: the hours come from the boxes. */
    private enum class Labor(val words: String, val category: String, val lineName: String) {
        TEAR("tear-out", "Demolition", "${LABOR}tear-out"),
        FIX("framing repair", "Framing", "${LABOR}framing repair"),
        TAPE("tape and finish", "Drywall", "${LABOR}tape and finish drywall"),
        PAINT("paint", "Painting", "${LABOR}painting"),
        HANG("hang and set", "Doors & Windows", "${LABOR}hang doors and set windows"),
        FLOOR("floor laying", "Flooring", "${LABOR}lay flooring")
    }

    private fun join(p: List<String>) = if (p.size < 2) p.joinToString() else p.dropLast(1).joinToString(", ") + " and " + p.last()

    private fun line(category: String, name: String, qty: Double, unit: String, cost: Double, note: String, hours: Double = 0.0, sku: String? = null) =
        ProposedScopeAddition(category, name, qty, unit, 0.0, cost, hours, ConfidenceLevel.MEDIUM, needsVerification = sku == null, verificationNote = note, matchedSkuCode = sku)

    /** The door or window itself. Priced only from a Price Book item of the same kind and size; otherwise marked unpriced. */
    private fun unit(kind: DoorPlan.Kind, w: Int, h: Int, count: Int, book: List<PriceBookItemEntity>): ProposedScopeAddition {
        val match = book.filter { it.unitCost > 0 }.firstOrNull { b ->
            val s = Regex("""\b(\d{2,3})\s*-?\s*(?:in\.?|")?\s*x\s*(\d{2,3})\b""").find(b.itemName.lowercase(Locale.US))
            s != null && s.groupValues[1].toInt() == w && s.groupValues[2].toInt() == h && DoorPlanReader.kindOf(b.itemName) == kind &&
                DoorPlanReader.isDoorUnit(EstimateLineItemEntity(estimateId = 0, category = b.category, itemName = b.itemName, qty = 1.0, unit = b.unit, wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 0.0))
        }
        val name = "$w-in x $h-in " + when (kind) {
            DoorPlan.Kind.EXTERIOR -> "Prehung Exterior Door"
            DoorPlan.Kind.INTERIOR -> "Prehung Interior Door"
            DoorPlan.Kind.BIFOLD -> "Bifold Closet Door"
            DoorPlan.Kind.SLIDER -> "Sliding Patio Door"
            DoorPlan.Kind.WINDOW -> "Window"
        }
        return line("Doors & Windows", name, count.toDouble(), "each", match?.unitCost ?: 0.0,
            FROM + if (match != null) " Price from your Price Book: ${match.itemName}." else " $NO_PRICE", sku = match?.lowes_item_number)
    }

    /** A door or window already on the quote under another name covers the walk-through's line. */
    private fun sameUnit(l: EstimateLineItemEntity, a: ProposedScopeAddition): Boolean {
        val b = EstimateLineItemEntity(estimateId = 0, category = a.category, itemName = a.itemName, qty = a.qty, unit = a.unit, wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 0.0)
        if (a.category != "Doors & Windows" || !DoorPlanReader.isDoorUnit(b) || !DoorPlanReader.isDoorUnit(l) || l.qty < a.qty) return false
        fun dims(s: String) = Regex("""\b(\d{2,3})\s*-?\s*(?:in\.?|")?\s*x\s*(\d{2,3})\b""").find(s.lowercase(Locale.US))?.groupValues?.drop(1)
        return DoorPlanReader.kindOf(l.itemName) == DoorPlanReader.kindOf(a.itemName) && dims(l.itemName) == dims(a.itemName)
    }

    private fun merge(all: List<ProposedScopeAddition>): List<ProposedScopeAddition> = all.groupBy { it.itemName }.values.map { g ->
        if (g.size == 1) g.single() else g.first().copy(qty = g.sumOf { it.qty }, laborHours = g.sumOf { it.laborHours },
            verificationNote = g.map { it.verificationNote }.distinct().joinToString(" "))
    }

    private fun mergeUpdates(all: List<ProposedScopeQuantityUpdate>): List<ProposedScopeQuantityUpdate> = all.groupBy { it.lineItemId }.values.map { g ->
        if (g.size == 1) g.single() else g.first().copy(newQty = g.first().oldQty + g.sumOf { it.newQty - it.oldQty },
            newLaborHours = g.first().oldLaborHours + g.sumOf { it.newLaborHours - it.oldLaborHours }, reason = g.map { it.reason }.distinct().joinToString(" "))
    }

    private fun update(l: EstimateLineItemEntity, qty: Double, hours: Double, why: String) =
        ProposedScopeQuantityUpdate(l.id, l.itemName, l.category, l.unit.ifBlank { "each" }, l.qty, qty, l.laborHours, hours, why)
}

/** Keeps the walk-through's part of a quote's scope notes in one marked block, so saving again replaces it. */
object WalkNotes {
    private const val START = "--- Walk-through ---"
    private const val END = "--- End of walk-through ---"

    fun put(notes: String, sheet: WalkSheet, result: WalkResult): String {
        val block = buildString {
            appendLine(START)
            appendLine(result.scope)
            val said = sheet.rooms.filter { it.notes.isNotBlank() }
            if (said.isNotEmpty()) { appendLine().appendLine("Notes"); said.forEach { appendLine("${it.name}: ${it.notes.trim()}") } }
            if (result.needed.isNotEmpty()) { appendLine().appendLine("Still needed"); result.needed.forEach { appendLine("- $it") } }
            append(END)
        }
        val a = notes.indexOf(START)
        val b = notes.indexOf(END)
        val rest = if (a >= 0 && b > a) notes.substring(0, a).trim() to notes.substring(b + END.length).trim() else notes.trim() to ""
        return listOf(rest.first, block, rest.second).filter { it.isNotBlank() }.joinToString("\n\n")
    }
}
