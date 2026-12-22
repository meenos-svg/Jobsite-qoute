package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import kotlin.math.abs

/** Lines on a quote whose price should be looked at before it goes to the client. */
object OldPrices {
    /** A line on the quote and, in plain words, what's wrong with its price. */
    data class Flag(val line: EstimateLineItemEntity, val why: String)

    /**
     * Lines with no material price or labor at all, and lines still carrying a Price Book price older than its 14 days.
     * A price typed on the line itself isn't the Price Book's, so the age of the Price Book item doesn't matter for it.
     */
    fun find(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long): List<Flag> {
        val old = priceBook.filter { it.unitCost > 0.0 && it.isStale(nowMs) }.associateBy { it.lowes_item_number }
        return lines.mapNotNull { line ->
            if (line.unitMaterialCost <= 0.0) {
                if (line.laborHours <= 0.0) Flag(line, "no price") else null
            } else {
                old[line.matchedSkuCode]?.takeIf { abs(it.unitCost - line.unitMaterialCost) < 0.005 }?.let { Flag(line, why(it, nowMs)) }
            }
        }
    }

    private fun why(item: PriceBookItemEntity, nowMs: Long): String =
        if (AI_GUESS_NOTE in item.sourceNote) "AI guess, never looked up"
        else "price is ${(nowMs - item.lastUpdated) / 86_400_000L} days old"

    /** Saved on a Price Book item whose price the AI made up. */
    const val AI_GUESS_NOTE = "AI price estimate"
}
