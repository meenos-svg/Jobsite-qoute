package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * The openings on a door job: what kind of door, how many, how big, whether the opening gets widened and whether
 * it's in a bearing wall. [DoorTakeoff] works out every part from it, the same way [DeckTakeoff] does for decks.
 */
data class DoorPlan(
    val openings: List<Opening>,
    /** True when [DoorPlanReader] read it from the quote; false once saved by hand. */
    val fromQuote: Boolean = false
) {
    enum class Kind(val word: String, val label: String) {
        EXTERIOR("exterior", "Exterior door"),
        INTERIOR("interior", "Interior door"),
        BIFOLD("bifold", "Bifold closet"),
        SLIDER("slider", "Sliding / patio door"),
        WINDOW("window", "Window");

        val exterior: Boolean get() = this == EXTERIOR || this == SLIDER || this == WINDOW

        companion object { fun of(w: String?) = entries.firstOrNull { it.word == w } ?: INTERIOR }
    }

    data class Opening(
        val kind: Kind,
        val count: Int,
        /** Door (or bifold unit) width, inches: 36 for a 3-0 door. */
        val widthIn: Int,
        val heightIn: Int = 80,
        /** The rough opening is cut wider (new header, jacks, kings, patch). */
        val widen: Boolean = false,
        /** In a bearing wall: the new header must carry load. */
        val bearing: Boolean = false
    )

    val isUsable: Boolean get() = openings.isNotEmpty() && openings.all { it.count > 0 && it.widthIn in 12..144 }
    val total: Int get() = openings.sumOf { it.count }

    fun summary(): String = openings.joinToString("; ") { o ->
        "${o.count} x ${o.kind.label.lowercase()} ${o.widthIn}x${o.heightIn} in" +
            (if (o.widen) ", widened" else "") + (if (o.widen && o.bearing) " (bearing wall)" else "")
    } + "."

    fun encode(): String = openings.joinToString("\n") { "${it.kind.word}|${it.count}|${it.widthIn}|${it.heightIn}|${it.widen}|${it.bearing}" }

    companion object {
        fun parse(text: String): DoorPlan? = DoorPlan(text.lines().mapNotNull { l ->
            val p = l.split("|")
            val count = p.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
            val w = p.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            Opening(Kind.of(p[0]), count, w, p.getOrNull(3)?.toIntOrNull() ?: 80, p.getOrNull(4) == "true", p.getOrNull(5) == "true")
        }).takeIf { it.isUsable }
    }
}

/**
 * Rough openings for a hinged door, by Phillip's rule (22 Dec 2026): a 32 x 80 door usually gets 34 x 82 1/2, which
 * leaves room for foam. Width is the door, a 1/8 in reveal and a jamb on each side, and a little room for racking.
 */
object DoorRough {
    const val REVEAL = 0.125
    const val JAMB = 0.75
    /** What's left of his 34 in for a 32 in door, both sides together. */
    const val RACKING = 0.25
    /** Over the door's height. */
    const val OVER = 2.5

    /** A header sits on a jack each side. */
    const val HEADER_BEARING = 3.0
    /** Jacks stand on the bottom plate. */
    const val PLATE = 1.5

    fun height(doorIn: Int, over: Double = OVER): Double = doorIn + over
    fun width(doorIn: Int, jamb: Double = JAMB, racking: Double = RACKING): Double = doorIn + 2 * REVEAL + 2 * jamb + racking

    /** "3/4", "1 1/8", "0.75". */
    fun parse(t: String): Double? {
        val s = t.trim().trimEnd('"').removeSuffix("in").trim()
        Regex("""^(?:(\d+)[ -]+)?(\d{1,2})/(\d{1,2})$""").find(s)?.let { m ->
            val d = m.groupValues[3].toDouble()
            return if (d == 0.0) null else (m.groupValues[1].toDoubleOrNull() ?: 0.0) + m.groupValues[2].toDouble() / d
        }
        return s.toDoubleOrNull()?.takeIf { it >= 0 }
    }

