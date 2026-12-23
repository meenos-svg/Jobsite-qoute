package com.example

import com.example.data.PriceBookItemEntity
import com.example.data.StarterPriceBook
import com.example.domain.LaborDefaults
import com.example.domain.LaborDefaults.Basis
import com.example.domain.PriceBookCsvImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaborDefaultsTest {

    private val starter = StarterPriceBook.defaultItems(nowMs = 1_800_000_000_000)
        .map { if (it.itemName.startsWith("2x4x8")) it.copy(lowes_item_number = "00006014") else it }

    private fun item(id: String, name: String, category: String, unit: String, labor: Double, note: String = "Manual Entry") =
        PriceBookItemEntity(id, name, category, unit, 1.0, labor, 1000L, note)

    @Test
    fun usesYourOwnNumbersFirst() {
        val book = listOf(
            item("1", "6-ft Cedar Dog Ear Fence Picket", "General", "each", 0.04),
            item("2", "6-ft Pine Dog Ear Fence Picket", "General", "each", 0.08),
            item("3", "8-ft Cedar Flat-Top Fence Picket", "General", "each", 0.06)
        )
        val s = LaborDefaults.suggest("General", "each", "6-ft Spruce Stockade Fence Picket", book)
        assertEquals(Basis.YOUR_ITEMS, s.basis)
        assertEquals(0.06, s.hours, 0.0001)
    }

    @Test
    fun fallsBackToTheGeneralNumberAndCountsPacks() {
        val one = LaborDefaults.suggest("General", "each", "5/8-in x 5-1/2-in x 6-ft Cedar Dog Ear Fence Picket", emptyList())
        assertEquals(Basis.GENERAL, one.basis)
        assertEquals(0.05, one.hours, 0.0001)
        val pack = LaborDefaults.suggest("General", "each", "ProWood 3.5-ft Western Red Cedar Flat-Top Fence Picket 27 -Pack", emptyList())
        assertEquals(1.35, pack.hours, 0.0001)
        assertEquals(0.90, LaborDefaults.suggest("Decking", "board", "6x6x8 Pressure-Treated Post", emptyList()).hours, 0.0001)
        assertEquals(0.08, LaborDefaults.suggest("Trim", "ln ft", "Primed MDF Colonial Baseboard", emptyList()).hours, 0.0001)
        // not a known kind: the category and unit decide
        assertEquals(0.5, LaborDefaults.suggest("Roofing", "bundle", "Ridge Cap Bundle", emptyList()).hours, 0.0001)
    }

    @Test
    fun estimatesAreNotUsedAsEvidence() {
        val book = listOf(
            item("1", "Cedar Fence Picket A", "General", "each", 0.50, "Lowes ${"\u2022"} ${LaborDefaults.ESTIMATE_TAG}"),
            item("2", "Cedar Fence Picket B", "General", "each", 0.50, LaborDefaults.ESTIMATE_TAG)
        )
        val s = LaborDefaults.suggest("General", "each", "Cedar Fence Picket C", book)
        assertEquals(Basis.GENERAL, s.basis)
        assertEquals(0.05, s.hours, 0.0001)
    }

    @Test
    fun screwsAndNailsGetNoLaborButHardwareDoes() {
        assertTrue(LaborDefaults.needsNoLabor("Fasteners", "box", "#9 x 3-1/8 in. Exterior Deck Screws (5 lb)"))
        assertTrue(LaborDefaults.needsNoLabor("General", "each", "1-lb Galvanized Roofing Nails"))
        assertEquals(Basis.NONE, LaborDefaults.suggest("Trim", "box", "18-Gauge 2 in. Brad Nails (1,000 ct. Box)", starter).basis)
        assertFalse(LaborDefaults.needsNoLabor("Fasteners", "each", "2x8 Galvanized Face-Mount Joist Hanger"))
        assertEquals(0.08, LaborDefaults.suggest("Fasteners", "each", "2x10 Joist Hanger", emptyList()).hours, 0.0001)
        assertEquals(0.25, LaborDefaults.suggest("Fasteners", "each", "4x4 Post Anchor", emptyList()).hours, 0.0001)
    }

    @Test
    fun leavesAloneWhatItCannotJudge() {
        // one number per roll of wire or per "thing" in General makes no sense, so nothing is guessed
        assertEquals(Basis.NONE, LaborDefaults.suggest("Electrical", "roll", "12/2 NM-B Romex Copper Wire 250 ft Roll", emptyList()).basis)
        assertEquals(Basis.NONE, LaborDefaults.suggest("General", "each", "Wheelbarrow", emptyList()).basis)
        // a picket priced by the linear foot can't use the per-piece number
        assertEquals(Basis.NONE, LaborDefaults.suggest("General", "ln ft", "Cedar Fence Picket", emptyList()).basis)
    }

    @Test
    fun fillMissingOnlyTouchesBlanksAndMarksThem() {
        val book = starter + listOf(
            item("90", "6-ft Cedar Dog Ear Fence Picket", "General", "each", 0.0, "Lowes"),
            item("91", "Wheelbarrow", "General", "each", 0.0),
            item("92", "4x4x8 Fence Post", "General", "each", 0.9)
        )
        val result = LaborDefaults.fillMissing(book)
        assertEquals(listOf("90"), result.filled.map { it.lowes_item_number })
        val picket = result.filled.single()
        assertEquals(0.05, picket.defaultLaborHrs, 0.0001)
        assertTrue(LaborDefaults.isEstimate(picket))
        assertTrue(picket.sourceNote.startsWith("Lowes"))
        assertEquals(1001L, picket.lastUpdated)
        // the wheelbarrow is left at 0 and counted; the starter boxes of screws and nails are not counted
        assertEquals(1, result.leftAtZero)
        // filling again changes nothing more
        val after = book.map { b -> result.filled.firstOrNull { it.lowes_item_number == b.lowes_item_number } ?: b }
        assertTrue(LaborDefaults.fillMissing(after).filled.isEmpty())
    }

    @Test
    fun tagIsAddedOnce() {
        assertEquals(LaborDefaults.ESTIMATE_TAG, LaborDefaults.tagNote(""))
        val once = LaborDefaults.tagNote("Lowes")
        assertEquals(once, LaborDefaults.tagNote(once))
        assertTrue(LaborDefaults.tagNote("x".repeat(400)).length <= 200)
    }

    @Test
    fun csvImportFillsNewItemsKeepsYourLaborAndHonoursTheFile() {
        val csv = """
            lowes_item_number,item_name,category,unit,unit_cost
            00006014,"2x4x8 Kiln-Dried SPF Framing Stud",Framing,board,4.10
            26812,"5/8-in x 5-1/2-in x 6-ft Unfinished Cedar Dog Ear Fence Picket",General,each,3.78
            55555,"Wheelbarrow",General,each,89.00
        """.trimIndent()
        val table = PriceBookCsvImporter.parseCsv(csv, "lowes.csv")
        val preview = PriceBookCsvImporter.mapToPriceBookPreview(table, PriceBookCsvImporter.autoDetectMapping(table.headers), starter)
        val stud = preview.validItems.first { it.lowes_item_number == "00006014" }
        assertEquals(0.15, stud.defaultLaborHrs, 0.0001)   // your labor is kept
        assertFalse(LaborDefaults.isEstimate(stud))
        val picket = preview.validItems.first { it.lowes_item_number == "26812" }
        assertEquals(0.05, picket.defaultLaborHrs, 0.0001) // new item: general number, marked
        assertTrue(LaborDefaults.isEstimate(picket))
        val barrow = preview.validItems.first { it.lowes_item_number == "55555" }
        assertEquals(0.0, barrow.defaultLaborHrs, 0.0001)  // nothing guessed
        assertFalse(LaborDefaults.isEstimate(barrow))
        assertTrue(preview.warnings.any { it.contains("1 item(s) had no labor") })

        // a labor number in the file always wins, even 0
        val withLabor = """
            lowes_item_number,item_name,category,unit,unit_cost,default_labor_hrs
            26812,"6-ft Cedar Dog Ear Fence Picket",General,each,3.78,0.07
            26813,"8-ft Cedar Dog Ear Fence Picket",General,each,6.28,0
            00006014,"2x4x8 Kiln-Dried SPF Framing Stud",Framing,board,4.10,
        """.trimIndent()
        val t2 = PriceBookCsvImporter.parseCsv(withLabor, "lowes.csv")
        val p2 = PriceBookCsvImporter.mapToPriceBookPreview(t2, PriceBookCsvImporter.autoDetectMapping(t2.headers), starter)
        assertEquals(0.07, p2.validItems.first { it.lowes_item_number == "26812" }.defaultLaborHrs, 0.0001)
        assertEquals(0.0, p2.validItems.first { it.lowes_item_number == "26813" }.defaultLaborHrs, 0.0001)
        assertEquals(0.15, p2.validItems.first { it.lowes_item_number == "00006014" }.defaultLaborHrs, 0.0001) // empty cell keeps yours
        assertFalse(p2.warnings.any { it.contains("had no labor") })
    }
}
