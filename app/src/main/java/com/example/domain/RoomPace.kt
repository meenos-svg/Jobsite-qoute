package com.example.domain

import com.example.data.EstimateLineItemEntity
import java.util.Locale

/**
 * A bathroom floor takes longer than the same square feet of bedroom: cuts around the toilet, tub, vanity and door
 * jambs. This works out which kind of room a line is in from what's already typed, and how many coats a paint line is,
 * so the Price Book's hours can be raised to fit. Plain word rules, no AI. It never guesses between two rooms: with
 * both on a quote and nothing saying which, the room is null and the contractor picks it.
 */
object RoomPace {
    enum class Kind(val key: String) { OPEN("open"), TIGHT("tight"), MIXED("mixed") }

    /**
     * The contractor's own numbers. The ones it starts with are rough, not measured from any crew.
     * [tightPct] = how much longer a tight room takes. [plankPerHour] = sq ft of plank floor a man lays in an hour in an
     * open room, for lines the Price Book has no hours for. [bookCoats] = the coats the Price Book's paint hours cover.
     */
    data class Numbers(val tightPct: Double = 40.0, val plankPerHour: Double = 40.0, val bookCoats: Int = 2) {
        fun clean() = Numbers(
            tightPct.takeIf { it.isFinite() }?.coerceIn(0.0, 300.0) ?: 40.0,
            plankPerHour.takeIf { it.isFinite() && it > 0.0 }?.coerceIn(1.0, 500.0) ?: 40.0,
            bookCoats.coerceIn(1, MAX_COATS)
        )
    }

    /** What the contractor tapped on one line; null = go by what's typed. */
    data class Pick(val kind: Kind? = null, val coats: Int? = null, val tearOutAnswered: Boolean = false)

    enum class Ask { ROOM, COATS, TEAR_OUT }

    /** Something worth asking about a line: the answer changes its hours, or finds work nobody priced. [trade] = the check it belongs under. */
    data class Question(val ask: Ask, val line: EstimateLineItemEntity, val trade: CheckKind)

    /** [room] is what to call it ("Bathroom"), null when the contractor only picked the kind. [coats] is null when it isn't paint; [coatsSure] is false when nothing says how many. */
    data class Spot(val kind: Kind?, val room: String?, val coats: Int?, val picked: Boolean = false, val coatsSure: Boolean = true)

    const val MAX_COATS = 5

    private val TIGHT = Regex("""\b((?:half |guest |master |hall )?bath(?:room)?|powder room|closet|laundry(?: room)?|pantry|toilet room|water closet|utility room|mudroom)s?\b""")
    private val OPEN = Regex("""\b((?:master |guest )?bedroom|living room|family room|great room|dining room|den|office|kitchen|basement|garage|hall(?:way)?|foyer|entry|sunroom|bonus room|playroom)s?\b""")
    /** A kind of paint or caulk, not a room. */
    private val PRODUCT = Regex("""\b(?:kitchen|bath(?:room)?)\s*(?:&|and|/|\+)\s*(?:kitchen|bath(?:room)?)\b(?=.*\b(?:paint|caulk|sealant|primer|enamel)\b)""")
    /** Things named for a room, sitting in any room. */
    private val NOT_A_ROOM = Regex("""\b(?:closet|garage|pantry|entry|office)\s+(?:doors?|rods?|shel\w+|openers?)\b""")

