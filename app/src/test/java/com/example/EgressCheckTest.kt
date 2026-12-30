package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.HoursCushion
import com.example.domain.DeckCheckResult
import com.example.domain.DuplicateLineItemChecker
import com.example.domain.EgressChecker
import com.example.domain.EgressPlan
import com.example.domain.EgressPlanReader
import com.example.domain.EstimatingRules
import com.example.domain.FitCheck
import com.example.domain.QuoteLaborCheck
import com.example.domain.TaxRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phillip's bedroom quote, 29 Dec: one line for the egress, $1,850 and 16 hours, with no gravel, drain or digging. */
class EgressCheckTest {
    private var id = 1L
    private fun line(name: String, qty: Double = 1.0, unit: String = "each", cost: Double = 10.0, hours: Double = 1.0, note: String = "", category: String = "Windows") =
        EstimateLineItemEntity(id = id++, estimateId = 1, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours, verificationNote = note)

    private val his = line("Egress Window Well and Inswing Casement Window", cost = 1850.0, hours = 16.0, note = "1 egress unit x 960 min excavation, cut concrete, and install = 16 hrs")
    private val bedroom = listOf(his, line("Moisture-resistant drywall 4x8", 20.0, "sheet", category = "Drywall"), line("Primed casing", 5.0, "board", category = "Trim"), line("Exterior sealant", 2.0, "tube", category = "Doors"))

    private fun check(lines: List<EstimateLineItemEntity>, notes: String = "", plan: EgressPlan? = EgressPlanReader.read(lines, notes), cushion: HoursCushion = HoursCushion.NONE) =
        EgressChecker.check(lines, "Sample Client", plan, cushion)
    private fun DeckCheckResult.adds(word: String) = additions.filter { it.itemName.contains(word, ignoreCase = true) }

    @Test fun hisQuoteGetsEverythingTheEgressNeeds() {
        val r = check(bedroom)
        listOf("Excavator", "Dirt", "gravel", "drain", "header", "treated", "Flashing", "sealant", "anchors", "trim", "Topsoil", "permit", "cover", "saw")
            .forEach { assertEquals(it, 1, r.adds(it).size) }
        assertEquals(14, r.additions.size)
        // Two days: one to dig, one to backfill and tamp
        assertEquals(Triple(2.0, "day", 1500.0), r.adds("Excavator").single().let { Triple(it.qty, it.unit, it.unitMaterialCost) })
        assertEquals(1.0, check(bedroom, plan = EgressPlan(digDays = 1.0)).adds("Excavator").single().qty, 0.0)
        assertEquals(5.0, r.adds("gravel").single().qty, 0.0)
        // It has the window and the well already; only the hours are short: 6 + 4 + 12 to cut a poured wall
        assertEquals(16.0 to 22.0, r.updates.single().let { it.oldLaborHours to it.newLaborHours })
        assertTrue(r.warnings.any { it.contains("solid concrete foundation wall and a well 60 in deep") })
    }

