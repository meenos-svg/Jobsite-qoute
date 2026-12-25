package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * The rooms on a drywall or paint job: size, wall height, whether the ceiling is included, and the doors and
 * windows that come out of the wall area. [RoomTakeoff] works out drywall and paint from it.
 */
data class RoomPlan(
    val rooms: List<Room>,
    /** New drywall on walls / ceilings (false = paint only). */
    val drywallWalls: Boolean = true,
    val drywallCeilings: Boolean = true,
    val paintWalls: Boolean = true,
    val paintCeilings: Boolean = true,
    val paintTrim: Boolean = false,
    val coats: Int = 2,
    val fromQuote: Boolean = false
) {
    data class Room(
        val name: String,
        val lengthFt: Double,
        val widthFt: Double,
        val heightFt: Double = 8.0,
        val ceiling: Boolean = true,
        val doors: Int = 1,
        val windows: Int = 1,
        /** This room's own work, when rooms differ (from the walk-through). Null = what the whole plan says. */
        val drywallWalls: Boolean? = null,
        val drywallCeiling: Boolean? = null,
        val paintWalls: Boolean? = null,
        val paintCeiling: Boolean? = null,
        val paintTrim: Boolean? = null,
        /** Board that isn't whole walls: patches, or both sides of a new wall. A room with only this needs no size. */
        val patchSqFt: Double = 0.0
    ) {
        internal val hasSize: Boolean get() = lengthFt > 0 && widthFt > 0 && heightFt > 0

        val perimeterFt: Double get() = 2 * (lengthFt + widthFt)
        val wallSqFt: Double get() = (perimeterFt * heightFt - doors * RoomTakeoff.Rules.DOOR_SQFT - windows * RoomTakeoff.Rules.WINDOW_SQFT).coerceAtLeast(0.0)
        val ceilingSqFt: Double get() = if (ceiling) lengthFt * widthFt else 0.0
    }

    val isUsable: Boolean get() = rooms.isNotEmpty() && rooms.all { it.hasSize || it.patchSqFt > 0 }
    val hasDrywall: Boolean get() = drywallWalls || drywallCeilings || rooms.any { it.patchSqFt > 0 }

    fun drywallWalls(r: Room) = r.drywallWalls ?: drywallWalls
    fun drywallCeiling(r: Room) = r.drywallCeiling ?: drywallCeilings
    fun paintWalls(r: Room) = r.paintWalls ?: paintWalls
    fun paintCeiling(r: Room) = r.paintCeiling ?: paintCeilings
    fun paintTrim(r: Room) = r.paintTrim ?: paintTrim
    val hasPaint: Boolean get() = paintWalls || paintCeilings || paintTrim

    fun summary(): String {
        fun n(v: Double) = DeckPlan.n(v)
        val what = buildList {
            if (drywallWalls || drywallCeilings) add("drywall " + listOfNotNull("walls".takeIf { drywallWalls }, "ceilings".takeIf { drywallCeilings }).joinToString(" and "))
            if (hasPaint) add("paint " + listOfNotNull("walls".takeIf { paintWalls }, "ceilings".takeIf { paintCeilings }, "trim".takeIf { paintTrim }).joinToString(", ") + " ($coats coats)")
        }.joinToString("; ")
        return rooms.joinToString("; ") {
            it.name + (if (it.hasSize) " ${n(it.lengthFt)}x${n(it.widthFt)} ft, ${n(it.heightFt)} ft walls" + (if (it.ceiling) "" else ", no ceiling") else "") +
                (if (it.patchSqFt > 0) ", ${n(it.patchSqFt)} sq ft of patches and new-wall board" else "")
        } +
            ". " + what.replaceFirstChar { it.uppercase() } + "."
    }

    fun encode(): String = buildString {
        appendLine("do|$drywallWalls|$drywallCeilings|$paintWalls|$paintCeilings|$paintTrim|$coats")
        rooms.forEach { appendLine("room|${it.name.replace("|", " ")}|${it.lengthFt}|${it.widthFt}|${it.heightFt}|${it.ceiling}|${it.doors}|${it.windows}" +
            listOf(it.drywallWalls, it.drywallCeiling, it.paintWalls, it.paintCeiling, it.paintTrim).joinToString("") { b -> "|" + (b ?: "") } + "|${it.patchSqFt}") }
    }

    companion object {
        fun parse(text: String): RoomPlan? {
            var plan = RoomPlan(emptyList())
            val rooms = mutableListOf<Room>()
            text.lines().map { it.split("|") }.forEach { p ->
                when (p[0]) {
                    "do" -> plan = plan.copy(
                        drywallWalls = p.getOrNull(1) == "true", drywallCeilings = p.getOrNull(2) == "true", paintWalls = p.getOrNull(3) == "true",
                        paintCeilings = p.getOrNull(4) == "true", paintTrim = p.getOrNull(5) == "true", coats = p.getOrNull(6)?.toIntOrNull() ?: 2
                    )
                    "room" -> {
                        val l = p.getOrNull(2)?.toDoubleOrNull()
                        val w = p.getOrNull(3)?.toDoubleOrNull()
                        if (l != null && w != null) rooms += Room(p[1], l, w, p.getOrNull(4)?.toDoubleOrNull() ?: 8.0, p.getOrNull(5) != "false",
                            p.getOrNull(6)?.toIntOrNull() ?: 1, p.getOrNull(7)?.toIntOrNull() ?: 1,
                            p.getOrNull(8)?.toBooleanStrictOrNull(), p.getOrNull(9)?.toBooleanStrictOrNull(), p.getOrNull(10)?.toBooleanStrictOrNull(),
                            p.getOrNull(11)?.toBooleanStrictOrNull(), p.getOrNull(12)?.toBooleanStrictOrNull(), p.getOrNull(13)?.toDoubleOrNull() ?: 0.0)
                    }
                }
            }
            return plan.copy(rooms = rooms).takeIf { it.isUsable }
        }
    }
}

