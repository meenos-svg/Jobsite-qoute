package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.domain.LaborDefaults
import com.example.domain.LaborReason
import com.example.domain.QuoteLaborCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteLaborCheckTest {
    private val rates = GlobalSettings(hourlyLaborRate = 65.0, laborMarkupPct = 0.0)

    private fun line(id: Long, name: String, qty: Double, unit: String, hours: Double, cost: Double = 0.0, category: String = "Demo", sku: String? = null) =
        EstimateLineItemEntity(id = id, estimateId = 1, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours, matchedSkuCode = sku)

    private fun check(vararg lines: EstimateLineItemEntity, crew: Double = 0.0, book: List<PriceBookItemEntity> = emptyList(), reasons: Map<Long, LaborReason> = emptyMap(), rates: GlobalSettings = this.rates) =
        QuoteLaborCheck.check(lines.toList(), rates, book, reasons, crew)!!

    private val ceiling = line(1, "Tear out and dispose of existing drop ceiling", 253.0, "sq ft", 3.5)
    private val drywall = line(2, "Tear out and dispose of existing drywall", 550.0, "sq ft", 7.5)
    private val dumpster = line(3, "10-yard dumpster", 1.0, "each", 0.0, cost = 400.0)

    @Test
    fun showsManHoursAndPace() {
        val r = check(ceiling, drywall)
        assertEquals(11.0, r.hours, 0.001)
        assertEquals("72 sq ft per man-hour", r.lines[0].pace)
        assertEquals("30 min per sheet", check(line(1, "Drywall", 10.0, "sheet", 5.0)).lines[0].pace)
        assertEquals("2.5 hrs each", check(line(1, "Door", 2.0, "each", 5.0)).lines[0].pace)
        assertNull(check(line(1, "Crew", 5.0, "hours", 5.0)).lines[0].pace)
        assertNull(QuoteLaborCheck.check(emptyList(), rates, emptyList(), emptyMap(), 0.0))
    }

    @Test
    fun comparesThePriceWithTheCrewOnlyOnceTheCostIsSet() {
        val unknown = check(ceiling, drywall, dumpster)
        assertFalse(unknown.knowsCost || unknown.losesMoney || unknown.needsALook)
        assertNull(unknown.paysFor(unknown.laborPrice))
        val good = check(ceiling, drywall, dumpster, crew = 40.0)
        assertEquals("715.00", good.laborPrice.toPlainString())
        assertEquals("275.00", good.left.toPlainString())
        assertEquals(17.87, good.paysFor(good.laborPrice)!!, 0.001)
        assertFalse(good.needsALook)
        assertTrue(check(ceiling, drywall, dumpster, crew = 70.0).losesMoney)
        val marked = check(ceiling, rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 10.0))
        assertEquals(82.5, marked.chargedPerHour, 0.001)
        assertEquals("288.75", marked.laborPrice.toPlainString())
    }

    @Test
    fun tearOutNeedsSomethingPayingForTheDump() {
        assertTrue(check(ceiling, drywall).dump != null)
        assertNull(check(ceiling, dumpster).dump)
        assertNull(check(ceiling.copy(unitMaterialCost = 0.4)).dump)
        assertTrue("a kitchen disposal doesn't pay for the dump", check(ceiling, line(4, "1/2 HP Garbage Disposal", 1.0, "each", 1.0, cost = 120.0, category = "Plumbing")).dump != null)
        assertNull(check(line(4, "Install garbage disposal", 1.0, "each", 1.0, category = "Plumbing")).dump)
        assertNull(check(line(5, "Hang doors", 2.0, "each", 3.0, category = "Trim")).dump)
    }

    @Test
    fun flagsWorkWithNoManHours() {
        fun flags(vararg l: EstimateLineItemEntity) = check(*l).flagged.flatMap { it.flags }
        val studs = line(1, "2x4x8 Stud", 20.0, "each", 0.0, cost = 4.0, category = "Framing")
        assertEquals(listOf("No man-hours to install it"), flags(studs))
        assertEquals(emptyList<String>(), flags(studs, line(2, "Labor: framing", 1.0, "each", 6.0, category = "framing")))
        assertEquals(listOf("No man-hours on it"), flags(line(1, "Haul away old tub", 1.0, "each", 0.0)))
        // Screws, fees and work priced as a lump don't need hours
        assertEquals(emptyList<String>(), flags(line(1, "Deck Screws 5 lb", 1.0, "box", 0.0, cost = 30.0, category = "Fasteners"), dumpster, line(4, "Paint house (sub)", 1.0, "each", 0.0, cost = 900.0, category = "Painting")))
    }

    @Test
    fun flagsHoursUnderYourPriceBookAndHoursForAnotherQuantity() {
        val sheets = line(1, "Drywall sheet", 20.0, "sheet", 6.0, cost = 15.0, category = "Drywall", sku = "11")
        val book = PriceBookItemEntity(lowes_item_number = "11", category = "Drywall", itemName = "Drywall sheet", unit = "sheet", unitCost = 15.0, defaultLaborHrs = 0.5)
        assertEquals(listOf("Your Price Book has 10 man-hours for 20"), check(sheets, book = listOf(book)).flagged.single().flags)
        assertTrue(check(sheets.copy(laborHours = 9.5), book = listOf(book)).flagged.isEmpty())
        assertTrue("the app's own guess isn't proof", check(sheets, book = listOf(book.copy(sourceNote = LaborDefaults.ESTIMATE_TAG))).flagged.isEmpty())
        val grew = check(drywall, dumpster, reasons = mapOf(2L to LaborReason("253 sq ft x 1.78 min", 7.5, 253.0)))
        assertTrue(grew.flagged.single().flags.single().contains("the quantity is 550 now"))
    }
}
