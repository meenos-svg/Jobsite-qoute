package com.example.domain

import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity

/**
 * Deterministic local matcher connecting AI-extracted scope items and receipt entries
 * against the saved Price Book at $0 lookup cost.
 */
object PriceBookMatcher {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "of", "in", "inch", "ft", "foot", "feet",
        "standard", "prime", "grade", "x", "by", "ct", "count", "w", "per"
    )

    fun findBestMatch(
        itemName: String,
        category: String,
        skuHint: String? = null,
        priceBook: List<PriceBookItemEntity>
    ): PriceBookItemEntity? {
        if (priceBook.isEmpty()) return null

        // 1. Direct lowes_item_number match
        findByNumber(skuHint, priceBook)?.takeUnless { ProductKind.notTheSame(itemName, it.itemName) || (ProductKind.either(itemName) && !it.isCustomItemId && normalize(it.itemName) != normalize(itemName)) }?.let { return it }

        // 2. Exact normalized name match
        val normTarget = normalize(itemName)
        if (normTarget.isBlank()) return null
        val candidates = priceBook.filter { DoorHand.mayMatch(itemName, it) }
        val sameName = candidates.filter { normalize(it.itemName) == normTarget }
        (sameName.firstOrNull { !it.isCustomItemId } ?: sameName.firstOrNull())?.let { return it }

        // A name for two products ("Composite / Wood") is nobody's match but its own
        if (ProductKind.either(itemName)) return null

        // 3. Substring containment for close product titles
        val targetTokens = tokenize(itemName)
        if (targetTokens.isEmpty()) return null

        var bestItem: PriceBookItemEntity? = null
        var bestScore = 0.0

        val normCat = category.trim().lowercase()

        for (candidate in candidates) {
            if (ProductKind.notTheSame(itemName, candidate.itemName)) continue
            val candTokens = tokenize(candidate.itemName)
            if (candTokens.isEmpty()) continue

            val intersection = targetTokens.intersect(candTokens)
            if (intersection.isEmpty()) continue

            val union = targetTokens.union(candTokens)
            var score = intersection.size.toDouble() / union.size.toDouble()

            // Boost when key dimensional specs (e.g. 2x4, 4x8, 5/8, 6x6, 3-1/8) match
            val targetDims = extractDimensions(itemName)
            val candDims = extractDimensions(candidate.itemName)
            if (targetDims.isNotEmpty() && candDims.isNotEmpty()) {
                val dimOverlap = targetDims.intersect(candDims)
                if (dimOverlap.isNotEmpty()) {
                    score += 0.25
                } else {
                    // Different lumber/sheet dimension shouldn't falsely match
                    score -= 0.30
                }
            }

            // Small bonus when category matches
            if (normCat.isNotBlank() && candidate.category.trim().lowercase() == normCat) {
                score += 0.10
            }

            if (score > bestScore) {
                bestScore = score
                bestItem = candidate
            }
        }

        return if (bestScore >= 0.42) bestItem else null
    }

    /** The Price Book item with this number: exact first, then the same number with leading zeros or case off. */
    fun findByNumber(number: String?, priceBook: List<PriceBookItemEntity>): PriceBookItemEntity? {
        val wanted = PriceBookIdNormalizer.normalize(number).ifBlank { return null }
        return priceBook.firstOrNull { PriceBookIdNormalizer.normalize(it.lowes_item_number) == wanted }
            ?: priceBook.firstOrNull { PriceBookIdNormalizer.sameNumber(it.lowes_item_number, wanted) }
    }

    /**
     * What to save when someone types [typed] in the item number box of a line that had [current]. A number that's in
     * the Price Book is saved the way the book writes it, so later price updates find the line. Our own CUSTOM-XXXX
     * codes aren't shown in the box, so leaving it blank keeps one; blanking out a store number removes it.
     */
    fun itemNumberToSave(typed: String, current: String?, priceBook: List<PriceBookItemEntity>): String? {
        val number = PriceBookIdNormalizer.normalize(typed)
        return when {
            number.isNotBlank() -> findByNumber(number, priceBook)?.lowes_item_number ?: number
            PriceBookIdNormalizer.isCustomId(current) -> current
            else -> null
        }
    }

    /** Words that say what is being done, not what material it is, so they don't help pick Price Book items. */
    private val JOB_WORDS = setOf(
        "install", "installed", "replace", "replacing", "remove", "removal", "haul", "away", "new", "old", "existing",
        "need", "needs", "want", "wants", "job", "work", "customer", "client", "about", "around", "total", "long", "high", "tall"
    )

    /** The first four letters of a word, so "fence", "fencing" and "fences" count as the same thing. */
    private fun stems(text: String): Set<String> =
        tokenize(text).filter { it !in JOB_WORDS && it.any(Char::isLetter) }.map { it.take(4) }.toSet()

    /**
     * The Price Book items worth showing the AI for this job, most relevant first, at most [limit].
     *
     * The whole Price Book is on the phone, but the AI can only read a short list, and a small on-device model reads an
     * even shorter one. Instead of the first items in the book, this picks the ones whose name or category shares
     * words with the job notes (a fence job gets pickets, posts, gates and concrete). If the notes say too little to
     * fill the list, the rest of the book follows in its usual order, so nothing gets worse than before.
     */
    fun relevantFor(jobText: String, priceBook: List<PriceBookItemEntity>, limit: Int): List<PriceBookItemEntity> {
        if (limit <= 0 || priceBook.isEmpty()) return emptyList()
        val wanted = stems(jobText)
        if (wanted.isEmpty()) return priceBook.take(limit)
        val scored = priceBook.mapIndexed { index, item ->
            val nameHits = stems(item.itemName).count { it in wanted }
            val categoryHit = if (stems(item.category).any { it in wanted }) 1 else 0
            Triple(item, nameHits * 2 + categoryHit, index)
        }
        val hits = scored.filter { it.second > 0 }.sortedWith(compareByDescending<Triple<PriceBookItemEntity, Int, Int>> { it.second }.thenBy { it.third })
        val rest = scored.filter { it.second == 0 }
        return (hits + rest).take(limit).map { it.first }
    }

    private val SIZE_UNIT = """\s*-?\s*(?:in\b\.?|ft\b\.?|"|')?"""
    /** Lumber the way a store titles it: "2-in x 4-in x 96-in". */
    private val STORE_SIZE = Regex("""(?<![\d/.-])(\d+)$SIZE_UNIT\s*x\s*(\d+)$SIZE_UNIT\s*x\s*(\d+)(?![\d/.]|\s*-?\s*\d)\s*-?\s*(in\b|ft\b|"|')?\.?""")

    /** Writes a three-part size the way contractors do, so "2-in x 4-in x 96-in" and "2x4x8" are the same board. */
    private fun plainSizes(text: String): String = STORE_SIZE.replace(text.lowercase().replace('×', 'x')) { m ->
        val (a, b, c, unit) = m.destructured
        val length = c.toIntOrNull() ?: return@replace m.value
        val inches = unit == "in" || unit == "\""
        "${a}x${b}x${if (inches && length >= 72 && length % 12 == 0) length / 12 else length} "
    }

    internal fun normalize(text: String): String =
        plainSizes(text)
            .replace(Regex("(?<=[a-z])-(?=[a-z])"), " ")
            .replace(Regex("[^a-z0-9/\\-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun tokenize(text: String): Set<String> =
        normalize(text)
            .split(" ")
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()

    private fun extractDimensions(text: String): Set<String> {
        val lower = plainSizes(text)
        val regex = Regex("""\b(\d+x\d+(?:x\d+)?|\d+/\d+|\d+-\d+/\d+)\b""")
        return regex.findAll(lower).map { it.value }.toSet()
    }
}
