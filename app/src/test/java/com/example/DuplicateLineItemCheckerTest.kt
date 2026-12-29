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

    private fun compare(a: String, b: String, unitA: String = "sq ft", unitB: String = unitA, catA: String = "Demo", catB: String = catA) =
        DuplicateLineItemChecker.compare(
            DuplicateLineItemChecker.Candidate(a, unitA, catA, null),
            DuplicateLineItemChecker.Candidate(b, unitB, catB, null)
        )

    private val close = DuplicateLineItemChecker.Kind.CLOSE

    @Test
    fun tearOutsWordedAlikeAreClose() {
        assertEquals(close, compare("Tear out and dispose of existing drop ceiling", "Tear out and dispose of existing drywall"))
        assertEquals(close, compare("Tear out and dispose of existing drop ceiling tiles and grid", "Tear out and dispose of existing drywall on walls"))
    }

    @Test
    fun sameWorkInOtherWordsIsClose() {
        assertEquals(close, compare("Demo sheetrock", "Tear out and dispose of existing drywall"))
        assertEquals(close, compare("Drywall 1/2-in x 4-ft x 8-ft", "1/2 in. sheet rock", "sheet", "sq ft", "Drywall"))
        assertEquals(close, compare("Paint", "Paint", "gal", "quart"))
    }

    @Test
    fun differentSizesAreNotClose() {
        assertNull(compare("Severe Weather 2-in x 4-in x 8-ft #2 Pine", "Severe Weather 2-in x 4-in x 10-ft #2 Pine", "each", catA = "Framing"))
        assertNull(compare("Pressure treated 2x4x8", "Pressure treated 4x4x8", "each", catA = "Framing"))
        assertNull(compare("1/2 in moisture resistant drywall", "5/8 in moisture resistant drywall", "sheet", catA = "Drywall"))
    }

    @Test
    fun differentWorkOnTheSameThingIsNotClose() {
        assertNull(compare("Tear out existing drywall", "Install drywall"))
        assertNull(compare("Install drywall", "Drywall"))
        assertNull(compare("Install interior prehung door", "Install exterior prehung door", "each", catA = "Doors"))
        assertNull(compare("Prime and paint interior walls", "Prime and paint interior ceilings", catA = "Paint"))
        assertNull(compare("Joist hanger", "Drywall screws", "each", catA = "Framing"))
    }

    @Test
    fun nearlyAlikeWordingInAnotherUnitIsNotClose() {
        assertNull(compare("Tear out and dispose of existing tile", "Tear out and dispose of existing vanity", "sq ft", "each"))
    }

    private val demo = listOf(
        line(1, "Tear out and dispose of existing drop ceiling", "sq ft"),
        line(2, "Tear out and dispose of existing drywall", "sq ft"),
        line(3, "Joist hanger")
    )

    @Test
    fun bothLinesOfAPairAreFlagged() {
        val flags = DuplicateLineItemChecker.flags(demo)
        assertEquals(setOf(1L, 2L), flags.keys)
        assertEquals(listOf(2L), flags.getValue(1).others.map { it.id })
        assertEquals(close, flags.getValue(1).kind)
    }

    @Test
    fun dismissedPairStaysQuietUntilRenamed() {
        val dismissed = setOf(DuplicateLineItemChecker.pairKey(demo[1], demo[0]))
        assertEquals(emptyMap<Long, Any>(), DuplicateLineItemChecker.flags(demo, dismissed))
        val renamed = listOf(demo[0], demo[1].copy(itemName = "Tear out and dispose of existing ceiling drywall"), demo[2])
        assertEquals(setOf(1L, 2L), DuplicateLineItemChecker.flags(renamed, dismissed).keys)
    }

    @Test
    fun surestMatchComesFirst() {
        val flags = DuplicateLineItemChecker.flags(demo + line(4, "tear out and dispose of existing DRYWALL", "sq ft"))
        assertEquals(DuplicateLineItemChecker.Kind.SAME, flags.getValue(2).kind)
        assertEquals(4L, flags.getValue(2).others.first().id)
    }

    @Test
    fun aiItemsAreCheckedAgainstTheQuoteAndEachOther() {
        fun c(name: String, sku: String? = null) = DuplicateLineItemChecker.Candidate(name, "each", "Framing", sku)
        val warnings = DuplicateLineItemChecker.incomingWarnings(
            incoming = listOf(c("Stud", "12345"), c("Joist hanger"), c("joist hangers")),
            existing = quote.map { DuplicateLineItemChecker.Candidate(it) }
        )
        assertEquals(setOf(0, 2), warnings.keys)
        assertEquals("Same as \"2x4x8 Stud\", already on this quote", warnings[0])
        assertEquals("Close to \"Joist hanger\", also in this list", warnings[2])
    }
}
