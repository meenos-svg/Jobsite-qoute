package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * Things a job uses up that are easy to leave off the bid (Phillip, 30 Dec 2026): saw blades on anything that cuts wood,
 * Sawzall blades on anything with demolition, and trash bags on almost every job. Also a hired cleaner for the end of
 * the job ([HouseCleaning]), which is only offered and never counted as missing. Plain word rules, no AI, and nothing goes on without a tap.
 */
object JobSupplies {
    /** Amounts and prices are starting numbers for a line with no match in the Price Book. Store prices seen in Nov and Dec 2026. */
    object Rules {
        const val SAW_BLADE_PRICE = 20.0
        const val SAWZALL_PRICE = 25.0
        const val BAGS_PRICE = 20.0
        const val WOOD_PIECES_PER_BLADE = 50.0
        const val DEMO_HOURS_PER_PACK = 16.0
        const val JOB_HOURS_PER_BAG_BOX = 80.0
        const val MOST = 5
    }

    enum class Kind(val label: String) { SAW("Saw blades"), SAWZALL("Sawzall blades"), BAGS("Trash bags") }

    /** Something the quote doesn't have. [line] goes on if he taps Add, and [key] is what "Not on this job" saves. */
    data class Need(val kind: Kind, val line: EstimateLineItemEntity, val why: String, val key: String)

    /** [hasCleaner] = one is on the quote already. [cleaning] = where the cleaning hours start from. */
    data class Result(val missing: List<Need> = emptyList(), val hasCleaner: Boolean = false, val cleaning: HouseCleaning.Job = HouseCleaning.Job())

    private fun r(s: String) = Regex(s)
    private fun low(s: String) = s.lowercase(Locale.US)

    private val SAWZALL_BLADES = r("""\b(saw[sz]?[- ]?all|recip\w*)\b.*\bblades?\b|\bblades?\b.*\b(saw[sz]?[- ]?all|recip\w*)\b|\b(demo|demolition)( saw)? blades?\b""")
    private val SAWZALL_PHRASE = r("""\b(saw[sz]?[- ]?all|recip\w*|demo|demolition)( saw)?( demo| demolition)? blades?\b""")
    private val BLADES = r("""\bblades?\b""")
    /** Blades that don't cut wood, and tools sold with one. */
    private val OTHER_BLADES = r("""\b(diamond|masonry|concrete|tile|metal|abrasive|utility|razor|knife|scraper|putty|oscillating|multi-?tool|jab|hack ?saw|fan|rental)\b""")
    private val BAGS = r("""\b(trash|garbage|contractors?|debris|demo|demolition|refuse|rubbish|clean-?up) bags?\b|\bbags? for (trash|debris|garbage)\b""")

    private val WOOD = r("""(?<![\dx/.-])(1 ?x ?(2|3|4|5|6|8|10|12)|2 ?x ?(2|3|4|6|8|10|12)|4 ?x ?[46]|6 ?x ?6)(?!\d)|""" +
        """\b(lumber|plywood|osb|sheathing|subfloor\w*|studs?|joists?|rafters?|stringers?|deck(ing)? boards?|decking|fence (pickets?|rails?|posts?|panels?)|pickets?|""" +
        """baseboards?|base ?trim|casings?|(crown|base|shoe|door|window)? ?mou?ldings?|quarter round|trim boards?|wood trim|window trim|door trim|door jambs?|bucks?|stair treads?|handrails?|""" +
        """hardwood|laminate floor\w*|engineered wood|paneling|wainscot\w*|bead ?board|butcher block|shelving|wood siding|wood fence|smart ?side|framing|frame (the |a |new |basement |interior |exterior )*walls?|build (a |the |new )*(deck|stairs|porch|fence))\b""")
    /** Named after wood, but nothing gets cut with a wood blade. */
    private val NOT_WOOD = r("""\b(hangers?|screws?|nails?|bolts?|fasteners?|staples?|brads?|anchors?|brackets?|connectors?|ties|caps?|post bases?|tape|paint\w*|primer|stain\w*|sealer|sealant|caulk\w*|filler|glue|adhesive|cleaner|""" +
        """heaters?|steel|metal|aluminum|vinyl|pvc|tiles?|drywall|sheetrock|gypsum|concrete|insulation|lights?|finders?|sand(ing)?|refinish\w*)\b""")

    private val DEMO = r("""\b(demo|demolition|demolish\w*|tear(ing)?[- ]?(out|off|up|down)|rip(ping)?[- ]?(out|up|off)|gut(ting)?|(remove|removing|removal of) (the |all )*(old|existing|damaged|rotted|rotten))\b|\bremoval\b""")
    /** Hauling things away, or work somebody else does, isn't demolition. */
    private val NOT_DEMO = r("""\b(dumpsters?|dump|roll[- ]?offs?|landfill|dirt|soil|snow|trash|debris|junk|trees?|stumps?|stains?|wallpaper|paint|mold|mildew)\b""")
    private val NOT_OURS = r("""\b(no|not|isn't|without|already|done|others?|owners?|homeowners?|customers?)\b""")

