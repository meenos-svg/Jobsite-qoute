package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.GlobalSettings
import com.example.data.PriceBookIdNormalizer
import java.math.BigDecimal
import java.math.RoundingMode

enum class ScopeCommitMode {
    APPEND,
    REPLACE
}

data class StagedScopeReviewItem(
    val draftId: String,
    val isIncluded: Boolean = true,
    val category: String,
    val itemName: String,
    val qty: Double,
    val unit: String,
    val wastePct: Double,
    val unitMaterialCost: Double,
    val laborHours: Double,
    val confidence: ConfidenceLevel = ConfidenceLevel.MEDIUM,
    val needsVerification: Boolean = false,
    val verificationNote: String = "",
    val matchedSkuCode: String? = null,
    val matchedPriceBookName: String? = null,
    val priceSource: ScopePriceSource = ScopePriceSource.NONE,
    /** Labor-only lines (demo, install, haul-away) are expected to have no material cost. */
    val isLaborOnly: Boolean = false,
    /** Lowe's Item # found by the live price lookup or a supplier list (may not be in the Price Book yet). */
    val lowesItemNumber: String? = null,
    /** Set when this fills the blank price or hours on a line already on the quote, instead of adding one. */
    val fillsLineId: Long? = null,
    /** Lowe's items the lookup found that could be this one. None goes on the quote unless it's proven or picked. */
    val lowesChoices: List<LowesCandidate> = emptyList(),
    /** The contractor tapped [lowesItemNumber] himself. */
    val pickedAtLowes: Boolean = false,
    /** The unit price before Lowe's changed it, so picking another item doesn't keep the last one's price. */
    val costBeforeLowes: Double? = null,
    /** The name before the store's went on, so another pick starts from it and the Price Book still finds the item. */
    val nameBeforeLowes: String? = null,
    /** How [laborHours] was figured. */
    val laborReason: LaborReason? = null,
    /** What the store calls the product a typed list's price came from. */
    val foundAs: String = ""
) {
    /** The product the price is really for, when that isn't just [itemName] again. */
    val pricedAs: String?
        get() = (lowesChoices.firstOrNull { PriceBookIdNormalizer.sameNumber(it.itemNumber, lowesItemNumber) }?.title?.ifBlank { null }
            ?: matchedPriceBookName?.ifBlank { null } ?: foundAs.takeIf { unitMaterialCost > 0.0 }?.ifBlank { null })
            ?.takeUnless { it.equals(itemName, ignoreCase = true) }

    /** [lowesChoices] without the one that's already on. */
    val otherLowesChoices: List<LowesCandidate>
        get() = lowesChoices.filterNot { PriceBookIdNormalizer.sameNumber(it.itemNumber, lowesItemNumber) }
}

/** Where a staged item's unit price came from, shown on the review card. */
enum class ScopePriceSource(val label: String) {
    PRICE_BOOK("Price Book"),
    SUPPLIER_LIST("Supplier list"),
    LOCAL_WEB("Local store price"),
    AI_ESTIMATE("AI price estimate"),
    NONE("No price")
}

data class PendingScopeReviewSession(
    val targetEstimateId: Long,
    val targetEstimateTitle: String,
    val sourceLabel: String,
    val existingLineCount: Int,
    val items: List<StagedScopeReviewItem>,
    val commitMode: ScopeCommitMode = ScopeCommitMode.APPEND,
    val quickNoteIdsToMarkConverted: List<Long> = emptyList(),
    val appendToScopeNotesText: String? = null,
    val openEstimateTabOnCommit: Boolean = true,
    /** Questions the AI asked about missing details; answering them re-runs the takeoff. */
    val clarifyingQuestions: List<String> = emptyList(),
    /** Optional upgrades the AI suggests; each can be added to the list with one tap. */
    val addOnSuggestions: List<com.example.data.AddOnSuggestion> = emptyList(),
    /** When true, priced items not yet in the Price Book are added to it (with their Lowe's #) on commit. */
    val saveNewItemsToPriceBook: Boolean = true,
    /** The list only adds to what's on the quote, so replacing the quote with it isn't offered. */
    val addOnly: Boolean = false,
    /** Typed as a list in the Add Item sheet. */
    val fromItemList: Boolean = false
)

data class CalculatedStagedScopeItem(
    val item: StagedScopeReviewItem,
    val billedQty: Int,
    val lineMaterialCost: BigDecimal,
    val lineLaborCost: BigDecimal
)

