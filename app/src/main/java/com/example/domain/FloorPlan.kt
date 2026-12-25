package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/** The rooms on a flooring job and the floor type. [FloorTakeoff] works out flooring, underlayment, trim and setting materials. */
data class FloorPlan(
    val rooms: List<RoomPlan.Room>,
    val type: Type = Type.LVP,
    /** New baseboard or quarter round around the rooms. */
    val trim: Boolean = true,
    val fromQuote: Boolean = false
) {
    enum class Type(val word: String, val label: String, val waste: Double) {
        LVP("lvp", "Vinyl plank / laminate", 1.10),
        HARDWOOD("hardwood", "Hardwood", 1.10),
        TILE("tile", "Tile", 1.12),
        CARPET("carpet", "Carpet", 1.10);

        companion object { fun of(w: String?) = entries.firstOrNull { it.word == w } ?: LVP }
    }

    val isUsable: Boolean get() = rooms.isNotEmpty() && rooms.all { it.lengthFt > 0 && it.widthFt > 0 }
    val sqFt: Double get() = rooms.sumOf { it.lengthFt * it.widthFt }

    fun summary(): String = "${type.label}. " + rooms.joinToString("; ") { "${it.name} ${DeckPlan.n(it.lengthFt)}x${DeckPlan.n(it.widthFt)} ft" } +
        " = ${DeckPlan.n(sqFt)} sq ft" + (if (trim) ", new base trim." else ".")

    fun encode(): String = buildString {
        appendLine("floor|${type.word}|$trim")
        rooms.forEach { appendLine("room|${it.name.replace("|", " ")}|${it.lengthFt}|${it.widthFt}|${it.doors}") }
    }

    companion object {
        fun parse(text: String): FloorPlan? {
            var plan = FloorPlan(emptyList())
            val rooms = mutableListOf<RoomPlan.Room>()
            text.lines().map { it.split("|") }.forEach { p ->
                when (p[0]) {
                    "floor" -> plan = plan.copy(type = Type.of(p.getOrNull(1)), trim = p.getOrNull(2) != "false")
                    "room" -> {
                        val l = p.getOrNull(2)?.toDoubleOrNull()
                        val w = p.getOrNull(3)?.toDoubleOrNull()
                        if (l != null && w != null) rooms += RoomPlan.Room(p[1], l, w, doors = p.getOrNull(4)?.toIntOrNull() ?: 1, windows = 0)
                    }
                }
            }
            return plan.copy(rooms = rooms).takeIf { it.isUsable }
        }
    }
}

