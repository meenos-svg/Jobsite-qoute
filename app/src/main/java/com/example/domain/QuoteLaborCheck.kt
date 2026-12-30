package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * The man-hours a quote pays for, looked over before it goes to the client. It never makes up how long work should take:
 * it lays out the hours each line is priced at, and flags what doesn't agree with the contractor's own numbers.
 */
object QuoteLaborCheck {

    /** One line's man-hours. [price] is what the client pays for its labor, markup included. [bookHours] = the Price Book's, raised for the
     * room and coats, when the line is short of them: a baseline to look at again, not a mistake. [bookWhy] = how they came out, when the room
     * or coats changed them. [okayed] = the contractor said these hours are right. [spot] = the room it's in, null when rooms don't matter to it. */
    data class Line(val item: EstimateLineItemEntity, val price: BigDecimal, val flags: List<String>, val bookHours: Double? = null, val okayed: Boolean = false,
        val spot: RoomPace.Spot? = null, val bookWhy: String? = null,
        /** The Price Book item's hours may be an old AI guess, not a number the contractor set. */
        val bookUnsure: Boolean = false) {
        val hours: Double get() = item.laborHours

        /** How fast the work has to go to fit the hours: "72 sq ft per man-hour" or "15 min per board". */
        val pace: String? get() {
            val unit = item.unit.trim().lowercase(Locale.US)
            if (hours <= 0.0 || !item.qty.isFinite() || item.qty <= 0.0 || unit in TIME_UNITS) return null
            if (unit in AREA_AND_LENGTH) return "${amount(item.qty / hours)} $unit per man-hour"
            if (item.qty <= 1.0) return null
            val each = hours / item.qty
            val time = if (each >= 2.0) "${n(each)} hrs" else "${amount(each * 60)} min"
            return if (unit.isEmpty() || unit == "each" || unit == "ea") "$time each" else "$time per $unit"
        }
    }

    /**
     * Getting rid of the tear-out takes the dump's own charge and man-hours to load, haul and unload; this is what the
     * quote is missing of the two. [line] = the quote's own dump line, null when it has none. [tearOutHours] = hours on
     * the tear-out lines, which may already have some hauling in them.
     */
    data class Dump(val line: EstimateLineItemEntity?, val needsFee: Boolean, val needsHours: Boolean, val tearOutHours: Double) {
        val why: String get() = when {
            line == null -> "There's tear-out on this quote, but no line for the dump: its charge and the man-hours to load, haul and unload."
            needsFee && needsHours -> "${line.itemName} has no dump charge and no man-hours."
            needsFee -> "${line.itemName} has man-hours, but nothing pays the dump's charge."
            else -> "${line.itemName} has the charge, but no man-hours to load, haul and unload."
        }
    }

