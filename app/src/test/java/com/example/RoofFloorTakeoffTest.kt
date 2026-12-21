package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.FloorChecker
import com.example.domain.FloorPlan
import com.example.domain.FloorPlanReader
import com.example.domain.FloorTakeoff
import com.example.domain.RoofChecker
import com.example.domain.RoofPlan
import com.example.domain.RoofPlanReader
import com.example.domain.RoofTakeoff
import com.example.domain.RoomPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoofFloorTakeoffTest {
    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "") =
        EstimateLineItemEntity(id = nextId++, estimateId = 1L, category = "Roofing", itemName = name, qty = qty, unit = unit,
            wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0, verificationNote = note)

    @Test
    fun readsARoof() {
        val p = RoofPlanReader.read(listOf(line("Tear off and replace architectural shingles", 1.0, note = "40x30 house, 6/12 pitch, 3 pipe boots")))!!
        assertEquals(40.0, p.lengthFt, 0.0); assertEquals(6.0, p.pitch, 0.0); assertEquals(3, p.pipeBoots); assertEquals(1, p.layersOff)
        assertEquals(p.copy(fromQuote = false), RoofPlan.parse(p.encode()))
    }

    @Test
    fun gableRoofTakeoff() {
        // 42 x 32 at 6/12 (factor 1.118) = 1502.7 sq ft; +10% = 16.53 sq -> 50 bundles
        val t = RoofTakeoff.compute(RoofPlan(40.0, 30.0, 6.0))
        assertEquals(1502.7, t.areaSqFt, 0.1)
        assertEquals(50, t.bundles)
        assertEquals(84.0, t.eavesFt, 0.001)
        assertEquals(2, t.underlaymentRolls)
        nextId = 1L
        val r = RoofChecker.check(listOf(line("Architectural Shingles", 15.0, "square"), line("Tear off 1 layer", 1.0), line("Dumpster", 1.0)), plan = RoofPlan(40.0, 30.0, 6.0))
        assertEquals(17.0, r.updates.single().newQty, 0.0) // 45 bundles of 50 -> 17 squares
        assertTrue(r.additions.any { it.itemName.contains("Drip Edge") })
        assertTrue(r.additions.any { it.itemName.contains("Ridge Cap") })
    }

    @Test
    fun lvpFloor() {
        val p = FloorPlanReader.read(listOf(line("Install LVP flooring", 1.0, note = "12x14 bedroom and 10x12 kitchen, new quarter round")))!!
        assertEquals(FloorPlan.Type.LVP, p.type); assertEquals(2, p.rooms.size); assertTrue(p.trim)
        val t = FloorTakeoff.compute(p) // 168 + 120 = 288 sq ft, +10% = 316.8 -> 16 boxes
        assertEquals(16, t.boxes)
        nextId = 1L
        val r = FloorChecker.check(listOf(line("LVP Flooring (20 sq ft box)", 14.0, "box")), plan = p)
        assertEquals(16.0, r.updates.single().newQty, 0.0)
        assertTrue(r.additions.any { it.itemName.contains("Transition") })
        assertEquals(p.copy(fromQuote = false), FloorPlan.parse(p.encode()))
    }

    @Test
    fun tileNeedsSettingMaterials() {
        val t = FloorTakeoff.compute(FloorPlan(listOf(RoomPlan.Room("Bath", 8.0, 10.0, windows = 0)), FloorPlan.Type.TILE))
        assertEquals(2, t.thinsetBags); assertEquals(1, t.groutBags); assertEquals(6, t.backerSheets)
    }

    @Test
    fun applyTwiceChangesNothingTheSecondTime() {
        nextId = 1L
        var roof = listOf(line("Architectural Shingles", 15.0, "square"), line("Tear off 1 layer", 1.0), line("Dumpster", 1.0))
        val rp = RoofPlan(40.0, 30.0, 6.0)
        roof = ApplyFixes.apply(roof, RoofChecker.check(roof, plan = rp))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(RoofChecker.check(roof, plan = rp)))
        val fp = FloorPlanReader.read(listOf(line("Install LVP flooring", 1.0, note = "12x14 bedroom and 10x12 kitchen, new quarter round")))!!
        var floor = listOf(line("LVP Flooring (20 sq ft box)", 14.0, "box"))
        floor = ApplyFixes.apply(floor, FloorChecker.check(floor, plan = fp))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(FloorChecker.check(floor, plan = fp)))
    }
}
