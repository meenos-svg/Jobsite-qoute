package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookIdNormalizer
import java.util.Locale

/**
 * Finds a line item already on a quote that is the same thing as one about to be added,
 * so the estimator can combine quantities instead of ending up with two lines for it.
 *
 * Two lines are the same item when they share a Price Book id, or when their names match
 * (ignoring case, spacing and punctuation) and their units match. [compare] also finds close matches: lines worded
 * differently that could be the same work. Those are only ever a warning, never combined or deleted by the app.
 */
object DuplicateLineItemChecker {

    fun findDuplicate(
        existing: List<EstimateLineItemEntity>,
        itemName: String,
        unit: String,
        skuCode: String? = null
    ): EstimateLineItemEntity? {
        val sku = PriceBookIdNormalizer.normalize(skuCode)
        if (sku.isNotEmpty()) {
            existing.firstOrNull {
                PriceBookIdNormalizer.normalize(it.matchedSkuCode).equals(sku, ignoreCase = true) && !ProductKind.notTheSame(it.itemName, itemName)
            }?.let { return it }
        }
        val name = normalizeName(itemName)
        if (name.isEmpty()) return null
        val cleanUnit = normalizeUnit(unit)
        return existing.firstOrNull {
            normalizeName(it.itemName) == name && normalizeUnit(it.unit) == cleanUnit
        }
    }

    enum class Kind { SAME, CLOSE }

    /** What the check needs to know about a line, whether it's on the quote or still waiting on a review screen. */
    class Candidate(val name: String, val unit: String, val category: String, sku: String?) {
        internal val sku = PriceBookIdNormalizer.normalize(sku).lowercase(Locale.US)
        internal val plainName = normalizeName(name)
        internal val plainUnit = normalizeUnit(unit)
        internal val plainCategory = normalizeName(category)
        internal val sizes: List<String> = SIZE.findAll(name).map { it.value }.toList()
        internal val words: Set<String> = wordsOf(name)
        internal val actions: Set<String> = words.mapNotNull { ACTIONS[it] }.toSet()
        /** What the work is on, without the verb: "tear out existing drywall" is about "drywall". */
        internal val things: Set<String> = words.filterNot { it in ACTIONS || it in CONDITION }.toSet()
        internal val isTearOut get() = "tear" in actions

        constructor(line: EstimateLineItemEntity) : this(line.itemName, line.unit, line.category, line.matchedSkuCode)
    }

    /** One line's warning: the other lines on the quote it may repeat, surest first. */
    data class Flag(val kind: Kind, val others: List<EstimateLineItemEntity>)

    fun compare(a: Candidate, b: Candidate): Kind? {
        // One number on two different products is a wrong number, not a duplicate
        if (ProductKind.notTheSame(a.name, b.name)) return null
        if (a.sku.isNotEmpty() && a.sku == b.sku) return Kind.SAME
        if (a.plainName.isEmpty() || b.plainName.isEmpty()) return null
        if (a.plainName == b.plainName) return if (a.plainUnit == b.plainUnit) Kind.SAME else Kind.CLOSE
        return if (isClose(a, b)) Kind.CLOSE else null
    }

    private fun isClose(a: Candidate, b: Candidate): Boolean {
        // A 2x4x8 and a 2x4x10 are different items. A size left off one of them is not.
        if (!contains(a.sizes, b.sizes) && !contains(b.sizes, a.sizes)) return false
        // Tearing out drywall, hanging drywall and buying drywall are three lines on purpose
        if (a.actions.isEmpty() != b.actions.isEmpty()) return false
        if (a.actions.isNotEmpty() && a.actions.none { it in b.actions }) return false
        val bothTearOut = a.isTearOut && b.isTearOut
        if (OPPOSITES.any { differ(a.words, b.words, it) }) return false
        // Walls and ceilings are separate lines, except in demo, where one tear-out often takes in the other
        if (!bothTearOut && differ(a.words, b.words, SURFACES)) return false

        if (a.things.isNotEmpty() && overlap(a.things, b.things) >= 0.8) return true

        // Different things, but worded nearly alike in the same trade and unit
        if (a.plainUnit != b.plainUnit || a.plainCategory != b.plainCategory) return false
        if (a.sku.isNotEmpty() && b.sku.isNotEmpty()) return false
        return a.words.count { it in b.words } >= 3 && overlap(a.words, b.words) >= if (bothTearOut) 0.5 else 0.6
    }

