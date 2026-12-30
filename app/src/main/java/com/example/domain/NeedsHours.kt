package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import java.util.Locale

/**
 * Materials that take real time to put in: paint, floors, tile, doors, windows, concrete, siding, insulation, cabinets,
 * tubs and the like. With no man-hours on one, the quote asks before it goes out. The hours come from
 * the contractor's Price Book or what they type; [StartingHours] is offered when there's neither.
 */
object NeedsHours {
    private fun r(s: String) = Regex(s)

    /** Electric, hard HVAC and boilers are other people's trades (Phillip, 30 Dec 2026), so nothing is asked about them. */
    private val NOT_OURS = r("""\b(electric(?:al|ian)?|hvac|boilers?|furnaces?|heat pumps?|air handlers?|condensers?|mini[- ]?splits?|duct ?work)\b""")
    fun isOthersTrade(category: String, itemName: String): Boolean =
        low(category).let { "electric" in it || "hvac" in it } || NOT_OURS.containsMatchIn(low(itemName).replace(NOT_THE_TRADE, " "))
    /** An electric water heater is still plumbing, and a furnace filter door is still a door. */
    private val NOT_THE_TRADE = r("""\belectric(?=\s+(?:tankless\s+)?(?:water heater|range|stove|dryer|fireplace))""")

    /** Priced as a whole by somebody else, so the hours are theirs. */
    private val SUB = r("""\b(sub|subs|subcontract\w*|allowance|by others)\b""")
    private val COUNTED_ELSEWHERE = r("""\b((?:joint|drywall|drywall paper) (?:joint )?tape|thin-?\s?set|(?:un)?sanded grout|tile (?:grout|mortar|adhesive))\b""")
    /** Its time is in setting the tile, or in the mud. */
    fun countedElsewhere(itemName: String): Boolean = COUNTED_ELSEWHERE.containsMatchIn(low(itemName))
    fun isSub(itemName: String): Boolean = SUB.containsMatchIn(low(itemName))
    /** Used up or put on along with something else. */
    private val SMALL_PARTS = r(
        """\b(screws?|nails?|staples?|brads?|bolts?|washers?|anchors?|blades?|bits?|adhesive|glue|caulk|sealant|sealer tape|tape|foam|shims?|spacers?|""" +
            """thin-?\s?set|mortar|grout|flashing|lockset|handleset|deadbolt|knobs?|levers?|hinges?|pulls?|strike|stops?|sweeps?|weather ?strip\w*|bags?|""" +
            """rollers?|brush\w*|trays?|drop ?cloths?|rental|delivery|fees?|short load|cleaner|chemicals?|supplies|wax ring|supply lines?|filler strips?|touch[- ]?up)\b"""
    )

    private val FEE = r("""\b(fees?|delivery|rental)\b""")
    /** A charge, not something to install. */
    fun isFee(itemName: String): Boolean = FEE.containsMatchIn(low(itemName))

    private val LIQUID = setOf("gal", "gallon", "gallons", "quart", "qt", "bucket", "can", "pail")
    private val MEASURED = setOf("sq ft", "sqft", "sf", "sq yd", "ln ft", "lf", "ft")
    private val PAINT = r("""\b((?:re)?paint(?:ing)?|primer|stain|enamel|polyurethane|varnish|deck sealer)\b""")
    private val GALLONS = r("""\b(\d+(?:\.\d+)?\s*-?\s*gal(?:lons?)?|quart)\b""")
    private val FLOOR = r("""\b(flooring|lvp|lvt|vinyl plank|sheet vinyl|laminate|hardwood|engineered wood|planks?|carpet)\b""")
    private val TILE = r("""\b(tiles?|porcelain|ceramic|mosaic|backsplash)\b""")
    private val CONCRETE = r("""\b(ready[- ]?mix|concrete)\b""")
    private val POURED_UNITS = setOf("cu yd", "yd", "yard", "yards")
    /** Goes with a floor, a counter or a door, but isn't one. */
    private val NOT_THE_FLOOR = r("""\b(pads?|padding|underlayment|tack ?strips?|transitions?|reducers?|thresholds?|t-?mold\w*|ceiling tiles?|samples?|siding|counter ?tops?|cabinets?|doors?)\b""")

