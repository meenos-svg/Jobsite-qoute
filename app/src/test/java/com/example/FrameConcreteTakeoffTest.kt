package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.ConcreteChecker
import com.example.domain.ConcretePlan
import com.example.domain.ConcretePlanReader
import com.example.domain.ConcreteTakeoff
import com.example.domain.FrameChecker
import com.example.domain.FramePlan
import com.example.domain.FramePlanReader
import com.example.domain.FrameTakeoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameConcreteTakeoffTest {
    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "") =
        EstimateLineItemEntity(id = nextId++, estimateId = 1L, category = "Framing", itemName = name, qty = qty, unit = unit,
            wastePct = 0.0, unitMaterialCost = 10.0, laborHours = 1.0, verificationNote = note)

    @Test
    fun framesAWall() {
        // 20 ft at 16 oc: 15 + 1 = 16, + 2 openings x 4 = 8, + 1 corner x 2 = 2 -> 26 x 1.1 = 28.6 -> 29
        val t = FrameTakeoff.compute(FramePlan(listOf(FramePlan.Wall("Wall", 20.0, 8.0, 2, exterior = true))))
        assertEquals(29, t.studs); assertEquals(8, t.studLengthFt); assertEquals(2, t.headers); assertEquals(6, t.sheathingSheets)
        val p = FramePlanReader.read(listOf(line("Frame new partition walls", 1.0, note = "24 ft of interior walls, 8 ft walls, 16 in oc, 2 door openings")))!!
        assertEquals(24.0, p.walls.single().lengthFt, 0.0); assertEquals(2, p.walls.single().openings)
        assertEquals(p.copy(fromQuote = false), FramePlan.parse(p.encode()))
        nextId = 1L
        val r = FrameChecker.check(listOf(line("2-in x 4-in x 8-ft Stud", 10.0, "board")), plan = p)
        assertTrue(r.updates.single().newQty > 25.0)
        assertTrue(r.additions.any { it.itemName.contains("Plate") })
    }

    @Test
    fun poursASlab() {
        // 10x12 at 4 in = 40 cu ft = 1.48 cu yd, +10% = 1.63 -> 1.75; gravel 40 cu ft = 1.48 cu yd x 1.4 = 2.07 -> 2.5 t
        val t = ConcreteTakeoff.compute(ConcretePlan(listOf(ConcretePlan.Slab("Pad", 10.0, 12.0))))
        assertEquals(1.75, t.cuYd, 0.0); assertEquals(2.5, t.gravelTons, 0.0); assertEquals(3, t.meshSheets); assertEquals(4, t.formBoards)
        val p = ConcretePlanReader.read(listOf(line("Pour concrete pad", 1.0, note = "10x12 concrete pad, 4 in thick, ready-mix")))!!
        assertEquals(1, p.slabs.size); assertEquals(4.0, p.slabs[0].thickIn, 0.0)
        assertEquals(p.copy(fromQuote = false), ConcretePlan.parse(p.encode()))
        nextId = 1L
        val r = ConcreteChecker.check(listOf(line("Ready-mix concrete", 1.0, "cu yd")), plan = p)
        assertEquals(2.0, r.updates.single().newQty, 0.0)
        assertTrue(r.warnings.any { it.contains("vapor") }); assertTrue(r.warnings.any { it.contains("short-load") })
        // bagged footings: 6 x 12 in x 36 in = 6 x 2.356 cu ft = 14.1 + 10% = 15.55 / 0.6 = 26 bags
        assertEquals(26, ConcreteTakeoff.compute(ConcretePlan(emptyList(), 6, bagged = true)).bags)
    }

    @Test
    fun applyTwiceChangesNothingTheSecondTime() {
        val fp = FramePlanReader.read(listOf(line("Frame new partition walls", 1.0, note = "24 ft of interior walls, 8 ft walls, 16 in oc, 2 door openings")))!!
        nextId = 1L
        var frame = listOf(line("2-in x 4-in x 8-ft Stud", 10.0, "board"))
        frame = ApplyFixes.apply(frame, FrameChecker.check(frame, plan = fp))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(FrameChecker.check(frame, plan = fp)))
        val cp = ConcretePlanReader.read(listOf(line("Pour concrete pad", 1.0, note = "10x12 concrete pad, 4 in thick, ready-mix")))!!
        var pad = listOf(line("Ready-mix concrete", 1.0, "cu yd"))
        pad = ApplyFixes.apply(pad, ConcreteChecker.check(pad, plan = cp))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(ConcreteChecker.check(pad, plan = cp)))
    }
}
