package com.example.domain

import com.example.data.ConfidenceLevel
import com.example.data.ConstructionCategories
import com.example.data.EstimateLineItemEntity
import com.example.data.ExtractedLineItem
import com.example.data.PriceBookItemEntity
import kotlin.math.abs

/**
 * Raw quantity/labor adjustment proposed by Gemini for an existing EstimateLineItemEntity.
 */
data class RawScopeModificationUpdate(
    val lineItemId: Long,
    val newQty: Double,
    val newLaborHours: Double? = null,
    val reason: String = ""
)

/**
 * Raw structured delta returned by Gemini for a non-destructive scope modification request.
 */
data class RawScopeModificationResult(
    val itemsToAdd: List<ExtractedLineItem>,
    val itemsToUpdate: List<RawScopeModificationUpdate>,
    val assistantNote: String = ""
)

/**
 * Resolved line-item addition ready for inline preview and non-destructive commit.
 */
data class ProposedScopeAddition(
    val category: String,
    val itemName: String,
    val qty: Double,
    val unit: String,
    val wastePct: Double,
    val unitMaterialCost: Double,
    val laborHours: Double,
    val confidence: ConfidenceLevel,
    val needsVerification: Boolean,
    val verificationNote: String,
    val matchedSkuCode: String? = null,
    val matchedPriceBookName: String? = null
)

/**
 * Resolved quantity / labor adjustment on an existing line item (never deletes).
 */
data class ProposedScopeQuantityUpdate(
    val lineItemId: Long,
    val itemName: String,
    val category: String,
    val unit: String,
    val oldQty: Double,
    val newQty: Double,
    val oldLaborHours: Double,
    val newLaborHours: Double,
    val reason: String = "",
    /** Set when the line is swapped for a different product (e.g. 4x4 post -> 6x6 post). */
    val newItemName: String? = null,
    val newUnitMaterialCost: Double? = null
)

/**
 * Staged inline preview for "Modify / Add to Scope with AI".
 */
data class PendingScopeModification(
    val estimateId: Long,
    val instruction: String,
    val assistantNote: String = "",
    val additions: List<ProposedScopeAddition> = emptyList(),
    val updates: List<ProposedScopeQuantityUpdate> = emptyList()
) {
    val totalChangesCount: Int
        get() = additions.size + updates.size

    val hasChanges: Boolean
        get() = additions.isNotEmpty() || updates.isNotEmpty()
}

/**
 * Deterministic resolver for non-destructive AI scope modifications.
 * Enforces:
 * 1. Existing items are NEVER deleted (updates require a matching existing ID and strictly positive qty).
 * 2. Untouched existing items are completely ignored and preserved as-is.
 * 3. Every proposed addition is deterministically matched against the Company Price Book
 *    using `matchedLowesItemNumber` hint first, then name/category fuzzy match.
 */
object ScopeModifierEngine {

    fun resolve(
        estimateId: Long,
        instruction: String,
        raw: RawScopeModificationResult,
        existingLines: List<EstimateLineItemEntity>,
        priceBook: List<PriceBookItemEntity>
    ): PendingScopeModification {
        val existingById = existingLines.associateBy { it.id }

        // Deduplicate updates by lineItemId (last valid wins), strictly enforcing positive qty
        val updatesById = LinkedHashMap<Long, ProposedScopeQuantityUpdate>()
        raw.itemsToUpdate.forEach { proposed ->
            val existing = existingById[proposed.lineItemId] ?: return@forEach
            val sanitizedQty = proposed.newQty
            if (sanitizedQty.isNaN() || sanitizedQty.isInfinite() || sanitizedQty <= 0.0) {
                return@forEach
            }
            val sanitizedLabor = when {
                proposed.newLaborHours == null -> existing.laborHours
                proposed.newLaborHours.isNaN() || proposed.newLaborHours.isInfinite() || proposed.newLaborHours < 0.0 -> existing.laborHours
                else -> proposed.newLaborHours
            }
            val qtyChanged = abs(sanitizedQty - existing.qty) > 0.0001
            val laborChanged = abs(sanitizedLabor - existing.laborHours) > 0.0001
            if (!qtyChanged && !laborChanged) return@forEach

            updatesById[existing.id] = ProposedScopeQuantityUpdate(
                lineItemId = existing.id,
                itemName = existing.itemName,
                category = existing.category,
                unit = existing.unit.ifBlank { "each" },
                oldQty = existing.qty,
                newQty = sanitizedQty,
                oldLaborHours = existing.laborHours,
                newLaborHours = sanitizedLabor,
                reason = proposed.reason.trim()
            )
        }

        val resolvedAdditions = raw.itemsToAdd.mapNotNull { proposed ->
            val cleanName = proposed.itemName.trim()
            if (cleanName.isBlank()) return@mapNotNull null
            if (proposed.qty.isNaN() || proposed.qty.isInfinite() || proposed.qty <= 0.0) return@mapNotNull null

            val cleanCategory = ConstructionCategories.normalizeCategory(proposed.category)
            val match = PriceBookMatcher.findBestMatch(
                itemName = cleanName,
                category = cleanCategory,
                skuHint = proposed.matchedLowesItemNumber?.takeIf { it.isNotBlank() },
                priceBook = priceBook
            )
            val resolvedUnit = proposed.unit.trim().ifBlank { match?.unit?.ifBlank { "each" } ?: "each" }
            val resolvedWaste = if (proposed.wastePct.isNaN() || proposed.wastePct < 0.0) {
                ConstructionCategories.defaultWastePct(cleanCategory, resolvedUnit, cleanName)
            } else {
                proposed.wastePct.coerceIn(0.0, 100.0)
            }
            val resolvedLabor = when {
                proposed.laborHours > 0.0 && !proposed.laborHours.isNaN() -> proposed.laborHours
                match != null && match.defaultLaborHrs > 0.0 -> match.defaultLaborHrs * proposed.qty
                else -> 0.0
            }

            ProposedScopeAddition(
                category = cleanCategory,
                itemName = cleanName,
                qty = proposed.qty,
                unit = resolvedUnit,
                wastePct = resolvedWaste,
                unitMaterialCost = match?.takeUnless { UnitPrice.clash(resolvedUnit, it.unit) }?.unitCost ?: 0.0,
                laborHours = resolvedLabor,
                confidence = proposed.confidence,
                needsVerification = proposed.needsVerification,
                verificationNote = proposed.verificationNote.trim(),
                matchedSkuCode = match?.lowes_item_number,
                matchedPriceBookName = match?.itemName
            )
        }

        return PendingScopeModification(
            estimateId = estimateId,
            instruction = instruction.trim(),
            assistantNote = raw.assistantNote.trim(),
            additions = resolvedAdditions,
            updates = updatesById.values.toList()
        )
    }
}
