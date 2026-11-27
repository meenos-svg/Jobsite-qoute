package com.example

import com.example.data.ConfidenceLevel
import com.example.data.GlobalSettings
import com.example.domain.ScopeReviewAggregator
import com.example.domain.StagedScopeReviewItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ScopeReviewAggregatorTest {

    @Test
    fun summarize_aggregatesWasteAdjustedMaterialTotalsAndCategorySubtotals() {
        val settings = GlobalSettings(hourlyLaborRate = 85.0)
        val items = listOf(
            StagedScopeReviewItem(
                draftId = "1",
                isIncluded = true,
                category = "Framing",
                itemName = "2x4x8 Stud",
                qty = 10.0,
                unit = "board",
                wastePct = 10.0, // billed = 11
                unitMaterialCost = 4.50, // 11 * 4.50 = 49.50
                laborHours = 2.0,
                confidence = ConfidenceLevel.HIGH,
                matchedSkuCode = "00012345"
            ),
            StagedScopeReviewItem(
                draftId = "2",
                isIncluded = true,
                category = "Framing",
                itemName = "OSB Sheathing 4x8",
                qty = 5.0,
                unit = "sheet",
                wastePct = 10.0, // 5.5 -> ceil = 6
                unitMaterialCost = 18.00, // 6 * 18.00 = 108.00
                laborHours = 1.5,
                needsVerification = true,
                verificationNote = "Verify thickness"
            ),
            StagedScopeReviewItem(
                draftId = "3",
                isIncluded = true,
                category = "Fasteners",
                itemName = "3 in Deck Screws",
                qty = 2.0,
                unit = "box",
                wastePct = 0.0, // billed = 2
                unitMaterialCost = 0.0, // unpriced
                laborHours = 0.0
            )
        )

        val summary = ScopeReviewAggregator.summarize(items, settings)

        assertEquals(3, summary.includedItemCount)
        assertEquals(3, summary.totalItemCount)
        assertEquals(0, summary.excludedItemCount)
        assertEquals(1, summary.unpricedIncludedCount)
        assertEquals(1, summary.verificationIncludedCount)
        assertEquals(1, summary.matchedIncludedCount)
        assertEquals(19, summary.totalBilledUnits) // 11 + 6 + 2
        assertEquals(BigDecimal("157.50"), summary.totalMaterialCost) // 49.50 + 108.00 + 0.00
        assertEquals(3.5, summary.totalLaborHours, 0.001)
        assertEquals(BigDecimal("297.50"), summary.estimatedLaborCost) // 3.5 * 85
        assertEquals("11 boards • 6 sheets • 2 boxes", summary.unitQuantityBreakdown)

        assertEquals(2, summary.categorySummaries.size)
        val framing = summary.categorySummaries.first()
        assertEquals("Framing", framing.category)
        assertEquals(2, framing.includedCount)
        assertEquals(17, framing.totalBilledUnits)
        assertEquals(BigDecimal("157.50"), framing.materialSubtotal)
        assertEquals(0, framing.unpricedCount)

        val fasteners = summary.categorySummaries[1]
        assertEquals("Fasteners", fasteners.category)
        assertEquals(1, fasteners.unpricedCount)
        assertEquals(BigDecimal("0.00"), fasteners.materialSubtotal)
    }

    @Test
    fun summarize_excludesUncheckedItemsFromTotalsWhileKeepingCalculatedReference() {
        val settings = GlobalSettings(hourlyLaborRate = 100.0)
        val items = listOf(
            StagedScopeReviewItem(
                draftId = "a",
                isIncluded = true,
                category = "Decking",
                itemName = "Composite Board 16ft",
                qty = 10.0,
                unit = "board",
                wastePct = 10.0, // billed = 11
                unitMaterialCost = 30.0, // 330.00
                laborHours = 4.0
            ),
            StagedScopeReviewItem(
                draftId = "b",
                isIncluded = false,
                category = "Decking",
                itemName = "Optional Lighting Kit",
                qty = 1.0,
                unit = "box",
                wastePct = 0.0,
                unitMaterialCost = 200.0,
                laborHours = 2.0,
                needsVerification = true
            )
        )

        val summary = ScopeReviewAggregator.summarize(items, settings)

        assertEquals(1, summary.includedItemCount)
        assertEquals(1, summary.excludedItemCount)
        assertEquals(11, summary.totalBilledUnits)
        assertEquals(BigDecimal("330.00"), summary.totalMaterialCost)
        assertEquals(4.0, summary.totalLaborHours, 0.001)
        assertEquals(0, summary.verificationIncludedCount)
        // Excluded item still has its individual line calculation available for dimmed display
        assertEquals(BigDecimal("200.00"), summary.calculatedItemsById["b"]?.lineMaterialCost)
        assertTrue(summary.unitQuantityBreakdown.contains("11 boards"))
    }
}
