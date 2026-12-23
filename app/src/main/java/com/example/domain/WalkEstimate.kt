package com.example.domain

import com.example.data.EstimateLineItemEntity

/** What the AI wants to know before it builds the estimate, and which quote it's for. */
data class WalkQuestions(val estimateId: Long, val questions: List<String>)

/**
 * The AI Estimate on a quote that has a walk-through. The AI works from what he typed in each room and asks
 * about what he may have forgotten first. Lines already on the quote stand: it only fills their blank prices and hours and
 * adds what's missing.
 */
object WalkEstimate {
    /** On the notes of lines the first walk-through put on a quote. */
    const val FROM = "From the walk-through."
    const val NO_PRICE = "NO PRICE YET."
    const val NO_HOURS = "NO HOURS YET."

    fun applies(notes: String, lines: List<EstimateLineItemEntity>): Boolean = WalkNotes.has(notes) || lines.any(::fromWalk)

    /** How to read what he typed, with Phillip's own rules (22 Dec 2026) for what comes up in old houses. */
    val RULES = """
        The notes are the contractor's walk-through, room by room, in his own words. He types or talks fast: read past the spelling and jobsite slang. These rules override every rule above:
        - Cover everything he wrote in every room. Put the room in the item name when the same item is in more than one room.
        - Never guess a size, count or length. When the notes don't give what a quantity depends on, still list the item but set qty = 0 and labor_hours = 0, needs_verification = true, and say in verification_note exactly what to measure, naming the room.
        - A quantity may be worked out from sizes he gave. Say how in verification_note.
        - Something marked "not ticked" is not part of the job.
        - Hinged doors: a 32 x 80 door usually gets a 34 x 82 1/2 rough opening. That is the door, 1/8 reveal and the jamb on each side and 1/4 for racking wide, and the door height plus 2 1/2 tall.
        - An opening that stays too short for a stock 80 inch door needs a custom door. An opening that gets bigger needs new studs, jacks and a header, plus moving electrical only if he says it's in the way.
        - Header over an opening: a regular 2x4 when it isn't load bearing. If he doesn't say whether it's load bearing, or what size, ask or flag it. Never pick a load bearing header or lintel size.
        - An opening in a brick wall gets a lintel, not studs and a wood header.
        - Loose plaster is patched with mortar, Durabond or Easy Sand 90, whichever he names.
    """.trimIndent()

    private fun fromWalk(l: EstimateLineItemEntity) = l.verificationNote.startsWith(FROM)
    /** A size he hasn't picked, or a made-to-order door, has no price to look up. */
    private val OPEN = Regex("""\bnot picked\b|\bcustom\b""", RegexOption.IGNORE_CASE)
    fun needsPrice(l: EstimateLineItemEntity) = fromWalk(l) && l.unitMaterialCost <= 0.0 && NO_PRICE in l.verificationNote && !OPEN.containsMatchIn(l.itemName)
    fun needsHours(l: EstimateLineItemEntity) = fromWalk(l) && l.laborHours <= 0.0 && NO_HOURS in l.verificationNote

    /** The quote as the AI sees it. */
    fun promptBlock(lines: List<EstimateLineItemEntity>): String = lines.joinToString("\n") { l ->
        val gaps = listOfNotNull("NEEDS estimated_unit_cost".takeIf { needsPrice(l) }, "NEEDS labor_hours".takeIf { needsHours(l) })
        "- ${l.itemName} | ${DeckPlan.n(l.qty)} ${l.unit}" + if (gaps.isEmpty()) "" else " | " + gaps.joinToString(", ")
    }

