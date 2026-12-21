package com.example

import com.example.data.EstimateLineItemEntity
import com.example.domain.DoorChecker
import com.example.domain.DoorPlan
import com.example.domain.DoorPlanReader
import com.example.domain.DoorTakeoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 21 Dec "door replacement" quote ($12,469): 2 exterior, 4 interior, 3 bifold, all widened to 36 in. */
class DoorTakeoffTest {
    private var nextId = 1L
    private fun line(name: String, qty: Double, unit: String = "each", note: String = "", cost: Double = 10.0) =
        EstimateLineItemEntity(id = nextId++, estimateId = 1L, category = "Doors", itemName = name, qty = qty, unit = unit,
            wastePct = 0.0, unitMaterialCost = cost, laborHours = 1.0, verificationNote = note)

    private fun quote(): List<EstimateLineItemEntity> {
        nextId = 1L
        return listOf(
            line("Demolition and haul away of existing interior and exterior doors and trim", 9.0),
            line("Wall framing modification to enlarge rough openings to accommodate 36-in doors", 9.0,
                note = "Scope states doors cut open to allow 36 in doors; verify load-bearing status"),
            line("2-in x 4-in x 8-ft #2 SPF Framing Stud", 30.0, "board", note = "9 openings x 3 studs per opening for king/jack/cripples = 27 studs"),
            line("36-in x 80-in Prehung Exterior Fiberglass Entry Door with 4 9/16 in Jamb", 2.0, cost = 423.5),
            line("Exterior door jamb extension kit (to convert 4 9/16 to required jamb depth)", 2.0),
            line("Exterior window and door low-expansion foam and flashing tape kit", 2.0),
            line("36-in x 80-in Hollow Core Prehung Interior Door", 4.0),
            line("36-in x 80-in Double Bifold Closet Door Unit with Prehung Frame/Track", 3.0),
            line("Heavy Duty Composite / Wood Door Shim Pack (12-pack)", 9.0),
            line("15 Gauge Galvanized Angled Finish Nails (1,000-pack)", 2.0, "box"),
            line("DAP DYNAFLEX 230 10.1-oz Window and Door White Paintable Latex Caulk", 6.0, "tube"),
            line("Exterior grade color-matched white polyurethane/silicone elastomeric sealant", 2.0, "tube"),
            line("Builder grade primed MDF casing 2 1/4-in x 7-ft", 50.0, "board"),
            line("Drywall patch, tape, and joint compound around re-framed rough openings", 9.0),
            line("Interior and exterior locksets / privacy handlesets installation package", 6.0, cost = 41.8),
            line("Interior casing and door slab finish paint package", 9.0),
        )
    }

    @Test
    fun readsTheOpenings() {
        val p = DoorPlanReader.read(quote(), "Structural reframing to enlarge the rough openings")!!
        assertEquals(3, p.openings.size)
        assertEquals(9, p.total)
        assertTrue(p.openings.all { it.widen && it.widthIn == 36 && it.heightIn == 80 })
        assertEquals(DoorPlan.Kind.EXTERIOR, p.openings[0].kind); assertTrue(p.openings[0].bearing)
        assertEquals(DoorPlan.Kind.BIFOLD, p.openings[2].kind)
        assertEquals(p.copy(fromQuote = false), DoorPlan.parse(p.encode()))
        assertNull(DoorPlanReader.read(listOf(line("Paint walls", 1.0))))
    }

    @Test
    fun checkFindsTheGaps() {
        val lines = quote()
        val r = DoorChecker.check(lines, "16309 Clarysville Rd SW", "", emptyList(), DoorPlanReader.read(lines, "enlarge rough openings"))
        assertEquals(54.0, r.updates.single { it.itemName.contains("Framing Stud") }.newQty, 0.0)
        assertEquals(2.0, r.additions.single { it.itemName.contains("2x8") || it.itemName.contains("x 8-in") }.qty, 0.0)
        assertEquals(2.0, r.additions.single { it.itemName.contains("sill pan") }.qty, 0.0)
        assertEquals(2.0, r.additions.single { it.itemName.contains("Exterior sheathing") }.qty, 0.0)
        assertEquals(9.0, r.additions.single { it.itemName.contains("Prime and paint drywall patch") }.qty, 0.0)
        assertTrue(r.warnings.any { it.contains("double bifold") })
        assertTrue(r.warnings.any { it.contains("keyed exterior entry") })
        assertTrue(r.warnings.any { it.contains("floor") })
        // what it had enough of stays alone
        assertFalse(r.updates.any { it.itemName.contains("casing") || it.itemName.contains("Shim") || it.itemName.contains("Caulk") })
    }

    @Test
    fun windowsGetFoamCasingAndScrews() {
        val t = DoorTakeoff.compute(DoorPlan(listOf(DoorPlan.Opening(DoorPlan.Kind.WINDOW, 4, 36, 60))))
        assertEquals(4, t.foamKits); assertEquals(0, t.sillPans); assertEquals(12, t.casingSticks); assertEquals(0, t.entrySets)
        assertEquals(DoorPlan.Kind.WINDOW, DoorPlanReader.kindOf("Pella 36-in x 60-in Vinyl Double Hung Window"))
    }

    @Test
    fun applyTwiceChangesNothingTheSecondTime() {
        var lines = quote()
        val plan = DoorPlanReader.read(lines, "enlarge rough openings")
        lines = ApplyFixes.apply(lines, DoorChecker.check(lines, "16309 Clarysville Rd SW", "", emptyList(), plan))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(DoorChecker.check(lines, "16309 Clarysville Rd SW", "", emptyList(), plan)))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(DoorChecker.check(lines, "16309 Clarysville Rd SW", "", emptyList(), DoorPlanReader.read(lines, "enlarge rough openings"))))
    }
}
