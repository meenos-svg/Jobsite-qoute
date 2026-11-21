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

        // 1. Direct lowes_item_number match (exact first to preserve leading zeros, then case-insensitive)
        val normalizedHint = PriceBookIdNormalizer.normalize(skuHint)
        if (normalizedHint.isNotBlank()) {
            priceBook.firstOrNull { PriceBookIdNormalizer.normalize(it.lowes_item_number) == normalizedHint }
                ?.let { return it }
            priceBook.firstOrNull { PriceBookIdNormalizer.normalize(it.lowes_item_number).equals(normalizedHint, ignoreCase = true) }
                ?.let { return it }
            // Also match purely numeric IDs if one side omitted leading zeros (e.g., "142891" vs "00142891")
            if (normalizedHint.all { it.isDigit() }) {
                val strippedHint = normalizedHint.trimStart('0').ifEmpty { "0" }
                priceBook.firstOrNull { pb ->
                    val pbId = PriceBookIdNormalizer.normalize(pb.lowes_item_number)
                    pbId.all { it.isDigit() } && pbId.trimStart('0').ifEmpty { "0" } == strippedHint
                }?.let { return it }
            }
        }

        // 2. Exact normalized name match
        val normTarget = normalize(itemName)
        if (normTarget.isBlank()) return null
        priceBook.firstOrNull { normalize(it.itemName) == normTarget }?.let { return it }

        // 3. Substring containment for close product titles
        val targetTokens = tokenize(itemName)
        if (targetTokens.isEmpty()) return null

        var bestItem: PriceBookItemEntity? = null
        var bestScore = 0.0

        val normCat = category.trim().lowercase()

        for (candidate in priceBook) {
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

    private fun normalize(text: String): String =
        text.lowercase()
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
        val lower = text.lowercase()
        val regex = Regex("""\b(\d+x\d+(?:x\d+)?|\d+/\d+|\d+-\d+/\d+)\b""")
        return regex.findAll(lower).map { it.value }.toSet()
    }
}
