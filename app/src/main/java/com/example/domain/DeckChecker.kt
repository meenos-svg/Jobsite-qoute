package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/** Which takeoff check ran. */
enum class CheckKind(val title: String) { DECK("Deck check"), DOOR("Door check"), ROOMS("Drywall and paint check"), SIDING("Siding check"), ROOF("Roof check"), FLOOR("Flooring check"), FRAME("Framing check"), CONCRETE("Concrete check"), EGRESS("Egress check") }

/** What the deck check found: fixes it can apply, and things only you can fix. */
data class DeckCheckResult(
    val additions: List<ProposedScopeAddition> = emptyList(),
    val updates: List<ProposedScopeQuantityUpdate> = emptyList(),
    val warnings: List<String> = emptyList(),
    /** Where the deck facts came from when some were Verax cards ([DeckFacts.sourceLine]); null when all built in. */
    val factsNote: String? = null,
    /** The deck plan the takeoff used; null when the quote didn't say how big the deck is. */
    val plan: DeckPlan? = null,
    /** The opening list a door check used ([DoorChecker]); null for deck checks. */
    val doorPlan: DoorPlan? = null,
    /** The rooms a drywall or paint check used ([RoomChecker]). */
    val roomPlan: RoomPlan? = null,
    /** The walls a siding check used ([SidingChecker]). */
    val sidingPlan: SidingPlan? = null,
    val roofPlan: RoofPlan? = null,
    val floorPlan: FloorPlan? = null,
    val framePlan: FramePlan? = null,
    val concretePlan: ConcretePlan? = null,
    val egressPlan: EgressPlan? = null,
    /** The quote's man-hours, shown with every kind of check. */
    val labor: QuoteLaborCheck.Result? = null,
    /** Which check made this: the window shows that check's plan. */
    val kind: CheckKind = CheckKind.DECK
) {
    val isDoorCheck: Boolean get() = kind == CheckKind.DOOR
    val hasFixes: Boolean get() = additions.isNotEmpty() || updates.isNotEmpty()
    val isClean: Boolean get() = !hasFixes && warnings.isEmpty()

    fun toPending(estimateId: Long): PendingScopeModification = PendingScopeModification(
        estimateId = estimateId,
        instruction = "Deck check",
        assistantNote = (listOfNotNull(factsNote, plan?.let { "Deck plan: " + it.summary() }, doorPlan?.let { "Openings: " + it.summary() }, roomPlan?.let { "Rooms: " + it.summary() }, sidingPlan?.let { "Walls: " + it.summary() },
            roofPlan?.let { "Roof: " + it.summary() }, floorPlan?.let { "Floors: " + it.summary() },
            framePlan?.let { "Framing: " + it.summary() }, concretePlan?.let { "Concrete: " + it.summary() }, egressPlan?.let { "Egress: " + it.summary() }) + warnings).joinToString("\n"),
        additions = additions,
        updates = updates
    )
}

/**
 * Checks a deck quote with plain rules (no AI), so the same quote always gets the same answer.
 *
 * Fixes it proposes (applied only when you tap Apply; nothing is deleted):
 * - a post cap and post base for every support post, matched to the post size
 * - 4x4 support posts over 8 ft swapped to 6x6 (4x4 deck posts are limited to 8 ft)
 * - support posts too short for the deck height they carry lengthened to the next stock length
 * - guard posts and their bolts when the quote has balusters but no guard posts
 * - handrail stock at least as long as the stair stringers, and 3 brackets per flight
 *
 * Warnings it gives (you fix these):
 * - posts that are only just long enough
 * - a client name that looks like an address
 * - scope text that promises something with no priced line
 *
 * With a [DeckPlan] (read from the quote's notes by [DeckPlanReader], or typed in the deck plan window), [DeckTakeoff]
 * works out every part the deck needs (posts and footings, framing lumber, hangers and ties, ledger flashing and
 * fasteners, joist tape, decking and treads, deck fasteners, stringers and connectors, guard posts, bolts, balusters,
 * rails, handrails) and the check adds what's missing or raises what's short. Decking and railing types have their
 * own rules ([DeckFacts.Decking], [DeckFacts.Railing]).
 *
 * The numbers and part names come from [DeckFacts]: Phillip's checked Verax cards when Verax is reachable, the
 * built-in set otherwise.
 */
object DeckChecker {

    private const val PRICE_NOTE = "Typical retail price; confirm with your supplier."

