package com.example

import com.example.data.ConfidenceLevel
import com.example.data.EstimateLineItemEntity
import com.example.data.ExtractedLineItem
import com.example.data.PriceBookItemEntity
import com.example.domain.RawScopeModificationResult
import com.example.domain.RawScopeModificationUpdate
import com.example.domain.ScopeModifierEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeModifierEngineTest {

    @Test
    fun resolve_matchesAdditionsToPriceBookAndAppliesNonDestructiveQuantityUpdates() {
        val existingLines = listOf(
            EstimateLineItemEntity(
                id = 101L,
                estimateId = 7L,
                category = "Trim",
                itemName = "MDF Crown Molding 12ft",
                qty = 8.0,
                unit = "board",
                wastePct = 10.0,
                unitMaterialCost = 19.50,
                laborHours = 4.0,
                matchedSkuCode = "00441234",
                sortOrder = 0
            ),
            EstimateLineItemEntity(
                id = 102L,
                estimateId = 7L,
                category = "Drywall",
                itemName = "1/2 in Drywall Sheet 4x8",
                qty = 20.0,
                unit = "sheet",
                wastePct = 10.0,
                unitMaterialCost = 14.25,
                laborHours = 6.0,
                sortOrder = 1
            )
        )

        val priceBook = listOf(
            PriceBookItemEntity(
                lowes_item_number = "00011782",
                itemName = "Sheetrock 4.5-Gal All-Purpose Joint Compound",
                category = "Drywall",
                unit = "bucket",
                unitCost = 21.98,
                defaultLaborHrs = 0.5
            ),
            PriceBookItemEntity(
                lowes_item_number = "00019205",
                itemName = "Fiberglass Mesh Drywall Tape 300ft",
                category = "Drywall",
                unit = "roll",
                unitCost = 8.48,
                defaultLaborHrs = 0.25
            )
        )

        val raw = RawScopeModificationResult(
            assistantNote = "Added joint compound & drywall tape and doubled crown molding.",
            itemsToAdd = listOf(
                ExtractedLineItem(
                    category = "Drywall",
                    itemName = "All-Purpose Joint Compound",
                    qty = 3.0,
                    unit = "bucket",
                    wastePct = 0.0,
                    laborHours = 0.0, // Should default from PriceBook defaultLaborHrs * qty = 1.5
                    confidence = ConfidenceLevel.HIGH,
                    needsVerification = false,
                    verificationNote = "",
                    matchedLowesItemNumber = "00011782"
                ),
                ExtractedLineItem(
                    category = "Drywall",
                    itemName = "Drywall Tape",
                    qty = 2.0,
                    unit = "roll",
                    wastePct = 0.0,
                    laborHours = 0.5,
                    confidence = ConfidenceLevel.HIGH,
                    needsVerification = false,
                    verificationNote = "",
                    matchedLowesItemNumber = "00019205"
                )
            ),
            itemsToUpdate = listOf(
                RawScopeModificationUpdate(
                    lineItemId = 101L,
                    newQty = 16.0,
                    newLaborHours = 8.0,
                    reason = "Doubled per request"
                ),
                // Invalid zero qty attempting deletion — MUST be rejected
                RawScopeModificationUpdate(
                    lineItemId = 102L,
                    newQty = 0.0,
                    newLaborHours = 0.0,
                    reason = "Attempted deletion"
                ),
                // Unknown line ID — MUST be ignored
                RawScopeModificationUpdate(
                    lineItemId = 999L,
                    newQty = 5.0,
                    reason = "Unknown"
                )
            )
        )

        val preview = ScopeModifierEngine.resolve(
            estimateId = 7L,
            instruction = "Add 3 buckets of joint compound, 2 rolls of drywall tape, and double crown molding",
            raw = raw,
            existingLines = existingLines,
            priceBook = priceBook
        )

        assertTrue(preview.hasChanges)
        assertEquals(3, preview.totalChangesCount)

        // Verify additions matched Price Book SKUs and costs
        assertEquals(2, preview.additions.size)
        val mud = preview.additions[0]
        assertEquals("00011782", mud.matchedSkuCode)
        assertEquals(21.98, mud.unitMaterialCost, 0.001)
        assertEquals(3.0, mud.qty, 0.001)
        assertEquals(1.5, mud.laborHours, 0.001)

        val tape = preview.additions[1]
        assertEquals("00019205", tape.matchedSkuCode)
        assertEquals(8.48, tape.unitMaterialCost, 0.001)

        // Verify ONLY the valid non-destructive update survived; zero-qty deletion & unknown ID rejected
        assertEquals(1, preview.updates.size)
        val crownUpdate = preview.updates.first()
        assertEquals(101L, crownUpdate.lineItemId)
        assertEquals(8.0, crownUpdate.oldQty, 0.001)
        assertEquals(16.0, crownUpdate.newQty, 0.001)
        assertEquals(4.0, crownUpdate.oldLaborHours, 0.001)
        assertEquals(8.0, crownUpdate.newLaborHours, 0.001)
    }

    @Test
    fun resolve_preservesExistingLaborWhenNewLaborOmittedAndIgnoresNoOpUpdates() {
        val existingLines = listOf(
            EstimateLineItemEntity(
                id = 55L,
                estimateId = 2L,
                category = "Framing",
                itemName = "2x4x8 Stud",
                qty = 20.0,
                unit = "board",
                wastePct = 10.0,
                unitMaterialCost = 4.50,
                laborHours = 5.0
            )
        )

        val rawNoOp = RawScopeModificationResult(
            itemsToAdd = emptyList(),
            itemsToUpdate = listOf(
                RawScopeModificationUpdate(
                    lineItemId = 55L,
                    newQty = 20.0,
                    newLaborHours = null,
                    reason = "Unchanged"
                )
            ),
            assistantNote = "No changes needed."
        )

        val noOpPreview = ScopeModifierEngine.resolve(
            estimateId = 2L,
            instruction = "Remove studs",
            raw = rawNoOp,
            existingLines = existingLines,
            priceBook = emptyList()
        )
        assertFalse(noOpPreview.hasChanges)

        val rawQtyOnly = RawScopeModificationResult(
            itemsToAdd = emptyList(),
            itemsToUpdate = listOf(
                RawScopeModificationUpdate(
                    lineItemId = 55L,
                    newQty = 30.0,
                    newLaborHours = null,
                    reason = "Added 10 more studs"
                )
            )
        )
        val qtyOnlyPreview = ScopeModifierEngine.resolve(
            estimateId = 2L,
            instruction = "Add 10 more studs",
            raw = rawQtyOnly,
            existingLines = existingLines,
            priceBook = emptyList()
        )
        assertEquals(1, qtyOnlyPreview.updates.size)
        assertEquals(30.0, qtyOnlyPreview.updates.first().newQty, 0.001)
        assertEquals(5.0, qtyOnlyPreview.updates.first().newLaborHours, 0.001)
    }
}
