package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.HoursCushion
import java.util.Locale
import kotlin.math.ceil

/** The basement egress windows on a job. [EgressChecker] works out everything they need besides the window itself. */
data class EgressPlan(
    val count: Int = 1,
    /** The house's foundation wall that gets cut is block; false = solid concrete, which takes longer. */
    val block: Boolean = false,
    /** False when there's already a hole the right size, so nothing gets cut. */
    val newOpening: Boolean = true,
    /** From the yard down to the bottom of the well. */
    val depthIn: Int = 60,
    val wellWidthIn: Int = 48,
    /** How far the well comes out from the wall. */
    val wellOutIn: Int = 36,
    /** Inside floor to the window sill; 0 = not known. */
    val sillIn: Int = 0,
    /** The well drains to the footing drain; false = into gravel. */
    val footingDrain: Boolean = true,
    /** A concrete cutter cuts the wall, not the crew. */
    val cutterHired: Boolean = false,
    /** Excavator with its operator and laborer, for a day. */
    val digPrice: Double = DIG_PRICE,
    /** One day to dig, another to backfill and tamp once the window is in. One if it all fits in a day, and a half-depth dig is a half day. */
    val digDays: Double = DIG_DAYS,
    /** Window size when the quote gives it; 0 = not known. */
    val windowWidthIn: Int = 0,
    val windowHeightIn: Int = 0,
    /** Phillip's plastic wells have steps built in (29 Dec 2026), so there's no ladder to buy. */
    val stepsBuiltIn: Boolean = true,
    val fromQuote: Boolean = false,
    /** What the quote didn't say, so the numbers above are guesses. */
    val guessed: List<String> = emptyList()
) {
    val isUsable: Boolean get() = count in 1..20 && depthIn in 12..144 && wellWidthIn in 12..144 && wellOutIn in 12..96 && digPrice.isFinite() && digPrice >= 0.0 && digDays in 0.5..20.0 && digDays * 2 % 1.0 == 0.0

    fun summary(): String = "$count egress window${if (count == 1) "" else "s"}, cutting a ${if (block) "block" else "solid concrete"} foundation wall, well $wellWidthIn in wide, $wellOutIn in out and $depthIn in deep" +
        (if (!newOpening) ", opening already there" else if (cutterHired) ", hired concrete cutter" else "") + (if (footingDrain) ", drains to the footing drain" else ", drains into gravel") + "."

    fun encode(): String = listOf("egress", count, block, newOpening, depthIn, wellWidthIn, wellOutIn, sillIn, footingDrain, cutterHired, digPrice, windowWidthIn, windowHeightIn, digDays, stepsBuiltIn).joinToString("|")

    companion object {
        /** What Phillip's excavator charges for a day, laborer included, and his 2 days for a standard egress (29 Dec 2026): better over than short. */
        const val DIG_PRICE = 1500.0
        const val DIG_DAYS = 2.0

        fun parse(text: String): EgressPlan? {
            val p = text.trim().split("|")
            if (p.size < 13 || p[0] != "egress") return null
            fun int(i: Int) = p[i].toIntOrNull()
            return EgressPlan(int(1) ?: return null, p[2] == "true", p[3] == "true", int(4) ?: return null, int(5) ?: return null, int(6) ?: return null, int(7) ?: 0,
                p[8] == "true", p[9] == "true", p[10].toDoubleOrNull() ?: DIG_PRICE, p.getOrNull(13)?.toDoubleOrNull() ?: DIG_DAYS, int(11) ?: 0, int(12) ?: 0, p.getOrNull(14) != "false").takeIf { it.isUsable }
        }
    }
}

object EgressPlanReader {
    private fun r(s: String) = Regex(s)
    private val ACCESSORY = r("""(?<!with )(?<!built-in )\b(covers?|ladders?|steps|liner|grates?|gravel|stone|drain\w*|permit|sealant|caulk|flashing|foam|trim|casing|buck|header|lintel|anchors?|topsoil|dirt|excavat\w*|dig\w*|saw|cut\w*|blinds?|curtains?|clean\w*|screen)\b""")
    private val EGRESS = r("""\b(egress(?! (?:door|stairs?|lights?|lighting|path))|escape window)\b""")
    private val WELL = r("""\b(?:window|egress) wells?\b""")
    private val NOT_THIS_JOB = r("""\b(no|not|isn't|doesn't|without|already|existing|has|have|meets?)\b""")

