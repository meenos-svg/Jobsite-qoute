package com.example

import com.example.data.ApprovedScopeSnapshot
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.domain.DuplicateLineItemChecker
import com.example.domain.EstimatingRules
import com.example.domain.FitCheck
import com.example.domain.HouseCleaning
import com.example.domain.JobSupplies
import com.example.domain.JobSupplies.Kind
import com.example.domain.OldPrices
import com.example.domain.QuoteLaborCheck
import com.example.domain.QuoteLookup
import com.example.domain.StoreNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobSuppliesTest {
    private var id = 1L
    private fun line(name: String, qty: Double = 1.0, unit: String = "each", cost: Double = 10.0, hours: Double = 1.0, category: String = "General") =
        EstimateLineItemEntity(id = id++, estimateId = 1, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours)
    private fun missing(vararg lines: EstimateLineItemEntity, notes: String = "", book: List<PriceBookItemEntity> = emptyList(), kept: Set<String> = emptySet()) =
        JobSupplies.check(lines.toList(), notes, book, 1, kept).missing
    private fun kinds(vararg names: String, notes: String = "") = missing(*names.map { line(it) }.toTypedArray(), notes = notes).map { it.kind }.toSet() - Kind.BAGS

    @Test fun anythingThatCutsWoodNeedsSawBlades() {
        listOf("2x4x8 stud", "2 x 10 x 12 pressure-treated", "Pressure-treated 2x10x8 buck for egress window", "3/4 plywood subfloor", "Primed casing", "Baseboard", "Composite deck boards",
            "6x6x12 post", "Hardwood flooring", "Fence pickets", "Frame basement walls", "Install crown molding").forEach { assertEquals(it, setOf(Kind.SAW), kinds(it)) }
        listOf("Joist hangers", "Framing nails", "Paint baseboard", "Drywall 4x8", "2x4 ceiling tile", "Baseboard heater", "Vinyl plank flooring", "Steel studs", "Deck screws", "Toilet", "Interior paint", "LED 2x4 light")
            .forEach { assertEquals(it, emptySet<Kind>(), kinds(it)) }
    }

    @Test fun anythingWithDemolitionNeedsSawzallBlades() {
        listOf("Tear out old floor", "Demo bathroom", "Demolition of existing deck", "Remove existing vanity", "Drywall removal", "Demo and haul debris").forEach { assertEquals(it, setOf(Kind.SAWZALL), kinds(it)) }
        listOf("Dumpster and dump fees", "Dirt and cut wall removal from the egress dig", "Trash removal", "Toilet").forEach { assertEquals(it, emptySet<Kind>(), kinds(it)) }
        assertEquals(setOf(Kind.SAWZALL), kinds("Toilet", notes = "Bathroom. Tear out the old tub, new toilet"))
        assertEquals(emptySet<Kind>(), kinds("Toilet", notes = "Demo already done by the owner. New toilet"))
        // The dump's line is filed under Demo
        assertEquals(listOf(Kind.BAGS), missing(line("Dumpster and dump fees", category = "Demo")).map { it.kind })
    }

    @Test fun trashBagsOnEveryJobUntilHeSaysNo() {
        assertEquals(listOf(Kind.BAGS), missing(line("Toilet")).map { it.kind })
        assertEquals(emptyList<JobSupplies.Need>(), missing(line("Toilet"), kept = setOf(JobSupplies.keepKey(1, Kind.BAGS))))
        assertEquals(1, missing(line("Toilet"), kept = setOf(JobSupplies.keepKey(2, Kind.BAGS))).size)
        assertEquals(emptyList<JobSupplies.Need>(), missing())
    }

    @Test fun whatIsOnTheQuoteIsNotAskedForAgain() {
        val job = arrayOf(line("2x4x8 stud"), line("Demo kitchen"))
        assertEquals(3, missing(*job).size)
        assertEquals(emptyList<JobSupplies.Need>(), missing(*job, line("Saw blades and sawzall blades"), line("Contractor bags")))
        // One kind of blade doesn't stand in for the other
        assertEquals(setOf(Kind.SAW, Kind.BAGS), missing(*job, line("Reciprocating saw blade set")).map { it.kind }.toSet())
        assertEquals(setOf(Kind.SAWZALL, Kind.BAGS), missing(*job, line("Miter saw blade")).map { it.kind }.toSet())
        assertEquals(3, missing(*job, line("Wall saw and diamond blade rental for egress opening")).size)
    }

    @Test fun addingThemSettlesItAndUpsetsNoOtherCheck() {
        val job = listOf(line("2x4x8 stud", 120.0, "board", category = "Framing"), line("Demo kitchen", hours = 24.0, cost = 0.0, category = "Demo"))
        val needs = missing(*job.toTypedArray())
        assertEquals(listOf(3.0, 2.0, 1.0), needs.map { it.line.qty })
        val after = job + needs.map { it.line.copy(id = id++) } + HouseCleaning.line(1, HouseCleaning.Job(1000.0), 7.0, false, HouseCleaning.Supply.entries).copy(id = id++)
        val result = JobSupplies.check(after, "", emptyList(), 1)
        assertEquals(emptyList<JobSupplies.Need>(), result.missing)
        assertTrue(result.hasCleaner)
        assertEquals(emptyMap<Long, Any>(), DuplicateLineItemChecker.flags(after))
        assertTrue(FitCheck.check(after, "Kitchen", "", 1).odd.isEmpty())
        val labor = QuoteLaborCheck.check(after, GlobalSettings(), emptyList(), emptyMap(), 0.0)!!
        assertEquals(emptyList<String>(), labor.flagged.map { it.item.itemName })
        assertTrue(after.none { OldPrices.missing(it) != null && it.id != job[1].id })
    }

    @Test fun bladesNeverPassForTheDump() {
        val job = listOf(line("Demo kitchen", hours = 24.0, cost = 0.0, category = "Demo"), line("Demolition sawzall blades", cost = 25.0, hours = 0.0), line("Debris bags", cost = 20.0, hours = 0.0))
        val dump = QuoteLaborCheck.check(job, GlobalSettings(), emptyList(), emptyMap(), 0.0)!!.dump
        assertNotNull(dump)
        assertNull(dump!!.line)
        assertTrue(dump.needsFee)
    }

    @Test fun hisOwnPriceBookItemComesFirst() {
        val book = listOf(PriceBookItemEntity("355464", "DEWALT 7-1/4-in 24-Tooth Circular Saw Blade", "Hardware", "each", 14.5, 0.0), PriceBookItemEntity("1", "Diamond blade", "Hardware", "each", 40.0, 0.0))
        val saw = missing(line("2x4x8 stud"), book = book).first { it.kind == Kind.SAW }.line
        assertEquals("355464" to 14.5, saw.matchedSkuCode to saw.unitMaterialCost)
        assertFalse(saw.needsVerification)
        // No number is made up for the ones that aren't in it
        val bags = missing(line("2x4x8 stud"), book = book).first { it.kind == Kind.BAGS }.line
        assertNull(bags.matchedSkuCode)
        assertTrue(bags.needsVerification)
    }

    @Test fun cleaningHoursGoByTheSizeAndTheDust() {
        fun hours(sqFt: Double, dust: HouseCleaning.Dust) = HouseCleaning.Job(sqFt, dust).hours
        assertEquals(listOf(10.0, 13.5, 20.0), HouseCleaning.Dust.entries.map { hours(2000.0, it) })
        // Phillip's four hour clean is the least it starts from, and what it uses when the size isn't known
        assertEquals(4.0, hours(120.0, HouseCleaning.Dust.HEAVY), 0.0)
        assertEquals(4.0, hours(0.0, HouseCleaning.Dust.LIGHT), 0.0)
        fun read(vararg l: EstimateLineItemEntity) = JobSupplies.check(l.toList(), "", emptyList(), 1).cleaning
        assertEquals(HouseCleaning.Job(900.0, HouseCleaning.Dust.LIGHT), read(line("Vinyl plank flooring", 900.0, "sq ft", category = "Flooring")).let { it.copy(sqFt = Math.round(it.sqFt).toDouble()) })
        assertEquals(HouseCleaning.Dust.HEAVY, read(line("Drywall 4x8", 20.0, "sheet"), line("Demo kitchen")).dust)
        assertEquals(HouseCleaning.Dust.NORMAL, read(line("Demo kitchen")).dust)
        assertEquals(HouseCleaning.Dust.NORMAL, read(line("Drywall screws"), line("Demo kitchen")).dust)
    }

    @Test fun theCleanerIsOnlyOfferedAndIsChargedAsLabor() {
        val r = JobSupplies.check(listOf(line("Vinyl plank flooring"), line("Trash bags")), "", emptyList(), 1)
        assertFalse(r.hasCleaner)
        assertTrue(r.missing.isEmpty())
        // Sweeping up after yourselves isn't a cleaner, and neither is PVC cleaner
        listOf("Final clean up", "PVC primer and cleaner", "Daily cleanup").forEach { assertFalse(it, JobSupplies.check(listOf(line(it)), "", emptyList(), 1).hasCleaner) }
        listOf("House cleaning", "Final cleaning", "Cleaning service").forEach { assertTrue(it, JobSupplies.check(listOf(line(it)), "", emptyList(), 1).hasCleaner) }
        val clean = HouseCleaning.line(1, HouseCleaning.Job(), 4.0, false, emptyList()).copy(id = 5)
        val quote = QuoteLaborCheck.check(listOf(clean), GlobalSettings(hourlyLaborRate = 65.0, laborMarkupPct = 0.0), emptyList(), emptyMap(), 0.0)!!
        assertEquals(0, java.math.BigDecimal(260).compareTo(quote.laborPrice))
        assertNull(OldPrices.missing(clean))
    }

    @Test fun suppliesAreInTheCleaningPriceButNotOnTheListToBuy() {
        val picked = HouseCleaning.Supply.entries - HouseCleaning.Supply.GLOVES
        val clean = HouseCleaning.line(1, HouseCleaning.Job(1000.0), 7.0, false, picked).copy(id = 6)
        assertEquals(picked.sumOf { it.price }, clean.unitMaterialCost, 0.0)
        // A bigger house takes more of them
        assertEquals(2 * clean.unitMaterialCost, HouseCleaning.line(1, HouseCleaning.Job(3000.0), 20.0, false, picked).unitMaterialCost, 0.0)
        assertTrue(clean.verificationNote.contains("Bleach") && clean.verificationNote.contains(HouseCleaning.BLEACH_WARNING) && !clean.verificationNote.contains("Gloves"))
        val stud = line("2x4x8 stud")
        // The receipt comes off this, so the running material balance still works
        val calc = com.example.domain.EstimateCalculator.calculate(listOf(stud, clean), GlobalSettings())
        assertEquals(0, java.math.BigDecimal(10 + clean.unitMaterialCost).compareTo(calc.materialSubtotal))
        val toBuy = com.example.data.CloudActiveJob.buildMaterialShoppingList(ApprovedScopeSnapshot(), listOf(stud, clean))
        assertEquals(listOf("2x4x8 stud"), toBuy.map { it["itemName"] })
        // And nobody looks up a Lowe's number for it
        assertNull(StoreNumbers.noNumberLabel(clean))
        assertTrue(QuoteLookup.wanted(listOf(clean), emptyList(), emptyMap(), 0).isEmpty())
    }

    @Test fun theAiIsToldToo() = assertTrue(EstimatingRules.promptBlock("Paint the bedroom").contains("sawzall blades"))
}
