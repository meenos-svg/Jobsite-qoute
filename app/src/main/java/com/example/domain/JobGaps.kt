package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil

/**
 * Parts and man-hours that go with what's on a quote but aren't on it: the wax ring for a toilet, posts for a fence,
 * hangers for gutters, taking the old one out, and on every job the setup, the driving and a permit. It looks at every
 * trade at once, where Check quote's trade checks each look at one. Electric, hard HVAC and boilers are left out: they're
 * not this contractor's trades. Plain word rules, no AI, and nothing goes on without a tap.
 *
 * Prices and hours are starting numbers unless the Price Book has the same item. They run a little high on purpose.
 */
object JobGaps {
    enum class Trade(val label: String) {
        BATH("Bath"), KITCHEN("Kitchen"), PLUMBING("Plumbing"), TILE("Tile"), FRAMING("Framing"), DRYWALL("Drywall"), PAINT("Painting"), OPENINGS("Doors and windows"), TRIM("Trim"),
        INSULATION("Insulation"), SIDING("Siding"), ROOF("Roof"), FENCE("Fence"), GUTTERS("Gutters"), CONCRETE("Concrete"), JOB("The whole job")
    }

    /** Something missing. [line] goes on with Add; null when only the contractor knows which one. [key] is what "Not on this job" saves. */
    data class Need(val trade: Trade, val label: String, val why: String, val line: EstimateLineItemEntity?, val key: String)

    const val SIDING_TEAR_OFF = "Tear off old siding"
    const val ROOF_TEAR_OFF = "Tear off old shingles"
    private const val TAKE_OUT = "Tear out old "
    private const val DRIVE = "Labor: drive time and store runs"
    private const val SETUP = "Set up, protect the house and pack up each day"

    private fun r(s: String) = Regex(s)
    private fun low(s: String) = s.trim().lowercase(Locale.US)
    private infix fun Regex.on(name: String) = containsMatchIn(low(name))

    private val HIGH = r("""\b(extra time for (?:a |the )?(?:steep|high)|scaffold\w*|staging|high work|steep (?:roof|charge))\b""")
    fun isHighWork(name: String) = HIGH on name
    private val HAS_DRIVE = r("""\b(drive time|driving|travel|mileage|store runs?|trip charge|material (?:run|pick ?up))\b""")
    private val HAS_SETUP = r("""\b(set ?-?up|mobiliz\w*|site prep(?:aration)?|protect(?:ion)? (?:the )?(?:house|floors?|home|site|work)|floor protection|daily clean-?up)\b""")
    private val PREP = r("""^\s*(?:labor: )?(prep|dig and level|open and patch|test the)\b""")
    /** Hours for getting ready or getting there. They don't pay for putting in the materials next to them. */
    fun isSideWork(name: String) = isHighWork(name) || HAS_DRIVE on name || HAS_SETUP on name || PREP on name

    /** Things that get torn out, so a line that names one isn't taken for the tear-out of another. */
    private val THINGS = mapOf(
        "toilet" to r("""\btoilets?\b"""), "tub" to r("""\b(tubs?|bath ?tubs?|showers?|surround)\b"""), "vanity" to r("""\bvanit(y|ies)\b"""),
        "cabinets" to r("""\b(cabinets?|cabinetry)\b"""), "water heater" to r("""\bwater heater\b"""), "doors" to r("""\bdoors?\b"""), "windows" to r("""\bwindows?\b"""),
        "fence" to r("""\bfenc\w*\b"""), "gutters" to r("""\bgutters?\b"""), "siding" to r("""\bsiding\b"""), "shingles" to r("""\b(shingles?|roof\w*)\b"""),
        "tile" to r("""\btiles?\b"""), "floor" to r("""\b(floor\w*|carpet|vinyl|lvp|hardwood|laminate)\b"""), "drywall" to r("""\b(drywall|plaster|paneling|ceilings?|walls?)\b"""),
        "trim" to r("""\b(trim|baseboards?|casings?)\b"""), "deck" to r("""\b(deck\w*|porch)\b"""), "concrete" to r("""\b(concrete|slab|patio|driveway)\b""")
    )
    /** A room gutted takes these with it. */
    private val GUTTED = mapOf(
        r("""\bbath(?:room)?s?\b""") to setOf("toilet", "tub", "vanity", "tile"), r("""\bkitchens?\b""") to setOf("cabinets", "tile"),
        r("""\b(gut|whole house|everything|interior)\b""") to setOf("toilet", "tub", "vanity", "cabinets", "tile", "doors", "drywall", "floor", "trim")
    )

    /** The tear-out line takes this out: it names it, names the room it's in, or names nothing at all. */
    fun isTearOff(line: EstimateLineItemEntity, thing: String): Boolean {
        if (!JobSupplies.isDemo(line)) return false
        val named = THINGS.filterValues { it on line.itemName }.keys
        val rooms = GUTTED.filterKeys { it on line.itemName }.values
        return thing in named || rooms.any { thing in it } || (named.isEmpty() && rooms.isEmpty())
    }

    /** A line this check put on for something other than a floor, so it doesn't answer for the old floor too. */
    fun isOtherTearOut(name: String): Boolean = name.trim().let { it == SIDING_TEAR_OFF || it == ROOF_TEAR_OFF || it.startsWith(TAKE_OUT) } && !(THINGS.getValue("floor") on name)

    /** Said when the tear-off is on the quote with well under the usual hours. */
    fun shortTearOff(lines: List<EstimateLineItemEntity>, usual: Double): String? {
        val has = lines.sumOf { it.laborHours.takeIf { h -> h.isFinite() && h > 0.0 } ?: 0.0 }
        return if (has <= 0.0 || has >= usual * 0.6) null
        else "The tear-off has ${DeckPlan.n(has)} man-hours. For this size about ${Math.round(usual)} is usual, a starting number."
    }