    private fun low(s: String) = s.lowercase(Locale.US)

    /** The line for the window, the well or both. A cover or a ladder on its own is not an egress job. */
    fun isUnit(line: EstimateLineItemEntity): Boolean = low(line.itemName).let { (EGRESS.containsMatchIn(it) || WELL.containsMatchIn(it)) && !ACCESSORY.containsMatchIn(it) }
    fun isWindow(line: EstimateLineItemEntity): Boolean = isUnit(line) && low(line.itemName).let { n -> r("""\bwindows?\b(?! wells?\b)""").containsMatchIn(n) || r("""\bcasement\b""").containsMatchIn(n) }
    fun isWell(line: EstimateLineItemEntity): Boolean = isUnit(line) && r("""\bwells?\b""").containsMatchIn(low(line.itemName))

    /** The quote has the window on it, or the notes say one is going in. */
    fun isEgressJob(lines: List<EstimateLineItemEntity>, notes: String): Boolean =
        lines.any { it.qty > 0.0 && isWindow(it) } || low(notes).split(r("""[.;,\n]""")).any { EGRESS.containsMatchIn(it) && !NOT_THIS_JOB.containsMatchIn(it) }

    /** Null when there's no egress window on the job. [digPrice] = the price saved last time. */
    fun read(lines: List<EstimateLineItemEntity>, notes: String, digPrice: Double = EgressPlan.DIG_PRICE): EgressPlan? {
        if (!isEgressJob(lines, notes)) return null
        val windows = lines.filter { isWindow(it) }
        // Only sentences about the egress, so a slab or a bathroom somewhere else doesn't answer for it
        val said = (low(notes).split(r("""[.;\n]""")) + lines.filter { low(it.itemName).let { n -> EGRESS.containsMatchIn(n) || WELL.containsMatchIn(n) } }.map { low(it.itemName + " " + it.verificationNote) })
            .filter { EGRESS.containsMatchIn(it) || WELL.containsMatchIn(it) }.joinToString("\n")
        val everything = low(notes)
        val block = r("""\b(cinder ?blocks?|concrete blocks?|cmu|block (?:wall|foundation|basement)|blocks?)\b""").containsMatchIn(said) || r("""\b(cinder ?block|cmu|block (?:wall|foundation|basement))\b""").containsMatchIn(everything)
        val poured = r("""\bpoured\b""").containsMatchIn(said) || r("""\bpoured (?:concrete |basement |foundation )?(?:wall|foundation|basement)\b""").containsMatchIn(everything)
        val depth = r("""\b(\d{1,3}(?:\.\d)?)\s*-?\s*(ft|feet|foot|'|in|inch|inches|")\.?\s*deep\b""").find(said)?.let { m ->
            val v = m.groupValues[1].toDouble()
            (if (m.groupValues[2].startsWith("f") || m.groupValues[2] == "'") v * 12 else v).toInt()
        }?.takeIf { it in 12..144 }
        val sill = r("""\bsill\b\D{0,25}(\d{2})\b""").find(said)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val size = windows.firstNotNullOfOrNull { r("""\b(\d{2})\s*-?\s*(?:in\.?|")?\s*x\s*(\d{2})\b""").find(low(it.itemName)) }
        val fromNotes = r("""\b(\d|two|three|four)\s+(?:new\s+|basement\s+)*egress\b""").find(everything)?.groupValues?.get(1)?.let { mapOf("two" to 2, "three" to 3, "four" to 4)[it] ?: it.toIntOrNull() }
        val onLines = windows.sumOf { it.qty }.takeIf { it.isFinite() }?.let { ceil(it).toInt() } ?: 0
        return EgressPlan(
            count = (if (onLines > 0) onLines else fromNotes ?: 1).coerceIn(1, 20),
            block = block && !poured,
            newOpening = !r("""\b(opening (?:is )?already|(?:existing|already) (?:an? )?(?:egress )?opening|replac\w+ (?:the |an? |existing |old )*egress)\b""").containsMatchIn(said),
            depthIn = depth ?: 60, sillIn = sill,
            footingDrain = !r("""\bno (?:footing |foundation )?drain""").containsMatchIn(everything),
            digPrice = digPrice,
            windowWidthIn = size?.groupValues?.get(1)?.toIntOrNull() ?: 0, windowHeightIn = size?.groupValues?.get(2)?.toIntOrNull() ?: 0,
            stepsBuiltIn = lines.none { isWell(it) && r("""\b(steel|metal|galvanized|corrugated)\b""").containsMatchIn(low(it.itemName)) },
            fromQuote = true,
            guessed = listOfNotNull("a solid concrete foundation wall".takeIf { !block && !poured }, "a well 60 in deep".takeIf { depth == null })
        )
    }
}