    /**
     * [lines] = every line with man-hours or something to flag. [crewCostPerHour] is what one worker costs for an hour,
     * 0 until it's set. [rate] and [markupPct] are what the quote charges for an hour. [dump] = what's missing to pay for the dump, null when nothing is.
     * [past] = what finished jobs really took, null when nobody looked.
     */
    data class Result(val lines: List<Line>, val laborPrice: BigDecimal, val crewCostPerHour: Double, val dump: Dump? = null, val rate: Double = 0.0, val markupPct: Double = 0.0, val past: PastJobs.Result? = null,
        /** The whole quote, so a fix can show what it does to the total before it's made. */
        val items: List<EstimateLineItemEntity> = emptyList(), val rates: GlobalSettings = GlobalSettings(),
        /** True when changing the rate changes this quote alone, not every draft on the company's rate. */
        val rateIsThisQuotes: Boolean = false,
        /** The cushion a new quote starts with; null when this one can't have a cushion (time and material). */
        val usualCushionPct: Double? = null,
        val ai: AiHours.State = AiHours.State(),
        /** The contractor's numbers for tight rooms, plank floors and coats. */
        val pace: RoomPace.Numbers = RoomPace.Numbers(),
        /** Only what would change the hours or find missing work, and only when the quote doesn't say. */
        val questions: List<RoomPace.Question> = emptyList(),
        /** Lines that may not belong on this quote. */
        val fit: FitCheck.Result = FitCheck.Result(),
        /** What the egress window still needs, null when nothing or no egress. */
        val egress: EgressChecker.Gap? = null,
        /** Blades and trash bags it's missing, and whether a cleaner is on it. */
        val supplies: JobSupplies.Result = JobSupplies.Result(),
        /** Parts and work that go with what's on it, plus setup, driving and a permit. */
        val gaps: List<JobGaps.Need> = emptyList()
    ) {
        /** Two or more finished jobs beat the room and coat numbers, so those aren't shown next to them. */
        fun bookHours(line: Line): Double? = line.bookHours?.takeUnless { line.bookWhy != null && (past?.lines?.get(line.item.id)?.jobs?.size ?: 0) >= 2 }

        /** Puts in what the AI said, and shows the lines without hours that it thinks have work in them. */
        fun withAi(state: AiHours.State): Result {
            val shown = lines.map { it.item.id }.toSet()
            val extra = items.filter { it.id !in shown && (state.answer?.forLine(it)?.hours ?: 0.0) > 0.0 }
                .map { Line(it.copy(laborHours = 0.0), BigDecimal.ZERO, emptyList()) }
            return copy(ai = state, lines = lines + extra)
        }
        fun aiGuess(line: Line): AiHours.Guess? = ai.answer?.forLine(line.item)
        /** Every line the AI answered for, added up. Null when it hasn't, or when the quote has changed too much since. */
        val aiTotal: AiHours.Guess? get() {
            val guesses = items.mapNotNull { ai.answer?.forLine(it) }
            if (guesses.isEmpty() || guesses.sumOf { it.hours } <= 0.0) return null
            return AiHours.Guess(guesses.sumOf { it.hours }, guesses.sumOf { it.low }, guesses.sumOf { it.high }, "")
        }
        /** Lines with hours that the AI gave no answer for, so its total leaves them out. */
        val aiMissed: List<Line> get() = lines.filter { it.hours > 0.0 && aiGuess(it) == null }
        /** The hours are under even the AI's good day. Worth a look, but a guess never holds a quote up. */
        fun underAi(line: Line): Boolean = !line.okayed && (aiGuess(line)?.low ?: 0.0) > line.hours + 0.005

        /** Extra man-hours the client pays for on top of [hours]. */
        val cushionHours: Double get() = EstimateCalculator.calculate(items, rates).cushionHours
        /** Lines with hours that get no cushion because the contractor set them. */
        val withoutCushion: Int get() = lines.count { it.hours > 0.0 && rates.hoursCushion.skips(it.item.id, it.hours) }
        fun withCushion(pct: Double): GlobalSettings = rates.copy(hoursCushion = rates.hoursCushion.copy(pct = pct))
        fun totalWithCushion(pct: Double): BigDecimal = totalOf(items, withCushion(pct))
        /** [totalWithHours] for hours the contractor typed: those get no cushion. */
        fun totalWithTypedHours(lineId: Long, hours: Double): BigDecimal = totalOf(
            items.map { if (it.id == lineId) it.copy(laborHours = hours) else it },
            rates.copy(hoursCushion = rates.hoursCushion.copy(handSet = rates.hoursCushion.handSet + (lineId to hours)))
        )

        val total: BigDecimal get() = totalOf(items)
        fun totalWithHours(lineId: Long, hours: Double): BigDecimal = totalOf(items.map { if (it.id == lineId) it.copy(laborHours = hours) else it })
        fun totalWithDump(dump: Dump, fee: Double, hours: Double): BigDecimal =
            totalOf(items.filter { it.id != dump.line?.id } + dumpLine(dump.line, 0, fee, hours))
        fun totalWithTearOut(hours: Double): BigDecimal = totalOf(
            items + RoomPace.tearOutLine(items, 0, hours), rates.copy(hoursCushion = rates.hoursCushion.copy(handSet = rates.hoursCushion.handSet + (0L to hours)))
        )
        /** [typed] = hours he put in himself, so no cushion goes on them. */
        fun totalWithCleaning(line: EstimateLineItemEntity, typed: Double?): BigDecimal =
            totalOf(items + line, if (typed == null) rates else rates.copy(hoursCushion = rates.hoursCushion.copy(handSet = rates.hoursCushion.handSet + (0L to typed))))
        fun totalWithLines(lines: List<EstimateLineItemEntity>): BigDecimal = totalOf(items + lines)
        fun totalWithRate(rate: Double, markupPct: Double): BigDecimal = totalOf(items, rates.copy(hourlyLaborRate = rate, laborMarkupPct = markupPct))
        private fun totalOf(items: List<EstimateLineItemEntity>, rates: GlobalSettings = this.rates) = EstimateCalculator.calculate(items, rates).grandTotal

        val hours: Double get() = lines.sumOf { it.hours }
        val flagged: List<Line> get() = lines.filter { it.flags.isNotEmpty() }
        val knowsCost: Boolean get() = crewCostPerHour.isFinite() && crewCostPerHour > 0.0
        val cost: BigDecimal get() = JobActuals.crewCost(hours, crewCostPerHour)
        /** What the client pays for one man-hour, markup included. */
        val chargedPerHour: Double get() = rate * (1.0 + markupPct / 100.0)
        /** What's left of the labor price once the crew is paid. Overhead and profit come out of this. */
        val left: BigDecimal get() = laborPrice.subtract(cost)
        /** Things are missing, but the labor on what's here is fine. */
        val onlyMissing: Boolean get() = (supplies.missing.isNotEmpty() || gaps.isNotEmpty()) && !copy(supplies = JobSupplies.Result(), gaps = emptyList()).needsALook
        val losesMoney: Boolean get() = knowsCost && left.signum() < 0
        val needsALook: Boolean get() = flagged.isNotEmpty() || dump != null || egress != null || supplies.missing.isNotEmpty() || gaps.isNotEmpty() || losesMoney || lines.any(::ranLong)
        /** This work took longer than this on two or more finished jobs. */
        fun ranLong(line: Line): Boolean = !line.okayed && past?.lines?.get(line.item.id)?.provesShort(line.hours) == true

        /** Something about this line's hours to say yes to or change. */
        fun asksAbout(line: Line): Boolean = line.flags.isNotEmpty() || bookHours(line) != null || ranLong(line) || underAi(line)

        /** The man-hours a labor price pays for at the crew cost. Past this the work costs more than it brings in. */
        fun paysFor(price: BigDecimal): Double? =
            if (knowsCost) price.divide(BigDecimal.valueOf(crewCostPerHour), 2, RoundingMode.DOWN).toDouble() else null
    }