    @Test fun addingThemLeavesNothingForAnyCheckToAsk() {
        val after = ApplyFixes.apply(bedroom, check(bedroom))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(check(after)))
        // Dropping the excavator to one day on the line is his call
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(check(after.map { if (it.unit == "day") it.copy(qty = 1.0) else it })))
        val new = after.drop(bedroom.size)
        val labor = QuoteLaborCheck.check(after, GlobalSettings(hourlyLaborRate = 75.0), emptyList(), emptyMap(), 0.0)!!
        assertEquals(emptyList<String>(), labor.lines.filter { l -> new.any { it.id == l.item.id } }.flatMap { it.flags })
        assertEquals(emptyList<String>(), FitCheck.check(after, "Adding a bedroom", "Basement bedroom", 1).odd.map { it.line.itemName })
        assertEquals(emptySet<Long>(), DuplicateLineItemChecker.flags(after).keys)
        val egress = after.filter { it.id == his.id } + new
        assertEquals(36.45, egress.sumOf { it.laborHours }, 0.01)
        assertEquals(6606.0, egress.sumOf { it.unitMaterialCost * it.qty }, 0.01)
    }

    @Test fun plasticWellsWithStepsNeedNoLadder() {
        val well = line("Plastic egress window well with built-in steps", cost = 1700.0, hours = 4.0)
        val r = check(listOf(line("Egress casement window", cost = 900.0, hours = 20.0), well))
        assertTrue(r.adds("Ladder").isEmpty() && r.adds("Egress well, plastic").isEmpty())
        val none = check(listOf(line("Egress casement window", cost = 900.0, hours = 20.0)))
        assertEquals(1700.0, none.adds("Egress well, plastic").single().unitMaterialCost, 0.0)
        assertTrue(none.adds("Ladder").isEmpty())
        // A steel well has no steps, so a deep one needs a ladder and a shallow one doesn't
        val steel = listOf(his, line("Steel egress well", cost = 1000.0, hours = 4.0))
        assertEquals(1, check(steel).adds("Ladder").size)
        assertTrue(check(steel, "Egress well 40 in deep").adds("Ladder").isEmpty())
    }

    @Test fun halfDaysBillAsHalfDays() {
        fun billed(days: Double) = check(bedroom, plan = EgressPlan(digDays = days)).adds("Excavator").single()
            .let { com.example.domain.EstimateCalculator.computeBilledQty(it.qty, it.wastePct) * it.unitMaterialCost }
        assertEquals(listOf(750.0, 1500.0, 2250.0, 3000.0), listOf(0.5, 1.0, 1.5, 2.0).map(::billed))
        val after = ApplyFixes.apply(bedroom, check(bedroom, plan = EgressPlan(digDays = 0.5)))
        val labor = QuoteLaborCheck.check(after, GlobalSettings(hourlyLaborRate = 75.0), emptyList(), emptyMap(), 0.0)!!
        assertTrue(labor.lines.none { it.item.unit == "half day" })
    }

    @Test fun wallOpeningAndDrainChangeTheWork() {
        val block = check(listOf(his), "Egress in a block wall, 40 in deep")
        assertEquals(18.0, block.updates.single().newLaborHours, 0.0)
        val there = check(listOf(his), plan = EgressPlan(newOpening = false))
        assertTrue(there.adds("saw").isEmpty() && there.adds("header").isEmpty() && there.updates.isEmpty())
        val hired = check(listOf(his), plan = EgressPlan(cutterHired = true))
        assertEquals(1500.0, hired.adds("Concrete cutter").single().unitMaterialCost, 0.0)
        assertTrue(hired.adds("saw").isEmpty() && hired.updates.isEmpty())
        assertTrue(check(listOf(his), plan = EgressPlan(footingDrain = false)).adds("gravel").single().qty > 5.0)
        assertEquals(10.0, check(listOf(his.copy(qty = 2.0))).adds("gravel").single().qty, 0.0)
        assertEquals(2.0, check(listOf(his.copy(qty = 2.0))).adds("Excavator").single().qty, 0.0)
    }

    @Test fun leavesHoursHeSetAndPartsAlreadyThere() {
        val typed = check(listOf(his), cushion = HoursCushion(10.0, mapOf(his.id to 16.0)))
        assertTrue(typed.updates.isEmpty() && typed.warnings.any { it.contains("you set 16 hours") })
        val some = listOf(his, line("Pea gravel for window well", 3.0, "ton"), line("Justin's excavator, dig egress", cost = 600.0), line("Building permit"))
        val r = check(some)
        assertTrue(r.adds("Excavator").isEmpty() && r.adds("permit").isEmpty() && r.adds("gravel").isEmpty())
        assertEquals(5.0, r.updates.single { it.itemName.contains("gravel") }.newQty, 0.0)
        // One big price with the dig in it isn't charged for the dig twice
        assertTrue(check(listOf(his.copy(unitMaterialCost = 6000.0))).adds("Excavator").isEmpty())
    }

    @Test fun onlyWhenAnEgressIsGoingIn() {
        assertNotNull(EgressPlanReader.read(emptyList(), "Basement bedroom. Add an egress window on the back wall"))
        assertEquals(1, check(emptyList(), "Add an egress window").adds("Egress window, in-swing").size)
        assertNull(EgressPlanReader.read(emptyList(), "Finish basement. It already has an egress window"))
        assertNull(EgressPlanReader.read(emptyList(), "No egress needed"))
        assertNull(EgressPlanReader.read(listOf(line("Window well cover")), ""))
        assertNull(EgressPlanReader.read(listOf(line("36-in x 60-in Vinyl Double Hung Window")), "Replace 4 windows"))
        assertNull(EgressPlanReader.read(listOf(line("Egress door")), ""))
        assertEquals(2, EgressPlanReader.read(emptyList(), "Put in two egress windows")!!.count)
    }

    @Test fun flagsWhatCodeWontPass() {
        assertTrue(check(listOf(his), plan = EgressPlan(sillIn = 50)).warnings.any { it.contains("50 in off the floor") })
        assertTrue(check(listOf(his), plan = EgressPlan(wellOutIn = 30)).warnings.any { it.contains("too small") })
        assertTrue(check(listOf(line("Egress window 32 x 18 casement"))).warnings.any { it.contains("too small to be an egress") })
    }

    @Test fun itsRightStopsTheAskingAndPlansSurviveSaving() {
        val r = check(bedroom)
        assertEquals(14, EgressChecker.gap(r, 1, emptySet())!!.missing.size)
        assertNull(EgressChecker.gap(r, 1, setOf(EgressChecker.gapKey(1))))
        assertNotNull(EgressChecker.gap(r, 2, setOf(EgressChecker.gapKey(1))))
        val plan = EgressPlan(2, true, false, 48, 50, 40, 42, false, true, 600.0, 1.5, 30, 42, false)
        assertEquals(plan, EgressPlan.parse(plan.encode()))
    }

    @Test fun hiredWorkIsNotTaxedAndTheAiIsToldToo() {
        val r = check(listOf(his), plan = EgressPlan(cutterHired = true))
        assertTrue(TaxRules.isNonTaxableName(r.adds("Excavator").single().itemName) && TaxRules.isNonTaxableName(r.adds("Concrete cutter").single().itemName))
        assertFalse(TaxRules.isNonTaxableName("Clean gravel for egress well"))
        assertTrue(EstimatingRules.promptBlock("Add an egress window").contains("clean gravel"))
        assertFalse(EstimatingRules.promptBlock("Paint the bedroom").contains("gress"))
    }
}