    private val NOTHING_OLD = r("""\b(new construction|new build|new house|new home|new addition|(?:demo|demolition|tear[- ]?out) (?:is |was |'s )?(?:already )?(?:done|by (?:the )?(?:owner|others|homeowner|customer)))\b""")
    /** The notes say there's nothing to tear out, or that somebody else does it. */
    fun nothingOldThere(notes: String): Boolean = NOTHING_OLD on notes

    /** The sink itself, not what hooks it up. */
    private const val SINK = """\bsinks?\b(?!\s+(?:faucets?|hook\w*|drains?|clips?|p-?traps?|strainers?|supply|valves?))"""

    // What's on the quote
    private val TOILET = r("""\btoilets?\b""")
    private val TOILET_PART = r("""\b(seats?|flanges?|handles?|paper|repair|supply|bolts?|flappers?|wax|kits?|auger|fill valve)\b""")
    private val TUB = r("""\b(bath ?tubs?|tubs?|shower (?:pan|base|kit|unit|stall)|walk-?in shower|showers?)\b""")
    private val TUB_PART = r("""\b(valves?|faucets?|drains?|doors?|rods?|curtains?|heads?|arms?|caulk|tiles?|niches?|glass|grab|trim|surrounds?|spouts?|overflow|liners?|refinish\w*|reglaz\w*|membrane|waterproof\w*|walls?|hot)\b""")
    private val VANITY = r("""\bvanit(y|ies)\b""")
    private val VANITY_PART = r("""\b(lights?|mirrors?|tops? only|faucets?|hardware|kits?)\b""")
    private val CABINET = r("""\b(cabinets?|cabinetry)\b""")
    private val CABINET_PART = r("""\b(hardware|pulls?|knobs?|hinges?|doors?|paint\w*|refinish\w*|refac\w*|lights?|lighting|crown|trim|fillers?|screws?|shims?|medicine|vanity|linen|garage|bath\w*|toe ?kicks?)\b""")
    private val COUNTER = r("""\b(counter ?tops?|counters?|granite|quartz|butcher ?block)\b""")
    private val KITCHEN_SINK = r("""\b(kitchen|undermount|farmhouse|drop-?in|double[- ]bowl|single[- ]bowl|stainless)\b.*\bsinks?\b""")
    private val SINK_PART = r("""\b(faucets?|strainers?|drains?|kits?|clips?|supply|p-?traps?|grids?)\b""")
    private val HEATER = r("""\bwater heaters?\b""")
    private val HEATER_PART = r("""\b(pans?|kits?|stands?|blankets?|elements?|valves?|connectors?|straps?|lines?|flush)\b""")
    private val PIPE = r("""\bpex\b|\b(copper|cpvc|pvc|abs|drain|water|supply|waste) (?:pipes?|lines?|tubing)\b|\bre-?pip(?:e|ing)\b""")
    private val PIPE_PART = r("""\b(fittings?|clamps?|rings?|elbows?|tees?|couplings?|hangers?|cutters?|tools?|cement|primer|insulation|crimp\w*|toilet|faucet|sink|conduit|corner|trim|kits?)\b""")
    private val TILE = r("""\b(tiles?|porcelain|ceramic|mosaic|backsplash)\b""")
    private val TILE_PART = r("""\b(ceiling tiles?|carpet tiles?|vinyl|thin-?\s?set|mortar|grout|spacers?|trim|edg\w*|schluter|backer\w*|cement board|saws?|blades?|cleaners?|sealers?|sinks?|adhesive|toilets?|tubs?(?! (?:surround|wall))|underlayment|membrane)\b""")
    private val WET = r("""\b(showers?|tubs?|surround|bath(?:room)? walls?)\b""")
    private val DRYWALL = r("""\b(drywall|sheet ?rock|gypsum|greenboard|wallboard)\b""")
    private val DRYWALL_PART = r("""\b(tape|mud|compound|screws?|nails?|bead|patch\w*|repair\w*|anchors?|saws?|knife|lift|primer|paint\w*|sand\w*|finish\w*|hoists?|insulation|adhesive)\b""")
    private val PAINT = r("""\b((?:re)?paint(?:ing)?|stain(?:ing)?)\b""")
    private val PAINT_PART = r("""\b(trim paint|rollers?|brush\w*|trays?|tape|caulk|paintable|cloths?|supplies|sundries|stainless|remover|thinner|strainers?|sprayer|rental|primed|stain[- ](?:block\w*|resist\w*))\b""")
    private val DOOR = r("""\b(doors?|bi-?folds?|patio sliders?)\b""")
    private val WINDOW = r("""\bwindows?\b""")
    private val OPENING_PART = r("""\b(trim|casings?|hardware|locksets?|handles?\w*|knobs?|levers?|hinges?|closers?|wells?|film|screens?|blinds?|shades?|jambs?|pans?|shims?|kits?|foam|tape|paint\w*|caulk|sealant|nails?|screws?|""" +
        """egress|cabinets?|garage|showers?|glass|stops?|sweeps?|weather\w*|thresholds?|flashing|drip|headers?|bucks?|storm|openings?|strike|mini|air conditioners?|cleaning)\b""")
    /** Doors that come without a knob. Bifolds and sliders have their own pulls. */
    private val OWN_HANDLE = r("""\b(bi-?folds?|sliders?|sliding|patio|pocket|barn|with (?:knob|lockset|handle)\w*)\b""")
    private val DOOR_KNOB = r("""^(?!.*\b(?:cabinet|drawer|shower)\b).*\b(?:locksets?|handlesets?|knobs?|levers?|deadbolts?|door (?:hardware|handles?)|(?:passage|privacy|entry) (?:sets?|locks?))\b""")
    private val STUDS = r("""\bstuds?\b|\b(?:frame|framing)\b.*\b(?:walls?|partitions?)\b|\bpartition walls?\b""")
    private val STUDS_PART = r("""\b(steel|metal|finders?|nails?|screws?|shoes?|guards?|plates?|deck|insulation|drywall|anchors?|bolts?)\b""")
    private val ON_CONCRETE = r("""\b(basements?|slab|garage|concrete (?:floors?|sub-?floors?))\b""")
    private val FRAMING_NAILS = r("""^(?!.*\b(?:drywall|cabinet|brads?|finish\w*|roof\w*|siding|concrete|deck board)\b).*(?:\b(?:framing (?:nails?|screws?)|1[026]d|construction screws?|structural screws?)\b|""" +
        """(?<![\d/.] ?)(?:2[- ]1/2|2\.5|3|3[- ]1/[248]|3\.25|3\.5)\s*-?\s*(?:in\b|").*\b(?:nails?|screws?)\b|\b(?:nails?|screws?)\b.*(?<![\d/.] ?)(?:2[- ]1/2|2\.5|3|3[- ]1/[248]|3\.25|3\.5)\s*-?\s*(?:in\b|"))""")
    private val CONCRETE_ANCHORS = r("""\b(tapcons?|(?:concrete|masonry) (?:\w+ )?(?:screws?|anchors?|nails?)|wedge anchors?|sleeve anchors?|anchor bolts?|ramset|powder[- ]actuated|hammer drive)\b""")
    private val TRIM = r("""\b(crown|baseboards?|base ?trim|base ?mou?lding|casings?|chair rails?|wainscot\w*|bead ?board|mou?ldings?|quarter round|shoe mou?ld\w*|trim boards?|(?:door|window|wood|mdf|pine) trim)\b""")
    private val TRIM_PART = r("""\b(nails?|brads?|paint\w*|caulk|adhesive|glue|heaters?|corners?|tiles?|vinyl|exterior|siding|transition|t-?mou?ld\w*|cabinets?|counter\w*|drip|filler|frieze|pvc)\b""")
    private val INSULATION = r("""\b(insulation|insulate|batts?|blown[- ]in|cellulose)\b""")
    private val INSULATION_PART = r("""\b(pipes?|water heater|supports?|hangers?|wires?|foam (?:board|can|sealant)|rigid|duct\w*|staples?|blower|baffles?|vapor|sound|tape|wrap)\b""")
    private val FENCE = r("""\bfenc(?:e|es|ing)\b|\bfence (?:panels?|pickets?)\b|\bdog-?ear pickets?\b""")
    private val FENCE_PART = r("""\b(posts?|rails?|screws?|nails?|staples?|caps?|gates?|hinges?|latch\w*|stain\w*|paint\w*|concrete|brackets?|ties|stretcher|bands?|repair\w*|permit|silt|temporary|tension|hardware)\b""")
    private val GUTTER = r("""\bgutters?\b""")
    private val GUTTER_PART = r("""\b(hangers?|brackets?|guards?|screens?|sealant|elbows?|end caps?|outlets?|corners?|mit(?:er|re)s?|clean\w*|connectors?|screws?|spikes?|kits?|straps?|splash|downspouts?)\b""")
    private val SIDING = r("""\b(siding|clapboard|hardie ?plank)\b""")
    private val SIDING_PART = r("""\b(nails?|screws?|trim|starters?|corners?|j-?channel|wrap|caulk|sealant|sealer|paint\w*|patch\w*|repair\w*|flashing|sheathing|wash\w*|blocks?|vents?|extra time)\b""")
    private val SHINGLES = r("""\b((?:asphalt|architectural|dimensional|3-tab|roof(?:ing)?|laminated?)\b.*\bshingles?|shingles?|re-?roof\w*)\b""")
    private val SHINGLES_PART = r("""\b(starters?|ridge|hip|cap|nails?|vents?|repair\w*|patch\w*|siding|cedar|extra time|flashing)\b""")
    private val POURED = r("""\b(ready[- ]?mix|concrete|slab|sidewalk|driveway|patio)\b""")
    private val POURED_PART = r("""\b(bags?|lb|mesh|rebar|forms?|sealers?|blocks?|pavers?|cutter|saws?|anchors?|screws?|fees?|short load|pump|delivery|doors?|furniture|repair\w*|patch\w*|stain\w*|paint\w*|footings?|board|blades?)\b""")

