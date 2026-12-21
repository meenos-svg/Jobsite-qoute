package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DeckChecker
import com.example.domain.DeckPlanReader
import com.example.domain.DeckFacts
import com.example.domain.SidingChecker
import com.example.domain.SidingPlan
import com.example.domain.SidingPlanReader
import com.example.domain.SidingTakeoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SidingTakeoffTest {
    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "", waste: Double = 0.0) =
        EstimateLineItemEntity(id = nextId++, estimateId = 1L, category = "Exterior", itemName = name, qty = qty, unit = unit,
            wastePct = waste, unitMaterialCost = 10.0, laborHours = 1.0, verificationNote = note)

    @Test
    fun readsAHouse() {
        val p = SidingPlanReader.read(listOf(line("Install vinyl siding", 1.0, note = "40x30 house, 9 ft walls, two gables 8 ft rise, 12 windows, 2 doors")))!!
        assertEquals(4, p.walls.size); assertEquals(SidingPlan.Type.VINYL, p.type)
        assertEquals(12, p.windows); assertEquals(2, p.doors)
        assertEquals(8.0, p.walls[2].gableRiseFt, 0.0); assertEquals(8.0, p.walls[3].gableRiseFt, 0.0)
        assertEquals(p.copy(fromQuote = false), SidingPlan.parse(p.encode()))
    }

    @Test
    fun takeoffAndCheck() {
        // 140 ft x 9 = 1260 + 2 gables 30x8/2 = 240 -> 1500 gross; - 2*21 - 12*15 = 1278 net
        val plan = SidingPlan(listOf(
            SidingPlan.Wall("Front", 40.0, 9.0, 0.0, 1, 6), SidingPlan.Wall("Back", 40.0, 9.0, 0.0, 1, 6),
            SidingPlan.Wall("Left", 30.0, 9.0, 8.0), SidingPlan.Wall("Right", 30.0, 9.0, 8.0)))
        val t = SidingTakeoff.compute(plan)
        assertEquals(1278.0, t.netSqFt, 0.001)
        assertEquals(2, t.wrapRolls)
        nextId = 1L
        val r = SidingChecker.check(listOf(line("Vinyl Siding Double 4 Lap", 10.0, "square")), plan = plan)
        assertEquals(15.0, r.updates.single().newQty, 0.0) // 14.06 squares -> 15 boxes
        assertTrue(r.additions.any { it.itemName.contains("J-Channel") })
        assertTrue(r.additions.any { it.itemName.contains("House Wrap") })
    }

    @Test
    fun lineWasteCountsSoItIsNotAddedTwice() {
        nextId = 1L
        val lines = listOf(line("Vinyl Siding Double 4 Lap", 13.0, "square", waste = 10.0)) // bills 15
        val plan = SidingPlan(listOf(SidingPlan.Wall("Front", 40.0, 9.0, 0.0, 1, 6), SidingPlan.Wall("Back", 40.0, 9.0, 0.0, 1, 6),
            SidingPlan.Wall("Left", 30.0, 9.0, 8.0), SidingPlan.Wall("Right", 30.0, 9.0, 8.0)))
        assertTrue(SidingChecker.check(lines, plan = plan).updates.isEmpty())
    }

    @Test
    fun applyTwiceChangesNothingTheSecondTime() {
        val plan = SidingPlan(listOf(
            SidingPlan.Wall("Front", 40.0, 9.0, 0.0, 1, 6), SidingPlan.Wall("Back", 40.0, 9.0, 0.0, 1, 6),
            SidingPlan.Wall("Left", 30.0, 9.0, 8.0), SidingPlan.Wall("Right", 30.0, 9.0, 8.0)))
        nextId = 1L
        var lines = listOf(line("Vinyl Siding Double 4 Lap", 10.0, "square"))
        lines = ApplyFixes.apply(lines, SidingChecker.check(lines, plan = plan))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(SidingChecker.check(lines, plan = plan)))
    }
}