/**
 * What an egress window takes besides the window: the dig, the cut, the well, gravel, a drain, sealing and the rest.
 * Plain rules, no AI. It adds what's missing and raises hours that are too short for the work on the line; nothing is
 * deleted and prices already on the quote stay. Sizes come from IRC R310 (2018 and 2021 say the same on these).
 * Hours and prices are starting numbers, not measured from any crew.
 */
object EgressChecker {
    object Rules {
        const val CUT_HOURS_BLOCK = 8.0
        const val CUT_HOURS_POURED = 12.0
        const val SET_WINDOW_HOURS = 6.0
        const val SET_WELL_HOURS = 4.0
        /** The hole is dug this much bigger than the well: a foot each side, a foot and a half out front, a foot under. */
        const val DIG_SIDES_IN = 24
        const val DIG_OUT_IN = 18
        const val DIG_UNDER_IN = 12
        const val DIRT_SWELL = 1.25
        /** Gravel inside the well. */
        const val GRAVEL_IN_WELL_IN = 12
        const val TOPSOIL_IN = 6
        /** No footing drain to run to, so the gravel has to hold the water. */
        const val NO_DRAIN_EXTRA = 1.5
        /** One price this big for the window can have the dig and the parts in it. */
        const val ALL_IN_ONE = 3000.0

        const val MAX_SILL_IN = 44
        const val LADDER_PAST_IN = 44
        const val MIN_WELL_IN = 36
        const val MIN_WELL_SQFT = 9.0
        const val MIN_CLEAR_WIDTH_IN = 20
        const val MIN_CLEAR_HEIGHT_IN = 24
        const val MIN_CLEAR_SQFT_BELOW_GRADE = 5.0
    }

    /** Said in Check quote and before sending when the quote is missing egress work. [key] is what "It's right" saves. */
    data class Gap(val missing: List<String>, val shortHours: Boolean, val key: String)

    fun gapKey(estimateId: Long) = "egress:$estimateId"

    /** Null when nothing is missing, there's no egress window, or he already said the quote is right. */
    fun gap(result: DeckCheckResult, estimateId: Long, kept: Set<String>): Gap? =
        if (!result.hasFixes || gapKey(estimateId) in kept) null
        else Gap(result.additions.map { it.itemName.substringBefore(" (") }, result.updates.isNotEmpty(), gapKey(estimateId))

    /** Yards of dirt out and tons of gravel back in, for one window. */
    fun dirtCuYd(p: EgressPlan): Double = holeSqFt(p) * (p.depthIn + Rules.DIG_UNDER_IN) / 12.0 * Rules.DIRT_SWELL / 27.0
    fun gravelTons(p: EgressPlan): Double {
        val well = p.wellWidthIn * p.wellOutIn / 144.0
        val around = (holeSqFt(p) - well) * (p.depthIn + Rules.DIG_UNDER_IN - Rules.TOPSOIL_IN) / 12.0
        val inside = well * Rules.GRAVEL_IN_WELL_IN / 12.0
        return (around + inside) / 27.0 * ConcreteTakeoff.Rules.GRAVEL_TONS_PER_CUYD * (if (p.footingDrain) 1.0 else Rules.NO_DRAIN_EXTRA)
    }
    private fun holeSqFt(p: EgressPlan) = (p.wellWidthIn + Rules.DIG_SIDES_IN) * (p.wellOutIn + Rules.DIG_OUT_IN) / 144.0

