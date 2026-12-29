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
    private val dumpster = line(3, "10-yard dumpster", 1.0, "each", 2.0, cost = 400.0)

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
        assertEquals("845.00", good.laborPrice.toPlainString())
        assertEquals("325.00", good.left.toPlainString())
        assertEquals(21.12, good.paysFor(good.laborPrice)!!, 0.001)
        assertFalse(good.needsALook)
        assertTrue(check(ceiling, drywall, dumpster, crew = 70.0).losesMoney)
        val marked = check(ceiling, rates = GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 10.0))
        assertEquals(82.5, marked.chargedPerHour, 0.001)
        assertEquals("288.75", marked.laborPrice.toPlainString())
    }

    @Test
    fun theDumpNeedsItsChargeAndManHours() {
        val none = check(ceiling, drywall).dump!!
        assertTrue(none.line == null && none.needsFee && none.needsHours)
        assertEquals("shown so hauling isn't counted twice", 11.0, none.tearOutHours, 0.001)
        assertNull(check(ceiling, dumpster).dump)
        val feeOnly = check(ceiling, dumpster.copy(laborHours = 0.0)).dump!!
        assertTrue(feeOnly.line!!.id == 3L && !feeOnly.needsFee && feeOnly.needsHours)
        val hoursOnly = check(ceiling, line(4, "Haul away debris", 1.0, "each", 3.0)).dump!!
        assertTrue(hoursOnly.line!!.id == 4L && hoursOnly.needsFee && !hoursOnly.needsHours)
        assertTrue("a dump line is looked at without any tear-out", check(dumpster.copy(laborHours = 0.0)).dump != null)
        assertNull("the charge and hours are on the tear-out line", check(ceiling.copy(unitMaterialCost = 0.4)).dump)
        val bare = dumpster.copy(laborHours = 0.0)
        assertNull("he said the hauling is in the tear-out", QuoteLaborCheck.check(listOf(ceiling, bare), rates, emptyList(), emptyMap(), 0.0, setOf(QuoteLaborCheck.okayKey(bare)))!!.dump)
        assertTrue("a kitchen disposal doesn't pay for the dump", check(ceiling, line(4, "1/2 HP Garbage Disposal", 1.0, "each", 1.0, cost = 120.0, category = "Plumbing")).dump != null)
        assertNull(check(line(4, "Install garbage disposal", 1.0, "each", 1.0, category = "Plumbing")).dump)
        assertNull(check(line(5, "Hang doors", 2.0, "each", 3.0, category = "Trim")).dump)
    }

    @Test
    fun theDumpLineKeepsWhatItHasAndItsHoursCount() {
        val filled = QuoteLaborCheck.dumpLine(dumpster.copy(laborHours = 0.0), 1, 0.0, 3.0)
        assertEquals(400.0, filled.unitMaterialCost, 0.0)
        assertEquals(3.0, filled.laborHours, 0.0)
        val made = QuoteLaborCheck.dumpLine(null, 1, 250.0, 4.0).copy(id = 9)
        val r = check(ceiling, made)
        assertNull(r.dump)
        assertEquals(7.5, r.hours, 0.001)
        val before = check(ceiling)
        assertEquals(r.total, before.totalWithDump(before.dump!!, 250.0, 4.0))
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
        val short = check(sheets, book = listOf(book))
        assertEquals(10.0, short.lines.single().bookHours!!, 0.001)
        assertTrue(short.asksAbout(short.lines.single()))
        assertFalse("the Price Book is a baseline, not proof", short.needsALook)
        assertNull(check(sheets.copy(laborHours = 9.5), book = listOf(book)).lines.single().bookHours)
        assertTrue("the app's own guess isn't proof", check(sheets, book = listOf(book.copy(sourceNote = LaborDefaults.ESTIMATE_TAG))).lines.single().bookHours == null)
        val grew = check(drywall, dumpster, reasons = mapOf(2L to LaborReason("253 sq ft x 1.78 min", 7.5, 253.0)))
        assertTrue(grew.flagged.single().flags.single().contains("the quantity is 550 now"))
    }

    @Test
    fun aYesToTheHoursHoldsUntilTheHoursOrAmountChange() {
        val book = PriceBookItemEntity(lowes_item_number = "11", category = "Drywall", itemName = "Drywall sheet", unit = "sheet", unitCost = 15.0, defaultLaborHrs = 0.5)
        val sheets = line(1, "Drywall sheet", 20.0, "sheet", 6.0, cost = 15.0, category = "Drywall", sku = "11")
        fun asks(l: EstimateLineItemEntity) = QuoteLaborCheck.check(listOf(l), rates, listOf(book), emptyMap(), 0.0, setOf(QuoteLaborCheck.okayKey(sheets)))!!.let { it.asksAbout(it.lines.single()) }
        assertFalse(asks(sheets))
        assertFalse("a new price isn't new hours", asks(sheets.copy(unitMaterialCost = 20.0)))
        assertTrue(asks(sheets.copy(laborHours = 5.0)))
        assertTrue(asks(sheets.copy(qty = 25.0)))
    }
}