    /** Whole things that get set or hung, by name. */
    private val SET_IN_PLACE = listOf(
        r("""\b(doors?|bi-?folds?|patio sliders?|windows?|skylights?)\b"""),
        r("""\b(siding|soffit|fascia|insulation|batts?|gutters?|downspouts?)\b"""),
        r("""\b(cabinets?|counter ?tops?|vanit(?:y|ies)|islands?)\b"""),
        r("""\b(bath ?tubs?|tubs?|showers?|surrounds?|toilets?|sinks?|faucets?|water heaters?|dishwashers?|range hoods?|garbage disposals?|sump pumps?|hose bibbs?)\b"""),
        r("""\b(pex|copper pipe|pvc pipe|drain pipe|supply pipe)\b"""),
        r("""\b(crown|chair rail|wainscot\w*|beadboard|shiplap|stair treads?|handrails?|railings?)\b""")
    )
    /** A part named after the thing it goes on. */
    private val ONLY_A_PART = r(
        """\b((?:door|window|tub|shower|sink|vanity|cabinet|gutter|insulation|siding|toilet|faucet|pex|pipe)\s+(?:trim|casing|hardware|closers?|wells?|film|screens?|blinds?|shades?|drains?|""" +
            """curtains?|rods?|heads?|jambs?|hangers?|brackets?|supports?|fittings?|guards?|corners?|starters?|seats?|flanges?|connectors?|clamps?|rings?|elbows?|liners?)|(?:door|sill|drip) pans?|j-?channel|house ?wrap)\b"""
    )

    private fun low(s: String) = s.trim().lowercase(Locale.US)

    /** True when this can't go in without somebody's time, whatever hours the line has now. */
    fun takesTime(category: String, unit: String, itemName: String): Boolean {
        val name = low(itemName)
        val u = low(unit)
        if (isOthersTrade(category, itemName) || SUB.containsMatchIn(name) || TaxRules.isNonTaxableName(name)) return false
        if (CONCRETE.containsMatchIn(name) && (u in POURED_UNITS || u in MEASURED) && !SMALL_PARTS.containsMatchIn(name)) return true
        if (PAINT.containsMatchIn(name) && !SMALL_PARTS.containsMatchIn(name) && (u in LIQUID || u in MEASURED || GALLONS.containsMatchIn(name))) return true
        if (SMALL_PARTS.containsMatchIn(name)) return false
        if ((FLOOR.containsMatchIn(name) || TILE.containsMatchIn(name)) && !NOT_THE_FLOOR.containsMatchIn(name)) return true
        return !ONLY_A_PART.containsMatchIn(name) && SET_IN_PLACE.any { it.containsMatchIn(name) }
    }

    /** The Price Book item whose hours fit this line: its own number, else the same name; never a lookalike, and never another unit. */
    fun bookItem(itemName: String, unit: String, sku: String?, priceBook: List<PriceBookItemEntity>): PriceBookItemEntity? {
        PriceBookMatcher.findByNumber(sku, priceBook)?.let { return it.takeIf { b -> hasOwnHours(b) && sameUnit(b.unit, unit) } }
        val name = PriceBookMatcher.normalize(itemName).ifBlank { return null }
        return priceBook.firstOrNull { hasOwnHours(it) && sameUnit(it.unit, unit) && PriceBookMatcher.normalize(it.itemName) == name && DoorHand.mayMatch(itemName, it) }
    }

    /** Lines whose hours in a check cover more than the board: digging, plumbing up, bolting, cutting. */
    private val MORE_THAN_THE_BOARD = r("""\b(posts?|stringers?|headers?)\b""")

    /**
     * The parts a check wants to add, at the Price Book's hours when it has its own, and a starting number for work that
     * would go on at zero. A hired-out dig and the rest of an egress keep theirs.
     */
    fun withBookHours(result: DeckCheckResult, priceBook: List<PriceBookItemEntity>): DeckCheckResult =
        if (result.kind == CheckKind.EGRESS || result.additions.isEmpty()) result
        else result.copy(additions = result.additions.map { a ->
            fun at(each: Double, note: String) = a.copy(laborHours = Math.round(each * a.qty * 100) / 100.0, verificationNote = "${a.verificationNote} $note".trim())
            val book = bookItem(a.itemName, a.unit, a.matchedSkuCode, priceBook)
            when {
                book != null -> at(book.defaultLaborHrs, "Hours from your Price Book.").takeUnless { it.laborHours < a.laborHours && MORE_THAN_THE_BOARD.containsMatchIn(low(a.itemName)) } ?: a
                a.laborHours > 0.0 || !(takesTime(a.category, a.unit, a.itemName) || "joint compound" in low(a.itemName)) -> a
                else -> StartingHours.perUnit(a.unit, a.itemName)?.let { at(it, StartingHours.NOTE) } ?: a
            }
        })

    /** Hours the contractor set, not the app's own general number. */
    fun hasOwnHours(item: PriceBookItemEntity): Boolean =
        item.defaultLaborHrs > 0.0 && !LaborDefaults.isEstimate(item) && StarterPriceBook.NEVER_CHECKED !in item.sourceNote

    fun sameUnit(a: String, b: String): Boolean = plainUnit(a) == plainUnit(b)
    private fun plainUnit(u: String) = when (val x = low(u)) { "gallon", "gallons" -> "gal"; "sqft", "sf" -> "sq ft"; "lf", "ft" -> "ln ft"; "ea" -> "each"; else -> x }
}