    fun check(lines: List<EstimateLineItemEntity>, clientName: String = "", plan: EgressPlan? = null, cushion: HoursCushion = HoursCushion.NONE): DeckCheckResult {
        val warnings = mutableListOf<String>()
        DeckChecker.clientNameWarning(clientName)?.let { warnings += it }
        if (plan == null) {
            warnings += "No egress window on this quote or in the notes. If there is one, tap below to type it in."
            return DeckCheckResult(warnings = warnings, kind = CheckKind.EGRESS)
        }
        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()
        fun r(s: String) = Regex(s)
        fun name(l: EstimateLineItemEntity) = l.itemName.lowercase(Locale.US)
        fun all(l: EstimateLineItemEntity) = (l.itemName + " " + l.verificationNote).lowercase(Locale.US)
        fun n(v: Double) = EstimateCalculator.formatDecimal(v)
        val live = lines.filter { it.qty > 0.0 }
        val units = live.filter { EgressPlanReader.isUnit(it) }
        val parts = live - units.toSet()
        val about = r("""\b(egress|window wells?|wells?|basement windows?)\b""")
        val count = plan.count

        /** The window's own line says it has this in it: by name, or in the note when the price is big enough to be true. */
        fun inTheUnit(words: Regex) = units.any { words.containsMatchIn(name(it)) || (it.unitMaterialCost >= Rules.ALL_IN_ONE && words.containsMatchIn(all(it))) }

        fun need(words: Regex, qty: Double, item: String, unit: String, cost: Double, hoursEach: Double, why: String, anywhere: Boolean = false, perUnit: ((EstimateLineItemEntity) -> Double)? = null) {
            if (inTheUnit(words)) return
            val found = parts.filter { words.containsMatchIn(name(it)) && (anywhere || about.containsMatchIn(all(it)) || about.containsMatchIn(it.category.lowercase(Locale.US))) }
            // A size it can't read counts as enough
            if (found.isNotEmpty() && (perUnit == null || found.any { perUnit(it) <= 0.0 })) return
            DeckChecker.ensure(additions, updates, found, found.sumOf { it.qty * (perUnit?.invoke(it) ?: 1.0) }, qty, item, CATEGORY, unit, cost, hoursEach, why, perUnit = perUnit ?: { 1.0 })
        }

        // The window and the well, and whether the hours on them cover setting them and cutting the wall
        val window = units.filter { EgressPlanReader.isWindow(it) }.maxByOrNull { it.unitMaterialCost * it.qty + it.laborHours }
        val hasWell = units.any { EgressPlanReader.isWell(it) }
        val cutting = r("""\b(cut\w*|saw\w*|core|break\w* out)\b""")
        val cutHours = if (plan.block) Rules.CUT_HOURS_BLOCK else Rules.CUT_HOURS_POURED
        val wall = if (plan.block) "block foundation" else "solid concrete foundation"
        val cutLine = parts.any { cutting.containsMatchIn(name(it)) && r("""\b(egress|openings?|foundation|basement|concrete|wall)\b""").containsMatchIn(name(it)) && it.laborHours > 0.0 }
        var cutOnWindow = false
        if (window == null) {
            need(r("""$^"""), count.toDouble(), "Egress window, in-swing casement", "each", 950.0, Rules.SET_WINDOW_HOURS, "The notes call for an egress window and the quote has none.")
        } else {
            val setHours = count * (Rules.SET_WINDOW_HOURS + if (EgressPlanReader.isWell(window)) Rules.SET_WELL_HOURS else 0.0)
            cutOnWindow = plan.newOpening && !plan.cutterHired && !cutLine && (cutting.containsMatchIn(all(window)) || window.laborHours >= setHours + count * cutHours)
            val needs = setHours + if (cutOnWindow) count * cutHours else 0.0
            if (window.laborHours < needs - 0.01) {
                val why = "Setting the window" + (if (EgressPlanReader.isWell(window)) " and well" else "") + (if (cutOnWindow) " and cutting a $wall wall" else "") + " is about ${n(needs)} man-hours, without the digging."
                if (cushion.skips(window.id, window.laborHours)) warnings += "${window.itemName}: you set ${n(window.laborHours)} hours. $why"
                else updates += ProposedScopeQuantityUpdate(window.id, window.itemName, window.category, window.unit.ifBlank { "each" }, window.qty, window.qty, window.laborHours, needs, why)
            }
        }
        if (!hasWell) need(r("""$^"""), count.toDouble(), if (plan.stepsBuiltIn) "Egress well, plastic with built-in steps" else "Egress well, plastic", "each", 1700.0, Rules.SET_WELL_HOURS, "A sill below the yard needs a well at least 36 in out from the wall and 9 sq ft.")
        need(r("""\bcovers?\b"""), count.toDouble(), "Clear cover for egress well", "each", 125.0, 0.5, "Keeps rain, leaves and people out. It has to open from inside without a key or tool.")
        if (!plan.stepsBuiltIn && plan.depthIn > Rules.LADDER_PAST_IN) need(r("""\b(ladders?|steps|scapewel|terraced)\b"""), count.toDouble(), "Ladder for egress well", "each", 100.0, 0.5, "Code wants a fixed ladder or steps in a well deeper than 44 in. This one is ${plan.depthIn}.")

        // Dig, cut, and get rid of what comes out
        val dig = r("""\b(excavat\w*|dig|digging|backhoe|bobcat)\b""")
        val digIsIn = parts.any { dig.containsMatchIn(name(it)) } || units.any { it.unitMaterialCost >= Rules.ALL_IN_ONE && dig.containsMatchIn(all(it)) }
        // A quote bills whole numbers, so 1 1/2 days goes on as 3 half days
        val halves = plan.digDays % 1.0 != 0.0
        if (!digIsIn) additions += ProposedScopeAddition(
            category = CATEGORY, itemName = "Excavator with operator and laborer (egress dig and backfill)", qty = if (halves) plan.digDays * 2 else plan.digDays, unit = if (halves) "half day" else "day", wastePct = 0.0,
            unitMaterialCost = if (halves) plan.digPrice / 2 else plan.digPrice, laborHours = 0.0, confidence = ConfidenceLevel.MEDIUM, needsVerification = true,
            verificationNote = if (plan.digDays <= 1.0) "${if (halves) "A half day" else "One day"}: dig, backfill and tamp all in one trip." else "${n(plan.digDays)} days: dig first, then back to backfill and tamp once the window is in. Change it if it can all be done in one, or it's only a half-depth dig."
        )
        if (plan.newOpening) {
            if (plan.cutterHired) need(cutting, count.toDouble(), "Concrete cutter to cut the egress opening", "each", if (plan.block) 1000.0 else 1500.0, 1.0, "Hired out, $wall wall. A rough number until you have the cutter's price.")
            else if (cutLine || cutOnWindow) need(r("""\b(saw|blades?)\b"""), 1.0, "Wall saw and diamond blade rental for egress opening", "each", 250.0, 0.0, "The hours to cut are on the quote, the saw isn't.")
            else need(cutting, count.toDouble(), "Cut the egress opening (with saw and diamond blade rental)", "each", 250.0, cutHours, "Cutting a $wall wall and getting the pieces out is about ${n(cutHours)} man-hours each.")
            need(r("""\b(headers?|lintels?)\b"""), count.toDouble(), "Header or steel lintel over egress opening", "each", 120.0, 2.0, "Carries what's above the new hole. A bigger opening may need an engineer.")
        }
        val yards = ceil(dirtCuYd(plan) * count - 1e-9)
        need(r("""\b(dirt|soil|spoils?)\b(?!.*\bpatch)"""), yards, "Dirt and cut wall removal from the egress dig", "cu yd", 25.0, 0.25, "Gravel goes back in, so the dirt has to go: about ${n(yards)} cu yd. Take this off if the excavator hauls it.")

        // Gravel and drain
        val tons = ceil(gravelTons(plan) * count - 1e-9)
        val slab = live.any { r("""\b(slab|driveway|patio|sidewalk|gravel base)\b""").containsMatchIn(name(it)) }
        need(r("""\b(gravel|pea stone|crushed stone|clean stone|#57)\b"""), tons, "Clean gravel for egress well, bottom and backfill", "ton", 45.0, 0.0,
            "12 in inside each well and all around it up to 6 in below the yard: about ${n(tons)} tons. The excavator puts it in.", anywhere = !slab, perUnit = { l ->
                when (l.unit.trim().lowercase(Locale.US)) {
                    "ton", "tons" -> 1.0
                    "cu yd", "yd", "yard", "yards" -> ConcreteTakeoff.Rules.GRAVEL_TONS_PER_CUYD
                    "cu ft" -> ConcreteTakeoff.Rules.GRAVEL_TONS_PER_CUYD / 27.0
                    "bag", "bags" -> 0.025
                    else -> 0.0
                }
            })
        need(r("""\bdrain\w*\b"""), count.toDouble(), "Egress well drain, 4-in pipe, grate and filter fabric", "each", 150.0, 3.0,
            if (plan.footingDrain) "Runs from the bottom of the well to the footing drain." else "Runs down into the extra gravel.")

        // Setting it so it stays put and stays dry
        val boards = count * 3.0
        need(r("""\b(bucks?|pressure[- ]treated|treated)\b"""), boards, "Pressure-treated 2x10x8 buck for egress window", "board", 18.0, 0.5, "Frames the cut opening, 3 boards each.")
        need(r("""\b(flashing|foam)\b"""), count.toDouble(), "Flashing tape, drip cap and foam for egress window", "each", 70.0, 1.0, "Keeps water out where the window meets the wall.")
        need(r("""\b(sealants?|caulk|waterproof\w*)\b"""), count * 3.0, "Masonry sealant for egress window and well", "tube", 9.0, 0.15, "Around the buck, the window and where the well meets the wall.")
        need(r("""\b(anchors?|wedge bolts?|tapcons?|concrete screws?)\b"""), count.toDouble(), "Concrete anchors and washers for egress well and buck", "box", 35.0, 0.0, "Holds the well and the buck to the wall.")
        need(r("""\b(trim|casing|jamb|drywall return)\b"""), count.toDouble(), "Inside jamb, sill and trim for egress window", "each", 90.0, 3.0, "A basement wall is thick, so the inside has to be boxed out and trimmed.")
        need(r("""\b(topsoil|seed|yard|grading|sod)\b"""), count.toDouble(), "Topsoil and seed around egress well", "each", 60.0, 1.0, "Puts the yard back, sloped away from the house.")
        need(r("""\bpermits?\b"""), 1.0, "Egress window permit", "each", 350.0, 0.0, "Often \$200 to \$500. Ask the township or county.", anywhere = true)

        // What only he can check
        if (plan.guessed.isNotEmpty()) warnings += "The quote doesn't say, so this is figured for ${plan.guessed.joinToString(" and ")}. Tap \"Change the egress window\" if that's wrong."
        if (plan.wellOutIn < Rules.MIN_WELL_IN || plan.wellWidthIn < Rules.MIN_WELL_IN || plan.wellWidthIn * plan.wellOutIn / 144.0 < Rules.MIN_WELL_SQFT)
            warnings += "A ${plan.wellWidthIn} x ${plan.wellOutIn} in well is too small. Code wants at least 36 in each way and 9 sq ft."
        if (plan.sillIn > Rules.MAX_SILL_IN) warnings += "The sill is ${plan.sillIn} in off the floor. Code wants 44 in or less."
        val w = plan.windowWidthIn
        val h = plan.windowHeightIn
        warnings += if (w > 0 && h > 0 && (w < Rules.MIN_CLEAR_WIDTH_IN || h < Rules.MIN_CLEAR_HEIGHT_IN || w * h / 144.0 < Rules.MIN_CLEAR_SQFT_BELOW_GRADE))
            "A $w x $h in window is too small to be an egress. It has to open to at least 20 in wide, 24 in high and 5.7 sq ft."
        else "Check the window's label: it has to open to at least 20 in wide, 24 in high and 5.7 sq ft" + (if (plan.sillIn == 0) ", with the sill 44 in or less off the finished floor." else ".")
        if (!plan.footingDrain) warnings += "No footing drain: ask the inspector if draining into gravel is OK there."
        warnings += "Call 811 before digging."
        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, egressPlan = plan, kind = CheckKind.EGRESS)
    }

    private const val CATEGORY = "Egress window"
}
