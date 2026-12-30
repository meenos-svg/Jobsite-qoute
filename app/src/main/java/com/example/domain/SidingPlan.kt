package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * The outside walls on a siding job: each wall face's length and height, gable triangles, and the doors and
 * windows that come out of it, plus the siding type. [SidingTakeoff] works out siding, wrap, trim and accessories.
 */
data class SidingPlan(
    val walls: List<Wall>,
    val type: Type = Type.VINYL,
    val outsideCorners: Int = 4,
    val insideCorners: Int = 0,
    /** Eave and rake length to trim along the top of the walls (J-channel or frieze), ft; 0 = the wall lengths. */
    val topTrimFt: Double = 0.0,
    val wrap: Boolean = true,
    /** Old siding comes off first. */
    val tearOff: Boolean = true,
    /** Where the siding meets a lower roof, a porch or a deck, ft. */
    val flashingFt: Double = 0.0,
    val fromQuote: Boolean = false
) {
    enum class Type(val word: String, val label: String) {
        VINYL("vinyl", "Vinyl"),
        FIBER_CEMENT("fibercement", "Fiber cement lap"),
        WOOD("wood", "Wood / LP lap");

        companion object { fun of(w: String?) = entries.firstOrNull { it.word == w } ?: VINYL }
    }

    data class Wall(
        val name: String,
        val lengthFt: Double,
        val heightFt: Double,
        /** A gable triangle on top: its rise at the peak, ft (0 = none). Its base is the wall length. */
        val gableRiseFt: Double = 0.0,
        val doors: Int = 0,
        val windows: Int = 0
    ) {
        val grossSqFt: Double get() = lengthFt * heightFt + lengthFt * gableRiseFt / 2
        val netSqFt: Double get() = (grossSqFt - doors * SidingTakeoff.Rules.DOOR_SQFT - windows * SidingTakeoff.Rules.WINDOW_SQFT).coerceAtLeast(0.0)
    }

    val isUsable: Boolean get() = walls.isNotEmpty() && walls.all { it.lengthFt > 0 && it.heightFt > 0 }
    val doors: Int get() = walls.sumOf { it.doors }
    val windows: Int get() = walls.sumOf { it.windows }

    fun summary(): String = "${type.label} siding. " + walls.joinToString("; ") { w ->
        "${w.name} ${DeckPlan.n(w.lengthFt)}x${DeckPlan.n(w.heightFt)} ft" + (if (w.gableRiseFt > 0) " + ${DeckPlan.n(w.gableRiseFt)} ft gable" else "") +
            (if (w.doors + w.windows > 0) " (${w.doors} doors, ${w.windows} windows)" else "")
    } + ". $outsideCorners outside, $insideCorners inside corners. " +
        (if (tearOff) "Old siding comes off." else "No old siding to take off.") + if (flashingFt > 0) " ${DeckPlan.n(flashingFt)} ft of wall flashing." else ""

    fun encode(): String = buildString {
        appendLine("siding|${type.word}|$outsideCorners|$insideCorners|$topTrimFt|$wrap|$tearOff|$flashingFt")
        walls.forEach { appendLine("wall|${it.name.replace("|", " ")}|${it.lengthFt}|${it.heightFt}|${it.gableRiseFt}|${it.doors}|${it.windows}") }
    }

    companion object {
        fun parse(text: String): SidingPlan? {
            var plan = SidingPlan(emptyList())
            val walls = mutableListOf<Wall>()
            text.lines().map { it.split("|") }.forEach { p ->
                when (p[0]) {
                    "siding" -> plan = plan.copy(type = Type.of(p.getOrNull(1)), outsideCorners = p.getOrNull(2)?.toIntOrNull() ?: 4,
                        insideCorners = p.getOrNull(3)?.toIntOrNull() ?: 0, topTrimFt = p.getOrNull(4)?.toDoubleOrNull() ?: 0.0, wrap = p.getOrNull(5) != "false",
                        tearOff = p.getOrNull(6) != "false", flashingFt = p.getOrNull(7)?.toDoubleOrNull() ?: 0.0)
                    "wall" -> {
                        val l = p.getOrNull(2)?.toDoubleOrNull()
                        val h = p.getOrNull(3)?.toDoubleOrNull()
                        if (l != null && h != null) walls += Wall(p[1], l, h, p.getOrNull(4)?.toDoubleOrNull() ?: 0.0,
                            p.getOrNull(5)?.toIntOrNull() ?: 0, p.getOrNull(6)?.toIntOrNull() ?: 0)
                    }
                }
            }
            return plan.copy(walls = walls).takeIf { it.isUsable }
        }
    }
}