    fun check(
        lines: List<EstimateLineItemEntity>,
        clientName: String = "",
        scopeNarrative: String = "",
        priceBook: List<PriceBookItemEntity> = emptyList(),
        facts: DeckFacts = DeckFacts.DEFAULT,
        /** The deck itself. With a plan, every part is worked out by [DeckTakeoff] and compared with the lines. */
        plan: DeckPlan? = null
    ): DeckCheckResult {
        val warnings = mutableListOf<String>()
        clientNameWarning(clientName)?.let { warnings += it }

        val allText = lines.joinToString(" ") { it.itemName + " " + it.verificationNote }
        if (!EstimatingRules.isDeckJob(allText)) {
            return DeckCheckResult(warnings = warnings, factsNote = facts.sourceLine(), plan = plan)
        }
        if (plan == null) warnings += "No deck plan: the quote doesn't say how big the deck is. Tap Deck plan to type it in, so the check can work out every part."
        val takeoff = plan?.let { DeckTakeoff.compute(it, facts) }
        takeoff?.warnings?.let { warnings += it }

        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()

        // --- Framing depth from this job's beam and joist sizes --------------------------------
        val framing = plan?.levels?.maxByOrNull { it.heightFt }?.let { l ->
            val inches = (facts.lumberDepthIn[l.joist] ?: (l.joist - 0.75)) + (facts.lumberDepthIn[l.beam] ?: (l.beam - 0.75))
            Framing(inches / 12.0, "2x${l.joist} joists on a 2x${l.beam} beam from the deck plan, ${fmt(inches)} in", false)
        } ?: framingDepth(lines, facts)
        var framingWarned = false

        // --- Support posts: size, length, height ---------------------------------------------
        var posts4 = 0
        var posts6 = 0
        lines.filter { isSupportPost(it) }.forEach { line ->
            val size = squareSize(line.itemName) ?: return@forEach
            val length = stockLengthFt(line.itemName)
            val height = maxHeightFt(line.verificationNote) ?: plan?.let { planHeight(it, line) }
            val count = line.qty.toInt().coerceAtLeast(1)
            val neededLength = height?.let { it - framing.feet }
            if (height != null && framing.guessed && !framingWarned) {
                framingWarned = true
                warnings += "The quote names no ${framing.missing} size, so post lengths assume ${fmt(facts.framingDepthFt * 12)} in of framing. " +
                    "Add the beam and joist lines, or check post lengths on site."
            }

            val tooTallFor4x4 = size == 4 && ((length ?: 0.0) > facts.max4x4PostFt || (height ?: 0.0) > facts.max4x4PostFt)
            val tooShort = length != null && neededLength != null && length < neededLength

            if (tooTallFor4x4 || tooShort) {
                val newSize = if (tooTallFor4x4) 6 else size
                val newLength = stockUp(maxOf(length ?: 0.0, neededLength ?: 0.0, if (tooTallFor4x4) (height ?: 0.0) else 0.0), facts.stockLengthsFt)
                val (cost, _) = priceLumber(priceBook, newSize, newLength, defaultPostPrice(newSize, newLength))
                val why = buildList {
                    if (tooTallFor4x4) add("4x4 deck posts are limited to ${fmt(facts.max4x4PostFt)} ft; this one carries about ${fmt(height ?: length ?: 0.0)} ft")
                    if (tooShort) add("needs about ${fmt(neededLength!!)} ft to reach under the framing (${framing.why})")
                }.joinToString("; ")
                updates += ProposedScopeQuantityUpdate(
                    lineItemId = line.id,
                    itemName = line.itemName,
                    category = line.category,
                    unit = line.unit.ifBlank { "board" },
                    oldQty = line.qty,
                    newQty = line.qty,
                    oldLaborHours = line.laborHours,
                    newLaborHours = line.laborHours,
                    reason = why,
                    newItemName = "${newSize}-in x ${newSize}-in x ${newLength}-ft Ground Contact Pressure-Treated Support Posts",
                    newUnitMaterialCost = cost
                )
                if (newSize == 6) posts6 += count else posts4 += count
            } else {
                if (size == 6) posts6 += count else posts4 += count
                if (length != null && neededLength != null && length - neededLength < 0.5) {
                    warnings += "${shortName(line)}: ${fmt(length)}-ft posts are only just long enough for a ${fmt(height!!)}-ft deck height. Confirm the height on site or go one size longer."
                }
            }
        }

        // --- Posts and footings the plan needs that the quote doesn't have -----------------------
        if (takeoff != null) {
            val supportLines = lines.filter { isSupportPost(it) }
            // beam posts the designer hasn't set (guessed) are never added: the post count is his call from a span chart
            takeoff.posts.filter { !it.guessed }.groupBy { it.what == "landing posts" }.forEach { (landing, groups) ->
                val have = supportLines.filter { lcAll(it).contains("landing") == landing }.sumOf { it.qty.toInt().coerceAtLeast(1) }
                val need = groups.sumOf { it.count }
                val g = groups.maxBy { it.heightFt }
                if (have < need) {
                    val missing = need - have
                    val size = g.size.coerceAtLeast(if (g.heightFt > facts.max4x4PostFt) 6 else 4)
                    val sameLine = supportLines.firstOrNull { l ->
                        lcAll(l).contains("landing") == landing && squareSize(l.itemName) == size &&
                            stockLengthFt(l.itemName)?.toInt() == g.lengthFt && updates.none { it.lineItemId == l.id }
                    }
                    if (sameLine != null) {
                        updates += qtyUpdate(sameLine, sameLine.qty + missing, "The deck plan needs $need ${g.what}; the quote has $have.")
                        if (size == 6) posts6 += missing else posts4 += missing
                        return@forEach
                    }
                    val (cost, sku) = priceLumber(priceBook, size, g.lengthFt, defaultPostPrice(size, g.lengthFt))
                    additions += ProposedScopeAddition(
                        category = "Framing",
                        itemName = "${size}-in x ${size}-in x ${g.lengthFt}-ft Ground Contact Pressure-Treated Support Posts",
                        qty = missing.toDouble(), unit = "board", wastePct = 0.0, unitMaterialCost = cost,
                        laborHours = missing * 3.0, confidence = ConfidenceLevel.MEDIUM, needsVerification = true,
                        verificationNote = "The deck plan needs $need ${g.what}" + (if (landing) " (4 under each landing)" else " (${takeoff.notes.joinToString(" ")})") + "; the quote has $have." +
                            if (sku == null) " $PRICE_NOTE" else "",
                        matchedSkuCode = sku
                    )
                    if (size == 6) posts6 += missing else posts4 += missing
                }
            }
            val footingLines = lines.filter { lc(it).contains("footing") }
            if (takeoff.posts.none { it.guessed }) ensure(additions, updates, footingLines, footingLines.sumOf { it.qty }, takeoff.footings.toDouble(),
                "Excavation and poured concrete footings with rebar for support posts", "Concrete", "each", 45.0, 3.0,
                "One footing per post: ${takeoff.footings} posts in the deck plan.")
        }

        // --- Post caps and bases match the posts ---------------------------------------------
        val caps4 = countConnectors(lines, ::isPostCap, 4)
        val caps6 = countConnectors(lines, ::isPostCap, 6)
        val bases4 = countConnectors(lines, ::isPostBase, 4)
        val bases6 = countConnectors(lines, ::isPostBase, 6)

        fun addConnector(kind: String, size: Int, missing: Int, nameText: String, priceKeys: List<String>, defaultCost: Double, hoursEach: Double) {
            if (missing <= 0) return
            // Raise the line already there rather than adding a second line for the same part
            val same = lines.firstOrNull { l ->
                connectorSize(l.itemName) == size && (if (kind == "post cap") isPostCap(l) else isPostBase(l)) && updates.none { it.lineItemId == l.id }
            }
            if (same != null) {
                updates += qtyUpdate(same, same.qty + missing, "One $kind per ${size}x$size post: $missing more.")
                return
            }
            val (cost, sku) = priceFor(priceBook, priceKeys, defaultCost)
            additions += ProposedScopeAddition(
                category = "Hardware",
                itemName = nameText,
                qty = missing.toDouble(),
                unit = "each",
                wastePct = 0.0,
                unitMaterialCost = cost,
                laborHours = missing * hoursEach,
                confidence = ConfidenceLevel.HIGH,
                needsVerification = sku == null,
                verificationNote = "One $kind per ${size}x$size post." + if (sku == null) " $PRICE_NOTE" else "",
                matchedSkuCode = sku
            )
        }
        addConnector("post cap", 6, posts6 - caps6, "Simpson Strong-Tie ${facts.cap6} 6x6 Post Cap / Post-to-Beam Connector", listOf("6x", "post cap"), 9.50, 0.25)
        addConnector("post cap", 4, posts4 - caps4, "Simpson Strong-Tie ${facts.cap4} 4x4 Post Cap / Post-to-Beam Connector", listOf("4x4", "post cap"), 6.00, 0.25)
        addConnector("post base", 6, posts6 - bases6, "Simpson Strong-Tie ${facts.base6} 6x6 ZMAX Galvanized Adjustable Post Base", listOf("6x6", "post base"), 26.00, 0.5)
        addConnector("post base", 4, posts4 - bases4, "Simpson Strong-Tie ${facts.base4} 4x4 ZMAX Galvanized Adjustable Post Base", listOf("4x4", "post base"), 16.00, 0.5)
        if (posts4 == 0 && (caps4 > 0 || bases4 > 0)) {
            // Nothing is deleted: the 4x4 parts go to 0 so they drop out of the price and can be removed by hand
            lines.filter { (isPostCap(it) || isPostBase(it)) && connectorSize(it.itemName) == 4 && it.qty > 0 && updates.none { u -> u.lineItemId == it.id } }
                .forEach { updates += qtyUpdate(it, 0.0, "No 4x4 posts are left (all 6x6), so the 4x4 ${if (isPostCap(it)) "post caps" else "post bases"} aren't needed.") }
        }

        // --- Guard posts when there are balusters --------------------------------------------
        val balusters = lines.filter { it.itemName.lowercase(Locale.US).contains("baluster") }.sumOf { it.qty }
        val hasGuardPosts = lines.any { isGuardPost(it) }
        if (takeoff == null && balusters > 0 && !hasGuardPosts) {
            val guardFt = balusters / 1.05 * facts.balusterSpacingIn / 12.0
            // one run laid out in his rail sections (fewest the longest allows, cut equal), a post at each end
            val guardPosts = RailLayout.bays(guardFt, facts.railSectionsFt.ifEmpty { DeckFacts.DEFAULT.railSectionsFt }).size + 1
            val boards = ceil(guardPosts / 2.0).toInt()
            val (postCost, postSku) = priceLumber(priceBook, 4, 10, 18.00)
            additions += ProposedScopeAddition(
                category = "Framing",
                itemName = "4-in x 4-in x 10-ft Ground-Contact PT Lumber for Guard Posts",
                qty = boards.toDouble(),
                unit = "board",
                wastePct = 0.0,
                unitMaterialCost = postCost,
                laborHours = guardPosts * 0.75,
                confidence = ConfidenceLevel.MEDIUM,
                needsVerification = true,
                verificationNote = "$guardPosts guard posts for about ${fmt(guardFt)} ft of railing " +
                    "(${balusters.toInt()} balusters at ${fmt(facts.balusterSpacingIn)} in), 2 posts per 10-ft board." + if (postSku == null) " $PRICE_NOTE" else "",
                matchedSkuCode = postSku
            )
            val (boltCost, boltSku) = priceFor(priceBook, listOf("1/2", "hex bolt"), 6.00)
            additions += ProposedScopeAddition(
                category = "Fasteners",
                itemName = "1/2-in x 8-in Hot-Dip Galvanized Hex Bolts with Nuts and Washers (2-Pack) for Guard Posts",
                qty = guardPosts.toDouble(),
                unit = "box",
                wastePct = 0.0,
                unitMaterialCost = boltCost,
                laborHours = 0.0,
                confidence = ConfidenceLevel.HIGH,
                needsVerification = boltSku == null,
                verificationNote = "2 through-bolts per guard post, $guardPosts posts." + if (boltSku == null) " $PRICE_NOTE" else "",
                matchedSkuCode = boltSku
            )
        }

        // --- Handrails long enough for each flight, 3 brackets per flight -------------------
        val stringerLine = lines.firstOrNull { isStringer(it) }
        val stringerLen = stringerLine?.let { stockLengthFt(it.itemName) }
        val connectorQty = lines.filter { it.itemName.lowercase(Locale.US).contains("stringer connector") }.sumOf { it.qty }
        val flights = when {
            takeoff != null -> takeoff.handrails.size
            connectorQty >= 4 -> (connectorQty / 4).toInt()
            stringerLine != null -> (stringerLine.qty / 4).toInt()
            else -> 0
        }
        lines.filter { isHandrail(it) }.forEach { rail ->
            val railLen = stockLengthFt(rail.itemName) ?: return@forEach
            val needQty = max(rail.qty, flights.toDouble())
            if (stringerLen != null && railLen < stringerLen) {
                val newName = rail.itemName.replace(Regex("""\b${railLen.toInt()}-?ft\b"""), "${stringerLen.toInt()}-ft")
                updates += ProposedScopeQuantityUpdate(
                    lineItemId = rail.id,
                    itemName = rail.itemName,
                    category = rail.category,
                    unit = rail.unit.ifBlank { "each" },
                    oldQty = rail.qty,
                    newQty = needQty,
                    oldLaborHours = rail.laborHours,
                    newLaborHours = rail.laborHours,
                    reason = "Each flight needs one continuous rail; stringers are ${stringerLen.toInt()} ft, so ${railLen.toInt()}-ft rails are too short",
                    newItemName = newName,
                    newUnitMaterialCost = rail.unitMaterialCost * stringerLen / railLen
                )
            } else if (needQty > rail.qty) {
                updates += qtyUpdate(rail, needQty, "One rail per flight, $flights flights")
            }
        }
        if (flights > 0) {
            lines.filter { isHandrailBracket(it) }.forEach { b ->
                val need = flights * facts.handrailBracketsPerFlight.toDouble()
                if (b.qty < need) updates += qtyUpdate(b, need, "${facts.handrailBracketsPerFlight} brackets per flight x $flights flights")
            }
        }

        // --- Everything else the plan needs ------------------------------------------------------
        if (plan != null && takeoff != null) comparePlan(lines, plan, takeoff, facts, priceBook, additions, updates, warnings)

        // --- Scope promises with no priced line ---------------------------------------------
        warnings += promiseWarnings(scopeNarrative, lines, additions)

        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, factsNote = facts.sourceLine(), plan = plan)
    }

    // ------------------------------------------------------------------------------------------

    /** How deep the framing is on this job: [feet], how it was found, and whether it is JobSite's fallback. */
    data class Framing(val feet: Double, val why: String, val guessed: Boolean, val missing: String = "")

    /** "2x8" / "2-in x 8-in" -> 8 (the nominal depth), only for 2x lumber 6 to 12. */
    fun lumberDepth(name: String): Int? {
        val n = name.lowercase(Locale.US)
        val m = Regex("""\b2\s*(?:-?\s*in\.?|")?\s*x\s*(6|8|10|12)\b""").find(n) ?: return null
        return m.groupValues[1].toInt()
    }

    private val beamWords = Regex("""\b(beams?|girders?|headers?)\b""")
    private val notBeam = Regex("""post[- ]to[- ]beam|beam[- ]to[- ]post|connector|\bcap\b|bracing|brace""")

    /**
     * Framing depth for this job: the deepest joist plus the deepest beam named in the quote (a dropped beam under
     * the joists), each at its dressed depth. A joist hanger's size counts as the joist size. With either missing,
     * JobSite's fallback ([DeckFacts.framingDepthFt]) is used and marked [Framing.guessed].
     */
    fun framingDepth(lines: List<EstimateLineItemEntity>, facts: DeckFacts = DeckFacts.DEFAULT): Framing {
        fun deepest(pick: (EstimateLineItemEntity) -> Boolean) = lines.filter(pick).mapNotNull { lumberDepth(it.itemName) }.maxOrNull()
        val joist = deepest { lc(it).contains("joist") || lcAll(it).contains("joist") && !beamWords.containsMatchIn(lc(it)) }
        val beam = deepest { beamWords.containsMatchIn(lc(it)) && !notBeam.containsMatchIn(lc(it)) && !lc(it).contains("joist") }
        if (joist == null || beam == null) {
            val missing = listOfNotNull(if (beam == null) "beam" else null, if (joist == null) "joist" else null).joinToString(" or ")
            return Framing(facts.framingDepthFt, "${fmt(facts.framingDepthFt * 12)} in of framing assumed", true, missing)
        }
        val inches = (facts.lumberDepthIn[joist] ?: 0.0) + (facts.lumberDepthIn[beam] ?: 0.0)
        return Framing(inches / 12.0, "2x$joist joists on a 2x$beam beam, ${fmt(inches)} in", false)
    }

    private fun qtyUpdate(line: EstimateLineItemEntity, newQty: Double, reason: String) = ProposedScopeQuantityUpdate(
        lineItemId = line.id,
        itemName = line.itemName,
        category = line.category,
        unit = line.unit.ifBlank { "each" },
        oldQty = line.qty,
        newQty = newQty,
        oldLaborHours = line.laborHours,
        newLaborHours = if (line.qty > 0) line.laborHours * newQty / line.qty else line.laborHours,
        reason = reason
    )

    private fun lc(line: EstimateLineItemEntity) = line.itemName.lowercase(Locale.US)
    private fun lcAll(line: EstimateLineItemEntity) = (line.itemName + " " + line.verificationNote).lowercase(Locale.US)

    private val guardWords = Regex("""\b(guard|rail(ing)?)\s+posts?\b""")

    fun isGuardPost(line: EstimateLineItemEntity): Boolean =
        guardWords.containsMatchIn(lcAll(line)) && !isPostCap(line) && !isPostBase(line) && !isHandrail(line) &&
            !Regex("""\b(bolts?|screws?|lags?|brackets?|kits?|connectors?)\b""").containsMatchIn(lc(line))

    fun isSupportPost(line: EstimateLineItemEntity): Boolean {
        val name = lc(line)
        val all = lcAll(line)
        if (squareSize(line.itemName) == null) return false
        if (isGuardPost(line) || isPostCap(line) || isPostBase(line)) return false
        if (Regex("""\b(cap|base|bracket|anchor|tie|connector|brac(e|ing))\b""").containsMatchIn(name)) return false
        return name.contains("post") ||
            Regex("""\b(landing|support|structural|deck)\s+posts?\b""").containsMatchIn(all) ||
            all.contains("posts to grade") ||
            Regex("""\b\d+\s+posts?\s+(?:for|under|supporting|at)\b""").containsMatchIn(line.verificationNote.lowercase(Locale.US))
    }

    fun isPostCap(line: EstimateLineItemEntity): Boolean {
        val n = lc(line)
        return n.contains("post cap") || Regex("""\b(lpc|bc|pc|ecc)\d""").containsMatchIn(n)
    }

    fun isPostBase(line: EstimateLineItemEntity): Boolean {
        val n = lc(line)
        return n.contains("post base") || Regex("""\b(abu|aba|abw|pb|pbs)\d""").containsMatchIn(n) || n.contains("ez base")
    }

    private fun isHandrail(line: EstimateLineItemEntity): Boolean {
        val n = lc(line)
        return n.contains("handrail") && !n.contains("bracket")
    }

    private fun isHandrailBracket(line: EstimateLineItemEntity): Boolean {
        val n = lc(line)
        return n.contains("handrail") && n.contains("bracket")
    }

    private fun isStringer(line: EstimateLineItemEntity): Boolean {
        val n = lc(line)
        if (n.contains("connector")) return false
        val is2x12 = n.contains("2-in x 12-in") || n.contains("2x12")
        return (is2x12 && lcAll(line).contains("stringer")) || n.contains("stringer")
    }

    /** Post / connector size: 6 for 6x6, 4 for 4x4, null when the name gives no square size. */
    fun squareSize(name: String): Int? {
        val n = name.lowercase(Locale.US)
        Regex("""\b([46])-?in\.?\s*x\s*([46])-?in\b""").find(n)?.let { m ->
            if (m.groupValues[1] == m.groupValues[2]) return m.groupValues[1].toInt()
        }
        Regex("""\b([46])\s*x\s*([46])\b""").find(n)?.let { m ->
            if (m.groupValues[1] == m.groupValues[2]) return m.groupValues[1].toInt()
        }
        return null
    }

    private fun connectorSize(name: String): Int? {
        val n = name.lowercase(Locale.US)
        squareSize(n)?.let { return it }
        Regex("""\b(?:lpc|bc|pc|ecc|abu|aba|abw|pb|pbs)(\d)""").find(n)?.let { return it.groupValues[1].toInt().takeIf { s -> s == 4 || s == 6 } }
        if (Regex("""\b6x\b""").containsMatchIn(n)) return 6
        if (Regex("""\b4x\b""").containsMatchIn(n)) return 4
        return null
    }

    private fun countConnectors(lines: List<EstimateLineItemEntity>, kind: (EstimateLineItemEntity) -> Boolean, size: Int): Int =
        lines.filter { kind(it) && connectorSize(it.itemName) == size }.sumOf { it.qty }.toInt()

    /** Stock length in feet from a name like "6-in x 6-in x 16-ft" or "8-ft". */
    fun stockLengthFt(name: String): Double? {
        val n = name.lowercase(Locale.US)
        Regex("""x\s*(\d+(?:\.\d+)?)\s*-?\s*(?:ft|')""").find(n)?.let { return it.groupValues[1].toDouble() }
        Regex("""\b(\d+(?:\.\d+)?)\s*-?\s*(?:ft|foot)\b""").find(n)?.let { return it.groupValues[1].toDouble() }
        return null
    }

    /** Highest height stated in a note, e.g. "Upper deck elevation 16-17 ft" -> 17.0. */
    fun maxHeightFt(note: String): Double? {
        val n = note.lowercase(Locale.US).replace('–', '-')
        val range = """(\d+(?:\.\d+)?)(?:\s*(?:-|to)\s*(\d+(?:\.\d+)?))?"""
        val patterns = listOf(
            Regex("""$range\s*ft\s*(?:total\s+)?(?:elevation|height|high|tall)\b"""),
            Regex("""(?:elevation|height)\s*(?:of\s*)?(?:approx\.?\s*|about\s*|~\s*)?$range\s*ft""")
        )
        return patterns.mapNotNull { re ->
            re.find(n)?.let { m ->
                val a = m.groupValues[1].toDoubleOrNull()
                val b = m.groupValues[2].toDoubleOrNull()
                listOfNotNull(a, b).maxOrNull()
            }
        }.maxOrNull()?.takeIf { it in 2.0..30.0 }
    }

    fun stockUp(feet: Double, lengths: List<Int> = DeckFacts.DEFAULT.stockLengthsFt): Int =
        lengths.sorted().firstOrNull { it >= feet - 0.001 } ?: ceil(feet).toInt()

    // --- Deck plan takeoff -----------------------------------------------------------------------

    /** The height a support post line carries, from the plan: landing posts carry the landing, others the top level. */
    private fun planHeight(plan: DeckPlan, line: EstimateLineItemEntity): Double? {
        val t = lcAll(line)
        if (t.contains("landing")) return plan.landings.maxOfOrNull { it.heightFt }
        plan.levels.firstOrNull { t.contains(it.name.lowercase(Locale.US) + " deck") }?.let { return it.heightFt }
        return plan.levels.maxOfOrNull { it.heightFt }
    }

    /**
     * Makes sure the quote has [need] of something. No matching line: add one. Too little: raise the biggest
     * matching line by what's missing ([perUnit] = how much of [need] one unit of a line covers, e.g. its length
     * for lumber counted in feet). Lines already changed by another rule are left alone.
     */
    internal fun ensure(
        additions: MutableList<ProposedScopeAddition>,
        updates: MutableList<ProposedScopeQuantityUpdate>,
        matched: List<EstimateLineItemEntity>,
        have: Double,
        need: Double,
        addName: String,
        category: String,
        unit: String,
        cost: Double,
        laborEach: Double,
        why: String,
        perUnit: (EstimateLineItemEntity) -> Double = { 1.0 },
        addQty: Double = need,
        confidence: ConfidenceLevel = ConfidenceLevel.MEDIUM,
        sku: String? = null
    ) {
        // Lines are billed with their own waste % (EstimateCalculator.computeBilledQty), so count what they bill
        fun billed(l: EstimateLineItemEntity) = EstimateCalculator.computeBilledQty(l.qty, l.wastePct).toDouble()
        @Suppress("NAME_SHADOWING")
        val have = have + matched.sumOf { (billed(it) - it.qty) * perUnit(it) }
        if (need <= 0.0 || have >= need - 1e-6) return
        if (matched.isEmpty()) {
            if (additions.any { it.itemName == addName }) return
            additions += ProposedScopeAddition(
                category = category, itemName = addName, qty = ceil(addQty - 1e-9), unit = unit, wastePct = 0.0,
                unitMaterialCost = cost, laborHours = ceil(addQty - 1e-9) * laborEach, confidence = confidence,
                needsVerification = sku == null, verificationNote = why + if (sku == null) " $PRICE_NOTE" else "",
                matchedSkuCode = sku
            )
            return
        }
        val line = matched.maxBy { it.qty * perUnit(it) }
        if (updates.any { it.lineItemId == line.id }) return
        val per = perUnit(line).takeIf { it > 0 } ?: 1.0
        // Units this line must bill, then the fewest raw units that bill that many after its waste %
        val mustBill = billed(line) + ceil((need - have) / per - 1e-9)
        var newQty = ceil(mustBill / (1.0 + line.wastePct.coerceAtLeast(0.0) / 100.0) - 1e-9)
        while (EstimateCalculator.computeBilledQty(newQty, line.wastePct) < mustBill) newQty += 1.0
        val wasteNote = if (line.wastePct > 0) " (with its ${fmt(line.wastePct)}% waste)" else ""
        updates += qtyUpdate(line, newQty, "$why The quote has ${fmt(have)}$wasteNote, the plan needs ${fmt(need)}.")
    }

    private fun lumberLf(line: EstimateLineItemEntity): Double = stockLengthFt(line.itemName) ?: 0.0

    private fun isDecking(line: EstimateLineItemEntity): Boolean {
        val n = lc(line)
        if (n.contains("screw") || n.contains("tape") || n.contains("clip") || n.contains("fastener")) return false
        return n.contains("deck board") || n.contains("decking") ||
            (lumberDepth(line.itemName) == 6 && Regex("""\b(decking|deck boards?|treads?)\b""").containsMatchIn(line.verificationNote.lowercase(Locale.US)))
    }

    private fun isWoodRail(line: EstimateLineItemEntity): Boolean =
        Regex("""\b2\s*(?:-?\s*in\.?|")?\s*x\s*4(?:\s*-?\s*in\.?)?\b""").containsMatchIn(lc(line)) && Regex("""\b(top|bottom|guard)\s+rails?\b|\brails?\b""").containsMatchIn(lcAll(line)) && !isHandrail(line)

    /** Everything else the plan needs: framing, hangers and ties, ledger parts, decking, stairs, guards. */
    private fun comparePlan(
        lines: List<EstimateLineItemEntity>,
        plan: DeckPlan,
        t: DeckTakeoff.Takeoff,
        facts: DeckFacts,
        priceBook: List<PriceBookItemEntity>,
        additions: MutableList<ProposedScopeAddition>,
        updates: MutableList<ProposedScopeQuantityUpdate>,
        warnings: MutableList<String>
    ) {
        val stock = { ft: Double -> stockUp(ft, facts.stockLengthsFt) }
        val levelWords = plan.levels.joinToString(" + ") { "${DeckPlan.n(it.widthFt)}x${DeckPlan.n(it.depthFt)}" }

        // Framing lumber, by size, in linear feet (joists, rims, ledgers, beams)
        val other = { l: EstimateLineItemEntity -> isDecking(l) || isStringer(l) || isWoodRail(l) || isHandrail(l) || isGuardPost(l) }
        t.framingLf.forEach { (size, need) ->
            val matched = lines.filter { lumberDepth(it.itemName) == size && !other(it) }
            val have = matched.sumOf { it.qty * lumberLf(it) }
            val len = stock(plan.levels.maxOf { it.widthFt }.coerceAtMost(16.0))
            val (cost, sku) = priceLumber(priceBook, size, len, 1.6 * len)
            ensure(additions, updates, matched, have, need,
                "2-in x $size-in x $len-ft Ground-Contact PT Lumber", "Framing", "board", cost, 0.5,
                "Framing for $levelWords: ${t.joists} joists ${plan.joistOcIn} in on center, rims, ledgers and ${plan.levels.first().beamPlies}-ply beams " +
                    "come to about ${fmt(need)} ft of 2x$size.",
                perUnit = ::lumberLf, addQty = need / len, sku = sku)
        }

        // Joist hangers at the ledger, hurricane ties where joists sit on a beam
        val hangerLines = lines.filter { lc(it).contains("hanger") && !lc(it).contains("bracket") }
        val joistSize = plan.levels.first().joist
        ensure(additions, updates, hangerLines, hangerLines.sumOf { it.qty }, t.hangers.toDouble(),
            "Simpson Strong-Tie LUS2${joistSize}Z ZMAX Galvanized Face-Mount Joist Hanger for 2x$joistSize", "Hardware", "each", 2.5, 0.1,
            "One hanger per joist at the ledger (${t.hangers} joists hang off ledgers), each filled with every nail hole.",
            confidence = ConfidenceLevel.HIGH)
        val tieLines = lines.filter { lc(it).contains("hurricane") || Regex("""\bh(1|2\.5a?|8|10a?)z?\b""").containsMatchIn(lc(it)) }
        ensure(additions, updates, tieLines, tieLines.sumOf { it.qty }, t.hurricaneTies.toDouble(),
            "Simpson Strong-Tie H2.5A ZMAX Hurricane Tie", "Hardware", "each", 1.0, 0.08,
            "One tie where each joist crosses a beam (${t.hurricaneTies}).")

        // Ledger: flashing and structural fasteners
        if (t.flashingPieces > 0) {
            val flashLines = lines.filter { lc(it).contains("flashing") }
            ensure(additions, updates, flashLines, flashLines.sumOf { it.qty }, t.flashingPieces.toDouble(),
                "10-ft Galvanized Z Flashing for Deck Ledger Board", "Roofing", "each", 12.0, 0.25,
                "Ledger flashing, ${t.flashingPieces} pieces of 10 ft along the ledgers.")
            val ledgerFastLines = lines.filter { (lc(it).contains("screw") || lc(it).contains("lag") || lc(it).contains("bolt")) && lcAll(it).contains("ledger") }
            if (ledgerFastLines.isEmpty()) ensure(additions, updates, emptyList(), 0.0, t.ledgerFasteners.toDouble(),
                "1/2-in Structural Ledger Screws (50 Pack)", "Fasteners", "box", 90.0, 1.0,
                "Ledger fastened 2 per 16 in, staggered: about ${t.ledgerFasteners} screws.", addQty = ceil(t.ledgerFasteners / 50.0))
        }
        val tapeLines = lines.filter { lc(it).contains("tape") && lcAll(it).contains("joist") }
        ensure(additions, updates, tapeLines, tapeLines.sumOf { it.qty }, t.tapeRolls.toDouble(),
            "Joist Protection Butyl Tape 1-5/8-in x 50-ft", "Decking", "roll", 22.0, 0.4,
            "Joist tape over every joist and beam: ${t.tapeRolls} rolls of 50 ft.")

        // Decking and treads, linear feet
        val dr = facts.decking(plan.decking)
        val deckLines = lines.filter { isDecking(it) }
        val deckLen = stock(plan.levels.maxOf { it.widthFt }.coerceAtMost(16.0))
        val deckName = if (plan.decking == DeckFacts.Decking.WOOD) "Severe Weather 2-in x 6-in x $deckLen-ft Above-Ground PT Decking"
            else "${plan.decking.label} Deck Board $deckLen-ft"
        ensure(additions, updates, deckLines, deckLines.sumOf { it.qty * lumberLf(it) }, t.deckingLf,
            deckName, "Decking", "board", if (plan.decking == DeckFacts.Decking.WOOD) 1.4 * deckLen else 4.0 * deckLen, 0.25,
            "Decking ${fmt(t.deckingSqFt)} sq ft with treads: boards ${fmt(dr.boardFaceIn)} in on center + 10% waste, plus ${t.treads} treads of 2 boards " +
                "= about ${fmt(t.deckingLf)} ft.",
            perUnit = ::lumberLf, addQty = t.deckingLf / deckLen)
        val fastLines = lines.filter { l ->
            val n = lc(l)
            (n.contains("deck screw") || n.contains("hidden") || n.contains("clip")) && !n.contains("ledger")
        }
        ensure(additions, updates, fastLines, fastLines.sumOf { it.qty }, t.fastenerBoxes.toDouble(),
            dr.fastener, "Fasteners", dr.fastenerUnit, 40.0, 1.0,
            "${plan.decking.label} decking: one ${dr.fastenerUnit} per ${fmt(dr.sqFtPerBox)} sq ft, ${fmt(t.deckingSqFt)} sq ft.")

        // Stairs: stringers (count and length) and their connectors
        if (t.stringers.isNotEmpty()) {
            val stringerLines = lines.filter { isStringer(it) }
            val needCount = t.stringers.sumOf { it.count }
            val needLen = t.stringers.maxOf { it.lengthFt }
            ensure(additions, updates, stringerLines, stringerLines.sumOf { it.qty }, needCount.toDouble(),
                "Severe Weather 2-in x 12-in x $needLen-ft Ground-Contact PT Lumber (Stair Stringers)", "Framing", "board", 3.0 * needLen, 1.0,
                "${t.stringers.size} flights, ${t.stringers.joinToString(" + ") { "${it.count}" }} stringers " +
                    "(${fmt(facts.decking(plan.decking).stringerOcIn)} in on center for ${plan.decking.label.lowercase()} treads).")
            stringerLines.forEach { l ->
                val len = stockLengthFt(l.itemName) ?: return@forEach
                if (len + 1e-9 < needLen) warnings += "${shortName(l)}: ${fmt(len)}-ft stringers are short; the longest flight needs about $needLen ft."
            }
            val connLines = lines.filter { lc(it).contains("stringer connector") || Regex("""\blscz\b""").containsMatchIn(lc(it)) }
            ensure(additions, updates, connLines, connLines.sumOf { it.qty }, needCount.toDouble(),
                "Simpson Strong-Tie LSCZ ZMAX Adjustable Stair Stringer Connector", "Hardware", "each", 6.0, 0.25,
                "One connector at the top of each stringer ($needCount).")
        }

        // Guards: posts (2 per 10-ft board), bolts, and the infill for this railing type
        if (t.guardFt > 0) {
            val rr = facts.railing(plan.railing)
            val guardLines = lines.filter { isGuardPost(it) }
            val boardsNeed = ceil(t.guardPosts / 2.0)
            val (postCost, postSku) = priceLumber(priceBook, 4, 10, 18.0)
            val guardWhy = "${fmt(t.guardFt)} ft of guard (open deck and landing edges past the stairs, both sides of each flight), " +
                (if (plan.railing == DeckFacts.Railing.WOOD && facts.railSectionsFt.isNotEmpty())
                    "rails in ${facts.railSectionsFt.joinToString(" and ")} ft sections, fewest per side, cut equal, a post at every corner and section end"
                    else "posts ${fmt(rr.postSpacingFt)} ft apart") + ": ${t.guardPosts} guard posts, 2 per 10-ft board."
            val haveBoards = guardLines.sumOf { if (it.unit.lowercase(Locale.US).startsWith("board")) it.qty else it.qty / 2.0 }
            ensure(additions, updates, guardLines, haveBoards, boardsNeed,
                "4-in x 4-in x 10-ft Ground-Contact PT Lumber for Guard Posts", "Framing", "board", postCost, 1.5, guardWhy, sku = postSku)
            // A guard post board priced far above lumber is a price-book mix-up
            guardLines.filter { it.unitMaterialCost > 3 * postCost && it.unit.lowercase(Locale.US).startsWith("board") }.forEach { l ->
                val i = updates.indexOfFirst { it.lineItemId == l.id }
                val why = "A 4x4x10 board is about ${EstimateCalculator.formatCurrency(postCost)}, not ${EstimateCalculator.formatCurrency(l.unitMaterialCost)}."
                if (i >= 0) updates[i] = updates[i].copy(newUnitMaterialCost = postCost, reason = updates[i].reason + " " + why)
                else updates += qtyUpdate(l, l.qty, why).copy(newUnitMaterialCost = postCost)
            }
            val boltLines = lines.filter { lc(it).contains("bolt") && lcAll(it).contains("guard") }
            ensure(additions, updates, boltLines, boltLines.sumOf { it.qty }, t.guardPosts.toDouble(),
                "1/2-in x 8-in Hot-Dip Galvanized Hex Bolts with Nuts and Washers (2-Pack) for Guard Posts", "Fasteners", "box", 6.0, 0.0,
                "2 through-bolts per guard post, ${t.guardPosts} posts.", confidence = ConfidenceLevel.HIGH)
            if (rr.balusters) {
                val balLines = lines.filter { lc(it).contains("baluster") }
                ensure(additions, updates, balLines, balLines.sumOf { it.qty }, t.balusters.toDouble(),
                    "2-in x 2-in x 42-in Pressure-Treated Wood Deck Balusters", "Framing", "each", 2.5, 0.05,
                    "${fmt(t.guardFt)} ft of guard, ${fmt(facts.balusterWidthIn)} in balusters with a ${fmt(minOf(facts.balusterGapIn, facts.balusterMaxGapIn))} in gap " +
                        "(code max ${fmt(facts.balusterMaxGapIn)} in) = ${fmt(facts.balusterSpacingIn)} in on center + 5%: ${t.balusters} balusters.")
            }
            if (rr.woodRails) {
                val railLines = lines.filter { isWoodRail(it) }
                ensure(additions, updates, railLines, railLines.sumOf { it.qty * lumberLf(it) }, t.railLf,
                    "Severe Weather 2-in x 4-in x 12-ft Ground-Contact PT Lumber (Guard Top and Bottom Rails)", "Framing", "board", 9.0, 0.3,
                    if (facts.railSectionsFt.isNotEmpty() && plan.railing == DeckFacts.Railing.WOOD) "Top and bottom 2x4 rails the balusters fasten to: ${fmt(t.railLf)} ft of ${facts.railSectionsFt.joinToString(" and ")} ft stock, the fewest sections per run, cut equal."
                    else "Top and bottom 2x4 rails the balusters fasten to: about ${fmt(t.railLf)} ft with 10% waste.",
                    perUnit = ::lumberLf, addQty = t.railLf / 12.0)
            }
            if (rr.cableRuns > 0) {
                val cableLines = lines.filter { lc(it).contains("cable") }
                ensure(additions, updates, cableLines, cableLines.sumOf { it.qty }, ceil(t.cableLf),
                    rr.infill, "Railing", "ft", 1.2, 0.02, "${rr.cableRuns} cable runs along ${fmt(t.guardFt)} ft + 10%.")
            }
            if (rr.sectionFt > 0) {
                val secLines = lines.filter { lc(it).contains("panel") || lc(it).contains("section") }
                ensure(additions, updates, secLines, secLines.sumOf { it.qty }, t.sections.toDouble(),
                    rr.infill, "Railing", "each", 150.0, 1.0, "${t.sections} sections of ${fmt(rr.sectionFt)} ft or less between posts.")
            }
        }

        // Handrails: one per flight (length is checked above)
        if (t.handrails.isNotEmpty()) {
            val rails = lines.filter { isHandrail(it) }
            val len = t.handrails.max()
            ensure(additions, updates, rails, rails.sumOf { it.qty }, t.handrails.size.toDouble(),
                "ADA Compliant 1-1/2-in x $len-ft Round Pressure Treated Exterior Graspable Handrail", "Framing", "each", 3.75 * len, 1.0,
                "One continuous graspable handrail per flight (${t.handrails.size} flights).")
        }
    }

    /** Price of a piece of lumber by its square or 2x size and stock length, from the price book when it has that exact piece. */
    private fun priceLumber(priceBook: List<PriceBookItemEntity>, size: Int, lengthFt: Int, default: Double): Pair<Double, String?> {
        val hit = priceBook.firstOrNull { pb ->
            pb.unitCost > 0.0 && stockLengthFt(pb.itemName)?.toInt() == lengthFt &&
                (if (size == 4 || size == 6) squareSize(pb.itemName) == size else lumberDepth(pb.itemName) == size) &&
                !Regex("""\b(cap|base|bracket|tie|hanger|connector|pack|box|kit)\b""").containsMatchIn(pb.itemName.lowercase(Locale.US))
        }
        return if (hit != null) hit.unitCost to hit.lowes_item_number else default to null
    }

    private fun defaultPostPrice(size: Int, length: Int): Double =
        if (size == 6) 4.75 * length else 1.85 * length

    private fun priceFor(priceBook: List<PriceBookItemEntity>, keys: List<String>, default: Double): Pair<Double, String?> {
        val hit = priceBook.firstOrNull { pb ->
            val n = pb.itemName.lowercase(Locale.US).replace(" ", "")
            pb.unitCost > 0.0 && keys.all { k -> n.contains(k.lowercase(Locale.US).replace(" ", "")) }
        }
        return if (hit != null) hit.unitCost to hit.lowes_item_number else default to null
    }

    private val addressLike = Regex(
        """^\s*\d+\s+.*\b(rd|road|st|street|ave|avenue|dr|drive|ln|lane|way|ct|court|blvd|hwy|pike|pl|place|cir|trl|ter)\b""",
        RegexOption.IGNORE_CASE
    )

    fun clientNameWarning(clientName: String): String? {
        val name = clientName.trim()
        return when {
            name.isEmpty() -> "No client name. Open the client and enter the owner's name, phone and email."
            addressLike.containsMatchIn(name) || Regex("""\b\d{5}(-\d{4})?\b""").containsMatchIn(name) ->
                "The client name is an address. Open the client and enter the owner's name, phone and email."
            else -> null
        }
    }

    private data class Promise(val words: Regex, val label: String, val priced: (EstimateLineItemEntity) -> Boolean)

    private val promises = listOf(
        Promise(Regex("""\b(guard|rail)\s+posts?\b|\brail posts\b"""), "guard posts") { isGuardPost(it) },
        Promise(Regex("""post[- ]to[- ]beam|beam[- ]to[- ]post|post caps?"""), "post caps / post-to-beam connectors") { isPostCap(it) },
        Promise(Regex("""joist hangers?"""), "joist hangers") { lc(it).contains("hanger") && !lc(it).contains("bracket") },
        Promise(Regex("""hurricane ties?"""), "hurricane ties") { lc(it).contains("hurricane") || Regex("""\bh\d+z?\b""").containsMatchIn(lc(it)) },
        Promise(Regex("""z-?flashing|ledger flashing"""), "ledger flashing") { lc(it).contains("flashing") },
        Promise(Regex("""tension ties?|lateral load"""), "lateral load ties") { lc(it).contains("tension tie") || lc(it).contains("dtt") },
        Promise(Regex("""gravel"""), "gravel base") { lc(it).contains("gravel") },
        Promise(Regex("""handrails?"""), "handrails") { isHandrail(it) },
        Promise(Regex("""\bstain|sealant|sealer"""), "stain / sealer") { lc(it).contains("stain") || lc(it).contains("seal") }
    )

    private fun promiseWarnings(
        narrative: String,
        lines: List<EstimateLineItemEntity>,
        additions: List<ProposedScopeAddition>
    ): List<String> {
        val text = ScopeFreshness.strip(narrative).lowercase(Locale.US)
        if (text.isBlank()) return emptyList()
        val addedAsLines = additions.map { a ->
            EstimateLineItemEntity(estimateId = 0L, category = a.category, itemName = a.itemName, qty = a.qty, unit = a.unit,
                wastePct = 0.0, unitMaterialCost = 0.0, laborHours = 0.0, verificationNote = a.verificationNote)
        }
        val all = lines + addedAsLines
        return promises.filter { p -> p.words.containsMatchIn(text) && all.none(p.priced) }
            .map { p -> "The scope promises ${p.label}, but no line prices them. Add a line or redo the scope." }
    }

    private fun shortName(line: EstimateLineItemEntity): String = line.itemName.take(48)

    private fun fmt(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
}