    /** A yes to a line's hours holds for these hours and this amount only. */
    fun okayKey(line: EstimateLineItemEntity): String = "${line.id}|${n(line.laborHours)}|${n(line.qty)}|${line.unit.trim().lowercase(Locale.US)}"

    /**
     * The dump as a line: [fee] is what the dump or dumpster charges the contractor, [hours] the crew's time on it.
     * Fills in [existing], keeping what it already has, or makes a new line. [TaxRules] knows the new one by name as a fee.
     */
    fun dumpLine(existing: EstimateLineItemEntity?, estimateId: Long, fee: Double, hours: Double, sortOrder: Int = 0): EstimateLineItemEntity =
        if (existing != null) {
            val billed = EstimateCalculator.computeBilledQty(existing.qty, existing.wastePct).coerceAtLeast(1)
            existing.copy(
                unitMaterialCost = if (existing.unitMaterialCost > 0.0) existing.unitMaterialCost else fee / billed,
                laborHours = if (existing.laborHours > 0.0) existing.laborHours else hours
            )
        } else EstimateLineItemEntity(
            estimateId = estimateId, category = "Demo", itemName = "Dumpster and dump fees", qty = 1.0, unit = "each", wastePct = 0.0,
            unitMaterialCost = fee, laborHours = hours, confidence = ConfidenceLevel.HIGH.wireValue, sortOrder = sortOrder
        )

    private val TIME_UNITS = setOf("hr", "hrs", "hour", "hours", "day", "days")
    private val AREA_AND_LENGTH = setOf("sq ft", "sqft", "sf", "sq yd", "ln ft", "lf", "ft", "cu yd", "cu ft")

