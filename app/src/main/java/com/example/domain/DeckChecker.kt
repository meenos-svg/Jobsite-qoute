package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/** What the deck check found: fixes it can apply, and things only you can fix. */
data class DeckCheckResult(
    val additions: List<ProposedScopeAddition> = emptyList(),
    val updates: List<ProposedScopeQuantityUpdate> = emptyList(),
    val warnings: List<String> = emptyList(),
    /** Where the deck facts came from when some were Verax cards ([DeckFacts.sourceLine]); null when all built in. */
    val factsNote: String? = null
) {
    val hasFixes: Boolean get() = additions.isNotEmpty() || updates.isNotEmpty()
    val isClean: Boolean get() = !hasFixes && warnings.isEmpty()

    fun toPending(estimateId: Long): PendingScopeModification = PendingScopeModification(
        estimateId = estimateId,
        instruction = "Deck check",
        assistantNote = (listOfNotNull(factsNote) + warnings).joinToString("\n"),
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
        facts: DeckFacts = DeckFacts.DEFAULT
    ): DeckCheckResult {
        val warnings = mutableListOf<String>()
        clientNameWarning(clientName)?.let { warnings += it }

        val allText = lines.joinToString(" ") { it.itemName + " " + it.verificationNote }
        if (!EstimatingRules.isDeckJob(allText)) {
            return DeckCheckResult(warnings = warnings, factsNote = facts.sourceLine())
        }

        val additions = mutableListOf<ProposedScopeAddition>()
        val updates = mutableListOf<ProposedScopeQuantityUpdate>()

        // --- Framing depth from this job's beam and joist sizes --------------------------------
        val framing = framingDepth(lines, facts)
        var framingWarned = false

        // --- Support posts: size, length, height ---------------------------------------------
        var posts4 = 0
        var posts6 = 0
        lines.filter { isSupportPost(it) }.forEach { line ->
            val size = squareSize(line.itemName) ?: return@forEach
            val length = stockLengthFt(line.itemName)
            val height = maxHeightFt(line.verificationNote)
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
                val (cost, _) = priceFor(priceBook, listOf("${newSize}x$newSize", "$newLength"), defaultPostPrice(newSize, newLength))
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

        // --- Post caps and bases match the posts ---------------------------------------------
        val caps4 = countConnectors(lines, ::isPostCap, 4)
        val caps6 = countConnectors(lines, ::isPostCap, 6)
        val bases4 = countConnectors(lines, ::isPostBase, 4)
        val bases6 = countConnectors(lines, ::isPostBase, 6)

        fun addConnector(kind: String, size: Int, missing: Int, nameText: String, priceKeys: List<String>, defaultCost: Double, hoursEach: Double) {
            if (missing <= 0) return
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
            warnings += "The 4x4 post cap and post base lines are no longer needed once the posts are 6x6. Delete them after applying."
        }

        // --- Guard posts when there are balusters --------------------------------------------
        val balusters = lines.filter { it.itemName.lowercase(Locale.US).contains("baluster") }.sumOf { it.qty }
        val hasGuardPosts = lines.any { isGuardPost(it) }
        if (balusters > 0 && !hasGuardPosts) {
            val guardFt = balusters / 1.05 * facts.balusterSpacingIn / 12.0
            val guardPosts = ceil(guardFt / facts.guardPostSpacingFt).toInt()
            val boards = ceil(guardPosts / 2.0).toInt()
            val (postCost, postSku) = priceFor(priceBook, listOf("4x4", "10"), 18.00)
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

        // --- Scope promises with no priced line ---------------------------------------------
        warnings += promiseWarnings(scopeNarrative, lines, additions)

        return DeckCheckResult(additions = additions, updates = updates, warnings = warnings, factsNote = facts.sourceLine())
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
        guardWords.containsMatchIn(lcAll(line)) && !isPostCap(line) && !isPostBase(line) && !isHandrail(line)

    fun isSupportPost(line: EstimateLineItemEntity): Boolean {
        val name = lc(line)
        val all = lcAll(line)
        if (squareSize(line.itemName) == null) return false
        if (isGuardPost(line) || isPostCap(line) || isPostBase(line)) return false
        if (Regex("""\b(cap|base|bracket|anchor|tie|connector|brac(e|ing))\b""").containsMatchIn(name)) return false
        return name.contains("post") ||
            Regex("""\b(landing|support|structural|deck)\s+posts?\b""").containsMatchIn(all) ||
            all.contains("posts to grade")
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
