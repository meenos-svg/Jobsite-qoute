package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/** Walls to frame: length, height, stud size and spacing, openings, and whether they're sheathed. [FrameTakeoff] counts the lumber. */
data class FramePlan(
    val walls: List<Wall>,
    val ocIn: Int = 16,
    /** 4 for 2x4 walls, 6 for 2x6. */
    val stud: Int = 4,
    val fromQuote: Boolean = false
) {
    data class Wall(
        val name: String,
        val lengthFt: Double,
        val heightFt: Double = 8.0,
        val openings: Int = 0,
        /** Outside wall: gets OSB sheathing and a bearing header over each opening. */
        val exterior: Boolean = false,
        /** Corners and wall-to-wall tees at its ends (each takes 2 extra studs). */
        val corners: Int = 1
    )

    val isUsable: Boolean get() = walls.isNotEmpty() && walls.all { it.lengthFt > 0 && it.heightFt > 0 }

    fun summary(): String = "2x$stud at $ocIn in on center. " + walls.joinToString("; ") { w ->
        "${w.name} ${DeckPlan.n(w.lengthFt)} ft x ${DeckPlan.n(w.heightFt)} ft" + (if (w.exterior) " exterior" else "") +
            (if (w.openings > 0) ", ${w.openings} openings" else "")
    } + "."

    fun encode(): String = buildString {
        appendLine("frame|$ocIn|$stud")
        walls.forEach { appendLine("wall|${it.name.replace("|", " ")}|${it.lengthFt}|${it.heightFt}|${it.openings}|${it.exterior}|${it.corners}") }
    }

    companion object {
        fun parse(text: String): FramePlan? {
            var plan = FramePlan(emptyList())
            val walls = mutableListOf<Wall>()
            text.lines().map { it.split("|") }.forEach { p ->
                when (p[0]) {
                    "frame" -> plan = plan.copy(ocIn = p.getOrNull(1)?.toIntOrNull() ?: 16, stud = p.getOrNull(2)?.toIntOrNull() ?: 4)
                    "wall" -> {
                        val l = p.getOrNull(2)?.toDoubleOrNull() ?: return@forEach
                        walls += Wall(p[1], l, p.getOrNull(3)?.toDoubleOrNull() ?: 8.0, p.getOrNull(4)?.toIntOrNull() ?: 0,
                            p.getOrNull(5) == "true", p.getOrNull(6)?.toIntOrNull() ?: 1)
                    }
                }
            }
            return plan.copy(walls = walls).takeIf { it.isUsable }
        }
    }
}

