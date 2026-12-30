package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * A roof: the building's footprint, overhang, pitch and shape (gable or hip), or squares stated outright, plus
 * valleys, pipe boots and layers to tear off. [RoofTakeoff] works out shingles, underlayment and edges from it.
 */
data class RoofPlan(
    val lengthFt: Double,
    val widthFt: Double,
    /** Rise in inches per 12 in of run. */
    val pitch: Double = 6.0,
    val hip: Boolean = false,
    val overhangFt: Double = 1.0,
    /** Squares stated in the quote; when set, area comes from here instead of the footprint. */
    val statedSquares: Double = 0.0,
    val valleysFt: Double = 0.0,
    val pipeBoots: Int = 2,
    val layersOff: Int = 1,
    val ridgeVent: Boolean = true,
    /** How many floors up the eaves are. */
    val stories: Int = 1,
    /** Where the roof runs along a wall, ft. */
    val wallFlashingFt: Double = 0.0,
    val chimneys: Int = 0,
    val fromQuote: Boolean = false
) {
    val isUsable: Boolean get() = (lengthFt > 0 && widthFt > 0) || statedSquares > 0

    fun summary(): String = buildString {
        if (statedSquares > 0) append("${DeckPlan.n(statedSquares)} squares stated. ")
        if (lengthFt > 0) append("${if (hip) "Hip" else "Gable"} roof over ${DeckPlan.n(lengthFt)}x${DeckPlan.n(widthFt)} ft, ${DeckPlan.n(pitch)}/12, ${DeckPlan.n(overhangFt)} ft overhang. ")
        append("$pipeBoots pipe boots, ${if (layersOff == 0) "no tear-off" else "$layersOff layer${if (layersOff > 1) "s" else ""} off"}")
        if (valleysFt > 0) append(", ${DeckPlan.n(valleysFt)} ft of valleys")
        if (stories > 1) append(", $stories stories up")
        if (wallFlashingFt > 0) append(", ${DeckPlan.n(wallFlashingFt)} ft along a wall")
        if (chimneys > 0) append(", $chimneys chimney${if (chimneys > 1) "s" else ""}")
        append(".")
    }

    fun encode(): String = "roof|$lengthFt|$widthFt|$pitch|$hip|$overhangFt|$statedSquares|$valleysFt|$pipeBoots|$layersOff|$ridgeVent|$stories|$wallFlashingFt|$chimneys"

    companion object {
        fun parse(text: String): RoofPlan? {
            val p = text.trim().split("|")
            if (p.firstOrNull() != "roof") return null
            fun d(i: Int, def: Double) = p.getOrNull(i)?.toDoubleOrNull() ?: def
            return RoofPlan(d(1, 0.0), d(2, 0.0), d(3, 6.0), p.getOrNull(4) == "true", d(5, 1.0), d(6, 0.0), d(7, 0.0),
                p.getOrNull(8)?.toIntOrNull() ?: 2, p.getOrNull(9)?.toIntOrNull() ?: 1, p.getOrNull(10) != "false",
                p.getOrNull(11)?.toIntOrNull() ?: 1, d(12, 0.0), p.getOrNull(13)?.toIntOrNull() ?: 0).takeIf { it.isUsable }
        }
    }
}