    private val SURFACE = Regex("""\b(floor(?:s|ing)?|subfloor|underlayment|lvp|lvt|vinyl|laminate|hardwood|plank|carpet|tiles?|backer ?board|cement board|drywall|sheet ?rock|greenboard|gypsum|(?:re)?paint(?:ing)?|primer?|baseboards?|quarter round|casing)\b""")
    private val SURFACE_CATEGORIES = setOf("flooring", "tile", "drywall", "painting")
    private val NOT_ROOM_WORK = setOf("demo", "roofing", "siding", "decking", "fencing", "concrete", "landscaping", "electrical", "plumbing", "bath & shower", "cabinets")
    private val COMING_OUT = Regex("""\b(demo|demolition|tear[- ]?(?:out|off|up)|remov\w+|dispos\w*|haul\w*)\b""")
    private val PLANK = Regex("""\b(lvp|lvt|vinyl|laminate|plank)\b""")
    private val NOT_PLANK = Regex("""\b(sheet vinyl|vinyl sheet|vinyl siding|underlayment|baseboards?|quarter round|trim|transitions?|stairs?)\b""")
    private val PAINT = Regex("""\b(?:re)?paint(?:ing)?\b""")
    private val NOT_PAINT = Regex("""\b(paint(?:er'?s)? (?:tape|caulk|tools?|trays?|rollers?|brush\w*)|paintable|caulk|drop ?cloths?)\b""")
    private val PRIMER = Regex("""\bprim(?:er?|ing)\b""")
    private val COATS = Regex("""\b(one|two|three|four|five|[1-5])[- ]+(?:(?:finish|top|full)\s+)?coats?\b""")
    private val COUNT = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5)
    private val NEW_BOARD = Regex("""\b(drywall|sheet ?rock|greenboard|gypsum)\b""")
    private val NOT_BOARD = Regex("""\b(tape|mud|compound|screws?|patch\w*|repair\w*|corner|bead|sand\w*)\b""")

    private fun low(s: String) = s.lowercase(Locale.US)

    /** Floors, tile, drywall, paint and trim: the work a tight room slows down. */
    fun isRoomWork(line: EstimateLineItemEntity): Boolean {
        val name = low(line.itemName)
        val category = low(line.category.trim())
        if (category in NOT_ROOM_WORK || COMING_OUT.containsMatchIn(name) || NOT_PAINT.containsMatchIn(name)) return false
        return category in SURFACE_CATEGORIES || SURFACE.containsMatchIn(name)
    }

    fun isPaint(line: EstimateLineItemEntity): Boolean {
        val name = low(line.itemName)
        return isRoomWork(line) && PAINT.containsMatchIn(name)
    }

    private fun isPlank(line: EstimateLineItemEntity): Boolean {
        val name = low(line.itemName)
        return isRoomWork(line) && PLANK.containsMatchIn(name) && !NOT_PLANK.containsMatchIn(name)
    }

    private fun kindIn(text: String): Pair<Kind, String>? {
        val said = NOT_A_ROOM.replace(PRODUCT.replace(low(text), " "), " ")
        val tight = TIGHT.find(said)?.groupValues?.get(1)
        // "hall bath" and "laundry room" are the tight room, not a hall as well
        val open = OPEN.find(TIGHT.replace(said, " "))?.groupValues?.get(1)
        return when {
            tight != null && open != null -> Kind.MIXED to "More than one room"
            tight != null -> Kind.TIGHT to tight.replaceFirstChar { it.uppercase() }
            open != null -> Kind.OPEN to open.replaceFirstChar { it.uppercase() }
            else -> null
        }
    }

    /** Rooms from the walk-through that get this line's kind of work, or all of them when none says. */
    private fun fromWalk(line: EstimateLineItemEntity, rooms: List<WalkSizes.Room>): Pair<Kind, String>? {
        val name = low(line.itemName)
        val inside = rooms.filter { !it.isWholeJob && !it.isOutside }
        val said = inside.filter { r ->
            when {
                isPaint(line) || PRIMER.containsMatchIn(name) -> r.paint != null
                NEW_BOARD.containsMatchIn(name) -> r.board != null || r.patches
                else -> r.floor
            }
        }.ifEmpty { inside }
        val kinds = said.map { kindIn(it.name) ?: return null }.ifEmpty { return null }
        return kinds.first().takeIf { first -> kinds.all { it.first == first.first } }
    }

    /** Null when nothing says. */
    private fun coats(line: EstimateLineItemEntity, lines: List<EstimateLineItemEntity>, rooms: List<WalkSizes.Room>): Int? {
        COATS.find(low(line.itemName))?.groupValues?.get(1)?.let { return COUNT[it] ?: it.toInt() }
        // New board takes primer and two of paint. A primer line of its own already pays for that first coat
        val newBoard = rooms.any { it.board != null } || lines.any {
            val n = low(it.itemName)
            isRoomWork(it) && NEW_BOARD.containsMatchIn(n) && !NOT_BOARD.containsMatchIn(n)
        }
        val primerLine = lines.any { it.id != line.id && PRIMER.containsMatchIn(low(it.itemName)) && !PAINT.containsMatchIn(low(it.itemName)) }
        return if (primerLine) 2 else if (newBoard) 3 else null
    }

    /** Where each line of room work is and how many coats it gets, by line id. The line's own words count first, then the walk-through, then the title and notes. */
    fun spots(lines: List<EstimateLineItemEntity>, title: String, scopeNotes: String, picks: Map<Long, Pick> = emptyMap()): Map<Long, Spot> {
        val work = lines.filter(::isRoomWork).ifEmpty { return emptyMap() }
        val rooms = WalkSizes.rooms(scopeNotes)
        // A title that says bathroom over notes that say bedroom settles nothing
        val words by lazy {
            val named = kindIn(title); val noted = kindIn(scopeNotes)
            if (named != null && noted != null && named.first != noted.first) null else named ?: noted
        }
        return work.associate { line ->
            val pick = picks[line.id]
            val heard = kindIn(line.itemName)?.takeIf { it.first != Kind.MIXED }
                ?: if (rooms.any { !it.isWholeJob }) fromWalk(line, rooms) else words?.takeIf { it.first != Kind.MIXED }
            val known = if (isPaint(line)) pick?.coats ?: coats(line, lines, rooms) else null
            val coats = if (isPaint(line)) known ?: 2 else null
            val sure = coats == null || known != null
            line.id to if (pick?.kind != null) Spot(pick.kind, heard?.takeIf { it.first == pick.kind }?.second, coats, picked = true, coatsSure = sure) else Spot(heard?.first, heard?.second, coats, coatsSure = sure)
        }
    }

    /** Two lines that take the same pace: not one in a bathroom and one in a bedroom, nor two coats against three. Unknown fits anything. */
    fun samePace(a: Spot?, b: Spot?): Boolean {
        fun kind(s: Spot?) = s?.kind?.takeIf { it != Kind.MIXED }
        val ka = kind(a); val kb = kind(b)
        return (ka == null || kb == null || ka == kb) && (a?.coats == null || b?.coats == null || a.coats == b.coats)
    }

    private val TEAR_OUT_OR_DUMP = Regex("""\b(demo|demolition|demolish\w*|tear(?:ing)?[- ]?(?:out|off|up)|rip(?:ping)?[- ]?(?:out|up)|remov(?:e|al|ing)|dispos\w*|dumpsters?|dump|haul\w*)\b""")
    private val WALL_TILE = Regex("""\b(wall|shower|backsplash|surround|tub)\b""")
    private val FLOOR_PART = Regex("""\b(underlayment|subfloor|backer ?board|cement board|quarter round|baseboards?|transitions?|thresholds?|grout|thinset|mortar|adhesive|glue|spacers?|trim|pad|padding)\b""")
    private val FLOOR = Regex("""\b(floor(?:s|ing)?|lvp|lvt|vinyl|laminate|hardwood|plank|carpet|tiles?)\b""")

    /** The new floor itself, not what goes under or around it. */
    private fun isNewFloor(line: EstimateLineItemEntity): Boolean {
        val name = low(line.itemName)
        return isRoomWork(line) && isMeasured(line) && low(line.category.trim()) !in setOf("drywall", "painting") &&
            FLOOR.containsMatchIn(name) && !FLOOR_PART.containsMatchIn(name) && !WALL_TILE.containsMatchIn(name)
    }

    /** The floor to ask about tear-out on; null when the quote already has demolition or a dump line. */
    fun tearOutFloor(lines: List<EstimateLineItemEntity>, picks: Map<Long, Pick>): EstimateLineItemEntity? {
        if (lines.any { !JobSupplies.isSupply(it.itemName) && !JobGaps.isOtherTearOut(it.itemName) && (low(it.category.trim()) == "demo" || TEAR_OUT_OR_DUMP.containsMatchIn(low(it.itemName))) }) return null
        val floors = lines.filter(::isNewFloor)
        return if (floors.any { picks[it.id]?.tearOutAnswered == true }) null else floors.maxByOrNull { it.qty }
    }

    /** Tear-out as a line, for all the new floor on the quote. The dump is its own line ([QuoteLaborCheck.dumpLine]). */
    fun tearOutLine(lines: List<EstimateLineItemEntity>, estimateId: Long, hours: Double, sortOrder: Int = 0) = EstimateLineItemEntity(
        estimateId = estimateId, category = "Demo", itemName = "Tear out old floor", qty = lines.filter(::isNewFloor).sumOf { it.qty }.takeIf { it > 0.0 } ?: 1.0,
        unit = "sq ft", wastePct = 0.0, unitMaterialCost = 0.0, laborHours = hours,
        confidence = com.example.data.ConfidenceLevel.HIGH.wireValue, sortOrder = sortOrder
    )

    fun trade(line: EstimateLineItemEntity): CheckKind =
        if (low(line.category.trim()) in setOf("flooring", "tile") || (FLOOR.containsMatchIn(low(line.itemName)) && !isPaint(line))) CheckKind.FLOOR else CheckKind.ROOMS

    private fun isMeasured(line: EstimateLineItemEntity) = line.unit.trim().lowercase(Locale.US) in setOf("sq ft", "sqft", "sf") && line.qty.isFinite() && line.qty > 0.0

    /** Hours to look at for a line, and in plain words how they came out. [adjusted] = the room or the coats changed them. */
    data class Baseline(val hours: Double, val why: String, val adjusted: Boolean)

    /** [bookHours] is the Price Book's for the whole line, null when it has none the contractor set. */
    fun baseline(line: EstimateLineItemEntity, bookHours: Double?, spot: Spot?, numbers: Numbers): Baseline? {
        val plank = bookHours == null && spot?.kind != null && isMeasured(line) && isPlank(line)
        val base = bookHours ?: if (plank) line.qty / numbers.plankPerHour else return null
        val tight = spot?.kind == Kind.TIGHT && numbers.tightPct > 0.0
        val coats = spot?.coats?.takeIf { it != numbers.bookCoats }
        var hours = base
        if (tight) hours *= 1.0 + numbers.tightPct / 100.0
        if (coats != null) hours *= coats.toDouble() / numbers.bookCoats
        val steps = listOfNotNull(
            if (plank) "${n(line.qty)} sq ft at ${n(numbers.plankPerHour)} an hour is ${n(base)} hrs" else "your Price Book has ${n(base)} hrs",
            if (tight) "${n(numbers.tightPct)}% more for a tight room" else null,
            coats?.let { "$it coats instead of ${numbers.bookCoats}" }
        )
        return Baseline(Math.round(hours * 100) / 100.0, steps.joinToString(", "), tight || coats != null || plank)
    }

    private fun n(v: Double) = EstimateCalculator.formatDecimal(v)
}
