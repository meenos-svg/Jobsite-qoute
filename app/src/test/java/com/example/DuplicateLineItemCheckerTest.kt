package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DuplicateLineItemChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DuplicateLineItemCheckerTest {

    private fun line(
        id: Long,
        name: String,
        unit: String = "each",
        sku: String? = null
    ) = EstimateLineItemEntity(
        id = id,
        estimateId = 1L,
        category = "Framing",
        itemName = name,
        qty = 1.0,
        unit = unit,
        wastePct = 0.0,
        unitMaterialCost = 5.0,
        laborHours = 0.0,
        matchedSkuCode = sku
    )

    private val quote = listOf(
        line(1, "2x4x8 Stud", sku = "12345"),
        line(2, "1/2\" Drywall Sheet", unit = "sheet"),
        line(3, "Paint", unit = "gal")
    )

    @Test
    fun matchesSamePriceBookId() {
        val hit = DuplicateLineItemChecker.findDuplicate(quote, "Different label", "each", "Lowe's #12345")
        assertEquals(1L, hit?.id)
    }

    @Test
    fun matchesNameIgnoringCaseSpacingAndPunctuation() {
        val hit = DuplicateLineItemChecker.findDuplicate(quote, "  1/2 drywall   SHEET ", "Sheet")
        assertEquals(2L, hit?.id)
    }

    @Test
    fun differentUnitIsNotADuplicate() {
        assertNull(DuplicateLineItemChecker.findDuplicate(quote, "Paint", "quart"))
    }

    @Test
    fun blankUnitCountsAsEach() {
        assertEquals(1L, DuplicateLineItemChecker.findDuplicate(quote, "2x4x8 stud", "")?.id)
    }

    @Test
    fun newItemHasNoDuplicate() {
        assertNull(DuplicateLineItemChecker.findDuplicate(quote, "Joist hanger", "each", "99999"))
    }

    @Test
    fun blankNameNeverMatches() {
        assertNull(DuplicateLineItemChecker.findDuplicate(quote, "   ", "each"))
    }
}
