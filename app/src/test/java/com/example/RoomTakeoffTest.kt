package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.RoomChecker
import com.example.domain.RoomPlan
import com.example.domain.RoomPlanReader
import com.example.domain.RoomTakeoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomTakeoffTest {
    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "") =
        EstimateLineItemEntity(id = nextId++, estimateId = 1L, category = "Drywall", itemName = name, qty = qty, unit = unit,
            wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0, verificationNote = note)

    @Test
    fun readsRooms() {
        val p = RoomPlanReader.read(listOf(line("Hang and finish drywall", 1.0, note = "12x14 bedroom and 10x10 bedroom, 8 ft ceilings, two coats of paint")))!!
        assertEquals(2, p.rooms.size)
        assertEquals(14.0, p.rooms[0].widthFt, 0.0)
        assertTrue(p.drywallWalls && p.paintWalls)
        assertEquals(2, p.coats)
        assertEquals(p.copy(fromQuote = false), RoomPlan.parse(p.encode()))
        assertNull(RoomPlanReader.read(listOf(line("Hang drywall", 1.0))))
    }

    @Test
    fun takeoffForOneRoom() {
        // 12x14, 8 ft: walls 52*8=416 - 21 - 15 = 380; ceiling 168
        val t = RoomTakeoff.compute(RoomPlan(listOf(RoomPlan.Room("Bed", 12.0, 14.0))))
        assertEquals(380.0, t.wallSqFt, 0.001); assertEquals(168.0, t.ceilingSqFt, 0.001)
        assertEquals(14, t.wallSheets); assertEquals("4x8", t.wallSheetSize); assertEquals(4, t.ceilingSheets)
        assertEquals(3, t.wallPaintGal); assertEquals(1, t.ceilingPaintGal); assertEquals(2, t.primerGal)
    }

    @Test
    fun checkRaisesShortSheetsAndPaint() {
        nextId = 1L
        val lines = listOf(
            line("1/2-in x 4-ft x 8-ft Drywall Panel", 10.0, "sheet"),
            line("Interior Wall Paint Eggshell 1-gal", 1.0, "gallon"),
        )
        val r = RoomChecker.check(lines, plan = RoomPlan(listOf(RoomPlan.Room("Bed", 12.0, 14.0))))
        assertTrue(r.updates.single { it.itemName.contains("Drywall Panel") }.newQty >= 20.0)
        assertEquals(3.0, r.updates.single { it.itemName.contains("Wall Paint") }.newQty, 0.0)
        assertTrue(r.additions.any { it.itemName.contains("Joint Compound") })
        assertTrue(r.warnings.any { it.contains("corner bead") })
    }

    @Test
    fun applyTwiceChangesNothingTheSecondTime() {
        nextId = 1L
        var lines = listOf(line("1/2-in x 4-ft x 8-ft Drywall Panel", 10.0, "sheet"), line("Interior Wall Paint Eggshell 1-gal", 1.0, "gallon"))
        val plan = RoomPlan(listOf(RoomPlan.Room("Bed", 12.0, 14.0)))
        lines = ApplyFixes.apply(lines, RoomChecker.check(lines, plan = plan))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(RoomChecker.check(lines, plan = plan)))
    }
}