/** Reads walls from the quote's words ("house 40x30, 9 ft walls", "two gables 30 ft wide 8 ft rise", "12 windows, 2 doors"). */
object SidingPlanReader {
    private val OVER_OLD = Regex("""\b(?:over|leave|leaving|keep)\s+(?:the\s+)?(?:old|existing)\s+siding\b|\bno tear[- ]?off\b""")

    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): SidingPlan? {
        val text = (scopeText + "\n" + lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }).lowercase(Locale.US)
        if (!SidingChecker.isSidingJob(text)) return null
        val type = when {
            Regex("""\b(fiber\s*cement|hardie|hardiplank|james hardie)\b""").containsMatchIn(text) -> SidingPlan.Type.FIBER_CEMENT
            Regex("""\b(lp smartside|smartside|cedar|wood lap|t1-11|t-111)\b""").containsMatchIn(text) -> SidingPlan.Type.WOOD
            else -> SidingPlan.Type.VINYL
        }
        val height = Regex("""\b(\d{1,2}(?:\.\d+)?)\s*-?\s*(?:ft|')\s*(?:high\s+)?(?:walls?|eaves?|wall height)\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it in 6.0..30.0 } ?: Regex("""\b(two|2)[- ]stor(?:y|ey)\b""").find(text)?.let { 18.0 } ?: 9.0
        val windows = Regex("""\b(\d{1,2})\s+windows?\b""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val doors = Regex("""\b(\d)\s+(?:exterior\s+|entry\s+)?doors?\b""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val gableRise = Regex("""\bgables?\b[^.]{0,40}?(\d{1,2}(?:\.\d+)?)\s*-?\s*(?:ft|')\s*(?:rise|tall|high)""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val gables = if (gableRise > 0) (Regex("""\b(two|2)\s+gables?\b""").find(text)?.let { 2 } ?: 1) else 0

        // A house footprint ("40x30 house") becomes four walls; or a stated wall area becomes one wall
        val foot = Regex("""\b(\d{2,3})\s*(?:-?\s*(?:ft|'))?\s*x\s*(\d{2,3})\s*(?:-?\s*(?:ft|'))?\s*(?:house|home|footprint|building|garage|addition)\b""").find(text)
        val walls = if (foot != null) {
            val a = foot.groupValues[1].toDouble()
            val b = foot.groupValues[2].toDouble()
            fun share(total: Int, i: Int) = total / 4 + if (i < total % 4) 1 else 0
            listOf("Front" to a, "Back" to a, "Left" to b, "Right" to b).mapIndexed { i, (name, len) ->
                val gable = if ((i == 2 && gables >= 1) || (i == 3 && gables >= 2)) gableRise else 0.0
                SidingPlan.Wall(name, len, height, gable, when (i) { 0 -> (doors + 1) / 2; 1 -> doors / 2; else -> 0 }, share(windows, i))
            }
        } else {
            val area = Regex("""\b(\d{3,5})\s*(?:sq\.?\s*ft|square feet|sf)\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""\b(\d{1,3}(?:\.\d+)?)\s+squares?\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.times(100.0)
                ?: return null
            listOf(SidingPlan.Wall("Walls (stated area)", area / height, height, 0.0, doors, windows))
        }
        val flashing = Regex("""\b(\d{1,3})\s*(?:ft|feet|lf|')\s+(?:of\s+)?(?:wall\s+|step\s+)?flashing\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        return SidingPlan(walls, type, outsideCorners = if (foot != null) 4 else 0, tearOff = !JobGaps.nothingOldThere(text) && !OVER_OLD.containsMatchIn(text),
            flashingFt = flashing, fromQuote = true).takeIf { it.isUsable }
    }
}

object SidingTakeoff {
    object Rules {
        const val DOOR_SQFT = 21.0
        const val WINDOW_SQFT = 15.0
        const val WASTE = 1.10
        const val WRAP_ROLL_SQFT = 1350.0 // 9 ft x 150 ft
        const val J_PER_WINDOW_FT = 14.0  // around a 3x4 window
        const val J_PER_DOOR_FT = 17.0    // sides and head
        const val STICK_FT = 12.5         // J-channel, starter (vinyl) and trim sticks
        const val CORNER_POST_FT = 10.0
        const val FC_EXPOSURE_IN = 7.0    // 8-1/4 in lap at 7 in to the weather
        const val FC_BOARD_FT = 12.0
        const val TRIM_BOARD_FT = 12.0
        const val NAIL_BOX_SQ = 10.0      // one box of siding nails or screws per ~10 squares
        const val CAULK_PER_OPENINGS = 3
        const val TAPE_ROLL_FT = 75.0
        // Hours below are starting numbers, not measured from any crew
        const val TEAR_OFF_HOURS = 2.0    // a square, one layer, down to the sheathing
        const val HIGH_FROM_FT = 10.0     // above this it's ladders, jacks or staging
        const val HIGH_EXTRA = 0.30       // more time on the part of the wall up there
    }

    data class Takeoff(
        val netSqFt: Double,
        val squares: Double,
        val boards: Int,
        val wrapRolls: Int,
        val starterLf: Double,
        val jLf: Double,
        val topTrimLf: Double,
        val outsideCornerPosts: Int,
        val insideCornerPosts: Int,
        val nailBoxes: Int,
        val caulkTubes: Int,
        /** Wall past reach from the ground, gables included. */
        val highSqFt: Double = 0.0
    )

    /** The part of a wall over [Rules.HIGH_FROM_FT], openings left in. */
    private fun high(w: SidingPlan.Wall): Double {
        val h = Rules.HIGH_FROM_FT
        val rise = w.gableRiseFt
        val belowInGable = (h - w.heightFt).coerceIn(0.0, rise)
        val gable = if (rise <= 0) 0.0 else w.lengthFt * (rise - belowInGable) * (rise - belowInGable) / rise / 2
        return w.lengthFt * (w.heightFt - h).coerceAtLeast(0.0) + gable
    }

    fun compute(plan: SidingPlan): Takeoff {
        val net = plan.walls.sumOf { it.netSqFt }
        val gross = plan.walls.sumOf { it.grossSqFt }
        val squares = net * Rules.WASTE / 100.0
        val boards = if (plan.type == SidingPlan.Type.VINYL) 0
            else ceil(net * Rules.WASTE / (Rules.FC_BOARD_FT * Rules.FC_EXPOSURE_IN / 12.0) - 1e-9).toInt()
        val base = plan.walls.sumOf { it.lengthFt }
        val jAround = plan.windows * Rules.J_PER_WINDOW_FT + plan.doors * Rules.J_PER_DOOR_FT
        val top = if (plan.topTrimFt > 0) plan.topTrimFt else base + plan.walls.filter { it.gableRiseFt > 0 }.sumOf { w ->
            2 * kotlin.math.sqrt((w.lengthFt / 2) * (w.lengthFt / 2) + w.gableRiseFt * w.gableRiseFt)
        }
        val maxH = plan.walls.maxOf { it.heightFt }
        val postsEach = ceil(maxH / Rules.CORNER_POST_FT - 1e-9).toInt()
        return Takeoff(
            netSqFt = net,
            squares = squares,
            boards = boards,
            wrapRolls = if (plan.wrap) ceil(gross * Rules.WASTE / Rules.WRAP_ROLL_SQFT - 1e-9).toInt() else 0,
            starterLf = base * Rules.WASTE,
            jLf = jAround * Rules.WASTE,
            topTrimLf = top * Rules.WASTE,
            outsideCornerPosts = plan.outsideCorners * postsEach,
            insideCornerPosts = plan.insideCorners * postsEach,
            nailBoxes = ceil(squares / Rules.NAIL_BOX_SQ - 1e-9).toInt().coerceAtLeast(1),
            caulkTubes = ceil((plan.windows + plan.doors).toDouble() / Rules.CAULK_PER_OPENINGS - 1e-9).toInt() + plan.outsideCorners / 2,
            highSqFt = plan.walls.sumOf(::high)
        )
    }
}

/** Checks a siding job against its [SidingPlan]. Same result as the deck check; nothing is deleted. */
object SidingChecker {
    fun isSidingJob(text: String): Boolean = Regex("""\b(siding|hardie\w*|clapboard|soffit|house\s*wrap|tyvek|j-channel)\b""").containsMatchIn(text.lowercase(Locale.US))

    fun check(
        lines: List<EstimateLineItemEntity>,
        clientName: String = "",
        priceBook: List<PriceBookItemEntity> = emptyList(),
        plan: SidingPlan? = null
    ): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No wall list: the quote doesn't give wall sizes or an area. Tap the wall list to type them in, so the check can work out every part."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.SIDING)
        }
        val t = SidingTakeoff.compute(plan)
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun n(v: Double) = DeckPlan.n(v)
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Double, name: String, category: String, unit: String, cost: Double, labor: Double,
                   why: String, perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need, name, category, unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = ConfidenceLevel.MEDIUM)
        }
        /** Linear feet one unit of a trim line covers: its length in the name, else a 12.5 ft stick. */
        fun stickFt(l: EstimateLineItemEntity): Double =
            // "12-ft 6-in" is 12.5 ft, not 12 (else the second check finds it short again)
            Regex("""\b(\d+)\s*-?\s*ft\.?\s+(\d{1,2})\s*-?\s*in\b""").find(l.itemName.lowercase(Locale.US))
                ?.let { it.groupValues[1].toDouble() + it.groupValues[2].toDouble() / 12.0 } ?:
            DeckChecker.stockLengthFt(l.itemName) ?: if (l.unit.lowercase(Locale.US) in listOf("ft", "lf", "ln ft")) 1.0 else SidingTakeoff.Rules.STICK_FT
        /** Square feet one unit of a siding line covers: a square (box of vinyl) is 100; a lap board by its length and exposure. */
        fun sidingSqFt(l: EstimateLineItemEntity): Double {
            val u = (l.unit + " " + l.itemName).lowercase(Locale.US)
            return when {
                Regex("""\b(square|sq|box|carton)\b""").containsMatchIn(u) && !u.contains("sq ft") -> 100.0
                u.contains("sq ft") || l.unit.lowercase(Locale.US) == "sf" -> 1.0
                else -> (DeckChecker.stockLengthFt(l.itemName) ?: SidingTakeoff.Rules.FC_BOARD_FT) * SidingTakeoff.Rules.FC_EXPOSURE_IN / 12.0
            }
        }
        val needSqFt = t.netSqFt * SidingTakeoff.Rules.WASTE
        val isSiding = { l: EstimateLineItemEntity ->
            Regex("""\b(siding|lap|clapboard|hardieplank|panel)\b""").containsMatchIn(lc(l)) &&
                !Regex("""\b(trim|corner|j-?channel|starter|nails?|screws?|wrap|labor|removal|tear|caulk|soffit|fascia)\b""").containsMatchIn(lc(l))
        }
        val what = "${n(t.netSqFt)} sq ft of wall (doors and windows taken out) + 10% waste = ${n(t.squares)} squares"
        if (plan.type == SidingPlan.Type.VINYL) {
            ensure(isSiding, needSqFt, "Vinyl Siding Double 4-in Lap (1 square / box)", "Exterior", "box", 140.0, 3.0, "$what.",
                perUnit = ::sidingSqFt, addQty = ceil(t.squares - 1e-9))
            ensure({ l -> lc(l).contains("starter") }, t.starterLf, "Vinyl Siding Starter Strip 12-ft 6-in", "Exterior", "each", 9.0, 0.2,
                "Starter along the bottom of every wall: ${n(t.starterLf)} ft.", perUnit = ::stickFt, addQty = t.starterLf / SidingTakeoff.Rules.STICK_FT)
            ensure({ l -> Regex("""\bj-?channel\b""").containsMatchIn(lc(l)) }, t.jLf + t.topTrimLf, "Vinyl J-Channel 12-ft 6-in", "Exterior", "each", 8.0, 0.2,
                "J-channel around ${plan.windows} windows and ${plan.doors} doors and along the eaves and rakes: ${n(t.jLf + t.topTrimLf)} ft.",
                perUnit = ::stickFt, addQty = (t.jLf + t.topTrimLf) / SidingTakeoff.Rules.STICK_FT)
        } else {
            ensure(isSiding, needSqFt, if (plan.type == SidingPlan.Type.FIBER_CEMENT) "Fiber Cement Lap Siding 8-1/4-in x 12-ft" else "LP SmartSide Lap Siding 8-in x 16-ft",
                "Exterior", "board", 14.0, 0.4, "$what; lap boards at ${n(SidingTakeoff.Rules.FC_EXPOSURE_IN)} in exposure: ${t.boards} boards of 12 ft.",
                perUnit = ::sidingSqFt, addQty = t.boards.toDouble())
            ensure({ l -> Regex("""\b(trim|frieze|casing)\b""").containsMatchIn(lc(l)) && !lc(l).contains("corner") }, t.jLf + t.topTrimLf,
                "Trim Board 1x4 x 12-ft (window, door and frieze trim)", "Exterior", "board", 15.0, 0.3,
                "Trim around ${plan.windows} windows and ${plan.doors} doors and along the top of the walls: ${n(t.jLf + t.topTrimLf)} ft.",
                perUnit = ::stickFt, addQty = (t.jLf + t.topTrimLf) / SidingTakeoff.Rules.TRIM_BOARD_FT)
        }
        if (plan.outsideCorners > 0) ensure({ l -> lc(l).contains("outside corner") || (lc(l).contains("corner") && !lc(l).contains("inside")) }, t.outsideCornerPosts.toDouble(),
            if (plan.type == SidingPlan.Type.VINYL) "Vinyl Outside Corner Post 10-ft" else "Outside Corner Trim 10-ft", "Exterior", "each", 30.0, 0.5,
            "${plan.outsideCorners} outside corners, ${n(plan.walls.maxOf { it.heightFt })} ft tall: ${t.outsideCornerPosts} posts.")
        if (plan.insideCorners > 0) ensure({ l -> lc(l).contains("inside corner") }, t.insideCornerPosts.toDouble(),
            "Inside Corner Post 10-ft", "Exterior", "each", 25.0, 0.5, "${plan.insideCorners} inside corners.")
        if (plan.wrap) ensure({ l -> Regex("""\b(house\s*wrap|tyvek|weather[- ]resistive barrier|wrb)\b""").containsMatchIn(lc(l)) }, t.wrapRolls.toDouble(),
            "House Wrap 9-ft x 150-ft Roll", "Exterior", "roll", 175.0, 2.0, "House wrap over ${n(plan.walls.sumOf { it.grossSqFt })} sq ft of wall + 10%: ${t.wrapRolls} rolls.")
        ensure({ l -> (lc(l).contains("nail") || lc(l).contains("screw")) && (lc(l).contains("siding") || lc(l).contains("roofing")) }, t.nailBoxes.toDouble(),
            "Siding Nails 1-1/4-in to 2-in Galvanized (5-lb box)", "Fasteners", "box", 28.0, 0.0, "One box per ~10 squares.")
        ensure({ l -> lc(l).contains("caulk") || lc(l).contains("sealant") }, t.caulkTubes.toDouble(),
            "Exterior Siding and Trim Sealant 10.1-oz", "Exterior", "tube", 8.0, 0.1, "Sealant at openings and trim joints: ${t.caulkTubes} tubes.")
        val openings = plan.windows + plan.doors
        val around = plan.windows * SidingTakeoff.Rules.J_PER_WINDOW_FT + plan.doors * SidingTakeoff.Rules.J_PER_DOOR_FT
        if (openings > 0) {
            ensure({ l -> Regex("""\b(flash\w*|window|seam|wrap)\b.*\btape\b""").containsMatchIn(lc(l)) }, ceil(around * SidingTakeoff.Rules.WASTE / SidingTakeoff.Rules.TAPE_ROLL_FT - 1e-9),
                "Window and Door Flashing Tape 4-in x 75-ft", "Exterior", "roll", 30.0, 1.5, "Tape around $openings windows and doors: ${n(around)} ft.")
            ensure({ l -> Regex("""\b(drip caps?|head flashing|z-?flashing|z-?bar)\b""").containsMatchIn(lc(l)) }, openings.toDouble(),
                "Drip Cap Head Flashing (window or door)", "Exterior", "each", 9.0, 0.25, "One over each window and door.")
        } else if (plan.wrap && lines.none { lc(it).contains("tape") || lc(it).contains("flashing") }) warnings += "No seam tape or window flashing tape for the house wrap."
        val isWallFlashing = { l: EstimateLineItemEntity -> Regex("""\b(wall|step|ledger|kick-?out|roof)\b.*\bflashing\b""").containsMatchIn(lc(l)) }
        if (plan.flashingFt > 0) ensure(isWallFlashing, plan.flashingFt, "Wall Flashing where siding meets a roof or deck (ln ft)", "Exterior", "ln ft", 3.5, 0.15,
            "${n(plan.flashingFt)} ft where the siding meets a roof or deck.",
            perUnit = { l -> if (l.unit.lowercase(Locale.US) in listOf("ft", "lf", "ln ft")) 1.0 else DeckChecker.stockLengthFt(l.itemName) ?: 10.0 })
        else if (lines.none(isWallFlashing)) warnings += "Does the siding meet a lower roof, a porch or a deck? If so, tap Change the walls and put in the feet of wall flashing."
        val old = plan.walls.sumOf { it.netSqFt } / 100.0
        if (plan.tearOff) {
            val off = lines.filter { JobGaps.isTearOff(it, "siding") }
            if (off.isEmpty()) ensure({ false }, old, JobGaps.SIDING_TEAR_OFF, "Demo", "square", 0.0, SidingTakeoff.Rules.TEAR_OFF_HOURS,
                "${n(old)} squares of old siding to take off. Dump fees go on their own line.")
            else JobGaps.shortTearOff(off, old * SidingTakeoff.Rules.TEAR_OFF_HOURS)?.let { warnings += it }
        }
        val hang = (if (plan.type == SidingPlan.Type.VINYL) t.squares * 3.0 else t.boards * 0.4) + if (plan.tearOff) old * SidingTakeoff.Rules.TEAR_OFF_HOURS else 0.0
        val extra = Math.round(hang * SidingTakeoff.Rules.HIGH_EXTRA * (t.highSqFt / plan.walls.sumOf { it.grossSqFt }).coerceIn(0.0, 1.0) * 2) / 2.0
        if (extra >= 0.5) ensure({ l -> JobGaps.isHighWork(l.itemName) }, 1.0, "Labor: extra time for high siding work", "Exterior", "each", 0.0, extra,
            "${n(t.highSqFt)} sq ft of the wall is over ${n(SidingTakeoff.Rules.HIGH_FROM_FT)} ft up, so ladders and staging add about ${(SidingTakeoff.Rules.HIGH_EXTRA * 100).toInt()}% there. Rent for staging isn't in it.")
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, sidingPlan = plan, kind = CheckKind.SIDING)
    }
}