    /** 34.25 as "34 1/4", to the nearest 1/16. */
    fun tape(v: Double): String {
        val all = Math.round(v * 16).toInt()
        var top = all % 16
        var bottom = 16
        while (top > 0 && top % 2 == 0) { top /= 2; bottom /= 2 }
        val whole = all / 16
        return if (top == 0) "$whole" else if (whole == 0) "$top/$bottom" else "$whole $top/$bottom"
    }
}

/** Reads the openings from the door lines the AI priced ("36-in x 80-in Prehung Exterior Fiberglass Entry Door" x 2). */
object DoorPlanReader {
    private val size = Regex("""\b(\d{2,3})\s*-?\s*(?:in\.?|")?\s*x\s*(\d{2,3})\s*-?\s*(?:in\.?|")""")

    fun isDoorUnit(line: EstimateLineItemEntity): Boolean {
        val n = line.itemName.lowercase(Locale.US)
        if (Regex("""\b(shims?|kits?|lockset|handleset|knob|hinge|casing|trim|nails?|paint|caulk|sealant|sweep|weatherstrip|threshold|pan|jamb extension|slab paint)\b""").containsMatchIn(n)) return false
        if (Regex("""\b(window)\b""").containsMatchIn(n) && Regex("""\b(foam|tape|film|well|screen|blind|shade|treatment)\b""").containsMatchIn(n)) return false
        return Regex("""\b(door|bifold|bi-fold|slider|patio|window)\b""").containsMatchIn(n) && (n.contains("prehung") || n.contains("unit") || size.containsMatchIn(n))
    }

    fun kindOf(name: String): DoorPlan.Kind {
        val n = name.lowercase(Locale.US)
        return when {
            Regex("""\bwindow\b""").containsMatchIn(n) && !Regex("""\bdoor\b""").containsMatchIn(n) -> DoorPlan.Kind.WINDOW
            n.contains("bifold") || n.contains("bi-fold") -> DoorPlan.Kind.BIFOLD
            n.contains("slider") || n.contains("sliding") || n.contains("patio") -> DoorPlan.Kind.SLIDER
            n.contains("exterior") || n.contains("entry") || n.contains("storm") -> DoorPlan.Kind.EXTERIOR
            else -> DoorPlan.Kind.INTERIOR
        }
    }

    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): DoorPlan? {
        val all = (scopeText + " " + lines.joinToString(" ") { it.itemName + " " + it.verificationNote }).lowercase(Locale.US)
        val widen = Regex("""\b(enlarg\w*|widen\w*|cut (?:open|back)|wider rough openings?|re-?fram\w* (?:the )?rough openings?)\b""").containsMatchIn(all)
        val openings = lines.filter { isDoorUnit(it) }.mapNotNull { l ->
            val m = size.find(l.itemName.lowercase(Locale.US)) ?: return@mapNotNull null
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            val kind = kindOf(l.itemName)
            // Doors are taller than wide; a window is width x height as written
            val (w, h) = if (kind == DoorPlan.Kind.WINDOW || a <= b) a to b else b to a
            DoorPlan.Opening(kind, l.qty.toInt().coerceAtLeast(1), w, h, widen && kind != DoorPlan.Kind.WINDOW, bearing = widen && kind == DoorPlan.Kind.EXTERIOR)
        }
        return DoorPlan(openings, fromQuote = true).takeIf { it.isUsable }
    }
}

/** Plain math for a door job. Rules of thumb are listed in [Rules] and shown in the check's reasons. */
object DoorTakeoff {
    object Rules {
        /** A header sits on a jack stud each side, so it is 3 in longer than the opening. */
        fun headerIn(roughIn: Int): Int = roughIn + 3

        /** Boards for one 2-ply header: both plies from one 8-ft board when they fit, else a board per ply. */
        fun headerBoards(roughIn: Int): Int = if (2 * headerIn(roughIn) <= 96) 1 else 2

        /** 2x4 studs per widened opening: a new king and jack each side, plus cripples (the old king moves out). */
        const val STUDS_PER_WIDEN = 6
        /** Casing sticks (7 ft) per side of an opening: two legs plus half a stick for the head. */
        const val CASING_PER_SIDE = 2.5
        const val OPENINGS_PER_CAULK = 2
        const val OPENINGS_PER_NAIL_BOX = 10
        /** Lowest believable price for a keyed exterior entry set with deadbolt. */
        const val MIN_ENTRY_SET = 60.0
        /** Bearing header depth (2x nominal) by rough opening width, inches, for a one-story load. Check your header table. */
        fun headerDepth(roughIn: Int): Int = when {
            roughIn <= 42 -> 8
            roughIn <= 66 -> 10
            else -> 12
        }
    }

