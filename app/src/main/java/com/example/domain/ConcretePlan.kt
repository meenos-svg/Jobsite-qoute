package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil

/** Slabs and round footings on a concrete job. [ConcreteTakeoff] works out concrete, base, reinforcement and forms. */
data class ConcretePlan(
    val slabs: List<Slab>,
    val footings: Int = 0,
    val footingDiaIn: Double = 12.0,
    val footingDepthIn: Double = 36.0,
    /** Bagged (80-lb) instead of ready-mix truck. */
    val bagged: Boolean = false,
    val fromQuote: Boolean = false
) {
    data class Slab(val name: String, val lengthFt: Double, val widthFt: Double, val thickIn: Double = 4.0, val gravelIn: Double = 4.0, val mesh: Boolean = true)

    val isUsable: Boolean get() = (slabs.isNotEmpty() && slabs.all { it.lengthFt > 0 && it.widthFt > 0 && it.thickIn > 0 }) || footings > 0

    fun summary(): String = (slabs.joinToString("; ") { "${it.name} ${DeckPlan.n(it.lengthFt)}x${DeckPlan.n(it.widthFt)} ft, ${DeckPlan.n(it.thickIn)} in thick" } +
        (if (footings > 0) "; $footings footings ${DeckPlan.n(footingDiaIn)} in x ${DeckPlan.n(footingDepthIn)} in" else "") +
        (if (bagged) ", bagged" else ", ready-mix") + ".").trimStart(';', ' ')

    fun encode(): String = buildString {
        appendLine("concrete|$footings|$footingDiaIn|$footingDepthIn|$bagged")
        slabs.forEach { appendLine("slab|${it.name.replace("|", " ")}|${it.lengthFt}|${it.widthFt}|${it.thickIn}|${it.gravelIn}|${it.mesh}") }
    }

    companion object {
        fun parse(text: String): ConcretePlan? {
            var plan = ConcretePlan(emptyList())
            val slabs = mutableListOf<Slab>()
            text.lines().map { it.split("|") }.forEach { p ->
                when (p[0]) {
                    "concrete" -> plan = plan.copy(footings = p.getOrNull(1)?.toIntOrNull() ?: 0, footingDiaIn = p.getOrNull(2)?.toDoubleOrNull() ?: 12.0,
                        footingDepthIn = p.getOrNull(3)?.toDoubleOrNull() ?: 36.0, bagged = p.getOrNull(4) == "true")
                    "slab" -> {
                        val l = p.getOrNull(2)?.toDoubleOrNull() ?: return@forEach
                        val w = p.getOrNull(3)?.toDoubleOrNull() ?: return@forEach
                        slabs += Slab(p[1], l, w, p.getOrNull(4)?.toDoubleOrNull() ?: 4.0, p.getOrNull(5)?.toDoubleOrNull() ?: 4.0, p.getOrNull(6) != "false")
                    }
                }
            }
            return plan.copy(slabs = slabs).takeIf { it.isUsable }
        }
    }
}