    private val MOVES_NOTHING = r("""\b(paint\w*|stain\w*|primer|carpet|floor\w*|lvp|laminate|hardwood|vinyl plank|tiles?|trim|baseboards?|casings?|crown|mou?ld\w*|caulk\w*|clean\w*|drywall|sheet ?rock|gypsum|joint|sand\w*|patch\w*|""" +
        """thin-?\s?set|grout|underlayment|transition|rollers?|brush\w*|tape|cloths?|nails?|screws?|blades?|bags?|dump\w*|haul\w*|fillers?|supplies|cabinets?|counter\w*|toilets?|vanit\w*|faucets?|set up|prep|labor: drive|gutters?|downspouts?|quarter round|tear|demo\w*)\b""")

    fun key(estimateId: Long, id: String) = "gap:$estimateId:$id"

    private val AREA = setOf("sq ft", "sqft", "sf")
    private val LENGTH = setOf("ln ft", "lf", "ft")
    private const val MOST = 500.0

    /**
     * What's missing, by trade. [notes] = the title and what was typed about the job. [soon] = names a trade check on the
     * same screen already wants to add. [kept] = the [key]s already said not to be on this job. Time and material jobs
     * bill setup and driving as they happen, so [timeAndMaterial] leaves those out.
     */
    fun check(
        lines: List<EstimateLineItemEntity>, notes: String, priceBook: List<PriceBookItemEntity>, estimateId: Long,
        kept: Set<String> = emptySet(), soon: List<String> = emptyList(), timeAndMaterial: Boolean = false
    ): List<Need> {
        val live = lines.filter { it.qty > 0.0 && it.qty.isFinite() && it.itemName.isNotBlank() }
        val work = live.filter { !JobSupplies.isDemo(it) && !JobSupplies.isSupply(it.itemName) && !NeedsHours.isOthersTrade(it.category, it.itemName) && !NeedsHours.isSub(it.itemName) && !HouseCleaning.isCleaner(it.itemName) && !isSideWork(it.itemName) }
        if (work.isEmpty()) return emptyList()
        val names = live.map { it.itemName } + soon
        val nothingOld = nothingOldThere(notes)
        val out = mutableListOf<Need>()

        fun on(what: Regex, part: Regex) = work.filter { what on it.itemName && !(part on it.itemName) }
        fun List<EstimateLineItemEntity>.names(re: Regex) = any { re on it.itemName }
        fun area(l: List<EstimateLineItemEntity>) = l.filter { low(it.unit) in AREA }.sumOf { it.qty }
        /** Whole things on these lines. One by the foot counts as one. */
        fun count(l: List<EstimateLineItemEntity>) = l.sumOf { if (low(it.unit) in AREA + LENGTH) 1.0 else ceil(it.qty) }.coerceIn(1.0, 100.0)
        fun feet(l: List<EstimateLineItemEntity>, piece: Double) = l.sumOf { if (low(it.unit) in LENGTH) it.qty else if (low(it.unit) in AREA) 0.0 else it.qty * (DeckChecker.stockLengthFt(it.itemName) ?: piece) }

        fun ask(trade: Trade, id: String, has: Regex, label: String, why: String, line: EstimateLineItemEntity? = null) {
            if (key(estimateId, id) in kept || names.any { has on it } || out.any { it.key == key(estimateId, id) }) return
            out += Need(trade, label, why, line, key(estimateId, id))
        }
        fun need(trade: Trade, id: String, has: Regex, name: String, category: String, qty: Double, unit: String, price: Double, hoursEach: Double, why: String) {
            val q = ceil(qty - 1e-9).coerceIn(1.0, MOST)
            val own = PriceBookMatcher.normalize(name).let { n -> priceBook.firstOrNull { it.unitCost > 0.0 && NeedsHours.sameUnit(it.unit, unit) && PriceBookMatcher.normalize(it.itemName) == n } }
            val hours = own?.takeIf { NeedsHours.hasOwnHours(it) }?.defaultLaborHrs ?: hoursEach
            ask(trade, id, has, name.removePrefix("Labor: ").replaceFirstChar { it.uppercase() }, why, EstimateLineItemEntity(
                estimateId = estimateId, category = category, itemName = name, qty = q, unit = unit, wastePct = 0.0, unitMaterialCost = own?.unitCost ?: price,
                laborHours = Math.round(hours * q * 100) / 100.0, confidence = (if (own != null) ConfidenceLevel.HIGH else ConfidenceLevel.MEDIUM).wireValue, needsVerification = own == null,
                verificationNote = if (own == null) "Starting numbers, not from your Price Book. Check them." else "", matchedSkuCode = own?.lowes_item_number
            ))
        }
        fun tearOut(trade: Trade, thing: String, name: String, qty: Double, unit: String, hoursEach: Double, extra: String = "") {
            if (nothingOld || live.any { isTearOff(it, thing) } || soon.any { it == name }) return
            need(trade, "out-$thing", r("""(?!)"""), name, "Demo", qty, unit, 0.0, hoursEach, "Taking out the old ${if (thing == "tub") "tub or shower" else thing} takes time too.$extra")
        }

        // Bath
        val toilets = on(TOILET, TOILET_PART)
        val tubs = on(TUB, TUB_PART)
        val vanities = on(VANITY, VANITY_PART)
        if (toilets.isNotEmpty()) {
            val n = count(toilets)
            need(Trade.BATH, "wax", r("""\bwax ring|\btoilet (install\w* )?kit|\btoilet bolts"""), "Toilet install kit: wax ring, bolts and supply line", "Plumbing", n, "each", 22.0, 0.0, "Each toilet needs one.")
            tearOut(Trade.BATH, "toilet", "Tear out old toilet", n, "each", 0.75)
        }
        if (tubs.isNotEmpty()) {
            val n = count(tubs)
            need(Trade.BATH, "tub-valve", r("""\b(tub|shower|mixing|pressure|diverter)\b.*\b(valves?|faucets?|trim)\b"""), "Tub and shower valve with trim", "Plumbing", n, "each", 180.0, 3.0, "The tub or shower needs a valve and trim.")
            need(Trade.BATH, "tub-drain", r("""\b(tub|shower|bath)\b.*\b(drains?|overflow)\b|\bwaste and overflow\b"""), "Tub or shower drain and overflow kit", "Plumbing", n, "each", 60.0, 1.5, "It has to be hooked up to the drain.")
            if (tubs.none { r("""\b(kit|unit|stall|with walls|one[- ]piece)\b""") on it.itemName })
                need(Trade.BATH, "tub-walls", r("""\b(surrounds?|(?:tub|shower) walls?|wall panels?|tiles?|one[- ]piece|shower kit)\b"""), "Tub and shower wall surround", "Bath & Shower", n, "each", 400.0, 6.0, "Nothing on the quote covers the walls around it. Skip this if they stay.")
            tearOut(Trade.BATH, "tub", "Tear out old tub or shower", n, "each", 5.0)
        }
        if (vanities.isNotEmpty()) {
            val n = count(vanities)
            need(Trade.BATH, "vanity-faucet", r("""^(?!.*\b(?:kitchen|tub|shower)\b).*\bfaucets?\b"""), "Bathroom sink faucet", "Plumbing", n, "each", 90.0, 1.5, "The vanity needs a faucet.")
            if (vanities.none { r("""\b(top|sink)\b""") on it.itemName }) ask(Trade.BATH, "vanity-top", r("""\b(vanity|cultured)\b.*\b(tops?|counter\w*)\b|$SINK"""), "Vanity top and sink", "The vanity line doesn't say it comes with a top. Add the one you're using.")
            need(Trade.BATH, "vanity-drain", r("""^(?!.*\b(?:kitchen|toilet)\b).*\b(?:p-?traps?|drain kit|supply lines?)\b"""), "Bathroom sink hookup kit: P-trap and supply lines", "Plumbing", n, "each", 35.0, 1.0, "To hook up the sink.")
            tearOut(Trade.BATH, "vanity", "Tear out old vanity", n, "each", 1.5)
        }
        if (toilets.isNotEmpty() || tubs.isNotEmpty() || vanities.isNotEmpty())
            need(Trade.BATH, "bath-caulk", r("""\b(silicone|caulk\w*|sealant)\b"""), "Kitchen and bath silicone caulk", "Bath & Shower", listOf(toilets, tubs, vanities).count { it.isNotEmpty() }.toDouble(), "tube", 9.0, 0.25, "To seal around what goes in.")

        // Kitchen
        val cabinets = on(CABINET, CABINET_PART)
        val counters = on(COUNTER, r("""\b(vanity|bath\w*|laminate trim|end ?caps?|brackets?|supports?|sealers?|refinish\w*)\b"""))
        val sinks = on(KITCHEN_SINK, SINK_PART)
        if (cabinets.isNotEmpty()) {
            val n = cabinets.sumOf { if (low(it.unit) in LENGTH) ceil(it.qty / 3.0) else ceil(it.qty) }.coerceIn(1.0, 60.0)
            need(Trade.KITCHEN, "cab-screws", r("""\bcabinet\b.*\b(screws?|shims?|install\w* kit)\b"""), "Cabinet install kit: cabinet screws and shims", "Cabinets", n / 12.0, "each", 25.0, 0.0, "One for about 12 cabinets.")
            need(Trade.KITCHEN, "cab-filler", r("""\b(fillers?|toe ?kicks?)\b"""), "Cabinet filler strips and toe kick", "Cabinets", n / 4.0, "each", 30.0, 0.5, "For the gaps at the walls and along the floor.")
            need(Trade.KITCHEN, "cab-pulls", r("""\b(pulls?|knobs?|cabinet hardware)\b"""), "Cabinet pulls or knobs", "Cabinets", n * 2, "each", 5.0, 0.1, "About 2 for each cabinet.")
            ask(Trade.KITCHEN, "counter", COUNTER, "Countertop", "New cabinets, and no countertop on the quote. Add the one you're using, or say it's not on this job.")
            tearOut(Trade.KITCHEN, "cabinets", "Tear out old cabinets", n, "each", 0.5)
        }
        if (sinks.isNotEmpty() || counters.isNotEmpty()) {
            if (sinks.isEmpty()) ask(Trade.KITCHEN, "sink", r(SINK), "Sink, or taking the old one out and putting it back", "A new countertop means the sink comes out and goes back in.")
            need(Trade.KITCHEN, "kitchen-faucet", r("""^(?!.*\b(?:bath\w*|vanity|lav\w*|tub|shower)\b).*\bfaucets?\b"""), "Kitchen faucet", "Plumbing", 1.0, "each", 160.0, 1.5, "The sink needs a faucet. Skip it if the old one goes back.")
            need(Trade.KITCHEN, "kitchen-drain", r("""^(?!.*\b(?:bath\w*|vanity)\b).*\b(?:strainers?|p-?traps?|drain kit)\b"""), "Kitchen sink hookup kit: strainer, P-trap and supply lines", "Plumbing", 1.0, "each", 50.0, 1.5, "To hook the sink back up.")
        }

        // Plumbing
        val heaters = on(HEATER, HEATER_PART)
        val pipes = on(PIPE, PIPE_PART)
        val hookups = count(toilets).takeIf { toilets.isNotEmpty() }.orZero() + 2 * (count(vanities).takeIf { vanities.isNotEmpty() }.orZero() + if (sinks.isNotEmpty()) count(sinks) else 0.0)
        if (hookups > 0) need(Trade.PLUMBING, "shutoffs", r("""\b(shut-?offs?|stop valves?|angle stops?|supply valves?)\b"""), "Shutoff valves", "Plumbing", hookups, "each", 14.0, 0.5, "Old ones often leak once they're turned. One for a toilet, two for a sink.")
        if (heaters.isNotEmpty()) {
            val n = count(heaters)
            need(Trade.PLUMBING, "heater-kit", r("""\b(water heater|flex\w*|dielectric)\b.*\b(kits?|connectors?|lines?|unions?)\b"""), "Water heater hookup kit: connectors, valve and drain tube", "Plumbing", n, "each", 70.0, 1.0, "To hook up the water heater.")
            need(Trade.PLUMBING, "heater-pan", r("""\b(drain|heater)\b.*\bpans?\b"""), "Water heater drain pan", "Plumbing", n, "each", 30.0, 0.25, "Catches a leak. Often required when it's over finished space.")
            tearOut(Trade.PLUMBING, "water heater", "Tear out old water heater", n, "each", 1.5, " That covers draining it and carrying it out.")
        }
        if (pipes.isNotEmpty()) {
            val runs = ceil(feet(pipes, 10.0) / 50.0).coerceIn(1.0, 20.0)
            need(Trade.PLUMBING, "fittings", r("""\b(fittings?|elbows?|couplings?|crimp|clamps?)\b"""), "Pipe fittings, clamps and hangers", "Plumbing", runs, "each", 45.0, 1.0, "About one lot for every 50 ft of pipe.")
            need(Trade.PLUMBING, "leak-test", r("""\b(leak|pressure) test|\btest the\b|\bleaks\b"""), "Labor: test the pipes for leaks", "Plumbing", 1.0, "each", 0.0, 1.0, "Before the walls get closed up.")
            need(Trade.PLUMBING, "open-walls", r("""\b(open\w* (?:and patch|walls?)|access (?:hole|panel)s?|drywall|patch\w*|sheet ?rock)\b"""), "Labor: open and patch walls for the pipes", "Drywall", runs, "each", 20.0, 3.0, "New pipe usually means opening a wall. Skip it if the walls are open.")
        }

        // Tile
        val tile = on(TILE, TILE_PART)
        if (tile.isNotEmpty()) {
            val sq = area(tile).takeIf { it > 0 } ?: 50.0
            need(Trade.TILE, "thinset", r("""\b(thin-?\s?set|mortar|mastic|tile adhesive)\b"""), "Modified Thinset Mortar (50-lb bag)", "Flooring", sq / 50.0, "bag", 25.0, 0.0, "One bag for about 50 sq ft.")
            need(Trade.TILE, "grout", r("""\bgrout\b"""), "Sanded Grout (25-lb bag)", "Flooring", sq / 100.0, "bag", 20.0, 0.0, "One bag for about 100 sq ft.")
            val wet = tile.filter { WET on it.itemName }.ifEmpty { if (tubs.isNotEmpty()) tile.filter { r("""\bwall\b""") on it.itemName } else emptyList() }
            if (wet.isNotEmpty()) {
                val w = area(wet).takeIf { it > 0 } ?: 80.0
                need(Trade.TILE, "wet-board", r("""\b(backer\w*|cement board|durock|hardie ?backer|foam board|kerdi|goboard)\b"""), "1/2-in Cement Backer Board 3x5", "Tile", w * 1.1 / 15.0, "sheet", 14.0, 0.5, "Behind tile where it gets wet.")
                need(Trade.TILE, "waterproof", r("""\b(waterproof\w*|redgard|membrane|kerdi|goboard)\b"""), "Tile waterproofing membrane (1-gal)", "Tile", w / 50.0, "each", 60.0, 1.5, "Two coats behind tile where it gets wet.")
            }
        }

        // Framing
        val studs = on(STUDS, STUDS_PART)
        if (studs.isNotEmpty()) {
            // Studs at 16 in, less the extra ones at corners and doors
            val pieces = studs.filter { low(it.unit) !in AREA + LENGTH && r("""\bstuds?\b""") on it.itemName }.sumOf { it.qty }
            val ft = (studs.filter { low(it.unit) in LENGTH }.sumOf { it.qty } + pieces * 0.8).takeIf { it > 0 } ?: 12.0
            need(Trade.FRAMING, "framing-nails", FRAMING_NAILS, "3-in framing nails or screws (5-lb box)", "Fasteners", (pieces / 80.0).coerceAtLeast(1.0), "box", 30.0, 0.0, "Long enough to go through a 2x4 and hold. One box for about 80 studs.")
            if (ON_CONCRETE on notes || names.any { ON_CONCRETE on it }) {
                need(Trade.FRAMING, "treated-plate", r("""\b(pressure[- ]?treated|treated|pt)\b"""), "2x4x8 Pressure-treated bottom plate", "Framing", ft / 8.0, "board", 8.0, 0.2,
                    "Wood sitting on concrete has to be treated. Figured for about ${Math.round(ft)} ft of wall from the studs on the quote, so set it to your wall.")
                need(Trade.FRAMING, "concrete-anchors", CONCRETE_ANCHORS, "Concrete screws for the bottom plate, 1/4 x 2-3/4-in with bit (box)", "Fasteners", ft / 100.0, "box", 30.0, 1.0, "One about every 2 ft to hold the bottom plate to the slab.")
            }
        }

        // Drywall and paint
        val board = on(DRYWALL, DRYWALL_PART)
        if (board.isNotEmpty()) {
            val sq = area(board) + board.filter { low(it.unit) !in AREA + LENGTH }.sumOf { it.qty * 32.0 }
            need(Trade.DRYWALL, "finish", r("""\b(joint compound|mud(?:ding)?|tap(?:e|ing) .*drywall|drywall .*(?:tape|finish\w*)|joint tape|skim|finish\w* .*drywall)\b"""), "All-Purpose Joint Compound (4.5-gal bucket)", "Drywall", sq / 450.0, "bucket", 20.0, 8.0,
                "The board needs taping, three coats and sanding. The hours here cover that, about 450 sq ft to a bucket.")
            need(Trade.DRYWALL, "tape", r("""\b(joint|drywall|paper|mesh)\b.*\btape\b"""), "Drywall Paper Joint Tape (500-ft roll)", "Drywall", sq / 1200.0, "roll", 6.0, 0.0, "One roll for about 1,200 sq ft.")
            need(Trade.DRYWALL, "drywall-screws", r("""\bdrywall\b.*\bscrews?\b|\bscrews?\b.*\bdrywall\b"""), "1-5/8-in Coarse Thread Drywall Screws (5-lb box)", "Fasteners", sq / 1000.0, "box", 30.0, 0.0, "To hang it.")
        }
        val paint = on(PAINT, PAINT_PART)
        if (paint.isNotEmpty()) {
            val hours = paint.sumOf { it.laborHours.takeIf { h -> h.isFinite() && h > 0 } ?: 0.0 }
            need(Trade.PAINT, "paint-prep", r("""\b(prep\w*|patch\w*|sand\w*|mask\w*|scrap\w*)\b"""), "Prep for paint: patch, sand, mask and cover", "Painting", 1.0, "each", 0.0, Math.round((hours * 0.25).coerceIn(1.0, 40.0) * 2) / 2.0, "About a quarter of the painting hours. Skip it if your paint hours already cover it.")
            need(Trade.PAINT, "paint-supplies", r("""\b(rollers?|brush\w*|drop ?cloths?|paint\w* supplies|sundries|painter'?s tape)\b"""), "Paint supplies: rollers, brushes, tape and plastic", "Painting", (hours / 24.0).coerceIn(1.0, 10.0), "each", 40.0, 0.0, "Used up on every paint job.")
        }

        // Doors and windows
        fun openings(what: Regex) = on(what, OPENING_PART).filter { low(it.unit) !in AREA + LENGTH }
        openings(DOOR).takeIf { it.isNotEmpty() }?.let { tearOut(Trade.OPENINGS, "doors", "Tear out old doors", count(it), "each", 0.75) }
        openings(DOOR).filterNot { OWN_HANDLE on it.itemName }.takeIf { it.isNotEmpty() }?.let { doors ->
            val outside = r("""\b(exterior|entry|front|steel|fiberglass)\b""")
            val (entry, inside) = doors.partition { outside on it.itemName }
            if (inside.isNotEmpty()) need(Trade.OPENINGS, "knobs", DOOR_KNOB, "Interior door knob, passage or privacy", "Hardware", count(inside), "each", 25.0, 0.5, "One for each door. Bedrooms and baths take the kind that locks.")
            if (entry.isNotEmpty()) need(Trade.OPENINGS, "entry-sets", DOOR_KNOB, "Entry door lockset with deadbolt", "Hardware", count(entry), "each", 110.0, 1.0, "One for each outside door.")
        }
        openings(WINDOW).takeIf { it.isNotEmpty() }?.let { tearOut(Trade.OPENINGS, "windows", "Tear out old windows", count(it), "each", 1.0) }

        // Trim
        val trim = on(TRIM, TRIM_PART)
        if (trim.isNotEmpty()) {
            val ft = feet(trim, 8.0).coerceAtLeast(8.0)
            need(Trade.TRIM, "trim-nails", r("""\b(brads?|finish(?:ing)? nails?|trim nails?|pin nails?)\b"""), "Finish nails for trim", "Fasteners", ft / 800.0, "box", 15.0, 0.0, "To put the trim up.")
            need(Trade.TRIM, "trim-filler", r("""\b(caulk\w*|wood filler|putty)\b"""), "Caulk and wood filler for trim", "Trim", ft / 100.0, "tube", 7.0, 0.5, "To fill the nail holes and gaps, a tube for about 100 ft.")
            if (paint.isEmpty() && trim.none { r("""\b(pre-?finished|stained)\b""") on it.itemName })
                need(Trade.TRIM, "trim-paint", r("""\b(paint(?:ing)?|stain|polyurethane|pre-?finished)\b"""), "Interior Trim Paint Semi-Gloss (1-gal)", "Painting", ft / 400.0, "gallon", 38.0, 4.0, "Two coats, a gallon for about 400 ft. Skip it if the customer paints.")
        }

        // Insulation
        val batts = on(INSULATION, INSULATION_PART)
        if (batts.isNotEmpty()) {
            val sq = area(batts).takeIf { it > 0 } ?: (count(batts) * 60.0)
            val attic = r("""\battics?\b""").let { it on notes || batts.names(it) }
            val blown = batts.names(r("""\b(blown|blow-?in|cellulose|loose)\b"""))
            if (blown) need(Trade.INSULATION, "blower", r("""\bblower|\binsulation machine\b"""), "Insulation blower rental", "Insulation", 1.0, "day", 0.0, 1.0, "Many stores lend it free with enough bags. The hour is for picking it up and taking it back.")
            else need(Trade.INSULATION, "staples", r("""\bstaples?\b"""), "Staples for insulation", "Fasteners", sq / 1000.0, "box", 8.0, 0.0, "To hold the batts.")
            need(Trade.INSULATION, "air-seal", r("""\b(air[- ]?seal\w*|(?:spray|gap|expanding) foam|foam (?:sealant|can))\b"""), "Spray foam to seal gaps before insulating", "Insulation", sq / 400.0, "can", 8.0, 0.5, "Gaps around pipes, wires and windows get sealed first.")
            if (attic) need(Trade.INSULATION, "baffles", r("""\b(baffles?|rafter vents?|vent chutes?)\b"""), "Attic rafter vents (baffles)", "Insulation", sq / 40.0, "each", 3.0, 0.15, "They keep the insulation off the soffit vents.")
        }

        // Fence
        val fence = on(FENCE, FENCE_PART)
        if (fence.isNotEmpty()) {
            val pickets = r("""\bpickets?\b"""); val panels = r("""\bpanels?\b"""); val chain = fence.names(r("""\bchain[- ]?link\b"""))
            val ft = (fence.filter { low(it.unit) in LENGTH }.sumOf { it.qty }.takeIf { it > 0 }
                ?: fence.filter { panels on it.itemName }.sumOf { it.qty * 8.0 }.takeIf { it > 0 } ?: fence.filter { pickets on it.itemName }.sumOf { it.qty * 5.5 / 12.0 }).coerceIn(8.0, 2000.0)
            val posts = ceil(ft / 8.0) + 1
            need(Trade.FENCE, "posts", r("""\bposts?\b(?! caps?)"""), if (chain) "Chain link fence post" else "4x4x8 Pressure-treated fence post", "Fence", posts, "each", 18.0, 0.65, "One every 8 ft for ${DeckPlan.n(ft)} ft. The hours cover digging the hole and setting it.")
            val set = live.filter { r("""\bposts?\b(?! caps?)""") on it.itemName }.sumOf { it.qty }.takeIf { it > 0 } ?: posts
            need(Trade.FENCE, "post-concrete", r("""\b(concrete|quikrete|sakrete|post mix)\b"""), "Fast-Setting Concrete Mix (50-lb bag)", "Fence", set * 2, "bag", 7.0, 0.05, "Two bags a post.")
            if (!chain && fence.none { panels on it.itemName }) need(Trade.FENCE, "rails", r("""\b(rails?|2x4\w*)\b"""), "2x4x8 Pressure-treated fence rail", "Fence", ceil(ft / 8.0) * 3, "each", 6.0, 0.15, "Three between each pair of posts.")
            need(Trade.FENCE, "fence-screws", if (chain) r("""\b(ties|tension|bands?|fittings?|hardware)\b""") else r("""\b(screws?|nails?)\b"""), if (chain) "Chain link ties, bands and tension bars" else "Exterior fence screws (5-lb box)", "Fence", ft / 100.0, "box", 32.0, 0.0, "About one box for 100 ft.")
            ask(Trade.FENCE, "gate", r("""\bgates?\b"""), "Gate", "No gate on the quote. Add it with its hinges and latch, about 1.5 to 3 man-hours each, or say there isn't one.")
            tearOut(Trade.FENCE, "fence", "Tear out old fence", ft, "ln ft", 0.12, " Digging out old concrete can take longer.")
        }

        // Gutters
        val gutters = on(GUTTER, GUTTER_PART)
        if (gutters.isNotEmpty()) {
            val ft = feet(gutters, 10.0).coerceIn(10.0, 1000.0)
            val spouts = ceil(ft / 35.0)
            need(Trade.GUTTERS, "gutter-hangers", r("""\bgutter\b.*\b(hangers?|brackets?|screws?|spikes?)\b|\bhidden hangers?\b"""), "Gutter hangers", "Gutters", ft / 2.0, "each", 2.0, 0.02, "One every 2 ft.")
            need(Trade.GUTTERS, "downspouts", r("""\bdownspouts?\b(?!.*\b(elbows?|straps?|brackets?|extensions?)\b)"""), "Downspout 10-ft", "Gutters", spouts, "each", 16.0, 0.5, "About one for every 35 ft of gutter. Two stories needs twice as many.")
            need(Trade.GUTTERS, "elbows", r("""\belbows?\b"""), "Downspout elbows and straps", "Gutters", spouts * 3, "each", 5.0, 0.1, "Three for each downspout.")
            need(Trade.GUTTERS, "gutter-ends", r("""\b(end caps?|gutter outlets?|gutter sealant|gutter .*sealant)\b"""), "Gutter end caps, outlets and sealant", "Gutters", spouts, "each", 18.0, 0.25, "One set for each run.")
            tearOut(Trade.GUTTERS, "gutters", "Tear off old gutters", ft, "ln ft", 0.04)
        }

        // Siding and roofing: the rest is in their own checks
        fun squares(l: List<EstimateLineItemEntity>, perPiece: Double) = l.sumOf { i ->
            when { low(i.unit) in AREA -> i.qty / 100.0; r("""\b(squares?|sq|box|carton)\b""") on i.unit -> i.qty; else -> i.qty * perPiece }
        }.coerceIn(0.5, 200.0)
        on(SIDING, SIDING_PART).takeIf { it.isNotEmpty() }?.let { tearOut(Trade.SIDING, "siding", SIDING_TEAR_OFF, squares(it, 0.07), "square", SidingTakeoff.Rules.TEAR_OFF_HOURS) }
        on(SHINGLES, SHINGLES_PART).takeIf { it.isNotEmpty() }?.let { tearOut(Trade.ROOF, "shingles", ROOF_TEAR_OFF, squares(it, 1.0 / 3.0), "square", RoofTakeoff.Rules.TEAR_OFF_HOURS, " This is for one layer.") }

        // Concrete
        val poured = on(POURED, POURED_PART).filter { low(it.unit) !in setOf("bag", "bags") }
        if (poured.isNotEmpty() && work.none { r("""\begress\b""") on it.itemName }) {
            val yards = poured.filter { low(it.unit) in setOf("cu yd", "yd", "yard", "yards") }.sumOf { it.qty }.takeIf { it > 0 } ?: (area(poured) * 4.0 / 12.0 / 27.0).takeIf { it > 0 } ?: 1.0
            need(Trade.CONCRETE, "dig", r("""\b(dig\w*|excavat\w*|grad(?:e|ing)|skid ?steer|dirt)\b"""), "Labor: dig and level for concrete", "Concrete", yards * 2.0, "cu yd", 0.0, 1.5, "About 2 yards of dirt for each yard of concrete, with its gravel. This is by hand, so take it down if you're using a machine.")
        }

        // Every job
        val manDays = ceil(live.filter { !isSideWork(it.itemName) }.sumOf { it.laborHours.takeIf { h -> h.isFinite() && h > 0 } ?: 0.0 } / 8.0).coerceIn(1.0, 100.0)
        val days = "${DeckPlan.n(manDays)} day${if (manDays == 1.0) "" else "s"} of one person's work"
        if (!timeAndMaterial) {
            need(Trade.JOB, "setup", HAS_SETUP, SETUP, "General", 1.0, "each", 0.0, manDays * 0.5, "Half an hour a day for each person, over $days.")
            need(Trade.JOB, "drive", HAS_DRIVE, DRIVE, "General", 1.0, "each", 0.0, manDays * 0.5, "Half an hour a day for each person, over $days. Change it for how far the job is.")
        }
        if (work.any { !(MOVES_NOTHING on it.itemName) })
            need(Trade.JOB, "permit", r("""\bpermits?\b"""), "Building permit", "General", 1.0, "each", 150.0, 2.0, "Work like this often needs one. Check with the county for the fee. The hours are for getting it and meeting the inspector.")
        return out.sortedBy { it.trade }
    }

    private fun Double?.orZero() = this ?: 0.0
}