    private val TEAR_OUT = Regex("""\b(demo|demolition|demolish|tear[- ]?(out|off))\b""", RegexOption.IGNORE_CASE)
    private val DUMP = Regex("""\b(dispos\w*|dumpsters?|dump|roll[- ]?offs?|landfill|tipping|haul\w*[- ]?(off|away)|debris)\b""", RegexOption.IGNORE_CASE)
    /** A kitchen disposal is an appliance, not a trip to the dump. */
    private val KITCHEN_DISPOSAL = Regex("""\b((garbage|food waste|waste) dispos(al|er)s?|disposers?|insinkerator)\b""", RegexOption.IGNORE_CASE)

    /** Hours this far under the Price Book's are flagged; closer than that is rounding. */
    private const val SHORT = 0.9

    /** Null when the quote has no lines. [reasons] = how each line's hours were figured, by line id. [okayed] = the [okayKey]s of hours already said yes to. */
    fun check(
        items: List<EstimateLineItemEntity>,
        rates: GlobalSettings,
        priceBook: List<PriceBookItemEntity>,
        reasons: Map<Long, LaborReason>,
        crewCostPerHour: Double,
        okayed: Set<String> = emptySet(),
        spots: Map<Long, RoomPace.Spot> = emptyMap(),
        picks: Map<Long, RoomPace.Pick> = emptyMap(),
        pace: RoomPace.Numbers = RoomPace.Numbers()
    ): Result? {
        if (items.isEmpty()) return null
        val calc = EstimateCalculator.calculate(items, rates)
        val book = priceBook.associateBy { it.lowes_item_number }
        // "Labor: framing, 12 hrs" pays for hanging the studs next to it, so those aren't missing labor
        val laborLineFor = items.filter { it.laborHours > 0.0 && OldPrices.readsLikeLabor(it.itemName, it.unit) && !JobSupplies.isDemo(it) && !JobGaps.isSideWork(it.itemName) }.map { it.category.trim().lowercase(Locale.US) }.toSet()

        val questions = mutableListOf<RoomPace.Question>()
        val lines = calc.lines.map { line ->
            val item = line.item.let { if (it.laborHours.isFinite() && it.laborHours > 0.0) it else it.copy(laborHours = 0.0) }
            val spot = spots[item.id]
            // A line with no hours can take them from the Price Book item of the same name, number or not
            val booked = book[item.matchedSkuCode] ?: if (item.laborHours > 0.0) null else NeedsHours.bookItem(item.itemName, item.unit, item.matchedSkuCode, priceBook)
            val own = bookHours(item, booked)
            // The room and coats don't second-guess hours the contractor typed
            val typed = rates.hoursCushion.skips(item.id, item.laborHours)
            val base = if (typed) own?.let { RoomPace.Baseline(it, "", false) } else RoomPace.baseline(item, own, spot, pace)
            val usual = base?.hours
            val none = noLabor(item, priceBook, laborLineFor)
            // Nothing of the contractor's to go by, so a starting number to change
            val start = if (none == null || usual != null) null else (StartingHours.perUnit(item.unit, item.itemName)
                ?: LaborDefaults.suggest(item.category, item.unit, item.itemName, priceBook).hours).times(item.qty).takeIf { it > 0.0 }?.let { Math.round(it * 100) / 100.0 }
            val short = start ?: usual?.takeIf { if (item.laborHours > 0.0) item.laborHours < it * SHORT else none != null }
            val flags = listOfNotNull(
                none,
                reasons[item.id]?.takeIf { item.laborHours > 0.0 }?.explain(item.laborHours, item.qty)?.takeIf { it.check }?.text
            )
            if (spot != null && item.laborHours > 0.0 && !typed && okayKey(item) !in okayed) {
                fun changes(answer: RoomPace.Spot) = RoomPace.baseline(item, own, answer, pace)?.let { item.laborHours < it.hours * SHORT && it.hours > (base?.hours ?: 0.0) } == true
                if (spot.kind == null && changes(spot.copy(kind = RoomPace.Kind.TIGHT))) questions += RoomPace.Question(RoomPace.Ask.ROOM, item, RoomPace.trade(item))
                if (!spot.coatsSure && changes(spot.copy(coats = 3))) questions += RoomPace.Question(RoomPace.Ask.COATS, item, RoomPace.trade(item))
            }
            if (okayKey(item) in okayed) Line(item, line.clientLaborTotal, emptyList(), okayed = true, spot = spot)
            else Line(item, line.clientLaborTotal, flags, short, spot = spot, bookWhy = if (start != null) StartingHours.WHY else base?.why?.takeIf { short != null && base.adjusted },
                bookUnsure = short != null && own != null && booked != null && StoreNumbers.mayBeAppsOwn(booked))
        }
        RoomPace.tearOutFloor(items, picks)?.let { questions += RoomPace.Question(RoomPace.Ask.TEAR_OUT, it, CheckKind.FLOOR) }
        return Result(lines.filter { it.hours > 0.0 || it.flags.isNotEmpty() || it.okayed }, calc.clientLaborTotal, crewCostPerHour, dump(items, okayed),
            rates.effectiveHourlyLaborRate, rates.laborMarkupPct.coerceAtLeast(0.0), items = items, rates = rates, pace = pace, questions = questions)
    }