    data class Takeoff(
        val widened: Int,
        val studs: Int,
        /** Bearing headers: depth (2x nominal) to number of 8-ft boards for the 2-ply headers. */
        val headers: Map<Int, Int>,
        val shimPacks: Int,
        val foamKits: Int,
        val sillPans: Int,
        val windows: Int,
        val casingSticks: Int,
        val entrySets: Int,
        val interiorSets: Int,
        val patches: Int,
        val exteriorPatches: Int,
        val caulkTubes: Int,
        val sealantTubes: Int,
        val finishNailBoxes: Int,
        val warnings: List<String>
    )

    fun compute(plan: DoorPlan): Takeoff {
        val warnings = mutableListOf<String>()
        var widened = 0
        val headers = mutableMapOf<Int, Int>()
        var casing = 0.0
        var exteriorPatches = 0
        plan.openings.forEach { o ->
            val hinged = o.kind == DoorPlan.Kind.INTERIOR || o.kind == DoorPlan.Kind.EXTERIOR
            val rough = if (hinged) ceil(DoorRough.width(o.widthIn)).toInt() else o.widthIn + 2
            if (o.widen) {
                widened += o.count
                if (o.bearing) {
                    val d = Rules.headerDepth(rough)
                    headers[d] = (headers[d] ?: 0) + o.count * Rules.headerBoards(rough)
                    if (Rules.headerIn(rough) > 96) warnings += "${o.kind.label} ${o.widthIn} in wide: its header is longer than 8 ft. Change that header line to a longer board."
                }
                if (o.kind.exterior) exteriorPatches += o.count
            }
            if (o.kind == DoorPlan.Kind.WINDOW) {
                // casing all four sides inside (or stool, apron and three sides), 10% waste, 7-ft sticks
                casing += o.count * ceil((2.0 * (o.widthIn + o.heightIn) + 16) * 1.1 / 84.0 - 1e-9)
            } else {
                val sides = when (o.kind) {
                    DoorPlan.Kind.INTERIOR -> 2
                    else -> 1 // bifold: room side; exterior and slider: inside face (outside has brickmold)
                }
                casing += o.count * sides * Rules.CASING_PER_SIDE * (if (o.widthIn > 40) 1.2 else 1.0)
            }
        }
        val ext = plan.openings.filter { it.kind.exterior }.sumOf { it.count }
        val extDoors = plan.openings.filter { it.kind == DoorPlan.Kind.EXTERIOR || it.kind == DoorPlan.Kind.SLIDER }.sumOf { it.count }
        val windows = plan.openings.filter { it.kind == DoorPlan.Kind.WINDOW }.sumOf { it.count }
        val entry = plan.openings.filter { it.kind == DoorPlan.Kind.EXTERIOR }.sumOf { it.count }
        val interior = plan.openings.filter { it.kind == DoorPlan.Kind.INTERIOR }.sumOf { it.count }
        val total = plan.total
        return Takeoff(
            widened = widened,
            studs = widened * Rules.STUDS_PER_WIDEN,
            headers = headers,
            shimPacks = total,
            foamKits = ext,
            sillPans = extDoors,
            windows = windows,
            casingSticks = ceil(casing - 1e-9).toInt(),
            entrySets = entry,
            interiorSets = interior,
            patches = widened,
            exteriorPatches = exteriorPatches,
            caulkTubes = ceil(total.toDouble() / Rules.OPENINGS_PER_CAULK - 1e-9).toInt(),
            sealantTubes = extDoors + ceil(windows / 2.0 - 1e-9).toInt(),
            finishNailBoxes = ceil(total.toDouble() / Rules.OPENINGS_PER_NAIL_BOX - 1e-9).toInt(),
            warnings = warnings
        )
    }
}