data class StagedScopeCategorySummary(
    val category: String,
    val includedCount: Int,
    val totalCount: Int,
    val totalBilledUnits: Int,
    val unitSummary: String,
    val materialSubtotal: BigDecimal,
    val totalLaborHours: Double,
    val unpricedCount: Int
)

data class ScopeReviewSummary(
    val includedItemCount: Int = 0,
    val totalItemCount: Int = 0,
    val excludedItemCount: Int = 0,
    val unpricedIncludedCount: Int = 0,
    val verificationIncludedCount: Int = 0,
    val matchedIncludedCount: Int = 0,
    val totalRawQuantity: Double = 0.0,
    val totalBilledUnits: Int = 0,
    val unitQuantityBreakdown: String = "",
    val totalMaterialCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalLaborHours: Double = 0.0,
    val estimatedLaborCost: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val categorySummaries: List<StagedScopeCategorySummary> = emptyList(),
    val calculatedItemsById: Map<String, CalculatedStagedScopeItem> = emptyMap()
)

/**
 * Deterministic pre-commit material & quantity aggregator for AI-extracted scope items.
 * Shares exact waste-rounding (`EstimateCalculator.computeBilledQty`) and BigDecimal currency
 * rules with the final estimate engine so compiled totals match to the penny.
 */
object ScopeReviewAggregator {

