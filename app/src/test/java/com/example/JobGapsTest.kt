package com.example

import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.PriceBookItemEntity
import com.example.domain.DuplicateLineItemChecker
import com.example.domain.FitCheck
import com.example.domain.JobGaps
import com.example.domain.OldPrices
import com.example.domain.PlumbingRate
import com.example.domain.QuoteLaborCheck
import com.example.domain.RoofChecker
import com.example.domain.RoofPlan
import com.example.domain.RoofPlanReader
import com.example.domain.SidingChecker
import com.example.domain.SidingPlan
import com.example.domain.SidingPlanReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobGapsTest {
    private var id = 1L
    private fun line(name: String, qty: Double = 1.0, unit: String = "each", hours: Double = 2.0, category: String = "General", cost: Double = 10.0) =
        EstimateLineItemEntity(id = id++, estimateId = 1, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours)
    private fun gaps(vararg lines: EstimateLineItemEntity, notes: String = "", kept: Set<String> = emptySet(), book: List<PriceBookItemEntity> = emptyList(), soon: List<String> = emptyList(), tm: Boolean = false) =
        JobGaps.check(lines.toList(), notes, book, 1, kept, soon, tm)
    /** Without the ones every job gets. */
    private fun ids(vararg lines: EstimateLineItemEntity, notes: String = "") = gaps(*lines, notes = notes).filter { it.trade != JobGaps.Trade.JOB }.map { it.key.substringAfterLast(":") }.toSet()

    private val JOBS = mapOf(
        "bath" to listOf(line("Two-Piece Toilet"), line("60-in Alcove Bathtub"), line("36-in Bathroom Vanity"), line("Shower Wall Tile", 80.0, "sq ft")),
        "kitchen" to listOf(line("36-in Base Cabinet", 6.0), line("30-in Wall Cabinet", 6.0), line("Undermount Kitchen Sink")),
        "plumbing" to listOf(line("1/2-in PEX Pipe", 120.0, "ln ft"), line("50-Gal Gas Water Heater")),
        "insulation" to listOf(line("R-13 Insulation Batts", 800.0, "sq ft")),
        "fence" to listOf(line("6-ft Privacy Fence", 96.0, "ln ft")),
        "gutters" to listOf(line("Aluminum Gutter 10-ft", 14.0)),
        "trim" to listOf(line("Primed Baseboard", 200.0, "ln ft")),
        "drywall" to listOf(line("1/2-in x 4-ft x 8-ft Drywall Panel", 40.0, "sheet"), line("Interior Wall Paint (1-gal)", 5.0, "gallon")),
        "doors" to listOf(line("Prehung Interior Door", 4.0), line("Vinyl Double-Hung Window", 6.0)),
        "framing" to listOf(line("2x4x8 Stud", 40.0, "board"), line("Concrete slab patch")),
        "siding" to listOf(line("Vinyl Siding", 15.0, "square")), "roof" to listOf(line("Architectural Shingles", 60.0, "bundle")),
        "concrete" to listOf(line("Ready-Mix Concrete", 5.0, "cu yd"))
    )

    @Test fun everyTradeIsAskedAboutItsPartsAndTime() {
        fun of(k: String) = ids(*JOBS.getValue(k).toTypedArray())
        assertEquals(setOf("wax", "out-toilet", "tub-valve", "tub-drain", "out-tub", "vanity-faucet", "vanity-top", "vanity-drain", "out-vanity", "bath-caulk", "shutoffs", "thinset", "grout", "wet-board", "waterproof"), of("bath"))
        assertEquals(setOf("cab-screws", "cab-filler", "cab-pulls", "counter", "out-cabinets", "kitchen-faucet", "kitchen-drain", "shutoffs"), of("kitchen"))
        assertEquals(setOf("fittings", "leak-test", "open-walls", "heater-kit", "heater-pan", "out-water heater"), of("plumbing"))
        assertEquals(setOf("staples", "air-seal"), of("insulation"))
        assertEquals(setOf("posts", "post-concrete", "rails", "fence-screws", "gate", "out-fence"), of("fence"))
        assertEquals(setOf("gutter-hangers", "downspouts", "elbows", "gutter-ends", "out-gutters"), of("gutters"))
        assertEquals(setOf("trim-nails", "trim-filler", "trim-paint"), of("trim"))
        assertEquals(setOf("finish", "tape", "drywall-screws", "paint-prep", "paint-supplies"), of("drywall"))
        assertEquals(setOf("knobs", "out-doors", "out-windows"), of("doors"))
        assertEquals(setOf("out-siding"), of("siding"))
        assertEquals(setOf("out-shingles"), of("roof"))
        assertEquals(setOf("dig"), of("concrete"))
    }

    /** Adding everything settles it, and no other check has anything to say about the new lines. */
    @Test fun addingThemSettlesItAndUpsetsNoOtherCheck() = JOBS.forEach { (name, job) ->
        val needs = gaps(*job.toTypedArray())
        val added = needs.mapNotNull { it.line }.map { it.copy(id = id++) }
        val after = job + added
        assertEquals(name, needs.filter { it.line == null }.map { it.key }, gaps(*after.toTypedArray()).map { it.key })
        val new = added.map { it.id }.toSet()
        assertEquals(name, emptyList<String>(), DuplicateLineItemChecker.flags(after).filterKeys { it in new }.keys.map { k -> after.first { it.id == k }.itemName })
        assertEquals(name, emptyList<String>(), FitCheck.check(after, name, "", 1).odd.map { it.line.itemName })
        assertEquals(name, emptyList<String>(), added.filter { OldPrices.missing(it) != null }.map { it.itemName }.filterNot { it.startsWith("Insulation blower") })
        val labor = QuoteLaborCheck.check(after, GlobalSettings(), emptyList(), emptyMap(), 0.0)!!
        assertEquals(name, emptyList<String>(), labor.flagged.filter { it.item.id in new }.map { it.item.itemName })
    }

    @Test fun electricHvacAndBoilersAreLeftAlone() {
        assertEquals(emptyList<JobGaps.Need>(), gaps(line("GFCI Outlet", category = "Electrical"), line("Gas Furnace"), line("Boiler"), line("Mini-split heat pump")))
        assertEquals(emptyList<JobGaps.Need>(), gaps(line("Plumbing rough-in (sub)")))
    }

    @Test fun whatIsThereOrTurnedDownIsNotAskedAgain() {
        assertFalse("wax" in ids(line("Toilet"), line("Wax ring")))
        assertFalse("out-toilet" in ids(line("Toilet"), line("Demo bathroom")))
        assertFalse("out-toilet" in ids(line("Toilet"), line("Demo and haul debris")))
        assertTrue("out-toilet" in ids(line("Toilet"), line("Tear out old carpet")))
        assertFalse("out-toilet" in ids(line("Toilet"), notes = "New construction bath"))
        assertFalse(gaps(line("Toilet"), kept = setOf(JobGaps.key(1, "wax"))).any { it.key.endsWith(":wax") })
        assertTrue(gaps(line("Toilet"), kept = setOf(JobGaps.key(2, "wax"))).any { it.key.endsWith(":wax") })
        assertFalse(gaps(line("Vinyl Siding", 10.0, "square"), soon = listOf(JobGaps.SIDING_TEAR_OFF)).any { it.key.endsWith("out-siding") })
        // A part by itself doesn't call for the rest
        assertEquals(emptySet<String>(), ids(line("Toilet seat"), line("Fence post caps"), line("Window blinds"), line("Cabinet knobs")))
        assertEquals(emptySet<String>(), ids(line("Set egress window")))
    }

    /** Phillip's basement bedroom went out without these (30 Dec 2026). */
    @Test fun aWallInABasementNeedsMoreThanStuds() {
        val quote = listOf(line("2x4x8 SPF Framing Studs", 30.0, "board"), line("2x4x10 SPF Framing Studs", 10.0, "board"), line("3.5 in x 50 ft sill seal", unit = "roll"),
            line("36-in x 80-in Hollow Core Prehung Interior Door"), line("Heavy Duty Composite Door Shim Pack (12-pack)"),
            line("GRK R4 #8 x 1 1/2-in Wood to wood Polymer Exterior Multi-material screws 110 -Per Box", unit = "box"), line("18 Gauge 1 1/4-in Brad Nails (1000 Count Box)", unit = "box"),
            line("#6 x 1 1/4-in Coarse Thread Drywall Screws (5-lb Box)", unit = "box"), line("6-mil Polyethylene Underlayment Moisture Vapor Barrier for Concrete Slab", 370.0, "sq ft"))
        val asked = ids(*quote.toTypedArray(), notes = "adding a bedroom to a basement")
        assertTrue(asked.toString(), asked.containsAll(setOf("framing-nails", "treated-plate", "concrete-anchors", "knobs")))
        val had = quote + listOf(line("2x4x16 Pressure-Treated Plate"), line("Paslode 3-in x 0.120 Framing Nails"), line("Tapcon 1/4 x 2-3/4"), line("Schlage Bed and Bath Privacy Lever"))
        assertEquals(emptySet<String>(), ids(*had.toTypedArray(), notes = "basement").intersect(setOf("framing-nails", "treated-plate", "concrete-anchors", "knobs")))
        // Upstairs there's no slab to bolt to
        val up = ids(line("2x4x8 Stud", 20.0, "board"), notes = "Bedroom upstairs")
        assertTrue("framing-nails" in up && "treated-plate" !in up && "concrete-anchors" !in up)
        listOf("3-1/4 in. 16d Sinker Nails", "GRK #9 x 2-1/2 in. Construction Screws", "Deck Screws 3-in").forEach { assertFalse(it, "framing-nails" in ids(line("2x4x8 Stud"), line(it))) }
        listOf("1 5/8-in Drywall Screws", "Cabinet Screws 3-in", "2-1/2-in 15 Gauge Finish Nails").forEach { assertTrue(it, "framing-nails" in ids(line("2x4x8 Stud"), line(it))) }
        assertEquals(setOf("entry-sets", "out-doors"), ids(line("Steel Exterior Prehung Door")))
        assertEquals(setOf("out-doors"), ids(line("Bifold Closet Door")))
    }

    @Test fun setupDrivingAndPermits() {
        fun job(vararg l: EstimateLineItemEntity, tm: Boolean = false) = gaps(*l, tm = tm).filter { it.trade == JobGaps.Trade.JOB }.associate { it.key.substringAfterLast(":") to it.line!! }
        val deck = job(line("Build a deck", hours = 60.0))
        assertEquals(setOf("setup", "drive", "permit"), deck.keys)
        assertEquals(4.0, deck.getValue("setup").laborHours, 0.0) // 60 hours is 8 days, half an hour each
        assertEquals(4.0, deck.getValue("drive").laborHours, 0.0)
        // Paint and floors don't need the county
        assertEquals(setOf("setup", "drive"), job(line("Paint walls"), line("Vinyl plank flooring")).keys)
        assertEquals(setOf("permit"), job(line("Build a deck"), tm = true).keys)
        assertEquals(emptySet<String>(), job(line("Paint walls"), line("Travel"), line("Setup and protection")).keys)
    }

    @Test fun setupHoursDoNotPayForTheMaterials() {
        val paint = line("Interior Wall Paint (1-gal)", 3.0, "gallon", hours = 0.0)
        val setup = gaps(line("Paint walls")).first { it.key.endsWith("setup") }.line!!.copy(id = 900)
        assertEquals(listOf(paint.id), QuoteLaborCheck.check(listOf(paint, setup), GlobalSettings(), emptyList(), emptyMap(), 0.0)!!.flagged.map { it.item.id })
    }

    @Test fun plumbingPartsBillAsPlumbing() = JOBS.getValue("bath").let { job ->
        listOf("tub-valve", "vanity-faucet", "shutoffs").forEach { k -> val l = gaps(*job.toTypedArray()).first { it.key.endsWith(":$k") }.line!!; assertTrue(k, PlumbingRate.isPlumbing(l.category, l.itemName)) }
        val out = gaps(*job.toTypedArray()).first { it.key.endsWith("out-toilet") }.line!!
        assertFalse(PlumbingRate.isPlumbing(out.category, out.itemName))
    }

    @Test fun hisOwnPriceAndHoursComeFirst() {
        val book = listOf(PriceBookItemEntity("55", "Gutter hangers", "Gutters", "each", 1.25, 0.05))
        val l = gaps(line("Aluminum Gutter 10-ft", 10.0), book = book).first { it.key.endsWith("gutter-hangers") }.line!!
        assertEquals(listOf(50.0, 1.25, 2.5), listOf(l.qty, l.unitMaterialCost, l.laborHours))
        assertFalse(l.needsVerification)
    }

    @Test fun roofGetsTearOffFlashingAndSlowTime() {
        val plain = RoofPlan(40.0, 30.0, 6.0)
        val shingles = listOf(line("Architectural Shingles", 50.0, "bundle", hours = 25.0))
        fun add(p: RoofPlan) = RoofChecker.check(shingles, plan = p).additions.associateBy { it.itemName }
        assertEquals(16 * 1.5, add(plain).getValue(JobGaps.ROOF_TEAR_OFF).laborHours, 0.01)
        assertEquals(16 * 2.25, add(plain.copy(layersOff = 2)).getValue(JobGaps.ROOF_TEAR_OFF).laborHours, 0.01)
        assertNull(add(plain.copy(layersOff = 0))[JobGaps.ROOF_TEAR_OFF])
        assertTrue(add(plain).keys.none { it.startsWith("Labor: extra") })
        val hard = plain.copy(pitch = 10.0, stories = 2, chimneys = 1, wallFlashingFt = 20.0)
        val r = add(hard)
        assertTrue(r.getValue("Labor: extra time for a steep or high roof").laborHours > 20.0)
        assertEquals(4.0, r.getValue("Chimney Flashing Kit").laborHours, 0.0)
        assertEquals(20.0, r.getValue("Step Flashing along a wall (ln ft)").qty, 0.0)
        val once = ApplyFixes.apply(shingles, RoofChecker.check(shingles, plan = hard))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(RoofChecker.check(once, plan = hard)))
        assertEquals(hard, RoofPlan.parse(hard.encode()))
        // Saved before these were asked about
        assertEquals(RoofPlan(40.0, 30.0), RoofPlan.parse("roof|40.0|30.0|6.0|false|1.0|0.0|0.0|2|1|true"))
        assertTrue(RoofChecker.check(shingles + line("Tear off old roof", hours = 2.0), plan = plain).warnings.any { it.startsWith("The tear-off has 2 man-hours") })
        val read = RoofPlanReader.read(listOf(line("New shingles")), "Two story 40x30 house, 9/12, 15 ft of step flashing, one chimney, 2 layers")!!
        assertEquals(listOf(2, 1, 2), listOf(read.stories, read.chimneys, read.layersOff)); assertEquals(15.0, read.wallFlashingFt, 0.0)
        assertEquals(0, RoofPlanReader.read(listOf(line("New shingles")), "40x30 house, no tear off, no chimney")!!.let { it.layersOff + it.chimneys })
    }

    @Test fun sidingGetsTearOffFlashingAndHighWork() {
        val low = SidingPlan(listOf(SidingPlan.Wall("Front", 40.0, 9.0, 0.0, 1, 4)))
        val high = low.copy(walls = low.walls.map { it.copy(heightFt = 18.0) }, flashingFt = 12.0)
        val siding = listOf(line("Vinyl Siding", 20.0, "square", hours = 60.0))
        fun add(p: SidingPlan) = SidingChecker.check(siding, plan = p).additions.associateBy { it.itemName }
        assertEquals(3 * 2.0, add(low).getValue(JobGaps.SIDING_TEAR_OFF).laborHours, 0.01) // 279 sq ft
        assertNull(add(low.copy(tearOff = false))[JobGaps.SIDING_TEAR_OFF])
        assertNull(add(low)["Labor: extra time for high siding work"])
        val r = add(high)
        assertTrue(r.getValue("Labor: extra time for high siding work").laborHours >= 3.0)
        assertEquals(12.0, r.getValue("Wall Flashing where siding meets a roof or deck (ln ft)").qty, 0.0)
        assertNotNull(r["Window and Door Flashing Tape 4-in x 75-ft"])
        val once = ApplyFixes.apply(siding, SidingChecker.check(siding, plan = high))
        assertEquals(emptyList<String>(), ApplyFixes.leftOver(SidingChecker.check(once, plan = high)))
        assertEquals(high, SidingPlan.parse(high.encode()))
        assertTrue(SidingPlan.parse("siding|vinyl|4|0|0.0|true\nwall|Front|40.0|9.0|0.0|0|0")!!.tearOff)
        assertFalse(SidingPlanReader.read(listOf(line("Vinyl siding")), "40x30 house, going over the existing siding")!!.tearOff)
    }

    @Test fun workAtZeroIsOfferedAStartingNumber() {
        fun offer(name: String, qty: Double, unit: String) = QuoteLaborCheck.check(listOf(line(name, qty, unit, hours = 0.0)), GlobalSettings(), emptyList(), emptyMap(), 0.0)!!.let { it.bookHours(it.lines.single()) }
        assertEquals(10.0, offer("Vinyl plank flooring", 400.0, "sq ft")!!, 0.0)
        assertEquals(15.0, offer("Porcelain Floor Tile", 100.0, "sq ft")!!, 0.0)
        assertEquals(10.0, offer("Interior Wall Paint (5-gal)", 1.0, "each")!!, 0.0)
        assertEquals(15.0, offer("Ready-Mix Concrete", 5.0, "cu yd")!!, 0.0)
        assertEquals(18.0, offer("Vinyl window", 6.0, "each")!!, 0.0)
        assertEquals(6.0, offer("Exterior prehung door", 1.0, "each")!!, 0.0)
    }
}