object ConcretePlanReader {
    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): ConcretePlan? {
        val text = (scopeText + "\n" + lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }).lowercase(Locale.US)
        if (!ConcreteChecker.isConcreteJob(text)) return null
        val thick = Regex("""\b(\d(?:\.\d+)?)\s*-?\s*(?:in\.?|")\s*(?:thick\s+)?(?:slab|pad|concrete|thickness)""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            ?: Regex("""\bx\s*(\d(?:\.\d+)?)\s*-?\s*(?:in\.?|")\s*thick""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 4.0
        val slabs = Regex("""\b(\d{1,3}(?:\.\d+)?)\s*(?:-?\s*(?:ft|'))?\s*x\s*(\d{1,3}(?:\.\d+)?)\s*(?:-?\s*(?:ft|'))?\s*(?:concrete\s+)?(slab|pad|patio|driveway|sidewalk|walkway|floor)\b""")
            .findAll(text).map { m -> ConcretePlan.Slab(m.groupValues[3].replaceFirstChar { it.uppercase() }, m.groupValues[1].toDouble(), m.groupValues[2].toDouble(), thick) }
            .filter { it.lengthFt >= 2 && it.widthFt >= 2 }.distinctBy { Triple(it.name, it.lengthFt, it.widthFt) }.toList()
        val footings = Regex("""\b(\d{1,2})\s+(?:total\s+)?(?:concrete\s+)?(?:footings?|piers?|sonotubes?)\b""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val bagged = Regex("""\b(80-?lb|60-?lb|bags?)\b""").containsMatchIn(text) && !Regex("""\b(ready[- ]mix|truck|yards?)\b""").containsMatchIn(text)
        return ConcretePlan(slabs, footings, bagged = bagged, fromQuote = true).takeIf { it.isUsable }
    }
}

object ConcreteTakeoff {
    object Rules {
        const val WASTE = 1.10
        const val BAG_80_CUFT = 0.6
        const val GRAVEL_TONS_PER_CUYD = 1.4
        const val MESH_SHEET_SQFT = 50.0 // 5x10 sheet
        const val FORM_STOCK_FT = 12.0
    }

    data class Takeoff(val slabCuYd: Double, val footingCuYd: Double, val cuYd: Double, val bags: Int, val gravelTons: Double, val meshSheets: Int, val vaporSqFt: Double, val formBoards: Int)

    fun compute(plan: ConcretePlan): Takeoff {
        val slabCuFt = plan.slabs.sumOf { it.lengthFt * it.widthFt * it.thickIn / 12.0 }
        val r = plan.footingDiaIn / 24.0
        val footCuFt = plan.footings * PI * r * r * plan.footingDepthIn / 12.0
        val cuFt = (slabCuFt + footCuFt) * Rules.WASTE
        val gravelCuYd = plan.slabs.sumOf { it.lengthFt * it.widthFt * it.gravelIn / 12.0 } / 27.0
        fun up(x: Double) = ceil(x - 1e-9).toInt()
        return Takeoff(
            slabCuYd = slabCuFt / 27.0, footingCuYd = footCuFt / 27.0, cuYd = ceil(cuFt / 27.0 * 4) / 4,
            bags = up(cuFt / Rules.BAG_80_CUFT),
            gravelTons = ceil(gravelCuYd * Rules.GRAVEL_TONS_PER_CUYD * 2) / 2,
            meshSheets = up(plan.slabs.filter { it.mesh }.sumOf { it.lengthFt * it.widthFt } * Rules.WASTE / Rules.MESH_SHEET_SQFT),
            vaporSqFt = plan.slabs.sumOf { it.lengthFt * it.widthFt } * Rules.WASTE,
            formBoards = up(plan.slabs.sumOf { 2 * (it.lengthFt + it.widthFt) } / Rules.FORM_STOCK_FT)
        )
    }
}

object ConcreteChecker {
    fun isConcreteJob(text: String): Boolean = Regex("""\b(concrete|slab|footings?|sonotube|ready[- ]mix|patio pour|driveway)\b""").containsMatchIn(text.lowercase(Locale.US))

    fun check(lines: List<EstimateLineItemEntity>, clientName: String = "", priceBook: List<PriceBookItemEntity> = emptyList(), plan: ConcretePlan? = null): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No pour list: the quote gives no slab sizes or footings. Tap the pour list to type them in, so the check can work out the concrete."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.CONCRETE)
        }
        val t = ConcreteTakeoff.compute(plan)
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun n(v: Double) = DeckPlan.n(v)
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Number, name: String, unit: String, cost: Double, labor: Double, why: String,
                   perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need.toDouble()) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need.toDouble(), name, "Concrete", unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = ConfidenceLevel.MEDIUM)
        }
        val volume = "slabs ${n(t.slabCuYd)} cu yd + footings ${n(t.footingCuYd)} cu yd + 10%"
        if (plan.bagged) {
            ensure({ l -> lc(l).contains("concrete") && (lc(l).contains("bag") || lc(l).contains("lb")) }, t.bags, "Concrete Mix 80-lb Bag", "bag", 6.5, 0.08,
                "$volume = ${t.bags} bags of 80 lb (0.6 cu ft each).",
                perUnit = { l -> if (lc(l).contains("60")) 0.75 else if (lc(l).contains("40")) 0.5 else 1.0 })
        } else {
            ensure({ l -> lc(l).contains("concrete") && Regex("""\b(yards?|yd|cu|ready[- ]mix|truck)\b""").containsMatchIn((lc(l) + " " + l.unit).lowercase(Locale.US)) && !lc(l).contains("bag") },
                t.cuYd, "Ready-Mix Concrete 3,000 psi (cu yd)", "cu yd", 165.0, 0.0, "$volume = ${n(t.cuYd)} cu yd (rounded up to the quarter yard).")
            if (t.cuYd < 4.0 && lines.none { lc(it).contains("short load") || lc(it).contains("small load") }) {
                warnings += "Under 4 cu yd: most plants add a short-load fee."
            }
        }
        if (t.gravelTons > 0) ensure({ l -> Regex("""\b(gravel|stone|#57|crusher run|base)\b""").containsMatchIn(lc(l)) }, t.gravelTons,
            "Compacted Gravel Base (ton)", "ton", 35.0, 0.5, "4 in of base under the slabs: ${n(t.gravelTons)} tons.")
        if (t.meshSheets > 0) ensure({ l -> Regex("""\b(mesh|rebar|wire|reinforc)\w*""").containsMatchIn(lc(l)) }, t.meshSheets,
            "Welded Wire Mesh 5x10 Sheet", "sheet", 12.0, 0.1, "Mesh over the slabs + 10% overlap: ${t.meshSheets} sheets (or rebar at 18-24 in grid).")
        if (plan.slabs.isNotEmpty()) {
            ensure({ l -> Regex("""\b(form|2x4|2-in x 4-in|2x6|2-in x 6-in)\b""").containsMatchIn(lc(l)) }, t.formBoards,
                "2-in x 4-in x 12-ft Form Board", "board", 5.5, 0.3, "Forms around the slab edges: ${t.formBoards} boards of 12 ft (plus stakes).")
            if (lines.none { lc(it).contains("vapor") || lc(it).contains("poly") || lc(it).contains("visqueen") }) {
                warnings += "No vapor barrier line. Interior slabs need 6-mil poly (${n(t.vaporSqFt)} sq ft)."
            }
        }
        if (lines.none { Regex("""\b(pump|chute|wheelbarrow|buggy)\b""").containsMatchIn(lc(it)) } && !plan.bagged) {
            warnings += "No pump or placement line. Check whether the truck can reach the pour."
        }
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, concretePlan = plan, kind = CheckKind.CONCRETE)
    }
}