    /**
     * Sorts the AI's list against the quote. An item already there only fills that line's blanks, or is dropped when there
     * are none. A new item that reads like one already there stays in the list unticked, so nothing is counted twice.
     */
    fun sort(items: List<StagedScopeReviewItem>, lines: List<EstimateLineItemEntity>): List<StagedScopeReviewItem> {
        val filled = mutableSetOf<Long>()
        return items.mapNotNull { s ->
            val name = DuplicateLineItemChecker.normalizeName(s.itemName)
            val same = lines.filter { DuplicateLineItemChecker.normalizeName(it.itemName) == name }
            if (same.isEmpty()) {
                val like = lines.firstOrNull { alike(it.itemName, s.itemName) } ?: return@mapNotNull s
                return@mapNotNull s.copy(isIncluded = false, needsVerification = true, verificationNote = "Looks like \"${like.itemName}\", already on the quote. Tick it only if you need both.")
            }
            val line = same.firstOrNull { it.id !in filled && (needsPrice(it) || needsHours(it)) } ?: return@mapNotNull null
            val price = needsPrice(line) && s.unitMaterialCost > 0
            val hours = needsHours(line) && s.laborHours > 0
            if (!price && !hours) return@mapNotNull null
            filled += line.id
            s.copy(
                fillsLineId = line.id, category = line.category, itemName = line.itemName, qty = line.qty, unit = line.unit, wastePct = line.wastePct,
                unitMaterialCost = if (price) s.unitMaterialCost else line.unitMaterialCost,
                // The AI's hours are for the amount it had in mind
                laborHours = if (hours) (if (s.qty > 0) s.laborHours * line.qty / s.qty else s.laborHours) else line.laborHours,
                laborReason = if (hours) s.laborReason else null,
                matchedSkuCode = if (price) s.matchedSkuCode else line.matchedSkuCode, matchedPriceBookName = if (price) s.matchedPriceBookName else null,
                priceSource = if (price) s.priceSource else ScopePriceSource.NONE, isLaborOnly = !price, needsVerification = true,
                verificationNote = "Already on the quote. This fills in its ${listOfNotNull("price".takeIf { price }, "labor hours".takeIf { hours }).joinToString(" and ")}."
            )
        }
    }

    /** The line with its blanks filled in; anything it already had stays. */
    fun fill(line: EstimateLineItemEntity, s: StagedScopeReviewItem): EstimateLineItemEntity {
        val price = needsPrice(line) && s.unitMaterialCost > 0
        val hours = needsHours(line) && s.laborHours > 0
        val note = line.verificationNote.let { if (price) it.replace(NO_PRICE, if (s.priceSource == ScopePriceSource.AI_ESTIMATE) "AI price, check it." else "") else it }
            .let { if (hours) it.replace(NO_HOURS, "AI hours.") else it }.replace(Regex(" {2,}"), " ").trim()
        return line.copy(qty = if (s.qty > 0) s.qty else line.qty, unitMaterialCost = if (price) s.unitMaterialCost else line.unitMaterialCost, laborHours = if (hours) s.laborHours else line.laborHours,
            matchedSkuCode = if (price || s.pickedAtLowes) s.matchedSkuCode ?: s.lowesItemNumber ?: line.matchedSkuCode else line.matchedSkuCode, verificationNote = note)
    }

    private val SMALL = setOf("in", "x", "the", "a", "and", "for", "of", "with", "ft", "new", "to", "at", "or", "each")
    private fun words(s: String) = DuplicateLineItemChecker.normalizeName(s).split(" ").filter { it.isNotBlank() && it !in SMALL }.map { it.removeSuffix("s") }.toSet()
    internal fun alike(a: String, b: String): Boolean {
        val x = words(a)
        val y = words(b)
        // Taking one out and putting one in are different jobs
        if (("remove" in x) != ("remove" in y)) return false
        val nx = x.filter { it.all(Char::isDigit) }.toSet()
        val ny = y.filter { it.all(Char::isDigit) }.toSet()
        if (nx.isNotEmpty() && ny.isNotEmpty() && !nx.containsAll(ny) && !ny.containsAll(nx)) return false
        val both = x.intersect(y).size
        return both >= 2 && both >= 0.8 * minOf(x.size, y.size)
    }

    private const val ANSWERS = "Takeoff details:"
    private const val SKIPPED = "Still needed (skipped at the estimate):"

    /** Saves his answers in the scope notes. What he skipped goes under still needed. */
    fun putAnswers(notes: String, answers: List<Pair<String, String>>): String {
        val (said, skipped) = answers.partition { it.second.isNotBlank() }
        var out = notes.trim()
        // Answering a question he skipped last time clears it
        said.forEach { (q, _) -> out = out.lines().filterNot { it.trim() == "- ${q.trim()}" }.joinToString("\n") }
        out = out.replace(Regex(Regex.escape(SKIPPED) + """\s*(?=\n\s*\n|$)"""), "").trim()
        val left = skipped.map { "- ${it.first.trim()}" }.filter { it !in out.lines().map(String::trim) }
        return listOf(out, if (said.isEmpty()) "" else ANSWERS + "\n" + said.joinToString("\n") { "- ${it.first.trim()} ${it.second.trim()}" },
            if (left.isEmpty()) "" else SKIPPED + "\n" + left.joinToString("\n")).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    /** Pictures from every room before a second one from any, since only the first few are sent. [room] is the room's id, if filed. */
    fun <T> spread(photos: List<T>, room: (T) -> String?): List<T> {
        val piles = photos.groupBy(room).values.toList()
        return (0 until (piles.maxOfOrNull { it.size } ?: 0)).flatMap { i -> piles.mapNotNull { it.getOrNull(i) } }
    }
}