    private fun noLabor(item: EstimateLineItemEntity, priceBook: List<PriceBookItemEntity>, laborLineFor: Set<String>): String? {
        if (item.laborHours > 0.0 || TaxRules.isNonTaxable(item) || NeedsHours.isFee(item.itemName) || NeedsHours.countedElsewhere(item.itemName) || NeedsHours.isOthersTrade(item.category, item.itemName)) return null
        if (OldPrices.readsLikeLabor(item.itemName, item.unit)) return if (item.unitMaterialCost > 0.0) null else "No man-hours on it"
        if (item.category.trim().lowercase(Locale.US) in laborLineFor) return null
        return if (NeedsHours.takesTime(item.category, item.unit, item.itemName) || LaborDefaults.suggest(item.category, item.unit, item.itemName, priceBook).hours > 0.0) "No man-hours to install it" else null
    }

    /** Only against hours the contractor set: the app's own general numbers prove nothing about this crew. */
    private fun bookHours(item: EstimateLineItemEntity, book: PriceBookItemEntity?): Double? {
        if (book == null || item.qty <= 0.0 || book.defaultLaborHrs <= 0.0) return null
        if (LaborDefaults.isEstimate(book) || StarterPriceBook.NEVER_CHECKED in book.sourceNote) return null
        if (!NeedsHours.sameUnit(book.unit, item.unit)) return null
        return Math.round(book.defaultLaborHrs * item.qty * 100) / 100.0
    }

    private fun dump(items: List<EstimateLineItemEntity>, okayed: Set<String>): Dump? {
        val named = items.filter { it.qty > 0.0 && !JobSupplies.isSupply(it.itemName) }.map { it to KITCHEN_DISPOSAL.replace(it.itemName, "") }
        val (own, rest) = named.filter { (_, name) -> DUMP.containsMatchIn(name) }.partition { (_, name) -> !TEAR_OUT.containsMatchIn(name) }
        val tearOut = named.filter { (item, name) -> TEAR_OUT.containsMatchIn(name) || (item.category.trim().equals("Demo", ignoreCase = true) && own.none { it.first.id == item.id }) }
        if (own.isEmpty() && tearOut.isEmpty()) return null
        // "Tear out and dispose" with its own charge and hours has both already
        if (own.isEmpty() && rest.any { (item, _) -> item.unitMaterialCost > 0.0 && item.laborHours > 0.0 }) return null
        val lines = own.map { it.first }
        if (lines.any { okayKey(it) in okayed }) return null
        val needsFee = (lines + rest.map { it.first }).none { it.unitMaterialCost > 0.0 }
        val needsHours = lines.none { it.laborHours > 0.0 }
        if (!needsFee && !needsHours) return null
        return Dump(lines.firstOrNull(), needsFee, needsHours, tearOut.sumOf { (item, _) -> item.laborHours.takeIf { it.isFinite() && it > 0.0 } ?: 0.0 })
    }

    private fun n(v: Double) = EstimateCalculator.formatDecimal(v)
    private fun amount(v: Double) = if (v >= 10.0) Math.round(v).toString() else n(Math.round(v * 10) / 10.0)
}