object FloorPlanReader {
    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): FloorPlan? {
        val all = (scopeText + "\n" + lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }).lowercase(Locale.US)
        val walk = WalkSizes.rooms(scopeText)
        val text = if (walk.isEmpty()) all else WalkSizes.newWork(all)
        if (!FloorChecker.isFloorJob(text)) return null
        val type = when {
            Regex("""\b(tile|porcelain|ceramic)\b""").containsMatchIn(text) -> FloorPlan.Type.TILE
            Regex("""\b(carpet)\b""").containsMatchIn(text) -> FloorPlan.Type.CARPET
            Regex("""\b(hardwood|oak flooring|engineered wood)\b""").containsMatchIn(text) -> FloorPlan.Type.HARDWOOD
            else -> FloorPlan.Type.LVP
        }
        // Once he says which rooms get a floor, only those do
        val said = walk.any { it.floor && !it.isWholeJob } && walk.none { it.floor && it.isWholeJob }
        val fromWalk = RoomPlanReader.walkRooms(walk, WalkNotes.forClient(scopeText).lowercase(Locale.US)) { r, _, plan -> plan.copy(windows = 0).takeIf { r.hasSize && (r.floor || !said) } }
        var rooms = fromWalk + RoomPlanReader.rooms(text).filter { o -> walk.none { it.lengthFt == o.lengthFt && it.widthFt == o.widthFt } }.map { it.copy(windows = 0) }
        if (rooms.isEmpty()) {
            val area = Regex("""\b(\d{2,5})\s*(?:sq\.?\s*ft|square feet|sf)\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
            val side = kotlin.math.sqrt(area)
            rooms = listOf(RoomPlan.Room("Floor (stated area)", side, side, doors = 1, windows = 0))
        }
        return FloorPlan(rooms, type, trim = Regex("""\b(baseboard|quarter round|shoe mold|base trim)\b""").containsMatchIn(text), fromQuote = true)
            .takeIf { it.isUsable }
    }
}

object FloorTakeoff {
    object Rules {
        const val LVP_SQFT_PER_BOX = 20.0
        const val HARDWOOD_SQFT_PER_BOX = 20.0
        const val UNDERLAYMENT_SQFT_PER_ROLL = 100.0
        const val THINSET_SQFT_PER_BAG = 50.0      // 50-lb bag, 1/2 in notch
        const val GROUT_SQFT_PER_BAG = 100.0       // 25-lb bag, 12x24 tile, 1/8 in joint
        const val BACKER_SQFT_PER_SHEET = 15.0     // 3x5 cement board
        const val BASE_STICK_FT = 16.0
        const val DOOR_FT = 3.0
    }

    data class Takeoff(
        val sqFt: Double,
        val withWaste: Double,
        val boxes: Int,
        val underlaymentRolls: Int,
        val thinsetBags: Int,
        val groutBags: Int,
        val backerSheets: Int,
        val carpetSqYd: Int,
        val baseLf: Double,
        val baseSticks: Int,
        val transitions: Int
    )

    fun compute(plan: FloorPlan): Takeoff {
        val sq = plan.sqFt
        val w = sq * plan.type.waste
        fun up(x: Double) = ceil(x - 1e-9).toInt()
        val base = plan.rooms.sumOf { it.perimeterFt - it.doors * Rules.DOOR_FT }.coerceAtLeast(0.0) * 1.10
        return Takeoff(
            sqFt = sq, withWaste = w,
            boxes = when (plan.type) {
                FloorPlan.Type.LVP -> up(w / Rules.LVP_SQFT_PER_BOX)
                FloorPlan.Type.HARDWOOD -> up(w / Rules.HARDWOOD_SQFT_PER_BOX)
                else -> 0
            },
            underlaymentRolls = if (plan.type == FloorPlan.Type.LVP || plan.type == FloorPlan.Type.HARDWOOD) up(sq / Rules.UNDERLAYMENT_SQFT_PER_ROLL) else 0,
            thinsetBags = if (plan.type == FloorPlan.Type.TILE) up(sq / Rules.THINSET_SQFT_PER_BAG) else 0,
            groutBags = if (plan.type == FloorPlan.Type.TILE) up(sq / Rules.GROUT_SQFT_PER_BAG) else 0,
            backerSheets = if (plan.type == FloorPlan.Type.TILE) up(sq * 1.10 / Rules.BACKER_SQFT_PER_SHEET) else 0,
            carpetSqYd = if (plan.type == FloorPlan.Type.CARPET) up(w / 9.0) else 0,
            baseLf = if (plan.trim) base else 0.0,
            baseSticks = if (plan.trim) up(base / Rules.BASE_STICK_FT) else 0,
            transitions = plan.rooms.sumOf { it.doors }
        )
    }
}

/** Checks a flooring job against its [FloorPlan]. Same result as the deck check; nothing is deleted. */
object FloorChecker {
    fun isFloorJob(text: String): Boolean = Regex("""\b(flooring|lvp|vinyl plank|laminate|hardwood|floor tile|tile floor|carpet|subfloor|floors?)\b""").containsMatchIn(text.lowercase(Locale.US)) &&
        Regex("""\b(flooring|lvp|plank|laminate|hardwood|tile|carpet)\b""").containsMatchIn(text.lowercase(Locale.US))

    fun check(lines: List<EstimateLineItemEntity>, clientName: String = "", priceBook: List<PriceBookItemEntity> = emptyList(), plan: FloorPlan? = null): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No room list: the quote gives no room sizes or floor area. Tap the room list to type them in, so the check can work out every part."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.FLOOR)
        }
        val t = FloorTakeoff.compute(plan)
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun u(l: EstimateLineItemEntity) = (l.unit + " ").lowercase(Locale.US)
        fun n(v: Double) = DeckPlan.n(v)
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Number, name: String, unit: String, cost: Double, labor: Double, why: String,
                   perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need.toDouble()) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need.toDouble(), name, "Flooring", unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = ConfidenceLevel.MEDIUM)
        }
        /** Square feet a flooring line's unit covers: sq ft lines 1, a box by "(xx sq ft)" in its name or 20. */
        fun coverage(l: EstimateLineItemEntity): Double = when {
            Regex("""\b(sq\.?\s*ft|sf)\b""").containsMatchIn(u(l)) -> 1.0
            Regex("""\b(sq\.?\s*yd|sy)\b""").containsMatchIn(u(l)) -> 9.0
            else -> Regex("""(\d{1,3}(?:\.\d+)?)\s*(?:sq\.?\s*ft|sf)""").find(lc(l))?.groupValues?.get(1)?.toDoubleOrNull() ?: FloorTakeoff.Rules.LVP_SQFT_PER_BOX
        }
        val isFloor = { l: EstimateLineItemEntity ->
            Regex("""\b(plank|laminate|hardwood|flooring|tile|carpet|lvp)\b""").containsMatchIn(lc(l)) &&
                !Regex("""\b(underlayment|pad|thinset|mortar|grout|backer|transition|reducer|threshold|base|quarter|shoe|trim|removal|tear|labor|install|adhesive|spacer)\b""").containsMatchIn(lc(l))
        }
        val what = "${n(t.sqFt)} sq ft + ${((plan.type.waste - 1) * 100).toInt()}% waste = ${n(t.withWaste)} sq ft"
        // Placeholder price: $50 for a 20 sq ft box, the same $2.50 a sq ft for tile and carpet, which are sold by the sq ft
        ensure(isFloor, t.withWaste, when (plan.type) {
            FloorPlan.Type.LVP -> "Luxury Vinyl Plank Flooring (20 sq ft box)"
            FloorPlan.Type.HARDWOOD -> "Hardwood Flooring (20 sq ft box)"
            FloorPlan.Type.TILE -> "Porcelain Floor Tile (sq ft)"
            FloorPlan.Type.CARPET -> "Carpet (sq ft)"
        }, if (plan.type == FloorPlan.Type.LVP || plan.type == FloorPlan.Type.HARDWOOD) "box" else "sq ft", if (t.boxes > 0) 50.0 else 2.5, 0.0,
            "$what.", perUnit = ::coverage, addQty = if (t.boxes > 0) t.boxes.toDouble() else ceil(t.withWaste))
        if (t.underlaymentRolls > 0) ensure({ l -> lc(l).contains("underlayment") }, t.underlaymentRolls, "Flooring Underlayment (100 sq ft roll)", "roll", 35.0, 0.3,
            "Underlayment under ${n(t.sqFt)} sq ft (skip it if the planks have a pad attached).")
        if (plan.type == FloorPlan.Type.TILE) {
            ensure({ l -> lc(l).contains("thinset") || lc(l).contains("mortar") }, t.thinsetBags, "Modified Thinset Mortar (50-lb bag)", "bag", 25.0, 0.0, "One bag per ~50 sq ft.")
            ensure({ l -> lc(l).contains("grout") }, t.groutBags, "Sanded Grout (25-lb bag)", "bag", 20.0, 0.0, "One bag per ~100 sq ft.")
            ensure({ l -> lc(l).contains("backer") || lc(l).contains("cement board") || lc(l).contains("ditra") }, t.backerSheets,
                "1/2-in Cement Backer Board 3x5", "sheet", 14.0, 0.25, "Backer over ${n(t.sqFt)} sq ft + 10%.")
        }
        if (plan.type == FloorPlan.Type.CARPET) ensure({ l -> lc(l).contains("pad") }, t.sqFt, "Carpet Pad (sq ft)", "sq ft", 0.6, 0.0, "Pad under ${n(t.sqFt)} sq ft.",
            perUnit = ::coverage)
        if (plan.trim && t.baseLf > 0) ensure({ l -> Regex("""\b(baseboard|base trim|quarter round|shoe mold)\b""").containsMatchIn(lc(l)) }, t.baseSticks,
            "Primed Baseboard / Quarter Round 16-ft", "each", 16.0, 0.4, "${n(t.baseLf)} ft around the rooms, doors taken out: ${t.baseSticks} 16-ft sticks.",
            perUnit = { l -> (DeckChecker.stockLengthFt(l.itemName) ?: FloorTakeoff.Rules.BASE_STICK_FT) / FloorTakeoff.Rules.BASE_STICK_FT })
        if (t.transitions > 0) ensure({ l -> Regex("""\b(transition|reducer|threshold|t-?mold)\b""").containsMatchIn(lc(l)) }, t.transitions,
            "Floor Transition / Reducer Strip", "each", 25.0, 0.3, "One at each doorway (${t.transitions}).")
        if (lines.none { Regex("""\b(tear|remov|demo)\w*""").containsMatchIn(lc(it)) }) warnings += "No removal line for the old floor."
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, floorPlan = plan, kind = CheckKind.FLOOR)
    }
}