/** Reads rooms from the quote's words ("12x14 bedroom", "8-ft ceilings", "two coats"). */
object RoomPlanReader {
    private val roomWords = """bed(?:room)?|bath(?:room)?|kitchen|living(?:\s+room)?|family(?:\s+room)?|dining(?:\s+room)?|office|den|hall(?:way)?|closet|laundry|basement|garage|room|foyer|entry|bonus\s+room|master"""

    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): RoomPlan? {
        val all = (scopeText + "\n" + lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }).lowercase(Locale.US)
        val walk = WalkSizes.rooms(scopeText)
        val text = if (walk.isEmpty()) all else WalkSizes.newWork(all)
        val board = walk.any { it.board != null || it.patches }
        val painted = walk.any { it.paint != null }
        val dw = board || Regex("""\b(drywall|sheetrock|gypsum|wallboard)\b""").containsMatchIn(text)
        val paint = painted || Regex("""\b(paint|primer|repaint)\b""").containsMatchIn(text)
        if (!dw && !paint) return null
        val fromWalk = walkRooms(walk, WalkNotes.forClient(scopeText).lowercase(Locale.US)) { r, job, plan ->
            // Once he says which rooms get the work, only those do. Until then the quote's words go for all of them.
            fun has(any: Boolean, own: WalkSizes.Faces?, whole: WalkSizes.Faces?, face: (WalkSizes.Faces) -> Boolean) = if (any) (own ?: whole)?.let(face) ?: false else null
            val trims = walk.any { it.trim }
            plan.copy(
                drywallWalls = has(board, r.board, job?.board) { it.walls }, drywallCeiling = has(board, r.board, job?.board) { it.ceiling },
                paintWalls = has(painted, r.paint, job?.paint) { it.walls }, paintCeiling = has(painted, r.paint, job?.paint) { it.ceiling },
                paintTrim = if (trims) r.trim || job?.trim == true else null, patchSqFt = r.patchSqFt
            ).takeIf { (it.hasSize && listOf(it.drywallWalls, it.drywallCeiling, it.paintWalls, it.paintCeiling).any { on -> on != false }) || it.patchSqFt > 0 }
        }
        val rooms = fromWalk + rooms(text).filter { o -> walk.none { it.lengthFt == o.lengthFt && it.widthFt == o.widthFt } }
        if (rooms.isEmpty()) return null
        val noCeiling = Regex("""\b(walls only|ceilings? (?:not included|excluded)|exclud\w* ceilings?)\b""").containsMatchIn(text)
        val coats = Regex("""\b(one|two|three|1|2|3)\s+(?:finish\s+)?coats?\b""").find(text)?.groupValues?.get(1)
            ?.let { mapOf("one" to 1, "two" to 2, "three" to 3)[it] ?: it.toIntOrNull() } ?: 2
        return RoomPlan(
            rooms.map { if (noCeiling) it.copy(ceiling = false) else it },
            drywallWalls = dw, drywallCeilings = dw && !noCeiling,
            paintWalls = paint, paintCeilings = paint && !noCeiling,
            paintTrim = paint && Regex("""\b(trim|baseboards?|casings?)\b""").containsMatchIn(text),
            coats = coats, fromQuote = true
        ).takeIf { it.isUsable }
    }

    /**
     * The walk-through's rooms as [make] wants them. It gets the room, what was typed for the whole job, and the
     * room's sizes. A ceiling height in the quote's other [notes] (lower case) goes for rooms with none of their own.
     */
    internal fun walkRooms(walk: List<WalkSizes.Room>, notes: String, make: (WalkSizes.Room, WalkSizes.Room?, RoomPlan.Room) -> RoomPlan.Room?): List<RoomPlan.Room> {
        val job = walk.firstOrNull { it.isWholeJob }
        val height = job?.heightFt ?: height(notes) ?: 8.0
        return walk.filter { !it.isWholeJob && !it.isOutside }.mapNotNull { make(it, job, it.plan(height)) }
    }

    private fun height(text: String): Double? =
        Regex("""\b(\d{1,2}(?:\.\d+)?)\s*-?\s*(?:ft|foot|')\s*(?:high\s+)?(?:ceilings?|walls?)\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 7.0..20.0 }

    /** Rooms named with a size in [text] (lower case): "12x14 bedroom", "10 x 12 ft kitchen". */
    fun rooms(text: String): List<RoomPlan.Room> {
        val height = height(text) ?: 8.0
        val seen = mutableSetOf<String>()
        return Regex("""\b(\d{1,2}(?:\.\d+)?)\s*(?:-?\s*(?:ft|'))?\s*x\s*(\d{1,2}(?:\.\d+)?)\s*(?:-?\s*(?:ft|'))?\s*(?:\(\s*\d+\s*sq\s*ft\s*\)\s*)?($roomWords)\b""")
            // a size at the end of one line doesn't go with a room at the start of the next
            .findAll(text.replace("\n", " ; ")).mapNotNull { m ->
                val key = m.value
                if (!seen.add(key)) return@mapNotNull null
                val l = m.groupValues[1].toDouble()
                val w = m.groupValues[2].toDouble()
                if (l < 3 || w < 3) return@mapNotNull null
                val name = m.groupValues[3].replaceFirstChar { it.uppercase() }
                RoomPlan.Room(name, l, w, height, doors = 1, windows = if (name.startsWith("Closet") || name.startsWith("Hall")) 0 else 1)
            }.toList()
    }
}

object RoomTakeoff {
    object Rules {
        const val DOOR_SQFT = 21.0
        const val WINDOW_SQFT = 15.0
        const val DRYWALL_WASTE = 1.10
        /** Screws per sq ft of board (walls ~1, ceilings a little more); a 5-lb box holds ~1,000 coarse 1-5/8 in. */
        const val SCREWS_PER_SQFT = 1.1
        const val SCREWS_PER_BOX = 1000.0
        /** A 4.5-gal bucket of all-purpose joint compound covers ~450 sq ft of board for three coats. */
        const val SQFT_PER_MUD_BUCKET = 450.0
        /** A 500-ft roll of paper tape covers ~1,200 sq ft of board. */
        const val SQFT_PER_TAPE_ROLL = 1200.0
        /** Paint covers ~350 sq ft a gallon a coat; primer ~300. */
        const val PAINT_SQFT_PER_GAL = 350.0
        const val PRIMER_SQFT_PER_GAL = 300.0
        /** Trim paint: ~400 linear ft a gallon a coat (base, casing). */
        const val TRIM_LF_PER_GAL = 400.0
        const val CASING_LF_PER_DOOR = 17.0
        const val CASING_LF_PER_WINDOW = 14.0
    }

    data class Takeoff(
        val wallSqFt: Double,
        val ceilingSqFt: Double,
        val wallSheets: Int,
        val wallSheetSize: String,
        val ceilingSheets: Int,
        val screwBoxes: Int,
        val mudBuckets: Int,
        val tapeRolls: Int,
        val primerGal: Int,
        val wallPaintGal: Int,
        val ceilingPaintGal: Int,
        val trimLf: Double,
        val trimPaintGal: Int,
        /** The parts of the walls and ceilings that get board, and that get paint (rooms can differ). */
        val boardWallSqFt: Double = wallSqFt,
        val boardCeilingSqFt: Double = ceilingSqFt,
        val patchSqFt: Double = 0.0,
        val paintWallSqFt: Double = wallSqFt,
        val paintCeilingSqFt: Double = ceilingSqFt
    ) {
        val boardSqFt: Double get() = wallSheets * sheetArea(wallSheetSize) + ceilingSheets * 48.0
    }

    fun sheetArea(size: String): Double = when (size) { "4x12" -> 48.0; "4x10" -> 40.0; "4x9" -> 36.0; else -> 32.0 }

    fun compute(plan: RoomPlan): Takeoff {
        val sized = plan.rooms.filter { it.hasSize }
        val walls = sized.sumOf { it.wallSqFt }
        val ceilings = sized.sumOf { it.ceilingSqFt }
        val maxH = (sized.filter { plan.drywallWalls(it) }.ifEmpty { sized }).maxOfOrNull { it.heightFt } ?: 8.0
        val sheetSize = when {
            maxH <= 8.0 -> "4x8"
            maxH <= 9.0 -> "4x9"
            maxH <= 10.0 -> "4x10"
            else -> "4x12"
        }
        val dwWalls = sized.filter { plan.drywallWalls(it) }.sumOf { it.wallSqFt }
        val dwCeil = sized.filter { plan.drywallCeiling(it) }.sumOf { it.ceilingSqFt }
        val patches = plan.rooms.sumOf { it.patchSqFt }
        val wallSheets = ceil((dwWalls + patches) * Rules.DRYWALL_WASTE / sheetArea(sheetSize) - 1e-9).toInt()
        val ceilSheets = ceil(dwCeil * Rules.DRYWALL_WASTE / 48.0 - 1e-9).toInt()
        val board = dwWalls + dwCeil + patches
        fun up(x: Double) = ceil(x - 1e-9).toInt()
        val paintedWalls = sized.filter { plan.paintWalls(it) }.sumOf { it.wallSqFt }
        val paintedCeil = sized.filter { plan.paintCeiling(it) }.sumOf { it.ceilingSqFt }
        // new drywall gets a coat of primer wherever it's painted
        val primed = plan.rooms.sumOf { r ->
            (if (r.hasSize && plan.drywallWalls(r) && plan.paintWalls(r)) r.wallSqFt else 0.0) +
                (if (r.hasSize && plan.drywallCeiling(r) && plan.paintCeiling(r)) r.ceilingSqFt else 0.0) +
                (if (plan.paintWalls(r)) r.patchSqFt else 0.0)
        }
        val trimLf = sized.filter { plan.paintTrim(it) }.sumOf { it.perimeterFt + it.doors * Rules.CASING_LF_PER_DOOR + it.windows * Rules.CASING_LF_PER_WINDOW }
        return Takeoff(
            wallSqFt = walls, ceilingSqFt = ceilings, wallSheets = wallSheets, wallSheetSize = sheetSize, ceilingSheets = ceilSheets,
            screwBoxes = if (board > 0) up(board * Rules.SCREWS_PER_SQFT / Rules.SCREWS_PER_BOX) else 0,
            mudBuckets = if (board > 0) up(board / Rules.SQFT_PER_MUD_BUCKET) else 0,
            tapeRolls = if (board > 0) up(board / Rules.SQFT_PER_TAPE_ROLL) else 0,
            primerGal = up(primed / Rules.PRIMER_SQFT_PER_GAL),
            wallPaintGal = up(paintedWalls * plan.coats / Rules.PAINT_SQFT_PER_GAL),
            ceilingPaintGal = up(paintedCeil * plan.coats / Rules.PAINT_SQFT_PER_GAL),
            trimLf = trimLf,
            trimPaintGal = up(trimLf * plan.coats / Rules.TRIM_LF_PER_GAL),
            boardWallSqFt = dwWalls, boardCeilingSqFt = dwCeil, patchSqFt = patches, paintWallSqFt = paintedWalls, paintCeilingSqFt = paintedCeil
        )
    }
}

/** Checks a drywall and/or paint job against its [RoomPlan]. Same result as the deck check; nothing is deleted. */
object RoomChecker {
    fun isRoomJob(text: String): Boolean = Regex("""\b(drywall|sheetrock|gypsum|joint compound|paint|primer)\b""").containsMatchIn(text.lowercase(Locale.US))

    /** Gallons one unit of a paint line holds: a 5-gal bucket is 5, a quart 0.25; 0 for "package" or labor-only lines. */
    fun gallons(line: EstimateLineItemEntity): Double {
        val t = (line.itemName + " " + line.unit).lowercase(Locale.US)
        return when {
            Regex("""\b5\s*-?\s*gal""").containsMatchIn(t) -> 5.0
            Regex("""\b(quart|qt)\b""").containsMatchIn(t) -> 0.25
            Regex("""\b(gal|gallon|gallons)\b""").containsMatchIn(t) -> 1.0
            else -> 0.0
        }
    }

    fun check(
        lines: List<EstimateLineItemEntity>,
        clientName: String = "",
        priceBook: List<PriceBookItemEntity> = emptyList(),
        plan: RoomPlan? = null
    ): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No room list: the quote doesn't give room sizes. Tap the room list to type them in, so the check can work out every part."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.ROOMS)
        }
        val t = RoomTakeoff.compute(plan)
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun n(v: Double) = DeckPlan.n(v)
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Number, name: String, category: String, unit: String, cost: Double, labor: Double,
                   why: String, perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need.toDouble()) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need.toDouble(), name, category, unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = ConfidenceLevel.MEDIUM)
        }

        if (plan.hasDrywall && t.boardSqFt > 0) {
            val sheetArea = { l: EstimateLineItemEntity ->
                Regex("""\b4\s*-?\s*(?:ft|')?\s*x\s*(8|9|10|12)\s*-?\s*(?:ft|')?""").find(lc(l))?.groupValues?.get(1)?.toDouble()?.times(4.0) ?: 32.0
            }
            val isSheet = { l: EstimateLineItemEntity ->
                Regex("""\b(drywall|gypsum|sheetrock|wallboard)\b""").containsMatchIn(lc(l)) &&
                    Regex("""\b(sheet|panel|board|4\s*-?\s*(?:ft|')?\s*x\s*\d+|1/2|5/8)\b""").containsMatchIn(lc(l)) &&
                    !Regex("""\b(screw|tape|compound|mud|bead|patch|labor|install)\b""").containsMatchIn(lc(l))
            }
            val needSqFt = t.boardSqFt
            ensure(isSheet, needSqFt, "1/2-in x 4-ft x ${t.wallSheetSize.removePrefix("4x")}-ft Drywall Panel", "Drywall", "sheet", 15.0, 0.4,
                "Walls ${n(t.boardWallSqFt)} sq ft (doors and windows taken out) + ceilings ${n(t.boardCeilingSqFt)} sq ft" +
                    (if (t.patchSqFt > 0) " + patches and new walls ${n(t.patchSqFt)} sq ft" else "") + ", 10% waste: " +
                    "${t.wallSheets} ${t.wallSheetSize} wall sheets + ${t.ceilingSheets} 4x12 ceiling sheets.",
                perUnit = sheetArea, addQty = needSqFt / RoomTakeoff.sheetArea(t.wallSheetSize))
            ensure({ l -> lc(l).contains("drywall screw") || (lc(l).contains("screw") && lc(l).contains("drywall")) }, t.screwBoxes,
                "1-5/8-in Coarse Thread Drywall Screws (5-lb box)", "Fasteners", "box", 30.0, 0.0, "About 1 screw per sq ft of board: ${t.screwBoxes} boxes.")
            ensure({ l -> lc(l).contains("joint compound") || lc(l).contains("mud") }, t.mudBuckets,
                "All-Purpose Joint Compound (4.5-gal bucket)", "Drywall", "bucket", 20.0, 0.0, "One bucket per ~450 sq ft of board, three coats.")
            ensure({ l -> lc(l).contains("tape") && (lc(l).contains("drywall") || lc(l).contains("joint") || lc(l).contains("paper")) }, t.tapeRolls,
                "Drywall Paper Joint Tape (500-ft roll)", "Drywall", "roll", 6.0, 0.0, "One roll per ~1,200 sq ft of board.")
            if (lines.none { lc(it).contains("corner bead") || lc(it).contains("cornerbead") }) {
                warnings += "No corner bead line. Add it for every outside corner and wrapped opening."
            }
        }
        if (plan.hasPaint) {
            val paintLines = lines.filter { lc(it).contains("paint") || lc(it).contains("primer") }
            val vol = paintLines.filter { gallons(it) > 0 }
            if (paintLines.isNotEmpty() && vol.isEmpty()) {
                warnings += "Paint is priced as a package, not by the gallon, so the check can't count it. The rooms need about " +
                    "${t.wallPaintGal} gal wall paint, ${t.ceilingPaintGal} gal ceiling paint" + (if (t.primerGal > 0) ", ${t.primerGal} gal primer" else "") +
                    (if (t.trimPaintGal > 0) ", ${t.trimPaintGal} gal trim paint" else "") + "."
            } else {
                val isPrimer = { l: EstimateLineItemEntity -> lc(l).contains("primer") && gallons(l) > 0 }
                val isCeiling = { l: EstimateLineItemEntity -> lc(l).contains("ceiling") && gallons(l) > 0 && !isPrimer(l) }
                val isTrim = { l: EstimateLineItemEntity -> Regex("""\b(trim|semi-?gloss|enamel)\b""").containsMatchIn(lc(l)) && gallons(l) > 0 && !isPrimer(l) }
                val isWall = { l: EstimateLineItemEntity -> lc(l).contains("paint") && gallons(l) > 0 && !isPrimer(l) && !isCeiling(l) && !isTrim(l) }
                if (t.primerGal > 0) ensure(isPrimer, t.primerGal, "Drywall Primer (1-gal)", "Painting", "gallon", 18.0, 0.0,
                    "New drywall gets one coat of primer: ~300 sq ft a gallon.", perUnit = ::gallons)
                if (t.wallPaintGal > 0) ensure(isWall, t.wallPaintGal, "Interior Wall Paint Eggshell (1-gal)", "Painting", "gallon", 35.0, 0.0,
                    "${n(t.paintWallSqFt)} sq ft of wall x ${plan.coats} coats at ~350 sq ft a gallon.", perUnit = ::gallons)
                if (t.ceilingPaintGal > 0) ensure(isCeiling, t.ceilingPaintGal, "Interior Ceiling Paint Flat White (1-gal)", "Painting", "gallon", 28.0, 0.0,
                    "${n(t.paintCeilingSqFt)} sq ft of ceiling x ${plan.coats} coats.", perUnit = ::gallons)
                if (t.trimPaintGal > 0) ensure(isTrim, t.trimPaintGal, "Interior Trim Paint Semi-Gloss (1-gal)", "Painting", "gallon", 38.0, 0.0,
                    "${n(t.trimLf)} ft of base and casing x ${plan.coats} coats.", perUnit = ::gallons)
            }
            if (lines.none { Regex("""\b(roller|brush|drop cloth|painter'?s tape|masking|supplies|sundries)\b""").containsMatchIn(lc(it)) }) {
                warnings += "No painting supplies line (rollers, brushes, tape, plastic)."
            }
        }
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, roomPlan = plan, kind = CheckKind.ROOMS)
    }
}