object RoofPlanReader {
    fun read(lines: List<EstimateLineItemEntity>, scopeText: String = ""): RoofPlan? {
        val text = (scopeText + "\n" + lines.joinToString("\n") { it.itemName + ". " + it.verificationNote }).lowercase(Locale.US)
        if (!RoofChecker.isRoofJob(text)) return null
        val pitch = Regex("""\b(\d{1,2})\s*/\s*12\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 1.0..24.0 }
            ?: Regex("""\b(\d{1,2})\s*(?:in\s+12|:12)\s*pitch""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 6.0
        val foot = Regex("""\b(\d{2,3})\s*(?:-?\s*(?:ft|'))?\s*x\s*(\d{2,3})\s*(?:-?\s*(?:ft|'))?\s*(?:house|home|footprint|building|garage|roof|addition|ranch)\b""").find(text)
        val squares = Regex("""\b(\d{1,3}(?:\.\d+)?)\s+(?:roofing\s+)?squares?\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        if (foot == null && squares <= 0.0) return null
        val hip = Regex("""\bhip(?:ped)?\s+roof\b""").containsMatchIn(text)
        val layers = when {
            Regex("""\b(two|2)\s+layers?\b""").containsMatchIn(text) -> 2
            Regex("""\b(no tear[- ]?off)\b""").containsMatchIn(text) -> 0
            Regex("""\b(tear[- ]?off|remove existing|strip)\b""").containsMatchIn(text) -> 1
            Regex("""\b(overlay|roof over|layover)\b""").containsMatchIn(text) || JobGaps.nothingOldThere(text) -> 0
            else -> 1
        }
        val boots = Regex("""\b(\d)\s+(?:pipe\s+)?(?:boots?|vent pipes?|plumbing vents?|pipe flashings?)\b""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 2
        val valleys = Regex("""\b(\d{1,3})\s*(?:-?\s*(?:ft|lf|linear feet))\s+(?:of\s+)?valleys?\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val stories = when {
            Regex("""\b(three|3)[- ]stor(?:y|ey|ies)\b""").containsMatchIn(text) -> 3
            Regex("""\b(two|2)[- ]stor(?:y|ey|ies)\b""").containsMatchIn(text) -> 2
            else -> 1
        }
        val along = Regex("""\b(\d{1,3})\s*(?:ft|feet|lf|')\s+(?:of\s+)?(?:wall|step|side ?wall)\s+flashing\b""").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val chimneys = Regex("""\b(?:(two|2)\s+chimneys|(no)\s+chimneys?|chimneys?)\b""").find(text)?.let { if (it.groupValues[2].isNotEmpty()) 0 else if (it.groupValues[1].isNotEmpty()) 2 else 1 } ?: 0
        return RoofPlan(
            foot?.groupValues?.get(1)?.toDouble() ?: 0.0, foot?.groupValues?.get(2)?.toDouble() ?: 0.0,
            pitch, hip, 1.0, squares, valleys, boots, layers, stories = stories, wallFlashingFt = along, chimneys = chimneys, fromQuote = true
        ).takeIf { it.isUsable }
    }
}

object RoofTakeoff {
    object Rules {
        const val WASTE_GABLE = 1.10
        const val WASTE_HIP = 1.15
        const val BUNDLES_PER_SQ = 3
        const val UNDERLAYMENT_SQ_PER_ROLL = 10.0   // synthetic, 10 squares a roll
        const val ICE_WATER_SQFT_PER_ROLL = 200.0   // 3 ft x 66.7 ft
        const val ICE_WATER_COURSES = 1              // one 3-ft course at the eaves (2 in cold climates)
        const val DRIP_EDGE_FT = 10.0
        const val STARTER_LF_PER_BUNDLE = 105.0
        const val RIDGE_CAP_LF_PER_BUNDLE = 33.0
        const val SQ_PER_NAIL_BOX = 15.0             // a 7,200-count coil box
        const val RIDGE_VENT_PIECE_FT = 4.0
        // Craftsman's 2024 book has 1.33 hours a square for one layer and 2.00 for two; rounded up
        const val TEAR_OFF_HOURS = 1.5
        const val TEAR_OFF_NEXT_LAYER = 0.75
        const val SHINGLE_HOURS_PER_BUNDLE = 0.5
        const val CHIMNEY_HOURS = 4.0                // a starting number
    }

    /** Hours to strip the old roof, before anything for steep or high. */
    fun tearOffHours(squares: Double, layers: Int): Double = if (layers <= 0) 0.0 else squares * (Rules.TEAR_OFF_HOURS + (layers - 1) * Rules.TEAR_OFF_NEXT_LAYER)

    /** How much longer a steep or high roof takes, as a share. Starting numbers: nobody publishes a firm one. */
    fun slowerBy(plan: RoofPlan): Double = (when { plan.pitch < 8 -> 0.0; plan.pitch < 10 -> 0.25; plan.pitch <= 12 -> 0.50; else -> 0.75 }) +
        (when (plan.stories) { 0, 1 -> 0.0; 2 -> 0.15; else -> 0.30 })

    data class Takeoff(
        val areaSqFt: Double,
        val squares: Double,
        val bundles: Int,
        val underlaymentRolls: Int,
        val iceWaterRolls: Int,
        val dripEdgePieces: Int,
        val starterBundles: Int,
        val ridgeCapBundles: Int,
        val nailBoxes: Int,
        val ridgeVentPieces: Int,
        val eavesFt: Double,
        val rakesFt: Double,
        val ridgeFt: Double,
        val hipsFt: Double
    )

    fun compute(plan: RoofPlan): Takeoff {
        val factor = sqrt(1.0 + (plan.pitch / 12.0) * (plan.pitch / 12.0))
        val l = plan.lengthFt + 2 * plan.overhangFt
        val w = plan.widthFt + 2 * plan.overhangFt
        val fromFoot = plan.lengthFt > 0 && plan.widthFt > 0
        val area = if (plan.statedSquares > 0) plan.statedSquares * 100.0 else l * w * factor
        val eaves = if (!fromFoot) 0.0 else if (plan.hip) 2 * (l + w) else 2 * l
        val slope = w / 2 * factor
        val rakes = if (!fromFoot || plan.hip) 0.0 else 4 * slope
        val ridge = if (!fromFoot) 0.0 else if (plan.hip) (l - w).coerceAtLeast(0.0) else l
        // A hip runs from corner to ridge: plan length sqrt(2) * half width, then up the pitch
        val hipRun = sqrt(2.0) * w / 2
        val hips = if (fromFoot && plan.hip) 4 * sqrt(hipRun * hipRun + (w / 2 * plan.pitch / 12.0) * (w / 2 * plan.pitch / 12.0)) else 0.0
        val waste = if (plan.hip) Rules.WASTE_HIP else Rules.WASTE_GABLE
        val squares = area * waste / 100.0
        fun up(x: Double) = ceil(x - 1e-9).toInt()
        return Takeoff(
            areaSqFt = area,
            squares = squares,
            bundles = up(squares * Rules.BUNDLES_PER_SQ),
            underlaymentRolls = up(area / 100.0 / Rules.UNDERLAYMENT_SQ_PER_ROLL),
            iceWaterRolls = up((eaves * 3.0 * Rules.ICE_WATER_COURSES + plan.valleysFt * 3.0) / Rules.ICE_WATER_SQFT_PER_ROLL),
            dripEdgePieces = up((eaves + rakes) * 1.05 / Rules.DRIP_EDGE_FT),
            starterBundles = up((eaves + rakes) / Rules.STARTER_LF_PER_BUNDLE),
            ridgeCapBundles = up((ridge + hips) / Rules.RIDGE_CAP_LF_PER_BUNDLE),
            nailBoxes = up(squares / Rules.SQ_PER_NAIL_BOX).coerceAtLeast(1),
            ridgeVentPieces = if (plan.ridgeVent) up((ridge - 2.0).coerceAtLeast(0.0) / Rules.RIDGE_VENT_PIECE_FT) else 0,
            eavesFt = eaves, rakesFt = rakes, ridgeFt = ridge, hipsFt = hips
        )
    }
}

/** Checks a shingle roof job against its [RoofPlan]. Same result as the deck check; nothing is deleted. */
object RoofChecker {
    fun isRoofJob(text: String): Boolean = Regex("""\b(shingles?|re-?roof\w*|roof replacement|drip edge|ridge cap|ice and water)\b""").containsMatchIn(text.lowercase(Locale.US))

    fun check(lines: List<EstimateLineItemEntity>, clientName: String = "", priceBook: List<PriceBookItemEntity> = emptyList(), plan: RoofPlan? = null): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No roof plan: the quote gives no footprint or squares. Tap the roof plan to type it in, so the check can work out every part."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.ROOF)
        }
        val t = RoofTakeoff.compute(plan)
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun lc(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun n(v: Double) = DeckPlan.n(v)
        fun ensure(match: (EstimateLineItemEntity) -> Boolean, need: Number, name: String, unit: String, cost: Double, labor: Double, why: String,
                   perUnit: (EstimateLineItemEntity) -> Double = { 1.0 }, addQty: Double = need.toDouble()) {
            val m = lines.filter(match)
            DeckChecker.ensure(additions, updates, m, m.sumOf { it.qty * perUnit(it) }, need.toDouble(), name, "Roofing", unit, cost, labor, why,
                perUnit = perUnit, addQty = addQty, confidence = ConfidenceLevel.MEDIUM)
        }
        val isShingle = { l: EstimateLineItemEntity ->
            Regex("""\b(shingles?|architectural|dimensional|3-tab)\b""").containsMatchIn(lc(l)) &&
                !Regex("""\b(starter|ridge|hip|cap|nails?|tear|remov|labor|disposal)\b""").containsMatchIn(lc(l))
        }
        // Shingle lines may be counted in bundles or squares
        val perBundle = { l: EstimateLineItemEntity -> if (Regex("""\b(square|sq)\b""").containsMatchIn((l.unit + " " + l.itemName).lowercase(Locale.US)) && !l.unit.lowercase(Locale.US).startsWith("bundle")) 3.0 else 1.0 }
        val where = if (plan.statedSquares > 0) "${n(plan.statedSquares)} squares stated" else
            "${n(plan.lengthFt)}x${n(plan.widthFt)} ft + ${n(plan.overhangFt)} ft overhang at ${n(plan.pitch)}/12 = ${n(t.areaSqFt)} sq ft"
        ensure(isShingle, t.bundles, "Architectural Asphalt Shingles (bundle, 3 per square)", "bundle", 38.0, RoofTakeoff.Rules.SHINGLE_HOURS_PER_BUNDLE,
            "$where + ${if (plan.hip) "15" else "10"}% waste = ${n(t.squares)} squares, 3 bundles each.", perUnit = perBundle)
        ensure({ l -> lc(l).contains("underlayment") || lc(l).contains("felt") }, t.underlaymentRolls, "Synthetic Roof Underlayment (10 sq roll)", "roll", 95.0, 0.5,
            "Underlayment over ${n(t.areaSqFt)} sq ft: ${t.underlaymentRolls} rolls.")
        if (t.eavesFt > 0 || plan.valleysFt > 0) ensure({ l -> lc(l).contains("ice") && lc(l).contains("water") }, t.iceWaterRolls,
            "Ice and Water Shield (2 sq roll)", "roll", 120.0, 0.5, "One 3-ft course along ${n(t.eavesFt)} ft of eaves + valleys: ${t.iceWaterRolls} rolls.")
        if (t.eavesFt + t.rakesFt > 0) {
            ensure({ l -> lc(l).contains("drip edge") }, t.dripEdgePieces, "Aluminum Drip Edge 10-ft", "each", 9.0, 0.15,
                "Drip edge along ${n(t.eavesFt)} ft of eaves and ${n(t.rakesFt)} ft of rakes.")
            ensure({ l -> lc(l).contains("starter") }, t.starterBundles, "Shingle Starter Strip (bundle, ~105 ft)", "bundle", 45.0, 0.3,
                "Starter along eaves and rakes: ${t.starterBundles} bundles.")
        }
        if (t.ridgeFt + t.hipsFt > 0) ensure({ l -> lc(l).contains("ridge cap") || lc(l).contains("hip and ridge") || lc(l).contains("hip & ridge") }, t.ridgeCapBundles,
            "Hip and Ridge Cap Shingles (bundle, ~33 ft)", "bundle", 65.0, 0.4, "${n(t.ridgeFt + t.hipsFt)} ft of ridge and hips.")
        if (t.ridgeVentPieces > 0) ensure({ l -> lc(l).contains("ridge vent") }, t.ridgeVentPieces, "Shingle-Over Ridge Vent 4-ft", "each", 22.0, 0.2,
            "Ridge vent along the ridge, 1 ft short at each end: ${t.ridgeVentPieces} pieces.")
        ensure({ l -> lc(l).contains("nail") && (lc(l).contains("roof") || lc(l).contains("coil")) }, t.nailBoxes, "Roofing Coil Nails 1-1/4-in (7,200 count)", "box", 45.0, 0.0,
            "One box per ~15 squares.")
        if (plan.pipeBoots > 0) ensure({ l -> lc(l).contains("boot") || lc(l).contains("pipe flashing") || lc(l).contains("vent flashing") }, plan.pipeBoots,
            "Pipe Boot / Vent Flashing", "each", 18.0, 0.5, "${plan.pipeBoots} plumbing vents.")
        if (plan.layersOff > 0) {
            val off = lines.filter { JobGaps.isTearOff(it, "shingles") }
            val old = t.areaSqFt / 100.0
            if (off.isEmpty()) DeckChecker.ensure(additions, updates, emptyList(), 0.0, old, JobGaps.ROOF_TEAR_OFF, "Demo", "square", 0.0, RoofTakeoff.tearOffHours(1.0, plan.layersOff),
                "${n(old)} squares, ${plan.layersOff} layer${if (plan.layersOff > 1) "s" else ""} to take off. Dump fees go on their own line.")
            else JobGaps.shortTearOff(off, RoofTakeoff.tearOffHours(old, plan.layersOff))?.let { warnings += it }
            if (lines.none { lc(it).contains("dumpster") || lc(it).contains("disposal") || lc(it).contains("haul") }) warnings += "No dumpster or disposal line for the tear-off."
        }
        val isChimney = { l: EstimateLineItemEntity -> lc(l).contains("chimney") }
        val isWall = { l: EstimateLineItemEntity -> Regex("""\b(step|wall|apron|counter) ?flashing\b""").containsMatchIn(lc(l)) && !isChimney(l) }
        if (plan.chimneys > 0) ensure(isChimney, plan.chimneys, "Chimney Flashing Kit", "each", 120.0, RoofTakeoff.Rules.CHIMNEY_HOURS, "New flashing around ${plan.chimneys} chimney${if (plan.chimneys > 1) "s" else ""}.")
        if (plan.wallFlashingFt > 0) ensure(isWall, plan.wallFlashingFt, "Step Flashing along a wall (ln ft)", "ln ft", 3.5, 0.15, "${n(plan.wallFlashingFt)} ft where the roof runs along a wall.",
            perUnit = { l -> if (l.unit.lowercase(Locale.US) in listOf("ft", "lf", "ln ft")) 1.0 else DeckChecker.stockLengthFt(l.itemName) ?: 10.0 })
        if (plan.chimneys == 0 && plan.wallFlashingFt <= 0 && lines.none { isChimney(it) || isWall(it) })
            warnings += "Does the roof meet a wall or a chimney? If so, tap Change the roof and put it in, so the flashing gets counted."
        val slower = RoofTakeoff.slowerBy(plan)
        val extra = Math.round((t.bundles * RoofTakeoff.Rules.SHINGLE_HOURS_PER_BUNDLE + RoofTakeoff.tearOffHours(t.areaSqFt / 100.0, plan.layersOff)) * slower * 2) / 2.0
        if (extra >= 0.5) ensure({ l -> JobGaps.isHighWork(l.itemName) }, 1, "Labor: extra time for a steep or high roof", "each", 0.0, extra,
            "At ${n(plan.pitch)}/12${if (plan.stories > 1) " and ${plan.stories} stories up" else ""} the tear-off and shingles take about ${Math.round(slower * 100)}% longer.")
        if (lines.none { lc(it).contains("sheathing") || lc(it).contains("osb") || lc(it).contains("plywood") || lc(it).contains("decking") }) {
            warnings += "No allowance for rotten sheathing. Add a per-sheet price or list it as extra."
        }
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, roofPlan = plan, kind = CheckKind.ROOF)
    }
}