    /** Warnings for a whole quote, by line id. Pairs in [dismissed] (see [pairKey]) stay quiet. */
    fun flags(lines: List<EstimateLineItemEntity>, dismissed: Set<String> = emptySet()): Map<Long, Flag> {
        val candidates = lines.map { Candidate(it) }
        val found = mutableMapOf<Long, MutableList<Pair<Kind, EstimateLineItemEntity>>>()
        for (i in lines.indices) for (j in i + 1 until lines.size) {
            val kind = compare(candidates[i], candidates[j]) ?: continue
            if (pairKey(lines[i], lines[j]) in dismissed) continue
            found.getOrPut(lines[i].id) { mutableListOf() } += kind to lines[j]
            found.getOrPut(lines[j].id) { mutableListOf() } += kind to lines[i]
        }
        return found.mapValues { (_, hits) ->
            val sorted = hits.sortedBy { it.first }
            Flag(sorted.first().first, sorted.map { it.second })
        }
    }

    /**
     * Names a pair of lines the estimator said are not duplicates. The names are part of it, so renaming either line
     * brings the check back.
     */
    fun pairKey(a: EstimateLineItemEntity, b: EstimateLineItemEntity): String =
        listOf(a, b).sortedBy { it.id }.joinToString("|") { "${it.id}:${normalizeName(it.itemName)}" }

    /**
     * Warnings for items waiting on an AI review screen, by position in [incoming]: each is checked against the lines
     * already on the quote and the items listed before it.
     */
    fun incomingWarnings(incoming: List<Candidate>, existing: List<Candidate>): Map<Int, String> =
        incoming.indices.mapNotNull { i ->
            val hits = existing.map { it to "already on this quote" } +
                incoming.take(i).map { it to "also in this list" }
            hits.mapNotNull { (other, where) -> compare(incoming[i], other)?.let { Triple(it, other, where) } }
                .minByOrNull { it.first }
                ?.let { (kind, other, where) ->
                    i to if (kind == Kind.SAME) "Same as \"${other.name}\", $where"
                    else "Close to \"${other.name}\", $where"
                }
        }.toMap()

    private val SIZE = Regex("\\d+/\\d+|\\d+(?:\\.\\d+)?")

    private val FILLER = setOf(
        "and", "of", "the", "a", "an", "for", "to", "with", "in", "on", "out", "or", "at", "by", "from", "per", "all", "up",
        "x", "ft", "feet", "foot", "inch", "inches", "lb", "lbs", "gal", "oz", "sq", "sf", "lf", "ea", "each"
    )
    private val CONDITION = setOf("existing", "new", "old")
    private val PHRASES = listOf(
        "sheet rock" to "drywall", "gypsum board" to "drywall", "gyp board" to "drywall", "wall board" to "drywall",
        "suspended ceiling" to "drop ceiling"
    )
    private val SAME_WORD = mapOf(
        "sheetrock" to "drywall", "gypsum" to "drywall", "wallboard" to "drywall",
        "demo" to "tear", "demolish" to "tear", "demolition" to "tear", "remove" to "tear", "removal" to "tear",
        "rip" to "tear", "gut" to "tear", "strip" to "tear",
        "haul" to "dispose", "disposal" to "dispose",
        "installation" to "install", "installing" to "install", "hang" to "install", "hanging" to "install"
    )
    private val ACTIONS = listOf("tear", "dispose", "install", "replace", "repair", "patch", "labor").associateWith { it }

    /** Naming two different ones of these means two different items. */
    private val OPPOSITES = listOf(
        setOf("interior", "exterior"),
        setOf("left", "right"),
        setOf("hot", "cold"),
        setOf("white", "black", "gray", "grey", "brown", "bronze", "chrome", "nickel"),
        setOf("elbow", "tee", "coupling", "cap", "adapter", "bushing", "valve"),
        setOf("joist", "rafter", "stud", "beam", "post", "header", "plate"),
        setOf("bathroom", "kitchen", "bedroom", "basement", "garage", "hallway", "laundry", "attic", "closet")
    )
    private val SURFACES = setOf("wall", "ceiling", "floor", "trim")

    private fun wordsOf(raw: String): Set<String> {
        val text = PHRASES.fold(normalizeName(raw)) { t, (from, to) -> t.replace(Regex("\\b$from\\b"), to) }
        return text.split(' ')
            .filter { w -> w.length > 1 && w.none(Char::isDigit) }
            .map { w -> if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w }
            .map { SAME_WORD[it] ?: it }
            .filterNot { it in FILLER }
            .toSet()
    }

    /** True when each names one of [group] that the other doesn't. */
    private fun differ(a: Set<String>, b: Set<String>, group: Set<String>): Boolean =
        (a - b).any { it in group } && (b - a).any { it in group }

    /** Share of words in common, 0 to 1. */
    private fun overlap(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else 2.0 * a.count { it in b } / (a.size + b.size)

    private fun contains(big: List<String>, small: List<String>): Boolean {
        val left = big.toMutableList()
        return small.all { left.remove(it) }
    }

    internal fun normalizeName(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    internal fun normalizeUnit(raw: String): String =
        normalizeName(raw).ifEmpty { "each" }
}