/**
 * Checks a door job against its [DoorPlan]: adds what's missing, raises what's short, and warns about sizes and
 * prices that look wrong. Nothing is deleted. Gives the same [DeckCheckResult] the deck check does.
 */
object DoorChecker {
    fun isDoorJob(text: String): Boolean = Regex("""\b(doors?|bifolds?|prehung|windows?)\b""").containsMatchIn(text.lowercase(Locale.US))

    fun check(
        lines: List<EstimateLineItemEntity>,
        clientName: String = "",
        scopeNarrative: String = "",
        priceBook: List<PriceBookItemEntity> = emptyList(),
        plan: DoorPlan? = null
    ): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        if (plan == null) {
            warnings += "No opening list: the quote doesn't name door sizes. Tap the opening list to type it in, so the check can work out every part."
            return DeckCheckResult(warnings = warnings, doorPlan = null, kind = CheckKind.DOOR)
        }
        val t = DoorTakeoff.compute(plan)
        warnings += t.warnings
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun lcAll(l: EstimateLineItemEntity) = (l.itemName + " " + l.verificationNote).lowercase(Locale.US)
        fun has(vararg w: String) = { l: EstimateLineItemEntity -> w.any { lc(l).contains(it) } }
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Int, name: String, category: String, unit: String, cost: Double, labor: Double, why: String,
                   confidence: ConfidenceLevel = ConfidenceLevel.MEDIUM, perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need.toDouble()) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need.toDouble(), name, category, unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = confidence)
        }
        val n = plan.total

        // Framing for widened openings: studs and bearing headers
        if (t.widened > 0) {
            ensure({ l -> Regex("""\b2\s*(?:-?\s*in\.?)?\s*x\s*4\b""").containsMatchIn(lc(l)) && !lcAll(l).contains("header") },
                t.studs, "2-in x 4-in x 8-ft #2 SPF Framing Stud", "Framing", "board", 4.5, 0.25,
                "${t.widened} widened openings x ${DoorTakeoff.Rules.STUDS_PER_WIDEN} studs (new king and jack each side, cripples).")
            t.headers.forEach { (d, count) ->
                ensure({ l -> lc(l).contains("header") && DeckChecker.lumberDepth(l.itemName) == d || (DeckChecker.lumberDepth(l.itemName) == d && lcAll(l).contains("header")) },
                    count, "2-in x $d-in x 8-ft #2 Header Lumber (2-ply header + 1/2-in plywood spacer)", "Framing", "board", 1.6 * 8, 1.0,
                    "Widened openings in a bearing wall need a 2-ply 2x$d header (rough rule; check your header table). " +
                        "$count boards of 8 ft: one makes both plies for a header up to 4 ft long, wider openings take one per ply.")
            }
            ensure(has("drywall", "patch"), t.patches, "Drywall patch, tape, and joint compound around re-framed rough openings", "Drywall", "each", 16.0, 2.0,
                "${t.patches} widened openings to patch.")
            val paintsPatch = lines.any { lcAll(it).let { s -> (s.contains("paint") || s.contains("primer")) && (s.contains("wall") || s.contains("patch") || s.contains("drywall")) } }
            if (!paintsPatch) ensure({ false }, t.patches, "Prime and paint drywall patch around re-framed opening (to nearest corner)", "Painting", "each", 12.0, 1.5,
                "Patched drywall at ${t.patches} openings needs primer and paint; the paint lines cover only casing and doors.")
            if (t.exteriorPatches > 0) ensure(has("siding", "sheathing", "exterior patch", "brickmold", "exterior trim"), t.exteriorPatches,
                "Exterior sheathing, siding and trim patch at widened exterior opening (allowance)", "Exterior", "each", 85.0, 3.0,
                "${t.exteriorPatches} exterior openings get wider, so the outside wall is cut and needs patching and trim.")
            warnings += "Widened openings: check the floor where the old jamb sat (patch or transition), or list it as excluded."
        }

        // Every opening: shims, casing, caulk, finish nails
        ensure(has("shim"), t.shimPacks, "Composite Door Shim Pack (12-pack)", "Hardware", "each", 5.5, 0.1, "One shim pack per opening ($n).")
        ensure({ l -> lc(l).contains("casing") }, t.casingSticks, "Primed MDF Casing 2-1/4-in x 7-ft", "Trim", "board", 8.0, 0.2,
            "Casing: 2 legs and half a head per side; interior doors both sides, bifolds and exterior doors one side = ${t.casingSticks} sticks.")
        ensure(has("caulk"), t.caulkTubes, "DAP DYNAFLEX 230 10.1-oz White Paintable Caulk", "Painting", "tube", 6.5, 0.1, "One tube per ${DoorTakeoff.Rules.OPENINGS_PER_CAULK} openings.")
        ensure(has("finish nail", "brad"), t.finishNailBoxes, "15 Gauge Galvanized Angled Finish Nails (1,000-pack)", "Fasteners", "box", 19.0, 0.0, "Finish nails for casing.")

        // Exterior doors: foam and flashing, sill pans, sealant, entry hardware
        if (t.foamKits > 0) {
            ensure(has("foam", "flashing tape"), t.foamKits, "Low-expansion window and door foam and flashing tape kit", "Doors & Windows", "each", 70.0, 0.5,
                "Foam and flashing tape for each exterior door and window (${t.foamKits}).")
            if (t.sillPans > 0) ensure(has("sill pan", "sill flashing", "door pan"), t.sillPans, "Exterior door sill pan (adjustable, 36-in)", "Doors & Windows", "each", 32.0, 0.5,
                "A sill pan under every exterior door (${t.sillPans}) so water at the threshold drains out.", confidence = ConfidenceLevel.HIGH)
            ensure(has("sealant", "silicone", "elastomeric"), t.sealantTubes, "Exterior elastomeric sealant 10.1-oz", "Doors & Windows", "tube", 9.0, 0.1,
                "Exterior sealant: one tube per exterior door, one per 2 windows.")
            if (t.windows > 0) ensure(has("window screw", "installation screw", "mounting screw", "pan head"), (t.windows + 7) / 8,
                "#8 x 2-1/2-in Window Installation Screws (100-pack)", "Fasteners", "box", 12.0, 0.0, "Fastening ${t.windows} windows through the fin or frame.")
        }
        val hardware = lines.filter { lc(it).let { s -> s.contains("lockset") || s.contains("handleset") || s.contains("knob") || s.contains("deadbolt") || s.contains("lever") } }
        val needSets = t.entrySets + t.interiorSets
        DeckChecker.ensure(additions, updates, hardware, hardware.sumOf { it.qty }, needSets.toDouble(),
            "Door hardware: entry handleset with deadbolt / interior passage or privacy lever", "Hardware", "each", 45.0, 0.5,
            "${t.entrySets} keyed entry sets (exterior) + ${t.interiorSets} passage or privacy sets (interior doors); bifolds come with pulls.")
        if (t.entrySets > 0 && hardware.isNotEmpty()) {
            val avg = hardware.sumOf { it.unitMaterialCost * it.qty } / hardware.sumOf { it.qty }.coerceAtLeast(1.0)
            if (avg < DoorTakeoff.Rules.MIN_ENTRY_SET * 0.8 && hardware.size == 1) {
                warnings += "Hardware averages ${EstimateCalculator.formatCurrency(avg)} a set; a keyed exterior entry set with deadbolt usually runs \$80 to \$150. Price the ${t.entrySets} entry sets on their own line."
            }
        }

        // Size sanity
        lines.filter { DoorPlanReader.isDoorUnit(it) && DoorPlanReader.kindOf(it.itemName) == DoorPlan.Kind.BIFOLD && lc(it).contains("double") }.forEach { l ->
            val w = plan.openings.firstOrNull { it.kind == DoorPlan.Kind.BIFOLD }?.widthIn ?: return@forEach
            if (w < 48) warnings += "${l.itemName.take(48)}: a double bifold is usually 48 to 72 in wide; at $w in it's a single bifold. Check the closet openings."
        }
        if (lines.none { lc(it).contains("dumpster") || lc(it).contains("disposal fee") || lc(it).contains("dump fee") || lc(it).contains("haul") }) {
            warnings += "No disposal line for the old doors and trim."
        }
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, doorPlan = plan, kind = CheckKind.DOOR)
    }

}
