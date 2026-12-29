package com.example.domain

import com.example.data.ChangeOrderEntity
import com.example.data.EstimateLineItemEntity
import java.util.Locale

/**
 * Reads "12 sheets of drywall, 2 buckets of mud" and counts it against the quote. It only counts an item when the words
 * fit exactly one line and the units agree; anything else stays in the log as typed, uncounted, because a wrong count
 * is worse than none.
 */
object MaterialUse {
    data class QuoteItem(val name: String, val unit: String, val qty: Double)

    data class Used(val item: QuoteItem, val soFar: Double) {
        val over: Double get() = (soFar - item.qty).coerceAtLeast(0.0)
        fun text() = "${item.name}: ${DailyLog.num(soFar)} of ${DailyLog.num(item.qty)} ${item.unit}".trim() +
            " used so far" + if (over > 0.0) ", ${DailyLog.num(over)} over" else ""
    }

    /** Material lines in the quote and its approved change orders, waste included. The same item on two lines adds up. */
    fun quoteItems(lines: List<EstimateLineItemEntity>, changeOrders: List<ChangeOrderEntity>): List<QuoteItem> =
        (lines + changeOrders.filter { it.isApproved }.flatMap { co -> co.items().map { it.toEstimateLineItemEntity(co.estimateId) } })
            // Hours with no material cost is labor, not something to use up
            .filter { it.itemName.isNotBlank() && it.qty > 0.0 && (it.unitMaterialCost > 0.0 || it.laborHours <= 0.0) }
            .groupBy { it.itemName.trim().lowercase(Locale.US) to (family(it.unit) ?: it.unit.trim().lowercase(Locale.US)) }
            .values.map { same ->
                QuoteItem(same[0].itemName.trim(), same[0].unit.trim(), same.sumOf { EstimateCalculator.computeBilledQty(it.qty, it.wastePct) }.toDouble())
            }

    /** How many of each quote item [answer] says were used. */
    fun counts(answer: String, quote: List<QuoteItem>): Map<QuoteItem, Double> {
        val counts = linkedMapOf<QuoteItem, Double>()
        if (answer == DailyLog.NONE) return counts
        answer.lines().forEach { line ->
            val picked = PICKED.matchEntire(line.trim())
            val exact = picked?.let { m -> quote.singleOrNull { it.name.equals(m.groupValues[1].trim(), ignoreCase = true) } }
            if (exact != null) counts.merge(exact, picked.groupValues[2].toDouble(), Double::plus)
            else line.split(SPLIT).forEach { part -> countOf(part, quote)?.let { (item, n) -> counts.merge(item, n, Double::plus) } }
        }
        return counts
    }

    /** Quote items to offer while typing: the ones that fit the words being typed, else the first few. */
    fun suggestions(answer: String, quote: List<QuoteItem>, limit: Int = 6): List<QuoteItem> {
        val typed = words(typing(answer, quote).words)
        val picked = answer.lines().mapNotNull { PICKED.matchEntire(it.trim())?.groupValues?.get(1)?.trim()?.lowercase(Locale.US) }
        return quote.filter { it.name.lowercase(Locale.US) !in picked }
            .filter { item -> val name = words(item.name); typed.all { t -> name.any { it.startsWith(t) } } }.take(limit)
    }

    /** [answer] with [item] in place of the words being typed, ready for its count: "12 dry" becomes "Drywall 4x8: 12". */
    fun pick(answer: String, item: QuoteItem, quote: List<QuoteItem>): String {
        val now = typing(answer, quote)
        return listOf(now.before, "${item.name}: ${now.count?.let(DailyLog::num).orEmpty()}").filter { it.isNotBlank() }.joinToString("\n")
    }

    private class Typing(val before: String, val count: Double?, val words: String)

    /** Splits off the item still being typed. One that already counts is finished, so the next one starts fresh. */
    private fun typing(answer: String, quote: List<QuoteItem>): Typing {
        val line = answer.lines().last()
        val part = line.split(SPLIT).last()
        if (PICKED.matches(line.trim()) || countOf(part, quote) != null) return Typing(answer.trimEnd(), null, "")
        val (count, _, rest) = read(part)
        return Typing(answer.removeSuffix(part).trimEnd().trimEnd(',', ';').removeSuffix(" and"), count, rest)
    }

