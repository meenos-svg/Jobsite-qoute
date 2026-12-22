package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import com.example.domain.DeckChecker
import com.example.domain.DeckFacts
import com.example.domain.DeckPlan
import com.example.domain.DeckPlanReader
import com.example.domain.DeckTakeoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The deck plan read from the 21 Dec "2 story deck" quote, the takeoff worked from it, and the check against the lines. */
class DeckTakeoffTest {

    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "", cost: Double = 10.0) =
        EstimateLineItemEntity(
            id = nextId++, estimateId = 1L, category = "Framing", itemName = name, qty = qty, unit = unit,
            wastePct = 0.0, unitMaterialCost = cost, laborHours = 1.0, verificationNote = note
        )

    /** The lines of the 21 Dec Phone AI run ($20,420), notes as written. */
    private fun quote(): List<EstimateLineItemEntity> {
        nextId = 1L
        return listOf(
            line("Excavation and poured concrete footings with rebar for support posts", 6.0,
                note = "2 footings for 8x12 deck outer beam + 4 footings for freestanding 4x4 stair landing = 6 total footings. Confirm frost depth."),
            line("6-in x 6-in x 16-ft Ground Contact Pressure-Treated Support Posts", 2.0, "board",
                note = "2 posts supporting two-story upper deck outer beam (grade to upper beam height ~15 to 17 ft)"),
            line("Severe Weather 4-in x 4-in x 10-ft #2 Prime Ground-Contact PT Lumber", 4.0, "board",
                note = "4 posts for freestanding mid-run 4x4 stair landing platform"),
            line("Simpson Strong-Tie E Z Base 4-in x 4-in Powder-Coated Wood-to-Concrete Post Base", 4.0),
            line("Simpson Strong-Tie LPC4Z 4x4 Post Cap / Beam to Post Connector", 4.0),
            line("Severe Weather 2-in x 8-in x 12-ft #2 Prime Ground-Contact PT Lumber", 25.0, "board",
                note = "Two 8x12 levels: (10 joists @ 16-in oc + 1 ledger + 2 rim/beam laminations = 13 per level) = 26 pcs total needed across 12-ft / 8-ft framing. 22 boards of 12-ft for ledgers, rims, beams, and joists."),
            line("Severe Weather 2-in x 8-in x 10-ft #2 Prime Ground-Contact PT Lumber", 5.0, "board"),
            line("10-ft Galvanized Z Flashing for Deck Ledger Board", 4.0),
            line("Trex Protect Joist 1.63-in x 50-ft Butyl Deck Tape", 6.0, "roll"),
            line("GRK RSS 5/16-in x 4-in Wood-to-Wood Polymer Exterior Structural Screws", 2.0, "box",
                note = "Ledger attachment staggered every 12 in along two 12-ft ledgers and beam lamination fastening"),
            line("Mid-run stair landing framing 4x4 platform between lower and upper flights", 1.0),
            line("Severe Weather 2-in x 12-in x 10-ft #2 Prime Ground-Contact PT Lumber", 14.0, "board",
                note = "3 flights: Flight 1 (grade to lower deck ~5 ft rise: 4 stringers @ 12-in oc for 3-ft wide stairs); Flight 2 (lower deck to mid landing ~5.5 ft rise: 4 stringers); Flight 3 (landing to upper deck ~5.5 ft rise: 4 stringers) = 12 stringer boards total."),
            line("Simpson Strong-Tie LSCZ ZMAX Adjustable Stair Stringer Connector", 12.0),
            line("Severe Weather 2-in x 6-in x 10-ft #2 Prime Southern Yellow Pine Above-Ground PT Lumber", 55.0, "board",
                note = "Decking boards: Lower deck 96 sq ft + upper deck 96 sq ft + 4x4 landing 16 sq ft = 208 sq ft. Stair treads: ~25 steps x 2 boards per tread x 3 ft = 150 ln ft / 10-ft = 15 boards. Net 60 boards needed total."),
            line("#10 x 3-in Exterior Polymer-Coated Deck Screws (5-lb Box)", 3.0, "box"),
            line("Diagonal Knee Bracing (2x4 / 4x4) at Post-to-Beam Connections", 6.0),
            line("2-in x 2-in x 42-in Pressure-Treated Wood Deck Balusters", 202.0,
                note = "Guard length: 80 ln ft. 80 ft x 12 in / 5 = 192, +5% = 202 balusters."),
            line("ADA Compliant 1 1/2-in x 10-ft Round Pressure Treated Exterior Graspable Handrail", 4.0),
            line("Exterior Heavy-Duty Graspable Handrail Bracket Kit", 9.0),
            line("Simpson Strong-Tie LPC6Z 6x6 Post Cap / Post-to-Beam Connector", 2.0),
            line("Simpson Strong-Tie ABU66Z 6x6 ZMAX Galvanized Adjustable Post Base", 2.0),
            line("4-in x 4-in x 10-ft Ground-Contact PT Lumber for Guard Posts", 7.0, "board",
                note = "13 guard posts for about 64.1 ft of railing (202 balusters at 4 in), 2 posts per 10-ft board.", cost = 105.58),
            line("1/2-in x 8-in Hot-Dip Galvanized Hex Bolts with Nuts and Washers (2 Pack) for Guard Posts", 13.0, "box"),
        )
    }

    @Test
    fun readsThePlanFromTheQuote() {
        val p = DeckPlanReader.read(quote())!!
        assertEquals(2, p.levels.size)
        assertEquals(12.0, p.levels[0].widthFt, 0.0); assertEquals(8.0, p.levels[0].depthFt, 0.0)
        assertEquals(5.0, p.levels[0].heightFt, 0.0); assertEquals(16.0, p.levels[1].heightFt, 0.0)
        assertTrue(p.levels.all { it.attached && it.joist == 8 && it.beam == 8 && it.beamPlies == 2 })
        assertEquals(3, p.flights.size); assertEquals(3.0, p.flights[0].widthFt, 0.0)
        assertEquals(10.5, p.landings.single().heightFt, 0.0); assertEquals(4.0, p.landings.single().widthFt, 0.0)
        assertEquals(16, p.joistOcIn)
        assertEquals(DeckFacts.Decking.WOOD, p.decking); assertEquals(DeckFacts.Railing.WOOD, p.railing)
        assertEquals(p.copy(fromQuote = false), DeckPlan.parse(p.encode()))
    }

    @Test
    fun noSizeNoPlan() {
        assertNull(DeckPlanReader.read(listOf(line("Deck boards", 10.0))))
    }

    @Test
    fun takeoffForTheTwoStoryDeck() {
        val t = DeckTakeoff.compute(DeckPlanReader.read(quote())!!)
        assertEquals(20, t.joists); assertEquals(20, t.hangers); assertEquals(20, t.hurricaneTies)
        // 2-ply 2x8 beam spans ~6.5 ft: 12 ft beam needs 3 posts; landing 4
        assertEquals(3, t.posts.first().count); assertEquals(6, t.posts.first().size)
        assertEquals(4, t.posts.last().count); assertEquals(6, t.posts.last().size); assertEquals(10, t.posts.last().lengthFt)
        assertEquals(7, t.footings)
        assertEquals(12, t.stringers.sumOf { it.count })
        assertTrue(t.guardFt > 80.0)
        assertTrue(t.balusters > 202)
        assertEquals(3, t.handrails.size)
        assertTrue(t.deckingLf > 550.0)
    }

    @Test
    fun checkFindsWhatTheQuoteMissed() {
        val lines = quote()
        // the designer's posts per beam (his span chart): 3
        val plan = DeckPlanReader.read(lines)!!.let { p -> p.copy(levels = p.levels.map { it.copy(beamPosts = 3) }) }
        val book = listOf(
            PriceBookItemEntity("1", "Simpson 4x4 Post Base 10-pack", "Hardware", "each", 105.58, 0.0),
            PriceBookItemEntity("2", "4-in x 4-in x 10-ft Ground-Contact PT Lumber", "Framing", "board", 19.98, 0.0)
        )
        val r = DeckChecker.check(lines, "", "", book, DeckFacts.DEFAULT, plan)
        // landing posts: 4x4x10 carrying 10.5 ft -> 6x6x12
        val swap = r.updates.single { it.itemName.startsWith("Severe Weather 4-in x 4-in") }
        assertEquals("6-in x 6-in x 12-ft Ground Contact Pressure-Treated Support Posts", swap.newItemName)
        // a third beam post and footing
        assertEquals(3.0, r.updates.single { it.itemName.startsWith("6-in x 6-in x 16-ft") }.newQty, 0.0)
        assertEquals(7.0, r.updates.single { it.itemName.startsWith("Excavation") }.newQty, 0.0)
        // hangers and ties
        assertEquals(20.0, r.additions.single { it.itemName.contains("Joist Hanger") }.qty, 0.0)
        assertEquals(20.0, r.additions.single { it.itemName.contains("Hurricane") }.qty, 0.0)
        // decking raised, guard posts raised and repriced, balusters raised, rails added
        assertTrue(r.updates.single { it.itemName.contains("2-in x 6-in") }.newQty > 55.0)
        val guard = r.updates.single { it.itemName.contains("Guard Posts") && !it.itemName.contains("Bolts") }
        assertTrue(guard.newQty > 7.0)
        assertEquals(19.98, guard.newUnitMaterialCost!!, 0.001)
        assertTrue(r.updates.single { it.itemName.contains("Hex Bolts") }.newQty > 13.0)
        assertTrue(r.updates.single { it.itemName.contains("Balusters") }.newQty > 202.0)
        assertNotNull(r.additions.single { it.itemName.contains("Top and Bottom Rails") })
        // caps and bases follow the posts: 6x6 now everywhere (3 deck + 4 landing)
        assertEquals(7.0, r.updates.single { it.itemName.contains("LPC6Z") }.newQty, 0.0)
        assertEquals(7.0, r.updates.single { it.itemName.contains("ABU66Z") }.newQty, 0.0)
        assertEquals(0.0, r.updates.single { it.itemName.contains("LPC4Z") }.newQty, 0.0)
        assertEquals(0.0, r.updates.single { it.itemName.contains("E Z Base") }.newQty, 0.0)
        assertTrue(r.additions.none { it.itemName.contains("LPC6Z") || it.itemName.contains("ABU66Z") })
        // things it had right stay alone
        assertFalse(r.updates.any { it.itemName.contains("LSCZ") })
        assertFalse(r.additions.any { it.itemName.contains("Flashing") })
        assertNotNull(r.plan)
    }

    /** What Apply changes does to the lines (JobSiteViewModel.applyPendingScopeModification). */
    private fun applyFixes(lines: List<EstimateLineItemEntity>, r: com.example.domain.DeckCheckResult): List<EstimateLineItemEntity> {
        val byId = r.updates.associateBy { it.lineItemId }
        val kept = lines.map { l ->
            val u = byId[l.id] ?: return@map l
            val swapped = u.newItemName?.takeIf { it.isNotBlank() && it != l.itemName }
            l.copy(qty = u.newQty.coerceAtLeast(0.01), laborHours = u.newLaborHours, itemName = swapped ?: l.itemName,
                unitMaterialCost = u.newUnitMaterialCost ?: l.unitMaterialCost,
                verificationNote = if (swapped != null && u.reason.isNotBlank()) listOf(l.verificationNote, u.reason).filter { it.isNotBlank() }.joinToString(" ") else l.verificationNote)
        }
        return kept + r.additions.map { a ->
            EstimateLineItemEntity(id = nextId++, estimateId = 1L, category = a.category, itemName = a.itemName, qty = a.qty.coerceAtLeast(0.01),
                unit = a.unit, wastePct = a.wastePct, unitMaterialCost = a.unitMaterialCost, laborHours = a.laborHours, verificationNote = a.verificationNote)
        }
    }

    private fun leftOver(r: com.example.domain.DeckCheckResult) =
        r.additions.map { "add ${it.itemName} x${it.qty}" } + r.updates.map { "set ${it.itemName} ${it.oldQty}->${it.newQty} ${it.newItemName ?: ""}" }

    @Test
    fun applyTwiceChangesNothingTheSecondTime() {
        for (withPlan in listOf(true, false)) {
            var lines = quote()
            val plan = DeckPlanReader.read(lines)!!.let { p -> p.copy(levels = p.levels.map { it.copy(beamPosts = 3) }) }
            val first = DeckChecker.check(lines, "", "", emptyList(), DeckFacts.DEFAULT, plan)
            assertTrue(first.hasFixes)
            lines = applyFixes(lines, first)
            // the app re-reads the plan from the quote unless one was saved
            val again = DeckChecker.check(lines, "", "", emptyList(), DeckFacts.DEFAULT, if (withPlan) plan else DeckPlanReader.read(lines))
            assertEquals("saved plan=$withPlan", emptyList<String>(), leftOver(again))
        }
    }

    @Test
    fun beamPostsAreHisCall() {
        val lines = quote()
        val plan = DeckPlanReader.read(lines)!!
        assertNull(plan.levels[0].beamPosts)
        // not set: the takeoff only guesses, says so, and the check leaves beam posts and footings alone
        val t = DeckTakeoff.compute(plan)
        assertTrue(t.posts.first().guessed)
        assertTrue(t.warnings.any { it.contains("posts per beam isn't set") })
        val r = DeckChecker.check(lines, "", "", emptyList(), DeckFacts.DEFAULT, plan)
        assertFalse(r.updates.any { it.itemName.startsWith("6-in x 6-in x 16-ft") })
        assertFalse(r.updates.any { it.itemName.startsWith("Excavation") })
        // set (Phillip's tall deck: a third post in the middle stops the sway): it counts, kept with the plan
        val set = plan.copy(levels = plan.levels.map { it.copy(beamPosts = 3) })
        assertEquals(3, DeckTakeoff.compute(set).posts.first().count)
        assertEquals(3, DeckPlan.parse(set.encode())!!.levels[0].beamPosts)
        assertEquals(3.0, DeckChecker.check(lines, "", "", emptyList(), DeckFacts.DEFAULT, set).updates.single { it.itemName.startsWith("6-in x 6-in x 16-ft") }.newQty, 0.0)
    }

    @Test
    fun compositeAndCableChangeTheRules() {
        val p = DeckPlanReader.read(quote())!!.copy(decking = DeckFacts.Decking.COMPOSITE, railing = DeckFacts.Railing.CABLE, joistOcIn = 24)
        val t = DeckTakeoff.compute(p)
        assertEquals(0, t.balusters); assertEquals(0.0, t.railLf, 0.0); assertTrue(t.cableLf > 0.0)
        assertTrue(t.warnings.any { it.contains("Composite decking needs joists 16 in") })
        assertEquals(12, t.stringers.sumOf { it.count }) // 3 ft wide: 4 per flight at 12 in or 16 in
        val cards = DeckFacts.fromVerax(listOf(DeckFacts.Card("compositedecking", "joistspacing", "12", "inches"), DeckFacts.Card("cablerail", "postspacing", "3", "feet")))
        assertEquals(12.0, cards.decking(DeckFacts.Decking.COMPOSITE).maxJoistOcIn, 0.0)
        assertEquals(3.0, cards.railing(DeckFacts.Railing.CABLE).postSpacingFt, 0.0)
    }
}
