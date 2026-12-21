package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DeckCheckResult

/** What Apply changes does to a quote's lines (JobSiteViewModel.applyPendingScopeModification), for "apply twice" tests. */
object ApplyFixes {
    fun apply(lines: List<EstimateLineItemEntity>, r: DeckCheckResult): List<EstimateLineItemEntity> {
        val byId = r.updates.associateBy { it.lineItemId }
        var id = (lines.maxOfOrNull { it.id } ?: 0L) + 1
        val kept = lines.map { l ->
            val u = byId[l.id] ?: return@map l
            val swapped = u.newItemName?.takeIf { it.isNotBlank() && it != l.itemName }
            l.copy(qty = u.newQty.coerceAtLeast(0.01), laborHours = u.newLaborHours, itemName = swapped ?: l.itemName,
                unitMaterialCost = u.newUnitMaterialCost ?: l.unitMaterialCost,
                verificationNote = if (swapped != null && u.reason.isNotBlank()) listOf(l.verificationNote, u.reason).filter { it.isNotBlank() }.joinToString(" ") else l.verificationNote)
        }
        return kept + r.additions.map { a ->
            EstimateLineItemEntity(id = id++, estimateId = lines.firstOrNull()?.estimateId ?: 1L, category = a.category, itemName = a.itemName,
                qty = a.qty.coerceAtLeast(0.01), unit = a.unit.ifBlank { "each" }, wastePct = a.wastePct, unitMaterialCost = a.unitMaterialCost,
                laborHours = a.laborHours, verificationNote = a.verificationNote)
        }
    }

    /** What a check would still change, one line each (empty = nothing). */
    fun leftOver(r: DeckCheckResult): List<String> =
        r.additions.map { "add ${it.itemName} x${it.qty}" } + r.updates.map { "set ${it.itemName} ${it.oldQty}->${it.newQty} ${it.newItemName ?: ""}".trim() }
}
