package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.domain.CheckKind
import com.example.domain.LaborDefaults
import com.example.domain.NeedsHours
import com.example.domain.QuoteLaborCheck
import com.example.domain.RoomChecker
import com.example.domain.RoomPlan
import com.example.domain.StartingHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsHoursTest {
    private fun line(category: String, unit: String, name: String, hours: Double = 0.0, qty: Double = 3.0, sku: String? = null) =
        EstimateLineItemEntity(id = 1, estimateId = 1, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = 20.0, laborHours = hours, matchedSkuCode = sku)

    private fun check(l: EstimateLineItemEntity, book: List<PriceBookItemEntity> = emptyList()) =
        QuoteLaborCheck.check(listOf(l), GlobalSettings(), book, emptyMap(), 0.0)!!

    private fun book(name: String, unit: String, hours: Double, note: String = "") =
        PriceBookItemEntity(lowes_item_number = "77", category = "Painting", itemName = name, unit = unit, unitCost = 30.0, defaultLaborHrs = hours, sourceNote = note)

    private val ASKS = listOf(
        Triple("Painting", "gallon", "Interior Wall Paint Eggshell (1-gal)"), Triple("Painting", "each", "Valspar Ceiling Paint 5-Gallon"),
        Triple("Flooring", "box", "Luxury Vinyl Plank Flooring (20 sq ft box)"), Triple("Flooring", "box", "Hardwood Flooring (20 sq ft box)"),
        Triple("Flooring", "sq ft", "Porcelain Floor Tile (sq ft)"), Triple("Tile", "sq ft", "Ceramic Wall Tile"), Triple("Flooring", "sq ft", "Carpet (sq ft)"),
        Triple("Concrete", "cu yd", "Ready-Mix Concrete 3,000 psi (cu yd)"), Triple("Doors & Windows", "each", "36-in x 80-in Prehung Exterior Door"),
        Triple("Doors & Windows", "each", "36 x 48 Vinyl Window"), Triple("Siding", "box", "Vinyl Siding Double 4-in Lap"), Triple("Insulation", "roll", "R-13 Insulation Batt"),
        Triple("Cabinets", "each", "36-in Base Cabinet"), Triple("Cabinets", "ln ft", "Laminate Countertop"), Triple("Bath & Shower", "each", "60-in Alcove Bathtub"),
        Triple("Bath & Shower", "each", "Tub and Shower Kit"), Triple("Bath & Shower", "each", "30-in Vanity with Top"), Triple("Plumbing", "ln ft", "1/2-in PEX"),
        Triple("Plumbing", "each", "50-Gal Electric Water Heater"), Triple("General", "each", "Aluminum Gutter 10-ft"), Triple("Trim", "board", "Crown Moulding 12-ft")
    )
    private val QUIET = listOf(
        Triple("Electrical", "each", "GFCI Outlet"), Triple("General", "each", "Electric Panel 200A"), Triple("General", "each", "Gas Furnace"), Triple("General", "each", "Boiler"),
        Triple("Painting", "each", "Paint house (sub)"), Triple("Painting", "each", "Paint Roller Covers"), Triple("Painting", "roll", "Painter's Tape"),
        Triple("Flooring", "bag", "Sanded Grout (25-lb bag)"), Triple("Flooring", "sq ft", "Carpet Pad (sq ft)"), Triple("Doors & Windows", "each", "Window Film"),
        Triple("General", "box", "Contractor Trash Bags"), Triple("General", "each", "Sawzall Blades"), Triple("General", "each", "Glass and Tile Cleaner"),
        Triple("Concrete", "each", "Concrete Delivery Short Load Fee"), Triple("Demo", "each", "10-yard dumpster")
    )

    @Test
    fun workThatTakesTimeAsksBeforeItGoesOutAtZero() {
        ASKS.forEach { (c, u, n) ->
            assertEquals(n, listOf("No man-hours to install it"), check(line(c, u, n)).flagged.flatMap { it.flags })
            assertTrue(n, check(line(c, u, n)).needsALook)
            assertTrue("$n has hours", check(line(c, u, n, hours = 4.0)).flagged.isEmpty())
        }
    }

    @Test
    fun partsSubsAndOtherTradesStayQuiet() {
        QUIET.forEach { (c, u, n) -> assertEquals(n, emptyList<String>(), check(line(c, u, n)).flagged.flatMap { it.flags }) }
    }

    @Test
    fun aLineWithNoHoursIsOfferedThePriceBooks() {
        val paint = line("Painting", "gallon", "Interior Wall Paint Eggshell (1-gal)")
        assertEquals("no number on the line, gal and gallon are the same", 7.5, check(paint, listOf(book(paint.itemName, "gal", 2.5))).lines.single().bookHours!!, 0.001)
        assertEquals("a starting number instead", 6.0, check(paint, listOf(book("Exterior Wall Paint (1-gal)", "gal", 2.5))).lines.single().bookHours!!, 0.001)
        assertEquals("a starting number instead", 6.0, check(paint, listOf(book(paint.itemName, "gal", 2.5, LaborDefaults.ESTIMATE_TAG))).lines.single().bookHours!!, 0.001)
    }

    @Test
    fun partsACheckAddsTakeThePriceBooksHours() {
        val result = RoomChecker.check(listOf(line("General", "each", "Bedroom")), plan = RoomPlan(listOf(RoomPlan.Room("Bedroom", 12.0, 14.0))))
        assertEquals(CheckKind.ROOMS, result.kind)
        val wall = result.additions.first { it.itemName.startsWith("Interior Wall Paint") }
        assertEquals(0.0, wall.laborHours, 0.0)
        val filled = NeedsHours.withBookHours(result, listOf(book(wall.itemName, "gal", 2.0)))
        assertEquals(wall.qty * 2.0, filled.additions.first { it.itemName == wall.itemName }.laborHours, 0.001)
        // Nothing in the Price Book for the rest, so work that would go on at zero gets a starting number that says so
        val started = NeedsHours.withBookHours(result, emptyList()).additions
        assertEquals(wall.qty * 2.0, started.first { it.itemName == wall.itemName }.laborHours, 0.001)
        assertTrue(started.first { it.itemName.contains("Joint Compound") }.let { it.laborHours == it.qty * 8.0 && StartingHours.NOTE in it.verificationNote })
        assertEquals(0.0, started.first { it.itemName.contains("Screws") }.laborHours, 0.0)
        assertEquals("hours a check has stay", result.additions.first { it.itemName.contains("Panel") }, started.first { it.itemName.contains("Panel") })
    }
}
