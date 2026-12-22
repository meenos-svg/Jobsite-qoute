package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity

/** Lines on a quote whose price should be looked at before it goes to the client. */
object OldPrices {
    /** Lines with no material price or labor at all, and lines tied to a Price Book item older than its 14 days. */
    fun find(lines: List<EstimateLineItemEntity>, priceBook: List<PriceBookItemEntity>, nowMs: Long): List<EstimateLineItemEntity> {
        val oldSkus = priceBook.filter { it.isStale(nowMs) }.map { it.lowes_item_number }.toSet()
        return lines.filter {
            if (it.unitMaterialCost <= 0.0) it.laborHours <= 0.0 else it.matchedSkuCode in oldSkus
        }
    }
}
