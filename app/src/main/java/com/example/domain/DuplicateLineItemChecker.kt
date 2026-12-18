package com.example.domain

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookIdNormalizer
import java.util.Locale

/**
 * Finds a line item already on a quote that is the same thing as one about to be added,
 * so the estimator can combine quantities instead of ending up with two lines for it.
 *
 * Two lines are the same item when they share a Price Book id, or when their names match
 * (ignoring case, spacing and punctuation) and their units match.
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
                PriceBookIdNormalizer.normalize(it.matchedSkuCode).equals(sku, ignoreCase = true)
            }?.let { return it }
        }
        val name = normalizeName(itemName)
        if (name.isEmpty()) return null
        val cleanUnit = normalizeUnit(unit)
        return existing.firstOrNull {
            normalizeName(it.itemName) == name && normalizeUnit(it.unit) == cleanUnit
        }
    }

    internal fun normalizeName(raw: String): String =
        raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    internal fun normalizeUnit(raw: String): String =
        normalizeName(raw).ifEmpty { "each" }
}