object FramePlanReader {
    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): FramePlan? {
        val text = (scopeText + "\n" + lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }).lowercase(Locale.US)
        if (!FrameChecker.isFrameJob(text)) return null
        val oc = Regex("""\b(12|16|24)\s*-?\s*(?:in\.?|")?\s*o\.?\s*c\b""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 16
        val stud = if (Regex("""\b2\s*(?:-?\s*in\.?)?\s*x\s*6\s*(?:-?\s*in\.?)?\s*(?:walls?|studs?|exterior)""").containsMatchIn(text)) 6 else 4
        val height = Regex("""\b(\d{1,2}(?:\.\d+)?)\s*-?\s*(?:ft|')\s*(?:high\s+|tall\s+)?(?:walls?|ceilings?)\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it in 6.0..20.0 } ?: 8.0
        val walls = Regex("""\b(\d{1,3}(?:\.\d+)?)\s*-?\s*(?:ft|'|linear feet|lf)\s+(?:of\s+)?(?:new\s+)?(exterior\s+|interior\s+|partition\s+|bearing\s+)?walls?\b""")
            .findAll(text).filter { m -> m.value.contains(" of ") || m.groupValues[2].isNotBlank() } // "8 ft walls" is a height
            .map { m ->
                val ext = m.groupValues[2].trim().let { it == "exterior" || it == "bearing" }
                FramePlan.Wall(if (ext) "Exterior wall" else "Wall", m.groupValues[1].toDouble(), height, 0, ext)
            }.distinctBy { it.lengthFt to it.exterior }.toList()
        if (walls.isEmpty()) return null
        val openings = Regex("""\b(\d{1,2})\s+(?:door|window)?\s*(?:rough\s+)?openings?\b""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return FramePlan(walls.mapIndexed { i, w -> if (i == 0) w.copy(openings = openings) else w }, oc, stud, fromQuote = true).takeIf { it.isUsable }
    }
}

object FrameTakeoff {
    object Rules {
        const val STUDS_PER_OPENING = 4   // 2 kings + 2 jacks (cripples come from offcuts)
        const val STUDS_PER_CORNER = 2
        const val PLATES = 3              // bottom (PT on concrete) + double top
        const val PLATE_STOCK_FT = 16.0
        const val SHEET_SQFT = 32.0
        const val WASTE = 1.10
        const val STUDS_PER_NAIL_BOX = 60.0
    }

    data class Takeoff(val studs: Int, val studLengthFt: Int, val plateLf: Double, val plateBoards: Int, val headers: Int, val sheathingSheets: Int, val nailBoxes: Int)

    fun compute(plan: FramePlan): Takeoff {
        var studs = 0.0
        var plates = 0.0
        var headers = 0
        var sheathSqFt = 0.0
        plan.walls.forEach { w ->
            studs += ceil(w.lengthFt * 12.0 / plan.ocIn - 1e-9) + 1 + w.openings * Rules.STUDS_PER_OPENING + w.corners * Rules.STUDS_PER_CORNER
            plates += w.lengthFt * Rules.PLATES
            headers += w.openings
            if (w.exterior) sheathSqFt += w.lengthFt * w.heightFt
        }
        val maxH = plan.walls.maxOf { it.heightFt }
        val studLen = when {
            maxH <= 8.0 -> 8   // 92-5/8 in precut for 8 ft walls
            maxH <= 9.0 -> 10  // 104-5/8 in precut or cut from 10
            else -> DeckChecker.stockUp(maxH)
        }
        fun up(x: Double) = ceil(x - 1e-9).toInt()
        val s = up(studs * Rules.WASTE)
        return Takeoff(
            studs = s, studLengthFt = studLen, plateLf = plates * Rules.WASTE, plateBoards = up(plates * Rules.WASTE / Rules.PLATE_STOCK_FT),
            headers = headers, sheathingSheets = up(sheathSqFt * Rules.WASTE / Rules.SHEET_SQFT), nailBoxes = up(s / Rules.STUDS_PER_NAIL_BOX).coerceAtLeast(1)
        )
    }
}

object FrameChecker {
    fun isFrameJob(text: String): Boolean {
        val t = text.lowercase(Locale.US)
        return Regex("""\b(frame|framing)\b""").containsMatchIn(t) && Regex("""\b(walls?|partition|addition|studs?)\b""").containsMatchIn(t) &&
            !Regex("""\b(enlarge|widen)\w*\s+(?:the\s+)?rough openings?""").containsMatchIn(t)
    }

    fun check(lines: List<EstimateLineItemEntity>, clientName: String = "", priceBook: List<PriceBookItemEntity> = emptyList(), plan: FramePlan? = null): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No wall list: the quote gives no wall lengths. Tap the wall list to type them in, so the check can count the lumber."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.FRAME)
        }
        val t = FrameTakeoff.compute(plan)
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun lcAll(l: EstimateLineItemEntity) = (l.itemName + " " + l.verificationNote).lowercase(Locale.US)
        val sizeRe = Regex("""\b2\s*(?:-?\s*in\.?)?\s*x\s*${plan.stud}\b""")
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Number, name: String, unit: String, cost: Double, labor: Double, why: String,
                   perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need.toDouble()) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need.toDouble(), name, "Framing", unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = ConfidenceLevel.MEDIUM)
        }
        val totalFt = plan.walls.sumOf { it.lengthFt }
        val isPlate = { l: EstimateLineItemEntity -> sizeRe.containsMatchIn(lc(l)) && Regex("""\bplates?\b""").containsMatchIn(lcAll(l)) }
        ensure({ l -> sizeRe.containsMatchIn(lc(l)) && !isPlate(l) && !lcAll(l).contains("header") }, t.studs,
            "2-in x ${plan.stud}-in x ${t.studLengthFt}-ft Stud", "board", if (plan.stud == 6) 7.0 else 4.5, 0.15,
            "${DeckPlan.n(totalFt)} ft of wall at ${plan.ocIn} in on center, plus kings and jacks at ${t.headers} openings and corner studs, + 10%: ${t.studs} studs.")
        ensure(isPlate, t.plateLf, "2-in x ${plan.stud}-in x 16-ft Plate Stock (bottom plate PT on concrete)", "board", if (plan.stud == 6) 14.0 else 9.0, 0.2,
            "Bottom plate and double top plate: 3 x ${DeckPlan.n(totalFt)} ft + 10% = ${DeckPlan.n(t.plateLf)} ft.",
            perUnit = { l -> DeckChecker.stockLengthFt(l.itemName) ?: 16.0 }, addQty = t.plateBoards.toDouble())
        if (t.headers > 0) ensure({ l -> lcAll(l).contains("header") }, t.headers, "Header: 2-ply 2x10 x 8-ft with 1/2-in spacer (per opening)", "each", 32.0, 1.0,
            "One header per opening (${t.headers}); size each from your header table.")
        if (t.sheathingSheets > 0) ensure({ l -> lc(l).contains("osb") || lc(l).contains("sheathing") || lc(l).contains("plywood") }, t.sheathingSheets,
            "7/16-in OSB Wall Sheathing 4x8", "sheet", 18.0, 0.4, "Exterior walls ${DeckPlan.n(plan.walls.filter { it.exterior }.sumOf { it.lengthFt * it.heightFt })} sq ft + 10%.")
        ensure({ l -> lc(l).contains("nail") && (lc(l).contains("framing") || lc(l).contains("collated") || lc(l).contains("16d")) }, t.nailBoxes,
            "3-in Collated Framing Nails (box)", "box", 60.0, 0.0, "One box per ~60 studs of framing.")
        if (plan.walls.any { it.exterior } && lines.none { lc(it).contains("anchor") || lc(it).contains("sill seal") || lc(it).contains("sill gasket") }) {
            warnings += "Exterior walls on concrete: no anchor bolts or sill seal line."
        }
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, framePlan = plan, kind = CheckKind.FRAME)
    }
}