    fun summarize(
        items: List<StagedScopeReviewItem>,
        settings: GlobalSettings
    ): ScopeReviewSummary {
        if (items.isEmpty()) return ScopeReviewSummary()

        val baseHourly = bd(settings.hourlyLaborRate.coerceAtLeast(0.0))
        val emergencyMult = bd(settings.safeEmergencyMultiplier)
        val effectiveHourlyRate = baseHourly.multiply(emergencyMult).setScale(2, RoundingMode.HALF_UP)

        val plumbingRate = settings.plumbingLaborRate?.let { bd(it.coerceAtLeast(0.0)).multiply(emergencyMult).setScale(2, RoundingMode.HALF_UP) }

        val calculatedById = LinkedHashMap<String, CalculatedStagedScopeItem>(items.size)
        var includedCount = 0
        var unpricedIncluded = 0
        var verifyIncluded = 0
        var matchedIncluded = 0
        var rawQtySum = 0.0
        var billedUnitsSum = 0
        var totalMatCost = BigDecimal.ZERO
        var totalLabCost = BigDecimal.ZERO
        var totalLaborHrs = 0.0
        val allIncludedUnitPairs = mutableListOf<Pair<Int, String>>()

        items.forEach { item ->
            val safeQty = item.qty.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 } ?: 0.0
            val safeWaste = item.wastePct.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 } ?: 0.0
            val safeCost = item.unitMaterialCost.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 } ?: 0.0
            val safeHours = item.laborHours.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 } ?: 0.0

            val billedQty = EstimateCalculator.computeBilledQty(safeQty, safeWaste)
            val lineMat = bd(billedQty.toDouble()).multiply(bd(safeCost)).setScale(2, RoundingMode.HALF_UP)
            val rate = plumbingRate?.takeIf { PlumbingRate.isPlumbing(item.category, item.itemName) } ?: effectiveHourlyRate
            val lineLab = bd(safeHours).multiply(rate).setScale(2, RoundingMode.HALF_UP)

            calculatedById[item.draftId] = CalculatedStagedScopeItem(
                item = item,
                billedQty = billedQty,
                lineMaterialCost = lineMat,
                lineLaborCost = lineLab
            )

            if (item.isIncluded) {
                includedCount += 1
                if (safeCost <= 0.0 && billedQty > 0) unpricedIncluded += 1
                if (item.needsVerification) verifyIncluded += 1
                if (!item.matchedSkuCode.isNullOrBlank()) matchedIncluded += 1
                rawQtySum += safeQty
                billedUnitsSum += billedQty
                totalMatCost = totalMatCost.add(lineMat)
                totalLabCost = totalLabCost.add(lineLab)
                totalLaborHrs += safeHours
                if (billedQty > 0) {
                    allIncludedUnitPairs.add(billedQty to item.unit.ifBlank { "each" })
                }
            }
        }

        val categorySummaries = items
            .groupBy { it.category.trim().ifBlank { "General" } }
            .map { (cat, catItems) ->
                val includedInCat = catItems.filter { it.isIncluded }
                var catMat = BigDecimal.ZERO
                var catBilledUnits = 0
                var catLaborHrs = 0.0
                var catUnpriced = 0
                val catUnitPairs = mutableListOf<Pair<Int, String>>()

                includedInCat.forEach { item ->
                    val calc = calculatedById[item.draftId] ?: return@forEach
                    catMat = catMat.add(calc.lineMaterialCost)
                    catBilledUnits += calc.billedQty
                    catLaborHrs += item.laborHours.coerceAtLeast(0.0)
                    if (item.unitMaterialCost <= 0.0 && calc.billedQty > 0) {
                        catUnpriced += 1
                    }
                    if (calc.billedQty > 0) {
                        catUnitPairs.add(calc.billedQty to item.unit.ifBlank { "each" })
                    }
                }

                StagedScopeCategorySummary(
                    category = cat,
                    includedCount = includedInCat.size,
                    totalCount = catItems.size,
                    totalBilledUnits = catBilledUnits,
                    unitSummary = formatUnitBreakdown(catUnitPairs, maxGroups = 2),
                    materialSubtotal = catMat.setScale(2, RoundingMode.HALF_UP),
                    totalLaborHours = catLaborHrs,
                    unpricedCount = catUnpriced
                )
            }
            .sortedWith(
                compareByDescending<StagedScopeCategorySummary> { it.materialSubtotal }
                    .thenByDescending { it.includedCount }
                    .thenBy { it.category.lowercase() }
            )

        return ScopeReviewSummary(
            includedItemCount = includedCount,
            totalItemCount = items.size,
            excludedItemCount = (items.size - includedCount).coerceAtLeast(0),
            unpricedIncludedCount = unpricedIncluded,
            verificationIncludedCount = verifyIncluded,
            matchedIncludedCount = matchedIncluded,
            totalRawQuantity = rawQtySum,
            totalBilledUnits = billedUnitsSum,
            unitQuantityBreakdown = formatUnitBreakdown(allIncludedUnitPairs, maxGroups = 4),
            totalMaterialCost = totalMatCost.setScale(2, RoundingMode.HALF_UP),
            totalLaborHours = totalLaborHrs,
            estimatedLaborCost = totalLabCost.setScale(2, RoundingMode.HALF_UP),
            categorySummaries = categorySummaries,
            calculatedItemsById = calculatedById
        )
    }

    internal fun formatUnitBreakdown(
        entries: List<Pair<Int, String>>,
        maxGroups: Int = 4
    ): String {
        if (entries.isEmpty()) return "0 units"
        val grouped = LinkedHashMap<String, Int>()
        entries.forEach { (qty, rawUnit) ->
            if (qty <= 0) return@forEach
            val normalized = normalizeUnitKey(rawUnit)
            grouped[normalized] = (grouped[normalized] ?: 0) + qty
        }
        if (grouped.isEmpty()) return "0 units"
        val sorted = grouped.entries.sortedByDescending { it.value }
        val top = sorted.take(maxGroups)
        val remainingCount = (sorted.size - top.size).coerceAtLeast(0)
        val formatted = top.joinToString(" • ") { (unit, count) ->
            "$count ${pluralizeUnit(unit, count)}"
        }
        return if (remainingCount > 0) "$formatted • +$remainingCount more" else formatted
    }

    private fun normalizeUnitKey(rawUnit: String): String {
        val clean = rawUnit.trim().lowercase()
        return when {
            clean.isBlank() -> "each"
            clean == "boards" -> "board"
            clean == "sheets" -> "sheet"
            clean == "boxes" -> "box"
            clean == "bags" -> "bag"
            clean == "buckets" -> "bucket"
            clean == "rolls" -> "roll"
            clean == "bundles" -> "bundle"
            clean == "tubes" -> "tube"
            clean == "ea" -> "each"
            else -> clean
        }
    }

    private fun pluralizeUnit(unitKey: String, count: Int): String {
        if (count == 1) return unitKey
        return when (unitKey) {
            "each", "sq ft", "ln ft", "ft", "gal", "lb", "lbs" -> unitKey
            "box" -> "boxes"
            else -> if (unitKey.endsWith("s")) unitKey else "${unitKey}s"
        }
    }

    private fun bd(value: Double): BigDecimal =
        if (value.isNaN() || value.isInfinite()) BigDecimal.ZERO else BigDecimal.valueOf(value)
}