    /** "12 sheets of drywall" as 12, sheet, "of drywall". */
    private fun read(raw: String): Triple<Double?, String?, String> {
        val all = raw.lowercase(Locale.US).trim().trimEnd('.').split(Regex("\\s+")).dropWhile { it in LEAD_INS }
        val count = all.firstOrNull()?.let { it.replace(",", "").toDoubleOrNull() ?: NUMBER_WORDS[it] }
        val rest = if (count == null) all else all.drop(1)
        val unit = if (count == null) null else rest.firstOrNull()?.let(::family)
        return Triple(count, unit, (if (unit == null) rest else rest.drop(1)).joinToString(" "))
    }

    private fun countOf(raw: String, quote: List<QuoteItem>): Pair<QuoteItem, Double>? {
        val (count, unit, rest) = read(raw)
        val qty = count?.takeIf { it > 0.0 } ?: return null
        val typed = words(rest)
        if (typed.none { it.any(Char::isLetter) }) return null
        val fits = quote.filter { words(it.name).containsAll(typed) }
        val item = fits.singleOrNull() ?: fits.singleOrNull { words(it.name) == typed } ?: return null
        return if (sameUnit(unit, family(item.unit))) item to qty else null
    }

    private fun sameUnit(typed: String?, quoted: String?): Boolean = when {
        typed == quoted -> true
        // "12 drywall" is 12 of whatever it's sold by, unless it's sold by the foot
        typed == null || typed == "each" -> quoted !in MEASURED
        // "12 sheets" of something quoted as "each"
        quoted == "each" -> typed !in MEASURED
        else -> false
    }

    private val MEASURED = setOf("lf", "sf", "sy", "cy", "sq", "lb", "gal")
    private val UNITS = mapOf(
        "each" to "each ea pc pcs piece pieces unit units", "sheet" to "sheet sheets sht shts", "box" to "box boxes bx",
        "bag" to "bag bags", "bucket" to "bucket buckets pail pails", "roll" to "roll rolls", "bundle" to "bundle bundles bdl",
        "tube" to "tube tubes", "pack" to "pack packs pk package packages", "lf" to "lf ft foot feet lnft",
        "sf" to "sf sqft sq.ft. sq.ft", "sy" to "sy sqyd", "cy" to "cy yard yards yd yds", "sq" to "sq square squares",
        "lb" to "lb lbs pound pounds", "gal" to "gal gallon gallons"
    ).flatMap { (family, names) -> names.split(" ").map { it to family } }.toMap()

    private fun family(unit: String): String? = UNITS[unit.trim().lowercase(Locale.US).trimEnd('.')]
        ?: UNITS[unit.trim().lowercase(Locale.US).replace(Regex("[ .]"), "")]

    private val NUMBER_WORDS = ("one two three four five six seven eight nine ten eleven twelve".split(" ")
        .mapIndexed { i, w -> w to i + 1.0 } + listOf("a" to 1.0, "an" to 1.0)).toMap()
    private val LEAD_INS = setOf("we", "i", "used", "about", "around", "and", "also", "plus", "put", "up", "in", "hung")
    private val FILLER = setOf("of", "the", "in", "inch", "for", "on", "more", "x")

    /** A picked quote item: "1/2 in. Drywall 4x8: 12". */
    private val PICKED = Regex("""(.+):\s*(\d+(?:\.\d+)?)(?:\s+\S+)?""")
    /** Between items: a comma, or an "and" with a count after it. */
    private val SPLIT = Regex("""[;,]\s+|\s+and\s+(?=(?:\d|a |an |one |two |three |four |five |six |seven |eight |nine |ten |eleven |twelve ))""", RegexOption.IGNORE_CASE)

    private fun words(text: String): Set<String> = text.lowercase(Locale.US).replace(Regex("[\"'()]|-(?=in)"), " ")
        .split(Regex("[^a-z0-9/.]+")).map { it.trim('.', '/') }.filter { it.isNotBlank() && it !in FILLER }
        .map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss") && it.any(Char::isLetter)) it.dropLast(1) else it }.toSet()
}