    /** Blades and bags: bought for the job, never the tear-out or the dump itself, whatever words are in the name. */
    fun isSupply(name: String): Boolean = low(name).let { BLADES.containsMatchIn(it) || BAGS.containsMatchIn(it) }

    fun matches(kind: Kind, name: String): Boolean {
        val n = low(name)
        return when (kind) {
            Kind.SAWZALL -> SAWZALL_BLADES.containsMatchIn(n)
            // "Saw blades and Sawzall blades" on one line is both
            Kind.SAW -> SAWZALL_PHRASE.replace(n, " ").let { BLADES.containsMatchIn(it) && !OTHER_BLADES.containsMatchIn(it) && !r("""\b(saw[sz]?[- ]?all|recip\w*)\b""").containsMatchIn(it) }
            Kind.BAGS -> BAGS.containsMatchIn(n)
        }
    }

    fun isDemo(line: EstimateLineItemEntity): Boolean {
        val n = low(line.itemName)
        if (isSupply(n)) return false
        if (r("""\b(demo|demolition|demolish\w*|tear[- ]?(out|off)|rip[- ]?out)\b""").containsMatchIn(n)) return true
        return !NOT_DEMO.containsMatchIn(n) && (DEMO.containsMatchIn(n) || low(line.category.trim()) in setOf("demo", "demolition"))
    }

    fun cutsWood(line: EstimateLineItemEntity): Boolean {
        val n = low(line.itemName)
        return !isSupply(n) && !isDemo(line) && WOOD.containsMatchIn(n) && !NOT_WOOD.containsMatchIn(n)
    }

    private fun demoInNotes(notes: String) = low(notes).split(r("""[.;,\n]""")).any { DEMO.containsMatchIn(it) && !NOT_DEMO.containsMatchIn(it) && !NOT_OURS.containsMatchIn(it) }

    /** Rough count of boards and sheets, so a deck gets more blades than a door casing. */
    private fun pieces(line: EstimateLineItemEntity): Double = when (low(line.unit.trim())) {
        "ln ft", "lf", "ft" -> line.qty / 8.0
        "sq ft", "sqft", "sf" -> line.qty / 16.0
        else -> line.qty
    }

    private fun amount(v: Double) = if (v.isFinite()) ceil(v - 1e-9).coerceIn(1.0, Rules.MOST.toDouble()) else 1.0

    fun keepKey(estimateId: Long, kind: Kind) = "supply:$estimateId:${kind.name}"

    /** [kept] = the [keepKey]s he said don't go on this job. [notes] = the title and what he typed about the job. */
    fun check(lines: List<EstimateLineItemEntity>, notes: String, priceBook: List<PriceBookItemEntity>, estimateId: Long, kept: Set<String> = emptySet()): Result {
        val live = lines.filter { it.qty > 0.0 && it.itemName.isNotBlank() }
        if (live.isEmpty()) return Result()
        val wood = live.filter(::cutsWood)
        val demo = live.filter(::isDemo)
        fun hours(l: List<EstimateLineItemEntity>) = l.sumOf { it.laborHours.takeIf { h -> h.isFinite() && h > 0.0 } ?: 0.0 }

        fun need(kind: Kind, qty: Double, name: String, unit: String, price: Double, why: String): Need? {
            val key = keepKey(estimateId, kind)
            if (key in kept || live.any { matches(kind, it.itemName) }) return null
            // His own item, price and number beat a starting price
            val own = priceBook.filter { it.unitCost > 0.0 && matches(kind, it.itemName) }.maxByOrNull { it.lastUpdated }
            return Need(kind, EstimateLineItemEntity(
                estimateId = estimateId, category = "General", itemName = own?.itemName ?: name, qty = qty, unit = own?.unit ?: unit, wastePct = 0.0,
                unitMaterialCost = own?.unitCost ?: price, laborHours = 0.0, confidence = (if (own != null) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM).wireValue,
                needsVerification = own == null, verificationNote = if (own == null) "Starting price, not from your Price Book. Check it." else "", matchedSkuCode = own?.lowes_item_number
            ), why, key)
        }
        return Result(
            missing = listOfNotNull(
                if (wood.isEmpty()) null else need(Kind.SAW, amount(wood.sumOf(::pieces) / Rules.WOOD_PIECES_PER_BLADE), "Circular saw blade, 7-1/4 in", "each", Rules.SAW_BLADE_PRICE, "This job cuts wood."),
                if (demo.isEmpty() && !demoInNotes(notes)) null else need(Kind.SAWZALL, amount(hours(demo) / Rules.DEMO_HOURS_PER_PACK), "Sawzall blades, 9 in, 5 pack", "pack", Rules.SAWZALL_PRICE, "This job has demolition."),
                need(Kind.BAGS, amount(hours(live) / Rules.JOB_HOURS_PER_BAG_BOX), "Contractor trash bags, 42 gal, box of 20", "box", Rules.BAGS_PRICE, "Almost every job needs them.")
            ),
            hasCleaner = live.any { HouseCleaning.isCleaner(it.itemName) },
            cleaning = HouseCleaning.read(live, notes)
        )
    }
}
