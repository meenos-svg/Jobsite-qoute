package com.example.domain

import com.example.data.EstimateLineItemEntity
import java.util.Locale

/** What the AI wants to know before it builds the estimate, and which quote it's for. */
data class WalkQuestions(val estimateId: Long, val questions: List<String>)

/**
 * The AI Estimate on a quote that has a walk-through. What he counted stands: the AI only fills blank prices and hours
 * on those lines and adds what's missing. It asks about what he may have forgotten first.
 */
object WalkEstimate {
    fun applies(lines: List<EstimateLineItemEntity>): Boolean = lines.any { it.verificationNote.startsWith(WalkBuilder.FROM) }

    private fun fromWalk(l: EstimateLineItemEntity) = l.verificationNote.startsWith(WalkBuilder.FROM)
    /** A size he hasn't picked, or a made-to-order door, has no price to look up. */
    private val OPEN = Regex("""\bnot picked\b|\bcustom\b""", RegexOption.IGNORE_CASE)
    fun needsPrice(l: EstimateLineItemEntity) = fromWalk(l) && l.unitMaterialCost <= 0.0 && WalkBuilder.NO_PRICE in l.verificationNote && !OPEN.containsMatchIn(l.itemName)
    fun needsHours(l: EstimateLineItemEntity) = fromWalk(l) && l.laborHours <= 0.0 && WalkBuilder.NO_HOURS in l.verificationNote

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
        val note = line.verificationNote.let { if (price) it.replace(WalkBuilder.NO_PRICE, if (s.priceSource == ScopePriceSource.AI_ESTIMATE) "AI price, check it." else "") else it }
            .let { if (hours) it.replace(WalkBuilder.NO_HOURS, "AI hours.") else it }.replace(Regex(" {2,}"), " ").trim()
        return line.copy(qty = if (s.qty > 0) s.qty else line.qty, unitMaterialCost = if (price) s.unitMaterialCost else line.unitMaterialCost, laborHours = if (hours) s.laborHours else line.laborHours,
            matchedSkuCode = if (price) s.matchedSkuCode ?: s.lowesItemNumber ?: line.matchedSkuCode else line.matchedSkuCode, verificationNote = note)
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
