package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DeckChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Built from the "2 story deck" quote: the lines the AI produced, and the problems it kept missing. */
class DeckCheckerTest {

    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "", cost: Double = 10.0) =
        EstimateLineItemEntity(
            id = nextId++, estimateId = 1L, category = "Framing", itemName = name, qty = qty, unit = unit,
            wastePct = 0.0, unitMaterialCost = cost, laborHours = 1.0, verificationNote = note
        )

    private fun twoStoryDeck(): List<EstimateLineItemEntity> {
        nextId = 1L
        return listOf(
            line("Simpson Strong-Tie ABA/ABU 6x6 ZMAX Galvanized Adjustable Post Base", 4.0),
            line("Simpson Strong-Tie E-Z Base 4-in x 4-in Powder-Coated Wood-to-Concrete Post Base", 4.0),
            line("6-in x 6-in x 16-ft Ground Contact Pressure-Treated Support Posts", 4.0, "board",
                note = "Upper deck elevation 16-17 ft total height (5 ft lower average + 11-12 ft upper deck)."),
            line("Severe Weather 4-in x 4-in x 10-ft #2 Prime Ground-Contact PT Lumber", 4.0, "board",
                note = "Stair mid-run landing posts to grade (approx 10-11 ft elevation / 4 = ~5-6 ft post height cut from 10ft stock)."),
            line("Diagonal Knee Bracing (2x4 / 4x4) at Post-to-Beam Connections", 8.0),
            line("Mid-run stair landing framing 4x4 platform between lower and upper flights", 1.0,
                note = "Independent framed 4-ft x 4-ft mid-run landing platform per takeoff notes."),
            line("Severe Weather 2-in x 12-in x 10-ft #2 Prime Ground-Contact PT Lumber", 14.0, "board",
                note = "Stairs 3-ft wide with 12-in OC stringers = 4 stringers per flight x 3 flights = 12 stringers."),
            line("Simpson Strong-Tie LSCZ ZMAX Adjustable Stair Stringer Connector", 12.0),
            line("2-in x 2-in x 42-in Pressure-Treated Wood Deck Balusters", 272.0),
            line("ADA Compliant 1-1/2-in x 8-ft Round Pressure Treated Exterior Graspable Handrail", 4.0, cost = 30.0),
            line("Exterior Heavy-Duty Graspable Handrail Bracket Kit", 9.0),
            line("Simpson Strong-Tie Galvanized Joist Hangers 2x8", 20.0),
            line("Simpson Strong-Tie H1Z ZMAX Hurricane Tie", 20.0),
            line("Simpson Strong-Tie LPC4Z 4x4 Post Cap / Beam to Post Connector", 4.0)
        )
    }

    private val address = "16309 Clarysville Rd SW, Frostburg, MD 21532"
    private val scope = "Build complete wood guardrail systems using pressure-treated rail posts. Install beam-to-post connectors."

    @Test
    fun tallLandingPostsBecome6x6At12ft() {
        val r = DeckChecker.check(twoStoryDeck(), address, scope)
        val swap = r.updates.single { it.itemName.startsWith("Severe Weather 4-in x 4-in") }
        assertEquals("6-in x 6-in x 12-ft Ground Contact Pressure-Treated Support Posts", swap.newItemName)
        assertTrue(swap.reason.contains("8 ft"))
    }

    @Test
    fun capsAndBasesAddedForEvery6x6Post() {
        val r = DeckChecker.check(twoStoryDeck(), address, scope)
        // 4 main posts + 4 landing posts now 6x6 = 8; no 6x6 caps yet, 4 6x6 bases already
        assertEquals(8.0, r.additions.single { it.itemName.contains("LPC6Z") }.qty, 0.0)
        assertEquals(8.0, r.updates.single { it.itemName.contains("6x6 ZMAX") }.newQty, 0.0) // the 4 bases there + 4 more
        assertEquals(0.0, r.updates.single { it.itemName.contains("E-Z Base") }.newQty, 0.0)
        assertEquals(0.0, r.updates.single { it.itemName.contains("LPC4Z") }.newQty, 0.0)
    }

    @Test
    fun guardPostsAndBoltsAddedFromBalusters() {
        val r = DeckChecker.check(twoStoryDeck(), address, scope)
        val posts = r.additions.single { it.itemName.contains("Guard Posts") && it.unit == "board" }
        assertEquals(7.0, posts.qty, 0.0) // 272 balusters at 4.75 in -> ~102.5 ft -> 13 rail sections (6, 8 ft) + 1 = 14 posts -> 7 boards
        assertEquals(14.0, r.additions.single { it.itemName.contains("Hex Bolts") }.qty, 0.0)
    }

    @Test
    fun handrailsSwappedToStringerLength() {
        val r = DeckChecker.check(twoStoryDeck(), address, scope)
        val rail = r.updates.single { it.itemName.contains("Handrail") && !it.itemName.contains("Bracket") }
        assertEquals("ADA Compliant 1-1/2-in x 10-ft Round Pressure Treated Exterior Graspable Handrail", rail.newItemName)
        assertEquals(37.5, rail.newUnitMaterialCost!!, 0.001)
        assertTrue(r.updates.none { it.itemName.contains("Bracket") }) // 9 brackets = 3 flights x 3
    }

    @Test
    fun tightMainPostsAndAddressNameAreWarnings() {
        val r = DeckChecker.check(twoStoryDeck(), address, scope)
        assertTrue(r.warnings.any { it.contains("only just long enough") })
        assertTrue(r.warnings.any { it.contains("client name is an address") })
        assertTrue(r.updates.none { it.itemName.startsWith("6-in x 6-in x 16-ft") })
    }

    @Test
    fun applyingFixesThenCheckingAgainFindsNothingToFix() {
        val first = DeckChecker.check(twoStoryDeck(), address, scope)
        val byId = first.updates.associateBy { it.lineItemId }
        val fixed = twoStoryDeck().map { l ->
            byId[l.id]?.let { u -> l.copy(itemName = u.newItemName ?: l.itemName, qty = u.newQty) } ?: l
        } + first.additions.mapIndexed { i, a ->
            EstimateLineItemEntity(id = 100L + i, estimateId = 1L, category = a.category, itemName = a.itemName,
                qty = a.qty, unit = a.unit, wastePct = 0.0, unitMaterialCost = a.unitMaterialCost,
                laborHours = a.laborHours, verificationNote = a.verificationNote)
        }
        val second = DeckChecker.check(fixed, "Pat Doe", scope)
        assertTrue("second pass: ${second.additions} ${second.updates}", !second.hasFixes)
        assertTrue(second.warnings.none { it.contains("promises") })
    }

    @Test
    fun scopePromiseWithoutLineIsWarned() {
        nextId = 1L
        val lines = listOf(line("Deck boards 2x6", 50.0), line("2-in x 2-in Deck Balusters", 10.0))
        val r = DeckChecker.check(lines, "Pat Doe", "Frame floors using joist hangers and hurricane ties.")
        assertTrue(r.warnings.any { it.contains("joist hangers") })
        assertTrue(r.warnings.any { it.contains("hurricane ties") })
    }

    @Test
    fun nonDeckQuoteOnlyGetsClientCheck() {
        nextId = 1L
        val r = DeckChecker.check(listOf(line("60-in alcove tub", 1.0)), "Pat Doe")
        assertTrue(r.isClean)
    }

    @Test
    fun parsers() {
        assertEquals(17.0, DeckChecker.maxHeightFt("Upper deck elevation 16-17 ft total height")!!, 0.0)
        assertEquals(11.0, DeckChecker.maxHeightFt("landing posts to grade (approx 10–11 ft elevation / 4)")!!, 0.0)
        assertNull(DeckChecker.maxHeightFt("Confirm frost depth"))
        assertEquals(16.0, DeckChecker.stockLengthFt("6-in x 6-in x 16-ft Posts")!!, 0.0)
        assertEquals(6, DeckChecker.squareSize("6-in x 6-in x 16-ft"))
        assertEquals(4, DeckChecker.squareSize("E-Z Base 4-in x 4-in"))
        assertEquals(12, DeckChecker.stockUp(11.0))
        assertNotNull(DeckChecker.clientNameWarning(""))
        assertNull(DeckChecker.clientNameWarning("Pat Doe"))
    }
}
